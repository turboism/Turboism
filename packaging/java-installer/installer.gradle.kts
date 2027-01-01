import dev.turboism.gradle.internal.boundary.InstallerManifest
import groovy.json.JsonSlurper
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HexFormat
import java.util.Properties
import java.util.zip.ZipFile
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.external.javadoc.StandardJavadocDocletOptions

/*
 * Turboism cross-platform Java installer (Lane C packaging).
 *
 * Wiring:
 *   stageInstallerPayload  one Gradle-owned runtime-free Windows stage shared
 *                          by the NSIS installer and Lite/Full ZIPs. Every
 *                          source/template file, the bootstrap JAR and each
 *                          plugin JAR are declared as Gradle inputs so an
 *                          up-to-date decision can never retain stale payload
 *                          bytes after an input changes.
 *   stageJavaInstallerPayload copies the shared payload into the Java
 *                          installer payload (config template + common files).
 *   izPackCreateInstaller  builds build/windows-installer/dist/
 *                          TurboismInstaller-<version>.jar (+ .sha256) with
 *                          the pinned IzPack toolchain. Both the JAR and its
 *                          SHA-256 sidecar are declared task outputs, so
 *                          deleting only the sidecar invalidates the task and
 *                          recreates it on the next invocation. The
 *                          installer.xml is generated from the staged plugin
 *                          JARs' META-INF/turboism/plugin.json — there is no
 *                          manually maintained plugin id list anywhere, and
 *                          plugin projects come from the authoritative Gradle
 *                          project hierarchy (":plugins:*"; the runtime-owned
 *                          shell lives in :runtime and ships no plugin JAR),
 *                          not a filesystem
 *                          directory scan.
 *   checkJavaInstaller     deterministic non-GUI verification (console
 *                          install/uninstall matrix + locale probes),
 *                          runnable with Java 17 on Linux/macOS/Windows.
 *
 * All three tasks require matching -PinstallerVersion=<version> and
 * -PturboismRelease=true so published JAR metadata never carries -SNAPSHOT.
 */

val installerVersion = providers.gradleProperty("installerVersion")
val frameworkVersion = rootProject.extra["turboismFrameworkVersion"] as String
val releaseBuild = rootProject.extra["turboismReleaseBuild"] as Boolean

val payloadDir = layout.buildDirectory.dir("windows-installer/staging")
val distDir = layout.buildDirectory.dir("windows-installer/dist")
val izpackBaseDir = layout.buildDirectory.dir("java-installer/izpack")

// Sole release-plugin allowlist authority: packaging/release-plugins.txt (shared
// with the Windows NSIS/ZIP staging; no independent blocklist anywhere — the
// seven public-exclusion modules are simply absent from the manifest). Parsing is
// fail-closed: missing file, blank/comment lines, non-plugin entries,
// duplicates, unsorted order or unknown projects abort the build. The runtime-
// owned framework shell lives inside the runtime JAR and never appears as a
// plugin JAR.
val releasePluginsFile: File = rootProject.file("packaging/release-plugins.txt")

val allowedPluginModules: List<String> =
    InstallerManifest.parseReleasePluginManifest(
        releasePluginsFile,
        rootProject.subprojects.map { it.path }.toSet(),
    )
val pluginModuleNames: List<String> = allowedPluginModules.map { it.removePrefix(":plugins:") }

val installerTemplateFiles =
    listOf(
        "LICENSE",
        "packaging/eula/EULA.en.txt",
        "packaging/eula/EULA.zh-Hans.txt",
        "packaging/eula/EULA.ja.txt",
        "packaging/eula/EULA.ko.txt",
        "packaging/windows-installer/config.template.json",
        "packaging/windows-installer/README.en.txt.template",
        "packaging/windows-installer/README.zh.txt.template",
        "packaging/windows-installer/README.ja.txt.template",
        "packaging/windows-installer/README.ko.txt.template",
        "packaging/windows-installer/bootstrap-receipt.ps1",
        "packaging/windows-installer/launch-cubism-turboism.bat",
        "packaging/windows-installer/launch-cubism-turboism.ps1",
        "packaging/windows-installer/configure_turboism.ps1",
        "packaging/windows-installer/cubism-launch-common.ps1",
        "packaging/windows-installer/install-jar-payload.ps1",
        "packaging/windows-installer/install-managed-graal.ps1",
        "packaging/retired-plugins.txt",
        "packaging/managed-graal.json",
        "packaging/windows-installer/assets/turboism.ico",
        "packaging/windows-installer/assets/turboism.png",
        "packaging/windows-installer/compatibility/install-script-engine.ps1",
        "packaging/windows-installer/compatibility/script-engine.json",
        "packaging/java-installer/uninstall.command",
        "packaging/java-installer/README.java-installer.txt",
    )

