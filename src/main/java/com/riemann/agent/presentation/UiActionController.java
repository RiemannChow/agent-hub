package com.riemann.agent.presentation;

import com.riemann.agent.auth.AuthenticatedUser;
import com.riemann.agent.infrastructure.ui.Dashboard;
import com.riemann.agent.infrastructure.ui.DashboardStore;
import com.riemann.agent.infrastructure.ui.UiAction;
import com.riemann.agent.infrastructure.ui.UiActionRegistry;
import com.riemann.agent.infrastructure.ui.UiActionResult;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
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

/** HTTP surface for interactive card actions and saved dashboards. */
@RestController
@RequestMapping("/api/agent")
public class UiActionController {

    private final UiActionRegistry registry;
    private final DashboardStore dashboards;

    public UiActionController(UiActionRegistry registry, DashboardStore dashboards) {
        this.registry = registry;
        this.dashboards = dashboards;
    }

    public record DashboardRequest(String title, String spec) {}

    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<org.springframework.http.ResponseEntity<String>> invalid(
            IllegalArgumentException error) {
        return Mono.just(org.springframework.http.ResponseEntity.badRequest().body(error.getMessage()));
    }

    @PostMapping("/ui-actions")
    public Mono<UiActionResult> act(
            @RequestBody UiAction action, ServerWebExchange exchange) {
        AuthenticatedUser.require(exchange);
        return Mono.fromCallable(() -> registry.resolve(action));
    }

    @GetMapping("/ui-actions/allowed")
    public Mono<List<String>> allowed(ServerWebExchange exchange) {
        AuthenticatedUser.require(exchange);
        return Mono.fromCallable(registry::allowed);
    }

    @PostMapping("/dashboards")
    public Mono<Dashboard> saveDashboard(
            @RequestBody DashboardRequest request, ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        if (request == null || request.spec() == null || request.spec().isBlank()) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "spec is required"));
        }
        return Mono.fromCallable(
                () -> {
                    Dashboard dashboard =
                            new Dashboard(
                                    UUID.randomUUID().toString(),
                                    userId,
                                    request.title(),
                                    request.spec(),
                                    null);
                    dashboards.save(dashboard);
                    return dashboard;
                });
    }

    @GetMapping("/dashboards/{id}")
    public Mono<Dashboard> getDashboard(
            @PathVariable String id, ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        return Mono.fromCallable(
                () ->
                        dashboards
                                .find(id, userId)
                                .orElseThrow(
                                        () ->
                                                new IllegalArgumentException(
                                                        "Unknown dashboard: " + id)));
    }

    @GetMapping("/dashboards")
    public Mono<List<Dashboard>> listDashboards(ServerWebExchange exchange) {
        return Mono.fromCallable(() -> dashboards.list(AuthenticatedUser.require(exchange)));
    }
}
