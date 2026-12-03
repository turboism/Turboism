# Advanced rigging native review

## Evidence scope

The local licensed archive passed `verify.sh`: all 85 artifacts matched `MANIFEST.txt`.
No licensed artifact enters this repository.

Archive inspection used `jar tf`, `javap -p`, and `javap -c -p`.
The review cross-checked these releases: 5.0.00, 5.1.00, 5.2.00, 5.3.00, 5.3.03, and 5.3.05.
Resource checks also covered every archived patch release between 5.0.00 and 5.3.05.

| Native feature | 5.0.x | 5.1.x | 5.2.x | 5.3.x |
| --- | --- | --- | --- | --- |
| Auto facial motion | Present | Present | Present | Present |
| Auto sway motion | Absent | Present | Present | Present |
| Apply 3D rotation | Absent | Present | Present | Present |
| Skinning, blend shapes, extended interpolation, glues | Present | Present | Present | Present |

These boundaries describe the reviewed archive. They do not establish introduction dates before Cubism 5.0.

## Native contracts

### Auto facial motion

Package: `com.live2d.cubism.doc.model.deformer.autoface`.

The ONNX runner uses `ab` in 5.0.00, 5.1.00, and 5.2.00.
It uses `ac` in 5.3.00, 5.3.03, and 5.3.05.
Its constructor accepts a model file path.
Its bytecode checks file existence before calling `OrtEnvironment.createSession`.
The runner returns no result when the file does not exist.
This evidence does not establish whether installation requires a download on a particular host.

In 5.3.03, `w.a(window, pack, model, facePartMap, boolean)` controls the native facial workflow.
Class `r` owns its window and configured face-part map.
Class `b` supplies the XY ONNX motion runner.

A safe invocation needs face-part assignments, local inference resources, output mapping, and a verified Undo contract.
The MCP SDK does not expose that authoring bridge.

### Auto sway motion

Package: `com.live2d.cubism.doc.model.deformer.autoYure`.

Cubism 5.1.00 exposes `AutoYureDialog` under its readable name.
Cubism 5.2.00 through 5.3.05 use `f` for the dialog.
`AutoYureConfig` provides a stable discovery resource across those releases.

In 5.3.03, class `E` implements the native creator service.
Its constructor requires `CECompletePack`, `CModel`, and `CModelingEditMode_Main`.
Its method `a(CWarpDeformer, CParameter, AutoYureConfig)` provides a lower-level generation candidate.
Other methods return `ACUndoable` objects and manage parameter or extension bindings.

The native service exists outside its dialog. The review does not classify this feature as strictly dialog-only.
The SDK currently exposes evaluated AutoYure state through a read-only interface.
It does not expose creator handles, configuration writes, or the corresponding Undo admission contract.

### Apply 3D rotation

Package: `com.live2d.cubism.doc.model.extension.rotate3d`.

`CRotate3DExtension` provides a stable resource from 5.1.00 through 5.3.05.
Class `B` implements `Rotate3DSettingDialog` in the six reviewed boundary releases where the feature exists.
In 5.3.03, its constructor requires `CEAppCtrl`.
It owns extension selection, model state, inspector configuration, and native update callbacks.

A safe invocation needs extension configuration, parameter bindings, model handles, and a verified Undo contract.
The MCP SDK does not expose that authoring bridge.
The review does not establish that every lower-level computation requires a dialog.

## MCP contract and integration

Construct `McpAdvancedRiggingDomain(execution, hostVersionReader, targetSdkVersionReader)` and combine its `tools()` catalog.
Both readers return the current observation or null. Readers must enforce the SDK permission boundary.
The domain runs readers through the UI execution boundary when clients invoke registered tools.
A null Target SDK means no active model or no admitted reader; it never means the newest SDK.

`availability` describes verified authoring access through this domain.
`nativeAvailability` reports reviewed version admission and native class-resource presence.
All authoring operations currently report `UNAVAILABLE`.
Discovery does not claim that existing SDK tools lack independent capabilities.
`minimumCubismVersion` bounds reviewed bridge support; baseline features may predate this boundary.
Unknown versions fail closed even when the class loader exposes matching resources.
Resource probes never initialize Cubism classes or create dialogs.

Each generator accepts distinct `targetIds` and `parameterIds` arrays.
Target IDs identify deformers or ArtMeshes; parameter IDs identify requested motion axes.
3D rotation requires exactly two parameter IDs in X, Y order.
Other generators accept one to three parameter IDs.
The current unavailable bridge validates request shape before it reads native resources.
It does not resolve target existence, change selection, mutate the model, download files, or open windows.

The coordinator must register this domain in `McpHttpServer` separately.
This change does not provide successful native generation or physical-host acceptance evidence.

## Verification

Three focused tests cover catalog schemas, reviewed version gates, and fail-closed invocation with invalid inputs.
Run:

```sh
env -u WAYLAND_DISPLAY XDG_SESSION_TYPE=x11 xvfb-run -a ./gradlew :plugins:mcp:test --tests '*McpAdvancedRiggingDomainTest*' --console=plain
```
