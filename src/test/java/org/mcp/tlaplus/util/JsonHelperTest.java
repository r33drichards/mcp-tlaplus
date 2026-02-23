package org.mcp.tlaplus.util;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class JsonHelperTest {

    @Test
    void successResponse() {
        String json = JsonHelper.success(Map.of("valid", true));
        assertTrue(json.contains("\"success\":true"));
        assertTrue(json.contains("\"valid\":true"));
    }

    @Test
    void errorResponse() {
        String json = JsonHelper.error("SYNTAX_ERROR", "unexpected token");
        assertTrue(json.contains("\"success\":false"));
        assertTrue(json.contains("\"type\":\"SYNTAX_ERROR\""));
        assertTrue(json.contains("unexpected token"));
    }

    @Test
    void escapesSpecialChars() {
        String json = JsonHelper.error("INTERNAL", "line 1\nline 2\twith \"quotes\"");
        assertFalse(json.contains("\n")); // newlines should be escaped
        assertTrue(json.contains("\\n"));
        assertTrue(json.contains("\\\"quotes\\\""));
    }
}
