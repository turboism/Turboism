package dev.turboism.gradle.internal.boundary;

import dev.turboism.gradle.internal.VerificationStamps;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.logging.Logger;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/**
 * Configuration-cache-compatible task verifying SDK, runtime, core, bootstrap, and plugin
 * dependency directions, host-internal import boundaries, source ratchets, and kernel bytecode.
 */
@CacheableTask
public abstract class CheckModuleBoundariesTask extends DefaultTask {

    /**
     * Root repository directory path.
     *
     * @return root repository directory path
     */
    @Input
    public abstract Property<String> getRootDirPath();

    /**
     * Root project name (used to distinguish full repo builds from synthetic fixtures).
     *
     * @return root project name (used to distinguish full repo builds from synthetic fixtures)
     */
    @Input
    public abstract Property<String> getRootProjectName();

    /**
     * Known project paths across {@code allprojects} for boundary config validation.
     *
     * @return known project paths across {@code allprojects} for boundary config validation
     */
    @Input
    public abstract SetProperty<String> getKnownBoundaryProjects();

    /**
     * Serializable subproject dependency and source-directory snapshots.
     *
     * @return serializable subproject dependency and source-directory snapshots
     */
    @Input
    public abstract ListProperty<BoundaryModelSnapshots.ProjectBoundarySnapshot> getSubprojectSnapshots();

    /**
     * Map of kernel project path to its compiled main classes directory path.
     *
     * @return map of kernel project path to its compiled main classes directory path
     */
    @Input
    public abstract MapProperty<String, String> getKernelClassesDirPaths();

    /**
     * Boundary convention script input file.
     *
     * @return boundary convention script input file
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getBoundaryScriptFile();

    /**
     * Ratchets JSON config file.
     *
     * @return ratchets JSON config file
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getRatchetsConfigFile();

    /**
     * Runtime boundary rules JSON config file.
     *
     * @return runtime boundary rules JSON config file
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getRuntimeRulesConfigFile();

    /**
     * Plugin boundary rules JSON config file.
     *
     * @return plugin boundary rules JSON config file
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getPluginRulesConfigFile();

    /**
     * Settings script defining the module topology.
     *
     * @return settings script defining the module topology
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getSettingsFile();

    /**
     * Compiled class files for kernel modules.
     *
     * @return compiled class files for kernel modules
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getKernelClassFiles();

    /**
     * Production Java source files and Gradle build scripts scanned by this gate.
     *
     * @return production Java source files and Gradle build scripts scanned by this gate
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getScannedSourceFiles();

    /**
     * Persistent verification stamp written only after all checks pass.
     *
     * @return persistent verification stamp written only after all checks pass
     */
    @OutputFile
    public abstract RegularFileProperty getStampFile();

    private static final class BoundaryState {
        private final Logger logger;
        private boolean failed;
        private final SubPackageRuleEvaluator.WaiverTracker waivers = new SubPackageRuleEvaluator.WaiverTracker();
        private final Map<String, Set<String>> scannedFilesByFamily = new HashMap<>();

        private BoundaryState(Logger logger) {
            this.logger = logger;
        }

        void reject(String message) {
            logger.error(message);
            failed = true;
        }

