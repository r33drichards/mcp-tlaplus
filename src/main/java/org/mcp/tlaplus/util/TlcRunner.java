package org.mcp.tlaplus.util;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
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
            "-config", cfgFile.toAbsolutePath().toString()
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

    private static Result execute(List<String> command, Path workDir, int timeoutSeconds) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workDir.toFile());
        pb.redirectErrorStream(false);

        Process process = pb.start();

        var stdoutFuture = new CompletableFuture<String>();
        var stderrFuture = new CompletableFuture<String>();

        Thread.ofVirtual().start(() -> {
            try (var stream = process.getInputStream()) {
                stdoutFuture.complete(new String(stream.readAllBytes()));
            } catch (IOException e) { stdoutFuture.complete(""); }
        });
        Thread.ofVirtual().start(() -> {
            try (var stream = process.getErrorStream()) {
                stderrFuture.complete(new String(stream.readAllBytes()));
            } catch (IOException e) { stderrFuture.complete(""); }
        });

        boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            return new Result(-1, stdoutFuture.getNow(""), "TIMEOUT: exceeded " + timeoutSeconds + " seconds");
        }

        return new Result(process.exitValue(), stdoutFuture.join(), stderrFuture.join());
    }
}
