import dev.turboism.gradle.TurboismPluginExtension
import dev.turboism.gradle.internal.TaskSupport
import org.gradle.api.file.ArchiveOperations
import org.gradle.jvm.tasks.Jar
import org.gradle.kotlin.dsl.support.serviceOf
import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    id("turboism.java-conventions")
}

extensions.create("turboismPlugin", TurboismPluginExtension::class.java, project)

val pluginShared =
    configurations.create("pluginShared") {
        isCanBeConsumed = false
        isCanBeResolved = true
        description = "First-party shared plugin libraries packaged into this plugin JAR."
    }

configurations.named("compileClasspath") { extendsFrom(pluginShared) }

configurations.named("testCompileClasspath") { extendsFrom(pluginShared) }

configurations.named("testRuntimeClasspath") { extendsFrom(pluginShared) }

tasks.named<ProcessResources>("processResources") {
    from(layout.projectDirectory.dir(".")) {
        include("README.md", "README_zh.md", "README_ja.md", "README_ko.md")
        into("META-INF/turboism/readme")
    }
}

val archiveOperations = project.serviceOf<ArchiveOperations>()

tasks.named<Jar>("jar") {
    from(TaskSupport.expandPluginSharedElements(pluginShared.elements, archiveOperations)) {
        exclude("META-INF/MANIFEST.MF")
    }
}

dependencies {
    add("compileOnly", project(":sdk"))
    add("annotationProcessor", project(":event-processor"))
    add("testImplementation", project(":sdk"))
    add("testImplementation", project(":testing:test-support"))
}
