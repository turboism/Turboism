package dev.turboism.installer;

import static dev.turboism.installer.ConfigMergeRegressionSupport.HEX64;
import static dev.turboism.installer.ConfigMergeRegressionSupport.check;
import static dev.turboism.installer.ConfigMergeRegressionSupport.deleteTree;
import static dev.turboism.installer.ConfigMergeRegressionSupport.installData;
import static dev.turboism.installer.ConfigMergeRegressionSupport.jsonPath;
import static dev.turboism.installer.ConfigMergeRegressionSupport.listener;
import static dev.turboism.installer.ConfigMergeRegressionSupport.restoreSystemProperty;
import static dev.turboism.installer.ConfigMergeRegressionSupport.seedConfig;
import static dev.turboism.installer.ConfigMergeRegressionSupport.sha256;
import static dev.turboism.installer.ConfigMergeRegressionSupport.sha256Bytes;
import static dev.turboism.installer.ConfigMergeRegressionSupport.validConfig;
import static dev.turboism.installer.ConfigMergeRegressionSupport.validRuntimeConfig;
import static dev.turboism.installer.ConfigMergeRegressionSupport.writePluginJar;

import com.izforge.izpack.api.adaptator.IXMLElement;
import com.izforge.izpack.api.adaptator.impl.XMLElementImpl;
import com.izforge.izpack.api.data.InstallData;
import com.izforge.izpack.api.exception.InstallerException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Regression checks for installer listener policy, EULA, managed state, and retired plugins. */
final class InstallerListenerRegressionSuite {

    private InstallerListenerRegressionSuite() {}

    /** Full on any supported host is admitted and preserves current-schema config. */
    static void platformPolicy() throws Exception {
        final String originalOs = System.getProperty("os.name");
        final String originalArchitecture = System.getProperty("os.arch");
        System.setProperty("os.name", "Windows 11");
        try {
            System.setProperty("os.arch", "amd64");
            final Path fullHome = Files.createTempDirectory("installer-policy-full-");
            final Path fullConfig = fullHome.resolve("config.json");
            try {
                Files.writeString(fullConfig, validConfig("full"), StandardCharsets.UTF_8);
                listener(fullHome, "full").beforePacks(List.of());
                check("Windows x64 Full admits install", true);
                check(
                        "Windows x64 Full preserves current-schema config bytes",
                        validConfig("full").equals(Files.readString(fullConfig, StandardCharsets.UTF_8)));
            } finally {
                deleteTree(fullHome);
            }

            for (String mode : List.of("thin", "lite")) {
                final Path home = Files.createTempDirectory("installer-policy-" + mode + "-");
                final Path config = home.resolve("config.json");
                try {
                    Files.writeString(config, validConfig(mode), StandardCharsets.UTF_8);
                    listener(home, mode).beforePacks(List.of());
                    check("Windows " + mode + " proceeds without platform restrictions", true);
                    check(
                            "Windows " + mode + " preserves current-schema config bytes",
                            validConfig(mode).equals(Files.readString(config, StandardCharsets.UTF_8)));
                } finally {
                    deleteTree(home);
                }
            }
        } finally {
            restoreSystemProperty("os.name", originalOs);
            restoreSystemProperty("os.arch", originalArchitecture);
        }
    }

