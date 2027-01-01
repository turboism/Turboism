package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.function.Function;

/** Package-private read helpers extracted from {@link EditorPartOpacityKeyframeSync}. */
final class EditorPartReadHelpers {

    private EditorPartReadHelpers() {}

    static String readPartGuid(final VerifiedMemberResolver resolver, final Object partSource) {
        return EditorPartOpacityKeyframeSync.withPartCallSites(resolver, sites -> {
            final Object rawGuid = sites.artMeshSourceGuid().invoke(partSource);
            if (rawGuid == null) {
                throw new IllegalStateException("Part source returned null GUID.");
            }
            final Object text = sites.guidValue().invoke(rawGuid);
            if (!(text instanceof String guidText) || guidText.isBlank()) {
                throw new IllegalStateException("Part GUID could not be read.");
            }
            return guidText;
        });
    }

    static String resolveMixedChildId(
            final VerifiedMemberResolver resolver, final Object child, final Function<Object, PartId> partIdReader) {
        if (EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceClass().isInstance(child))) {
            return partIdReader.apply(child).value();
        }
        try {
            final Object idObject = EditorPartOpacityKeyframeSync.withPartCallSites(
                    resolver, sites -> sites.parameterControllableSourceId().invoke(child));
            if (idObject == null) {
                return null;
            }
            final Object value = EditorPartOpacityKeyframeSync.withPartCallSites(
                    resolver, sites -> sites.idValue().invoke(idObject));
            return value instanceof String id && !id.isBlank() ? id : null;
        } catch (final RuntimeException ignored) {
            return null;
        }
    }
}
