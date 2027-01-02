package dev.turboism.plugin.shapepasteworkbench.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeObjectKind;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.Status;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ShapePasteCapabilities} across all 21 reviewed Cubism Editor versions
 * ({@code 5.0.00}–{@code 5.3.05}) and {@link ShapePasteErrorFormatter} status mapping.
 */
final class ShapePasteCapabilitiesAndErrorFormatterTest {

    private static final List<String> PRE_52_VERSIONS = List.of(
            "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
            "5.1.03");

    private static final List<String> V52_VERSIONS = List.of("5.2.00", "5.2.01", "5.2.02", "5.2.03");

    private static final List<String> V53_VERSIONS =
            List.of("5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05");

    @Test
    void reviewedVersionMatrixMatchesExpectedFeatureGates() {
        assertEquals(21, PRE_52_VERSIONS.size() + V52_VERSIONS.size() + V53_VERSIONS.size());

        for (final String v : PRE_52_VERSIONS) {
            final ShapePasteCapabilities cap = ShapePasteCapabilities.forVersion(v);
            assertEquals(v, cap.cubismVersion());
            assertTrue(cap.supportsCoreBlendPaste(), "Core blend paste should be supported on " + v);
            assertFalse(cap.supportsSelectiveAttributesAndMirror(), "Attribute/mirror should be gated off on " + v);
            assertFalse(cap.supportsPartAndAliasObjects(), "PART/ALIAS should be gated off on " + v);
            assertTrue(cap.isObjectKindAllowed(ShapeObjectKind.ART_MESH));
            assertTrue(cap.isObjectKindAllowed(ShapeObjectKind.ART_PATH));
            assertTrue(cap.isObjectKindAllowed(ShapeObjectKind.WARP_DEFORMER));
            assertTrue(cap.isObjectKindAllowed(ShapeObjectKind.ROTATION_DEFORMER));
            assertFalse(cap.isObjectKindAllowed(ShapeObjectKind.PART));
            assertFalse(cap.isObjectKindAllowed(ShapeObjectKind.ALIAS));
        }

        for (final String v : V52_VERSIONS) {
            final ShapePasteCapabilities cap = ShapePasteCapabilities.forVersion(v);
            assertEquals(v, cap.cubismVersion());
            assertTrue(cap.supportsCoreBlendPaste());
            assertTrue(cap.supportsSelectiveAttributesAndMirror(), "Attribute/mirror must unlock on " + v);
            assertFalse(cap.supportsPartAndAliasObjects(), "PART/ALIAS must remain gated off on " + v);
            assertFalse(cap.isObjectKindAllowed(ShapeObjectKind.PART));
            assertFalse(cap.isObjectKindAllowed(ShapeObjectKind.ALIAS));
        }

        for (final String v : V53_VERSIONS) {
            final ShapePasteCapabilities cap = ShapePasteCapabilities.forVersion(v);
            assertEquals(v, cap.cubismVersion());
            assertTrue(cap.supportsCoreBlendPaste());
            assertTrue(cap.supportsSelectiveAttributesAndMirror(), "Attribute/mirror must unlock on " + v);
            assertTrue(cap.supportsPartAndAliasObjects(), "PART/ALIAS must unlock on " + v);
            assertTrue(cap.isObjectKindAllowed(ShapeObjectKind.PART));
            assertTrue(cap.isObjectKindAllowed(ShapeObjectKind.ALIAS));
        }
    }

    @Test
    void parsesBetaOrSuffixVersionsAndDefaultsUnknownSafely() {
        final ShapePasteCapabilities beta = ShapePasteCapabilities.forVersion("5.3.00 beta1");
        assertTrue(beta.supportsSelectiveAttributesAndMirror());
        assertTrue(beta.supportsPartAndAliasObjects());

        final ShapePasteCapabilities unknown = ShapePasteCapabilities.forVersion("");
        assertEquals("", unknown.cubismVersion());
        assertTrue(unknown.supportsCoreBlendPaste());
        assertFalse(unknown.supportsSelectiveAttributesAndMirror());
        assertFalse(unknown.supportsPartAndAliasObjects());
    }

    @Test
    void errorFormatterCoversAllStatusesWithoutRawStackTraces() {
        for (final Status status : Status.values()) {
            final String msg = ShapePasteErrorFormatter.formatStatus(status, "detail-" + status.name(), key -> key);
            assertFalse(msg.isBlank(), "Formatted message must not be blank for " + status);
            if (status == Status.INVALID_STATE) {
                assertEquals("error.status.invalidState", msg);
            } else if (status == Status.UNSUPPORTED_VERSION) {
                assertEquals("error.status.unsupportedVersion", msg);
            } else if (status == Status.TYPE_MISMATCH) {
                assertEquals("error.status.typeMismatch", msg);
            } else if (status == Status.NOT_FOUND) {
                assertEquals("error.status.notFound", msg);
            } else if (status == Status.INVALID_ARGUMENT) {
                assertEquals("error.status.invalidArgument", msg);
            } else if (status == Status.UNAVAILABLE) {
                assertEquals("error.status.unavailable", msg);
            }
        }
    }

    @Test
    void formatExceptionUsesStructuredExceptionTypeAndCapabilitiesVersion() {
        final ShapePasteCapabilities v5203 = ShapePasteCapabilities.forVersion("5.2.03");
        final String unsupportedOp = ShapePasteErrorFormatter.formatException(
                new UnsupportedOperationException("Object kind PART requires a newer Cubism Editor version"),
                v5203,
                key -> key + ":{0}");
        assertEquals(
                "error.status.unsupportedVersion:Object kind PART requires a newer Cubism Editor version (Cubism 5.2.03)",
                unsupportedOp);

        final ShapePasteCapabilities pre50 = ShapePasteCapabilities.forVersion("4.2.04");
        final String belowRange = ShapePasteErrorFormatter.formatException(
                new IllegalStateException("Host does not support shape paste"), pre50, key -> key + ":{0}");
        assertEquals("error.status.unsupportedVersion:Host does not support shape paste (Cubism 4.2.04)", belowRange);

        final String alreadyHasVersion = ShapePasteErrorFormatter.formatException(
                new UnsupportedOperationException("Feature unavailable on 5.1.03"),
                ShapePasteCapabilities.forVersion("5.1.03"),
                key -> key + ":{0}");
        assertEquals("error.status.unavailable:Feature unavailable on 5.1.03", alreadyHasVersion);

        final String genericUnsupported = ShapePasteErrorFormatter.formatException(
                new IllegalStateException("Unsupported host operation"), null, key -> key + ":{0}");
        assertEquals("error.status.unsupportedVersion:Unsupported host operation", genericUnsupported);
    }
}
