package dev.turboism.pluginmanagement;

import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogDependency;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogLocalization;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPermission;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.update.CatalogSchemaReader;
import dev.turboism.pluginmanagement.update.CatalogSignatureSupport;
import java.io.IOException;
import java.io.InputStream;
import java.security.PublicKey;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Cryptographic and schema-v2 verifier for the Plugin Directory catalog.
 *
 * <p>Implements the normative verification order from {@code plugin-directory-api-v2.md}:
 * <ol>
 *   <li>reject an unknown format, schema version, algorithm, or key ID in the detached signature;</li>
 *   <li>hash the exact identity-encoded catalog bytes;</li>
 *   <li>compare {@code catalogSha256} in constant time;</li>
 *   <li>verify Ed25519 over the exact catalog bytes;</li>
 *   <li>parse catalog JSON only after steps 1–4 pass;</li>
 *   <li>validate strict schema v2 and all semantic rules;</li>
 *   <li>reject replay or downgrade against the persisted {@code catalogVersion}.</li>
 * </ol>
 */
public final class PluginCatalogVerifier {

    /** Maximum accepted catalog JSON size (5 MiB). */
    public static final int MAX_CATALOG_BYTES = 5 * 1024 * 1024;

    /** Maximum accepted detached signature envelope size (16 KiB). */
    public static final int MAX_SIGNATURE_BYTES = CatalogSignatureSupport.MAX_SIGNATURE_BYTES;

    /** Maximum accepted trusted-keys manifest size (64 KiB). */
    public static final int MAX_TRUSTED_KEYS_BYTES = 64 * 1024;

    /** Maximum number of trusted keys in an allowlist. */
    public static final int MAX_TRUSTED_KEYS = 16;

    /** Maximum number of plugins in a catalog. */
    public static final int MAX_PLUGINS = 10_000;

    /** Maximum number of releases per plugin. */
    public static final int MAX_RELEASES = 100;

    /** Maximum number of tags per release. */
    public static final int MAX_TAGS = 12;

    /** Maximum number of dependencies per release. */
    public static final int MAX_DEPENDENCIES = 100;

    /** Maximum number of permissions per release. */
    public static final int MAX_PERMISSIONS = 100;

    /** Maximum retained dependency/permission reason length; longer verified text is truncated by Unicode code point. */
    public static final int MAX_REASON_CODE_POINTS = 2000;

    /** Maximum number of Cubism versions per release (aligned with CubismVersionSidecar.MAX_VERSIONS). */
    public static final int MAX_CUBISM_VERSIONS = 256;

    /** Maximum accepted JAR/ZIP artifact size (32 MiB). */
    public static final long MAX_ARTIFACT_BYTES = 32L * 1024L * 1024L;

    /** Bundled resource path for the production trusted Ed25519 public key allowlist. */
    public static final String TRUSTED_KEYS_RESOURCE = "/META-INF/turboism/plugin-catalog-trusted-keys.json";

    /** Expected format identifier for trusted-keys allowlist JSON documents. */
    public static final String TRUSTED_KEYS_FORMAT = "turboism.plugin.catalog.trusted-keys";

    /** Expected schema version for trusted-keys allowlist JSON documents. */
    public static final int TRUSTED_KEYS_SCHEMA_VERSION = 1;

    /** Trusted production key ID for the official Plugin Directory v2 catalog. */
    public static final String PRODUCTION_KEY_ID = "turboism-official-v1";

    /** Pre-trusted rotation key ID for zero-downtime migration to v2 catalog signing. */
    public static final String PRODUCTION_KEY_ID_V2 = "turboism-official-v2";

    private static final Pattern KEY_ID_PATTERN = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
    private static final Set<String> TRUSTED_KEYS_ROOT_KEYS = Set.of("format", "schemaVersion", "keys");

    private static final CatalogSignatureSupport.RejectionFactory<PluginCatalogVerificationException>
            CRYPTO_REJECTIONS =
                    (code, message, cause) -> cause == null ? reject(code, message) : reject(code, message, cause);

    private static final CatalogSchemaReader.RejectionFactory<PluginCatalogVerificationException> SCHEMA_REJECTIONS =
            (code, message, cause) -> cause == null ? reject(code, message) : reject(code, message, cause);

