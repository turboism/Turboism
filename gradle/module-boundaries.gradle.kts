import dev.turboism.gradle.internal.VerificationStamps
import dev.turboism.gradle.internal.boundary.BoundaryConfigLoader
import dev.turboism.gradle.internal.boundary.JavaSourceScan
import dev.turboism.gradle.internal.boundary.KernelBytecodeScanner
import dev.turboism.gradle.internal.boundary.PackageAcyclicityChecker
import dev.turboism.gradle.internal.boundary.PackageCouplingRatchetChecker
import dev.turboism.gradle.internal.boundary.PermissionVocabulary
import dev.turboism.gradle.internal.boundary.PluginClassReferences
import dev.turboism.gradle.internal.boundary.PluginJarClasses
import dev.turboism.gradle.internal.boundary.PluginPermissionAudit
import dev.turboism.gradle.internal.boundary.SourceRatchetEvaluator
import java.io.IOException
import org.gradle.api.Project
import org.gradle.api.artifacts.Dependency
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.file.RegularFile
import org.gradle.api.logging.Logger
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.jvm.tasks.Jar

private class BoundaryState(private val logger: Logger) {
    var failed = false
    val seenRuntimeFiles = mutableSetOf<String>()
    val hitSubPackageWaivers = mutableMapOf<String, MutableSet<String>>()
    val seenPluginFiles = mutableMapOf<String, MutableSet<String>>()
    val hitPluginSubPackageWaivers = mutableMapOf<String, MutableMap<String, MutableSet<String>>>()
    private val scannedFilesByFamily = mutableMapOf<String, MutableSet<String>>()

    fun reject(message: String) {
        logger.error(message)
        failed = true
    }

    fun recordSubPackageWaiverHit(relative: String, forbiddenPrefix: String) {
        hitSubPackageWaivers.getOrPut(relative) { mutableSetOf() }.add(forbiddenPrefix)
    }

    fun recordPluginFile(pluginPath: String, relative: String) {
        seenPluginFiles.getOrPut(pluginPath) { mutableSetOf() }.add(relative)
    }

    fun recordPluginSubPackageWaiverHit(
        pluginPath: String,
        relative: String,
        forbiddenPrefix: String,
    ) {
        hitPluginSubPackageWaivers
            .getOrPut(pluginPath) { mutableMapOf() }
            .getOrPut(relative) { mutableSetOf() }
            .add(forbiddenPrefix)
    }

    fun claimFile(ruleFamily: String, file: java.io.File): Boolean =
        scannedFilesByFamily.getOrPut(ruleFamily) { mutableSetOf() }.add(file.canonicalPath)
}

private val productionDependencyConfigurations =
    setOf(
        "api",
        "compileOnly",
        "compileOnlyApi",
        "implementation",
        "pluginShared",
        "runtimeOnly",
        "annotationProcessor",
    )

private fun isSharedPluginLibrary(path: String): Boolean = path.startsWith(":plugins:shared:")

private fun isDeployablePlugin(path: String): Boolean =
    path.startsWith(":plugins:") && path != ":plugins:shared" && !isSharedPluginLibrary(path)

private val isFullRepositoryBuild = rootProject.name == "turboism-root"
private val knownBoundaryProjects =
    if (isFullRepositoryBuild) rootProject.allprojects.map { it.path }.toSet() else emptySet()

private val ratchetsConfigFile = rootProject.file("gradle/boundaries/ratchets.json")
private val runtimeRulesConfigFile = rootProject.file("gradle/boundaries/runtime-rules.json")
private val pluginRulesConfigFile = rootProject.file("gradle/boundaries/plugin-rules.json")

private val ratchetsConfig =
    BoundaryConfigLoader.loadRatchets(ratchetsConfigFile.toPath(), knownBoundaryProjects)
private val runtimeRulesConfig =
    BoundaryConfigLoader.loadRuntimeRules(runtimeRulesConfigFile.toPath(), knownBoundaryProjects)
private val pluginRulesConfig =
    BoundaryConfigLoader.loadPluginRules(pluginRulesConfigFile.toPath(), knownBoundaryProjects)

private class CompiledSubPackageRule(
    val sourcePrefix: String,
    val forbiddenPrefixes: Set<String>,
    val message: String,
    val excludedSourcePrefixes: Set<String> = emptySet(),
    val allowedTargetPrefixes: Set<String> = emptySet(),
) {
    val sourceDotted: String = sourcePrefix.replace('/', '.')
    val forbiddenPrefixPairs: List<Pair<String, String>> = forbiddenPrefixes.map {
        it to it.replace('/', '.')
    }
    val allowedTargetDotted: List<String> = allowedTargetPrefixes.map { it.replace('/', '.') }
}

private fun BoundaryConfigLoader.SubPackageRule.compile(): CompiledSubPackageRule =
    CompiledSubPackageRule(
        sourcePrefix = sourcePrefix(),
        forbiddenPrefixes = forbiddenPrefixes(),
        message = message(),
        excludedSourcePrefixes = excludedSourcePrefixes(),
        allowedTargetPrefixes = allowedTargetPrefixes(),
    )

private val runtimeClassifiedTopPackages: Set<String> = runtimeRulesConfig.classifiedTopPackages()
private val runtimePackageRules = runtimeRulesConfig.packageRules()
private val runtimePackageWaivers = runtimeRulesConfig.packageWaivers()
private val runtimeSubPackageWaivers = runtimeRulesConfig.subPackageWaivers()
private val runtimeAdmittedBytecodePackages = runtimeRulesConfig.admittedBytecodePackages()
private val runtimeClassifiedRuntimeSubPackages = runtimeRulesConfig.classifiedRuntimeSubPackages()
private val runtimeClassifiedOptimizationSubPackages =
    runtimeRulesConfig.classifiedOptimizationSubPackages()
private val runtimeCubismSubPackageAllowedTargets =
    runtimeRulesConfig.cubismSubPackageAllowedTargets()
private val runtimeClassifiedCubismSubPackages = runtimeCubismSubPackageAllowedTargets.keys
private val bootstrapClassifiedSubPackages = runtimeRulesConfig.bootstrapClassifiedSubPackages()

