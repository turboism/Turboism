package dev.turboism.shell;

import static dev.turboism.pluginmanagement.PluginCatalogVerifier.MAX_REASON_CODE_POINTS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogDependency;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPermission;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.Color;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.PropertyResourceBundle;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLDocument;
import org.junit.jupiter.api.Test;

class PluginMarketReasonViewTest {
    private static final String README_URL = "https://turboism.dev/plugins/mcp";

    @Test
    void appendsLinkOnlyAfterAnActuallyTruncatedReason() throws Exception {
        final String reason = "r".repeat(MAX_REASON_CODE_POINTS);
        SwingUtilities.invokeAndWait(() -> {
            for (boolean truncated : List.of(false, true)) {
                final var permission = new CatalogPermission("turboism.file.read", "application", reason, truncated);
                final var release = release(List.of(), List.of(permission));
                final JEditorPane pane = PluginMarketReasonView.permissions(
                        localization("_zh_Hans"), "Demo Plugin", false, release, README_URL, ignored -> {});
                assertEquals(truncated ? 1 : 0, linkCount(pane));
                assertEquals(truncated, release.hasTruncatedReasons());
                if (truncated) {
                    final String html = pane.getText();
                    final String text = plainText(pane);
                    assertTrue(text.indexOf(reason) < text.indexOf("内容过长, 请在线查看"));
                    assertTrue(html.contains("href=\"" + README_URL + "\""));
                }
            }
        });
    }

    @Test
    void localizesTheLinkInEveryBundledCatalog() throws Exception {
        final String[][] translations = {
            {"", "Content too long, view online"},
            {"_en", "Content too long, view online"},
            {"_zh_Hans", "内容过长, 请在线查看"},
            {"_zh_Hant", "內容過長, 請線上查看"},
            {"_ja", "内容が長すぎるため、オンラインでご確認ください"},
            {"_ko", "내용이 너무 깁니다. 온라인에서 확인하세요"}
        };
        SwingUtilities.invokeAndWait(() -> {
            for (String[] translation : translations) {
                final PluginLocalization i18n = localization(translation[0]);
                assertEquals(translation[1], i18n.text("market.reason.truncated"));
                final JEditorPane pane = PluginMarketReasonView.truncationNotice(i18n, README_URL, ignored -> {});
                assertTrue(plainText(pane).contains(translation[1]));
                assertEquals(1, linkCount(pane));
            }
        });
    }

    @Test
    void opensOnlyTheOnlineReadmeOnExplicitActivation() throws Exception {
        final List<String> opened = new ArrayList<>();
        final URL readme = new URL(README_URL);
        final URL unrelated = new URL("https://example.com/untrusted");
        SwingUtilities.invokeAndWait(() -> {
            final JEditorPane pane =
                    PluginMarketReasonView.truncationNotice(localization("_en"), README_URL, opened::add);
            fire(pane, HyperlinkEvent.EventType.ENTERED, readme);
            fire(pane, HyperlinkEvent.EventType.ACTIVATED, unrelated);
            fire(pane, HyperlinkEvent.EventType.ACTIVATED, null);
            assertTrue(opened.isEmpty());
            fire(pane, HyperlinkEvent.EventType.ACTIVATED, readme);
            assertEquals(List.of(README_URL), opened);
        });
    }

    @Test
    void treatsCatalogReasonMarkupAsPlainText() throws Exception {
        final String reason = "<img src=\"https://example.com/image\"><a href=\"https://example.com\">bad</a>\n"
                + "[Markdown](https://example.com) & text";
        SwingUtilities.invokeAndWait(() -> {
            final var permission = new CatalogPermission("turboism.file.read", "application", reason, true);
            final JEditorPane pane = PluginMarketReasonView.permissions(
                    localization("_en"),
                    "Demo Plugin",
                    false,
                    release(List.of(), List.of(permission)),
                    README_URL,
                    ignored -> {});
            final HTMLDocument document = (HTMLDocument) pane.getDocument();
            assertEquals(1, linkCount(pane), "only the generated README link may be active");
            assertFalse(document.getIterator(HTML.Tag.IMG).isValid());
            assertTrue(pane.getText().contains("&lt;img"));
            assertTrue(pane.getText().contains("&amp; text"));
        });
    }

