package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.transport.McpPromptProvider;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** User-controlled MCP workflow prompts. */
public final class McpPromptCatalog implements McpPromptProvider {

    /** Prompt definition for prompt. */
    public record Prompt(
            String name, String title, String description, List<Map<String, Object>> arguments, String text) {
        /**
         * Creates a new {@link Prompt} instance.
         *
         * @param name name
         * @param title title
         * @param description description
         * @param arguments arguments
         * @param text text
         */
        public Prompt {
            name = requireText(name, "name");
            title = requireText(title, "title");
            description = requireText(description, "description");
            arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
            text = requireText(text, "text");
        }

        Map<String, Object> definition() {
            return linked(
                    entry("name", name),
                    entry("title", title),
                    entry("description", description),
                    entry("arguments", arguments));
        }

        Map<String, Object> render(final Map<String, Object> values) {
            if (!values.isEmpty()) {
                throw new IllegalArgumentException(name + " does not accept arguments");
            }
            return linked(
                    entry("description", description),
                    entry(
                            "messages",
                            List.of(linked(
                                    entry("role", "user"),
                                    entry("content", linked(entry("type", "text"), entry("text", text)))))));
        }
    }

    private static final String PLUGIN_DOCS_OVERVIEW = "https://turboism.dev/docs/en/build-a-plugin/overview";
    private static final String PLUGIN_DOCS_LLM_CONTEXT =
            "https://turboism.dev/docs/en/build-a-plugin/llm-coding-context";
    private static final String PLUGIN_DOCS_QUICK_START = "https://turboism.dev/docs/en/build-a-plugin/quick-start";
    private static final String PLUGIN_DOCS_SDK_API = "https://turboism.dev/docs/en/reference/sdk-api";
    private static final String PLUGIN_TEMPLATE = "https://github.com/turboism/turboism-plugin-template";
    private static final String PYTHON_PLUGIN_TEMPLATE = "https://github.com/turboism/turboism-python-plugin-template";
    private static final String PLUGIN_SDK_SOURCE = "https://github.com/turboism/Turboism/tree/main/sdk";
    private static final String PLUGIN_SUBMIT_URL = "https://turboism.dev/plugins/submit";

    private final LinkedHashMap<String, Prompt> prompts;

    /**
     * Creates a new {@link McpPromptCatalog} instance.
     *
     * @param prompts prompts
     */
    public McpPromptCatalog(final List<Prompt> prompts) {
        this.prompts = new LinkedHashMap<>();
        for (Prompt prompt : prompts) {
            if (this.prompts.putIfAbsent(prompt.name(), prompt) != null) {
                throw new IllegalArgumentException("Duplicate MCP prompt: " + prompt.name());
            }
        }
    }

