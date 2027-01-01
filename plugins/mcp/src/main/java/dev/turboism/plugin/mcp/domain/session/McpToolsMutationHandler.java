package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.domain.session.McpTools.*;
import static dev.turboism.plugin.mcp.domain.session.McpToolsCodec.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.geometry.quality.McpBoundsUtils;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectDescriptor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** MCP tool catalog and strict argument-to-SDK translation. */

/** Object mutation handlers (create/rename/reparent/delete) backing {@link McpTools}. */
final class McpToolsMutationHandler {

    private final McpTools tools;

    McpToolsMutationHandler(final McpTools tools) {
        this.tools = tools;
    }

    Map<String, Object> rename(final Map<String, Object> arguments) {
        return tools.execution().ui(() -> renameOnUi(arguments));
    }

    Map<String, Object> renameOnUi(final Map<String, Object> arguments) {
        only(arguments, "kind", "id", "name");
        final ModelObjectReference target = reference(arguments);
        final String name = requiredString(arguments, "name", 256);
        return linked(entry("ok", true), entry("object", descriptor(tools.service.rename(target, name))));
    }

    Map<String, Object> reparent(final Map<String, Object> arguments) {
        return tools.execution().ui(() -> reparentOnUi(arguments));
    }

    Map<String, Object> reparentOnUi(final Map<String, Object> arguments) {
        only(arguments, "kind", "id", "parent", "index");
        final ModelObjectReference target = reference(arguments);
        final Object parentValue = arguments.get("parent");
        if (parentValue == null) {
            throw new ToolInputException("parent is required");
        }
        final ModelObjectReference parent = reference(object(parentValue, "parent"));
        final int index = optionalInteger(arguments, "index").orElse(-1);
        if (index < -1) {
            throw new ToolInputException("index must be -1 or greater");
        }
        return linked(entry("ok", true), entry("object", descriptor(tools.service.reparent(target, parent, index))));
    }

    Map<String, Object> reparentPartMeshes(final Map<String, Object> arguments) {
        return tools.execution().ui(() -> reparentPartMeshesOnUi(arguments, true));
    }

