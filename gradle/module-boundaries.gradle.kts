import dev.turboism.gradle.internal.VerificationStamps
import dev.turboism.gradle.internal.boundary.JavaSourceScan
import dev.turboism.gradle.internal.boundary.PermissionVocabulary
import dev.turboism.gradle.internal.boundary.PluginClassReferences
import dev.turboism.gradle.internal.boundary.PluginPermissionAudit
import org.gradle.api.Project
import org.gradle.api.artifacts.Dependency
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.logging.Logger
import org.gradle.api.tasks.SourceSetContainer

private class BoundaryState(private val logger: Logger) {
    var failed = false
    val seenRuntimeFiles = mutableSetOf<String>()
    val hitSubPackageWaivers = mutableMapOf<String, MutableSet<String>>()
    val seenPluginFiles = mutableMapOf<String, MutableSet<String>>()
    val hitPluginSubPackageWaivers = mutableMapOf<String, MutableMap<String, MutableSet<String>>>()
    private val scannedFilesByFamily = mutableMapOf<String, MutableSet<String>>()

    fun reject(message: String) {
        logger.error(message)
        failed = true
    }

    fun recordSubPackageWaiverHit(relative: String, forbiddenPrefix: String) {
        hitSubPackageWaivers.getOrPut(relative) { mutableSetOf() }.add(forbiddenPrefix)
    }

    fun recordPluginFile(pluginPath: String, relative: String) {
        seenPluginFiles.getOrPut(pluginPath) { mutableSetOf() }.add(relative)
    }

    fun recordPluginSubPackageWaiverHit(
        pluginPath: String,
        relative: String,
        forbiddenPrefix: String,
    ) {
        hitPluginSubPackageWaivers
            .getOrPut(pluginPath) { mutableMapOf() }
            .getOrPut(relative) { mutableSetOf() }
            .add(forbiddenPrefix)
    }

    fun claimFile(ruleFamily: String, file: java.io.File): Boolean =
        scannedFilesByFamily.getOrPut(ruleFamily) { mutableSetOf() }.add(file.canonicalPath)
}

private val productionDependencyConfigurations =
    setOf(
        "api",
        "compileOnly",
        "compileOnlyApi",
        "implementation",
        "pluginShared",
        "runtimeOnly",
        "annotationProcessor",
    )

private fun isSharedPluginLibrary(path: String): Boolean = path.startsWith(":plugins:shared:")

private fun isDeployablePlugin(path: String): Boolean =
    path.startsWith(":plugins:") && path != ":plugins:shared" && !isSharedPluginLibrary(path)

tasks.register("checkModuleBoundaries") {
    group = "verification"
    description =
        "Verifies SDK/runtime/plugin dependency direction and host-internal import boundaries."
    // The rules and waivers live in this script; module additions land in settings.gradle.kts.
    inputs.file("gradle/module-boundaries.gradle.kts")
    inputs.file("settings.gradle.kts")
    // The kernel is proved from its compiled classes as well as its sources, so the
    // bytecode half of its contract only passes after it actually compiles.
    dependsOn(":persistence-core:classes", ":compatibility-policy:classes")
    inputs.files(
        fileTree(project(":persistence-core").layout.buildDirectory.dir("classes/java/main")) {
            include("**/*.class")
        },
        fileTree(project(":compatibility-policy").layout.buildDirectory.dir("classes/java/main")) {
            include("**/*.class")
        },
        fileTree(rootDir) {
            include(
                "**/src/main/java/**/*.java",
                "**/src/main/resources/**/*.java",
                "**/src/tooling/java/**/*.java",
                "plugins/shared/**/src/main/java/**/*.java",
            )
            exclude(".worktrees/**", ".claude/**", "**/build/**", ".git/**")
        },
        fileTree(rootDir) {
            include("**/build.gradle.kts")
            exclude(".worktrees/**", ".claude/**", "**/build/**", ".git/**")
        },
    )
    doLast {
        checkModuleBoundaries(rootProject)
    }
    VerificationStamps.apply(this)
}

/**
 * Layering inside the single :runtime module. The framework core, adapters, mapping, leaf service
 * implementations and shared infrastructure must not import upward into composition layers or
 * sideways into surfaces they are documented to sit below. Composition seams — {@code bootstrap},
 * {@code shell}, {@code ui}, {@code kernel}, {@code distribution} and {@code pluginmanagement} —
 * may reach anywhere; the plugin service wiring lives in {@code kernel.context} so no core package
 * needs an exemption. The bottom-most {@code runtime} and {@code internal} packages may reach
 * nothing above them, which is what keeps infrastructure such as {@code runtime.log} from depending
 * on the framework core.
 *
 * Violations are fail-closed: a known debt is an explicit per-file waiver in
 * [runtimePackageWaivers], every other hit fails the gate so the baseline cannot regress.
 */
private class RuntimePackageRule(
    val sourceTopPackages: Set<String>,
    val forbiddenTopPackages: Set<String>,
    val message: String,
)

private val runtimeCompositionLayers =
    setOf("shell", "kernel", "distribution", "pluginmanagement", "ingress")
private val runtimeFeatureImpls =
    setOf(
        "recentfile",
        "recentpreview",
        "screenshot",
        "script",
        "storage",
        "task",
        "config",
        "userfile",
        "hostread",
        "performance",
        "exportsettings",
        "filechooser",
        "mcp",
        "update",
        "worktime",
        "keybinding",
        "automesh",
        "psd",
    )
// Bottom-most packages: the JDK, the SDK and their leaf siblings only — every layer above
// them is forbidden. `dev.turboism.runtime` contains only leaf utility sub-packages (`env`,
// `exec`, `json`, `log`) while `dev.turboism.ingress` acts as a dedicated top-level composition
// seam.
private val runtimeLeafPackages = setOf("internal", "runtime")
private val runtimeClassifiedRuntimeSubPackages = setOf("env", "exec", "json", "log")
private val runtimeLeafSubPackages = setOf("env", "exec", "json", "log")
private val runtimeInfra =
    setOf(
        "permissions",
        "diagnostics",
        "failure",
        "cleanup",
        "home",
        "graal",
        "i18n",
    ) + runtimeLeafPackages

private val runtimePackageRules =
    listOf(
        RuntimePackageRule(
            setOf("core"),
            setOf("adapter", "hook", "ui") + runtimeCompositionLayers + runtimeFeatureImpls,
            "framework core must not reach into adapter/host/feature/composition layers",
        ),
        RuntimePackageRule(
            setOf("config"),
            setOf("adapter", "ui", "automesh") + runtimeCompositionLayers,
            "configuration storage must stay below adapter, automesh, UI, and composition layers",
        ),
        RuntimePackageRule(
            setOf("automesh"),
            setOf("adapter") + runtimeCompositionLayers,
            "automesh must stay below adapter and composition layers",
        ),
        RuntimePackageRule(
            setOf("ui"),
            setOf("adapter") + runtimeCompositionLayers,
            "UI surfaces must stay below adapter and composition layers",
        ),
        RuntimePackageRule(
            setOf("adapter"),
            runtimeCompositionLayers + setOf("bootstrap", "exportsettings"),
            "editor adapters must not reach into composition/bootstrap/exportsettings seams",
        ),
        RuntimePackageRule(
            setOf("mapping"),
            setOf("adapter", "ui", "hook") + runtimeCompositionLayers,
            "host-artifact verification must stay below runtime surfaces",
        ),
        RuntimePackageRule(
            runtimeFeatureImpls,
            runtimeCompositionLayers,
            "service implementations must not reach into composition layers",
        ),
        RuntimePackageRule(
            runtimeInfra,
            setOf("adapter", "ui", "hook", "mapping") + runtimeCompositionLayers,
            "shared infrastructure must not reach into runtime surfaces",
        ),
        RuntimePackageRule(
            runtimeLeafPackages,
            setOf("adapter", "ui", "hook", "mapping", "core") +
                runtimeCompositionLayers +
                runtimeFeatureImpls +
                (runtimeInfra - runtimeLeafPackages),
            "leaf runtime/internal packages must not reach into core, feature, or surface layers",
        ),
        RuntimePackageRule(
            setOf("pluginmanagement"),
            setOf("shell", "exportsettings"),
            "pluginmanagement must not reach into shell or exportsettings",
        ),
        RuntimePackageRule(
            setOf("shell"),
            setOf("exportsettings"),
            "shell must not reach into exportsettings",
        ),
    )

/**
 * Every top-level package {@code :runtime} is allowed to declare. The rules above only bind the
 * packages they name, so a new top-level package would silently escape the layering contract;
 * [checkRuntimeTopPackageClassification] makes that fail closed until the package is placed in a
 * layer here.
 */
private val runtimeClassifiedTopPackages =
    runtimeCompositionLayers +
        setOf("core", "adapter", "mapping", "ui") +
        runtimeFeatureImpls +
        runtimeInfra

/**
 * Accepted layering debt, one entry per file. Each waiver names the file relative to {@code
 * runtime/src/main/java/dev/turboism/} plus the direction it is allowed to keep.
 */
private val runtimePackageWaivers: Map<String, Set<String>> =
    mapOf(
        // Empty on purpose: the last entry (CapabilitySelectorDependencies reaching into
        // adapter.cubism.*) was removed once the mesh-tool session and modeling selection
        // contracts moved into mapping.verification.selector. Keep it empty - a new waiver
        // needs a documented reason and its own removal plan.
    )

/**
 * Sub-package direction rules inside `:runtime`, keyed by the source sub-package prefix. The
 * top-level rules above cannot see intra-package cycles: for example, {@code core} imports {@code
 * core} freely and {@code adapter} imports {@code adapter} freely. Each entry names the source
 * prefix that may not import the listed forbidden prefixes, with optional [excludedSourcePrefixes]
 * (narrower sub-packages exempt from the rule) and [allowedTargetPrefixes] (narrower targets
 * permitted underneath a broader forbidden prefix).
 *
 * Violations are fail-closed: known debt stays explicit in [runtimeSubPackageWaivers] and stale
 * waivers fail the gate once the waived import is removed.
 */
private class RuntimeSubPackageRule(
    val sourcePrefix: String,
    val forbiddenPrefixes: Set<String>,
    val message: String,
    val excludedSourcePrefixes: Set<String> = emptySet(),
    val allowedTargetPrefixes: Set<String> = emptySet(),
) {
    val sourceDotted: String = sourcePrefix.replace('/', '.')
    val forbiddenPrefixPairs: List<Pair<String, String>> = forbiddenPrefixes.map {
        it to it.replace('/', '.')
    }
    val allowedTargetDotted: List<String> = allowedTargetPrefixes.map { it.replace('/', '.') }
}

/**
 * Exhaustive classification of immediate sub-packages under {@code
 * dev.turboism.adapter.cubism.optimization}. Each sub-package is isolated from its siblings (while
 * still allowed to import shared root types in {@code dev.turboism.adapter.cubism.optimization});
 * adding a new sub-package fails closed in [checkRuntimeOptimizationSubPackageClassification] until
 * classified here.
 */
private val runtimeClassifiedOptimizationSubPackages =
    setOf(
        "animation",
        "atlas",
        "baking",
        "camera",
        "clipmask",
        "clipmaskpicker",
        "composite",
        "cursor",
        "deferred",
        "drag",
        "export",
        "extendedinterpolation",
        "extinterpsibling",
        "geometry",
        "glerror",
        "hittest",
        "image",
        "inputpath",
        "inspector",
        "interpolation",
        "lineupload",
        "memory",
        "meshedit",
        "meshsetup",
        "modelinstances",
        "modelopen",
        "modelupdate",
        "pair",
        "paramrow",
        "physics",
        "physicsopen",
        "physicsviewer",
        "psd",
        "readback",
        "renderpass",
        "save",
        "scenehandler",
        "serialization",
        "shader",
        "sorting",
        "startup",
        "stateelision",
        "triangulation",
        "uniform",
        "uploadelision",
        "warpdeform",
        "warpdraw",
        "warpgrid",
    )

private val runtimeOptimizationRootRule =
    RuntimeSubPackageRule(
        sourcePrefix = "adapter/cubism/optimization/",
        forbiddenPrefixes =
            runtimeClassifiedOptimizationSubPackages
                .map { "adapter/cubism/optimization/$it/" }
                .toSet(),
        message =
            "shared optimization root package must stay strictly one-way and not import any optimization sub-package",
        excludedSourcePrefixes =
            runtimeClassifiedOptimizationSubPackages
                .map { "adapter/cubism/optimization/$it/" }
                .toSet(),
    )

private val runtimeOptimizationSubPackageRules: List<RuntimeSubPackageRule> =
    runtimeClassifiedOptimizationSubPackages.sorted().map { pkg ->
        RuntimeSubPackageRule(
            sourcePrefix = "adapter/cubism/optimization/$pkg/",
            forbiddenPrefixes =
                (runtimeClassifiedOptimizationSubPackages - pkg)
                    .map { "adapter/cubism/optimization/$it/" }
                    .toSet(),
            message =
                "optimization sub-package '$pkg' must stay isolated from sibling optimization sub-packages",
        )
    }

/**
 * Exhaustive classification and allowed downward targets for every non-optimization sub-package
 * under {@code dev.turboism.adapter.cubism}. Adding a new sub-package fails closed in
 * [checkRuntimeCubismSubPackageClassification] until classified here with explicit direction rules.
 */
