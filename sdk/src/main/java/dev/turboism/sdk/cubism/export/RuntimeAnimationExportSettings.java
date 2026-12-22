package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable settings controlling which Cubism runtime animation assets are exported and their
 * format-specific metadata.
 *
 * @param baseName safe filename stem used to name emitted assets (e.g. {@code "Idle"})
 * @param kinds non-empty set of runtime asset kinds to emit
 * @param fadeInTime default fade-in duration in seconds ({@code >= 0})
 * @param fadeOutTime default fade-out duration in seconds ({@code >= 0})
 * @param expressionParameters optional explicit parameter entries for {@code .exp3.json}; when
 *     empty, parameters are derived from the scene's parameter tracks
 * @param poseGroups part groups for {@code .pose3.json}
 * @param userData optional explicit entries for {@code .userdata3.json}; when empty, entries are
 *     derived from the scene's timeline markers
 */
@CubismEditor
public record RuntimeAnimationExportSettings(
        String baseName,
        Set<RuntimeAnimationAssetKind> kinds,
        double fadeInTime,
        double fadeOutTime,
        List<ExpressionParameter> expressionParameters,
        List<List<PosePart>> poseGroups,
        List<UserDataEntry> userData) {

    private static final Set<String> VALID_BLENDS = Set.of("Add", "Multiply", "Overwrite");

    public RuntimeAnimationExportSettings {
        Objects.requireNonNull(baseName, "baseName");
        final String trimmed = baseName.strip();
        if (trimmed.isEmpty()
                || trimmed.length() > 128
                || trimmed.contains("/")
                || trimmed.contains("\\")
                || trimmed.contains("..")
                || trimmed.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("baseName must be a safe non-blank stem");
        }
        baseName = trimmed;

        Objects.requireNonNull(kinds, "kinds");
        if (kinds.isEmpty()) {
            throw new IllegalArgumentException("kinds must not be empty");
        }
        kinds = Set.copyOf(EnumSet.copyOf(kinds));

        if (!Double.isFinite(fadeInTime) || fadeInTime < 0.0) {
            throw new IllegalArgumentException("fadeInTime must be finite and >= 0");
        }
        if (!Double.isFinite(fadeOutTime) || fadeOutTime < 0.0) {
            throw new IllegalArgumentException("fadeOutTime must be finite and >= 0");
        }

        expressionParameters = List.copyOf(Objects.requireNonNull(expressionParameters, "expressionParameters"));
        Objects.requireNonNull(poseGroups, "poseGroups");
        poseGroups = poseGroups.stream()
                .map(group -> List.copyOf(Objects.requireNonNull(group, "poseGroup")))
                .toList();
        userData = List.copyOf(Objects.requireNonNull(userData, "userData"));
    }

    /** Convenience settings exporting only {@code .motion3.json} with default fade timings. */
    public static RuntimeAnimationExportSettings motionOnly(final String baseName) {
        return new RuntimeAnimationExportSettings(
                baseName, Set.of(RuntimeAnimationAssetKind.MOTION3), 0.5, 0.5, List.of(), List.of(), List.of());
    }

    /**
     * One parameter blend entry in a Cubism {@code .exp3.json} file.
     *
     * @param id parameter identifier
     * @param value target parameter value
     * @param blend Cubism blend mode ({@code "Add"}, {@code "Multiply"}, or {@code "Overwrite"})
     */
    @CubismEditor
    public record ExpressionParameter(String id, double value, String blend) {
        public ExpressionParameter {
            Objects.requireNonNull(id, "id");
            if (id.isBlank()) {
                throw new IllegalArgumentException("expression parameter id must not be blank");
            }
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("expression parameter value must be finite");
            }
            Objects.requireNonNull(blend, "blend");
            if (!VALID_BLENDS.contains(blend)) {
                throw new IllegalArgumentException("blend must be one of Add, Multiply, or Overwrite");
            }
        }
    }

    /**
     * One part entry inside a Cubism {@code .pose3.json} group.
     *
     * @param id part identifier
     * @param link linked part identifiers toggled alongside this part
     */
    @CubismEditor
    public record PosePart(String id, List<String> link) {
        public PosePart {
            Objects.requireNonNull(id, "id");
            if (id.isBlank()) {
                throw new IllegalArgumentException("pose part id must not be blank");
            }
            Objects.requireNonNull(link, "link");
            for (String linked : link) {
                if (linked == null || linked.isBlank()) {
                    throw new IllegalArgumentException("pose linked part id must not be blank");
                }
            }
            link = List.copyOf(link);
        }
    }

    /**
     * One entry in a Cubism {@code .userdata3.json} file.
     *
     * @param target Cubism target kind (e.g. {@code "ArtMesh"}, {@code "Part"}, {@code "Parameter"})
     * @param id target identifier
     * @param value user data payload string
     */
    @CubismEditor
    public record UserDataEntry(String target, String id, String value) {
        public UserDataEntry {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(value, "value");
            if (target.isBlank()) {
                throw new IllegalArgumentException("userData target must not be blank");
            }
            if (id.isBlank()) {
                throw new IllegalArgumentException("userData id must not be blank");
            }
        }
    }
}
