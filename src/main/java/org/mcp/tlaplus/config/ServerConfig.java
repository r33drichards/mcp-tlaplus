package org.mcp.tlaplus.config;

import java.util.Set;

public record ServerConfig(
    boolean allowFileAccess,
    String transport,
    int httpPort,
    String tempDir,
    int tlcTimeoutSeconds,
    int tlcWorkers
) {
    private static final Set<String> VALID_TRANSPORTS = Set.of("stdio", "http");

    public ServerConfig {
        if (!VALID_TRANSPORTS.contains(transport)) {
            throw new IllegalArgumentException(
                "Invalid transport: " + transport + ". Must be one of: " + VALID_TRANSPORTS);
        }
    }

    public static ServerConfig defaults() {
        return new ServerConfig(false, "stdio", 3000, System.getProperty("java.io.tmpdir"), 300, 0);
    }

    public static ServerConfig fromArgs(String[] args) {
        boolean allowFileAccess = false;
        String transport = "stdio";
        int httpPort = 3000;
        String tempDir = System.getProperty("java.io.tmpdir");
        int tlcTimeoutSeconds = 300;
        int tlcWorkers = 0;

        for (String arg : args) {
            if (arg.startsWith("--allow-file-access=")) {
                allowFileAccess = Boolean.parseBoolean(arg.substring("--allow-file-access=".length()));
            } else if (arg.startsWith("--transport=")) {
                transport = arg.substring("--transport=".length());
            } else if (arg.startsWith("--http-port=")) {
                httpPort = Integer.parseInt(arg.substring("--http-port=".length()));
            } else if (arg.startsWith("--temp-dir=")) {
                tempDir = arg.substring("--temp-dir=".length());
            } else if (arg.startsWith("--tlc-timeout=")) {
                tlcTimeoutSeconds = Integer.parseInt(arg.substring("--tlc-timeout=".length()));
            } else if (arg.startsWith("--tlc-workers=")) {
                tlcWorkers = Integer.parseInt(arg.substring("--tlc-workers=".length()));
            }
        }

        return new ServerConfig(allowFileAccess, transport, httpPort, tempDir, tlcTimeoutSeconds, tlcWorkers);
    }

    public static ServerConfig fromEnv(String allowFileAccess, String transport, String httpPort,
                                       String tlcTimeout, String tlcWorkers) {
        return new ServerConfig(
            Boolean.parseBoolean(allowFileAccess != null ? allowFileAccess : "false"),
            transport != null ? transport : "stdio",
            httpPort != null ? Integer.parseInt(httpPort) : 3000,
            System.getProperty("java.io.tmpdir"),
            tlcTimeout != null ? Integer.parseInt(tlcTimeout) : 300,
            tlcWorkers != null ? Integer.parseInt(tlcWorkers) : 0
        );
    }

    public static ServerConfig resolve(String[] args) {
        ServerConfig fromEnv = fromEnv(
            System.getenv("MCP_TLAPLUS_ALLOW_FILE_ACCESS"),
            System.getenv("MCP_TLAPLUS_TRANSPORT"),
            System.getenv("MCP_TLAPLUS_HTTP_PORT"),
            System.getenv("MCP_TLAPLUS_TLC_TIMEOUT"),
            System.getenv("MCP_TLAPLUS_TLC_WORKERS")
        );
        if (args.length > 0) {
            return fromArgs(args);
        }
        return fromEnv;
    }
}