private val runtimeCubismSubPackageAllowedTargets: Map<String, Set<String>> =
    mapOf(
        "backup" to emptySet(),
        "bytecode/automesh" to setOf("optimization"),
        "bytecode/export" to setOf("optimization", "profile"),
        "bytecode/externalapp" to setOf("externalapp"),
        "bytecode/ow" to setOf("editor/ow", "optimization"),
        "bytecode/ui" to setOf("optimization"),
        "command" to
            setOf(
                "editor",
                "editor/texture",
                "editor/timeline",
                "editor/transaction",
                "lifecycle",
                "optimization/interpolation",
            ),
        "core" to emptySet(),
        "deformer" to setOf("optimization"),
        "edit" to setOf("editor/history", "editor/transaction"),
        "editor" to
            setOf(
                "core",
                "edit",
                "editor/artmesh",
                "editor/artpath",
                "editor/bridge",
                "editor/deformer",
                "editor/history",
                "editor/host",
                "editor/model",
                "editor/object",
                "editor/ow",
                "editor/parameter",
                "editor/part",
                "editor/physics",
                "editor/texture",
                "editor/timeline",
                "editor/transaction",
                "editor/warp",
                "lifecycle",
                "mesh",
                "model",
                "optimization",
                "textureatlas",
                "warp",
            ),
        "editor/artmesh" to setOf("editor/host", "editor/object", "editor/transaction"),
        "editor/artpath" to setOf("editor/host", "editor/object", "editor/transaction", "model"),
        "editor/bridge" to
            setOf(
                "editor/host",
                "editor/physics",
                "editor/transaction",
                "optimization/baking",
                "warpalt",
            ),
        "editor/deformer" to setOf("editor/transaction"),
        "editor/history" to
            setOf("editor/history/decoder", "editor/transaction", "lifecycle", "optimization"),
        "editor/history/decoder" to emptySet(),
        "editor/host" to emptySet(),
        "editor/model" to setOf("editor/transaction"),
        "editor/object" to
            setOf(
                "core",
                "editor/bridge",
                "editor/history",
                "editor/history/decoder",
                "editor/host",
                "editor/transaction",
                "mesh",
                "model",
                "optimization",
            ),
        "editor/ow" to
            setOf(
                "editor/host",
                "editor/physics",
                "editor/transaction",
                "optimization/baking",
            ),
        "editor/parameter" to setOf("editor/host", "editor/object", "editor/transaction"),
        "editor/part" to setOf("editor/host", "editor/object", "editor/transaction", "model"),
        "editor/physics" to setOf("editor/host", "editor/transaction", "optimization/baking"),
        "editor/texture" to
            setOf(
                "editor/history",
                "editor/host",
                "editor/object",
                "editor/transaction",
                "optimization/modelopen",
                "textureatlas",
            ),
        "editor/timeline" to
            setOf(
                "editor/bridge",
                "editor/host",
                "editor/ow",
                "editor/physics",
                "editor/transaction",
                "optimization/baking",
                "permission",
            ),
        "editor/transaction" to setOf("editor/host"),
        "editor/warp" to
            setOf(
                "editor/bridge",
                "editor/host",
                "editor/object",
                "editor/transaction",
                "model",
                "optimization/modelinstances",
                "warp",
            ),
        "externalapp" to emptySet(),
        "filechooser" to setOf("optimization"),
        "guide" to setOf("optimization"),
        "integration" to setOf("optimization"),
        "lifecycle" to setOf("editor/history"),
        "mesh" to setOf("optimization"),
        "mirror" to setOf("editor/transaction", "mesh", "optimization"),
        "model" to emptySet(),
        "modeling" to setOf("mesh", "optimization"),
        "partstree" to setOf("optimization"),
        "performance" to setOf("optimization"),
        "permission" to setOf("lifecycle"),
        "physics" to setOf("editor", "optimization", "preview"),
        "preview" to emptySet(),
        "profile" to setOf("optimization"),
        "service/clipmask" to emptySet(),
        "service/log" to emptySet(),
        "service/query" to setOf("workspace"),
        "service/read" to setOf("workspace"),
        "shapecopypaste" to emptySet(),
        "temporarydeform" to setOf("optimization"),
        "textureatlas" to setOf("editor/transaction", "lifecycle", "optimization"),
        "warp" to emptySet(),
        "warpalt" to setOf("mesh", "optimization"),
        "workspace" to setOf("lifecycle", "optimization/paramrow"),
    )

private val runtimeClassifiedCubismSubPackages: Set<String> =
    runtimeCubismSubPackageAllowedTargets.keys

private val runtimeCubismSubPackageRules: List<RuntimeSubPackageRule> = run {
    val allCubismSubPrefixes =
        (runtimeClassifiedCubismSubPackages + setOf("optimization"))
            .map { "adapter/cubism/$it/" }
            .toSet()
    runtimeCubismSubPackageAllowedTargets.entries
        .sortedBy { it.key }
        .map { (pkg, allowed) ->
            val sourcePrefix = "adapter/cubism/$pkg/"
            val descendants =
                runtimeClassifiedCubismSubPackages
                    .filter { it != pkg && it.startsWith("$pkg/") }
                    .map { "adapter/cubism/$it/" }
                    .toSet()
            val allowedPrefixes = (allowed.map { "adapter/cubism/$it/" } + sourcePrefix).toSet()
            RuntimeSubPackageRule(
                sourcePrefix = sourcePrefix,
                forbiddenPrefixes = allCubismSubPrefixes - sourcePrefix,
                message =
                    "adapter.cubism.$pkg must respect its declared sub-package dependency boundaries",
                excludedSourcePrefixes = descendants,
                allowedTargetPrefixes = allowedPrefixes,
            )
        }
}

private val runtimeLeafSubPackageRules: List<RuntimeSubPackageRule> = run {
    val forbiddenForLeaf =
        (setOf("adapter", "ui", "hook", "mapping", "core", "bootstrap") +
                runtimeCompositionLayers +
                runtimeFeatureImpls +
                (runtimeInfra - runtimeLeafPackages))
            .map { "$it/" }
            .toSet()
    runtimeLeafSubPackages.sorted().map { leaf ->
        RuntimeSubPackageRule(
            sourcePrefix = "runtime/$leaf/",
            forbiddenPrefixes = forbiddenForLeaf,
            message =
                "leaf runtime.$leaf package must not reach into core, feature, surface, or ingress composition layers",
        )
    }
}

private val runtimeIngressBoundaryRules: List<RuntimeSubPackageRule> =
    listOf(
        RuntimeSubPackageRule(
            sourcePrefix = "ingress/",
            forbiddenPrefixes =
                setOf("kernel/", "shell/", "distribution/", "pluginmanagement/", "bootstrap/"),
            message =
                "ingress composition seam must not reach into kernel, shell, distribution, pluginmanagement, or bootstrap",
        ),
        RuntimeSubPackageRule(
            sourcePrefix = "",
            forbiddenPrefixes = setOf("ingress/"),
            message =
                "only composition layers (kernel, shell, distribution, pluginmanagement) may reference ingress",
            excludedSourcePrefixes = runtimeCompositionLayers.map { "$it/" }.toSet(),
        ),
    )

private val runtimeSubPackageRules: List<RuntimeSubPackageRule> =
    listOf(
        RuntimeSubPackageRule(
            "core/schema/",
            setOf("core/descriptor/"),
            "schema vocabulary must not reach into the manifest reader that reports its findings",
        ),
        RuntimeSubPackageRule(
            "kernel/report/",
            setOf("kernel/"),
            "kernel report must render neutral evidence without importing dev.turboism.kernel.*",
            allowedTargetPrefixes = setOf("kernel/report/"),
        ),
        RuntimeSubPackageRule(
            "adapter/",
            setOf("adapter/host/"),
            "adapter SPI must stay below adapter.host implementations",
            excludedSourcePrefixes = setOf("adapter/host/"),
        ),
        RuntimeSubPackageRule(
            "core/runtime/contract/",
            setOf("core/runtime/"),
            "scheduler/executor contract types must not import core.runtime or executors",
            allowedTargetPrefixes = setOf("core/runtime/contract/"),
        ),
        RuntimeSubPackageRule(
            "core/runtime/work/",
            setOf("core/runtime/"),
            "executors must depend on core.runtime.contract rather than core.runtime",
            allowedTargetPrefixes = setOf("core/runtime/contract/", "core/runtime/work/"),
        ),
        RuntimeSubPackageRule(
            "adapter/cubism/editor/host/",
            setOf("adapter/cubism/editor/", "adapter/cubism/edit/"),
            "editor host-thread primitives must stay below editor, edit, history, and transaction layers",
            allowedTargetPrefixes = setOf("adapter/cubism/editor/host/"),
        ),
        RuntimeSubPackageRule(
            "adapter/cubism/editor/transaction/",
            setOf("adapter/cubism/editor/", "adapter/cubism/edit/"),
            "editor transactions must not import editor, edit, or editor.history",
            allowedTargetPrefixes =
                setOf("adapter/cubism/editor/host/", "adapter/cubism/editor/transaction/"),
        ),
        RuntimeSubPackageRule(
            "mapping/selector/",
            setOf("mapping/verification/"),
            "selector contracts must stay a pure leaf below mapping.verification",
        ),
        RuntimeSubPackageRule(
            "ui/filter/",
            setOf("ui/palette/"),
            "ui.filter must not import ui.palette",
        ),
        RuntimeSubPackageRule(
            "ui/toolbar/",
            setOf("ui/palette/"),
            "ui.toolbar must not import ui.palette",
        ),
        RuntimeSubPackageRule(
            "adapter/",
            setOf("ui/mesh/"),
            "adapter packages must not import ui.mesh",
        ),
        RuntimeSubPackageRule(
            "adapter/bytecode/",
            setOf("adapter/cubism/", "adapter/jdk/"),
            "adapter.bytecode must stay a leaf package without importing adapter.cubism or adapter.jdk",
        ),
        RuntimeSubPackageRule(
            "script/shm/",
            setOf("script/"),
            "script.shm must stay a pure leaf without importing other script packages",
            allowedTargetPrefixes = setOf("script/shm/"),
        ),
        RuntimeSubPackageRule(
            "script/msgpack/",
            setOf("script/"),
            "script.msgpack must stay a pure leaf without importing other script packages",
            allowedTargetPrefixes = setOf("script/msgpack/"),
        ),
        RuntimeSubPackageRule(
            "script/gateway/",
            setOf("script/"),
            "script.gateway may only depend on script.shm within dev.turboism.script",
            allowedTargetPrefixes = setOf("script/shm/", "script/gateway/"),
        ),
        RuntimeSubPackageRule(
            "script/host/",
            setOf("script/"),
            "script.host may only depend on script.shm, script.msgpack, and script.gateway within dev.turboism.script",
            allowedTargetPrefixes =
                setOf("script/shm/", "script/msgpack/", "script/gateway/", "script/host/"),
        ),
        runtimeOptimizationRootRule,
    ) +
        runtimeOptimizationSubPackageRules +
        runtimeCubismSubPackageRules +
        runtimeLeafSubPackageRules +
        runtimeIngressBoundaryRules

/**
 * Accepted sub-package layering debt, one entry per file. Each waiver names the file relative to
 * {@code runtime/src/main/java/dev/turboism/} plus the forbidden sub-package prefixes it is allowed
 * to keep. Every entry is ratcheted by [checkRuntimeSubPackageWaivers]: removing the waived import
 * fails the gate until the waiver entry is deleted too.
 *
 * Empty by design: every intra-runtime sub-package boundary currently passes with zero waivers.
 */
private val runtimeSubPackageWaivers: Map<String, Set<String>> = emptyMap()

private fun checkModuleBoundaries(project: Project) {
    val state = BoundaryState(project.logger)
    project.subprojects.forEach { subproject ->
        checkProjectDependencies(subproject, state)
        checkAsmDependencies(subproject, state)
        scanProductionSources(project, subproject, state)
    }
    checkRuntimeTopPackageClassification(project, state)
    checkRuntimeRuntimeSubPackageClassification(project, state)
    checkRuntimeOptimizationSubPackageClassification(project, state)
    checkRuntimeCubismSubPackageClassification(project, state)
    checkEditorRootPackageRatchet(project, state)
    checkCubismRootPackageRatchet(project, state)
    checkCubismSubPackageLineRatchet(project, state)
    checkBootstrapRootPackageRatchet(project, state)
    checkScriptPackageRatchet(project, state)
    checkShellPackageRatchet(project, state)
    checkExportSettingsPackageRatchet(project, state)
    checkPluginManagementPackageRatchet(project, state)
    checkBootstrapSubPackageBoundaries(project, state)
    checkRuntimeSubPackageWaivers(project, state)
    checkOpaqueUserFileRuntime(project, state)
    checkOpaqueUserFileSdk(project, state)
    checkPersistenceCoreSources(project, state)
    checkPersistenceCoreBytecode(project, state)
    checkCompatibilityPolicySources(project, state)
    checkCompatibilityPolicyBytecode(project, state)
    if (state.failed) {
        throw GradleException("Module boundary checks failed.")
    }
    project.logger.lifecycle("Module boundary checks passed.")
}

