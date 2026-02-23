package org.mcp.tlaplus.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mcp.tlaplus.config.ServerConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SpecResolverTest {

    @TempDir
    Path tempDir;

    private ServerConfig configWithFileAccess() {
        return new ServerConfig(true, "stdio", 3000, tempDir.toString(), 300, 0);
    }

    private ServerConfig configWithoutFileAccess() {
        return new ServerConfig(false, "stdio", 3000, tempDir.toString(), 300, 0);
    }

    @Test
    void resolveInlineContent() throws IOException {
        try (SpecResolver resolver = new SpecResolver(configWithoutFileAccess())) {
            String content = "---- MODULE Test ----\nEXTENDS Naturals\n====";
            Path resolved = resolver.resolveSpec(content, null, null);
            assertTrue(Files.exists(resolved));
            assertEquals(content, Files.readString(resolved));
            assertTrue(resolved.getFileName().toString().startsWith("Test"));
        }
    }

    @Test
    void resolveFilePath() throws IOException {
        Path specFile = tempDir.resolve("MySpec.tla");
        Files.writeString(specFile, "---- MODULE MySpec ----\n====");

        try (SpecResolver resolver = new SpecResolver(configWithFileAccess())) {
            Path resolved = resolver.resolveSpec(null, specFile.toString(), null);
            assertEquals(specFile, resolved);
        }
    }

    @Test
    void filePathRejectedWhenFileAccessDisabled() {
        try (SpecResolver resolver = new SpecResolver(configWithoutFileAccess())) {
            assertThrows(SecurityException.class, () ->
                resolver.resolveSpec(null, "/some/path.tla", null)
            );
        }
    }

    @Test
    void resolveAuxiliaryModules() throws IOException {
        try (SpecResolver resolver = new SpecResolver(configWithoutFileAccess())) {
            String main = "---- MODULE Main ----\nEXTENDS Helpers\n====";
            Map<String, String> aux = Map.of("Helpers", "---- MODULE Helpers ----\n====");
            Path resolved = resolver.resolveSpec(main, null, aux);
            Path helpersPath = resolved.getParent().resolve("Helpers.tla");
            assertTrue(Files.exists(helpersPath));
        }
    }

    @Test
    void cleanupDeletesTempFiles() throws IOException {
        Path resolvedPath;
        try (SpecResolver resolver = new SpecResolver(configWithoutFileAccess())) {
            String content = "---- MODULE Cleanup ----\n====";
            resolvedPath = resolver.resolveSpec(content, null, null);
            assertTrue(Files.exists(resolvedPath));
        }
        assertFalse(Files.exists(resolvedPath));
    }
}
