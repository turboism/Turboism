package dev.turboism.plugin.webdavbackup.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.test.plugin.FakePluginContext;
import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.util.Locale;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;

final class WebDavErrorMapperTest {

    private static final PluginLocalization I18N = FakePluginContext.passThroughLocalization(Locale.ENGLISH);

    @Test
    void mapsAuthStatusCodes401And403() {
        final String msg401 = WebDavErrorMapper.toUserMessage(
                I18N, new IllegalStateException("webdav collection unavailable: mkcol=401 propfind=401"));
        final String msg403 = WebDavErrorMapper.toUserMessage(
                I18N, new IllegalStateException("webdav put failed: 403 file=model.cmo3"));

        assertTrue(msg401.startsWith("error.auth"));
        assertTrue(msg401.contains("401"));
        assertTrue(msg403.startsWith("error.auth"));
        assertTrue(msg403.contains("403"));
    }

    @Test
    void mapsMissingPath404And409() {
        final String msg404 = WebDavErrorMapper.toUserMessage(
                I18N, new IllegalStateException("webdav collection unavailable: mkcol=409 propfind=404"));
        final String msg409 = WebDavErrorMapper.toUserMessage(
                I18N, new IllegalStateException("webdav collection unavailable: mkcol=409 propfind=409"));

        assertTrue(msg404.startsWith("error.path"));
        assertTrue(msg404.contains("404"));
        assertTrue(msg409.startsWith("error.path"));
        assertTrue(msg409.contains("409"));
    }

    @Test
    void mapsTlsTimeoutAndNetworkExceptions() {
        assertEquals(
                "error.tls",
                WebDavErrorMapper.toUserMessage(
                        I18N,
                        new IllegalStateException(
                                "webdav request failed: MKCOL",
                                new SSLHandshakeException("PKIX path building failed"))));
        assertEquals(
                "error.timeout",
                WebDavErrorMapper.toUserMessage(
                        I18N,
                        new IllegalStateException(
                                "webdav request failed: PUT", new HttpTimeoutException("request timed out"))));
        assertEquals(
                "error.network",
                WebDavErrorMapper.toUserMessage(
                        I18N,
                        new IllegalStateException(
                                "webdav request failed: MKCOL", new ConnectException("Connection refused"))));
    }

    @Test
    void mapsRedirectAndServerErrorsWithoutLeakingSecrets() {
        final String redirect = WebDavErrorMapper.toUserMessage(
                I18N,
                new IllegalStateException(
                        "webdav PUT redirected (status=302, location=https://other.example); redirects are not followed"));
        final String server =
                WebDavErrorMapper.toUserMessage(I18N, new IllegalStateException("webdav mkcol failed: 503"));

        assertTrue(redirect.startsWith("error.redirect"));
        assertTrue(redirect.contains("302"));
        assertFalse(redirect.contains("other.example"));
        assertTrue(server.startsWith("error.server"));
        assertTrue(server.contains("503"));
    }

    @Test
    void mapsInvalidXmlIncompleteRestoreAndInvalidFileName() {
        assertEquals(
                "error.invalid-xml",
                WebDavErrorMapper.toUserMessage(I18N, new IllegalStateException("webdav propfind invalid xml")));
        assertEquals(
                "error.restore-incomplete",
                WebDavErrorMapper.toUserMessage(
                        I18N, new IllegalStateException("webdav get incomplete: expected=100 actual=42")));
        assertEquals(
                "error.invalid-filename",
                WebDavErrorMapper.toUserMessage(
                        I18N, new IllegalArgumentException("remote file name is invalid: ../bad.cmo3")));
    }
}