    /** Installer selection updates only disabledPlugins and retains every other valid user field. */
    static void pluginSelectionUpdatesCurrentConfig() throws Exception {
        Map<String, Object> current = validRuntimeConfig();
        current.put("worktreeId", "user-runtime");
        current.put("pluginDirs", List.of("custom-plugins"));
        current.put("logLevel", "DEBUG");
        current.put("disabledPlugins", List.of("dev.turboism.plugin.alpha", "dev.turboism.plugin.unrelated"));

        List<String> disabled = ConfigMerge.mergeDisabled(
                current,
                Set.of("dev.turboism.plugin.alpha", "dev.turboism.plugin.beta"),
                Set.of("dev.turboism.plugin.alpha"),
                false);
        Map<String, Object> updated = ConfigMerge.applyPolicy(current, disabled);

        check(
                "selection enables a reselected bundled plugin",
                !((List<?>) updated.get("disabledPlugins")).contains("dev.turboism.plugin.alpha"));
        check(
                "selection disables an unchecked bundled plugin",
                ((List<?>) updated.get("disabledPlugins")).contains("dev.turboism.plugin.beta"));
        check(
                "selection preserves unrelated disabled plugins",
                ((List<?>) updated.get("disabledPlugins")).contains("dev.turboism.plugin.unrelated"));
        check(
                "selection preserves user-owned worktree and plugin paths",
                "user-runtime".equals(updated.get("worktreeId"))
                        && List.of("custom-plugins").equals(updated.get("pluginDirs")));
        check(
                "selection preserves unrelated settings",
                "DEBUG".equals(updated.get("logLevel")) && Boolean.TRUE.equals(updated.get("useTextIcon")));
        current.put("reduceAutoBackup", Boolean.TRUE);
        Map<String, Object> preserved = ConfigMerge.applyPolicy(current, disabled);
        check("selection preserves reduceAutoBackup", Boolean.TRUE.equals(preserved.get("reduceAutoBackup")));
        ConfigMerge.validateCurrent(preserved);
        ConfigMerge.validateCurrent(updated);

        Map<String, Object> sameSetDifferentOrder = new LinkedHashMap<>(updated);
        sameSetDifferentOrder.put(
                "disabledPlugins", List.of("dev.turboism.plugin.unrelated", "dev.turboism.plugin.beta"));
        check(
                "selection no-op comparison ignores disabled plugin order",
                ConfigMerge.disabledSelectionMatches(sameSetDifferentOrder, disabled));

        // A default full install selects every bundled plugin, so a persisted acp entry must be
        // removed while an unrelated disabled id survives. The fresh template disables nothing.
        final Map<String, Object> acpDisabled = validRuntimeConfig();
        acpDisabled.put("disabledPlugins", List.of("dev.turboism.plugin.acp", "dev.turboism.plugin.unrelated"));
        final Set<String> defaultBundled = Set.of("dev.turboism.plugin.acp", "dev.turboism.plugin.mcp");
        final List<String> defaultFull = ConfigMerge.mergeDisabled(acpDisabled, defaultBundled, defaultBundled, false);
        check(
                "a default full selection enables the bundled acp plugin",
                !defaultFull.contains("dev.turboism.plugin.acp"));
        check(
                "a default full selection preserves an unrelated disabled plugin",
                defaultFull.contains("dev.turboism.plugin.unrelated"));
        check(
                "the fresh config template disables no plugin",
                !ConfigMerge.loadTemplate().containsKey("disabledPlugins"));

        Path oversizedHome = Files.createTempDirectory("cfg-write-limit-").resolve("new-home");
        Map<String, Object> oversized = validRuntimeConfig();
        oversized.put("diagnostics", Map.of("blob", "x".repeat(65_536)));
        try {
            ConfigMerge.write(oversizedHome, oversized);
            check("oversized updated config is rejected before home creation", false);
        } catch (ConfigMerge.ConfigException expected) {
            check("oversized updated config is rejected before home creation", !Files.exists(oversizedHome));
        } finally {
            deleteTree(oversizedHome.getParent());
        }
    }

    /** The actual listener applies selection and preserves bytes for a semantic no-op. */
    static void listenerAppliesSelectionAndPreservesNoOpBytes() throws Exception {
        final Path home = Files.createTempDirectory("listener-selection-");
        final Path config = home.resolve("config.json");
        try {
            final String original = "{\n"
                    + "  \"format\": \"turboism.runtime.config\",\n"
                    + "  \"schemaVersion\": 1,\n"
                    + "  \"worktreeId\": \"listener-selection\",\n"
                    + "  \"pluginDirs\": [\"custom-plugins\"],\n"
                    + "  \"logLevel\": \"DEBUG\"\n"
                    + "}\n";
            Files.writeString(config, original, StandardCharsets.UTF_8);
            listener(home, "lite").beforePacks(List.of());
            Map<String, Object> updated = ConfigMerge.loadExisting(home);
            check(
                    "listener Lite disables the bundled plugin",
                    updated != null && List.of("dev.turboism.plugin.fixture").equals(updated.get("disabledPlugins")));
            check(
                    "listener selection preserves unrelated current fields",
                    "listener-selection".equals(updated.get("worktreeId"))
                            && List.of("custom-plugins").equals(updated.get("pluginDirs"))
                            && "DEBUG".equals(updated.get("logLevel")));

            final String semanticNoOp = "{\n"
                    + "  \"format\": \"turboism.runtime.config\",\n"
                    + "  \"schemaVersion\": 1,\n"
                    + "  \"worktreeId\": \"listener-selection\",\n"
                    + "  \"disabledPlugins\": [\n"
                    + "    \"dev.turboism.plugin.unrelated\",\n"
                    + "    \"dev.turboism.plugin.fixture\"\n"
                    + "  ]\n"
                    + "}\n";
            Files.writeString(config, semanticNoOp, StandardCharsets.UTF_8);
            listener(home, "lite").beforePacks(List.of());
            check(
                    "listener preserves exact bytes for a semantic selection no-op",
                    semanticNoOp.equals(Files.readString(config, StandardCharsets.UTF_8)));
        } finally {
            deleteTree(home);
        }
    }

