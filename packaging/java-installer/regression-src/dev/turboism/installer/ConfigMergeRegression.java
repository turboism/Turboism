package dev.turboism.installer;

import static dev.turboism.installer.ConfigMergeRegressionSupport.check;
import static dev.turboism.installer.ConfigMergeRegressionSupport.deleteTree;
import static dev.turboism.installer.ConfigMergeRegressionSupport.seedConfig;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Deterministic, stdlib-only regression harness for the bounded config merge
 * (R8 findings). Runs before the live-install matrix; exercises the exact
 * classes shipped in the installer:
 *
 *  - strict RFC 8259 number lexing (leading zeros, missing fraction/exponent
 *    digits, malformed spellings) while preserving valid large
 *    integer/decimal/exponent values via Long/BigDecimal without non-finite
 *    output;
 *  - the runtime-config ownership gate: only a foreign {@code format} string
 *    fails closed without source mutation, while any other parseable document
 *    is normalized to the current v1 schema;
 *  - normalization preserves every user-owned field with a valid value and
 *    drops unknown fields, invalid values, and stale schema identities;
 *  - the consumed-bytes size cap: exactly MAX bytes load, MAX+1 bytes fail
 *    closed, and concurrent growth is detected deterministically from bytes
 *    actually consumed (the same branch a grown file always trips once it
 *    exceeds the bound), never from a size snapshot and with no production
 *    fault switch;
 *  - atomic replacement with ATOMIC_MOVE + REPLACE_EXISTING.
 *
 * Invocation: java -cp <jar> dev.turboism.installer.ConfigMergeRegression
 */
public final class ConfigMergeRegression {

    public static void main(String[] args) throws Exception {
        strictNumbers();
        unicodeEscapeUsesAsciiHexOnly();
        InstallerListenerRegressionSuite.platformPolicy();
        ConfigMigrationRegressionSuite.canonicalIdentity();
        ConfigMigrationRegressionSuite.runtimeConfigMigration();
        ConfigMigrationRegressionSuite.legacyOptimizationDefaultsMigration();
        ConfigMigrationRegressionSuite.runtimeConfigValidation();
        InstallerListenerRegressionSuite.pluginSelectionUpdatesCurrentConfig();
        InstallerListenerRegressionSuite.listenerAppliesSelectionAndPreservesNoOpBytes();
        InstallerListenerRegressionSuite.invalidConfigBlocksManagedRetirement();
        InstallerListenerRegressionSuite.preNormalizeBackupRetainsTheDroppedDocument();
        malformedUtf8();
        sizeBoundary();
        concurrentGrowth();
        atomicReplacement();
        InstallerListenerRegressionSuite.eulaAcknowledgements();
        InstallerListenerRegressionSuite.managedStateCleanup();
        InstallerListenerRegressionSuite.managedStateBackupConfinement();
        InstallerListenerRegressionSuite.windowsProgramsKnownFolder();
        bomHandling();
        InstallerListenerRegressionSuite.retiredPluginCleanup();
        System.out.println("ConfigMergeRegression: all checks passed");
    }

    /** R8.3: strict number lexing. */
    private static void strictNumbers() {
        String[] bad = {"01", "-01", "1.", "1e", "1e+", "1e-", ".5", "+1", "1.2.3", "--1", "1a", "0x1", "1e1.5", "-", ""
        };
        for (String n : bad) {
            try {
                BoundedJson.parse("{\"x\":" + n + "}");
                check("strict number rejects '" + n + "'", false);
            } catch (BoundedJson.JsonException expected) {
                check("strict number rejects '" + n + "'", true);
            }
        }
        String[] good = {
            "0",
            "-0",
            "123",
            "-123",
            "0.5",
            "-0.25",
            "1e10",
            "1E+10",
            "1e-5",
            "1.5e300",
            "123456789012345678901234567890",
            "1e400",
            "10.25e-3"
        };
        for (String n : good) {
            try {
                Object v = BoundedJson.parse("{\"x\":" + n + "}");
                check("strict number accepts '" + n + "'", true);
            } catch (BoundedJson.JsonException e) {
                check("strict number accepts '" + n + "' (got " + e.getMessage() + ")", false);
            }
        }
        // large exponent must round-trip as valid finite JSON
        String s = BoundedJson.serialize(BoundedJson.parse("{\"x\":1e400}"));
        check(
                "1e400 serializes as finite JSON (" + s + ")",
                s.contains("1E+400") && !s.contains("Infinity") && !s.contains("NaN"));
        // large integers stay exact
        String big = BoundedJson.serialize(BoundedJson.parse("{\"x\":123456789012345678901234567890}"));
        check("large integer round-trips exactly (" + big + ")", big.contains("123456789012345678901234567890"));
    }

