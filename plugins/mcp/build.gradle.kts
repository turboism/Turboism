import org.gradle.api.tasks.JavaExec
import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    id("turboism.plugin-conventions")
}

dependencies {
    pluginShared(project(":plugins:shared:psd"))
    pluginShared(project(":plugins:shared:declarative-mesh"))
    pluginShared(project(":plugins:shared:io-utils"))
    pluginShared(project(":plugins:shared:digest-utils"))
    pluginShared(project(":plugins:shared:settings-binding"))
}

val generatedBridgeDir = layout.buildDirectory.dir("generated/mcp-bridge")

/*
 * The stdio bridge is compiled into the plugin JAR for the credential-free ACP
 * launch descriptor; the same source (merged with its java.base-only offline
 * help helper) is also published as a single default-package US-ASCII file next
 * to mcp.token and help-catalog.json for external `java TurboismMcpBridge.java`
 * clients.
 */
val assembleStandaloneBridge =
    tasks.register("assembleStandaloneBridge") {
        val bridgeSource =
            layout.projectDirectory.file(
                "src/main/java/dev/turboism/plugin/mcp/TurboismMcpBridge.java"
            )
        val helpSource =
            layout.projectDirectory.file(
                "src/main/java/dev/turboism/plugin/mcp/support/McpBridgeHelp.java"
            )
        val codecSource =
            layout.projectDirectory.file(
                "src/main/java/dev/turboism/plugin/mcp/support/McpBridgeHelpCodec.java"
            )
        val jsonSource =
            layout.projectDirectory.file(
                "src/main/java/dev/turboism/plugin/mcp/support/McpBridgeJson.java"
            )
        val targetResolverSource =
            layout.projectDirectory.file(
                "src/main/java/dev/turboism/plugin/mcp/support/McpCallTargetResolver.java"
            )
        val outputFile = generatedBridgeDir.map {
            it.file("META-INF/turboism/mcp/TurboismMcpBridge.java")
        }
        inputs.file(bridgeSource)
        inputs.file(helpSource)
        inputs.file(codecSource)
        inputs.file(jsonSource)
        inputs.file(targetResolverSource)
        outputs.file(outputFile)
        doLast {
            val sources =
                listOf(bridgeSource, helpSource, codecSource, jsonSource, targetResolverSource)
            val imports = linkedSetOf<String>()
            val bodies = mutableListOf<List<String>>()
            for (source in sources) {
                val body = mutableListOf<String>()
                for (line in source.asFile.readLines(Charsets.UTF_8)) {
                    when {
                        line.startsWith("package ") -> {}
                        line.startsWith("import dev.turboism.plugin.mcp.") -> {}
                        line.startsWith("import ") -> imports.add(line)
                        line.startsWith("public final class McpBridge") ||
                            line.startsWith("public final class McpCallTargetResolver") ->
                            body.add(line.removePrefix("public "))
                        else -> body.add(line)
                    }
                }
                bodies.add(body)
            }
            val target = outputFile.get().asFile
            target.parentFile.mkdirs()
            val combined = buildString {
                for (imp in imports.sorted()) {
                    append(imp).append('\n')
                }
                for (body in bodies) {
                    append('\n')
                    for (line in body) {
                        append(line).append('\n')
                    }
                }
            }
            target.writeText(combined, Charsets.UTF_8)
        }
    }

tasks.named<ProcessResources>("processResources") {
    dependsOn(assembleStandaloneBridge)
    from(generatedBridgeDir)
    from(
        rootProject.file("plugins/acp/src/main/resources/META-INF/turboism/modeling-reference.md")
    ) {
        into("META-INF/turboism")
    }
}

tasks.register<JavaExec>("generateMcpHelpCatalog") {
    group = "verification"
    description =
        "Regenerates src/main/resources/META-INF/turboism/mcp/help-catalog.json from the live headless MCP catalog."
    dependsOn("testClasses")
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dev.turboism.plugin.mcp.McpHelpCatalogGenerator")
    args(
        layout.projectDirectory
            .file("src/main/resources/META-INF/turboism/mcp/help-catalog.json")
            .asFile
            .absolutePath
    )
}
