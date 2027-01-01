package dev.turboism.adapter.cubism.customtree;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostHandles;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Optional;
import java.util.function.BiFunction;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.TransferHandler;

/**
 * Package-private drag-and-drop transfer handlers and host handle-binding helpers extracted from
 * {@link CustomTreeAdapterCore}.
 */
final class CustomTreeTransferSupport {

    private CustomTreeTransferSupport() {}

    static final class SyntheticDropAwareTransferHandler<E, T> extends TransferHandler {

        private final WeakReference<JTable> tableRef;
        private final WeakReference<JTree> treeRef;
        private final TransferHandler delegateHandler;
        private final BiFunction<JTree, Integer, E> syntheticEntryAtRow;
        private final CustomTreeAdapterCore.TreeDelegate<E, T> delegate;

        SyntheticDropAwareTransferHandler(
                final JTable table,
                final JTree tree,
                final TransferHandler delegateHandler,
                final BiFunction<JTree, Integer, E> syntheticEntryAtRow,
                final CustomTreeAdapterCore.TreeDelegate<E, T> delegate) {
            this.tableRef = new WeakReference<>(table);
            this.treeRef = new WeakReference<>(tree);
            this.delegateHandler = delegateHandler;
            this.syntheticEntryAtRow = syntheticEntryAtRow;
            this.delegate = delegate;
        }

        @Override
        public int getSourceActions(final JComponent component) {
            return delegateHandler != null ? delegateHandler.getSourceActions(component) : NONE;
        }

        @Override
        public void exportAsDrag(final JComponent component, final java.awt.event.InputEvent event, final int action) {
            if (delegateHandler != null) {
                delegateHandler.exportAsDrag(component, event, action);
            }
        }

        @Override
        public boolean canImport(final TransferSupport support) {
            if (support.isDrop()) {
                final JTable table = tableRef.get();
                final JTree tree = treeRef.get();
                if (table != null && tree != null) {
                    final int row = table.rowAtPoint(support.getDropLocation().getDropPoint());
                    final E targetSynthetic = syntheticEntryAtRow.apply(tree, row);
                    if (targetSynthetic != null) {
                        return delegate.canImportNativeDropOntoSynthetic(targetSynthetic);
                    }
                }
            }
            return delegateHandler != null && delegateHandler.canImport(support);
        }

        @Override
        public boolean importData(final TransferSupport support) {
            if (support.isDrop()) {
                final JTable table = tableRef.get();
                final JTree tree = treeRef.get();
                if (table != null && tree != null) {
                    final int row = table.rowAtPoint(support.getDropLocation().getDropPoint());
                    final E targetSynthetic = syntheticEntryAtRow.apply(tree, row);
                    if (targetSynthetic != null) {
                        return delegate.importNativeDropOntoSynthetic(targetSynthetic);
                    }
                }
            }
            return delegateHandler != null && delegateHandler.importData(support);
        }
    }

    static final class SyntheticOnlyTransferHandler<E, T> extends TransferHandler {

        private final WeakReference<JTable> tableRef;
        private final WeakReference<JTree> treeRef;
        private final E draggedEntry;
        private final TransferHandler previousHandler;
        private final CustomTreeAdapterCore.Config<E> config;
        private final CustomTreeAdapterCore.TreeDelegate<E, T> delegate;

        SyntheticOnlyTransferHandler(
                final JTable table,
                final JTree tree,
                final E draggedEntry,
                final TransferHandler previousHandler,
                final CustomTreeAdapterCore.Config<E> config,
                final CustomTreeAdapterCore.TreeDelegate<E, T> delegate) {
            this.tableRef = new WeakReference<>(table);
            this.treeRef = new WeakReference<>(tree);
            this.draggedEntry = draggedEntry;
            this.previousHandler = previousHandler;
            this.config = config;
            this.delegate = delegate;
        }

        @Override
        public int getSourceActions(final JComponent component) {
            return MOVE;
        }

        @Override
        protected Transferable createTransferable(final JComponent component) {
            return new SyntheticEntryTransferable<>(draggedEntry, config.syntheticEntryFlavor());
        }