tasks.register("checkInstallerVersion") {
    group = "release verification"
    description =
        "Verifies the release installer and framework versions are identical and non-SNAPSHOT."
    val rawInstallerVersion = installerVersion.orElse("")
    val expectedFrameworkVersion = frameworkVersion
    val isRelease = releaseBuild
    val bootstrapVersion = project(":bootstrap").version.toString()
    inputs.property("installerVersion", rawInstallerVersion)
    inputs.property("frameworkVersion", expectedFrameworkVersion)
    inputs.property("releaseBuild", isRelease)
    inputs.property("bootstrapVersion", bootstrapVersion)
    doLast {
        InstallerManifest.requireInstallerVersion(
            rawInstallerVersion.get(),
            expectedFrameworkVersion,
            isRelease,
        )
        if (bootstrapVersion != expectedFrameworkVersion) {
            throw GradleException(
                "release bootstrap version $bootstrapVersion must equal $expectedFrameworkVersion"
            )
        }
    }
}

val customLangPackFiles =
    listOf(
        "CustomLangPack.xml",
        "CustomLangPack.xml_eng",
        "CustomLangPack.xml_chn",
        "CustomLangPack.xml_jpn",
        "CustomLangPack.xml_kor",
    ) // Plugin metadata parser contract and shared Windows payload staging
// ---------------------------------------------------------------------------

val checkInstallerPluginJsonUnicodeEscapes by tasks.registering {
    group = "verification"
    description = "Pins ASCII-only JSON Unicode escapes for installer plugin metadata."
    doLast {
        val valid =
            InstallerManifest.rejectNonAsciiJsonUnicodeEscapes(
                "{\"id\":\"dev.turboism.plugin.\\u006dcp\"}".toByteArray(StandardCharsets.UTF_8),
                "valid fixture",
            )
        val parsed = JsonSlurper().parseText(valid) as Map<*, *>
        if (parsed["id"] != "dev.turboism.plugin.mcp") {
            throw GradleException("ASCII plugin.json Unicode escape did not parse canonically")
        }
        listOf(
                "{\"id\":\"dev.turboism.plugin.\\u٠٠٦dcp\"}" to "Arabic-Indic",
                "{\"id\":\"dev.turboism.plugin.\\u００６dcp\"}" to "fullwidth",
            )
            .forEach { (fixture, name) ->
                try {
                    InstallerManifest.rejectNonAsciiJsonUnicodeEscapes(
                        fixture.toByteArray(StandardCharsets.UTF_8),
                        "$name fixture",
                    )
                    throw GradleException("$name plugin.json Unicode escape was accepted")
                } catch (expected: GradleException) {
                    if (!expected.message.orEmpty().contains("ASCII hexadecimal")) {
                        throw expected
                    }
                }
            }
    }
}

