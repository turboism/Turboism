import dev.turboism.gradle.internal.JavaToolchainHomes
import dev.turboism.gradle.internal.TaskSupport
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
        val outputFile = generatedCoreCatalogFile
        val observedDir = rootProject.file("compatibility/cubism/core-api/observed")
        val policyScript = rootProject.file("scripts/cubism_core_policy.py").absolutePath
        val policyFile =
            rootProject
                .file("compatibility/cubism/core-api/policy/cubism-core-member-policy.json")
                .absolutePath
        doFirst {
            val output = outputFile.get().asFile
            output.parentFile.mkdirs()
            val inventories =
                observedDir
                    .listFiles { f -> f.name.endsWith(".json") }
                    .sorted()
                    .flatMap { inventory -> listOf("--inventory", inventory.absolutePath) }
            commandLine(
                listOf(
                    "python3",
                    policyScript,
                    "render-java",
                    "--policy",
                    policyFile,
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
        dependsOn(":materializeDraftContracts", ":materializeVerificationRecords")
        group = "build"
        description =
            "Renders verification manifests and selector contracts from byte-hashed records plus family authoring files."
        inputs.files(
            rootProject.file("scripts/generate_verification_sources.py"),
            rootProject.file("compatibility/cubism/reviewed-releases.json"),
            rootProject.file("scripts/preview/reviewed_host_artifacts.py"),
            rootProject.file("scripts/turboism_dev/alias_vocabulary.py"),
            rootProject.file("scripts/turboism_dev/arm_manifest_renderer.py"),
            rootProject.file("scripts/turboism_dev/autobackup_manifest_renderer.py"),
            rootProject.file("scripts/turboism_dev/bounding_box_manifest_renderer.py"),
            rootProject.file("scripts/turboism_dev/editor_model_manifest_renderer.py"),
            rootProject.file("scripts/turboism_dev/json_io.py"),
            rootProject.file("scripts/turboism_dev/manifest_render_support.py"),
            rootProject.file("scripts/turboism_dev/manifest_renderer.py"),
            rootProject.file("scripts/turboism_dev/protected_export_manifest_renderer.py"),
            rootProject.file("scripts/turboism_dev/record_manifest_renderer.py"),
            rootProject.file("scripts/turboism_dev/selector_contract_renderer.py"),
            rootProject.file("scripts/turboism_dev/slice_catalog_renderer.py"),
            rootProject.file("scripts/turboism_dev/special_manifest_renderer.py"),
            rootProject.file("scripts/turboism_dev/tiered_manifest_renderer.py"),
            rootProject.file("scripts/turboism_dev/version_sets.py"),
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
        val generatorScript =
            rootProject.file("scripts/generate_verification_sources.py").absolutePath
        val repoRootPath = rootProject.rootDir.absolutePath
        val outDir = generatedVerificationRoot
        doFirst {
            commandLine(
                "python3",
                generatorScript,
                repoRootPath,
                "render",
                "--out",
                outDir.get().asFile,
            )
        }
    }

val generateCorePublicApiSelectorContract by
    tasks.registering(Exec::class) {
        dependsOn(":materializeVerificationRecords")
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
        val outputFile = generatedCoreSelectorContractFile
        val catalogRoot = generatedCoreCatalogRoot
        val selectorScript = rootProject.file("scripts/cubism_core_selector_policy.py").absolutePath
        val selectorPolicyFile =
            rootProject
                .file("compatibility/cubism/core-api/policy/cubism-core-selector-policy.json")
                .absolutePath
        val recordDir = rootProject.file("build/generated/verification").absolutePath
        doFirst {
            val output = outputFile.get().asFile
            output.parentFile.mkdirs()
            // The task declares one output file, so Gradle will not remove a copy this generator
            // emitted under a previous package. An exact-host run found exactly that: a stale
            // CorePublicApiSelectorContract from the pre-`selector` package was still compiled into
            // the agent jar alongside the current one, and the classloader reached the stale
            // constants first. Sweep any same-named generated source outside the current package.
            val root = catalogRoot.get().asFile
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
                    selectorScript,
                    "render-java",
                    "--policy",
                    selectorPolicyFile,
                    "--record-dir",
                    recordDir,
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
            project.file("src/main/resources/dev/turboism/permissions/sdk-permission-policy.json"),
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
            rootProject.file("compatibility/cubism/reviewed-releases.json"),
            rootProject.file("scripts/python_sdk_template/publish-contract.json"),
            rootProject.file("scripts/python_sdk_template/python-ast-rules.json"),
            rootProject.file("packaging/retired-plugins.txt"),
            sdkClasses,
        )
        inputs.property("sdkVersion", sdkVersion)
        inputs.property("javadocJavaHome", pythonSdkJavadocJavaHome)
        outputs.dir(generatedPythonSdkJavaPackage)
        outputs.file(generatedPythonSdkJavadocCatalogFile)
        outputs.dir(generatedPythonSdkResourceRoot)
        outputs.dir(generatedPythonSdkPypiDistDir)
        outputs.cacheIf { true }
        val javaFile = generatedPythonSdkJavaFile
        val packageDir = generatedPythonSdkPackageDir
        val pypiDistDir = generatedPythonSdkPypiDistDir
        val javadocCatalogFile = generatedPythonSdkJavadocCatalogFile
        val javadocJavaHome = pythonSdkJavadocJavaHome
        val generatorScript = rootProject.file("scripts/generate_python_sdk.py").absolutePath
        val permissionPolicy =
            project
                .file("src/main/resources/dev/turboism/permissions/sdk-permission-policy.json")
                .absolutePath
        val readOnlyManifest =
            rootProject.file("scripts/python-sdk-read-only-manifest.json").absolutePath
        doFirst {
            javaFile.get().asFile.parentFile.mkdirs()
            packageDir.get().asFile.mkdirs()
            pypiDistDir.get().asFile.mkdirs()
            javadocCatalogFile.get().asFile.parentFile.mkdirs()
            environment("TURBOISM_SDK_JAVADOC_JAVA_HOME", javadocJavaHome.get())
            commandLine(
                "python3",
                generatorScript,
                "--sdk-input",
                sdkClasses.get().singleFile.absolutePath,
                "--sdk-source-dir",
                sdkSourceDir.absolutePath,
                "--permission-policy",
                permissionPolicy,
                "--read-only-manifest",
                readOnlyManifest,
                "--javadoc-catalog-output",
                javadocCatalogFile.get().asFile.absolutePath,
                "--java-output",
                javaFile.get().asFile.absolutePath,
                "--python-output-dir",
                packageDir.get().asFile.absolutePath,
                "--pypi-dist-dir",
                pypiDistDir.get().asFile.absolutePath,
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
                rootProject.file("runtime/src/main/resources/dev/turboism/mapping/base-tables")
            ) {
                include("*.json")
            },
            fileTree(
                rootProject.file("runtime/src/main/resources/dev/turboism/mapping/host-symbols")
            ) {
                include("*.json")
            },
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
        val outDir = generatedHostTableBindingsRoot
        val generatorScript =
            rootProject.file("scripts/generate_host_table_bindings.py").absolutePath
        val repoRootPath = rootProject.rootDir.absolutePath
        doFirst {
            outDir.get().asFile.mkdirs()
            commandLine(
                "python3",
                generatorScript,
                repoRootPath,
                "render",
                "--out",
                outDir.get().asFile.absolutePath,
            )
        }
    }

val generatedCallSiteBundlesRoot =
    layout.buildDirectory.dir("generated/sources/call-site-bundles/java/main")

val generateCallSiteBundles by
    tasks.registering(Exec::class) {
        dependsOn(":materializeVerificationRecords")
        group = "build"
        description =
            "Validates declarative call-site bundle JSON manifests against reviewed verification records and generates strongly-typed VerifiedCallSiteBundle tables."
        inputs.files(
            rootProject.file("scripts/generate_call_site_bundles.py"),
            rootProject.file("scripts/call_site_bundle_render.py"),
            rootProject.file("scripts/turboism_dev/json_io.py"),
            rootProject.file("scripts/preview/reviewed_host_artifacts.py"),
            rootProject.file("compatibility/cubism/reviewed-releases.json"),
            rootProject.file(
                "runtime/src/main/resources/dev/turboism/mapping/host-class-catalog.json"
            ),
            rootProject.file("runtime/src/main/resources/dev/turboism/mapping/host-symbols.json"),
            fileTree(
                rootProject.file(
                    "runtime/src/main/resources/dev/turboism/mapping/call-site-bundles"
                )
            ) {
                include("*.json")
            },
            fileTree(rootProject.file("build/generated/verification")) {
                include("cubism-*.json")
            },
        )
        outputs.dir(generatedCallSiteBundlesRoot)
        outputs.cacheIf { true }
        val outDir = generatedCallSiteBundlesRoot
        val generatorScript = rootProject.file("scripts/generate_call_site_bundles.py").absolutePath
        val repoRootPath = rootProject.rootDir.absolutePath
        doFirst {
            outDir.get().asFile.mkdirs()
            commandLine(
                "python3",
                generatorScript,
                repoRootPath,
                "render",
                "--out",
                outDir.get().asFile.absolutePath,
            )
        }
    }

val generatedPermissionWrappersRoot =
    layout.buildDirectory.dir("generated/sources/permission-wrappers/java/main")

val generatePermissionWrappers by
    tasks.registering(Exec::class) {
        group = "build"
        description =
            "Generates zero-reflection Cubism entity PermissionChecked* wrappers from sdk-permission-policy.json and compiled :sdk bytecode."
        val sdkClasses =
            project(":sdk").extensions.getByType<SourceSetContainer>().named("main").map {
                it.output.classesDirs
            }
        val policyFile =
            project.file("src/main/resources/dev/turboism/permissions/sdk-permission-policy.json")
        dependsOn(":sdk:classes")
        inputs.files(
            rootProject.file("scripts/generate_permission_wrappers.py"),
            fileTree(rootProject.file("scripts/sdk-api")) { include("*.py") },
            policyFile,
            sdkClasses,
        )
        outputs.dir(generatedPermissionWrappersRoot)
        outputs.cacheIf { true }
        val outDir = generatedPermissionWrappersRoot
        val generatorScript =
            rootProject.file("scripts/generate_permission_wrappers.py").absolutePath
        val policyFilePath = policyFile.absolutePath
        doFirst {
            outDir.get().asFile.mkdirs()
            commandLine(
                "python3",
                generatorScript,
                "--sdk-classes",
                sdkClasses.get().singleFile.absolutePath,
                "--policy",
                policyFilePath,
                "--out-dir",
                outDir.get().asFile.absolutePath,
            )
        }
    }

sourceSets.named("main") {
    java.srcDir(generatedCoreCatalogRoot)
    java.srcDir(generatedVerificationRoot)
    java.srcDir(generatedPythonSdkJavaRoot)
    java.srcDir(generatedHostTableBindingsRoot)
    java.srcDir(generatedCallSiteBundlesRoot)
    java.srcDir(generatedPermissionWrappersRoot)
    resources.srcDir(generatedPythonSdkResourceRoot)
}

tasks.named<Javadoc>("javadoc") {
    // Scan only hand-authored runtime sources so generated catalogs, bindings, and verification
    // manifests do not inject synthetic doclint noise.
    source = fileTree("src/main/java") { include("**/*.java") }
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

val generateFrameworkVersionResource by
    tasks.registering(TaskSupport.WriteTextFileTask::class) {
        group = "build"
        description = "Generates the framework version resource packaged into the runtime."
        @Suppress("UNCHECKED_CAST")
        val metadata = rootProject.extra["turboismBuildMetadata"] as Map<String, String>
        // Stable order and no generated timestamp: rebuilding identical inputs is reproducible.
        content.set(
            metadata.entries.joinToString("\n", postfix = "\n") { (key, value) -> "$key=$value" }
        )
        outputFile.set(frameworkVersionResource)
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
        generateCallSiteBundles,
        generatePermissionWrappers,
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
        dependsOn(":materializeVerificationRecords")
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
            rootProject.file("scripts/verification-sources/host-class-classification.json"),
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
            rootProject.fileTree(
                "runtime/src/main/resources/dev/turboism/mapping/call-site-bundles"
            ) {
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
            includeTestsMatching(
                "dev.turboism.mapping.verification.GeneratedCallSiteBundleReviewedArtifactsTest"
            )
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
        useJUnitPlatform { includeTags("reviewed-21jar") }
        maxParallelForks = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        maxHeapSize = "2g"
        dependsOn(":materializeVerificationRecords")
        inputs.property("cubismRefRoot", refRoot)
        inputs.files(
            rootProject.fileTree("build/generated/verification") { include("*.json") },
            rootProject.file(
                "runtime/src/main/resources/dev/turboism/mapping/host-class-catalog.json"
            ),
            rootProject.file("runtime/src/main/resources/dev/turboism/mapping/host-symbols.json"),
            rootProject.file("scripts/verification-sources/host-class-classification.json"),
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
        filter { isFailOnNoMatchingTests = true }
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

val bootstrapClassesDir = project(":bootstrap").layout.buildDirectory.dir("classes/java/main")

tasks.named<Test>("test") {
    useJUnitPlatform { excludeTags("swing-ui") }
    dependsOn(":bootstrap:compileJava")
    inputs.dir(bootstrapClassesDir).withPathSensitivity(PathSensitivity.RELATIVE)
    jvmArgumentProviders.add(
        TaskSupport.DirectorySystemPropertyArgProvider(
            "turboism.bootstrapClassesDir",
            bootstrapClassesDir,
        )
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
        excludeTestsMatching(
            "dev.turboism.mapping.verification.GeneratedCallSiteBundleReviewedArtifactsTest"
        )
        excludeTestsMatching("dev.turboism.ui.table.SceneTableHostProfileReviewedArtifactsTest")
        excludeTestsMatching(
            "dev.turboism.exportsettings.ExportSettingsHostProfileReviewedArtifactsTest"
        )
        excludeTestsMatching(
            "dev.turboism.exportsettings.ProtectedExportChooserProfileReviewedArtifactsTest"
        )
    }
}

val swingUiTest by
    tasks.registering(Test::class) {
        group = "verification"
        description = "Runs serial X11/Swing top-level window UI tests tagged with swing-ui."
        dependsOn(":bootstrap:compileJava")
        inputs.dir(bootstrapClassesDir).withPathSensitivity(PathSensitivity.RELATIVE)
        jvmArgumentProviders.add(
            TaskSupport.DirectorySystemPropertyArgProvider(
                "turboism.bootstrapClassesDir",
                bootstrapClassesDir,
            )
        )
        inputs.files(frameworkUpdateToolingFiles)
        @Suppress("UNCHECKED_CAST")
        val buildMetadata = rootProject.extra["turboismBuildMetadata"] as Map<String, String>
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        useJUnitPlatform { includeTags("swing-ui") }
        testLogging {
            events("failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
        systemProperty("turboism.expectedFrameworkVersion", buildMetadata.getValue("version"))
        systemProperty("junit.jupiter.execution.timeout.default", runtimeTestDefaultMethodTimeout)
        maxParallelForks = 1
        maxHeapSize = "2g"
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
            excludeTestsMatching(
                "dev.turboism.adapter.cubism.warpalt.WarpAltMirrorReviewedArtifactsTest"
            )
            excludeTestsMatching(
                "dev.turboism.mapping.verification.ParameterLockReviewedArtifactsTest"
            )
            excludeTestsMatching("dev.turboism.mapping.verification.HostTableReviewedArtifactsTest")
            excludeTestsMatching(
                "dev.turboism.mapping.verification.GeneratedCallSiteBundleReviewedArtifactsTest"
            )
            excludeTestsMatching("dev.turboism.ui.table.SceneTableHostProfileReviewedArtifactsTest")
            excludeTestsMatching(
                "dev.turboism.exportsettings.ExportSettingsHostProfileReviewedArtifactsTest"
            )
            excludeTestsMatching(
                "dev.turboism.exportsettings.ProtectedExportChooserProfileReviewedArtifactsTest"
            )
        }
    }

tasks.named("check") { dependsOn(swingUiTest) }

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
        dependsOn(":bootstrap:compileJava")
        inputs.dir(bootstrapClassesDir).withPathSensitivity(PathSensitivity.RELATIVE)
        jvmArgumentProviders.add(
            TaskSupport.DirectorySystemPropertyArgProvider(
                "turboism.bootstrapClassesDir",
                bootstrapClassesDir,
            )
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
        useJUnitPlatform { excludeTags("swing-ui") }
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
        val probeHome = headlessProbeHome
        val stampFile = headlessClasspathStamp
        outputs.file(stampFile)
        doFirst {
            val home = probeHome.get().asFile
            home.deleteRecursively()
            home.mkdirs()
            args(home.absolutePath)
        }
        doLast {
            stampFile.get().asFile.apply {
                parentFile.mkdirs()
                writeText("ok\n")
            }
        }
    }

dependencies {
    testFixturesApi(platform(libs.junit.bom))
    testFixturesApi(libs.junit.jupiter)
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
    // Pure-JDK durable file I/O, path confinement, hashing, and strict archive primitives.
    implementation(project(":core-io"))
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
val runFocusedWhenFullTestAbsent = objects.property<Boolean>().convention(true)
val runSubsetWhenAdmissionAbsent = objects.property<Boolean>().convention(true)

gradle.taskGraph.whenReady {
    runFocusedWhenFullTestAbsent.set(!hasTask(":runtime:test"))
    runSubsetWhenAdmissionAbsent.set(!hasTask(":runtime:admissionUnitTests"))
}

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
            val enabled = runFocusedWhenFullTestAbsent
            onlyIf("the full runtime suite is not scheduled") { enabled.get() }
        }
    }

listOf("admissionPreflightTest", "corePublicApiProviderTest").forEach { name ->
    tasks.named<Test>(name) {
        description += " Also covered by admissionUnitTests when that task is scheduled."
        val enabled = runSubsetWhenAdmissionAbsent
        onlyIf("the admission unit suite is not scheduled") { enabled.get() }
    }
}

// Live-tree mapping/profile fixtures require the complete generated DRAFT view and materialized
// static verification records.
val materializedVerificationDir = rootProject.file("build/generated/verification")

tasks.withType<Test>().configureEach {
    dependsOn(":materializeDraftContracts", ":materializeVerificationRecords")
    inputs.dir(rootProject.layout.projectDirectory.dir("build/generated/draft"))
    inputs.dir(rootProject.layout.projectDirectory.dir("build/generated/verification"))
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
    val testRuntimeClasspath = sourceSets["test"].runtimeClasspath
    val outputClasspathFile = bootstrapReceiptTestClasspathFile
    inputs.files(testRuntimeClasspath)
    outputs.file(outputClasspathFile)
    // The Python caller consumes this invocation's marker, never a guessed/stale worktree export.
    outputs.upToDateWhen { false }
    doLast {
        val cp = testRuntimeClasspath.asPath
        val target = outputClasspathFile.get().asFile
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
