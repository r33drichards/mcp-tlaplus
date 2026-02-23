package org.mcp.tlaplus.util;

import java.util.List;
import java.util.Map;

public class JsonHelper {

    public static String success(Map<String, Object> result) {
        return "{\"success\":true,\"result\":" + mapToJson(result) + "}";
    }

    public static String error(String type, String message) {
        return "{\"success\":false,\"error\":{\"type\":\"" + escape(type) + "\",\"message\":\"" + escape(message) + "\"}}";
    }

    public static String error(String type, String message, List<String> details) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"success\":false,\"error\":{\"type\":\"").append(escape(type));
        sb.append("\",\"message\":\"").append(escape(message)).append("\"");
        if (details != null && !details.isEmpty()) {
            sb.append(",\"details\":[");
            for (int i = 0; i < details.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append("\"").append(escape(details.get(i))).append("\"");
            }
            sb.append("]");
        }
        sb.append("}}");
        return sb.toString();
    }

    public static String mapToJson(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(",");
            sb.append("\"").append(escape(e.getKey())).append("\":");
            sb.append(valueToJson(e.getValue()));
            first = false;
        }
        sb.append("}");
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    public static String valueToJson(Object value) {
        if (value == null) return "null";
        if (value instanceof Boolean || value instanceof Number) return value.toString();
        if (value instanceof String s) return "\"" + escape(s) + "\"";
        if (value instanceof Map m) return mapToJson(m);
        if (value instanceof List l) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(valueToJson(l.get(i)));
            }
            sb.append("]");
            return sb.toString();
        }
        return "\"" + escape(value.toString()) + "\"";
    }

    public static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