val stageInstallerPayload by tasks.registering {
    group = "packaging"
    description =
        "Stages the shared Turboism payload (agent, plugins, docs, launchers) for NSIS, ZIP and Java installer."
    val rawInstallerVersion = installerVersion.orElse("")
    val expectedFrameworkVersion = frameworkVersion
    val isRelease = releaseBuild
    val stageDirProvider = payloadDir
    val rootDirFile = rootDir
    val agentJarProvider =
        project(":bootstrap").tasks.named("jar", org.gradle.jvm.tasks.Jar::class.java).flatMap {
            it.archiveFile
        }
    val sdkJarProvider =
        project(":sdk").tasks.named("jar", org.gradle.jvm.tasks.Jar::class.java).flatMap {
            it.archiveFile
        }
    val pluginJarProviders = pluginModuleNames.map { module ->
        module to
            project(":plugins:$module")
                .tasks
                .named("jar", org.gradle.jvm.tasks.Jar::class.java)
                .flatMap { it.archiveFile }
    }
    inputs.property("installerVersion", rawInstallerVersion)
    // The release-plugin allowlist is an incremental task input: editing it
    // invalidates the staged payload.
    inputs.file(releasePluginsFile)
    // Archive providers track the built bootstrap/sdk/plugin JARs and their task
    // dependencies without serializing Task instances into the configuration cache.
    inputs.file(agentJarProvider)
    inputs.file(sdkJarProvider)
    pluginJarProviders.forEach { (_, jarProvider) -> inputs.file(jarProvider) }
    installerTemplateFiles.forEach { inputs.file(it) }
    outputs.dir(stageDirProvider)
    doLast {
        val version =
            InstallerManifest.requireInstallerVersion(
                rawInstallerVersion.get(),
                expectedFrameworkVersion,
                isRelease,
            )
        val stage = stageDirProvider.get().asFile
        stage.deleteRecursively()
        stage.resolve("plugins").mkdirs()
        stage.resolve("graal/lib").mkdirs()

        agentJarProvider.get().asFile.copyTo(stage.resolve("turboism-agent.jar"), overwrite = true)
        val sdkJar = sdkJarProvider.get().asFile
        sdkJar.copyTo(stage.resolve("graal/lib/${sdkJar.name}"), overwrite = true)
        pluginJarProviders.forEach { (module, jarProvider) ->
            jarProvider.get().asFile.copyTo(stage.resolve("plugins/$module.jar"), overwrite = true)
        }
        // canonical config template (spec payload list); the ZIPs/NSIS consume
        // config.json generated from it, the Java installer bundles it as the
        // fresh-install seed resource.
        rootDirFile
            .resolve("packaging/windows-installer/config.template.json")
            .copyTo(stage.resolve("config.template.json"), overwrite = true)
        rootDirFile.resolve("LICENSE").copyTo(stage.resolve("LICENSE.txt"), overwrite = true)
        listOf(
                "packaging/eula/EULA.en.txt",
                "packaging/eula/EULA.zh-Hans.txt",
                "packaging/eula/EULA.ja.txt",
                "packaging/eula/EULA.ko.txt",
            )
            .forEach { relativePath ->
                val source = rootDirFile.resolve(relativePath)
                source.copyTo(stage.resolve(source.name), overwrite = true)
            }
        listOf(
                "README.en.txt.template" to "README.txt",
                "README.zh.txt.template" to "README.zh.txt",
                "README.ja.txt.template" to "README.ja.txt",
                "README.ko.txt.template" to "README.ko.txt",
            )
            .forEach { (template, target) ->
                val text =
                    rootDirFile
                        .resolve("packaging/windows-installer/$template")
                        .readText()
                        .replace("__VERSION__", version)
                stage.resolve(target).writeText(text)
            }
        // OS-appropriate launcher/configuration files
        listOf(
                "packaging/windows-installer/bootstrap-receipt.ps1",
                "packaging/windows-installer/launch-cubism-turboism.bat",
                "packaging/windows-installer/launch-cubism-turboism.ps1",
                "packaging/windows-installer/configure_turboism.ps1",
                "packaging/windows-installer/cubism-launch-common.ps1",
                "packaging/windows-installer/install-jar-payload.ps1",
                "packaging/windows-installer/install-managed-graal.ps1",
                "packaging/retired-plugins.txt",
                "packaging/managed-graal.json",
                "packaging/windows-installer/assets/turboism.ico",
                "packaging/windows-installer/assets/turboism.png",
                "packaging/windows-installer/compatibility/install-script-engine.ps1",
                "packaging/windows-installer/compatibility/script-engine.json",
                "packaging/java-installer/uninstall.command",
                "packaging/java-installer/README.java-installer.txt",
            )
            .forEach { relativePath ->
                val source = rootDirFile.resolve(relativePath)
                source.copyTo(stage.resolve(source.name), overwrite = true)
            }
        // Previous-release self-update helpers require the retired GraalJS layout names in
        // the signed manifest. These inert placeholders keep that upgrade path compatible.
        val layoutShim = stage.resolve("graal/lib/graal-host-${version}-turboism.jar")
        java.util.zip.ZipOutputStream(layoutShim.outputStream()).use { stream ->
            val entry = java.util.zip.ZipEntry("META-INF/MANIFEST.MF")
            entry.time = 315532800000L
            stream.putNextEntry(entry)
            stream.write(
                ("Manifest-Version: 1.0\r\n" + "Turboism-Framework-Layout-Shim: true\r\n\r\n")
                    .toByteArray(StandardCharsets.UTF_8)
            )
            stream.closeEntry()
        }
        logger.lifecycle("staged payload: ${stage.absolutePath}")
    }
}

// Opt-in source-bound build inventory for offline incremental signing. Not an installation receipt.
val frameworkUpdateLayout = file("packaging/framework-update-layout.json")
val frameworkPayloadInventory =
    layout.buildDirectory.file("windows-installer/generated/framework-payload-inventory.json")
