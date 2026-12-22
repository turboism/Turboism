import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    id("turboism.plugin-conventions")
}

sourceSets.main {
    java.srcDir("../shared/psd/src/main/java")
    java.srcDir("../shared/declarative-mesh/src/main/java")
}

spotless {
    java {
        target(
            "src/**/*.java",
            "../shared/psd/src/**/*.java",
            "../shared/declarative-mesh/src/**/*.java",
        )
    }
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
