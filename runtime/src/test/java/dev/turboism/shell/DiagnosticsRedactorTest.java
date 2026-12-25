package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DiagnosticsRedactorTest {

    @Test
    void redactsUserHomePathsAndUsernamesAcrossPosixAndWindowsFormats() {
        final DiagnosticsRedactor windowsRedactor = new DiagnosticsRedactor("C:\\Users\\AliceRig", "AliceRig");
        final String winInput = "Loaded config from C:\\Users\\AliceRig\\.turboism\\config.json and "
                + "C:/Users/AliceRig/Documents/model.cmo3 for user AliceRig";
        final String winOutput = windowsRedactor.redact(winInput);

        assertFalse(winOutput.contains("AliceRig"), "username must not remain: " + winOutput);
        assertTrue(winOutput.contains("<user-home>\\.turboism\\config.json"));
        assertTrue(winOutput.contains("<user-home>/Documents/model.cmo3"));
        assertTrue(winOutput.contains("for user <user>"));

        final DiagnosticsRedactor posixRedactor = new DiagnosticsRedactor("/home/rigger42", "rigger42");
        final String posixInput = "Path /home/rigger42/.config/turboism and /Users/otherperson/Library/Logs";
        final String posixOutput = posixRedactor.redact(posixInput);

        assertFalse(posixOutput.contains("rigger42"));
        assertFalse(posixOutput.contains("otherperson"));
        assertTrue(posixOutput.contains("<user-home>/.config/turboism"));
        assertTrue(posixOutput.contains("<user-home>/Library/Logs"));
    }

    @Test
    void redactsBearerTokensAuthorizationHeadersApiKeysJwtsAndUrlCredentials() {
        final DiagnosticsRedactor redactor = new DiagnosticsRedactor("/home/dev", "dev");
        final String input = String.join(
                "\n",
                "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signaturevalue123",
                "Proxy-Authorization: Basic dXNlcjpwYXNz",
                "Header Bearer my-secret-bearer-token-98765",
                "api_key=" + "sk" + "-1234567890abcdef1234567890",
                "github token ghp_1234567890abcdef123456",
                "client_secret: \"superSecretValue!\"",
                "password=hunter2",
                "https://alice:topsecret@example.com/webdav/backup");

        final String redacted = redactor.redact(input);
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiJ9"));
        assertFalse(redacted.contains("dXNlcjpwYXNz"));
        assertFalse(redacted.contains("my-secret-bearer-token-98765"));
        assertFalse(redacted.contains("sk" + "-1234567890abcdef1234567890"));
        assertFalse(redacted.contains("ghp_1234567890abcdef123456"));
        assertFalse(redacted.contains("superSecretValue!"));
        assertFalse(redacted.contains("hunter2"));
        assertFalse(redacted.contains("alice:topsecret"));
        assertTrue(redacted.contains("Authorization: <redacted>"));
        assertTrue(redacted.contains("Proxy-Authorization: <redacted>"));
        assertTrue(redacted.contains("Bearer <redacted>"));
        assertTrue(redacted.contains("https://<redacted>@example.com/webdav/backup"));
    }

    @Test
    void handlesEmptyNullAndLineListsSafely() {
        final DiagnosticsRedactor redactor = new DiagnosticsRedactor("", "");
        assertEquals("", redactor.redact(null));
        assertEquals("", redactor.redact(""));
        assertEquals(
                List.of("line 1", "api_key=<redacted>"), redactor.redactLines(List.of("line 1", "api_key=secret123")));
    }
}
