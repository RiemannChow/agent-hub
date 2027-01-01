package com.riemann.agent.auth;

import java.util.Set;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/** Enforce the current cohort even for sessions issued before a membership change. */
@Component
@Order(-98)
public class PilotWebFilter implements WebFilter {
    private static final Set<String> PUBLIC =
            Set.of(
                    "/",
                    "/sign_in.html",
                    "/api/auth/sms/send",
                    "/api/auth/sms/verify",
                    "/api/auth/logout",
                    "/api/auth/csrf",
                    "/api/auth/me",
                    "/actuator/health/readiness",
                    "/actuator/health/liveness");
    private final PilotAccess access;
    private final UserRepository users;

    public PilotWebFilter(PilotAccess access, UserRepository users) {
        this.access = access;
        this.users = users;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!access.enabled()) return chain.filter(exchange);
        String path = exchange.getRequest().getPath().pathWithinApplication().value();
        if (PUBLIC.contains(path)) {
            if (path.equals("/api/auth/me"))
                exchange.getResponse().getHeaders().set("X-Agent-Pilot", "true");
            return chain.filter(exchange);
        }
        if (!path.equals("/chat.html")
                && !path.startsWith("/js/")
                && !path.matches(
                        "/api/agent/(chat(/[^/]+/(stop|stream))?|conversations(/[^/]+)?)")) {
            exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);
            return exchange.getResponse().setComplete();
        }
        return users.findById(AuthenticatedUser.require(exchange))
                .map(user -> access.allows(user.phone()))
                .defaultIfEmpty(false)
                .flatMap(
                        allowed -> {
                            if (allowed) {
                                return chain.filter(exchange);
                            }
                            exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
                            return exchange.getResponse().setComplete();
                        });
    }
}
