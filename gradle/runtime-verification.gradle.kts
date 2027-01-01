import dev.turboism.gradle.internal.TaskSupport
import dev.turboism.gradle.internal.VerificationStamps
import org.gradle.api.Project
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.jvm.tasks.Jar

private fun Project.runtimeMainClasspath() =
    project(":runtime")
        .extensions
        .getByType<SourceSetContainer>()
        .named("main")
        .get()
        .runtimeClasspath

// Build-time review tooling lives in :runtime's `tooling` source set, which is compiled from the
// same production classes but excluded from the runtime JAR.
private fun Project.runtimeToolingClasspath() =
    project(":runtime")
        .extensions
        .getByType<SourceSetContainer>()
        .named("tooling")
        .get()
        .runtimeClasspath

private fun JavaExec.configureRuntimeJavaExec(project: Project, mainClassName: String) {
    dependsOn(":runtime:classes")
    classpath = project.runtimeMainClasspath()
    mainClass.set(mainClassName)
}

private fun JavaExec.configureRuntimeToolingJavaExec(project: Project, mainClassName: String) {
    dependsOn(":runtime:toolingClasses")
    classpath = project.runtimeToolingClasspath()
    mainClass.set(mainClassName)
}

private fun isDeployablePlugin(project: Project): Boolean =
    project.path.startsWith(":plugins:") &&
        project.path != ":plugins:shared" &&
        !project.path.startsWith(":plugins:shared:")

tasks.register<JavaExec>("verifyStaticHostSelectors") {
    group = "verification"
    description = "Verify an exact-version host JAR against a tracked static verification record."
    val recordPath = providers.gradleProperty("turboismStaticVerificationRecord")
    val artifactPath = providers.gradleProperty("turboismHostArtifact")
    configureRuntimeToolingJavaExec(
        project,
        "dev.turboism.mapping.verification.StaticVerificationCli",
    )
    doFirst {
        if (!recordPath.isPresent || !artifactPath.isPresent) {
            throw GradleException(
                "Pass -PturboismStaticVerificationRecord=<record.json> -PturboismHostArtifact=<Live2D_Cubism.jar>"
            )
        }
        args(recordPath.get(), artifactPath.get())
    }
}

val pluginMetaFiles =
    files(
        fileTree("plugins") { include("**/src/main/resources/META-INF/turboism/plugin.json") },
        fileTree("testing/test-support/src/main/resources/fixtures/schema/plugin-meta-v2/valid") {
            include("*.json")
        },
    )

tasks.register<JavaExec>("validatePluginMeta") {
    group = "verification"
    description =
        "Validate source plugin.json files against their declared plugin-meta schema version using the runtime validator."
    val metaFiles = pluginMetaFiles
    val expectedDescriptors =
        rootProject.subprojects.filter(::isDeployablePlugin).map {
            it.file("src/main/resources/META-INF/turboism/plugin.json")
        }
    val repoRootDir = rootProject.projectDir
    inputs.files(metaFiles)
    // Also fails on plugin modules lacking a descriptor; the module set is admitted through
    // settings.gradle.kts.
    inputs.file("settings.gradle.kts")
    configureRuntimeJavaExec(
        project,
        "dev.turboism.core.descriptor.validation.PluginMetaValidationCli",
    )
    VerificationStamps.apply(this)
    doFirst {
        val missing = expectedDescriptors.filterNot { it.isFile }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Every :plugins:* subproject must provide META-INF/turboism/plugin.json; missing: " +
                    missing.joinToString {
                        it.relativeTo(repoRootDir).invariantSeparatorsPath
                    }
            )
        }
        val files = metaFiles.files.sortedBy { it.invariantSeparatorsPath }
        if (files.isEmpty()) {
            throw GradleException("No source plugin.json files found.")
        }
        setArgs(files.map { it.absolutePath })
    }
}

val firstPartyPluginProjects = rootProject.subprojects.filter(::isDeployablePlugin)

tasks.register<JavaExec>("verifyFirstPartyPluginMetadata") {
    group = "verification"
    description =
        "Inspect every built first-party plugin JAR through the production PluginJarContract and bind its embedded v3 classification to the tracked descriptor."
    dependsOn(firstPartyPluginProjects.map { "${it.path}:jar" })
    val repoRootDir = rootProject.projectDir
    val descriptorJarPairs =
        firstPartyPluginProjects
            .sortedBy { it.name }
            .map { plugin ->
                plugin.file("src/main/resources/META-INF/turboism/plugin.json") to
                    plugin.tasks.named<Jar>("jar").flatMap { it.archiveFile }
            }
    inputs.files(descriptorJarPairs.map { it.first })
    inputs.files(descriptorJarPairs.map { it.second })
    inputs.file("settings.gradle.kts")
    configureRuntimeJavaExec(
        project,
        "dev.turboism.pluginmanagement.FirstPartyMetadataVerificationCli",
    )
    VerificationStamps.apply(this)
    doFirst {
        val pairs = descriptorJarPairs.flatMap { (descriptor, jarProvider) ->
            if (!descriptor.isFile) {
                throw GradleException(
                    "Tracked first-party descriptor missing: " +
                        descriptor.relativeTo(repoRootDir).invariantSeparatorsPath
                )
            }
            val jar = jarProvider.get().asFile
            if (!jar.isFile) {
                throw GradleException(
                    "Built first-party JAR missing: " +
                        jar.relativeTo(repoRootDir).invariantSeparatorsPath
                )
            }
            listOf(descriptor.absolutePath, jar.absolutePath)
        }
        setArgs(pairs)
    }
}

val releasePluginPaths =
    file("packaging/release-plugins.txt").readLines().map(String::trim).filter(String::isNotEmpty)
val releasePluginProjects = releasePluginPaths.map { project(it) }
val officialReadmeVariants = listOf("README.md", "README_zh.md", "README_ja.md", "README_ko.md")
val releasePluginReadmeFiles =
    files(releasePluginProjects.flatMap { plugin -> officialReadmeVariants.map(plugin::file) })

val verifyFirstPartyPluginReadmes by
    tasks.registering(TaskSupport.VerifyFirstPartyPluginReadmesTask::class) {
        group = "verification"
        description =
            "Verify every official plugin localized README is packaged byte-for-byte in its JAR."
        dependsOn(releasePluginProjects.map { "${it.path}:jar" })
        sourceInputs.from(
            file("packaging/release-plugins.txt"),
            file("settings.gradle.kts"),
            releasePluginReadmeFiles,
        )
        val jarProviders = releasePluginProjects.map { plugin ->
            plugin to plugin.tasks.named<Jar>("jar").flatMap { it.archiveFile }
        }
        pluginJars.from(jarProviders.map { it.second })
        readmeVariants.set(officialReadmeVariants)
        pluginSpecs.set(
            provider {
                jarProviders.map { (plugin, jarProvider) ->
                    TaskSupport.PluginReadmeSpec(
                        plugin.path,
                        plugin.projectDir.absolutePath,
                        jarProvider.get().asFile.absolutePath,
                    )
                }
            }
        )
        stampFile.set(VerificationStamps.stampFile(this))
    }
