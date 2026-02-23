# MCP TLA+ Server Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Build a Java MCP server exposing TLA+ tooling (TLC, SANY, PlusCal) as MCP tools with STDIO and Streamable-HTTP transports.

**Architecture:** Java 21 project using the MCP Java SDK (v1.0.0-RC3) core module for transport/protocol, with tla2tools.jar on the classpath for direct API access to TLC/SANY. TLC model checking runs via TLCRunner (separate JVM) to avoid static state corruption. Configuration via env vars/CLI args controls file access and transport mode.

**Tech Stack:** Java 21, Gradle, MCP Java SDK 1.0.0-RC3, tla2tools.jar v1.7.4, Nix (dev environment), JUnit 5, Jackson (via MCP SDK)

---

### Task 1: Project Scaffolding — Nix Flake + Gradle Build

**Files:**
- Create: `flake.nix`
- Create: `build.gradle`
- Create: `settings.gradle`
- Create: `src/main/java/org/mcp/tlaplus/TlaServer.java` (minimal stub)

**Step 1: Create flake.nix**

```nix
{
  description = "MCP TLA+ Server";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
    flake-utils.url = "github:numtide/flake-utils";
  };

  outputs = { self, nixpkgs, flake-utils }:
    flake-utils.lib.eachDefaultSystem (system:
      let
        pkgs = import nixpkgs { inherit system; };
        jdk = pkgs.jdk21;
        gradle = pkgs.gradle.override { java = jdk; };
        tla2tools = pkgs.fetchurl {
          url = "https://github.com/tlaplus/tlaplus/releases/download/v1.7.4/tla2tools.jar";
          sha256 = "sha256-k2omIGHJFGlN/WaaVDviRXPEXVqg/yCouWsj0B4FDog=";
        };
      in {
        devShells.default = pkgs.mkShell {
          buildInputs = [ jdk gradle ];
          shellHook = ''
            export JAVA_HOME="${jdk.home}"
            export TLA2TOOLS_JAR="${tla2tools}"
            echo "MCP TLA+ dev: JDK 21 + Gradle + tla2tools.jar"
          '';
        };
        packages.tla2tools = tla2tools;
      }
    );
}
```

**Step 2: Create settings.gradle**

```groovy
rootProject.name = 'mcp-tlaplus'
```

**Step 3: Create build.gradle**

```groovy
plugins {
    id 'java'
    id 'application'
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation platform("io.modelcontextprotocol.sdk:mcp-bom:1.0.0-RC3")
    implementation "io.modelcontextprotocol.sdk:mcp"

    // tla2tools.jar — resolved from TLA2TOOLS_JAR env var or local libs/
    if (System.getenv("TLA2TOOLS_JAR")) {
        implementation files(System.getenv("TLA2TOOLS_JAR"))
    } else {
        implementation fileTree(dir: 'libs', include: ['tla2tools.jar'])
    }

    // Embedded Jetty for Streamable-HTTP transport
    implementation 'org.eclipse.jetty.ee10:jetty-ee10-servlet:12.0.16'

    testImplementation platform('org.junit:junit-bom:5.11.4')
    testImplementation 'org.junit.jupiter:junit-jupiter'
    testRuntimeOnly 'org.junit.platform:junit-platform-launcher'
}

application {
    mainClass = 'org.mcp.tlaplus.TlaServer'
}

tasks.named('test') {
    useJUnitPlatform()
}
```

**Step 4: Create minimal TlaServer.java stub**

```java
package org.mcp.tlaplus;

public class TlaServer {
    public static void main(String[] args) {
        System.err.println("MCP TLA+ Server starting...");
    }
}
```

**Step 5: Verify the build compiles**

Run: `nix develop -c gradle build`
Expected: BUILD SUCCESSFUL

**Step 6: Initialize git and commit**

```bash
git init
echo '.gradle/\nbuild/\n.idea/\n*.iml\nresult' > .gitignore
git add flake.nix flake.lock build.gradle settings.gradle .gitignore src/
git commit -m "feat: project scaffolding with Nix, Gradle, MCP SDK, tla2tools"
```

---

### Task 2: ServerConfig — Configuration System

**Files:**
- Create: `src/main/java/org/mcp/tlaplus/config/ServerConfig.java`
- Test: `src/test/java/org/mcp/tlaplus/config/ServerConfigTest.java`

**Step 1: Write failing test**

```java
package org.mcp.tlaplus.config;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServerConfigTest {

    @Test
    void defaultConfig() {
        ServerConfig config = ServerConfig.fromArgs(new String[]{});
        assertFalse(config.allowFileAccess());
        assertEquals("stdio", config.transport());
        assertEquals(3000, config.httpPort());
        assertEquals(300, config.tlcTimeoutSeconds());
        assertEquals(0, config.tlcWorkers()); // 0 = auto
    }

    @Test
    void cliArgsOverrideDefaults() {
        ServerConfig config = ServerConfig.fromArgs(new String[]{
            "--allow-file-access=true",
            "--transport=http",
            "--http-port=8080",
            "--tlc-timeout=60",
            "--tlc-workers=4"
        });
        assertTrue(config.allowFileAccess());
        assertEquals("http", config.transport());
        assertEquals(8080, config.httpPort());
        assertEquals(60, config.tlcTimeoutSeconds());
        assertEquals(4, config.tlcWorkers());
    }

    @Test
    void envVarsOverrideDefaults() {
        // Test the env var parsing logic directly
        ServerConfig config = ServerConfig.fromEnv(
            "true",  // MCP_TLAPLUS_ALLOW_FILE_ACCESS
            "http",  // MCP_TLAPLUS_TRANSPORT
            "9090",  // MCP_TLAPLUS_HTTP_PORT
            "120",   // MCP_TLAPLUS_TLC_TIMEOUT
            "2"      // MCP_TLAPLUS_TLC_WORKERS
        );
        assertTrue(config.allowFileAccess());
        assertEquals("http", config.transport());
        assertEquals(9090, config.httpPort());
        assertEquals(120, config.tlcTimeoutSeconds());
        assertEquals(2, config.tlcWorkers());
    }

    @Test
    void invalidTransportThrows() {
        assertThrows(IllegalArgumentException.class, () ->
            ServerConfig.fromArgs(new String[]{"--transport=websocket"})
        );
    }
}
```

**Step 2: Run test to verify it fails**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.config.ServerConfigTest"`
Expected: FAIL — class not found

**Step 3: Implement ServerConfig**

```java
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
            throw new IllegalArgumentException("Invalid transport: " + transport + ". Must be one of: " + VALID_TRANSPORTS);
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

    public static ServerConfig fromEnv(String allowFileAccess, String transport, String httpPort, String tlcTimeout, String tlcWorkers) {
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
        // CLI args take precedence over env vars, which take precedence over defaults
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
```

