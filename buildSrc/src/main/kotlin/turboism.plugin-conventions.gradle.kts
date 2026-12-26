import dev.turboism.gradle.TurboismPluginExtension
import org.gradle.jvm.tasks.Jar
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

tasks.named<Jar>("jar") {
    from(
        pluginShared.elements.map { locations ->
            locations.map { location ->
                val file = location.asFile
                if (file.isDirectory) file else zipTree(file)
            }
        }
    ) {
        exclude("META-INF/MANIFEST.MF")
    }
}

dependencies {
    add("compileOnly", project(":sdk"))
    add("annotationProcessor", project(":event-processor"))
    add("testImplementation", project(":sdk"))
    add("testImplementation", project(":testing:test-support"))
}
