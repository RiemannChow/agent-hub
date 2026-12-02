package com.riemann.agent.presentation;

import com.riemann.agent.auth.AuthenticatedUser;
import com.riemann.agent.infrastructure.eventlog.EventEnvelope;
import com.riemann.agent.infrastructure.runlog.RunReplayService;
import com.riemann.agent.infrastructure.runlog.RunSnapshot;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** HTTP surface for run snapshots, replay, branching and bisect. */
@RestController
@RequestMapping("/api/agent/runs")
public class RunGitController {

    private final RunReplayService replayService;

    public RunGitController(RunReplayService replayService) {
        this.replayService = replayService;
    }

    public record MarkerRequest(String type, String payload, String traceId) {}

    public record SnapshotRequest(
            String runId,
            String branch,
            String model,
            String configVersion,
            String dataSnapshotHash,
            String seed,
            Map<String, String> toolVersions,
            List<MarkerRequest> events) {}

    public record BranchRequest(int checkoutStep, String branchName) {}

    public record BisectRequest(String eventType, String payloadContains) {}

    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<ResponseEntity<String>> invalid(IllegalArgumentException error) {
        return Mono.just(ResponseEntity.badRequest().body(error.getMessage()));
    }

    @PostMapping("/snapshot")
    public Mono<RunSnapshot> snapshot(
            @RequestBody SnapshotRequest request, ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        if (request == null || request.runId() == null || request.runId().isBlank()) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "runId is required"));
        }
        return Mono.fromCallable(
                () -> {
                    List<MarkerRequest> markers = request.events() == null ? List.of() : request.events();
                    for (MarkerRequest marker : markers) {
                        if (marker != null && marker.type() != null && !marker.type().isBlank()) {
                            replayService.record(
                                    request.runId(),
                                    userId,
                                    marker.type(),
                                    marker.payload(),
                                    marker.traceId(),
                                    request.configVersion());
                        }
                    }
                    return replayService.capture(
                            new RunSnapshot(
                                    request.runId(),
                                    userId,
                                    request.branch(),
                                    null,
                                    0,
                                    request.model(),
                                    request.configVersion(),
                                    request.dataSnapshotHash(),
                                    request.seed(),
                                    request.toolVersions(),
                                    null));
                });
    }

    @GetMapping
    public Mono<List<RunSnapshot>> list(ServerWebExchange exchange) {
        return Mono.fromCallable(() -> replayService.list(AuthenticatedUser.require(exchange)));
    }

    @GetMapping("/{runId}/snapshot")
    public Mono<RunSnapshot> snapshot(
            @PathVariable String runId, ServerWebExchange exchange) {
        return Mono.fromCallable(
                () -> replayService.view(runId, AuthenticatedUser.require(exchange)));
    }

    @GetMapping("/{runId}/events")
    public Mono<List<EventEnvelope>> events(
            @PathVariable String runId,
            @RequestParam(defaultValue = "1") int fromStep,
            ServerWebExchange exchange) {
        return Mono.fromCallable(
                () -> replayService.replay(runId, AuthenticatedUser.require(exchange), fromStep));
    }

    @PostMapping("/{runId}/branch")
    public Mono<RunSnapshot> branch(
            @PathVariable String runId,
            @RequestBody BranchRequest request,
            ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        if (request == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "body is required"));
        }
        return Mono.fromCallable(
                () -> replayService.branch(runId, userId, request.checkoutStep(), request.branchName()));
    }

    @PostMapping("/{runId}/bisect")
    public Mono<RunReplayService.BisectResult> bisect(
            @PathVariable String runId,
            @RequestBody BisectRequest request,
            ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        if (request == null || request.eventType() == null || request.eventType().isBlank()) {
            return Mono.error(
                    new ResponseStatusException(HttpStatus.BAD_REQUEST, "eventType is required"));
        }
        return Mono.fromCallable(
                () ->
                        replayService.bisect(
                                runId, userId, request.eventType(), request.payloadContains()));
    }
}
