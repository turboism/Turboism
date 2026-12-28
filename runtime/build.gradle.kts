import dev.turboism.gradle.internal.JavaToolchainHomes
import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    id("turboism.java-conventions")
    // The shared HostSnapshotSource double lives in `src/testFixtures/java` so that
    // `:testing:integration-tests` can consume it: `:testing:test-support` depends only on
    // `:sdk` and therefore cannot see runtime types without a dependency cycle.
    id("java-test-fixtures")
}

val generatedCoreCatalogRoot =
    layout.buildDirectory.dir("generated/sources/cubism-core-catalog/java/main")
val generatedCoreCatalogFile = generatedCoreCatalogRoot.map {
    it.file("dev/turboism/adapter/cubism/core/GeneratedCorePublicApiCatalog.java")
}
val generatedCoreSelectorContractFile = generatedCoreCatalogRoot.map {
    it.file("dev/turboism/mapping/verification/selector/CorePublicApiSelectorContract.java")
}

val generateCorePublicApiCatalog by
    tasks.registering(Exec::class) {
        group = "build"
        description = "Generates the complete internal Cubism Core public-member catalog."
        inputs.files(
            rootProject.file("scripts/cubism_core_api.py"),
            rootProject.file("scripts/cubism_core_policy.py"),
            rootProject.file("compatibility/cubism/core-api/policy/cubism-core-member-policy.json"),
            fileTree(rootProject.file("compatibility/cubism/core-api/observed")) {
                include("*.json")
            },
        )
        outputs.file(generatedCoreCatalogFile)
        outputs.cacheIf { true }
        doFirst {
            val output = generatedCoreCatalogFile.get().asFile
            output.parentFile.mkdirs()
            val inventories =
                rootProject
                    .file("compatibility/cubism/core-api/observed")
                    .listFiles { f -> f.name.endsWith(".json") }
                    .sorted()
                    .flatMap { inventory -> listOf("--inventory", inventory.absolutePath) }
            commandLine(
                listOf(
                    "python3",
                    rootProject.file("scripts/cubism_core_policy.py").absolutePath,
                    "render-java",
                    "--policy",
                    rootProject
                        .file("compatibility/cubism/core-api/policy/cubism-core-member-policy.json")
                        .absolutePath,
                    "--output",
                    output.absolutePath,
                ) + inventories
            )
        }
    }

val generatedVerificationRoot =
    layout.buildDirectory.dir("generated/sources/verification/java/main")

val generateVerificationSources by
    tasks.registering(Exec::class) {
        dependsOn(rootProject.tasks.named("materializeDraftContracts"))
        dependsOn(rootProject.tasks.named("materializeVerificationRecords"))
        group = "build"
        description =
            "Renders verification manifests and selector contracts from byte-hashed records plus family authoring files."
        inputs.files(
            rootProject.file("scripts/generate_verification_sources.py"),
            rootProject.file("compatibility/cubism/reviewed-releases.json"),
            rootProject.file("scripts/preview/reviewed_host_artifacts.py"),
            rootProject.file("scripts/turboism_dev/alias_vocabulary.py"),
            rootProject.file("scripts/turboism_dev/json_io.py"),
            rootProject.file(
                "runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes/model-update-skip.json"
            ),
            rootProject.file(
                "runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes/incremental-update.json"
            ),
            fileTree(rootProject.file("scripts/verification-sources")),
            fileTree(rootProject.file("build/generated/verification")) {
                include("*.json")
            },
            fileTree(rootProject.file("build/generated/draft/mapping-packs")) {
                include("*.json")
            },
            fileTree(rootProject.file("runtime/src/main/java/dev/turboism/adapter/cubism")) {
                include("**/*.java")
            },
            fileTree(rootProject.file("runtime/src/main/java/dev/turboism/ui")) {
                include("**/*.java")
            },
        )
        outputs.dir(generatedVerificationRoot)
        outputs.cacheIf { true }
        doFirst {
            commandLine(
                "python3",
                rootProject.file("scripts/generate_verification_sources.py"),
                rootProject.rootDir.absolutePath,
                "render",
                "--out",
                generatedVerificationRoot.get().asFile,
            )
        }
    }

val generateCorePublicApiSelectorContract by
    tasks.registering(Exec::class) {
        dependsOn(rootProject.tasks.named("materializeVerificationRecords"))
        group = "build"
        description = "Generates the exact Cubism Core selector/profile contract."
        inputs.files(
            rootProject.file("scripts/cubism_core_api.py"),
            rootProject.file("scripts/cubism_core_selector_policy.py"),
            rootProject.file(
                "compatibility/cubism/core-api/policy/cubism-core-selector-policy.json"
            ),
            fileTree(rootProject.file("build/generated/verification")) {
                include("cubism-*-core-model-read.json")
            },
        )
        outputs.file(generatedCoreSelectorContractFile)
        outputs.cacheIf { true }
        doFirst {
            val output = generatedCoreSelectorContractFile.get().asFile
            output.parentFile.mkdirs()
            // The task declares one output file, so Gradle will not remove a copy this generator
            // emitted under a previous package. An exact-host run found exactly that: a stale
            // CorePublicApiSelectorContract from the pre-`selector` package was still compiled into
            // the agent jar alongside the current one, and the classloader reached the stale
            // constants first. Sweep any same-named generated source outside the current package.
            val root = generatedCoreCatalogRoot.get().asFile
            root
                .walkTopDown()
                .filter { it.isFile && it.name == output.name && it != output }
                .forEach {
                    logger.lifecycle("removing stale generated ${it.relativeTo(root)}")
                    it.delete()
                }
            commandLine(
                listOf(
                    "python3",
                    rootProject.file("scripts/cubism_core_selector_policy.py").absolutePath,
                    "render-java",
                    "--policy",
                    rootProject
                        .file(
                            "compatibility/cubism/core-api/policy/cubism-core-selector-policy.json"
                        )
                        .absolutePath,
                    "--record-dir",
                    rootProject.file("build/generated/verification").absolutePath,
                    "--output",
                    output.absolutePath,
                )
            )
        }
    }

val generatedPythonSdkJavaRoot = layout.buildDirectory.dir("generated/sources/python-sdk/java/main")
val generatedPythonSdkJavaFile = generatedPythonSdkJavaRoot.map {
    it.file("dev/turboism/script/gateway/GeneratedSdkDispatcher.java")
}
// The generator also emits sibling literal-part classes next to the dispatcher once the admitted
// SDK surface exceeds one class file's constant-pool budget, so the declared output is the package
// directory rather than the single dispatcher file.
val generatedPythonSdkJavaPackage = generatedPythonSdkJavaRoot.map {
    it.dir("dev/turboism/script/gateway")
}
val generatedPythonSdkResourceRoot = layout.buildDirectory.dir("generated/resources/python-sdk")
val generatedPythonSdkPackageDir = generatedPythonSdkResourceRoot.map {
    it.dir("META-INF/turboism/python")
}
val generatedPythonSdkPypiDistDir = rootProject.layout.buildDirectory.dir("python-sdk-dist")
val generatedPythonSdkJavadocCatalogFile =
    layout.buildDirectory.file("generated/python-sdk-javadoc-catalog.json")
val pythonSdkJavadocJavaHome = JavaToolchainHomes.compilerHome(project, 17)

