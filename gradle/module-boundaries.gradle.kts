import dev.turboism.gradle.internal.VerificationStamps
import dev.turboism.gradle.internal.boundary.BoundaryConfigLoader
import dev.turboism.gradle.internal.boundary.JavaSourceScan
import dev.turboism.gradle.internal.boundary.PermissionConvergenceRatchetEvaluator
import dev.turboism.gradle.internal.boundary.PermissionVocabulary
import dev.turboism.gradle.internal.boundary.PluginClassReferences
import dev.turboism.gradle.internal.boundary.PluginJarClasses
import dev.turboism.gradle.internal.boundary.PluginPermissionAudit
import dev.turboism.gradle.internal.boundary.RuntimeBoundaryScanner
import dev.turboism.gradle.internal.boundary.SourceRatchetEvaluator
import dev.turboism.gradle.internal.boundary.SubPackageRuleEvaluator
import java.io.IOException
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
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
    val waivers = SubPackageRuleEvaluator.WaiverTracker()
    private val scannedFilesByFamily = mutableMapOf<String, MutableSet<String>>()

    fun reject(message: String) {
        logger.error(message)
        failed = true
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

private val runtimeSubPackageRules =
    SubPackageRuleEvaluator.buildRuntimeSubPackageRules(runtimeRulesConfig)
private val pluginBoundaryAllowedRoots = pluginRulesConfig.allowedBinaryRoots()
private val pluginBoundaryAllowedPrefixes = pluginRulesConfig.allowedBinaryPrefixes()
private val pluginBoundaryForbiddenPrefixes = pluginRulesConfig.forbiddenBinaryPrefixes()
private val pluginBoundaryForbiddenDottedExtras = pluginRulesConfig.forbiddenDottedExtras()
private val pluginDependencyScopes = pluginRulesConfig.dependencyScopes()
private val pluginExternalComponents = pluginRulesConfig.externalComponents()
private val pluginBoundaryExtras = pluginRulesConfig.boundaryExtras()
private val pluginSubPackageSpecs = pluginRulesConfig.subPackageSpecs()
private val pluginSubPackageWaivers = pluginRulesConfig.subPackageWaivers()
private val pluginPermissionAuditWaivers = pluginRulesConfig.permissionAuditWaivers()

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
    doLast { checkModuleBoundaries(rootProject) }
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
    val rootPath = project.projectDir.toPath()
    val enforceExactEntries = project.name == "turboism-root"
    project.subprojects.forEach { subproject ->
        checkProjectDependencies(subproject, state)
        checkAsmDependencies(subproject, state)
        scanProductionSources(project, subproject, state)
    }
    RuntimeBoundaryScanner.checkRuntimeTopPackageClassification(
            rootPath,
            runtimeRulesConfig.classifiedTopPackages(),
        )
        .forEach(state::reject)
    RuntimeBoundaryScanner.checkRuntimeRuntimeSubPackageClassification(
            rootPath,
            runtimeRulesConfig.classifiedRuntimeSubPackages(),
        )
        .forEach(state::reject)
    RuntimeBoundaryScanner.checkRuntimeOptimizationSubPackageClassification(
            rootPath,
            runtimeRulesConfig.classifiedOptimizationSubPackages(),
        )
        .forEach(state::reject)
    RuntimeBoundaryScanner.checkRuntimeCubismSubPackageClassification(
            rootPath,
            runtimeRulesConfig.cubismSubPackageAllowedTargets().keys,
        )
        .forEach(state::reject)
    checkSourceRatchets(project, state)
    val coreModules =
        project.subprojects
            .filter { it.path == ":runtime" || isGovernedProductionModule(it) }
            .associate { it.path to it.file("src/main/java").toPath() }
    RuntimeBoundaryScanner.checkCoreModulePackageGraph(
            rootPath,
            coreModules,
            ratchetsConfig,
            enforceExactEntries,
        )
        .forEach(state::reject)
    RuntimeBoundaryScanner.checkBootstrapSubPackageBoundaries(
            rootPath,
            runtimeRulesConfig.bootstrapClassifiedSubPackages(),
        )
        .forEach(state::reject)
    SubPackageRuleEvaluator.checkRuntimeSubPackageWaivers(
            runtimeRulesConfig.subPackageWaivers(),
            state.waivers,
            enforceExactEntries,
        )
        .forEach(state::reject)
    RuntimeBoundaryScanner.checkOpaqueUserFileRuntime(rootPath).forEach(state::reject)
    RuntimeBoundaryScanner.checkOpaqueUserFileSdk(rootPath).forEach(state::reject)
    runtimeRulesConfig.kernelModules().forEach { kernelRule ->
        RuntimeBoundaryScanner.checkKernelModuleSources(rootPath, kernelRule).forEach(state::reject)
        val classesDir =
            project
                .project(kernelRule.projectPath())
                .layout
                .buildDirectory
                .dir("classes/java/main")
                .get()
                .asFile
                .toPath()
        RuntimeBoundaryScanner.checkKernelModuleBytecode(rootPath, classesDir, kernelRule)
            .forEach(state::reject)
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
    if (path == ":testing") {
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
    PermissionConvergenceRatchetEvaluator.evaluate(
            rootPath,
            ratchetsConfig.permissionConvergence(),
            enforceExactEntries,
        )
        .forEach(state::reject)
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
    val coreModules =
        root.subprojects
            .filter { it.path == ":runtime" || isGovernedProductionModule(it) }
            .associate { it.path to it.file("src/main/java").toPath() }
    SourceRatchetEvaluator.evaluateUnmanagedHighDensityCoreDirectories(
            rootPath,
            coreModules,
            ratchetsConfig.directoryRatchets(),
            SourceRatchetEvaluator.UNMANAGED_CORE_DIRECTORY_FILE_THRESHOLD,
        )
        .forEach(state::reject)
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
        subproject.path == ":core-io" -> {
            checkDeclaredBoundaryDependencies(subproject, emptySet(), "Core-io", state)
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(":core-io"),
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
        subproject.path == ":runtime" -> checkRuntimePluginDependencies(subproject, config, state)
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
                setOf(subproject.path, ":sdk", ":core-io"),
                state,
                allowSharedPluginLibraries = true,
            )
        }
    }
}