private val runtimeSubPackageRules: List<CompiledSubPackageRule> = run {
    val explicit = runtimeRulesConfig.subPackageRules().map { it.compile() }
    val optRootRule =
        CompiledSubPackageRule(
            sourcePrefix = "adapter/cubism/optimization/",
            forbiddenPrefixes =
                runtimeClassifiedOptimizationSubPackages
                    .map { "adapter/cubism/optimization/$it/" }
                    .toSet(),
            message =
                "shared optimization root package must stay strictly one-way and not import any optimization sub-package",
            excludedSourcePrefixes =
                runtimeClassifiedOptimizationSubPackages
                    .map { "adapter/cubism/optimization/$it/" }
                    .toSet(),
        )
    val optSiblingRules =
        runtimeClassifiedOptimizationSubPackages.sorted().map { pkg ->
            CompiledSubPackageRule(
                sourcePrefix = "adapter/cubism/optimization/$pkg/",
                forbiddenPrefixes =
                    (runtimeClassifiedOptimizationSubPackages - pkg)
                        .map { "adapter/cubism/optimization/$it/" }
                        .toSet(),
                message =
                    "optimization sub-package '$pkg' must stay isolated from sibling optimization sub-packages",
            )
        }
    val allCubismSubPrefixes =
        (runtimeClassifiedCubismSubPackages + setOf("optimization"))
            .map { "adapter/cubism/$it/" }
            .toSet()
    val cubismRules =
        runtimeCubismSubPackageAllowedTargets.entries
            .sortedBy { it.key }
            .map { (pkg, allowed) ->
                val sourcePrefix = "adapter/cubism/$pkg/"
                val descendants =
                    runtimeClassifiedCubismSubPackages
                        .filter { it != pkg && it.startsWith("$pkg/") }
                        .map { "adapter/cubism/$it/" }
                        .toSet()
                val allowedPrefixes = (allowed.map { "adapter/cubism/$it/" } + sourcePrefix).toSet()
                CompiledSubPackageRule(
                    sourcePrefix = sourcePrefix,
                    forbiddenPrefixes = allCubismSubPrefixes - sourcePrefix,
                    message =
                        "adapter.cubism.$pkg must respect its declared sub-package dependency boundaries",
                    excludedSourcePrefixes = descendants,
                    allowedTargetPrefixes = allowedPrefixes,
                )
            }
    val forbiddenForLeaf =
        (setOf("adapter", "ui", "hook", "mapping", "core", "bootstrap") +
                runtimeRulesConfig.compositionLayers() +
                runtimeRulesConfig.featureImpls() +
                runtimeRulesConfig.infraPackages())
            .map { "$it/" }
            .toSet()
    val leafRules =
        runtimeRulesConfig.leafSubPackages().sorted().map { leaf ->
            CompiledSubPackageRule(
                sourcePrefix = "runtime/$leaf/",
                forbiddenPrefixes = forbiddenForLeaf,
                message =
                    "leaf runtime.$leaf package must not reach into core, feature, surface, or ingress composition layers",
            )
        }
    val ingressRules =
        listOf(
            CompiledSubPackageRule(
                sourcePrefix = "ingress/",
                forbiddenPrefixes =
                    setOf("kernel/", "shell/", "distribution/", "pluginmanagement/", "bootstrap/"),
                message =
                    "ingress composition seam must not reach into kernel, shell, distribution, pluginmanagement, or bootstrap",
            ),
            CompiledSubPackageRule(
                sourcePrefix = "",
                forbiddenPrefixes = setOf("ingress/"),
                message =
                    "only composition layers (kernel, shell, distribution, pluginmanagement) may reference ingress",
                excludedSourcePrefixes =
                    runtimeRulesConfig.compositionLayers().map { "$it/" }.toSet(),
            ),
        )
    explicit + optRootRule + optSiblingRules + cubismRules + leafRules + ingressRules
}

private val pluginBoundaryAllowedRoots = pluginRulesConfig.allowedBinaryRoots()
private val pluginBoundaryForbiddenDottedExtras = pluginRulesConfig.forbiddenDottedExtras()
private val pluginDependencyScopes = pluginRulesConfig.dependencyScopes()
private val pluginExternalComponents = pluginRulesConfig.externalComponents()
private val pluginBoundaryExtras = pluginRulesConfig.boundaryExtras()
private val pluginSubPackageSpecs =
    pluginRulesConfig.subPackageSpecs().mapValues { (_, spec) ->
        CompiledPluginSubPackageSpec(
            rootPackage = spec.rootPackage(),
            allowedRootFiles = spec.allowedRootFiles(),
            classifiedSubPackages = spec.classifiedSubPackages(),
            rules = spec.rules().map { it.compile() },
            nestedPackages = spec.nestedPackages(),
        )
    }
private val pluginSubPackageWaivers = pluginRulesConfig.subPackageWaivers()
private val pluginPermissionAuditWaivers = pluginRulesConfig.permissionAuditWaivers()

private class CompiledPluginSubPackageSpec(
    val rootPackage: String,
    val allowedRootFiles: Set<String>,
    val classifiedSubPackages: Set<String>,
    val rules: List<CompiledSubPackageRule>,
    val nestedPackages: Map<String, BoundaryConfigLoader.NestedPackageSpec>,
) {
    val rootPackageSlash: String = rootPackage.replace('.', '/')
    val rootPackageDotPrefix: String = "$rootPackage."
}

private val pluginBoundaryProjects = rootProject.subprojects.filter { isDeployablePlugin(it.path) }
private val sharedPluginLibraryProjects =
    rootProject.subprojects.filter { isSharedPluginLibrary(it.path) }

tasks.register("checkModuleBoundaries") {
    group = "verification"
    description =
        "Verifies SDK/runtime/plugin dependency direction and host-internal import boundaries."
    inputs.file("gradle/module-boundaries.gradle.kts")
    inputs.file("gradle/boundaries/ratchets.json")
    inputs.file("gradle/boundaries/runtime-rules.json")
    inputs.file("gradle/boundaries/plugin-rules.json")
    inputs.file("settings.gradle.kts")
    dependsOn(runtimeRulesConfig.kernelModules().map { "${it.projectPath()}:classes" })
    inputs.files(
        runtimeRulesConfig.kernelModules().map { kernel ->
            fileTree(project(kernel.projectPath()).layout.buildDirectory.dir("classes/java/main")) {
                include("**/*.class")
            }
        }
    )
    inputs.files(
        fileTree(rootDir) {
            include(
                "**/src/main/java/**/*.java",
                "**/src/main/resources/**/*.java",
                "**/src/tooling/java/**/*.java",
                "plugins/shared/**/src/main/java/**/*.java",
                "packaging/java-installer/listener-src/**/*.java",
                "packaging/java-installer/regression-src/**/*.java",
            )
            exclude(".worktrees/**", ".claude/**", "**/build/**", ".git/**")
        },
        fileTree(rootDir) {
            include("**/build.gradle.kts", "gradle/**/*.gradle.kts")
            exclude(".worktrees/**", ".claude/**", "**/build/**", ".git/**")
        },
    )
    doLast {
        checkModuleBoundaries(rootProject)
    }
    VerificationStamps.apply(this)
}

tasks.register("checkPluginBoundaries") {
    group = "verification"
    description =
        "Verifies every first-party plugin ships SDK-only production bytecode: " +
            "declared dependencies, forbidden class-reference prefixes, and per-plugin source rules."
    dependsOn(pluginBoundaryProjects.map { "${it.path}:classes" })
    dependsOn(
        pluginBoundaryExtras.flatMap { (path, extras) ->
            extras.contractTaskNames().map { "$path:$it" }
        }
    )
    inputs.file("gradle/module-boundaries.gradle.kts")
    inputs.file("gradle/boundaries/plugin-rules.json")
    inputs.file("gradle/boundaries/ratchets.json")
    inputs.file("settings.gradle.kts")
    inputs.file("build.gradle.kts")
    inputs.files(fileTree("runtime/src/main/java/dev/turboism") { include("*/") })
    pluginBoundaryProjects.forEach { plugin ->
        inputs.file(plugin.file("build.gradle.kts"))
        inputs.files(
            fileTree(plugin.layout.buildDirectory.dir("classes/java/main")) {
                include("**/*.class")
            }
        )
        configuredMainJavaSrcDirs(plugin).forEach { dir ->
            inputs.files(fileTree(dir) { include("**/*.java") })
        }
    }
    sharedPluginLibraryProjects.forEach { sharedLib ->
        inputs.file(sharedLib.file("build.gradle.kts"))
        inputs.files(fileTree(sharedLib.file("src/main/java")) { include("**/*.java") })
    }
    doLast {
        checkPluginBoundaries(rootProject, pluginBoundaryProjects, sharedPluginLibraryProjects)
    }
    VerificationStamps.apply(this)
}

tasks.register("checkPluginPermissionAudit") {
    group = "verification"
    description =
        "Cross-checks plugin bytecode JDK risk-boundary calls against manifest permission ids."
    val pluginPermissionAuditJars = pluginBoundaryProjects.associateWith { plugin ->
        plugin.tasks.named("jar", Jar::class.java).flatMap { it.archiveFile }
    }
    inputs.file("gradle/module-boundaries.gradle.kts")
    inputs.file("gradle/boundaries/plugin-rules.json")
    inputs.file("settings.gradle.kts")
    inputs.file(rootProject.file(PermissionVocabulary.RESOURCE_PATH))
    inputs.files(pluginPermissionAuditJars.values)
    pluginBoundaryProjects.forEach { plugin ->
        inputs.file(plugin.file("src/main/resources/META-INF/turboism/plugin.json"))
    }
    doLast { checkPluginPermissionAudit(rootProject, pluginPermissionAuditJars) }
    VerificationStamps.apply(this)
}

