package org.mcp.tlaplus.config;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServerConfigTest {

    @Test
    void defaultConfig() {
        ServerConfig config = ServerConfig.fromArgs(new String[]{});
        assertFalse(config.allowFileAccess());
        assertEquals("stdio", config.transport());
        assertEquals(3000, config.httpPort());
        assertEquals(300, config.tlcTimeoutSeconds());
        assertEquals(0, config.tlcWorkers()); // 0 = auto
    }

    @Test
    void cliArgsOverrideDefaults() {
        ServerConfig config = ServerConfig.fromArgs(new String[]{
            "--allow-file-access=true",
            "--transport=http",
            "--http-port=8080",
            "--tlc-timeout=60",
            "--tlc-workers=4"
        });
        assertTrue(config.allowFileAccess());
        assertEquals("http", config.transport());
        assertEquals(8080, config.httpPort());
        assertEquals(60, config.tlcTimeoutSeconds());
        assertEquals(4, config.tlcWorkers());
    }

    @Test
    void envVarsOverrideDefaults() {
        ServerConfig config = ServerConfig.fromEnv(
            "true",  // MCP_TLAPLUS_ALLOW_FILE_ACCESS
            "http",  // MCP_TLAPLUS_TRANSPORT
            "9090",  // MCP_TLAPLUS_HTTP_PORT
            "120",   // MCP_TLAPLUS_TLC_TIMEOUT
            "2"      // MCP_TLAPLUS_TLC_WORKERS
        );
        assertTrue(config.allowFileAccess());
        assertEquals("http", config.transport());
        assertEquals(9090, config.httpPort());
        assertEquals(120, config.tlcTimeoutSeconds());
        assertEquals(2, config.tlcWorkers());
    }

    @Test
    void invalidTransportThrows() {
        assertThrows(IllegalArgumentException.class, () ->
            ServerConfig.fromArgs(new String[]{"--transport=websocket"})
        );
    }
}
