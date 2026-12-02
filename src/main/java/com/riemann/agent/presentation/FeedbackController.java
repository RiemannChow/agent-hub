package com.riemann.agent.presentation;

import com.riemann.agent.auth.AuthenticatedUser;
import com.riemann.agent.infrastructure.configuration.ConfigSnapshotProvider;
import com.riemann.agent.infrastructure.feedback.EvalCase;
import com.riemann.agent.infrastructure.feedback.EvalCaseGenerator;
import com.riemann.agent.infrastructure.feedback.EvalCaseStore;
import com.riemann.agent.infrastructure.feedback.FeedbackGateService;
import com.riemann.agent.infrastructure.feedback.RegressionReport;
import com.riemann.agent.infrastructure.feedback.RegressionRunner;
import com.riemann.agent.infrastructure.feedback.UserFeedback;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** HTTP surface for the feedback-as-test loop. */
@RestController
@RequestMapping("/api/agent/feedback")
public class FeedbackController {

    private final EvalCaseStore store;
    private final EvalCaseGenerator generator;
    private final RegressionRunner runner;
    private final FeedbackGateService gate;
    private final ConfigSnapshotProvider snapshots;

    public FeedbackController(
            EvalCaseStore store,
            EvalCaseGenerator generator,
            RegressionRunner runner,
            FeedbackGateService gate,
            ConfigSnapshotProvider snapshots) {
        this.store = store;
        this.generator = generator;
        this.runner = runner;
        this.gate = gate;
        this.snapshots = snapshots;
    }

    public record GateRequest(String key, int failureThreshold) {}

    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<ResponseEntity<String>> invalid(IllegalArgumentException error) {
        return Mono.just(ResponseEntity.badRequest().body(error.getMessage()));
    }

    @PostMapping
    public Mono<EvalCase> record(
            @RequestBody UserFeedback request, ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        return Mono.fromCallable(
                () -> {
                    UserFeedback feedback =
                            new UserFeedback(
                                    request.id(),
                                    userId,
                                    request.conversationId(),
                                    request.runId(),
                                    request.kind(),
                                    request.question(),
                                    request.expectedAnswer(),
                                    request.observedAnswer(),
                                    request.comment(),
                                    request.configVersion(),
                                    request.createdAt());
                    EvalCase evalCase = generator.generate(feedback);
                    store.save(evalCase);
                    return evalCase;
                });
    }

    @GetMapping("/cases")
    public Mono<List<EvalCase>> cases(ServerWebExchange exchange) {
        return Mono.fromCallable(() -> store.list(AuthenticatedUser.require(exchange)));
    }

    @PostMapping("/regression")
    public Mono<RegressionReport> regression(ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        return Mono.fromCallable(
                () -> runner.run(userId, snapshots.current().version()));
    }

    @PostMapping("/gate")
    public Mono<FeedbackGateService.GateDecision> gate(
            @RequestBody GateRequest request, ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        if (request == null) {
            return Mono.error(new IllegalArgumentException("body is required"));
        }
        return Mono.fromCallable(() -> gate.evaluate(request.key(), userId, request.failureThreshold()));
    }

    @GetMapping("/rollbacks")
    public Mono<List<FeedbackGateService.RollbackAudit>> rollbacks(ServerWebExchange exchange) {
        return Mono.fromCallable(() -> gate.rollbacks(AuthenticatedUser.require(exchange)));
    }
}