    Map<String, Object> reparentPartMeshesOnUi(final Map<String, Object> arguments, final boolean chunkTransactions) {
        only(arguments, "partIds", "parent", "includeDescendantParts", "index");
        final Object rawPartIds = arguments.get("partIds");
        if (!(rawPartIds instanceof List<?> list) || list.isEmpty() || list.size() > 128) {
            throw new ToolInputException("partIds must be a non-empty list of at most 128 part IDs");
        }
        final List<String> requestedPartIds = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank() || text.length() > 256) {
                throw new ToolInputException("partIds entries must be non-blank strings up to 256 characters");
            }
            requestedPartIds.add(text);
        }
        final ModelObjectReference parent = reference(object(arguments.get("parent"), "parent"));
        if (parent.kind() == ModelObjectKind.ART_MESH) {
            throw new ToolInputException("parent cannot be an art_mesh");
        }
        final boolean includeDescendants =
                optionalBoolean(arguments, "includeDescendantParts").orElse(true);
        final int index = optionalInteger(arguments, "index").orElse(-1);
        if (index < -1) {
            throw new ToolInputException("index must be -1 or non-negative");
        }
        final CubismModel model = tools.activeModel()
                .orElseThrow(() -> new ModelObjectOperationException(
                        ModelObjectOperationException.Code.UNAVAILABLE, "No active Cubism model"));
        final List<dev.turboism.sdk.cubism.model.Part> allParts = model.parts().all();
        final java.util.Set<String> knownParts = new java.util.HashSet<>();
        final Map<String, List<String>> childParts = new java.util.HashMap<>();
        for (dev.turboism.sdk.cubism.model.Part part : allParts) {
            final String id = part.id().value();
            knownParts.add(id);
            part.parentId()
                    .ifPresent(parentId -> childParts
                            .computeIfAbsent(parentId.value(), ignored -> new ArrayList<>())
                            .add(id));
        }
        for (String partId : requestedPartIds) {
            if (!knownParts.contains(partId)) {
                throw new ModelObjectOperationException(
                        ModelObjectOperationException.Code.NOT_FOUND, "Unknown part ID: " + partId);
            }
        }
        final java.util.Set<String> resolvedParts = new java.util.LinkedHashSet<>(requestedPartIds);
        if (includeDescendants) {
            final java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>(requestedPartIds);
            while (!queue.isEmpty()) {
                final String current = queue.poll();
                for (String child : childParts.getOrDefault(current, List.of())) {
                    if (resolvedParts.add(child)) {
                        queue.add(child);
                    }
                }
            }
        }
        final List<ModelObjectReference> targets = new ArrayList<>();
        for (dev.turboism.sdk.cubism.model.Drawable drawable : model.drawables().all()) {
            final String partId = drawable.parentPartId().map(id -> id.value()).orElse(null);
            if (partId == null || !resolvedParts.contains(partId)) {
                continue;
            }
            targets.add(new ModelObjectReference(
                    ModelObjectKind.ART_MESH, drawable.id().value()));
        }
        final int batchSize = 48;
        dev.turboism.sdk.cubism.transaction.AuthoringTransactionService transactions = null;
        if (chunkTransactions) {
            try {
                final var candidate = tools.cubism().authoringTransactions();
                if (candidate != null) {
                    transactions = candidate;
                }
            } catch (RuntimeException ignored) {
                // Fall back to standalone reparent calls when grouped transactions are unavailable.
            }
        }
        int reparentedCount = 0;
        if (transactions != null && !targets.isEmpty()) {
            for (int start = 0; start < targets.size(); start += batchSize) {
                final List<ModelObjectReference> chunk =
                        targets.subList(start, Math.min(start + batchSize, targets.size()));
                final var txResult = McpTransactionDomain.executeOrJoin(
                        transactions,
                        dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions.of("MCP reparent part meshes"),
                        () -> {
                            for (ModelObjectReference target : chunk) {
                                tools.service.reparent(target, parent, index);
                            }
                            return chunk.size();
                        });
                if (txResult.outcome() != dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.COMMITTED) {
                    throw new ModelObjectOperationException(
                            ModelObjectOperationException.Code.FAILED,
                            "Batched reparent transaction failed: " + txResult.outcome());
                }
                reparentedCount += chunk.size();
            }
        } else {
            for (ModelObjectReference target : targets) {
                tools.service.reparent(target, parent, index);
                reparentedCount++;
            }
        }
        return linked(
                entry("ok", true),
                entry("matchedPartCount", resolvedParts.size()),
                entry("reparentedCount", reparentedCount),
                entry("targetParent", reference(parent)));
    }

    Map<String, Object> create(final Map<String, Object> arguments) {
        return tools.execution().ui(() -> createOnUi(arguments));
    }

    Map<String, Object> createOnUi(final Map<String, Object> arguments) {
        only(
                arguments,
                "kind",
                "name",
                "parent",
                "parentPartId",
                "referenceObject",
                "positions",
                "uvs",
                "triangleIndices",
                "rows",
                "columns",
                "quadTransform",
                "controlPoints",
                "originX",
                "originY",
                "width",
                "height",
                "angle",
                "scale",
                "reflectedX",
                "reflectedY",
                "fitPartIds",
                "includeDescendantParts",
                "paddingRatio",
                "pivotAnchorX",
                "pivotAnchorY");
        final ModelObjectKind kind = kind(requiredString(arguments, "kind", 64));
        final String name = requiredString(arguments, "name", 256);
        final Optional<ModelObjectReference> parent = optionalParent(arguments);
        if (kind == ModelObjectKind.ALIAS) {
            return createAliasOnUi(name, parent, arguments);
        }
        final Map<String, Object> resolvedArgs = resolveAutoFitBounds(kind, arguments);
        final ModelObjectCreateRequest request =
                switch (kind) {
                    case PART -> new ModelObjectCreateRequest.Part(name, parent);
                    case ART_MESH -> new ModelObjectCreateRequest.ArtMesh(name, parent, artMeshGeometry(resolvedArgs));
                    case WARP_DEFORMER ->
                        new ModelObjectCreateRequest.WarpDeformer(name, parent, warpGrid(resolvedArgs));
                    case ROTATION_DEFORMER ->
                        new ModelObjectCreateRequest.RotationDeformer(name, parent, rotationForm(resolvedArgs));
                    case GLUE -> throw new ToolInputException("Creating glue objects is not supported by this tool");
                    case ART_PATH ->
                        throw new ToolInputException("Creating art_path objects is not supported by this tool");
                    case ALIAS -> throw new AssertionError("Handled above");
                };
        return linked(entry("ok", true), entry("object", descriptor(tools.service.create(request))));
    }

    private Map<String, Object> createAliasOnUi(
            final String name, final Optional<ModelObjectReference> parent, final Map<String, Object> arguments) {
        only(arguments, "kind", "name", "parent", "parentPartId", "referenceObject");
        final Object rawReference = arguments.get("referenceObject");
        if (rawReference == null) {
            throw new ToolInputException("referenceObject is required for alias creation");
        }
        final ModelObjectReference referenceObject = reference(object(rawReference, "referenceObject"));
        final Optional<String> rawParentPartId = optionalString(arguments, "parentPartId");
        if (parent.isPresent() && rawParentPartId.isPresent()) {
            throw new ToolInputException("Specify either parent or parentPartId, not both");
        }
        final Optional<PartId> parentPartId;
        if (rawParentPartId.isPresent()) {
            parentPartId = Optional.of(new PartId(rawParentPartId.orElseThrow()));
        } else if (parent.isPresent()) {
            if (parent.orElseThrow().kind() != ModelObjectKind.PART) {
                throw new ToolInputException("alias parent must be a part");
            }
            parentPartId = Optional.of(new PartId(parent.orElseThrow().id()));
        } else {
            parentPartId = Optional.empty();
        }
        final CubismModel model = tools.activeModel()
                .orElseThrow(() -> new ModelObjectOperationException(
                        ModelObjectOperationException.Code.UNAVAILABLE, "No active Cubism model"));
        final Alias created;
        try {
            created = parentPartId.isPresent()
                    ? model.aliases().create(name, parentPartId, referenceObject)
                    : model.aliases().create(name, referenceObject);
        } catch (IllegalArgumentException failure) {
            throw new ToolInputException(
                    failure.getMessage() == null ? "Invalid alias reference or parent" : failure.getMessage());
        } catch (java.util.NoSuchElementException failure) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.NOT_FOUND,
                    failure.getMessage() == null ? "Referenced object or parent part not found" : failure.getMessage(),
                    failure);
        } catch (UnsupportedOperationException failure) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.UNAVAILABLE,
                    failure.getMessage() == null ? "Model Alias creation is unavailable" : failure.getMessage(),
                    failure);
        }
        Optional<PartId> resolvedParent;
        try {
            resolvedParent = created.parentPartId();
        } catch (UnsupportedOperationException ignored) {
            resolvedParent = parentPartId;
        }
        final ModelObjectDescriptor createdDescriptor = new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.ALIAS, created.id().value()),
                created.name(),
                resolvedParent.map(id -> new ModelObjectReference(ModelObjectKind.PART, id.value())));
        return linked(entry("ok", true), entry("object", descriptor(createdDescriptor)));
    }

    /** Auto-computes deformer bounds or pivot from {@code fitPartIds} when requested. */
    private Map<String, Object> resolveAutoFitBounds(final ModelObjectKind kind, final Map<String, Object> arguments) {
        if (!arguments.containsKey("fitPartIds")) {
            return arguments;
        }
        if (kind != ModelObjectKind.WARP_DEFORMER && kind != ModelObjectKind.ROTATION_DEFORMER) {
            throw new ToolInputException("fitPartIds is supported only for warp_deformer and rotation_deformer");
        }
        final Object rawPartIds = arguments.get("fitPartIds");
        if (!(rawPartIds instanceof List<?> list) || list.isEmpty() || list.size() > 128) {
            throw new ToolInputException("fitPartIds must contain 1..128 part IDs");
        }
        final List<String> partIds = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank() || text.length() > 256) {
                throw new ToolInputException("fitPartIds entries must be non-blank strings");
            }
            partIds.add(text);
        }
        final boolean includeDescendants =
                optionalBoolean(arguments, "includeDescendantParts").orElse(true);
        final CubismModel model = tools.activeModel()
                .orElseThrow(() -> new ModelObjectOperationException(
                        ModelObjectOperationException.Code.UNAVAILABLE, "No active Cubism model"));
        final McpBoundsUtils.Bounds rawBounds = McpBoundsUtils.boundsForParts(model, partIds, includeDescendants)
                .orElseThrow(() -> new ToolInputException("fitPartIds matched no ArtMeshes with valid geometry"));
        final LinkedHashMap<String, Object> resolved = new LinkedHashMap<>(arguments);
        if (kind == ModelObjectKind.WARP_DEFORMER && !arguments.containsKey("controlPoints")) {
            final double paddingRatio = optionalFloat(arguments, "paddingRatio").orElse(0.15F);
            if (!Double.isFinite(paddingRatio) || paddingRatio < 0.0 || paddingRatio > 2.0) {
                throw new ToolInputException("paddingRatio must be within [0, 2]");
            }
            final McpBoundsUtils.Bounds padded = rawBounds.padded(paddingRatio);
            resolved.putIfAbsent("originX", (float) padded.minX());
            resolved.putIfAbsent("originY", (float) padded.minY());
            resolved.putIfAbsent("width", (float) Math.max(1.0, padded.width()));
            resolved.putIfAbsent("height", (float) Math.max(1.0, padded.height()));
        } else if (kind == ModelObjectKind.ROTATION_DEFORMER) {
            final double paddingRatio = optionalFloat(arguments, "paddingRatio").orElse(0.0F);
            if (!Double.isFinite(paddingRatio) || paddingRatio < 0.0 || paddingRatio > 2.0) {
                throw new ToolInputException("paddingRatio must be within [0, 2]");
            }
            final McpBoundsUtils.Bounds fit = paddingRatio > 0.0 ? rawBounds.padded(paddingRatio) : rawBounds;
            final double anchorX = optionalFloat(arguments, "pivotAnchorX").orElse(0.5F);
            final double anchorY = optionalFloat(arguments, "pivotAnchorY").orElse(0.5F);
            resolved.putIfAbsent("originX", (float) (fit.minX() + fit.width() * anchorX));
            resolved.putIfAbsent("originY", (float) (fit.minY() + fit.height() * anchorY));
        }
        return resolved;
    }

    Map<String, Object> delete(final Map<String, Object> arguments) {
        return tools.execution().ui(() -> deleteOnUi(arguments));
    }

    Map<String, Object> deleteOnUi(final Map<String, Object> arguments) {
        only(arguments, "kind", "id", "policy");
        final ModelObjectReference target = reference(arguments);
        final ModelObjectDeletePolicy policy = optionalString(arguments, "policy")
                .map(value -> switch (value) {
                    case "reject_referenced" -> ModelObjectDeletePolicy.REJECT_REFERENCED;
                    case "cascade" -> ModelObjectDeletePolicy.CASCADE;
                    case "reflect_to_children" -> ModelObjectDeletePolicy.REFLECT_TO_CHILDREN;
                    default ->
                        throw new ToolInputException(
                                "policy must be reject_referenced, cascade, or reflect_to_children");
                })
                .orElse(ModelObjectDeletePolicy.REJECT_REFERENCED);
        if (target.kind() == ModelObjectKind.ALIAS) {
            final CubismModel model = tools.activeModel()
                    .orElseThrow(() -> new ModelObjectOperationException(
                            ModelObjectOperationException.Code.UNAVAILABLE, "No active Cubism model"));
            try {
                model.aliases().remove(new AliasId(target.id()));
            } catch (IllegalArgumentException failure) {
                throw new ToolInputException(failure.getMessage() == null ? "Invalid alias id" : failure.getMessage());
            } catch (java.util.NoSuchElementException failure) {
                throw new ModelObjectOperationException(
                        ModelObjectOperationException.Code.NOT_FOUND,
                        failure.getMessage() == null ? "Alias not found: " + target.id() : failure.getMessage(),
                        failure);
            } catch (UnsupportedOperationException failure) {
                throw new ModelObjectOperationException(
                        ModelObjectOperationException.Code.UNAVAILABLE,
                        failure.getMessage() == null ? "Model Alias deletion is unavailable" : failure.getMessage(),
                        failure);
            }
        } else {
            tools.service.delete(target, policy);
        }
        final String policyName =
                switch (policy) {
                    case CASCADE -> "cascade";
                    case REFLECT_TO_CHILDREN -> "reflect_to_children";
                    case REJECT_REFERENCED -> "reject_referenced";
                };
        return linked(
                entry("ok", true),
                entry("deleted", true),
                entry("target", reference(target)),
                entry("policy", policyName));
    }
}