    /**
     * Handles defaults.
     *
     * @return the result
     */
    public static McpPromptCatalog defaults() {
        return new McpPromptCatalog(
                List.of(
                        prompt(
                                "inspect_active_document",
                                "Inspect active document",
                                "Inspect the current Cubism document and model before proposing edits.",
                                "Read the active document, overview, hierarchy, parameters, and selection resources. "
                                        + "Identify the smallest safe change and verify state after every mutation."),
                        prompt(
                                "edit_model_structure",
                                "Edit model structure",
                                "Plan and execute a minimal batch of model-object structural changes.",
                                "Read the model hierarchy and selection via turboism.model_objects.read, call "
                                        + "turboism.model_objects.write with expectedState and the smallest change, "
                                        + "then re-read the hierarchy to verify the result."),
                        prompt(
                                "normalize_parameters",
                                "Normalize parameters",
                                "Inspect and normalize parameter definitions and values.",
                                "Read the parameter resources, identify inconsistent names, ranges, defaults, or missing "
                                        + "parameters, apply the minimal changes, then re-read the resources."),
                        prompt(
                                "repair_parameter_bindings",
                                "Repair parameter bindings",
                                "Inspect and repair parameter-binding relationships.",
                                "Read turboism://active/model/parameter-bindings to inspect the aggregate binding state. "
                                        + "For each parameter you may change, use the existing "
                                        + "turboism://active/model/parameters/{parameterId} and "
                                        + "turboism://active/model/parameters/{parameterId}/bindings templates, percent-encoding "
                                        + "parameterId as one URI segment. Apply the smallest binding change, then re-read the "
                                        + "aggregate and affected template resources to verify."),
                        prompt(
                                "recover_document_history",
                                "Recover document history",
                                "Undo or redo the native document history with stale-state guards.",
                                "Call turboism.history.read, retain generation, revision, and the relevant entry or "
                                        + "transaction identity, then call turboism.history.undo or turboism.history.redo. "
                                        + "Verify the returned snapshot before making another history change."),
                        prompt(
                                "run_editor_command",
                                "Run editor command",
                                "Discover and execute one available non-file Cubism Editor command.",
                                "Read turboism://host/editor-commands, select only a listed command, provide exactly its "
                                        + "declared parameters, execute it, and report the returned status."),
                        prompt(
                                "diagnose_environment",
                                "Diagnose environment",
                                "Inspect Cubism Core, workspace, layout, and sanitized runtime diagnostics without mutation.",
                                "Read turboism://environment/cubism-core, turboism://environment/workspace, "
                                        + "turboism://environment/workspace/layout, turboism://environment/diagnostics, and "
                                        + "turboism://environment/runtime-diagnostics. Distinguish startup evidence from recent "
                                        + "runtime evidence and typed UNAVAILABLE states from permission, unsupported, timeout, "
                                        + "and cancellation errors. Report blockers and do not call mutation tools."),
                        prompt(
                                "inspect_model_diagnostics",
                                "Inspect model diagnostics",
                                "Inspect active model scale and texture structure without mutation.",
                                "Read turboism://active/document, turboism://active/model/overview, "
                                        + "turboism://active/model/statistics, and turboism://active/model/textures. Summarize "
                                        + "model scale, texture organization, mask and offscreen risks, and unavailable data. "
                                        + "Do not call mutation tools."),
                        prompt(
                                "rig_live2d_model",
                                "Rig a Live2D model",
                                "Follow the end-to-end Live2D Cubism rigging workflow using the bundled modeling, advanced-rigging, face-refinement and concepts references.",
                                "Read "
                                        + McpGuideResources.MODELING_REFERENCE
                                        + ", turboism://active/document, and turboism.authoring.spatial_summary.read before "
                                        + "mutating the model. Read " + McpGuideResources.ADVANCED_RIGGING_REFERENCE
                                        + " before Reversed Masks, chest or garment physics, Glue helpers and multi-stage follow-through. "
                                        + "Read " + McpGuideResources.FACE_HEAD_REFINEMENT_REFERENCE
                                        + " for face artwork layers, chin-line masks, pose shadows, nose alignment, corner correction and eye symmetry. "
                                        + "Read " + McpGuideResources.LIVE2D_CONCEPTS
                                        + " for file-format, parameter, interpolation, physics or SDK questions. "
                                        + "Read " + McpGuideResources.CUBISM5_ADVANCED_FEATURES
                                        + " for Glue, Skinning, Apply 3D Rotation Expression, AI generators and Cubism 5.2/5.3 tools. "
                                        + "For VTuber models, keep Target SDK 5.0 for VTube Studio, which currently supports only Cubism 5.0 SDK. "
                                        + "Measure neutral proportions and calibrate turns to the artwork. "
                                        + "Check eyes, brows and the 3x3 mouth grid before head and body XYZ. "
                                        + "Fit optional attachments and physics to visible anatomy and the target frame rate. "
                                        + "Check atlas names, placement and detail. Verify each milestone with turboism.validation.check "
                                        + "and turboism.render.pose_grid, including half-blink and diagonal open-mouth poses. "
                                        + "Use turboism.render.interpolation for between-key occlusion. Inspect intermediate poses and verify restoration. "
                                        + "Report measured travel and pending checks without private reference identifiers."),
                        prompt(
                                "animate_live2d_model",
                                "Animate a Live2D model",
                                "Follow the end-to-end Live2D Cubism animation workflow using the bundled animation and concepts references.",
                                "Read " + McpGuideResources.LIVE2D_ANIMATION_REFERENCE
                                        + " and " + McpGuideResources.LIVE2D_CONCEPTS
                                        + " before you plan the animation. "
                                        + "Confirm the output route first: embedded runtime motion or video export. "
                                        + "Set the scene size, frame rate, duration, and Work Area before keying. "
                                        + "Use Parameter Controllers, Onion Skin, and Graph Editor settings that fit the route. "
                                        + "Add anticipation, offset secondary keys, and follow-through to remove rigid motion. "
                                        + "Check loop seams with Loop Editing Support and Onion Skin. "
                                        + "Bake Parameter Controller motion before the physics bake. "
                                        + "Check frame-0 keys, hidden tracks, Work Area, and export format. "
                                        + "Report the chosen route, scene settings, loop checks, and pending visual checks."),
                        prompt(
                                "develop_turboism_plugin",
                                "Develop a Turboism plugin",
                                "Follow the end-to-end Turboism plugin development workflow for Java plugins, Python plugins, and Python scripts using the bundled guide, official documentation and public SDK.",
                                "Read " + McpGuideResources.PLUGIN_DEVELOPMENT + " first. Read "
                                        + PLUGIN_DOCS_LLM_CONTEXT
                                        + " and " + PLUGIN_DOCS_OVERVIEW + " before you plan the extension. "
                                        + "Confirm the requested extension path: Java plugin, Python plugin, Python script, MCP or ACP integration. "
                                        + "For a Java plugin, start from " + PLUGIN_TEMPLATE + " and follow "
                                        + PLUGIN_DOCS_QUICK_START
                                        + ". Compile only against the public SDK at " + PLUGIN_DOCS_SDK_API + " and "
                                        + PLUGIN_SDK_SOURCE + ". "
                                        + "For Python plugin work, start from " + PYTHON_PLUGIN_TEMPLATE
                                        + " and use Python 3.10+ with turboism-sdk. Follow plugin.json schema 3 to 5 (default schemaVersion 3) for plugins and script.json schema 2 for scripts. "
                                        + "Use the turboism-plugin CLI (init, validate, package) to scaffold projects, run offline preflight validation, and build deterministic ZIP packages, and include a root cubism-versions.json sidecar whenever environment.requiresCubism is true. "
                                        + "Verify manifest, permissions, lifecycle hooks, thread rules, version ranges and cleanup. "
                                        + "Do not depend on runtime internals or bundle SDK JARs. "
                                        + "Package Java plugins as JARs and Python plugins as ZIPs with plugin.json at the root or in one top-level folder. "
                                        + "Install and enable through Turboism Manage Plugins. Confirm the pending or hot-reload state. Test clean install, enable, disable, reload and failure paths. "
                                        + "Prepare submission at " + PLUGIN_SUBMIT_URL
                                        + " and require user confirmation before uploading. "
                                        + "Report changed files, package paths, verification commands, results and pending real-host checks.")));
    }

    @Override
    public List<Map<String, Object>> definitions() {
        return prompts.values().stream().map(Prompt::definition).toList();
    }

    @Override
    public Map<String, Object> get(final String name, final Map<String, Object> arguments) {
        final Prompt prompt = prompts.get(name);
        if (prompt == null) throw new IllegalArgumentException("Unknown MCP prompt: " + name);
        return prompt.render(new LinkedHashMap<>(arguments));
    }

    private static Prompt prompt(final String name, final String title, final String description, final String text) {
        return new Prompt(name, title, description, new ArrayList<>(), text);
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) throw new IllegalArgumentException(name + " must not be blank");
        return value;
    }
}
