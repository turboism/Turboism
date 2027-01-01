package dev.turboism.plugin.mcp.domain.visual;

import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.support.McpDigests;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Strictly event-driven, session-scoped, bounded in-memory store for clean pre-overlay software
 * rasterized captures.
 *
 * <p>All eviction and cleanup occur synchronously on write (LRU and pixel/byte budget eviction),
 * explicit release calls, or MCP session close callbacks. Never uses timers, scheduled executors,
 * or background polling threads.</p>
 */
public final class McpCaptureStore {

    /** Alpha compositing mode for straight-alpha {@code TYPE_INT_ARGB} software raster frames. */
    public static final String ALPHA_MODE_STRAIGHT_ARGB = "straight_argb";

    /** Default maximum retained captures per MCP session. */
    public static final int DEFAULT_MAX_CAPTURES_PER_SESSION = 16;

    /** Default maximum retained pixels per MCP session (16 frames of 512x512). */
    public static final long DEFAULT_MAX_SESSION_PIXELS = 4_194_304L;

    /** Default maximum retained decoded pixel bytes per MCP session (16 MiB). */
    public static final long DEFAULT_MAX_SESSION_BYTES = 16L * 1024L * 1024L;

    private static final int BYTES_PER_PIXEL = Integer.BYTES;

    private final int maxCapturesPerSession;
    private final long maxSessionPixels;
    private final long maxSessionBytes;
    private final Map<String, SessionBucket> sessions = new LinkedHashMap<>();

    /** Creates a capture store with default per-session count, pixel, and byte budgets. */
    public McpCaptureStore() {
        this(DEFAULT_MAX_CAPTURES_PER_SESSION, DEFAULT_MAX_SESSION_PIXELS, DEFAULT_MAX_SESSION_BYTES);
    }

    /**
     * Creates a capture store with explicit per-session budgets.
     *
     * @param maxCapturesPerSession maximum retained captures per session
     * @param maxSessionPixels maximum total decoded pixels per session
     * @param maxSessionBytes maximum total decoded pixel bytes per session
     */
    public McpCaptureStore(final int maxCapturesPerSession, final long maxSessionPixels, final long maxSessionBytes) {
        if (maxCapturesPerSession <= 0) {
            throw new IllegalArgumentException("maxCapturesPerSession must be positive");
        }
        if (maxSessionPixels <= 0L) {
            throw new IllegalArgumentException("maxSessionPixels must be positive");
        }
        if (maxSessionBytes <= 0L) {
            throw new IllegalArgumentException("maxSessionBytes must be positive");
        }
        this.maxCapturesPerSession = maxCapturesPerSession;
        this.maxSessionPixels = maxSessionPixels;
        this.maxSessionBytes = maxSessionBytes;
    }

