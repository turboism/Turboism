package dev.turboism.adapter.cubism.editor.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistMutationAction;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistMutationRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SceneGroupBlendMode;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies {@link NativeSceneBlendingBridge} catalog projection, concrete GUID creation, deep-copy
 * duplication without aliasing, scene-group item blending, reordering, and panel refresh fallback.
 */
class NativeSceneBlendingBridgeTest {

    @TempDir
    static Path stubRoot;

    private static URLClassLoader stubLoader;

    @BeforeAll
    static void compileNativeStubs() throws IOException {
        final Path srcDir = stubRoot.resolve("src");
        final Path outDir = stubRoot.resolve("out");
        Files.createDirectories(outDir);

        writeSource(srcDir, "com/live2d/core/a.java", """
                package com.live2d.core;
                public final class a {}
                """);
        writeSource(srcDir, "com/live2d/core/ICopyable.java", """
                package com.live2d.core;
                public interface ICopyable {
                    ICopyable deepCopy(a ctx);
                    void reinit(ICopyable other, a ctx);
                }
                """);
        writeSource(srcDir, "com/live2d/type/Guid.java", """
                package com.live2d.type;
                import java.util.UUID;
                public abstract class Guid {
                    private final String uuid;
                    protected Guid() { this.uuid = UUID.randomUUID().toString(); }
                    protected Guid(String uuid) { this.uuid = uuid; }
                    public String getUuidString() { return uuid; }
                    @Override public String toString() { return uuid; }
                }
                """);
        writeSource(srcDir, "com/live2d/type/CSceneGuid.java", """
                package com.live2d.type;
                public final class CSceneGuid extends Guid {
                    public CSceneGuid() { super(); }
                    public CSceneGuid(String uuid) { super(uuid); }
                }
                """);
        writeSource(srcDir, "com/live2d/type/CSceneGroupGuid.java", """
                package com.live2d.type;
                public final class CSceneGroupGuid extends Guid {
                    public CSceneGroupGuid() { super(); }
                    public CSceneGroupGuid(String uuid) { super(uuid); }
                }
                """);
        writeSource(srcDir, "com/live2d/type/CPlaylistGuid.java", """
                package com.live2d.type;
                public final class CPlaylistGuid extends Guid {
                    public CPlaylistGuid() { super(); }
                    public CPlaylistGuid(String uuid) { super(uuid); }
                }
                """);
        writeSource(srcDir, "com/live2d/type/CArrayList.java", """
                package com.live2d.type;
                import java.util.ArrayList;
                public final class CArrayList<T> extends ArrayList<T> {}
                """);
        writeSource(
                srcDir,
                "com/live2d/cubism/doc/modeling/ui/viewer/sceneBlending/viewerData_SceneBlending/SceneGroupItemType.java",
                """
                package com.live2d.cubism.doc.modeling.ui.viewer.sceneBlending.viewerData_SceneBlending;
                public enum SceneGroupItemType { OVERWRITE, ADDITIVE }
                """);
        writeSource(
                srcDir,
                "com/live2d/cubism/doc/modeling/ui/viewer/sceneBlending/viewerData_SceneBlending/PlaylistItemData.java",
                """
                package com.live2d.cubism.doc.modeling.ui.viewer.sceneBlending.viewerData_SceneBlending;
                import com.live2d.core.ICopyable;
                import com.live2d.core.a;
                import com.live2d.type.CSceneGroupGuid;
                import com.live2d.type.CSceneGuid;
                import com.live2d.type.Guid;
                public final class PlaylistItemData implements ICopyable {
                    private Guid guid;
                    public PlaylistItemData(Guid guid) { this.guid = guid; }
                    public Guid getGuid() { return guid; }
                    public void setGuid(Guid guid) { this.guid = guid; }
                    @Override public PlaylistItemData deepCopy(a ctx) {
                        Guid copyGuid = guid instanceof CSceneGroupGuid
                                ? new CSceneGroupGuid(guid.getUuidString())
                                : new CSceneGuid(guid.getUuidString());
                        return new PlaylistItemData(copyGuid);
                    }
                    @Override public void reinit(ICopyable other, a ctx) {
                        this.guid = ((PlaylistItemData) other).guid;
                    }
                }
                """);
        writeSource(
                srcDir,
                "com/live2d/cubism/doc/modeling/ui/viewer/sceneBlending/viewerData_SceneBlending/PlaylistData.java",
                """
                package com.live2d.cubism.doc.modeling.ui.viewer.sceneBlending.viewerData_SceneBlending;
                import com.live2d.core.ICopyable;
                import com.live2d.core.a;
                import com.live2d.type.CArrayList;
                import com.live2d.type.CPlaylistGuid;
                public final class PlaylistData implements ICopyable {
                    private CPlaylistGuid guid = new CPlaylistGuid();
                    private String name;
                    private CArrayList<PlaylistItemData> list = new CArrayList<>();
                    public PlaylistData(String name) { this.name = name; }
                    public CPlaylistGuid getGuid() { return guid; }
                    public void setGuid(CPlaylistGuid guid) { this.guid = guid; }
                    public String getName() { return name; }
                    public void setName(String name) { this.name = name; }
                    public CArrayList<PlaylistItemData> getList() { return list; }
                    public void setList(CArrayList<PlaylistItemData> list) { this.list = list; }
                    @Override public PlaylistData deepCopy(a ctx) {
                        PlaylistData copy = new PlaylistData(this.name);
                        copy.guid = new CPlaylistGuid(this.guid.getUuidString());
                        for (PlaylistItemData item : this.list) { copy.list.add(item.deepCopy(ctx)); }
                        return copy;
                    }
                    @Override public void reinit(ICopyable other, a ctx) {
                        PlaylistData src = (PlaylistData) other;
                        this.guid = src.guid;
                        this.name = src.name;
                        this.list = new CArrayList<>();
                        for (PlaylistItemData item : src.list) { this.list.add(item.deepCopy(ctx)); }
                    }
                }
                """);
        writeSource(
                srcDir,
                "com/live2d/cubism/doc/modeling/ui/viewer/sceneBlending/viewerData_SceneBlending/SceneGroupItemData.java",
                """
                package com.live2d.cubism.doc.modeling.ui.viewer.sceneBlending.viewerData_SceneBlending;
                import com.live2d.core.ICopyable;
                import com.live2d.core.a;
                import com.live2d.type.CSceneGuid;
                public final class SceneGroupItemData implements ICopyable {
                    private CSceneGuid sceneGuid;
                    private SceneGroupItemType type;
                    private float weight;
                    public SceneGroupItemData(CSceneGuid sceneGuid, SceneGroupItemType type, float weight) {
                        this.sceneGuid = sceneGuid;
                        this.type = type;
                        this.weight = weight;
                    }
                    public CSceneGuid getSceneGuid() { return sceneGuid; }
                    public void setSceneGuid(CSceneGuid sceneGuid) { this.sceneGuid = sceneGuid; }
                    public SceneGroupItemType getType() { return type; }
                    public void setType(SceneGroupItemType type) { this.type = type; }
                    public float getWeight() { return weight; }
                    public void setWeight(float weight) { this.weight = weight; }
                    @Override public SceneGroupItemData deepCopy(a ctx) {
                        return new SceneGroupItemData(new CSceneGuid(sceneGuid.getUuidString()), type, weight);
                    }
                    @Override public void reinit(ICopyable other, a ctx) {
                        SceneGroupItemData src = (SceneGroupItemData) other;
                        this.sceneGuid = src.sceneGuid;
                        this.type = src.type;
                        this.weight = src.weight;
                    }
                }
                """);
        writeSource(
                srcDir,
                "com/live2d/cubism/doc/modeling/ui/viewer/sceneBlending/viewerData_SceneBlending/SceneGroupData.java",
                """
                package com.live2d.cubism.doc.modeling.ui.viewer.sceneBlending.viewerData_SceneBlending;
                import com.live2d.core.ICopyable;
                import com.live2d.core.a;
                import com.live2d.type.CArrayList;
                import com.live2d.type.CSceneGroupGuid;
                public final class SceneGroupData implements ICopyable {
                    private CSceneGroupGuid guid = new CSceneGroupGuid();
                    private String name;
                    private CArrayList<SceneGroupItemData> list = new CArrayList<>();
                    public SceneGroupData(String name) { this.name = name; }
                    public CSceneGroupGuid getGuid() { return guid; }
                    public void setGuid(CSceneGroupGuid guid) { this.guid = guid; }
                    public String getName() { return name; }
                    public void setName(String name) { this.name = name; }
                    public CArrayList<SceneGroupItemData> getList() { return list; }
                    public void setList(CArrayList<SceneGroupItemData> list) { this.list = list; }
                    @Override public SceneGroupData deepCopy(a ctx) {
                        SceneGroupData copy = new SceneGroupData(this.name);
                        copy.guid = new CSceneGroupGuid(this.guid.getUuidString());
                        for (SceneGroupItemData item : this.list) { copy.list.add(item.deepCopy(ctx)); }
                        return copy;
                    }
                    @Override public void reinit(ICopyable other, a ctx) {
                        SceneGroupData src = (SceneGroupData) other;
                        this.guid = src.guid;
                        this.name = src.name;
                        this.list = new CArrayList<>();
                        for (SceneGroupItemData item : src.list) { this.list.add(item.deepCopy(ctx)); }
                    }
                }
                """);
        writeSource(
                srcDir,
                "com/live2d/cubism/doc/modeling/ui/viewer/sceneBlending/viewerData_SceneBlending/CSceneBlendingSettingsSource.java",
                """
                package com.live2d.cubism.doc.modeling.ui.viewer.sceneBlending.viewerData_SceneBlending;
                import com.live2d.core.ICopyable;
                import com.live2d.core.a;
                import com.live2d.type.CArrayList;
                import com.live2d.type.CPlaylistGuid;
                import com.live2d.type.CSceneGroupGuid;
                public final class CSceneBlendingSettingsSource implements ICopyable {
                    private CArrayList<PlaylistData> playlists = new CArrayList<>();
                    private CArrayList<SceneGroupData> sceneGroups = new CArrayList<>();
                    private CPlaylistGuid selectedPlaylistGuid;
                    private CSceneGroupGuid selectedSceneGroupGuid;
                    public CArrayList<PlaylistData> getPlaylists() { return playlists; }
                    public CArrayList<SceneGroupData> getSceneGroups() { return sceneGroups; }
                    public CPlaylistGuid getSelectedPlaylistGuid() { return selectedPlaylistGuid; }
                    public void setSelectedPlaylistGuid(CPlaylistGuid guid) { this.selectedPlaylistGuid = guid; }
                    public CSceneGroupGuid getSelectedSceneGroupGuid() { return selectedSceneGroupGuid; }
                    public void setSelectedSceneGroupGuid(CSceneGroupGuid guid) { this.selectedSceneGroupGuid = guid; }
                    @Override public CSceneBlendingSettingsSource deepCopy(a ctx) {
                        CSceneBlendingSettingsSource copy = new CSceneBlendingSettingsSource();
                        for (PlaylistData p : playlists) { copy.playlists.add(p.deepCopy(ctx)); }
                        for (SceneGroupData g : sceneGroups) { copy.sceneGroups.add(g.deepCopy(ctx)); }
                        copy.selectedPlaylistGuid = selectedPlaylistGuid;
                        copy.selectedSceneGroupGuid = selectedSceneGroupGuid;
                        return copy;
                    }
                    @Override public void reinit(ICopyable other, a ctx) {
                        CSceneBlendingSettingsSource src = (CSceneBlendingSettingsSource) other;
                        this.playlists.clear();
                        for (PlaylistData p : src.playlists) { this.playlists.add(p.deepCopy(ctx)); }
                        this.sceneGroups.clear();
                        for (SceneGroupData g : src.sceneGroups) { this.sceneGroups.add(g.deepCopy(ctx)); }
                        this.selectedPlaylistGuid = src.selectedPlaylistGuid;
                        this.selectedSceneGroupGuid = src.selectedSceneGroupGuid;
                    }
                }
                """);

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final List<String> files = new ArrayList<>();
        try (var stream = Files.walk(srcDir)) {
            stream.filter(p -> p.toString().endsWith(".java")).forEach(p -> files.add(p.toString()));
        }
        final List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(outDir.toString());
        args.addAll(files);
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)), "stub compilation must succeed");
        stubLoader = new URLClassLoader(new URL[] {outDir.toUri().toURL()}, null);
    }

    private static void writeSource(final Path srcDir, final String rel, final String content) throws IOException {
        final Path file = srcDir.resolve(rel);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    @Test
    void readsItemsWithDurationsAddsConcreteGuidsAndDeepCopiesWithoutAliasing() throws Exception {
        final Object settings = newStub(
                "com.live2d.cubism.doc.modeling.ui.viewer.sceneBlending.viewerData_SceneBlending.CSceneBlendingSettingsSource");
        final FakeAnimation animation = new FakeAnimation(List.of(
                new FakeScene(newStub("com.live2d.type.CSceneGuid", "scene-1"), "Idle", 120, 30.0),
                new FakeScene(newStub("com.live2d.type.CSceneGuid", "scene-2"), "Wave", 90, 30.0)));

        // Create playlist and scene group
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(PlaylistMutationAction.CREATE_PLAYLIST, null, "Main", null, null, 0));
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(PlaylistMutationAction.CREATE_SCENE_GROUP, null, "Blend", null, null, 0));

        PlaylistCatalog catalog = NativeSceneBlendingBridge.catalogOf(animation, settings);
        assertEquals(1, catalog.playlists().size());
        assertEquals(1, catalog.sceneGroups().size());
        final String playlistId = catalog.playlists().get(0).id();
        final String groupId = catalog.sceneGroups().get(0).id();

        // Add scene items to scene group with blendMode and weight
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(
                        PlaylistMutationAction.ADD_SCENE_GROUP_ITEM,
                        groupId,
                        null,
                        null,
                        "scene-1",
                        0,
                        SceneGroupBlendMode.OVERWRITE,
                        0.8F,
                        0));
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(
                        PlaylistMutationAction.ADD_SCENE_GROUP_ITEM,
                        groupId,
                        null,
                        null,
                        "scene-2",
                        0,
                        SceneGroupBlendMode.ADDITIVE,
                        0.5F,
                        0));

        // Add concrete CSceneGuid and CSceneGroupGuid items to playlist
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(
                        PlaylistMutationAction.ADD_PLAYLIST_ITEM, playlistId, null, null, "scene-1", 0));
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(
                        PlaylistMutationAction.ADD_PLAYLIST_ITEM, playlistId, null, null, groupId, 0));

        // Unknown itemId must fail closed
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeSceneBlendingBridge.applyPlaylistMutation(
                        stubLoader,
                        animation,
                        settings,
                        new PlaylistMutationRequest(
                                PlaylistMutationAction.ADD_PLAYLIST_ITEM, playlistId, null, null, "missing-id", 0)));

        catalog = NativeSceneBlendingBridge.catalogOf(animation, settings);
        assertEquals(2, catalog.playlists().get(0).items().size());
        assertEquals("scene-1", catalog.playlists().get(0).items().get(0).id());
        assertEquals("Idle", catalog.playlists().get(0).items().get(0).name());
        assertEquals("scene", catalog.playlists().get(0).items().get(0).kind());
        assertEquals(4.0F, catalog.playlists().get(0).items().get(0).durationSeconds(), 1e-4F);
        assertEquals(groupId, catalog.playlists().get(0).items().get(1).id());
        assertEquals("Blend", catalog.playlists().get(0).items().get(1).name());
        assertEquals("scene_group", catalog.playlists().get(0).items().get(1).kind());
        assertEquals(4.0F, catalog.playlists().get(0).items().get(1).durationSeconds(), 1e-4F);

        assertEquals(2, catalog.sceneGroups().get(0).blendItems().size());
        assertEquals(
                SceneGroupBlendMode.OVERWRITE,
                catalog.sceneGroups().get(0).blendItems().get(0).blendMode());
        assertEquals(0.8F, catalog.sceneGroups().get(0).blendItems().get(0).weight(), 1e-4F);
        assertEquals(
                SceneGroupBlendMode.ADDITIVE,
                catalog.sceneGroups().get(0).blendItems().get(1).blendMode());
        assertEquals(0.5F, catalog.sceneGroups().get(0).blendItems().get(1).weight(), 1e-4F);

        // Update and reorder scene group items
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(
                        PlaylistMutationAction.UPDATE_SCENE_GROUP_ITEM,
                        groupId,
                        null,
                        null,
                        null,
                        0,
                        SceneGroupBlendMode.ADDITIVE,
                        0.25F,
                        0));
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(
                        PlaylistMutationAction.REORDER_SCENE_GROUP_ITEM, groupId, null, null, null, 1, null, null, 0));
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(
                        PlaylistMutationAction.REORDER_PLAYLIST_ITEM, playlistId, null, null, null, 1, null, null, 0));

        catalog = NativeSceneBlendingBridge.catalogOf(animation, settings);
        assertEquals("scene-2", catalog.sceneGroups().get(0).blendItems().get(0).sceneId());
        assertEquals("scene-1", catalog.sceneGroups().get(0).blendItems().get(1).sceneId());
        assertEquals(
                SceneGroupBlendMode.ADDITIVE,
                catalog.sceneGroups().get(0).blendItems().get(1).blendMode());
        assertEquals(0.25F, catalog.sceneGroups().get(0).blendItems().get(1).weight(), 1e-4F);
        assertEquals(groupId, catalog.playlists().get(0).items().get(0).id());

        // Duplicate playlist and scene group via deepCopy with fresh GUIDs (no aliasing!)
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(
                        PlaylistMutationAction.DUPLICATE_PLAYLIST, playlistId, null, "Main Copy", null, 0));
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(
                        PlaylistMutationAction.DUPLICATE_SCENE_GROUP, groupId, null, "Blend Copy", null, 0));

        catalog = NativeSceneBlendingBridge.catalogOf(animation, settings);
        assertEquals(2, catalog.playlists().size());
        assertEquals(2, catalog.sceneGroups().size());
        final String dupPlaylistId = catalog.playlists().get(1).id();
        final String dupGroupId = catalog.sceneGroups().get(1).id();
        assertNotEquals(playlistId, dupPlaylistId);
        assertNotEquals(groupId, dupGroupId);

        // Mutating the duplicate must NOT affect the original
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(
                        PlaylistMutationAction.REMOVE_PLAYLIST_ITEM, dupPlaylistId, null, null, null, 0));
        NativeSceneBlendingBridge.applyPlaylistMutation(
                stubLoader,
                animation,
                settings,
                new PlaylistMutationRequest(
                        PlaylistMutationAction.REMOVE_SCENE_GROUP_ITEM, dupGroupId, null, null, null, 0));

        catalog = NativeSceneBlendingBridge.catalogOf(animation, settings);
        assertEquals(2, catalog.playlists().get(0).items().size(), "original playlist must not be aliased");
        assertEquals(1, catalog.playlists().get(1).items().size(), "duplicate playlist item must be removed");
        assertEquals(2, catalog.sceneGroups().get(0).blendItems().size(), "original scene group must not be aliased");
        assertEquals(1, catalog.sceneGroups().get(1).blendItems().size(), "duplicate scene group item must be removed");
    }

    @Test
    void refreshesBothModernAndLegacySceneBlendingPanels() {
        final ModernPanel modern = new ModernPanel();
        NativeSceneBlendingBridge.refreshSceneBlendingPanel(modern);
        assertTrue(modern.refreshed);

        final LegacyPanel legacy = new LegacyPanel();
        NativeSceneBlendingBridge.refreshSceneBlendingPanel(legacy);
        assertFalse(legacy.nonVoidCalled);
        assertTrue(legacy.legacyRefreshed);
    }

    private static Object newStub(final String className, final Object... args) throws Exception {
        final Class<?> cls = Class.forName(className, true, stubLoader);
        if (args.length == 0) {
            return cls.getDeclaredConstructor().newInstance();
        }
        final Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) {
            types[i] = args[i].getClass();
        }
        final Constructor<?> ctor = cls.getDeclaredConstructor(types);
        return ctor.newInstance(args);
    }

    public static final class FakeAnimation {
        private final List<FakeScene> scenes;

        FakeAnimation(final List<FakeScene> scenes) {
            this.scenes = scenes;
        }

        public List<FakeScene> getScenes() {
            return scenes;
        }
    }

    public static final class FakeScene {
        private final Object guid;
        private final String name;
        private final FakeMovieInfo movieInfo;

        FakeScene(final Object guid, final String name, final int duration, final double fps) {
            this.guid = guid;
            this.name = name;
            this.movieInfo = new FakeMovieInfo(duration, fps);
        }

        public Object getGuid() {
            return guid;
        }

        public String getSceneName() {
            return name;
        }

        public FakeMovieInfo getMovieInfo() {
            return movieInfo;
        }
    }

    public static final class FakeMovieInfo {
        private final int duration;
        private final double fps;

        FakeMovieInfo(final int duration, final double fps) {
            this.duration = duration;
            this.fps = fps;
        }

        public int getDuration() {
            return duration;
        }

        public double getFps() {
            return fps;
        }
    }

    public static final class ModernPanel {
        boolean refreshed;

        public void f() {
            refreshed = true;
        }
    }

    public static final class LegacyPanel {
        boolean nonVoidCalled;
        boolean legacyRefreshed;

        public Object f() {
            nonVoidCalled = true;
            return new Object();
        }

        public void g() {
            legacyRefreshed = true;
        }
    }
}