        boolean claimFile(String ruleFamily, File file) {
            try {
                return scannedFilesByFamily
                        .computeIfAbsent(ruleFamily, k -> new HashSet<>())
                        .add(file.getCanonicalPath());
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
    }

    /** Executes all module boundary checks and writes the success stamp only on full pass. */
    @TaskAction
    public void verify() {
        File rootDir = new File(getRootDirPath().get());
        Path rootPath = rootDir.toPath();
        boolean enforceExactEntries =
                "turboism-root".equals(getRootProjectName().get());
        Set<String> knownProjects =
                enforceExactEntries ? getKnownBoundaryProjects().get() : Set.of();

        BoundaryConfigLoader.RatchetsConfig ratchetsConfig = BoundaryConfigLoader.loadRatchets(
                getRatchetsConfigFile().get().getAsFile().toPath(), knownProjects);
        BoundaryConfigLoader.RuntimeRulesConfig runtimeRulesConfig = BoundaryConfigLoader.loadRuntimeRules(
                getRuntimeRulesConfigFile().get().getAsFile().toPath(), knownProjects);
        BoundaryConfigLoader.PluginRulesConfig pluginRulesConfig = BoundaryConfigLoader.loadPluginRules(
                getPluginRulesConfigFile().get().getAsFile().toPath(), knownProjects);

        List<SubPackageRuleEvaluator.CompiledRule> runtimeSubPackageRules =
                SubPackageRuleEvaluator.buildRuntimeSubPackageRules(runtimeRulesConfig);
        Map<String, Set<String>> pluginExternalComponents = pluginRulesConfig.externalComponents();

        BoundaryState state = new BoundaryState(getLogger());
        List<BoundaryModelSnapshots.ProjectBoundarySnapshot> snapshots =
                getSubprojectSnapshots().get();

        for (BoundaryModelSnapshots.ProjectBoundarySnapshot sub : snapshots) {
            checkProjectDependencies(sub, pluginExternalComponents, state);
            checkAsmDependencies(sub, state);
            scanProductionSources(rootDir, sub, runtimeRulesConfig, runtimeSubPackageRules, state);
        }

        RuntimeBoundaryScanner.checkRuntimeTopPackageClassification(
                        rootPath, runtimeRulesConfig.classifiedTopPackages())
                .forEach(state::reject);
        RuntimeBoundaryScanner.checkRuntimeRuntimeSubPackageClassification(
                        rootPath, runtimeRulesConfig.classifiedRuntimeSubPackages())
                .forEach(state::reject);
        RuntimeBoundaryScanner.checkRuntimeOptimizationSubPackageClassification(
                        rootPath, runtimeRulesConfig.classifiedOptimizationSubPackages())
                .forEach(state::reject);
        RuntimeBoundaryScanner.checkRuntimeCubismSubPackageClassification(
                        rootPath,
                        runtimeRulesConfig.cubismSubPackageAllowedTargets().keySet())
                .forEach(state::reject);

        checkSourceRatchets(rootDir, enforceExactEntries, snapshots, ratchetsConfig, state);

        Map<String, Path> coreModules = new LinkedHashMap<>();
        for (BoundaryModelSnapshots.ProjectBoundarySnapshot sub : snapshots) {
            if (":runtime".equals(sub.projectPath()) || sub.isGovernedProductionModule()) {
                coreModules.put(sub.projectPath(), new File(sub.projectDirPath(), "src/main/java").toPath());
            }
        }
        RuntimeBoundaryScanner.checkCoreModulePackageGraph(rootPath, coreModules, ratchetsConfig, enforceExactEntries)
                .forEach(state::reject);
        RuntimeBoundaryScanner.checkBootstrapSubPackageBoundaries(
                        rootPath, runtimeRulesConfig.bootstrapClassifiedSubPackages())
                .forEach(state::reject);
        SubPackageRuleEvaluator.checkRuntimeSubPackageWaivers(
                        runtimeRulesConfig.subPackageWaivers(), state.waivers, enforceExactEntries)
                .forEach(state::reject);
        RuntimeBoundaryScanner.checkOpaqueUserFileRuntime(rootPath).forEach(state::reject);
        RuntimeBoundaryScanner.checkOpaqueUserFileSdk(rootPath).forEach(state::reject);

        Map<String, String> kernelClassesDirs = getKernelClassesDirPaths().get();
        for (KernelBytecodeScanner.Rule kernelRule : runtimeRulesConfig.kernelModules()) {
            RuntimeBoundaryScanner.checkKernelModuleSources(rootPath, kernelRule)
                    .forEach(state::reject);
            String classesDirPath = kernelClassesDirs.get(kernelRule.projectPath());
            if (classesDirPath == null) {
                state.reject("Missing classes directory for kernel module " + kernelRule.projectPath());
                continue;
            }
            RuntimeBoundaryScanner.checkKernelModuleBytecode(rootPath, Path.of(classesDirPath), kernelRule)
                    .forEach(state::reject);
        }

        if (state.failed) {
            throw new GradleException("Module boundary checks failed.");
        }
        getLogger().lifecycle("Module boundary checks passed.");
        VerificationStamps.writeStamp(getStampFile().get().getAsFile());
    }

    private static void checkSourceRatchets(
            File rootDir,
            boolean enforceExactEntries,
            List<BoundaryModelSnapshots.ProjectBoundarySnapshot> snapshots,
            BoundaryConfigLoader.RatchetsConfig ratchetsConfig,
            BoundaryState state) {
        Path rootPath = rootDir.toPath();
        int defaultMaxFileLines = ratchetsConfig.defaultMaxFileLines();
        for (SourceRatchetEvaluator.DirectoryRatchet spec : ratchetsConfig.directoryRatchets()) {
            SourceRatchetEvaluator.evaluateDirectoryRatchet(rootPath, spec, enforceExactEntries)
                    .forEach(state::reject);
        }
        PermissionConvergenceRatchetEvaluator.evaluate(
                        rootPath, ratchetsConfig.permissionConvergence(), enforceExactEntries)
                .forEach(state::reject);
        Path runtimeDevDir = new File(rootDir, "runtime/src/main/java/dev/turboism").toPath();
        SourceRatchetEvaluator.evaluateRuntimeTopPackageRatchets(
                        runtimeDevDir, defaultMaxFileLines, ratchetsConfig.runtimeTopPackages(), enforceExactEntries)
                .forEach(state::reject);

        List<BoundaryModelSnapshots.ProjectBoundarySnapshot> governedModules = new ArrayList<>();
        Set<String> governedPaths = new LinkedHashSet<>();
        Map<String, Path> coreModules = new LinkedHashMap<>();
        for (BoundaryModelSnapshots.ProjectBoundarySnapshot sub : snapshots) {
            if (sub.isGovernedProductionModule()) {
                governedModules.add(sub);
                governedPaths.add(sub.projectPath());
            }
            if (":runtime".equals(sub.projectPath()) || sub.isGovernedProductionModule()) {
                coreModules.put(sub.projectPath(), new File(sub.projectDirPath(), "src/main/java").toPath());
            }
        }
        Map<String, SourceRatchetEvaluator.LineRatchet> moduleRatchets = ratchetsConfig.moduleRatchets();
        if (enforceExactEntries) {
            SourceRatchetEvaluator.verifyModuleRatchetCompleteness(governedPaths, moduleRatchets)
                    .forEach(state::reject);
        }
        for (BoundaryModelSnapshots.ProjectBoundarySnapshot module : governedModules) {
            SourceRatchetEvaluator.LineRatchet ratchet = moduleRatchets.get(module.projectPath());
            if (ratchet != null) {
                SourceRatchetEvaluator.evaluateModuleLineRatchet(
                                module.projectPath(),
                                rootPath,
                                new File(module.projectDirPath(), "src/main/java").toPath(),
                                defaultMaxFileLines,
                                ratchet,
                                enforceExactEntries)
                        .forEach(state::reject);
            }
        }
        SourceRatchetEvaluator.evaluateUnmanagedHighDensityCoreDirectories(
                        rootPath,
                        coreModules,
                        ratchetsConfig.directoryRatchets(),
                        SourceRatchetEvaluator.UNMANAGED_CORE_DIRECTORY_FILE_THRESHOLD)
                .forEach(state::reject);
    }

    private static void checkProjectDependencies(
            BoundaryModelSnapshots.ProjectBoundarySnapshot sub,
            Map<String, Set<String>> pluginExternalComponents,
            BoundaryState state) {
        if (!sub.hasCompileClasspath()) {
            return;
        }
        String path = sub.projectPath();
        switch (path) {
            case ":sdk" -> {
                checkDeclaredBoundaryDependencies(sub, Set.of(":sdk"), "SDK", pluginExternalComponents, state);
                checkResolvedBoundaryComponents(sub, Set.of(":sdk"), pluginExternalComponents, state, false);
            }
            case ":core-contract" -> {
                checkDeclaredBoundaryDependencies(
                        sub, Set.of(":sdk"), "Core-contract", pluginExternalComponents, state);
                checkResolvedBoundaryComponents(
                        sub, Set.of(":core-contract", ":sdk"), pluginExternalComponents, state, false);
            }
            case ":core-io" -> {
                checkDeclaredBoundaryDependencies(sub, Set.of(), "Core-io", pluginExternalComponents, state);
                checkResolvedBoundaryComponents(sub, Set.of(":core-io"), pluginExternalComponents, state, false);
            }
            case ":persistence-core" -> {
                checkDeclaredBoundaryDependencies(
                        sub, Set.of(":sdk"), "Persistence-core", pluginExternalComponents, state);
                checkResolvedBoundaryComponents(
                        sub, Set.of(":persistence-core", ":sdk"), pluginExternalComponents, state, false);
            }
            case ":compatibility-policy" -> {
                checkDeclaredBoundaryDependencies(
                        sub, Set.of(":sdk"), "Compatibility-policy", pluginExternalComponents, state);
                checkResolvedBoundaryComponents(
                        sub, Set.of(":compatibility-policy", ":sdk"), pluginExternalComponents, state, false);
            }
            case ":bootstrap" -> {
                checkDeclaredBoundaryDependencies(
                        sub,
                        Set.of(":runtime", ":sdk", ":core-contract"),
                        "Bootstrap",
                        pluginExternalComponents,
                        state);
                checkResolvedBoundaryComponents(
                        sub,
                        Set.of(":bootstrap", ":runtime", ":sdk", ":core-contract"),
                        pluginExternalComponents,
                        state,
                        false);
            }
            case ":event-processor" -> {
                checkDeclaredBoundaryDependencies(
                        sub, Set.of(":sdk"), "Event-processor", pluginExternalComponents, state);
                checkResolvedBoundaryComponents(
                        sub, Set.of(":event-processor", ":sdk"), pluginExternalComponents, state, false);
            }
            case ":runtime" -> checkRuntimePluginDependencies(sub, state);
            case ":plugins:shared" -> {
                checkDeclaredBoundaryDependencies(
                        sub, Set.of(), "Plugin-shared container", pluginExternalComponents, state);
                checkResolvedBoundaryComponents(sub, Set.of(path), pluginExternalComponents, state, false);
            }
            default -> {
                if (BoundaryModelSnapshots.isSharedPluginLibrary(path)) {
                    checkDeclaredBoundaryDependencies(
                            sub, Set.of(":sdk"), "Shared plugin library", pluginExternalComponents, state);
                    checkResolvedBoundaryComponents(sub, Set.of(path, ":sdk"), pluginExternalComponents, state, false);
                } else if (BoundaryModelSnapshots.isDeployablePlugin(path)) {
                    checkDeclaredBoundaryDependencies(
                            sub, Set.of(":sdk", ":event-processor"), "Plugin", pluginExternalComponents, state);
                    checkResolvedBoundaryComponents(
                            sub, Set.of(path, ":sdk", ":core-io"), pluginExternalComponents, state, true);
                }
            }
        }
    }

    private static void checkRuntimePluginDependencies(
            BoundaryModelSnapshots.ProjectBoundarySnapshot sub, BoundaryState state) {
        for (BoundaryModelSnapshots.DeclaredDependencyEntry dep : sub.productionDependencies()) {
            if (dep.isProjectDependency() && dep.targetProjectPath().startsWith(":plugins:")) {
                state.reject("Runtime may not depend on plugin component " + dep.targetProjectPath() + " from "
                        + dep.configurationName());
            }
        }
        if (state.failed) {
            return;
        }
        if (!sub.compileResolutionError().isEmpty()) {
            state.reject(":runtime dependency identity resolution failed closed: " + sub.compileResolutionError());
            return;
        }
        for (BoundaryModelSnapshots.ResolvedComponentEntry comp : sub.resolvedCompileComponents()) {
            if (comp.isProjectComponent() && comp.projectPath().startsWith(":plugins:")) {
                state.reject(":runtime resolved forbidden plugin component " + comp.projectPath());
            }
        }
    }

    private static void checkDeclaredBoundaryDependencies(
            BoundaryModelSnapshots.ProjectBoundarySnapshot sub,
            Set<String> allowedProjectPaths,
            String ownerLabel,
            Map<String, Set<String>> pluginExternalComponents,
            BoundaryState state) {
        Set<String> admittedExternals = pluginExternalComponents.getOrDefault(sub.projectPath(), Set.of());
        for (BoundaryModelSnapshots.DeclaredDependencyEntry dep : sub.productionDependencies()) {
            if (dep.isProjectDependency()) {
                String targetPath = dep.targetProjectPath();
                boolean admittedProcessor = "Plugin".equals(ownerLabel)
                        && "annotationProcessor".equals(dep.configurationName())
                        && ":event-processor".equals(targetPath);
                boolean admittedSharedLibrary = "Plugin".equals(ownerLabel)
                        && "pluginShared".equals(dep.configurationName())
                        && (BoundaryModelSnapshots.isSharedPluginLibrary(targetPath) || ":core-io".equals(targetPath));
                boolean admitted = admittedSharedLibrary
                        || (allowedProjectPaths.contains(targetPath)
                                && (!":event-processor".equals(targetPath) || admittedProcessor));
                if (!admitted) {
                    state.reject(ownerLabel + " " + sub.projectPath() + " may not depend on project component "
                            + targetPath + " from " + dep.configurationName());
                }
            } else if (!admittedExternals.contains(dep.externalComponentIdentity())) {
                state.reject(ownerLabel + " " + sub.projectPath()
                        + " may only declare approved project dependencies; found "
                        + dep.displayIdentity() + " in " + dep.configurationName());
            }
        }
    }

    private static void checkResolvedBoundaryComponents(
            BoundaryModelSnapshots.ProjectBoundarySnapshot sub,
            Set<String> allowedProjectPaths,
            Map<String, Set<String>> pluginExternalComponents,
            BoundaryState state,
            boolean allowSharedPluginLibraries) {
        if (state.failed) {
            return;
        }
        if (!sub.compileResolutionError().isEmpty()) {
            state.reject(sub.projectPath() + " dependency identity resolution failed closed: "
                    + sub.compileResolutionError());
            return;
        }
        Set<String> admittedExternals = pluginExternalComponents.getOrDefault(sub.projectPath(), Set.of());
        for (BoundaryModelSnapshots.ResolvedComponentEntry comp : sub.resolvedCompileComponents()) {
            if (comp.isProjectComponent()) {
                boolean admitted = allowedProjectPaths.contains(comp.projectPath())
                        || (allowSharedPluginLibraries
                                && BoundaryModelSnapshots.isSharedPluginLibrary(comp.projectPath()));
                if (!admitted) {
                    state.reject(sub.projectPath() + " resolved forbidden project component " + comp.projectPath());
                }
            } else {
                boolean admitted =
                        !comp.moduleCoordinate().isEmpty() && admittedExternals.contains(comp.moduleCoordinate());
                if (!admitted) {
                    state.reject(sub.projectPath() + " resolved forbidden non-project component " + comp.displayName());
                }
            }
        }
    }

    private static void checkAsmDependencies(BoundaryModelSnapshots.ProjectBoundarySnapshot sub, BoundaryState state) {
        for (BoundaryModelSnapshots.DeclaredDependencyEntry dep : sub.asmDependencies()) {
            boolean admitted = ":runtime".equals(sub.projectPath())
                    && "implementation".equals(dep.configurationName())
                    && "asm".equals(dep.name())
                    && "9.7.1".equals(dep.version());
            if (!admitted) {
                state.reject("Only :runtime implementation(" + BoundaryModelSnapshots.ADMITTED_ASM_GROUP
                        + ":asm:9.7.1) is admitted; found " + dep.group() + ":" + dep.name() + ":"
                        + dep.version() + " in " + sub.projectPath());
            }
        }
    }

    private static void scanProductionSources(
            File rootDir,
            BoundaryModelSnapshots.ProjectBoundarySnapshot sub,
            BoundaryConfigLoader.RuntimeRulesConfig runtimeRulesConfig,
            List<SubPackageRuleEvaluator.CompiledRule> runtimeSubPackageRules,
            BoundaryState state) {
        List<File> dirs = new ArrayList<>();
        for (String path : sub.mainJavaSrcDirPaths()) {
            dirs.add(new File(path));
        }
        File projectDir = new File(sub.projectDirPath());
        dirs.add(new File(projectDir, "src/main/resources"));
        dirs.add(new File(projectDir, "src/tooling/java"));

        Set<File> uniqueDirs = new LinkedHashSet<>();
        for (File dir : dirs) {
            try {
                uniqueDirs.add(dir.getCanonicalFile());
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
        for (File sourceDir : uniqueDirs) {
            if (!sourceDir.exists()) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(sourceDir.toPath())) {
                walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".java"))
                        .forEach(p -> checkSourceFile(
                                rootDir,
                                projectDir,
                                sub.projectPath(),
                                p.toFile(),
                                runtimeRulesConfig,
                                runtimeSubPackageRules,
                                state));
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
    }

    private static void checkSourceFile(
            File rootDir,
            File projectDir,
            String projectPath,
            File file,
            BoundaryConfigLoader.RuntimeRulesConfig runtimeRulesConfig,
            List<SubPackageRuleEvaluator.CompiledRule> runtimeSubPackageRules,
            BoundaryState state) {
        boolean runUniversal = state.claimFile("universal", file);
        boolean runCommonPool = (":runtime".equals(projectPath) || projectPath.startsWith(":plugins:"))
                && state.claimFile("common-pool-async", file);
        boolean runRestricted = (":sdk".equals(projectPath) || projectPath.startsWith(":plugins:"))
                && state.claimFile("restricted-sdk-plugin", file);
        boolean runHostUiTraversal =
                projectPath.startsWith(":plugins:") && state.claimFile("plugin-host-ui-traversal", file);
        boolean runPluginSharedUtilities = BoundaryModelSnapshots.isDeployablePlugin(projectPath)
                && state.claimFile("plugin-shared-utilities", file);
        Path filePath = file.toPath();
        boolean runRuntimeBoundaries = ":runtime".equals(projectPath)
                && (filePath.startsWith(new File(projectDir, "src/main/java").toPath())
                        || filePath.startsWith(new File(projectDir, "src/tooling/java").toPath()))
                && state.claimFile("runtime-boundaries", file);
        if (!runUniversal
                && !runCommonPool
                && !runRestricted
                && !runHostUiTraversal
                && !runPluginSharedUtilities
                && !runRuntimeBoundaries) {
            return;
        }
        String relativeToRoot = rootDir.toPath().relativize(filePath).toString();
        List<String> lines;
        try {
            lines = Files.readAllLines(filePath, StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        JavaSourceScan.SourceFile source = new JavaSourceScan.SourceFile(relativeToRoot, lines);
        if (runUniversal) {
            JavaSourceScan.forbiddenPackageDeclarations(source).forEach(state::reject);
            JavaSourceScan.hostPackageLiterals(source).forEach(state::reject);
            JavaSourceScan.directRuntimeConstructions(source).forEach(state::reject);
            JavaSourceScan.directOsNameReads(source).forEach(state::reject);
            JavaSourceScan.rawAtomicMoveCalls(source).forEach(state::reject);
        }
        if (runCommonPool) {
            JavaSourceScan.commonPoolAsyncCalls(source).forEach(state::reject);
        }
        if (runRestricted) {
            JavaSourceScan.restrictedImports(source).forEach(state::reject);
            JavaSourceScan.qualifiedReferences(source).forEach(state::reject);
            JavaSourceScan.internalContractReferences(source).forEach(state::reject);
        }
        if (runHostUiTraversal) {
            JavaSourceScan.hostUiTraversal(source).forEach(state::reject);
        }
        if (runPluginSharedUtilities) {
            JavaSourceScan.rawPluginEscapeKeyStrokes(source).forEach(state::reject);
            JavaSourceScan.rawPluginRecursiveDeletes(source).forEach(state::reject);
        }
        if (runRuntimeBoundaries) {
            JavaSourceScan.rawEdtDispatchCalls(source).forEach(state::reject);
            String relative = runtimeSourceRelativePath(rootDir, file);
            if (!relative.isEmpty()) {
                SubPackageRuleEvaluator.checkRuntimePackageBoundaries(
                                relative, source, runtimeRulesConfig, runtimeSubPackageRules, state.waivers)
                        .forEach(state::reject);
            }
        }
    }

    private static String runtimeSourceRelativePath(File rootDir, File file) {
        Path filePath = file.toPath();
        List<Path> devRoots = List.of(
                new File(rootDir, "runtime/src/main/java/dev/turboism").toPath(),
                new File(rootDir, "runtime/src/tooling/java/dev/turboism").toPath());
        for (Path devRoot : devRoots) {
            if (filePath.startsWith(devRoot)) {
                return devRoot.relativize(filePath).toString().replace('\\', '/');
            }
        }
        return "";
    }
}
