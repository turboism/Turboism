package dev.turboism.plugin.acp.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.acp.session.ConversationHistory;
import dev.turboism.plugin.acp.session.TurnCheckpointState;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.Cursor;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** Swing interaction and localization tests for ACP turn checkpoints. */
final class AcpChatWindowTurnCheckpointTest {

    private static final String CHECKPOINT_ACTION_ATTR = "turboism-acp.checkpoint-action";

    private static final List<String> REQUIRED_I18N_KEYS = List.of(
            "checkpoint.summary.steps-only",
            "checkpoint.summary.steps-with-labels",
            "checkpoint.action.undo",
            "checkpoint.action.undo-with-confirm",
            "checkpoint.action.redo",
            "checkpoint.status.undone-tag",
            "checkpoint.status.subsequent-edits",
            "checkpoint.status.rolled-back",
            "checkpoint.status.redone",
            "checkpoint.invalid.document-changed",
            "checkpoint.invalid.unavailable",
            "checkpoint.invalid.stale",
            "checkpoint.error.busy",
            "checkpoint.error.document-changed",
            "checkpoint.error.stale",
            "checkpoint.error.partial-move",
            "checkpoint.error.unavailable",
            "checkpoint.error.move-failed",
            "confirm.checkpoint-rollback.title",
            "confirm.checkpoint-rollback.message",
            "confirm.checkpoint-rollback.confirm",
            "confirm.checkpoint-rollback.cancel");

