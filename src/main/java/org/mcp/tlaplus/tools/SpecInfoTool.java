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
            TlcRunner.Result parseResult = TlcRunner.parseSany(specFile, config.tlcTimeoutSeconds());
            String specContent = Files.readString(specFile);

            Map<String, Object> info = new LinkedHashMap<>();

            Matcher moduleMatcher = MODULE_PATTERN.matcher(specContent);
            if (moduleMatcher.find()) info.put("module", moduleMatcher.group(1));

            Matcher extendsMatcher = EXTENDS_PATTERN.matcher(specContent);
            if (extendsMatcher.find()) {
                info.put("extends", Arrays.stream(extendsMatcher.group(1).split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).toList());
            } else { info.put("extends", List.of()); }

            Matcher varMatcher = VARIABLE_PATTERN.matcher(specContent);
            if (varMatcher.find()) {
                info.put("variables", Arrays.stream(varMatcher.group(1).split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).toList());
            } else { info.put("variables", List.of()); }

            Matcher constMatcher = CONSTANT_PATTERN.matcher(specContent);
            if (constMatcher.find()) {
                info.put("constants", Arrays.stream(constMatcher.group(1).split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).toList());
            } else { info.put("constants", List.of()); }

            Matcher opMatcher = OPERATOR_PATTERN.matcher(specContent);
            List<String> operators = new ArrayList<>();
            while (opMatcher.find()) operators.add(opMatcher.group(1));
            info.put("operators", operators);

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
