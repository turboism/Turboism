package dev.turboism.plugin.mcp.support.moc;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.support.McpMocPackage;
import dev.turboism.sdk.cubism.core.MocVersion;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocExportType;
import dev.turboism.sdk.json.Json;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

class McpMocNizimaPackageTest {

    private static final String MODEL_JSON = """
            {
              "Version": 3,
              "FileReferences": {
                "Moc": "hero.moc3",
                "Textures": ["textures/texture_00.png"]
              },
              "Groups": []
            }
            """;

    @Test
    void buildUsesStoredForCompressedPayloadsAndDeflatedForMocAndJsonWithMatchingCrcAndSha256() throws Exception {
        byte[] cmo3Bytes = "PK\u0003\u0004MOCK-CMO3-ZIP-PAYLOAD-DATA".getBytes(StandardCharsets.UTF_8);
        var mainTex = new CubismExportTexture(4, 4, new int[16]);
        var previewTex = new CubismExportTexture(2, 2, new int[4]);
        byte[][] mainEncoded = new byte[][] {mainTex.encodePng(false)};
        byte[][] previewEncoded = new byte[][] {previewTex.encodePng(false)};

        var request = sampleRequest(mainTex, previewTex, mainEncoded, previewEncoded, cmo3Bytes, 65536);
        var callbacks = callbacks();

        var first = McpMocNizimaPackage.build(request, callbacks);
        var second = McpMocNizimaPackage.build(request, callbacks);

        assertArrayEquals(first.bytes(), second.bytes());
        assertEquals(first.sha256(), second.sha256());
        assertEquals(McpMocPackage.hash(first.bytes()), first.sha256());

        var outerEntries = inspectZip(first.bytes());
        assertEquals(
                List.of(
                        "export.zip",
                        "preview.zip",
                        "original.zip",
                        "export-fidelity-report.json",
                        "export-manifest.json"),
                List.copyOf(outerEntries.keySet()));

        assertStoredEntry(outerEntries.get("export.zip"));
        assertStoredEntry(outerEntries.get("preview.zip"));
        assertStoredEntry(outerEntries.get("original.zip"));
        assertDeflatedEntry(outerEntries.get("export-fidelity-report.json"));
        assertDeflatedEntry(outerEntries.get("export-manifest.json"));

        // Verify manifest artifact lengths and SHA-256 digests match outer entry payloads.
        var artifacts = (List<?>) first.manifest().get("artifacts");
        assertEquals(4, artifacts.size());
        for (Object raw : artifacts) {
            var row = (Map<?, ?>) raw;
            String path = (String) row.get("path");
            byte[] payload = outerEntries.get(path).bytes();
            assertEquals(payload.length, ((Number) row.get("byteLength")).intValue(), path);
            assertEquals(McpMocPackage.hash(payload), row.get("sha256"), path);
        }

        // Verify export.zip inner entry compression methods.
        var exportInner = inspectZip(outerEntries.get("export.zip").bytes());
        assertDeflatedEntry(exportInner.get("hero.moc3"));
        assertStoredEntry(exportInner.get("textures/texture_00.png"));
        assertArrayEquals(
                mainEncoded[0], exportInner.get("textures/texture_00.png").bytes());
        assertDeflatedEntry(exportInner.get("hero.model3.json"));

        // Verify preview.zip inner entry compression methods.
        var previewInner = inspectZip(outerEntries.get("preview.zip").bytes());
        assertDeflatedEntry(previewInner.get("hero.moc3"));
        assertStoredEntry(previewInner.get("textures/texture_00.png"));
        assertArrayEquals(
                previewEncoded[0], previewInner.get("textures/texture_00.png").bytes());
        assertDeflatedEntry(previewInner.get("hero.model3.json"));

        // Verify original.zip inner .cmo3 entry is STORED with exact bytes.
        var originalInner = inspectZip(outerEntries.get("original.zip").bytes());
        assertEquals(List.of("hero.cmo3"), List.copyOf(originalInner.keySet()));
        assertStoredEntry(originalInner.get("hero.cmo3"));
        assertArrayEquals(cmo3Bytes, originalInner.get("hero.cmo3").bytes());
    }