private fun checkRuntimePluginDependencies(
    subproject: Project,
    config: Configuration,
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
                            (isSharedPluginLibrary(path) || path == ":core-io")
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
    configuration: Configuration,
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
    project.configurations
        .flatMap { it.dependencies.toList() }
        .filter { it.group == admittedAsmGroup }
        .forEach { dependency ->
            val admitted =
                project.path == ":runtime" &&
                    dependency.name == "asm" &&
                    dependency.version == "9.7.1" &&
                    project.configurations
                        .getByName("implementation")
                        .dependencies
                        .contains(dependency)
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
    return if (mainJavaDirs.isNotEmpty()) mainJavaDirs else listOf(project.file("src/main/java"))
}

private fun scanProductionSources(root: Project, project: Project, state: BoundaryState) {
    (configuredMainJavaSrcDirs(project) +
            listOf(project.file("src/main/resources"), project.file("src/tooling/java")))
        .map { it.canonicalFile }
        .distinct()
        .forEach { sourceDir ->
            if (!sourceDir.exists()) return@forEach
            sourceDir
                .walkTopDown()
                .filter { it.isFile && it.extension == "java" }
                .forEach { file -> checkSourceFile(root, project, file, state) }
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
    val runPluginSharedUtilities =
        isDeployablePlugin(project.path) && state.claimFile("plugin-shared-utilities", file)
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
            !runPluginSharedUtilities &&
            !runRuntimeBoundaries
    ) {
        return
    }
    val source =
        JavaSourceScan.SourceFile(file.relativeTo(root.projectDir).toString(), file.readLines())
    if (runUniversal) {
        JavaSourceScan.forbiddenPackageDeclarations(source).forEach(state::reject)
        JavaSourceScan.hostPackageLiterals(source).forEach(state::reject)
        JavaSourceScan.directRuntimeConstructions(source).forEach(state::reject)
        JavaSourceScan.directOsNameReads(source).forEach(state::reject)
        JavaSourceScan.rawAtomicMoveCalls(source).forEach(state::reject)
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
    if (runPluginSharedUtilities) {
        JavaSourceScan.rawPluginEscapeKeyStrokes(source).forEach(state::reject)
        JavaSourceScan.rawPluginRecursiveDeletes(source).forEach(state::reject)
    }
    if (runRuntimeBoundaries) {
        JavaSourceScan.rawEdtDispatchCalls(source).forEach(state::reject)
        val relative = runtimeSourceRelativePath(root, file)
        if (relative.isNotEmpty()) {
            SubPackageRuleEvaluator.checkRuntimePackageBoundaries(
                    relative,
                    source,
                    runtimeRulesConfig,
                    runtimeSubPackageRules,
                    state.waivers,
                )
                .forEach(state::reject)
        }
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
        checkPluginSharedUtilityBoundaries(root, plugin, state)
        SubPackageRuleEvaluator.checkPluginSubPackageBoundaries(
                rootPath,
                plugin.path,
                configuredMainJavaSrcDirs(plugin).map { it.toPath() },
                pluginSubPackageSpecs[plugin.path],
                pluginSubPackageWaivers[plugin.path],
                state.waivers,
            )
            .forEach(state::reject)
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
        SubPackageRuleEvaluator.checkPluginSubPackageBoundaries(
                rootPath,
                sharedLib.path,
                configuredMainJavaSrcDirs(sharedLib).map { it.toPath() },
                pluginSubPackageSpecs[sharedLib.path],
                pluginSubPackageWaivers[sharedLib.path],
                state.waivers,
            )
            .forEach(state::reject)
        val lineRatchet = sharedLibraryLimits[sharedLib.path]
        if (lineRatchet != null) {
            SourceRatchetEvaluator.evaluatePluginLineRatchet(
                    sharedLib.path,
                    rootPath,
                    sharedLib.file("src/main/java").toPath(),
                    lineRatchet,
                    enforceExactEntries,
                )
                .forEach(state::reject)
        }
    }
    SubPackageRuleEvaluator.checkPluginSubPackageWaivers(
            pluginSubPackageWaivers,
            state.waivers,
            enforceExactEntries,
        )
        .forEach(state::reject)
    if (state.failed) {
        throw GradleException("Plugin boundary checks failed.")
    }
    root.logger.lifecycle(
        "Plugin boundary checks passed for ${plugins.size} plugins and ${sharedLibraries.size} shared libraries."
    )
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
                    pluginBoundaryAllowedPrefixes,
                    pluginBoundaryForbiddenPrefixes,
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
                    if (!state.claimFile(ruleFamily, source)) return@files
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

private fun checkPluginSharedUtilityBoundaries(
    root: Project,
    plugin: Project,
    state: BoundaryState,
) {
    val ruleFamily = "plugin-shared-utilities:${plugin.path}"
    configuredMainJavaSrcDirs(plugin)
        .map { it.canonicalFile }
        .distinct()
        .forEach sourceRoots@{ sourceRoot ->
            if (!sourceRoot.isDirectory) return@sourceRoots
            sourceRoot
                .walkTopDown()
                .filter { it.isFile && it.extension == "java" }
                .forEach files@{ file ->
                    if (!state.claimFile(ruleFamily, file)) return@files
                    val source =
                        JavaSourceScan.SourceFile(
                            file.relativeTo(root.projectDir).toString(),
                            file.readLines(),
                        )
                    JavaSourceScan.rawPluginEscapeKeyStrokes(source).forEach(state::reject)
                    JavaSourceScan.rawPluginRecursiveDeletes(source).forEach(state::reject)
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