private fun checkModuleBoundaries(project: Project) {
    val state = BoundaryState(project.logger)
    project.subprojects.forEach { subproject ->
        checkProjectDependencies(subproject, state)
        checkAsmDependencies(subproject, state)
        scanProductionSources(project, subproject, state)
    }
    checkRuntimeTopPackageClassification(project, state)
    checkRuntimeRuntimeSubPackageClassification(project, state)
    checkRuntimeOptimizationSubPackageClassification(project, state)
    checkRuntimeCubismSubPackageClassification(project, state)
    checkSourceRatchets(project, state)
    checkCoreModulePackageAcyclicity(project, state)
    checkBootstrapSubPackageBoundaries(project, state)
    checkRuntimeSubPackageWaivers(project, state)
    checkOpaqueUserFileRuntime(project, state)
    checkOpaqueUserFileSdk(project, state)
    runtimeRulesConfig.kernelModules().forEach { kernelRule ->
        checkKernelModuleSources(project, kernelRule, state)
        checkKernelModuleBytecode(project, kernelRule, state)
    }
    if (state.failed) {
        throw GradleException("Module boundary checks failed.")
    }
    project.logger.lifecycle("Module boundary checks passed.")
}

private fun isGovernedProductionModule(project: Project): Boolean {
    val path = project.path
    if (
        path == ":runtime" ||
            path == ":plugins" ||
            path == ":plugins:shared" ||
            isDeployablePlugin(path) ||
            isSharedPluginLibrary(path)
    ) {
        return false
    }
    if (path == ":testing" || path.startsWith(":testing:")) {
        return false
    }
    return project.file("src/main/java").isDirectory
}

private fun checkSourceRatchets(root: Project, state: BoundaryState) {
    val rootPath = root.projectDir.toPath()
    val enforceExactEntries = root.name == "turboism-root"
    val defaultMaxFileLines = ratchetsConfig.defaultMaxFileLines()
    ratchetsConfig.directoryRatchets().forEach { spec ->
        SourceRatchetEvaluator.evaluateDirectoryRatchet(rootPath, spec, enforceExactEntries)
            .forEach(state::reject)
    }
    val runtimeDevDir = root.file("runtime/src/main/java/dev/turboism").toPath()
    SourceRatchetEvaluator.evaluateRuntimeTopPackageRatchets(
            runtimeDevDir,
            defaultMaxFileLines,
            ratchetsConfig.runtimeTopPackages(),
            enforceExactEntries,
        )
        .forEach(state::reject)
    val governedModules = root.subprojects.filter { isGovernedProductionModule(it) }
    val moduleRatchets = ratchetsConfig.moduleRatchets()
    if (enforceExactEntries) {
        SourceRatchetEvaluator.verifyModuleRatchetCompleteness(
                governedModules.map { it.path }.toSet(),
                moduleRatchets,
            )
            .forEach(state::reject)
    }
    governedModules.forEach { module ->
        val ratchet = moduleRatchets[module.path]
        if (ratchet != null) {
            SourceRatchetEvaluator.evaluateModuleLineRatchet(
                    module.path,
                    rootPath,
                    module.file("src/main/java").toPath(),
                    defaultMaxFileLines,
                    ratchet,
                    enforceExactEntries,
                )
                .forEach(state::reject)
        }
    }
}

private fun checkCoreModulePackageAcyclicity(root: Project, state: BoundaryState) {
    val enforceExactEntries = root.name == "turboism-root"
    val coreModules =
        root.subprojects
            .filter { it.path == ":runtime" || isGovernedProductionModule(it) }
            .sortedBy { it.path }
    val coreModulePaths = coreModules.map { it.path }.toSet()
    val baselines = ratchetsConfig.packageCycleBaselines()
    val edgeRatchets = ratchetsConfig.packageEdgeRatchets()
    if (enforceExactEntries) {
        baselines.keys
            .filterNot { it in coreModulePaths }
            .sorted()
            .forEach { staleModule ->
                state.reject(
                    "Stale packageCycleBaselines entry in gradle/boundaries/ratchets.json: " +
                        "$staleModule is not a governed core module"
                )
            }
        edgeRatchets.keys
            .filterNot { it in coreModulePaths }
            .sorted()
            .forEach { staleModule ->
                state.reject(
                    "Stale packageEdgeRatchets entry in gradle/boundaries/ratchets.json: " +
                        "$staleModule is not a governed core module"
                )
            }
    }
    coreModules.forEach { module ->
        val mainJavaDir = module.file("src/main/java")
        val moduleSources =
            if (mainJavaDir.isDirectory) {
                mainJavaDir
                    .walkTopDown()
                    .filter { it.isFile && it.name.endsWith(".java") }
                    .sortedBy { it.path }
                    .map { file ->
                        JavaSourceScan.SourceFile(
                            file.relativeTo(root.projectDir).path.replace('\\', '/'),
                            file.readLines(),
                        )
                    }
                    .toList()
            } else {
                emptyList()
            }
        val baseline = baselines[module.path].orEmpty()
        PackageAcyclicityChecker.checkModuleSources(
                module.path,
                moduleSources,
                baseline,
                enforceExactEntries,
            )
            .forEach(state::reject)
        val moduleEdgeLimits = edgeRatchets[module.path].orEmpty()
        if (moduleEdgeLimits.isNotEmpty()) {
            PackageCouplingRatchetChecker.checkModuleSources(
                    module.path,
                    moduleSources,
                    moduleEdgeLimits,
                    enforceExactEntries,
                )
                .forEach(state::reject)
        }
    }
}

private fun checkProjectDependencies(subproject: Project, state: BoundaryState) {
    val config = subproject.configurations.findByName("compileClasspath") ?: return
    when {
        subproject.path == ":sdk" -> {
            checkDeclaredBoundaryDependencies(subproject, setOf(":sdk"), "SDK", state)
            checkResolvedBoundaryComponents(config, subproject, setOf(":sdk"), state)
        }
        subproject.path == ":core-contract" -> {
            checkDeclaredBoundaryDependencies(subproject, setOf(":sdk"), "Core-contract", state)
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(":core-contract", ":sdk"),
                state,
            )
        }
        subproject.path == ":persistence-core" -> {
            checkDeclaredBoundaryDependencies(subproject, setOf(":sdk"), "Persistence-core", state)
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(":persistence-core", ":sdk"),
                state,
            )
        }
        subproject.path == ":compatibility-policy" -> {
            checkDeclaredBoundaryDependencies(
                subproject,
                setOf(":sdk"),
                "Compatibility-policy",
                state,
            )
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(":compatibility-policy", ":sdk"),
                state,
            )
        }
        subproject.path == ":bootstrap" -> {
            checkDeclaredBoundaryDependencies(
                subproject,
                setOf(":runtime", ":sdk", ":core-contract"),
                "Bootstrap",
                state,
            )
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(":bootstrap", ":runtime", ":sdk", ":core-contract"),
                state,
            )
        }
        subproject.path == ":event-processor" -> {
            checkDeclaredBoundaryDependencies(subproject, setOf(":sdk"), "Event-processor", state)
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(":event-processor", ":sdk"),
                state,
            )
        }
        subproject.path == ":runtime" -> {
            checkRuntimePluginDependencies(subproject, config, state)
        }
        subproject.path == ":plugins:shared" -> {
            checkDeclaredBoundaryDependencies(
                subproject,
                emptySet(),
                "Plugin-shared container",
                state,
            )
            checkResolvedBoundaryComponents(config, subproject, setOf(subproject.path), state)
        }
        isSharedPluginLibrary(subproject.path) -> {
            checkDeclaredBoundaryDependencies(
                subproject,
                setOf(":sdk"),
                "Shared plugin library",
                state,
            )
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(subproject.path, ":sdk"),
                state,
            )
        }
        isDeployablePlugin(subproject.path) -> {
            checkDeclaredBoundaryDependencies(
                subproject,
                setOf(":sdk", ":event-processor"),
                "Plugin",
                state,
            )
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(subproject.path, ":sdk"),
                state,
                allowSharedPluginLibraries = true,
            )
        }
    }
}

