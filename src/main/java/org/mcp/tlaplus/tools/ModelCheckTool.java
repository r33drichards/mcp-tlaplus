package org.mcp.tlaplus.tools;

import org.mcp.tlaplus.config.ServerConfig;
import org.mcp.tlaplus.util.JsonHelper;
import org.mcp.tlaplus.util.SpecResolver;
import org.mcp.tlaplus.util.TlcRunner;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public class ModelCheckTool {

    public static String execute(ServerConfig config, String content, String filePath,
                                  String configContent, String configFilePath,
                                  Map<String, String> auxiliaryModules) {
        try (SpecResolver resolver = new SpecResolver(config)) {
            Path specFile = resolver.resolveSpec(content, filePath, auxiliaryModules);
            Path cfgFile = resolver.resolveConfig(configContent, configFilePath);

            TlcRunner.Result result = TlcRunner.modelCheck(specFile, cfgFile, config.tlcWorkers(), config.tlcTimeoutSeconds());

            String outcome = mapExitCodeToOutcome(result.exitCode());
            Map<String, Object> resultMap = new LinkedHashMap<>();
            resultMap.put("outcome", outcome);
            resultMap.put("output", result.stdout().trim());

            extractStats(result.stdout(), resultMap);

            if (result.exitCode() != 0 && result.exitCode() != -1) {
                String trace = extractTrace(result.stdout());
                if (!trace.isEmpty()) {
                    resultMap.put("trace", trace);
                }
            }

            return JsonHelper.success(resultMap);
        } catch (SecurityException e) {
            return JsonHelper.error("FILE_ACCESS_DENIED", e.getMessage());
        } catch (Exception e) {
            return JsonHelper.error("INTERNAL", e.getMessage());
        }
    }

    static String mapExitCodeToOutcome(int exitCode) {
        return switch (exitCode) {
            case 0 -> "NO_VIOLATION";
            case -1 -> "TIMEOUT";
            case 10 -> "ASSUMPTION_VIOLATION";
            case 11 -> "DEADLOCK";
            case 12 -> "SAFETY_VIOLATION";
            case 13 -> "LIVENESS_VIOLATION";
            case 14 -> "ASSERT_VIOLATION";
            case 75, 76, 77 -> "EVALUATION_FAILURE";
            case 150 -> "SPEC_PARSE_ERROR";
            case 151 -> "CONFIG_PARSE_ERROR";
            case 152 -> "STATESPACE_TOO_LARGE";
            default -> "ERROR";
        };
    }

    static void extractStats(String output, Map<String, Object> resultMap) {
        for (String line : output.split("\n")) {
            if (line.contains(" states generated,")) {
                try {
                    String[] parts = line.trim().split("\\s+");
                    resultMap.put("statesFound", Long.parseLong(parts[0]));
                } catch (NumberFormatException ignored) {}
            }
            if (line.contains(" distinct states found")) {
                try {
                    String[] parts = line.trim().split("\\s+");
                    resultMap.put("distinctStates", Long.parseLong(parts[0]));
                } catch (NumberFormatException ignored) {}
            }
        }
    }

    static String extractTrace(String output) {
        StringBuilder trace = new StringBuilder();
        boolean inTrace = false;
        for (String line : output.split("\n")) {
            if (line.contains("State 1:") || line.contains("Error: The following behavior")) {
                inTrace = true;
            }
            if (inTrace) {
                trace.append(line).append("\n");
            }
        }
        return trace.toString().trim();
    }
}
