package org.mcp.tlaplus.tools;

import org.junit.jupiter.api.Test;
import org.mcp.tlaplus.config.ServerConfig;
import static org.junit.jupiter.api.Assertions.*;

class PlusCalToolTest {
    private final ServerConfig config = new ServerConfig(false, "stdio", 3000,
        System.getProperty("java.io.tmpdir"), 60, 0);

    @Test
    void translatesPlusCal() {
        String spec = """
            ---- MODULE PCalTest ----
            EXTENDS Naturals
            (*--algorithm Counter
            variable x = 0;
            begin
              Inc:
                x := x + 1;
            end algorithm; *)
            ====
            """;
        String result = PlusCalTool.execute(config, spec, null);
        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("translatedSpec"));
    }
}