    /** JSON Unicode escapes accept only RFC 8259 ASCII hexadecimal digits. */
    private static void unicodeEscapeUsesAsciiHexOnly() throws Exception {
        for (String[] fixture : List.of(new String[] {"Arabic-Indic", "١"}, new String[] {"fullwidth", "０"})) {
            final String label = fixture[0];
            final String invalid = "{\"value\":\"\\u" + fixture[1] + "000\"}";
            try {
                BoundedJson.parse(invalid);
                check(label + " Unicode escape rejects non-ASCII hex", false);
            } catch (BoundedJson.JsonException expected) {
                check(label + " Unicode escape rejects non-ASCII hex", true);
            }

            final Path home = Files.createTempDirectory("cfg-merge-unicode-");
            final Path config = home.resolve("config.json");
            final byte[] source = ("{\"format\":\"turboism.runtime.config\"," + "\"schemaVersion\":1,\"note\":\"\\u"
                            + fixture[1] + "000\"}")
                    .getBytes(StandardCharsets.UTF_8);
            try {
                Files.write(config, source);
                try {
                    ConfigMerge.loadExisting(home);
                    check(label + " Unicode escape fails closed through config merge", false);
                } catch (ConfigMerge.ConfigException expected) {
                    check(label + " Unicode escape fails closed through config merge", true);
                }
                check(
                        label + " Unicode escape leaves config bytes unchanged",
                        java.util.Arrays.equals(source, Files.readAllBytes(config)));
            } finally {
                deleteTree(home);
            }
        }
    }

    /**
     * R14: malformed UTF-8 in an unrelated string fails closed through the
     * typed ConfigException and the source bytes stay identical — the strict
     * decoder never replaces the malformed byte and rewrites the field.
     */
    private static void malformedUtf8() throws Exception {
        Path dir = Files.createTempDirectory("cfg-merge-utf8-");
        Path cfg = dir.resolve("config.json");
        try {
            byte[] malformed = new byte[] {
                '{',
                '"',
                'f',
                'o',
                'r',
                'm',
                'a',
                't',
                '"',
                ':',
                '"',
                't',
                'u',
                'r',
                'b',
                'o',
                'i',
                's',
                'm',
                '.',
                'r',
                'u',
                'n',
                't',
                'i',
                'm',
                'e',
                '.',
                'c',
                'o',
                'n',
                'f',
                'i',
                'g',
                '"',
                ',',
                '"',
                's',
                'c',
                'h',
                'e',
                'm',
                'a',
                'V',
                'e',
                'r',
                's',
                'i',
                'o',
                'n',
                '"',
                ':',
                '1',
                ',',
                '"',
                'n',
                'o',
                't',
                'e',
                '"',
                ':',
                '"',
                'a',
                (byte) 0xFF,
                'b',
                '"',
                '}'
            };
            Files.write(cfg, malformed);
            try {
                ConfigMerge.loadExisting(dir);
                check("malformed UTF-8 fails closed", false);
            } catch (ConfigMerge.ConfigException expected) {
                check("malformed UTF-8 fails closed", true);
            }
            check(
                    "malformed UTF-8 source bytes unchanged",
                    java.util.Arrays.equals(Files.readAllBytes(cfg), malformed));
            // contrast: the same document with valid UTF-8 loads and preserves
            // the unrelated field
            byte[] valid = ("{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                            + "\"worktreeId\":\"utf8-test\",\"diagnostics\":{\"note\":\"ab\"}}")
                    .getBytes(StandardCharsets.UTF_8);
            Files.write(cfg, valid);
            Map<String, Object> m = ConfigMerge.loadExisting(dir);
            check(
                    "valid UTF-8 loads and preserves field",
                    m != null
                            && m.get("diagnostics") instanceof Map<?, ?>
                            && "ab".equals(((Map<?, ?>) m.get("diagnostics")).get("note")));
        } finally {
            deleteTree(dir);
        }
    }