private fun checkProjectDependencies(subproject: Project, state: BoundaryState) {
    val config = subproject.configurations.findByName("compileClasspath") ?: return
    when {
        subproject.path == ":sdk" -> {
            checkDeclaredBoundaryDependencies(subproject, setOf(":sdk"), "SDK", state)
            checkResolvedBoundaryComponents(config, subproject, setOf(":sdk"), state)
        }
        subproject.path == ":core-contract" -> {
            // Internal management contracts depend only on the SDK surface they reference;
            // the module must never reach into runtime or plugin implementations.
            checkDeclaredBoundaryDependencies(
                subproject,
                setOf(":sdk"),
                "Core-contract",
                state,
            )
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(":core-contract", ":sdk"),
                state,
            )
        }
        subproject.path == ":persistence-core" -> {
            // The typed-config kernel is expressed in frozen SDK types only; a dependency
            // back on :runtime (or anything else) would dissolve the boundary it exists for.
            checkDeclaredBoundaryDependencies(
                subproject,
                setOf(":sdk"),
                "Persistence-core",
                state,
            )
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(":persistence-core", ":sdk"),
                state,
            )
        }
        subproject.path == ":compatibility-policy" -> {
            // The admission policy reads frozen SDK declarations only; a dependency back
            // on :runtime (or anything else) would dissolve the host-independent boundary.
            checkDeclaredBoundaryDependencies(
                subproject,
                setOf(":sdk"),
                "Compatibility-policy",
                state,
            )
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(":compatibility-policy", ":sdk"),
                state,
            )
        }
        subproject.path == ":bootstrap" -> {
            // The agent composition shell wires :runtime, :sdk, and :core-contract only;
            // it must never depend on plugin implementation modules (:plugins:*).
            checkDeclaredBoundaryDependencies(
                subproject,
                setOf(":runtime", ":sdk", ":core-contract"),
                "Bootstrap",
                state,
            )
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(":bootstrap", ":runtime", ":sdk", ":core-contract"),
                state,
            )
        }
        subproject.path == ":event-processor" -> {
            // The annotation processor inspects frozen SDK event annotations only;
            // it must never depend on :runtime, :core-contract, or :plugins:*.
            checkDeclaredBoundaryDependencies(
                subproject,
                setOf(":sdk"),
                "Event-processor",
                state,
            )
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(":event-processor", ":sdk"),
                state,
            )
        }
        subproject.path == ":runtime" -> {
            checkRuntimePluginDependencies(subproject, config, state)
        }
        subproject.path == ":plugins:shared" -> {
            checkDeclaredBoundaryDependencies(
                subproject,
                emptySet(),
                "Plugin-shared container",
                state,
            )
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(subproject.path),
                state,
            )
        }
        isSharedPluginLibrary(subproject.path) -> {
            checkDeclaredBoundaryDependencies(
                subproject,
                setOf(":sdk"),
                "Shared plugin library",
                state,
            )
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(subproject.path, ":sdk"),
                state,
            )
        }
        isDeployablePlugin(subproject.path) -> {
            checkDeclaredBoundaryDependencies(
                subproject,
                setOf(":sdk", ":event-processor"),
                "Plugin",
                state,
            )
            checkResolvedBoundaryComponents(
                config,
                subproject,
                setOf(subproject.path, ":sdk"),
                state,
                allowSharedPluginLibraries = true,
            )
        }
    }
}

/**
 * The runtime is composition-neutral: it may carry external libraries but must never depend on a
 * plugin implementation module. The framework shell belongs to :runtime; its composition contracts
 * live in :core-contract and are never exposed to plugin consumers.
 */
private fun checkRuntimePluginDependencies(
    subproject: Project,
    config: org.gradle.api.artifacts.Configuration,
    state: BoundaryState,
) {
    subproject.configurations
        .filter { it.name in productionDependencyConfigurations }
        .forEach { configuration ->
            configuration.dependencies.filterIsInstance<ProjectDependency>().forEach { dependency ->
                val path = dependency.dependencyProject.path
                if (path.startsWith(":plugins:")) {
                    state.reject(
                        "Runtime may not depend on plugin component $path from ${configuration.name}"
                    )
                }
            }
        }
    if (state.failed) return
    try {
        config.incoming.resolutionResult.allComponents.forEach { component ->
            val id = component.id
            if (id is ProjectComponentIdentifier && id.projectPath.startsWith(":plugins:")) {
                state.reject(":runtime resolved forbidden plugin component ${id.projectPath}")
            }
        }
    } catch (exception: Exception) {
        state.reject(":runtime dependency identity resolution failed closed: ${exception.message}")
    }
}

/*
 * External artifacts a first-party plugin may link against, keyed by module path and written as
 * `group:name:version`. The list is closed on purpose: an unlisted external dependency fails in
 * both the declared and the resolved half of the gate, so embedding a third-party library in a
 * plugin stays a reviewed decision instead of a build-file accident.
 */
private val pluginExternalComponents =
    mapOf(
        // Turbo-mesh embeds the Tinfour constrained-Delaunay kernel into its own jar, so the plugin
        // ships the triangulation code with no host-provided library on its class path.
        ":plugins:turbo-mesh" to setOf("org.tinfour:TinfourCore:2.1.8")
    )

private fun admittedPluginExternalComponents(project: Project): Set<String> =
    pluginExternalComponents[project.path].orEmpty()

/** `group:name:version` of a declared external module dependency, or an empty string. */
private fun externalComponentIdentity(dependency: Dependency): String {
    val group = dependency.group ?: return ""
    return "$group:${dependency.name}:${dependency.version}"
}

private fun checkDeclaredBoundaryDependencies(
    project: Project,
    allowedProjectPaths: Set<String>,
    ownerLabel: String,
    state: BoundaryState,
) {
    project.configurations
        .filter { it.name in productionDependencyConfigurations }
        .forEach { configuration ->
            configuration.dependencies.forEach { dependency ->
                if (dependency is ProjectDependency) {
                    val path = dependency.dependencyProject.path
                    val admittedProcessor =
                        ownerLabel == "Plugin" &&
                            configuration.name == "annotationProcessor" &&
                            path == ":event-processor"
                    val admittedSharedLibrary =
                        ownerLabel == "Plugin" &&
                            configuration.name == "pluginShared" &&
                            isSharedPluginLibrary(path)
                    val admitted =
                        admittedSharedLibrary ||
                            (path in allowedProjectPaths &&
                                (path != ":event-processor" || admittedProcessor))
                    if (!admitted) {
                        state.reject(
                            "$ownerLabel ${project.path} may not depend on project component $path " +
                                "from ${configuration.name}"
                        )
                    }
                } else if (
                    externalComponentIdentity(dependency) !in
                        admittedPluginExternalComponents(project)
                ) {
                    state.reject(
                        "$ownerLabel ${project.path} may only declare approved project dependencies; " +
                            "found ${dependencyIdentity(dependency)} in ${configuration.name}"
                    )
                }
            }
        }
}

private fun dependencyIdentity(dependency: Dependency): String =
    "${dependency.javaClass.simpleName}(${dependency.group ?: "<no-group>"}:${dependency.name}:${dependency.version ?: "<no-version>"})"

private fun checkResolvedBoundaryComponents(
    configuration: org.gradle.api.artifacts.Configuration,
    project: Project,
    allowedProjectPaths: Set<String>,
    state: BoundaryState,
    allowSharedPluginLibraries: Boolean = false,
) {
    if (state.failed) return
    try {
        configuration.incoming.resolutionResult.allComponents.forEach { component ->
            val id = component.id
            if (id is ProjectComponentIdentifier) {
                val admitted =
                    id.projectPath in allowedProjectPaths ||
                        (allowSharedPluginLibraries && isSharedPluginLibrary(id.projectPath))
                if (!admitted) {
                    state.reject(
                        "${project.path} resolved forbidden project component ${id.projectPath}"
                    )
                }
            } else {
                val admitted =
                    id is ModuleComponentIdentifier &&
                        "${id.group}:${id.module}:${id.version}" in
                            admittedPluginExternalComponents(project)
                if (!admitted) {
                    state.reject(
                        "${project.path} resolved forbidden non-project component ${id.displayName}"
                    )
                }
            }
        }
    } catch (exception: Exception) {
        state.reject(
            "${project.path} dependency identity resolution failed closed: ${exception.message}"
        )
    }
}

private fun checkAsmDependencies(project: Project, state: BoundaryState) {
    val admittedAsmGroup = "org.ow2." + "asm"
    val dependencies =
        project.configurations
            .flatMap { it.dependencies.toList() }
            .filter { it.group == admittedAsmGroup }
    dependencies.forEach { dependency ->
        val admitted =
            project.path == ":runtime" &&
                dependency.name == "asm" &&
                dependency.version == "9.7.1" &&
                project.configurations.getByName("implementation").dependencies.contains(dependency)
        if (!admitted) {
            state.reject(
                "Only :runtime implementation(${admittedAsmGroup}:asm:9.7.1) is admitted; " +
                    "found ${dependency.group}:${dependency.name}:${dependency.version} in ${project.path}"
            )
        }
    }
}

private fun configuredMainJavaSrcDirs(project: Project): List<java.io.File> {
    val sourceSets = project.extensions.findByType(SourceSetContainer::class.java)
    val mainJavaDirs = sourceSets?.findByName("main")?.java?.srcDirs?.toList().orEmpty()
    return if (mainJavaDirs.isNotEmpty()) {
        mainJavaDirs
    } else {
        listOf(project.file("src/main/java"))
    }
}

private fun scanProductionSources(root: Project, project: Project, state: BoundaryState) {
    // `src/tooling/java` is build-time review tooling compiled in :runtime; it sits in the same
    // layering scheme as the main sources even though it never ships in the runtime JAR.
    // Configured `sourceSets.main.java.srcDirs` includes shared first-party plugin libraries under
    // `plugins/shared/*` attached via `java.srcDir(...)`.
    (configuredMainJavaSrcDirs(project) +
            listOf(
                project.file("src/main/resources"),
                project.file("src/tooling/java"),
            ))
        .map { it.canonicalFile }
        .distinct()
        .forEach { sourceDir ->
            if (!sourceDir.exists()) {
                return@forEach
            }
            sourceDir
                .walkTopDown()
                .filter { it.isFile && it.extension == "java" }
                .forEach { file ->
                    checkSourceFile(root, project, file, state)
                }
        }
}

/*
 * The source-level rules (retired package, restricted imports, fully-qualified references,
 * internal management contracts, host UI traversal, direct executor/JSON construction) live in
 * buildSrc as JavaSourceScan, next to the comment/string lexer they depend on and the fixtures
 * that pin it. This script decides which module a file belongs to and which families therefore
 * apply.
 */
private fun checkSourceFile(
    root: Project,
    project: Project,
    file: java.io.File,
    state: BoundaryState,
) {
    val runUniversal = state.claimFile("universal", file)
    val runCommonPool =
        (project.path == ":runtime" || project.path.startsWith(":plugins:")) &&
            state.claimFile("common-pool-async", file)
    val runRestricted =
        (project.path == ":sdk" || project.path.startsWith(":plugins:")) &&
            state.claimFile("restricted-sdk-plugin", file)
    val runHostUiTraversal =
        project.path.startsWith(":plugins:") && state.claimFile("plugin-host-ui-traversal", file)
    // Resources carry .java texts that are never compiled, so the runtime layering rules
    // (which are keyed to compiled source packages) only apply under src/main/java and the
    // build-time src/tooling/java source set.
    val runRuntimeBoundaries =
        project.path == ":runtime" &&
            (file.startsWith(project.file("src/main/java")) ||
                file.startsWith(project.file("src/tooling/java"))) &&
            state.claimFile("runtime-boundaries", file)
    if (
        !runUniversal &&
            !runCommonPool &&
            !runRestricted &&
            !runHostUiTraversal &&
            !runRuntimeBoundaries
    ) {
        return
    }
    val lines = file.readLines()
    val source = JavaSourceScan.SourceFile(file.relativeTo(root.projectDir).toString(), lines)
    if (runUniversal) {
        JavaSourceScan.forbiddenPackageDeclarations(source).forEach(state::reject)
        JavaSourceScan.hostPackageLiterals(source).forEach(state::reject)
        JavaSourceScan.directRuntimeConstructions(source).forEach(state::reject)
    }
    if (runCommonPool) {
        JavaSourceScan.commonPoolAsyncCalls(source).forEach(state::reject)
    }
    if (runRestricted) {
        JavaSourceScan.restrictedImports(source).forEach(state::reject)
        JavaSourceScan.qualifiedReferences(source).forEach(state::reject)
        JavaSourceScan.internalContractReferences(source).forEach(state::reject)
    }
    if (runHostUiTraversal) {
        JavaSourceScan.hostUiTraversal(source).forEach(state::reject)
    }
    if (runRuntimeBoundaries) {
        checkRuntimePackageBoundaries(root, file, source, state)
    }
}

/**
 * Path of a runtime source relative to {@code dev/turboism}, for both compiled source sets: the
 * shipped {@code src/main/java} tree and the build-time {@code src/tooling/java} tree. An empty
 * string means the file sits directly in {@code dev/turboism} and carries no top-level package.
 */
private fun runtimeSourceRelativePath(root: Project, file: java.io.File): String {
    val devRoots =
        listOf(
            root.file("runtime/src/main/java/dev/turboism"),
            root.file("runtime/src/tooling/java/dev/turboism"),
        )
    val devRoot = devRoots.firstOrNull { file.startsWith(it) } ?: return ""
    return file.relativeTo(devRoot).path.replace('\\', '/')
}

private fun checkRuntimePackageBoundaries(
    root: Project,
    file: java.io.File,
    source: JavaSourceScan.SourceFile,
    state: BoundaryState,
) {
    val relative = runtimeSourceRelativePath(root, file)
    val topPackage = relative.substringBefore('/', "")
    if (topPackage.isEmpty()) {
        return
    }
    val references = JavaSourceScan.runtimePackageReferences(source)
    val devTurboismRefs = references.mapNotNull { ref ->
        if (ref.target().startsWith("dev.turboism.")) {
            ref.lineNumber() to ref.target().removePrefix("dev.turboism.")
        } else {
            null
        }
    }
    runtimePackageRules.forEach rules@{ rule ->
        if (topPackage !in rule.sourceTopPackages) {
            return@rules
        }
        devTurboismRefs.forEach refs@{ (lineNumber, dotted) ->
            val target = dotted.substringBefore('.')
            if (target !in rule.forbiddenTopPackages) {
                return@refs
            }
            if (target in (runtimePackageWaivers[relative] ?: emptySet())) {
                return@refs
            }
            state.reject(
                "Runtime layering violation in runtime/.../$relative:$lineNumber: " +
                    "dev.turboism.$topPackage must not reference dev.turboism.$target " +
                    "(${rule.message}); add a runtimePackageWaivers entry only for a documented debt"
            )
        }
    }
    checkRuntimeBytecodeBoundaries(relative, topPackage, source, references, state)
    checkRuntimeSubPackageBoundaries(relative, devTurboismRefs, state)
}

