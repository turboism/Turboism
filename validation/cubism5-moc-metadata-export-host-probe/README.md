# cubism5-moc-metadata-export-host-probe

Host-behaviour probe for Cubism 5 UserData, HitAreas, and model-side Expression/Pose export (`#919`): verifies `CubismModel.exportExpressionJson`, `CubismModel.exportPoseJson`, and `CubismModel.exportMoc` on a real Cubism Editor host without mutating the input `.cmo3` fixture.

Run `./build.sh` to compile. A real Cubism Editor host is required.
