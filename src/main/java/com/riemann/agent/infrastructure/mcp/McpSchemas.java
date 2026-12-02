package com.riemann.agent.infrastructure.mcp;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Deterministic JSON schemas used by the MCP {@code tools/list} surface. */
public final class McpSchemas {

    private static final Map<String, List<String>> ARGUMENTS =
            Map.ofEntries(
                    Map.entry("seek_sql_query", List.of("sql")),
                    Map.entry("seek_hybrid_search", List.of("query")),
                    Map.entry("seek_book_search", List.of("keyword")),
                    Map.entry("seek_book_count_by_year", List.of("year")),
                    Map.entry("seek_fork_sandbox", List.of("name")),
                    Map.entry("seek_write_sandbox", List.of("sql")),
                    Map.entry("seek_commit_sandbox", List.of("message")),
                    Map.entry("seek_discard_sandbox", List.of("reason")),
                    Map.entry("save_memory", List.of("fact")),
                    Map.entry("ob_doc_search", List.of("query")),
                    Map.entry("ob_topology", List.of("query")),
                    Map.entry("ob_code_search", List.of("symbol")),
                    Map.entry("ob_concept", List.of("concept")),
                    Map.entry("ob_cypher", List.of("cypher")),
                    Map.entry("delegate_to_agent", List.of("message")));

    private McpSchemas() {}

    public static Map<String, Object> forTool(String toolName) {
        List<String> arguments = ARGUMENTS.getOrDefault(toolName, List.of("query"));
        Map<String, Object> properties = new LinkedHashMap<>();
        for (String argument : arguments) {
            properties.put(argument, Map.of("type", "string", "description", argument + " argument"));
        }
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.copyOf(arguments));
        schema.put("additionalProperties", false);
        return schema;
    }
}
