package dev.turboism.adapter.cubism.warpalt;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import java.awt.event.InputEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Optional;

/** Reads stored AWT events by field type, without invoking obfuscated event commands. */
final class NativeMirrorInput {

    private static final ReflectCaches.PerClassCache<Optional<Field>> RAW = fields(InputEvent.class.getName());

    private static final ReflectCaches.PerClassCache<Optional<Field>> PACK = fields(hostSymbol("eventTypeClass"));

    private NativeMirrorInput() {}

    static InputEvent awt(Object event) throws IllegalAccessException {
        if (event == null) return null;
        if (event instanceof InputEvent input) return input;
        Field direct = RAW.get(event.getClass()).orElse(null);
        if (direct != null) return (InputEvent) direct.get(event);
        Field pack = PACK.get(event.getClass()).orElse(null);
        if (pack == null) return null;
        Object rawPack = pack.get(event);
        if (rawPack == null) return null;
        Field raw = RAW.get(rawPack.getClass()).orElse(null);
        return raw == null ? null : (InputEvent) raw.get(rawPack);
    }

    private static ReflectCaches.PerClassCache<Optional<Field>> fields(String typeName) {
        return ReflectCaches.perClass(type -> {
            Field found = null;
            for (Field field : HostHandleBinder.declaredFieldsUp(type)) {
                if (Modifier.isStatic(field.getModifiers())
                        || !field.getType().getName().equals(typeName)) continue;
                if (found != null) return Optional.empty();
                found = field;
            }
            if (found != null) HostHandleBinder.open(found);
            return Optional.ofNullable(found);
        });
    }
}
