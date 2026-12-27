import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    id("turboism.plugin-conventions")
}

dependencies {
    pluginShared(project(":plugins:shared:psd"))
    pluginShared(project(":plugins:shared:declarative-mesh"))
    pluginShared(project(":plugins:shared:io-utils"))
    pluginShared(project(":plugins:shared:settings-binding"))
}

/*
 * The stdio bridge is compiled into the plugin JAR for the credential-free ACP
 * launch descriptor; the same source is also published verbatim (minus the
 * package line, so it stays a default-package single-file program) next to
 * mcp.token for external `java TurboismMcpBridge.java` clients.
 */
tasks.named<ProcessResources>("processResources") {
    from("src/main/java/dev/turboism/plugin/mcp/TurboismMcpBridge.java") {
        into("META-INF/turboism/mcp")
        filter { line: String -> if (line.startsWith("package ")) "" else line }
    }
    from(
        rootProject.file("plugins/acp/src/main/resources/META-INF/turboism/modeling-reference.md")
    ) {
        into("META-INF/turboism")
    }
}
