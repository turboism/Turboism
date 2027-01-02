import java.util.jar.JarFile
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.jvm.tasks.Jar
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService

// Every exerciser jar carries exactly one premain agent. The shared helpers they
// link against (NativeAtlasWorkflow, NativeMemoryObservation, ...) stay in the jar,
// so each Jar task excludes only the sibling agent classes rather than listing a
// brittle positive include set.
val hostValidationAgentClasses =
    listOf(
        "ImageArchiveReuseHostAgent",
        "NativeFloatArrayHostAgent",
        "NativeTextureUploadHostAgent",
        "NativeWarpPositionHostAgent",
        "NativeResourceHostAgent",
    )

fun Jar.agentOnlyClasses(ownAgent: String) {
    from(compileImageArchiveHostProbe.flatMap { it.destinationDirectory }) {
        hostValidationAgentClasses
            .filter { it != ownAgent }
            .forEach { exclude("dev/turboism/validation/$it*") }
    }
}

val compileImageArchiveHostProbe by
    tasks.registering(JavaCompile::class) {
        group = "host verification"
        description =
            "Compiles the JDK-only native image archive auxiliary validator; never launches Cubism."
        source(fileTree("testing/host-validation/image-archive/src") { include("**/*.java") })
        classpath = files()
        destinationDirectory.set(layout.buildDirectory.dir("image-archive-host-probe/classes"))
        javaCompiler.set(
            project.extensions.getByType<JavaToolchainService>().compilerFor {
                languageVersion.set(JavaLanguageVersion.of(17))
            }
        )
        options.release.set(17)
        options.encoding = "UTF-8"
    }

val buildImageArchiveHostProbe by
    tasks.registering(Jar::class) {
        group = "host verification"
        description =
            "Builds the isolated native PNG archive validator; excluded from release artifacts."
        dependsOn(compileImageArchiveHostProbe)
        archiveFileName.set("image-archive-host-validation-exerciser.jar")
        destinationDirectory.set(layout.buildDirectory)
        agentOnlyClasses("ImageArchiveReuseHostAgent")
        manifest {
            attributes("Premain-Class" to "dev.turboism.validation.ImageArchiveReuseHostAgent")
        }
    }

tasks.register("checkImageArchiveValidationBundle") {
    group = "verification"
    description =
        "Checks native PNG reuse code is packaged and its validator is not in the product."
    dependsOn("previewBundle", buildImageArchiveHostProbe)
    doLast {
        val agent = project(":bootstrap").tasks.named<Jar>("jar").get().archiveFile.get().asFile
        JarFile(agent).use { jar ->
            check(
                jar.getJarEntry(
                    "dev/turboism/adapter/cubism/optimization/image/ImageArchiveReuseBridge.class"
                ) != null
            )
            check(
                jar.getJarEntry(
                    "dev/turboism/bootstrap/installer/archive/VerifiedImageArchiveReuseInstaller.class"
                ) != null
            )
            check(
                jar.getJarEntry("dev/turboism/validation/ImageArchiveReuseHostAgent.class") == null
            )
        }
        JarFile(buildImageArchiveHostProbe.get().archiveFile.get().asFile).use { jar ->
            check(
                jar.manifest.mainAttributes.getValue("Premain-Class") ==
                    "dev.turboism.validation.ImageArchiveReuseHostAgent"
            )
        }
    }
}

val buildFloatArrayHostProbe by
    tasks.registering(Jar::class) {
        group = "host verification"
        description = "Builds the test-only native float parser load/differential validator."
        dependsOn(compileImageArchiveHostProbe)
        archiveFileName.set("float-array-host-validation-exerciser.jar")
        destinationDirectory.set(layout.buildDirectory)
        agentOnlyClasses("NativeFloatArrayHostAgent")
        manifest {
            attributes("Premain-Class" to "dev.turboism.validation.NativeFloatArrayHostAgent")
        }
    }