private val runtimeAdmittedBytecodePackages = setOf("adapter", "mapping")

/**
 * Restricts ASM and JVMTI instrumentation references inside `:runtime` to the bottom-most host
 * verification (`mapping`) and adapter (`adapter`) packages, and blocks direct `ClassReader` /
 * `ClassWriter` construction, custom `ClassWriter` subclasses, and `getCommonSuperClass` overrides
 * everywhere in `:runtime` main sources except `AdapterBytecode.java`.
 */
private fun checkRuntimeBytecodeBoundaries(
    relative: String,
    topPackage: String,
    source: JavaSourceScan.SourceFile,
    references: List<JavaSourceScan.QualifiedReference>,
    state: BoundaryState,
) {
    if (topPackage !in runtimeAdmittedBytecodePackages) {
        references.forEach { ref ->
            val target = ref.target()
            if (JavaSourceScan.isBytecodeReference(target)) {
                state.reject(
                    "Runtime bytecode boundary violation in runtime/.../$relative:${ref.lineNumber()}: " +
                        "dev.turboism.$topPackage must not reference $target " +
                        "(keep bytecode verification in mapping and host weaving in adapter)"
                )
            }
        }
    }
    JavaSourceScan.runtimeClassWriterBoundaries(source).forEach(state::reject)
}

/**
 * Applies [runtimeSubPackageRules]: a source under a guarded sub-package may not reference a
 * forbidden sibling or parent prefix unless covered by
 * [RuntimeSubPackageRule.excludedSourcePrefixes], [RuntimeSubPackageRule.allowedTargetPrefixes],
 * self-references under a narrower source prefix, or an explicit [runtimeSubPackageWaivers] entry.
 * Both imports and inline fully-qualified references are matched by their dotted form, so static,
 * wildcard, and inline references are caught by the same rule.
 */
private fun checkRuntimeSubPackageBoundaries(
    relative: String,
    devTurboismRefs: List<Pair<Int, String>>,
    state: BoundaryState,
) {
    state.seenRuntimeFiles.add(relative)
    val applicableRules = runtimeSubPackageRules.filter { rule ->
        relative.startsWith(rule.sourcePrefix) &&
            rule.excludedSourcePrefixes.none { relative.startsWith(it) }
    }
    if (applicableRules.isEmpty()) {
        return
    }
    if (devTurboismRefs.isEmpty()) {
        return
    }
    val waivedPrefixes = runtimeSubPackageWaivers[relative].orEmpty()
    applicableRules.forEach { rule ->
        devTurboismRefs.forEach refs@{ (lineNumber, referenced) ->
            val (forbiddenSlash, forbiddenDotted) =
                rule.forbiddenPrefixPairs.firstOrNull { (_, dotted) ->
                    referenced.startsWith(dotted)
                } ?: return@refs
            val allowedByTarget = rule.allowedTargetDotted.any { referenced.startsWith(it) }
            val allowedBySelf =
                rule.sourcePrefix.startsWith(forbiddenSlash) &&
                    referenced.startsWith(rule.sourceDotted)
            if (allowedByTarget || allowedBySelf) {
                return@refs
            }
            if (forbiddenSlash in waivedPrefixes) {
                state.recordSubPackageWaiverHit(relative, forbiddenSlash)
                return@refs
            }
            state.reject(
                "Runtime sub-package violation in runtime/.../$relative:$lineNumber: " +
                    "${rule.sourcePrefix} must not reference $forbiddenDotted (${rule.message}); " +
                    "add a runtimeSubPackageWaivers entry only for a documented debt"
            )
        }
    }
}

private fun checkRuntimeSubPackageWaivers(root: Project, state: BoundaryState) {
    val enforceMissingFiles = root.name == "turboism-root"
    runtimeSubPackageWaivers.forEach { (relative, waivedPrefixes) ->
        if (relative !in state.seenRuntimeFiles) {
            if (enforceMissingFiles) {
                state.reject(
                    "Stale runtimeSubPackageWaivers entry for runtime/.../$relative: " +
                        "file no longer exists; remove the waiver entry"
                )
            }
            return@forEach
        }
        val hits = state.hitSubPackageWaivers[relative].orEmpty()
        waivedPrefixes
            .filterNot { it in hits }
            .sorted()
            .forEach { prefix ->
                state.reject(
                    "Stale runtimeSubPackageWaivers entry for runtime/.../$relative -> $prefix: " +
                        "import no longer violates any sub-package rule; remove the waiver entry"
                )
            }
    }
}

private fun checkRuntimeRuntimeSubPackageClassification(root: Project, state: BoundaryState) {
    val runtimeRoot = root.file("runtime/src/main/java/dev/turboism/runtime")
    if (!runtimeRoot.isDirectory) {
        return
    }
    val subPackages =
        runtimeRoot.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty().sorted()
    subPackages
        .filterNot { it in runtimeClassifiedRuntimeSubPackages }
        .forEach { pkg ->
            state.reject(
                "Unclassified :runtime sub-package dev.turboism.runtime.$pkg: " +
                    "classify it in gradle/module-boundaries.gradle.kts"
            )
        }
}

private fun checkRuntimeCubismSubPackageClassification(root: Project, state: BoundaryState) {
    val cubismRoots =
        listOf(
            root.file("runtime/src/main/java/dev/turboism/adapter/cubism"),
            root.file("runtime/src/tooling/java/dev/turboism/adapter/cubism"),
        )
    val subPackages = sortedSetOf<String>()
    cubismRoots
        .filter { it.isDirectory }
        .forEach { baseDir ->
            baseDir
                .walkTopDown()
                .filter { it.isDirectory && it != baseDir }
                .forEach { dir ->
                    val rel = dir.relativeTo(baseDir).invariantSeparatorsPath
                    if (rel == "optimization" || rel.startsWith("optimization/")) {
                        return@forEach
                    }
                    val children = dir.listFiles().orEmpty()
                    val hasJava = children.any { it.isFile && it.extension == "java" }
                    val hasSubdirs = children.any { it.isDirectory }
                    if (hasJava || !hasSubdirs) {
                        subPackages.add(rel)
                    }
                }
        }
    subPackages
        .filterNot { it in runtimeClassifiedCubismSubPackages }
        .forEach { pkg ->
            state.reject(
                "Unclassified :runtime adapter.cubism sub-package " +
                    "dev.turboism.adapter.cubism.${pkg.replace('/', '.')}: " +
                    "classify it in gradle/module-boundaries.gradle.kts"
            )
        }
}

private val maxEditorRootFiles = 25
private val maxEditorRootFileLines = 1000

private fun checkEditorRootPackageRatchet(root: Project, state: BoundaryState) {
    val editorRoot = root.file("runtime/src/main/java/dev/turboism/adapter/cubism/editor")
    if (!editorRoot.isDirectory) return
    val directJavaFiles =
        editorRoot
            .listFiles()
            ?.filter { it.isFile && it.extension == "java" }
            ?.sortedBy { it.name }
            .orEmpty()
    if (directJavaFiles.size > maxEditorRootFiles) {
        state.reject(
            "Editor root package file-count ratchet exceeded: " +
                "runtime/src/main/java/dev/turboism/adapter/cubism/editor contains " +
                "${directJavaFiles.size} direct .java files (limit: $maxEditorRootFiles); " +
                "place new domain adapters in a classified editor/<domain> sub-package"
        )
    }
    directJavaFiles.forEach { file ->
        val lineCount = file.readLines().size
        if (lineCount > maxEditorRootFileLines) {
            state.reject(
                "Editor root package line-count ratchet exceeded: " +
                    "runtime/src/main/java/dev/turboism/adapter/cubism/editor/${file.name} has " +
                    "$lineCount lines (limit: $maxEditorRootFileLines); " +
                    "decompose collaborators instead of growing root coordination facades"
            )
        }
    }
}

private val maxCubismRootFiles = 20
private val maxCubismRootFileLines = 1000
private val maxCubismSubPackageFileLines = 2950

private fun checkCubismRootPackageRatchet(root: Project, state: BoundaryState) {
    val cubismRoot = root.file("runtime/src/main/java/dev/turboism/adapter/cubism")
    if (!cubismRoot.isDirectory) return
    val directJavaFiles =
        cubismRoot
            .listFiles()
            ?.filter { it.isFile && it.extension == "java" }
            ?.sortedBy { it.name }
            .orEmpty()
    if (directJavaFiles.size > maxCubismRootFiles) {
        state.reject(
            "Cubism root package file-count ratchet exceeded: " +
                "runtime/src/main/java/dev/turboism/adapter/cubism contains " +
                "${directJavaFiles.size} direct .java files (limit: $maxCubismRootFiles); " +
                "place new domain adapters in a classified adapter/cubism/<domain> sub-package"
        )
    }
    directJavaFiles.forEach { file ->
        val lineCount = file.readLines().size
        if (lineCount > maxCubismRootFileLines) {
            state.reject(
                "Cubism root package line-count ratchet exceeded: " +
                    "runtime/src/main/java/dev/turboism/adapter/cubism/${file.name} has " +
                    "$lineCount lines (limit: $maxCubismRootFileLines); " +
                    "decompose collaborators instead of growing root coordination facades"
            )
        }
    }
}

private fun checkCubismSubPackageLineRatchet(root: Project, state: BoundaryState) {
    val cubismRoot = root.file("runtime/src/main/java/dev/turboism/adapter/cubism")
    if (!cubismRoot.isDirectory) return
    val subPackageJavaFiles =
        cubismRoot
            .walkTopDown()
            .filter { it.isFile && it.extension == "java" && it.parentFile != cubismRoot }
            .sortedBy { it.relativeTo(cubismRoot).invariantSeparatorsPath }
            .toList()
    subPackageJavaFiles.forEach { file ->
        val lineCount = file.readLines().size
        if (lineCount > maxCubismSubPackageFileLines) {
            val relPath = file.relativeTo(cubismRoot).invariantSeparatorsPath
            state.reject(
                "Cubism sub-package line-count ratchet exceeded: " +
                    "runtime/src/main/java/dev/turboism/adapter/cubism/$relPath has " +
                    "$lineCount lines (limit: $maxCubismSubPackageFileLines); " +
                    "decompose domain monoliths into package-private collaborators instead of exceeding the line ceiling"
            )
        }
    }
}

private val maxBootstrapRootFiles = 48
private val maxBootstrapRootFileLines = 985

private fun checkBootstrapRootPackageRatchet(root: Project, state: BoundaryState) {
    val bootstrapRoot = root.file("bootstrap/src/main/java/dev/turboism/bootstrap")
    if (!bootstrapRoot.isDirectory) return
    val directJavaFiles =
        bootstrapRoot
            .listFiles()
            ?.filter { it.isFile && it.extension == "java" }
            ?.sortedBy { it.name }
            .orEmpty()
    if (directJavaFiles.size > maxBootstrapRootFiles) {
        state.reject(
            "Bootstrap root package file-count ratchet exceeded: " +
                "bootstrap/src/main/java/dev/turboism/bootstrap contains " +
                "${directJavaFiles.size} direct .java files (limit: $maxBootstrapRootFiles); " +
                "place new installers in dev.turboism.bootstrap.installer or contributors in " +
                "dev.turboism.bootstrap.contributor"
        )
    }
    directJavaFiles.forEach { file ->
        val lineCount = file.readLines().size
        if (lineCount > maxBootstrapRootFileLines) {
            state.reject(
                "Bootstrap root package line-count ratchet exceeded: " +
                    "bootstrap/src/main/java/dev/turboism/bootstrap/${file.name} has " +
                    "$lineCount lines (limit: $maxBootstrapRootFileLines); " +
                    "decompose collaborators instead of growing root assembly files"
            )
        }
    }
}

private val maxScriptFileLines = 1000

private fun checkScriptPackageRatchet(root: Project, state: BoundaryState) {
    val scriptRoot = root.file("runtime/src/main/java/dev/turboism/script")
    if (!scriptRoot.isDirectory) return
    scriptRoot
        .walkTopDown()
        .filter { it.isFile && it.extension == "java" }
        .sortedBy { it.relativeTo(scriptRoot).invariantSeparatorsPath }
        .forEach { file ->
            val lineCount = file.readLines().size
            if (lineCount > maxScriptFileLines) {
                val relative = file.relativeTo(scriptRoot).invariantSeparatorsPath
                state.reject(
                    "Script package line-count ratchet exceeded: " +
                        "runtime/src/main/java/dev/turboism/script/$relative has " +
                        "$lineCount lines (limit: $maxScriptFileLines); " +
                        "decompose collaborators instead of growing script monoliths"
                )
            }
        }
}

private val runtimeClassifiedShellSubPackages =
    setOf("service", "market", "management", "settings", "updates", "shared")
private val maxShellRootFiles = 40
private val maxShellFileLines = 1500

private val runtimeClassifiedExportSettingsSubPackages =
    setOf("orchestration", "moc3", "watermark", "host", "dialog")
private val maxExportSettingsRootFiles = 40
private val maxExportSettingsFileLines = 1700

private val runtimeClassifiedPluginManagementSubPackages =
    setOf("lifecycle", "install", "catalog", "update")
private val maxPluginManagementRootFiles = 23
private val maxPluginManagementFileLines = 1900

