package com.riemann.agent.infrastructure.cache;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/** The three version dimensions paired with the semantic vector to form a cache key. */
public record CacheDimensions(
        String dataSnapshotHash, Map<String, String> toolVersions, String configVersion) {

    public CacheDimensions {
        dataSnapshotHash = dataSnapshotHash == null ? "" : dataSnapshotHash;
        configVersion = configVersion == null ? "" : configVersion;
        toolVersions = toolVersions == null ? Map.of() : Map.copyOf(toolVersions);
    }

    /** Stable fingerprint that can be logged or used as a Redis key suffix. */
    public String fingerprint() {
        StringBuilder builder = new StringBuilder();
        builder.append("data=").append(dataSnapshotHash).append('\n');
        // Map.copyOf does not guarantee iteration order across JVMs.
        new TreeMap<>(toolVersions)
                .forEach(
                        (name, version) ->
                                builder.append(name).append('=').append(version).append('\n'));
        builder.append("config=").append(configVersion).append('\n');
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(builder.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}
