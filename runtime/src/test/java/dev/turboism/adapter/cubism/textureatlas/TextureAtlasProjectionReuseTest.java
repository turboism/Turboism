package dev.turboism.adapter.cubism.textureatlas;

import static dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasFixture.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyStatus;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPlacement;
import dev.turboism.test.Stubs;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies single-projection reuse, per-projection reflection hoisting, lightweight fingerprint
 * caching, and stale-host invalidation across FolderAtlasAction and MCP write flows.
 */
class TextureAtlasProjectionReuseTest {

    @Test
    void folderAtlasActionFlowPerformsSingleFullProjectionAndHoistsDrawableUses() {
        final Fixture fixture = fixtureWithMeshes();
        final VerifiedTextureAtlasLayoutProvider provider =
                provider(resolver("5.3.02", true), "session-reuse", fixture, PROFILE_5_3_02);
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator);

        // First projection alone: verify handler + drawable-uses are hoisted to 1 lookup regardless of image count.
        final var snapshot = service.current().orElseThrow();
        assertEquals(
                1, fixture.source.textureManager.handlerLookupCount, "handler lookup must be hoisted per projection");
        assertEquals(
                1,
                fixture.source.textureManager.handler.drawableUsesLookupCount,
                "drawable-uses lookup must be hoisted per projection");

        // FolderAtlasAction apply()
        final TextureAtlasLayoutPlan moved = movedPlan(snapshot.currentPlan());
        final TextureAtlasLayoutApplyResult result = service.apply(snapshot.target(), moved);

