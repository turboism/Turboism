package dev.turboism.gradle.internal.asm;

import dev.turboism.gradle.internal.VerificationStamps;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/**
 * Configuration-cache-compatible verification task that validates Gradle's configured dependency
 * model admits only {@code :runtime:implementation(org.ow2.asm:asm:9.7.1)} and Maven Central.
 */
@CacheableTask
public abstract class CheckAsmDependencyModelTask extends DefaultTask {

    /**
     * Build scripts and version catalogs that define the dependency model.
     *
     * @return build scripts and version catalogs that define the dependency model
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getBuildScripts();

    /**
     * Serializable snapshots of every declared dependency across all projects.
     *
     * @return serializable snapshots of every declared dependency across all projects
     */
    @Input
    public abstract ListProperty<AsmAdmissionSnapshots.DeclaredDependencySnapshot> getDeclaredDependencies();

    /**
     * Serializable snapshots of every configured repository across all projects.
     *
     * @return serializable snapshots of every configured repository across all projects
     */
    @Input
    public abstract ListProperty<AsmAdmissionSnapshots.RepositorySnapshot> getRepositories();

    /**
     * Persistent verification stamp written only after all checks pass.
     *
     * @return persistent verification stamp written only after all checks pass
     */
    @OutputFile
    public abstract RegularFileProperty getStampFile();

    /**
     * Validates declared ASM dependencies and repositories, then writes the success stamp.
     */
    @TaskAction
    public void verify() {
        evaluate(getDeclaredDependencies().get(), getRepositories().get());
        writeStamp();
    }

    /**
     * Validates declared dependency and repository snapshots, throwing {@link GradleException}
     * on the first policy violation.
     *
     * @param declaredDependencies declared dependency snapshots
     * @param repositories configured repository snapshots
     */
    public static void evaluate(
            List<AsmAdmissionSnapshots.DeclaredDependencySnapshot> declaredDependencies,
            List<AsmAdmissionSnapshots.RepositorySnapshot> repositories) {
        List<String> admitted = new ArrayList<>();
        for (AsmAdmissionSnapshots.DeclaredDependencySnapshot dependency : declaredDependencies) {
            if (AsmAdmissionSnapshots.FORBIDDEN_AGENT_GROUP.equals(dependency.group())) {
                throw new GradleException(AsmAdmissionSnapshots.FORBIDDEN_AGENT_NAME + " is not admitted: "
                        + dependency.projectPath() + ":" + dependency.configurationName());
            }
            if (!AsmAdmissionSnapshots.ADMITTED_ASM_GROUP.equals(dependency.group())) {
                continue;
            }
            boolean valid = ":runtime".equals(dependency.projectPath())
                    && "implementation".equals(dependency.configurationName())
                    && AsmAdmissionSnapshots.ADMITTED_ASM_MODULE.equals(dependency.name())
                    && AsmAdmissionSnapshots.ADMITTED_ASM_VERSION.equals(dependency.version());
            if (!valid) {
                throw new GradleException("Only :runtime implementation("
                        + AsmAdmissionSnapshots.ADMITTED_ASM_COORDINATE + ") is admitted; found "
                        + dependency.group() + ":" + dependency.name() + ":" + dependency.version()
                        + " in " + dependency.projectPath() + ":" + dependency.configurationName());
            }
            admitted.add(dependency.projectPath() + ":" + dependency.configurationName() + ":" + dependency.group()
                    + ":" + dependency.name() + ":" + dependency.version());
        }
        List<String> expected = List.of(":runtime:implementation:" + AsmAdmissionSnapshots.ADMITTED_ASM_COORDINATE);
        if (!expected.equals(admitted)) {
            throw new GradleException("Expected exactly one admitted ASM dependency; found " + admitted);
        }
        for (AsmAdmissionSnapshots.RepositorySnapshot repository : repositories) {
            if (!repository.isMaven()) {
                throw new GradleException("Only Maven Central is admitted; found " + repository.repositoryName()
                        + " in " + repository.projectPath());
            }
            if (!AsmAdmissionSnapshots.ADMITTED_REPOSITORY_URLS.contains(repository.normalizedUrl())) {
                throw new GradleException("Only Maven Central is admitted; found " + repository.normalizedUrl() + " in "
                        + repository.projectPath());
            }
        }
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
