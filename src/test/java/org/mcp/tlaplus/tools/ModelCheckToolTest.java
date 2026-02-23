package org.mcp.tlaplus.tools;

import org.junit.jupiter.api.Test;
import org.mcp.tlaplus.config.ServerConfig;
import static org.junit.jupiter.api.Assertions.*;

class ModelCheckToolTest {
    private final ServerConfig config = new ServerConfig(false, "stdio", 3000,
        System.getProperty("java.io.tmpdir"), 60, 0);

    @Test
    void passesWithNoViolation() {
        String spec = """
            ---- MODULE PassCheck ----
            EXTENDS Naturals
            VARIABLE x
            Init == x = 0
            Next == x' = IF x < 3 THEN x + 1 ELSE x
            Inv == x >= 0 /\\ x <= 3
            ====
            """;
        String cfg = "INIT Init\nNEXT Next\nINVARIANT Inv";
        String result = ModelCheckTool.execute(config, spec, null, cfg, null, null);
        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("NO_VIOLATION"));
    }

    @Test
    void detectsSafetyViolation() {
        String spec = """
            ---- MODULE FailCheck ----
            EXTENDS Naturals
            VARIABLE x
            Init == x = 0
            Next == x' = x + 1
            Inv == x < 3
            ====
            """;
        String cfg = "INIT Init\nNEXT Next\nINVARIANT Inv";
        String result = ModelCheckTool.execute(config, spec, null, cfg, null, null);
        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("SAFETY_VIOLATION"));
    }
}
