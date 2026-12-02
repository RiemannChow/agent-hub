package com.riemann.agent.presentation;

import com.riemann.agent.auth.AuthenticatedUser;
import com.riemann.agent.infrastructure.evidence.EvidenceExtractor;
import com.riemann.agent.infrastructure.evidence.EvidenceGraph;
import com.riemann.agent.infrastructure.evidence.EvidenceService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** HTTP surface for evidence cards and answer diffs. */
@RestController
@RequestMapping("/api/agent/evidence")
public class EvidenceController {

    private final EvidenceService service;

    public EvidenceController(EvidenceService service) {
        this.service = service;
    }

    public record ExtractRequest(
            String runId, String question, String toolName, String arguments, String result) {}

    public record DiffRequest(String question, String answerA, String answerB) {}

    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<ResponseEntity<String>> invalid(IllegalArgumentException error) {
        return Mono.just(ResponseEntity.badRequest().body(error.getMessage()));
    }

    @PostMapping("/extract")
    public Mono<EvidenceGraph> extract(
            @RequestBody ExtractRequest request, ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        if (request == null || request.runId() == null || request.runId().isBlank()) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "runId is required"));
        }
        return Mono.fromCallable(
                () ->
                        service.record(
                                request.runId(),
                                userId,
                                request.question(),
                                request.toolName(),
                                request.arguments(),
                                request.result()));
    }

    @GetMapping("/{graphId}")
    public Mono<EvidenceGraph> get(@PathVariable String graphId, ServerWebExchange exchange) {
        return Mono.fromCallable(() -> service.view(graphId, AuthenticatedUser.require(exchange)));
    }

    @GetMapping("/run/{runId}")
    public Mono<List<EvidenceGraph>> byRun(
            @PathVariable String runId, ServerWebExchange exchange) {
        return Mono.fromCallable(
                () -> service.byRun(runId, AuthenticatedUser.require(exchange)));
    }

    @PostMapping("/diff")
    public Mono<EvidenceExtractor.AnswerDiff> diff(
            @RequestBody DiffRequest request, ServerWebExchange exchange) {
        AuthenticatedUser.require(exchange);
        if (request == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "body is required"));
        }
        return Mono.fromCallable(
                () -> service.diff(request.question(), request.answerA(), request.answerB()));
    }
}
