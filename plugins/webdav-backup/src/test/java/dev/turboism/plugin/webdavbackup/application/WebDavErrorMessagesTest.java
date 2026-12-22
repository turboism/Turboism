package dev.turboism.plugin.webdavbackup.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.test.plugin.FakePluginContext;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.Locale;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;

final class WebDavErrorMessagesTest {

    private static final PluginLocalization I18N = FakePluginContext.passThroughLocalization(Locale.ENGLISH);

    @Test
    void classifiesHttpStatusCodesFromWebDavSyncTarget() {
        assertEquals(
                "error.auth.unauthorized",
                WebDavErrorMessages.messageKey(
                        new IllegalStateException("webdav collection unavailable: mkcol=405 propfind=401")));
        assertEquals(
                "error.auth.forbidden",
                WebDavErrorMessages.messageKey(new IllegalStateException("webdav put failed: 403 file=a.cmo3")));
        assertEquals(
                "error.path-not-found",
                WebDavErrorMessages.messageKey(
                        new IllegalStateException("webdav collection unavailable: mkcol=409 propfind=404")));
        assertEquals(
                "error.path-not-found",
                WebDavErrorMessages.messageKey(new IllegalStateException("webdav put failed: 409 file=a.cmo3")));
        assertEquals(
                "error.server-error",
                WebDavErrorMessages.messageKey(new IllegalStateException("webdav mkcol failed: 503")));
        assertEquals(
                "error.server-error",
                WebDavErrorMessages.messageKey(new IllegalStateException(
                        "webdav put exhausted retries: a.cmo3", new IOException("webdav put status 502"))));
        assertEquals(
                "error.server-error",
                WebDavErrorMessages.messageKey(new IllegalStateException(
                        "webdav put exhausted retries: a.cmo3", new IOException("webdav put status 429"))));
        assertEquals(
                "error.redirect",
                WebDavErrorMessages.messageKey(
                        new IllegalStateException(
                                "webdav MKCOL redirected (status=302, location=https://other.example); redirects are not followed")));
    }

    @Test
    void classifiesTlsTimeoutAndUnreachableNetworkFailures() {
        assertEquals(
                "error.tls",
                WebDavErrorMessages.messageKey(new IllegalStateException(
                        "webdav request failed: MKCOL", new SSLHandshakeException("PKIX path building failed"))));
        assertEquals(
                "error.timeout",
                WebDavErrorMessages.messageKey(new IllegalStateException(
                        "webdav request failed: PROPFIND", new HttpTimeoutException("request timed out"))));
        assertEquals(
                "error.timeout",
                WebDavErrorMessages.messageKey(new IllegalStateException(
                        "webdav put exhausted retries: a.cmo3", new SocketTimeoutException("Read timed out"))));
        assertEquals(
                "error.unreachable",
                WebDavErrorMessages.messageKey(new IllegalStateException(
                        "webdav request failed: MKCOL", new UnknownHostException("dav.example.invalid"))));
        assertEquals(
                "error.unreachable",
                WebDavErrorMessages.messageKey(new IllegalStateException(
                        "webdav request failed: MKCOL", new ConnectException("Connection refused"))));
        assertEquals("error.unknown", WebDavErrorMessages.messageKey(new IllegalStateException("unexpected error")));
        assertEquals("error.unknown", WebDavErrorMessages.messageKey(null));
    }

    @Test
    void describeNeverLeaksRawExceptionMessagesOrSecrets() {
        final Throwable raw = new IllegalStateException(
                "webdav request failed: PUT /secret/path/backup/webdav.cfg password=my-secret-pw",
                new ConnectException("Connection refused to 127.0.0.1"));
        final String described = WebDavErrorMessages.describe(I18N, raw);
        assertEquals("error.unreachable", described);
        assertFalse(described.contains("my-secret-pw"));
        assertFalse(described.contains("backup/webdav.cfg"));
    }

    @Test
    void allLocaleBundlesOmitTechnicalJargonAndInternalConfigPaths() throws Exception {
        final List<String> bundles = List.of(
                "META-INF/turboism/i18n/messages.properties",
                "META-INF/turboism/i18n/messages_en.properties",
                "META-INF/turboism/i18n/messages_ja.properties",
                "META-INF/turboism/i18n/messages_ko.properties",
                "META-INF/turboism/i18n/messages_zh_Hans.properties",
                "META-INF/turboism/i18n/messages_zh_Hant.properties");
        for (String path : bundles) {
            try (var stream = WebDavErrorMessagesTest.class.getClassLoader().getResourceAsStream(path)) {
                assertTrue(stream != null, "missing bundle " + path);
                final ResourceBundle bundle = new PropertyResourceBundle(stream);
                for (String key : bundle.keySet()) {
                    final String value = bundle.getString(key);
                    assertFalse(
                            value.contains("JDK HttpClient"),
                            path + " key " + key + " must not mention JDK HttpClient");
                    assertFalse(
                            value.contains("backup/webdav.cfg"),
                            path + " key " + key + " must not mention backup/webdav.cfg");
                }
            }
        }
    }
}