**Step 4: Run tests to verify they pass**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.config.ServerConfigTest"`
Expected: PASS

**Step 5: Commit**

```bash
git add src/main/java/org/mcp/tlaplus/config/ServerConfig.java src/test/java/org/mcp/tlaplus/config/ServerConfigTest.java
git commit -m "feat: add ServerConfig with CLI args, env vars, and defaults"
```

---

### Task 3: SpecResolver — Temp File Management

**Files:**
- Create: `src/main/java/org/mcp/tlaplus/util/SpecResolver.java`
- Test: `src/test/java/org/mcp/tlaplus/util/SpecResolverTest.java`

**Step 1: Write failing test**

```java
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
```

**Step 2: Run test to verify it fails**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.util.SpecResolverTest"`
Expected: FAIL — class not found

**Step 3: Implement SpecResolver**

```java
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
```

**Step 4: Run tests to verify they pass**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.util.SpecResolverTest"`
Expected: PASS

**Step 5: Commit**

```bash
git add src/main/java/org/mcp/tlaplus/util/SpecResolver.java src/test/java/org/mcp/tlaplus/util/SpecResolverTest.java
git commit -m "feat: add SpecResolver for temp file management"
```

---

### Task 4: TlcRunner — Subprocess-Based TLC/SANY Execution

**Files:**
- Create: `src/main/java/org/mcp/tlaplus/util/TlcRunner.java`
- Test: `src/test/java/org/mcp/tlaplus/util/TlcRunnerTest.java`

TLA+'s own `TLCRunner` spawns a separate JVM to avoid static state corruption. We follow the same approach — shell out to `java -cp tla2tools.jar` for TLC and SANY, capturing stdout/stderr and exit codes.

**Step 1: Write failing test**

```java
package org.mcp.tlaplus.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class TlcRunnerTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesValidSpec() throws IOException, InterruptedException {
        Path spec = tempDir.resolve("Valid.tla");
        Files.writeString(spec, """
            ---- MODULE Valid ----
            EXTENDS Naturals
            VARIABLE x
            Init == x = 0
            Next == x' = x + 1
            ====
            """);

        TlcRunner.Result result = TlcRunner.parseSany(spec, 30);
        assertEquals(0, result.exitCode());
        assertFalse(result.stdout().isEmpty() || result.stderr().isEmpty() ? false : result.hasErrors());
    }

    @Test
    void detectsSyntaxError() throws IOException, InterruptedException {
        Path spec = tempDir.resolve("Invalid.tla");
        Files.writeString(spec, """
            ---- MODULE Invalid ----
            VARIABLE
            ====
            """);

        TlcRunner.Result result = TlcRunner.parseSany(spec, 30);
        assertNotEquals(0, result.exitCode());
    }

    @Test
    void modelChecksSimpleSpec() throws IOException, InterruptedException {
        Path spec = tempDir.resolve("Simple.tla");
        Files.writeString(spec, """
            ---- MODULE Simple ----
            EXTENDS Naturals
            VARIABLE x
            Init == x = 0
            Next == x' = IF x < 3 THEN x + 1 ELSE x
            Inv == x <= 3
            ====
            """);

        Path cfg = tempDir.resolve("Simple.cfg");
        Files.writeString(cfg, """
            INIT Init
            NEXT Next
            INVARIANT Inv
            """);

        TlcRunner.Result result = TlcRunner.modelCheck(spec, cfg, 0, 30);
        assertEquals(0, result.exitCode());
    }

    @Test
    void detectsInvariantViolation() throws IOException, InterruptedException {
        Path spec = tempDir.resolve("Violation.tla");
        Files.writeString(spec, """
            ---- MODULE Violation ----
            EXTENDS Naturals
            VARIABLE x
            Init == x = 0
            Next == x' = x + 1
            Inv == x < 3
            ====
            """);

        Path cfg = tempDir.resolve("Violation.cfg");
        Files.writeString(cfg, """
            INIT Init
            NEXT Next
            INVARIANT Inv
            """);

        TlcRunner.Result result = TlcRunner.modelCheck(spec, cfg, 0, 30);
        assertEquals(12, result.exitCode()); // VIOLATION_SAFETY
    }
}
```

**Step 2: Run test to verify it fails**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.util.TlcRunnerTest"`
Expected: FAIL — class not found

**Step 3: Implement TlcRunner**

```java
package org.mcp.tlaplus.util;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class TlcRunner {

    public record Result(int exitCode, String stdout, String stderr) {
        public boolean hasErrors() {
            return exitCode != 0;
        }
    }

    private static String tla2toolsJar() {
        String jar = System.getenv("TLA2TOOLS_JAR");
        if (jar != null && !jar.isBlank()) return jar;
        return "libs/tla2tools.jar";
    }

    private static String javaCmd() {
        String javaHome = System.getProperty("java.home");
        if (javaHome != null) return javaHome + "/bin/java";
        return "java";
    }

    public static Result parseSany(Path specFile, int timeoutSeconds) throws IOException, InterruptedException {
        List<String> cmd = List.of(
            javaCmd(), "-cp", tla2toolsJar(),
            "tla2sany.SANY", specFile.toAbsolutePath().toString()
        );
        return execute(cmd, specFile.getParent(), timeoutSeconds);
    }

    public static Result modelCheck(Path specFile, Path cfgFile, int workers, int timeoutSeconds) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>(List.of(
            javaCmd(), "-cp", tla2toolsJar(),
            "-XX:+UseParallelGC",
            "tlc2.TLC",
            specFile.toAbsolutePath().toString(),
            "-config", cfgFile.toAbsolutePath().toString(),
            "-noGenerateSpecTE"
        ));
        if (workers > 0) {
            cmd.add("-workers");
            cmd.add(String.valueOf(workers));
        }
        return execute(cmd, specFile.getParent(), timeoutSeconds);
    }

    public static Result modelCheckWithTrace(Path specFile, Path cfgFile, int workers, int timeoutSeconds) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>(List.of(
            javaCmd(), "-cp", tla2toolsJar(),
            "-XX:+UseParallelGC",
            "tlc2.TLC",
            specFile.toAbsolutePath().toString(),
            "-config", cfgFile.toAbsolutePath().toString(),
            "-generateSpecTE",
            "-dump", "dot,actionlabels,colorize", "states.dot"
        ));
        if (workers > 0) {
            cmd.add("-workers");
            cmd.add(String.valueOf(workers));
        }
        return execute(cmd, specFile.getParent(), timeoutSeconds);
    }

    public static Result translatePlusCal(Path specFile, int timeoutSeconds) throws IOException, InterruptedException {
        List<String> cmd = List.of(
            javaCmd(), "-cp", tla2toolsJar(),
            "pcal.trans", specFile.toAbsolutePath().toString()
        );
        return execute(cmd, specFile.getParent(), timeoutSeconds);
    }

    public static Result evaluate(Path specFile, int timeoutSeconds) throws IOException, InterruptedException {
        // Run TLC in "check" mode on a spec that uses ASSUME PrintT(expr)
        List<String> cmd = List.of(
            javaCmd(), "-cp", tla2toolsJar(),
            "tlc2.TLC", specFile.toAbsolutePath().toString(),
            "-config", "/dev/null"
        );
        return execute(cmd, specFile.getParent(), timeoutSeconds);
    }

    private static Result execute(List<String> command, Path workDir, int timeoutSeconds) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workDir.toFile());
        pb.redirectErrorStream(false);

        Process process = pb.start();

        // Read stdout and stderr in parallel to avoid deadlock
        Thread stdoutReader = new Thread(() -> {});
        Thread stderrReader = new Thread(() -> {});

        String stdout;
        String stderr;
        try (var stdoutStream = process.getInputStream();
             var stderrStream = process.getErrorStream()) {
            // Read both streams
            var stdoutFuture = new java.util.concurrent.CompletableFuture<String>();
            var stderrFuture = new java.util.concurrent.CompletableFuture<String>();

            Thread.ofVirtual().start(() -> {
                try { stdoutFuture.complete(new String(stdoutStream.readAllBytes())); }
                catch (IOException e) { stdoutFuture.complete(""); }
            });
            Thread.ofVirtual().start(() -> {
                try { stderrFuture.complete(new String(stderrStream.readAllBytes())); }
                catch (IOException e) { stderrFuture.complete(""); }
            });

            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return new Result(-1, stdoutFuture.getNow(""), "TIMEOUT: TLC exceeded " + timeoutSeconds + " seconds");
            }

            stdout = stdoutFuture.join();
            stderr = stderrFuture.join();
        }

        return new Result(process.exitValue(), stdout, stderr);
    }
}
```

