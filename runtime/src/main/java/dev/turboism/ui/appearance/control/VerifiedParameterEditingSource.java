package dev.turboism.ui.appearance.control;

import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.util.Objects;
import java.util.function.BiFunction;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/** Reads exact native editor components, without modifying native model state or layout. */
public final class VerifiedParameterEditingSource implements BiFunction<Object, Boolean, ParameterEditorControls> {
    private final VerifiedMemberResolver resolver;
    private GeneratedParameterAppearanceCallSites callSites;

    /**
     * Creates a new {@code VerifiedParameterEditingSource} instance.
     *
     * @param resolver the resolver
     */
    public VerifiedParameterEditingSource(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    @Override
    public ParameterEditorControls apply(final Object row, final Boolean secondary) {
        if (row == null || !SwingUtilities.isEventDispatchThread()) return null;
        try {
            final GeneratedParameterAppearanceCallSites sites = callSites();
            final boolean isSingle = row.getClass()
                    .getName()
                    .equals(resolver.verifiedSelector("cubism.editor-model.parameter-single-row.slider")
                            .ownerInternalName()
                            .replace('/', '.'));
            final VerifiedMethodCallSite slider = isSingle
                    ? sites.parameterSingleRowSlider()
                    : Boolean.TRUE.equals(secondary)
                            ? sites.parameterDoubleRowSecondarySlider()
                            : sites.parameterDoubleRowSlider();
            final VerifiedFieldHandle paint =
                    isSingle ? sites.parameterSingleRowPaint() : sites.parameterDoubleRowPaint();
            final VerifiedMethodCallSite jcomponent = sites.widgetJComponent();
            if (slider == null || paint == null || jcomponent == null) {
                return null;
            }
            final Object sliderWidget = slider.invoke(row);
            final Object drag = paint.read(row);
            return new ParameterEditorControls(
                    component(jcomponent, row), component(jcomponent, drag), component(jcomponent, sliderWidget));
        } catch (RuntimeException unavailable) {
            // Missing exact evidence or detached controls must not disable unrelated widgets.
            return null;
        }
    }

    private GeneratedParameterAppearanceCallSites callSites() {
        if (callSites == null) {
            callSites = GeneratedParameterAppearanceCallSites.bind(resolver);
        }
        return callSites;
    }

    private static JComponent component(final VerifiedMethodCallSite jcomponent, final Object widget) {
        return (JComponent) jcomponent.invoke(widget);
    }
}
