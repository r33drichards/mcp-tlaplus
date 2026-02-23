package org.mcp.tlaplus.tools;

import org.mcp.tlaplus.config.ServerConfig;
import org.mcp.tlaplus.util.JsonHelper;
import org.mcp.tlaplus.util.SpecResolver;
import org.mcp.tlaplus.util.TlcRunner;

import java.nio.file.Path;
import java.util.Map;

public class ParseTool {

    public static String execute(ServerConfig config, String content, String filePath, Map<String, String> auxiliaryModules) {
        try (SpecResolver resolver = new SpecResolver(config)) {
            Path specFile = resolver.resolveSpec(content, filePath, auxiliaryModules);
            TlcRunner.Result result = TlcRunner.parseSany(specFile, config.tlcTimeoutSeconds());

            if (result.exitCode() == 0) {
                return JsonHelper.success(Map.of("valid", true, "output", result.stdout().trim()));
            } else if (result.exitCode() == -1) {
                return JsonHelper.error("TIMEOUT", "Parsing timed out");
            } else {
                String errors = result.stderr().isBlank() ? result.stdout() : result.stderr();
                return JsonHelper.error("SYNTAX_ERROR", errors.trim());
            }
        } catch (SecurityException e) {
            return JsonHelper.error("FILE_ACCESS_DENIED", e.getMessage());
        } catch (Exception e) {
            return JsonHelper.error("INTERNAL", e.getMessage());
        }
    }
}