**Step 4: Run tests to verify they pass**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.util.TlcRunnerTest"`
Expected: PASS (requires tla2tools.jar on path — tests should be run inside `nix develop`)

**Step 5: Commit**

```bash
git add src/main/java/org/mcp/tlaplus/util/TlcRunner.java src/test/java/org/mcp/tlaplus/util/TlcRunnerTest.java
git commit -m "feat: add TlcRunner for subprocess-based TLC/SANY execution"
```

---

### Task 5: ParseTool — SANY Syntax Checking

**Files:**
- Create: `src/main/java/org/mcp/tlaplus/tools/ParseTool.java`
- Test: `src/test/java/org/mcp/tlaplus/tools/ParseToolTest.java`

**Step 1: Write failing test**

```java
package org.mcp.tlaplus.tools;

import org.junit.jupiter.api.Test;
import org.mcp.tlaplus.config.ServerConfig;

import static org.junit.jupiter.api.Assertions.*;

class ParseToolTest {

    private final ServerConfig config = new ServerConfig(false, "stdio", 3000,
        System.getProperty("java.io.tmpdir"), 300, 0);

    @Test
    void parsesValidSpec() {
        String spec = """
            ---- MODULE ValidParse ----
            EXTENDS Naturals
            VARIABLE x
            Init == x = 0
            Next == x' = x + 1
            ====
            """;
        String result = ParseTool.execute(config, spec, null, null);
        assertTrue(result.contains("\"success\":true") || result.contains("\"valid\":true"));
    }

    @Test
    void detectsSyntaxError() {
        String spec = """
            ---- MODULE BadParse ----
            VARIABLE
            ====
            """;
        String result = ParseTool.execute(config, spec, null, null);
        assertTrue(result.contains("\"success\":false") || result.contains("SYNTAX_ERROR"));
    }
}
```

**Step 2: Run test to verify it fails**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.tools.ParseToolTest"`
Expected: FAIL

**Step 3: Implement ParseTool**

```java
package org.mcp.tlaplus.tools;

import org.mcp.tlaplus.config.ServerConfig;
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
                return toJson(true, null, Map.of(
                    "valid", true,
                    "output", result.stdout().trim()
                ));
            } else if (result.exitCode() == -1) {
                return toJson(false, "TIMEOUT", "Parsing timed out");
            } else {
                String errors = result.stderr().isBlank() ? result.stdout() : result.stderr();
                return toJson(false, "SYNTAX_ERROR", errors.trim());
            }
        } catch (SecurityException e) {
            return toJson(false, "FILE_ACCESS_DENIED", e.getMessage());
        } catch (Exception e) {
            return toJson(false, "INTERNAL", e.getMessage());
        }
    }

    static String toJson(boolean success, String errorType, Object detail) {
        if (success && detail instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> resultMap = (Map<String, Object>) detail;
            StringBuilder sb = new StringBuilder("{\"success\":true,\"result\":{");
            boolean first = true;
            for (Map.Entry<String, Object> e : resultMap.entrySet()) {
                if (!first) sb.append(",");
                sb.append("\"").append(e.getKey()).append("\":");
                if (e.getValue() instanceof Boolean) sb.append(e.getValue());
                else sb.append("\"").append(escapeJson(e.getValue().toString())).append("\"");
                first = false;
            }
            sb.append("}}");
            return sb.toString();
        }
        if (!success) {
            return "{\"success\":false,\"error\":{\"type\":\"" + errorType + "\",\"message\":\"" + escapeJson(detail.toString()) + "\"}}";
        }
        return "{\"success\":true,\"result\":" + detail + "}";
    }

    static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }
}
```

**Step 4: Run tests to verify they pass**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.tools.ParseToolTest"`
Expected: PASS

**Step 5: Commit**

```bash
git add src/main/java/org/mcp/tlaplus/tools/ParseTool.java src/test/java/org/mcp/tlaplus/tools/ParseToolTest.java
git commit -m "feat: add ParseTool for SANY syntax checking"
```

---

### Task 6: JsonHelper — Shared JSON Utilities

Before building more tools, extract shared JSON serialization to avoid duplication.

**Files:**
- Create: `src/main/java/org/mcp/tlaplus/util/JsonHelper.java`
- Test: `src/test/java/org/mcp/tlaplus/util/JsonHelperTest.java`

**Step 1: Write failing test**