    private final Map<String, TrustedKey> trustedKeys;
    private final boolean requireProduction;

    /** Creates a production verifier loaded with the bundled {@code turboism-official-v1} public key. */
    public PluginCatalogVerifier() {
        this(loadBundledTrustedKeys(), true);
    }

    /**
     * Creates a verifier with an explicit trusted-key allowlist and production-key requirement flag.
     *
     * @param trustedKeys the trusted keys
     * @param requireProduction whether require production is enabled
     */
    public PluginCatalogVerifier(final Map<String, TrustedKey> trustedKeys, final boolean requireProduction) {
        Objects.requireNonNull(trustedKeys, "trustedKeys");
        if (trustedKeys.isEmpty() || trustedKeys.size() > MAX_TRUSTED_KEYS) {
            throw new IllegalArgumentException("trustedKeys size must be between 1 and " + MAX_TRUSTED_KEYS);
        }
        this.trustedKeys = Map.copyOf(trustedKeys);
        this.requireProduction = requireProduction;
    }

    /**
     * Loads and validates the bundled trusted-keys JSON resource.
     *
     * @return the load bundled trusted keys
     */
    public static Map<String, TrustedKey> loadBundledTrustedKeys() {
        try (InputStream stream = PluginCatalogVerifier.class.getResourceAsStream(TRUSTED_KEYS_RESOURCE)) {
            if (stream == null) {
                throw new IllegalStateException("missing bundled trusted keys resource: " + TRUSTED_KEYS_RESOURCE);
            }
            final byte[] bytes = stream.readNBytes(MAX_TRUSTED_KEYS_BYTES + 1);
            return parseTrustedKeys(bytes);
        } catch (IOException failure) {
            throw new IllegalStateException("unable to read bundled trusted keys resource", failure);
        }
    }