val generatePythonSdkBindings by
    tasks.registering(Exec::class) {
        group = "build"
        description =
            "Generates the zero-reflection Java SDK dispatch table and Pythonic turboism SDK + .pyi stubs + PyPI package."
        val sdkClasses =
            project(":sdk").extensions.getByType<SourceSetContainer>().named("main").map {
                it.output.classesDirs
            }
        val sdkSourceDir = project(":sdk").file("src/main/java")
        val javadocExtractorSource =
            rootProject.file("scripts/sdk-api/java/SdkJavadocExtractor.java")
        val sdkVersion = rootProject.extra["turboismFrameworkVersion"] as String
        dependsOn(":sdk:classes")
        inputs.files(
            rootProject.file("scripts/generate_python_sdk.py"),
            fileTree(rootProject.file("scripts/python_sdk_gen")) { include("**/*.py") },
            rootProject.file("scripts/python-sdk-read-only-manifest.json"),
            rootProject.file("scripts/python-sdk-static-permission-manifest.json"),
            fileTree(rootProject.file("scripts/sdk-api")) { include("*.py") },
            javadocExtractorSource,
            fileTree(sdkSourceDir) { include("**/*.java") },
            fileTree(rootProject.file("scripts/python_sdk_template")) { include("_runtime*.py") },
            rootProject.file("scripts/python_sdk_template/plugin_cli.py"),
            fileTree(rootProject.file("scripts/python_sdk_template")) {
                include("_plugin_cli_*.py")
            },
            rootProject.file(
                "sdk/src/main/resources/dev/turboism/sdk/permission/permission-ids.txt"
            ),
            sdkClasses,
        )
        inputs.property("sdkVersion", sdkVersion)
        inputs.property("javadocJavaHome", pythonSdkJavadocJavaHome)
        outputs.dir(generatedPythonSdkJavaPackage)
        outputs.file(generatedPythonSdkJavadocCatalogFile)
        outputs.dir(generatedPythonSdkResourceRoot)
        outputs.dir(generatedPythonSdkPypiDistDir)
        outputs.cacheIf { true }
        doFirst {
            generatedPythonSdkJavaFile.get().asFile.parentFile.mkdirs()
            generatedPythonSdkPackageDir.get().asFile.mkdirs()
            generatedPythonSdkPypiDistDir.get().asFile.mkdirs()
            generatedPythonSdkJavadocCatalogFile.get().asFile.parentFile.mkdirs()
            environment("TURBOISM_SDK_JAVADOC_JAVA_HOME", pythonSdkJavadocJavaHome.get())
            commandLine(
                "python3",
                rootProject.file("scripts/generate_python_sdk.py").absolutePath,
                "--sdk-input",
                sdkClasses.get().singleFile.absolutePath,
                "--sdk-source-dir",
                sdkSourceDir.absolutePath,
                "--read-only-manifest",
                rootProject.file("scripts/python-sdk-read-only-manifest.json").absolutePath,
                "--static-permission-manifest",
                rootProject.file("scripts/python-sdk-static-permission-manifest.json").absolutePath,
                "--static-permission-manifest-output",
                generatedPythonSdkResourceRoot
                    .get()
                    .file("dev/turboism/script/gateway/python-sdk-static-permission-manifest.json")
                    .asFile
                    .absolutePath,
                "--javadoc-catalog-output",
                generatedPythonSdkJavadocCatalogFile.get().asFile.absolutePath,
                "--java-output",
                generatedPythonSdkJavaFile.get().asFile.absolutePath,
                "--python-output-dir",
                generatedPythonSdkPackageDir.get().asFile.absolutePath,
                "--pypi-dist-dir",
                generatedPythonSdkPypiDistDir.get().asFile.absolutePath,
                "--version",
                sdkVersion,
            )
        }
    }

val generatedHostTableBindingsRoot =
    layout.buildDirectory.dir("generated/sources/host-table-bindings/java/main")

val generateHostTableBindings by
    tasks.registering(Exec::class) {
        group = "build"
        description =
            "Validates all host mapping JSON tables against schema v2 and generates domain Optimization*HostNames.java bindings and HostTableVersions.java."
        inputs.files(
            rootProject.file("scripts/generate_host_table_bindings.py"),
            rootProject.file("scripts/turboism_dev/class_pins.py"),
            rootProject.file("scripts/turboism_dev/json_io.py"),
            rootProject.file("scripts/preview/reviewed_host_artifacts.py"),
            rootProject.file("compatibility/cubism/reviewed-releases.json"),
            rootProject.file("runtime/src/main/resources/dev/turboism/mapping/host-symbols.json"),
            fileTree(
                rootProject.file(
                    "runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes"
                )
            ) {
                include("*.json")
            },
        )
        outputs.dir(generatedHostTableBindingsRoot)
        outputs.cacheIf { true }
        doFirst {
            generatedHostTableBindingsRoot.get().asFile.mkdirs()
            commandLine(
                "python3",
                rootProject.file("scripts/generate_host_table_bindings.py").absolutePath,
                rootProject.rootDir.absolutePath,
                "render",
                "--out",
                generatedHostTableBindingsRoot.get().asFile.absolutePath,
            )
        }
    }

sourceSets.named("main") {
    java.srcDir(generatedCoreCatalogRoot)
    java.srcDir(generatedVerificationRoot)
    java.srcDir(generatedPythonSdkJavaRoot)
    java.srcDir(generatedHostTableBindingsRoot)
    resources.srcDir(generatedPythonSdkResourceRoot)
}

// Transitional doclint relaxation for :runtime while historical Javadoc depth backlogs
// (constructors, members, tags) burn down per subdomain in scripts/test/check_code_quality.py.
// Exit mechanism: once every JAVADOC_RUNTIME_*_BACKLOG_BY_SUBDOMAIN ceiling reaches 0,
// delete this `turboismJavadoc` block and the temporary `checkStrictSubdomainJavadoc` task
// so :runtime inherits `-Xdoclint:all -Xwerror` across all hand-authored sources.
turboismJavadoc {
    doclintGroups.set("syntax,reference,html")
    transitionalRelaxationReason.set(
        "Transitional gate while :runtime subdomain Javadoc depth backlogs burn down to zero " +
            "in scripts/test/check_code_quality.py; delete once all subdomain ceilings reach 0."
    )
}

tasks.named<Javadoc>("javadoc") {
    // Scan only hand-authored runtime sources so generated catalogs, bindings, and verification
    // manifests do not inject synthetic doclint noise.
    source = fileTree("src/main/java") { include("**/*.java") }
}

val runtimeJavadocSubdomainsFile = rootProject.file("scripts/test/check_code_quality.py")
val runtimeJavadocSubdomains =
    dev.turboism.gradle.internal.RuntimeJavadocSubdomains.load(
        runtimeJavadocSubdomainsFile.toPath()
    )

