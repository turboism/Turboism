package dev.turboism.gradle.internal.boundary;

import dev.turboism.gradle.internal.VerificationStamps;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/**
 * Configuration-cache-compatible task that cross-checks plugin bytecode JDK risk-boundary calls
 * against manifest permission ids.
 */
@CacheableTask
public abstract class CheckPluginPermissionAuditTask extends AbstractBoundaryCheckTask {

    /** Creates a plugin permission audit task instance. */
    public CheckPluginPermissionAuditTask() {}

    /**
     * Serializable entries pairing each plugin path with its descriptor and JAR paths.
     *
     * @return serializable entries pairing each plugin path with its descriptor and JAR paths
     */
    @Input
    public abstract ListProperty<BoundaryModelSnapshots.PluginPermissionAuditEntry> getPluginAuditEntries();

    /**
     * SDK permission vocabulary file.
     *
     * @return SDK permission vocabulary file
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getPermissionVocabularyFile();

    /**
     * Built plugin JAR files.
     *
     * @return built plugin JAR files
     */
    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    public abstract ConfigurableFileCollection getPluginJarFiles();

    /**
     * Plugin manifest {@code plugin.json} files.
     *
     * @return plugin manifest {@code plugin.json} files
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getPluginDescriptorFiles();

    /** Executes the plugin permission audit and writes the success stamp only on full pass. */
    @TaskAction
    public void verify() {
        BoundaryRootContext context = resolveRootContext();
        Path rootPath = context.rootPath();

        BoundaryConfigLoader.PluginRulesConfig pluginRulesConfig = loadPluginRules(context);
        Map<String, Map<String, String>> permissionAuditWaivers = pluginRulesConfig.permissionAuditWaivers();

        boolean failed = false;
        Set<String> vocabulary = new LinkedHashSet<>(PermissionVocabulary.read(rootPath));
        Set<String> unexported = new LinkedHashSet<>(PluginPermissionAudit.boundaryPermissions());
        unexported.removeAll(vocabulary);
        if (!unexported.isEmpty()) {
            getLogger()
                    .error("Plugin permission audit rules name ids the SDK vocabulary does not export: " + unexported);
            failed = true;
        }

        List<BoundaryModelSnapshots.PluginPermissionAuditEntry> entries =
                getPluginAuditEntries().get();
        for (BoundaryModelSnapshots.PluginPermissionAuditEntry entry : entries) {
            Path descriptorPath = Path.of(entry.descriptorFilePath());
            String descriptorText;
            try {
                descriptorText = Files.readString(descriptorPath, StandardCharsets.UTF_8);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            Set<String> declared = PluginPermissionAudit.declaredPermissionIds(descriptorText);
            Path jarPath = Path.of(entry.jarFilePath());
            String jarRelativePath = rootPath.relativize(jarPath).toString().replace('\\', '/');
            List<PluginPermissionAudit.ClassFile> classes;
            try {
                classes = PluginJarClasses.read(jarPath, jarRelativePath);
            } catch (IOException failure) {
                getLogger()
                        .error("Cannot audit " + entry.projectPath() + " at " + jarRelativePath + ": "
                                + failure.getMessage());
                failed = true;
                continue;
            }
            Map<String, String> waivers = permissionAuditWaivers.getOrDefault(entry.projectPath(), Map.of());
            List<String> violations = PluginPermissionAudit.audit(entry.projectPath(), classes, declared, waivers);
            for (String violation : violations) {
                getLogger().error(violation);
                failed = true;
            }
        }

        if (failed) {
            throw new GradleException("Plugin permission audit failed.");
        }
        getLogger().lifecycle("Plugin permission audit passed for " + entries.size() + " plugins.");
        VerificationStamps.writeStamp(getStampFile().get().getAsFile());
    }
}
