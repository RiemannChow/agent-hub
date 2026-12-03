package com.riemann.agent.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SemanticCacheServiceTest {

    private SemanticCacheService service() {
        return new SemanticCacheService(new InMemorySemanticCacheStore(50));
    }

    private CachedAnswer entry(
            String id,
            String userId,
            String dataHash,
            String configVersion,
            double[] vector,
            String answer,
            List<String> tables) {
        return new CachedAnswer(
                id,
                userId,
                "how many books",
                SemanticVector.of(vector),
                new CacheDimensions(dataHash, Map.of("seek_sql_query", "1.0.0"), configVersion),
                answer,
                new EvidenceCard("g-" + id, List.of("r-" + id), tables, dataHash),
                null,
                0);
    }

    private CacheDimensions dimensions(String dataHash, String configVersion, String toolVersion) {
        return new CacheDimensions(dataHash, Map.of("seek_sql_query", toolVersion), configVersion);
    }

    @Test
    void allFourKeyDimensionsMustMatch() {
        SemanticCacheService cache = service();
        cache.cache(entry("a1", "u1", "v1", "cfg-1", new double[] {1, 0}, "550", List.of("books")));

        assertTrue(cache.lookup("u1", "q", SemanticVector.of(1, 0), dimensions("v1", "cfg-1", "1.0.0"), 0.95).isPresent());
        assertTrue(cache.lookup("u1", "q", SemanticVector.of(1, 0), dimensions("v2", "cfg-1", "1.0.0"), 0.95).isEmpty());
        assertTrue(cache.lookup("u1", "q", SemanticVector.of(1, 0), dimensions("v1", "cfg-2", "1.0.0"), 0.95).isEmpty());
        assertTrue(cache.lookup("u1", "q", SemanticVector.of(1, 0), dimensions("v1", "cfg-1", "2.0.0"), 0.95).isEmpty());
    }

    @Test
    void semanticHitKeepsFrozenEvidenceCardAndStatesDataVersion() {
        SemanticCacheService cache = service();
        cache.cache(entry("a1", "u1", "v1", "cfg-1", new double[] {1, 0}, "550 books", List.of("books")));
        cache.cache(entry("a2", "u1", "v1", "cfg-1", new double[] {0, 1}, "310 fiction", List.of("books")));

        SemanticCacheService.CacheHit hit =
                cache.lookup(
                                "u1",
                                "how many books",
                                SemanticVector.of(0.99, 0.01),
                                dimensions("v1", "cfg-1", "1.0.0"),
                                0.9)
                        .orElseThrow();

        assertEquals("a1", hit.entry().id());
        assertEquals("550 books", hit.entry().answer());
        assertEquals(List.of("books"), hit.entry().evidenceCard().tables());
        assertEquals("g-a1", hit.entry().evidenceCard().graphId());
        assertTrue(hit.similarity() > 0.99);
        assertTrue(hit.dataVersionNote().contains("v1"));
        assertTrue(hit.dataVersionNote().contains("cfg-1"));
        assertEquals(1, cache.list("u1").stream()
                .filter(answer -> answer.id().equals("a1"))
                .findFirst()
                .orElseThrow()
                .hitCount());
    }

    @Test
    void dataUpdateInvalidatesOnlyAnswersTouchingAffectedTables() {
        SemanticCacheService cache = service();
        cache.cache(entry("a1", "u1", "v1", "cfg-1", new double[] {1, 0}, "550", List.of("books")));
        cache.cache(entry("a2", "u1", "v1", "cfg-1", new double[] {0, 1}, "Alice", List.of("authors")));
        cache.cache(entry("a3", "u1", "v2", "cfg-1", new double[] {1, 1}, "310", List.of("books")));

        SemanticCacheService.InvalidationResult result =
                cache.invalidate(
                        "u1",
                        new SemanticCacheService.DataVersionUpdate("v1", "v2", Set.of("books")));

        assertEquals(1, result.invalidated());
        assertEquals(List.of("a2", "a3"), result.retainedIds());
        assertEquals(2, cache.list("u1").size());
        assertTrue(cache.list("u1").stream().noneMatch(answer -> answer.id().equals("a1")));
    }

    @Test
    void updateWithoutAffectedTablesInvalidatesPreviousSnapshotOnly() {
        SemanticCacheService cache = service();
        cache.cache(entry("a1", "u1", "v1", "cfg-1", new double[] {1, 0}, "550", List.of("books")));
        cache.cache(entry("a2", "u1", "v1", "cfg-1", new double[] {0, 1}, "Alice", List.of("authors")));
        cache.cache(entry("a3", "u1", "v2", "cfg-1", new double[] {1, 1}, "310", List.of("books")));

        SemanticCacheService.InvalidationResult result =
                cache.invalidate(
                        "u1",
                        new SemanticCacheService.DataVersionUpdate("v1", "v2", Set.of()));

        assertEquals(2, result.invalidated());
        assertEquals(List.of("a3"), result.retainedIds());
    }

    @Test
    void entriesAreUserScopedAndFingerprintIsStable() {
        SemanticCacheService cache = service();
        cache.cache(entry("a1", "u1", "v1", "cfg-1", new double[] {1, 0}, "550", List.of("books")));

        assertTrue(cache.lookup("u2", "q", SemanticVector.of(1, 0), dimensions("v1", "cfg-1", "1.0.0"), 0.95).isEmpty());
        assertEquals(
                0,
                cache.invalidate(
                                "u2",
                                new SemanticCacheService.DataVersionUpdate("v1", "v2", Set.of()))
                        .invalidated());
        assertEquals(1, cache.list("u1").size());

        Map<String, String> first = new LinkedHashMap<>();
        first.put("seek_sql_query", "1.0.0");
        first.put("ob_cypher", "1.0.0");
        Map<String, String> second = new LinkedHashMap<>();
        second.put("ob_cypher", "1.0.0");
        second.put("seek_sql_query", "1.0.0");
        assertEquals(
                new CacheDimensions("v1", first, "cfg-1").fingerprint(),
                new CacheDimensions("v1", second, "cfg-1").fingerprint());
    }
}