val writeFrameworkPayloadInventory by tasks.registering {
    group = "distribution"
    description =
        "Inventories explicit Windows build outputs for offline update signing; never signs or publishes."
    dependsOn(stageInstallerPayload)
    val buildMetadata =
        (rootProject.extra["turboismBuildMetadata"] as Map<*, *>).entries.associate {
            it.key.toString() to (it.value?.toString() ?: "")
        }
    val layoutFile = frameworkUpdateLayout
    val stageDirProvider = payloadDir
    val inventoryOutput = frameworkPayloadInventory
    val modules = pluginModuleNames.toList()
    inputs.dir(stageDirProvider)
    inputs.file(layoutFile)
    inputs.file(releasePluginsFile)
    inputs.property("buildMetadata", buildMetadata)
    outputs.file(inventoryOutput)
    doLast {
        val build =
            buildMetadata["buildNumber"]?.toLongOrNull()
                ?: throw GradleException("Update inventory requires an allocated numbered CI build")
        if (buildMetadata["dirty"] != "false" || buildMetadata["buildKind"] != "ci") {
            throw GradleException("Update inventory requires clean CI build provenance")
        }
        val policy = JsonSlurper().parse(layoutFile) as Map<*, *>
        val roots = (policy["frameworkRootFiles"] as List<*>).map { it.toString() }
        val compatibilityRoots =
            (policy["compatibilityRootFiles"] as? List<*>)?.map { it.toString() } ?: emptyList()
        val stage = stageDirProvider.get().asFile
        val closure =
            stage.resolve("graal/lib").listFiles()?.toList()
                ?: throw GradleException("Missing staged Graal host libraries")
        if (
            closure.any {
                !it.isFile ||
                    java.nio.file.Files.isSymbolicLink(it.toPath()) ||
                    !it.name.endsWith(".jar")
            }
        ) {
            throw GradleException("Unsafe Graal build output")
        }
        val paths = roots + compatibilityRoots + closure.map { "graal/lib/${it.name}" }
        val entries =
            paths.sorted().map { relative ->
                val source = stage.resolve(relative)
                if (!source.isFile || java.nio.file.Files.isSymbolicLink(source.toPath())) {
                    throw GradleException("Missing or unsafe explicit framework build output")
                }
                val digest = MessageDigest.getInstance("SHA-256")
                source.inputStream().use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                mapOf(
                    "relativePath" to relative,
                    "bytes" to source.length(),
                    "sha256" to HexFormat.of().formatHex(digest.digest()),
                )
            }
        val identity =
            mapOf(
                "version" to buildMetadata["version"],
                "channel" to buildMetadata["channel"],
                "buildNumber" to build,
                "sourceRevision" to buildMetadata["sourceRevision"],
            )
        val excluded =
            (policy["excludedStateFiles"] as List<*>).map { it.toString() } +
                modules.map { "plugins/$it.jar" }
        val result =
            mapOf(
                "format" to "turboism.framework-payload-inventory",
                "schemaVersion" to 1,
                "layout" to policy["layout"],
                "identity" to identity,
                "files" to entries,
                "excludedPaths" to excluded.sorted(),
            )
        inventoryOutput.get().asFile.apply {
            parentFile.mkdirs()
            writeText(groovy.json.JsonOutput.toJson(result) + "\n", Charsets.UTF_8)
        }
    }
}

// ---------------------------------------------------------------------------
// Installer listener (install + uninstall side) compiled against izpack-api
// ---------------------------------------------------------------------------

val libs = rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs")
val izpackVersion = libs.findVersion("izpack").get().requiredVersion

val installerListenerSourceSet =
    extensions.getByType(SourceSetContainer::class.java).create("installerListener") {
        java.srcDir(file("packaging/java-installer/listener-src"))
    }

dependencies.add("installerListenerCompileOnly", "org.codehaus.izpack:izpack-api:$izpackVersion")

// Custom GUI/console/automation panel siblings are compiled against the
// installer and console APIs already embedded by the IzPack installer runtime.
// Keep both compile-only edges non-transitive: izpack-api is declared above,
// and no implementation dependency belongs in the listener compile classpath.
dependencies.add(
    "installerListenerCompileOnly",
    "org.codehaus.izpack:izpack-installer:$izpackVersion",
) {
    isTransitive = false
}

dependencies.add(
    "installerListenerCompileOnly",
    "org.codehaus.izpack:izpack-gui:$izpackVersion",
) {
    isTransitive = false
}

dependencies.add(
    "installerListenerCompileOnly",
    "org.codehaus.izpack:izpack-util:$izpackVersion",
) {
    isTransitive = false
}

// Pinned IzPack toolchain (frozen spec: org.izpack.gradle:3.2.3 + izpack-ant:5.2.6)
dependencies.add("izpack", "org.codehaus.izpack:izpack-ant:$izpackVersion")

val installerListenerJarTask =
    tasks.register<Jar>("installerListenerJar") {
        group = "packaging"
        archiveBaseName.set("turboism-installer-listener")
        destinationDirectory.set(layout.buildDirectory.dir("java-installer/lib"))
        dependsOn(tasks.named("compileInstallerListenerJava"), stageInstallerPayload)
        from(installerListenerSourceSet.output)
        // fresh-install seed: the canonical template from the shared payload
        from(payloadDir) {
            include("config.template.json")
            include("retired-plugins.txt")
            into("turboism")
        }
    }

val checkInstallerListenerJavadoc by
    tasks.registering(Javadoc::class) {
        group = "verification"
        description =
            "Enforces -Xdoclint:all -Xwerror on packaging/java-installer/listener-src sources."
        source = installerListenerSourceSet.allJava
        classpath = installerListenerSourceSet.compileClasspath + installerListenerSourceSet.output
        setDestinationDir(layout.buildDirectory.dir("docs/installer-listener-javadoc").get().asFile)
        options.encoding = "UTF-8"
        (options as StandardJavadocDocletOptions).apply {
            charSet("UTF-8")
            docEncoding("UTF-8")
            addBooleanOption("Xdoclint:all", true)
            addBooleanOption("Xwerror", true)
        }
    }