tasks.register("checkFloatArrayValidationBundle") {
    group = "verification"
    description =
        "Checks the production native float cache and excludes all test-only parser/UI agents."
    dependsOn("previewBundle", buildFloatArrayHostProbe)
    doLast {
        val agent = project(":bootstrap").tasks.named<Jar>("jar").get().archiveFile.get().asFile
        JarFile(agent).use { jar ->
            check(
                jar.getJarEntry(
                    "dev/turboism/adapter/cubism/optimization/serialization/FloatArrayParseBridge.class"
                ) != null
            )
            check(
                jar.getJarEntry(
                    "dev/turboism/bootstrap/installer/archive/VerifiedFloatArrayParseCacheInstaller.class"
                ) != null
            )
            check(
                jar.entries().asSequence().none {
                    it.name.startsWith("dev/turboism/validation/NativeFloatArrayHostAgent") ||
                        it.name.startsWith("dev/turboism/validation/NativeAtlasWorkflow")
                }
            )
        }
        JarFile(buildFloatArrayHostProbe.get().archiveFile.get().asFile).use { jar ->
            check(
                jar.manifest.mainAttributes.getValue("Premain-Class") ==
                    "dev.turboism.validation.NativeFloatArrayHostAgent"
            )
        }
    }
}

val compileImageArchiveHostTests by
    tasks.registering(JavaCompile::class) {
        dependsOn(compileImageArchiveHostProbe)
        source(fileTree("testing/host-validation/image-archive/test") { include("**/*.java") })
        classpath = files(compileImageArchiveHostProbe.flatMap { it.destinationDirectory })
        destinationDirectory.set(layout.buildDirectory.dir("image-archive-host-probe/test-classes"))
        javaCompiler.set(
            project.extensions.getByType<JavaToolchainService>().compilerFor {
                languageVersion.set(JavaLanguageVersion.of(17))
            }
        )
        options.release.set(17)
        options.encoding = "UTF-8"
    }

val checkNativeHookHandles by
    tasks.registering(JavaExec::class) {
        group = "verification"
        description =
            "Checks nested registry/contributor installation lookup without launching Cubism."
        dependsOn(compileImageArchiveHostTests)
        classpath =
            files(
                compileImageArchiveHostProbe.flatMap { it.destinationDirectory },
                compileImageArchiveHostTests.flatMap { it.destinationDirectory },
            )
        mainClass.set("dev.turboism.validation.NativeHookHandlesTest")
        javaLauncher.set(
            project.extensions.getByType<JavaToolchainService>().launcherFor {
                languageVersion.set(JavaLanguageVersion.of(17))
            }
        )
    }

val checkNativeTextureFactorySelection by
    tasks.registering(JavaExec::class) {
        group = "verification"
        description =
            "Checks the native texture probe accepts only a reviewed shader owner and keeps the legacy default."
        dependsOn(compileImageArchiveHostTests)
        classpath =
            files(
                compileImageArchiveHostProbe.flatMap { it.destinationDirectory },
                compileImageArchiveHostTests.flatMap { it.destinationDirectory },
            )
        mainClass.set("dev.turboism.validation.NativeTextureFactorySelectionTest")
        javaLauncher.set(
            project.extensions.getByType<JavaToolchainService>().launcherFor {
                languageVersion.set(JavaLanguageVersion.of(17))
            }
        )
    }

val buildTextureUploadHostProbe by
    tasks.registering(Jar::class) {
        group = "host verification"
        description = "Builds the test-only native texture-data differential/load validator."
        dependsOn(compileImageArchiveHostProbe)
        archiveFileName.set("texture-upload-host-validation-exerciser.jar")
        destinationDirectory.set(layout.buildDirectory)
        agentOnlyClasses("NativeTextureUploadHostAgent")
        manifest {
            attributes("Premain-Class" to "dev.turboism.validation.NativeTextureUploadHostAgent")
        }
    }

