package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.AnimationScene;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * @param poseGroups part groups for {@code .pose3.json}; when empty and a model is supplied,
 *     groups are derived from model part hierarchy metadata
 * @param userData optional explicit entries for {@code .userdata3.json}; when empty and a model is
 *     supplied, entries are derived from {@code Drawable#userData()}
 * @param areBeziersRestricted whether Motion3 Bezier control-point times are clamped to each
 *     segment's {@code [t0, t1]} interval
 * @param parameterFadeInTimes optional per-parameter fade-in duration overrides in seconds
 * @param parameterFadeOutTimes optional per-parameter fade-out duration overrides in seconds
 * @param motionUserData optional explicit timed {@code UserData} events for {@code .motion3.json};
 *     distinct from scene timeline markers
 */
@CubismEditor
public record RuntimeAnimationExportSettings(
        String baseName,
        Set<RuntimeAnimationAssetKind> kinds,
        double fadeInTime,
        double fadeOutTime,
        List<ExpressionParameter> expressionParameters,
        List<List<PosePart>> poseGroups,
        List<UserDataEntry> userData,
        boolean areBeziersRestricted,
        Map<String, Double> parameterFadeInTimes,
        Map<String, Double> parameterFadeOutTimes,
        List<MotionUserDataEvent> motionUserData) {

    private static final Set<String> VALID_BLENDS = Set.of("Add", "Multiply", "Overwrite");

    /**
     * Creates export settings using default Bezier clamping ({@code true}) and empty per-parameter
     * fade overrides and motion user-data events.
     *
     * @param baseName safe filename stem used to name emitted assets
     * @param kinds non-empty set of runtime asset kinds to emit
     * @param fadeInTime default fade-in duration in seconds ({@code >= 0})
     * @param fadeOutTime default fade-out duration in seconds ({@code >= 0})
     * @param expressionParameters optional explicit parameter entries for {@code .exp3.json}
     * @param poseGroups part groups for {@code .pose3.json}
     * @param userData optional explicit entries for {@code .userdata3.json}
     */
    public RuntimeAnimationExportSettings(
            final String baseName,
            final Set<RuntimeAnimationAssetKind> kinds,
            final double fadeInTime,
            final double fadeOutTime,
            final List<ExpressionParameter> expressionParameters,
            final List<List<PosePart>> poseGroups,
            final List<UserDataEntry> userData) {
        this(
                baseName,
                kinds,
                fadeInTime,
                fadeOutTime,
                expressionParameters,
                poseGroups,
                userData,
                true,
                Map.of(),
                Map.of(),
                List.of());
    }

    /**
     * Validates and defensively copies all export settings fields.
     *
     * @param baseName safe filename stem used to name emitted assets
     * @param kinds non-empty set of runtime asset kinds to emit
     * @param fadeInTime default fade-in duration in seconds ({@code >= 0})
     * @param fadeOutTime default fade-out duration in seconds ({@code >= 0})
     * @param expressionParameters optional explicit parameter entries for {@code .exp3.json}
     * @param poseGroups part groups for {@code .pose3.json}
     * @param userData optional explicit entries for {@code .userdata3.json}
     * @param areBeziersRestricted whether Motion3 Bezier control-point times are clamped to {@code [t0, t1]}
     * @param parameterFadeInTimes optional per-parameter fade-in duration overrides in seconds
     * @param parameterFadeOutTimes optional per-parameter fade-out duration overrides in seconds
     * @param motionUserData optional explicit timed {@code UserData} events for {@code .motion3.json}
     */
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
        parameterFadeInTimes = copyFadeMap(parameterFadeInTimes, "parameterFadeInTimes");
        parameterFadeOutTimes = copyFadeMap(parameterFadeOutTimes, "parameterFadeOutTimes");
        motionUserData = List.copyOf(Objects.requireNonNull(motionUserData, "motionUserData"));
    }

    private static Map<String, Double> copyFadeMap(final Map<String, Double> source, final String label) {
        Objects.requireNonNull(source, label);
        final Map<String, Double> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : source.entrySet()) {
            final String key = entry.getKey();
            final Double value = entry.getValue();
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException(label + " keys must be non-blank");
            }
            if (value == null || !Double.isFinite(value) || value < 0.0) {
                throw new IllegalArgumentException(label + " values must be finite and >= 0");
            }
            copy.put(key, value);
        }
        return java.util.Collections.unmodifiableMap(copy);
    }

    /**
     * Convenience settings exporting only {@code .motion3.json} with default fade timings.
     *
     * @param baseName the base name
     * @return the motion only
     */
    public static RuntimeAnimationExportSettings motionOnly(final String baseName) {
        return new RuntimeAnimationExportSettings(
                baseName, Set.of(RuntimeAnimationAssetKind.MOTION3), 0.5, 0.5, List.of(), List.of(), List.of());
    }

    /**
     * Convenience settings exporting only {@code .motion3.json} while inheriting fade timings
     * ({@link AnimationScene#fadeInMillis()} / {@link AnimationScene#fadeOutMillis()} converted to
     * seconds) and Bezier restriction ({@link AnimationScene#bezierRestricted()}) from {@code scene}.
     *
     * @param baseName safe filename stem used to name emitted assets
     * @param scene non-null animation scene providing native fade and Bezier restriction defaults
     * @return export settings for {@link RuntimeAnimationAssetKind#MOTION3} inheriting scene metadata
     * @throws NullPointerException when {@code baseName} or {@code scene} is {@code null}
     * @throws IllegalArgumentException when {@code baseName} is invalid or scene fade durations are negative
     */
    public static RuntimeAnimationExportSettings motionOnly(final String baseName, final AnimationScene scene) {
        return fromScene(baseName, Set.of(RuntimeAnimationAssetKind.MOTION3), scene);
    }

    /**
     * Creates export settings for the requested {@code kinds} while inheriting fade timings
     * ({@link AnimationScene#fadeInMillis()} / {@link AnimationScene#fadeOutMillis()} converted to
     * seconds) and Bezier restriction ({@link AnimationScene#bezierRestricted()}) from {@code scene}.
     *
     * @param baseName safe filename stem used to name emitted assets
     * @param kinds non-empty set of runtime asset kinds to emit
     * @param scene non-null animation scene providing native fade and Bezier restriction defaults
     * @return export settings inheriting scene fade and Bezier restriction metadata
     * @throws NullPointerException when {@code baseName}, {@code kinds}, or {@code scene} is {@code null}
     * @throws IllegalArgumentException when {@code baseName}, {@code kinds}, or scene fade durations are invalid
     */
    public static RuntimeAnimationExportSettings fromScene(
            final String baseName, final Set<RuntimeAnimationAssetKind> kinds, final AnimationScene scene) {
        Objects.requireNonNull(scene, "scene");
        return new RuntimeAnimationExportSettings(
                baseName,
                kinds,
                scene.fadeInMillis() / 1000.0,
                scene.fadeOutMillis() / 1000.0,
                List.of(),
                List.of(),
                List.of(),
                scene.bezierRestricted(),
                Map.of(),
                Map.of(),
                List.of());
    }

    /**
     * One timed motion user-data event emitted in {@code .motion3.json} {@code UserData}.
     *
     * @param time event timestamp in seconds (finite)
     * @param value event payload string
     */
    @CubismEditor
    public record MotionUserDataEvent(double time, String value) {
        /**
         * Validates that {@code time} is finite and {@code value} is non-null.
         *
         * @param time event timestamp in seconds (finite)
         * @param value event payload string
         */
        public MotionUserDataEvent {
            if (!Double.isFinite(time)) {
                throw new IllegalArgumentException("motion user data time must be finite");
            }
            Objects.requireNonNull(value, "value");
        }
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
        /**
         * Creates a new {@code ExpressionParameter} instance.
         *
         * @param id the ID
         * @param value the value
         * @param blend the blend
         */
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
        /**
         * Creates a new {@code PosePart} instance.
         *
         * @param id the ID
         * @param link the link
         */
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
        /**
         * Creates a new {@code UserDataEntry} instance.
         *
         * @param target the target
         * @param id the ID
         * @param value the value
         */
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
