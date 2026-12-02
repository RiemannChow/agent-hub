package com.riemann.agent.infrastructure.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Derives line-level evidence from a tool invocation.
 *
 * <p>This is a foundation slice: it records exactly what can be reconstructed from the arguments
 * and the result (query text, source relation, observed values and a data snapshot hash). The
 * orchestration hook that annotates assistant numbers with these refs can be added without changing
 * the stored shape.
 */
public class EvidenceExtractor {

    private static final Pattern NUMBER = Pattern.compile("(?<![\\w.])(\\d+(?:\\.\\d+)?)");
    private static final Pattern TABLE = Pattern.compile("(?i)\\bfrom\\s+([a-zA-Z_][\\w.]*)");
    private static final int MAX_REFS = 24;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public EvidenceGraph extract(
            String runId,
            String userId,
            String question,
            String toolName,
            String arguments,
            String result) {
        String tool = toolName == null ? "unknown" : toolName;
        String payload = result == null ? "" : result;
        String sql = extractSql(arguments);
        String table = extractTable(sql, tool);
        String hash = hash(payload);
        String graphId = stableId(runId + "|" + tool + "|" + hash);
        String sourceType = sourceType(tool);

        List<EvidenceRef> refs = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        Matcher matcher = NUMBER.matcher(payload);
        while (matcher.find() && refs.size() < MAX_REFS) {
            String value = matcher.group(1);
            if (!seen.add(value)) {
                continue;
            }
            String claimId = stableId(graphId + "|" + value + "|" + refs.size());
            refs.add(
                    new EvidenceRef(
                            claimId,
                            claimId,
                            tool,
                            sourceType,
                            table,
                            sql,
                            List.of(),
                            "",
                            value,
                            hash,
                            Instant.now()));
        }

        return new EvidenceGraph(
                graphId,
                runId,
                userId,
                shorten(question),
                tool,
                refs,
                Instant.now());
    }

    /** Deterministic diff of the numbers appearing in two answers for the same question. */
    public AnswerDiff diff(String question, String answerA, String answerB) {
        Set<String> a = numbers(answerA);
        Set<String> b = numbers(answerB);
        Set<String> added = new LinkedHashSet<>(b);
        added.removeAll(a);
        Set<String> removed = new LinkedHashSet<>(a);
        removed.removeAll(b);
        return new AnswerDiff(
                shorten(question),
                List.copyOf(added),
                List.copyOf(removed),
                a.equals(b));
    }

    /** Result of comparing the same question answered against two data snapshots. */
    public record AnswerDiff(
            String question, List<String> addedNumbers, List<String> removedNumbers, boolean same) {}

    private static Set<String> numbers(String text) {
        Set<String> values = new LinkedHashSet<>();
        if (text == null) {
            return values;
        }
        Matcher matcher = NUMBER.matcher(text);
        while (matcher.find()) {
            values.add(matcher.group(1));
        }
        return values;
    }

    private static String sourceType(String tool) {
        String name = tool.toLowerCase(Locale.ROOT);
        if (name.contains("sql")) {
            return "SQL";
        }
        if (name.contains("book")) {
            return "BOOK_SEARCH";
        }
        return "HYBRID";
    }

    private static String extractSql(String arguments) {
        if (arguments == null || arguments.isBlank()) {
            return "";
        }
        try {
            JsonNode node = MAPPER.readTree(arguments);
            for (String key : List.of("sql", "query", "statement")) {
                JsonNode value = node.get(key);
                if (value != null && value.isTextual()) {
                    return shorten(value.asText());
                }
            }
        } catch (Exception ignored) {
            // Arguments are not always JSON; fall through to the raw text.
        }
        return shorten(arguments);
    }

    private static String extractTable(String sql, String tool) {
        Matcher matcher = TABLE.matcher(sql);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return tool;
    }

    private static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private static String stableId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static String shorten(String value) {
        if (value == null) {
            return "";
        }
        return value.length() <= 800 ? value : value.substring(0, 800);
    }
}
