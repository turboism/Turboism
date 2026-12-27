package dev.turboism.adapter.cubism.editor.timeline;

/** Test-only bridge exposing package-private {@link ProjectedFormAnimation} clamp helpers to root tests. */
public final class ProjectedFormAnimationTestBridge {
    public static final float UNIT_CLAMP_EPSILON = ProjectedFormAnimation.UNIT_CLAMP_EPSILON;

    private ProjectedFormAnimationTestBridge() {}

    public static float clampUnitIfNear(final float value) {
        return ProjectedFormAnimation.clampUnitIfNear(value);
    }
}
