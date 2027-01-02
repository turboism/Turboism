plugins {
    id("java")
    id("java-library")
    id("jacoco")
    id("com.diffplug.spotless")
}

val resolvedWorktreeId = rootProject.extra["turboismResolvedWorktreeId"] as String

layout.buildDirectory.set(
    file("${rootProject.layout.buildDirectory.get()}/worktree/$resolvedWorktreeId/${project.name}")
)

tasks.named<Jar>("jar") {
    archiveClassifier.set(resolvedWorktreeId)
}

extensions.configure<JavaPluginExtension> {
    toolchain.languageVersion.set(JavaLanguageVersion.of(17))
}

val libs = rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs")

val ktfmtVersion = libs.findVersion("ktfmt").get().requiredVersion
val jacksonVersion = libs.findVersion("jackson").get().requiredVersion
// Prevents javac OutOfMemoryError when Error Prone analyzes large modules like :runtime.
val forkedJavacMaxHeap = "2g"

extensions.configure<com.diffplug.gradle.spotless.SpotlessExtension> {
    java {
        target("src/**/*.java")
        palantirJavaFormat(libs.findVersion("palantirJavaFormat").get().requiredVersion)
        removeUnusedImports()
    }
    kotlin {
        target("src/**/*.kt")
        ktfmt(ktfmtVersion).kotlinlangStyle()
    }
    kotlinGradle {
        target("*.gradle.kts")
        ktfmt(ktfmtVersion).kotlinlangStyle()
    }
    json {
        target("src/**/*.json")
        targetExclude(
            "src/**/fixtures/schema/**/invalid/*.json",
            "src/**/fixtures/update/test-key-reproducible/*.json",
            "src/**/target-classes/test-duplicate-version.json",
            "src/**/META-INF/turboism/cubism-versions.json",
        )
        jackson().version(jacksonVersion)
    }
}

val errorprone =
    configurations.create("errorprone") {
        isCanBeConsumed = false
        isCanBeResolved = true
        description = "Error Prone javac plugin artifacts"
    }

dependencies {
    add("errorprone", libs.findLibrary("errorprone-core").get())
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(17)
    // `compileToolingJava` compiles the runtime's build-time review tooling: it is production
    // code for the CLI lanes, so it gets the same static analysis as main.
    if (name == "compileJava" || name == "compileToolingJava") {
        options.isFork = true
        options.forkOptions.memoryMaximumSize = forkedJavacMaxHeap
        options.forkOptions.jvmArgs =
            options.forkOptions.jvmArgs.orEmpty() +
                listOf(
                    "--add-exports",
                    "jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
                    "--add-exports",
                    "jdk.compiler/com.sun.tools.javac.file=ALL-UNNAMED",
                    "--add-exports",
                    "jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED",
                    "--add-exports",
                    "jdk.compiler/com.sun.tools.javac.model=ALL-UNNAMED",
                    "--add-exports",
                    "jdk.compiler/com.sun.tools.javac.parser=ALL-UNNAMED",
                    "--add-exports",
                    "jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
                    "--add-exports",
                    "jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED",
                    "--add-exports",
                    "jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED",
                    "--add-opens",
                    "jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
                    "--add-opens",
                    "jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
                )
        options.annotationProcessorPath = (options.annotationProcessorPath ?: files()) + errorprone
        options.compilerArgs =
            options.compilerArgs.orEmpty() +
                listOf(
                    "-Xlint:unchecked,rawtypes,cast,deprecation",
                    "-Werror",
                    "-XDcompilePolicy=simple",
                    "--should-stop=ifError=FLOW",
                    "-Xplugin:ErrorProne " +
                        "-XepDisableAllChecks " +
                        "-Xep:EqualsHashCode:ERROR " +
                        "-Xep:ArrayEquals:ERROR " +
                        "-Xep:BoxedPrimitiveEquality:ERROR " +
                        "-Xep:ReferenceEquality:ERROR " +
                        "-Xep:CollectionIncompatibleType:ERROR " +
                        "-Xep:NarrowingCompoundAssignment:ERROR " +
                        "-Xep:IdentityBinaryExpression:ERROR " +
                        "-Xep:MissingOverride:ERROR " +
                        "-Xep:FallThrough:ERROR " +
                        "-Xep:ReturnValueIgnored:ERROR " +
                        "-Xep:SelfComparison:ERROR " +
                        "-Xep:SelfEquals:ERROR " +
                        "-Xep:InfiniteRecursion:ERROR",
                )
    }
}

