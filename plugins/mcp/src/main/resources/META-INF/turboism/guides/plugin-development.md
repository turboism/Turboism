# Turboism Plugin Development Guide (Turboism MCP)

Use this guide to plan, build, test, and deliver a Turboism plugin. Official documentation and the public SDK are authoritative. Read the linked official pages before you fix API details, versions, or manifests. If this summary and an official source disagree, follow the official source.

## Official sources

| Source | Use |
|---|---|
| [Build a plugin overview](https://turboism.dev/docs/en/build-a-plugin/overview) | Entry page for extension paths and the six-step first-plugin tutorial. |
| [LLM coding context](https://turboism.dev/docs/en/build-a-plugin/llm-coding-context) | Vendor-neutral brief, project boundaries, and verification expectations for LLM-assisted work. |
| [Quick start](https://turboism.dev/docs/en/build-a-plugin/quick-start) | Standalone template setup, Java 17 build, and minimal plugin skeleton. |
| [Build your first plugin](https://turboism.dev/docs/en/build-a-plugin/first-plugin) | Guided tutorial from template to installed, tested plugin. |
| [Plugin interfaces](https://turboism.dev/docs/en/build-a-plugin/plugin-interfaces) | Services, actions, menus, settings, and events. |
| [Plugin manifest and packaging](https://turboism.dev/docs/en/build-a-plugin/manifest) | Descriptor schema, permissions, resources, i18n, packaging, and installation. |
| [Key mechanisms](https://turboism.dev/docs/en/build-a-plugin/key-mechanisms/lifecycle-and-cleanup) | Lifecycle and cleanup, permissions and availability, threads and tasks, and load failures. |
| [SDK API guide](https://turboism.dev/docs/en/reference/sdk-api) | Public SDK architecture, object model, and version admission. |
| [Generated API reference](https://turboism.dev/docs/en/reference/generated-api) | Current public API signatures. |
| [Plugin template](https://github.com/turboism/turboism-plugin-template) | Official standalone project template and setup scripts. |
| [SDK source and plugin author guide](https://github.com/turboism/Turboism/tree/main/sdk) | Public SDK modules, contracts, and the repository [Plugin Author Guide](https://github.com/turboism/Turboism/blob/main/sdk/plugin-author-guide.md). |

## 1. Confirm the extension path

Choose the path before you scaffold a project:

- **Java plugin**: in-process JAR with the public SDK lifecycle, manifest, permissions, and services. Use this path for a Turboism plugin by default.
- **Python script**: out-of-process Python 3.10+ script (`turboism-sdk`) that a plugin discovers through `PluginContext.scripts()` and runs explicitly through `ScriptService`. Discovery alone does not run a script.
- **MCP**: first-party loopback server for trusted external clients. It is not an in-process plugin API.
- **ACP**: first-party chat window that connects a user-installed agent to Turboism MCP. It is not an in-process plugin API.

Do not substitute one path for another. Ask the user to confirm the target when the request is ambiguous.

## 2. Read the current contract

Read the official LLM coding context and the relevant official pages before planning code. Inspect the current public SDK and template instead of relying on memory or old examples. Follow this repository's contribution guidance when you work inside Turboism itself.

Keep these hard boundaries:

- Target Java 17.
- Compile only against the public SDK (`sdk/`).
- Declare the SDK dependency as `compileOnly`. Put the event processor on `annotationProcessor`. Do not bundle either JAR.
- Do not depend on runtime internals, `com.live2d.*` classes, another plugin's private implementation, reflection bridges, or native handles.
- Verify version ranges, capabilities, permissions, and session state separately. One check does not prove another.

## 3. Scaffold the project

1. Start from the [official template](https://github.com/turboism/turboism-plugin-template) with **Use this template** or `git clone`.
2. Run the setup script for the target channel:
   - Linux or macOS: `./scripts/setup.sh --channel stable`
   - Windows: `.\scripts\setup.ps1 -Channel stable`
3. Enter the reverse-domain plugin ID, display name, package name, and author. The script renames the scaffold, writes `META-INF/turboism/cubism-versions.json`, and downloads and verifies `turboism-sdk-<version>.jar` and `turboism-event-processor-<version>.jar` into `libs/`.
4. Confirm the downloaded SDK version in `gradle.properties` and in the JAR filenames.
5. For an in-repository module, add `include("plugins:my-plugin")` to `settings.gradle.kts` and follow [Quick start](https://turboism.dev/docs/en/build-a-plugin/quick-start).

Do not create a plugin by renaming an arbitrary JAR or ZIP. Build the JAR with Gradle.

## 4. Implement the plugin

Follow the official [manifest](https://turboism.dev/docs/en/build-a-plugin/manifest), [interfaces](https://turboism.dev/docs/en/build-a-plugin/plugin-interfaces), and [key mechanisms](https://turboism.dev/docs/en/build-a-plugin/key-mechanisms/lifecycle-and-cleanup) pages for the complete rules. Keep these checks:

- **Descriptor**: Provide `META-INF/turboism/plugin.json` with `format: "turboism.plugin.meta"`. Use a supported schema version and the fields required by that schema. Keep `id`, entrypoint class names, resource roots, localization catalogs, and Cubism sidecar identity consistent.
- **Entrypoint**: Use a public class with a public no-argument constructor that implements `TurboismPlugin` or a subinterface. Define lifecycle methods `init`, `enable`, `disable`, and `shutdown`.
- **Lifecycle and cleanup**: Register contributions on enable and close them on disable. Enroll returned `Registration` handles in `context.disposableScope()`. Re-enable must register them again.
- **Permissions**: Declare only the permissions that called SDK services need. Include the correct scope and a concrete reason. Use the canonical SDK permission catalog and the official manifest page.
- **Services and availability**: Resolve optional services through `PluginContext.services()` and `PluginServiceDirectory`. Handle `find` returning an empty value, `require` failure, and the `unavailable()` sentinel. Do not assume presence proves every version-routed call works.
- **Threads and tasks**: Lifecycle calls run on a worker lane, not the Swing event dispatch thread. Synchronize shared state. Use `UiScheduler` for UI work, `PluginTaskScheduler` for background work, and `AsyncHostReadService` for host reads. Do not wait for futures or perform blocking I/O on the event dispatch thread.
- **Cubism versions**: Declare `supportedVersions` and `fullFeatureVersions` in `META-INF/turboism/cubism-versions.json`. Use `@CubismEditor` annotations as SDK declarations, not as proof of host availability. Probe availability and catch `CubismEditorApiUnavailableException` at feature boundaries.
- **API range**: Set `turboismApi` to the minimum framework API that supplies every SDK member you use. Follow the official manifest docs for the valid range grammar.
- **UI**: Support light and dark themes for every UI contribution. Check icon contrast, hover, pressed, selected, on, off, and disabled states.
- **Events**: Use the public event bus or `@SubscribeEvent` with the annotation processor. Respect sync callback scopes for mutable before events and keep permissions and lifecycle cleanup intact.

When this guide and the official docs or SDK source disagree, follow the official docs and SDK source. Report uncertainty instead of inventing an API, permission ID, version, or manifest field.

## 5. Build, test, and verify

- Test plugin logic without a live host through SDK interfaces and plugin-owned fakes. Cover disable/re-enable cleanup, denied permissions, absent services, unsupported versions, rejected tasks, storage or configuration errors, and event threading.
- Build with `./gradlew build` (`gradlew.bat build` on Windows). Keep the SDK on the test runtime classpath when the build uses `compileOnly`.
- For an in-repository module, run the focused plugin tests and metadata check:
  `./gradlew :plugins:my-plugin:test :plugins:my-plugin:jar validatePluginMeta --console=plain`
- In this repository, use `./gradlew devCheck` for production example compilation and metadata checks. Use `./gradlew checkExternalPluginTemplate` for the external template consumer check. Run `./gradlew checkCompletedCommit` for final acceptance when the repository expects it.
- Install the built JAR through Turboism Plugin Management. Copy it to `<turboism.home>/plugins/` only for local debugging. Restart Cubism unless the plugin declares `lifecycle.hotReload` and meets the official prerequisites.
- Verify real behavior in an authorized Cubism Editor environment that matches the declared versions. Compilation and unit tests do not prove host behavior. Record the environment, versions, steps, results, and missing host checks. Never modify a host installation as a shortcut for development or testing.

## 6. Delivery checklist

- The plugin uses only the public SDK with `compileOnly` and does not bundle SDK classes.
- The descriptor, entrypoint, permissions, resources, i18n, and Cubism version sidecar match the official contracts.
- Enable, disable, re-enable, and shutdown release every registration.
- Tests and builds pass, and the report lists each command and result.
- The report clearly identifies pending real-host verification and any unverified claims.
- Official documentation and SDK links are cited instead of copied into the plugin as stale documentation.
