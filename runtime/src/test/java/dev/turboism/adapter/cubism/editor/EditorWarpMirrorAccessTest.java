package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorObjectReadAccess.NativeObjectRef;
import dev.turboism.sdk.cubism.mirror.WarpMirrorBlockerCode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EditorWarpMirrorAccessTest {

    @Test
    void descendantsInTopologicalOrderReturnsBreadthFirstHierarchy() {
        final NativeObjectRef root = node("Root", "WARP", null);
        final NativeObjectRef childA = node("ChildA", "WARP", "Root");
        final NativeObjectRef childB = node("ChildB", "ROTATION", "Root");
        final NativeObjectRef grandA1 = node("GrandA1", "ART_MESH", "ChildA");
        final NativeObjectRef grandB1 = node("GrandB1", "WARP", "ChildB");
        final NativeObjectRef leaf = node("Leaf", "ART_MESH", "GrandB1");
        final NativeObjectRef unrelated = node("Unrelated", "WARP", null);

        final List<NativeObjectRef> all = List.of(root, childA, childB, grandA1, grandB1, leaf, unrelated);

        assertEquals(List.of(childA, childB, grandA1, grandB1, leaf), EditorWarpMirrorAccess.descendants(all, "Root"));
    }

    @Test
    void descendantsInReverseDeformerOrderResolvesFullChain() {
        final ArrayList<NativeObjectRef> all = new ArrayList<>();
        final int depth = 20;
        for (int i = depth; i >= 1; i--) {
            all.add(node("D" + i, i == depth ? "ART_MESH" : "WARP", "D" + (i - 1)));
        }
        all.add(node("D0", "WARP", null));

        final List<NativeObjectRef> descendants = EditorWarpMirrorAccess.descendants(all, "D0");

        assertEquals(depth, descendants.size());
        for (int i = 0; i < depth; i++) {
            assertEquals("D" + (i + 1), descendants.get(i).id());
        }
    }

    @Test
    void descendantsPreservesDirectChildEncounterOrderAndParentBeforeChildOrder() {
        final NativeObjectRef grandB = node("GrandB", "ART_MESH", "DirectB");
        final NativeObjectRef directB = node("DirectB", "WARP", "Root");
        final NativeObjectRef directMesh = node("DirectMesh", "ART_MESH", "Root");
        final NativeObjectRef grandA = node("GrandA", "ART_MESH", "DirectA");
        final NativeObjectRef directA = node("DirectA", "ROTATION", "Root");
        final NativeObjectRef root = node("Root", "WARP", null);

        final List<NativeObjectRef> all = List.of(grandB, directB, directMesh, grandA, directA, root);

        assertEquals(
                List.of(directB, directMesh, directA, grandB, grandA), EditorWarpMirrorAccess.descendants(all, "Root"));
    }

    @Test
    void descendantsSkipsSelfReferentialRootAndNullOrBlankParents() {
        final NativeObjectRef root = node("Root", "WARP", "Root");
        final NativeObjectRef direct = node("Direct", "ART_MESH", "Root");
        final NativeObjectRef nullParent = node("NullParent", "WARP", null);
        final NativeObjectRef blankParent = node("BlankParent", "WARP", "   ");

        final List<NativeObjectRef> all = List.of(root, direct, nullParent, blankParent);

        assertEquals(List.of(direct), EditorWarpMirrorAccess.descendants(all, "Root"));
    }

    @Test
    void descendantsTerminatesOnCyclesAndHandlesDuplicateIds() {
        final NativeObjectRef root = node("Root", "WARP", null);
        final NativeObjectRef childFirst = node("CycleA", "WARP", "Root");
        final NativeObjectRef childDuplicate = node("CycleA", "WARP", "Root");
        final NativeObjectRef cycleB = node("CycleB", "WARP", "CycleA");
        final NativeObjectRef backEdge = node("CycleA", "WARP", "CycleB");
        final NativeObjectRef disconnectedX = node("DisX", "WARP", "DisY");
        final NativeObjectRef disconnectedY = node("DisY", "WARP", "DisX");

        final List<NativeObjectRef> all =
                List.of(root, childFirst, childDuplicate, cycleB, backEdge, disconnectedX, disconnectedY);

        final List<NativeObjectRef> descendants = EditorWarpMirrorAccess.descendants(all, "Root");

        assertEquals(List.of(childFirst, childDuplicate, cycleB, backEdge), descendants);
    }

    @Test
    void ancestorsResolvesWarpAndRotationChainAndPreservesFindFirstForDuplicateIds() {
        final NativeObjectRef top = node("Top", "ROTATION", " ");
        final NativeObjectRef midFirst = node("Mid", "WARP", "Top");
        final NativeObjectRef midDuplicate = node("Mid", "ART_MESH", "Missing");
        final NativeObjectRef root = node("Root", "WARP", "Mid");

        final List<NativeObjectRef> all = List.of(root, midFirst, midDuplicate, top);

        assertEquals(List.of(midFirst, top), EditorWarpMirrorAccess.ancestors(all, root));
        assertTrue(EditorWarpMirrorAccess.ancestors(all, top).isEmpty());
    }

    @Test
    void ancestorsRejectsMissingParent() {
        final NativeObjectRef root = node("Root", "WARP", "MissingParent");

        final EditorWarpMirrorAccess.BlockedException failure = assertThrows(
                EditorWarpMirrorAccess.BlockedException.class,
                () -> EditorWarpMirrorAccess.ancestors(List.of(root), root));

        assertEquals(WarpMirrorBlockerCode.UNAVAILABLE, failure.blocker().code());
        assertEquals(
                "The Warp parent-deformer context could not be resolved.",
                failure.blocker().reason());
    }

    @Test
    void ancestorsRejectsUnsupportedParentKind() {
        final NativeObjectRef meshParent = node("MeshParent", "ART_MESH", null);
        final NativeObjectRef root = node("Root", "WARP", "MeshParent");

        final EditorWarpMirrorAccess.BlockedException failure = assertThrows(
                EditorWarpMirrorAccess.BlockedException.class,
                () -> EditorWarpMirrorAccess.ancestors(List.of(meshParent, root), root));

        assertEquals(WarpMirrorBlockerCode.UNAVAILABLE, failure.blocker().code());
        assertEquals(
                "The Warp parent context contains an unsupported object kind.",
                failure.blocker().reason());
    }

    @Test
    void ancestorsRejectsSelfLoop() {
        final NativeObjectRef root = node("Root", "WARP", "Root");

        final EditorWarpMirrorAccess.BlockedException failure = assertThrows(
                EditorWarpMirrorAccess.BlockedException.class,
                () -> EditorWarpMirrorAccess.ancestors(List.of(root), root));

        assertEquals(WarpMirrorBlockerCode.UNAVAILABLE, failure.blocker().code());
        assertEquals(
                "The Warp parent-deformer context is cyclic.", failure.blocker().reason());
    }

    @Test
    void ancestorsRejectsMultiNodeCycle() {
        final NativeObjectRef parentA = node("ParentA", "WARP", "ParentB");
        final NativeObjectRef parentB = node("ParentB", "ROTATION", "ParentA");
        final NativeObjectRef root = node("Root", "WARP", "ParentA");

        final EditorWarpMirrorAccess.BlockedException failure = assertThrows(
                EditorWarpMirrorAccess.BlockedException.class,
                () -> EditorWarpMirrorAccess.ancestors(List.of(parentA, parentB, root), root));

        assertEquals(WarpMirrorBlockerCode.UNAVAILABLE, failure.blocker().code());
        assertEquals(
                "The Warp parent-deformer context is cyclic.", failure.blocker().reason());
    }

    @Test
    void ambientEnvelopeJoinHonorsKillSwitchAndGroupUndoAuthorization() {
        final var authorized = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                "5.3.05",
                dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract.ADAPTER_SLICE_ID,
                java.util.Set.of(
                        dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract
                                .EDIT_BEGIN_CAPABILITY_ID),
                List.of(dev.turboism.mapping.verification.StaticSelector.method(
                        "cubism.editor-model.undo.group-undo",
                        "java/lang/Object",
                        "toString",
                        "()Ljava/lang/String;",
                        0)),
                EditorWarpMirrorAccessTest.class.getClassLoader());
        final var unauthorized = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                "5.3.05",
                dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract.ADAPTER_SLICE_ID,
                java.util.Set.of("cubism.editor-model.read"),
                List.of(dev.turboism.mapping.verification.StaticSelector.method(
                        "cubism.editor-model.read.dummy", "java/lang/Object", "hashCode", "()I", 0)),
                EditorWarpMirrorAccessTest.class.getClassLoader());

        assertTrue(CoordinatorAuthoringWriter.isAmbientEnvelopeJoinEnabled(authorized));
        org.junit.jupiter.api.Assertions.assertFalse(
                CoordinatorAuthoringWriter.isAmbientEnvelopeJoinEnabled(unauthorized));

        final String previous = System.getProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY);
        try {
            System.setProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY, "false");
            org.junit.jupiter.api.Assertions.assertFalse(
                    CoordinatorAuthoringWriter.isAmbientEnvelopeJoinEnabled(authorized));
        } finally {
            if (previous == null) {
                System.clearProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY);
            } else {
                System.setProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY, previous);
            }
        }
    }

    private static NativeObjectRef node(final String id, final String kind, final String targetDeformerId) {
        return new NativeObjectRef(id, new Object(), new Object(), kind, targetDeformerId, false);
    }
}