tasks.register("checkTextureUploadValidationBundle") {
    group = "verification"
    description = "Checks production texture preparation and excludes the validation-only agents."
    dependsOn(
        "previewBundle",
        buildTextureUploadHostProbe,
        checkNativeHookHandles,
        checkNativeTextureFactorySelection,
    )
    doLast {
        val agent = project(":bootstrap").tasks.named<Jar>("jar").get().archiveFile.get().asFile
        JarFile(agent).use { jar ->
            check(
                jar.getJarEntry(
                    "dev/turboism/adapter/cubism/optimization/image/CanonicalRgbaImage.class"
                ) != null
            )
            check(
                jar.getJarEntry(
                    "dev/turboism/bootstrap/installer/render/VerifiedTextureUploadPreparationInstaller.class"
                ) != null
            )
            check(
                jar.entries().asSequence().none {
                    it.name.startsWith("dev/turboism/validation/NativeTextureUploadHostAgent") ||
                        it.name.startsWith("dev/turboism/validation/NativeFloatArrayHostAgent") ||
                        it.name.startsWith("dev/turboism/validation/NativeAtlasWorkflow")
                }
            )
        }
        JarFile(buildTextureUploadHostProbe.get().archiveFile.get().asFile).use { jar ->
            check(
                jar.manifest.mainAttributes.getValue("Premain-Class") ==
                    "dev.turboism.validation.NativeTextureUploadHostAgent"
            )
        }
        // Resolve method signature types with only the packaged probe and the JDK.
        // A source-tree compile can hide missing helper classes in the isolated agent JAR.
        java.net
            .URLClassLoader(
                arrayOf(buildTextureUploadHostProbe.get().archiveFile.get().asFile.toURI().toURL()),
                ClassLoader.getPlatformClassLoader(),
            )
            .use { loader ->
                loader
                    .loadClass("dev.turboism.validation.NativeTextureUploadHostAgent")
                    .declaredMethods
            }
    }
}

val buildWarpPositionHostProbe by
    tasks.registering(Jar::class) {
        group = "host verification"
        description = "Builds the test-only actual native warp position differential validator."
        dependsOn(compileImageArchiveHostProbe)
        archiveFileName.set("warp-position-host-validation-exerciser.jar")
        destinationDirectory.set(layout.buildDirectory)
        agentOnlyClasses("NativeWarpPositionHostAgent")
        manifest {
            attributes("Premain-Class" to "dev.turboism.validation.NativeWarpPositionHostAgent")
        }
    }

tasks.register("checkWarpPositionValidationBundle") {
    group = "verification"
    description = "Checks guarded native projection packaging and excludes test-only helpers."
    dependsOn("previewBundle", buildWarpPositionHostProbe)
    doLast {
        val agent = project(":bootstrap").tasks.named<Jar>("jar").get().archiveFile.get().asFile
        JarFile(agent).use { jar ->
            check(
                jar.getJarEntry(
                    "dev/turboism/adapter/cubism/optimization/geometry/WarpPositionProjectionBridge.class"
                ) != null
            )
            check(
                jar.getJarEntry(
                    "dev/turboism/bootstrap/installer/warp/VerifiedWarpPositionProjectionInstaller.class"
                ) != null
            )
            check(
                jar.entries().asSequence().none { it.name.startsWith("dev/turboism/validation/") }
            )
        }
        JarFile(buildWarpPositionHostProbe.get().archiveFile.get().asFile).use { jar ->
            check(
                jar.manifest.mainAttributes.getValue("Premain-Class") ==
                    "dev.turboism.validation.NativeWarpPositionHostAgent"
            )
        }
    }
}

val buildResourceHostProbe by
    tasks.registering(Jar::class) {
        group = "host verification"
        description = "Builds the test-only phase-marked native resource workload."
        dependsOn(compileImageArchiveHostProbe)
        archiveFileName.set("resource-host-validation-exerciser.jar")
        destinationDirectory.set(layout.buildDirectory)
        agentOnlyClasses("NativeResourceHostAgent")
        manifest {
            attributes("Premain-Class" to "dev.turboism.validation.NativeResourceHostAgent")
        }
    }

tasks.register("checkResourceValidationBundle") {
    group = "verification"
    dependsOn("previewBundle", buildResourceHostProbe)
    doLast {
        val agent = project(":bootstrap").tasks.named<Jar>("jar").get().archiveFile.get().asFile
        JarFile(agent).use { jar ->
            check(
                jar.entries().asSequence().none { it.name.startsWith("dev/turboism/validation/") }
            )
        }
        JarFile(buildResourceHostProbe.get().archiveFile.get().asFile).use { jar ->
            check(
                jar.manifest.mainAttributes.getValue("Premain-Class") ==
                    "dev.turboism.validation.NativeResourceHostAgent"
            )
            check(jar.getJarEntry("dev/turboism/validation/NativeMemoryObservation.class") != null)
        }
    }
}
