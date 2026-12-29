package com.riemann.agent.presentation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.riemann.agent.infrastructure.context.AttachmentProperties;
import com.riemann.agent.presentation.AgentChatController.ChatRequest;
import java.util.Map;
import org.reactivestreams.Publisher;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.http.codec.json.Jackson2JsonDecoder;
import org.springframework.util.MimeType;
import org.springframework.web.reactive.config.WebFluxConfigurer;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

/** Give only the chat request reader enough headroom for base64 and JSON framing. */
@Configuration(proxyBeanMethods = false)
public class ChatAttachmentCodec implements WebFluxConfigurer {
    private static final int JSON_ALLOWANCE = 256 * 1024;
    private final ObjectMapper mapper;
    private final AttachmentProperties limits;

    public ChatAttachmentCodec(ObjectMapper mapper, AttachmentProperties limits) {
        this.mapper = mapper;
        this.limits = limits;
    }

    @Override
    public void configureHttpMessageCodecs(ServerCodecConfigurer codecs) {
        Jackson2JsonDecoder decoder =
                new Jackson2JsonDecoder(mapper) {
                    @Override
                    public boolean canDecode(ResolvableType type, MimeType mime) {
                        return type.resolve() == ChatRequest.class && super.canDecode(type, mime);
                    }

                    @Override
                    public Mono<Object> decodeToMono(
                            Publisher<DataBuffer> input,
                            ResolvableType type,
                            MimeType mime,
                            Map<String, Object> hints) {
                        return super.decodeToMono(input, type, mime, hints)
                                .doOnNext(body -> checkSize((ChatRequest) body));
                    }
                };
        long encoded = 4L * ((limits.getMaxTotalBytes() + 2L) / 3 + limits.getMaxFiles());
        decoder.setMaxInMemorySize(Math.toIntExact(encoded + JSON_ALLOWANCE));
        codecs.customCodecs().register(decoder);
    }

    private void checkSize(ChatRequest request) {
        if (request.attachments() == null) return;
        long total = 0;
        for (ChatAttachment file : request.attachments()) {
            if (file == null || file.data() == null) continue;
            String data = file.data();
            int start = data.regionMatches(true, 0, "data:", 0, 5) ? data.indexOf(',') + 1 : 0;
            int padding = data.endsWith("==") ? 2 : data.endsWith("=") ? 1 : 0;
            long bytes = Math.max(0L, (data.length() - start - padding) * 3L / 4);
            total += bytes;
            if (bytes > limits.getMaxSingleBytes() || total > limits.getMaxTotalBytes()) {
                throw new ResponseStatusException(
                        HttpStatus.PAYLOAD_TOO_LARGE, "Attachment size limit exceeded");
            }
        }
    }
}