// Test-only regression harness for the bounded config merge and listener
// policy: compiles the same listener sources plus the regression main into a
// separate jar that is never embedded in the installer; the Python verifier
// runs it before the live-install matrix.
val installerRegressionSourceSet =
    extensions.getByType(SourceSetContainer::class.java).create("installerRegression") {
        java.srcDir(file("packaging/java-installer/listener-src"))
        java.srcDir(file("packaging/java-installer/regression-src"))
    }

dependencies.add("installerRegressionCompileOnly", "org.codehaus.izpack:izpack-api:$izpackVersion")

dependencies.add(
    "installerRegressionCompileOnly",
    "org.codehaus.izpack:izpack-installer:$izpackVersion",
) {
    isTransitive = false
}

dependencies.add(
    "installerRegressionCompileOnly",
    "org.codehaus.izpack:izpack-gui:$izpackVersion",
) {
    isTransitive = false
}

dependencies.add(
    "installerRegressionCompileOnly",
    "org.codehaus.izpack:izpack-util:$izpackVersion",
) {
    isTransitive = false
}

dependencies.add(
    "installerRegressionCompileOnly",
    "org.codehaus.izpack:izpack-tools:$izpackVersion",
)

val installerRegressionJarTask =
    tasks.register<Jar>("installerRegressionJar") {
        group = "packaging"
        archiveBaseName.set("turboism-installer-regression")
        destinationDirectory.set(layout.buildDirectory.dir("java-installer/lib"))
        dependsOn(tasks.named("compileInstallerRegressionJava"), stageInstallerPayload)
        from(installerRegressionSourceSet.output)
        from(payloadDir) {
            include("config.template.json")
            include("retired-plugins.txt")
            into("turboism")
        }
        // The behavioral listener regression uses an InstallData proxy, whose full
        // IzPack API signature includes Platform from izpack-tools. Bundle these
        // test-only API classes so the verifier remains a one-jar executable.
        from(installerRegressionSourceSet.compileClasspath.files.map { zipTree(it) })
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }

// ---------------------------------------------------------------------------
// Installer XML generation (from staged plugin JAR metadata)
// ---------------------------------------------------------------------------

val javaInstallerPayloadDir = layout.buildDirectory.dir("java-installer/staging")

val stageJavaInstallerPayload by
    tasks.registering(Sync::class) {
        group = "packaging"
        description = "Copies the shared Turboism payload into the Java installer payload."
        dependsOn(stageInstallerPayload)
        from(payloadDir)
        into(javaInstallerPayloadDir)
    }

