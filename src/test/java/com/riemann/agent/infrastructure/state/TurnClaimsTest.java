package com.riemann.agent.infrastructure.state;

import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class TurnClaimsTest {
    @Test
    void duplicateReturnsOriginalConversationAndOtherErrorsFailClosed() {
        var mongo = mock(ReactiveMongoTemplate.class);
        var ledger = new TurnClaims(mongo);
        var claim = new TurnClaims.Claim("key", "original", java.time.Instant.now());
        when(mongo.insert(any(TurnClaims.Claim.class)))
                .thenReturn(Mono.just(claim))
                .thenReturn(Mono.error(new DuplicateKeyException("duplicate")))
                .thenReturn(Mono.error(new IllegalStateException("offline")));
        when(mongo.findById("key", TurnClaims.Claim.class)).thenReturn(Mono.just(claim));
        StepVerifier.create(ledger.reserve("key", "original")).verifyComplete();
        StepVerifier.create(ledger.reserve("key", "retry")).expectNext("original").verifyComplete();
        StepVerifier.create(ledger.reserve("key", "retry")).verifyErrorMessage("offline");
    }
}
