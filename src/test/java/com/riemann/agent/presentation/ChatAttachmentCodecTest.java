package com.riemann.agent.presentation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.riemann.agent.infrastructure.context.AttachmentProperties;
import com.riemann.agent.presentation.AgentChatController.ChatRequest;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.*;

class ChatAttachmentCodecTest {
    @RestController
    static class Echo {
        @PostMapping("/chat")
        int count(@RequestBody ChatRequest input) {
            return input.attachments().size();
        }

        @PostMapping("/other")
        int other(@RequestBody Map<String, String> input) {
            return input.size();
        }
    }

    private final ChatAttachmentCodec codec =
            new ChatAttachmentCodec(new ObjectMapper(), new AttachmentProperties());
    private final WebTestClient client =
            WebTestClient.bindToController(new Echo())
                    .httpMessageCodecs(codec::configureHttpMessageCodecs)
                    .controllerAdvice(new SseExceptionHandler(null))
                    .build();
    private static final int MAX = 2 * 1024 * 1024;

    private WebTestClient.ResponseSpec request(int... sizes) {
        var attachments =
                Arrays.stream(sizes)
                        .mapToObj(
                                size ->
                                        new ChatAttachment(
                                                "a.txt",
                                                "text/plain",
                                                Base64.getEncoder().encodeToString(new byte[size])))
                        .toList();
        return client.post()
                .uri("/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new ChatRequest(null, "read", null, attachments))
                .exchange();
    }

    @Test
    void acceptsEncodedPayloadIncludingJsonFraming() {
        request(192 * 1024).expectStatus().isOk();
        request(MAX, MAX, MAX).expectStatus().isOk().expectBody(Integer.class).isEqualTo(3);
    }

    @Test
    void rejectsSingleAggregateAndBufferOverflows() {
        request(MAX + 1).expectStatus().isEqualTo(413);
        request(MAX, MAX, MAX, 1).expectStatus().isEqualTo(413);
        request(MAX, MAX, MAX, MAX).expectStatus().isEqualTo(413);
    }

    @Test
    void unrelatedJsonRetainsDefaultLimit() {
        client.post()
                .uri("/other")
                .bodyValue(Map.of("x", "z".repeat(300000)))
                .exchange()
                .expectStatus()
                .isEqualTo(413);
    }
}
