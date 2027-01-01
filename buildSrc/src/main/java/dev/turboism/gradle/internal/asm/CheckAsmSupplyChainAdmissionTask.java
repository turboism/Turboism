package dev.turboism.gradle.internal.asm;

import dev.turboism.gradle.internal.VerificationStamps;
import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.process.ExecOperations;

/**
 * Configuration-cache-compatible task that enforces fail-closed production module coverage across
 * {@code productionClassesElements} and executes {@code scripts/test/test_asm_supply_chain_admission.sh}.
 */
@CacheableTask
public abstract class CheckAsmSupplyChainAdmissionTask extends DefaultTask {

    /**
     * Root repository directory used as working directory for the admission script.
     *
     * @return root repository directory used as working directory for the admission script
     */
    @Internal
    public abstract DirectoryProperty getWorkingDirectory();

    /**
     * Gate scripts, build scripts, and supply-chain evidence files.
     *
     * @return gate scripts, build scripts, and supply-chain evidence files
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getAdmissionInputs();

    /**
     * Production classes directories resolved from the {@code productionClassesElements} variant.
     *
     * @return production classes directories resolved from the {@code productionClassesElements} variant
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getProductionClassesDirs();

    /**
     * Expected production module paths discovered from the repository layout (fail-closed guard).
     *
     * @return expected production module paths discovered from the repository layout (fail-closed guard)
     */
    @Input
    public abstract SetProperty<String> getExpectedProductionModules();

    /**
     * Actual production module paths registered in the resolvable variant configuration.
     *
     * @return actual production module paths registered in the resolvable variant configuration
     */
    @Input
    public abstract SetProperty<String> getCollectedProductionModules();

    /**
     * Persistent verification stamp written only after coverage and script checks pass.
     *
     * @return persistent verification stamp written only after coverage and script checks pass
     */
    @OutputFile
    public abstract RegularFileProperty getStampFile();

    /**
     * Injected Gradle process execution service.
     *
     * @return exec operations service
     */
    @Inject
    protected abstract ExecOperations getExecOperations();

    /**
     * Verifies fail-closed module coverage, runs the ASM supply-chain admission script, and writes
     * the success stamp.
     */
    @TaskAction
    public void verify() {
        List<File> resolvedDirs = new ArrayList<>(getProductionClassesDirs().getFiles());
        resolvedDirs.sort(Comparator.comparing(File::getAbsolutePath));
        AsmAdmissionSnapshots.verifyProductionClassesCoverage(
                getExpectedProductionModules().get(),
                getCollectedProductionModules().get(),
                resolvedDirs);
        String classesDirsEnv =
                resolvedDirs.stream().map(File::getAbsolutePath).collect(Collectors.joining(File.pathSeparator));
        getExecOperations().exec(spec -> {
            spec.setWorkingDir(getWorkingDirectory().get().getAsFile());
            spec.environment("TURBOISM_SKIP_GRADLE_MODEL", "1");
            spec.environment("TURBOISM_PRODUCTION_CLASSES_DIRS", classesDirsEnv);
            spec.commandLine("bash", "scripts/test/test_asm_supply_chain_admission.sh");
        });
        VerificationStamps.writeStamp(getStampFile().get().getAsFile());
    }
}