    /**
     * Parses and validates a trusted-keys allowlist JSON document.
     *
     * @param bytes the bytes
     * @return the parse trusted keys
     */
    public static Map<String, TrustedKey> parseTrustedKeys(final byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length == 0 || bytes.length > MAX_TRUSTED_KEYS_BYTES) {
            throw new IllegalArgumentException("trusted key allowlist size is out of bounds");
        }
        final ObjectNode root = CatalogSchemaReader.parseStrictObject(
                bytes, "PLUGIN_CATALOG_KEYS_INVALID", "trusted key allowlist", SCHEMA_REJECTIONS);
        CatalogSchemaReader.requireKeysOnly(
                root,
                TRUSTED_KEYS_ROOT_KEYS,
                "PLUGIN_CATALOG_KEYS_INVALID",
                "trusted key allowlist",
                SCHEMA_REJECTIONS);
        CatalogSchemaReader.requireKeysPresent(
                root,
                TRUSTED_KEYS_ROOT_KEYS,
                "PLUGIN_CATALOG_KEYS_INVALID",
                "trusted key allowlist",
                SCHEMA_REJECTIONS);
        final String format = CatalogSchemaReader.requireString(
                root, "format", 1, 100, "PLUGIN_CATALOG_KEYS_INVALID", SCHEMA_REJECTIONS);
        if (!TRUSTED_KEYS_FORMAT.equals(format)) {
            throw new IllegalArgumentException("unsupported trusted key allowlist format: " + format);
        }
        final long schemaVersion = CatalogSchemaReader.requireInt(
                root, "schemaVersion", 1, 100, "PLUGIN_CATALOG_KEYS_INVALID", SCHEMA_REJECTIONS);
        if (schemaVersion != TRUSTED_KEYS_SCHEMA_VERSION) {
            throw new IllegalArgumentException("unsupported trusted key allowlist schemaVersion: " + schemaVersion);
        }
        if (!(root.get("keys") instanceof ObjectNode manifest)) {
            throw new IllegalArgumentException("trusted key allowlist 'keys' must be an object");
        }
        if (manifest.isEmpty() || manifest.size() > MAX_TRUSTED_KEYS) {
            throw new IllegalArgumentException("trusted key allowlist count is out of bounds");
        }
        final Map<String, TrustedKey> keys = new LinkedHashMap<>();
        final var fields = manifest.fields();
        while (fields.hasNext()) {
            final var entry = fields.next();
            final String keyId = entry.getKey();
            if (keyId == null
                    || keyId.isEmpty()
                    || keyId.length() > 100
                    || !KEY_ID_PATTERN.matcher(keyId).matches()) {
                throw new IllegalArgumentException("invalid trusted key id: " + keyId);
            }
            if (!(entry.getValue() instanceof ObjectNode node)) {
                throw new IllegalArgumentException("trusted key entry must be an object: " + keyId);
            }
            CatalogSchemaReader.requireKeysOnly(
                    node, Set.of("pem", "purpose"), "PLUGIN_CATALOG_KEYS_INVALID", keyId, SCHEMA_REJECTIONS);
            final String pem = CatalogSchemaReader.requireString(
                    node, "pem", 1, 4096, "PLUGIN_CATALOG_KEYS_INVALID", SCHEMA_REJECTIONS);
            final String purpose = CatalogSchemaReader.requireString(
                    node, "purpose", 1, 32, "PLUGIN_CATALOG_KEYS_INVALID", SCHEMA_REJECTIONS);
            if (!"production".equals(purpose) && !"test".equals(purpose)) {
                throw new IllegalArgumentException("trusted key purpose must be production or test: " + keyId);
            }
            final PublicKey publicKey = parseEd25519PublicKeyFromPem(pem);
            keys.put(keyId, new TrustedKey(keyId, pem, purpose, publicKey));
        }
        return Map.copyOf(keys);
    }

    /**
     * Parses an X.509 SPKI Ed25519 public key from PEM text, enforcing exact 44-byte DER encoding.
     *
     * @param pem the pem
     * @return the parse ed25519 public key from pem
     */
    public static PublicKey parseEd25519PublicKeyFromPem(final String pem) {
        return CatalogSignatureSupport.decodeSpkiPem(pem);
    }

    /**
     * Returns the immutable trusted-key allowlist configured on this verifier.
     *
     * @return the trusted keys
     */
    public Map<String, TrustedKey> trustedKeys() {
        return trustedKeys;
    }

    /**
     * Verifies {@code catalogBytes} and {@code sigBytes} without consulting a persistence store.
     *
     * @param catalogBytes identity-encoded {@code catalog.json} bytes
     * @param sigBytes identity-encoded {@code catalog.json.sig} bytes
     * @return the verified, immutable {@link PluginCatalog}
     * @throws PluginCatalogVerificationException when any step fails
     */
    public PluginCatalog verify(final byte[] catalogBytes, final byte[] sigBytes) {
        Objects.requireNonNull(catalogBytes, "catalogBytes");
        Objects.requireNonNull(sigBytes, "sigBytes");

        final CatalogSignatureSupport.VerifiedSignature verified = CatalogSignatureSupport.verifyCatalogBytes(
                catalogBytes,
                sigBytes,
                PluginCatalog.SIGNATURE_FORMAT,
                PluginCatalog.SCHEMA_VERSION,
                MAX_CATALOG_BYTES,
                this::resolveAuthorizedKey,
                CRYPTO_REJECTIONS);

        // Parsing and schema validation happen only after the signature proved these bytes.
        final CatalogSchemaReader.ParsedCatalog parsed =
                CatalogSchemaReader.parseCatalog(catalogBytes, PluginCategoryRegistry::isRegistered, SCHEMA_REJECTIONS);
        return toCatalog(parsed, verified.catalogSha256Hex(), verified.keyId());
    }

    private PublicKey resolveAuthorizedKey(final String keyId) {
        final TrustedKey trustedKey = trustedKeys.get(keyId);
        if (trustedKey == null) {
            throw reject("PLUGIN_CATALOG_UNKNOWN_KEY_ID", "unknown signing key id: " + keyId);
        }
        if (requireProduction && !"production".equals(trustedKey.purpose())) {
            throw reject("PLUGIN_CATALOG_NON_PRODUCTION_KEY", "non-production key id: " + keyId);
        }
        return trustedKey.publicKey();
    }

    /**
     * Verifies {@code catalogBytes} and {@code sigBytes}, enforces replay/downgrade protection
     * against {@code stateStore}, and persists the updated watermark on success.
     *
     * @param catalogBytes identity-encoded {@code catalog.json} bytes
     * @param sigBytes identity-encoded {@code catalog.json.sig} bytes
     * @param stateStore persisted catalog watermark store
     * @param etag optional HTTP ETag from the catalog response
     * @return the verified, immutable {@link PluginCatalog}
     * @throws PluginCatalogVerificationException when verification or rollback/replay protection fails
     */
    public PluginCatalog verifyAndAdvance(
            final byte[] catalogBytes,
            final byte[] sigBytes,
            final PluginCatalogStateStore stateStore,
            final Optional<String> etag) {
        return verifyWithState(catalogBytes, sigBytes, stateStore, etag, false);
    }

    /**
     * Verifies {@code catalogBytes} and {@code sigBytes}, requiring a strictly higher
     * {@code catalogVersion} than any previously persisted watermark (rejecting both downgrades
     * and exact replays of an already-applied catalog version).
     *
     * @param catalogBytes identity-encoded {@code catalog.json} bytes
     * @param sigBytes identity-encoded {@code catalog.json.sig} bytes
     * @param stateStore persisted catalog watermark store
     * @param etag optional HTTP ETag from the catalog response
     * @return the verified, immutable {@link PluginCatalog}
     * @throws PluginCatalogVerificationException when verification, downgrade, or replay fails
     */
    public PluginCatalog verifyStrictlyNewer(
            final byte[] catalogBytes,
            final byte[] sigBytes,
            final PluginCatalogStateStore stateStore,
            final Optional<String> etag) {
        return verifyWithState(catalogBytes, sigBytes, stateStore, etag, true);
    }

    private PluginCatalog verifyWithState(
            final byte[] catalogBytes,
            final byte[] sigBytes,
            final PluginCatalogStateStore stateStore,
            final Optional<String> etag,
            final boolean requireStrictlyHigherVersion) {
        Objects.requireNonNull(stateStore, "stateStore");
        Objects.requireNonNull(etag, "etag");
        final PluginCatalog verified = verify(catalogBytes, sigBytes);
        final PluginCatalogStateStore.State current = stateStore.read();
        if (current.catalogVersion().isPresent()) {
            final long previousVersion = current.catalogVersion().getAsLong();
            if (verified.catalogVersion() < previousVersion) {
                throw reject(
                        "PLUGIN_CATALOG_ROLLBACK_REJECTED",
                        "catalogVersion " + verified.catalogVersion() + " is older than persisted " + previousVersion);
            }
            if (verified.catalogVersion() == previousVersion) {
                if (requireStrictlyHigherVersion) {
                    throw reject(
                            "PLUGIN_CATALOG_REPLAY_REJECTED",
                            "catalogVersion " + verified.catalogVersion() + " was replayed without increment");
                }
                final String previousSha = current.catalogSha256().orElse("");
                final Instant previousPublishedAt = current.publishedAt().orElse(Instant.EPOCH);
                if (!verified.catalogSha256().equals(previousSha)
                        || !verified.publishedAt().equals(previousPublishedAt)) {
                    throw reject(
                            "PLUGIN_CATALOG_REPLAY_REJECTED",
                            "catalogVersion " + verified.catalogVersion() + " was replayed with mutated content");
                }
            } else if (current.publishedAt().isPresent()
                    && verified.publishedAt().isBefore(current.publishedAt().orElseThrow())) {
                throw reject(
                        "PLUGIN_CATALOG_ROLLBACK_REJECTED", "catalog publishedAt regressed below persisted timestamp");
            }
        }
        stateStore.save(current.withVerifiedCatalog(verified, catalogBytes, sigBytes, etag));
        return verified;
    }

    private static PluginCatalog toCatalog(
            final CatalogSchemaReader.ParsedCatalog parsed, final String catalogSha256, final String keyId) {
        final List<CatalogPlugin> plugins =
                parsed.plugins().stream().map(PluginCatalogVerifier::toPlugin).toList();
        return new PluginCatalog(
                parsed.format(),
                parsed.schemaVersion(),
                parsed.catalogVersion(),
                parsed.publishedAt(),
                catalogSha256,
                keyId,
                plugins);
    }

    private static CatalogPlugin toPlugin(final CatalogSchemaReader.ParsedPlugin plugin) {
        final Map<String, CatalogLocalization> localizations = new LinkedHashMap<>();
        plugin.localizations()
                .forEach(
                        (locale, loc) -> localizations.put(locale, new CatalogLocalization(loc.name(), loc.summary())));
        final List<CatalogRelease> releases =
                plugin.releases().stream().map(PluginCatalogVerifier::toRelease).toList();
        return new CatalogPlugin(
                plugin.id(),
                plugin.slug(),
                plugin.name(),
                plugin.summary(),
                plugin.trust(),
                plugin.author(),
                plugin.license(),
                plugin.repository(),
                plugin.support(),
                localizations,
                releases);
    }

    private static CatalogRelease toRelease(final CatalogSchemaReader.ParsedRelease release) {
        final List<CatalogDependency> dependencies = release.dependencies().stream()
                .map(d -> new CatalogDependency(
                        d.id(), d.version(), d.type(), d.ordering(), d.reason(), d.reasonTruncated()))
                .toList();
        final List<CatalogPermission> permissions = release.permissions().stream()
                .map(p -> new CatalogPermission(p.id(), p.scope(), p.reason(), p.reasonTruncated()))
                .toList();
        final CatalogSchemaReader.ParsedArtifact a = release.artifact();
        final CatalogArtifact artifact =
                new CatalogArtifact(a.mediaType(), a.fileName(), a.url(), a.sha256(), a.descriptorSha256(), a.size());
        return new CatalogRelease(
                release.version(),
                release.channel(),
                release.status(),
                release.publishedAt(),
                release.category(),
                release.tags(),
                release.turboismApi(),
                release.requiresCubism(),
                release.cubismVersions(),
                release.platforms(),
                dependencies,
                permissions,
                release.releaseUrl(),
                release.sourceRevision(),
                artifact,
                release.hotReload(),
                release.runtime(),
                release.requiresPython());
    }

    private static PluginCatalogVerificationException reject(final String code, final String message) {
        return new PluginCatalogVerificationException(code, message);
    }

    private static PluginCatalogVerificationException reject(
            final String code, final String message, final Throwable cause) {
        return new PluginCatalogVerificationException(code, message, cause);
    }

    /**
     * One trusted Ed25519 public key entry.
     *
     * @param keyId lowercase kebab-case key identifier
     * @param pem SPKI PEM string
     * @param purpose key purpose ({@code "production"} or {@code "test"})
     * @param publicKey parsed JDK {@link PublicKey}
     */
    public record TrustedKey(String keyId, String pem, String purpose, PublicKey publicKey) {
        /**
         * Creates a new {@code TrustedKey} instance.
         *
         * @param keyId the key id
         * @param pem the pem
         * @param purpose the purpose
         * @param publicKey the public key
         */
        public TrustedKey {
            keyId = Objects.requireNonNull(keyId, "keyId");
            pem = Objects.requireNonNull(pem, "pem");
            purpose = Objects.requireNonNull(purpose, "purpose");
            publicKey = Objects.requireNonNull(publicKey, "publicKey");
        }
    }

    /** Failure raised when catalog signature, hash, schema, or replay verification rejects input. */
    public static final class PluginCatalogVerificationException extends IllegalArgumentException {
        /** Code. */
        private final String code;

        /**
         * Creates a verification failure with a stable diagnostic code and detail message.
         *
         * @param code the code
         * @param message the message
         */
        public PluginCatalogVerificationException(final String code, final String message) {
            super(message);
            this.code = Objects.requireNonNull(code, "code");
        }

        /**
         * Creates a verification failure with a stable diagnostic code, detail message, and cause.
         *
         * @param code the code
         * @param message the message
         * @param cause the cause
         */
        public PluginCatalogVerificationException(final String code, final String message, final Throwable cause) {
            super(message, cause);
            this.code = Objects.requireNonNull(code, "code");
        }

        /**
         * Returns the stable machine-readable rejection code.
         *
         * @return the code
         */
        public String code() {
            return code;
        }
    }
}
