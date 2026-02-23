package org.mcp.tlaplus.tools;

import org.junit.jupiter.api.Test;
import org.mcp.tlaplus.config.ServerConfig;
import static org.junit.jupiter.api.Assertions.*;

class EvalToolTest {
    private final ServerConfig config = new ServerConfig(false, "stdio", 3000,
        System.getProperty("java.io.tmpdir"), 60, 0);

    @Test
    void evaluatesSimpleExpression() {
        String result = EvalTool.execute(config, "1 + 2");
        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("3"));
    }

    @Test
    void evaluatesSetExpression() {
        String result = EvalTool.execute(config, "1..5");
        assertTrue(result.contains("\"success\":true"));
    }
}