val checkStrictSubdomainJavadoc by
    tasks.registering(Javadoc::class) {
        group = "verification"
        description =
            "Enforces -Xdoclint:all -Xwerror on every :runtime subdomain whose Javadoc depth " +
                "ceilings in scripts/test/check_code_quality.py have reached 0."
        inputs.file(runtimeJavadocSubdomainsFile)
        classpath = sourceSets.main.get().compileClasspath + sourceSets.main.get().output
        setDestinationDir(layout.buildDirectory.dir("docs/strict-subdomain-javadoc").get().asFile)
        // Scan only hand-authored src/main/java files in zero-backlog subdomains so generated
        // sources are never scanned and newly cleared subdomains automatically join this gate.
        source =
            fileTree("src/main/java") {
                if (runtimeJavadocSubdomains.otherSubdomainZeroBacklog()) {
                    include("**/*.java")
                    for (nonZero in runtimeJavadocSubdomains.nonZeroNamedSubdomains()) {
                        exclude("dev/turboism/$nonZero/**")
                    }
                } else {
                    for (zeroNamed in runtimeJavadocSubdomains.zeroBacklogNamedSubdomains()) {
                        include("dev/turboism/$zeroNamed/**/*.java")
                    }
                }
            }
        onlyIf { runtimeJavadocSubdomains.hasZeroBacklogSubdomains() }
    }

// Test fixtures are a second published-shape JAR, so it carries the same worktree classifier
// as the main JAR: build output must stay attributable to one worktree
// (`scripts/test/test_worktree_artifact_boundary.sh`).
val resolvedWorktreeId = rootProject.extra["turboismResolvedWorktreeId"] as String

tasks.named<Jar>("testFixturesJar") {
    archiveClassifier.set("test-fixtures-$resolvedWorktreeId")
}

// The fixtures dependency makes Gradle resolve :runtime's own main artifact (the JAR) for the
// test classpath, which drops the compiled `classes/java/main` and `resources/main` entries it
// had before. Classpath scanning tests need the directories --
// `VerificationManifestAdmissionPreflightTest` indexes the generated `*VerificationManifest`
// class files -- so the compiled output stays in front of the JAR, i.e. the classpath order the
// project had without a fixtures source set.
sourceSets.named("test") {
    runtimeClasspath = output + sourceSets.main.get().output + runtimeClasspath
}

val frameworkVersionResource =
    layout.buildDirectory.file(
        "generated/resources/turboism-framework-version/framework-version.properties"
    )

val generateFrameworkVersionResource by tasks.registering {
    group = "build"
    description = "Generates the framework version resource packaged into the runtime."
    @Suppress("UNCHECKED_CAST")
    val metadata = rootProject.extra["turboismBuildMetadata"] as Map<String, String>
    inputs.properties(metadata)
    outputs.file(frameworkVersionResource)
    doLast {
        val file = frameworkVersionResource.get().asFile
        file.parentFile.mkdirs()
        // Stable order and no generated timestamp: rebuilding identical inputs is reproducible.
        file.writeText(
            metadata.entries.joinToString("\n", postfix = "\n") { (key, value) -> "$key=$value" }
        )
    }
}

tasks.named<ProcessResources>("processResources") {
    dependsOn(generateFrameworkVersionResource, generatePythonSdkBindings)
    duplicatesStrategy = org.gradle.api.file.DuplicatesStrategy.INCLUDE
    from(frameworkVersionResource) {
        into("META-INF/turboism")
    }
    // Single-source manifests shared with the packaging/installer lanes; bundled
    // so the runtime reads byte-identical pins and retired ids at runtime.
    from(rootProject.file("packaging/retired-plugins.txt")) {
        into("META-INF/turboism")
    }
    from(rootProject.file("packaging/release-plugins.txt")) {
        into("META-INF/turboism")
    }
    from(rootProject.file("packaging/managed-graal.json")) {
        into("META-INF/turboism")
    }
    from(
        rootProject.file("scripts/verification-sources/bytecode-contract-coverage-baseline.json")
    ) {
        into("META-INF/turboism")
    }
    from(rootProject.file("distribution/release-notes")) {
        include("*.json")
        into("META-INF/turboism/release-notes")
    }
    from(rootProject.file("distribution/changelog.json")) {
        into("META-INF/turboism/release-notes")
    }
    from(rootProject.file("distribution/beta-changelog.json")) {
        into("META-INF/turboism/release-notes")
    }
    from(rootProject.file("docs/en/CHANGELOG.md")) {
        into("META-INF/turboism/release-notes")
    }
}

tasks.named<JavaCompile>("compileJava") {
    // `:runtime:compileJava` compiles Error Prone across both handwritten runtime sources and large
    // generated sources (such as `GeneratedSdkDispatcher.java`), which exceeds Gradle's default
    // 512 MiB forked compiler worker heap.
    options.forkOptions.memoryMaximumSize = "2g"
    dependsOn(
        generateCorePublicApiCatalog,
        generateCorePublicApiSelectorContract,
        generateVerificationSources,
        generatePythonSdkBindings,
        generateHostTableBindings,
    )
}

val protocolRecordValidationTest by
    tasks.registering(Test::class) {
        group = "verification"
        description = "Runs the focused Distribution Slice 1A protocol-record validation suite."
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        filter {
            includeTestsMatching("dev.turboism.distribution.record.*")
            isFailOnNoMatchingTests = true
        }
    }

val asyncHostReadFoundationTest by
    tasks.registering(Test::class) {
        group = "verification"
        description = "Runs the runtime async host-read lane, source, and lifecycle contract tests."
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        maxParallelForks = 1
        filter {
            includeTestsMatching("dev.turboism.hostread.*")
            isFailOnNoMatchingTests = true
        }
    }

val warpAltMirrorArtifactTest by
    tasks.registering(Test::class) {
        group = "verification"
        description =
            "Checks warp Alt-mirror hook and toolbar contracts against every reviewed Cubism JAR."
        val refRoot = providers.environmentVariable("TURBOISM_CUBISM_REF_ROOT").orElse("")
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        systemProperty("turboism.cubismRefRoot", refRoot.get())
        inputs.property("cubismRefRoot", refRoot)
        if (refRoot.get().isNotBlank()) {
            inputs.files(fileTree(refRoot.get()) { include("*/Live2D_Cubism.jar") })
        }
        // Real host constructors create a relative data/.tmp tree. Keep it in this worktree's build
        // output.
        val isolatedHostDir = layout.buildDirectory.dir("warp-alt-mirror-artifact-host")
        doFirst {
            isolatedHostDir.get().asFile.mkdirs()
            workingDir(isolatedHostDir.get().asFile)
        }
        doFirst {
            require(refRoot.get().isNotBlank()) {
                "Set TURBOISM_CUBISM_REF_ROOT to a directory containing <version>/Live2D_Cubism.jar"
            }
        }
        filter {
            includeTestsMatching(
                "dev.turboism.adapter.cubism.warpalt.WarpAltMirrorReviewedArtifactsTest"
            )
            isFailOnNoMatchingTests = true
        }
    }

val parameterLockArtifactTest by
    tasks.registering(Test::class) {
        group = "verification"
        description =
            "Checks parameter-lock interception, row UI transformations and lifecycle targets against every reviewed Cubism JAR."
        val refRoot = providers.environmentVariable("TURBOISM_CUBISM_REF_ROOT").orElse("")
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        maxParallelForks = 1
        systemProperty("turboism.cubismRefRoot", refRoot.get())
        inputs.property("cubismRefRoot", refRoot)
        dependsOn(rootProject.tasks.named("materializeVerificationRecords"))
        inputs.files(
            rootProject.fileTree("build/generated/verification") {
                include("cubism-*-editor-model.json", "cubism-*-ui-control-appearance.json")
            }
        )
        if (refRoot.get().isNotBlank()) {
            inputs.files(fileTree(refRoot.get()) { include("*/Live2D_Cubism.jar") })
        }
        doFirst {
            require(refRoot.get().isNotBlank()) {
                "Set TURBOISM_CUBISM_REF_ROOT to a directory containing <version>/Live2D_Cubism.jar"
            }
        }
        filter {
            includeTestsMatching(
                "dev.turboism.mapping.verification.ParameterLockReviewedArtifactsTest"
            )
            isFailOnNoMatchingTests = true
        }
    }

