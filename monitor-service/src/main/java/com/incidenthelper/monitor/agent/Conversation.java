package com.incidenthelper.monitor.agent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The messages sent with every request, kept below a size limit. When it gets too long, the oldest tool
 * results are cut to their first lines, and only if that is not enough, the oldest reasoning is dropped.
 * The model can call a tool again if it needs to.
 */
final class Conversation {

    static final String REMOVED = "[Rest removed to save space. Call the tool again if you still need this.]";
    private static final int KEPT_CHARS = 250;
    private static final int CHARS_PER_TOKEN = 3; // cautious: stack traces and code have many short tokens

    private final JsonMapper json;
    private final int maxChars;
    private final List<Object> items = new ArrayList<>();

    /** fixedChars is the size of what is sent besides the conversation, such as the tool definitions. */
    Conversation(JsonMapper json, int maxTokens, int fixedChars) {
        this.json = json;
        this.maxChars = maxTokens * CHARS_PER_TOKEN - fixedChars;
    }

    void add(String role, String text) {
        items.add(Map.of("role", role, "content", text));
    }

    void addOutput(JsonNode item) {
        items.add(item);
    }

    void addToolResult(String callId, String result) {
        Map<String, Object> item = new HashMap<>();
        item.put("type", "function_call_output");
        item.put("call_id", callId);
        item.put("output", result);
        items.add(item);
    }

    /** Room for one tool result, so that the newest one always fits. */
    int maxResultChars() {
        int fixed = items.stream().filter(i -> i instanceof Map<?, ?> m && m.containsKey("role")).mapToInt(this::size).sum();
        return Math.max(1500, (maxChars - fixed) * 2 / 3);
    }

    List<Object> items() {
        for (int i = 0; i < items.size() - 2 && total() > maxChars; i++) {
            if (items.get(i) instanceof HashMap<?, ?> result) { // only tool results are HashMaps
                shortenResult(i, result);
            }
        }
        for (int i = 0; i < items.size() - 2 && total() > maxChars; i++) {
            if (items.get(i) instanceof JsonNode node && "reasoning".equals(node.path("type").asString(""))) {
                items.remove(i--);
            }
        }
        return items;
    }

    private void shortenResult(int index, HashMap<?, ?> result) {
        String output = (String) result.get("output");
        if (output.length() > KEPT_CHARS + REMOVED.length() + 1) {
            Map<String, Object> shorter = new HashMap<>();
            result.forEach((key, value) -> shorter.put((String) key, value));
            shorter.put("output", output.substring(0, KEPT_CHARS) + "\n" + REMOVED);
            items.set(index, shorter);
        }
    }

    private int total() {
        return items.stream().mapToInt(this::size).sum();
    }

    private int size(Object item) {
        return json.writeValueAsString(item).length();
    }
}
