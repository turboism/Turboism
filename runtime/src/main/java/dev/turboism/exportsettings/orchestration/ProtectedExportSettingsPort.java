package dev.turboism.exportsettings.orchestration;

import java.util.List;

/**
 * Narrow host port for physics and motion-sync settings inspection and identity rewriting during
 * protected export.
 */
public interface ProtectedExportSettingsPort {

    // ------------------------------------------------------------------
    // Pass-through settings objects (physics, motion sync)
    // ------------------------------------------------------------------

    /**
     * True when {@code object} is a physics settings source. Physics settings
     * are pass-through content: they are never rewritten, but each is pinned by
     * identity and structure so a mutation mid-session is a drift rejection.
     *
     * @param object the object
     * @return {@code true} if is physics settings source
     */
    boolean isPhysicsSettingsSource(Object object);

    /**
     * True when {@code object} is a motion-sync setting source. Same
     * pass-through semantics as physics settings.
     *
     * @param object the object
     * @return {@code true} if is motion sync setting source
     */
    boolean isMotionSyncSettingSource(Object object);

    /**
     * Stable GUID string of a settings source (physics or motion sync);
     * {@code null} when the object is not a recognized settings family or the
     * GUID is unset — the census treats that as unpinnable and rejects.
     *
     * @param settingsSource the settings source
     * @return the settings guid
     */
    String settingsGuid(Object settingsSource);

    /**
     * ID string of a settings source; {@code null} when unrecognized or unset.
     *
     * @param settingsSource the settings source
     * @return the settings id string
     */
    String settingsIdString(Object settingsSource);

    /**
     * Local name of a settings source; {@code null} when unrecognized.
     *
     * @param settingsSource the settings source
     * @return the settings name
     */
    String settingsName(Object settingsSource);

    /**
     * Ordered {@code key=value} tokens pinning a settings source's authored
     * <em>behavior content</em> — everything except its name and ID, which the
     * protected export rewrites to obfuscation tokens. For physics the tokens
     * carry the enable flag, normalization windows, total angle, and every
     * input/output/vertex entry with its resolved parameter IDs (the physics
     * contract preserves parameter references); for motion sync, the version,
     * mapping and post-processing checksums. A parameter reference that cannot
     * be resolved against the model's parameter census, or an unreadable
     * member, makes the signature {@code null} — the census rejects, never
     * assumes. Ordered.
     *
     * @param modelSource the owning model source (parameter reference resolution)
     * @param settingsSource a physics or motion-sync settings source
     * @return the settings signature
     */
    List<String> settingsSignature(Object modelSource, Object settingsSource);

    /**
     * Rewrites a settings source's local name — disposable-copy obfuscation only.
     *
     * @param settingsSource the settings source
     * @param name the name
     */
    void setSettingsName(Object settingsSource, String name);

    /**
     * Rewrites a settings source's ID — disposable-copy obfuscation only.
     * Implementations rebuild the typed host ID object
     * ({@code CPhysicsSettingId}/{@code CMotionSyncSettingId}); the settings GUID
     * is never touched.
     *
     * @param settingsSource the settings source
     * @param idString the id string
     */
    void setSettingsId(Object settingsSource, String idString);

    /**
     * Ordered {@code key=value} tokens pinning the physics settings <em>set</em>
     * level state that governs every contained setting — effective forces
     * (gravity, wind), the configured FPS, and the selected settings GUID.
     * Empty when the model carries no physics settings at all; {@code null}
     * when physics settings exist but the set cannot be pinned (the census
     * rejects).
     *
     * @param modelSource the model source
     * @return the physics settings set signature
     */
    List<String> physicsSettingsSetSignature(Object modelSource);
}