val hostTableArtifactTest by
    tasks.registering(Test::class) {
        group = "verification"
        description =
            "Verifies every resolved class entry in host-class-catalog.json, host-symbols.json, all target-classes tables, all host-bindings tables, all bytecode-contracts, editor-history-domains.json, editor-history-closure-rules.json, and editor-history-enums.json against every reviewed Cubism JAR."
        val refRoot = providers.environmentVariable("TURBOISM_CUBISM_REF_ROOT").orElse("")
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        maxParallelForks = 1
        maxHeapSize = "2g"
        systemProperty("turboism.cubismRefRoot", refRoot.get())
        inputs.property("cubismRefRoot", refRoot)
        inputs.files(
            rootProject.file(
                "runtime/src/main/resources/dev/turboism/mapping/host-class-catalog.json"
            ),
            rootProject.file("runtime/src/main/resources/dev/turboism/mapping/host-symbols.json"),
            rootProject.file(
                "runtime/src/main/resources/dev/turboism/adapter/cubism/editor-history-closure-rules.json"
            ),
            rootProject.file(
                "runtime/src/main/resources/dev/turboism/adapter/cubism/editor-history-domains.json"
            ),
            rootProject.file(
                "runtime/src/main/resources/dev/turboism/adapter/cubism/editor-history-enums.json"
            ),
            rootProject.file("scripts/verification-sources/host-table-member-bindings.json"),
            rootProject.file(
                "scripts/verification-sources/host-table-descriptor-coverage-baseline.json"
            ),
            rootProject.file(
                "scripts/verification-sources/bytecode-contract-coverage-baseline.json"
            ),
            rootProject.file(
                "scripts/verification-sources/bytecode-contract-expected-shape-baseline.json"
            ),
            rootProject.fileTree(
                "runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes"
            ) {
                include("*.json")
            },
            rootProject.fileTree(
                "runtime/src/main/resources/dev/turboism/mapping/bytecode-contracts"
            ) {
                include("*.json")
            },
            rootProject.fileTree(
                "runtime/src/test/resources/dev/turboism/mapping/bytecode-contract-shapes"
            ) {
                include("*.json")
            },
            rootProject.fileTree("runtime/src/main/resources/dev/turboism/mapping/host-bindings") {
                include("*.json")
            },
        )
        if (refRoot.get().isNotBlank()) {
            inputs.files(fileTree(refRoot.get()) { include("*/Live2D_Cubism.jar") })
        }
        doFirst {
            require(refRoot.get().isNotBlank()) {
                "Set TURBOISM_CUBISM_REF_ROOT to a directory containing <version>/Live2D_Cubism.jar"
            }
        }
        filter {
            includeTestsMatching("dev.turboism.mapping.verification.HostTableReviewedArtifactsTest")
            isFailOnNoMatchingTests = true
        }
    }

tasks.register<JavaExec>("extractReviewedContracts") {
    group = "verification"
    description =
        "Deterministically extract expectedShape, ClassIdentityContract, and JVM descriptors across all 21 reviewed Cubism JARs."
    dependsOn("testClasses")
    classpath = sourceSets.named("test").get().runtimeClasspath
    mainClass.set("dev.turboism.mapping.verification.ReviewedContractExtractorCli")
    val refRoot =
        providers
            .gradleProperty("turboismCubismRefRoot")
            .orElse(providers.environmentVariable("TURBOISM_CUBISM_REF_ROOT"))
            .orElse("")
    systemProperty("turboism.cubismRefRoot", refRoot.get())
    val cliArgs = providers.gradleProperty("extractArgs").orElse("")
    doFirst {
        if (cliArgs.get().isNotBlank()) {
            args(cliArgs.get().split(Regex("\\s+")).filter { it.isNotBlank() })
        }
    }
}