private fun checkRuntimeDomainPackageRatchet(
    root: Project,
    state: BoundaryState,
    packageName: String,
    label: String,
    classifiedSubPackages: Set<String>,
    maxRootFiles: Int,
    maxFileLines: Int,
) {
    val pkgRoot = root.file("runtime/src/main/java/dev/turboism/$packageName")
    if (!pkgRoot.isDirectory) return
    val subPackages =
        pkgRoot.listFiles()?.filter { it.isDirectory }?.map { it.name }?.toSortedSet().orEmpty()
    subPackages
        .filterNot { it in classifiedSubPackages }
        .forEach { subPkg ->
            state.reject(
                "Unclassified :runtime $packageName sub-package dev.turboism.$packageName.$subPkg: " +
                    "classify it in gradle/module-boundaries.gradle.kts"
            )
        }
    val directJavaFiles =
        pkgRoot
            .listFiles()
            ?.filter { it.isFile && it.extension == "java" }
            ?.sortedBy { it.name }
            .orEmpty()
    if (directJavaFiles.size > maxRootFiles) {
        state.reject(
            "$label root package file-count ratchet exceeded: " +
                "runtime/src/main/java/dev/turboism/$packageName contains " +
                "${directJavaFiles.size} direct .java files (limit: $maxRootFiles); " +
                "place new collaborators in a classified $packageName sub-package"
        )
    }
    pkgRoot
        .walkTopDown()
        .filter { it.isFile && it.extension == "java" }
        .sortedBy { it.relativeTo(pkgRoot).invariantSeparatorsPath }
        .forEach { file ->
            val lineCount = file.readLines().size
            if (lineCount > maxFileLines) {
                val relative = file.relativeTo(pkgRoot).invariantSeparatorsPath
                state.reject(
                    "$label package line-count ratchet exceeded: " +
                        "runtime/src/main/java/dev/turboism/$packageName/$relative has " +
                        "$lineCount lines (limit: $maxFileLines); " +
                        "decompose collaborators instead of growing $packageName monoliths"
                )
            }
        }
}

private fun checkShellPackageRatchet(root: Project, state: BoundaryState) =
    checkRuntimeDomainPackageRatchet(
        root = root,
        state = state,
        packageName = "shell",
        label = "Shell",
        classifiedSubPackages = runtimeClassifiedShellSubPackages,
        maxRootFiles = maxShellRootFiles,
        maxFileLines = maxShellFileLines,
    )

private fun checkExportSettingsPackageRatchet(root: Project, state: BoundaryState) =
    checkRuntimeDomainPackageRatchet(
        root = root,
        state = state,
        packageName = "exportsettings",
        label = "ExportSettings",
        classifiedSubPackages = runtimeClassifiedExportSettingsSubPackages,
        maxRootFiles = maxExportSettingsRootFiles,
        maxFileLines = maxExportSettingsFileLines,
    )

private fun checkPluginManagementPackageRatchet(root: Project, state: BoundaryState) =
    checkRuntimeDomainPackageRatchet(
        root = root,
        state = state,
        packageName = "pluginmanagement",
        label = "PluginManagement",
        classifiedSubPackages = runtimeClassifiedPluginManagementSubPackages,
        maxRootFiles = maxPluginManagementRootFiles,
        maxFileLines = maxPluginManagementFileLines,
    )

private val bootstrapClassifiedSubPackages = setOf("carrier", "contributor", "installer", "startup")

private fun checkBootstrapSubPackageBoundaries(root: Project, state: BoundaryState) {
    val bootstrapRoot = root.file("bootstrap/src/main/java/dev/turboism/bootstrap")
    if (!bootstrapRoot.isDirectory) return
    val subPackages =
        bootstrapRoot
            .listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.toSortedSet()
            .orEmpty()
    subPackages
        .filterNot { it in bootstrapClassifiedSubPackages }
        .forEach { pkg ->
            state.reject(
                "Unclassified :bootstrap sub-package dev.turboism.bootstrap.$pkg: " +
                    "classify it in gradle/module-boundaries.gradle.kts"
            )
        }
    bootstrapRoot
        .walkTopDown()
        .filter { it.isFile && it.extension == "java" }
        .forEach { file ->
            val rel = file.relativeTo(bootstrapRoot).invariantSeparatorsPath
            val ownerSubPkg = if ('/' in rel) rel.substringBefore('/') else null
            val references =
                JavaSourceScan.bootstrapPackageReferences(
                    JavaSourceScan.SourceFile(
                        "bootstrap/src/main/java/dev/turboism/bootstrap/$rel",
                        file.readLines(),
                    )
                )
            references.forEach { reference ->
                val referenced = reference.target().removePrefix("dev.turboism.bootstrap.")
                val targetSubPkg =
                    if (
                        '.' in referenced &&
                            referenced.substringBefore('.') in bootstrapClassifiedSubPackages
                    ) {
                        referenced.substringBefore('.')
                    } else {
                        null
                    }
                val violation =
                    when (ownerSubPkg) {
                        "carrier" ->
                            if (targetSubPkg != "carrier") {
                                ":bootstrap carrier sub-package is a pure leaf and must not reference dev.turboism.bootstrap.$referenced"
                            } else {
                                null
                            }
                        "startup" ->
                            if (targetSubPkg != "startup") {
                                ":bootstrap startup sub-package is a pure leaf and must not reference dev.turboism.bootstrap.$referenced"
                            } else {
                                null
                            }
                        "contributor" ->
                            if (targetSubPkg == "startup" || targetSubPkg == "carrier") {
                                ":bootstrap contributor sub-package must not reference dev.turboism.bootstrap.$referenced"
                            } else {
                                null
                            }
                        "installer" ->
                            if (targetSubPkg == "contributor" || targetSubPkg == "startup") {
                                ":bootstrap installer sub-package must not reference dev.turboism.bootstrap.$referenced"
                            } else {
                                null
                            }
                        null ->
                            if (targetSubPkg == "contributor") {
                                ":bootstrap root must discover contributors via META-INF/turboism/hooks and must not reference dev.turboism.bootstrap.$referenced"
                            } else {
                                null
                            }
                        else -> null
                    }
                if (violation != null) {
                    state.reject(
                        "bootstrap/src/main/java/dev/turboism/bootstrap/$rel:${reference.lineNumber()}: $violation"
                    )
                }
            }
        }
}

private fun checkRuntimeOptimizationSubPackageClassification(root: Project, state: BoundaryState) {
    val optRoots =
        listOf(
            root.file("runtime/src/main/java/dev/turboism/adapter/cubism/optimization"),
            root.file("runtime/src/tooling/java/dev/turboism/adapter/cubism/optimization"),
        )
    val subPackages =
        optRoots
            .filter { it.isDirectory }
            .flatMap { dir ->
                dir.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty()
            }
            .toSortedSet()
    subPackages
        .filterNot { it in runtimeClassifiedOptimizationSubPackages }
        .forEach { pkg ->
            state.reject(
                "Unclassified :runtime optimization sub-package " +
                    "dev.turboism.adapter.cubism.optimization.$pkg: " +
                    "classify it in gradle/module-boundaries.gradle.kts"
            )
        }
}

private fun checkRuntimeTopPackageClassification(root: Project, state: BoundaryState) {
    val devRoot = root.file("runtime/src/main/java/dev/turboism")
    if (!devRoot.isDirectory) {
        // Minimal fixtures build a :runtime without a source tree; there is nothing to classify.
        return
    }
    val topPackages =
        devRoot.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty().sorted()
    topPackages
        .filterNot { it in runtimeClassifiedTopPackages }
        .forEach { pkg ->
            state.reject(
                "Unclassified :runtime top-level package dev.turboism.$pkg: " +
                    "classify it in gradle/module-boundaries.gradle.kts"
            )
        }
}

private fun checkOpaqueUserFileRuntime(project: Project, state: BoundaryState) {
    val runtime = project.file("runtime/src/main/java/dev/turboism/userfile")
    if (!runtime.isDirectory) {
        return
    }
    runtime
        .walkTopDown()
        .filter { it.isFile && it.extension == "java" }
        .forEach { file ->
            checkOpaqueUserFileRuntimeSource(project, file, state)
        }
}

private fun checkOpaqueUserFileRuntimeSource(
    project: Project,
    file: java.io.File,
    state: BoundaryState,
) {
    val source = file.readText()
    val callsPredecessor =
        source.contains("dev.turboism.sdk.ui.FileChooserRequest") ||
            source.contains("dev.turboism.sdk.ui.UiHostCapabilityService") ||
            source.contains("requestFile(")
    if (callsPredecessor) {
        state.reject(
            "Opaque user-file runtime must not call the predecessor string chooser: " +
                file.relativeTo(project.projectDir)
        )
    }
}

private fun checkOpaqueUserFileSdk(project: Project, state: BoundaryState) {
    val sdkUi = project.file("sdk/src/main/java/dev/turboism/sdk/ui")
    if (!sdkUi.isDirectory) {
        return
    }
    sdkUi
        .walkTopDown()
        .filter { it.isFile && it.name.startsWith("UserFile") && it.extension == "java" }
        .forEach { file -> checkOpaqueUserFileSdkSource(project, file, state) }
}

private fun checkOpaqueUserFileSdkSource(
    project: Project,
    file: java.io.File,
    state: BoundaryState,
) {
    val source = file.readText()
    val exposesLocation =
        source.contains("java.nio.file.Path") ||
            source.contains("java.io.File") ||
            source.contains("java.net.URI")
    if (exposesLocation) {
        state.reject(
            "Opaque user-file SDK must not expose path/file/URI types: " +
                file.relativeTo(project.projectDir)
        )
    }
}

/*
 * :persistence-core owns the pure typed-config kernel. Its sources may name only its own
 * package, frozen SDK types, and the JDK value/collection/charset types it needs; the
 * compiled bytecode is checked too, because an import-only rule cannot see a fully
 * qualified reference. The allowlist is intentionally a prefix list rather than a ban:
 * a new JDK package is a reviewed contract change, not an accident.
 */
private val persistenceCoreAllowedImportPrefixes =
    listOf(
        "dev.turboism.persistence.",
        "dev.turboism.sdk.",
        "java.io.IOException",
        "java.nio.ByteBuffer",
        "java.nio.charset.",
        "java.util.",
    )

private val persistenceCoreForbiddenBinaryPrefixes =
    listOf(
        "com/live2d/",
        "java/awt/",
        "java/lang/reflect/",
        "java/net/",
        "java/nio/channels/",
        "java/nio/file/",
        "java/util/concurrent/",
        "javax/imageio/",
        "javax/swing/",
    )

private val persistenceCoreAllowedDevTurboismRoots = setOf("persistence", "sdk")

private fun checkPersistenceCoreSources(root: Project, state: BoundaryState) {
    val sourceRoot = root.file("core/persistence/src/main/java")
    if (!sourceRoot.isDirectory) {
        state.reject(
            "Persistence-core production sources are missing at " +
                sourceRoot.relativeTo(root.projectDir)
        )
        return
    }
    sourceRoot
        .walkTopDown()
        .filter { it.isFile && it.extension == "java" }
        .forEach { file ->
            val display = file.relativeTo(root.projectDir)
            file.readLines().forEachIndexed { index, line ->
                val trimmed = line.trim()
                if (!trimmed.startsWith("import ")) {
                    return@forEachIndexed
                }
                val imported =
                    trimmed.removePrefix("import ").removePrefix("static ").removeSuffix(";").trim()
                if (persistenceCoreAllowedImportPrefixes.none { imported.startsWith(it) }) {
                    state.reject(
                        "Persistence-core import rejected in $display:${index + 1}: " +
                            "the pure kernel must not name '$imported'"
                    )
                }
            }
        }
}

private fun checkPersistenceCoreBytecode(root: Project, state: BoundaryState) {
    val classesDir =
        root
            .project(":persistence-core")
            .layout
            .buildDirectory
            .dir("classes/java/main")
            .get()
            .asFile
    if (!classesDir.isDirectory) {
        state.reject(
            "Persistence-core has no compiled classes at " + classesDir.relativeTo(root.projectDir)
        )
        return
    }
    classesDir
        .walkTopDown()
        .filter { it.isFile && it.extension == "class" }
        .forEach { file ->
            val display = file.relativeTo(root.projectDir)
            val bytes = file.readBytes()
            persistenceCoreForbiddenBinaryPrefixes.forEach { prefix ->
                if (
                    PluginClassReferences.indexOfNeedle(
                        bytes,
                        prefix.toByteArray(Charsets.UTF_8),
                        0,
                    ) >= 0
                ) {
                    state.reject("Persistence-core class $display references forbidden $prefix")
                }
            }
            val binaryNeedle = "dev/turboism/".toByteArray(Charsets.UTF_8)
            var offset = PluginClassReferences.indexOfNeedle(bytes, binaryNeedle, 0)
            while (offset >= 0) {
                var end = offset + binaryNeedle.size
                while (end < bytes.size && PluginClassReferences.isBinaryNameByte(bytes[end])) {
                    end++
                }
                val segment = bytes.decodeToString(offset + binaryNeedle.size, end)
                if (segment.isNotEmpty() && segment !in persistenceCoreAllowedDevTurboismRoots) {
                    state.reject(
                        "Persistence-core class $display references forbidden package dev/turboism/$segment"
                    )
                }
                offset =
                    PluginClassReferences.indexOfNeedle(
                        bytes,
                        binaryNeedle,
                        offset + binaryNeedle.size,
                    )
            }
            val dottedNeedle = "dev.turboism.".toByteArray(Charsets.UTF_8)
            offset = PluginClassReferences.indexOfNeedle(bytes, dottedNeedle, 0)
            while (offset >= 0) {
                var end = offset + dottedNeedle.size
                while (end < bytes.size && PluginClassReferences.isBinaryNameByte(bytes[end])) {
                    end++
                }
                val segment = bytes.decodeToString(offset + dottedNeedle.size, end)
                if (segment.isNotEmpty() && segment !in persistenceCoreAllowedDevTurboismRoots) {
                    state.reject(
                        "Persistence-core class $display references forbidden package dev.turboism.$segment"
                    )
                }
                offset =
                    PluginClassReferences.indexOfNeedle(
                        bytes,
                        dottedNeedle,
                        offset + dottedNeedle.size,
                    )
            }
            // java.io is admitted only as the checked parse-failure type, never as file IO.
            val ioNeedle = "java/io/".toByteArray(Charsets.UTF_8)
            offset = PluginClassReferences.indexOfNeedle(bytes, ioNeedle, 0)
            while (offset >= 0) {
                var end = offset + ioNeedle.size
                while (end < bytes.size && PluginClassReferences.isBinaryNameByte(bytes[end])) {
                    end++
                }
                val segment = bytes.decodeToString(offset + ioNeedle.size, end)
                if (segment.isNotEmpty() && segment != "IOException") {
                    state.reject(
                        "Persistence-core class $display references forbidden java.io.$segment"
                    )
                }
                offset =
                    PluginClassReferences.indexOfNeedle(bytes, ioNeedle, offset + ioNeedle.size)
            }
        }
}

