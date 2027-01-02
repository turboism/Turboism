package dev.turboism.exportsettings.dialog;

import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.Objects;
import java.util.ResourceBundle;
import javax.swing.JDialog;
import javax.swing.JOptionPane;

/**
 * User-visible surface for vetoed or failed export-settings confirmations.
 *
 * <p>Resolves localized, actionable user guidance from {@code dev.turboism.exportsettings.messages}
 * while retaining the compact technical diagnostic code for support and logs. The dialog is
 * modeless and posted on the EDT so vetoes inside the native decide gate appear cleanly after the
 * native handler unwinds.</p>
 */
public final class ExportSettingsVetoDialog {

    /** Stable window identity for host-validation probes and tests. */
    public static final String DIALOG_NAME = "turboism.export-settings.veto";

    private static final String BUNDLE_NAME = "dev.turboism.exportsettings.messages";
    private static final String KEY_PREFIX = "veto.";
    private static final String KEY_TITLE = "veto.title";
    private static final String KEY_GENERIC = "veto.generic";
    private static final String KEY_GENERIC_HEADER = "veto.generic.header";
    private static final String KEY_CODE_LABEL = "veto.code-label";
    private static final String FALLBACK_TITLE = "Protected Export";
    private static final String FALLBACK_GENERIC =
            "The export was stopped by a Turboism export option. Review Protected Export Settings or Turboism Logs, then try again.";
    private static final String FALLBACK_GENERIC_HEADER = "The export was stopped by a Turboism export option.";
    private static final String FALLBACK_CODE_LABEL = "Diagnostic code: ";
    private static final char DETAIL_SEPARATOR = '.';
    private static final int ASCII_MAX = 0x7F;

    private ExportSettingsVetoDialog() {}

    /**
     * Shows the localized diagnostic on the EDT using the default display locale.
     *
     * @param diagnostic the diagnostic
     */
    public static void present(final ExportSettingsVetoDiagnostic diagnostic) {
        present(diagnostic, Locale.getDefault(Locale.Category.DISPLAY));
    }

    /**
     * Shows the localized diagnostic on the EDT for {@code locale}. No-op when headless.
     *
     * @param diagnostic the diagnostic
     * @param locale the locale
     */
    public static void present(final ExportSettingsVetoDiagnostic diagnostic, final Locale locale) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        final Locale effectiveLocale = locale == null ? Locale.ENGLISH : locale;
        final Runnable show = () -> show(diagnostic, effectiveLocale);
        EdtDispatch.post("export settings veto dialog", show);
    }

    /**
     * Formats the localized user-facing warning body and compact diagnostic footer.
     *
     * @param diagnostic veto diagnostic to format
     * @param locale locale used to resolve localized message templates
     * @return formatted warning message text
     */
    public static String formatMessage(final ExportSettingsVetoDiagnostic diagnostic, final Locale locale) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        final ResourceBundle bundle = loadBundle(locale);
        final String key = diagnostic.key();
        final String detail =
                diagnostic.detail() == null ? "" : diagnostic.detail().strip();

        final String localizedBody = resolveBody(bundle, key, detail);
        final String codeLabel = text(bundle, KEY_CODE_LABEL, FALLBACK_CODE_LABEL);
        final StringBuilder out = new StringBuilder(localizedBody)
                .append("\n\n")
                .append(codeLabel)
                .append(key);
        if (!detail.isEmpty() && !detail.equals(key) && !localizedBody.contains(detail)) {
            out.append(" (").append(detail).append(')');
        }
        return out.toString();
    }

    private static void show(final ExportSettingsVetoDiagnostic diagnostic, final Locale locale) {
        final ResourceBundle bundle = loadBundle(locale);
        final String title = text(bundle, KEY_TITLE, FALLBACK_TITLE);
        final String body = formatMessage(diagnostic, locale);
        final JOptionPane pane = new JOptionPane(body, JOptionPane.WARNING_MESSAGE);
        final JDialog dialog = pane.createDialog(null, title);
        TurboismWindowFactory.style(dialog);
        dialog.setName(DIALOG_NAME);
        dialog.setModalityType(Dialog.ModalityType.MODELESS);
        dialog.setAlwaysOnTop(true);
        dialog.setLocationRelativeTo(null);
        dialog.setVisible(true);
        dialog.toFront();
    }

    private static String resolveBody(final ResourceBundle bundle, final String key, final String detail) {
        if (!detail.isEmpty()) {
            final String specific = lookup(bundle, KEY_PREFIX + key + DETAIL_SEPARATOR + detail);
            if (specific != null) {
                return specific;
            }
        }
        final String byKey = lookup(bundle, KEY_PREFIX + key);
        if (byKey != null) {
            return byKey;
        }
        // Plugin-resolved localized rejection messages are surfaced directly without hiding them.
        if (looksHumanReadable(detail)) {
            return text(bundle, KEY_GENERIC_HEADER, FALLBACK_GENERIC_HEADER) + "\n\n" + detail;
        }
        return text(bundle, KEY_GENERIC, FALLBACK_GENERIC);
    }

    private static boolean looksHumanReadable(final String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (c == ' ' || c > ASCII_MAX) {
                return true;
            }
        }
        return false;
    }

    private static ResourceBundle loadBundle(final Locale locale) {
        try {
            return ResourceBundle.getBundle(BUNDLE_NAME, locale == null ? Locale.ENGLISH : locale);
        } catch (MissingResourceException ignored) {
            return null;
        }
    }

    private static String lookup(final ResourceBundle bundle, final String key) {
        if (bundle == null || !bundle.containsKey(key)) {
            return null;
        }
        try {
            final String value = bundle.getString(key);
            return (value == null || value.isBlank()) ? null : value;
        } catch (MissingResourceException ignored) {
            return null;
        }
    }

    private static String text(final ResourceBundle bundle, final String key, final String fallback) {
        final String found = lookup(bundle, key);
        return found != null ? found : fallback;
    }
}
