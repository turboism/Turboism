package dev.turboism.exportsettings.host;

import static dev.turboism.exportsettings.host.ProtectedExportHostModelReadWriteOps.enumName;
import static dev.turboism.exportsettings.host.ProtectedExportHostModelReadWriteOps.listOf;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Physics and motion-sync settings half of {@link VerifiedProtectedExportHostOperations}:
 * identity and name/ID reads, the behaviour-content signatures the census pins, and the
 * name/ID rewrites the obfuscation pass performs on the disposable copy.
 *
 * <p>Parameter references inside physics settings resolve through
 * {@link ProtectedExportHostModelReadWriteOps}'s model census, so a reference the export cannot
 * preserve stays unpinnable ({@code null}) and rejects rather than riding through unseen.</p>
 */
final class ProtectedExportHostSettingsOps {

    private final GeneratedProtectedExportCallSites handles;
    private final ProtectedExportHostModelReadWriteOps model;
    private final boolean hasMotionSyncCorrection;

    /** Binds the settings surface to one exact-version resolver and its model reads. */
    ProtectedExportHostSettingsOps(
            final VerifiedMemberResolver resolver, final ProtectedExportHostModelReadWriteOps model) {
        this(resolver, model, true);
    }

    /** Binds the settings surface with an explicit MotionSync correction selector availability flag. */
    ProtectedExportHostSettingsOps(
            final VerifiedMemberResolver resolver,
            final ProtectedExportHostModelReadWriteOps model,
            final boolean hasMotionSyncCorrection) {
        this(Objects.requireNonNull(model, "model").handles(), model, hasMotionSyncCorrection);
        Objects.requireNonNull(resolver, "resolver");
    }

    ProtectedExportHostSettingsOps(
            final GeneratedProtectedExportCallSites handles,
            final ProtectedExportHostModelReadWriteOps model,
            final boolean hasMotionSyncCorrection) {
        this.handles = Objects.requireNonNull(handles, "handles");
        this.model = Objects.requireNonNull(model, "model");
        this.hasMotionSyncCorrection = hasMotionSyncCorrection;
    }

    boolean isPhysicsSettingsSource(final Object object) {
        return handles.physicsSettingsClass().isInstance(object);
    }

    boolean isMotionSyncSettingSource(final Object object) {
        return handles.motionSyncClass().isInstance(object);
    }

    String settingsGuid(final Object settingsSource) {
        if (isPhysicsSettingsSource(settingsSource)) {
            return model.readGuid(handles.physicsSettingsGuid().invoke(settingsSource));
        }
        if (isMotionSyncSettingSource(settingsSource)) {
            return model.readGuid(handles.motionSyncGuid().invoke(settingsSource));
        }
        return null;
    }

    String settingsIdString(final Object settingsSource) {
        final Object id;
        if (isPhysicsSettingsSource(settingsSource)) {
            id = handles.physicsSettingsId().invoke(settingsSource);
        } else if (isMotionSyncSettingSource(settingsSource)) {
            id = handles.motionSyncId().invoke(settingsSource);
        } else {
            return null;
        }
        return id == null ? null : (String) handles.idString().invoke(id);
    }

    String settingsName(final Object settingsSource) {
        final Object name;
        if (isPhysicsSettingsSource(settingsSource)) {
            name = handles.physicsSettingsName().invoke(settingsSource);
        } else if (isMotionSyncSettingSource(settingsSource)) {
            name = handles.motionSyncName().invoke(settingsSource);
        } else {
            return null;
        }
        return name instanceof String text ? text : null;
    }

    /**
     * Behavior-content tokens pinning a settings object — everything a physics
     * evaluation or the serialized {@code physics3.json} depends on, except the
     * settings name and ID the obfuscation pass rewrites. Physics entries carry
     * every input/output/vertex member verbatim; parameter references are
     * resolved through the model's parameter census (GUID → pinned parameter
     * ID), and a reference that cannot be resolved marks the whole signature
     * {@code null} — unpinnable, so the census rejects. Motion sync carries the
     * version plus the mapping and post-processing checksums decomposed so the
     * planned name/ID rewrite does not masquerade as drift (the host's own
     * checksum covers the name).
     */
    List<String> settingsSignature(final Object modelSource, final Object settingsSource) {
        if (isPhysicsSettingsSource(settingsSource)) {
            return physicsSettingsSignature(modelSource, settingsSource);
        }
        if (isMotionSyncSettingSource(settingsSource)) {
            final Object mapping = handles.motionSyncMapping().invoke(settingsSource);
            final Object postProc = handles.motionSyncPostproc().invoke(settingsSource);
            if (mapping == null || postProc == null) {
                return null;
            }
            final List<String> tokens = new ArrayList<>();
            if (hasMotionSyncCorrection) {
                tokens.add("version=" + enumName(handles.motionSyncVersion().invoke(settingsSource)));
            }
            tokens.add("mapping.checksum=" + handles.motionSyncMappingChecksum().invoke(mapping));
            tokens.add(
                    "postproc.checksum=" + handles.motionSyncPostprocChecksum().invoke(postProc));
            return List.copyOf(tokens);
        }
        return null;
    }

