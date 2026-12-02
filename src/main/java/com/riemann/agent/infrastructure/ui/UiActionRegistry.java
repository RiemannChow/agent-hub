package com.riemann.agent.infrastructure.ui;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Allow-list for card actions. An arbitrary click can never invoke an arbitrary tool: the browser
 * sends a semantic action (for example {@code chart.drilldown}) and the server maps it to a known
 * tool with a bounded argument set.
 */
public class UiActionRegistry {

    private record Spec(String uiType, String toolName) {}

    private static final Map<String, Spec> ACTIONS =
            Map.of(
                    "chart.filter", new Spec("chart", "seek_sql_query"),
                    "chart.drilldown", new Spec("chart", "seek_sql_query"),
                    "chart.export", new Spec("chart", null),
                    "table.sort", new Spec("table", "seek_sql_query"),
                    "table.filter", new Spec("table", "seek_sql_query"),
                    "table.export", new Spec("table", null),
                    "card.save", new Spec("", null));

    public UiActionResult resolve(UiAction action) {
        if (action == null) {
            return UiActionResult.rejected("action is required");
        }
        Spec spec = ACTIONS.get(action.type());
        if (spec == null) {
            return UiActionResult.rejected("Unsupported action: " + action.type());
        }
        if (!spec.uiType().isEmpty()
                && (action.uiType() == null || !action.uiType().equals(spec.uiType()))) {
            return UiActionResult.rejected(
                    "Action " + action.type() + " is only valid for " + spec.uiType() + " cards");
        }
        if (action.toolName() != null
                && spec.toolName() != null
                && !action.toolName().equals(spec.toolName())) {
            return UiActionResult.rejected("Tool is not allowed for " + action.type());
        }

        Map<String, Object> arguments = new LinkedHashMap<>(action.arguments());
        arguments.put("uiAction", action.type());
        arguments.put("cardType", action.uiType() == null ? "" : action.uiType());
        if (action.conversationId() != null && !action.conversationId().isBlank()) {
            arguments.put("conversationId", action.conversationId());
        }
        String tool = spec.toolName();
        return new UiActionResult(
                true,
                tool,
                arguments,
                tool == null ? "Client-side action accepted" : "Tool call prepared: " + tool);
    }

    public List<String> allowed() {
        return List.copyOf(ACTIONS.keySet().stream().sorted().toList());
    }
}