val reviewedCubismArtifactTest by
    tasks.registering(Test::class) {
        group = "verification"
        description =
            "Runs all pure 21-JAR static bytecode verification tests in :runtime against reviewed Cubism Editor JARs."
        val refRoot =
            providers
                .environmentVariable("TURBOISM_CUBISM_REF_ROOT")
                .orElse(providers.environmentVariable("TURBOISM_CUBISM_REF"))
                .orElse(providers.systemProperty("turboism.cubismRefRoot"))
                .orElse("")
        val resolvedRefRoot = refRoot.get().trim()
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        maxParallelForks = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        maxHeapSize = "2g"
        dependsOn(rootProject.tasks.named("materializeVerificationRecords"))
        inputs.property("cubismRefRoot", refRoot)
        inputs.files(
            rootProject.fileTree("build/generated/verification") { include("*.json") },
            rootProject.file(
                "runtime/src/main/resources/dev/turboism/mapping/host-class-catalog.json"
            ),
            rootProject.file("runtime/src/main/resources/dev/turboism/mapping/host-symbols.json"),
            rootProject.fileTree(
                "runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes"
            ) {
                include("*.json")
            },
            rootProject.fileTree(
                "runtime/src/main/resources/dev/turboism/mapping/bytecode-contracts"
            ) {
                include("*.json")
            },
            rootProject.fileTree(
                "runtime/src/test/resources/dev/turboism/mapping/bytecode-contract-shapes"
            ) {
                include("*.json")
            },
            rootProject.fileTree("runtime/src/main/resources/dev/turboism/mapping/host-bindings") {
                include("*.json")
            },
        )
        if (resolvedRefRoot.isNotEmpty()) {
            val refDir = file(resolvedRefRoot)
            val jar5305 = refDir.resolve("5.3.05/Live2D_Cubism.jar")
            val jar5302 = refDir.resolve("5.3.02/Live2D_Cubism.jar")
            environment("TURBOISM_CUBISM_REF_ROOT", resolvedRefRoot)
            environment("TURBOISM_CUBISM_REF", resolvedRefRoot)
            systemProperty("turboism.cubismRefRoot", resolvedRefRoot)
            systemProperty("turboism.test.cubismRefDir", resolvedRefRoot)
            if (jar5305.isFile) {
                systemProperty("turboism.test.cubismEditorJar", jar5305.absolutePath)
                systemProperty("turboism.test.cubism5305Jar", jar5305.absolutePath)
                systemProperty("turboism.cubismHostJar", jar5305.absolutePath)
            }
            if (jar5302.isFile) {
                systemProperty("turboism.test.cubism5302Jar", jar5302.absolutePath)
            }
            inputs.files(fileTree(refDir) { include("*/Live2D_Cubism.jar") })
        }
        doFirst {
            require(resolvedRefRoot.isNotEmpty()) {
                "Set TURBOISM_CUBISM_REF_ROOT or TURBOISM_CUBISM_REF to a directory containing <version>/Live2D_Cubism.jar"
            }
        }
        filter {
            includeTestsMatching(
                "dev.turboism.adapter.cubism.warpalt.WarpAltMirrorActionContextTest.configuredHostHasPinnedReadOnlyActionView"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.meshsetup.SkippedFrameMeshSetupElisionArtifactTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.sorting.SortingInfoCacheArtifactTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.scenehandler.InputAndRenderWeavesArtifactTest"
            )
            // WarpGridInterpolationArtifactTest.everyConfiguredReviewedArtifactRewritesWarpGridInterpolation
            // has a pre-existing Condy AtomicReference assertion mismatch on main (#1491); exclude
            // that method while keeping the rest of the class.
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.warpgrid.WarpGridInterpolationArtifactTest"
            )
            excludeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.warpgrid.WarpGridInterpolationArtifactTest.everyConfiguredReviewedArtifactRewritesWarpGridInterpolation"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessArtifactTest"
            )
            // PhysicsAccelerationArtifactTest and AnimationAccelerationArtifactTest link against
            // Cubism app/lib third-party JARs (jdom, kotlin-stdlib) during class loading /
            // -Xverify:all
            // and are excluded from this pure 21-JAR static suite.
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.physicsopen.PhysicsOpenArtifactTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.physicsviewer.PhysicsViewerArtifactTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.editor.NativePhysicsParameterOverviewContractTest.everyReviewedHostExposesTheNativeOverviewContract"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.lineupload.LineRendererUploadSplitArtifactTest"
            )
            // ParameterRowRepaintArtifactTest has a pre-existing reference-method mismatch on main;
            // tracked separately rather than relaxing assertions.
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.hittest.MeshHitTestArtifactTest"
            )
            // RenderPassTraversalArtifactTest.entityMaterialTransformerRewritesAllVersionsOptimizesClearValuesAndVerifiesStrict
            // has a pre-existing Condy AtomicReference descriptor assertion mismatch on main
            // (#1491).
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.renderpass.RenderPassTraversalArtifactTest"
            )
            excludeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.renderpass.RenderPassTraversalArtifactTest.entityMaterialTransformerRewritesAllVersionsOptimizesClearValuesAndVerifiesStrict"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.extendedinterpolation.ExtendedInterpolationSetupArtifactTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.extinterpsibling.ExtendedInterpolationSiblingArtifactTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.deferred.DeferredGlErrorCheckArtifactTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.psd.PsdPassThroughBlendTransformerTest.transformsRealReviewedCubismArtifactsCleanly"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.editor.history.NativeUndoManagerTransformerTest.realHostJarsWeaveCUndoManagerAndSwingMultiTargetsAcrossAllVersions"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.bytecode.ui.SlidableIntDragTransformerTest.transformsEveryReviewedCubismArtifactCleanly"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.bytecode.ui.HostDefaultsReadyMethodTransformerTest.confirmsStaticSetupSignatureAndWeavingAcrossAllReviewedCubismJars"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.mirror.MirrorRelationCoordinatorTest.hostHandlesResolveAndRestoreCParameterSetUpdateVersionAcrossReviewedCubismJars"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.clipmaskpicker.ClipMaskPickerArtifactTest.weavesAllReviewedCubismReleasesCleanly"
            )
            // Pure static 21-JAR method only (actualArtMeshRefsMirrorWeightedMotion... requires
            // app/lib kotlin-stdlib).
            includeTestsMatching(
                "dev.turboism.adapter.cubism.warpalt.WarpAltMirrorReviewedArtifactsTest.everyReviewedVersionHasAllHookTargetsAndButtonSurfaces"
            )
            includeTestsMatching(
                "dev.turboism.mapping.verification.ParameterLockReviewedArtifactsTest"
            )
            includeTestsMatching("dev.turboism.mapping.verification.HostTableReviewedArtifactsTest")
            includeTestsMatching("dev.turboism.ui.table.SceneTableHostProfileReviewedArtifactsTest")
            includeTestsMatching(
                "dev.turboism.exportsettings.ExportSettingsHostProfileReviewedArtifactsTest"
            )
            includeTestsMatching(
                "dev.turboism.exportsettings.ProtectedExportChooserProfileReviewedArtifactsTest"
            )
            includeTestsMatching(
                "dev.turboism.mapping.verification.MediaExportBytecodeSemanticVerificationTest.allReviewedCubismJarsSatisfyMediaExportBytecodeSemantics"
            )
            includeTestsMatching("dev.turboism.automesh.host.AutoMeshFunnelReviewedArtifactsTest")
            // AutoMeshPanelAttachReviewedArtifactsTest.everyReviewedArtifactCarriesTheAttachLookupInTheConstructor
            // has a pre-existing Condy Properties.get assertion mismatch on main (#1491).
            includeTestsMatching(
                "dev.turboism.automesh.host.AutoMeshPanelAttachReviewedArtifactsTest.everyReviewedArtifactDecoratesAllThreeContainers"
            )
            includeTestsMatching("dev.turboism.automesh.host.AutoMeshFunnelElementTypeTest")
            includeTestsMatching(
                "dev.turboism.automesh.host.AutoMeshSelectorRowReviewedArtifactsTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.mesh.NativeArtMeshModelingContractTest.externalizedModelingSelectorsExistAcrossAllReviewedCubismJars"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.mesh.NativeAutoMeshWriteTest.eachReviewedArtifactCarriesOneSourceUpdateActionTheModelingWriteNames"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.mesh.NativeAutoMeshWriteTest.everyHostClassNameTheWriteLoadsExistsInEachReviewedArtifact"
            )
            includeTestsMatching(
                "dev.turboism.automesh.host.AutoMeshLiveRouteTest.theMeshEditorPopupPlacesThroughTheGuardedFunnel"
            )
            // Excluded app/lib-dependent tests: AutoMeshWriteContractTest (GEditableMesh2),
            // TextureAtlasPipelineParityTest (log4j), ImageCacheListOptimizationTest (jdom),
            // CondySlotRetransformRollbackTest (app/lib), CameraMatrixCacheBridgeTest
            // (kotlin-stdlib),
            // WarpDeformEditAccelerationTest (JOGL).
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.atlas.TextureAtlasRealHostPatchVerificationTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.modelopen.ModelOpenRealHostPatchVerificationTest.dropCompletePatcherSignalsDropCompleteImmediatelyAndIsIdempotent"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.modelopen.ArchivePrefetchParityTest.patchesArchiveReaderPrefetchAndCloseHooksAcrossAllTwentyOneJars"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.modelopen.ArchiveReadFastZipParityTest.patchesArchiveReaderWithOpenZipEntryStreamAndIsIdempotentAcrossAllTwentyOneJars"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.modelopen.BufferedRandomAccessReadParityTest.patcherFailsClosedOnUnexpectedShapeAndPatchesAllRealHostJars"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.modelopen.DeserializeFastOptimizationTest.patchesRealHostJarsAndIsIdempotent"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.modelopen.StreamingXmlDeserializeTest.patchesAllCubismJarsAndCoexistsInBothOrdersWithGcElision"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.meshedit.MeshEditRealHostPatchVerificationTest"
            )
            excludeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.meshedit.MeshEditRealHostPatchVerificationTest.patchedHostClassesMatchUnpatchedOutputsAcrossEarliestAndLatestHosts"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveRenderArtifactTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.memory.MemoryLeakMitigationTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.warpdeform.GlueLocalEpochGatingTest.warpDeformEditTransformerMatchesAllGlueAndCoreHooksAcrossAllReviewedJars"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.export.RuntimeExportRealHostPatchVerificationTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.EdgeAndDownscaleParityTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.export.ExportCloneAndDeformerOptimizationTest.patchesAll21HostReleasesForNewTargetsWithStrictVerifyAll"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.export.MotionExportAccelerationTest.patchesAll21HostReleasesWithStrictVerifyAllAndIdempotency"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.export.ExportDiskWritePatcherTest.patchesAll21HostReleasesWithStrictVerifyAllAndIdempotency"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.export.ExportPipelineOverlapAndZeroCopyTest.pageLoopPatchReplacesBothHandoffCallSitesOnAll21Releases"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.export.ExportPipelineOverlapAndZeroCopyTest.modelExporterPatchStartsSpeculativePageWorkOnAll21Releases"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.export.ExportPipelineOverlapAndZeroCopyTest.imageResourceGetImageUsesInstanceSynchronizationOnAll21Releases"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformNativeTransformerTest.transformsRealCubismHostJarsAcrossSupportedVersionsWithZeroTurboismReferences"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinatorTest.toolDetailDropdownReconciliationSuppressesSpuriousNativeSelectionEvents"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformCoordinatorTest.warpTargetAdapterWritesEditableKeyformAndSkipsMissingModelUpdate"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.save.SaveOptimizationRealHostVerificationTest.patchesSaveTargetsVerifyBytecodeAndEnforcesIdempotencyAcrossTwentyOneJars"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.save.SaveOptimizationRealHostVerificationTest.chainsWithModelOpenAndSimulatedIntArrayLoadPatchInBothOrders"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.optimization.atlas.AtlasDirectCompositingHostVerificationTest"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.editor.deformer.NativeSkinningBridgeTest.reviewedArtifactsLinkTheNonInteractiveEntryWithoutHostInitialization"
            )
            includeTestsMatching(
                "dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridgeTest.reviewedArtifactsBuildMergeConfigWithAllOptionsAcross6ArgAnd7ArgVersions"
            )
            isFailOnNoMatchingTests = true
        }
    }

