package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.lang.reflect.Field;
import java.util.function.Supplier;

/** Test-only bridge exposing package-private timeline core lifecycle hooks to root editor tests. */
public final class TimelineCloseTestBridge {

    private TimelineCloseTestBridge() {}

    public static EditorAnimationTimelineAccess newTimelineAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard guard,
            final String modelId,
            final Object modelSource,
            final Supplier<GeneratedEditorTimelineCallSites> sharedHandles) {
        return new EditorAnimationTimelineAccess(resolver, guard, modelId, modelSource, null, sharedHandles);
    }

    public static AutoCloseable newTimelineAccessCore(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard guard,
            final String modelId,
            final Object modelSource) {
        return new EditorTimelineAccessCore(resolver, guard, modelId, modelSource, null);
    }

    public static GeneratedEditorTimelineCallSites handlesOf(final Object core) {
        return ((EditorTimelineAccessCore) core).handles();
    }

    public static Object coreOf(final EditorAnimationTimelineAccess timelineAccess) throws Exception {
        final Field coreField = EditorAnimationTimelineAccess.class.getDeclaredField("core");
        coreField.setAccessible(true);
        return coreField.get(timelineAccess);
    }

    public static Object coreOf(final EditorAnimationModelReplacementService service) throws Exception {
        final Field coreField = EditorAnimationModelReplacementService.class.getDeclaredField("core");
        coreField.setAccessible(true);
        return coreField.get(service);
    }

    public static EditorAnimationModelReplacementService newBorrowedReplacementService(final Object core) {
        return new EditorAnimationModelReplacementService((EditorTimelineAccessCore) core);
    }
}
