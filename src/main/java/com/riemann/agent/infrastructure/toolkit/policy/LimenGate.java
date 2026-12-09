package com.riemann.agent.infrastructure.toolkit.policy;

import com.riemann.agent.infrastructure.toolkit.tools.AgentCallContext;
import com.riemann.limen.sdk.AgentTurn;
import com.riemann.limen.sdk.FailurePolicy;
import com.riemann.limen.sdk.LimenClient;
import com.riemann.limen.sdk.ToolCall;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** Bridge from the in-process tool gate to the Limen gateway SDK. */
@Component
public class LimenGate implements LimenDecisionSource {

    private final boolean enabled;
    private final String agentId;
    private final LimenClient client;

    public LimenGate(
            @Value("${limen.enabled:false}") boolean enabled,
            @Value("${limen.base-url:http://127.0.0.1:8080}") String baseUrl,
            @Value("${limen.token:}") String token,
            @Value("${limen.agent-id:seek-react-agent}") String agentId,
            @Value("${limen.fail-open:false}") boolean failOpen,
            @Value("${limen.timeout-ms:250}") long timeoutMs) {
        this.enabled = enabled;
        this.agentId = agentId;
        this.client =
                LimenClient.builder()
                        .baseUrl(baseUrl)
                        .token(token)
                        .timeout(Duration.ofMillis(timeoutMs))
                        .failurePolicy(
                                failOpen ? FailurePolicy.FAIL_OPEN : FailurePolicy.FAIL_CLOSED)
                        .build();
    }

    @Override
    public Mono<Outcome> decide(
            String tool, Map<String, Object> arguments, AgentCallContext context) {
        if (!enabled) {
            return Mono.just(Outcome.skipped());
        }
        return Mono.deferContextual(
                view -> {
                    AgentTurn.Builder turn =
                            AgentTurn.builder()
                                    .agentId(agentId)
                                    .sessionId(
                                            context == null
                                                    ? "anonymous"
                                                    : context.conversationId())
                                    .toolCall(ToolCall.of(tool, arguments));
                    if (context != null) {
                        turn.label("caller", context.userId());
                    }
                    Object requestId = view.getOrDefault("requestId", null);
                    if (requestId != null) {
                        turn.requestId(requestId.toString());
                    }
                    return Mono.fromFuture(client.decideAsync(turn.build())).map(Outcome::checked);
                });
    }
}
