package dev.turboism.adapter.host;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.internal.Requirements;
import java.util.Objects;

/**
 * Local-only inputs needed to connect one exact host session.
 *
 * @param sessionId the session id
 * @param verificationEvidence the verification evidence
 */
public record HostInstanceDescriptor(String sessionId, HostVerificationEvidence verificationEvidence) {
    /**
     * Creates a new {@code HostInstanceDescriptor} instance.
     *
     * @param sessionId the session id
     * @param verificationEvidence the verification evidence
     */
    public HostInstanceDescriptor {
        sessionId = Requirements.text(sessionId, "sessionId");
        verificationEvidence = Objects.requireNonNull(verificationEvidence, "verificationEvidence");
    }

    @Override
    public String toString() {
        return "HostInstanceDescriptor[sessionId=" + sessionId + ", connectionMaterial=redacted]";
    }
}