val generateInstallerXml by tasks.registering {
    group = "packaging"
    description = "Generates installer.xml from the staged plugin JARs' plugin.json metadata."
    dependsOn(stageJavaInstallerPayload, installerListenerJarTask)
    val rawInstallerVersion = installerVersion.orElse("")
    val expectedFrameworkVersion = frameworkVersion
    val isRelease = releaseBuild
    val stageDirProvider = javaInstallerPayloadDir
    val izpackDirProvider = izpackBaseDir
    val listenerJarProvider = installerListenerJarTask.flatMap { it.archiveFile }
    val templateFile = file("packaging/java-installer/installer.xml.template")
    val langPackDir = file("packaging/java-installer")
    val langPacks = customLangPackFiles.toList()
    inputs.property("installerVersion", rawInstallerVersion)
    inputs.file(templateFile)
    inputs.dir(stageDirProvider)
    inputs.file(listenerJarProvider)
    langPacks.forEach { inputs.file(langPackDir.resolve(it)) }
    outputs.file(izpackDirProvider.map { it.file("installer.xml") })
    outputs.file(izpackDirProvider.map { it.file("CustomLangPack.xml") })
    outputs.file(izpackDirProvider.map { it.file("CustomLangPack.xml_eng") })
    outputs.file(izpackDirProvider.map { it.file("CustomLangPack.xml_chn") })
    outputs.file(izpackDirProvider.map { it.file("CustomLangPack.xml_jpn") })
    outputs.file(izpackDirProvider.map { it.file("CustomLangPack.xml_kor") })
    doLast {
        val version =
            InstallerManifest.requireInstallerVersion(
                rawInstallerVersion.get(),
                expectedFrameworkVersion,
                isRelease,
            )
        val stage = stageDirProvider.get().asFile
        val izpackDir = izpackDirProvider.get().asFile
        izpackDir.mkdirs()

        data class PluginMeta(
            val id: String,
            val module: String,
            val name: String,
            val version: String,
            val description: String,
            val localized: Map<String, Pair<String, String>>,
        )

        val seen = mutableSetOf<String>()
        val plugins = mutableListOf<PluginMeta>()
        stage
            .resolve("plugins")
            .listFiles { f -> f.name.endsWith(".jar") }
            ?.sortedBy { it.name }
            ?.forEach { jarFile ->
                val localized = linkedMapOf<String, Pair<String, String>>()
                val meta =
                    ZipFile(jarFile).use { zip ->
                        val entry =
                            zip.getEntry("META-INF/turboism/plugin.json")
                                ?: throw GradleException(
                                    "${jarFile.name}: missing META-INF/turboism/plugin.json"
                                )
                        val parsed =
                            try {
                                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                                val canonical =
                                    InstallerManifest.rejectNonAsciiJsonUnicodeEscapes(
                                        bytes,
                                        "${jarFile.name}: META-INF/turboism/plugin.json",
                                    )
                                JsonSlurper().parseText(canonical) as Map<*, *>
                            } catch (e: GradleException) {
                                throw e
                            } catch (e: Exception) {
                                throw GradleException(
                                    "${jarFile.name}: malformed META-INF/turboism/plugin.json",
                                    e,
                                )
                            }
                        listOf("eng" to "en", "chn" to "zh_Hans", "jpn" to "ja", "kor" to "ko")
                            .forEach { (locale, suffix) ->
                                val resource =
                                    "META-INF/turboism/i18n/messages_${suffix}.properties"
                                val localizedEntry =
                                    zip.getEntry(resource)
                                        ?: throw GradleException(
                                            "${jarFile.name}: missing installer localization $resource"
                                        )
                                val properties =
                                    Properties().apply {
                                        zip.getInputStream(localizedEntry)
                                            .reader(StandardCharsets.UTF_8)
                                            .use(::load)
                                    }
                                val name = properties.getProperty("plugin.name", "").trim()
                                val description =
                                    properties.getProperty("plugin.description", "").trim()
                                if (name.isEmpty() || description.isEmpty()) {
                                    throw GradleException(
                                        "${jarFile.name}: $resource must define plugin.name and plugin.description"
                                    )
                                }
                                localized[locale] = name to description
                            }
                        parsed
                    }
                val id = meta["id"]?.toString()?.trim()
                if (id.isNullOrEmpty()) {
                    throw GradleException("${jarFile.name}: plugin.json has no id")
                }
                if (id == "turboism.core") {
                    throw GradleException(
                        "${jarFile.name}: reserved framework id must not be packaged"
                    )
                }
                if (!seen.add(id)) {
                    throw GradleException("duplicate plugin id '$id' in staged payload")
                }
                plugins.add(
                    PluginMeta(
                        id = id,
                        module = jarFile.name.removeSuffix(".jar"),
                        name = meta["name"]?.toString()?.takeIf { it.isNotBlank() } ?: id,
                        version = meta["version"]?.toString() ?: "",
                        description = meta["description"]?.toString() ?: "",
                        localized = localized.toMap(),
                    )
                )
            }
        if (plugins.isEmpty()) {
            throw GradleException("no first-party plugin JARs found in the staged payload")
        }
        plugins.sortBy { it.id }

        fun xmlEscape(s: String): String =
            s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;")

        val stageRel =
            izpackDir
                .toPath()
                .toAbsolutePath()
                .normalize()
                .relativize(stage.toPath().toAbsolutePath().normalize())
                .toString()
                .replace('\\', '/')
        val listenerJarRel =
            izpackDir
                .toPath()
                .toAbsolutePath()
                .normalize()
                .relativize(listenerJarProvider.get().asFile.toPath().toAbsolutePath().normalize())
                .toString()
                .replace('\\', '/')

        fun titleOf(p: PluginMeta): String =
            if (p.version.isBlank()) p.name else "${p.name} ${p.version}"

        // r6 separates the JAR copy from the plugin checkbox. One required payload pack carries
        // every plugin JAR, so a checkbox cannot block the installation, and each plugin gets a
        // metadata-only selection pack whose id equals the plugin id. That id is the only
        // selection identity the listener reads for disabledPlugins.
        val payloadPack = buildString {
            append(
                "        <pack id=\"turboism-plugin-payload\" name=\"Turboism Plugins\" required=\"true\" installGroups=\"full,thin\">\n"
            )
            append(
                "            <description>All bundled first-party plugin JARs. Plugin selection packs control disabledPlugins only.</description>\n"
            )
            plugins.forEach { p ->
                append("            <file src=\"")
                    .append(stageRel)
                    .append("/plugins/")
                    .append(xmlEscape(p.module))
                append(".jar\" targetdir=\"\$INSTALL_PATH/plugins\" override=\"true\"/>\n")
            }
            append("        </pack>")
        }
        // r1 keeps the selection pack metadata-only, because the required payload pack installs
        // every plugin JAR and the checkbox controls disabledPlugins alone. IzPack computes 0 KB
        // for a pack without files, which a user would read as a fault, so the description gains a
        // localized note. The four inline languages of installer.xml are the fallback, and the
        // en/zh/ja/ko CustomLangPack <pluginId>.description overrides them with one language, as
        // the langpack injection below shows.
        val noteEn =
            "The plugin JAR is installed with the Turboism Plugins payload; the checkbox only controls the enabled list."
        val noteZh = "插件 JAR 已随 Turboism Plugins 载荷一并安装；勾选仅控制启用列表。"
        val noteJa = "プラグイン JAR は Turboism Plugins ペイロードに含めてインストールされます。チェックボックスは有効化リストの制御のみです。"
        val noteKo = "플러그인 JAR은 Turboism Plugins 페이로드와 함께 설치됩니다. 체크박스는 활성화 목록만 제어합니다."
        val selectionPacks =
            plugins.joinToString("\n") { p ->
                val title = titleOf(p)
                buildString {
                    append("        <pack id=\"").append(xmlEscape(p.id))
                    append("\" name=\"").append(xmlEscape(title))
                    append("\" required=\"no\" preselected=\"true\" installGroups=\"full,thin\">\n")
                    append("            <description>")
                        .append(
                            xmlEscape(
                                p.description +
                                    " " +
                                    noteEn +
                                    " / " +
                                    noteZh +
                                    " / " +
                                    noteJa +
                                    " / " +
                                    noteKo
                            )
                        )
                        .append("</description>\n")
                    append("        </pack>")
                }
            }
        val pluginPacks = payloadPack + "\n" + selectionPacks
        val bundled = plugins.joinToString(",") { it.id }

        val xml =
            templateFile
                .readText()
                .replace("__INSTALLER_VERSION__", version)
                .replace("__STAGE_REL__", stageRel)
                .replace("__LISTENER_JAR_REL__", listenerJarRel)
                .replace("__BUNDLED_PLUGINS__", bundled)
                .replace("__PLUGIN_PACKS__", pluginPacks)
        izpackDir.resolve("installer.xml").writeText(xml)
        langPacks.forEach { langPack ->
            langPackDir.resolve(langPack).copyTo(izpackDir.resolve(langPack), overwrite = true)
        }
        // r1 injects a localized description into each plugin selection pack. The IzPack 5.2.6
        // PackHelper.getPackDescription reads the "<packId>.description" langpack key first, where
        // the pack id is the langPackId, and falls back to the inline installer.xml <description>
        // only when that key is missing. The injection appends to the generated copy only, so the
        // CustomLangPack source files in the repository stay unchanged.
        listOf(
                Triple("CustomLangPack.xml", "eng", noteEn),
                Triple("CustomLangPack.xml_eng", "eng", noteEn),
                Triple("CustomLangPack.xml_chn", "chn", noteZh),
                Triple("CustomLangPack.xml_jpn", "jpn", noteJa),
                Triple("CustomLangPack.xml_kor", "kor", noteKo),
            )
            .forEach { (file, locale, localeNote) ->
                val target = izpackDir.resolve(file)
                val entries =
                    plugins.joinToString("\n") { p ->
                        val localized = p.localized.getValue(locale)
                        val title =
                            localized.first + if (p.version.isBlank()) "" else " " + p.version
                        "    <str id=\"" +
                            xmlEscape(p.id) +
                            "\" txt=\"" +
                            xmlEscape(title) +
                            "\"/>\n" +
                            "    <str id=\"" +
                            xmlEscape(p.id) +
                            ".description\" txt=\"" +
                            xmlEscape(localized.second + " — " + localeNote) +
                            "\"/>"
                    }
                target.writeText(
                    target
                        .readText()
                        .replace("</izpack:langpack>", entries + "\n</izpack:langpack>")
                )
            }
        logger.lifecycle(
            "installer.xml: ${plugins.size} plugin selection packs + required plugin payload pack"
        )
    }
}