    /**
     * Ordered behavior tokens of one physics settings source. The parameter
     * reference in every input/output resolves through {@code modelSource}'s
     * parameter census; a GUID that resolves to no parameter makes the setting
     * unpinnable ({@code null}) — a reference the export cannot preserve must
     * never slip through.
     */
    private List<String> physicsSettingsSignature(final Object modelSource, final Object settingsSource) {
        final Map<String, String> parameterIds = parameterIdsByGuid(modelSource);
        if (parameterIds == null) {
            return null;
        }
        final List<String> tokens = new ArrayList<>();
        tokens.add("enable=" + model.flagValue(handles.physicsSettingsEnable(), settingsSource));
        tokens.add("normalization.position=" + floatToken(handles.physicsSettingsNormPosMin(), settingsSource)
                + "|" + floatToken(handles.physicsSettingsNormPosDefault(), settingsSource)
                + "|" + floatToken(handles.physicsSettingsNormPosMax(), settingsSource));
        tokens.add("normalization.angle=" + floatToken(handles.physicsSettingsNormAngleMin(), settingsSource)
                + "|" + floatToken(handles.physicsSettingsNormAngleDefault(), settingsSource)
                + "|" + floatToken(handles.physicsSettingsNormAngleMax(), settingsSource));
        tokens.add("totalAngle=" + floatToken(handles.physicsSettingsTotalAngle(), settingsSource));
        final List<?> inputs = listOf(handles.physicsSettingsInputs().invoke(settingsSource));
        for (int i = 0; i < inputs.size(); i++) {
            final Object input = inputs.get(i);
            if (input == null) {
                return null;
            }
            final String parameterId = physicsParameterId(
                    parameterIds, handles.physicsInputSource().invoke(input));
            if (parameterId == null) {
                return null;
            }
            tokens.add("input." + i + "=" + parameterId
                    + "|" + floatToken(handles.physicsInputWeight(), input)
                    + "|" + enumName(handles.physicsInputType().invoke(input))
                    + "|" + model.flagValue(handles.physicsInputReverse(), input)
                    + "|" + floatToken(handles.physicsInputAngleScale(), input)
                    + "|" + vectorToken(handles.physicsInputTranslationScale().invoke(input)));
        }
        final List<?> outputs = listOf(handles.physicsSettingsOutputs().invoke(settingsSource));
        for (int i = 0; i < outputs.size(); i++) {
            final Object output = outputs.get(i);
            if (output == null) {
                return null;
            }
            final String parameterId = physicsParameterId(
                    parameterIds, handles.physicsOutputDestination().invoke(output));
            if (parameterId == null) {
                return null;
            }
            tokens.add("output." + i + "=" + parameterId
                    + "|" + handles.physicsOutputVertexIndex().invoke(output)
                    + "|" + floatToken(handles.physicsOutputWeight(), output)
                    + "|" + enumName(handles.physicsOutputType().invoke(output))
                    + "|" + model.flagValue(handles.physicsOutputReverse(), output)
                    + "|" + floatToken(handles.physicsOutputAngleScale(), output)
                    + "|" + vectorToken(handles.physicsOutputTranslationScale().invoke(output))
                    + "|" + floatToken(handles.physicsOutputBelowMinimum(), output)
                    + "|" + floatToken(handles.physicsOutputExceededMaximum(), output));
        }
        final List<?> vertices = listOf(handles.physicsSettingsVertices().invoke(settingsSource));
        for (int i = 0; i < vertices.size(); i++) {
            final Object vertex = vertices.get(i);
            if (vertex == null) {
                return null;
            }
            tokens.add("vertex." + i + "="
                    + vectorToken(handles.physicsVertexPosition().invoke(vertex))
                    + "|" + floatToken(handles.physicsVertexMobility(), vertex)
                    + "|" + floatToken(handles.physicsVertexDelay(), vertex)
                    + "|" + floatToken(handles.physicsVertexAcceleration(), vertex)
                    + "|" + floatToken(handles.physicsVertexRadius(), vertex));
        }
        return List.copyOf(tokens);
    }