    /**
     * A foreign-format config still aborts before managed JAR retirement, while
     * an ownable config carrying invalid values is normalized and lets the
     * install proceed.
     */
    static void invalidConfigBlocksManagedRetirement() throws Exception {
        final Path home = Files.createTempDirectory("listener-invalid-config-");
        final Path plugins = Files.createDirectories(home.resolve("plugins"));
        final Path retired = plugins.resolve("retired.jar");
        final Path config = home.resolve("config.json");
        final String foreign =
                "{\"format\":\"other.runtime.config\"," + "\"schemaVersion\":1,\"worktreeId\":\"listener-invalid\"}";
        try {
            writePluginJar(retired, "dev.turboism.plugin.logfilter");
            Files.writeString(config, foreign, StandardCharsets.UTF_8);
            try {
                listener(home, "lite").beforePacks(List.of());
                check("foreign config aborts listener", false);
            } catch (RuntimeException expected) {
                check("foreign config aborts listener", true);
            }
            check("foreign config leaves retired managed JAR untouched", Files.exists(retired));
            check(
                    "foreign config bytes remain unchanged",
                    foreign.equals(Files.readString(config, StandardCharsets.UTF_8)));

            final String ownable = "{\"format\":\"turboism.runtime.config\","
                    + "\"schemaVersion\":1,\"worktreeId\":\"listener-invalid\","
                    + "\"logLevel\":\"BOGUS\",\"unknownField\":true}";
            Files.writeString(config, ownable, StandardCharsets.UTF_8);
            listener(home, "lite").beforePacks(List.of());
            Map<String, Object> normalized = ConfigMerge.loadExisting(home);
            ConfigMerge.validateCurrent(normalized);
            check(
                    "ownable invalid config normalizes instead of aborting",
                    normalized != null
                            && "listener-invalid".equals(normalized.get("worktreeId"))
                            && !normalized.containsKey("logLevel")
                            && !normalized.containsKey("unknownField"));
            check("normalized install retires the managed JAR", !Files.exists(retired));
        } finally {
            deleteTree(home);
        }
    }