    /**
     * Installer manual-review r1: a single leading UTF-8 BOM (PowerShell 5.1
     * Set-Content -Encoding UTF8) is tolerated on every parse/read path and is
     * never serialized back; a second BOM, BOM-only documents and malformed
     * UTF-8 still fail closed. Rewriting a BOM-prefixed config produces a
     * BOM-less file.
     */
    private static void bomHandling() throws Exception {
        String doc = "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,"
                + "\"worktreeId\":\"bom-test\",\"logLevel\":\"DEBUG\"}";
        Object v = BoundedJson.parse("\uFEFF" + doc);
        check("BOM-prefixed document parses", v instanceof Map);
        String s = BoundedJson.serialize(v);
        check("serialization has no BOM", !s.startsWith("\uFEFF") && s.contains("\"logLevel\":\"DEBUG\""));
        check("non-BOM behavior unchanged", "{\"a\":1}".equals(BoundedJson.serialize(BoundedJson.parse("{\"a\":1}"))));
        try {
            BoundedJson.parse("\uFEFF\uFEFF{}");
            check("double BOM fails closed", false);
        } catch (BoundedJson.JsonException expected) {
            check("double BOM fails closed", true);
        }
        try {
            BoundedJson.parse("\uFEFF");
            check("BOM-only document fails closed", false);
        } catch (BoundedJson.JsonException expected) {
            check("BOM-only document fails closed", true);
        }
        String decoded = ConfigMerge.decodeUtf8Strict(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
        check("decodeUtf8Strict accepts BOM bytes", decoded.startsWith("\uFEFF"));

        Path dir = Files.createTempDirectory("cfg-merge-bom-");
        Path cfg = dir.resolve("config.json");
        try {
            byte[] body = doc.getBytes(StandardCharsets.UTF_8);
            byte[] withBom = new byte[3 + body.length];
            withBom[0] = (byte) 0xEF;
            withBom[1] = (byte) 0xBB;
            withBom[2] = (byte) 0xBF;
            System.arraycopy(body, 0, withBom, 3, body.length);
            Files.write(cfg, withBom);
            Map<String, Object> m = ConfigMerge.loadExisting(dir);
            check("config merge with BOM input loads", m != null && "DEBUG".equals(m.get("logLevel")));
            ConfigMerge.write(dir, ConfigMerge.applyPolicy(m, List.of()));
            byte[] rewritten = Files.readAllBytes(cfg);
            check(
                    "rewritten config has no BOM",
                    rewritten.length >= 3
                            && !(rewritten[0] == (byte) 0xEF
                                    && rewritten[1] == (byte) 0xBB
                                    && rewritten[2] == (byte) 0xBF)
                            && new String(rewritten, StandardCharsets.UTF_8).startsWith("{"));
            check("rewritten config reloads", ConfigMerge.loadExisting(dir) != null);
        } finally {
            deleteTree(dir);
        }
    }

    /** R8.1: consumed-bytes bound, exactly MAX loads, MAX+1 fails closed. */
    private static void sizeBoundary() throws Exception {
        Path dir = Files.createTempDirectory("cfg-merge-size-");
        Path cfg = dir.resolve("config.json");
        try {
            // valid JSON of exactly MAX bytes: three strings at the parser's
            // string bound plus trailing whitespace (legal JSON)
            StringBuilder sb = new StringBuilder();
            sb.append("{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,")
                    .append("\"worktreeId\":\"boundary-test\",\"diagnostics\":{");
            int padLen = (int) BoundedJson.MAX_STRING_LEN;
            for (int i = 0; i < 3; i++) {
                if (i > 0) sb.append(',');
                sb.append("\"p")
                        .append(i)
                        .append("\":\"")
                        .append("x".repeat(padLen))
                        .append("\"");
            }
            sb.append("}}");
            int spaces = (int) ConfigMerge.MAX_CONFIG_BYTES - sb.length();
            check("boundary construction fits with padding", spaces >= 0);
            byte[] maxBytes = (sb + " ".repeat(spaces)).getBytes(StandardCharsets.UTF_8);
            check("boundary file is exactly MAX bytes", maxBytes.length == ConfigMerge.MAX_CONFIG_BYTES);
            Files.write(cfg, maxBytes);
            Map<String, Object> m = ConfigMerge.loadExisting(dir);
            check(
                    "exactly MAX bytes still loads",
                    m != null
                            && m.get("diagnostics") instanceof Map<?, ?>
                            && ((Map<?, ?>) m.get("diagnostics")).containsKey("p2"));
            // one more byte: the consumed-byte cap must fail closed, source intact
            Files.write(cfg, (new String(maxBytes, StandardCharsets.UTF_8) + " ").getBytes(StandardCharsets.UTF_8));
            try {
                ConfigMerge.loadExisting(dir);
                check("MAX+1 bytes fails closed", false);
            } catch (ConfigMerge.ConfigException expected) {
                check("MAX+1 bytes fails closed", true);
            }
        } finally {
            deleteTree(dir);
        }
    }

    /**
     * R8.1: deterministic concurrent growth. A writer appends bytes in a
     * tight loop (no sleeps) while the reader repeatedly runs readBounded.
     * The invariant asserted for every attempt: either a valid read of at
     * most MAX bytes or a fail-closed ConfigException — never more than MAX
     * consumed bytes and no other failure mode. Once the writer has pushed
     * the file past the bound, every subsequent attempt MUST fail closed, so
     * the oversized branch is observed deterministically; the growth-during-
     * read interleavings that the race produces exercise the exact same
     * consumed-byte check. No production fault switch is involved.
     */
    private static void concurrentGrowth() throws Exception {
        Path dir = Files.createTempDirectory("cfg-merge-growth-");
        Path file = dir.resolve("config.json");
        try {
            Files.write(
                    file,
                    "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1}".getBytes(StandardCharsets.UTF_8));
            AtomicBoolean writerDone = new AtomicBoolean(false);
            Thread writer = new Thread(
                    () -> {
                        try (FileChannel ch =
                                FileChannel.open(file, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
                            ByteBuffer one = ByteBuffer.wrap(new byte[] {' '});
                            long total = ConfigMerge.MAX_CONFIG_BYTES + (128L * 1024);
                            for (long i = 0; i < total; i++) {
                                one.rewind();
                                ch.write(one);
                            }
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                        writerDone.set(true);
                    },
                    "config-growth-writer");
            writer.start();
            boolean sawOversized = false;
            long maxConsumed = 0;
            long attempts = 0;
            while (!sawOversized && attempts < 2_000_000) {
                attempts++;
                try {
                    byte[] bytes = ConfigMerge.readBounded(file);
                    maxConsumed = Math.max(maxConsumed, bytes.length);
                    if (bytes.length > ConfigMerge.MAX_CONFIG_BYTES) {
                        throw new AssertionError("readBounded returned more than MAX bytes");
                    }
                } catch (ConfigMerge.ConfigException expected) {
                    sawOversized = true;
                }
            }
            writer.join(60_000);
            check("concurrent growth: writer completed", writerDone.get());
            check("concurrent growth: oversized detection fired deterministically", sawOversized);
            check("concurrent growth: never consumed more than MAX bytes", maxConsumed <= ConfigMerge.MAX_CONFIG_BYTES);
            // after the writer finishes the file is far beyond MAX: the next
            // read MUST fail closed
            try {
                ConfigMerge.readBounded(file);
                check("concurrent growth: final grown read fails closed", false);
            } catch (ConfigMerge.ConfigException expected) {
                check("concurrent growth: final grown read fails closed", true);
            }
        } finally {
            deleteTree(dir);
        }
    }

    /** R8.2: atomic replacement with REPLACE_EXISTING over an existing config. */
    private static void atomicReplacement() throws Exception {
        Path dir = Files.createTempDirectory("cfg-merge-replace-");
        try {
            ConfigMerge.write(dir, ConfigMerge.applyPolicy(seedConfig(), List.of()));
            ConfigMerge.write(dir, ConfigMerge.applyPolicy(seedConfig(), List.of("dev.turboism.plugin.x")));
            String text = Files.readString(dir.resolve("config.json"));
            check("second atomic write replaces the existing config", text.contains("dev.turboism.plugin.x"));
            check("replacement keeps canonical identity", text.contains("\"format\":\"turboism.runtime.config\""));
            Map<String, Object> reloaded = ConfigMerge.loadExisting(dir);
            check("replaced config reloads as canonical v1", reloaded != null);
        } finally {
            deleteTree(dir);
        }
    }
}
