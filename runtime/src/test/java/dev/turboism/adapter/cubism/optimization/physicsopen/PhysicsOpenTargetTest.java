package dev.turboism.adapter.cubism.optimization.physicsopen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.drag.EditDragResponsivenessTarget;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Pins the reviewed open-path contract to the shipped target-class table.
 *
 * <p>The assertions state the contract's own consistency — one scoped class per generation, one shared
 * row, and descriptors that agree with the class names they embed — instead of restating obfuscated
 * host names. The real-artifact test binds those names to the host bytes.</p>
 */
class PhysicsOpenTargetTest {

    @Test
    void tableScopesExactlyOneHolderPerReviewedGeneration() {
        final Map<String, List<String>> table = PhysicsOpenTarget.targetClassesByVersion();
        assertEquals(ReviewedHostArtifacts.reviewedCubismVersions(), table.keySet());
        for (final var entry : table.entrySet()) {
            assertEquals(1, entry.getValue().size(), entry.getKey());
            final String owner = entry.getValue().get(0);
            assertFalse(owner.isBlank(), entry.getKey());
            assertFalse(owner.contains("."), "table entries are JVM internal names: " + owner);
            assertTrue(owner.contains("/"), owner);
        }
    }

    @Test
    void everyReviewedGenerationResolvesTheSameConsistentContract() {
        String holderOwner = null;
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final Optional<PhysicsOpenTarget> resolved = PhysicsOpenTarget.forReviewedVersion(version);
            assertTrue(resolved.isPresent(), version);
            final PhysicsOpenTarget target = resolved.orElseThrow();
            assertEquals(version, target.version());
            assertEquals(List.of(target.previewHolderOwner()), target.targetClasses());
            assertNotEquals(target.previewHolderOwner(), target.unusedRenderWrapperOwner());
            assertEquals(
                    "L" + target.unusedRenderWrapperOwner() + ";", target.unusedRenderWrapperFieldDescriptor());
            assertEquals(
                    "(L" + target.previewHolderOwner() + ";)V",
                    target.unusedRenderWrapperConstructorDescriptor());
            assertTrue(target.previewHolderConstructorDescriptor().startsWith("("));
            assertTrue(target.previewHolderConstructorDescriptor().endsWith(")V"));
            assertTrue(target.previewHolderConstructorDescriptor().contains(";"));
            assertFalse(target.unusedRenderWrapperField().contains("/"));
            if (holderOwner == null) {
                holderOwner = target.previewHolderOwner();
            }
            assertEquals(holderOwner, target.previewHolderOwner(), version);
        }
    }

    @Test
    void exactArtifactDigestResolvesTheReviewedGeneration() {
        for (final HostArtifactDigest digest : ReviewedHostArtifacts.all()) {
            final Optional<PhysicsOpenTarget> resolved = PhysicsOpenTarget.of(digest);
            assertTrue(resolved.isPresent());
            assertEquals(
                    ReviewedHostArtifacts.cubismVersionOf(digest).orElseThrow(),
                    resolved.orElseThrow().version());
        }
    }

    @Test
    void unreviewedGenerationFailsClosed() {
        assertTrue(PhysicsOpenTarget.forReviewedVersion("9.9.99").isEmpty());
    }

    @Test
    void hookIdentityFollowsTheSharedPreferencePolicy() {
        assertEquals("TURBOISM_PHYSICS_OPEN", PhysicsOpenTarget.HOOK_ID);
        assertEquals(EditDragResponsivenessTarget.ENABLE_PROPERTY, PhysicsOpenTarget.ENABLE_PROPERTY);
        assertNotEquals(PhysicsOpenTarget.ENABLE_PROPERTY, PhysicsOpenTarget.VALIDATION_PROPERTY);
        assertEquals(1, PhysicsOpenTarget.EXPECTED_MATCHES);
        assertEquals(1, PhysicsOpenTarget.EXPECTED_OWNERS);
    }
}
