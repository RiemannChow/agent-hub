package com.riemann.agent.infrastructure.toolkit.policy;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.riemann.agent.infrastructure.toolkit.tools.AgentCallContext;
import com.riemann.limen.sdk.Verdict;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LimenGateTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private HttpServer server;
    private int port;
    private volatile String lastBody;
    private volatile String lastAuthorization;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/v1/invoke",
                exchange -> {
                    lastBody =
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8);
                    lastAuthorization = exchange.getRequestHeaders().getFirst("authorization");
                    byte[] body =
                            "{\"decision\":\"allow\",\"reason\":\"ok\",\"trace_id\":\"tr-live\"}"
                                    .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("content-type", "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(body);
                    }
                });
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        port = server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void enabledGatePostsSessionAndCredential() throws IOException {
        LimenGate gate =
                new LimenGate(true, "http://127.0.0.1:" + port, "secret", "agent-1", false, 500);

        LimenDecisionSource.Outcome outcome =
                gate.decide(
                                "seek_sql_query",
                                Map.of("sql", "select 1"),
                                new AgentCallContext("alice", "conv-1"))
                        .block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.checked()).isTrue();
        assertThat(outcome.decision().verdict()).isEqualTo(Verdict.ALLOW);
        assertThat(outcome.decision().traceId()).isEqualTo("tr-live");
        assertThat(lastAuthorization).isEqualTo("Bearer secret");
        JsonNode body = MAPPER.readTree(lastBody);
        assertThat(body.path("agent_id").asText()).isEqualTo("agent-1");
        assertThat(body.path("session_id").asText()).isEqualTo("conv-1");
        assertThat(body.path("labels").path("caller").asText()).isEqualTo("alice");
        assertThat(body.path("tool_calls").get(0).path("tool").asText())
                .isEqualTo("seek_sql_query");
    }

    @Test
    void disabledGateDoesNotCallGateway() {
        LimenGate gate =
                new LimenGate(false, "http://127.0.0.1:" + port, "", "agent-1", false, 500);

        LimenDecisionSource.Outcome outcome =
                gate.decide("seek_sql_query", Map.of(), new AgentCallContext("alice", "conv-1"))
                        .block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.checked()).isFalse();
        assertThat(lastBody).isNull();
    }
}
