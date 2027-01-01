package dev.turboism.gradle.internal.asm;

import dev.turboism.gradle.internal.VerificationStamps;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/**
 * Configuration-cache-compatible verification task that inspects resolved production dependency
 * graphs and rejects any unadmitted ASM component or forbidden bytecode agent.
 */
@CacheableTask
public abstract class CheckResolvedBytecodeDependencyGraphTask extends DefaultTask {

    /**
     * Build scripts and version catalogs that define the dependency model.
     *
     * @return build scripts and version catalogs that define the dependency model
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getBuildScripts();

    /**
     * Serializable snapshots of every resolved production classpath configuration.
     *
     * @return serializable snapshots of every resolved production classpath configuration
     */
    @Input
    public abstract ListProperty<AsmAdmissionSnapshots.ResolvedConfigurationSnapshot> getResolvedConfigurations();

    /**
     * Project paths expected to be covered by the resolved graph check (fail-closed guard).
     *
     * @return project paths expected to be covered by the resolved graph check (fail-closed guard)
     */
    @Input
    public abstract SetProperty<String> getExpectedProductionProjects();

    /**
     * Persistent verification stamp written only after all checks pass.
     *
     * @return persistent verification stamp written only after all checks pass
     */
    @OutputFile
    public abstract RegularFileProperty getStampFile();

    /**
     * Validates all resolved production dependency graphs and writes the success stamp.
     */
    @TaskAction
    public void verify() {
        List<String> violations = evaluate(
                getResolvedConfigurations().get(),
                getExpectedProductionProjects().get());
        if (!violations.isEmpty()) {
            throw new GradleException("Resolved bytecode dependency graph rejected:\n" + String.join("\n", violations));
        }
        writeStamp();
    }

    /**
     * Evaluates resolved configuration snapshots and returns all violation messages.
     *
     * @param snapshots resolved configuration snapshots
     * @param expectedProductionProjects expected production module paths
     * @return list of violation messages (empty when compliant)
     */
    public static List<String> evaluate(
            List<AsmAdmissionSnapshots.ResolvedConfigurationSnapshot> snapshots,
            Set<String> expectedProductionProjects) {
        List<String> violations = new ArrayList<>();
        Set<String> coveredProjects = new LinkedHashSet<>();
        boolean sawRuntimeClasspath = false;

        for (AsmAdmissionSnapshots.ResolvedConfigurationSnapshot snapshot : snapshots) {
            coveredProjects.add(snapshot.projectPath());
            checkRequestedComponents(snapshot, violations);
            checkResolvedComponents(snapshot, violations);
            if (":runtime".equals(snapshot.projectPath()) && "runtimeClasspath".equals(snapshot.configurationName())) {
                sawRuntimeClasspath = true;
                checkRuntimeAsm(snapshot, violations);
            }
        }

        Set<String> missingProjects = new TreeSet<>(expectedProductionProjects);
        missingProjects.removeAll(coveredProjects);
        if (!missingProjects.isEmpty()) {
            violations.add("Resolved bytecode dependency graph missed production projects: " + missingProjects);
        }
        if (!sawRuntimeClasspath) {
            violations.add(":runtime:runtimeClasspath was not evaluated by checkResolvedBytecodeDependencyGraph");
        }
        return violations;
    }

    private static void checkRequestedComponents(
            AsmAdmissionSnapshots.ResolvedConfigurationSnapshot snapshot, List<String> violations) {
        for (AsmAdmissionSnapshots.Coordinate requested : snapshot.requestedCoordinates()) {
            if (isForbiddenAgentGroup(requested.group())) {
                violations.add(snapshot.projectPath() + ":" + snapshot.configurationName() + " requests forbidden "
                        + requested.formatted());
            }
            if (AsmAdmissionSnapshots.ADMITTED_ASM_GROUP.equals(requested.group())
                    && (!AsmAdmissionSnapshots.ADMITTED_ASM_MODULE.equals(requested.module())
                            || !AsmAdmissionSnapshots.ADMITTED_ASM_VERSION.equals(requested.version()))) {
                violations.add(snapshot.projectPath() + ":" + snapshot.configurationName() + " requests unadmitted "
                        + requested.formatted());
            }
        }
    }

    private static void checkResolvedComponents(
            AsmAdmissionSnapshots.ResolvedConfigurationSnapshot snapshot, List<String> violations) {
        for (AsmAdmissionSnapshots.Coordinate resolved : snapshot.resolvedCoordinates()) {
            if (isForbiddenAgentGroup(resolved.group())) {
                violations.add(snapshot.projectPath() + ":" + snapshot.configurationName() + " contains forbidden "
                        + resolved.formatted());
            }
            if (AsmAdmissionSnapshots.ADMITTED_ASM_GROUP.equals(resolved.group())
                    && (!AsmAdmissionSnapshots.ADMITTED_ASM_MODULE.equals(resolved.module())
                            || !AsmAdmissionSnapshots.ADMITTED_ASM_VERSION.equals(resolved.version()))) {
                violations.add(snapshot.projectPath() + ":" + snapshot.configurationName() + " contains unadmitted "
                        + resolved.formatted());
            }
        }
    }

    private static void checkRuntimeAsm(
            AsmAdmissionSnapshots.ResolvedConfigurationSnapshot snapshot, List<String> violations) {
        List<String> asm = new ArrayList<>();
        for (AsmAdmissionSnapshots.Coordinate resolved : snapshot.resolvedCoordinates()) {
            if (AsmAdmissionSnapshots.ADMITTED_ASM_GROUP.equals(resolved.group())) {
                asm.add("(" + resolved.group() + ", " + resolved.module() + ", " + resolved.version() + ")");
            }
        }
        String expected = "(" + AsmAdmissionSnapshots.ADMITTED_ASM_GROUP + ", "
                + AsmAdmissionSnapshots.ADMITTED_ASM_MODULE + ", "
                + AsmAdmissionSnapshots.ADMITTED_ASM_VERSION + ")";
        if (asm.size() != 1 || !expected.equals(asm.get(0))) {
            violations.add(":runtime:runtimeClasspath must contain exactly "
                    + AsmAdmissionSnapshots.ADMITTED_ASM_COORDINATE + "; found " + asm);
        }
    }

    private static boolean isForbiddenAgentGroup(String group) {
        return AsmAdmissionSnapshots.FORBIDDEN_AGENT_GROUP.equals(group)
                || group.startsWith(AsmAdmissionSnapshots.FORBIDDEN_AGENT_GROUP + ".");
    }

    private void writeStamp() {
        Path stamp = getStampFile().get().getAsFile().toPath();
        try {
            Files.createDirectories(stamp.getParent());
            Files.writeString(stamp, VerificationStamps.OK_CONTENT, StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
