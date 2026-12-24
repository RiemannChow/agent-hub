package com.riemann.agent.infrastructure.cache;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Semantic answer cache scoped by (semantic vector, data snapshot version, tool versions, config
 * version). A hit keeps the evidence card captured at answer time and states which data snapshot
 * produced it; a data update invalidates only answers whose evidence touches the affected tables.
 */
public class SemanticCacheService {

    public record CacheHit(CachedAnswer entry, double similarity, String dataVersionNote) {}

    public record DataVersionUpdate(
            String previousHash, String nextHash, Set<String> affectedRelations) {

        public DataVersionUpdate {
            previousHash = previousHash == null ? "" : previousHash;
            nextHash = nextHash == null ? "" : nextHash;
            affectedRelations =
                    affectedRelations == null ? Set.of() : Set.copyOf(affectedRelations);
        }

        boolean affects(CachedAnswer answer) {
            String snapshot = answer.dimensions().dataSnapshotHash();
            if (!nextHash.isEmpty() && nextHash.equals(snapshot)) {
                return false;
            }
            if (!previousHash.isEmpty() && !previousHash.equals(snapshot)) {
                return false;
            }
            return affectedRelations.isEmpty()
                    || answer.evidenceCard().tables().stream()
                            .anyMatch(affectedRelations::contains);
        }
    }

    public record InvalidationResult(int invalidated, List<String> retainedIds) {}

    private final SemanticCacheStore store;

    public SemanticCacheService(SemanticCacheStore store) {
        this.store = store;
    }

    public void cache(CachedAnswer answer) {
        store.put(answer);
    }

    /**
     * Finds the best semantically similar answer whose three version dimensions match exactly. A
     * changed data snapshot therefore misses even when the question vector is identical.
     */
    public Optional<CacheHit> lookup(
            String userId,
            String question,
            SemanticVector vector,
            CacheDimensions dimensions,
            double threshold) {
        if (userId == null || userId.isBlank() || vector == null || dimensions == null) {
            return Optional.empty();
        }
        if (threshold < 0 || threshold > 1) {
            throw new IllegalArgumentException("threshold must be between 0 and 1");
        }
        CachedAnswer best = null;
        double bestSimilarity = -1;
        for (CachedAnswer candidate : store.list(userId)) {
            if (!dimensions.equals(candidate.dimensions())) {
                continue;
            }
            double similarity = vector.similarity(candidate.vector());
            if (similarity >= threshold && similarity > bestSimilarity) {
                best = candidate;
                bestSimilarity = similarity;
            }
        }
        if (best == null) {
            return Optional.empty();
        }
        String note =
                "Cached answer generated against data snapshot "
                        + best.dimensions().dataSnapshotHash()
                        + ", config "
                        + best.dimensions().configVersion()
                        + "; its evidence card is frozen at that version.";
        double similarity = bestSimilarity;
        return store.recordHit(best).map(hit -> new CacheHit(hit, similarity, note));
    }

    /**
     * Removes answers matching the supplied previous snapshot and evidence tables. Omitted filters
     * match all entries. A nonempty destination hash always protects answers from that snapshot.
     */
    public InvalidationResult invalidate(String userId, DataVersionUpdate update) {
        if (update == null) {
            throw new IllegalArgumentException("update is required");
        }
        return store.invalidate(userId, update::affects);
    }

    public List<CachedAnswer> list(String userId) {
        return store.list(userId);
    }

    public void remove(String id, String userId) {
        store.remove(id, userId);
    }
}
