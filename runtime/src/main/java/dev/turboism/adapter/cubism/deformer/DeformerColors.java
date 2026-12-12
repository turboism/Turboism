package dev.turboism.adapter.cubism.deformer;

import dev.turboism.sdk.appearance.DeformerPart;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.util.Map;
import javax.swing.SwingUtilities;

/** The theme can load before the runtime installs the Cubism drawing hooks. */
public final class DeformerColors implements AutoCloseable {
    private static final String UNSUPPORTED = "Cubism does not support these deformer colors.";
    private static DeformerColors current;
    private static Map<DeformerPart, Integer> theme = Map.of();
    private final Instrumentation instrumentation;
    private final ClassLoader loader;
    private final DeformerColorTransformer transformer;
    private final Runnable repaint;
    private Class<?>[] targets;
    private Object previewOwner;

    private DeformerColors(Instrumentation instrumentation, ClassLoader loader) {
        this.instrumentation = instrumentation;
        this.loader = loader;
        transformer = new DeformerColorTransformer(loader);
        repaint = CanvasRefresh.bind(loader);
    }

    /** Binds the active palette to Cubism for the lifetime of this session. */
    public static synchronized DeformerColors install(Instrumentation instrumentation, ClassLoader loader) {
        final var session = new DeformerColors(instrumentation, loader);
        instrumentation.addTransformer(session.transformer, true);
        try {
            session.apply(theme);
            current = session;
            return session;
        } catch (RuntimeException | Error failure) {
            session.close();
            throw failure;
        }
    }

    /** Sets the committed palette and supersedes any active preview. */
    public static synchronized void theme(Map<DeformerPart, Integer> palette) {
        final var snapshot = Map.copyOf(palette);
        if (current != null) {
            current.apply(snapshot);
            current.previewOwner = null;
        }
        theme = snapshot;
    }

    /** Shows temporary colors until the owner ends the preview or a theme replaces it. */
    public static synchronized void preview(Object owner, Map<DeformerPart, Integer> palette) {
        if (current == null) return;
        current.previewOwner = owner;
        current.apply(Map.copyOf(palette));
    }

    /** Restores the committed palette only if this owner still controls the preview. */
    public static synchronized void endPreview(Object owner) {
        if (current != null && current.previewOwner == owner) {
            current.previewOwner = null;
            current.apply(theme);
        }
    }

    private void apply(Map<DeformerPart, Integer> palette) {
        final var previous = transformer.colors;
        if (previous.equals(palette)) return;
        try {
            if (targets == null) {
                final var classes = new Class<?>[DeformerColorTransformer.OWNERS.size()];
                int index = 0;
                for (final String owner : DeformerColorTransformer.OWNERS) {
                    classes[index++] = Class.forName(owner.replace('/', '.'), false, loader);
                }
                targets = classes;
            }
            transformer.publish(palette);
            if (!previous.keySet().equals(palette.keySet())) {
                transformer.matched.clear();
                instrumentation.retransformClasses(targets);
                if (!transformer.matched.containsAll(palette.keySet())) {
                    transformer.publish(previous);
                    instrumentation.retransformClasses(targets);
                    throw new IllegalStateException(UNSUPPORTED);
                }
            }
            SwingUtilities.invokeLater(repaint);
        } catch (ClassNotFoundException | UnmodifiableClassException failure) {
            transformer.publish(previous);
            throw new IllegalStateException(UNSUPPORTED, failure);
        }
    }

    @Override
    public void close() {
        synchronized (DeformerColors.class) {
            if (current == this) {
                current = null;
                theme = Map.of();
            }
            instrumentation.removeTransformer(transformer);
            try {
                apply(Map.of());
            } finally {
                transformer.release();
            }
        }
    }
}