```java
package org.mcp.tlaplus.util;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class JsonHelperTest {

    @Test
    void successResponse() {
        String json = JsonHelper.success(Map.of("valid", true));
        assertTrue(json.contains("\"success\":true"));
        assertTrue(json.contains("\"valid\":true"));
    }

    @Test
    void errorResponse() {
        String json = JsonHelper.error("SYNTAX_ERROR", "unexpected token");
        assertTrue(json.contains("\"success\":false"));
        assertTrue(json.contains("\"type\":\"SYNTAX_ERROR\""));
        assertTrue(json.contains("unexpected token"));
    }

    @Test
    void escapesSpecialChars() {
        String json = JsonHelper.error("INTERNAL", "line 1\nline 2\twith \"quotes\"");
        assertFalse(json.contains("\n")); // Should be escaped
        assertTrue(json.contains("\\n"));
        assertTrue(json.contains("\\\"quotes\\\""));
    }
}
```

**Step 2: Run test to verify it fails**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.util.JsonHelperTest"`
Expected: FAIL

**Step 3: Implement JsonHelper**

```java
package org.mcp.tlaplus.util;

import java.util.List;
import java.util.Map;

public class JsonHelper {

    public static String success(Map<String, Object> result) {
        return "{\"success\":true,\"result\":" + mapToJson(result) + "}";
    }

    public static String error(String type, String message) {
        return "{\"success\":false,\"error\":{\"type\":\"" + escape(type) + "\",\"message\":\"" + escape(message) + "\"}}";
    }

    public static String error(String type, String message, List<String> details) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"success\":false,\"error\":{\"type\":\"").append(escape(type));
        sb.append("\",\"message\":\"").append(escape(message)).append("\"");
        if (details != null && !details.isEmpty()) {
            sb.append(",\"details\":[");
            for (int i = 0; i < details.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append("\"").append(escape(details.get(i))).append("\"");
            }
            sb.append("]");
        }
        sb.append("}}");
        return sb.toString();
    }

    public static String mapToJson(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(",");
            sb.append("\"").append(escape(e.getKey())).append("\":");
            sb.append(valueToJson(e.getValue()));
            first = false;
        }
        sb.append("}");
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    public static String valueToJson(Object value) {
        if (value == null) return "null";
        if (value instanceof Boolean || value instanceof Number) return value.toString();
        if (value instanceof String s) return "\"" + escape(s) + "\"";
        if (value instanceof Map m) return mapToJson(m);
        if (value instanceof List l) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(valueToJson(l.get(i)));
            }
            sb.append("]");
            return sb.toString();
        }
        return "\"" + escape(value.toString()) + "\"";
    }

    public static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
```

**Step 4: Run tests**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.util.JsonHelperTest"`
Expected: PASS

**Step 5: Refactor ParseTool to use JsonHelper, run all tests**

Replace `ParseTool.toJson()` and `ParseTool.escapeJson()` calls with `JsonHelper.success()` and `JsonHelper.error()`.

Run: `nix develop -c gradle test`
Expected: ALL PASS

**Step 6: Commit**

```bash
git add src/main/java/org/mcp/tlaplus/util/JsonHelper.java src/test/java/org/mcp/tlaplus/util/JsonHelperTest.java src/main/java/org/mcp/tlaplus/tools/ParseTool.java
git commit -m "feat: add JsonHelper, refactor ParseTool to use it"
```

---

### Task 7: ModelCheckTool — TLC Model Checking

**Files:**
- Create: `src/main/java/org/mcp/tlaplus/tools/ModelCheckTool.java`
- Test: `src/test/java/org/mcp/tlaplus/tools/ModelCheckToolTest.java`

**Step 1: Write failing test**

```java
package org.mcp.tlaplus.tools;

import org.junit.jupiter.api.Test;
import org.mcp.tlaplus.config.ServerConfig;

import static org.junit.jupiter.api.Assertions.*;

class ModelCheckToolTest {

    private final ServerConfig config = new ServerConfig(false, "stdio", 3000,
        System.getProperty("java.io.tmpdir"), 60, 0);

    @Test
    void passesWithNoViolation() {
        String spec = """
            ---- MODULE PassCheck ----
            EXTENDS Naturals
            VARIABLE x
            Init == x = 0
            Next == x' = IF x < 3 THEN x + 1 ELSE x
            Inv == x >= 0 /\\ x <= 3
            ====
            """;
        String cfg = "INIT Init\nNEXT Next\nINVARIANT Inv";
        String result = ModelCheckTool.execute(config, spec, null, cfg, null, null);
        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("NO_VIOLATION"));
    }

    @Test
    void detectsSafetyViolation() {
        String spec = """
            ---- MODULE FailCheck ----
            EXTENDS Naturals
            VARIABLE x
            Init == x = 0
            Next == x' = x + 1
            Inv == x < 3
            ====
            """;
        String cfg = "INIT Init\nNEXT Next\nINVARIANT Inv";
        String result = ModelCheckTool.execute(config, spec, null, cfg, null, null);
        assertTrue(result.contains("\"success\":true")); // success=true because model check completed
        assertTrue(result.contains("SAFETY_VIOLATION"));
    }
}
```

**Step 2: Run test to verify it fails**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.tools.ModelCheckToolTest"`
Expected: FAIL

**Step 3: Implement ModelCheckTool**

```java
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

            // Extract state counts from TLC output
            extractStats(result.stdout(), resultMap);

            if (result.exitCode() != 0 && result.exitCode() != -1) {
                // Include any error trace from output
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

    private static String mapExitCodeToOutcome(int exitCode) {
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

    private static void extractStats(String output, Map<String, Object> resultMap) {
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

    private static String extractTrace(String output) {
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
```

**Step 4: Run tests**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.tools.ModelCheckToolTest"`
Expected: PASS

**Step 5: Commit**

```bash
git add src/main/java/org/mcp/tlaplus/tools/ModelCheckTool.java src/test/java/org/mcp/tlaplus/tools/ModelCheckToolTest.java
git commit -m "feat: add ModelCheckTool for TLC model checking"
```

---

### Task 8: PlusCalTool — PlusCal Translation

**Files:**
- Create: `src/main/java/org/mcp/tlaplus/tools/PlusCalTool.java`
- Test: `src/test/java/org/mcp/tlaplus/tools/PlusCalToolTest.java`

**Step 1: Write failing test**

```java
package org.mcp.tlaplus.tools;

import org.junit.jupiter.api.Test;
import org.mcp.tlaplus.config.ServerConfig;

import static org.junit.jupiter.api.Assertions.*;

class PlusCalToolTest {

    private final ServerConfig config = new ServerConfig(false, "stdio", 3000,
        System.getProperty("java.io.tmpdir"), 60, 0);

    @Test
    void translatesPlusCal() {
        String spec = """
            ---- MODULE PCalTest ----
            EXTENDS Naturals
            (*--algorithm Counter
            variable x = 0;
            begin
              Inc:
                x := x + 1;
            end algorithm; *)
            ====
            """;
        String result = PlusCalTool.execute(config, spec, null);
        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("translatedSpec"));
    }
}
```

