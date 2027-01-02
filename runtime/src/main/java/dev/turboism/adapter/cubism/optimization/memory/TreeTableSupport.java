package dev.turboism.adapter.cubism.optimization.memory;

import dev.turboism.adapter.cubism.weaving.HashMix64;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.FocusListener;
import java.awt.event.KeyListener;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.swing.DefaultListSelectionModel;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.event.TreeExpansionListener;
import javax.swing.event.TreeSelectionListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.DefaultTreeSelectionModel;
import javax.swing.tree.TreePath;

/**
 * Provides shared {@code CTreeTable} listener/Swing detaching, FNV-1a hashing, and reflective host
 * member discovery for palette optimization helpers.
 */
final class TreeTableSupport {

    static final long FNV_OFFSET_BASIS = HashMix64.FNV_OFFSET_BASIS;
    private static final String HOST_BINDINGS = "tree-table-support";
    private static final String KOTLIN_FUNCTION_PREFIX = "kotlin.jvm.functions.";
    private static final String KEY_REGISTRY_ERROR = "Cannot read KeyRegistry map";
    private static final long NULL_HASH = 0L;
    private static final long EMPTY_LIST_HASH = -1L;

    private TreeTableSupport() {}

    /** Detaches obsolete or closing {@code CTreeTable} instances from AWT and Swing roots. */
    static final class Detacher {
        private final Map<?, ?> keyRegistryMap;
        private final HostHandles.HostField treeTableJTreeField;
        private final MethodHandle treeTableGetJTable;
        private final HostHandles.HostField widgetEventImplField;
        private final MethodHandle widgetGetJComponent;
        private final HostHandles.HostField handlerKeyListenerField;
        private final HostHandles.HostField handlerFocusListenerField;
        private final List<HostHandles.HostField> handlerClearableFields;

        Detacher(final ClassLoader loader, final MemoryLeakMitigationTarget target)
                throws ReflectiveOperationException {
            Objects.requireNonNull(loader, "loader");
            Objects.requireNonNull(target, "target");

            final HostTableHandleBinder binder =
                    HostTableHandleBinder.forVersion(HOST_BINDINGS, target.version(), loader);
            final HostHandles.HostField mapField = binder.field("keyRegistryMap");
            try {
                keyRegistryMap = (Map<?, ?>) mapField.get(null);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new ReflectiveOperationException(KEY_REGISTRY_ERROR, failure);
            }

            treeTableJTreeField = binder.field("treeTableJTree");
            treeTableGetJTable = binder.virtualZeroArgReference(
                            binder.loadClass("treeTable"),
                            "treeTableGetJTable",
                            MethodType.methodType(JTable.class, Object.class),
                            false)
                    .handle();

            final Class<?> uiHandlerClass = binder.loadClass("uiEventHandler");
            widgetEventImplField = binder.field("widgetEventImpl");
            widgetGetJComponent =
                    binder.virtual("widgetGetJComponent", MethodType.methodType(JComponent.class, Object.class));

            handlerKeyListenerField = findUniqueFieldByAssignableType(uiHandlerClass, KeyListener.class);
            handlerFocusListenerField = findUniqueFieldByAssignableType(uiHandlerClass, FocusListener.class);
            final List<HostHandles.HostField> clearables = new ArrayList<>();
            for (final HostHandles.HostField f : HostHandles.declaredInstanceFields(uiHandlerClass)) {
                if (f.type().getName().startsWith(KOTLIN_FUNCTION_PREFIX)) {
                    clearables.add(f);
                }
            }
            handlerClearableFields = List.copyOf(clearables);
        }

