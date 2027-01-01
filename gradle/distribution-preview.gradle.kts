import dev.turboism.gradle.internal.TaskSupport
import dev.turboism.gradle.internal.VerificationStamps
import java.io.File
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.Sync
import org.gradle.jvm.tasks.Jar

private val resolvedWorktreeId = rootProject.extra["turboismResolvedWorktreeId"] as String
private val previewBundleOutputDir = layout.buildDirectory.dir("preview/$resolvedWorktreeId")
private val performanceProbeValidationOutputDir =
    layout.buildDirectory.dir("validation/$resolvedWorktreeId/performance-probe")

private fun isSharedPluginLibrary(project: Project): Boolean =
    project.path.startsWith(":plugins:shared:")

private fun isDeployablePlugin(project: Project): Boolean =
    project.path.startsWith(":plugins:") &&
        project.path != ":plugins:shared" &&
        !isSharedPluginLibrary(project)

private fun isProtocolBoundaryPluginProject(project: Project): Boolean =
    isDeployablePlugin(project) || isSharedPluginLibrary(project)

private fun Project.protocolBoundaryProductionProjects() = subprojects.filter {
    it.path == ":sdk" || isProtocolBoundaryPluginProject(it)
}

private fun configurePreviewSource(
    task: Sync,
    previewDirectory: Provider<org.gradle.api.file.Directory>,
) {
    task.into(previewDirectory)
    configurePreviewAgentJar(task)
    configurePreviewInspectorJar(task)
    configurePreviewRecentPreviewJar(task)
    configurePreviewRecentProjectBoardJar(task)
    configurePreviewPerfStatsJar(task)
    configurePreviewThemeJar(task)
    configureScenePaletteEnhancerJar(task)
    configurePreviewMeshJar(task)
    configurePreviewSdkJar(task)
    task.from("scripts/preview/launch-cubism-turboism.bat")
    task.from("scripts/preview/launch-cubism-turboism.ps1")
    task.from("scripts/preview/run-preview.bat")
    task.from("packaging/README-preview.md") { rename { "README.md" } }
}

private fun configurePreviewAgentJar(task: Sync) {
    task.from(project(":bootstrap").tasks.named<Jar>("jar").flatMap { it.archiveFile })
}

private fun configurePreviewInspectorJar(task: Sync) {
    task.from(
        project(":plugins:project-inspector").tasks.named<Jar>("jar").flatMap { it.archiveFile }
    ) {
        into("plugins")
        rename { "project-inspector.jar" }
    }
}

private fun configurePreviewRecentPreviewJar(task: Sync) {
    task.from(
        project(":plugins:recent-preview").tasks.named<Jar>("jar").flatMap { it.archiveFile }
    ) {
        into("plugins")
        rename { "recent-preview.jar" }
    }
}

private fun configurePreviewRecentProjectBoardJar(task: Sync) {
    task.from(
        project(":plugins:recent-project-board").tasks.named<Jar>("jar").flatMap { it.archiveFile }
    ) {
        into("plugins")
        rename { "recent-project-board.jar" }
    }
}

private fun configurePreviewPerfStatsJar(task: Sync) {
    task.from(project(":plugins:perf-stats").tasks.named<Jar>("jar").flatMap { it.archiveFile }) {
        into("plugins")
        rename { "perf-stats.jar" }
    }
}

private fun configurePreviewThemeJar(task: Sync) {
    task.from(project(":plugins:ui-theme").tasks.named<Jar>("jar").flatMap { it.archiveFile }) {
        into("plugins")
        rename { "ui-theme.jar" }
    }
}

private fun configureScenePaletteEnhancerJar(task: Sync) {
    task.from(
        project(":plugins:scene-palette-enhancer").tasks.named<Jar>("jar").flatMap {
            it.archiveFile
        }
    ) {
        into("plugins")
        rename { "scene-palette-enhancer.jar" }
    }
}

private fun configurePreviewMeshJar(task: Sync) {
    task.from(
        project(":plugins:artmesh-mirror").tasks.named<Jar>("jar").flatMap { it.archiveFile }
    ) {
        into("plugins")
        rename { "artmesh-mirror.jar" }
    }
    task.from(
        project(":plugins:selection-brush").tasks.named<Jar>("jar").flatMap { it.archiveFile }
    ) {
        into("plugins")
        rename { "selection-brush.jar" }
    }
    task.from(
        project(":plugins:geometric-mesh-layout").tasks.named<Jar>("jar").flatMap { it.archiveFile }
    ) {
        into("plugins")
        rename { "geometric-mesh-layout.jar" }
    }
    task.from(
        project(":plugins:mesh-edit-mirror-axis-enhance").tasks.named<Jar>("jar").flatMap {
            it.archiveFile
        }
    ) {
        into("plugins")
        rename { "mesh-edit-mirror-axis-enhance.jar" }
    }
}

private fun configurePreviewSdkJar(task: Sync) {
    task.from(project(":sdk").tasks.named<Jar>("jar").flatMap { it.archiveFile }) {
        into("graal/lib")
    }
}