    @Test
    void updatesLinkColorsWhenTheThemeChanges() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final JEditorPane pane =
                    PluginMarketReasonView.truncationNotice(localization("_en"), README_URL, ignored -> {});
            pane.setForeground(Color.WHITE);
            pane.setBackground(Color.BLACK);
            assertTrue(pane.getText().contains("#8ab4f8"));
            assertEquals(1, linkCount(pane));
            pane.setBackground(Color.WHITE);
            pane.setForeground(Color.BLACK);
            assertTrue(pane.getText().contains("#155dfc"));
            assertEquals(1, linkCount(pane));
        });
    }

    @Test
    void noticesDependencyTruncationAndPreservesLegacyConstructorDefaults() {
        final var normal =
                new CatalogDependency("dev.turboism.plugin.peer", "1.0.0", "optional", "none", Optional.empty());
        final var truncated = new CatalogDependency(
                "dev.turboism.plugin.peer", "1.0.0", "optional", "none", Optional.of("reason"), true);
        final var permission = new CatalogPermission("turboism.file.read", "application", "reason");
        assertFalse(normal.reasonTruncated());
        assertFalse(permission.reasonTruncated());
        assertFalse(release(List.of(normal), List.of(permission)).hasTruncatedReasons());
        assertTrue(release(List.of(truncated), List.of(permission)).hasTruncatedReasons());
    }

    @Test
    void classifiesRiskTiersAndSortsHighBeforeMediumBeforeStandard() throws Exception {
        assertEquals(
                PluginMarketReasonView.PermissionRiskLevel.HIGH,
                PluginMarketReasonView.classifyRisk("turboism.process.run"));
        assertEquals(
                PluginMarketReasonView.PermissionRiskLevel.HIGH,
                PluginMarketReasonView.classifyRisk("turboism.host.unsafe"));
        assertEquals(
                PluginMarketReasonView.PermissionRiskLevel.MEDIUM,
                PluginMarketReasonView.classifyRisk("turboism.file.read"));
        assertEquals(
                PluginMarketReasonView.PermissionRiskLevel.MEDIUM,
                PluginMarketReasonView.classifyRisk("turboism.file.write"));
        assertEquals(
                PluginMarketReasonView.PermissionRiskLevel.MEDIUM,
                PluginMarketReasonView.classifyRisk("turboism.network.fetch"));
        assertEquals(
                PluginMarketReasonView.PermissionRiskLevel.STANDARD,
                PluginMarketReasonView.classifyRisk("turboism.ui.panel.contribute"));

        final var uiPerm = new CatalogPermission("turboism.ui.panel.contribute", "user", "Add panel");
        final var filePerm = new CatalogPermission("turboism.file.write", "application", "Save output");
        final var procPerm = new CatalogPermission("turboism.process.run", "application", "Invoke tool");
        final var rel = release(List.of(), List.of(uiPerm, filePerm, procPerm));

        SwingUtilities.invokeAndWait(() -> {
            final JEditorPane pane = PluginMarketReasonView.permissions(
                    localization("_zh_Hans"), "Demo Plugin", false, rel, README_URL, ignored -> {});
            final String text = plainText(pane);
            assertTrue(text.contains("高风险"));
            assertTrue(text.contains("中风险"));
            assertTrue(text.contains("常规"));
            assertTrue(text.contains("运行外部进程"));
            assertTrue(text.contains("写入本地文件"));
            assertTrue(text.contains("扩展编辑器界面"));
            assertTrue(text.contains("应用级"));
            assertTrue(text.contains("用户级"));
            assertTrue(text.contains("turboism.process.run"));
            assertTrue(text.contains("turboism.file.write"));
            assertTrue(text.contains("turboism.ui.panel.contribute"));
            assertTrue(text.indexOf("turboism.process.run") < text.indexOf("turboism.file.write"));
            assertTrue(text.indexOf("turboism.file.write") < text.indexOf("turboism.ui.panel.contribute"));
        });
    }

    @Test
    void rendersPluginIdentityTrustBadgeVersionAndAccurateCopyForOfficialAndZeroPermissionPlugins() throws Exception {
        final PluginLocalization zh = localization("_zh_Hans");
        final var zeroPermRelease = release(List.of(), List.of());
        final var permRelease =
                release(List.of(), List.of(new CatalogPermission("turboism.file.read", "application", "Read config")));

        SwingUtilities.invokeAndWait(() -> {
            final JEditorPane officialZeroPane = PluginMarketReasonView.permissions(
                    zh, "Official Tool", true, zeroPermRelease, README_URL, ignored -> {});
            final String officialZeroText = plainText(officialZeroPane);
            assertTrue(officialZeroText.contains("Official Tool"));
            assertTrue(officialZeroText.contains("官方"));
            assertTrue(officialZeroText.contains("v1.0.0"));
            assertTrue(officialZeroText.contains(zh.text("market.permissions.none")));
            assertFalse(officialZeroText.contains(zh.text("market.permission.confirm.message")));

            final JEditorPane officialPermPane = PluginMarketReasonView.permissions(
                    zh, "Official Tool", true, permRelease, README_URL, ignored -> {});
            final String officialPermText = plainText(officialPermPane);
            assertTrue(officialPermText.contains("Official Tool"));
            assertTrue(officialPermText.contains("官方"));
            assertTrue(officialPermText.contains("v1.0.0"));
            assertTrue(officialPermText.contains(zh.text("market.permission.confirm.message.official")));
            assertFalse(officialPermText.contains(zh.text("market.permission.confirm.message")));

            final JEditorPane thirdPartyPermPane = PluginMarketReasonView.permissions(
                    zh, "Community Tool", false, permRelease, README_URL, ignored -> {});
            final String thirdPartyPermText = plainText(thirdPartyPermPane);
            assertTrue(thirdPartyPermText.contains("Community Tool"));
            assertTrue(thirdPartyPermText.contains("第三方"));
            assertTrue(thirdPartyPermText.contains("v1.0.0"));
            assertTrue(thirdPartyPermText.contains(zh.text("market.permission.confirm.message")));
        });
    }

    @Test
    void localizesNewMarketStatusAndPermissionKeysAcrossAllSixBundles() {
        final List<String> suffixes = List.of("", "_en", "_zh_Hans", "_zh_Hant", "_ja", "_ko");
        final List<String> keys = List.of(
                "market.status.select-plugin",
                "market.permission.confirm.continue",
                "market.permission.confirm.message.official",
                "market.permissions.none",
                "market.permissions.count",
                "market.permissions.toggle.show",
                "market.permissions.toggle.hide",
                "market.permission.risk.high",
                "market.permission.risk.medium",
                "market.permission.risk.standard",
                "market.permission.scope.application",
                "market.permission.scope.user",
                "market.permission.name.process-run",
                "market.permission.name.host-unsafe",
                "market.permission.name.file-read",
                "market.permission.name.file-write",
                "market.permission.name.network-fetch",
                "market.deeplink.banner.title.install",
                "market.deeplink.banner.title.update",
                "market.deeplink.banner.message.install",
                "market.deeplink.banner.message.update",
                "market.deeplink.banner.confirm.install",
                "market.deeplink.banner.confirm.update",
                "market.rollback.checking-dependents",
                "market.rollback.check-failed",
                "market.readme.operation-in-progress");
        for (String suffix : suffixes) {
            final PluginLocalization i18n = localization(suffix);
            for (String key : keys) {
                assertTrue(i18n.contains(key), "Missing key " + key + " in messages" + suffix + ".properties");
                assertFalse(i18n.text(key).isBlank(), "Blank value for " + key + " in messages" + suffix);
            }
        }
    }

    private static CatalogRelease release(List<CatalogDependency> dependencies, List<CatalogPermission> permissions) {
        return new CatalogRelease(
                "1.0.0",
                "stable",
                "active",
                Instant.EPOCH,
                "integration",
                List.of(),
                "1.0.0",
                false,
                List.of(),
                List.of("windows-x64"),
                dependencies,
                permissions,
                "https://github.com/turboism/Turboism/releases/tag/v1",
                Optional.empty(),
                new CatalogArtifact(
                        "application/java-archive",
                        "demo.jar",
                        "https://github.com/turboism/Turboism/releases/download/v1/demo.jar",
                        "a".repeat(64),
                        "b".repeat(64),
                        1));
    }

    private static String plainText(JEditorPane pane) {
        try {
            return pane.getDocument().getText(0, pane.getDocument().getLength());
        } catch (javax.swing.text.BadLocationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static int linkCount(JEditorPane pane) {
        int count = 0;
        for (var iterator = ((HTMLDocument) pane.getDocument()).getIterator(HTML.Tag.A);
                iterator.isValid();
                iterator.next()) {
            count++;
        }
        return count;
    }

    private static void fire(JEditorPane pane, HyperlinkEvent.EventType type, URL url) {
        final var event = new HyperlinkEvent(pane, type, url);
        for (var listener : pane.getHyperlinkListeners()) listener.hyperlinkUpdate(event);
    }

    private static PluginLocalization localization(String suffix) {
        final PropertyResourceBundle bundle;
        try (var stream = PluginMarketReasonViewTest.class.getResourceAsStream(
                "/META-INF/turboism/i18n/messages" + suffix + ".properties")) {
            bundle = new PropertyResourceBundle(new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
        return new PluginLocalization() {
            public Locale locale() {
                return Locale.ROOT;
            }

            public String text(String key) {
                return bundle.getString(key);
            }

            public String format(String key, Object... arguments) {
                return MessageFormat.format(text(key), arguments);
            }

            public boolean contains(String key) {
                return bundle.containsKey(key);
            }
        };
    }
}
