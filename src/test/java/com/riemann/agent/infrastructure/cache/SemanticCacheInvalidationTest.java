package com.riemann.agent.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.riemann.agent.infrastructure.cache.SemanticCacheService.DataVersionUpdate;
import com.riemann.agent.infrastructure.cache.SemanticCacheService.InvalidationResult;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class SemanticCacheInvalidationTest {

    private static CachedAnswer answer(String id, String hash, String table) {
        return new CachedAnswer(
                id,
                "user",
                "question",
                SemanticVector.of(1, 0),
                new CacheDimensions(hash, Map.of(), "cfg"),
                "answer for " + hash,
                new EvidenceCard("graph", List.of(), List.of(table), hash),
                null,
                0);
    }

    @Test
    void missingPreviousHashProtectsTheNewSnapshotAndUnrelatedTables() {
        SemanticCacheService cache = new SemanticCacheService(new InMemorySemanticCacheStore(10));
        cache.cache(answer("new", "v2", "books"));
        cache.cache(answer("old", "v1", "books"));
        cache.cache(answer("authors", "v1", "authors"));

        var result = cache.invalidate("user", new DataVersionUpdate(null, "v2", Set.of("books")));

        assertEquals(new InvalidationResult(1, List.of("authors", "new")), result);
        assertEquals(
                List.of("new", "authors"),
                cache.list("user").stream().map(CachedAnswer::id).toList());
    }

    @Test
    void sameSnapshotNotificationIsANoOp() {
        SemanticCacheService cache = new SemanticCacheService(new InMemorySemanticCacheStore(10));
        CachedAnswer current = answer("current", "v2", "books");
        cache.cache(current);

        var result = cache.invalidate("user", new DataVersionUpdate("v2", "v2", Set.of()));

        assertEquals(new InvalidationResult(0, List.of("current")), result);
        assertEquals(List.of(current), cache.list("user"));
    }

    @Test
    void missingBothHashesStillClearsAllVersionsIncludingUnversionedAnswers() {
        SemanticCacheService cache = new SemanticCacheService(new InMemorySemanticCacheStore(10));
        cache.cache(answer("unversioned", "", "books"));
        cache.cache(answer("versioned", "v1", "authors"));

        var result = cache.invalidate("user", new DataVersionUpdate(null, null, null));

        assertEquals(new InvalidationResult(2, List.of()), result);
        assertTrue(cache.list("user").isEmpty());
    }

    @Test
    void pendingLookupCannotRestoreAnInvalidatedAnswer() {
        var store = new InterleavedStore();
        var cache = new SemanticCacheService(store);
        CachedAnswer old = answer("id", "v1", "books");
        cache.cache(old);
        store.pendingWrite =
                () -> cache.invalidate("user", new DataVersionUpdate("v1", "v2", Set.of()));

        var result = cache.lookup("user", "question", old.vector(), old.dimensions(), 0.95);

        assertTrue(cache.list("user").isEmpty());
        assertTrue(result.isEmpty());
    }

    @Test
    void invalidationCannotDeleteANewerAnswerWithTheSameId() {
        var store = new InterleavedStore();
        var cache = new SemanticCacheService(store);
        cache.cache(answer("id", "v1", "books"));
        CachedAnswer replacement = answer("id", "v2", "books");
        store.pendingWrite = () -> cache.cache(replacement);

        var result = cache.invalidate("user", new DataVersionUpdate("v1", "v2", Set.of()));

        assertEquals(new InvalidationResult(0, List.of("id")), result);
        assertEquals(List.of(replacement), cache.list("user"));
    }

    @Test
    void pendingLookupCannotOverwriteAReplacementWithTheSameId() {
        var store = new InterleavedStore();
        var cache = new SemanticCacheService(store);
        CachedAnswer old = answer("id", "v1", "books");
        CachedAnswer replacement = answer("id", "v2", "books");
        cache.cache(old);
        store.pendingWrite = () -> cache.cache(replacement);

        var result = cache.lookup("user", "question", old.vector(), old.dimensions(), 0.95);

        assertTrue(result.isEmpty());
        assertEquals(List.of(replacement), cache.list("user"));
    }

    @Test
    void overlappingHitsIncrementTheCurrentCountAndRefreshEvictionOrder() {
        var store = new InterleavedStore();
        var cache = new SemanticCacheService(store);
        CachedAnswer selected = answer("first", "v1", "books");
        cache.cache(selected);
        cache.cache(answer("second", "v2", "books"));
        store.pendingWrite =
                () ->
                        cache.lookup(
                                "user", "question", selected.vector(), selected.dimensions(), 0.95);

        var result =
                cache.lookup("user", "question", selected.vector(), selected.dimensions(), 0.95);

        assertEquals(2, result.orElseThrow().entry().hitCount());
        cache.cache(answer("third", "v3", "authors"));
        assertEquals(
                List.of("first", "third"),
                cache.list("user").stream().map(CachedAnswer::id).toList());
    }

    /** Run one overlapping operation before the next write, without relying on thread timing. */
    private static final class InterleavedStore extends InMemorySemanticCacheStore {
        private Runnable pendingWrite;

        InterleavedStore() {
            super(2);
        }

        @Override
        public List<CachedAnswer> list(String userId) {
            var snapshot = super.list(userId);
            runPendingWrite();
            return snapshot;
        }

        @Override
        public InvalidationResult invalidate(String userId, Predicate<CachedAnswer> affected) {
            runPendingWrite();
            return super.invalidate(userId, affected);
        }

        private void runPendingWrite() {
            if (pendingWrite != null) {
                var action = pendingWrite;
                pendingWrite = null;
                action.run();
            }
        }
    }
}