        /** Detaches listeners, renderers, selection models, and {@code KeyRegistry} entries for {@code treeTable}. */
        boolean detachTreeTable(final Object treeTable) {
            if (treeTable == null) {
                return false;
            }
            try {
                final Object handler = widgetEventImplField.get(treeTable);
                final JComponent jComp = (JComponent) widgetGetJComponent.invokeExact(treeTable);
                final JTable jTable = (JTable) treeTableGetJTable.invokeExact(treeTable);
                final Object rawTree = treeTableJTreeField.get(treeTable);
                final JTree jTree = rawTree instanceof JTree tree ? tree : null;

                detachHandler(handler, jComp, jTable, jTree);
                detachTable(jTable);
                detachTree(jTree);
                return true;
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return false;
            }
        }

        /** Returns the cached handle reading {@code CTreeTable.getJTable()}. */
        MethodHandle treeTableGetJTable() {
            return treeTableGetJTable;
        }

        /** Returns the cached field handle reading {@code CTreeTable.jTree}. */
        HostHandles.HostField treeTableJTreeField() {
            return treeTableJTreeField;
        }

        private void detachHandler(final Object handler, final JComponent jComp, final JTable jTable, final JTree jTree)
                throws Throwable {
            if (handler == null) {
                return;
            }
            final Object kl = handlerKeyListenerField.get(handler);
            if (kl != null) {
                final Object wrapper = keyRegistryMap.remove(kl);
                if (wrapper instanceof AWTEventListener awtListener) {
                    Toolkit.getDefaultToolkit().removeAWTEventListener(awtListener);
                }
                handlerKeyListenerField.set(handler, null);
            }
            final Object fl = handlerFocusListenerField.get(handler);
            if (fl instanceof FocusListener focusListener) {
                if (jComp != null) jComp.removeFocusListener(focusListener);
                if (jTable != null) jTable.removeFocusListener(focusListener);
                if (jTree != null) jTree.removeFocusListener(focusListener);
                handlerFocusListenerField.set(handler, null);
            }
            for (final HostHandles.HostField f : handlerClearableFields) {
                f.set(handler, null);
            }
        }

        private static void detachTable(final JTable jTable) {
            if (jTable == null) {
                return;
            }
            jTable.setTransferHandler(null);
            jTable.setDropTarget(null);
            for (final MouseListener ml : jTable.getMouseListeners()) {
                jTable.removeMouseListener(ml);
            }
            for (final MouseMotionListener mml : jTable.getMouseMotionListeners()) {
                jTable.removeMouseMotionListener(mml);
            }
            final TableColumnModel colModel = jTable.getColumnModel();
            if (colModel != null) {
                for (int i = 0; i < colModel.getColumnCount(); i++) {
                    final TableColumn col = colModel.getColumn(i);
                    col.setHeaderRenderer(null);
                    col.setCellRenderer(null);
                    col.setCellEditor(null);
                }
            }
            jTable.setDefaultRenderer(Object.class, null);
            jTable.setSelectionModel(new DefaultListSelectionModel());
            jTable.setModel(new DefaultTableModel());
        }

        private static void detachTree(final JTree jTree) {
            if (jTree == null) {
                return;
            }
            for (final TreeExpansionListener tel : jTree.getTreeExpansionListeners()) {
                jTree.removeTreeExpansionListener(tel);
            }
            for (final TreeSelectionListener tsl : jTree.getTreeSelectionListeners()) {
                jTree.removeTreeSelectionListener(tsl);
            }
            jTree.setCellRenderer(null);
            jTree.setSelectionModel(new DefaultTreeSelectionModel());
            jTree.setModel(new DefaultTreeModel(new DefaultMutableTreeNode()));
        }
    }

    /**
     * Weak document reference paired with O(1) panel metadata fingerprint, last built full
     * structural FNV-1a fingerprint, and the model/document epochs observed at build time.
     */
    static final class CachedPanelState {
        final WeakReference<Object> docRef;
        final long panelMetaFingerprint;
        final long fingerprint;
        final long globalModelEpoch;
        final long docModelEpoch;