/*
 * :compatibility-policy owns the host-independent Cubism admission policy. Its sources may
 * name only its own package, frozen SDK annotation types, and the JDK value/collection
 * types the exact decision needs; compiled bytecode is checked too, because an import-only
 * rule cannot see a fully qualified reference. The allowlist is a prefix list rather than
 * a ban: a new JDK package is a reviewed contract change, not an accident.
 */
private val compatibilityPolicyAllowedImportPrefixes =
    listOf(
        "dev.turboism.compatibility.",
        "dev.turboism.sdk.",
        "java.math.BigInteger",
        "java.util.",
    )

private val compatibilityPolicyForbiddenBinaryPrefixes =
    listOf(
        "com/live2d/",
        "java/awt/",
        "java/io/",
        "java/lang/ClassLoader",
        "java/lang/reflect/",
        "java/net/",
        "java/nio/",
        "java/security/",
        "java/util/concurrent/",
        "javax/",
        "org/objectweb/asm/",
    )

private val compatibilityPolicyAllowedDevTurboismRoots = setOf("compatibility", "sdk")

private fun checkCompatibilityPolicySources(root: Project, state: BoundaryState) {
    val sourceRoot = root.file("core/compatibility-policy/src/main/java")
    if (!sourceRoot.isDirectory) {
        state.reject(
            "Compatibility-policy production sources are missing at " +
                sourceRoot.relativeTo(root.projectDir)
        )
        return
    }
    sourceRoot
        .walkTopDown()
        .filter { it.isFile && it.extension == "java" }
        .forEach { file ->
            val display = file.relativeTo(root.projectDir)
            file.readLines().forEachIndexed { index, line ->
                val trimmed = line.trim()
                if (!trimmed.startsWith("import ")) {
                    return@forEachIndexed
                }
                val imported =
                    trimmed.removePrefix("import ").removePrefix("static ").removeSuffix(";").trim()
                if (compatibilityPolicyAllowedImportPrefixes.none { imported.startsWith(it) }) {
                    state.reject(
                        "Compatibility-policy import rejected in $display:${index + 1}: " +
                            "the pure admission policy must not name '$imported'"
                    )
                }
            }
        }
}

private fun checkCompatibilityPolicyBytecode(root: Project, state: BoundaryState) {
    val classesDir =
        root
            .project(":compatibility-policy")
            .layout
            .buildDirectory
            .dir("classes/java/main")
            .get()
            .asFile
    if (!classesDir.isDirectory) {
        state.reject(
            "Compatibility-policy has no compiled classes at " +
                classesDir.relativeTo(root.projectDir)
        )
        return
    }
    classesDir
        .walkTopDown()
        .filter { it.isFile && it.extension == "class" }
        .forEach { file ->
            val display = file.relativeTo(root.projectDir)
            val bytes = file.readBytes()
            compatibilityPolicyForbiddenBinaryPrefixes.forEach { prefix ->
                if (
                    PluginClassReferences.indexOfNeedle(
                        bytes,
                        prefix.toByteArray(Charsets.UTF_8),
                        0,
                    ) >= 0
                ) {
                    state.reject("Compatibility-policy class $display references forbidden $prefix")
                }
            }
            val binaryNeedle = "dev/turboism/".toByteArray(Charsets.UTF_8)
            var offset = PluginClassReferences.indexOfNeedle(bytes, binaryNeedle, 0)
            while (offset >= 0) {
                var end = offset + binaryNeedle.size
                while (end < bytes.size && PluginClassReferences.isBinaryNameByte(bytes[end])) {
                    end++
                }
                val segment = bytes.decodeToString(offset + binaryNeedle.size, end)
                if (
                    segment.isNotEmpty() && segment !in compatibilityPolicyAllowedDevTurboismRoots
                ) {
                    state.reject(
                        "Compatibility-policy class $display references forbidden package dev/turboism/$segment"
                    )
                }
                offset =
                    PluginClassReferences.indexOfNeedle(
                        bytes,
                        binaryNeedle,
                        offset + binaryNeedle.size,
                    )
            }
            val dottedNeedle = "dev.turboism.".toByteArray(Charsets.UTF_8)
            offset = PluginClassReferences.indexOfNeedle(bytes, dottedNeedle, 0)
            while (offset >= 0) {
                var end = offset + dottedNeedle.size
                while (end < bytes.size && PluginClassReferences.isBinaryNameByte(bytes[end])) {
                    end++
                }
                val segment = bytes.decodeToString(offset + dottedNeedle.size, end)
                if (
                    segment.isNotEmpty() && segment !in compatibilityPolicyAllowedDevTurboismRoots
                ) {
                    state.reject(
                        "Compatibility-policy class $display references forbidden package dev.turboism.$segment"
                    )
                }
                offset =
                    PluginClassReferences.indexOfNeedle(
                        bytes,
                        dottedNeedle,
                        offset + dottedNeedle.size,
                    )
            }
        }
}

/*
 * checkPluginBoundaries is the compiled-artifact half of the plugin boundary.
 * checkModuleBoundaries scans sources and declared dependency paths; this gate
 * scans the bytecode every plugin actually ships, so copied or generated
 * classes cannot carry runtime/internal/Cubism references past the source
 * rules. Plugins are external consumers: only the JDK, dev.turboism.sdk.*,
 * the plugin's own dev.turboism.plugin.* classes, and com.sun.* JDK surfaces
 * are admissible.
 */
private val pluginBoundaryAllowedRoots =
    setOf(
        "sdk", // the public API module
        "plugin", // the plugin's own dev.turboism.plugin.* classes
    )

private val pluginBoundaryProjects = rootProject.subprojects.filter { isDeployablePlugin(it.path) }

/**
 * Per-plugin boundary extras, kept as data inside this single mechanism the same way
 * [runtimePackageWaivers] records accepted layering debt. The selection-brush entry is the former
 * verifySdkOnlyProduction/verifySelectionBrushJar gate: a Preview-SDK canvas plugin that must stay
 * free of AWT/Swing, reflection, and runtime internals, plus its packaged-resource JAR contract.
 */
private class PluginBoundaryExtras(
    val forbiddenSourceTokens: List<String> = emptyList(),
    val contractTaskNames: List<String> = emptyList(),
    val allowedBinaryRoots: Set<String> = pluginBoundaryAllowedRoots,
)

private val pluginBoundaryExtras =
    mapOf(
        ":plugins:selection-brush" to
            PluginBoundaryExtras(
                forbiddenSourceTokens =
                    listOf(
                        "java.awt",
                        "javax.swing",
                        "java.lang.reflect",
                        "dev.turboism.runtime",
                        "dev.turboism.mapping",
                        "VerifiedMemberResolver",
                        "ClassLoader",
                        "getDeclared",
                    ),
                contractTaskNames = listOf("verifySelectionBrushJar"),
            ),
        ":plugins:geometric-mesh-layout" to
            PluginBoundaryExtras(
                // The plugin owns its configuration dialog as a plain JDK Swing window (the same
                // plugin-owned-window exception TurboismWindowFactory documents), so AWT/Swing are
                // admitted here. Everything below that could reach runtime internals or the host
                // canvas stays forbidden: the canvas overlay itself is runtime-painted data.
                forbiddenSourceTokens =
                    listOf(
                        "java.lang.reflect",
                        "dev.turboism.runtime",
                        "dev.turboism.mapping",
                        "VerifiedMemberResolver",
                        "ClassLoader",
                        "getDeclared",
                    ),
                contractTaskNames = listOf("verifyGeometricMeshLayoutJar"),
            ),
    )

tasks.register("checkPluginBoundaries") {
    group = "verification"
    description =
        "Verifies every first-party plugin ships SDK-only production bytecode: " +
            "declared dependencies, forbidden class-reference prefixes, and per-plugin source rules."
    dependsOn(pluginBoundaryProjects.map { "${it.path}:classes" })
    dependsOn(
        pluginBoundaryExtras.flatMap { (path, extras) ->
            extras.contractTaskNames.map { "$path:$it" }
        }
    )
    inputs.file("gradle/module-boundaries.gradle.kts")
    inputs.file("settings.gradle.kts")
    inputs.file("build.gradle.kts")
    // The forbidden dotted roots are derived from the :runtime top-level package listing,
    // so the directory entries themselves are an input of this gate.
    inputs.files(fileTree("runtime/src/main/java/dev/turboism") { include("*/") })
    pluginBoundaryProjects.forEach { plugin ->
        inputs.file(plugin.file("build.gradle.kts"))
        inputs.files(
            fileTree(plugin.layout.buildDirectory.dir("classes/java/main")) {
                include("**/*.class")
            }
        )
        configuredMainJavaSrcDirs(plugin).forEach { dir ->
            inputs.files(fileTree(dir) { include("**/*.java") })
        }
    }
    doLast {
        checkPluginBoundaries(rootProject, pluginBoundaryProjects)
    }
    VerificationStamps.apply(this)
}

/**
 * Sub-package direction rule inside a first-party plugin, mirroring [RuntimeSubPackageRule].
 * Violations are fail-closed: known debt stays explicit in [pluginSubPackageWaivers] and stale
 * waivers fail [checkPluginBoundaries] once the waived import is removed.
 */
private class PluginSubPackageRule(
    val sourcePrefix: String,
    val forbiddenPrefixes: Set<String>,
    val message: String,
    val excludedSourcePrefixes: Set<String> = emptySet(),
    val allowedTargetPrefixes: Set<String> = emptySet(),
) {
    val sourceDotted: String = sourcePrefix.replace('/', '.')
    val forbiddenPrefixPairs: List<Pair<String, String>> = forbiddenPrefixes.map {
        it to it.replace('/', '.')
    }
    val allowedTargetDotted: List<String> = allowedTargetPrefixes.map { it.replace('/', '.') }
}

private class PluginSubPackageSpec(
    val rootPackage: String,
    val allowedRootFiles: Set<String>,
    val classifiedSubPackages: Set<String>,
    val rules: List<PluginSubPackageRule>,
) {
    val rootPackageSlash: String = rootPackage.replace('.', '/')
    val rootPackageDotPrefix: String = "$rootPackage."
}

