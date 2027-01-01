package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.selection.EditorSelectionWriteAccess;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class EditorSelectionWriteAccessTest {

    @AfterEach
    void resetHost() {
        Host.document = null;
        Host.updateManager = new UpdateManager();
        Host.mainFrame = new MainFrame();
    }

    @Test
    void selectsAllSevenObjectKindsOnHostThread() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final EditorSelectionWriteAccess access = new EditorSelectionWriteAccess(resolver(true, true));

        for (final var entry : List.of(
                new Object[] {new ModelObjectReference(ModelObjectKind.ART_MESH, "MeshA"), fixture.mesh.guid},
                new Object[] {new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "WarpA"), fixture.warp.guid},
                new Object[] {new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "RotA"), fixture.rot.guid},
                new Object[] {new ModelObjectReference(ModelObjectKind.PART, "PartA"), fixture.part.guid},
                new Object[] {new ModelObjectReference(ModelObjectKind.GLUE, "GlueA"), fixture.glue.guid},
                new Object[] {new ModelObjectReference(ModelObjectKind.ART_PATH, "ArtPathA"), fixture.artPath.guid},
                new Object[] {new ModelObjectReference(ModelObjectKind.ALIAS, "AliasA"), fixture.alias.guid})) {
            final ModelObjectReference ref = (ModelObjectReference) entry[0];
            final Id expectedGuid = (Id) entry[1];

            final ModelSelectionResult result = access.selectObject(ref);
            assertEquals(ModelSelectionResult.SelectionStatus.SELECTED, result.status());
            assertTrue(Host.updateManager.lastRanOnEdt);
            assertSame(fixture.document, Host.updateManager.lastDocument);
            assertEquals(List.of(expectedGuid), Host.updateManager.lastSelection);
            assertFalse(Host.updateManager.lastAddFlag);
            assertTrue(Host.updateManager.lastNotifyFlag);
        }
    }

    @Test
    void selectsMultipleMixedKindsPreservingOrderAndDeduplicatingGuids() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final EditorSelectionWriteAccess access = new EditorSelectionWriteAccess(resolver(true, true));

        final ModelSelectionResult result = access.selectObjects(List.of(
                new ModelObjectReference(ModelObjectKind.GLUE, "GlueA"),
                new ModelObjectReference(ModelObjectKind.ART_MESH, "MeshA"),
                new ModelObjectReference(ModelObjectKind.ART_PATH, "ArtPathA"),
                new ModelObjectReference(ModelObjectKind.ALIAS, "AliasA"),
                new ModelObjectReference(ModelObjectKind.GLUE, "GlueA")));

        assertEquals(ModelSelectionResult.SelectionStatus.SELECTED, result.status());
        assertEquals(1, Host.updateManager.setSelectionCalls);
        assertTrue(Host.updateManager.lastRanOnEdt);
        assertSame(fixture.document, Host.updateManager.lastDocument);
        assertEquals(
                List.of(fixture.glue.guid, fixture.mesh.guid, fixture.artPath.guid, fixture.alias.guid),
                Host.updateManager.lastSelection);
        assertFalse(Host.updateManager.lastAddFlag);
        assertTrue(Host.updateManager.lastNotifyFlag);
    }

    @Test
    void failsClosedOnAliasForPre53HostsWhileAllowingOtherSixKindsAndClearSelection() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final EditorSelectionWriteAccess access = new EditorSelectionWriteAccess(resolver("5.2.03", true, true, false));

        assertTrue(access.objectSelectionAuthorized());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                access.selectObject(new ModelObjectReference(ModelObjectKind.ALIAS, "AliasA"))
                        .status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                access.selectObjects(List.of(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "MeshA"),
                                new ModelObjectReference(ModelObjectKind.ALIAS, "AliasA")))
                        .status());
        assertEquals(0, Host.updateManager.setSelectionCalls);

        assertEquals(
                ModelSelectionResult.SelectionStatus.SELECTED,
                access.selectObjects(List.of(
                                new ModelObjectReference(ModelObjectKind.GLUE, "GlueA"),
                                new ModelObjectReference(ModelObjectKind.ART_PATH, "ArtPathA")))
                        .status());
        assertEquals(List.of(fixture.glue.guid, fixture.artPath.guid), Host.updateManager.lastSelection);

        assertEquals(
                ModelSelectionResult.SelectionStatus.SELECTED,
                access.clearSelection().status());
        assertEquals(1, Host.updateManager.clearSelectionCalls);
    }

    @Test
    void returnsNotFoundWithoutPartialWriteWhenAnyBatchTargetMissing() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final EditorSelectionWriteAccess access = new EditorSelectionWriteAccess(resolver(true, true));

        final ModelSelectionResult result = access.selectObjects(List.of(
                new ModelObjectReference(ModelObjectKind.ART_MESH, "MeshA"),
                new ModelObjectReference(ModelObjectKind.GLUE, "MissingGlue")));

        assertEquals(ModelSelectionResult.SelectionStatus.NOT_FOUND, result.status());
        assertEquals(0, Host.updateManager.setSelectionCalls);
        assertEquals(0, Host.updateManager.clearSelectionCalls);
    }

    @Test
    void clearsSelectionDirectlyAndOnEmptyTargetList() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final EditorSelectionWriteAccess access = new EditorSelectionWriteAccess(resolver(true, true));

        final ModelSelectionResult direct = access.clearSelection();
        assertEquals(ModelSelectionResult.SelectionStatus.SELECTED, direct.status());
        assertEquals(1, Host.updateManager.clearSelectionCalls);
        assertEquals(0, Host.updateManager.setSelectionCalls);
        assertTrue(Host.updateManager.lastRanOnEdt);
        assertSame(fixture.document, Host.updateManager.lastDocument);
        assertFalse(Host.updateManager.lastAddFlag);
        assertTrue(Host.updateManager.lastNotifyFlag);

        final ModelSelectionResult viaEmptyList = access.selectObjects(List.of());
        assertEquals(ModelSelectionResult.SelectionStatus.SELECTED, viaEmptyList.status());
        assertEquals(2, Host.updateManager.clearSelectionCalls);
        assertEquals(0, Host.updateManager.setSelectionCalls);

        assertThrows(NullPointerException.class, () -> access.selectObjects(null));
        final List<ModelObjectReference> withNull = new ArrayList<>();
        withNull.add(new ModelObjectReference(ModelObjectKind.ART_MESH, "MeshA"));
        withNull.add(null);
        assertThrows(NullPointerException.class, () -> access.selectObjects(withNull));
    }

    @Test
    void returnsNotFoundWhenObjectMissingOrWrongKind() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final EditorSelectionWriteAccess access = new EditorSelectionWriteAccess(resolver(true, true));

        assertEquals(
                ModelSelectionResult.SelectionStatus.NOT_FOUND,
                access.selectObject(new ModelObjectReference(ModelObjectKind.ART_MESH, "Missing"))
                        .status());
        // MeshA exists as ART_MESH, not WARP_DEFORMER
        assertEquals(
                ModelSelectionResult.SelectionStatus.NOT_FOUND,
                access.selectObject(new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "MeshA"))
                        .status());
        assertEquals(0, Host.updateManager.setSelectionCalls);
    }

    @Test
    void failsClosedWhenUnauthorizedOrNoActiveDocument() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final EditorSelectionWriteAccess unauthorized = new EditorSelectionWriteAccess(resolver(false, false));

        assertFalse(unauthorized.isAvailable());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                unauthorized
                        .selectObject(new ModelObjectReference(ModelObjectKind.ART_MESH, "MeshA"))
                        .status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                unauthorized.selectParameter(new ParameterId("ParamAngleX")).status());
        assertEquals(0, Host.updateManager.setSelectionCalls);

        Host.document = null;
        final EditorSelectionWriteAccess authorized = new EditorSelectionWriteAccess(resolver(true, true));
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                authorized
                        .selectObject(new ModelObjectReference(ModelObjectKind.ART_MESH, "MeshA"))
                        .status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                authorized.selectParameter(new ParameterId("ParamAngleX")).status());
    }

    @Test
    void selectsParameterRowAndScrollsComponentIntoView() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.mainFrame.palette.view.operation.rows.add(fixture.paramRow);
        final EditorSelectionWriteAccess access = new EditorSelectionWriteAccess(resolver(true, true));

        final ModelSelectionResult result = access.selectParameter(new ParameterId("ParamAngleX"));

        assertEquals(ModelSelectionResult.SelectionStatus.SELECTED, result.status());
        assertEquals(1, Host.mainFrame.palette.view.operation.clearSelectionCalls);
        assertSame(fixture.paramRow, Host.mainFrame.palette.view.operation.lastSelectedRow);
        assertTrue(Host.mainFrame.palette.view.operation.lastRanOnEdt);
        assertTrue(fixture.paramRow.widget.component.scrolled);
    }

    @Test
    void returnsNotFoundForMissingParameterAndUnavailableWhenRowNotInPalette() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        // Palette has no rows, even though ParamAngleX exists in the model
        final EditorSelectionWriteAccess access = new EditorSelectionWriteAccess(resolver(true, true));

        assertEquals(
                ModelSelectionResult.SelectionStatus.NOT_FOUND,
                access.selectParameter(new ParameterId("ParamMissing")).status());
        assertEquals(
                ModelSelectionResult.SelectionStatus.UNAVAILABLE,
                access.selectParameter(new ParameterId("ParamAngleX")).status());
        assertEquals(0, Host.mainFrame.palette.view.operation.clearSelectionCalls);
    }

    private static VerifiedMemberResolver resolver(
            final boolean authorizeObjectWrite, final boolean authorizeParameterWrite) {
        return resolver("5.3.05", authorizeObjectWrite, authorizeParameterWrite, true);
    }

    private static VerifiedMemberResolver resolver(
            final String version,
            final boolean authorizeObjectWrite,
            final boolean authorizeParameterWrite,
            final boolean includeAliasClass) {
        final java.util.HashSet<String> capabilities = new java.util.HashSet<>();
        if (authorizeObjectWrite) {
            capabilities.add(EditorSelectionWriteAccess.OBJECT_SELECTION_CAPABILITY);
        }
        if (authorizeParameterWrite) {
            capabilities.add(EditorSelectionWriteAccess.PARAMETER_SELECTION_CAPABILITY);
        }
        if (capabilities.isEmpty()) {
            capabilities.add("cubism.editor-model.read");
        }
        return TestVerifiedResolvers.create(
                version,
                EditorSelectionWriteAccess.ADAPTER_SLICE_ID,
                capabilities,
                selectors(includeAliasClass),
                Host.class.getClassLoader());
    }

    private static List<StaticSelector> selectors(final boolean includeAliasClass) {
        final List<StaticSelector> values = new ArrayList<>();
        values.add(StaticSelector.staticMethod(
                "cubism.editor-model.app-controller.instance",
                internal(Host.class),
                "instance",
                "()L" + internal(Host.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(method(
                "cubism.editor-model.app-controller.current-document",
                Host.class,
                "currentDocument",
                "()L" + internal(Document.class) + ";"));
        values.add(method(
                "cubism.editor-model.app-controller.update-manager",
                Host.class,
                "updateManager",
                "()L" + internal(UpdateManager.class) + ";"));
        values.add(method(
                "cubism.editor-model.app-controller.main-frame",
                Host.class,
                "mainFrame",
                "()L" + internal(MainFrame.class) + ";"));
        values.add(
                StaticSelector.classSelector("cubism.editor-model.modeling-document.class", internal(Document.class)));
        values.add(method(
                "cubism.editor-model.modeling-document.model-source",
                Document.class,
                "modelSource",
                "()L" + internal(ModelSource.class) + ";"));
        values.add(method(
                "cubism.editor-model.model-source.all-objects", ModelSource.class, "allObjects", "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.model-source.all-parameters",
                ModelSource.class,
                "allParameters",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.parameter-controllable-source.guid",
                ObjectSource.class,
                "guid",
                "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                ObjectSource.class,
                "id",
                "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.parameter-source.id",
                ParameterSource.class,
                "id",
                "()L" + internal(Id.class) + ";"));
        values.add(method("cubism.editor-model.id.value", Id.class, "value", "()Ljava/lang/String;"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(ArtMeshSource.class)));
        values.add(StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(WarpSource.class)));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.rotation-source.class", internal(RotationSource.class)));
        values.add(StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(PartSource.class)));
        values.add(StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(GlueSource.class)));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-source.class", internal(ArtPathSource.class)));
        if (includeAliasClass) {
            values.add(StaticSelector.classSelector(
                    "cubism.editor-model.alias-source.class", internal(AliasSource.class)));
        }
        values.add(method(
                "cubism.editor-model.update-manager.set-selection",
                UpdateManager.class,
                "setSelection",
                "(L" + internal(Document.class) + ";Ljava/util/List;ZZ)V"));
        values.add(method(
                "cubism.editor-model.update-manager.clear-selection",
                UpdateManager.class,
                "clearSelection",
                "(L" + internal(Document.class) + ";ZZ)V"));
        values.add(method(
                "cubism.editor-model.main-frame.parameter-palette",
                MainFrame.class,
                "parameterPalette",
                "()L" + internal(ParameterPalette.class) + ";"));
        values.add(method(
                "cubism.editor-model.parameter-palette.view",
                ParameterPalette.class,
                "view",
                "()L" + internal(ParameterPaletteView.class) + ";"));
        values.add(method(
                "cubism.editor-model.parameter-palette-view.operation",
                ParameterPaletteView.class,
                "operation",
                "()L" + internal(ParameterOperation.class) + ";"));
        values.add(method(
                "cubism.editor-model.parameter-operation.rows",
                ParameterOperation.class,
                "rows",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.parameter-operation.clear-selection",
                ParameterOperation.class,
                "clearSelection",
                "()V"));
        values.add(method(
                "cubism.editor-model.parameter-operation.select-row",
                ParameterOperation.class,
                "selectRow",
                "(L" + internal(ParameterRow.class) + ";ZZ)V"));
        values.add(method(
                "cubism.editor-model.parameter-row.main-widget",
                ParameterRow.class,
                "mainWidget",
                "()L" + internal(RowWidget.class) + ";"));
        values.add(method(
                "cubism.editor-model.widget.jcomponent", RowWidget.class, "jComponent", "()Ljavax/swing/JComponent;"));
        values.add(method(
                "object-context-menu.parameter.row-parameters",
                ParameterRow.class,
                "parameters",
                "()Ljava/util/List;"));
        return List.copyOf(values);
    }

    private static final class Fixture {
        final Document document = new Document();
        final ArtMeshSource mesh = new ArtMeshSource(new Id("guid-mesh"), new Id("MeshA"));
        final WarpSource warp = new WarpSource(new Id("guid-warp"), new Id("WarpA"));
        final RotationSource rot = new RotationSource(new Id("guid-rot"), new Id("RotA"));
        final PartSource part = new PartSource(new Id("guid-part"), new Id("PartA"));
        final GlueSource glue = new GlueSource(new Id("guid-glue"), new Id("GlueA"));
        final ArtPathSource artPath = new ArtPathSource(new Id("guid-artpath"), new Id("ArtPathA"));
        final AliasSource alias = new AliasSource(new Id("guid-alias"), new Id("AliasA"));
        final ParameterSource param = new ParameterSource(new Id("ParamAngleX"));
        final ParameterRow paramRow = new ParameterRow(List.of(param));

        Fixture() {
            document.source.objects.addAll(List.of(mesh, warp, rot, part, glue, artPath, alias));
            document.source.parameters.add(param);
        }
    }

    public static final class Host {
        private static final Host INSTANCE = new Host();
        static Document document;
        static UpdateManager updateManager = new UpdateManager();
        static MainFrame mainFrame = new MainFrame();

        public static Host instance() {
            return INSTANCE;
        }

        public Document currentDocument() {
            return document;
        }

        public UpdateManager updateManager() {
            return updateManager;
        }

        public MainFrame mainFrame() {
            return mainFrame;
        }
    }

    public static final class UpdateManager {
        int setSelectionCalls;
        int clearSelectionCalls;
        boolean lastRanOnEdt;
        Document lastDocument;
        List<?> lastSelection = List.of();
        boolean lastAddFlag;
        boolean lastNotifyFlag;

        public void setSelection(
                final Document document, final List<?> guids, final boolean addFlag, final boolean notifyFlag) {
            setSelectionCalls++;
            lastRanOnEdt = SwingUtilities.isEventDispatchThread();
            lastDocument = document;
            lastSelection = List.copyOf(guids);
            lastAddFlag = addFlag;
            lastNotifyFlag = notifyFlag;
        }

        public void clearSelection(final Document document, final boolean addFlag, final boolean notifyFlag) {
            clearSelectionCalls++;
            lastRanOnEdt = SwingUtilities.isEventDispatchThread();
            lastDocument = document;
            lastSelection = List.of();
            lastAddFlag = addFlag;
            lastNotifyFlag = notifyFlag;
        }
    }

    public static final class MainFrame {
        final ParameterPalette palette = new ParameterPalette();

        public ParameterPalette parameterPalette() {
            return palette;
        }
    }

    public static final class ParameterPalette {
        final ParameterPaletteView view = new ParameterPaletteView();

        public ParameterPaletteView view() {
            return view;
        }
    }

    public static final class ParameterPaletteView {
        final ParameterOperation operation = new ParameterOperation();

        public ParameterOperation operation() {
            return operation;
        }
    }

    public static final class ParameterOperation {
        final List<ParameterRow> rows = new ArrayList<>();
        int clearSelectionCalls;
        ParameterRow lastSelectedRow;
        boolean lastRanOnEdt;

        public List<ParameterRow> rows() {
            return rows;
        }

        public void clearSelection() {
            clearSelectionCalls++;
            lastRanOnEdt = SwingUtilities.isEventDispatchThread();
        }

        public void selectRow(final ParameterRow row, final boolean flag1, final boolean flag2) {
            lastSelectedRow = row;
            lastRanOnEdt = SwingUtilities.isEventDispatchThread();
        }
    }

    public static final class ParameterRow {
        private final List<ParameterSource> params;
        final RowWidget widget = new RowWidget();

        ParameterRow(final List<ParameterSource> params) {
            this.params = params;
        }

        public List<ParameterSource> parameters() {
            return params;
        }

        public RowWidget mainWidget() {
            return widget;
        }
    }

    public static final class RowWidget {
        final TrackingComponent component = new TrackingComponent();

        public JComponent jComponent() {
            return component;
        }
    }

    public static final class TrackingComponent extends JPanel {
        boolean scrolled;

        @Override
        public void scrollRectToVisible(final Rectangle rect) {
            scrolled = true;
            super.scrollRectToVisible(rect);
        }
    }

    public static final class Document {
        final ModelSource source = new ModelSource();

        public ModelSource modelSource() {
            return source;
        }
    }

    public static final class ModelSource {
        final List<ObjectSource> objects = new ArrayList<>();
        final List<ParameterSource> parameters = new ArrayList<>();

        public List<ObjectSource> allObjects() {
            return objects;
        }

        public List<ParameterSource> allParameters() {
            return parameters;
        }
    }

    public static class ObjectSource {
        final Id guid;
        final Id id;

        ObjectSource(final Id guid, final Id id) {
            this.guid = guid;
            this.id = id;
        }

        public Id guid() {
            return guid;
        }

        public Id id() {
            return id;
        }
    }

    public static final class ArtMeshSource extends ObjectSource {
        ArtMeshSource(final Id guid, final Id id) {
            super(guid, id);
        }
    }

    public static final class WarpSource extends ObjectSource {
        WarpSource(final Id guid, final Id id) {
            super(guid, id);
        }
    }

    public static final class RotationSource extends ObjectSource {
        RotationSource(final Id guid, final Id id) {
            super(guid, id);
        }
    }

    public static final class PartSource extends ObjectSource {
        PartSource(final Id guid, final Id id) {
            super(guid, id);
        }
    }

    public static final class GlueSource extends ObjectSource {
        GlueSource(final Id guid, final Id id) {
            super(guid, id);
        }
    }

    public static final class ArtPathSource extends ObjectSource {
        ArtPathSource(final Id guid, final Id id) {
            super(guid, id);
        }
    }

    public static final class AliasSource extends ObjectSource {
        AliasSource(final Id guid, final Id id) {
            super(guid, id);
        }
    }

    public static final class ParameterSource {
        private final Id id;

        ParameterSource(final Id id) {
            this.id = id;
        }

        public Id id() {
            return id;
        }
    }

    public static final class Id {
        private final String value;

        Id(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }
}