    @Test
    void buildEnforcesInnerAndOuterArchiveBudgetLimitsImmediately() throws Exception {
        byte[] cmo3Bytes = new byte[512];
        for (int i = 0; i < cmo3Bytes.length; i++) {
            cmo3Bytes[i] = (byte) (i * 31 + 7);
        }
        var mainTex = new CubismExportTexture(4, 4, new int[16]);
        var previewTex = new CubismExportTexture(2, 2, new int[4]);
        byte[][] mainEncoded = new byte[][] {mainTex.encodePng(false)};
        byte[][] previewEncoded = new byte[][] {previewTex.encodePng(false)};
        var callbacks = callbacks();

        var fullArchive = McpMocNizimaPackage.build(
                sampleRequest(mainTex, previewTex, mainEncoded, previewEncoded, cmo3Bytes, 65536), callbacks);
        int exactOuterSize = fullArchive.bytes().length;

        // Exact outer size succeeds.
        var atExactLimit = McpMocNizimaPackage.build(
                sampleRequest(mainTex, previewTex, mainEncoded, previewEncoded, cmo3Bytes, exactOuterSize), callbacks);
        assertArrayEquals(fullArchive.bytes(), atExactLimit.bytes());
        assertEquals(fullArchive.sha256(), atExactLimit.sha256());

        // One byte under outer size fails closed with ArchiveBudgetExceededException.
        assertThrows(
                McpMocNizimaPackage.ArchiveBudgetExceededException.class,
                () -> McpMocNizimaPackage.build(
                        sampleRequest(mainTex, previewTex, mainEncoded, previewEncoded, cmo3Bytes, exactOuterSize - 1),
                        callbacks));

        // Tight limit below inner archive size fails closed immediately.
        assertThrows(
                McpMocNizimaPackage.ArchiveBudgetExceededException.class,
                () -> McpMocNizimaPackage.build(
                        sampleRequest(mainTex, previewTex, mainEncoded, previewEncoded, cmo3Bytes, 64), callbacks));
    }

    private static McpMocNizimaPackage.Request sampleRequest(
            CubismExportTexture mainTex,
            CubismExportTexture previewTex,
            byte[][] mainEncoded,
            byte[][] previewEncoded,
            byte[] cmo3Bytes,
            int archiveByteLimit) {
        byte[] moc = new byte[64];
        moc[0] = 'M';
        moc[1] = 'O';
        moc[2] = 'C';
        moc[3] = '3';
        var settings = new CubismMocExportSettings(
                        0, 0, 100, false, false, false, false, true, false, Optional.empty(), true, false)
                .withExportType(CubismMocExportType.NIZIMA);
        var bundle = new CubismMocExport.NizimaBundle(
                "hero", List.of(previewTex), Optional.of(MODEL_JSON), "hero.cmo3", cmo3Bytes);
        var export = new CubismMocExport(
                moc,
                List.of(mainTex),
                settings,
                Optional.empty(),
                Optional.of(MODEL_JSON),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(bundle));
        byte[] fidelityBytes = "{\"schemaVersion\":1}".getBytes(StandardCharsets.UTF_8);
        return new McpMocNizimaPackage.Request(
                export,
                bundle,
                mainEncoded,
                previewEncoded,
                archiveByteLimit,
                McpMocPackage.MAX_ARCHIVE,
                Map.of(),
                "source-hash",
                MocVersion.V5_3,
                McpMocPackage.project(settings),
                null,
                Map.of(),
                null,
                McpMocPackage.PATH_FIDELITY_REPORT,
                fidelityBytes,
                Map.of("lossless", true, "totalLossCount", 0),
                McpMocPackage.PATH_NIZIMA_EXPORT_ZIP,
                McpMocPackage.PATH_NIZIMA_PREVIEW_ZIP,
                McpMocPackage.PATH_NIZIMA_ORIGINAL_ZIP);
    }

    private static McpMocNizimaPackage.SupportCallbacks callbacks() {
        return new McpMocNizimaPackage.SupportCallbacks(
                (nativeJson, fileRefs) -> Map.of("Version", 3, "FileReferences", fileRefs),
                map -> Json.stringify(map).getBytes(StandardCharsets.UTF_8),
                McpMocPackage::hash,
                McpMocPackage::validateExpressionName);
    }

    private static void assertStoredEntry(InspectedEntry entry) {
        assertNotNull(entry);
        assertEquals(ZipEntry.STORED, entry.method(), entry.name());
        assertEquals(entry.bytes().length, entry.size(), entry.name());
        assertEquals(entry.bytes().length, entry.compressedSize(), entry.name());
        var crc = new CRC32();
        crc.update(entry.bytes());
        assertEquals(crc.getValue(), entry.crc(), entry.name());
    }

    private static void assertDeflatedEntry(InspectedEntry entry) {
        assertNotNull(entry);
        assertEquals(ZipEntry.DEFLATED, entry.method(), entry.name());
    }

    private static Map<String, InspectedEntry> inspectZip(byte[] zipBytes) throws IOException {
        var result = new LinkedHashMap<String, InspectedEntry>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                byte[] content = zip.readAllBytes();
                assertNull(result.put(
                        entry.getName(),
                        new InspectedEntry(
                                entry.getName(),
                                entry.getMethod(),
                                entry.getSize(),
                                entry.getCompressedSize(),
                                entry.getCrc(),
                                content)));
            }
        }
        return result;
    }

    private record InspectedEntry(String name, int method, long size, long compressedSize, long crc, byte[] bytes) {}
}
