package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

final class AnimationBatchContractTest {

    @Test
    void attributeSetKeyframesValidatesInputsBeforeUnsupported() {
        final AnimationAttribute attr = stubAttribute();
        assertThrows(NullPointerException.class, () -> attr.setKeyframes(null));

        final Map<Integer, Double> nullKey = new LinkedHashMap<>();
        nullKey.put(null, 1.0);
        assertThrows(NullPointerException.class, () -> attr.setKeyframes(nullKey));

        final Map<Integer, Double> nullVal = new LinkedHashMap<>();
        nullVal.put(0, null);
        assertThrows(NullPointerException.class, () -> attr.setKeyframes(nullVal));

        assertThrows(IllegalArgumentException.class, () -> attr.setKeyframes(Map.of(0, Double.NaN)));
        assertThrows(IllegalArgumentException.class, () -> attr.setKeyframes(Map.of(0, Double.POSITIVE_INFINITY)));
        assertThrows(UnsupportedOperationException.class, () -> attr.setKeyframes(Map.of(0, 0.5, 1, 0.75)));
    }

    @Test
    void trackSetParameterKeyframesValidatesInputsBeforeUnsupported() {
        final AnimationTrack track = stubTrack();
        final ParameterId param = new ParameterId("ParamMouthOpenY");
        assertThrows(NullPointerException.class, () -> track.setParameterKeyframes(null, OptionalInt.empty()));
        assertThrows(NullPointerException.class, () -> track.setParameterKeyframes(Map.of(), null));
        assertThrows(IllegalArgumentException.class, () -> track.setParameterKeyframes(Map.of(), OptionalInt.of(0)));
        assertThrows(IllegalArgumentException.class, () -> track.setParameterKeyframes(Map.of(), OptionalInt.of(-5)));
        assertThrows(
                IllegalArgumentException.class,
                () -> track.setParameterKeyframes(Map.of(param, Map.of(0, Double.NaN)), OptionalInt.empty()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> track.setParameterKeyframes(Map.of(param, Map.of(0, 0.5)), OptionalInt.of(120)));
    }

    private static AnimationAttribute stubAttribute() {
        return new AnimationAttribute() {
            @Override
            public String id() {
                return "live2dParam_ParamMouthOpenY";
            }

            @Override
            public String name() {
                return "Mouth Open";
            }

            @Override
            public String guid() {
                return "attr-guid";
            }

            @Override
            public String effectId() {
                return "effect-1";
            }

            @Override
            public Optional<ParameterId> parameterId() {
                return Optional.of(new ParameterId("ParamMouthOpenY"));
            }

            @Override
            public AnimationAttributeKind kind() {
                return AnimationAttributeKind.FLOAT;
            }

            @Override
            public boolean active() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public List<AnimationKeyframe> keyframes() {
                return List.of();
            }
        };
    }

    private static AnimationTrack stubTrack() {
        return new AnimationTrack() {
            @Override
            public String guid() {
                return "track-guid";
            }

            @Override
            public String name() {
                return "Model Track";
            }

            @Override
            public AnimationTrackKind kind() {
                return AnimationTrackKind.LIVE2D_MODEL;
            }

            @Override
            public int startFrame() {
                return 0;
            }

            @Override
            public int durationFrames() {
                return 60;
            }

            @Override
            public List<Integer> keyframeFrames() {
                return List.of();
            }

            @Override
            public boolean visible() {
                return true;
            }

            @Override
            public boolean editable() {
                return true;
            }

            @Override
            public boolean muted() {
                return false;
            }

            @Override
            public boolean repeat() {
                return false;
            }

            @Override
            public List<AnimationTrack> children() {
                return List.of();
            }

            @Override
            public List<AnimationAttribute> attributes() {
                return List.of();
            }

            @Override
            public Optional<String> linkedModelGuid() {
                return Optional.empty();
            }

            @Override
            public Optional<String> linkedSceneGuid() {
                return Optional.empty();
            }
        };
    }
}
