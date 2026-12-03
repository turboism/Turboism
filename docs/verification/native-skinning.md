# Native Skinning

The optional `CubismFacade.skinning()` service keeps host classes inside Runtime.
The default implementation reports unavailable and preserves existing facade implementations.
Runtime checks plugin lifetime, model permissions, edit permission, EDT ownership, and active modeling mode.

## Native contracts

The reviewed artifacts share these classes:

- `com.live2d.cubism.doc.model.affecter.glue.a.b`: native Glue Skinning core.
- `com.live2d.cubism.doc.model.affecter.glue.a.a`: native default weight options.
- `com.live2d.cubism.doc.model.affecter.glue.a.b$a`: native rotation descriptors.

The core exposes `a(CModel, List)` and `a(CModel, CArtMesh, List, options, GroupUndo)`.
The menu entry validates selection and starts a native edit.
The lower entry uses explicit objects and does not require selection changes.
The operation creates mesh copies and Glues, then hides the original mesh through native Undo.

The lower entry still calls a private warning wrapper after geometry creation.
That wrapper calls the native topology validator and opens a warning dialog on failure.
`NonInteractiveSkinningCore` copies only the lower entry into a hidden host nestmate.
It replaces the warning wrapper with the same native validator and an exception on failure.
It preserves the remaining native instructions and private helper calls.
Runtime compensates with `GroupUndo.undo()` before cancelling the edit bracket.
Runtime refreshes model instances, object palettes, and the canvas after commit or recovery.

A small host-package lookup anchor supplies full host-module lookup privileges.
Runtime defines the anchor through a private lookup and caches entries with `ClassValue`.
The bridge never exports native references or writes native bytecode to disk.
Exact class digests admit only the five inspected core implementations.
The verified host session supplies the loader; plugin loaders intentionally reject host classes.

## Artifact evidence

`verify.sh` verified all 85 archived artifacts before inspection.
`jar tf` and `javap -p -c` confirmed the native contracts across these releases:

| Release | Native core SHA-256 |
| --- | --- |
| 5.0.00 | `66f2ab51297bcaa0974e67c29e2b62cd098ed56b605df97099ee4872cba8cd0a` |
| 5.2.00 | `8826265e6daf6a8bfc80f614be1ec4d9c849e598484cf0aa55be4b9bad6c3a72` |
| 5.3.00 | `727366f48caf66024d7dc71bd5aee6ef3f4bee31e6b65c4d2a1ba0060425735f` |
| 5.3.03 | `0c864b1efe15a726fbc0dc9c7eaa45fec9c5f32048dacc358715a309232db6dd` |
| 5.3.05 | `cdd23f900751ea2c7e4884189b6c73bfdb4d7d182158985f9846435ef3abb20a` |

The artifact test links the hidden entry against each real artifact without starting the Editor.
The test also verifies entry caching and rejection of unknown class bytes.
This evidence establishes linkage and bytecode admission, not successful model mutation or visual quality.

## MCP contract

Construct `McpSkinningDomain(cubism, execution).tools()` and combine its catalog in the server composition.
This change intentionally leaves `McpHttpServer` and its integration test untouched.
Both tools declare closed input and output schemas and use UI-thread affinity.
The write owns a standalone native Undo group and rejects existing edits.
It cannot join MCP or SDK authoring transactions.

`inspect` reports mesh identities, connected parent-first rotation chains, and existing Glue identities.
Existing Glues do not establish Skinning provenance.
`apply` requires `artMeshId` and ordered `rotationDeformerIds` with at least two distinct members.
The bridge rejects missing identities, disconnected chains, locked sources, and meshes without vertices.
Native default weights use existing mesh geometry.
The native options expose no verified auto-generation, parameter-prefix, or subdivision setters.
The tool rejects those unsupported options instead of ignoring them.

## Verification and limits

Run the focused MCP test with a pure X11 environment on Linux:

```sh
env -u WAYLAND_DISPLAY XDG_SESSION_TYPE=x11 xvfb-run -a ./gradlew :plugins:mcp:test --tests '*McpSkinningDomainTest*' --console=plain
```

Run the artifact linkage test with the verified archive:
Set `TURBOISM_CUBISM_REF_ROOT` to the verified archive directory first.

```sh
env -u WAYLAND_DISPLAY XDG_SESSION_TYPE=x11 xvfb-run -a ./gradlew :runtime:test --tests '*NativeSkinningBridgeTest*' --console=plain
```

Real Editor acceptance remains necessary after server registration.
Create a triangulated ArtMesh and a connected rotation chain, then call inspect and apply.
Check the generated Glues, hidden original mesh, tree refresh, and one-entry Undo/Redo restoration.
Exercise a topology failure and confirm rollback without a warning dialog.
Render the result before accepting modeling quality.
