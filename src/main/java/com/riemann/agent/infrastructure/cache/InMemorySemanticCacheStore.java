package com.riemann.agent.infrastructure.cache;

import com.riemann.agent.infrastructure.cache.SemanticCacheService.InvalidationResult;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/** Bounded in-memory {@link SemanticCacheStore}; keys are always scoped by user id. */
public class InMemorySemanticCacheStore implements SemanticCacheStore {

    private final int capacityPerUser;
    private final Map<String, Deque<CachedAnswer>> byUser = new ConcurrentHashMap<>();

    public InMemorySemanticCacheStore(int capacityPerUser) {
        if (capacityPerUser <= 0) {
            throw new IllegalArgumentException("capacityPerUser must be greater than 0");
        }
        this.capacityPerUser = capacityPerUser;
    }

    @Override
    public void put(CachedAnswer answer) {
        Deque<CachedAnswer> answers =
                byUser.computeIfAbsent(answer.userId(), key -> new ArrayDeque<>());
        synchronized (answers) {
            answers.removeIf(existing -> existing.id().equals(answer.id()));
            answers.addLast(answer);
            while (answers.size() > capacityPerUser) {
                answers.removeFirst();
            }
        }
    }

    @Override
    public List<CachedAnswer> list(String userId) {
        Deque<CachedAnswer> answers = byUser.get(userId);
        if (answers == null) {
            return List.of();
        }
        synchronized (answers) {
            return List.copyOf(new ArrayList<>(answers));
        }
    }

    @Override
    public Optional<CachedAnswer> find(String id, String userId) {
        return list(userId).stream().filter(answer -> answer.id().equals(id)).findFirst();
    }

    @Override
    public Optional<CachedAnswer> recordHit(CachedAnswer selected) {
        Deque<CachedAnswer> answers = byUser.get(selected.userId());
        if (answers == null) {
            return Optional.empty();
        }
        synchronized (answers) {
            var iterator = answers.iterator();
            while (iterator.hasNext()) {
                CachedAnswer current = iterator.next();
                if (current.id().equals(selected.id()) && current.sameAnswer(selected)) {
                    CachedAnswer hit = current.withHit();
                    iterator.remove();
                    answers.addLast(hit);
                    return Optional.of(hit);
                }
            }
            return Optional.empty();
        }
    }

    @Override
    public InvalidationResult invalidate(String userId, Predicate<CachedAnswer> affected) {
        Deque<CachedAnswer> answers = byUser.get(userId);
        if (answers == null) {
            return new InvalidationResult(0, List.of());
        }
        synchronized (answers) {
            int before = answers.size();
            answers.removeIf(affected);
            List<String> retained = answers.stream().map(CachedAnswer::id).sorted().toList();
            return new InvalidationResult(before - answers.size(), retained);
        }
    }

    @Override
    public void remove(String id, String userId) {
        Deque<CachedAnswer> answers = byUser.get(userId);
        if (answers == null) {
            return;
        }
        synchronized (answers) {
            answers.removeIf(answer -> answer.id().equals(id));
        }
    }
}