private fun checkRuntimePluginDependencies(
    subproject: Project,
    config: org.gradle.api.artifacts.Configuration,
    state: BoundaryState,
) {
    subproject.configurations
        .filter { it.name in productionDependencyConfigurations }
        .forEach { configuration ->
            configuration.dependencies.filterIsInstance<ProjectDependency>().forEach { dependency ->
                val path = dependency.dependencyProject.path
                if (path.startsWith(":plugins:")) {
                    state.reject(
                        "Runtime may not depend on plugin component $path from ${configuration.name}"
                    )
                }
            }
        }
    if (state.failed) return
    try {
        config.incoming.resolutionResult.allComponents.forEach { component ->
            val id = component.id
            if (id is ProjectComponentIdentifier && id.projectPath.startsWith(":plugins:")) {
                state.reject(":runtime resolved forbidden plugin component ${id.projectPath}")
            }
        }
    } catch (exception: Exception) {
        state.reject(":runtime dependency identity resolution failed closed: ${exception.message}")
    }
}

private fun admittedPluginExternalComponents(project: Project): Set<String> =
    pluginExternalComponents[project.path].orEmpty()

private fun externalComponentIdentity(dependency: Dependency): String {
    val group = dependency.group ?: return ""
    return "$group:${dependency.name}:${dependency.version}"
}

private fun checkDeclaredBoundaryDependencies(
    project: Project,
    allowedProjectPaths: Set<String>,
    ownerLabel: String,
    state: BoundaryState,
) {
    project.configurations
        .filter { it.name in productionDependencyConfigurations }
        .forEach { configuration ->
            configuration.dependencies.forEach { dependency ->
                if (dependency is ProjectDependency) {
                    val path = dependency.dependencyProject.path
                    val admittedProcessor =
                        ownerLabel == "Plugin" &&
                            configuration.name == "annotationProcessor" &&
                            path == ":event-processor"
                    val admittedSharedLibrary =
                        ownerLabel == "Plugin" &&
                            configuration.name == "pluginShared" &&
                            isSharedPluginLibrary(path)
                    val admitted =
                        admittedSharedLibrary ||
                            (path in allowedProjectPaths &&
                                (path != ":event-processor" || admittedProcessor))
                    if (!admitted) {
                        state.reject(
                            "$ownerLabel ${project.path} may not depend on project component $path " +
                                "from ${configuration.name}"
                        )
                    }
                } else if (
                    externalComponentIdentity(dependency) !in
                        admittedPluginExternalComponents(project)
                ) {
                    state.reject(
                        "$ownerLabel ${project.path} may only declare approved project dependencies; " +
                            "found ${dependencyIdentity(dependency)} in ${configuration.name}"
                    )
                }
            }
        }
}

private fun dependencyIdentity(dependency: Dependency): String =
    "${dependency.javaClass.simpleName}(${dependency.group ?: "<no-group>"}:${dependency.name}:${dependency.version ?: "<no-version>"})"

private fun checkResolvedBoundaryComponents(
    configuration: org.gradle.api.artifacts.Configuration,
    project: Project,
    allowedProjectPaths: Set<String>,
    state: BoundaryState,
    allowSharedPluginLibraries: Boolean = false,
) {
    if (state.failed) return
    try {
        configuration.incoming.resolutionResult.allComponents.forEach { component ->
            val id = component.id
            if (id is ProjectComponentIdentifier) {
                val admitted =
                    id.projectPath in allowedProjectPaths ||
                        (allowSharedPluginLibraries && isSharedPluginLibrary(id.projectPath))
                if (!admitted) {
                    state.reject(
                        "${project.path} resolved forbidden project component ${id.projectPath}"
                    )
                }
            } else {
                val admitted =
                    id is ModuleComponentIdentifier &&
                        "${id.group}:${id.module}:${id.version}" in
                            admittedPluginExternalComponents(project)
                if (!admitted) {
                    state.reject(
                        "${project.path} resolved forbidden non-project component ${id.displayName}"
                    )
                }
            }
        }
    } catch (exception: Exception) {
        state.reject(
            "${project.path} dependency identity resolution failed closed: ${exception.message}"
        )
    }
}

private fun checkAsmDependencies(project: Project, state: BoundaryState) {
    val admittedAsmGroup = "org.ow2." + "asm"
    val dependencies =
        project.configurations
            .flatMap { it.dependencies.toList() }
            .filter { it.group == admittedAsmGroup }
    dependencies.forEach { dependency ->
        val admitted =
            project.path == ":runtime" &&
                dependency.name == "asm" &&
                dependency.version == "9.7.1" &&
                project.configurations.getByName("implementation").dependencies.contains(dependency)
        if (!admitted) {
            state.reject(
                "Only :runtime implementation(${admittedAsmGroup}:asm:9.7.1) is admitted; " +
                    "found ${dependency.group}:${dependency.name}:${dependency.version} in ${project.path}"
            )
        }
    }
}

private fun configuredMainJavaSrcDirs(project: Project): List<java.io.File> {
    val sourceSets = project.extensions.findByType(SourceSetContainer::class.java)
    val mainJavaDirs = sourceSets?.findByName("main")?.java?.srcDirs?.toList().orEmpty()
    return if (mainJavaDirs.isNotEmpty()) {
        mainJavaDirs
    } else {
        listOf(project.file("src/main/java"))
    }
}

private fun scanProductionSources(root: Project, project: Project, state: BoundaryState) {
    (configuredMainJavaSrcDirs(project) +
            listOf(
                project.file("src/main/resources"),
                project.file("src/tooling/java"),
            ))
        .map { it.canonicalFile }
        .distinct()
        .forEach { sourceDir ->
            if (!sourceDir.exists()) {
                return@forEach
            }
            sourceDir
                .walkTopDown()
                .filter { it.isFile && it.extension == "java" }
                .forEach { file ->
                    checkSourceFile(root, project, file, state)
                }
        }
}

private fun checkSourceFile(
    root: Project,
    project: Project,
    file: java.io.File,
    state: BoundaryState,
) {
    val runUniversal = state.claimFile("universal", file)
    val runCommonPool =
        (project.path == ":runtime" || project.path.startsWith(":plugins:")) &&
            state.claimFile("common-pool-async", file)
    val runRestricted =
        (project.path == ":sdk" || project.path.startsWith(":plugins:")) &&
            state.claimFile("restricted-sdk-plugin", file)
    val runHostUiTraversal =
        project.path.startsWith(":plugins:") && state.claimFile("plugin-host-ui-traversal", file)
    val runRuntimeBoundaries =
        project.path == ":runtime" &&
            (file.startsWith(project.file("src/main/java")) ||
                file.startsWith(project.file("src/tooling/java"))) &&
            state.claimFile("runtime-boundaries", file)
    if (
        !runUniversal &&
            !runCommonPool &&
            !runRestricted &&
            !runHostUiTraversal &&
            !runRuntimeBoundaries
    ) {
        return
    }
    val lines = file.readLines()
    val source = JavaSourceScan.SourceFile(file.relativeTo(root.projectDir).toString(), lines)
    if (runUniversal) {
        JavaSourceScan.forbiddenPackageDeclarations(source).forEach(state::reject)
        JavaSourceScan.hostPackageLiterals(source).forEach(state::reject)
        JavaSourceScan.directRuntimeConstructions(source).forEach(state::reject)
    }
    if (runCommonPool) {
        JavaSourceScan.commonPoolAsyncCalls(source).forEach(state::reject)
    }
    if (runRestricted) {
        JavaSourceScan.restrictedImports(source).forEach(state::reject)
        JavaSourceScan.qualifiedReferences(source).forEach(state::reject)
        JavaSourceScan.internalContractReferences(source).forEach(state::reject)
    }
    if (runHostUiTraversal) {
        JavaSourceScan.hostUiTraversal(source).forEach(state::reject)
    }
    if (runRuntimeBoundaries) {
        checkRuntimePackageBoundaries(root, file, source, state)
    }
}