**Step 2: Run test to verify it fails**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.tools.PlusCalToolTest"`
Expected: FAIL

**Step 3: Implement PlusCalTool**

```java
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
                // PlusCal translator modifies the file in-place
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
```

**Step 4: Run tests**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.tools.PlusCalToolTest"`
Expected: PASS

**Step 5: Commit**

```bash
git add src/main/java/org/mcp/tlaplus/tools/PlusCalTool.java src/test/java/org/mcp/tlaplus/tools/PlusCalToolTest.java
git commit -m "feat: add PlusCalTool for PlusCal translation"
```

---

### Task 9: EvalTool — Expression Evaluation

**Files:**
- Create: `src/main/java/org/mcp/tlaplus/tools/EvalTool.java`
- Test: `src/test/java/org/mcp/tlaplus/tools/EvalToolTest.java`

**Step 1: Write failing test**

```java
package org.mcp.tlaplus.tools;

import org.junit.jupiter.api.Test;
import org.mcp.tlaplus.config.ServerConfig;

import static org.junit.jupiter.api.Assertions.*;

class EvalToolTest {

    private final ServerConfig config = new ServerConfig(false, "stdio", 3000,
        System.getProperty("java.io.tmpdir"), 60, 0);

    @Test
    void evaluatesSimpleExpression() {
        String result = EvalTool.execute(config, "1 + 2");
        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("3"));
    }

    @Test
    void evaluatesSetExpression() {
        String result = EvalTool.execute(config, "1..5");
        assertTrue(result.contains("\"success\":true"));
        // TLC outputs sets like {1, 2, 3, 4, 5}
    }
}
```

**Step 2: Run test to verify it fails**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.tools.EvalToolTest"`
Expected: FAIL

**Step 3: Implement EvalTool**

```java
package org.mcp.tlaplus.tools;

import org.mcp.tlaplus.config.ServerConfig;
import org.mcp.tlaplus.util.JsonHelper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public class EvalTool {

    public static String execute(ServerConfig config, String expression) {
        Path tempDir = null;
        try {
            tempDir = Path.of(config.tempDir()).resolve("mcp-tlaplus-eval-" + UUID.randomUUID());
            Files.createDirectories(tempDir);

            // Create a spec that evaluates the expression via ASSUME PrintT(...)
            String moduleName = "Eval_" + UUID.randomUUID().toString().substring(0, 8).replace("-", "");
            String spec = "---- MODULE " + moduleName + " ----\n"
                + "EXTENDS Naturals, Sequences, FiniteSets, TLC\n"
                + "ASSUME PrintT(" + expression + ")\n"
                + "====\n";

            Path specFile = tempDir.resolve(moduleName + ".tla");
            Files.writeString(specFile, spec);

            // TLC needs a cfg file even if minimal
            Path cfgFile = tempDir.resolve(moduleName + ".cfg");
            Files.writeString(cfgFile, "");

            var result = org.mcp.tlaplus.util.TlcRunner.modelCheck(specFile, cfgFile, 1, config.tlcTimeoutSeconds());

            // Extract the PrintT output from stdout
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
                        .sorted(java.util.Comparator.reverseOrder())
                        .forEach(p -> { try { Files.delete(p); } catch (IOException ignored) {} });
                } catch (IOException ignored) {}
            }
        }
    }

    private static String extractPrintTOutput(String stdout) {
        // PrintT output appears before TLC's normal output lines
        for (String line : stdout.split("\n")) {
            line = line.trim();
            // Skip TLC banner/status lines
            if (line.startsWith("TLC2") || line.startsWith("Running") || line.startsWith("Starting")
                || line.startsWith("Implied") || line.startsWith("Finished") || line.startsWith("\\*")
                || line.startsWith("Model") || line.startsWith("Parsing") || line.startsWith("Semantic")
                || line.startsWith("@!@") || line.isEmpty()) {
                continue;
            }
            return line;
        }
        return null;
    }
}
```

**Step 4: Run tests**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.tools.EvalToolTest"`
Expected: PASS

**Step 5: Commit**

```bash
git add src/main/java/org/mcp/tlaplus/tools/EvalTool.java src/test/java/org/mcp/tlaplus/tools/EvalToolTest.java
git commit -m "feat: add EvalTool for TLA+ expression evaluation"
```

---

### Task 10: SpecInfoTool — Spec Structure Extraction

**Files:**
- Create: `src/main/java/org/mcp/tlaplus/tools/SpecInfoTool.java`
- Test: `src/test/java/org/mcp/tlaplus/tools/SpecInfoToolTest.java`

This tool parses the spec with SANY and extracts structural information via regex on the output + content. For a v1, we do text analysis rather than walking the SANY AST (which would require in-process SANY).

**Step 1: Write failing test**

```java
package org.mcp.tlaplus.tools;

import org.junit.jupiter.api.Test;
import org.mcp.tlaplus.config.ServerConfig;

import static org.junit.jupiter.api.Assertions.*;

class SpecInfoToolTest {

    private final ServerConfig config = new ServerConfig(false, "stdio", 3000,
        System.getProperty("java.io.tmpdir"), 60, 0);

    @Test
    void extractsSpecInfo() {
        String spec = """
            ---- MODULE InfoTest ----
            EXTENDS Naturals, Sequences
            CONSTANTS N, MaxVal
            VARIABLES x, y, z
            Init == x = 0 /\\ y = 0 /\\ z = 0
            Next == x' = x + 1 /\\ UNCHANGED <<y, z>>
            TypeInv == x \\in Nat /\\ y \\in Nat
            Liveness == <>[][Next]_<<x, y, z>>
            ====
            """;
        String result = SpecInfoTool.execute(config, spec, null, null);
        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("InfoTest"));
        assertTrue(result.contains("Naturals"));
        assertTrue(result.contains("Sequences"));
    }
}
```

**Step 2: Run test to verify it fails**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.tools.SpecInfoToolTest"`
Expected: FAIL

**Step 3: Implement SpecInfoTool**

