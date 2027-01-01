package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorModelObjectLifecycleSupport;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/** Package-private helper resolving source parent and name metadata before copying a Part. */
final class EditorPartCopyMetadataResolver {

    record CopySourceMetadata(Optional<ModelObjectReference> parent, Optional<String> requestedName) {
        static final CopySourceMetadata EMPTY = new CopySourceMetadata(Optional.empty(), Optional.empty());
    }

    private EditorPartCopyMetadataResolver() {}

    static CopySourceMetadata resolve(
            final VerifiedMemberResolver resolver,
            final PartId id,
            final Supplier<List<EditorPartOpacityKeyframeSync.PartBinding>> bindingsSupplier,
            final boolean nameAuthorized,
            final Function<EditorPartOpacityKeyframeSync.PartBinding, String> nameReader,
            final boolean treeAuthorized) {
        try {
            return EditorHostThread.dispatch("Cubism Parts", () -> {
                final List<EditorPartOpacityKeyframeSync.PartBinding> parts = bindingsSupplier.get();
                EditorPartOpacityKeyframeSync.PartBinding target = null;
                for (final EditorPartOpacityKeyframeSync.PartBinding candidate : parts) {
                    if (candidate.id().equals(id)) {
                        target = candidate;
                        break;
                    }
                }
                if (target == null) {
                    return CopySourceMetadata.EMPTY;
                }
                Optional<String> resolvedName = Optional.empty();
                if (nameAuthorized) {
                    try {
                        resolvedName = EditorModelObjectLifecycleSupport.nonBlankName(nameReader.apply(target));
                    } catch (final RuntimeException ignored) {
                        resolvedName = Optional.empty();
                    }
                }
                Optional<ModelObjectReference> resolvedParent = Optional.empty();
                if (treeAuthorized) {
                    try {
                        final Object targetSource = target.source();
                        final Object parentObj = EditorPartOpacityKeyframeSync.withPartCallSites(
                                resolver, sites -> sites.partSourceParent().invoke(targetSource));
                        if (parentObj != null) {
                            for (final EditorPartOpacityKeyframeSync.PartBinding candidate : parts) {
                                if (candidate.source() == parentObj) {
                                    resolvedParent = Optional.of(new ModelObjectReference(
                                            ModelObjectKind.PART, candidate.id().value()));
                                    break;
                                }
                            }
                        }
                    } catch (final RuntimeException ignored) {
                        resolvedParent = Optional.empty();
                    }
                }
                return new CopySourceMetadata(resolvedParent, resolvedName);
            });
        } catch (final RuntimeException ignored) {
            return CopySourceMetadata.EMPTY;
        }
    }
}
