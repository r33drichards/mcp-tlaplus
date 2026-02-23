package org.mcp.tlaplus.tools;

import org.mcp.tlaplus.config.ServerConfig;
import org.mcp.tlaplus.util.JsonHelper;
import org.mcp.tlaplus.util.SpecResolver;
import org.mcp.tlaplus.util.TlcRunner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public class PlusCalTool {
    public static String execute(ServerConfig config, String content, String filePath) {
        try (SpecResolver resolver = new SpecResolver(config)) {
            Path specFile = resolver.resolveSpec(content, filePath, null);
            TlcRunner.Result result = TlcRunner.translatePlusCal(specFile, config.tlcTimeoutSeconds());

            if (result.exitCode() == 0) {
                String translated = Files.readString(specFile);
                Map<String, Object> resultMap = new LinkedHashMap<>();
                resultMap.put("translatedSpec", translated);
                return JsonHelper.success(resultMap);
            } else if (result.exitCode() == -1) {
                return JsonHelper.error("TIMEOUT", "PlusCal translation timed out");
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
