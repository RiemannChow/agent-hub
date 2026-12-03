package com.riemann.agent.presentation;

import com.riemann.agent.auth.AuthenticatedUser;
import com.riemann.agent.infrastructure.cache.CacheDimensions;
import com.riemann.agent.infrastructure.cache.CachedAnswer;
import com.riemann.agent.infrastructure.cache.EvidenceCard;
import com.riemann.agent.infrastructure.cache.SemanticCacheService;
import com.riemann.agent.infrastructure.cache.SemanticVector;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** HTTP surface for semantic answer caching and data-version invalidation. */
@RestController
@RequestMapping("/api/agent/cache")
public class SemanticCacheController {

    private final SemanticCacheService cache;

    public SemanticCacheController(SemanticCacheService cache) {
        this.cache = cache;
    }

    public record LookupRequest(
            String question,
            List<Double> vector,
            String dataSnapshotHash,
            Map<String, String> toolVersions,
            String configVersion,
            double threshold) {}

    public record CacheRequest(
            String id,
            String question,
            List<Double> vector,
            String dataSnapshotHash,
            Map<String, String> toolVersions,
            String configVersion,
            String answer,
            EvidenceCard evidenceCard) {}

    public record InvalidateRequest(
            String previousHash, String nextHash, Set<String> affectedRelations) {}

    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<ResponseEntity<String>> invalid(IllegalArgumentException error) {
        return Mono.just(ResponseEntity.badRequest().body(error.getMessage()));
    }

    @PostMapping("/lookup")
    public Mono<ResponseEntity<SemanticCacheService.CacheHit>> lookup(
            @RequestBody LookupRequest request, ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        if (request == null || request.vector() == null) {
            return Mono.error(new IllegalArgumentException("vector is required"));
        }
        double threshold = request.threshold() <= 0 ? 0.95 : request.threshold();
        return Mono.just(
                cache.lookup(
                                userId,
                                request.question(),
                                new SemanticVector(request.vector()),
                                new CacheDimensions(
                                        request.dataSnapshotHash(),
                                        request.toolVersions(),
                                        request.configVersion()),
                                threshold)
                        .map(ResponseEntity::ok)
                        .orElseGet(() -> ResponseEntity.notFound().build()));
    }

    @PostMapping
    public Mono<CachedAnswer> cache(
            @RequestBody CacheRequest request, ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        if (request == null || request.vector() == null) {
            return Mono.error(new IllegalArgumentException("vector is required"));
        }
        String id = request.id() == null || request.id().isBlank()
                ? UUID.randomUUID().toString()
                : request.id();
        CachedAnswer answer =
                new CachedAnswer(
                        id,
                        userId,
                        request.question(),
                        new SemanticVector(request.vector()),
                        new CacheDimensions(
                                request.dataSnapshotHash(),
                                request.toolVersions(),
                                request.configVersion()),
                        request.answer(),
                        request.evidenceCard(),
                        Instant.now(),
                        0);
        return Mono.fromCallable(
                () -> {
                    cache.cache(answer);
                    return answer;
                });
    }

    @PostMapping("/invalidate")
    public Mono<SemanticCacheService.InvalidationResult> invalidate(
            @RequestBody InvalidateRequest request, ServerWebExchange exchange) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("body is required"));
        }
        String userId = AuthenticatedUser.require(exchange);
        return Mono.fromCallable(
                () ->
                        cache.invalidate(
                                userId,
                                new SemanticCacheService.DataVersionUpdate(
                                        request.previousHash(),
                                        request.nextHash(),
                                        request.affectedRelations())));
    }

    @GetMapping
    public Mono<List<CachedAnswer>> list(ServerWebExchange exchange) {
        return Mono.fromCallable(() -> cache.list(AuthenticatedUser.require(exchange)));
    }

    @DeleteMapping("/{id}")
    public Mono<ResponseEntity<Void>> remove(
            @PathVariable String id, ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        return Mono.fromCallable(
                () -> {
                    cache.remove(id, userId);
                    return ResponseEntity.noContent().<Void>build();
                });
    }
}
