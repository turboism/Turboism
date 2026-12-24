# cubism5-modeling-extensions-host-probe

Host-behaviour probe for Cubism 5 modeling extensions (`#922`): verifies `CubismModel.rotate3d().bindings()`, `CubismModel.parameterControllers().controllers()`, and `CubismModel.autoFace().modelStatus()` on Cubism 5.2.00+ hosts without mutating the input `.cmo3` fixture.

Run `./build.sh` to compile. A real Cubism Editor host is required.
