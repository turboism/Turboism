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

abstract class TurboismJavadocExtension {
    abstract val doclintGroups: Property<String>
    abstract val transitionalRelaxationReason: Property<String>

    init {
        doclintGroups.convention("all")
        transitionalRelaxationReason.convention("")
    }
}

val turboismJavadoc = extensions.create<TurboismJavadocExtension>("turboismJavadoc")

fun pluginJavadocDepthBacklog(projectPath: String): Int {
    if (!projectPath.startsWith(":plugins:")) {
        return 0
    }
    val pluginKey = projectPath.removePrefix(":plugins:").replace(':', '/')
    val backlogText =
        providers
            .fileContents(
                rootProject.layout.projectDirectory.file("scripts/test/javadoc-plugin-backlog.json")
            )
            .asText
            .orNull ?: return 0
    @Suppress("UNCHECKED_CAST")
    val parsed = groovy.json.JsonSlurper().parseText(backlogText) as? Map<String, Any?> ?: return 0
    @Suppress("UNCHECKED_CAST") val plugins = parsed["plugins"] as? Map<String, Any?> ?: return 0
    @Suppress("UNCHECKED_CAST") val entry = plugins[pluginKey] as? Map<String, Any?> ?: return 0
    val constructors = (entry["constructors"] as? Number)?.toInt() ?: 0
    val members = (entry["members"] as? Number)?.toInt() ?: 0
    val tags = (entry["tags"] as? Number)?.toInt() ?: 0
    return constructors + members + tags
}

val pluginDepthBacklog = pluginJavadocDepthBacklog(project.path)

if (project.path.startsWith(":plugins:") && pluginDepthBacklog > 0) {
    turboismJavadoc.doclintGroups.convention("syntax,reference,html")
    turboismJavadoc.transitionalRelaxationReason.convention(
        "Transitional gate while ${project.path} Javadoc depth backlog ($pluginDepthBacklog) " +
            "burns down to zero in scripts/test/javadoc-plugin-backlog.json; automatically " +
            "upgrades to -Xdoclint:all -Xwerror once constructors, members, and tags reach 0."
    )
}

afterEvaluate {
    val groups = turboismJavadoc.doclintGroups.get().trim()
    val relaxationReason = turboismJavadoc.transitionalRelaxationReason.get().trim()
    val isPlugin = project.path.startsWith(":plugins:")
    if (groups != "all") {
        require(project.path == ":runtime" || (isPlugin && pluginDepthBacklog > 0)) {
            if (isPlugin) {
                "Relaxing -Xdoclint from 'all' is prohibited for ${project.path} because its " +
                    "Javadoc depth backlog in scripts/test/javadoc-plugin-backlog.json is 0; " +
                    "remove the transitional turboismJavadoc relaxation block so it inherits " +
                    "-Xdoclint:all -Xwerror."
            } else {
                "Relaxing -Xdoclint from 'all' is prohibited for ${project.path}; " +
                    "only :runtime and plugins with remaining depth backlog in " +
                    "scripts/test/javadoc-plugin-backlog.json may use a transitional doclint relaxation."
            }
        }
        require(groups == "syntax,reference,html") {
            "Transitional -Xdoclint relaxation on ${project.path} must keep " +
                "'syntax,reference,html' enabled (found '$groups')."
        }
        require(relaxationReason.isNotEmpty()) {
            "Transitional -Xdoclint relaxation on ${project.path} must declare " +
                "turboismJavadoc.transitionalRelaxationReason."
        }
    }
    tasks.withType<Javadoc>().configureEach {
        val taskGroups =
            if (name == "javadoc") {
                groups
            } else {
                "all"
            }
        options.encoding = "UTF-8"
        (options as StandardJavadocDocletOptions).apply {
            charSet("UTF-8")
            docEncoding("UTF-8")
            addBooleanOption("Xdoclint:$taskGroups", true)
            addBooleanOption("Xwerror", true)
        }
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

tasks.withType<Test>().configureEach {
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