    /**
     * N1: normalizing an ownable config keeps exactly one image of the bytes it replaces, while a
     * current v1 document (only {@code disabledPlugins} updated) and a fresh install keep none.
     */
    static void preNormalizeBackupRetainsTheDroppedDocument() throws Exception {
        final Path home = Files.createTempDirectory("listener-pre-normalize-");
        final Path config = home.resolve("config.json");
        final Path backup = home.resolve(ConfigMerge.CORRUPT_BACKUP_FILE);
        try {
            final String legacy = "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                    + "\"worktreeId\":\"pre-normalize\",\"logLevel\":\"BOGUS\",\"legacyUnknown\":true}";
            Files.writeString(config, legacy, StandardCharsets.UTF_8);
            listener(home, "lite").beforePacks(List.of());
            check(
                    "normalization keeps the pre-normalize config image",
                    Files.isRegularFile(backup, LinkOption.NOFOLLOW_LINKS)
                            && legacy.equals(Files.readString(backup, StandardCharsets.UTF_8)));
            check(
                    "normalization still publishes the v1 document",
                    !Files.readString(config, StandardCharsets.UTF_8).contains("legacyUnknown"));

            final String second = "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                    + "\"worktreeId\":\"pre-normalize\",\"safeMode\":\"false\"}";
            Files.writeString(config, second, StandardCharsets.UTF_8);
            listener(home, "lite").beforePacks(List.of());
            check(
                    "a second normalization replaces the single image",
                    second.equals(Files.readString(backup, StandardCharsets.UTF_8)));
            try (var siblings = Files.list(home)) {
                check(
                        "pre-normalize retention is exactly one file",
                        siblings.filter(path -> path.getFileName().toString().contains("corrupt.bak"))
                                        .count()
                                == 1);
            }

            final String current = "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                    + "\"worktreeId\":\"pre-normalize\",\"logLevel\":\"DEBUG\"}";
            Files.writeString(config, current, StandardCharsets.UTF_8);
            Files.deleteIfExists(backup);
            listener(home, "lite").beforePacks(List.of());
            check(
                    "a current v1 selection update keeps no pre-normalize image",
                    !Files.exists(backup, LinkOption.NOFOLLOW_LINKS));
            Map<String, Object> applied = ConfigMerge.loadExisting(home);
            check(
                    "a current v1 selection update still applies the selection",
                    applied != null && List.of("dev.turboism.plugin.fixture").equals(applied.get("disabledPlugins")));

            // A symlinked image target is skipped, never followed or replaced.
            final Path outside = Files.createTempFile("cfg-pre-normalize-outside-", ".json");
            try {
                Files.deleteIfExists(backup);
                Files.createSymbolicLink(backup, outside);
                Files.writeString(config, legacy, StandardCharsets.UTF_8);
                listener(home, "lite").beforePacks(List.of());
                check(
                        "a symlinked pre-normalize image is skipped without following it",
                        Files.isSymbolicLink(backup) && Files.size(outside) == 0L);
            } catch (UnsupportedOperationException | java.nio.file.FileSystemException unsupported) {
                System.out.println("  skip: symbolic links are not creatable on this platform");
            } finally {
                Files.deleteIfExists(backup);
                Files.deleteIfExists(outside);
            }
        } finally {
            deleteTree(home);
        }
    }

    /** Every GUI, console, and automated installation records four unambiguous acknowledgements. */
    static void eulaAcknowledgements() throws Exception {
        final Map<String, String> variables = new LinkedHashMap<>();
        final InstallData data = installData(variables);
        final EulaAcknowledgementPanelAutomationHelper automation = new EulaAcknowledgementPanelAutomationHelper();
        final IXMLElement accepted = acknowledgementRecord(true);

        automation.runAutomated(data, accepted);
        check("complete automated EULA record is accepted", EulaAcknowledgements.allAccepted(data));

        final IXMLElement omitted = acknowledgementRecord(true);
        omitted.removeChild(omitted.getChildren().get(0));
        check(
                "missing automated EULA acknowledgement fails closed",
                automatedEulaRejected(automation, installData(new LinkedHashMap<>()), omitted));

        final IXMLElement denied = acknowledgementRecord(true);
        denied.getChildren().get(0).setAttribute("accepted", "false");
        check(
                "false automated EULA acknowledgement fails closed",
                automatedEulaRejected(automation, installData(new LinkedHashMap<>()), denied));

        final IXMLElement duplicate = acknowledgementRecord(true);
        IXMLElement repeated = new XMLElementImpl("acknowledgement", duplicate);
        repeated.setAttribute("id", EulaAcknowledgements.KEYS[0]);
        repeated.setAttribute("accepted", "true");
        duplicate.addChild(repeated);
        check(
                "duplicate automated EULA acknowledgement fails closed",
                automatedEulaRejected(automation, installData(new LinkedHashMap<>()), duplicate));

        final IXMLElement unknown = acknowledgementRecord(true);
        unknown.getChildren().get(0).setAttribute("id", "unknown");
        check(
                "unknown automated EULA acknowledgement fails closed",
                automatedEulaRejected(automation, installData(new LinkedHashMap<>()), unknown));

        final IXMLElement consoleRecord = new XMLElementImpl("panel");
        EulaAcknowledgements.writeRecord(true, consoleRecord);
        check(
                "console installation record contains four accepted acknowledgements",
                consoleRecord.getChildrenNamed("acknowledgement").size() == EulaAcknowledgements.KEYS.length
                        && consoleRecord.getChildrenNamed("acknowledgement").stream()
                                .allMatch(entry -> "true".equals(entry.getAttribute("accepted"))));
    }

    private static IXMLElement acknowledgementRecord(boolean accepted) {
        final IXMLElement root = new XMLElementImpl("panel");
        EulaAcknowledgements.writeRecord(accepted, root);
        return root;
    }

    private static boolean automatedEulaRejected(
            EulaAcknowledgementPanelAutomationHelper automation, InstallData data, IXMLElement root) {
        try {
            automation.runAutomated(data, root);
            return false;
        } catch (InstallerException expected) {
            return true;
        }
    }

