package dev.turboism.exportsettings.orchestration;

/** Internal session-phase progression mirrored by {@code ProtectedExportOrchestrator.Phase}. */
public enum OrchestrationPhase {
    /** Session armed on the EDT and handed off to the worker. */
    ARMED,
    /** Preflight invariants, census, and export plan admitted. */
    PREFLIGHTED,
    /** Disposable copy document opened and verified against the source model. */
    COPY_BOUND,
    /** Pre-mutation behavior baseline captured on the disposable copy. */
    SOURCE_BEHAVIOR_CAPTURED,
    /** Planned deformers flattened on the disposable copy. */
    FLATTENED,
    /** ArtMesh and settings identities obfuscated on the disposable copy. */
    OBFUSCATED,
    /** Post-mutation behavior snapshot captured on the disposable copy. */
    BEHAVIOR_CAPTURED,
    /** Post-mutation behavior verified within drift tolerance. */
    BEHAVIOR_COMPARED,
    /** Programmatic native export invoked on the EDT. */
    EXPORT_DRIVEN,
    /** Native export outputs materialized into session-owned staging. */
    STAGED,
    /** Post-export MOC3/atlas hardening and watermarking completed. */
    HARDENED,
    /** Staged artifacts validated against all invariants. */
    VALIDATED,
    /** Original authoring document restored and disposable copy closed. */
    RESTORED,
    /** Validated artifacts published to the user's real destination. */
    PUBLISHED,
    /** Session cancelled by the user or aborted during close. */
    CANCELLED,
    /** Session rejected due to a bounded failure. */
    FAILED
}
