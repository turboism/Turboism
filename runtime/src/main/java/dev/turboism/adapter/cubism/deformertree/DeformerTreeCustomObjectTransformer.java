package dev.turboism.adapter.cubism.deformertree;

import dev.turboism.adapter.cubism.customtree.CustomTreeBytecodeWeaver;
import dev.turboism.adapter.cubism.weaving.TargetedClassFileTransformer;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Instruments the Deformer palette builder and tree-cell renderer to attach synthetic custom
 * object nodes (with native-like parent and child hierarchy relationships) without modifying
 * native model sources.
 *
 * <p>Rewritten seams dispatch through reviewed per-version selectors in
 * {@link DeformerTreeCustomObjectHostProfile} and never conflict with
 * {@code MemoryLeakMitigationTransformer} or {@code DeformerTreeRendererMethodTransformer}.</p>
 */
public final class DeformerTreeCustomObjectTransformer implements TargetedClassFileTransformer {

    private static final BytecodeContractTable.BytecodeContract CONTRACT =
            BytecodeContractTable.load(DeformerTreeCustomObjectHostProfile.TABLE);
    private static final DeformerTreeCustomObjectHostProfile DEFAULT_PROFILE =
            DeformerTreeCustomObjectHostProfile.defaultProfile();
    private static final int EXPECTED_PANEL_SITES = 2;

    /** Internal name of the default Cubism Deformer palette controller class. */
    public static final String DEFORMER_PANEL_OWNER = DEFAULT_PROFILE.deformerPanelOwner();

    /** Internal name prefix covering native Deformer tree-table renderer classes across Cubism releases. */
    public static final String DEFORMER_TREE_TABLE_PREFIX = DEFAULT_PROFILE.deformerTreeTablePrefix();

    private final ClassLoader hostLoader;
    private final DeformerTreeCustomObjectHostProfile profile;
    private final CustomTreeBytecodeWeaver.PanelWeaveSpec panelWeaveSpec;
    private final Set<String> wovenOwners = ConcurrentHashMap.newKeySet();
    private volatile int panelSites;

    /**
     * Creates a transformer bound strictly to {@code hostLoader} using the default profile.
     *
     * @param hostLoader admitted Cubism host class loader
     */
    public DeformerTreeCustomObjectTransformer(final ClassLoader hostLoader) {
        this(hostLoader, DeformerTreeCustomObjectHostProfile.defaultProfile());
    }

    /**
     * Creates a transformer bound strictly to {@code hostLoader} using a reviewed version profile.
     *
     * @param hostLoader admitted Cubism host class loader
     * @param profile reviewed Deformer tree selector profile for the running Cubism version
     */
    public DeformerTreeCustomObjectTransformer(
            final ClassLoader hostLoader, final DeformerTreeCustomObjectHostProfile profile) {
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.panelWeaveSpec = new CustomTreeBytecodeWeaver.PanelWeaveSpec(
                profile.buildTreeMethod(),
                profile.buildTreeDesc(),
                true,
                profile.attachTableMethod(),
                profile.attachTableDesc(),
                DeformerTreeCustomObjectBridge.AFTER_BUILD_TREE_SLOT,
                DeformerTreeCustomObjectBridge.AFTER_ATTACH_TABLE_SLOT);
    }

    @Override
    public Set<String> targetInternalNames() {
        final Set<String> targets = new LinkedHashSet<>();
        targets.add(profile.deformerPanelOwner());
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
     * @return immutable set of rewritten class internal names
     */
    public Set<String> wovenOwners() {
        return Set.copyOf(wovenOwners);
    }

    /**
     * Returns the number of Deformer panel hook sites instrumented.
     *
     * @return count of instrumented panel sites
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
        if (profile.deformerPanelOwner().equals(className)) {
            final byte[] woven = CustomTreeBytecodeWeaver.weavePanel(hostLoader, bytes, panelWeaveSpec);
            if (woven != null) {
                panelSites = EXPECTED_PANEL_SITES;
                wovenOwners.add(profile.deformerPanelOwner());
            }
            return woven;
        }
        if (profile.treeCellRendererClass().equals(className)) {
            final byte[] woven = CustomTreeBytecodeWeaver.weaveTreeCellRenderer(
                    hostLoader, bytes, DeformerTreeCustomObjectBridge.AFTER_RENDER_CELL_SLOT);
            if (woven != null) {
                wovenOwners.add(className);
            }
            return woven;
        }
        return null;
    }
}