private fun runtimeSourceRelativePath(root: Project, file: java.io.File): String {
    val devRoots =
        listOf(
            root.file("runtime/src/main/java/dev/turboism"),
            root.file("runtime/src/tooling/java/dev/turboism"),
        )
    val devRoot = devRoots.firstOrNull { file.startsWith(it) } ?: return ""
    return file.relativeTo(devRoot).path.replace('\\', '/')
}

private fun checkRuntimePackageBoundaries(
    root: Project,
    file: java.io.File,
    source: JavaSourceScan.SourceFile,
    state: BoundaryState,
) {
    val relative = runtimeSourceRelativePath(root, file)
    val topPackage = relative.substringBefore('/', "")
    if (topPackage.isEmpty()) {
        return
    }
    val references = JavaSourceScan.runtimePackageReferences(source)
    val devTurboismRefs = references.mapNotNull { ref ->
        if (ref.target().startsWith("dev.turboism.")) {
            ref.lineNumber() to ref.target().removePrefix("dev.turboism.")
        } else {
            null
        }
    }
    runtimePackageRules.forEach rules@{ rule ->
        if (topPackage !in rule.sourceTopPackages()) {
            return@rules
        }
        devTurboismRefs.forEach refs@{ (lineNumber, dotted) ->
            val target = dotted.substringBefore('.')
            if (target !in rule.forbiddenTopPackages()) {
                return@refs
            }
            if (target in (runtimePackageWaivers[relative] ?: emptySet())) {
                return@refs
            }
            state.reject(
                "Runtime layering violation in runtime/.../$relative:$lineNumber: " +
                    "dev.turboism.$topPackage must not reference dev.turboism.$target " +
                    "(${rule.message()}); add a runtimePackageWaivers entry only for a documented debt"
            )
        }
    }
    checkRuntimeBytecodeBoundaries(relative, topPackage, source, references, state)
    checkRuntimeSubPackageBoundaries(relative, devTurboismRefs, state)
}

private fun checkRuntimeBytecodeBoundaries(
    relative: String,
    topPackage: String,
    source: JavaSourceScan.SourceFile,
    references: List<JavaSourceScan.QualifiedReference>,
    state: BoundaryState,
) {
    if (topPackage !in runtimeAdmittedBytecodePackages) {
        references.forEach { ref ->
            val target = ref.target()
            if (JavaSourceScan.isBytecodeReference(target)) {
                state.reject(
                    "Runtime bytecode boundary violation in runtime/.../$relative:${ref.lineNumber()}: " +
                        "dev.turboism.$topPackage must not reference $target " +
                        "(keep bytecode verification in mapping and host weaving in adapter)"
                )
            }
        }
    }
    JavaSourceScan.runtimeClassWriterBoundaries(source).forEach(state::reject)
}

private fun checkRuntimeSubPackageBoundaries(
    relative: String,
    devTurboismRefs: List<Pair<Int, String>>,
    state: BoundaryState,
) {
    state.seenRuntimeFiles.add(relative)
    val applicableRules = runtimeSubPackageRules.filter { rule ->
        relative.startsWith(rule.sourcePrefix) &&
            rule.excludedSourcePrefixes.none { relative.startsWith(it) }
    }
    if (applicableRules.isEmpty() || devTurboismRefs.isEmpty()) {
        return
    }
    val waivedPrefixes = runtimeSubPackageWaivers[relative].orEmpty()
    applicableRules.forEach { rule ->
        devTurboismRefs.forEach refs@{ (lineNumber, referenced) ->
            val (forbiddenSlash, forbiddenDotted) =
                rule.forbiddenPrefixPairs.firstOrNull { (_, dotted) ->
                    referenced.startsWith(dotted)
                } ?: return@refs
            val allowedByTarget = rule.allowedTargetDotted.any { referenced.startsWith(it) }
            val allowedBySelf =
                rule.sourcePrefix.startsWith(forbiddenSlash) &&
                    referenced.startsWith(rule.sourceDotted)
            if (allowedByTarget || allowedBySelf) {
                return@refs
            }
            if (forbiddenSlash in waivedPrefixes) {
                state.recordSubPackageWaiverHit(relative, forbiddenSlash)
                return@refs
            }
            state.reject(
                "Runtime sub-package violation in runtime/.../$relative:$lineNumber: " +
                    "${rule.sourcePrefix} must not reference $forbiddenDotted (${rule.message}); " +
                    "add a runtimeSubPackageWaivers entry only for a documented debt"
            )
        }
    }
}

private fun checkRuntimeSubPackageWaivers(root: Project, state: BoundaryState) {
    val enforceMissingFiles = root.name == "turboism-root"
    runtimeSubPackageWaivers.forEach { (relative, waivedPrefixes) ->
        if (relative !in state.seenRuntimeFiles) {
            if (enforceMissingFiles) {
                state.reject(
                    "Stale runtimeSubPackageWaivers entry for runtime/.../$relative: " +
                        "file no longer exists; remove the waiver entry"
                )
            }
            return@forEach
        }
        val hits = state.hitSubPackageWaivers[relative].orEmpty()
        waivedPrefixes
            .filterNot { it in hits }
            .sorted()
            .forEach { prefix ->
                state.reject(
                    "Stale runtimeSubPackageWaivers entry for runtime/.../$relative -> $prefix: " +
                        "import no longer violates any sub-package rule; remove the waiver entry"
                )
            }
    }
}

private fun checkRuntimeRuntimeSubPackageClassification(root: Project, state: BoundaryState) {
    val runtimeRoot = root.file("runtime/src/main/java/dev/turboism/runtime")
    if (!runtimeRoot.isDirectory) {
        return
    }
    val subPackages =
        runtimeRoot.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty().sorted()
    subPackages
        .filterNot { it in runtimeClassifiedRuntimeSubPackages }
        .forEach { pkg ->
            state.reject(
                "Unclassified :runtime sub-package dev.turboism.runtime.$pkg: " +
                    "classify it in gradle/boundaries/runtime-rules.json"
            )
        }
}

private fun checkRuntimeCubismSubPackageClassification(root: Project, state: BoundaryState) {
    val cubismRoots =
        listOf(
            root.file("runtime/src/main/java/dev/turboism/adapter/cubism"),
            root.file("runtime/src/tooling/java/dev/turboism/adapter/cubism"),
        )
    val subPackages = sortedSetOf<String>()
    cubismRoots
        .filter { it.isDirectory }
        .forEach { baseDir ->
            baseDir
                .walkTopDown()
                .filter { it.isDirectory && it != baseDir }
                .forEach { dir ->
                    val rel = dir.relativeTo(baseDir).invariantSeparatorsPath
                    if (rel == "optimization" || rel.startsWith("optimization/")) {
                        return@forEach
                    }
                    val children = dir.listFiles().orEmpty()
                    val hasJava = children.any { it.isFile && it.extension == "java" }
                    val hasSubdirs = children.any { it.isDirectory }
                    if (hasJava || !hasSubdirs) {
                        subPackages.add(rel)
                    }
                }
        }
    subPackages
        .filterNot { it in runtimeClassifiedCubismSubPackages }
        .forEach { pkg ->
            state.reject(
                "Unclassified :runtime adapter.cubism sub-package " +
                    "dev.turboism.adapter.cubism.${pkg.replace('/', '.')}: " +
                    "classify it in gradle/boundaries/runtime-rules.json"
            )
        }
}

