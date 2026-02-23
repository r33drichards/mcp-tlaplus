package org.mcp.tlaplus.tools;

import org.junit.jupiter.api.Test;
import org.mcp.tlaplus.config.ServerConfig;

import static org.junit.jupiter.api.Assertions.*;

class ParseToolTest {

    private final ServerConfig config = new ServerConfig(false, "stdio", 3000,
        System.getProperty("java.io.tmpdir"), 300, 0);

    @Test
    void parsesValidSpec() {
        String spec = """
            ---- MODULE ValidParse ----
            EXTENDS Naturals
            VARIABLE x
            Init == x = 0
            Next == x' = x + 1
            ====
            """;
        String result = ParseTool.execute(config, spec, null, null);
        assertTrue(result.contains("\"success\":true"));
    }

    @Test
    void detectsSyntaxError() {
        String spec = """
            ---- MODULE BadParse ----
            VARIABLE
            ====
            """;
        String result = ParseTool.execute(config, spec, null, null);
        assertTrue(result.contains("\"success\":false"));
    }
}
