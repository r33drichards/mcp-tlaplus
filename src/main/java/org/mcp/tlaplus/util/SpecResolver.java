package org.mcp.tlaplus.util;

import org.mcp.tlaplus.config.ServerConfig;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SpecResolver implements Closeable {

    private static final Pattern MODULE_PATTERN = Pattern.compile("-{4,}\\s*MODULE\\s+(\\w+)\\s*-{4,}");
    private final ServerConfig config;
    private Path workDir;

    public SpecResolver(ServerConfig config) {
        this.config = config;
    }

    public Path resolveSpec(String content, String filePath, Map<String, String> auxiliaryModules) throws IOException {
        if (filePath != null && !filePath.isBlank()) {
            if (!config.allowFileAccess()) {
                throw new SecurityException("File access is disabled. Use inline content instead.");
            }
            Path path = Path.of(filePath);
            if (!Files.exists(path)) {
                throw new IOException("File not found: " + filePath);
            }
            return path;
        }

        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("Either content or filePath must be provided");
        }

        workDir = Path.of(config.tempDir()).resolve("mcp-tlaplus-" + UUID.randomUUID());
        Files.createDirectories(workDir);

        String moduleName = extractModuleName(content);
        Path specFile = workDir.resolve(moduleName + ".tla");
        Files.writeString(specFile, content);

        if (auxiliaryModules != null) {
            for (Map.Entry<String, String> entry : auxiliaryModules.entrySet()) {
                Path auxFile = workDir.resolve(entry.getKey() + ".tla");
                Files.writeString(auxFile, entry.getValue());
            }
        }

        return specFile;
    }

    public Path resolveConfig(String configContent, String configFilePath) throws IOException {
        if (configFilePath != null && !configFilePath.isBlank()) {
            if (!config.allowFileAccess()) {
                throw new SecurityException("File access is disabled. Use inline config instead.");
            }
            return Path.of(configFilePath);
        }
        if (configContent == null || configContent.isBlank()) {
            throw new IllegalArgumentException("Either config content or config file path must be provided");
        }
        if (workDir == null) {
            workDir = Path.of(config.tempDir()).resolve("mcp-tlaplus-" + UUID.randomUUID());
            Files.createDirectories(workDir);
        }
        Path configFile = workDir.resolve("MC.cfg");
        Files.writeString(configFile, configContent);
        return configFile;
    }

    private String extractModuleName(String content) {
        Matcher matcher = MODULE_PATTERN.matcher(content);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return "Spec_" + UUID.randomUUID().toString().substring(0, 8);
    }

    @Override
    public void close() {
        if (workDir != null && Files.exists(workDir)) {
            try {
                Files.walk(workDir)
                    .sorted(Comparator.reverseOrder())
                    .forEach(p -> { try { Files.delete(p); } catch (IOException ignored) {} });
            } catch (IOException ignored) {}
        }
    }
}