val corePublicApiProviderTest by
    tasks.registering(Test::class) {
        group = "verification"
        description =
            "Runs synthetic Cubism Core admission, lease, call-site, and structural projection tests."
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        filter {
            includeTestsMatching("dev.turboism.adapter.cubism.core.*")
            includeTestsMatching("dev.turboism.mapping.verification.VerifiedMethodCallSiteTest")
            isFailOnNoMatchingTests = true
        }
    }

val admissionPreflightTest by
    tasks.registering(Test::class) {
        group = "verification"
        description =
            "Offline admission preflight: replays the production manifest-record gate for every reviewed record x generated manifest without a host artifact."
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        filter {
            includeTestsMatching("dev.turboism.mapping.verification.*AdmissionPreflight*")
            isFailOnNoMatchingTests = true
        }
    }

// Test classes or individual methods requiring separately staged licensed Cubism evidence; they
// live in legacyCubismEvidenceTest and never run in the offline suites. The exclusions are a shared
// fixture under src/test/resources so LegacyCubismEvidenceExclusionsTest can assert them offline
// (no Cubism JAR): a stale entry fails there instead of excluding nothing and passing silently.
val legacyEvidenceTests: List<String> =
    file(
            "src/test/resources/dev/turboism/mapping/verification/legacy-cubism-evidence-exclusions.txt"
        )
        .readLines()
        .map(String::trim)
        .filter { it.isNotEmpty() && !it.startsWith("#") }

require(legacyEvidenceTests.isNotEmpty()) {
    "legacy-cubism-evidence-exclusions.txt must keep the licensed-evidence exclusions"
}

val legacyCubismEvidenceTest by
    tasks.registering(Test::class) {
        group = "host verification"
        description = "Runs tests that require separately supplied licensed Cubism binary evidence."
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        // Evidence supplied to Gradle must also reach the opt-in evidence JVM.
        listOf(
                "turboism.test.cubismEditorJar",
                "turboism.test.cubismCoreJar",
                "turboism.test.cubism5302Jar",
                "turboism.test.cubism5304Jar",
                "turboism.test.cubism5305Jar",
                "turboism.test.cubismRefDir",
            )
            .forEach { name ->
                providers.systemProperty(name).orNull?.let { systemProperty(name, it) }
            }
        systemProperty(
            "turboism.test.verificationDir",
            providers
                .systemProperty("turboism.test.verificationDir")
                .orElse(materializedVerificationDir.absolutePath)
                .get(),
        )
        filter {
            legacyEvidenceTests.forEach { includeTestsMatching(it) }
            isFailOnNoMatchingTests = true
        }
    }

// Cross-language update verification consumes the actual offline Python/OpenSSL producer.
val frameworkUpdateToolingFiles =
    files(
        rootProject.file("scripts/release/build-framework-update.py"),
        rootProject.fileTree("scripts/release/turboism_release") { include("*.py") },
        rootProject.file("scripts/test/test_release_tooling.py"),
        rootProject.file("packaging/framework-update-layout.json"),
    )

// Enables optional test-JVM parallelism for isolated runtime test suites.
// Serial lanes pin maxParallelForks = 1 on their own tasks.
val runtimeTestParallelForks =
    (findProperty("runtimeTestForks") as String?)?.toInt()?.coerceAtLeast(1) ?: 1
// Interrupts stuck runtime tests promptly with stack traces instead of idling until CI job timeout.
val runtimeTestDefaultMethodTimeout = "90s"

val bootstrapCompileJava = project(":bootstrap").tasks.named<JavaCompile>("compileJava")
val bootstrapClassesDir = bootstrapCompileJava.flatMap { it.destinationDirectory }

tasks.named<Test>("test") {
    dependsOn(bootstrapCompileJava)
    inputs.dir(bootstrapClassesDir).withPathSensitivity(PathSensitivity.RELATIVE)
    jvmArgumentProviders.add(
        org.gradle.process.CommandLineArgumentProvider {
            listOf(
                "-Dturboism.bootstrapClassesDir=${bootstrapClassesDir.get().asFile.absolutePath}"
            )
        }
    )
    inputs.files(frameworkUpdateToolingFiles)
    @Suppress("UNCHECKED_CAST")
    val buildMetadata = rootProject.extra["turboismBuildMetadata"] as Map<String, String>
    systemProperty("turboism.expectedFrameworkVersion", buildMetadata.getValue("version"))
    systemProperty("junit.jupiter.execution.timeout.default", runtimeTestDefaultMethodTimeout)
    maxParallelForks = runtimeTestParallelForks
    // Host-structure AST inspection and 128 MiB user-file tests exceed Gradle's 512 MiB default
    // heap.
    maxHeapSize = "2g"
    // Optional real-host evidence paths for gated sample tests; absent means skip.
    listOf(
            "turboism.test.cubismEditorJar",
            "turboism.test.cubismCoreJar",
            "turboism.test.cubism5302Jar",
            "turboism.test.cubism5304Jar",
            "turboism.test.cubism5305Jar",
            "turboism.test.cubismRefDir",
        )
        .forEach { name ->
            providers.systemProperty(name).orNull?.let { systemProperty(name, it) }
        }
    filter {
        legacyEvidenceTests.forEach { excludeTestsMatching(it) }
        // Need TURBOISM_CUBISM_REF_ROOT; run only in warpAltMirrorArtifactTest /
        // parameterLockArtifactTest.
        excludeTestsMatching(
            "dev.turboism.adapter.cubism.warpalt.WarpAltMirrorReviewedArtifactsTest"
        )
        excludeTestsMatching("dev.turboism.mapping.verification.ParameterLockReviewedArtifactsTest")
        excludeTestsMatching("dev.turboism.mapping.verification.HostTableReviewedArtifactsTest")
        excludeTestsMatching("dev.turboism.ui.table.SceneTableHostProfileReviewedArtifactsTest")
        excludeTestsMatching(
            "dev.turboism.exportsettings.ExportSettingsHostProfileReviewedArtifactsTest"
        )
        excludeTestsMatching(
            "dev.turboism.exportsettings.ProtectedExportChooserProfileReviewedArtifactsTest"
        )
    }
}