private val pluginSubPackageSpecs: Map<String, PluginSubPackageSpec> =
    mapOf(
        ":plugins:mcp" to
            PluginSubPackageSpec(
                rootPackage = "dev.turboism.plugin.mcp",
                allowedRootFiles = setOf("McpPlugin.java", "TurboismMcpBridge.java"),
                classifiedSubPackages =
                    setOf("support", "geometry", "vts", "transport", "domain", "ui"),
                rules =
                    listOf(
                        PluginSubPackageRule(
                            "support/",
                            setOf("geometry/", "vts/", "transport/", "domain/", "ui/"),
                            "mcp.support must stay a leaf package without importing upper MCP sub-packages",
                        ),
                        PluginSubPackageRule(
                            "geometry/",
                            setOf("vts/", "domain/", "transport/", "ui/"),
                            "mcp.geometry must stay pure computation without importing vts, domain, transport, or ui",
                        ),
                        PluginSubPackageRule(
                            "vts/",
                            setOf("domain/", "ui/"),
                            "mcp.vts must not import domain or ui",
                        ),
                        PluginSubPackageRule(
                            "transport/",
                            setOf("ui/", "domain/", "vts/"),
                            "mcp.transport must not import ui, vts, or concrete domain write implementations",
                        ),
                        PluginSubPackageRule(
                            "domain/",
                            setOf("ui/"),
                            "mcp.domain must not import ui",
                        ),
                        PluginSubPackageRule(
                            "domain/common/",
                            setOf("domain/"),
                            "mcp.domain.common must stay a leaf shared infrastructure package without importing other domain sub-packages",
                        ),
                        PluginSubPackageRule(
                            "domain/keyform/",
                            setOf("domain/"),
                            "mcp.domain.keyform may only reference domain.common",
                            allowedTargetPrefixes = setOf("domain/common/"),
                        ),
                        PluginSubPackageRule(
                            "domain/visual/",
                            setOf("domain/"),
                            "mcp.domain.visual may only reference domain.common",
                            allowedTargetPrefixes = setOf("domain/common/"),
                        ),
                        PluginSubPackageRule(
                            "domain/mesh/",
                            setOf("domain/"),
                            "mcp.domain.mesh may only reference domain.common and domain.keyform",
                            allowedTargetPrefixes = setOf("domain/common/", "domain/keyform/"),
                        ),
                        PluginSubPackageRule(
                            "domain/session/",
                            setOf("domain/"),
                            "mcp.domain.session may only reference domain.common and domain.mesh",
                            allowedTargetPrefixes = setOf("domain/common/", "domain/mesh/"),
                        ),
                        PluginSubPackageRule(
                            "domain/validation/",
                            setOf("domain/"),
                            "mcp.domain.validation may only reference domain.common and domain.session",
                            allowedTargetPrefixes = setOf("domain/common/", "domain/session/"),
                        ),
                        PluginSubPackageRule(
                            "domain/animation/",
                            setOf("domain/"),
                            "mcp.domain.animation may only reference domain.common, domain.mesh, domain.session, and domain.visual",
                            allowedTargetPrefixes =
                                setOf(
                                    "domain/common/",
                                    "domain/mesh/",
                                    "domain/session/",
                                    "domain/visual/",
                                ),
                        ),
                    ),
            ),
        ":plugins:acp" to
            PluginSubPackageSpec(
                rootPackage = "dev.turboism.plugin.acp",
                allowedRootFiles = setOf("TurboismAcpPlugin.java"),
                classifiedSubPackages = setOf("support", "protocol", "session", "ui"),
                rules =
                    listOf(
                        PluginSubPackageRule(
                            "support/",
                            setOf("protocol/", "session/", "ui/"),
                            "acp.support must stay a leaf package without importing upper ACP sub-packages",
                        ),
                        PluginSubPackageRule(
                            "protocol/",
                            setOf("session/", "ui/"),
                            "acp.protocol must not import session or ui",
                        ),
                        PluginSubPackageRule(
                            "session/",
                            setOf("ui/"),
                            "acp.session must not import ui",
                        ),
                    ),
            ),
        ":plugins:atlas-dalsoo-polygon" to
            PluginSubPackageSpec(
                rootPackage = "dev.turboism.plugin.atlasdalsoo",
                allowedRootFiles =
                    setOf(
                        "PolygonLayoutSettingsBinding.java",
                        "TextureAtlasDalsooPlugin.java",
                        "TextureAtlasPolygonAutoLayoutService.java",
                    ),
                classifiedSubPackages = setOf("dalsoo", "layout"),
                rules =
                    listOf(
                        PluginSubPackageRule(
                            "dalsoo/",
                            setOf("layout/"),
                            "atlasdalsoo.dalsoo must stay pure packing geometry without importing layout",
                        )
                    ),
            ),
        ":plugins:clipmask-viewer" to
            PluginSubPackageSpec(
                rootPackage = "dev.turboism.plugin.clipmaskviewer",
                allowedRootFiles = setOf("ClipMaskViewerPlugin.java"),
                classifiedSubPackages = setOf("domain", "ui"),
                rules =
                    listOf(
                        PluginSubPackageRule(
                            "domain/",
                            setOf("ui/"),
                            "clipmaskviewer.domain must not import ui",
                        )
                    ),
            ),
        ":plugins:parameter-sync" to
            PluginSubPackageSpec(
                rootPackage = "dev.turboism.plugin.parametersync",
                allowedRootFiles = setOf("ParameterSyncPlugin.java"),
                classifiedSubPackages = setOf("domain", "service", "ui"),
                rules =
                    listOf(
                        PluginSubPackageRule(
                            "domain/",
                            setOf("service/", "ui/"),
                            "parametersync.domain must stay a leaf package without importing service or ui",
                        ),
                        PluginSubPackageRule(
                            "service/",
                            setOf("ui/"),
                            "parametersync.service must not import ui",
                        ),
                    ),
            ),
        ":plugins:turbo-mesh" to
            PluginSubPackageSpec(
                rootPackage = "dev.turboism.plugin.turbomesh",
                allowedRootFiles = setOf("TurboMeshPlacement.java", "TurboMeshPlugin.java"),
                classifiedSubPackages = setOf("algorithm", "domain"),
                rules =
                    listOf(
                        PluginSubPackageRule(
                            "domain/",
                            setOf("algorithm/"),
                            "turbomesh.domain must not import algorithm",
                        ),
                        PluginSubPackageRule(
                            "domain/model/",
                            setOf("domain/", "algorithm/"),
                            "turbomesh.domain.model must stay a leaf model package",
                        ),
                        PluginSubPackageRule(
                            "domain/features/",
                            setOf("domain/", "algorithm/"),
                            "turbomesh.domain.features may only reference domain.model",
                            allowedTargetPrefixes = setOf("domain/model/"),
                        ),
                        PluginSubPackageRule(
                            "domain/constraints/",
                            setOf("domain/", "algorithm/"),
                            "turbomesh.domain.constraints may only reference domain.model and domain.features",
                            allowedTargetPrefixes = setOf("domain/model/", "domain/features/"),
                        ),
                        PluginSubPackageRule(
                            "domain/regions/",
                            setOf("domain/", "algorithm/"),
                            "turbomesh.domain.regions may only reference domain.model and domain.features",
                            allowedTargetPrefixes = setOf("domain/model/", "domain/features/"),
                        ),
                        PluginSubPackageRule(
                            "domain/sampler/",
                            setOf("domain/", "algorithm/"),
                            "turbomesh.domain.sampler may only reference domain.model and domain.features",
                            allowedTargetPrefixes = setOf("domain/model/", "domain/features/"),
                        ),
                    ),
            ),
    )

/**
 * Accepted intra-plugin sub-package layering debt, keyed by plugin project path and file path
 * relative to the plugin's root package directory. Every entry is ratcheted by
 * [checkPluginSubPackageWaivers]: removing the waived import fails [checkPluginBoundaries] until
 * the waiver entry is deleted too.
 */
private val pluginSubPackageWaivers: Map<String, Map<String, Set<String>>> = emptyMap()

private val pluginPackageDeclarationPattern = Regex("^\\s*package\\s+([\\w.]+)\\s*;")

private val mcpDomainClassifiedSubPackages =
    setOf("animation", "common", "keyform", "mesh", "session", "validation", "visual")
private val mcpDomainAllowedRootFiles =
    setOf("McpEventBusBridge.java", "McpServerLauncher.java", "package-info.java")
private val maxMcpDomainRootFiles = 3
private val maxMcpDomainRootFileLines = 1500
private val maxMcpDomainSubPackageFileLines = 2970
private val maxMcpGeometryFileLines = 1850
private val maxMcpOtherSubPackageFileLines = 1850

private fun checkMcpDomainAndLineRatchets(root: Project, state: BoundaryState) {
    val mcpRoot = root.file("plugins/mcp/src/main/java/dev/turboism/plugin/mcp")
    if (!mcpRoot.isDirectory) return
    val domainRoot = java.io.File(mcpRoot, "domain")
    if (domainRoot.isDirectory) {
        domainRoot
            .listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.sorted()
            ?.filterNot { it in mcpDomainClassifiedSubPackages }
            ?.forEach { subPkg ->
                state.reject(
                    "Unclassified :plugins:mcp domain sub-package dev.turboism.plugin.mcp.domain.$subPkg: " +
                        "classify it in mcpDomainClassifiedSubPackages and pluginSubPackageSpecs inside " +
                        "gradle/module-boundaries.gradle.kts"
                )
            }
        val directDomainJavaFiles =
            domainRoot
                .listFiles()
                ?.filter { it.isFile && it.extension == "java" }
                ?.sortedBy { it.name }
                .orEmpty()
        if (directDomainJavaFiles.size > maxMcpDomainRootFiles) {
            state.reject(
                "MCP domain root package file-count ratchet exceeded: " +
                    "plugins/mcp/src/main/java/dev/turboism/plugin/mcp/domain contains " +
                    "${directDomainJavaFiles.size} direct .java files (limit: $maxMcpDomainRootFiles); " +
                    "place new domain classes in a classified domain/<subpkg> sub-package " +
                    "(${mcpDomainClassifiedSubPackages.sorted().joinToString(", ")})"
            )
        }
        directDomainJavaFiles.forEach { file ->
            if (file.name !in mcpDomainAllowedRootFiles) {
                state.reject(
                    "MCP domain root package backflow violation: " +
                        "plugins/mcp/src/main/java/dev/turboism/plugin/mcp/domain/${file.name} is not an allowed " +
                        "root assembly file; move it into a classified domain/<subpkg> sub-package " +
                        "(${mcpDomainClassifiedSubPackages.sorted().joinToString(", ")})"
                )
            }
            val lineCount = file.readLines().size
            if (lineCount > maxMcpDomainRootFileLines) {
                state.reject(
                    "MCP domain root line-count ratchet exceeded: " +
                        "plugins/mcp/src/main/java/dev/turboism/plugin/mcp/domain/${file.name} has " +
                        "$lineCount lines (limit: $maxMcpDomainRootFileLines); " +
                        "decompose collaborators instead of growing root assembly files"
                )
            }
        }
    }
    mcpRoot
        .walkTopDown()
        .filter { it.isFile && it.extension == "java" }
        .sortedBy { it.relativeTo(mcpRoot).invariantSeparatorsPath }
        .forEach { file ->
            val relPath = file.relativeTo(mcpRoot).invariantSeparatorsPath
            if (relPath.startsWith("domain/") && relPath.count { it == '/' } == 1) {
                return@forEach
            }
            val lineCount = file.readLines().size
            val limit =
                when {
                    relPath.startsWith("domain/") -> maxMcpDomainSubPackageFileLines
                    relPath.startsWith("geometry/") -> maxMcpGeometryFileLines
                    else -> maxMcpOtherSubPackageFileLines
                }
            if (lineCount > limit) {
                state.reject(
                    "MCP sub-package line-count ratchet exceeded: " +
                        "plugins/mcp/src/main/java/dev/turboism/plugin/mcp/$relPath has " +
                        "$lineCount lines (limit: $limit); " +
                        "decompose monoliths into cohesive collaborators instead of exceeding the line ceiling"
                )
            }
        }
}

private fun checkPluginBoundaries(root: Project, plugins: List<Project>) {
    val state = BoundaryState(root.logger)
    plugins.forEach { plugin ->
        checkPluginDependencyScopes(plugin, state)
        checkPluginBytecodeReferences(root, plugin, state)
        checkPluginForbiddenSourceTokens(root, plugin, state)
        checkPluginSubPackageBoundaries(root, plugin, state)
        if (plugin.path == ":plugins:mcp") {
            checkMcpDomainAndLineRatchets(root, state)
        }
    }
    checkPluginSubPackageWaivers(root, state)
    if (state.failed) {
        throw GradleException("Plugin boundary checks failed.")
    }
    root.logger.lifecycle("Plugin boundary checks passed for ${plugins.size} plugins.")
}

private fun checkPluginSubPackageBoundaries(root: Project, plugin: Project, state: BoundaryState) {
    val srcDirs = configuredMainJavaSrcDirs(plugin)
    checkPluginPackageAcyclicity(root, plugin, srcDirs, state)
    val spec = pluginSubPackageSpecs[plugin.path] ?: return
    val pluginWaivers = pluginSubPackageWaivers[plugin.path].orEmpty()
    srcDirs.forEach { srcDir ->
        val pkgRoot = java.io.File(srcDir, spec.rootPackageSlash)
        if (!pkgRoot.isDirectory) {
            return@forEach
        }
        // Exhaustive sub-package classification: reject any unclassified immediate sub-package.
        pkgRoot
            .listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.sorted()
            ?.filterNot { it in spec.classifiedSubPackages }
            ?.forEach { subPkg ->
                state.reject(
                    "Unclassified ${plugin.path} sub-package ${spec.rootPackage}.$subPkg: " +
                        "classify it in pluginSubPackageSpecs inside gradle/module-boundaries.gradle.kts"
                )
            }
        // Root-package anti-backflow + sub-package direction enforcement.
        pkgRoot
            .walkTopDown()
            .filter { it.isFile && it.name.endsWith(".java") }
            .sortedBy { it.path }
            .forEach { file ->
                val relative = file.relativeTo(pkgRoot).path.replace('\\', '/')
                state.recordPluginFile(plugin.path, relative)
                if ('/' !in relative) {
                    if (relative !in spec.allowedRootFiles) {
                        state.reject(
                            "Plugin root-package backflow violation in ${plugin.path} (${spec.rootPackage}/$relative): " +
                                "non-entrypoint production classes must live in a classified sub-package " +
                                "(${spec.classifiedSubPackages.sorted().joinToString(", ")})"
                        )
                    }
                    return@forEach
                }
                val applicableRules =
                    spec.rules.filter { rule ->
                        relative.startsWith(rule.sourcePrefix) &&
                            rule.excludedSourcePrefixes.none { relative.startsWith(it) }
                    }
                if (applicableRules.isEmpty()) {
                    return@forEach
                }
                val source =
                    JavaSourceScan.SourceFile(
                        file.relativeTo(root.projectDir).path.replace('\\', '/'),
                        file.readLines(),
                    )
                val pluginRefs =
                    JavaSourceScan.runtimePackageReferences(source).mapNotNull { ref ->
                        if (ref.target().startsWith(spec.rootPackageDotPrefix)) {
                            ref.lineNumber() to ref.target().removePrefix(spec.rootPackageDotPrefix)
                        } else {
                            null
                        }
                    }
                if (pluginRefs.isEmpty()) {
                    return@forEach
                }
                val waivedPrefixes = pluginWaivers[relative].orEmpty()
                applicableRules.forEach { rule ->
                    pluginRefs.forEach refs@{ (lineNumber, referenced) ->
                        val (forbiddenSlash, forbiddenDotted) =
                            rule.forbiddenPrefixPairs.firstOrNull { (_, dotted) ->
                                referenced.startsWith(dotted)
                            } ?: return@refs
                        val allowedByTarget =
                            rule.allowedTargetDotted.any { referenced.startsWith(it) }
                        val allowedBySelf =
                            rule.sourcePrefix.startsWith(forbiddenSlash) &&
                                referenced.startsWith(rule.sourceDotted)
                        if (allowedByTarget || allowedBySelf) {
                            return@refs
                        }
                        if (forbiddenSlash in waivedPrefixes) {
                            state.recordPluginSubPackageWaiverHit(
                                plugin.path,
                                relative,
                                forbiddenSlash,
                            )
                            return@refs
                        }
                        state.reject(
                            "Plugin sub-package violation in ${plugin.path} (${spec.rootPackage}/$relative:$lineNumber): " +
                                "${rule.sourcePrefix} must not reference ${spec.rootPackage}.$forbiddenDotted " +
                                "(${rule.message}); add a pluginSubPackageWaivers entry only for a documented debt"
                        )
                    }
                }
            }
    }
}

