package dev.turboism.ui.appearance.control;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Component;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Fail-closed ingress from exact parameter-row constructor and selection hooks. */
public final class NativeParameterAppearanceBridge {
    private static final AtomicReference<Installed> INSTALLED = new AtomicReference<>();

    private NativeParameterAppearanceBridge() {}

    /**
     * Entry point the instrumented host parameter-row constructor calls once the row is built, binding
     * that row's label so it can be styled.
     *
     * <p>Fail-open: does nothing when no bridge is installed or the row is {@code null}, and swallows
     * any {@code Throwable} raised while reading the row. Calls arriving off the Swing event dispatch
     * thread are re-posted with {@code invokeLater} — and dropped if the bridge is replaced in the
     * meantime — rather than touching Swing from the wrong thread.
     *
     * @param row the newly constructed host parameter row
     */
    public static void afterParameterRow(final Object row) {
        after(row, false);
    }

    /**
     * Records the boolean passed to the exact, verified native row selection method.
     *
     * @param row the row
     * @param selected whether selected is enabled
     */
    @SuppressWarnings("ReferenceEquality") // Installation identity is the session revocation token.
    public static void afterParameterSelection(final Object row, final boolean selected) {
        final Installed installed = INSTALLED.get();
        if (installed == null || row == null) return;
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
            EdtDispatch.post("native-parameter-appearance-bridge", () -> {
                if (INSTALLED.get() == installed) afterParameterSelection(row, selected);
            });
            return;
        }
        if (!installed.selectors().parameterRow(installed.types(), row)) return;
        if (selected) installed.selectedRows().put(row, Boolean.TRUE);
        else installed.selectedRows().remove(row);
    }

    /**
     * Returns native sources of selected, attached parameter rows on the host thread.
     * Callers must additionally match source identity against the active model. No active
     * parameter is inferred from selection order. Uninstall discards the session's rows.
     *
     * @return the selected parameter sources
     */
    public static java.util.List<Object> selectedParameterSources() {
        final Installed installed = INSTALLED.get();
        if (installed == null || !javax.swing.SwingUtilities.isEventDispatchThread()) return java.util.List.of();
        final java.util.List<Object> sources = new java.util.ArrayList<>();
        for (Object row : installed.selectedRows().keySet()) {
            try {
                final Component label = installed
                        .selectors()
                        .swingLabel(
                                installed.types(),
                                installed
                                        .types()
                                        .field(row, installed.selectors().parameterLabelField()));
                if (label == null || !label.isShowing()) continue;
                sources.add(installed.types().zeroArg(row, installed.selectors().parameterSourceMethod()));
                if (installed.types().exact(row, installed.selectors().doubleRowOwner())) {
                    sources.add(
                            installed.types().zeroArg(row, installed.selectors().secondaryParameterSourceMethod()));
                }
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        return java.util.List.copyOf(sources);
    }
    /**
     * Entry point the instrumented host parameter-folder constructor calls once the folder row is
     * built, binding its label so it can be styled.
     *
     * <p>Behaves exactly like the parameter-row entry point — fail-open, thread-hopping onto the
     * Swing event dispatch thread when needed — but binds against the parameter-group palette.
     *
     * @param row the newly constructed host parameter folder row
     */
    public static void afterParameterFolder(final Object row) {
        after(row, true);
    }

    // INSTALLED holds the live bridge; a different instance means the binding was revoked.
    @SuppressWarnings("ReferenceEquality")
    private static void after(final Object row, final boolean folder) {
        final Installed installed = INSTALLED.get();
        if (installed == null || row == null) return;
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
            EdtDispatch.post("native-parameter-appearance-bridge", () -> {
                if (INSTALLED.get() == installed) after(row, folder);
            });
            return;
        }
        try {
            if (folder) installed.bindFolder(row);
            else installed.bindParameter(row);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Native callback must remain fail-open.
        }
    }

    /**
     * Installs the single process-wide bridge, wiring the host row hooks to a provider.
     *
     * <p>Exactly one installation may be live at a time; a second attempt is refused rather than
     * silently replacing the first.
     *
     * @param selectors reflective coordinates of the host row, label and id accessors; must not be
     *     {@code null}
     * @param provider the provider that owns the row bindings, closed on uninstall; must not be
     *     {@code null}
     * @throws IllegalStateException if a bridge is already installed
     * @throws NullPointerException if {@code selectors} or {@code provider} is {@code null}
     */
    public static void install(final Selectors selectors, final ParameterControlAppearanceProvider provider) {
        final Installed value = new Installed(
                Objects.requireNonNull(selectors, "selectors"), Objects.requireNonNull(provider, "provider"));
        if (!INSTALLED.compareAndSet(null, value)) {
            throw new IllegalStateException("native parameter appearance bridge is already installed");
        }
    }

    /**
     * Removes the installed bridge and closes its provider, which unbinds and restores every row the
     * provider had styled.
     *
     * <p>Idempotent — uninstalling when nothing is installed does nothing.
     */
    public static void uninstall() {
        final Installed installed = INSTALLED.getAndSet(null);
        if (installed != null) installed.provider().close();
    }

    static void clearForTesting() {
        uninstall();
    }

    // INSTALLED holds the live bridge; a different instance means the binding was revoked.
    /**
     * Replays exact host row widgets supplied by the verified palette-operation selector.
     *
     * @param rows the rows
     */
    // Reference equality compares installed bridge and host row component identities.
    @SuppressWarnings("ReferenceEquality")
    public static void replayExistingRows(final Iterable<?> rows) {
        Objects.requireNonNull(rows, "rows");
        final Runnable replay = () -> {
            final Installed installed = INSTALLED.get();
            if (installed == null) return;
            for (Object row : rows) {
                if (INSTALLED.get() != installed) return;
                if (installed.selectors().folderRow(installed.types(), row)) after(row, true);
                else if (installed.selectors().parameterRow(installed.types(), row)) after(row, false);
            }
        };
        EdtDispatch.post("parameter appearance replay", replay);
    }

    private record Installed(
            Selectors selectors,
            NativeBridgeReflection.HostTypes types,
            ParameterControlAppearanceProvider provider,
            java.util.Map<Object, Boolean> selectedRows,
            java.util.Map<Object, Boolean> boundRows) {
        Installed(Selectors selectors, ParameterControlAppearanceProvider provider) {
            this(
                    selectors,
                    new NativeBridgeReflection.HostTypes(
                            selectors.hostClassLoader(),
                            selectors.singleRowOwner(),
                            selectors.doubleRowOwner(),
                            selectors.folderRowOwner(),
                            selectors.parameterSourceOwner(),
                            selectors.folderSourceOwner(),
                            selectors.cLabelOwner()),
                    provider,
                    new java.util.WeakHashMap<>(),
                    new java.util.WeakHashMap<>());
        }

        void bindParameter(final Object row) throws ReflectiveOperationException {
            if (!selectors.parameterRow(types, row) || boundRows.containsKey(row)) return;
            bind(
                    row,
                    selectors.parameterSourceMethod(),
                    selectors.parameterLabelField(),
                    ParameterControlAppearanceProvider.Kind.PARAMETER);
            if (types.exact(row, selectors.doubleRowOwner())) {
                bind(
                        row,
                        selectors.secondaryParameterSourceMethod(),
                        selectors.secondaryParameterLabelField(),
                        ParameterControlAppearanceProvider.Kind.PARAMETER);
            }
            boundRows.put(row, Boolean.TRUE);
        }

        void bindFolder(final Object row) throws ReflectiveOperationException {
            if (!selectors.folderRow(types, row) || boundRows.containsKey(row)) return;
            final Object source = types.zeroArg(row, selectors.folderSourceMethod());
            final String id = selectors.id(types, source, selectors.folderIdMethod());
            final Object cLabel = types.zeroArg(row, selectors.folderLabelMethod());
            final Component component = selectors.swingLabel(types, cLabel);
            if (id != null && component != null) {
                provider.bind(ParameterControlAppearanceProvider.Kind.FOLDER, id, component);
                boundRows.put(row, Boolean.TRUE);
            }
        }

        private void bind(
                final Object row,
                final String sourceMethod,
                final String labelField,
                final ParameterControlAppearanceProvider.Kind kind)
                throws ReflectiveOperationException {
            final Object source = types.zeroArg(row, sourceMethod);
            final String id = selectors.id(types, source, selectors.parameterIdMethod());
            final Component component = selectors.swingLabel(types, types.field(row, labelField));
            if (id != null && component != null)
                provider.bindParameter(
                        id, component, row, sourceMethod.equals(selectors.secondaryParameterSourceMethod()));
        }
    }

    /**
     * Reflective coordinates of the host's parameter-palette row internals: which classes are rows,
     * how to reach their label widgets, and how to read the parameter or folder id behind them.
     *
     * <p>Rows are matched by exact class name, not by assignability, so an unexpected host subclass is
     * ignored rather than mis-bound. The double row carries a second parameter and label, which is why
     * the secondary accessors exist. *
     * <p>All owner and member names are internal/binary names of host classes, and are validated only
     * for being non-blank — a name that does not match the running Editor build simply makes lookup
     * fail, which the bridge treats as "no id" rather than an error.
     *
     * @param singleRowOwner internal name of the host row class holding one parameter
     * @param doubleRowOwner internal name of the host row class holding two parameters
     * @param folderRowOwner internal name of the host parameter-folder row class
     * @param parameterSourceMethod method on a row returning its (first) parameter object
     * @param secondaryParameterSourceMethod method on a double row returning its second parameter
     * @param folderSourceMethod method on a folder row returning its group object
     * @param parameterLabelField field on a row holding its (first) label widget
     * @param secondaryParameterLabelField field on a double row holding its second label widget
     * @param folderLabelMethod method on a folder row returning its label widget
     * @param parameterSourceOwner internal name of the host parameter class
     * @param folderSourceOwner internal name of the host parameter-group class
     * @param parameterIdMethod method on a parameter returning its id object
     * @param folderIdMethod method on a group returning its id object
     * @param idStringMethod method on an id object returning the id as a string
     * @param cLabelOwner internal name of the host's own label wrapper class
     * @param cLabelSwingMethod method on that wrapper returning the underlying Swing component
     * @param hostClassLoader the loader host classes must come from, so foreign look-alike classes are
     *     ignored; must not be {@code null}
     */
    public record Selectors(
            String singleRowOwner,
            String doubleRowOwner,
            String folderRowOwner,
            String parameterSourceMethod,
            String secondaryParameterSourceMethod,
            String folderSourceMethod,
            String parameterLabelField,
            String secondaryParameterLabelField,
            String folderLabelMethod,
            String parameterSourceOwner,
            String folderSourceOwner,
            String parameterIdMethod,
            String folderIdMethod,
            String idStringMethod,
            String cLabelOwner,
            String cLabelSwingMethod,
            ClassLoader hostClassLoader) {
        /**
         * Creates a new {@code Selectors} instance.
         *
         * @param singleRowOwner the single row owner
         * @param doubleRowOwner the double row owner
         * @param folderRowOwner the folder row owner
         * @param parameterSourceMethod the parameter source method
         * @param secondaryParameterSourceMethod the secondary parameter source method
         * @param folderSourceMethod the folder source method
         * @param parameterLabelField the parameter label field
         * @param secondaryParameterLabelField the secondary parameter label field
         * @param folderLabelMethod the folder label method
         * @param parameterSourceOwner the parameter source owner
         * @param folderSourceOwner the folder source owner
         * @param parameterIdMethod the parameter id method
         * @param folderIdMethod the folder id method
         * @param idStringMethod the id string method
         * @param cLabelOwner the c label owner
         * @param cLabelSwingMethod the c label swing method
         * @param hostClassLoader the host class loader
         */
        public Selectors {
            for (String value : new String[] {
                singleRowOwner,
                doubleRowOwner,
                folderRowOwner,
                parameterSourceMethod,
                secondaryParameterSourceMethod,
                folderSourceMethod,
                parameterLabelField,
                secondaryParameterLabelField,
                folderLabelMethod,
                parameterSourceOwner,
                folderSourceOwner,
                parameterIdMethod,
                folderIdMethod,
                idStringMethod,
                cLabelOwner,
                cLabelSwingMethod
            }) requireText(value);
            Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        }

        boolean parameterRow(final NativeBridgeReflection.HostTypes types, final Object row) {
            return types.exact(row, singleRowOwner) || types.exact(row, doubleRowOwner);
        }

        boolean folderRow(final NativeBridgeReflection.HostTypes types, final Object row) {
            return types.exact(row, folderRowOwner);
        }

        String id(final NativeBridgeReflection.HostTypes types, final Object source, final String idMethod)
                throws ReflectiveOperationException {
            if (!(types.isTypeOrSuper(source, parameterSourceOwner) || types.isTypeOrSuper(source, folderSourceOwner)))
                return null;
            return types.idString(source, idMethod, idStringMethod);
        }

        Component swingLabel(final NativeBridgeReflection.HostTypes types, final Object cLabel)
                throws ReflectiveOperationException {
            if (!types.isTypeOrSuper(cLabel, cLabelOwner)) return null;
            final Object value = types.zeroArg(cLabel, cLabelSwingMethod);
            return value instanceof Component component ? component : null;
        }

        private static void requireText(final String value) {
            Objects.requireNonNull(value, "selector");
            if (value.isBlank()) throw new IllegalArgumentException("selector must not be blank");
        }
    }
}