private fun checkBootstrapSubPackageBoundaries(root: Project, state: BoundaryState) {
    val bootstrapRoot = root.file("bootstrap/src/main/java/dev/turboism/bootstrap")
    if (!bootstrapRoot.isDirectory) return
    val subPackages =
        bootstrapRoot
            .listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.toSortedSet()
            .orEmpty()
    subPackages
        .filterNot { it in bootstrapClassifiedSubPackages }
        .forEach { pkg ->
            state.reject(
                "Unclassified :bootstrap sub-package dev.turboism.bootstrap.$pkg: " +
                    "classify it in gradle/boundaries/runtime-rules.json"
            )
        }
    bootstrapRoot
        .walkTopDown()
        .filter { it.isFile && it.extension == "java" }
        .forEach { file ->
            val rel = file.relativeTo(bootstrapRoot).invariantSeparatorsPath
            val ownerSubPkg = if ('/' in rel) rel.substringBefore('/') else null
            val references =
                JavaSourceScan.bootstrapPackageReferences(
                    JavaSourceScan.SourceFile(
                        "bootstrap/src/main/java/dev/turboism/bootstrap/$rel",
                        file.readLines(),
                    )
                )
            references.forEach { reference ->
                val referenced = reference.target().removePrefix("dev.turboism.bootstrap.")
                val targetSubPkg =
                    if (
                        '.' in referenced &&
                            referenced.substringBefore('.') in bootstrapClassifiedSubPackages
                    ) {
                        referenced.substringBefore('.')
                    } else {
                        null
                    }
                val violation =
                    when (ownerSubPkg) {
                        "carrier" ->
                            if (targetSubPkg != "carrier") {
                                ":bootstrap carrier sub-package is a pure leaf and must not reference dev.turboism.bootstrap.$referenced"
                            } else {
                                null
                            }
                        "startup" ->
                            if (targetSubPkg != "startup") {
                                ":bootstrap startup sub-package is a pure leaf and must not reference dev.turboism.bootstrap.$referenced"
                            } else {
                                null
                            }
                        "contributor" ->
                            if (
                                targetSubPkg == "startup" ||
                                    targetSubPkg == "carrier" ||
                                    targetSubPkg == "wiring"
                            ) {
                                ":bootstrap contributor sub-package must not reference dev.turboism.bootstrap.$referenced"
                            } else {
                                null
                            }
                        "installer" ->
                            if (
                                targetSubPkg == "contributor" ||
                                    targetSubPkg == "startup" ||
                                    targetSubPkg == "wiring"
                            ) {
                                ":bootstrap installer sub-package must not reference dev.turboism.bootstrap.$referenced"
                            } else {
                                null
                            }
                        "wiring" ->
                            if (
                                targetSubPkg == "contributor" ||
                                    targetSubPkg == "startup" ||
                                    targetSubPkg == "carrier"
                            ) {
                                ":bootstrap wiring sub-package must not reference dev.turboism.bootstrap.$referenced"
                            } else {
                                null
                            }
                        null ->
                            if (targetSubPkg == "contributor") {
                                ":bootstrap root must discover contributors via META-INF/turboism/hooks and must not reference dev.turboism.bootstrap.$referenced"
                            } else if (targetSubPkg == "installer") {
                                ":bootstrap root must stay acyclic below installer and must not reference dev.turboism.bootstrap.$referenced"
                            } else if (targetSubPkg == "wiring") {
                                ":bootstrap root must discover declarative hook wiring via ServiceLoader and must not reference dev.turboism.bootstrap.$referenced"
                            } else {
                                null
                            }
                        else -> null
                    }
                if (violation != null) {
                    state.reject(
                        "bootstrap/src/main/java/dev/turboism/bootstrap/$rel:${reference.lineNumber()}: $violation"
                    )
                }
            }
        }
}

private fun checkRuntimeOptimizationSubPackageClassification(root: Project, state: BoundaryState) {
    val optRoots =
        listOf(
            root.file("runtime/src/main/java/dev/turboism/adapter/cubism/optimization"),
            root.file("runtime/src/tooling/java/dev/turboism/adapter/cubism/optimization"),
        )
    val subPackages =
        optRoots
            .filter { it.isDirectory }
            .flatMap { dir ->
                dir.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty()
            }
            .toSortedSet()
    subPackages
        .filterNot { it in runtimeClassifiedOptimizationSubPackages }
        .forEach { pkg ->
            state.reject(
                "Unclassified :runtime optimization sub-package " +
                    "dev.turboism.adapter.cubism.optimization.$pkg: " +
                    "classify it in gradle/boundaries/runtime-rules.json"
            )
        }
}

private fun checkRuntimeTopPackageClassification(root: Project, state: BoundaryState) {
    val devRoot = root.file("runtime/src/main/java/dev/turboism")
    if (!devRoot.isDirectory) {
        return
    }
    val topPackages =
        devRoot.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty().sorted()
    topPackages
        .filterNot { it in runtimeClassifiedTopPackages }
        .forEach { pkg ->
            state.reject(
                "Unclassified :runtime top-level package dev.turboism.$pkg: " +
                    "classify it in gradle/boundaries/runtime-rules.json"
            )
        }
}

private fun checkOpaqueUserFileRuntime(project: Project, state: BoundaryState) {
    val runtime = project.file("runtime/src/main/java/dev/turboism/userfile")
    if (!runtime.isDirectory) {
        return
    }
    runtime
        .walkTopDown()
        .filter { it.isFile && it.extension == "java" }
        .forEach { file ->
            val source = file.readText()
            val callsPredecessor =
                source.contains("dev.turboism.sdk.ui.FileChooserRequest") ||
                    source.contains("dev.turboism.sdk.ui.UiHostCapabilityService") ||
                    source.contains("requestFile(")
            if (callsPredecessor) {
                state.reject(
                    "Opaque user-file runtime must not call the predecessor string chooser: " +
                        file.relativeTo(project.projectDir)
                )
            }
        }
}

private fun checkOpaqueUserFileSdk(project: Project, state: BoundaryState) {
    val sdkUi = project.file("sdk/src/main/java/dev/turboism/sdk/ui")
    if (!sdkUi.isDirectory) {
        return
    }
    sdkUi
        .walkTopDown()
        .filter { it.isFile && it.name.startsWith("UserFile") && it.extension == "java" }
        .forEach { file ->
            val source = file.readText()
            val exposesLocation =
                source.contains("java.nio.file.Path") ||
                    source.contains("java.io.File") ||
                    source.contains("java.net.URI")
            if (exposesLocation) {
                state.reject(
                    "Opaque user-file SDK must not expose path/file/URI types: " +
                        file.relativeTo(project.projectDir)
                )
            }
        }
}

private fun checkKernelModuleSources(
    root: Project,
    rule: KernelBytecodeScanner.Rule,
    state: BoundaryState,
) {
    val sourceRoot = root.file(rule.sourceDir())
    if (!sourceRoot.isDirectory) {
        state.reject(
            "${rule.ownerLabel()} production sources are missing at " +
                sourceRoot.relativeTo(root.projectDir)
        )
        return
    }
    sourceRoot
        .walkTopDown()
        .filter { it.isFile && it.extension == "java" }
        .forEach { file ->
            val display = file.relativeTo(root.projectDir).toString()
            KernelBytecodeScanner.scanSourceImports(display, file.readLines(), rule)
                .forEach(state::reject)
        }
}

private fun checkKernelModuleBytecode(
    root: Project,
    rule: KernelBytecodeScanner.Rule,
    state: BoundaryState,
) {
    val classesDir =
        root.project(rule.projectPath()).layout.buildDirectory.dir("classes/java/main").get().asFile
    if (!classesDir.isDirectory) {
        state.reject(
            "${rule.ownerLabel()} has no compiled classes at " +
                classesDir.relativeTo(root.projectDir)
        )
        return
    }
    classesDir
        .walkTopDown()
        .filter { it.isFile && it.extension == "class" }
        .forEach { file ->
            val display = file.relativeTo(root.projectDir).toString()
            KernelBytecodeScanner.scanClassBytes(display, file.readBytes(), rule)
                .forEach(state::reject)
        }
}