        @Override
        public boolean canImport(final TransferSupport support) {
            if (!support.isDataFlavorSupported(config.syntheticEntryFlavor()) || !support.isDrop()) {
                return false;
            }
            final JTable table = tableRef.get();
            final JTree tree = treeRef.get();
            if (table == null || tree == null) {
                return false;
            }
            final int row = table.rowAtPoint(support.getDropLocation().getDropPoint());
            return delegate.dropTargetAtRow(tree, row, draggedEntry).isPresent();
        }

        @Override
        public boolean importData(final TransferSupport support) {
            if (!support.isDataFlavorSupported(config.syntheticEntryFlavor()) || !support.isDrop()) {
                return false;
            }
            final JTable table = tableRef.get();
            final JTree tree = treeRef.get();
            if (table == null || tree == null) {
                return false;
            }
            final int row = table.rowAtPoint(support.getDropLocation().getDropPoint());
            final Optional<T> target = delegate.dropTargetAtRow(tree, row, draggedEntry);
            if (target.isEmpty()) {
                return false;
            }
            try {
                final Object data = support.getTransferable().getTransferData(config.syntheticEntryFlavor());
                if (config.entryClass().isInstance(data)) {
                    delegate.dispatchReparentRequested(config.entryClass().cast(data), target.get());
                    return true;
                }
            } catch (final Exception ignored) {
                return false;
            }
            return false;
        }

        @Override
        protected void exportDone(final JComponent source, final Transferable data, final int action) {
            final JTable table = tableRef.get();
            if (table != null && table.getTransferHandler() == this) {
                table.setTransferHandler(previousHandler);
            }
        }
    }

    private static final class SyntheticEntryTransferable<E> implements Transferable {

        private final E entry;
        private final DataFlavor flavor;

        private SyntheticEntryTransferable(final E entry, final DataFlavor flavor) {
            this.entry = entry;
            this.flavor = flavor;
        }

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[] {flavor};
        }

        @Override
        public boolean isDataFlavorSupported(final DataFlavor candidate) {
            return flavor.equals(candidate);
        }

        @Override
        public Object getTransferData(final DataFlavor candidate) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(candidate)) {
                throw new UnsupportedFlavorException(candidate);
            }
            return entry;
        }
    }

    static Field openUniqueFieldByType(final Class<?> owner, final Class<?> fieldType)
            throws ReflectiveOperationException {
        Field found = null;
        for (final Field field : HostHandleBinder.declaredFields(owner)) {
            if (!Modifier.isStatic(field.getModifiers()) && field.getType() == fieldType) {
                if (found != null) {
                    throw new NoSuchFieldException(
                            "Ambiguous field type " + fieldType.getName() + " on " + owner.getName());
                }
                found = field;
            }
        }
        if (found == null) {
            throw new NoSuchFieldException("Missing field of type " + fieldType.getName() + " on " + owner.getName());
        }
        HostHandleBinder.open(found);
        return found;
    }

    static MethodHandle unreflectByReturn(final Class<?> owner, final Class<?> returnType)
            throws ReflectiveOperationException {
        Method found = null;
        for (final Method method : HostHandleBinder.declaredMethods(owner)) {
            if (!Modifier.isStatic(method.getModifiers())
                    && method.getParameterCount() == 0
                    && method.getReturnType() == returnType) {
                if (found != null) {
                    throw new NoSuchMethodException(
                            "Ambiguous return type " + returnType.getName() + " on " + owner.getName());
                }
                found = method;
            }
        }
        if (found == null) {
            throw new NoSuchMethodException("Missing " + returnType.getName() + " getter on " + owner.getName());
        }
        return HostHandles.unreflect(found).asType(MethodType.methodType(Object.class, Object.class));
    }

    static MethodHandle unreflectOptionalByReturn(final Class<?> owner, final Class<?> returnType)
            throws ReflectiveOperationException {
        for (final Method method : HostHandleBinder.declaredMethods(owner)) {
            if (!Modifier.isStatic(method.getModifiers())
                    && method.getParameterCount() == 0
                    && method.getReturnType() == returnType) {
                return HostHandles.unreflect(method).asType(MethodType.methodType(Object.class, Object.class));
            }
        }
        return null;
    }

    static MethodHandle unreflectNoArg(final Class<?> owner, final String name, final Class<?> expectedReturn)
            throws ReflectiveOperationException {
        final Method method = HostHandleBinder.publicMethod(owner, name);
        return HostHandles.unreflect(method).asType(MethodType.methodType(expectedReturn, Object.class));
    }
}