tasks.withType<Javadoc>().configureEach {
    options.encoding = "UTF-8"
    (options as StandardJavadocDocletOptions).apply {
        charSet("UTF-8")
        docEncoding("UTF-8")
        addBooleanOption("Xdoclint:all", true)
        addBooleanOption("Xwerror", true)
    }
}

tasks.named<Test>("test") {
    useJUnitPlatform()
    testLogging {
        // CI logs must carry the full assertion message; SHORT hides multi-line details.
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Every Test task proves it executed tests and that each skip is registered with a
// reason (gradle/test-skip-allowlist.txt). A suite that selects nothing, or an
// environment that silently disables a suite, used to report success.
val testSkipAllowlist = rootProject.file("gradle/test-skip-allowlist.txt")
val testZeroExecutedAllowlist = rootProject.file("gradle/test-zero-executed-allowlist.txt")
val requireCubismJars =
    providers
        .gradleProperty("turboismRequireCubismJars")
        .map { it.equals("true", ignoreCase = true) }
        .orElse(false)
val strictCubismJarTasks = setOf("reviewedCubismArtifactTest", "hostTableArtifactTest")

// Serialize only Test tasks that interact with the shared X11/Xvfb display across parallel
// subprojects while keeping all headless modules and non-display Test tasks free to run
// concurrently.
val x11DisplayLock =
    gradle.sharedServices.registerIfAbsent(
        "turboismX11DisplayLock",
        dev.turboism.gradle.internal.X11DisplayLockService::class.java,
    ) {
        maxParallelUsages.set(1)
    }
val displayUsingTestTasks =
    setOf(
        ":bootstrap:test",
        ":sdk:test",
        ":runtime:swingUiTest",
        ":runtime:admissionUnitTests",
        ":runtime:updateUiRegressionTest",
        ":testing:test-support:test",
        ":testing:integration-tests:test",
        ":plugins:acp:test",
        ":plugins:animation-curve-tools:test",
        ":plugins:clipmask-viewer:test",
        ":plugins:geometric-mesh-layout:test",
        ":plugins:main-view-ime-lock:test",
        ":plugins:model-import-3d:test",
        ":plugins:parameter-sync:test",
        ":plugins:physics-gif-recorder:test",
        ":plugins:protected-export:test",
        ":plugins:psd-clip-mask-import:test",
        ":plugins:scene-palette-enhancer:test",
        ":plugins:shared:swing-utils:test",
        ":plugins:skinning-weight-tools:test",
        ":plugins:ui-theme:test",
        ":plugins:webdav-backup:test",
    )

tasks.withType<Test>().configureEach {
    if (path in displayUsingTestTasks) {
        usesService(x11DisplayLock)
    }
    val disallowSkips = requireCubismJars.get() && name in strictCubismJarTasks
    dev.turboism.gradle.internal.TestExecutionGuard.apply(
        this,
        testSkipAllowlist,
        testZeroExecutedAllowlist,
        disallowSkips,
    )
}

dependencies {
    add("testImplementation", platform(libs.findLibrary("junit-bom").get()))
    add("testImplementation", libs.findLibrary("junit-jupiter").get())
    add("testRuntimeOnly", libs.findLibrary("junit-platform-launcher").get())
}

// Variant-aware outgoing consumable configuration exposing compiled main classes for
// root-level supply-chain gates (gradle/asm-admission.gradle.kts) without requiring eager
// cross-project SourceSetContainer reads or evaluationDependsOn.
val productionClassesElements =
    configurations.create("productionClassesElements") {
        isCanBeConsumed = true
        isCanBeResolved = false
        description = "Compiled main production classes directory for ASM supply-chain admission."
        attributes {
            attribute(
                org.gradle.api.attributes.Usage.USAGE_ATTRIBUTE,
                objects.named(
                    org.gradle.api.attributes.Usage::class.java,
                    "turboism-production-classes",
                ),
            )
        }
        outgoing.capability(
            "dev.turboism:${project.path.removePrefix(":").replace(':', '-')}-production-classes:${project.version}"
        )
    }

afterEvaluate {
    val mainSourceSet = extensions.getByType<SourceSetContainer>().named("main").get()
    if (mainSourceSet.allJava.files.any { it.isFile }) {
        val compileJavaTask = tasks.named<JavaCompile>("compileJava")
        artifacts.add(
            productionClassesElements.name,
            compileJavaTask.flatMap { it.destinationDirectory },
        ) {
            builtBy(tasks.named(mainSourceSet.classesTaskName))
        }
    }
}
