package com.riemann.agent.application.quota;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class ServiceQuotaTest {
    private final AgentQuotaProperties props = new AgentQuotaProperties();
    private final AgentQuotaService quota = new AgentQuotaService(props);

    @Test
    void aggregateAcrossUsersAndModelUsagePaths() {
        props.setServiceDailyTokens(10);
        quota.recordTokens("a", 4);
        quota.recordTokensAsync("b", 6).block();
        StepVerifier.create(quota.withQuota("c", () -> Flux.just("blocked")))
                .expectError(QuotaExceededException.class)
                .verify();
        assertThatThrownBy(() -> quota.acquire("d")).isInstanceOf(QuotaExceededException.class);
        assertThat(quota.concurrentTurns("d")).isZero();
        assertThat(quota.tokensUsedToday("b")).isEqualTo(6);
    }

    @Test
    void servicePermitReleasedOnCancellationErrorAndRejection() {
        props.setServiceConcurrency(1);
        StepVerifier.create(quota.withQuota("a", Flux::never))
                .then(
                        () ->
                                assertThatThrownBy(() -> quota.acquire("b"))
                                        .isInstanceOf(QuotaExceededException.class))
                .thenCancel()
                .verify();
        assertThat(quota.concurrentTurns("b")).isZero();
        StepVerifier.create(quota.withQuota("c", () -> Flux.error(new IllegalStateException())))
                .expectError(IllegalStateException.class)
                .verify();
        quota.acquire("d");
        quota.release("d");
        StepVerifier.create(quota.withQuota("e", () -> Flux.just(1)))
                .expectNext(1)
                .verifyComplete();
    }

    @Test
    void rejectNegativeServiceLimits() {
        assertThatIllegalArgumentException().isThrownBy(() -> props.setServiceDailyTokens(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> props.setServiceConcurrency(-1));
    }
}