private fun checkPluginBoundaries(
    root: Project,
    plugins: List<Project>,
    sharedLibraries: List<Project>,
) {
    val state = BoundaryState(root.logger)
    val rootPath = root.projectDir.toPath()
    val enforceExactEntries = root.name == "turboism-root"
    val deployableLimits = ratchetsConfig.deployablePlugins()
    val sharedLibraryLimits = ratchetsConfig.sharedPluginLibraries()
    if (enforceExactEntries) {
        SourceRatchetEvaluator.verifyDeployablePluginRatchetCompleteness(
                plugins.map { it.path }.toSet(),
                deployableLimits,
            )
            .forEach(state::reject)
        SourceRatchetEvaluator.verifySharedPluginLibraryRatchetCompleteness(
                sharedLibraries.map { it.path }.toSet(),
                sharedLibraryLimits,
            )
            .forEach(state::reject)
    }
    plugins.forEach { plugin ->
        checkPluginDependencyScopes(plugin, state)
        checkPluginBytecodeReferences(root, plugin, state)
        checkPluginForbiddenSourceTokens(root, plugin, state)
        checkPluginSubPackageBoundaries(root, plugin, state)
        val pluginRelPrefix =
            plugin.projectDir.relativeTo(root.projectDir).invariantSeparatorsPath + "/"
        ratchetsConfig
            .directoryRatchets()
            .filter { it.directory().startsWith(pluginRelPrefix) }
            .forEach { spec ->
                SourceRatchetEvaluator.evaluateDirectoryRatchet(rootPath, spec, enforceExactEntries)
                    .forEach(state::reject)
            }
        val lineRatchet = deployableLimits[plugin.path]
        if (lineRatchet != null) {
            SourceRatchetEvaluator.evaluatePluginLineRatchet(
                    plugin.path,
                    rootPath,
                    plugin.file("src/main/java").toPath(),
                    lineRatchet,
                    enforceExactEntries,
                )
                .forEach(state::reject)
        }
    }
    sharedLibraries.forEach { sharedLib ->
        checkPluginSubPackageBoundaries(root, sharedLib, state)
        val lineRatchet = sharedLibraryLimits[sharedLib.path]
        if (lineRatchet != null) {
            SourceRatchetEvaluator.evaluatePluginLineRatchet(
                    sharedLib.path,
                    root.projectDir.toPath(),
                    sharedLib.file("src/main/java").toPath(),
                    lineRatchet,
                    enforceExactEntries,
                )
                .forEach(state::reject)
        }
    }
    checkPluginSubPackageWaivers(root, state)
    if (state.failed) {
        throw GradleException("Plugin boundary checks failed.")
    }
    root.logger.lifecycle(
        "Plugin boundary checks passed for ${plugins.size} plugins and ${sharedLibraries.size} shared libraries."
    )
}

private fun checkPluginSubPackageBoundaries(root: Project, plugin: Project, state: BoundaryState) {
    val srcDirs = configuredMainJavaSrcDirs(plugin)
    val pluginSources =
        srcDirs
            .filter { it.isDirectory }
            .flatMap { srcDir ->
                srcDir
                    .walkTopDown()
                    .filter { it.isFile && it.name.endsWith(".java") }
                    .sortedBy { it.path }
                    .map { file ->
                        JavaSourceScan.SourceFile(
                            file.relativeTo(root.projectDir).path.replace('\\', '/'),
                            file.readLines(),
                        )
                    }
                    .toList()
            }
    PackageAcyclicityChecker.checkPluginSources(plugin.path, pluginSources).forEach(state::reject)

    val declaredPackages =
        pluginSources
            .mapNotNull { source ->
                source
                    .lines()
                    .asSequence()
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("package ") && it.endsWith(";") }
                    ?.removePrefix("package ")
                    ?.removeSuffix(";")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            }
            .toSet()

    val spec = pluginSubPackageSpecs[plugin.path]
    if (spec == null) {
        if (declaredPackages.size > 1) {
            state.reject(
                "Missing subPackageSpecs entry for multi-package plugin ${plugin.path} " +
                    "(${declaredPackages.size} packages: ${declaredPackages.sorted().joinToString(", ")}): " +
                    "declare it in gradle/boundaries/plugin-rules.json"
            )
        }
        return
    }
    val pluginWaivers = pluginSubPackageWaivers[plugin.path].orEmpty()
    if (spec.rules.isEmpty() && pluginWaivers.isEmpty()) {
        state.reject(
            "Plugin ${plugin.path} subPackageSpecs entry in gradle/boundaries/plugin-rules.json " +
                "has empty rules and no subPackageWaivers entry; declare explicit sub-package boundary rules"
        )
    }
    srcDirs.forEach { srcDir ->
        val pkgRoot = java.io.File(srcDir, spec.rootPackageSlash)
        if (!pkgRoot.isDirectory) {
            return@forEach
        }
        pkgRoot
            .listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.sorted()
            ?.filterNot { it in spec.classifiedSubPackages }
            ?.forEach { subPkg ->
                state.reject(
                    "Unclassified ${plugin.path} sub-package ${spec.rootPackage}.$subPkg: " +
                        "classify it in gradle/boundaries/plugin-rules.json"
                )
            }
        spec.nestedPackages.forEach { (nestedRel, nestedSpec) ->
            val nestedDir = java.io.File(pkgRoot, nestedRel)
            if (!nestedDir.isDirectory) {
                return@forEach
            }
            val nestedDotted = "${spec.rootPackage}.${nestedRel.replace('/', '.')}"
            nestedDir
                .listFiles()
                ?.filter { it.isDirectory }
                ?.map { it.name }
                ?.sorted()
                ?.filterNot { it in nestedSpec.classifiedSubPackages() }
                ?.forEach { subPkg ->
                    state.reject(
                        "Unclassified ${plugin.path} nested sub-package $nestedDotted.$subPkg: " +
                            "classify it in gradle/boundaries/plugin-rules.json"
                    )
                }
            nestedDir
                .listFiles()
                ?.filter { it.isFile && it.name.endsWith(".java") }
                ?.sortedBy { it.name }
                ?.forEach { directFile ->
                    if (
                        directFile.name != "package-info.java" &&
                            directFile.name !in nestedSpec.allowedRootFiles()
                    ) {
                        state.reject(
                            "Plugin nested-package backflow violation in ${plugin.path} " +
                                "($nestedDotted/${directFile.name}): non-entrypoint production classes " +
                                "must live in a classified sub-package " +
                                "(${nestedSpec.classifiedSubPackages().sorted().joinToString(", ")})"
                        )
                    }
                }
        }
        pkgRoot
            .walkTopDown()
            .filter { it.isFile && it.name.endsWith(".java") }
            .sortedBy { it.path }
            .forEach { file ->
                val relative = file.relativeTo(pkgRoot).path.replace('\\', '/')
                state.recordPluginFile(plugin.path, relative)
                if ('/' !in relative) {
                    if (relative != "package-info.java" && relative !in spec.allowedRootFiles) {
                        state.reject(
                            "Plugin root-package backflow violation in ${plugin.path} (${spec.rootPackage}/$relative): " +
                                "non-entrypoint production classes must live in a classified sub-package " +
                                "(${spec.classifiedSubPackages.sorted().joinToString(", ")})"
                        )
                    }
                    return@forEach
                }
                val applicableRules =
                    spec.rules.filter { rule ->
                        relative.startsWith(rule.sourcePrefix) &&
                            rule.excludedSourcePrefixes.none { relative.startsWith(it) }
                    }
                if (applicableRules.isEmpty()) {
                    return@forEach
                }
                val source =
                    JavaSourceScan.SourceFile(
                        file.relativeTo(root.projectDir).path.replace('\\', '/'),
                        file.readLines(),
                    )
                val pluginRefs =
                    JavaSourceScan.runtimePackageReferences(source).mapNotNull { ref ->
                        if (ref.target().startsWith(spec.rootPackageDotPrefix)) {
                            ref.lineNumber() to ref.target().removePrefix(spec.rootPackageDotPrefix)
                        } else {
                            null
                        }
                    }
                if (pluginRefs.isEmpty()) {
                    return@forEach
                }
                val waivedPrefixes = pluginWaivers[relative].orEmpty()
                applicableRules.forEach { rule ->
                    pluginRefs.forEach refs@{ (lineNumber, referenced) ->
                        val (forbiddenSlash, forbiddenDotted) =
                            rule.forbiddenPrefixPairs.firstOrNull { (_, dotted) ->
                                referenced.startsWith(dotted)
                            } ?: return@refs
                        val allowedByTarget =
                            rule.allowedTargetDotted.any { referenced.startsWith(it) }
                        val allowedBySelf =
                            rule.sourcePrefix.startsWith(forbiddenSlash) &&
                                referenced.startsWith(rule.sourceDotted)
                        if (allowedByTarget || allowedBySelf) {
                            return@refs
                        }
                        if (forbiddenSlash in waivedPrefixes) {
                            state.recordPluginSubPackageWaiverHit(
                                plugin.path,
                                relative,
                                forbiddenSlash,
                            )
                            return@refs
                        }
                        state.reject(
                            "Plugin sub-package violation in ${plugin.path} (${spec.rootPackage}/$relative:$lineNumber): " +
                                "${rule.sourcePrefix} must not reference ${spec.rootPackage}.$forbiddenDotted " +
                                "(${rule.message}); add a pluginSubPackageWaivers entry only for a documented debt"
                        )
                    }
                }
            }
    }
}