        assertEquals(Optional.of(TextureAtlasLayoutApplyStatus.APPLIED), result.status());
        assertEquals(1L, provider.fullProjectionCount(), "FolderAtlasAction current()+apply() must project once");
        assertEquals(
                fixture.source.textureManager.images.size(),
                provider.outlineExtractionCount(),
                "Each image outline must be extracted only once across current()+apply()");
    }

    @Test
    void disablingProjectionReuseFailsSingleProjectionRegressionAssertion() {
        final Fixture fixture = fixtureWithMeshes();
        final VerifiedTextureAtlasLayoutProvider provider =
                provider(resolver("5.3.02", true), "session-no-reuse", fixture, PROFILE_5_3_02);
        provider.setProjectionReuseEnabled(false);

        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator);

        final var snapshot = service.current().orElseThrow();
        final TextureAtlasLayoutApplyResult result =
                service.apply(snapshot.target(), movedPlan(snapshot.currentPlan()));
        assertEquals(Optional.of(TextureAtlasLayoutApplyStatus.APPLIED), result.status());

        // Without projection reuse, current() + coordinator.apply() + engine.apply() runs 3 full projections.
        assertEquals(3L, provider.fullProjectionCount());
        assertEquals(3L * fixture.source.textureManager.images.size(), provider.outlineExtractionCount());
    }

    @Test
    void mcpWriteFlowReusesProjectionAndSkipsRedundantOutlineExtractionsOnReadback() {
        final Fixture fixture = fixtureWithMeshes();
        final VerifiedTextureAtlasLayoutProvider provider =
                provider(resolver("5.3.02", true), "session-mcp", fixture, PROFILE_5_3_02);
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator);

        // 1. MCP read() / plan()
        final var initial = service.current().orElseThrow();
        assertEquals(1L, provider.fullProjectionCount());
        assertEquals(fixture.source.textureManager.images.size(), provider.outlineExtractionCount());

        // 2. MCP verify() before apply()
        final var verified = service.current().orElseThrow();
        assertEquals(initial.items(), verified.items());
        assertEquals(initial.currentPlan(), verified.currentPlan());
        assertEquals(1L, provider.fullProjectionCount(), "MCP verify() must reuse cached projection");

        // 3. MCP apply()
        final TextureAtlasLayoutPlan moved = movedPlan(initial.currentPlan());
        final TextureAtlasLayoutApplyResult applyResult = service.apply(initial.target(), moved);
        assertEquals(Optional.of(TextureAtlasLayoutApplyStatus.APPLIED), applyResult.status());
        assertEquals(1L, provider.fullProjectionCount(), "MCP apply() must reuse verified projection");

        // 4. MCP post-apply readback capture(): reads newly written atlas placements, reuses cached outlines.
        final var after = service.current().orElseThrow();
        assertEquals(moved.placements(), after.currentPlan().placements());
        assertEquals(initial.items(), after.items());
        assertEquals(
                fixture.source.textureManager.images.size(),
                provider.outlineExtractionCount(),
                "Post-apply readback must reuse cached per-image outlines when meshes did not change");
    }

    @Test
    void disablingProjectionReuseCausesRedundantOutlinesInMcpWriteFlow() {
        final Fixture fixture = fixtureWithMeshes();
        final VerifiedTextureAtlasLayoutProvider provider =
                provider(resolver("5.3.02", true), "session-mcp-off", fixture, PROFILE_5_3_02);
        provider.setProjectionReuseEnabled(false);
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator);

        final var initial = service.current().orElseThrow();
        service.current().orElseThrow(); // verify()
        assertEquals(
                Optional.of(TextureAtlasLayoutApplyStatus.APPLIED),
                service.apply(initial.target(), movedPlan(initial.currentPlan()))
                        .status());
        service.current().orElseThrow(); // post-apply readback

        // read + verify + coordinator.apply + engine.apply + readback = 5 full outline passes!
        assertEquals(5L, provider.fullProjectionCount());
        assertEquals(5L * fixture.source.textureManager.images.size(), provider.outlineExtractionCount());
    }

    @Test
    void hostMeshOrTransformMutationInvalidatesFingerprintAndRejectsStaleApply() {
        final Fixture fixture = fixtureWithMeshes();
        final VerifiedTextureAtlasLayoutProvider provider =
                provider(resolver("5.3.02", true), "session-stale", fixture, PROFILE_5_3_02);
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator);

        final var snapshot = service.current().orElseThrow();
        // Mutate the first image's ArtMesh positions in place (simulating a concurrent mesh edit).
        final Image firstImage = fixture.source.textureManager.images.get(0);
        final SourceMesh mesh = (SourceMesh) fixture.source
                .textureManager
                .handler
                .drawableUses
                .get(firstImage.guid)
                .iterator()
                .next();
        mesh.xy[2] = 2.0f;
        mesh.xy[4] = 2.0f;

        final TextureAtlasLayoutApplyResult staleResult =
                service.apply(snapshot.target(), movedPlan(snapshot.currentPlan()));
        assertEquals(Optional.of(TextureAtlasLayoutFailureCode.TARGET_STALE), staleResult.failureCode());
        assertEquals(2L, provider.fullProjectionCount(), "In-place mesh mutation must invalidate projection cache");

        final var fresh = service.current().orElseThrow();
        assertNotEquals(snapshot.items(), fresh.items(), "Fresh snapshot must reflect mutated mesh outline");
    }

    private static Fixture fixtureWithMeshes() {
        final Fixture fixture = new Fixture(false);
        final Image first = fixture.source.textureManager.images.get(0);
        final Image second = fixture.source.textureManager.images.get(1);
        fixture.source.textureManager.handler.drawableUses.put(
                first.guid, Set.of(new SourceMesh(new float[] {0, 0, 1, 0, 1, 1, 0, 1})));
        fixture.source.textureManager.handler.drawableUses.put(
                second.guid, Set.of(new SourceMesh(new float[] {0, 0, 1, 0, 1, 1, 0, 1})));
        return fixture;
    }

    @Test
    void deduplicatePageNamesDisambiguatesDuplicateAndBlankAtlasNames() {
        assertEquals(
                List.of("Hair", "Cloth2", "Cloth2 (2)", "Cloth2 (3)", "Atlas 5"),
                VerifiedTextureAtlasLayoutProviderEngine.deduplicatePageNames(
                        List.of("Hair", "Cloth2", "Cloth2", "Cloth2", "  ")));
    }

    private static TextureAtlasLayoutPlan movedPlan(final TextureAtlasLayoutPlan current) {
        return new TextureAtlasLayoutPlan(
                current.pageWidth(),
                current.pageHeight(),
                1,
                List.of(
                        new TextureAtlasPlacement("texture-a", 0, 0, 0, 4, 3, false),
                        new TextureAtlasPlacement("texture-b", 0, 5, 0, 2, 2, false)));
    }

    private static RuntimeTextureAtlasLayoutService service(final TextureAtlasLayoutCoordinator coordinator) {
        final CubismPermissionGate gate = new CubismPermissionGate(
                "plugin.texture-atlas",
                List.of(
                        Stubs.permission(RuntimeTextureAtlasLayoutService.READ_PERMISSION, "test", "test"),
                        Stubs.permission(RuntimeTextureAtlasLayoutService.WRITE_PERMISSION, "test", "test")),
                ignored -> {},
                Clock.systemUTC());
        return new RuntimeTextureAtlasLayoutService(coordinator, gate);
    }
}
