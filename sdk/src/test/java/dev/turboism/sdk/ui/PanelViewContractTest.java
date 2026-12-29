package dev.turboism.sdk.ui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PanelViewContractTest {

    @Test
    void functionalPanelUsesOnlyTurboismOwnedImmutableViewValues() {
        PanelView view = PanelView.column(
                PanelView.text("Ready"),
                PanelView.row(
                        PanelView.textInput("name", "Name", "Alice", "profile.name.changed"),
                        PanelView.select(
                                "mode",
                                "Mode",
                                List.of(PanelView.option("fast", "Fast"), PanelView.option("safe", "Safe")),
                                "safe",
                                "profile.mode.changed")),
                PanelView.toggle("enabled", "Enabled", true, "profile.enabled.changed"),
                PanelView.separator(),
                PanelView.button("run", "Run", "profile.run"));

        EmbeddedPanelContribution contribution = new EmbeddedPanelContribution("profile", "Profile", "right", 10, view);

        assertSame(view, contribution.content());
        PanelView.Column column = assertInstanceOf(PanelView.Column.class, view);
        assertEquals(5, column.children().size());
        assertThrows(
                UnsupportedOperationException.class, () -> column.children().add(PanelView.text("mutate")));
    }

    @Test
    void imageNodeCarriesDecodablePngAndDefensiveAltText() {
        final byte[] png = java.util.Base64.getDecoder()
                .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
        final PanelView.Image image = PanelView.image(png, "thumbnail");
        assertEquals("thumbnail", image.altText());
        assertArrayEquals(png, image.pngBytes());
        final byte[] mutated = image.pngBytes();
        mutated[0] = 9;
        assertArrayEquals(png, image.pngBytes());
        assertThrows(IllegalArgumentException.class, () -> PanelView.image(new byte[] {1, 2, 3}, "bad"));
        assertThrows(NullPointerException.class, () -> PanelView.image(png, null));
        assertThrows(NullPointerException.class, () -> PanelView.image(null, "bad"));
    }

    @Test
    void imageNodesCompareByPngContentSoRepaintsReuseTheRenderedComponent() {
        final byte[] png = java.util.Base64.getDecoder()
                .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
        final byte[] sameBytes = png.clone();

        assertEquals(PanelView.image(png, "thumbnail"), PanelView.image(sameBytes, "thumbnail"));
        assertEquals(
                PanelView.image(png, "thumbnail").hashCode(),
                PanelView.image(sameBytes, "thumbnail").hashCode());
        assertFalse(PanelView.image(png, "thumbnail").equals(PanelView.image(png, "other")));

        final PanelView.ScaledImage scaled = PanelView.scaledImage(png, "thumbnail", 150, 120);
        assertEquals(scaled, PanelView.scaledImage(sameBytes, "thumbnail", 150, 120));
        assertEquals(
                scaled.hashCode(),
                PanelView.scaledImage(sameBytes, "thumbnail", 150, 120).hashCode());
        assertFalse(scaled.equals(PanelView.scaledImage(png, "thumbnail", 120, 150)));
        assertFalse(scaled.equals(PanelView.image(png, "thumbnail")));

        final String rendered = scaled.toString();
        assertTrue(rendered.contains("pngBytes=" + png.length + " bytes"), rendered);
        assertFalse(rendered.contains("[B@"), rendered);
    }

    @Test
    void scaledImageNodeCarriesSourcePixelsAndLogicalDisplayBounds() {
        final byte[] png = java.util.Base64.getDecoder()
                .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
        final PanelView.ScaledImage image = PanelView.scaledImage(png, "thumbnail", 150, 120);
        assertEquals("thumbnail", image.altText());
        assertEquals(150, image.maxWidth());
        assertEquals(120, image.maxHeight());
        assertArrayEquals(png, image.pngBytes());
        final byte[] mutated = image.pngBytes();
        mutated[0] = 9;
        assertArrayEquals(png, image.pngBytes());
        assertThrows(
                IllegalArgumentException.class, () -> PanelView.scaledImage(new byte[] {1, 2, 3}, "bad", 150, 150));
        assertThrows(NullPointerException.class, () -> PanelView.scaledImage(png, null, 150, 150));
        assertThrows(NullPointerException.class, () -> PanelView.scaledImage(null, "bad", 150, 150));
        assertThrows(IllegalArgumentException.class, () -> PanelView.scaledImage(png, "bad", 0, 150));
        assertThrows(IllegalArgumentException.class, () -> PanelView.scaledImage(png, "bad", 150, 4097));
    }

    @Test
    void uiActionEventsCarryTypedControlValuesThroughActionContext() {
        UiActionEvent text = UiActionEvent.text("name", "Alice");
        UiActionEvent selection = UiActionEvent.selection("mode", "safe");
        UiActionEvent toggle = UiActionEvent.toggle("enabled", true);
        ActionRegistry.ActionContext context = new ActionRegistry.ActionContext() {
            @Override
            public Optional<UiActionEvent> uiEvent() {
                return Optional.of(selection);
            }
        };

        assertEquals(
                "Alice",
                assertInstanceOf(UiActionEvent.TextValue.class, text.value()).value());
        assertEquals(
                "safe",
                assertInstanceOf(UiActionEvent.SelectionValue.class, selection.value())
                        .value());
        assertEquals(
                true,
                assertInstanceOf(UiActionEvent.ToggleValue.class, toggle.value())
                        .value());
        assertEquals(Optional.of(selection), context.uiEvent());
    }

    @Test
    void invalidControlIdentityAndSelectionFailBeforeRuntimeRegistration() {
        assertThrows(
                IllegalArgumentException.class, () -> PanelView.textInput(" ", "Name", "", "profile.name.changed"));
        assertThrows(
                IllegalArgumentException.class,
                () -> PanelView.select(
                        "mode", "Mode", List.of(PanelView.option("fast", "Fast")), "missing", "profile.mode.changed"));
    }

    @Test
    void collapsibleSectionFactoryProducesValidatedRecord() {
        PanelView view =
                PanelView.collapsibleSection("标题", true, PanelView.text("x"), PanelView.button("b", "B", "b.run"));

        PanelView.CollapsibleSection section = assertInstanceOf(PanelView.CollapsibleSection.class, view);
        assertEquals("标题", section.title());
        assertTrue(section.expandedByDefault());
        assertEquals(2, section.children().size());
        assertInstanceOf(PanelView.Text.class, section.children().get(0));
        assertInstanceOf(PanelView.Button.class, section.children().get(1));
    }

    @Test
    void collapsibleSectionRejectsBlankTitle() {
        assertThrows(
                IllegalArgumentException.class, () -> PanelView.collapsibleSection(" ", true, PanelView.text("x")));
    }

    @Test
    void collapsibleSectionCopiesChildrenDefensivelyAndRejectsNullElements() {
        List<PanelView> mutable = new ArrayList<>(List.of(PanelView.text("x")));
        PanelView.CollapsibleSection section = new PanelView.CollapsibleSection("t", true, mutable);

        mutable.add(PanelView.text("y"));
        assertEquals(1, section.children().size());
        assertThrows(
                UnsupportedOperationException.class, () -> section.children().add(PanelView.text("z")));
        assertThrows(
                NullPointerException.class,
                () -> new PanelView.CollapsibleSection("t", true, List.of(PanelView.text("x"), null)));
    }

    @Test
    void collapsibleSectionExpandedByDefaultPassesThrough() {
        assertFalse(
                PanelView.collapsibleSection("标题", false, PanelView.text("x")).expandedByDefault());
    }

    @Test
    void preservesLegacyToggleFactoriesAndConstructors() {
        final PanelView.Toggle fourArgument =
                new PanelView.Toggle("enabled", "Enabled", true, "profile.enabled.changed");
        final PanelView.Toggle fiveArgument =
                new PanelView.Toggle("enabled", "Enabled", false, true, "profile.enabled.changed");
        final PanelView.Toggle factory = PanelView.toggle("enabled", "Enabled", true, "profile.enabled.changed");

        assertEquals("Enabled", fourArgument.label());
        assertFalse(fourArgument.grayed());
        assertNull(fourArgument.inlineLabel());
        assertEquals("Enabled", fiveArgument.label());
        assertTrue(fiveArgument.grayed());
        assertNull(fiveArgument.inlineLabel());
        assertEquals(fourArgument, factory);
    }

    @Test
    void addsInlineToggleLabelsWithoutChangingStringLabelFallback() {
        final UiInlineLabel label = UiInlineLabel.of(
                UiInlineLabel.textRun("移动 "),
                UiInlineLabel.iconRun(new UiIconRef(CubismIcon.ART_MESH), "图形网格"),
                UiInlineLabel.textRun(" 左眼皮"));
        final PanelView.Toggle toggle = PanelView.toggle("entry", label, true, true, "history.move");
        final PanelView.Toggle canonical =
                new PanelView.Toggle("entry", label.fallbackText(), true, true, "history.move", label);

        assertSame(label, toggle.inlineLabel());
        assertEquals(label.fallbackText(), toggle.label());
        assertTrue(toggle.selected());
        assertTrue(toggle.grayed());
        assertSame(label, canonical.inlineLabel());
        assertThrows(
                IllegalArgumentException.class,
                () -> new PanelView.Toggle("entry", "contradictory", true, true, "history.move", label));
        assertThrows(
                NullPointerException.class,
                () -> new PanelView.Toggle("entry", (UiInlineLabel) null, false, "history.move"));
    }

    @Test
    void cardAndGridValidateIdentityAndColumns() {
        final PanelView.Card card = PanelView.card("card", "open", PanelView.text("x"));
        assertEquals("card", card.id());
        assertEquals("open", card.actionId());
        assertTrue(card.bordered());
        assertFalse(PanelView.flatCard("flat", "open", PanelView.text("x")).bordered());
        assertInstanceOf(PanelView.Text.class, card.content());
        assertThrows(IllegalArgumentException.class, () -> PanelView.card(" ", "open", PanelView.text("x")));
        assertThrows(IllegalArgumentException.class, () -> PanelView.card("card", " ", PanelView.text("x")));
        assertThrows(NullPointerException.class, () -> PanelView.card("card", "open", null));

        final PanelView.Grid grid = PanelView.grid(2, PanelView.text("x"), PanelView.text("y"));
        assertEquals(2, grid.columns());
        assertEquals(2, grid.children().size());
        assertThrows(UnsupportedOperationException.class, () -> grid.children().add(PanelView.text("z")));
        assertThrows(IllegalArgumentException.class, () -> PanelView.grid(0, PanelView.text("x")));
        assertThrows(IllegalArgumentException.class, () -> PanelView.grid(13, PanelView.text("x")));
        assertThrows(IllegalArgumentException.class, () -> PanelView.grid(2));
    }

    @Test
    void centeredAndLinkValidateTheirPayloads() {
        final PanelView centered = PanelView.centered(PanelView.text("empty"));
        assertInstanceOf(PanelView.Centered.class, centered);
        assertInstanceOf(PanelView.Text.class, ((PanelView.Centered) centered).child());
        assertThrows(NullPointerException.class, () -> PanelView.centered(null));
        final PanelView.Centered fixed = PanelView.centered(PanelView.text("x"), 220, 220);
        assertEquals(220, fixed.preferredWidth());
        assertEquals(220, fixed.preferredHeight());
        // A zero dimension keeps the child's natural size in that direction.
        final PanelView.Centered pinnedWidth = PanelView.centered(PanelView.text("x"), 220, 0);
        assertEquals(220, pinnedWidth.preferredWidth());
        assertEquals(0, pinnedWidth.preferredHeight());
        assertThrows(IllegalArgumentException.class, () -> PanelView.centered(PanelView.text("x"), -1, 220));

        final PanelView.Link link = PanelView.link("create", "Create New Project", "board.create");
        assertEquals("create", link.id());
        assertEquals("Create New Project", link.label());
        assertEquals("board.create", link.actionId());
        assertThrows(IllegalArgumentException.class, () -> PanelView.link(" ", "Create", "board.create"));
        assertThrows(IllegalArgumentException.class, () -> PanelView.link("create", " ", "board.create"));
        assertThrows(IllegalArgumentException.class, () -> PanelView.link("create", "Create", " "));
    }

    @Test
    void spaceBetweenValidatesBothSides() {
        final PanelView.SpaceBetween between =
                PanelView.spaceBetween(PanelView.text("left"), PanelView.button("right", "Right", "right.action"));
        assertEquals(
                "left", assertInstanceOf(PanelView.Text.class, between.left()).value());
        assertEquals(
                "right",
                assertInstanceOf(PanelView.Button.class, between.right()).id());
        assertThrows(NullPointerException.class, () -> PanelView.spaceBetween(null, PanelView.text("x")));
        assertThrows(NullPointerException.class, () -> PanelView.spaceBetween(PanelView.text("x"), null));

        final PanelView.LeftRow leftRow = PanelView.leftRow(PanelView.text("left"), PanelView.text("right"));
        assertEquals(
                "left", assertInstanceOf(PanelView.Text.class, leftRow.left()).value());
        assertEquals(
                "right", assertInstanceOf(PanelView.Text.class, leftRow.right()).value());
        assertThrows(NullPointerException.class, () -> PanelView.leftRow(null, PanelView.text("x")));
        assertThrows(NullPointerException.class, () -> PanelView.leftRow(PanelView.text("x"), null));
    }

    @Test
    void textSupportsValidatedFontScales() {
        final PanelView.Text scaled = PanelView.text("large", false, 1.25f);
        assertEquals(1.25f, scaled.fontScale());
        assertFalse(scaled.centered());
        final PanelView.Text centered = PanelView.textCentered("large centered", true, 1.5f);
        assertEquals(1.5f, centered.fontScale());
        assertTrue(centered.centered());
        assertTrue(centered.grayed());
        assertThrows(IllegalArgumentException.class, () -> PanelView.text("x", false, 0.4f));
        assertThrows(IllegalArgumentException.class, () -> PanelView.text("x", false, 3.1f));
        assertThrows(IllegalArgumentException.class, () -> PanelView.text("x", false, Float.NaN));
    }

    @Test
    void iconButtonCarriesAPngMaskTooltipAndAction() {
        final byte[] png = java.util.Base64.getDecoder()
                .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
        final PanelView.IconButton button = PanelView.iconButton("layout", png, "Layout: 6 columns", "board.layout");
        assertEquals("layout", button.id());
        assertEquals("Layout: 6 columns", button.tooltip());
        assertEquals("board.layout", button.actionId());
        assertArrayEquals(png, button.pngBytes());
        assertThrows(IllegalArgumentException.class, () -> PanelView.iconButton(" ", png, "tip", "a"));
        assertThrows(IllegalArgumentException.class, () -> PanelView.iconButton("id", png, " ", "a"));
        assertThrows(IllegalArgumentException.class, () -> PanelView.iconButton("id", png, "tip", " "));
        assertThrows(IllegalArgumentException.class, () -> PanelView.iconButton("id", new byte[] {1, 2}, "tip", "a"));
    }

    @Test
    void paddedCarriesNonNegativeInsets() {
        final PanelView.Padded padded = PanelView.padded(PanelView.text("Title"), 0, 12, 0, 4);
        assertEquals(0, padded.top());
        assertEquals(12, padded.left());
        assertEquals(0, padded.bottom());
        assertEquals(4, padded.right());
        assertThrows(IllegalArgumentException.class, () -> PanelView.padded(PanelView.text("Title"), -1, 0, 0, 0));
        assertThrows(NullPointerException.class, () -> PanelView.padded(null, 0, 0, 0, 0));
    }

    @Test
    void preservesLegacyTextConstructorsAndSupportsInlineLabels() {
        final PanelView.Text oneArg = new PanelView.Text("Ready");
        final PanelView.Text twoArg = new PanelView.Text("Ready", true);
        final PanelView.Text threeArg = new PanelView.Text("Ready", true, true);
        final PanelView.Text fourArg = new PanelView.Text("Ready", false, true, 1.25f);
        assertNull(oneArg.inlineLabel());
        assertNull(twoArg.inlineLabel());
        assertNull(threeArg.inlineLabel());
        assertNull(fourArg.inlineLabel());

        final UiInlineLabel label = UiInlineLabel.of(
                UiInlineLabel.iconRun(new UiIconRef(CubismIcon.ART_MESH), "Artmesh icon"),
                UiInlineLabel.textRun(" FaceMesh Set opacity"));
        final PanelView.Text inline = PanelView.text(label);
        final PanelView.Text inlineGrayed = PanelView.text(label, true);
        final PanelView.Text canonical = new PanelView.Text(label.fallbackText(), true, false, 1.0f, label);

        assertSame(label, inline.inlineLabel());
        assertEquals(label.fallbackText(), inline.value());
        assertFalse(inline.grayed());
        assertFalse(inline.centered());
        assertEquals(1.0f, inline.fontScale());
        assertSame(label, inlineGrayed.inlineLabel());
        assertTrue(inlineGrayed.grayed());
        assertEquals(canonical, inlineGrayed);

        assertThrows(
                IllegalArgumentException.class, () -> new PanelView.Text("contradictory", false, false, 1.0f, label));
        assertThrows(NullPointerException.class, () -> new PanelView.Text((UiInlineLabel) null));
        assertThrows(NullPointerException.class, () -> PanelView.text((UiInlineLabel) null, true));
    }

    @Test
    void buttonAndTextInputSupportEnabledStateWithBackwardCompatibleDefaults() {
        final PanelView.Button defaultBtn = PanelView.button("apply", "Apply", "action.apply");
        final PanelView.Button ctorBtn = new PanelView.Button("apply", "Apply", "action.apply");
        final PanelView.Button disabledBtn = PanelView.button("apply", "Apply", "action.apply", false);
        assertTrue(defaultBtn.enabled());
        assertEquals(defaultBtn, ctorBtn);
        assertFalse(disabledBtn.enabled());

        final PanelView.TextInput defaultInput = PanelView.textInput("angle", "Angle", "15.00", "action.angle");
        final PanelView.TextInput ctorInput = new PanelView.TextInput("angle", "Angle", "15.00", "action.angle");
        final PanelView.TextInput disabledInput = PanelView.textInput("angle", "Angle", "15.00", "action.angle", false);
        assertTrue(defaultInput.enabled());
        assertEquals(defaultInput, ctorInput);
        assertFalse(disabledInput.enabled());
    }
}