    /** R5.4: dual-mode cleanup, exact takeover restoration, and conflict preservation. */
    static void managedStateCleanup() throws Exception {
        Path dir = Files.createTempDirectory("cubism-managed-state-");
        Path shortcutDir = dir.resolve("Start Menu/Programs/Turboism");
        Path outsideDir = dir.resolve("outside");
        Path home = dir.resolve("home");
        Path cubismRoot = dir.resolve("cubism-root");
        Files.createDirectories(shortcutDir);
        Files.createDirectories(outsideDir);
        Files.createDirectories(home);
        Files.createDirectories(cubismRoot);
        Path managed = shortcutDir.resolve("Turboism Cubism 5.2 [fixture-A1B2C3D4E5F6].lnk");
        Path modernManaged = shortcutDir.resolve("Turboism_Cubism_5.0.00_Live2D_Cubism_5.0.00-A1B2C3D4E5F6.lnk");
        Path unrelated = shortcutDir.resolve("Turboism Configurator.lnk");
        Path outside = outsideDir.resolve("Turboism Cubism 5.2 [outside-A1B2C3D4E5F6].lnk");
        Path takeover = shortcutDir.resolve("Cubism Official.lnk");
        Path backup = home.resolve("installer/shortcut-backups/" + HEX64 + ".lnk");
        Files.createDirectories(backup.getParent());
        byte[] originalBytes = "original-shortcut-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] managedBytes = "turboism-managed-shortcut-bytes".getBytes(StandardCharsets.UTF_8);
        Files.writeString(managed, "managed", StandardCharsets.UTF_8);
        Files.writeString(modernManaged, "modern-managed", StandardCharsets.UTF_8);
        Files.writeString(unrelated, "unrelated", StandardCharsets.UTF_8);
        Files.writeString(outside, "outside", StandardCharsets.UTF_8);
        Files.writeString(cubismRoot.resolve("sentinel.txt"), "unchanged", StandardCharsets.UTF_8);
        try {
            String valid = "{\"format\":\"turboism.cubism.installation-state\",\"schemaVersion\":1,"
                    + "\"launchMode\":\"independent\",\"installations\":[{\"root\":\"" + jsonPath(cubismRoot)
                    + "\",\"version\":\"5.0.00\",\"selected\":true}],"
                    + "\"managedShortcuts\":[\"" + jsonPath(managed) + "\",\"" + jsonPath(modernManaged) + "\"],"
                    + "\"managedShortcutHashes\":[{\"path\":\"" + jsonPath(managed) + "\",\"sha256\":\""
                    + sha256(managed) + "\"},"
                    + "{\"path\":\"" + jsonPath(modernManaged) + "\",\"sha256\":\"" + sha256(modernManaged) + "\"}]}";
            Files.writeString(home.resolve(ConfigMerge.INSTALLATION_STATE_FILE), valid, StandardCharsets.UTF_8);
            check("managed state cleanup removes owned shortcut", ConfigMerge.cleanupManagedState(home, shortcutDir));
            check("managed shortcut removed", !Files.exists(managed));
            check("modern managed shortcut removed", !Files.exists(modernManaged));
            check("unrelated shortcut preserved", Files.exists(unrelated));
            check("outside shortcut preserved", Files.exists(outside));
            check("valid managed state removed", !Files.exists(home.resolve(ConfigMerge.INSTALLATION_STATE_FILE)));
            check(
                    "cleanup never writes Cubism root",
                    Files.readString(cubismRoot.resolve("sentinel.txt")).equals("unchanged"));

            Files.createDirectories(backup.getParent());
            Files.write(takeover, originalBytes);
            Files.write(backup, originalBytes);
            Files.write(takeover, managedBytes);
            String takeoverState = "{\"format\":\"turboism.cubism.installation-state\",\"schemaVersion\":1,"
                    + "\"launchMode\":\"takeover\",\"installations\":[],\"managedShortcuts\":[],\"shortcutTakeovers\":[{"
                    + "\"shortcutPath\":\"" + jsonPath(takeover) + "\",\"backupPath\":\"installer/shortcut-backups/"
                    + HEX64 + ".lnk\","
                    + "\"originalSha256\":\"" + sha256Bytes(originalBytes) + "\",\"managedSha256\":\""
                    + sha256Bytes(managedBytes) + "\","
                    + "\"root\":\"C:/Cubism 5.2\",\"variant\":\"normal\",\"status\":\"active\"}]}";
            Files.writeString(home.resolve(ConfigMerge.INSTALLATION_STATE_FILE), takeoverState, StandardCharsets.UTF_8);
            check("takeover cleanup restores exact original bytes", ConfigMerge.cleanupManagedState(home, shortcutDir));
            check(
                    "takeover restored bytes match",
                    java.util.Arrays.equals(Files.readAllBytes(takeover), originalBytes));
            check("takeover backup removed after restore", !Files.exists(backup));
            check("takeover backup directory removed when empty", !Files.exists(backup.getParent()));
            check(
                    "takeover installer directory removed when empty",
                    !Files.exists(backup.getParent().getParent()));
            check(
                    "takeover state removed after restore",
                    !Files.exists(home.resolve(ConfigMerge.INSTALLATION_STATE_FILE)));

            Files.createDirectories(backup.getParent());
            Files.write(takeover, originalBytes);
            Files.write(backup, originalBytes);
            Files.write(takeover, "user-edited".getBytes(StandardCharsets.UTF_8));
            Files.writeString(home.resolve(ConfigMerge.INSTALLATION_STATE_FILE), takeoverState, StandardCharsets.UTF_8);
            check("takeover user edit is a conflict", !ConfigMerge.cleanupManagedState(home, shortcutDir));
            check(
                    "conflict preserves edited shortcut",
                    Files.readString(takeover).equals("user-edited"));
            check("conflict preserves backup", Files.exists(backup));
            check("conflict preserves state", Files.exists(home.resolve(ConfigMerge.INSTALLATION_STATE_FILE)));
        } finally {
            deleteTree(dir);
        }
    }

