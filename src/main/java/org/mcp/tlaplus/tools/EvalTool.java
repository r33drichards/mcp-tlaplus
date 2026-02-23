package org.mcp.tlaplus.tools;

import org.mcp.tlaplus.config.ServerConfig;
import org.mcp.tlaplus.util.JsonHelper;
import org.mcp.tlaplus.util.TlcRunner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class EvalTool {
    public static String execute(ServerConfig config, String expression) {
        Path tempDir = null;
        try {
            tempDir = Path.of(config.tempDir()).resolve("mcp-tlaplus-eval-" + UUID.randomUUID());
            Files.createDirectories(tempDir);

            String moduleName = "Eval_" + UUID.randomUUID().toString().substring(0, 8).replace("-", "");
            String spec = "---- MODULE " + moduleName + " ----\n"
                + "EXTENDS Naturals, Sequences, FiniteSets, TLC\n"
                + "ASSUME PrintT(" + expression + ")\n"
                + "====\n";

            Path specFile = tempDir.resolve(moduleName + ".tla");
            Files.writeString(specFile, spec);

            Path cfgFile = tempDir.resolve(moduleName + ".cfg");
            Files.writeString(cfgFile, "");

            TlcRunner.Result result = TlcRunner.modelCheck(specFile, cfgFile, 1, config.tlcTimeoutSeconds());

            String value = extractPrintTOutput(result.stdout());
            if (value != null) {
                Map<String, Object> resultMap = new LinkedHashMap<>();
                resultMap.put("value", value);
                return JsonHelper.success(resultMap);
            } else if (result.exitCode() == -1) {
                return JsonHelper.error("TIMEOUT", "Evaluation timed out");
            } else {
                String errors = result.stderr().isBlank() ? result.stdout() : result.stderr();
                return JsonHelper.error("EVALUATION_ERROR", errors.trim());
            }
        } catch (Exception e) {
            return JsonHelper.error("INTERNAL", e.getMessage());
        } finally {
            if (tempDir != null) {
                try {
                    Files.walk(tempDir)
                        .sorted(Comparator.reverseOrder())
                        .forEach(p -> { try { Files.delete(p); } catch (IOException ignored) {} });
                } catch (IOException ignored) {}
            }
        }
    }

    private static String extractPrintTOutput(String stdout) {
        for (String line : stdout.split("\n")) {
            line = line.trim();
            if (line.startsWith("TLC") || line.startsWith("Running") || line.startsWith("Starting")
                || line.startsWith("Implied") || line.startsWith("Finished") || line.startsWith("\\*")
                || line.startsWith("Model") || line.startsWith("Parsing") || line.startsWith("Semantic")
                || line.startsWith("SANY") || line.startsWith("@!@") || line.isEmpty()
                || line.startsWith("\"") && line.endsWith("\"") && line.contains("Checking")
                || line.startsWith("Checking") || line.startsWith("Computing")
                || line.startsWith("The depth") || line.startsWith("Finished computing")) {
                continue;
            }
            return line;
        }
        return null;
    }
}