        CachedPanelState(
                final Object doc,
                final long panelMetaFingerprint,
                final long fingerprint,
                final long globalModelEpoch,
                final long docModelEpoch) {
            this.docRef = new WeakReference<>(doc);
            this.panelMetaFingerprint = panelMetaFingerprint;
            this.fingerprint = fingerprint;
            this.globalModelEpoch = globalModelEpoch;
            this.docModelEpoch = docModelEpoch;
        }
    }

    /** Mixes a 64-bit integer value into the running FNV-1a hash. */
    static long mix(final long hash, final long value) {
        return HashMix64.fnv1a(hash, value);
    }

    /** Mixes a nullable string length and UTF-16 code units into the running FNV-1a hash. */
    static long mixString(final long hash, final String value) {
        if (value == null) {
            return mix(hash, NULL_HASH);
        }
        long h = mix(hash, value.length());
        for (int i = 0; i < value.length(); i++) {
            h = mix(h, value.charAt(i));
        }
        return h;
    }

    /** Mixes nullable object value hash without allocating intermediate strings. */
    static long mixNullableHash(final long hash, final Object value) {
        return mix(hash, value == null ? NULL_HASH : Objects.hashCode(value));
    }

    /** Mixes sentinel count when an optional list is absent. */
    static long mixMissingList(final long hash) {
        return mix(hash, EMPTY_LIST_HASH);
    }

    /** Finds the unique non-static field assignable to {@code targetType}, or {@code null} when absent or ambiguous. */
    static HostHandles.HostField findOptionalUniqueFieldByAssignableType(
            final Class<?> owner, final Class<?> targetType) {
        HostHandles.HostField match = null;
        for (final HostHandles.HostField f : HostHandles.declaredInstanceFields(owner)) {
            if (targetType.isAssignableFrom(f.type())) {
                if (match != null) {
                    return null;
                }
                match = f;
            }
        }
        return match;
    }

    /** Replaces the handler's cached selection list with nodes currently selected in {@code jTree}. */
    static void syncSelectionListFromTree(
            final Object handler,
            final HostHandles.HostField selectionListField,
            final JTree jTree,
            final Class<?> nodeClass)
            throws Throwable {
        if (handler == null || selectionListField == null) {
            return;
        }
        final Object rawList = selectionListField.get(handler);
        if (!(rawList instanceof Collection<?>)) {
            return;
        }
        // Verified host selection list is narrowed to mutable Collection<Object>.
        @SuppressWarnings("unchecked")
        final Collection<Object> selectionList = (Collection<Object>) rawList;
        selectionList.clear();
        if (jTree == null) {
            return;
        }
        final TreePath[] paths = jTree.getSelectionPaths();
        if (paths == null) {
            return;
        }
        for (final TreePath path : paths) {
            if (path == null) {
                continue;
            }
            final Object node = path.getLastPathComponent();
            if (node != null && (nodeClass == null || nodeClass.isInstance(node))) {
                selectionList.add(node);
            }
        }
    }

    /** Finds the unique non-static field assignable to {@code targetType}. */
    static HostHandles.HostField findUniqueFieldByAssignableType(final Class<?> owner, final Class<?> targetType)
            throws ReflectiveOperationException {
        HostHandles.HostField match = null;
        for (final HostHandles.HostField f : HostHandles.declaredInstanceFields(owner)) {
            if (targetType.isAssignableFrom(f.type())) {
                if (match != null) {
                    throw new NoSuchFieldException(
                            "Ambiguous field of type " + targetType.getName() + " on " + owner.getName());
                }
                match = f;
            }
        }
        if (match == null) {
            throw new NoSuchFieldException("No field of type " + targetType.getName() + " on " + owner.getName());
        }
        return match;
    }

    /** Resolves the last mutable instance {@code boolean} field tracking Kotlin panel initialization. */
    static String resolveLastMutableBooleanFieldName(final Class<?> panelClass) {
        String candidate = null;
        for (final HostHandles.HostField f : HostHandles.declaredInstanceFields(panelClass)) {
            if (!f.isFinal() && f.type() == boolean.class) {
                candidate = f.name();
            }
        }
        return candidate;
    }
}
