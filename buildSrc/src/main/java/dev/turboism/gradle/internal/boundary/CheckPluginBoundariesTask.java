package dev.turboism.gradle.internal.boundary;

import dev.turboism.gradle.internal.VerificationStamps;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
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
 * Configuration-cache-compatible task verifying every first-party plugin ships SDK-only production
 * bytecode: declared dependency scopes, forbidden class-reference prefixes, per-plugin source
 * rules, and plugin line/directory ratchets.
 */
@CacheableTask
public abstract class CheckPluginBoundariesTask extends AbstractBoundaryCheckTask {

    /** Creates a plugin boundary check task instance. */
    public CheckPluginBoundariesTask() {}

    /**
     * Serializable snapshots of deployable plugin subprojects.
     *
     * @return serializable snapshots of deployable plugin subprojects
     */
    @Input
    public abstract ListProperty<BoundaryModelSnapshots.ProjectBoundarySnapshot> getPluginSnapshots();

    /**
     * Serializable snapshots of shared plugin library subprojects.
     *
     * @return serializable snapshots of shared plugin library subprojects
     */
    @Input
    public abstract ListProperty<BoundaryModelSnapshots.ProjectBoundarySnapshot> getSharedLibrarySnapshots();

    /**
     * Ratchets JSON config file.
     *
     * @return ratchets JSON config file
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getRatchetsConfigFile();

    /**
     * Root build script input file.
     *
     * @return root build script input file
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getRootBuildFile();

    /**
     * Runtime package directories, plugin build scripts, compiled classes, and Java sources.
     *
     * @return runtime package directories, plugin build scripts, compiled classes, and Java sources
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getBoundaryInputs();

    /** Executes all plugin boundary checks and writes the success stamp only on full pass. */
    @TaskAction
    public void verify() {
        BoundaryRootContext context = resolveRootContext();
        File rootDir = context.rootDir();
        Path rootPath = context.rootPath();
        boolean enforceExactEntries = context.enforceExactEntries();

        BoundaryConfigLoader.RatchetsConfig ratchetsConfig = BoundaryConfigLoader.loadRatchets(
                getRatchetsConfigFile().get().getAsFile().toPath(), context.knownProjects());
        BoundaryConfigLoader.PluginRulesConfig pluginRulesConfig = loadPluginRules(context);

        List<BoundaryModelSnapshots.ProjectBoundarySnapshot> plugins =
                getPluginSnapshots().get();
        List<BoundaryModelSnapshots.ProjectBoundarySnapshot> sharedLibraries =
                getSharedLibrarySnapshots().get();

        BoundaryCheckState state = new BoundaryCheckState(getLogger());
        Map<String, SourceRatchetEvaluator.PluginLineRatchet> deployableLimits = ratchetsConfig.deployablePlugins();
        Map<String, SourceRatchetEvaluator.PluginLineRatchet> sharedLibraryLimits =
                ratchetsConfig.sharedPluginLibraries();

        if (enforceExactEntries) {
            Set<String> pluginPaths = new LinkedHashSet<>();
            for (BoundaryModelSnapshots.ProjectBoundarySnapshot plugin : plugins) {
                pluginPaths.add(plugin.projectPath());
            }
            Set<String> sharedPaths = new LinkedHashSet<>();
            for (BoundaryModelSnapshots.ProjectBoundarySnapshot shared : sharedLibraries) {
                sharedPaths.add(shared.projectPath());
            }
            SourceRatchetEvaluator.verifyDeployablePluginRatchetCompleteness(pluginPaths, deployableLimits)
                    .forEach(state::reject);
            SourceRatchetEvaluator.verifySharedPluginLibraryRatchetCompleteness(sharedPaths, sharedLibraryLimits)
                    .forEach(state::reject);
        }

        Set<String> forbiddenDottedRoots =
                pluginBoundaryForbiddenDottedRoots(rootDir, pluginRulesConfig.forbiddenDottedExtras());

        for (BoundaryModelSnapshots.ProjectBoundarySnapshot plugin : plugins) {
            checkPluginDependencyScopes(plugin, pluginRulesConfig, state);
            checkPluginBytecodeReferences(rootDir, plugin, pluginRulesConfig, forbiddenDottedRoots, state);
            checkPluginForbiddenSourceTokens(rootDir, plugin, pluginRulesConfig, state);
            checkPluginSharedUtilityBoundaries(rootDir, plugin, state);

            List<Path> srcDirs = toPaths(plugin.mainJavaSrcDirPaths());
            SubPackageRuleEvaluator.checkPluginSubPackageBoundaries(
                            rootPath,
                            plugin.projectPath(),
                            srcDirs,
                            pluginRulesConfig.subPackageSpecs().get(plugin.projectPath()),
                            pluginRulesConfig.subPackageWaivers().get(plugin.projectPath()),
                            state.waivers())
                    .forEach(state::reject);

            String pluginRelPrefix = rootPath.relativize(Path.of(plugin.projectDirPath()))
                            .toString()
                            .replace('\\', '/')
                    + "/";
            for (SourceRatchetEvaluator.DirectoryRatchet spec : ratchetsConfig.directoryRatchets()) {
                if (spec.directory().startsWith(pluginRelPrefix)) {
                    SourceRatchetEvaluator.evaluateDirectoryRatchet(rootPath, spec, enforceExactEntries)
                            .forEach(state::reject);
                }
            }
            SourceRatchetEvaluator.PluginLineRatchet lineRatchet = deployableLimits.get(plugin.projectPath());
            if (lineRatchet != null) {
                SourceRatchetEvaluator.evaluatePluginLineRatchet(
                                plugin.projectPath(),
                                rootPath,
                                new File(plugin.projectDirPath(), "src/main/java").toPath(),
                                lineRatchet,
                                enforceExactEntries)
                        .forEach(state::reject);
            }
        }

        for (BoundaryModelSnapshots.ProjectBoundarySnapshot sharedLib : sharedLibraries) {
            List<Path> srcDirs = toPaths(sharedLib.mainJavaSrcDirPaths());
            SubPackageRuleEvaluator.checkPluginSubPackageBoundaries(
                            rootPath,
                            sharedLib.projectPath(),
                            srcDirs,
                            pluginRulesConfig.subPackageSpecs().get(sharedLib.projectPath()),
                            pluginRulesConfig.subPackageWaivers().get(sharedLib.projectPath()),
                            state.waivers())
                    .forEach(state::reject);
            SourceRatchetEvaluator.PluginLineRatchet lineRatchet = sharedLibraryLimits.get(sharedLib.projectPath());
            if (lineRatchet != null) {
                SourceRatchetEvaluator.evaluatePluginLineRatchet(
                                sharedLib.projectPath(),
                                rootPath,
                                new File(sharedLib.projectDirPath(), "src/main/java").toPath(),
                                lineRatchet,
                                enforceExactEntries)
                        .forEach(state::reject);
            }
        }

        SubPackageRuleEvaluator.checkPluginSubPackageWaivers(
                        pluginRulesConfig.subPackageWaivers(), state.waivers(), enforceExactEntries)
                .forEach(state::reject);

        if (state.hasFailed()) {
            throw new GradleException("Plugin boundary checks failed.");
        }
        getLogger()
                .lifecycle("Plugin boundary checks passed for " + plugins.size() + " plugins and "
                        + sharedLibraries.size() + " shared libraries.");
        VerificationStamps.writeStamp(getStampFile().get().getAsFile());
    }

