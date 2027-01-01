package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.permissions.SdkPermissionPolicyContract;
import dev.turboism.sdk.permission.PermissionIds;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

final class PythonSdkStaticPermissionManifestContractTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern TYPE_TOKEN_PATTERN = Pattern.compile("[A-Z][A-Za-z0-9_]*(?:\\.[A-Z][A-Za-z0-9_]*)*");

    @Test
    void everyPrivilegedStaticMethodAndConstructorInPythonContractIsDeclaredInStaticPermissionManifest()
            throws Exception {
        final Path contractPath = resolveRepoFile("sdk/api-contracts/python-current.json");
        final Path manifestPath = resolveRepoFile("scripts/python-sdk-static-permission-manifest.json");

        final JsonNode contractRoot = JSON.readTree(contractPath.toFile());
        final JsonNode manifestRoot = JSON.readTree(manifestPath.toFile());

        final ValidationResult result = validateContractAgainstManifest(
                contractRoot, manifestRoot, unprivilegedSdkObjectNamesFromPolicy(), collectKnownPermissionIds());

        assertTrue(
                result.invalidManifestEntries().isEmpty(),
                "Invalid static permission manifest entries:\n" + String.join("\n", result.invalidManifestEntries()));

        assertTrue(
                result.unregistered().isEmpty(),
                "Privileged static methods or constructors in python-current.json missing from "
                        + "scripts/python-sdk-static-permission-manifest.json:\n"
                        + String.join("\n", result.unregistered()));
    }

    @Test
    void validatorDetectsUnregisteredPrivilegedConstructorAndStaleConstructorEntries() throws Exception {
        final Path contractPath = resolveRepoFile("sdk/api-contracts/python-current.json");
        final JsonNode contractRoot = JSON.readTree(contractPath.toFile());
        final Set<String> unprivilegedNames = unprivilegedSdkObjectNamesFromPolicy();
        final Set<String> knownPermissionIds = collectKnownPermissionIds();

        final JsonNode emptyManifest = JSON.readTree("{\"schemaVersion\":1,\"entries\":[]}");
        final ValidationResult missingResult =
                validateContractAgainstManifest(contractRoot, emptyManifest, unprivilegedNames, knownPermissionIds);
        assertTrue(
                missingResult.unregistered().stream()
                        .anyMatch(s -> s.startsWith("dev.turboism.sdk.config.PluginConfigStore#<init>/6")),
                "Expected unregistered PluginConfigStore#<init>/6 to be reported, got: "
                        + missingResult.unregistered());
        assertTrue(
                missingResult.unregistered().stream()
                        .anyMatch(s -> s.startsWith("dev.turboism.sdk.cubism.event.DeformerLockEvent$Before#<init>/3")),
                "Expected unregistered DeformerLockEvent$Before#<init>/3 to be reported, got: "
                        + missingResult.unregistered());

        final JsonNode staleCtorManifest = JSON.readTree("""
                {
                  "schemaVersion": 1,
                  "entries": [
                    {
                      "owner": "dev/turboism/sdk/config/PluginConfigStore",
                      "method": "<init>",
                      "argCount": 99,
                      "requiredAnyPermissions": ["turboism.config.plugin.read"],
                      "readOnly": true
                    }
                  ]
                }
                """);
        final ValidationResult staleResult =
                validateContractAgainstManifest(contractRoot, staleCtorManifest, unprivilegedNames, knownPermissionIds);
        assertTrue(
                staleResult.invalidManifestEntries().stream().anyMatch(s -> s.contains("PluginConfigStore#<init>")),
                "Expected stale PluginConfigStore#<init>/99 to be reported, got: "
                        + staleResult.invalidManifestEntries());
    }

    private record ValidationResult(List<String> invalidManifestEntries, List<String> unregistered) {}

    private static Set<String> unprivilegedSdkObjectNamesFromPolicy() {
        return SdkPermissionPolicyContract.loadDefault().unprivilegedStaticParamTypes().stream()
                .map(PythonSdkStaticPermissionManifestContractTest::contractSimpleName)
                .collect(Collectors.toUnmodifiableSet());
    }

    private static String contractSimpleName(final Class<?> type) {
        final String fullName = type.getName();
        final String pkgName = type.getPackageName();
        final String withoutPkg = pkgName.isEmpty() ? fullName : fullName.substring(pkgName.length() + 1);
        return withoutPkg.replace('$', '.');
    }

    private static ValidationResult validateContractAgainstManifest(
            final JsonNode contractRoot,
            final JsonNode manifestRoot,
            final Set<String> unprivilegedSdkObjectNames,
            final Set<String> knownPermissionIds) {
        final JsonNode modules = contractRoot.path("modules");

        final Set<String> nonValueSdkObjectNames = new HashSet<>();
        final Iterator<Map.Entry<String, JsonNode>> modIter = modules.fields();
        while (modIter.hasNext()) {
            final Map.Entry<String, JsonNode> modEntry = modIter.next();
            if ("turboism._runtime".equals(modEntry.getKey())) {
                continue;
            }
            final JsonNode mod = modEntry.getValue();
            final Iterator<Map.Entry<String, JsonNode>> clsIter =
                    mod.path("classes").fields();
            while (clsIter.hasNext()) {
                final Map.Entry<String, JsonNode> clsEntry = clsIter.next();
                final JsonNode clsNode = clsEntry.getValue();
                final boolean isDataclass = clsNode.path("is_dataclass").asBoolean(false);
                boolean isRecordOrEnum = isDataclass;
                for (final JsonNode base : clsNode.path("bases")) {
                    final String b = base.asText("");
                    if ("SdkRecord".equals(b) || "SdkEnum".equals(b)) {
                        isRecordOrEnum = true;
                        break;
                    }
                }
                if (!isRecordOrEnum) {
                    nonValueSdkObjectNames.add(clsEntry.getKey());
                }
            }
        }

        final Set<String> manifestOwnerMethods = new HashSet<>();
        final Set<String> manifestOwnerMethodArities = new HashSet<>();
        final List<String> invalidManifestEntries = new ArrayList<>();

        for (final JsonNode entry : manifestRoot.path("entries")) {
            final String ownerInternal = entry.path("owner").asText("");
            final String ownerBinary = ownerInternal.replace('/', '.');
            final String methodName = entry.path("method").asText("");
            final boolean hasArity = entry.hasNonNull("argCount");
            final int argCount = hasArity ? entry.path("argCount").asInt(-1) : -1;

            if (hasArity) {
                manifestOwnerMethodArities.add(ownerBinary + "#" + methodName + "/" + argCount);
            } else {
                manifestOwnerMethods.add(ownerBinary + "#" + methodName);
            }

            for (final JsonNode perm : entry.path("requiredAllPermissions")) {
                if (!knownPermissionIds.contains(perm.asText())) {
                    invalidManifestEntries.add(
                            "Unknown permission ID " + perm.asText() + " in " + ownerBinary + "#" + methodName);
                }
            }
            for (final JsonNode perm : entry.path("requiredAnyPermissions")) {
                if (!knownPermissionIds.contains(perm.asText())) {
                    invalidManifestEntries.add(
                            "Unknown permission ID " + perm.asText() + " in " + ownerBinary + "#" + methodName);
                }
            }

            final Class<?> ownerClass;
            try {
                ownerClass = Class.forName(ownerBinary);
            } catch (ClassNotFoundException missing) {
                invalidManifestEntries.add(
                        "Stale static permission manifest entry (missing class): " + ownerBinary + "#" + methodName);
                continue;
            }
            boolean matchedJavaMember = false;
            if ("<init>".equals(methodName)) {
                for (final Constructor<?> ctor : ownerClass.getConstructors()) {
                    if (!hasArity || ctor.getParameterCount() == argCount) {
                        matchedJavaMember = true;
                        break;
                    }
                }
            } else {
                for (final Method m : ownerClass.getMethods()) {
                    if (Modifier.isStatic(m.getModifiers())
                            && m.getName().equals(methodName)
                            && (!hasArity || m.getParameterCount() == argCount)) {
                        matchedJavaMember = true;
                        break;
                    }
                }
            }
            if (!matchedJavaMember) {
                invalidManifestEntries.add("Stale static permission manifest entry: " + ownerBinary + "#" + methodName);
            }
        }

        final List<String> unregistered = new ArrayList<>();
        final Iterator<Map.Entry<String, JsonNode>> checkModIter = modules.fields();
        while (checkModIter.hasNext()) {
            final Map.Entry<String, JsonNode> modEntry = checkModIter.next();
            final String pyModule = modEntry.getKey();
            if ("turboism._runtime".equals(pyModule)) {
                continue;
            }
            final String javaPkg = pyModule.replaceFirst("^turboism", "dev.turboism.sdk");
            final Iterator<Map.Entry<String, JsonNode>> clsIter =
                    modEntry.getValue().path("classes").fields();
            while (clsIter.hasNext()) {
                final Map.Entry<String, JsonNode> clsEntry = clsIter.next();
                final String clsName = clsEntry.getKey();
                final String ownerBinary = javaPkg + "." + clsName.replace('.', '$');
                final Iterator<Map.Entry<String, JsonNode>> mIter =
                        clsEntry.getValue().path("methods").fields();
                while (mIter.hasNext()) {
                    final Map.Entry<String, JsonNode> mEntry = mIter.next();
                    final String pyMethod = mEntry.getKey();
                    final boolean isCtor = "__init__".equals(pyMethod);
                    final String javaMethod = isCtor ? "<init>" : snakeToCamel(pyMethod);
                    for (final JsonNode overload : mEntry.getValue()) {
                        if (!isCtor
                                && !"staticmethod".equals(overload.path("kind").asText())) {
                            continue;
                        }
                        final JsonNode params = overload.path("params");
                        final List<String> privilegedTokens = new ArrayList<>();
                        for (final JsonNode param : params) {
                            final String ann = param.path("annotation").asText("");
                            final Matcher matcher = TYPE_TOKEN_PATTERN.matcher(ann);
                            while (matcher.find()) {
                                final String token = matcher.group();
                                if (nonValueSdkObjectNames.contains(token)
                                        && !unprivilegedSdkObjectNames.contains(token)) {
                                    privilegedTokens.add(token);
                                }
                            }
                        }
                        if (!privilegedTokens.isEmpty()) {
                            final int arity = params.size();
                            final boolean registered = manifestOwnerMethods.contains(ownerBinary + "#" + javaMethod)
                                    || manifestOwnerMethodArities.contains(
                                            ownerBinary + "#" + javaMethod + "/" + arity);
                            if (!registered) {
                                unregistered.add(ownerBinary
                                        + "#"
                                        + javaMethod
                                        + "/"
                                        + arity
                                        + " (privileged params: "
                                        + privilegedTokens
                                        + ")");
                            }
                        }
                    }
                }
            }
        }

        return new ValidationResult(invalidManifestEntries, unregistered);
    }

    @Test
    void generatedDispatcherExposesOwnerBinaryNameAndStaticCallMetadata() {
        final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;
        final Map<String, Integer> found = new HashMap<>();
        for (int id = 0; ; id++) {
            final String member = dispatcher.memberName(id);
            if (member.isEmpty()) {
                break;
            }
            final String owner = dispatcher.ownerBinaryName(id);
            assertFalse(owner.isEmpty(), "ownerBinaryName must be populated for methodId " + id);
            if ("dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine".equals(owner)
                    && "evaluate".equals(member)) {
                assertTrue(dispatcher.isStaticCall(id), "RuntimeExportPreflightEngine.evaluate must be static");
                found.put("preflight.evaluate", id);
            }
            if ("dev.turboism.sdk.cubism.CubismFacade".equals(owner) && "model".equals(member)) {
                assertFalse(dispatcher.isStaticCall(id), "CubismFacade.model must not be static");
                found.put("cubism.model", id);
            }
        }
        assertTrue(found.containsKey("preflight.evaluate"), "Expected RuntimeExportPreflightEngine.evaluate in table");
        assertTrue(found.containsKey("cubism.model"), "Expected CubismFacade.model in table");
        assertFalse(dispatcher.isStaticCall(-1));
        assertTrue(dispatcher.ownerBinaryName(-1).isEmpty());
    }

    private static Path resolveRepoFile(final String relativePath) {
        Path path = Path.of(relativePath);
        if (!Files.isRegularFile(path)) {
            path = Path.of("../" + relativePath);
        }
        assertTrue(Files.isRegularFile(path), "Expected repo file at " + path.toAbsolutePath());
        return path;
    }

    private static Set<String> collectKnownPermissionIds() throws Exception {
        final Set<String> ids = new HashSet<>();
        for (final Field field : PermissionIds.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
                ids.add((String) field.get(null));
            }
        }
        return ids;
    }

    private static String snakeToCamel(final String snake) {
        final StringBuilder sb = new StringBuilder(snake.length());
        boolean upperNext = false;
        for (int i = 0; i < snake.length(); i++) {
            final char c = snake.charAt(i);
            if (c == '_') {
                upperNext = true;
            } else if (upperNext) {
                sb.append(Character.toUpperCase(c));
                upperNext = false;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
