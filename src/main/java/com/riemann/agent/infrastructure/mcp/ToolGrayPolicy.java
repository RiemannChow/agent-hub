package com.riemann.agent.infrastructure.mcp;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Stable per-user rollout rules that pick a tool version instead of the latest active one. */
public class ToolGrayPolicy {

    /** One canary rule: when the user's bucket is below {@code percentage}, use {@code version}. */
    public record GrayRule(String toolName, String version, int percentage) {

        public GrayRule {
            if (toolName == null || toolName.isBlank()) {
                throw new IllegalArgumentException("toolName must not be blank");
            }
            if (version == null || version.isBlank()) {
                throw new IllegalArgumentException("version must not be blank");
            }
            if (percentage < 0 || percentage > 100) {
                throw new IllegalArgumentException("percentage must be between 0 and 100");
            }
        }
    }

    private final Map<String, List<GrayRule>> byTool = new LinkedHashMap<>();

    public ToolGrayPolicy(List<GrayRule> rules) {
        if (rules != null) {
            for (GrayRule rule : rules) {
                byTool.computeIfAbsent(rule.toolName(), key -> new ArrayList<>()).add(rule);
            }
        }
        byTool.replaceAll((key, value) -> List.copyOf(value));
    }

    public static ToolGrayPolicy none() {
        return new ToolGrayPolicy(List.of());
    }

    /** Returns the version to use for {@code toolName} and {@code userId}. */
    public String resolve(String toolName, String userId, String stableVersion) {
        String fallback = stableVersion == null || stableVersion.isBlank() ? "1.0.0" : stableVersion;
        List<GrayRule> rules = byTool.get(toolName);
        if (rules == null || rules.isEmpty() || userId == null || userId.isBlank()) {
            return fallback;
        }
        int bucket = bucket(toolName, userId);
        for (GrayRule rule : rules) {
            if (bucket < rule.percentage()) {
                return rule.version();
            }
        }
        return fallback;
    }

    public List<GrayRule> rulesFor(String toolName) {
        return byTool.getOrDefault(toolName, List.of());
    }

    /** Stable 0-99 bucket; the same user always gets the same decision for a tool. */
    public static int bucket(String toolName, String userId) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest((toolName + ":" + userId).getBytes(StandardCharsets.UTF_8));
            int hash = ByteBuffer.wrap(digest, 0, 4).getInt();
            return Math.floorMod(hash, 100);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}
