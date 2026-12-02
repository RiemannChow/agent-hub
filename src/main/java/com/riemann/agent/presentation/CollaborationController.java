package com.riemann.agent.presentation;

import com.riemann.agent.auth.AuthenticatedUser;
import com.riemann.agent.infrastructure.collaboration.CollaborationRuntime;
import com.riemann.agent.infrastructure.collaboration.DagRun;
import com.riemann.agent.infrastructure.collaboration.TaskDag;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** HTTP surface for role-based DAG collaboration runs. */
@RestController
@RequestMapping("/api/agent/workflows")
public class CollaborationController {

    private final CollaborationRuntime runtime;

    public CollaborationController(CollaborationRuntime runtime) {
        this.runtime = runtime;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<ResponseEntity<String>> invalid(IllegalArgumentException error) {
        return Mono.just(ResponseEntity.badRequest().body(error.getMessage()));
    }

    @PostMapping
    public Mono<DagRun> submit(@RequestBody TaskDag request, ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        return Mono.fromCallable(
                () ->
                        runtime.submit(
                                new TaskDag(
                                        request.id(),
                                        userId,
                                        request.question(),
                                        request.nodes())));
    }

    @GetMapping("/{runId}")
    public Mono<DagRun> view(@PathVariable String runId, ServerWebExchange exchange) {
        return Mono.fromCallable(() -> runtime.view(runId, AuthenticatedUser.require(exchange)));
    }

    @PostMapping("/{runId}/run")
    public Mono<DagRun> run(@PathVariable String runId, ServerWebExchange exchange) {
        return Mono.fromCallable(() -> runtime.run(runId, AuthenticatedUser.require(exchange)));
    }

    @PostMapping("/{runId}/resume")
    public Mono<DagRun> resume(@PathVariable String runId, ServerWebExchange exchange) {
        return Mono.fromCallable(() -> runtime.resume(runId, AuthenticatedUser.require(exchange)));
    }
}
