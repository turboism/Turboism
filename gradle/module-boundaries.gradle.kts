import dev.turboism.gradle.internal.VerificationStamps
import dev.turboism.gradle.internal.boundary.BoundaryConfigLoader
import dev.turboism.gradle.internal.boundary.BoundaryModelSnapshots
import dev.turboism.gradle.internal.boundary.CheckModuleBoundariesTask
import dev.turboism.gradle.internal.boundary.CheckPluginBoundariesTask
import dev.turboism.gradle.internal.boundary.CheckPluginPermissionAuditTask
import dev.turboism.gradle.internal.boundary.PermissionVocabulary
import org.gradle.api.Project
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.jvm.tasks.Jar

private val isFullRepositoryBuild = rootProject.name == "turboism-root"
private val knownBoundaryProjectSet =
    if (isFullRepositoryBuild) rootProject.allprojects.map { it.path }.toSet() else emptySet()

private val ratchetsJsonFile = rootProject.file("gradle/boundaries/ratchets.json")
private val runtimeRulesJsonFile = rootProject.file("gradle/boundaries/runtime-rules.json")
private val pluginRulesJsonFile = rootProject.file("gradle/boundaries/plugin-rules.json")

private val runtimeRulesConfig =
    BoundaryConfigLoader.loadRuntimeRules(runtimeRulesJsonFile.toPath(), knownBoundaryProjectSet)
private val pluginRulesConfig =
    BoundaryConfigLoader.loadPluginRules(pluginRulesJsonFile.toPath(), knownBoundaryProjectSet)

private val pluginBoundaryProjects =
    rootProject.subprojects.filter { BoundaryModelSnapshots.isDeployablePlugin(it.path) }
private val sharedPluginLibraryProjects =
    rootProject.subprojects.filter { BoundaryModelSnapshots.isSharedPluginLibrary(it.path) }

private fun configuredMainJavaSrcDirs(project: Project): List<java.io.File> {
    val sourceSets = project.extensions.findByType(SourceSetContainer::class.java)
    val configured = sourceSets?.findByName("main")?.java?.srcDirs?.toList().orEmpty()
    return if (configured.isNotEmpty()) configured else listOf(project.file("src/main/java"))
}

tasks.register<CheckModuleBoundariesTask>("checkModuleBoundaries") {
    group = "verification"
    description =
        "Verifies SDK/runtime/plugin dependency direction and host-internal import boundaries."
    rootDirPath.set(rootDir.absolutePath)
    rootProjectName.set(rootProject.name)
    knownBoundaryProjects.set(knownBoundaryProjectSet)
    boundaryScriptFile.set(file("gradle/module-boundaries.gradle.kts"))
    ratchetsConfigFile.set(ratchetsJsonFile)
    runtimeRulesConfigFile.set(runtimeRulesJsonFile)
    pluginRulesConfigFile.set(pluginRulesJsonFile)
    settingsFile.set(file("settings.gradle.kts"))

    val kernelModules = runtimeRulesConfig.kernelModules()
    dependsOn(kernelModules.map { "${it.projectPath()}:classes" })
    kernelClassesDirPaths.set(
        provider {
            kernelModules.associate { kernel ->
                kernel.projectPath() to
                    project(kernel.projectPath())
                        .layout
                        .buildDirectory
                        .dir("classes/java/main")
                        .get()
                        .asFile
                        .absolutePath
            }
        }
    )
    kernelClassFiles.from(
        kernelModules.map { kernel ->
            fileTree(project(kernel.projectPath()).layout.buildDirectory.dir("classes/java/main")) {
                include("**/*.class")
            }
        }
    )
    scannedSourceFiles.from(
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
    subprojectSnapshots.set(
        provider { BoundaryModelSnapshots.collectSubprojectSnapshots(rootProject) }
    )
    stampFile.set(VerificationStamps.stampFile(this))
}

tasks.register<CheckPluginBoundariesTask>("checkPluginBoundaries") {
    group = "verification"
    description =
        "Verifies every first-party plugin ships SDK-only production bytecode: " +
            "declared dependencies, forbidden class-reference prefixes, and per-plugin source rules."
    rootDirPath.set(rootDir.absolutePath)
    rootProjectName.set(rootProject.name)
    knownBoundaryProjects.set(knownBoundaryProjectSet)
    boundaryScriptFile.set(file("gradle/module-boundaries.gradle.kts"))
    pluginRulesConfigFile.set(pluginRulesJsonFile)
    ratchetsConfigFile.set(ratchetsJsonFile)
    settingsFile.set(file("settings.gradle.kts"))
    rootBuildFile.set(file("build.gradle.kts"))

    dependsOn(pluginBoundaryProjects.map { "${it.path}:classes" })
    dependsOn(
        pluginRulesConfig.boundaryExtras().flatMap { (path, extras) ->
            extras.contractTaskNames().map { "$path:$it" }
        }
    )
    boundaryInputs.from(fileTree("runtime/src/main/java/dev/turboism") { include("*/") })
    pluginBoundaryProjects.forEach { plugin ->
        boundaryInputs.from(plugin.file("build.gradle.kts"))
        boundaryInputs.from(
            fileTree(plugin.layout.buildDirectory.dir("classes/java/main")) {
                include("**/*.class")
            }
        )
        configuredMainJavaSrcDirs(plugin).forEach { dir ->
            boundaryInputs.from(fileTree(dir) { include("**/*.java") })
        }
    }
    sharedPluginLibraryProjects.forEach { sharedLib ->
        boundaryInputs.from(sharedLib.file("build.gradle.kts"))
        boundaryInputs.from(fileTree(sharedLib.file("src/main/java")) { include("**/*.java") })
    }
    pluginSnapshots.set(
        provider {
            pluginBoundaryProjects.map { BoundaryModelSnapshots.snapshotProject(it) }
        }
    )
    sharedLibrarySnapshots.set(
        provider {
            sharedPluginLibraryProjects.map { BoundaryModelSnapshots.snapshotProject(it) }
        }
    )
    stampFile.set(VerificationStamps.stampFile(this))
}

tasks.register<CheckPluginPermissionAuditTask>("checkPluginPermissionAudit") {
    group = "verification"
    description =
        "Cross-checks plugin bytecode JDK risk-boundary calls against manifest permission ids."
    rootDirPath.set(rootDir.absolutePath)
    rootProjectName.set(rootProject.name)
    knownBoundaryProjects.set(knownBoundaryProjectSet)
    boundaryScriptFile.set(file("gradle/module-boundaries.gradle.kts"))
    pluginRulesConfigFile.set(pluginRulesJsonFile)
    settingsFile.set(file("settings.gradle.kts"))
    permissionVocabularyFile.set(rootProject.file(PermissionVocabulary.RESOURCE_PATH))

    val pluginJars = pluginBoundaryProjects.associateWith { plugin ->
        plugin.tasks.named("jar", Jar::class.java).flatMap { it.archiveFile }
    }
    pluginJarFiles.from(pluginJars.values)
    pluginDescriptorFiles.from(
        pluginBoundaryProjects.map { it.file("src/main/resources/META-INF/turboism/plugin.json") }
    )
    pluginAuditEntries.set(
        provider {
            pluginJars.map { (plugin, jarProvider) ->
                BoundaryModelSnapshots.PluginPermissionAuditEntry(
                    plugin.path,
                    plugin.file("src/main/resources/META-INF/turboism/plugin.json").absolutePath,
                    jarProvider.get().asFile.absolutePath,
                )
            }
        }
    )
    stampFile.set(VerificationStamps.stampFile(this))
}
