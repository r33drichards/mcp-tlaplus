package org.mcp.tlaplus.tools;

import org.junit.jupiter.api.Test;
import org.mcp.tlaplus.config.ServerConfig;
import static org.junit.jupiter.api.Assertions.*;

class SpecInfoToolTest {
    private final ServerConfig config = new ServerConfig(false, "stdio", 3000,
        System.getProperty("java.io.tmpdir"), 60, 0);

    @Test
    void extractsSpecInfo() {
        String spec = """
            ---- MODULE InfoTest ----
            EXTENDS Naturals, Sequences
            CONSTANTS N, MaxVal
            VARIABLES x, y, z
            Init == x = 0 /\\ y = 0 /\\ z = 0
            Next == x' = x + 1 /\\ UNCHANGED <<y, z>>
            TypeInv == x \\in Nat /\\ y \\in Nat
            ====
            """;
        String result = SpecInfoTool.execute(config, spec, null, null);
        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("InfoTest"));
        assertTrue(result.contains("Naturals"));
        assertTrue(result.contains("Sequences"));
    }
}