    @Test
    void allFiveLocaleBundlesContainNonBlankCheckpointEntries() throws Exception {
        for (String bundle : List.of(
                "META-INF/turboism/i18n/messages.properties",
                "META-INF/turboism/i18n/messages_en.properties",
                "META-INF/turboism/i18n/messages_ja.properties",
                "META-INF/turboism/i18n/messages_ko.properties",
                "META-INF/turboism/i18n/messages_zh_Hans.properties",
                "META-INF/turboism/i18n/messages_zh_Hant.properties")) {
            final Properties props = new Properties();
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(bundle)) {
                assertNotNull(stream, "missing bundle " + bundle);
                try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    props.load(reader);
                }
            }
            for (String key : REQUIRED_I18N_KEYS) {
                final String value = props.getProperty(key);
                assertNotNull(value, "missing key " + key + " in " + bundle);
                assertFalse(value.isBlank(), "blank key " + key + " in " + bundle);
            }
        }
    }

    @Test
    void rendersCheckpointStatesDispatchesClickAndKeepsHistoricalSummariesReadOnly() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(localization(Locale.ENGLISH), "codex", "", "");
            try {
                final List<String> clickedIds = new ArrayList<>();
                window.bindTurnCheckpointAction(clickedIds::add);

                // Historical reload with read-only summary must not have a clickable action link
                final ConversationHistory.Message histUser =
                        ConversationHistory.Message.text(ConversationHistory.USER, "Codex", "Earlier adjustment");
                final ConversationHistory.Message histAgent = ConversationHistory.Message.text(
                                ConversationHistory.ASSISTANT, "Codex", "Adjusted eyelid curves.")
                        .withCheckpointSummary(3, "Set ParamEyeLOpen, Move Deformer");
                window.showHistory(List.of(histUser, histAgent), "Codex");

                final JTextPane transcript = field(window, "transcript", JTextPane.class);
                final String histText = transcript
                        .getDocument()
                        .getText(0, transcript.getDocument().getLength());
                assertTrue(histText.contains("Model changes: 3 steps (Set ParamEyeLOpen, Move Deformer)"), histText);
                assertFalse(histText.contains("Undo this turn"), "historical replay must not show rollback button");

                // Live turn 1: READY -> click -> ROLLED_BACK -> SUBSEQUENT_EDITS -> INVALIDATED
                window.appendUser("Tune head rotation and eye blink");
                window.appendAgent("Updated 5 parameters and deformers across the head rig.");
                window.showPromptComplete("end_turn");
                final TurnCheckpointState ready = new TurnCheckpointState(
                        "cp-1",
                        5,
                        "Set ParamAngleX, Set ParamAngleY, Move Head Deformer…",
                        TurnCheckpointState.Status.READY,
                        TurnCheckpointState.InvalidationReason.NONE,
                        0,
                        false);
                window.showTurnCheckpoint(ready);

                final JFrame frame = window.agentFrameForTest();
                frame.setSize(960, 680);
                frame.doLayout();
                frame.validate();

                final String docAfterReady = transcript
                        .getDocument()
                        .getText(0, transcript.getDocument().getLength());
                assertTrue(docAfterReady.contains("Model changes: 5 steps"), docAfterReady);
                final int undoOffset = docAfterReady.indexOf("Undo this turn");
                assertTrue(undoOffset >= 0, docAfterReady);
                assertEquals(
                        "cp-1",
                        transcript
                                .getStyledDocument()
                                .getCharacterElement(undoOffset + 2)
                                .getAttributes()
                                .getAttribute(CHECKPOINT_ACTION_ATTR));

                // Hover and click the inline action link
                final Rectangle2D rect = transcript.modelToView2D(undoOffset + 2);
                assertNotNull(rect);
                final Point clickPoint = new Point((int) rect.getCenterX(), (int) rect.getCenterY());
                transcript.dispatchEvent(new MouseEvent(
                        transcript,
                        MouseEvent.MOUSE_MOVED,
                        System.currentTimeMillis(),
                        0,
                        clickPoint.x,
                        clickPoint.y,
                        0,
                        false));
                assertEquals(Cursor.HAND_CURSOR, transcript.getCursor().getType());

                transcript.dispatchEvent(new MouseEvent(
                        transcript,
                        MouseEvent.MOUSE_CLICKED,
                        System.currentTimeMillis(),
                        0,
                        clickPoint.x,
                        clickPoint.y,
                        1,
                        false,
                        MouseEvent.BUTTON1));
                assertEquals(List.of("cp-1"), clickedIds);

                // Transition to ROLLED_BACK
                window.updateTurnCheckpoints(List.of(new TurnCheckpointState(
                        "cp-1",
                        5,
                        "Set ParamAngleX, Set ParamAngleY, Move Head Deformer…",
                        TurnCheckpointState.Status.ROLLED_BACK,
                        TurnCheckpointState.InvalidationReason.NONE,
                        0,
                        false)));
                final String docAfterUndo = transcript
                        .getDocument()
                        .getText(0, transcript.getDocument().getLength());
                assertTrue(docAfterUndo.contains("Undone"), docAfterUndo);
                assertTrue(docAfterUndo.contains("Redo this turn"), docAfterUndo);

                // Live turn 2: SUBSEQUENT_EDITS
                window.appendUser("Adjust brow deformation");
                window.appendAgent("Tweaked left and right brow curves.");
                window.showPromptComplete("end_turn");
                window.showTurnCheckpoint(new TurnCheckpointState(
                        "cp-2",
                        3,
                        "Move BrowL, Move BrowR",
                        TurnCheckpointState.Status.SUBSEQUENT_EDITS,
                        TurnCheckpointState.InvalidationReason.NONE,
                        2,
                        false));

                // Live turn 3: partial write failure without assistant text -> standalone checkpoint row
                window.appendUser("Batch deformer pass");
                window.showSessionFailure("status.prompt-failed", "tool interrupted");
                window.showTurnCheckpoint(new TurnCheckpointState(
                        "cp-3",
                        2,
                        "Partial Mesh Edit",
                        TurnCheckpointState.Status.READY,
                        TurnCheckpointState.InvalidationReason.NONE,
                        0,
                        false));

                // Live turn 4: INVALIDATED (document changed) -> no clickable attribute
                window.appendUser("Old document edit");
                window.appendAgent("Applied rig preset.");
                window.showPromptComplete("end_turn");
                window.showTurnCheckpoint(new TurnCheckpointState(
                        "cp-4",
                        4,
                        "Apply Rig Preset",
                        TurnCheckpointState.Status.INVALIDATED,
                        TurnCheckpointState.InvalidationReason.DOCUMENT_CHANGED,
                        0,
                        false));
                final String finalDoc = transcript
                        .getDocument()
                        .getText(0, transcript.getDocument().getLength());
                assertTrue(finalDoc.contains("2 newer edits"), finalDoc);
                assertTrue(finalDoc.contains("Undo this turn…"), finalDoc);
                assertTrue(finalDoc.contains("Partial Mesh Edit"), finalDoc);
                final int invalidOffset = finalDoc.indexOf("Unavailable (document changed)");
                assertTrue(invalidOffset >= 0, finalDoc);
                assertNull(transcript
                        .getStyledDocument()
                        .getCharacterElement(invalidOffset + 2)
                        .getAttributes()
                        .getAttribute(CHECKPOINT_ACTION_ATTR));

                // Capture screenshot for visual verification
                frame.setSize(900, 820);
                frame.setVisible(true);
                frame.validate();
                final BufferedImage image =
                        new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_ARGB);
                final Graphics2D g = image.createGraphics();
                try {
                    frame.paintAll(g);
                } finally {
                    g.dispose();
                }
                ImageIO.write(
                        image, "png", Path.of("/tmp/acp-turn-checkpoint.png").toFile());
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            } finally {
                window.dispose();
            }
        });
    }

    private static PluginLocalization localization(final Locale locale) {
        final Properties props = new Properties();
        try (InputStream stream = AcpChatWindowTurnCheckpointTest.class
                        .getClassLoader()
                        .getResourceAsStream("META-INF/turboism/i18n/messages_en.properties");
                InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return locale;
            }

            @Override
            public String text(final String key) {
                return props.getProperty(key, key);
            }

            @Override
            public String format(final String key, final Object... args) {
                final String pattern = props.getProperty(key, key);
                return args.length == 0 ? pattern : new MessageFormat(pattern, locale).format(args);
            }

            @Override
            public boolean contains(final String key) {
                return props.containsKey(key);
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(final Object target, final String name, final Class<T> type) throws Exception {
        final Field declared = target.getClass().getDeclaredField(name);
        declared.setAccessible(true);
        return (T) declared.get(target);
    }
}