    private static List<Path> toPaths(List<String> dirPaths) {
        List<Path> result = new ArrayList<>(dirPaths.size());
        for (String p : dirPaths) {
            result.add(Path.of(p));
        }
        return result;
    }

    private static void checkPluginDependencyScopes(
            BoundaryModelSnapshots.ProjectBoundarySnapshot plugin,
            BoundaryConfigLoader.PluginRulesConfig rules,
            BoundaryCheckState state) {
        Map<String, Set<String>> scopes = rules.dependencyScopes();
        Set<String> admittedExternals = rules.externalComponents().getOrDefault(plugin.projectPath(), Set.of());
        for (BoundaryModelSnapshots.DeclaredDependencyEntry dep : plugin.productionDependencies()) {
            if (dep.isProjectDependency()) {
                String targetPath = dep.targetProjectPath();
                boolean admittedSharedLibrary = "pluginShared".equals(dep.configurationName())
                        && BoundaryModelSnapshots.isSharedPluginLibrary(targetPath);
                Set<String> allowed = scopes.getOrDefault(dep.configurationName(), Set.of());
                if (!admittedSharedLibrary && !allowed.contains(targetPath)) {
                    state.reject("Plugin " + plugin.projectPath() + " may not depend on " + targetPath
                            + " from " + dep.configurationName()
                            + "; plugins take :sdk as compileOnly, :event-processor as annotationProcessor, "
                            + "and :plugins:shared:* as pluginShared");
                }
            } else if (!admittedExternals.contains(dep.externalComponentIdentity())) {
                state.reject("Plugin " + plugin.projectPath() + " may not declare non-project dependency "
                        + dep.displayIdentity() + " in " + dep.configurationName());
            }
        }
    }

