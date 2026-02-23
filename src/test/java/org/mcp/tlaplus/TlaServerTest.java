package org.mcp.tlaplus;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TlaServerTest {
    @Test
    void createsToolSpecifications() {
        var specs = TlaServer.createToolSpecs(
            new org.mcp.tlaplus.config.ServerConfig(false, "stdio", 3000,
                System.getProperty("java.io.tmpdir"), 300, 0)
        );
        assertEquals(6, specs.size());
    }
}