    /** Immutable retained capture record holding clean pre-overlay ARGB pixels and registration metadata. */
    public record StoredCapture(
            String captureId,
            String capturedAt,
            String sourceTool,
            Map<String, Object> state,
            int width,
            int height,
            String pixelCoordinates,
            String alphaMode,
            McpMeshRasterizer.ViewTransform modelToPixelTransform,
            String sha256,
            int byteLength,
            boolean overlaysStripped,
            int[] pixels) {

        /**
         * Validates capture invariants and freezes metadata.
         *
         * @param captureId unique capture identifier
         * @param capturedAt ISO-8601 capture timestamp
         * @param sourceTool MCP tool name that produced the capture
         * @param state immutable document/model/pose binding state
         * @param width image width in pixels
         * @param height image height in pixels
         * @param pixelCoordinates coordinate convention string
         * @param alphaMode alpha compositing mode string
         * @param modelToPixelTransform exact reversible model-to-pixel transform
         * @param sha256 lowercase hex SHA-256 digest of the clean ARGB pixel buffer
         * @param byteLength byte length of the clean ARGB pixel buffer
         * @param overlaysStripped whether diagnostic overlays or head references were excluded
         * @param pixels dense ARGB pixel buffer of length {@code width * height}
         */
        public StoredCapture {
            Objects.requireNonNull(captureId, "captureId");
            Objects.requireNonNull(capturedAt, "capturedAt");
            Objects.requireNonNull(sourceTool, "sourceTool");
            state = state == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(state));
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("Capture dimensions must be positive");
            }
            Objects.requireNonNull(pixelCoordinates, "pixelCoordinates");
            Objects.requireNonNull(alphaMode, "alphaMode");
            Objects.requireNonNull(modelToPixelTransform, "modelToPixelTransform");
            Objects.requireNonNull(sha256, "sha256");
            Objects.requireNonNull(pixels, "pixels");
            if (pixels.length != width * height) {
                throw new IllegalArgumentException("Capture pixel buffer length mismatch: expected " + (width * height)
                        + ", got " + pixels.length);
            }
            if (byteLength <= 0) {
                throw new IllegalArgumentException("byteLength must be positive");
            }
            pixels = pixels.clone();
        }

        /**
         * Returns a defensive copy of the clean pre-overlay ARGB pixel buffer.
         *
         * @return defensive copy of the dense ARGB pixel buffer
         */
        @Override
        public int[] pixels() {
            return pixels.clone();
        }

        long pixelCount() {
            return (long) width * height;
        }

        /**
         * Serializes immutable capture summary metadata for wire responses (excluding pixel data).
         *
         * @return metadata map
         */
        public Map<String, Object> metadataMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("captureId", captureId);
            out.put("capturedAt", capturedAt);
            out.put("sourceTool", sourceTool);
            out.put("state", state);
            out.put("width", width);
            out.put("height", height);
            out.put("pixelCoordinates", pixelCoordinates);
            out.put("alphaMode", alphaMode);
            out.put("modelToPixelTransform", modelToPixelTransform.toMap());
            out.put("sha256", sha256);
            out.put("byteLength", byteLength);
            out.put("overlaysStripped", overlaysStripped);
            return Collections.unmodifiableMap(out);
        }
    }

    /** Result of an explicit release operation. */
    public record ReleaseResult(int releasedCount, int remainingCount, List<String> releasedCaptureIds) {}

    /**
     * Builds a {@link StoredCapture} from clean pre-overlay ARGB pixels, copying the pixel buffer
     * and computing its SHA-256 digest.
     *
     * @param captureId unique capture identifier
     * @param capturedAt ISO-8601 capture timestamp
     * @param sourceTool MCP tool name that produced the capture
     * @param state immutable document/model/pose binding state
     * @param width image width in pixels
     * @param height image height in pixels
     * @param pixelCoordinates coordinate convention string
     * @param alphaMode alpha compositing mode string
     * @param transform exact reversible model-to-pixel transform
     * @param overlaysStripped whether diagnostic overlays or head references were excluded
     * @param cleanPixels dense ARGB pixel buffer of length {@code width * height}
     * @return immutable stored capture ready for retention
     */
    public static StoredCapture ofCleanArgb(
            final String captureId,
            final String capturedAt,
            final String sourceTool,
            final Map<String, Object> state,
            final int width,
            final int height,
            final String pixelCoordinates,
            final String alphaMode,
            final McpMeshRasterizer.ViewTransform transform,
            final boolean overlaysStripped,
            final int[] cleanPixels) {
        final int[] copy = cleanPixels.clone();
        final int byteLength = copy.length * BYTES_PER_PIXEL;
        final String sha256 = sha256Argb(copy);
        return new StoredCapture(
                captureId,
                capturedAt,
                sourceTool,
                state,
                width,
                height,
                pixelCoordinates,
                alphaMode,
                transform,
                sha256,
                byteLength,
                overlaysStripped,
                copy);
    }

    /**
     * Retains a capture in the specified MCP session, synchronously evicting least-recently-used
     * entries in that session as needed to satisfy count, pixel, and byte budgets.
     *
     * @param sessionId MCP session identifier
     * @param capture immutable capture to store
     * @return {@code true} if stored, or {@code false} if this single capture exceeds session budgets
     */
    public synchronized boolean put(final String sessionId, final StoredCapture capture) {
        Objects.requireNonNull(capture, "capture");
        final long capturePixels = capture.pixelCount();
        final long captureBytes = capture.byteLength();
        if (capturePixels > maxSessionPixels || captureBytes > maxSessionBytes) {
            return false;
        }
        final String sessionKey = normalizeSession(sessionId);
        final SessionBucket bucket = sessions.computeIfAbsent(sessionKey, ignored -> new SessionBucket());

        final Entry replaced = bucket.entries.remove(capture.captureId());
        if (replaced != null) {
            bucket.totalPixels -= replaced.pixels;
            bucket.totalBytes -= replaced.bytes;
            replaced.release();
        }

        final Iterator<Map.Entry<String, Entry>> it = bucket.entries.entrySet().iterator();
        while (it.hasNext()
                && (bucket.entries.size() >= maxCapturesPerSession
                        || bucket.totalPixels + capturePixels > maxSessionPixels
                        || bucket.totalBytes + captureBytes > maxSessionBytes)) {
            final Entry oldest = it.next().getValue();
            it.remove();
            bucket.totalPixels -= oldest.pixels;
            bucket.totalBytes -= oldest.bytes;
            oldest.release();
        }

        bucket.entries.put(capture.captureId(), new Entry(capture, capturePixels, captureBytes));
        bucket.totalPixels += capturePixels;
        bucket.totalBytes += captureBytes;
        return true;
    }

    /**
     * Looks up a retained capture strictly within {@code sessionId}, refreshing its LRU recency.
     *
     * @param sessionId MCP session identifier
     * @param captureId capture identifier
     * @return matching capture if present in this session
     */
    public synchronized Optional<StoredCapture> get(final String sessionId, final String captureId) {
        if (captureId == null || captureId.isBlank()) {
            return Optional.empty();
        }
        final SessionBucket bucket = sessions.get(normalizeSession(sessionId));
        if (bucket == null) {
            return Optional.empty();
        }
        final Entry entry = bucket.entries.get(captureId);
        return entry == null || entry.capture == null ? Optional.empty() : Optional.of(entry.capture);
    }

    /**
     * Explicitly releases the specified capture IDs belonging to {@code sessionId}.
     *
     * @param sessionId MCP session identifier
     * @param captureIds capture IDs to release
     * @return release counts and IDs actually removed
     */
    public synchronized ReleaseResult release(final String sessionId, final Collection<String> captureIds) {
        final String sessionKey = normalizeSession(sessionId);
        final SessionBucket bucket = sessions.get(sessionKey);
        if (bucket == null || captureIds == null || captureIds.isEmpty()) {
            return new ReleaseResult(0, bucket == null ? 0 : bucket.entries.size(), List.of());
        }
        final List<String> released = new ArrayList<>();
        for (String id : captureIds) {
            if (id == null) {
                continue;
            }
            final Entry removed = bucket.entries.remove(id);
            if (removed != null) {
                bucket.totalPixels -= removed.pixels;
                bucket.totalBytes -= removed.bytes;
                removed.release();
                released.add(id);
            }
        }
        final int remaining = bucket.entries.size();
        if (remaining == 0) {
            sessions.remove(sessionKey);
        }
        return new ReleaseResult(released.size(), remaining, List.copyOf(released));
    }

    /**
     * Explicitly releases all captures belonging to {@code sessionId}.
     *
     * @param sessionId MCP session identifier
     * @return release counts and IDs removed
     */
    public synchronized ReleaseResult releaseAll(final String sessionId) {
        final String sessionKey = normalizeSession(sessionId);
        final SessionBucket bucket = sessions.remove(sessionKey);
        if (bucket == null || bucket.entries.isEmpty()) {
            return new ReleaseResult(0, 0, List.of());
        }
        final List<String> released = new ArrayList<>(bucket.entries.keySet());
        for (Entry entry : bucket.entries.values()) {
            entry.release();
        }
        bucket.entries.clear();
        bucket.totalPixels = 0L;
        bucket.totalBytes = 0L;
        return new ReleaseResult(released.size(), 0, List.copyOf(released));
    }

    /**
     * Releases every retained capture owned by a closed or expired MCP session.
     *
     * @param sessionId MCP session identifier
     */
    public void dropSession(final String sessionId) {
        releaseAll(sessionId);
    }

    synchronized int size(final String sessionId) {
        final SessionBucket bucket = sessions.get(normalizeSession(sessionId));
        return bucket == null ? 0 : bucket.entries.size();
    }

    synchronized long pixelCount(final String sessionId) {
        final SessionBucket bucket = sessions.get(normalizeSession(sessionId));
        return bucket == null ? 0L : bucket.totalPixels;
    }

    synchronized long byteCount(final String sessionId) {
        final SessionBucket bucket = sessions.get(normalizeSession(sessionId));
        return bucket == null ? 0L : bucket.totalBytes;
    }

    private static String normalizeSession(final String sessionId) {
        return sessionId == null ? "" : sessionId;
    }

    private static String sha256Argb(final int[] pixels) {
        final ByteBuffer buf =
                ByteBuffer.allocate(pixels.length * BYTES_PER_PIXEL).order(ByteOrder.BIG_ENDIAN);
        buf.asIntBuffer().put(pixels);
        return McpDigests.sha256Hex(buf.array());
    }

    private static final class SessionBucket {
        final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(16, 0.75F, true);
        long totalPixels;
        long totalBytes;
    }

    private static final class Entry {
        StoredCapture capture;
        final long pixels;
        final long bytes;

        Entry(final StoredCapture capture, final long pixels, final long bytes) {
            this.capture = capture;
            this.pixels = pixels;
            this.bytes = bytes;
        }

        void release() {
            this.capture = null;
        }
    }
}
