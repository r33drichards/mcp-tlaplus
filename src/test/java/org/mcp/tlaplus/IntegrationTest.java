package org.mcp.tlaplus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class IntegrationTest {

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void initializeAndListTools() throws Exception {
        ProcessBuilder pb = new ProcessBuilder(
            System.getProperty("java.home") + "/bin/java",
            "-cp", System.getProperty("java.class.path"),
            "org.mcp.tlaplus.TlaServer"
        );
        pb.redirectErrorStream(false);
        Process process = pb.start();

        // Capture stderr in background for diagnostics
        var stderrFuture = CompletableFuture.supplyAsync(() -> {
            try (var errReader = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = errReader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
                return sb.toString();
            } catch (IOException e) {
                return "Error reading stderr: " + e.getMessage();
            }
        });

        try {
            // Wait briefly and check if process is still alive
            Thread.sleep(3000);

            if (!process.isAlive()) {
                int exitCode = process.exitValue();
                String stderr = stderrFuture.get(5, TimeUnit.SECONDS);
                fail("Server process exited immediately with code " + exitCode + ". Stderr:\n" + stderr);
            }

            var out = new BufferedOutputStream(process.getOutputStream());
            var in = new BufferedReader(new InputStreamReader(process.getInputStream()));

            // Send initialize
            String initMsg = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},\"clientInfo\":{\"name\":\"test\",\"version\":\"1.0\"}}}\n";
            out.write(initMsg.getBytes());
            out.flush();

            String response = readJsonRpcResponse(in);
            assertNotNull(response, "Should get initialize response. Stderr: " + getStderrSafe(stderrFuture));
            assertTrue(response.contains("mcp-tlaplus"), "Response should contain server name but was: " + response);

            // Send initialized notification
            String initializedMsg = "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}\n";
            out.write(initializedMsg.getBytes());
            out.flush();

            // Small delay to let the notification be processed
            Thread.sleep(500);

            // List tools
            String listToolsMsg = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}\n";
            out.write(listToolsMsg.getBytes());
            out.flush();

            response = readJsonRpcResponse(in);
            assertNotNull(response, "Should get tools/list response. Stderr: " + getStderrSafe(stderrFuture));
            assertTrue(response.contains("tlaplus_parse"), "Should list parse tool");
            assertTrue(response.contains("tlaplus_modelcheck"), "Should list modelcheck tool");
            assertTrue(response.contains("tlaplus_eval"), "Should list eval tool");
        } finally {
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
        }
    }

    private String readJsonRpcResponse(BufferedReader reader) throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            line = line.trim();
            if (!line.isEmpty() && line.startsWith("{")) {
                return line;
            }
        }
        return null;
    }

    private String getStderrSafe(CompletableFuture<String> future) {
        try {
            return future.getNow("(stderr not yet available)");
        } catch (Exception e) {
            return "(error getting stderr)";
        }
    }
}
