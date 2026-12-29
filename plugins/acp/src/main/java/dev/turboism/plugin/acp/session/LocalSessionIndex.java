package dev.turboism.plugin.acp.session;

import dev.turboism.plugin.acp.protocol.NativeAgentTransport;
import dev.turboism.plugin.acp.support.AcpDigests;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.plugin.ioutils.PluginAtomicFiles;
import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Locally owned session IDs, partitioned by harness and connection configuration. */
final class LocalSessionIndex {
    private final Path file;

    LocalSessionIndex(final Path state, final String harness, final AgentLaunchSpec launch) {
        file = state.resolve("session-index").resolve(identity(harness, launch) + ".json");
    }

    static String identity(final String harness, final AgentLaunchSpec launch) {
        final String identity = harness + "\n" + launch.protocol() + "\n" + Json.stringify(launch.command()) + "\n"
                + launch.workingDirectory();
        return AcpDigests.sha256Hex(identity);
    }

    synchronized List<AcpSessionSummary> sessions() throws IOException {
        if (!Files.exists(file)) return List.of();
        if (Files.size(file) > 4 * 1024 * 1024) throw new IOException("Local session index exceeds limit");
        final List<AcpSessionSummary> sessions = new ArrayList<>();
        try {
            final var root = NativeAgentTransport.object(Json.parseObject(Files.readAllBytes(file)));
            for (Object raw : NativeAgentTransport.list(root.get("sessions"))) {
                final var entry = NativeAgentTransport.object(raw);
                sessions.add(new AcpSessionSummary(
                        NativeAgentTransport.text(entry.get("id")),
                        NativeAgentTransport.text(entry.get("title")),
                        NativeAgentTransport.text(entry.get("updatedAt")),
                        "",
                        Boolean.TRUE.equals(entry.get("pinned"))));
            }
        } catch (IllegalArgumentException failure) {
            throw new IOException("Invalid local session index", failure);
        }
        sessions.sort(java.util.Comparator.comparing(AcpSessionSummary::pinned).reversed());
        return List.copyOf(sessions);
    }

    synchronized void forget(final String id) throws IOException {
        if (id == null || id.isBlank() || !Files.exists(file)) return;
        final var values = new LinkedHashMap<String, AcpSessionSummary>();
        for (var entry : sessions()) values.put(entry.sessionId(), entry);
        if (values.remove(id) == null) return;
        writeEntries(values);
    }

    synchronized void remember(final String id, final String title) throws IOException {
        final var values = new LinkedHashMap<String, AcpSessionSummary>();
        for (var entry : sessions()) values.put(entry.sessionId(), entry);
        final var old = values.get(id);
        values.put(
                id,
                new AcpSessionSummary(
                        id,
                        title.isBlank() && old != null ? old.title() : title,
                        Instant.now().toString(),
                        old != null ? old.model() : "",
                        old != null && old.pinned()));
        if (values.size() > 2000) throw new IOException("Local session index is full");
        writeEntries(values);
    }

    synchronized boolean rename(final String id, final String title) throws IOException {
        if (id == null || id.isBlank() || !Files.exists(file)) return false;
        final String normalized = ConversationHistory.normalizeTitle(title);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Session title must not be blank");
        }
        final var values = new LinkedHashMap<String, AcpSessionSummary>();
        for (var entry : sessions()) values.put(entry.sessionId(), entry);
        final var old = values.get(id);
        if (old == null) return false;
        if (normalized.equals(old.title())) return true;
        values.put(id, new AcpSessionSummary(id, normalized, old.updatedAt(), old.model(), old.pinned()));
        writeEntries(values);
        return true;
    }

    synchronized boolean setPinned(final String id, final boolean pinned) throws IOException {
        if (id == null || id.isBlank() || !Files.exists(file)) return false;
        final var values = new LinkedHashMap<String, AcpSessionSummary>();
        for (var entry : sessions()) values.put(entry.sessionId(), entry);
        final var old = values.get(id);
        if (old == null) return false;
        if (old.pinned() == pinned) return true;
        values.put(id, new AcpSessionSummary(id, old.title(), old.updatedAt(), old.model(), pinned));
        writeEntries(values);
        return true;
    }

    private void writeEntries(final Map<String, AcpSessionSummary> values) throws IOException {
        final var entries = new ArrayList<Map<String, Object>>();
        for (var entry : values.values())
            entries.add(Map.of(
                    "id",
                    entry.sessionId(),
                    "title",
                    entry.title(),
                    "updatedAt",
                    entry.updatedAt(),
                    "pinned",
                    entry.pinned()));
        PluginAtomicFiles.writeString(
                file, Json.stringify(Map.of("version", 1L, "sessions", entries)), PluginAtomicFiles.Durability.NONE);
    }
}
