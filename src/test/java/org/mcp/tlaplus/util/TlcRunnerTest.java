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