tasks.register<Exec>("checkDistributionProtocolContract") {
    group = "verification"
    description =
        "Verifies protocol fixtures, package privacy, source boundaries, and compiled module boundaries."
    val productionProjects = protocolBoundaryProductionProjects()
    dependsOn(":runtime:protocolRecordValidationTest")
    dependsOn(productionProjects.map { it.tasks.named("classes") })
    inputs.file("scripts/test/test_distribution_protocol_contract.sh")
    inputs.files(
        fileTree("runtime/src/main/java/dev/turboism/distribution/record") { include("**/*.java") },
        fileTree("runtime/src/test/java/dev/turboism/distribution/record") { include("**/*.java") },
        fileTree("runtime/src/test/resources/fixtures/schema/distribution-protocol-v1") {
            include("**/*.json")
        },
        fileTree("sdk/src/main/java") { include("**/*.java") },
        fileTree("plugins") {
            include("**/src/main/java/**/*.java")
            exclude("**/build/**", "**/.gradle/**", "**/prototypes/**", "**/fixtures/**")
        },
    )
    inputs.files(productionProjects.map { it.layout.buildDirectory.dir("classes/java/main") })
    environment("TURBOISM_SKIP_GRADLE_MODEL", "1")
    environment(
        "TURBOISM_SDK_CLASSES_DIR",
        project(":sdk").layout.buildDirectory.dir("classes/java/main").get().asFile,
    )
    environment("TURBOISM_PLUGIN_CLASSES_DIRS", pluginClassesDirectories(productionProjects))
    VerificationStamps.apply(this)
    commandLine("bash", "scripts/test/test_distribution_protocol_contract.sh")
}

private fun pluginClassesDirectories(projects: List<Project>): String =
    projects.filter(::isProtocolBoundaryPluginProject).joinToString(File.pathSeparator) {
        it.layout.buildDirectory.dir("classes/java/main").get().asFile.absolutePath
    }

val previewBundle by
    tasks.registering(Sync::class) {
        group = "distribution"
        description = "Build the relocatable Turboism 0.1 Developer Preview directory."
        dependsOn(
            ":bootstrap:jar",
            ":plugins:project-inspector:jar",
            ":plugins:recent-preview:jar",
            ":plugins:recent-project-board:jar",
            ":plugins:perf-stats:jar",
            ":plugins:ui-theme:jar",
            ":plugins:scene-palette-enhancer:jar",
            ":plugins:mesh-edit-mirror-axis-enhance:jar",
            ":plugins:selection-brush:jar",
            ":plugins:geometric-mesh-layout:jar",
            ":plugins:artmesh-mirror:jar",
            ":sdk:jar",
        )
        val bundleDir = previewBundleOutputDir
        configurePreviewSource(this, bundleDir)
        doLast {
            listOf("plugin-data", "state", "logs").forEach {
                bundleDir.get().asFile.resolve(it).mkdirs()
            }
        }
    }

val performanceProbeValidationBundle by
    tasks.registering(Sync::class) {
        group = "distribution"
        description = "Build the validation-only Cubism performance probe bundle."
        dependsOn(":bootstrap:performanceProbeAgentJar", ":bootstrap:performanceProbeCarrierJar")
        val validationDir = performanceProbeValidationOutputDir
        into(validationDir)
        from(
            project(":bootstrap").tasks.named<Jar>("performanceProbeAgentJar").flatMap {
                it.archiveFile
            }
        ) {
            rename { "turboism-agent.jar" }
        }
        from(
            project(":bootstrap").tasks.named<Jar>("performanceProbeCarrierJar").flatMap {
                it.archiveFile
            }
        ) {
            into("lib")
        }
        doLast {
            listOf("plugins", "plugin-data", "state", "logs").forEach {
                validationDir.get().asFile.resolve(it).mkdirs()
            }
        }
    }

val previewBootstrapBridgeTest by
    tasks.registering(JavaExec::class) {
        group = "verification"
        description =
            "Proves the distributed agent exposes the mesh-mirror ingress to bootstrap lookup."
        dependsOn(previewBundle, ":bootstrap:testClasses")
        val bootstrapTests =
            project(":bootstrap").extensions.getByType<SourceSetContainer>().named("test")
        classpath(bootstrapTests.map { it.output })
        mainClass.set("dev.turboism.bootstrap.BootstrapBridgeVisibilityMain")
        val agentJar = previewBundleOutputDir.map { it.file("turboism-agent.jar") }
        inputs.file(agentJar)
        jvmArgumentProviders.add(
            TaskSupport.JavaAgentArgProvider(agentJar, "hostClass=missing.Host;timeoutSeconds=1")
        )
        VerificationStamps.apply(this)
    }

tasks.register<TaskSupport.CheckPreviewBundleLayoutTask>("checkPreviewBundleLayout") {
    group = "verification"
    description =
        "Build and verify the minimum Turboism 0.1 preview bundle layout and probe package isolation."
    dependsOn(previewBundle, performanceProbeValidationBundle)
    previewBundleDir.set(previewBundleOutputDir)
    performanceProbeValidationDir.set(performanceProbeValidationOutputDir)
    rulesScriptFile.set(file("gradle/distribution-preview.gradle.kts"))
    stampFile.set(VerificationStamps.stampFile(this))
}
