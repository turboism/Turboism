import dev.turboism.gradle.internal.TaskSupport
import dev.turboism.gradle.internal.VerificationStamps
import org.gradle.api.artifacts.ProjectDependency

/*
 * Architecture dependency inventory (#70, step 1).
 *
 * `checkModuleBoundaries` answers "is this direction allowed?". This inventory
 * answers "what are the directions today?": it materialises the authoritative
 * Gradle project graph (including edges that convention plugins add, which no
 * `build.gradle.kts` text scan can see) and hands it to
 * `scripts/dev/dependency_inventory.py`, which adds the `:runtime` package graph
 * and its dependency cycles.
 *
 * The committed baseline is `docs/architecture/dependency-inventory.json`. The gate
 * fails closed when the graph drifts, so a new module edge or a new package
 * cycle is a reviewed change instead of an accident.
 */

private val inventoryConfigurations =
    listOf(
        "api",
        "implementation",
        "compileOnly",
        "compileOnlyApi",
        "pluginShared",
        "runtimeOnly",
        "annotationProcessor",
        "testImplementation",
        "testCompileOnly",
        "testRuntimeOnly",
    )

val committedDependencyInventory = "docs/architecture/dependency-inventory.json"
val dependencyInventoryProjectGraph =
    layout.buildDirectory.file("architecture/dependency-inventory-project-graph.json")

val dependencyInventoryRaw by
    tasks.registering(TaskSupport.WriteTextFileTask::class) {
        group = "verification"
        description =
            "Writes the authoritative Gradle project dependency graph for the architecture inventory."
        outputFile.set(dependencyInventoryProjectGraph)
        content.set(
            provider {
                fun quote(value: String) =
                    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
                val modules =
                    rootProject.subprojects
                        .sortedBy { it.path }
                        .joinToString(",\n") { subproject ->
                            val configurations =
                                inventoryConfigurations.sorted().mapNotNull { name ->
                                    val configuration =
                                        subproject.configurations.findByName(name)
                                            ?: return@mapNotNull null
                                    val dependencies =
                                        configuration.dependencies
                                            .withType(ProjectDependency::class.java)
                                            .map { it.dependencyProject.path }
                                            .distinct()
                                            .sorted()
                                    if (dependencies.isEmpty()) {
                                        null
                                    } else {
                                        "      " +
                                            quote(name) +
                                            ": [" +
                                            dependencies.joinToString(", ") { quote(it) } +
                                            "]"
                                    }
                                }
                            "    " +
                                quote(subproject.path) +
                                ": {\n" +
                                configurations.joinToString(",\n") +
                                (if (configurations.isEmpty()) "" else "\n") +
                                "    }"
                        }
                "{\n  \"format\": \"turboism-project-graph-v1\",\n  \"modules\": {\n" +
                    modules +
                    "\n  }\n}\n"
            }
        )
    }

tasks.register<Exec>("checkDependencyInventory") {
    group = "verification"
    description =
        "Verifies the committed module graph, :runtime, and multi-package plugin cycle baselines."
    workingDir(rootDir)
    dependsOn(dependencyInventoryRaw)
    inputs.file(dependencyInventoryProjectGraph)
    inputs.file("scripts/dev/dependency_inventory.py")
    inputs.file(committedDependencyInventory)
    inputs.files(fileTree("runtime/src/main/java") { include("**/*.java") })
    inputs.files(fileTree("plugins") { include("*/src/main/java/**/*.java") })
    VerificationStamps.apply(this)
    commandLine(
        "python3",
        "scripts/dev/dependency_inventory.py",
        "--check",
        "--project-graph",
        dependencyInventoryProjectGraph.get().asFile.absolutePath,
    )
}
