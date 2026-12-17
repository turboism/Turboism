package dev.turboism.config;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.schema.SchemaValidationError;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class RuntimeConfigValidatorTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SOURCE = "test.json";

    private final RuntimeConfigValidator validator = new RuntimeConfigValidator();

    private ObjectNode base() {
        final ObjectNode root = JSON.createObjectNode();
        root.put(RuntimeConfigKeys.FORMAT_FIELD, RuntimeConfigKeys.FORMAT);
        root.put(RuntimeConfigKeys.SCHEMA_VERSION_FIELD, 1);
        root.put(RuntimeConfigKeys.WORKTREE_ID, "validator-test");
        root.putArray(RuntimeConfigKeys.PLUGIN_DIRS).add("plugins");
        root.put(RuntimeConfigKeys.LOG_LEVEL, "INFO");
        root.put(RuntimeConfigKeys.MAX_LOG_STORAGE_MIB, 100);
        root.put(RuntimeConfigKeys.SAFE_MODE, false);
        final ObjectNode hooks = root.putObject(RuntimeConfigKeys.HOOKS);
        hooks.putArray(RuntimeConfigKeys.DISABLED_IDS);
        hooks.putArray(RuntimeConfigKeys.DENYLISTED_CLASSES);
        return root;
    }

    /** Builds a valid document and applies one mutation to it. */
    private ObjectNode document(final Consumer<ObjectNode> mutation) {
        final ObjectNode root = base();
        mutation.accept(root);
        return root;
    }

    private List<String> codes(final ObjectNode root) {
        return validator.validate(root, SOURCE).stream()
                .map(SchemaValidationError::code)
                .toList();
    }

    private void assertAccepted(final Consumer<ObjectNode> mutation) {
        assertTrue(validator.validate(document(mutation), SOURCE).isEmpty());
    }

    private void assertRejected(final Consumer<ObjectNode> mutation, final String code) {
        assertTrue(codes(document(mutation)).contains(code), code);
    }

    /** Writes one raw JSON scalar with the Java type that the case under test must exercise. */
    private static void putScalar(final ObjectNode node, final String field, final Object value) {
        if (value instanceof Integer integer) {
            node.put(field, integer);
        } else if (value instanceof String text) {
            node.put(field, text);
        } else if (value instanceof Boolean flag) {
            node.put(field, flag);
        } else {
            throw new IllegalArgumentException("Unsupported scalar: " + value);
        }
    }

    @Test
    void acceptsSeparateExportSaveDirectoryFlag() {
        assertAccepted(root -> root.withObject(RuntimeConfigKeys.HOOKS)
                .withObject(RuntimeConfigKeys.STARTUP)
                .put(RuntimeConfigKeys.SEPARATE_EXPORT_SAVE_DIRECTORY, true));
    }

    @Test
    void acceptsOptionalUseTextIconBoolean() {
        assertAccepted(root -> root.put(RuntimeConfigKeys.USE_TEXT_ICON, true));
    }

    @Test
    void acceptsOptionalReduceAutoBackupBoolean() {
        assertAccepted(root -> root.put(RuntimeConfigKeys.REDUCE_AUTO_BACKUP, true));
    }

    @Test
    void acceptsGuidePreferenceAndRejectsUnknownOrNonBooleanValues() {
        assertAccepted(root -> root.withObject(RuntimeConfigKeys.GUIDE).put(RuntimeConfigKeys.SHOW_ON_STARTUP, false));
        assertRejected(
                root -> root.withObject(RuntimeConfigKeys.GUIDE).put(RuntimeConfigKeys.SHOW_ON_STARTUP, "false"),
                "RUNTIME_CONFIG_BAD_TYPE");
        assertRejected(
                root -> root.withObject(RuntimeConfigKeys.GUIDE).put("mystery", true), "RUNTIME_CONFIG_UNKNOWN_FIELD");
    }

    @Test
    void acceptsEdgeIndexBooleansAndRejectsNonBooleanValues() {
        for (final boolean value : new boolean[] {false, true}) {
            final ObjectNode accepted = document(root -> root.put("meshTriangulationEdgeIndex", value));
            assertTrue(validator.validate(accepted, SOURCE).isEmpty());
            assertTrue(validator.validateForRead(accepted, SOURCE).isEmpty());
        }
        assertRejected(root -> root.put("meshTriangulationEdgeIndex", "false"), "RUNTIME_CONFIG_BAD_TYPE");
    }

    @Test
    void acceptsCubismJvmLauncherSelection() {
        assertAccepted(
                root -> root.withObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.CUBISM_JVM, "graalvm"));
    }

    @Test
    void acceptsOptionalCustomGraalVmPath() {
        assertAccepted(root -> root.withObject(RuntimeConfigKeys.LAUNCHER)
                .put(RuntimeConfigKeys.GRAAL_VM_PATH, "C:\\Program Files\\GraalVM\\bin\\java.exe"));
    }

    @Test
    void rejectsBlankOrNonTextCustomGraalVmPath() {
        assertRejected(
                root -> root.withObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.GRAAL_VM_PATH, "  "),
                "RUNTIME_CONFIG_BAD_GRAALVM_PATH");
        assertRejected(
                root -> root.withObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.GRAAL_VM_PATH, 42),
                "RUNTIME_CONFIG_BAD_GRAALVM_PATH");
    }

    @Test
    void rejectsUnknownCubismJvmLauncherSelection() {
        assertRejected(
                root -> root.withObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.CUBISM_JVM, "other"),
                "RUNTIME_CONFIG_BAD_CUBISM_JVM");
    }

    @Test
    void rejectsNonBooleanZgcLauncherFlag() {
        assertRejected(
                root -> root.withObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.ZGC, "yes"),
                "RUNTIME_CONFIG_BAD_ZGC");
        assertAccepted(root -> root.withObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.ZGC, true));
    }

    @Test
    void validatesGcLauncherChoice() {
        for (final String gc : new String[] {"g1", "zgc", "shenandoah"}) {
            assertAccepted(root -> root.withObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.GC, gc));
        }
        assertRejected(
                root -> root.withObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.GC, "serial"),
                "RUNTIME_CONFIG_BAD_GC");
        assertRejected(
                root -> root.withObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.GC, 42),
                "RUNTIME_CONFIG_BAD_GC");
        for (final Object gc : new Object[] {"serial", 42}) {
            final ObjectNode root = document(
                    candidate -> putScalar(candidate.withObject(RuntimeConfigKeys.LAUNCHER), RuntimeConfigKeys.GC, gc));
            assertTrue(validator.validateForRead(root, SOURCE).isEmpty(), String.valueOf(gc));
        }
    }

    @Test
    void acceptsEverySupportedMemoryProfile() {
        for (final String profile : new String[] {"system", "balanced4g", "balanced4gFastSoft"}) {
            final ObjectNode root = document(candidate ->
                    candidate.withObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.MEMORY_PROFILE, profile));
            assertTrue(validator.validate(root, SOURCE).isEmpty(), profile);
        }
    }

    @Test
    void rejectsUnsupportedOrNonTextualMemoryProfileOnWrite() {
        assertRejected(
                root -> root.withObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.MEMORY_PROFILE, "extreme16g"),
                "RUNTIME_CONFIG_BAD_MEMORY_PROFILE");
        assertRejected(
                root -> root.withObject(RuntimeConfigKeys.LAUNCHER).put(RuntimeConfigKeys.MEMORY_PROFILE, 42),
                "RUNTIME_CONFIG_BAD_MEMORY_PROFILE");
    }

    @Test
    void toleratesUnsupportedMemoryProfileOnRead() {
        for (final Object profile : new Object[] {"extreme16g", 42}) {
            final ObjectNode root = document(candidate -> putScalar(
                    candidate.withObject(RuntimeConfigKeys.LAUNCHER), RuntimeConfigKeys.MEMORY_PROFILE, profile));
            assertTrue(validator.validateForRead(root, SOURCE).isEmpty(), String.valueOf(profile));
        }
    }

    @Test
    void rejectsNonBooleanOptimizationLauncherFlags() {
        final ObjectNode invalid = document(root -> {
            root.withObject(RuntimeConfigKeys.LAUNCHER).put("modelUpdateSkip", "no");
            root.withObject(RuntimeConfigKeys.LAUNCHER).put("incrementalUpdate", 1);
            root.withObject(RuntimeConfigKeys.LAUNCHER).put("meshInterpolation", "invalid");
        });
        assertTrue(codes(invalid).contains("RUNTIME_CONFIG_BAD_LAUNCHER_BOOLEAN"));

        final ObjectNode valid = document(root -> {
            root.withObject(RuntimeConfigKeys.LAUNCHER).put("modelUpdateSkip", false);
            root.withObject(RuntimeConfigKeys.LAUNCHER).put("incrementalUpdate", true);
            root.withObject(RuntimeConfigKeys.LAUNCHER).put("meshInterpolation", false);
        });
        assertTrue(codes(valid).isEmpty());
    }

    @Test
    void rejectsUnknownStartupField() {
        assertRejected(
                root -> root.withObject(RuntimeConfigKeys.HOOKS)
                        .withObject(RuntimeConfigKeys.STARTUP)
                        .put("unknownStartupFlag", true),
                "RUNTIME_CONFIG_UNKNOWN_FIELD");
    }

    @Test
    void rejectsFileChooserHistorySectionAsUnknownField() {
        assertRejected(
                root -> root.putObject("fileChooserHistory").put("exportRecentDirectory", "C:/exports"),
                "RUNTIME_CONFIG_UNKNOWN_FIELD");
    }

    @Test
    void acceptsAbsentSections() {
        assertTrue(validator.validate(base(), SOURCE).isEmpty());
    }

    @Test
    void rejectsUnknownTopLevelField() {
        assertRejected(root -> root.put("mysteryField", 1), "RUNTIME_CONFIG_UNKNOWN_FIELD");
    }

    @Test
    void rejectsSeparateExportFlagOfWrongType() {
        assertRejected(
                root -> root.withObject(RuntimeConfigKeys.HOOKS)
                        .withObject(RuntimeConfigKeys.STARTUP)
                        .put(RuntimeConfigKeys.SEPARATE_EXPORT_SAVE_DIRECTORY, "yes"),
                "RUNTIME_CONFIG_BAD_TYPE");
    }

    @Test
    void rejectsUseTextIconOfWrongType() {
        assertRejected(root -> root.put(RuntimeConfigKeys.USE_TEXT_ICON, "yes"), "RUNTIME_CONFIG_BAD_TYPE");
    }

    @Test
    void rejectsReduceAutoBackupOfWrongType() {
        assertRejected(root -> root.put(RuntimeConfigKeys.REDUCE_AUTO_BACKUP, "yes"), "RUNTIME_CONFIG_BAD_TYPE");
    }

    @Test
    void rejectsPluginDirectoriesThatAreNotStringArrays() {
        assertRejected(root -> root.put(RuntimeConfigKeys.PLUGIN_DIRS, "plugins"), "RUNTIME_CONFIG_BAD_TYPE");
        assertRejected(root -> root.putArray(RuntimeConfigKeys.PLUGIN_DIRS).add(42), "RUNTIME_CONFIG_BAD_TYPE");
    }

    @Test
    void acceptsPositiveOptimizationDefaultsVersionAndRejectsInvalidValues() {
        for (final int version : new int[] {1, PerformanceSettingsConfig.CURRENT_OPTIMIZATION_DEFAULTS_VERSION, 3}) {
            final ObjectNode accepted =
                    document(root -> root.put(RuntimeConfigKeys.OPTIMIZATION_DEFAULTS_VERSION_FIELD, version));
            assertTrue(validator.validate(accepted, SOURCE).isEmpty(), "write version=" + version);
            assertTrue(validator.validateForRead(accepted, SOURCE).isEmpty(), "read version=" + version);
        }

        for (final Object invalidVersion : new Object[] {0, -1, "1", true}) {
            final ObjectNode invalid = document(candidate ->
                    putScalar(candidate, RuntimeConfigKeys.OPTIMIZATION_DEFAULTS_VERSION_FIELD, invalidVersion));
            assertTrue(codes(invalid).contains("RUNTIME_CONFIG_BAD_TYPE"), "bad=" + invalidVersion);
        }
    }
}