// ---------------------------------------------------------------------------
// izPackCreateInstaller wiring (task itself configured in build.gradle.kts)
// ---------------------------------------------------------------------------

tasks.named("izPackCreateInstaller") {
    dependsOn(generateInstallerXml)
    val rawInstallerVersion = installerVersion.orElse("")
    val expectedFrameworkVersion = frameworkVersion
    val isRelease = releaseBuild
    val distDirProvider = distDir
    val buildNumberProvider = providers.environmentVariable("TURBOISM_BUILD_NUMBER").orElse("")
    val buildSourceProvider = providers.environmentVariable("TURBOISM_SOURCE_REVISION").orElse("")
    val buildChannelProvider = providers.environmentVariable("TURBOISM_BUILD_CHANNEL").orElse("")
    val buildVersionProvider = providers.environmentVariable("TURBOISM_BUILD_VERSION").orElse("")
    val installerJarOutput =
        distDirProvider.zip(rawInstallerVersion) { dir, raw ->
            val validated =
                InstallerManifest.requireInstallerVersion(
                    raw,
                    expectedFrameworkVersion,
                    isRelease,
                )
            dir.file("TurboismInstaller-$validated.jar")
        }
    val installerShaOutput =
        distDirProvider.zip(rawInstallerVersion) { dir, raw ->
            val validated =
                InstallerManifest.requireInstallerVersion(
                    raw,
                    expectedFrameworkVersion,
                    isRelease,
                )
            dir.file("TurboismInstaller-$validated.jar.sha256")
        }
    // the generated installer.xml references these by path; changes must rebuild the jar
    inputs.dir(javaInstallerPayloadDir)
    inputs.file(installerListenerJarTask.flatMap { it.archiveFile })
    inputs.property("turboismBuildNumber", buildNumberProvider)
    inputs.property("turboismBuildSource", buildSourceProvider)
    inputs.property("turboismBuildChannel", buildChannelProvider)
    inputs.property("turboismBuildVersion", buildVersionProvider)
    // The JAR and its SHA-256 sidecar are both declared outputs: deleting only
    // the sidecar marks the task out-of-date and recreates it next invocation.
    outputs.file(installerJarOutput)
    outputs.file(installerShaOutput)
    doLast {
        val validatedVersion =
            InstallerManifest.requireInstallerVersion(
                rawInstallerVersion.get(),
                expectedFrameworkVersion,
                isRelease,
            )
        val jar = installerJarOutput.get().asFile
        // IzPack produces this archive outside Gradle's Jar task type. Stamp it
        // before calculating its checksum; publication never mutates these bytes.
        val buildNumber = buildNumberProvider.get()
        if (buildNumber.isNotEmpty()) {
            java.nio.file.FileSystems.newFileSystem(jar.toPath(), emptyMap<String, String>()).use {
                zip ->
                val path = zip.getPath("/META-INF/MANIFEST.MF")
                val modified = java.nio.file.Files.getLastModifiedTime(path)
                val mf = java.nio.file.Files.newInputStream(path).use { java.util.jar.Manifest(it) }
                mf.mainAttributes.putValue("Turboism-Build-Number", buildNumber)
                mf.mainAttributes.putValue("Turboism-Channel", buildChannelProvider.get())
                mf.mainAttributes.putValue("Turboism-Version", validatedVersion)
                mf.mainAttributes.putValue("Turboism-Source-Revision", buildSourceProvider.get())
                java.nio.file.Files.newOutputStream(path).use { mf.write(it) }
                java.nio.file.Files.setLastModifiedTime(path, modified)
            }
        }
        val shaFile = installerShaOutput.get().asFile
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        jar.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        // Records the bare file name only, so a downloaded release asset verifies with sha256sum
        // -c.
        shaFile.writeText(
            java.util.HexFormat.of().formatHex(digest.digest()) + "  " + jar.name + "\n"
        )
        logger.lifecycle("Turboism installer: ${jar.absolutePath} (${jar.length()} bytes)")
    }
}