```java
package org.mcp.tlaplus.tools;

import org.mcp.tlaplus.config.ServerConfig;
import org.mcp.tlaplus.util.JsonHelper;
import org.mcp.tlaplus.util.SpecResolver;
import org.mcp.tlaplus.util.TlcRunner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SpecInfoTool {

    private static final Pattern MODULE_PATTERN = Pattern.compile("-{4,}\\s*MODULE\\s+(\\w+)\\s*-{4,}");
    private static final Pattern EXTENDS_PATTERN = Pattern.compile("EXTENDS\\s+(.+)");
    private static final Pattern VARIABLE_PATTERN = Pattern.compile("VARIABLES?\\s+(.+)");
    private static final Pattern CONSTANT_PATTERN = Pattern.compile("CONSTANTS?\\s+(.+)");
    private static final Pattern OPERATOR_PATTERN = Pattern.compile("^(\\w+)(?:\\(.*\\))?\\s*==", Pattern.MULTILINE);

    public static String execute(ServerConfig config, String content, String filePath, Map<String, String> auxiliaryModules) {
        try (SpecResolver resolver = new SpecResolver(config)) {
            Path specFile = resolver.resolveSpec(content, filePath, auxiliaryModules);

            // First, verify it parses
            TlcRunner.Result parseResult = TlcRunner.parseSany(specFile, config.tlcTimeoutSeconds());
            String specContent = Files.readString(specFile);

            Map<String, Object> info = new LinkedHashMap<>();

            // Module name
            Matcher moduleMatcher = MODULE_PATTERN.matcher(specContent);
            if (moduleMatcher.find()) {
                info.put("module", moduleMatcher.group(1));
            }

            // EXTENDS
            Matcher extendsMatcher = EXTENDS_PATTERN.matcher(specContent);
            if (extendsMatcher.find()) {
                List<String> extendsList = Arrays.stream(extendsMatcher.group(1).split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).toList();
                info.put("extends", extendsList);
            } else {
                info.put("extends", List.of());
            }

            // VARIABLES
            Matcher varMatcher = VARIABLE_PATTERN.matcher(specContent);
            if (varMatcher.find()) {
                List<String> vars = Arrays.stream(varMatcher.group(1).split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).toList();
                info.put("variables", vars);
            } else {
                info.put("variables", List.of());
            }

            // CONSTANTS
            Matcher constMatcher = CONSTANT_PATTERN.matcher(specContent);
            if (constMatcher.find()) {
                List<String> consts = Arrays.stream(constMatcher.group(1).split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).toList();
                info.put("constants", consts);
            } else {
                info.put("constants", List.of());
            }

            // Operators
            Matcher opMatcher = OPERATOR_PATTERN.matcher(specContent);
            List<String> operators = new ArrayList<>();
            while (opMatcher.find()) {
                operators.add(opMatcher.group(1));
            }
            info.put("operators", operators);

            // Parse status
            info.put("parseValid", parseResult.exitCode() == 0);
            if (parseResult.exitCode() != 0) {
                info.put("parseErrors", parseResult.stderr().isBlank() ? parseResult.stdout() : parseResult.stderr());
            }

            return JsonHelper.success(info);
        } catch (SecurityException e) {
            return JsonHelper.error("FILE_ACCESS_DENIED", e.getMessage());
        } catch (Exception e) {
            return JsonHelper.error("INTERNAL", e.getMessage());
        }
    }
}
```

**Step 4: Run tests**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.tools.SpecInfoToolTest"`
Expected: PASS

**Step 5: Commit**

```bash
git add src/main/java/org/mcp/tlaplus/tools/SpecInfoTool.java src/test/java/org/mcp/tlaplus/tools/SpecInfoToolTest.java
git commit -m "feat: add SpecInfoTool for spec structure extraction"
```

---

### Task 11: TraceTool — Detailed Error Trace Generation

**Files:**
- Create: `src/main/java/org/mcp/tlaplus/tools/TraceTool.java`
- Test: `src/test/java/org/mcp/tlaplus/tools/TraceToolTest.java`

**Step 1: Write failing test**

```java
package org.mcp.tlaplus.tools;

import org.junit.jupiter.api.Test;
import org.mcp.tlaplus.config.ServerConfig;

import static org.junit.jupiter.api.Assertions.*;

class TraceToolTest {

    private final ServerConfig config = new ServerConfig(false, "stdio", 3000,
        System.getProperty("java.io.tmpdir"), 60, 0);

    @Test
    void generatesTraceForViolation() {
        String spec = """
            ---- MODULE TraceTest ----
            EXTENDS Naturals
            VARIABLE x
            Init == x = 0
            Next == x' = x + 1
            Inv == x < 3
            ====
            """;
        String cfg = "INIT Init\nNEXT Next\nINVARIANT Inv";
        String result = TraceTool.execute(config, spec, null, cfg, null, null);
        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("trace") || result.contains("output"));
    }

    @Test
    void noTraceWhenNoViolation() {
        String spec = """
            ---- MODULE TraceNoErr ----
            EXTENDS Naturals
            VARIABLE x
            Init == x = 0
            Next == x' = IF x < 3 THEN x + 1 ELSE x
            Inv == x >= 0 /\\ x <= 3
            ====
            """;
        String cfg = "INIT Init\nNEXT Next\nINVARIANT Inv";
        String result = TraceTool.execute(config, spec, null, cfg, null, null);
        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("NO_VIOLATION"));
    }
}
```

**Step 2: Run test to verify it fails**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.tools.TraceToolTest"`
Expected: FAIL

**Step 3: Implement TraceTool**

```java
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
            String outcome = mapExitCodeToOutcome(result.exitCode());
            resultMap.put("outcome", outcome);
            resultMap.put("output", result.stdout().trim());

            // Check for dot graph output
            Path dotFile = specFile.getParent().resolve("states.dot");
            if (Files.exists(dotFile)) {
                resultMap.put("dotGraph", Files.readString(dotFile));
            }

            // Extract structured trace from TLC output
            String trace = extractTrace(result.stdout());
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

    private static String mapExitCodeToOutcome(int exitCode) {
        return switch (exitCode) {
            case 0 -> "NO_VIOLATION";
            case -1 -> "TIMEOUT";
            case 10 -> "ASSUMPTION_VIOLATION";
            case 11 -> "DEADLOCK";
            case 12 -> "SAFETY_VIOLATION";
            case 13 -> "LIVENESS_VIOLATION";
            default -> "ERROR";
        };
    }

    private static String extractTrace(String output) {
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
```

**Step 4: Run tests**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.tools.TraceToolTest"`
Expected: PASS

**Step 5: Commit**

```bash
git add src/main/java/org/mcp/tlaplus/tools/TraceTool.java src/test/java/org/mcp/tlaplus/tools/TraceToolTest.java
git commit -m "feat: add TraceTool for detailed error trace generation"
```

---

### Task 12: TlaServer — Wire Up MCP Server with All Tools

**Files:**
- Modify: `src/main/java/org/mcp/tlaplus/TlaServer.java`
- Test: `src/test/java/org/mcp/tlaplus/TlaServerTest.java`

**Step 1: Write failing test**

