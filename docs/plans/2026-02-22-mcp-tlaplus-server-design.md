# MCP Server for TLA+ — Design

## Overview

A Java MCP server that exposes TLA+ tooling (TLC model checker, SANY parser, PlusCal translator) as MCP tools. Uses `tla2tools.jar` directly on the classpath for native API access — no subprocess overhead.

## Project Structure

```
mcp-tlaplus/
├── build.gradle
├── settings.gradle
├── flake.nix                    # Nix flake for JDK + tla2tools.jar
├── src/main/java/org/mcp/tlaplus/
│   ├── TlaServer.java           # Entry point, server setup
│   ├── config/
│   │   └── ServerConfig.java    # Configuration
│   ├── tools/
│   │   ├── ParseTool.java       # SANY syntax check
│   │   ├── ModelCheckTool.java  # TLC model checking
│   │   ├── PlusCalTool.java     # PlusCal translation
│   │   ├── SpecInfoTool.java    # Spec structure extraction
│   │   ├── EvalTool.java        # Expression evaluation
│   │   └── TraceTool.java       # Error trace generation
│   └── util/
│       ├── SpecResolver.java    # Handles file-path vs inline content
│       └── TlcRunner.java       # Shared TLC/SANY invocation logic
└── src/test/java/org/mcp/tlaplus/
    └── ...
```

**Build:** Gradle with Java MCP SDK BOM (`io.modelcontextprotocol.sdk:mcp-bom:0.12.1`). Core `mcp` module provides STDIO and Streamable-HTTP transports without Spring.

**Dependency:** `tla2tools.jar` on the classpath, managed via Nix.

## Configuration

```java
public class ServerConfig {
    boolean allowFileAccess;    // false = content-only mode
    String transport;           // "stdio" or "http"
    int httpPort;               // default 3000
    String tempDir;             // where to write inline specs
    int tlcTimeoutSeconds;      // max TLC runtime (default: 300)
    int tlcWorkers;             // TLC worker threads (default: auto)
}
```

Set via environment variables (`MCP_TLAPLUS_ALLOW_FILE_ACCESS`, `MCP_TLAPLUS_TRANSPORT`, etc.) or CLI args. Defaults: file access OFF, transport STDIO, 5-minute TLC timeout.

When `allowFileAccess=false`: only inline `content` parameter is accepted, file paths are rejected with a clear error.

## Tools

### `tlaplus/parse`
Run SANY parser. Returns syntax errors or valid confirmation with list of parsed modules.

### `tlaplus/modelcheck`
Run TLC model checker. Requires spec + config (invariants, properties, constants). Config can be inline or file path. Returns outcome, state counts, and counterexample trace on violation.

### `tlaplus/pluscal-translate`
Translate PlusCal algorithm to TLA+. Returns the full translated spec.

### `tlaplus/spec-info`
Parse with SANY, walk AST. Returns structured JSON: module name, EXTENDS, VARIABLES, CONSTANTS, operator names + signatures, invariants, temporal properties.

### `tlaplus/eval`
Evaluate a TLA+ constant expression using TLC. Returns the computed value as a string.

### `tlaplus/trace`
Run TLC with `-generateSpecTE` and `-dump dot,actionlabels`. Returns structured trace data: sequence of states with variable assignments and actions, plus dot graph.

## SpecResolver & Temp File Management

- `content` provided: write to temp file named after module header (or UUID fallback), return path
- `filePath` provided + `allowFileAccess=true`: validate path exists, return directly
- `filePath` provided + `allowFileAccess=false`: return error
- Optional `auxiliaryModules` map (`moduleName -> content`) for multi-module inline specs using `EXTENDS`
- Each invocation gets a fresh temp subdirectory, cleaned up via try-finally

Example modelcheck input:
```json
{
  "content": "---- MODULE Transfer ----\nEXTENDS Naturals\n...\n====",
  "config": "INIT Init\nNEXT Next\nINVARIANT NoOverdraft",
  "auxiliaryModules": {
    "Helpers": "---- MODULE Helpers ----\n...\n===="
  }
}
```

## TLC/SANY Integration

**Direct API calls, not subprocesses.**

- **SANY:** `tla2sany.SANY.frontEndMain()` — capture `ModuleNode` from `SpecObj`, walk semantic tree for spec-info, redirect output streams for error capture.
- **TLC:** `tlc2.TLC` instance via `handleParameters()`. Runs in sandboxed thread with timeout. Parse exit codes (0=success, 12=safety violation, 13=liveness). Extract traces from output.
- **PlusCal:** `pcal.trans.main()` — modifies file in-place, read back after translation.
- **Eval:** Write tiny spec with `ASSUME PrintT(expr)`, run TLC, capture output.
- **Thread safety:** Each invocation gets own TLC/SANY instance. Serialize model-check invocations via lock if TLC statics cause issues. Fallback: forked classloader for isolation.

## Error Handling & Response Format

Consistent JSON structure for all tools:

```json
{
  "success": true,
  "result": { ... }
}
```

```json
{
  "success": false,
  "error": {
    "type": "SYNTAX_ERROR|CONFIG_ERROR|TIMEOUT|FILE_ACCESS_DENIED|INTERNAL",
    "message": "human-readable description",
    "details": [ ... ]
  }
}
```

Tool-specific result shapes:

- **parse:** `{ "valid": true, "modules": ["Transfer", "Naturals"] }`
- **modelcheck:** `{ "outcome": "NO_VIOLATION|SAFETY_VIOLATION|LIVENESS_VIOLATION|DEADLOCK", "statesFound": 142, "distinctStates": 38, "trace": [...] }`
- **pluscal-translate:** `{ "translatedSpec": "---- MODULE ... ====" }`
- **spec-info:** `{ "module": "Transfer", "extends": [...], "variables": [...], "constants": [...], "operators": [...], "invariants": [...], "properties": [...] }`
- **eval:** `{ "value": "{1, 2, 3, 4, 5, 10}" }`
- **trace:** `{ "trace": [{ "state": 1, "action": "Init", "variables": {"x": 0} }, ...], "dotGraph": "digraph { ... }" }`

## Transports

- **STDIO:** Default. Standard for local MCP servers launched as subprocesses.
- **Streamable-HTTP:** Configurable via `--transport=http --http-port=3000`. For remote/shared deployments.

Both provided by the core `mcp` module — no Spring dependency needed.
