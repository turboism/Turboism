package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_ACCELERATION;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_DELAY;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_DESTINATION;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_ENABLE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_GRAVITY;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_INPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_MOBILITY;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_OUTPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_POSITION;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_RADIUS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SETTING_FPS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_TYPE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_VERTEX_INDEX;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_VERTICES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_WEIGHT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_WIND;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_X;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_Y;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.IS_REVERSE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.effectiveScaleOf;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.guidValue;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readInt;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.typeNameOf;

import java.util.Map;

/**
 * Computes a deterministic, lightweight 64-bit FNV-1a revision fingerprint for the currently
 * selected native physics group covering inputs, pendulum vertices, outputs, and global gravity/wind.
 *
 * <p>Uses only already-reviewed un-obfuscated Cubism getters and safely tolerates minimal test
 * fixtures that omit optional fields.</p>
 */
final class PhysicsSettingsRevisionFingerprint {

    private static final long FNV_OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;
    private static final int HEX_WIDTH = 16;

    private PhysicsSettingsRevisionFingerprint() {}

    static String compute(
            final Object settingsSet,
            final Object selectedGroup,
            final String groupId,
            final String groupName,
            final Map<String, String> parameterIdsByGuid) {
        if (selectedGroup == null) {
            return "";
        }
        final Hasher hash = new Hasher();
        hash.string(groupId);
        hash.string(groupName);
        hash.bool(tryReadBoolean(selectedGroup, GET_ENABLE, true));
        if (settingsSet != null) {
            hash.intValue(tryReadInt(settingsSet, GET_SETTING_FPS, 0));
            hashVector(hash, tryInvoke(settingsSet, GET_GRAVITY));
            hashVector(hash, tryInvoke(settingsSet, GET_WIND));
        }
        hash.tag("inputs");
        for (final Object input : asList(tryInvoke(selectedGroup, GET_INPUTS))) {
            if (input == null) {
                continue;
            }
            final String guid = guidValue(tryInvoke(input, GET_SOURCE));
            hash.string(guid);
            hash.string(parameterIdsByGuid.getOrDefault(guid, ""));
            hash.string(typeNameOf(tryInvoke(input, GET_TYPE)));
            hash.floatValue(tryReadFloat(input, GET_WEIGHT, 0.0F));
            hash.bool(tryReadBoolean(input, IS_REVERSE, false));
        }
        hash.tag("vertices");
        for (final Object vertex : asList(tryInvoke(selectedGroup, GET_VERTICES))) {
            if (vertex == null) {
                continue;
            }
            hash.floatValue(tryReadFloat(vertex, GET_MOBILITY, 0.0F));
            hash.floatValue(tryReadFloat(vertex, GET_DELAY, 0.0F));
            hash.floatValue(tryReadFloat(vertex, GET_ACCELERATION, 0.0F));
            hash.floatValue(tryReadFloat(vertex, GET_RADIUS, 0.0F));
            hashVector(hash, tryInvoke(vertex, GET_POSITION));
        }
        hash.tag("outputs");
        for (final Object output : asList(tryInvoke(selectedGroup, GET_OUTPUTS))) {
            if (output == null) {
                continue;
            }
            final String guid = guidValue(tryInvoke(output, GET_DESTINATION));
            hash.string(guid);
            hash.string(parameterIdsByGuid.getOrDefault(guid, ""));
            hash.intValue(tryReadInt(output, GET_VERTEX_INDEX, 0));
            hash.string(typeNameOf(tryInvoke(output, GET_TYPE)));
            hash.floatValue(tryReadFloat(output, GET_WEIGHT, 0.0F));
            hash.floatValue(tryReadScale(output));
            hash.bool(tryReadBoolean(output, IS_REVERSE, false));
        }
        return hash.toHex();
    }

    private static void hashVector(final Hasher hash, final Object vector) {
        if (vector == null) {
            hash.tag("null-vec");
            return;
        }
        hash.floatValue(tryReadFloat(vector, GET_X, 0.0F));
        hash.floatValue(tryReadFloat(vector, GET_Y, 0.0F));
    }

    private static Object tryInvoke(final Object target, final String methodName) {
        if (target == null) {
            return null;
        }
        try {
            return invoke(target, methodName);
        } catch (RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static float tryReadFloat(final Object target, final String methodName, final float fallback) {
        return readFloat(tryInvoke(target, methodName), fallback);
    }

    private static int tryReadInt(final Object target, final String methodName, final int fallback) {
        return readInt(tryInvoke(target, methodName), fallback);
    }

    private static boolean tryReadBoolean(final Object target, final String methodName, final boolean fallback) {
        final Object raw = tryInvoke(target, methodName);
        return raw instanceof Boolean value ? value.booleanValue() : fallback;
    }

    private static float tryReadScale(final Object output) {
        try {
            return effectiveScaleOf(output);
        } catch (RuntimeException | LinkageError ignored) {
            return 1.0F;
        }
    }

    private static final class Hasher {
        private long state = FNV_OFFSET_BASIS;

        void tag(final String value) {
            string(value);
            byteValue((byte) 0x1F);
        }

        void string(final String value) {
            if (value == null) {
                byteValue((byte) 0);
                return;
            }
            intValue(value.length());
            for (int i = 0; i < value.length(); i++) {
                final char ch = value.charAt(i);
                byteValue((byte) (ch & 0xFF));
                byteValue((byte) ((ch >>> 8) & 0xFF));
            }
        }

        void bool(final boolean value) {
            byteValue(value ? (byte) 1 : (byte) 0);
        }

        void intValue(final int value) {
            byteValue((byte) (value & 0xFF));
            byteValue((byte) ((value >>> 8) & 0xFF));
            byteValue((byte) ((value >>> 16) & 0xFF));
            byteValue((byte) ((value >>> 24) & 0xFF));
        }

        void floatValue(final float value) {
            final float normalized = value == 0.0F ? 0.0F : value;
            intValue(Float.floatToIntBits(normalized));
        }

        private void byteValue(final byte value) {
            state ^= (value & 0xFFL);
            state *= FNV_PRIME;
        }

        String toHex() {
            final String raw = Long.toHexString(state);
            if (raw.length() >= HEX_WIDTH) {
                return raw;
            }
            return "0".repeat(HEX_WIDTH - raw.length()) + raw;
        }
    }
}