```java
package org.mcp.tlaplus;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TlaServerTest {

    @Test
    void createsToolSpecifications() {
        // Verify all 6 tools are registered
        var specs = TlaServer.createToolSpecs(
            new org.mcp.tlaplus.config.ServerConfig(false, "stdio", 3000,
                System.getProperty("java.io.tmpdir"), 300, 0)
        );
        assertEquals(6, specs.size());
    }
}
```

**Step 2: Run test to verify it fails**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.TlaServerTest"`
Expected: FAIL

**Step 3: Implement TlaServer**

```java
package org.mcp.tlaplus;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.*;

import org.mcp.tlaplus.config.ServerConfig;
import org.mcp.tlaplus.tools.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class TlaServer {

    @SuppressWarnings("unchecked")
    public static void main(String[] args) {
        ServerConfig config = ServerConfig.resolve(args);

        if ("stdio".equals(config.transport())) {
            startStdio(config);
        } else {
            startHttp(config);
        }
    }

    private static void startStdio(ServerConfig config) {
        var transport = new StdioServerTransportProvider(McpJsonDefaults.getMapper());
        McpSyncServer server = McpServer.sync(transport)
            .serverInfo("mcp-tlaplus", "0.1.0")
            .capabilities(ServerCapabilities.builder().tools(true).build())
            .tools(createToolSpecs(config))
            .build();
        // Server runs until stdin closes
    }

    private static void startHttp(ServerConfig config) {
        try {
            var transportProvider = io.modelcontextprotocol.server.transport
                .HttpServletStreamableServerTransportProvider.builder()
                .mcpEndpoint("/mcp")
                .build();

            McpSyncServer server = McpServer.sync(transportProvider)
                .serverInfo("mcp-tlaplus", "0.1.0")
                .capabilities(ServerCapabilities.builder().tools(true).build())
                .tools(createToolSpecs(config))
                .build();

            // Start embedded Jetty
            var jettyServer = new org.eclipse.jetty.server.Server(config.httpPort());
            var handler = new org.eclipse.jetty.ee10.servlet.ServletContextHandler();
            handler.setContextPath("/");
            handler.addServlet(
                new org.eclipse.jetty.ee10.servlet.ServletHolder(transportProvider), "/mcp/*"
            );
            jettyServer.setHandler(handler);
            jettyServer.start();
            System.err.println("MCP TLA+ Server running on http://localhost:" + config.httpPort() + "/mcp");
            jettyServer.join();
        } catch (Exception e) {
            System.err.println("Failed to start HTTP server: " + e.getMessage());
            System.exit(1);
        }
    }

    public static List<SyncToolSpecification> createToolSpecs(ServerConfig config) {
        List<SyncToolSpecification> specs = new ArrayList<>();

        // tlaplus/parse
        specs.add(new SyncToolSpecification(
            new McpSchema.Tool("tlaplus/parse", "Parse TLA+ Spec",
                "Parse a TLA+ specification with SANY and check for syntax errors",
                specInputSchema(), null, null, null),
            (exchange, request) -> {
                var args = request.arguments();
                String result = ParseTool.execute(config,
                    (String) args.get("content"),
                    (String) args.get("filePath"),
                    (Map<String, String>) args.get("auxiliaryModules"));
                return new CallToolResult(List.of(new TextContent(null, result, null)), false, null, null);
            }
        ));

        // tlaplus/modelcheck
        specs.add(new SyncToolSpecification(
            new McpSchema.Tool("tlaplus/modelcheck", "Model Check TLA+ Spec",
                "Run TLC model checker on a TLA+ specification with a configuration",
                modelCheckInputSchema(), null, null, null),
            (exchange, request) -> {
                var args = request.arguments();
                String result = ModelCheckTool.execute(config,
                    (String) args.get("content"),
                    (String) args.get("filePath"),
                    (String) args.get("config"),
                    (String) args.get("configFilePath"),
                    (Map<String, String>) args.get("auxiliaryModules"));
                return new CallToolResult(List.of(new TextContent(null, result, null)), false, null, null);
            }
        ));

        // tlaplus/pluscal-translate
        specs.add(new SyncToolSpecification(
            new McpSchema.Tool("tlaplus/pluscal-translate", "Translate PlusCal",
                "Translate PlusCal algorithm to TLA+",
                specInputSchema(), null, null, null),
            (exchange, request) -> {
                var args = request.arguments();
                String result = PlusCalTool.execute(config,
                    (String) args.get("content"),
                    (String) args.get("filePath"));
                return new CallToolResult(List.of(new TextContent(null, result, null)), false, null, null);
            }
        ));

        // tlaplus/spec-info
        specs.add(new SyncToolSpecification(
            new McpSchema.Tool("tlaplus/spec-info", "Get Spec Info",
                "Parse a TLA+ spec and return its structure: module name, variables, constants, operators, etc.",
                specInputSchema(), null, null, null),
            (exchange, request) -> {
                var args = request.arguments();
                String result = SpecInfoTool.execute(config,
                    (String) args.get("content"),
                    (String) args.get("filePath"),
                    (Map<String, String>) args.get("auxiliaryModules"));
                return new CallToolResult(List.of(new TextContent(null, result, null)), false, null, null);
            }
        ));

        // tlaplus/eval
        specs.add(new SyncToolSpecification(
            new McpSchema.Tool("tlaplus/eval", "Evaluate TLA+ Expression",
                "Evaluate a constant TLA+ expression and return the result",
                evalInputSchema(), null, null, null),
            (exchange, request) -> {
                var args = request.arguments();
                String result = EvalTool.execute(config, (String) args.get("expression"));
                return new CallToolResult(List.of(new TextContent(null, result, null)), false, null, null);
            }
        ));

        // tlaplus/trace
        specs.add(new SyncToolSpecification(
            new McpSchema.Tool("tlaplus/trace", "Generate Error Trace",
                "Run TLC with trace generation enabled. Returns detailed state trace and dot graph on violations.",
                modelCheckInputSchema(), null, null, null),
            (exchange, request) -> {
                var args = request.arguments();
                String result = TraceTool.execute(config,
                    (String) args.get("content"),
                    (String) args.get("filePath"),
                    (String) args.get("config"),
                    (String) args.get("configFilePath"),
                    (Map<String, String>) args.get("auxiliaryModules"));
                return new CallToolResult(List.of(new TextContent(null, result, null)), false, null, null);
            }
        ));

        return specs;
    }

    private static JsonSchema specInputSchema() {
        return new JsonSchema("object", Map.of(
            "content", Map.of("type", "string", "description", "Inline TLA+ spec content"),
            "filePath", Map.of("type", "string", "description", "Path to TLA+ spec file (requires file access enabled)"),
            "auxiliaryModules", Map.of("type", "object", "description", "Map of module name to content for EXTENDS dependencies",
                "additionalProperties", Map.of("type", "string"))
        ), List.of(), false, null, null);
    }

    private static JsonSchema modelCheckInputSchema() {
        return new JsonSchema("object", Map.of(
            "content", Map.of("type", "string", "description", "Inline TLA+ spec content"),
            "filePath", Map.of("type", "string", "description", "Path to TLA+ spec file"),
            "config", Map.of("type", "string", "description", "Inline TLC config content (INIT, NEXT, INVARIANT, etc.)"),
            "configFilePath", Map.of("type", "string", "description", "Path to TLC config file"),
            "auxiliaryModules", Map.of("type", "object", "description", "Map of module name to content",
                "additionalProperties", Map.of("type", "string"))
        ), List.of(), false, null, null);
    }

    private static JsonSchema evalInputSchema() {
        return new JsonSchema("object", Map.of(
            "expression", Map.of("type", "string", "description", "TLA+ constant expression to evaluate (e.g. '1..5 \\\\union {10}')")
        ), List.of("expression"), false, null, null);
    }
}
```

