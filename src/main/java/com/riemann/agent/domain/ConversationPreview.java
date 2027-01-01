package com.riemann.agent.domain;

import java.nio.charset.StandardCharsets;

/** Lightweight history row. The ID disambiguates conversations updated at the same instant. */
public record ConversationPreview(String conversationId, String title, long updatedAt) {

    public static ConversationPreview from(Conversation conversation) {
        String first =
                conversation.messages().stream()
                        .filter(Message.UserMessage.class::isInstance)
                        .map(Message.UserMessage.class::cast)
                        .map(Message.UserMessage::content)
                        .findFirst()
                        .orElse("(空会话)");
        String preview =
                first.codePointCount(0, first.length()) > 28
                        ? first.substring(0, first.offsetByCodePoints(0, 28)) + "…"
                        : first;
        return new ConversationPreview(
                conversation.id().value(), preview, conversation.lastUpdated().toEpochMilli());
    }

    /** Keep the latest complete UTF-8 characters inside a SeekDB TEXT column. */
    public static String searchableText(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= 65535) return text;
        int start = bytes.length - 65535;
        while ((bytes[start] & 0xc0) == 0x80) start++;
        return new String(bytes, start, bytes.length - start, StandardCharsets.UTF_8);
    }
}