private fun checkPluginPackageAcyclicity(
    root: Project,
    plugin: Project,
    srcDirs: List<java.io.File>,
    state: BoundaryState,
) {
    val filesByPackage = linkedMapOf<String, MutableList<JavaSourceScan.SourceFile>>()
    srcDirs
        .filter { it.isDirectory }
        .forEach { srcDir ->
            srcDir
                .walkTopDown()
                .filter { it.isFile && it.name.endsWith(".java") }
                .sortedBy { it.path }
                .forEach { file ->
                    val lines = file.readLines()
                    val declaredPackage =
                        lines.firstNotNullOfOrNull { line ->
                            pluginPackageDeclarationPattern.find(line)?.groupValues?.get(1)
                        } ?: return@forEach
                    val source =
                        JavaSourceScan.SourceFile(
                            file.relativeTo(root.projectDir).path.replace('\\', '/'),
                            lines,
                        )
                    filesByPackage.getOrPut(declaredPackage) { mutableListOf() }.add(source)
                }
        }
    if (filesByPackage.size <= 1) {
        return
    }
    val declaredPackages = filesByPackage.keys
    val adjacency = linkedMapOf<String, MutableSet<String>>()
    declaredPackages.sorted().forEach { pkg -> adjacency[pkg] = linkedSetOf() }

    fun resolveDeclaredPackage(target: String): String? {
        val parts = target.split('.')
        for (len in parts.size downTo 1) {
            val candidate = parts.subList(0, len).joinToString(".")
            if (candidate in declaredPackages) {
                return candidate
            }
        }
        return null
    }

    filesByPackage.forEach { (sourcePackage, sources) ->
        val targets = adjacency.getValue(sourcePackage)
        sources.forEach { source ->
            JavaSourceScan.runtimePackageReferences(source).forEach { ref ->
                val targetPackage = resolveDeclaredPackage(ref.target())
                if (targetPackage != null && targetPackage != sourcePackage) {
                    targets.add(targetPackage)
                }
            }
        }
    }

    // Tarjan's strongly connected components algorithm (deterministic sorted traversal).
    var nextIndex = 0
    val indices = mutableMapOf<String, Int>()
    val lowLink = mutableMapOf<String, Int>()
    val onStack = mutableSetOf<String>()
    val stack = ArrayDeque<String>()
    val cycles = mutableListOf<List<String>>()

    fun strongConnect(node: String) {
        indices[node] = nextIndex
        lowLink[node] = nextIndex
        nextIndex++
        stack.addLast(node)
        onStack.add(node)

        adjacency[node].orEmpty().sorted().forEach { neighbor ->
            if (neighbor !in indices) {
                strongConnect(neighbor)
                lowLink[node] = minOf(lowLink.getValue(node), lowLink.getValue(neighbor))
            } else if (neighbor in onStack) {
                lowLink[node] = minOf(lowLink.getValue(node), indices.getValue(neighbor))
            }
        }

        if (lowLink.getValue(node) == indices.getValue(node)) {
            val component = mutableListOf<String>()
            while (true) {
                val member = stack.removeLast()
                onStack.remove(member)
                component.add(member)
                if (member == node) {
                    break
                }
            }
            if (component.size > 1) {
                cycles.add(component.sorted())
            }
        }
    }

    declaredPackages.sorted().forEach { pkg ->
        if (pkg !in indices) {
            strongConnect(pkg)
        }
    }

    cycles
        .sortedWith(compareByDescending<List<String>> { it.size }.thenBy { it.joinToString(",") })
        .forEach { cycle ->
            state.reject(
                "Plugin package cycle detected in ${plugin.path}: " +
                    cycle.joinToString(" <-> ") +
                    " (all multi-package plugins must maintain an acyclic package graph)"
            )
        }
}

private fun checkPluginSubPackageWaivers(root: Project, state: BoundaryState) {
    val enforceMissingFiles = root.name == "turboism-root"
    pluginSubPackageWaivers.forEach { (pluginPath, fileWaivers) ->
        val seenFiles = state.seenPluginFiles[pluginPath].orEmpty()
        val hitMap = state.hitPluginSubPackageWaivers[pluginPath].orEmpty()
        fileWaivers.forEach { (relative, waivedPrefixes) ->
            if (relative !in seenFiles) {
                if (enforceMissingFiles) {
                    state.reject(
                        "Stale pluginSubPackageWaivers entry for $pluginPath ($relative): " +
                            "file no longer exists; remove the waiver entry"
                    )
                }
                return@forEach
            }
            val hits = hitMap[relative].orEmpty()
            waivedPrefixes
                .filterNot { it in hits }
                .sorted()
                .forEach { prefix ->
                    state.reject(
                        "Stale pluginSubPackageWaivers entry for $pluginPath ($relative -> $prefix): " +
                            "import no longer violates any sub-package rule; remove the waiver entry"
                    )
                }
        }
    }
}

/*
 * Declared-scope precision on top of checkModuleBoundaries: :sdk is compileOnly,
 * :event-processor is annotationProcessor, and no other project or external dependency may
 * appear in any production configuration except [pluginExternalComponents]. An
 * implementation-scoped :sdk would embed the shared SDK identity into the plugin archive and
 * break the single-typeidentity contract the bootstrap layer depends on.
 */
private val pluginDependencyScopes =
    mapOf(
        "compileOnly" to setOf(":sdk"),
        "annotationProcessor" to setOf(":event-processor"),
    )

private fun checkPluginDependencyScopes(plugin: Project, state: BoundaryState) {
    plugin.configurations
        .filter { it.name in productionDependencyConfigurations }
        .forEach { configuration ->
            configuration.dependencies.forEach { dependency ->
                if (dependency is ProjectDependency) {
                    val path = dependency.dependencyProject.path
                    val admittedSharedLibrary =
                        configuration.name == "pluginShared" && isSharedPluginLibrary(path)
                    if (
                        !admittedSharedLibrary &&
                            path !in pluginDependencyScopes[configuration.name].orEmpty()
                    ) {
                        state.reject(
                            "Plugin ${plugin.path} may not depend on $path from " +
                                "${configuration.name}; plugins take :sdk as compileOnly, " +
                                ":event-processor as annotationProcessor, and :plugins:shared:* as pluginShared"
                        )
                    }
                } else if (
                    externalComponentIdentity(dependency) !in
                        admittedPluginExternalComponents(plugin)
                ) {
                    state.reject(
                        "Plugin ${plugin.path} may not declare non-project dependency " +
                            "${dependencyIdentity(dependency)} in ${configuration.name}"
                    )
                }
            }
        }
}

/*
 * Dotted `dev.turboism.` occurrences are string payloads — Class.forName targets,
 * config-key namespaces like `dev.turboism.texture-atlas.*`, event ids. Unlike
 * binary names they may be kebab-case keys, so the dotted scan denies the actual
 * runtime/internal package roots instead of whitelisting. New runtime packages
 * are picked up automatically from the :runtime source tree.
 */
private val pluginBoundaryForbiddenDottedExtras =
    setOf(
        "internal", // :core-contract management contracts
        "persistence", // :persistence-core typed-config kernel
        "compatibility", // :compatibility-policy Cubism admission policy
        "bootstrap", // java-agent entrypoint surface
        "eventprocessor", // annotation-processor implementation
        "graalhost", // native-image host surface
    )

private fun pluginBoundaryForbiddenDottedRoots(root: Project): Set<String> {
    val runtimeRoot = root.file("runtime/src/main/java/dev/turboism")
    val runtimePackages =
        runtimeRoot.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty()
    return runtimePackages.toSet() + pluginBoundaryForbiddenDottedExtras
}

private fun checkPluginBytecodeReferences(root: Project, plugin: Project, state: BoundaryState) {
    val classesDir = plugin.layout.buildDirectory.dir("classes/java/main").get().asFile
    if (!classesDir.isDirectory) {
        state.reject(
            "Plugin ${plugin.path} has no compiled classes at ${classesDir.relativeTo(root.projectDir)}"
        )
        return
    }
    val forbiddenDottedRoots = pluginBoundaryForbiddenDottedRoots(root)
    val allowedRoots =
        pluginBoundaryExtras[plugin.path]?.allowedBinaryRoots ?: pluginBoundaryAllowedRoots
    classesDir
        .walkTopDown()
        .filter { it.isFile && it.extension == "class" }
        .forEach { classFile ->
            PluginClassReferences.scan(
                    classFile.relativeTo(root.projectDir).toString(),
                    classFile.readBytes(),
                    forbiddenDottedRoots,
                    allowedRoots,
                )
                .forEach(state::reject)
        }
}

private fun checkPluginForbiddenSourceTokens(root: Project, plugin: Project, state: BoundaryState) {
    val extras = pluginBoundaryExtras[plugin.path] ?: return
    val ruleFamily = "plugin-forbidden-tokens:${plugin.path}"
    configuredMainJavaSrcDirs(plugin)
        .map { it.canonicalFile }
        .distinct()
        .forEach sourceRoots@{ sourceRoot ->
            if (!sourceRoot.isDirectory) return@sourceRoots
            sourceRoot
                .walkTopDown()
                .filter { it.isFile && it.extension == "java" }
                .forEach files@{ source ->
                    if (!state.claimFile(ruleFamily, source)) {
                        return@files
                    }
                    val text = source.readText()
                    extras.forbiddenSourceTokens.forEach { token ->
                        if (token in text) {
                            state.reject(
                                "${source.relativeTo(root.projectDir)}: forbidden production token $token"
                            )
                        }
                    }
                }
        }
}

/*
 * checkPluginPermissionAudit closes the manifest-as-audit trail (ARCHITECTURE §8:
 * plugin isolation is not a sandbox). Bytecode constant-pool member references to
 * JDK risk-boundary APIs — network transport, filesystem writes/reads, process
 * spawning — must be backed by the matching turboism.* permission id declared in
 * the plugin manifest. The rules, the constant-pool reader and the message
 * vocabulary live in buildSrc (PluginPermissionAudit, tested over the same
 * fixtures); this script owns the walk, the manifest read, the logging and the
 * single failure. A rule hit accumulates; an unparseable class file aborts the
 * audit rather than contributing zero references to it.
 */

/**
 * Audited plugins whose bytecode trips a rule for a documented reason; the entry replaces a
 * manifest declaration only when the boundary is provably delegated (e.g. a handle issued by an SDK
 * service). Empty by design.
 */
private val pluginPermissionAuditWaivers = mapOf<String, Map<String, String>>()

tasks.register("checkPluginPermissionAudit") {
    group = "verification"
    description =
        "Cross-checks plugin bytecode JDK risk-boundary calls against manifest permission ids."
    dependsOn(pluginBoundaryProjects.map { "${it.path}:classes" })
    inputs.file("gradle/module-boundaries.gradle.kts")
    inputs.file("settings.gradle.kts")
    pluginBoundaryProjects.forEach { plugin ->
        inputs.files(
            fileTree(plugin.layout.buildDirectory.dir("classes/java/main")) {
                include("**/*.class")
            }
        )
        inputs.file(plugin.file("src/main/resources/META-INF/turboism/plugin.json"))
    }
    doLast {
        checkPluginPermissionAudit(rootProject, pluginBoundaryProjects)
    }
    VerificationStamps.apply(this)
}

private fun checkPluginPermissionAudit(root: Project, plugins: List<Project>) {
    val state = BoundaryState(root.logger)
    val vocabulary = PermissionVocabulary.read(root.projectDir.toPath())
    val unexported = PluginPermissionAudit.boundaryPermissions() - vocabulary.toSet()
    if (unexported.isNotEmpty()) {
        state.reject(
            "Plugin permission audit rules name ids the SDK vocabulary does not export: $unexported"
        )
    }
    plugins.forEach { plugin ->
        val descriptor = plugin.file("src/main/resources/META-INF/turboism/plugin.json")
        val declared = PluginPermissionAudit.declaredPermissionIds(descriptor.readText())
        val classesDir = plugin.layout.buildDirectory.dir("classes/java/main").get().asFile
        if (!classesDir.isDirectory) {
            state.reject(
                "Plugin ${plugin.path} has no compiled classes at ${classesDir.relativeTo(root.projectDir)}"
            )
            return@forEach
        }
        val waivers = pluginPermissionAuditWaivers[plugin.path].orEmpty()
        val classes =
            classesDir
                .walkTopDown()
                .filter { it.isFile && it.extension == "class" }
                .map { classFile ->
                    PluginPermissionAudit.ClassFile(
                        classFile.relativeTo(root.projectDir).toString(),
                        classFile.readBytes(),
                    )
                }
                .toList()
        PluginPermissionAudit.audit(plugin.path, classes, declared, waivers).forEach(state::reject)
    }
    if (state.failed) {
        throw GradleException("Plugin permission audit failed.")
    }
    root.logger.lifecycle("Plugin permission audit passed for ${plugins.size} plugins.")
}
