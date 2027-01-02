package dev.turboism.exportsettings.orchestration;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.io.RecursiveDeletes;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.moc3.Moc3ArtMeshMerger;
import dev.turboism.exportsettings.watermark.HardeningParameterExpectation;
import dev.turboism.exportsettings.watermark.ProtectedExportHardener;
import dev.turboism.exportsettings.watermark.ProtectedExportSidecarJson;
import dev.turboism.exportsettings.watermark.ProtectedExportWatermark;
import dev.turboism.exportsettings.watermark.ProtectedExportWatermarkReceipts;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.core.MocConsistency;
import dev.turboism.sdk.cubism.core.MocData;
import dev.turboism.sdk.cubism.core.MocLoader;
import dev.turboism.sdk.cubism.core.OwnedMoc;
import dev.turboism.sdk.cubism.core.OwnedModel;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Staged-output validation and all-or-nothing publication for protected export.
 *
 * <p>The native worker writes wholly into a task-owned staging directory; this class is
 * the publication boundary. Validation requires every reported output to be a non-empty regular file under the
 * staged pick's parent directory, every {@code .moc3} to load through the verified Core runtime, and every {@code
 * *.model3.json} FileReferences entry to resolve inside staging. Only after validation does {@link #publish} copy
 * the complete set to the user's real destination.</p>
 */
public final class ProtectedExportStaging {

    /**
     * Expected identity + content of one physics settings entry in a staged {@code physics3.json}: the planned
     * obfuscation tokens (ID and dictionary name) plus the ordered behavior-content signature captured from the
     * bound copy's census. Validation parses the signature back into fields and requires the artifact to
     * reproduce every serialized value — only the identity tokens may differ from the authored document.
     * @param idToken the id token
     * @param nameToken the name token
     * @param signature the signature
     */
    public record PhysicsSettingExpectation(String idToken, String nameToken, List<String> signature) {
        /**
         * Creates a new {@code PhysicsSettingExpectation} instance.
         * @param idToken the id token
         * @param nameToken the name token
         * @param signature the signature
         */
        public PhysicsSettingExpectation {
            idToken = Objects.requireNonNull(idToken, "idToken");
            nameToken = Objects.requireNonNull(nameToken, "nameToken");
            signature = signature == null ? List.of() : List.copyOf(signature);
        }
    }

    /** Move primitive — {@code Files.move} in production, replaceable in tests. */
    interface MoveOp {
        void move(Path source, Path target) throws IOException;
    }

    /** Texture watermark extractor seam — {@link ProtectedExportWatermark#extractFromPng} in production. */
    @FunctionalInterface
    interface TextureWatermarkExtractor {
        ProtectedExportWatermark.ExtractionResult extract(Path pngPath) throws IOException;
    }

    /**
     * Suppressed diagnostic attached to a publish failure when the rollback could not prove full restoration:
     * carries the retained scratch directory verbatim so a report can surface a usable recovery location
     * regardless of generic diagnostic truncation or suppressed-entry caps.
     */
    static final class RetainedRecoveryException extends IOException {
        private static final long serialVersionUID = 1L;
        private final String retainedPath;

        RetainedRecoveryException(final Path retainedPath) {
            super("protected-export rollback incomplete; recovery material retained at " + retainedPath);
            this.retainedPath = retainedPath.toString();
        }

        String retainedPath() {
            return retainedPath;
        }
    }

    /**
     * Runtime-private parameter write seam on an owned Core model. Production wires the adapter's owned-Moc
     * runtime; the public SDK projection stays read-only. Implementations must throw when the model is foreign,
     * closed, or the parameter is absent.
     */
    public interface CoreParameterWriter {
        /**
         * Writes {@code value} into {@code parameterId} on the owned model, bypassing SDK read-only projection.
         * @param model the model
         * @param parameterId the parameter id
         * @param value the value
         */
        void writeParameterValue(OwnedModel model, String parameterId, float value);
    }

    /**
     * One deterministic sample step: set {@code parameterId} to {@code value}.
     * @param parameterId the parameter id
     * @param value the value
     */
    public record BehaviorSample(String parameterId, float value) {
        /**
         * Creates a new {@code BehaviorSample} instance.
         * @param parameterId the parameter id
         * @param value the value
         */
        public BehaviorSample {
            parameterId = Objects.requireNonNull(parameterId, "parameterId");
            if (parameterId.isBlank()) {
                throw new IllegalArgumentException("parameterId must not be blank");
            }
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException("value must be finite");
            }
        }
    }

    /**
     * Host-side evaluated geometry captured on the disposable copy under a caller-chosen stable key: the
     * pre-flatten snapshot keys frames by the authored ArtMesh source GUID, the post-flatten/post-obfuscation
     * snapshot (the exact state the native exporter serializes) keys frames by the planned drawable-ID token.
     * {@code baseline} holds positions at parameter defaults; {@code frames} holds, per sample step in {@code
     * samples}, key → evaluated vertex positions. Validation replays the identical sequence on the staged {@code
     * .moc3} through the owned Core runtime and compares element-wise.
     * @param samples the samples
     * @param baseline the baseline
     * @param frames the frames
     */
    public record BehaviorSnapshot(
            List<BehaviorSample> samples, Map<String, float[]> baseline, List<Map<String, float[]>> frames) {
        /**
         * Creates a new {@code BehaviorSnapshot} instance.
         * @param samples the samples
         * @param baseline the baseline
         * @param frames the frames
         */
        public BehaviorSnapshot {
            samples = samples == null ? List.of() : List.copyOf(samples);
            baseline = baseline == null ? Map.of() : Map.copyOf(baseline);
            frames = frames == null ? List.of() : List.copyOf(frames);
            if (frames.size() != samples.size()) {
                throw new IllegalArgumentException("frames must align with samples");
            }
        }
    }

    /**
     * Outcome of a staged-output validation.
     * @param valid whether valid is enabled
     * @param failureKey the failure key
     * @param failureDetail the failure detail
     * @param stagedFiles the staged files
     */
    public record Validation(boolean valid, String failureKey, String failureDetail, List<Path> stagedFiles) {
        static Validation ok(final List<Path> files) {
            return new Validation(true, null, null, List.copyOf(files));
        }

        static Validation rejected(final String failureKey) {
            return rejected(failureKey, null);
        }

        static Validation rejected(final String failureKey, final String failureDetail) {
            return new Validation(false, failureKey, failureDetail, List.of());
        }
    }

    /** Post-export hardening verification metadata supplied when artifact hardening ran. */
    public record HardeningValidation(
            Map<String, String> parameterIdRemap,
            boolean allowSurvivingDeformers,
            Set<String> expectedDeformerIds,
            Map<String, List<Moc3ArtMeshMerger.MergedSlice>> mergeProvenance,
            boolean verifyGeometricWatermark,
            boolean verifyTextureWatermark,
            String expectedWatermarkTagHex,
            int expectedWatermarkFlags,
            ProtectedExportWatermarkReceipts.ReceiptSet preVerifiedWatermarks) {

        static final HardeningValidation NONE =
                new HardeningValidation(Map.of(), false, Set.of(), Map.of(), false, false, "", 0);

        /**
         * Creates a hardening validation spec with empty pre-verified watermark receipts.
         *
         * @param parameterIdRemap original-to-obfuscated parameter ID remap
         * @param allowSurvivingDeformers whether surviving deformers are permitted
         * @param expectedDeformerIds expected surviving deformer IDs
         * @param mergeProvenance ArtMesh merge provenance by drawable ID
         * @param verifyGeometricWatermark whether to verify geometric watermark
         * @param verifyTextureWatermark whether to verify texture watermark
         * @param expectedWatermarkTagHex expected 48-bit watermark tag hex
         * @param expectedWatermarkFlags expected watermark flags bitmask
         */
        public HardeningValidation(
                final Map<String, String> parameterIdRemap,
                final boolean allowSurvivingDeformers,
                final Set<String> expectedDeformerIds,
                final Map<String, List<Moc3ArtMeshMerger.MergedSlice>> mergeProvenance,
                final boolean verifyGeometricWatermark,
                final boolean verifyTextureWatermark,
                final String expectedWatermarkTagHex,
                final int expectedWatermarkFlags) {
            this(
                    parameterIdRemap,
                    allowSurvivingDeformers,
                    expectedDeformerIds,
                    mergeProvenance,
                    verifyGeometricWatermark,
                    verifyTextureWatermark,
                    expectedWatermarkTagHex,
                    expectedWatermarkFlags,
                    ProtectedExportWatermarkReceipts.ReceiptSet.EMPTY);
        }

        /**
         * Builds a hardening validation specification from a completed hardening outcome.
         *
         * @param outcome completed hardening outcome
         * @return validation specification matching {@code outcome}
         */
        public static HardeningValidation fromOutcome(final ProtectedExportHardener.HardenedOutcome outcome) {
            return new HardeningValidation(
                    outcome.parameterIdRemap(),
                    outcome.allowSurvivingDeformers(),
                    outcome.expectedDeformerIds(),
                    outcome.mergeProvenance(),
                    outcome.verifyGeometricWatermark(),
                    outcome.verifyTextureWatermark(),
                    outcome.expectedWatermarkTagHex(),
                    outcome.expectedWatermarkFlags(),
                    outcome.preVerifiedWatermarks());
        }

        /**
         * Defensively copies collections and normalizes nullable fields.
         *
         * @param parameterIdRemap original-to-obfuscated parameter ID remap
         * @param allowSurvivingDeformers whether surviving deformers are permitted
         * @param expectedDeformerIds expected surviving deformer IDs
         * @param mergeProvenance ArtMesh merge provenance by drawable ID
         * @param verifyGeometricWatermark whether to verify geometric watermark
         * @param verifyTextureWatermark whether to verify texture watermark
         * @param expectedWatermarkTagHex expected 48-bit watermark tag hex
         * @param expectedWatermarkFlags expected watermark flags bitmask
         * @param preVerifiedWatermarks receipts already verified in memory
         */
        public HardeningValidation {
            parameterIdRemap = parameterIdRemap == null ? Map.of() : Map.copyOf(parameterIdRemap);
            expectedDeformerIds = expectedDeformerIds == null ? Set.of() : Set.copyOf(expectedDeformerIds);
            mergeProvenance = mergeProvenance == null ? Map.of() : Map.copyOf(mergeProvenance);
            expectedWatermarkTagHex = expectedWatermarkTagHex == null ? "" : expectedWatermarkTagHex;
            preVerifiedWatermarks = preVerifiedWatermarks == null
                    ? ProtectedExportWatermarkReceipts.ReceiptSet.EMPTY
                    : preVerifiedWatermarks;
        }
    }

    /** Per-element absolute tolerance for evaluated-geometry comparison. */
    static final float BEHAVIOR_TOLERANCE = 1e-3f;

    private final MocLoader mocLoader;
    private final CoreParameterWriter parameterWriter;
    private final MoveOp moveOp;
    private final TextureWatermarkExtractor textureWatermarkExtractor;
    private final ObjectMapper json = RuntimeJson.standard();

    /**
     * Creates a new {@code ProtectedExportStaging} instance.
     * @param mocLoader the moc loader
     */
    public ProtectedExportStaging(final MocLoader mocLoader) {
        this(mocLoader, null);
    }

    /**
     * Creates a new {@code ProtectedExportStaging} instance.
     * @param mocLoader the moc loader
     * @param parameterWriter the parameter writer
     */
    public ProtectedExportStaging(final MocLoader mocLoader, final CoreParameterWriter parameterWriter) {
        this(
                mocLoader,
                parameterWriter,
                (source, target) -> Files.move(source, target, StandardCopyOption.REPLACE_EXISTING),
                ProtectedExportWatermark::extractFromPng);
    }

    /** Test seam: drives the atomic publish through an injected move. */
    ProtectedExportStaging(final MocLoader mocLoader, final CoreParameterWriter parameterWriter, final MoveOp moveOp) {
        this(mocLoader, parameterWriter, moveOp, ProtectedExportWatermark::extractFromPng);
    }

    /** Test seam: drives publish and texture watermark extraction through injected hooks. */
    ProtectedExportStaging(
            final MocLoader mocLoader,
            final CoreParameterWriter parameterWriter,
            final MoveOp moveOp,
            final TextureWatermarkExtractor textureWatermarkExtractor) {
        this.mocLoader = mocLoader; // may be null; validated lazily when a moc3 is staged
        this.parameterWriter = parameterWriter; // null disables the behavior oracle
        this.moveOp = Objects.requireNonNull(moveOp, "moveOp");
        this.textureWatermarkExtractor = Objects.requireNonNull(textureWatermarkExtractor, "textureWatermarkExtractor");
    }

    /**
     * Validates the native worker's staged output.
     *
     * <p>Beyond file integrity, the loaded moc3 must prove the session's identity
     * contract: every exported drawable ID is one of the planned obfuscation tokens, parameter and part IDs
     * exactly match the copy's census, and no deformer survives the flatten pass into the output.</p>
     * @param stagedPick the redirected staging {@code File} the worker wrote beside
     * @param reportedPaths absolute output paths reported by the native callback
     * @param expectedDrawableIds planned obfuscation tokens; staged drawable IDs must
     * be a subset (unplaced ArtMeshes are legitimately dropped by the exporter)
     * @param expectedParameters parameter ID → expected contract (range, default,
     * repeat, baked key positions); staged parameters must match every field
     * @param expectedPartIds the copy's part ID set; staged must equal it
     * @param expectedGlueIds the copy's Glue ID set; staged must carry them
     * verbatim — Glue is pass-through, never re-identified
     * @param expectedPhysicsSettings expected physics settings in the host's
     * settings-list order (token pair + behavior signature); when the native flow emitted a {@code physics3.json}
     * (the user's own physics output checkbox governs whether it is written at all) its settings must carry only
     * non-authored IDs — the writer's canonical {@code PhysicsSetting<i>} positions or the planned tokens — and
     * every serialized value must equal the censused content item-wise
     * @param expectedPhysicsSet physics settings-set tokens (gravity, wind,
     * fps); the staged {@code Meta.EffectiveForces} must reproduce them
     * @param behavior host-side evaluated-geometry oracle captured post-flatten;
     * when non-null the staged model must reproduce it under the identical parameter-sample replay, or validation
     * fails closed
     * @return the validate
     */
    public Validation validate(
            final File stagedPick,
            final List<String> reportedPaths,
            final Set<String> expectedDrawableIds,
            final Map<String, HardeningParameterExpectation> expectedParameters,
            final Set<String> expectedPartIds,
            final Set<String> expectedGlueIds,
            final List<PhysicsSettingExpectation> expectedPhysicsSettings,
            final List<String> expectedPhysicsSet,
            final BehaviorSnapshot behavior) {
        return validate(
                stagedPick,
                reportedPaths,
                expectedDrawableIds,
                expectedParameters,
                expectedPartIds,
                expectedGlueIds,
                expectedPhysicsSettings,
                expectedPhysicsSet,
                behavior,
                HardeningValidation.NONE);
    }

    /** Validates staged output with optional post-export hardening and watermark verification metadata. */
    Validation validate(
            final File stagedPick,
            final List<String> reportedPaths,
            final Set<String> expectedDrawableIds,
            final Map<String, HardeningParameterExpectation> expectedParameters,
            final Set<String> expectedPartIds,
            final Set<String> expectedGlueIds,
            final List<PhysicsSettingExpectation> expectedPhysicsSettings,
            final List<String> expectedPhysicsSet,
            final BehaviorSnapshot behavior,
            final HardeningValidation hardening) {
        final HardeningValidation checks = hardening == null ? HardeningValidation.NONE : hardening;
        if (stagedPick == null || reportedPaths == null || reportedPaths.isEmpty()) {
            return Validation.rejected("protected-export.staging-empty");
        }
        final Path stagedParent =
                stagedPick.toPath().toAbsolutePath().normalize().getParent();
        if (stagedParent == null) {
            return Validation.rejected("protected-export.staging-root-missing");
        }

        final Set<Path> staged = new LinkedHashSet<>();
        for (String reported : reportedPaths) {
            final Path path;
            try {
                path = Path.of(reported).toAbsolutePath().normalize();
            } catch (RuntimeException failure) {
                return Validation.rejected("protected-export.staging-path-invalid");
            }
            if (!path.startsWith(stagedParent)) {
                return Validation.rejected("protected-export.staging-path-escape");
            }
            try {
                if (!Files.isRegularFile(path) || Files.size(path) <= 0L) {
                    return Validation.rejected("protected-export.staging-file-missing");
                }
            } catch (IOException failure) {
                return Validation.rejected("protected-export.staging-file-unreadable");
            }
            staged.add(path);
        }

        boolean sawMoc = false;
        boolean verifiedTextureWatermark = checks.verifyTextureWatermark()
                && ProtectedExportWatermarkReceipts.hasVerifiedStagedTexture(staged, checks.preVerifiedWatermarks());
        for (Path path : staged) {
            final String name = path.getFileName().toString();
            if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".moc3")) {
                sawMoc = true;
                final MocFailure failure = validateMoc(
                        path,
                        expectedDrawableIds,
                        expectedParameters,
                        expectedPartIds,
                        expectedGlueIds,
                        behavior,
                        checks);
                if (failure != null) {
                    return Validation.rejected(failure.key(), failure.detail());
                }
            } else if (name.endsWith(".model3.json")) {
                if (!ProtectedExportSidecarJson.validateModelJsonReferences(json, path, staged)) {
                    return Validation.rejected("protected-export.model3-invalid");
                }
            } else if (name.endsWith(".physics3.json")) {
                // Physics settings carry obfuscated identities but untouched
                // behavior: when a physics3.json was staged, its setting IDs
                // must be exactly the planned tokens and every serialized value
                // must reproduce the census — parameter references included.
                final MocFailure physics = ProtectedExportPhysics3Validator.validatePhysics3(
                        json, path, expectedPhysicsSettings, expectedPhysicsSet, checks.parameterIdRemap());
                if (physics != null) {
                    return Validation.rejected(physics.key(), physics.detail());
                }
            } else if (checks.verifyTextureWatermark()
                    && !verifiedTextureWatermark
                    && name.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
                try {
                    if (textureWatermarkExtractor
                            .extract(path)
                            .matchesTag(checks.expectedWatermarkFlags(), checks.expectedWatermarkTagHex())) {
                        verifiedTextureWatermark = true;
                    }
                } catch (IOException failure) {
                    return Validation.rejected("protected-export.watermark-texture-unreadable", failure.getMessage());
                }
            }
        }
        if (!sawMoc) {
            return Validation.rejected("protected-export.moc3-missing");
        }
        if (checks.verifyTextureWatermark() && !verifiedTextureWatermark) {
            return Validation.rejected("protected-export.watermark-texture-unverified");
        }
        return Validation.ok(new ArrayList<>(staged));
    }

    /**
     * Loads the staged moc3 through the verified Core runtime and asserts the session's identity contract
     * materialized: drawable IDs ⊆ planned obfuscation tokens, parameter/part IDs exactly preserved, zero
     * deformers left after flatten, and every staged parameter's evaluable contract (range, default, repeat,
     * baked key positions) identical to the pre-mutation census.
     */
    private MocFailure validateMoc(
            final Path path,
            final Set<String> expectedDrawableIds,
            final Map<String, HardeningParameterExpectation> expectedParameters,
            final Set<String> expectedPartIds,
            final Set<String> expectedGlueIds,
            final BehaviorSnapshot behavior,
            final HardeningValidation hardening) {
        if (mocLoader == null) {
            return new MocFailure("protected-export.moc3-loader-absent", null);
        }
        try {
            byte[] bytes = Files.readAllBytes(path);
            final boolean geoPreVerified = hardening.verifyGeometricWatermark()
                    && ProtectedExportWatermarkReceipts.matchesMocReceipt(
                            path, bytes, hardening.preVerifiedWatermarks());
            final MocData mocData = MocData.copyOf(bytes);
            if (geoPreVerified) {
                bytes = null;
            }
            try (OwnedMoc moc = mocLoader.load(mocData)) {
                if (moc == null) {
                    return new MocFailure("protected-export.moc3-null", null);
                }
                if (moc.consistency() != MocConsistency.CONSISTENT) {
                    return new MocFailure("protected-export.moc3-inconsistent", "consistency=" + moc.consistency());
                }
                try (var model = moc.instantiateModel()) {
                    if (model == null) {
                        return new MocFailure("protected-export.moc3-model-null", null);
                    }
                    final Set<String> drawableIds = model.drawables().stream()
                            .map(d -> d.id())
                            .collect(Collectors.toCollection(LinkedHashSet::new));
                    if (!expectedDrawableIds.containsAll(drawableIds)) {
                        return new MocFailure(
                                "protected-export.moc3-drawable-ids",
                                "unexpected=" + bounded(diff(drawableIds, expectedDrawableIds)));
                    }
                    final Set<String> parameterIds = model.parameters().stream()
                            .map(p -> p.id())
                            .collect(Collectors.toCollection(LinkedHashSet::new));
                    if (!parameterIds.equals(expectedParameters.keySet())) {
                        return new MocFailure(
                                "protected-export.moc3-parameter-ids",
                                setDiffDetail(parameterIds, expectedParameters.keySet()));
                    }
                    final MocFailure contract = validateParameterContracts(model.parameters(), expectedParameters);
                    if (contract != null) {
                        return contract;
                    }
                    final MocFailure behaviorDrift = ProtectedExportBehaviorValidator.validateBehavior(
                            parameterWriter, model, behavior, hardening);
                    if (behaviorDrift != null) {
                        return behaviorDrift;
                    }
                    final Set<String> partIds = model.parts().stream()
                            .map(p -> p.id())
                            .collect(Collectors.toCollection(LinkedHashSet::new));
                    if (!partIds.equals(expectedPartIds)) {
                        return new MocFailure(
                                "protected-export.moc3-part-ids", setDiffDetail(partIds, expectedPartIds));
                    }
                    if (!hardening.allowSurvivingDeformers()) {
                        if (!model.deformers().isEmpty()) {
                            final Set<String> deformerIds = model.deformers().stream()
                                    .map(d -> d.id())
                                    .collect(Collectors.toCollection(LinkedHashSet::new));
                            return new MocFailure(
                                    "protected-export.moc3-deformers-remain", "remaining=" + bounded(deformerIds));
                        }
                    } else if (!model.deformers().isEmpty()) {
                        final Set<String> deformerIds = model.deformers().stream()
                                .map(d -> d.id())
                                .collect(Collectors.toCollection(LinkedHashSet::new));
                        if (!hardening.expectedDeformerIds().containsAll(deformerIds)) {
                            return new MocFailure(
                                    "protected-export.moc3-deformer-ids",
                                    "unexpected=" + bounded(diff(deformerIds, hardening.expectedDeformerIds())));
                        }
                    }
                    final Set<String> glueIds = model.glues().stream()
                            .map(g -> g.id())
                            .collect(Collectors.toCollection(LinkedHashSet::new));
                    if (!glueIds.equals(expectedGlueIds)) {
                        return new MocFailure(
                                "protected-export.moc3-glue-ids", setDiffDetail(glueIds, expectedGlueIds));
                    }
                    if (hardening.verifyGeometricWatermark() && !geoPreVerified) {
                        final ProtectedExportWatermark.ExtractionResult extracted =
                                ProtectedExportWatermark.extractFromMoc3(bytes);
                        if (!extracted.matchesTag(
                                hardening.expectedWatermarkFlags(), hardening.expectedWatermarkTagHex())) {
                            return new MocFailure(
                                    "protected-export.watermark-moc3-unverified",
                                    "reason=" + extracted.failureReason()
                                            + " covered=" + extracted.coveredBits()
                                            + " tag=" + extracted.tagHex());
                        }
                    }
                    return null;
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            final String message = failure.getMessage();
            return new MocFailure(
                    "protected-export.moc3-invalid",
                    failure.getClass().getSimpleName() + ": "
                            + (message == null ? "" : message.substring(0, Math.min(160, message.length()))));
        }
    }

    /**
     * Per-parameter behavior check: the staged moc3 must carry the same evaluable contract the copy's source
     * census recorded — range, default and repeat flag are exact; key positions are asserted one-sided (staged ⊆
     * the post-mutation authored union) because authored positions bound on carriers that do not serialize into
     * moc3 legitimately drop from the output. Parameters without recorded key positions keep the contract check
     * only — an unbound parameter may legitimately serialize a different implicit key list.
     */
    private MocFailure validateParameterContracts(
            final List<dev.turboism.sdk.cubism.core.OwnedParameter> stagedParameters,
            final Map<String, HardeningParameterExpectation> expectedParameters) {
        for (var staged : stagedParameters) {
            final HardeningParameterExpectation expected = expectedParameters.get(staged.id());
            if (expected == null) {
                return new MocFailure(
                        "protected-export.moc3-parameter-contract", "unplanned parameter id=" + staged.id());
            }
            final StringBuilder drift = new StringBuilder();
            if (Float.compare(staged.minimumValue(), expected.minimumValue()) != 0) {
                drift.append("min ")
                        .append(staged.minimumValue())
                        .append("!=")
                        .append(expected.minimumValue())
                        .append(';');
            }
            if (Float.compare(staged.maximumValue(), expected.maximumValue()) != 0) {
                drift.append("max ")
                        .append(staged.maximumValue())
                        .append("!=")
                        .append(expected.maximumValue())
                        .append(';');
            }
            if (Float.compare(staged.defaultValue(), expected.defaultValue()) != 0) {
                drift.append("default ")
                        .append(staged.defaultValue())
                        .append("!=")
                        .append(expected.defaultValue())
                        .append(';');
            }
            if (expected.repeat() != null
                    && staged.repeat().isPresent()
                    && !staged.repeat().orElseThrow().equals(expected.repeat())) {
                drift.append("repeat ")
                        .append(staged.repeat().orElseThrow())
                        .append("!=")
                        .append(expected.repeat())
                        .append(';');
            }
            if (!expected.keys().isEmpty()) {
                // One-sided bound: every staged key position must come from an
                // authored binding on the post-flatten copy. The reverse is not
                // asserted — authored positions bound on non-serializing
                // carriers (consumed deformers, morph content, glue/art-path
                // bindings) legitimately absent from the moc3 key list; binding
                // correctness is the behavior oracle's contract.
                final Set<Float> stagedKeys = new LinkedHashSet<>(staged.keyValues());
                final Set<Float> expectedKeys = new LinkedHashSet<>(expected.keys());
                if (!expectedKeys.containsAll(stagedKeys)) {
                    drift.append("keys unexpected=")
                            .append(bounded(floatDiff(stagedKeys, expectedKeys)))
                            .append(';');
                }
            }
            if (drift.length() > 0) {
                final String detail = "id=" + staged.id() + " " + drift;
                return new MocFailure(
                        "protected-export.moc3-parameter-contract",
                        detail.length() > 160 ? detail.substring(0, 160) : detail);
            }
        }
        return null;
    }

    /** {@code actual \ expected} for float key sets. */
    static Set<Float> floatDiff(final Set<Float> actual, final Set<Float> expected) {
        final Set<Float> out = new LinkedHashSet<>(actual);
        expected.forEach(out::remove);
        return out;
    }

    /** Bounded moc3 rejection: a stable key plus a one-line cause detail. */
    record MocFailure(String key, String detail) {}

    /** {@code actual \ expected} preserving iteration order. */
    static Set<String> diff(final Set<String> actual, final Set<String> expected) {
        final Set<String> out = new LinkedHashSet<>(actual);
        out.removeAll(expected);
        return out;
    }

    /** Both directions of a set mismatch, bounded for the evidence line. */
    private static String setDiffDetail(final Set<String> actual, final Set<String> expected) {
        return "unexpected=" + bounded(diff(actual, expected)) + ",missing=" + bounded(diff(expected, actual));
    }

    /** Joins ids into a bounded {@code [a,b,...]} rendering. */
    static String bounded(final Set<?> ids) {
        final StringBuilder out = new StringBuilder("[");
        boolean first = true;
        for (Object id : ids) {
            if (out.length() > 140) {
                out.append(",+").append(ids.size()).append("]");
                return out.toString();
            }
            if (!first) {
                out.append(',');
            }
            first = false;
            out.append(id == null ? "null" : id.toString());
        }
        return out.append(']').toString();
    }

    /**
     * Compares two behavior snapshots without parameter-ID remapping and returns a drift message, or {@code null}.
     *
     * @param reference reference behavior snapshot
     * @param candidate candidate behavior snapshot
     * @return drift diagnostic message, or {@code null} when within tolerance
     */
    public static String behaviorDrift(final BehaviorSnapshot reference, final BehaviorSnapshot candidate) {
        return ProtectedExportBehaviorValidator.behaviorDrift(reference, candidate, Map.of());
    }

    /**
     * Compares two behavior snapshots with optional parameter-ID remapping and returns a drift message, or {@code null}.
     *
     * @param reference reference behavior snapshot
     * @param candidate candidate behavior snapshot
     * @param guidToToken mapping from original parameter IDs to obfuscated tokens
     * @return drift diagnostic message, or {@code null} when within tolerance
     */
    public static String behaviorDrift(
            final BehaviorSnapshot reference, final BehaviorSnapshot candidate, final Map<String, String> guidToToken) {
        return ProtectedExportBehaviorValidator.behaviorDrift(reference, candidate, guidToToken);
    }

    /**
     * Atomically publishes validated staged outputs to the destination selected by {@code realPick}.
     *
     * @param stagedPick staged export target file
     * @param stagedFiles validated staged files to publish
     * @param realPick final user-selected destination file
     * @return published destination paths
     * @throws IOException if moving or rollback fails
     */
    public List<Path> publish(final File stagedPick, final List<Path> stagedFiles, final File realPick)
            throws IOException {
        return publish(stagedPick, stagedFiles, realPick, moveOp);
    }

    List<Path> publish(final File stagedPick, final List<Path> stagedFiles, final File realPick, final MoveOp moveOp)
            throws IOException {
        return ProtectedExportAtomicPublisher.publish(stagedPick, stagedFiles, realPick, moveOp);
    }

    /**
     * Deletes a staging directory tree using the canonical fail-fast recursive deleter.
     *
     * @param root root path to delete recursively
     * @throws IOException if deletion fails
     */
    public static void deleteRecursively(final Path root) throws IOException {
        RecursiveDeletes.delete(root, RecursiveDeletes.ErrorPolicy.FAIL_FAST);
    }

    /**
     * Deletes a single path if it exists, clearing read-only attributes when needed.
     *
     * @param path path to delete
     * @return {@code true} if the entry existed and was deleted
     * @throws IOException if deletion fails
     */
    public static boolean deleteIfExists(final Path path) throws IOException {
        return ProtectedExportAtomicPublisher.deleteIfExists(path);
    }
}
