package dev.turboism.plugin.acp.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.turboism.plugin.acp.support.AcpJsonTextSupport;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Color;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;

final class AcpChatThemeTest {

    @Test
    void isDarkDelegatesToTurboismThemeTokensUsingFullRgbLuminance() {
        final Object previous = UIManager.get("Panel.background");
        try {
            final Color[] samples = {
                new Color(0x1E1E24),
                new Color(255, 110, 255), // green < 128, but BT.601 luma is 169 (light)
                new Color(0, 140, 0), // green >= 128, but BT.601 luma is 82 (dark)
                new Color(0xF5F6FA),
            };
            for (final Color sample : samples) {
                UIManager.put("Panel.background", sample);
                assertEquals(
                        TurboismThemeTokens.isDark(sample),
                        TurboismThemeTokens.isDark(AcpChatTheme.background()),
                        "AcpChatTheme.background() polarity must match TurboismThemeTokens.isDark for " + sample);
            }
        } finally {
            UIManager.put("Panel.background", previous);
        }
    }

    @Test
    void jsonTextSupportUnescapesCommonSequences() {
        assertEquals("a b \"c\" \\d", AcpJsonTextSupport.unescapeJson("a\\nb\\t\\\"c\\\" \\\\d"));
    }
}
