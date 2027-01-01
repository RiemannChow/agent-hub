package com.riemann.agent.auth;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

class PilotAccessTest {
    private final MockEnvironment env =
            new MockEnvironment()
                    .withProperty("agent.auth.sms.mode", "http")
                    .withProperty("agent.auth.wechat.demo-confirm", "false")
                    .withProperty("agent.a2a.client.enabled", "false");
    private final String phone = "13800000000";

    private PilotAccess pilot() {
        env.setActiveProfiles("seekdb");
        return new PilotAccess(true, phone, env);
    }

    @Test
    void checkConfigurationAndInvitationBeforeSms() {
        assertThat(new PilotAccess(false, "", env).allows(null)).isTrue();
        assertThatIllegalArgumentException().isThrownBy(() -> new PilotAccess(true, "", env));
        var auth = mock(AuthService.class);
        var controller = new AuthController(auth, null, pilot());
        assertThatThrownBy(() -> controller.send(new AuthController.SmsSendReq("other")))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(
                        () -> controller.verify(new AuthController.SmsVerifyReq("other", "123456")))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(auth);
        env.setProperty("agent.auth.sms.mode", "demo");
        assertThatIllegalStateException().isThrownBy(this::pilot);
    }

    @Test
    void gateExistingSessionsAndSharing() {
        var users = mock(UserRepository.class);
        var filter = new PilotWebFilter(pilot(), users);
        when(users.findById("member"))
                .thenReturn(Mono.just(new User("member", phone, null, "", 0, 0)));
        when(users.findById("removed")).thenReturn(Mono.empty());
        assertThat(status(filter, "/api/agent/conversations", "member")).isEqualTo(HttpStatus.OK);
        assertThat(status(filter, "/api/agent/chat", "removed")).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(status(filter, "/api/agent/share", "member")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(status(filter, "/share/one", "member")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(status(filter, "/api/auth/wechat/ticket", "member"))
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    private Object status(PilotWebFilter filter, String path, String user) {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path));
        AuthenticatedUser.bind(exchange, user);
        filter.filter(
                        exchange,
                        next -> {
                            next.getResponse().setStatusCode(HttpStatus.OK);
                            return Mono.empty();
                        })
                .block();
        return exchange.getResponse().getStatusCode();
    }
}