/*
 * Offline admission guard for devCheck: the mapping/verification, Cubism
 * adapter, and plugin-context suites that pin reviewed records, alias
 * matrices, and SDK availability boundaries. devCheck never ran plain unit
 * tests, so admission expectation drift only surfaced in
 * checkCompletedCommit; this suite keeps the daily gate honest without paying
 * for the full test task.
 */
val admissionUnitTests by
    tasks.registering(Test::class) {
        group = "verification"
        description = "Runs the offline mapping, adapter, and plugin-context admission unit tests."
        dependsOn(bootstrapCompileJava)
        inputs.dir(bootstrapClassesDir).withPathSensitivity(PathSensitivity.RELATIVE)
        jvmArgumentProviders.add(
            org.gradle.process.CommandLineArgumentProvider {
                listOf(
                    "-Dturboism.bootstrapClassesDir=${bootstrapClassesDir.get().asFile.absolutePath}"
                )
            }
        )
        @Suppress("UNCHECKED_CAST")
        val buildMetadata = rootProject.extra["turboismBuildMetadata"] as Map<String, String>
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        inputs.files(
            rootProject.file("packaging/release-plugins.txt"),
            rootProject.file("README.md"),
            rootProject.file("docs/en/README.md"),
            rootProject.file("docs/zh/README.md"),
            rootProject.file("docs/ja/README.md"),
            rootProject.file("docs/ko/README.md"),
        )
        useJUnitPlatform()
        maxParallelForks = runtimeTestParallelForks
        // Host-structure AST inspection and CanonicalRgbaImage large-image tests exceed Gradle's
        // 512 MiB default heap.
        maxHeapSize = "2g"
        systemProperty("turboism.expectedFrameworkVersion", buildMetadata.getValue("version"))
        listOf(
                "turboism.test.cubismEditorJar",
                "turboism.test.cubismCoreJar",
                "turboism.test.cubism5302Jar",
                "turboism.test.cubism5304Jar",
                "turboism.test.cubism5305Jar",
                "turboism.test.cubismRefDir",
            )
            .forEach { name ->
                providers.systemProperty(name).orNull?.let { systemProperty(name, it) }
            }
        filter {
            includeTestsMatching("dev.turboism.mapping.*")
            includeTestsMatching("dev.turboism.adapter.*")
            includeTestsMatching("dev.turboism.core.lifecycle.*")
            includeTestsMatching("dev.turboism.kernel.context.*")
            legacyEvidenceTests.forEach { excludeTestsMatching(it) }
            isFailOnNoMatchingTests = true
        }
    }

val pythonRuntimeTests by
    tasks.registering(Test::class) {
        group = "verification"
        description =
            "Runs the Python SDK runtime, script gateway, host bridge, and Python plugin management tests."
        @Suppress("UNCHECKED_CAST")
        val buildMetadata = rootProject.extra["turboismBuildMetadata"] as Map<String, String>
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        maxParallelForks = runtimeTestParallelForks
        maxHeapSize = "2g"
        systemProperty("turboism.expectedFrameworkVersion", buildMetadata.getValue("version"))
        filter {
            includeTestsMatching("dev.turboism.script.*")
            includeTestsMatching("dev.turboism.kernel.Python*")
            includeTestsMatching("dev.turboism.pluginmanagement.Python*")
            isFailOnNoMatchingTests = true
        }
    }

val updateUiRegressionTest by
    tasks.registering(Test::class) {
        group = "verification"
        description =
            "Checks update channel policy and native row interaction without a Cubism host."
        inputs.files(frameworkUpdateToolingFiles)
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform()
        filter {
            includeTestsMatching("dev.turboism.update.RuntimeUpdateServiceTest")
            includeTestsMatching("dev.turboism.update.UpdateManifestVerifierTest")
            includeTestsMatching("dev.turboism.update.FrameworkUpdateHelperTest")
            includeTestsMatching("dev.turboism.shell.FrameworkUpdatesWindowTest")
            includeTestsMatching("dev.turboism.ui.appearance.control.NativeRowActionTrackerTest")
            isFailOnNoMatchingTests = true
        }
    }

tasks.named<ProcessResources>("processTestResources") {
    from(
        project(":testing:test-support")
            .file("src/main/resources/fixtures/schema/preview-report-v1")
    ) {
        into("fixtures/schema/preview-report-v1")
    }
}

// Build a real production-runtime artifact with the framework UI physically absent.
// The headless probe must load and close an external plugin without resolving shell classes.
val headlessRuntimeJar by
    tasks.registering(Jar::class) {
        archiveFileName.set("runtime-without-shell.jar")
        destinationDirectory.set(layout.buildDirectory.dir("headless-probe"))
        from(sourceSets.main.get().output) {
            exclude("dev/turboism/shell/**", "META-INF/turboism/shell/**")
        }
    }

sourceSets {
    create("headlessProbe") {
        java.srcDir("src/headlessProbe/java")
    }
}

sourceSets.named("headlessProbe") {
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().runtimeClasspath
}

// Mapping review tooling (draft review pipeline, static-verification CLI) runs from a JavaExec
// task, never from the agent: no src/main/java type references it, so it must not ship in the
// runtime JAR. It stays in this module because it compiles against the production mapping,
// schema and verification types, and it keeps its package names so the FQN-based launchers
// (`mappingReview`, `verifyStaticHostSelectors`) still resolve.
sourceSets {
    create("tooling") {
        java.srcDir("src/tooling/java")
    }
}

sourceSets.named("tooling") {
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().runtimeClasspath
}

val checkToolingJavadoc by
    tasks.registering(Javadoc::class) {
        group = "verification"
        description =
            "Enforces -Xdoclint:all -Xwerror on hand-authored runtime/src/tooling/java sources."
        classpath = sourceSets["tooling"].compileClasspath + sourceSets["tooling"].output
        setDestinationDir(layout.buildDirectory.dir("docs/tooling-javadoc").get().asFile)
        // Scan only hand-authored tooling sources so generated directories stay excluded.
        source = fileTree("src/tooling/java") { include("**/*.java") }
    }

// The matching tests stay in src/test/java. The two source sets declare disjoint packages, so
// the tooling output is added to the test classpath rather than duplicated into a toolingTest
// source set.
sourceSets.named("test") {
    compileClasspath += sourceSets["tooling"].output
    runtimeClasspath += sourceSets["tooling"].output
}