private fun checkPluginSubPackageWaivers(root: Project, state: BoundaryState) {
    val enforceMissingFiles = root.name == "turboism-root"
    pluginSubPackageWaivers.forEach { (pluginPath, fileWaivers) ->
        val seenFiles = state.seenPluginFiles[pluginPath].orEmpty()
        val hitMap = state.hitPluginSubPackageWaivers[pluginPath].orEmpty()
        fileWaivers.forEach { (relative, waivedPrefixes) ->
            if (relative !in seenFiles) {
                if (enforceMissingFiles) {
                    state.reject(
                        "Stale pluginSubPackageWaivers entry for $pluginPath ($relative): " +
                            "file no longer exists; remove the waiver entry"
                    )
                }
                return@forEach
            }
            val hits = hitMap[relative].orEmpty()
            waivedPrefixes
                .filterNot { it in hits }
                .sorted()
                .forEach { prefix ->
                    state.reject(
                        "Stale pluginSubPackageWaivers entry for $pluginPath ($relative -> $prefix): " +
                            "import no longer violates any sub-package rule; remove the waiver entry"
                    )
                }
        }
    }
}

private fun checkPluginDependencyScopes(plugin: Project, state: BoundaryState) {
    plugin.configurations
        .filter { it.name in productionDependencyConfigurations }
        .forEach { configuration ->
            configuration.dependencies.forEach { dependency ->
                if (dependency is ProjectDependency) {
                    val path = dependency.dependencyProject.path
                    val admittedSharedLibrary =
                        configuration.name == "pluginShared" && isSharedPluginLibrary(path)
                    if (
                        !admittedSharedLibrary &&
                            path !in pluginDependencyScopes[configuration.name].orEmpty()
                    ) {
                        state.reject(
                            "Plugin ${plugin.path} may not depend on $path from " +
                                "${configuration.name}; plugins take :sdk as compileOnly, " +
                                ":event-processor as annotationProcessor, and :plugins:shared:* as pluginShared"
                        )
                    }
                } else if (
                    externalComponentIdentity(dependency) !in
                        admittedPluginExternalComponents(plugin)
                ) {
                    state.reject(
                        "Plugin ${plugin.path} may not declare non-project dependency " +
                            "${dependencyIdentity(dependency)} in ${configuration.name}"
                    )
                }
            }
        }
}

private fun pluginBoundaryForbiddenDottedRoots(root: Project): Set<String> {
    val runtimeRoot = root.file("runtime/src/main/java/dev/turboism")
    val runtimePackages =
        runtimeRoot.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty()
    return runtimePackages.toSet() + pluginBoundaryForbiddenDottedExtras
}

private fun checkPluginBytecodeReferences(root: Project, plugin: Project, state: BoundaryState) {
    val classesDir = plugin.layout.buildDirectory.dir("classes/java/main").get().asFile
    if (!classesDir.isDirectory) {
        state.reject(
            "Plugin ${plugin.path} has no compiled classes at ${classesDir.relativeTo(root.projectDir)}"
        )
        return
    }
    val forbiddenDottedRoots = pluginBoundaryForbiddenDottedRoots(root)
    val allowedRoots =
        pluginBoundaryExtras[plugin.path]?.allowedBinaryRoots() ?: pluginBoundaryAllowedRoots
    classesDir
        .walkTopDown()
        .filter { it.isFile && it.extension == "class" }
        .forEach { classFile ->
            PluginClassReferences.scan(
                    classFile.relativeTo(root.projectDir).toString(),
                    classFile.readBytes(),
                    forbiddenDottedRoots,
                    allowedRoots,
                )
                .forEach(state::reject)
        }
}

private fun checkPluginForbiddenSourceTokens(root: Project, plugin: Project, state: BoundaryState) {
    val extras = pluginBoundaryExtras[plugin.path] ?: return
    val ruleFamily = "plugin-forbidden-tokens:${plugin.path}"
    configuredMainJavaSrcDirs(plugin)
        .map { it.canonicalFile }
        .distinct()
        .forEach sourceRoots@{ sourceRoot ->
            if (!sourceRoot.isDirectory) return@sourceRoots
            sourceRoot
                .walkTopDown()
                .filter { it.isFile && it.extension == "java" }
                .forEach files@{ source ->
                    if (!state.claimFile(ruleFamily, source)) {
                        return@files
                    }
                    val text = source.readText()
                    extras.forbiddenSourceTokens().forEach { token ->
                        if (token in text) {
                            state.reject(
                                "${source.relativeTo(root.projectDir)}: forbidden production token $token"
                            )
                        }
                    }
                }
        }
}

private fun checkPluginPermissionAudit(
    root: Project,
    pluginJars: Map<Project, Provider<RegularFile>>,
) {
    val state = BoundaryState(root.logger)
    val vocabulary = PermissionVocabulary.read(root.projectDir.toPath())
    val unexported = PluginPermissionAudit.boundaryPermissions() - vocabulary.toSet()
    if (unexported.isNotEmpty()) {
        state.reject(
            "Plugin permission audit rules name ids the SDK vocabulary does not export: $unexported"
        )
    }
    pluginJars.forEach { (plugin, archive) ->
        val descriptor = plugin.file("src/main/resources/META-INF/turboism/plugin.json")
        val declared = PluginPermissionAudit.declaredPermissionIds(descriptor.readText())
        val jarFile = archive.get().asFile
        val jarRelativePath = jarFile.relativeTo(root.projectDir).invariantSeparatorsPath
        val classes =
            try {
                PluginJarClasses.read(jarFile.toPath(), jarRelativePath)
            } catch (failure: IOException) {
                state.reject("Cannot audit ${plugin.path} at $jarRelativePath: ${failure.message}")
                return@forEach
            }
        val waivers = pluginPermissionAuditWaivers[plugin.path].orEmpty()
        PluginPermissionAudit.audit(plugin.path, classes, declared, waivers).forEach(state::reject)
    }
    if (state.failed) {
        throw GradleException("Plugin permission audit failed.")
    }
    root.logger.lifecycle("Plugin permission audit passed for ${pluginJars.size} plugins.")
}