**Step 4: Run tests**

Run: `nix develop -c gradle test`
Expected: ALL PASS

**Step 5: Commit**

```bash
git add src/main/java/org/mcp/tlaplus/TlaServer.java src/test/java/org/mcp/tlaplus/TlaServerTest.java
git commit -m "feat: wire up MCP server with all 6 TLA+ tools"
```

---

### Task 13: Integration Test — End-to-End STDIO

**Files:**
- Create: `src/test/java/org/mcp/tlaplus/IntegrationTest.java`

**Step 1: Write integration test**

Test the server by building the fat jar and invoking it via STDIO, sending JSON-RPC messages.

```java
package org.mcp.tlaplus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.*;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class IntegrationTest {

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void initializeAndListTools() throws Exception {
        // Start the server as a subprocess
        ProcessBuilder pb = new ProcessBuilder(
            System.getProperty("java.home") + "/bin/java",
            "-cp", System.getProperty("java.class.path"),
            "org.mcp.tlaplus.TlaServer"
        );
        pb.redirectErrorStream(false);
        Process process = pb.start();

        try (var out = new PrintWriter(process.getOutputStream(), true);
             var in = new BufferedReader(new InputStreamReader(process.getInputStream()))) {

            // Send initialize request
            String initRequest = """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"test","version":"1.0"}}}""";
            out.println(initRequest);
            out.flush();

            // Read response (may need to skip empty lines)
            String response = readJsonRpcResponse(in);
            assertNotNull(response);
            assertTrue(response.contains("mcp-tlaplus"));

            // Send initialized notification
            out.println("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
            out.flush();

            // List tools
            out.println("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}");
            out.flush();

            response = readJsonRpcResponse(in);
            assertNotNull(response);
            assertTrue(response.contains("tlaplus/parse"));
            assertTrue(response.contains("tlaplus/modelcheck"));
            assertTrue(response.contains("tlaplus/eval"));
        } finally {
            process.destroyForcibly();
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
}
```

**Step 2: Run integration test**

Run: `nix develop -c gradle test --tests "org.mcp.tlaplus.IntegrationTest"`
Expected: PASS

**Step 3: Commit**

```bash
git add src/test/java/org/mcp/tlaplus/IntegrationTest.java
git commit -m "test: add end-to-end STDIO integration test"
```

---

### Task 14: Distribution — Fat JAR + Run Script

**Files:**
- Modify: `build.gradle` (add shadow/fat jar plugin)
- Create: `bin/mcp-tlaplus` (shell wrapper script)

**Step 1: Add shadow jar plugin to build.gradle**

Add to `build.gradle`:

```groovy
plugins {
    id 'java'
    id 'application'
    id 'com.gradleup.shadow' version '9.0.0-beta11'
}
```

**Step 2: Build fat jar**

Run: `nix develop -c gradle shadowJar`
Expected: `build/libs/mcp-tlaplus-all.jar` created

**Step 3: Create run script**

```bash
#!/usr/bin/env bash
# bin/mcp-tlaplus — launch the MCP TLA+ server
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
JAR="${SCRIPT_DIR}/../build/libs/mcp-tlaplus-all.jar"

if [ ! -f "$JAR" ]; then
    echo "Error: Fat jar not found at $JAR. Run 'gradle shadowJar' first." >&2
    exit 1
fi

# tla2tools.jar must be on classpath
TLA2TOOLS="${TLA2TOOLS_JAR:-${SCRIPT_DIR}/../libs/tla2tools.jar}"
if [ ! -f "$TLA2TOOLS" ]; then
    echo "Error: tla2tools.jar not found. Set TLA2TOOLS_JAR env var." >&2
    exit 1
fi

exec java -cp "$JAR:$TLA2TOOLS" org.mcp.tlaplus.TlaServer "$@"
```

**Step 4: Make executable and test**

Run: `chmod +x bin/mcp-tlaplus && nix develop -c bash -c './bin/mcp-tlaplus --help 2>&1 || true'`
Expected: Server starts (or prints usage)

**Step 5: Commit**

```bash
git add build.gradle bin/mcp-tlaplus
git commit -m "feat: add shadow jar build and run script"
```

---

### Task 15: Documentation — Claude Code MCP Config

**Files:**
- Create: `docs/claude-code-config.json` (example MCP server config for Claude Code)

**Step 1: Create example config**

```json
{
  "mcpServers": {
    "tlaplus": {
      "command": "/path/to/mcp-tlaplus/bin/mcp-tlaplus",
      "args": ["--allow-file-access=true"],
      "env": {
        "TLA2TOOLS_JAR": "/path/to/tla2tools.jar"
      }
    }
  }
}
```

**Step 2: Commit**

```bash
git add docs/claude-code-config.json
git commit -m "docs: add example Claude Code MCP server config"
```

---

## Summary

| Task | Component | Description |
|------|-----------|-------------|
| 1 | Scaffolding | Nix flake + Gradle build + minimal stub |
| 2 | ServerConfig | CLI args, env vars, validation |
| 3 | SpecResolver | Temp file management, file access control |
| 4 | TlcRunner | Subprocess-based TLC/SANY execution |
| 5 | ParseTool | SANY syntax checking tool |
| 6 | JsonHelper | Shared JSON utilities |
| 7 | ModelCheckTool | TLC model checking tool |
| 8 | PlusCalTool | PlusCal translation tool |
| 9 | EvalTool | Expression evaluation tool |
| 10 | SpecInfoTool | Spec structure extraction tool |
| 11 | TraceTool | Error trace generation tool |
| 12 | TlaServer | Wire up MCP server with all tools |
| 13 | Integration | End-to-end STDIO test |
| 14 | Distribution | Fat JAR + run script |
| 15 | Documentation | Claude Code MCP config example |