    /**
     * R12: backup confinement is exact-name and chain-validated at use time.
     * A relocated 64-hex backup path below home and a linked backup directory
     * both fail closed with every recovery artifact preserved.
     */
    static void managedStateBackupConfinement() throws Exception {
        Path dir = Files.createTempDirectory("cubism-backup-confinement-");
        Path shortcutDir = dir.resolve("Start Menu/Programs/Turboism");
        Path home = dir.resolve("home");
        Files.createDirectories(shortcutDir);
        Files.createDirectories(home.resolve("installer/shortcut-backups"));
        Path takeover = shortcutDir.resolve("Cubism Official.lnk");
        Path backup = home.resolve("installer/shortcut-backups/" + HEX64 + ".lnk");
        byte[] original = "original-shortcut-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] managed = "turboism-managed-shortcut-bytes".getBytes(StandardCharsets.UTF_8);
        Files.write(takeover, managed);
        Files.write(backup, original);
        Path state = home.resolve(ConfigMerge.INSTALLATION_STATE_FILE);
        try {
            String takeoverState = "{\"format\":\"turboism.cubism.installation-state\",\"schemaVersion\":1,"
                    + "\"launchMode\":\"takeover\",\"installations\":[],\"managedShortcuts\":[],\"shortcutTakeovers\":[{"
                    + "\"shortcutPath\":\"" + jsonPath(takeover) + "\",\"backupPath\":\"installer/shortcut-backups/"
                    + HEX64 + ".lnk\","
                    + "\"originalSha256\":\"" + sha256Bytes(original) + "\",\"managedSha256\":\"" + sha256Bytes(managed)
                    + "\","
                    + "\"root\":\"C:/Cubism 5.2\",\"variant\":\"normal\",\"status\":\"active\"}]}";
            Files.writeString(state, takeoverState, StandardCharsets.UTF_8);
            check(
                    "normal confined backup restores exact bytes",
                    ConfigMerge.cleanupManagedState(home, shortcutDir)
                            && java.util.Arrays.equals(Files.readAllBytes(takeover), original));

            // relocated: a 64-hex name in a wrong directory below home fails closed
            Files.write(takeover, managed);
            Path relocated = home.resolve("installer/other/" + HEX64 + ".lnk");
            Files.createDirectories(relocated.getParent());
            Files.write(relocated, original);
            Files.writeString(
                    state,
                    takeoverState.replace("installer/shortcut-backups/" + HEX64, "installer/other/" + HEX64),
                    StandardCharsets.UTF_8);
            check("relocated backup path fails closed", !ConfigMerge.cleanupManagedState(home, shortcutDir));
            check(
                    "relocated failure preserves managed shortcut",
                    java.util.Arrays.equals(Files.readAllBytes(takeover), managed));
            check("relocated failure preserves state", Files.exists(state));
            check("relocated failure preserves backup", Files.exists(relocated));

            // linked backup directory: cleanup must fail closed before any read/delete
            Path escape = dir.resolve("escape");
            Files.createDirectories(escape);
            Path backupsLink = home.resolve("installer/shortcut-backups");
            try {
                Files.delete(backupsLink);
                Files.createSymbolicLink(backupsLink, escape);
            } catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
                System.out.println("  skip: symbolic-link backup fixture unavailable");
                return;
            }
            Files.writeString(state, takeoverState, StandardCharsets.UTF_8);
            check("linked backup directory fails closed", !ConfigMerge.cleanupManagedState(home, shortcutDir));
            check(
                    "linked failure preserves managed shortcut",
                    java.util.Arrays.equals(Files.readAllBytes(takeover), managed));
            check("linked failure preserves state", Files.exists(state));
            check("linked failure preserves link target", Files.isDirectory(escape));
            check("linked failure preserves the link itself", Files.isSymbolicLink(backupsLink));
        } finally {
            deleteTree(dir);
        }
    }

    /** Windows cleanup must consume the queried Programs known-folder value. */
    static void windowsProgramsKnownFolder() throws Exception {
        Path dir = Files.createTempDirectory("known-programs-");
        try {
            Path redirected = dir.resolve("redirected Start Menu/Programs")
                    .toAbsolutePath()
                    .normalize();
            Path shortcut = WindowsProgramsPath.parse("  " + redirected + System.lineSeparator());
            check(
                    "redirected Programs known folder resolves exact Turboism directory",
                    shortcut != null && shortcut.equals(redirected.resolve("Turboism")));
            check("relative Programs path fails closed", WindowsProgramsPath.parse("relative/Programs") == null);
            check(
                    "multi-line Programs output fails closed",
                    WindowsProgramsPath.parse(redirected + System.lineSeparator() + "foreign") == null);
        } finally {
            deleteTree(dir);
        }
    }

    /**
     * Retirement slice: managed-upgrade cleanup deletes only JARs proven by
     * their embedded plugin.json id to own a retired or superseded id (canonical
     * and renamed filenames alike); every unverifiable or foreign entry is
     * preserved, and mergeDisabled prunes exactly the retired/superseded ids
     * from disabledPlugins. Preserved or leftover retired descriptors are
     * additionally denied by the runtime PluginJarContract boundary
     * (PLUGIN_RETIRED_ID); config alone does not keep stale retired JARs
     * inactive.
     *
     * <p>{@code dev.turboism.plugin.backup} is the superseded webdav-backup id: a
     * stale {@code backup.jar} below plugins/ must go, while the replacement
     * {@code webdav-backup.jar} carrying {@code dev.turboism.plugin.webdav} must
     * survive with its new menu identity intact.</p>
     */
    static void retiredPluginCleanup() throws Exception {
        Path dir = Files.createTempDirectory("retired-plugins-");
        Path home = dir.resolve("home");
        Path plugins = home.resolve(ConfigMerge.PLUGIN_DIR);
        Path outside = dir.resolve("outside");
        Files.createDirectories(plugins);
        Files.createDirectories(outside);
        try {
            // matching embedded id -> deleted under canonical and renamed names
            Path canonical = plugins.resolve("log-filter.jar");
            writePluginJar(canonical, "dev.turboism.plugin.logfilter");
            Path renamed = plugins.resolve("renamed-archive.jar");
            writePluginJar(renamed, "dev.turboism.plugin.renderopt");
            // known filename with another plugin id -> preserved
            Path foreign = plugins.resolve("clip-mask.jar");
            writePluginJar(foreign, "dev.turboism.plugin.someone-else");
            // retained successor id must never be deleted
            Path successor = plugins.resolve("clipmask-viewer.jar");
            writePluginJar(successor, "dev.turboism.plugin.clipmask-viewer");
            // webdav-backup rename: the stale pre-rename JAR is removed under its
            // shipped name, and the current payload name with the new id survives
            Path superseded = plugins.resolve("backup.jar");
            writePluginJar(superseded, "dev.turboism.plugin.backup");
            Path renamedStale = plugins.resolve("webdav-backup-old.jar");
            writePluginJar(renamedStale, "dev.turboism.plugin.backup");
            Path replacement = plugins.resolve("webdav-backup.jar");
            writePluginJar(replacement, "dev.turboism.plugin.webdav");
            // unreadable entries -> preserved
            Files.writeString(plugins.resolve("perf-opt.jar"), "not a zip archive");
            Files.writeString(plugins.resolve("notes.txt"), "not a jar");
            Files.createDirectories(plugins.resolve("subdir"));
            // valid zip without the canonical descriptor -> preserved
            Path noDescriptor = plugins.resolve("render-opt.jar");
            try (java.util.zip.ZipOutputStream zip =
                    new java.util.zip.ZipOutputStream(Files.newOutputStream(noDescriptor))) {
                zip.putNextEntry(new java.util.zip.ZipEntry("META-INF/MANIFEST.MF"));
                zip.write("Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            // outside the managed plugins dir -> never inspected or changed
            Path outsideJar = outside.resolve("log-filter.jar");
            writePluginJar(outsideJar, "dev.turboism.plugin.logfilter");

            ConfigMerge.retireManagedPlugins(home);

            check("retired canonical jar removed", !Files.exists(canonical));
            check("retired renamed jar removed", !Files.exists(renamed));
            check("foreign-id jar preserved", Files.exists(foreign));
            check("retained successor jar preserved", Files.exists(successor));
            check("superseded backup.jar removed", !Files.exists(superseded));
            check("renamed superseded backup jar removed", !Files.exists(renamedStale));
            check("webdav-backup.jar replacement preserved", Files.exists(replacement));
            check("unreadable jar preserved", Files.exists(plugins.resolve("perf-opt.jar")));
            check("non-jar file preserved", Files.exists(plugins.resolve("notes.txt")));
            check("directory entry preserved", Files.isDirectory(plugins.resolve("subdir")));
            check("descriptor-less jar preserved", Files.exists(noDescriptor));
            check("outside-home jar untouched", Files.exists(outsideJar));

            // symlinked retired jar entry fails closed (link and target kept)
            try {
                Path linkTarget = dir.resolve("linked-target.jar");
                writePluginJar(linkTarget, "dev.turboism.plugin.logfilter");
                Path link = plugins.resolve("linked-retired.jar");
                Files.createSymbolicLink(link, linkTarget);
                ConfigMerge.retireManagedPlugins(home);
                check("symlinked retired jar preserved (link itself)", Files.isSymbolicLink(link));
                check("symlink target untouched", Files.exists(linkTarget));
                Files.delete(link);
            } catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
                System.out.println("  skip: symbolic-link plugin fixture unavailable");
            }

            // disabledPlugins pruning: exactly the retired/superseded ids are pruned
            Map<String, Object> seed = seedConfig();
            seed.put(
                    "disabledPlugins",
                    List.of(
                            "dev.turboism.plugin.logfilter",
                            "dev.turboism.plugin.clipmask",
                            "dev.turboism.plugin.perfopt",
                            "dev.turboism.plugin.renderopt",
                            "dev.turboism.plugin.backup",
                            "dev.turboism.plugin.mesh-edit-mirror-axis-enhance",
                            "dev.turboism.plugin.other"));
            List<String> disabled = ConfigMerge.mergeDisabled(
                    seed,
                    java.util.Set.of("dev.turboism.plugin.mesh-edit-mirror-axis-enhance"),
                    java.util.Set.of("dev.turboism.plugin.mesh-edit-mirror-axis-enhance"),
                    false);
            check(
                    "retired ids pruned from disabledPlugins",
                    !disabled.contains("dev.turboism.plugin.logfilter")
                            && !disabled.contains("dev.turboism.plugin.clipmask")
                            && !disabled.contains("dev.turboism.plugin.perfopt")
                            && !disabled.contains("dev.turboism.plugin.renderopt")
                            && !disabled.contains("dev.turboism.plugin.backup")
                            && !disabled.contains("dev.turboism.plugin.mesh-edit-mirror-axis-enhance")
                            && disabled.contains("dev.turboism.plugin.other")
                            && disabled.equals(disabled.stream().sorted().toList()));

            // absent plugins directory and empty home are a no-op
            ConfigMerge.retireManagedPlugins(dir.resolve("empty"));
            check("absent plugins directory is a no-op", true);
        } finally {
            deleteTree(dir);
        }
    }
}
