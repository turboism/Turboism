package dev.turboism.gradle

import java.util.zip.ZipFile
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction

/**
 * Verification task that checks a packaged plugin JAR includes valid `GeneratedSubscriberCatalog`
 * service metadata and every referenced compiled catalog class.
 */
abstract class VerifyGeneratedSubscriberCatalog : DefaultTask() {

    /** The packaged plugin JAR archive to inspect. */
    @get:InputFile abstract val jarFile: RegularFileProperty

    /** Plugin subproject name used in verification failure diagnostics. */
    @get:Input abstract val pluginName: Property<String>

    /** Optional fully qualified catalog class name that must appear in the service metadata. */
    @get:Input @get:Optional abstract val expectedCatalogClass: Property<String>

    init {
        group = "verification"
        description =
            "Verifies the generated subscriber catalog metadata and class in the plugin JAR."
        pluginName.convention(project.name)
    }

    /**
     * Inspects [jarFile] and fails the build if subscriber catalog metadata or classes are missing.
     */
    @TaskAction
    fun verify() {
        val jar = jarFile.get().asFile
        val resolvedPluginName = pluginName.get()
        ZipFile(jar).use { archive ->
            val servicePath = "META-INF/services/dev.turboism.sdk.event.GeneratedSubscriberCatalog"
            val serviceEntry =
                requireNotNull(archive.getEntry(servicePath)) {
                    "$resolvedPluginName JAR is missing generated subscriber service metadata: $servicePath"
                }
            val providers =
                archive.getInputStream(serviceEntry).bufferedReader().use { reader ->
                    reader.readLines().map { it.trim() }.filter { it.isNotEmpty() }
                }
            check(providers.isNotEmpty()) {
                "$resolvedPluginName JAR has empty subscriber service metadata"
            }
            if (expectedCatalogClass.isPresent) {
                val expected = expectedCatalogClass.get()
                check(providers.contains(expected)) {
                    "Unexpected generated subscriber service providers in $resolvedPluginName: $providers (expected $expected)"
                }
                val catalogPath = expected.replace('.', '/') + ".class"
                requireNotNull(archive.getEntry(catalogPath)) {
                    "$resolvedPluginName JAR is missing its generated subscriber catalog class: $catalogPath"
                }
            } else {
                for (provider in providers) {
                    val catalogPath = provider.replace('.', '/') + ".class"
                    requireNotNull(archive.getEntry(catalogPath)) {
                        "$resolvedPluginName JAR is missing its generated subscriber catalog class: $catalogPath"
                    }
                }
            }
        }
    }
}
