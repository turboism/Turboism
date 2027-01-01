package dev.turboism.adapter.cubism.partstree;

import dev.turboism.adapter.cubism.customtree.CustomTreeBytecodeWeaver;
import dev.turboism.adapter.cubism.weaving.TargetedClassFileTransformer;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Instruments the Parts palette builder and optional extra-column tree-table model to attach
 * synthetic custom object nodes without modifying native model sources.
 *
 * <p>Rewritten seams dispatch through reviewed per-version selectors in
 * {@link PartsTreeCustomObjectHostProfile} and never conflict with
 * {@code MemoryLeakMitigationTransformer}.</p>
 */
public final class PartsTreeCustomObjectTransformer implements TargetedClassFileTransformer {

    private static final BytecodeContractTable.BytecodeContract CONTRACT =
            BytecodeContractTable.load(PartsTreeCustomObjectHostProfile.TABLE);
    private static final PartsTreeCustomObjectHostProfile DEFAULT_PROFILE =
            PartsTreeCustomObjectHostProfile.defaultProfile();
    private static final int EXPECTED_PANEL_SITES = 2;
    private static final int EXTRA_COLUMN_START_INDEX = 3;

    /** Internal name of the Cubism Parts palette controller class. */
    public static final String PARTS_PANEL_OWNER = DEFAULT_PROFILE.partsPanelOwner();

    /** Internal name of the Cubism 5.3+ Parts tree-table model class (5.2 uses this name for node). */
    public static final String PARTS_TABLE_MODEL_OWNER = DEFAULT_PROFILE.partsTableModelOwner();

    /** Internal name of the Cubism Inspector palette internal controller class. */
    public static final String INSPECTOR_CTRL_OWNER = DEFAULT_PROFILE.inspectorCtrlOwner();

    /** Internal name prefix covering native Parts tree-table renderer classes across Cubism releases. */
    public static final String PARTS_TREE_TABLE_PREFIX = DEFAULT_PROFILE.partsTreeTablePrefix();

    private final ClassLoader hostLoader;
    private final PartsTreeCustomObjectHostProfile profile;
    private final CustomTreeBytecodeWeaver.PanelWeaveSpec panelWeaveSpec;
    private final Set<String> wovenOwners = ConcurrentHashMap.newKeySet();
    private volatile int panelSites;

    /**
     * Creates a transformer bound strictly to {@code hostLoader} using the default profile.
     *
     * @param hostLoader admitted Cubism host class loader
     */
    public PartsTreeCustomObjectTransformer(final ClassLoader hostLoader) {
        this(hostLoader, PartsTreeCustomObjectHostProfile.defaultProfile());
    }

    /**
     * Creates a transformer bound strictly to {@code hostLoader} using a reviewed version profile.
     *
     * @param hostLoader admitted Cubism host class loader
     * @param profile reviewed Parts tree selector profile for the running Cubism version
     */
    public PartsTreeCustomObjectTransformer(
            final ClassLoader hostLoader, final PartsTreeCustomObjectHostProfile profile) {
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.panelWeaveSpec = new CustomTreeBytecodeWeaver.PanelWeaveSpec(
                profile.buildTreeMethod(),
                profile.buildTreeDesc(),
                false,
                profile.attachTableMethod(),
                profile.attachTableDesc(),
                PartsTreeCustomObjectBridge.AFTER_BUILD_TREE_SLOT,
                PartsTreeCustomObjectBridge.AFTER_ATTACH_TABLE_SLOT);
    }

    @Override
    public Set<String> targetInternalNames() {
        final Set<String> targets = new LinkedHashSet<>();
        targets.add(profile.partsPanelOwner());
        if (profile.partsTableModelOwner() != null) {
            targets.add(profile.partsTableModelOwner());
        }
        targets.add(profile.inspectorCtrlOwner());
        final String rendererClass = profile.treeCellRendererClass();
        if (rendererClass != null && !rendererClass.isBlank()) {
            targets.add(rendererClass);
        }
        return Set.copyOf(targets);
    }

    @Override
    public Set<String> targetPackagePrefixes() {
        return Set.of();
    }

    /**
     * Returns internal names of classes actually rewritten by this transformer.
     *
     * @return the woven owners
     */
    public Set<String> wovenOwners() {
        return Set.copyOf(wovenOwners);
    }

    /**
     * Returns the number of Parts panel hook sites instrumented.
     *
     * @return the panel sites
     */
    public int panelSites() {
        return panelSites;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] bytes) {
        if (loader != hostLoader || bytes == null || className == null) {
            return null;
        }
        if (profile.partsPanelOwner().equals(className)) {
            final byte[] woven = CustomTreeBytecodeWeaver.weavePanel(hostLoader, bytes, panelWeaveSpec);
            if (woven != null) {
                panelSites = EXPECTED_PANEL_SITES;
                wovenOwners.add(profile.partsPanelOwner());
            }
            return woven;
        }
        if (profile.partsTableModelOwner() != null
                && profile.partsTableModelOwner().equals(className)) {
            final byte[] woven = CustomTreeBytecodeWeaver.weaveExtraColumnGuard(
                    hostLoader,
                    bytes,
                    profile.tableValueMethod(),
                    profile.tableValueDesc(),
                    EXTRA_COLUMN_START_INDEX,
                    PartsTreeCustomObjectBridge.IS_SYNTHETIC_NODE_SLOT);
            if (woven != null) {
                wovenOwners.add(profile.partsTableModelOwner());
            }
            return woven;
        }
        if (profile.inspectorCtrlOwner().equals(className)) {
            final byte[] woven = CustomTreeBytecodeWeaver.weaveBeforeMethodBiConsumer(
                    hostLoader,
                    bytes,
                    profile.inspectorSetSelectionMethod(),
                    profile.inspectorSetSelectionDesc(),
                    PartsTreeCustomObjectBridge.BEFORE_INSPECTOR_UPDATE_SLOT);
            if (woven != null) {
                wovenOwners.add(profile.inspectorCtrlOwner());
            }
            return woven;
        }
        if (profile.treeCellRendererClass().equals(className)) {
            final byte[] woven = CustomTreeBytecodeWeaver.weaveTreeCellRenderer(
                    hostLoader, bytes, PartsTreeCustomObjectBridge.AFTER_RENDER_CELL_SLOT);
            if (woven != null) {
                wovenOwners.add(className);
            }
            return woven;
        }
        return null;
    }
}