    private static Set<String> pluginBoundaryForbiddenDottedRoots(File rootDir, Set<String> extras) {
        Set<String> roots = new LinkedHashSet<>(extras);
        File runtimeRoot = new File(rootDir, "runtime/src/main/java/dev/turboism");
        File[] children = runtimeRoot.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory()) {
                    roots.add(child.getName());
                }
            }
        }
        return roots;
    }

    private static void checkPluginBytecodeReferences(
            File rootDir,
            BoundaryModelSnapshots.ProjectBoundarySnapshot plugin,
            BoundaryConfigLoader.PluginRulesConfig rules,
            Set<String> forbiddenDottedRoots,
            BoundaryCheckState state) {
        File classesDir = new File(plugin.mainClassesDirPath());
        if (!classesDir.isDirectory()) {
            state.reject("Plugin " + plugin.projectPath() + " has no compiled classes at "
                    + rootDir.toPath().relativize(classesDir.toPath()));
            return;
        }
        BoundaryConfigLoader.PluginBoundaryExtras extra = rules.boundaryExtras().get(plugin.projectPath());
        Set<String> allowedRoots = extra != null ? extra.allowedBinaryRoots() : rules.allowedBinaryRoots();
        try (Stream<Path> walk = Files.walk(classesDir.toPath())) {
            walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".class"))
                    .forEach(classPath -> {
                        try {
                            String rel = rootDir.toPath().relativize(classPath).toString();
                            PluginClassReferences.scan(
                                            rel,
                                            Files.readAllBytes(classPath),
                                            forbiddenDottedRoots,
                                            allowedRoots,
                                            rules.allowedBinaryPrefixes(),
                                            rules.forbiddenBinaryPrefixes())
                                    .forEach(state::reject);
                        } catch (IOException failure) {
                            throw new UncheckedIOException(failure);
                        }
                    });
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static void checkPluginForbiddenSourceTokens(
            File rootDir,
            BoundaryModelSnapshots.ProjectBoundarySnapshot plugin,
            BoundaryConfigLoader.PluginRulesConfig rules,
            BoundaryCheckState state) {
        BoundaryConfigLoader.PluginBoundaryExtras extras =
                rules.boundaryExtras().get(plugin.projectPath());
        if (extras == null) {
            return;
        }
        String ruleFamily = "plugin-forbidden-tokens:" + plugin.projectPath();
        for (File sourceRoot : canonicalUniqueDirs(plugin.mainJavaSrcDirPaths())) {
            if (!sourceRoot.isDirectory()) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(sourceRoot.toPath())) {
                walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".java"))
                        .forEach(sourcePath -> {
                            File source = sourcePath.toFile();
                            if (!state.claimFile(ruleFamily, source)) {
                                return;
                            }
                            try {
                                String text = Files.readString(sourcePath, StandardCharsets.UTF_8);
                                for (String token : extras.forbiddenSourceTokens()) {
                                    if (text.contains(token)) {
                                        state.reject(rootDir.toPath().relativize(sourcePath)
                                                + ": forbidden production token " + token);
                                    }
                                }
                            } catch (IOException failure) {
                                throw new UncheckedIOException(failure);
                            }
                        });
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
    }

    private static void checkPluginSharedUtilityBoundaries(
            File rootDir, BoundaryModelSnapshots.ProjectBoundarySnapshot plugin, BoundaryCheckState state) {
        String ruleFamily = "plugin-shared-utilities:" + plugin.projectPath();
        for (File sourceRoot : canonicalUniqueDirs(plugin.mainJavaSrcDirPaths())) {
            if (!sourceRoot.isDirectory()) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(sourceRoot.toPath())) {
                walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".java"))
                        .forEach(filePath -> {
                            File file = filePath.toFile();
                            if (!state.claimFile(ruleFamily, file)) {
                                return;
                            }
                            try {
                                String rel =
                                        rootDir.toPath().relativize(filePath).toString();
                                JavaSourceScan.SourceFile source = new JavaSourceScan.SourceFile(
                                        rel, Files.readAllLines(filePath, StandardCharsets.UTF_8));
                                JavaSourceScan.rawPluginEscapeKeyStrokes(source).forEach(state::reject);
                                JavaSourceScan.rawPluginRecursiveDeletes(source).forEach(state::reject);
                                JavaSourceScan.rawPluginAwtEventListeners(source)
                                        .forEach(state::reject);
                            } catch (IOException failure) {
                                throw new UncheckedIOException(failure);
                            }
                        });
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
    }

    private static Set<File> canonicalUniqueDirs(List<String> paths) {
        Set<File> result = new LinkedHashSet<>();
        for (String p : paths) {
            try {
                result.add(new File(p).getCanonicalFile());
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
        return result;
    }
}
