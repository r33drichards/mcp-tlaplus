package org.mcp.tlaplus.tools;

import org.mcp.tlaplus.config.ServerConfig;
import org.mcp.tlaplus.util.JsonHelper;
import org.mcp.tlaplus.util.SpecResolver;
import org.mcp.tlaplus.util.TlcRunner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public class TraceTool {

    public static String execute(ServerConfig config, String content, String filePath,
                                  String configContent, String configFilePath,
                                  Map<String, String> auxiliaryModules) {
        try (SpecResolver resolver = new SpecResolver(config)) {
            Path specFile = resolver.resolveSpec(content, filePath, auxiliaryModules);
            Path cfgFile = resolver.resolveConfig(configContent, configFilePath);

            TlcRunner.Result result = TlcRunner.modelCheckWithTrace(
                specFile, cfgFile, config.tlcWorkers(), config.tlcTimeoutSeconds());

            Map<String, Object> resultMap = new LinkedHashMap<>();
            String outcome = ModelCheckTool.mapExitCodeToOutcome(result.exitCode());
            resultMap.put("outcome", outcome);
            resultMap.put("output", result.stdout().trim());

            Path dotFile = specFile.getParent().resolve("states.dot");
            if (Files.exists(dotFile)) {
                resultMap.put("dotGraph", Files.readString(dotFile));
            }

            String trace = ModelCheckTool.extractTrace(result.stdout());
            if (!trace.isEmpty()) {
                resultMap.put("trace", trace);
            }

            return JsonHelper.success(resultMap);
        } catch (SecurityException e) {
            return JsonHelper.error("FILE_ACCESS_DENIED", e.getMessage());
        } catch (Exception e) {
            return JsonHelper.error("INTERNAL", e.getMessage());
        }
    }
}