// Single consumable projection of the tooling output so the integration fixture tests depend on
// it by name instead of reaching into another project's source sets.
val toolingJar by
    tasks.registering(Jar::class) {
        description = "Packages the build-time mapping review tooling; never a runtime dependency."
        from(sourceSets["tooling"].output)
        archiveClassifier.set("tooling-${rootProject.extra["turboismResolvedWorktreeId"]}")
    }
val toolingElements by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
    // The tooling JAR is a different artifact with a different classpath role, so it must not
    // claim the runtime module's default capability. Two variants advertising
    // `dev.turboism:runtime` are an unresolvable conflict for any capability-aware consumer,
    // which is what `testFixtures(project(":runtime"))` in :testing:integration-tests is.
    outgoing.capability("${project.group}:runtime-tooling:${project.version}")
}

artifacts {
    add("toolingElements", toolingJar)
}

val headlessProbeHome = layout.buildDirectory.dir("headless-probe/home")

val headlessClasspathStamp =
    layout.buildDirectory.file("verification-stamps/checkHeadlessRuntimeClasspath.stamp")

val checkHeadlessRuntimeClasspath by
    tasks.registering(JavaExec::class) {
        group = "verification"
        description =
            "Loads and closes a real external plugin with framework shell classes " +
                "physically absent from the production runtime artifact."
        dependsOn(headlessRuntimeJar, "compileHeadlessProbeJava")
        classpath =
            sourceSets["headlessProbe"].output +
                files(headlessRuntimeJar) +
                configurations.runtimeClasspath.get()
        mainClass.set("dev.turboism.kernel.HeadlessRuntimeProbeMain")
        jvmArgs("-Djava.awt.headless=true")
        // The probe verdict is a pure function of the classpath above; the stamp gives
        // Gradle a persistent output so a passing run is not repeated unchanged.
        outputs.file(headlessClasspathStamp)
        doFirst {
            val home = headlessProbeHome.get().asFile
            home.deleteRecursively()
            home.mkdirs()
            args(home.absolutePath)
        }
        doLast {
            headlessClasspathStamp.get().asFile.apply {
                parentFile.mkdirs()
                writeText("ok\n")
            }
        }
    }

dependencies {
    testImplementation(project(":plugins:selection-brush"))
    testImplementation(project(":testing:test-support"))
    // The reviewed Cubism Editor artifacts link against the Kotlin runtime. The offline host widget
    // harness loads the real widget classes from those artifacts, so it needs the same API surface.
    testImplementation(libs.kotlin.stdlib)
    implementation(project(":sdk"))
    // Pure typed-config codec/schema/migration kernel (#112). The runtime owns the
    // file store, I/O lane and failure presentation on top of it.
    implementation(project(":persistence-core"))
    // Pure Cubism compatibility admission policy (#113): reviewed release matrix,
    // reviewed-release predicate, @CubismEditor rules and selector admission. The
    // runtime keeps host artifacts, verified-member resolution and host probes.
    implementation(project(":compatibility-policy"))
    // Internal management contracts shared with the framework shell.
    // The runtime never depends on :plugins:* modules.
    implementation(project(":core-contract"))

    // JSON parsing implementation stays in runtime, not in SDK
    implementation(libs.jackson.databind)
    implementation(libs.jackson.core)
    implementation(libs.jackson.annotations)

    // Runtime-only bytecode metadata scanning for the local draft mapping review pipeline.
    implementation("org.ow2.asm:asm:9.7.1")

    // Resilience4j uses SLF4J 1.7. Keep private dependency diagnostics silent and
    // avoid LoggerFactory's missing-binding warning in Cubism's native log.
    runtimeOnly("org.slf4j:slf4j-nop:1.7.30")

    implementation(libs.resilience4j.bulkhead)
    implementation(libs.resilience4j.timelimiter)
    implementation(libs.resilience4j.circuitbreaker)
}

// Keep standalone focused gates useful, while the full suite owns their coverage
// whenever it is present (including devCheck + checkCompletedCommit in CI).
listOf(
        "admissionUnitTests",
        "admissionPreflightTest",
        "corePublicApiProviderTest",
        "asyncHostReadFoundationTest",
        "pythonRuntimeTests",
    )
    .forEach { name ->
        tasks.named<Test>(name) {
            description += " Skipped when :runtime:test is scheduled, which includes this coverage."
            onlyIf("the full runtime suite is not scheduled") {
                !gradle.taskGraph.hasTask(":runtime:test")
            }
        }
    }

listOf("admissionPreflightTest", "corePublicApiProviderTest").forEach { name ->
    tasks.named<Test>(name) {
        description += " Also covered by admissionUnitTests when that task is scheduled."
        onlyIf("the admission unit suite is not scheduled") {
            !gradle.taskGraph.hasTask(":runtime:admissionUnitTests")
        }
    }
}

// Live-tree mapping/profile fixtures require the complete generated DRAFT view and materialized
// static verification records.
val materializedVerificationDir = rootProject.file("build/generated/verification")

tasks.withType<Test>().configureEach {
    dependsOn(
        rootProject.tasks.named("materializeDraftContracts"),
        rootProject.tasks.named("materializeVerificationRecords"),
    )
    inputs.files(
        rootProject.tasks.named("materializeDraftContracts"),
        rootProject.tasks.named("materializeVerificationRecords"),
    )
    systemProperty(
        "turboism.test.verificationDir",
        providers
            .systemProperty("turboism.test.verificationDir")
            .orElse(materializedVerificationDir.absolutePath)
            .get(),
    )
}

val bootstrapReceiptTestClasspathFile =
    layout.buildDirectory.file("update-test/bootstrap-receipt-test-classpath.txt")
val writeBootstrapReceiptTestClasspath by tasks.registering {
    group = "verification"
    description =
        "Exports the exact runtime test classpath for Issue #50 bootstrap receipt integration tests."
    dependsOn(tasks.named("testClasses"))
    inputs.files(sourceSets["test"].runtimeClasspath)
    outputs.file(bootstrapReceiptTestClasspathFile)
    // The Python caller consumes this invocation's marker, never a guessed/stale worktree export.
    outputs.upToDateWhen { false }
    doLast {
        val cp = sourceSets["test"].runtimeClasspath.asPath
        val target = bootstrapReceiptTestClasspathFile.get().asFile
        target.parentFile.mkdirs()
        target.writeText(cp, Charsets.UTF_8)
        println("BOOTSTRAP_RECEIPT_TEST_CLASSPATH: ${target.absolutePath}")
    }
}

// The complete byte-for-byte fixture inventory is evaluated in ordinary runtime:test
// as well as by a focused offline development gate.
val persistenceGoldenFixtures = rootProject.file("testing/fixtures/snapshots")

tasks.withType<Test>().configureEach {
    inputs.dir(persistenceGoldenFixtures)
    systemProperty("turboism.goldenSnapshotRoot", persistenceGoldenFixtures.absolutePath)
}

tasks.register<Test>("persistenceGoldenSnapshotsTest") {
    group = "verification"
    description = "Replays every immutable persisted-data golden fixture without Cubism."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    filter {
        includeTestsMatching("dev.turboism.config.PersistenceGoldenSnapshotsTest")
        includeTestsMatching(
            "dev.turboism.pluginmanagement.PluginPersistenceJournalCompatibilityTest"
        )
        includeTestsMatching("dev.turboism.update.GoldenUpdateStateSnapshotsTest")
        isFailOnNoMatchingTests = true
    }
}
