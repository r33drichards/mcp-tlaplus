package org.mcp.tlaplus;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;

import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.server.Server;

import org.mcp.tlaplus.config.ServerConfig;
import org.mcp.tlaplus.tools.*;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class TlaServer {

    private static final String VERSION = "0.1.0";

    public static void main(String[] args) {
        ServerConfig config = ServerConfig.resolve(args);
        System.err.println("MCP TLA+ Server starting (transport=" + config.transport() + ")...");

        if ("http".equals(config.transport())) {
            startHttp(config);
        } else {
            startStdio(config);
        }
    }

    static void startStdio(ServerConfig config) {
        var transport = new StdioServerTransportProvider(McpJsonDefaults.getMapper());
        McpSyncServer server = McpServer.sync(transport)
            .serverInfo("mcp-tlaplus", VERSION)
            .capabilities(McpSchema.ServerCapabilities.builder().tools(true).build())
            .tools(createToolSpecs(config))
            .build();
        // Server runs until stdin closes; nothing more to do
    }

    static void startHttp(ServerConfig config) {
        var transportProvider = HttpServletStreamableServerTransportProvider.builder()
            .mcpEndpoint("/mcp")
            .build();

        McpSyncServer server = McpServer.sync(transportProvider)
            .serverInfo("mcp-tlaplus", VERSION)
            .capabilities(McpSchema.ServerCapabilities.builder().tools(true).build())
            .tools(createToolSpecs(config))
            .build();

        try {
            var jettyServer = new Server(config.httpPort());
            var handler = new ServletContextHandler("/");
            handler.addServlet(transportProvider, "/mcp/*");
            jettyServer.setHandler(handler);
            jettyServer.start();
            System.err.println("MCP TLA+ HTTP server listening on port " + config.httpPort());
            jettyServer.join();
        } catch (Exception e) {
            System.err.println("Failed to start HTTP server: " + e.getMessage());
            System.exit(1);
        }
    }

    public static List<SyncToolSpecification> createToolSpecs(ServerConfig config) {
        return List.of(
            parseTool(config),
            modelCheckTool(config),
            plusCalTool(config),
            specInfoTool(config),
            evalTool(config),
            traceTool(config)
        );
    }

    // --- Input schemas ---

    private static McpSchema.JsonSchema specInputSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("content", Map.of(
            "type", "string",
            "description", "The TLA+ specification content. Required if filePath is not provided."));
        props.put("filePath", Map.of(
            "type", "string",
            "description", "Path to a .tla file on disk. Only works when file access is enabled."));
        props.put("auxiliaryModules", Map.of(
            "type", "object",
            "description", "Map of module name to module content for additional modules the spec depends on.",
            "additionalProperties", Map.of("type", "string")));
        return new McpSchema.JsonSchema("object", props, List.of(), false, null, null);
    }

    private static McpSchema.JsonSchema modelCheckInputSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("content", Map.of(
            "type", "string",
            "description", "The TLA+ specification content. Required if filePath is not provided."));
        props.put("filePath", Map.of(
            "type", "string",
            "description", "Path to a .tla file on disk. Only works when file access is enabled."));
        props.put("configContent", Map.of(
            "type", "string",
            "description", "The TLC configuration content. Required if configFilePath is not provided."));
        props.put("configFilePath", Map.of(
            "type", "string",
            "description", "Path to a .cfg file on disk. Only works when file access is enabled."));
        props.put("auxiliaryModules", Map.of(
            "type", "object",
            "description", "Map of module name to module content for additional modules the spec depends on.",
            "additionalProperties", Map.of("type", "string")));
        return new McpSchema.JsonSchema("object", props, List.of(), false, null, null);
    }

    private static McpSchema.JsonSchema evalInputSchema() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("expression", Map.of(
            "type", "string",
            "description", "The TLA+ expression to evaluate."));
        return new McpSchema.JsonSchema("object", props, List.of("expression"), false, null, null);
    }

    // --- Tool specifications ---

    private static SyncToolSpecification parseTool(ServerConfig config) {
        return new SyncToolSpecification(
            new McpSchema.Tool(
                "tlaplus_parse", "Parse TLA+ Spec",
                "Parse a TLA+ specification using SANY to check for syntax and semantic errors.",
                specInputSchema(), null, null, null),
            (exchange, request) -> {
                Map<String, Object> args = request.arguments() != null ? request.arguments() : Collections.emptyMap();
                String content = (String) args.get("content");
                String filePath = (String) args.get("filePath");
                @SuppressWarnings("unchecked")
                Map<String, String> auxiliaryModules = args.containsKey("auxiliaryModules")
                    ? (Map<String, String>) (Map<?, ?>) args.get("auxiliaryModules") : null;
                String result = ParseTool.execute(config, content, filePath, auxiliaryModules);
                return new CallToolResult(List.of(new TextContent(result)), false, null, null);
            }
        );
    }

    private static SyncToolSpecification modelCheckTool(ServerConfig config) {
        return new SyncToolSpecification(
            new McpSchema.Tool(
                "tlaplus_modelcheck", "Model Check TLA+ Spec",
                "Run the TLC model checker on a TLA+ specification with a given configuration.",
                modelCheckInputSchema(), null, null, null),
            (exchange, request) -> {
                Map<String, Object> args = request.arguments() != null ? request.arguments() : Collections.emptyMap();
                String content = (String) args.get("content");
                String filePath = (String) args.get("filePath");
                String configContent = (String) args.get("configContent");
                String configFilePath = (String) args.get("configFilePath");
                @SuppressWarnings("unchecked")
                Map<String, String> auxiliaryModules = args.containsKey("auxiliaryModules")
                    ? (Map<String, String>) (Map<?, ?>) args.get("auxiliaryModules") : null;
                String result = ModelCheckTool.execute(config, content, filePath, configContent, configFilePath, auxiliaryModules);
                return new CallToolResult(List.of(new TextContent(result)), false, null, null);
            }
        );
    }

    private static SyncToolSpecification plusCalTool(ServerConfig config) {
        return new SyncToolSpecification(
            new McpSchema.Tool(
                "tlaplus_pluscal-translate", "Translate PlusCal to TLA+",
                "Translate a PlusCal algorithm embedded in a TLA+ module to TLA+ actions.",
                specInputSchema(), null, null, null),
            (exchange, request) -> {
                Map<String, Object> args = request.arguments() != null ? request.arguments() : Collections.emptyMap();
                String content = (String) args.get("content");
                String filePath = (String) args.get("filePath");
                String result = PlusCalTool.execute(config, content, filePath);
                return new CallToolResult(List.of(new TextContent(result)), false, null, null);
            }
        );
    }

    private static SyncToolSpecification specInfoTool(ServerConfig config) {
        return new SyncToolSpecification(
            new McpSchema.Tool(
                "tlaplus_spec-info", "Get TLA+ Spec Info",
                "Extract structural information from a TLA+ specification: module name, variables, constants, operators, etc.",
                specInputSchema(), null, null, null),
            (exchange, request) -> {
                Map<String, Object> args = request.arguments() != null ? request.arguments() : Collections.emptyMap();
                String content = (String) args.get("content");
                String filePath = (String) args.get("filePath");
                @SuppressWarnings("unchecked")
                Map<String, String> auxiliaryModules = args.containsKey("auxiliaryModules")
                    ? (Map<String, String>) (Map<?, ?>) args.get("auxiliaryModules") : null;
                String result = SpecInfoTool.execute(config, content, filePath, auxiliaryModules);
                return new CallToolResult(List.of(new TextContent(result)), false, null, null);
            }
        );
    }

    private static SyncToolSpecification evalTool(ServerConfig config) {
        return new SyncToolSpecification(
            new McpSchema.Tool(
                "tlaplus_eval", "Evaluate TLA+ Expression",
                "Evaluate a constant TLA+ expression and return its value.",
                evalInputSchema(), null, null, null),
            (exchange, request) -> {
                Map<String, Object> args = request.arguments() != null ? request.arguments() : Collections.emptyMap();
                String expression = (String) args.get("expression");
                String result = EvalTool.execute(config, expression);
                return new CallToolResult(List.of(new TextContent(result)), false, null, null);
            }
        );
    }

    private static SyncToolSpecification traceTool(ServerConfig config) {
        return new SyncToolSpecification(
            new McpSchema.Tool(
                "tlaplus_trace", "Generate TLA+ Error Trace",
                "Run TLC model checker and generate a detailed error trace with state graph output.",
                modelCheckInputSchema(), null, null, null),
            (exchange, request) -> {
                Map<String, Object> args = request.arguments() != null ? request.arguments() : Collections.emptyMap();
                String content = (String) args.get("content");
                String filePath = (String) args.get("filePath");
                String configContent = (String) args.get("configContent");
                String configFilePath = (String) args.get("configFilePath");
                @SuppressWarnings("unchecked")
                Map<String, String> auxiliaryModules = args.containsKey("auxiliaryModules")
                    ? (Map<String, String>) (Map<?, ?>) args.get("auxiliaryModules") : null;
                String result = TraceTool.execute(config, content, filePath, configContent, configFilePath, auxiliaryModules);
                return new CallToolResult(List.of(new TextContent(result)), false, null, null);
            }
        );
    }
}
