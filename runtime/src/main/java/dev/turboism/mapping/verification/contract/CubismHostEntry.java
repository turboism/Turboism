package dev.turboism.mapping.verification.contract;

/**
 * The one host entry class every reviewed Cubism Editor artifact declares.
 *
 * <p>{@code CEAppCtrl} is the application controller: the agent locates it to bind the host loader,
 * the release detector uses it as the archive anchor, and the lifecycle and modeling adapters name
 * it as the owner of their seams. The name comes from the reviewed {@code host-identity} table, so
 * a composition layer can name the default host class without restating a host-package literal.</p>
 */
public final class CubismHostEntry {

    /** Reviewed table naming the host anchors of the Editor archive. */
    private static final String HOST_IDENTITY_TABLE = "host-identity";

    /** Table value id naming the dotted binary name of the application controller. */
    private static final String ENTRY_BINARY_CLASS_ID = "entryBinaryClass";

    /** Dotted binary name of the Editor application controller. */
    public static final String CLASS_NAME =
            ReviewedResourceTable.baselineValue(HOST_IDENTITY_TABLE, ENTRY_BINARY_CLASS_ID);

    private CubismHostEntry() {}
}