    /**
     * Parameter GUID → ID map over the model's parameter census; {@code null}
     * when any parameter source is unreadable — the census rejects rather than
     * silently tolerating an unresolvable physics reference.
     */
    private Map<String, String> parameterIdsByGuid(final Object modelSource) {
        final Map<String, String> ids = new LinkedHashMap<>();
        for (Object parameter : model.allParameters(modelSource)) {
            final String guid = parameterSourceGuid(parameter);
            final String id = model.parameterSourceIdString(parameter);
            if (guid == null || guid.isBlank() || id == null || id.isBlank()) {
                return null;
            }
            ids.put(guid, id);
        }
        return ids;
    }

    /**
     * Resolves a physics input/output parameter GUID to its pinned parameter
     * ID; {@code null} when the reference cannot be resolved (fail-closed).
     */
    private String physicsParameterId(final Map<String, String> parameterIds, final Object parameterGuid) {
        final String guid = parameterGuid == null ? null : model.readGuid(parameterGuid);
        return guid == null ? null : parameterIds.get(guid);
    }

    /** Numeric member rendered as a signature token value. */
    private String floatToken(final VerifiedMethodCallSite callSite, final Object source) {
        return String.valueOf(callSite.invoke(source));
    }

    /** {@code GVector2} rendered as {@code x,y}. */
    private String vectorToken(final Object vector) {
        if (vector == null) {
            return "null";
        }
        return handles.vector2X().invoke(vector) + "," + handles.vector2Y().invoke(vector);
    }

    /**
     * Physics settings set tokens — effective forces, FPS, and the selected
     * settings GUID pinned at the set level. A model with no physics settings
     * contributes no tokens; a model whose physics settings exist but whose
     * set cannot be read is unpinnable ({@code null} → reject).
     */
    List<String> physicsSettingsSetSignature(final Object modelSource) {
        final Object set = handles.modelSourceClass().isInstance(modelSource)
                ? handles.msPhysicsSettingsSet().invoke(modelSource)
                : null;
        if (set == null) {
            return model.allPhysicsSettings(modelSource).isEmpty() ? List.of() : null;
        }
        final Object gravity = handles.physicsSetGravity().invoke(set);
        final Object wind = handles.physicsSetWind().invoke(set);
        return List.of(
                "gravity=" + vectorToken(gravity),
                "wind=" + vectorToken(wind),
                "fps=" + handles.physicsSetFps().invoke(set),
                "selected=" + model.readGuid(handles.physicsSetSelected().invoke(set)));
    }

    /**
     * GUID string of a parameter source — physics input/output entries hold
     * parameter references as {@code CParameterGuid}, so the census needs the
     * GUID to resolve the pinned parameter ID.
     */
    String parameterSourceGuid(final Object parameterSource) {
        if (!handles.parameterClass().isInstance(parameterSource)) {
            return null;
        }
        return model.readGuid(handles.parameterSourceGuid().invoke(parameterSource));
    }

    /**
     * Rewrites a settings source's local name on the disposable copy —
     * obfuscation only; never called on the authoring document.
     */
    void setSettingsName(final Object settingsSource, final String name) {
        if (isPhysicsSettingsSource(settingsSource)) {
            handles.physicsSettingsSetName().invoke(settingsSource, Objects.requireNonNull(name, "name"));
            return;
        }
        if (isMotionSyncSettingSource(settingsSource)) {
            handles.motionSyncSetName().invoke(settingsSource, Objects.requireNonNull(name, "name"));
            return;
        }
        throw new IllegalStateException("object is not a settings source");
    }

    /**
     * Rewrites a settings source's ID on the disposable copy. Physics IDs are
     * replaced through the typed setter with a rebuilt {@code CPhysicsSettingId};
     * motion-sync exposes no setter, so its private {@code _id} field is written
     * through the verified field pin (non-static, non-final). The GUID is never
     * touched — the obfuscation token derives from it.
     */
    void setSettingsId(final Object settingsSource, final String idString) {
        Objects.requireNonNull(idString, "idString");
        if (isPhysicsSettingsSource(settingsSource)) {
            handles.physicsSettingsSetId()
                    .invoke(settingsSource, handles.physicsSettingIdCreate().construct(idString));
            return;
        }
        if (isMotionSyncSettingSource(settingsSource)) {
            handles.motionSyncIdField()
                    .write(settingsSource, handles.motionSyncIdCreate().construct(idString));
            return;
        }
        throw new IllegalStateException("object is not a settings source");
    }
}
