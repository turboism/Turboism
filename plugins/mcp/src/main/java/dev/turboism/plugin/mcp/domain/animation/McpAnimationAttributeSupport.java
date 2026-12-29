package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpAnimationValueCodec.requireBool;
import static dev.turboism.plugin.mcp.domain.animation.McpAnimationValueCodec.requireDouble;
import static dev.turboism.plugin.mcp.domain.animation.McpAnimationValueCodec.requireText;

import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeAdaptType;
import java.util.Map;
import java.util.OptionalDouble;

/**
 * Attribute property projection and mutation helpers for {@link McpAnimationDomain} and
 * {@link McpAnimationProjection}.
 */
final class McpAnimationAttributeSupport {

    private McpAnimationAttributeSupport() {}

    static void projectAttributeProperties(final Map<String, Object> out, final AnimationAttribute attribute) {
        out.put("active", attribute.active());
        out.put("editable", attribute.editable());
        out.put("freezeMode", attribute.freezeMode());
        out.put("shyMode", attribute.shyMode());
        out.put("adaptType", attribute.adaptType().name());
        out.put("repeat", attribute.repeat());
        final OptionalDouble repeatMin = attribute.repeatMin();
        final OptionalDouble repeatMax = attribute.repeatMax();
        out.put("repeatMin", repeatMin.isPresent() ? repeatMin.getAsDouble() : null);
        out.put("repeatMax", repeatMax.isPresent() ? repeatMax.getAsDouble() : null);
        out.put("readOnly", attribute.readOnly());
        out.put(
                "fadeInMillis",
                attribute.fadeInMillis().isPresent() ? attribute.fadeInMillis().getAsInt() : null);
        out.put(
                "fadeOutMillis",
                attribute.fadeOutMillis().isPresent()
                        ? attribute.fadeOutMillis().getAsInt()
                        : null);
    }

    static void applyAttributeProperties(final AnimationAttribute attribute, final Map<String, Object> args) {
        boolean updated = false;
        if (args.get("active") != null) {
            attribute.setActive(requireBool(args.get("active"), "active"));
            updated = true;
        }
        if (args.get("editable") != null) {
            attribute.setEditable(requireBool(args.get("editable"), "editable"));
            updated = true;
        }
        if (args.get("freezeMode") != null) {
            attribute.setFreezeMode(requireBool(args.get("freezeMode"), "freezeMode"));
            updated = true;
        }
        if (args.get("shyMode") != null) {
            attribute.setShyMode(requireBool(args.get("shyMode"), "shyMode"));
            updated = true;
        }
        if (args.get("adaptType") != null) {
            attribute.setAdaptType(parseAdaptType(args.get("adaptType")));
            updated = true;
        }
        if (args.get("repeat") != null) {
            attribute.setRepeat(requireBool(args.get("repeat"), "repeat"));
            updated = true;
        }
        final boolean hasRepeatMin = args.get("repeatMin") != null;
        final boolean hasRepeatMax = args.get("repeatMax") != null;
        if (hasRepeatMin || hasRepeatMax) {
            if (!hasRepeatMin || !hasRepeatMax) {
                throw new IllegalArgumentException(
                        "setAttributeProperties requires both repeatMin and repeatMax together");
            }
            attribute.setRepeatRange((float) requireDouble(args.get("repeatMin"), "repeatMin"), (float)
                    requireDouble(args.get("repeatMax"), "repeatMax"));
            updated = true;
        }
        if (args.get("readOnly") != null) {
            attribute.setReadOnly(requireBool(args.get("readOnly"), "readOnly"));
            updated = true;
        }
        if (!updated) {
            throw new IllegalArgumentException(
                    "setAttributeProperties requires at least one of active, editable, freezeMode, shyMode, adaptType, repeat, repeatMin/repeatMax, or readOnly");
        }
    }

    static AnimationAttributeAdaptType parseAdaptType(final Object raw) {
        final String name = requireText(raw, "adaptType");
        try {
            return AnimationAttributeAdaptType.valueOf(name);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid adaptType: " + name, failure);
        }
    }
}