// ---------------------------------------------------------------------------
// checkJavaInstaller — deterministic non-GUI verification
// ---------------------------------------------------------------------------

val checkJavaInstaller by
    tasks.registering(Exec::class) {
        group = "verification"
        description =
            "Runs the deterministic non-GUI Java installer verification matrix (console mode)."
        dependsOn(
            tasks.named("izPackCreateInstaller"),
            installerRegressionJarTask,
            checkInstallerPluginJsonUnicodeEscapes,
        )
        workingDir(rootDir)
        val rawInstallerVersion = installerVersion.orElse("")
        val expectedFrameworkVersion = frameworkVersion
        val isRelease = releaseBuild
        val distDirProvider = distDir
        val stageDirProvider = javaInstallerPayloadDir
        val regressionJarProvider = installerRegressionJarTask.flatMap { it.archiveFile }
        val manifestFile = releasePluginsFile
        val izpackDirProvider = izpackBaseDir
        executable = "python3"
        argumentProviders.add(
            org.gradle.process.CommandLineArgumentProvider {
                val validatedVersion =
                    InstallerManifest.requireInstallerVersion(
                        rawInstallerVersion.get(),
                        expectedFrameworkVersion,
                        isRelease,
                    )
                listOf(
                    "packaging/java-installer/verify-installer.py",
                    "--installer",
                    distDirProvider
                        .get()
                        .file("TurboismInstaller-$validatedVersion.jar")
                        .asFile
                        .absolutePath,
                    "--sha256",
                    distDirProvider
                        .get()
                        .file("TurboismInstaller-$validatedVersion.jar.sha256")
                        .asFile
                        .absolutePath,
                    "--payload",
                    stageDirProvider.get().asFile.absolutePath,
                    "--regression-jar",
                    regressionJarProvider.get().asFile.absolutePath,
                    "--manifest",
                    manifestFile.absolutePath,
                    "--installer-xml",
                    izpackDirProvider.get().file("installer.xml").asFile.absolutePath,
                )
            }
        )
    }
