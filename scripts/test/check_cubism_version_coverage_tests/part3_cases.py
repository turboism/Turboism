from __future__ import annotations

from check_cubism_version_coverage_tests.common import (
    CubismVersionCoverageBase,
    Path,
    subprocess,
    tempfile,
    zipfile,
)


class CubismVersionCoverageTestsPart3(CubismVersionCoverageBase):
    def test_editor_swing_history_undo_semantics_verification(self) -> None:
        """verify_editor_swing_history_undo_semantics passes valid layouts and rejects mismatches."""
        from check_cubism_version_coverage import _load_bytecode_verifier
        from cubism_bytecode_semantics import (
            verify_editor_swing_history_undo_semantics as _verify_editor_swing_history_undo_semantics,
        )

        sources = {
            "jp/noids/movie/track/IMvTrack.java": (
                "package jp.noids.movie.track;\n"
                "public class IMvTrack {\n"
                "    public int getStart() { return 0; }\n"
                "    public void setStart(int v) {}\n"
                "    public int getDuration() { return 0; }\n"
                "    public void setDuration(int v) {}\n"
                "    public int getInternalOffset() { return 0; }\n"
                "    public void setInternalOffset(int v) {}\n"
                "}\n"
            ),
            "jp/noids/movie/core/MvMovieInfo.java": (
                "package jp.noids.movie.core;\n"
                "public class MvMovieInfo {\n"
                "    public int getFadeInMSec() { return 0; }\n"
                "    public void setFadeInMSec(int v) {}\n"
                "    public int getFadeOutMSec() { return 0; }\n"
                "    public void setFadeOutMSec(int v) {}\n"
                "}\n"
            ),
            "jp/noids/movie/scene/MvScene.java": (
                "package jp.noids.movie.scene;\n"
                "import jp.noids.movie.core.MvMovieInfo;\n"
                "public class MvScene {\n"
                "    public MvMovieInfo getMovieInfo() { return new MvMovieInfo(); }\n"
                "}\n"
            ),
            "jp/noids/movie/ui/track/edit/a/a.java": (
                "package jp.noids.movie.ui.track.edit.a;\n"
                "import jp.noids.movie.track.IMvTrack;\n"
                "public class a {\n"
                "    IMvTrack a; int b; int c;\n"
                "    public a(IMvTrack t) { this.a = t; this.b = t.getDuration(); }\n"
                "    public void redo() { this.b = this.a.getDuration(); this.a.setDuration(this.c); }\n"
                "    public void undo() { this.c = this.a.getDuration(); this.a.setDuration(this.b); }\n"
                "}\n"
            ),
            "jp/noids/movie/ui/track/edit/a/g.java": (
                "package jp.noids.movie.ui.track.edit.a;\n"
                "import jp.noids.movie.track.IMvTrack;\n"
                "public class g {\n"
                "    IMvTrack a; int b; int c;\n"
                "    public g(IMvTrack t) { this.a = t; this.b = t.getStart(); }\n"
                "    public void redo() { this.b = this.a.getStart(); this.a.setStart(this.c); }\n"
                "    public void undo() { this.c = this.a.getStart(); this.a.setStart(this.b); }\n"
                "}\n"
            ),
            "jp/noids/movie/ui/track/edit/a/c.java": (
                "package jp.noids.movie.ui.track.edit.a;\n"
                "import jp.noids.movie.track.IMvTrack;\n"
                "public class c {\n"
                "    IMvTrack a; int b; int c; int d; int e; int f; int g;\n"
                "    public c(IMvTrack t) {\n"
                "        this.a = t;\n"
                "        this.b = t.getStart();\n"
                "        this.d = t.getDuration();\n"
                "        this.f = t.getInternalOffset();\n"
                "    }\n"
                "    public void redo() {\n"
                "        this.b = this.a.getStart();\n"
                "        this.d = this.a.getDuration();\n"
                "        this.f = this.a.getInternalOffset();\n"
                "        this.a.setStart(this.c);\n"
                "        this.a.setDuration(this.e);\n"
                "        this.a.setInternalOffset(this.g);\n"
                "    }\n"
                "    public void undo() {\n"
                "        this.c = this.a.getStart();\n"
                "        this.e = this.a.getDuration();\n"
                "        this.g = this.a.getInternalOffset();\n"
                "        this.a.setStart(this.b);\n"
                "        this.a.setDuration(this.d);\n"
                "        this.a.setInternalOffset(this.f);\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/anime/ctrl/a/f.java": (
                "package jp.live2d.anime.ctrl.a;\n"
                "import jp.noids.movie.scene.MvScene;\n"
                "public class f {\n"
                "    MvScene a; int b; int c; int d; int e;\n"
                "    public f(MvScene s, int inMs, int outMs) {\n"
                "        this.a = s; this.d = inMs; this.e = outMs; this.redo();\n"
                "    }\n"
                "    public void redo() {\n"
                "        this.b = this.a.getMovieInfo().getFadeInMSec();\n"
                "        this.c = this.a.getMovieInfo().getFadeOutMSec();\n"
                "        this.a.getMovieInfo().setFadeInMSec(this.d);\n"
                "        this.a.getMovieInfo().setFadeOutMSec(this.e);\n"
                "    }\n"
                "    public void undo() {\n"
                "        this.d = this.a.getMovieInfo().getFadeInMSec();\n"
                "        this.e = this.a.getMovieInfo().getFadeOutMSec();\n"
                "        this.a.getMovieInfo().setFadeInMSec(this.b);\n"
                "        this.a.getMovieInfo().setFadeOutMSec(this.c);\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/cubism/ui/morphEditor/TextureImage.java": (
                "package jp.live2d.cubism.ui.morphEditor;\npublic class TextureImage {}\n"
            ),
            "jp/live2d/cubism/ui/morphEditor/TextureManager.java": (
                "package jp.live2d.cubism.ui.morphEditor;\n"
                "public class TextureManager {\n"
                "    public int getTextureImageNo(TextureImage img) { return 0; }\n"
                "    public boolean deleteTextureImage(TextureImage img) { return true; }\n"
                "    public int insertTextureImage(TextureImage img, int idx) { return idx; }\n"
                "}\n"
            ),
            "jp/live2d/cubism/ui/morphEditor/a/a.java": (
                "package jp.live2d.cubism.ui.morphEditor.a;\n"
                "import jp.live2d.cubism.ui.morphEditor.TextureImage;\n"
                "import jp.live2d.cubism.ui.morphEditor.TextureManager;\n"
                "public class a {\n"
                "    TextureManager a; TextureImage b; int c; int wrongIdx;\n"
                "    public void redo() {\n"
                "        this.c = this.a.getTextureImageNo(this.b);\n"
                "        this.a.deleteTextureImage(this.b);\n"
                "    }\n"
                "    public void undo() {\n"
                "        this.a.insertTextureImage(this.b, this.c);\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/type_editor/g.java": (
                "package jp.live2d.type_editor;\n"
                "public class g extends java.awt.geom.Point2D.Double {}\n"
            ),
            "jp/noids/model3Dp/parts/draw/data/DDPointShapeFill.java": (
                "package jp.noids.model3Dp.parts.draw.data;\n"
                "import jp.live2d.type_editor.g;\n"
                "public class DDPointShapeFill {\n"
                "    public static class a {\n"
                "        public a g() { return null; }\n"
                "    }\n"
                "    public a insertNewPoint(g pt, float w, boolean e, boolean f, a anchor) { return null; }\n"
                "    public boolean deletePoints(a[] pts) { return true; }\n"
                "}\n"
            ),
            "jp/live2d/cubism/view/event/aj.java": (
                "package jp.live2d.cubism.view.event;\n"
                "import jp.live2d.type_editor.g;\n"
                "import jp.noids.model3Dp.parts.draw.data.DDPointShapeFill;\n"
                "public class aj {\n"
                "    public static class a {\n"
                "        DDPointShapeFill a;\n"
                "        DDPointShapeFill.a b;\n"
                "        DDPointShapeFill.a c;\n"
                "        g d;\n"
                "        boolean e; boolean f; boolean g; float h;\n"
                "        public void redo() { if (this.g) { a(); } else { b(); } }\n"
                "        public void undo() { if (this.g) { b(); } else { a(); } }\n"
                "        private void a() { this.b = this.a.insertNewPoint(this.d, this.h, this.e, this.f, this.c); }\n"
                "        private void b() { this.a.deletePoints(new DDPointShapeFill.a[] { this.b }); this.c = this.b.g(); }\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/type_editor/a.java": (
                "package jp.live2d.type_editor;\n"
                "import java.awt.geom.AffineTransform;\n"
                "public class a extends AffineTransform {\n"
                "    public a a() { return new a(); }\n"
                "}\n"
            ),
            "jp/live2d/cubism/ui/A/g.java": ("package jp.live2d.cubism.ui.A;\npublic class g {}\n"),
            "jp/live2d/cubism/ui/A/g$g.java": (
                "package jp.live2d.cubism.ui.A;\n"
                "public class g$g {\n"
                "    jp.live2d.type_editor.a a;\n"
                "    jp.live2d.type_editor.a b;\n"
                "    jp.live2d.type_editor.a c;\n"
                "    final g d;\n"
                "    public g$g(g outer, jp.live2d.type_editor.a target) {\n"
                "        this.d = outer;\n"
                "        this.a = target;\n"
                "        this.b = target.a();\n"
                "    }\n"
                "    public void undo() {\n"
                "        if (this.c == null) { this.c = this.a.a(); }\n"
                "        this.a.setTransform(this.b);\n"
                "    }\n"
                "    public void redo() {\n"
                "        if (this.b == null) { this.b = this.a.a(); }\n"
                "        this.a.setTransform(this.c);\n"
                "    }\n"
                "}\n"
            ),
            "jp/noids/model3Dp/Model.java": (
                "package jp.noids.model3Dp;\n"
                "public class Model {\n"
                "    public Model deepClone_sharedTexture() { return new Model(); }\n"
                "    public void init_sharedTexture(Object other) {}\n"
                "}\n"
            ),
            "jp/noids/model3Dp/IDa.java": (
                "package jp.noids.model3Dp;\n"
                "public class IDa {\n"
                "    public static class BaseData {}\n"
                "}\n"
            ),
            "jp/noids/model3Dp/parts/base/creator/IBaseDataCreator.java": (
                "package jp.noids.model3Dp.parts.base.creator;\n"
                "import jp.noids.model3Dp.IDa;\n"
                "public interface IBaseDataCreator {\n"
                "    IDa.BaseData getTargetBaseDataID();\n"
                "}\n"
            ),
            "jp/noids/model3Dp/parts/draw/creator/DrawDataCreator.java": (
                "package jp.noids.model3Dp.parts.draw.creator;\n"
                "import jp.live2d.cubism.ui.morphEditor.source.ISourceRegion;\n"
                "import jp.noids.model3Dp.IDa;\n"
                "public class DrawDataCreator {\n"
                "    public IDa.BaseData getTargetBaseDataID() { return null; }\n"
                "    public ISourceRegion getSourceRegion() { return null; }\n"
                "    public void setSourceRegion(ISourceRegion r) {}\n"
                "}\n"
            ),
            "jp/noids/model3Dp/parts/b.java": (
                "package jp.noids.model3Dp.parts;\npublic class b {}\n"
            ),
            "jp/noids/graphics/interpolate/IInterpolatable.java": (
                "package jp.noids.graphics.interpolate;\npublic interface IInterpolatable {}\n"
            ),
            "jp/noids/framework/ID.java": (
                "package jp.noids.framework;\n"
                "public class ID {\n"
                "    public static class Param {}\n"
                "}\n"
            ),
            "jp/live2d/cubism/e/b.java": ("package jp.live2d.cubism.e;\npublic class b {}\n"),
            "jp/live2d/cubism/f/z.java": (
                "package jp.live2d.cubism.f;\n"
                "import jp.noids.model3Dp.Model;\n"
                "public class z {\n"
                "    Model a; Model b; Model c;\n"
                "    public z(String label, Model target, Model after) {\n"
                "        this.c = target; this.b = after; this.redo();\n"
                "    }\n"
                "    public void redo() {\n"
                "        if (this.a == null) { this.a = this.c.deepClone_sharedTexture(); }\n"
                "        this.c.init_sharedTexture(this.b);\n"
                "    }\n"
                "    public void undo() {\n"
                "        if (this.b == null) { this.b = this.c.deepClone_sharedTexture(); }\n"
                "        this.c.init_sharedTexture(this.a);\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/cubism/f/e.java": (
                "package jp.live2d.cubism.f;\n"
                "import java.util.HashMap;\n"
                "import jp.live2d.cubism.e.b;\n"
                "import jp.noids.model3Dp.IDa;\n"
                "import jp.noids.model3Dp.Model;\n"
                "import jp.noids.model3Dp.parts.base.creator.IBaseDataCreator;\n"
                "public class e {\n"
                "    IBaseDataCreator a; IDa.BaseData b; IDa.BaseData c; IBaseDataCreator d;\n"
                "    public e(Model m, IBaseDataCreator target, IDa.BaseData after, HashMap map, b ctx) {\n"
                "        this.a = target; this.b = after; this.redo();\n"
                "    }\n"
                "    private void a(IDa.BaseData from, IDa.BaseData to) {}\n"
                "    public void redo() {\n"
                "        this.c = this.d.getTargetBaseDataID();\n"
                "        this.a(this.c, this.b);\n"
                "    }\n"
                "    public void undo() {\n"
                "        this.a(this.b, this.c);\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/cubism/f/f.java": (
                "package jp.live2d.cubism.f;\n"
                "import java.util.HashMap;\n"
                "import jp.live2d.cubism.e.b;\n"
                "import jp.noids.model3Dp.IDa;\n"
                "import jp.noids.model3Dp.Model;\n"
                "import jp.noids.model3Dp.parts.draw.creator.DrawDataCreator;\n"
                "public class f {\n"
                "    DrawDataCreator a; IDa.BaseData b; IDa.BaseData c;\n"
                "    public f(Model m, DrawDataCreator target, IDa.BaseData after, HashMap map, b ctx) {\n"
                "        this.a = target; this.b = after; this.a();\n"
                "    }\n"
                "    private void a(IDa.BaseData from, IDa.BaseData to) {}\n"
                "    private void a() {\n"
                "        this.c = this.a.getTargetBaseDataID();\n"
                "        this.a(this.c, this.b);\n"
                "    }\n"
                "    public void redo() { this.a(); }\n"
                "    public void undo() {\n"
                "        this.b = this.a.getTargetBaseDataID();\n"
                "        this.a(this.b, this.c);\n"
                "    }\n"
                "}\n"
            ),
            "jp/live2d/cubism/f/a.java": (
                "package jp.live2d.cubism.f;\n"
                "import jp.noids.framework.ID;\n"
                "import jp.noids.graphics.interpolate.IInterpolatable;\n"
                "import jp.noids.model3Dp.parts.b;\n"
                "public class a {\n"
                "    double[] a; double[] b;\n"
                "    public a(b p, IInterpolatable[] pivots, ID.Param param, double[] before, double[] after) {\n"
                "        this.a = before; this.b = after; this.redo();\n"
                "    }\n"
                "    private void a(double[] from, double[] to) {}\n"
                "    public void redo() { this.a(this.a, this.b); }\n"
                "    public void undo() { this.a(this.b, this.a); }\n"
                "}\n"
            ),
            "jp/noids/design/layer/core/ILayer.java": (
                "package jp.noids.design.layer.core;\npublic interface ILayer {}\n"
            ),
            "jp/noids/design/layer/core/LayerRef.java": (
                "package jp.noids.design.layer.core;\npublic class LayerRef {}\n"
            ),
            "jp/noids/design/layer/core/ContainerLayer.java": (
                "package jp.noids.design.layer.core;\n"
                "public class ContainerLayer {\n"
                "    public void removeChild(int index) {}\n"
                "    public void removeChild(ILayer layer) {}\n"
                "    public int getChildPos(ILayer layer) { return 0; }\n"
                "    public LayerRef addChild(ILayer layer, int index) { return null; }\n"
                "    public void addChildRef(LayerRef ref, int index) {}\n"
                "}\n"
            ),
            "jp/live2d/cubism/ui/morphEditor/source/ISourceRegion.java": (
                "package jp.live2d.cubism.ui.morphEditor.source;\n"
                "public interface ISourceRegion {}\n"
            ),
            "jp/live2d/cubism/ui/morphTextureRelocator3/impl/_TR3_EditLayer_DrawData.java": (
                "package jp.live2d.cubism.ui.morphTextureRelocator3.impl;\n"
                "import jp.noids.design.layer.core.ContainerLayer;\n"
                "import jp.noids.design.layer.core.ILayer;\n"
                "import jp.noids.model3Dp.parts.draw.creator.DrawDataCreator;\n"
                "public class _TR3_EditLayer_DrawData implements ILayer {\n"
                "    public DrawDataCreator getDdc() { return null; }\n"
                "    public ContainerLayer getParentLayer() { return null; }\n"
                "}\n"
            ),
            "jp/live2d/cubism/ui/morphTextureRelocator3/impl/_TR3_EditLayer_SourceRegion.java": (
                "package jp.live2d.cubism.ui.morphTextureRelocator3.impl;\n"
                "import jp.live2d.cubism.ui.morphEditor.source.ISourceRegion;\n"
                "public class _TR3_EditLayer_SourceRegion {\n"
                "    public ISourceRegion getSourceRegion() { return null; }\n"
                "}\n"
            ),
            "jp/live2d/cubism/ui/morphTextureRelocator3/impl/a/a.java": (
                "package jp.live2d.cubism.ui.morphTextureRelocator3.impl.a;\n"
                "import jp.live2d.cubism.ui.morphEditor.source.ISourceRegion;\n"
                "import jp.live2d.cubism.ui.morphTextureRelocator3.impl._TR3_EditLayer_DrawData;\n"
                "import jp.live2d.cubism.ui.morphTextureRelocator3.impl._TR3_EditLayer_SourceRegion;\n"
                "import jp.noids.design.layer.core.ContainerLayer;\n"
                "import jp.noids.model3Dp.parts.draw.creator.DrawDataCreator;\n"
                "public class a {\n"
                "    _TR3_EditLayer_DrawData a;\n"
                "    _TR3_EditLayer_SourceRegion b;\n"
                "    ISourceRegion c;\n"
                "    int d = -1;\n"
                "    ContainerLayer e;\n"
                "    public void redo() {\n"
                "        DrawDataCreator ddc = this.a.getDdc();\n"
                "        this.c = ddc.getSourceRegion();\n"
                "        ddc.setSourceRegion(this.b.getSourceRegion());\n"
                "        this.e = this.a.getParentLayer();\n"
                "        this.d = this.e.getChildPos(this.a);\n"
                "        this.e.removeChild(this.a);\n"
                "    }\n"
                "    public void undo() {\n"
                "        DrawDataCreator ddc = this.a.getDdc();\n"
                "        ddc.setSourceRegion(this.c);\n"
                "        this.e.addChild(this.a, this.d);\n"
                "    }\n"
                "}\n"
            ),
            "jp/noids/movie/track/MvTrack_Group.java": (
                "package jp.noids.movie.track;\n"
                "public class MvTrack_Group {\n"
                "    public void removeChild(int index) {}\n"
                "    public void addChild(IMvTrack track, int index) {}\n"
                "}\n"
            ),
            "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/b/m.java": (
                "package com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.b;\n"
                "import jp.noids.design.layer.core.ContainerLayer;\n"
                "import jp.noids.design.layer.core.LayerRef;\n"
                "public class m {\n"
                "    public class a {\n"
                "        ContainerLayer a; LayerRef b; int c; int d;\n"
                "        public a(ContainerLayer container, LayerRef ref, int beforeIdx, int afterIdx) {\n"
                "            this.a = container; this.b = ref; this.c = afterIdx; this.d = beforeIdx;\n"
                "        }\n"
                "        public void redo() {\n"
                "            this.a.removeChild(this.d);\n"
                "            this.a.addChildRef(this.b, this.c);\n"
                "        }\n"
                "        public void undo() {\n"
                "            this.a.removeChild(this.c);\n"
                "            this.a.addChildRef(this.b, this.d);\n"
                "        }\n"
                "    }\n"
                "}\n"
            ),
            "jp/noids/design/layer/b/m.java": (
                "package jp.noids.design.layer.b;\n"
                "import jp.noids.design.layer.core.ContainerLayer;\n"
                "import jp.noids.design.layer.core.LayerRef;\n"
                "public class m {\n"
                "    public class a {\n"
                "        ContainerLayer a; LayerRef b; int c; int d;\n"
                "        public a(ContainerLayer container, LayerRef ref, int beforeIdx, int afterIdx) {\n"
                "            this.a = container; this.b = ref; this.c = afterIdx; this.d = beforeIdx;\n"
                "        }\n"
                "        public void redo() {\n"
                "            this.a.removeChild(this.d);\n"
                "            this.a.addChildRef(this.b, this.c);\n"
                "        }\n"
                "        public void undo() {\n"
                "            this.a.removeChild(this.c);\n"
                "            this.a.addChildRef(this.b, this.d);\n"
                "        }\n"
                "    }\n"
                "}\n"
            ),
            "jp/noids/movie/ui/g/p.java": (
                "package jp.noids.movie.ui.g;\n"
                "import jp.noids.movie.track.IMvTrack;\n"
                "import jp.noids.movie.track.MvTrack_Group;\n"
                "public class p {\n"
                "    public class a {\n"
                "        MvTrack_Group a; IMvTrack b; int c; int d;\n"
                "        public a(MvTrack_Group group, IMvTrack track, int beforeIdx, int afterIdx) {\n"
                "            this.a = group; this.b = track; this.c = afterIdx; this.d = beforeIdx;\n"
                "        }\n"
                "        public void redo() {\n"
                "            this.a.removeChild(this.d);\n"
                "            this.a.addChild(this.b, this.c);\n"
                "        }\n"
                "        public void undo() {\n"
                "            this.a.removeChild(this.c);\n"
                "            this.a.addChild(this.b, this.d);\n"
                "        }\n"
                "    }\n"
                "}\n"
            ),
        }

        def make_selectors(
            start_owner: str = "jp/noids/movie/ui/track/edit/a/g",
            duration_owner: str = "jp/noids/movie/ui/track/edit/a/a",
            bounds_map: dict[str, str] | None = None,
            fade_map: dict[str, str] | None = None,
            morph_index_field: str = "c",
            aj_add_flag_field: str = "g",
            legacy_overrides: dict[str, str] | None = None,
            reorder_map: dict[str, tuple[str, str]] | None = None,
            relocator_fields: tuple[str, str] = ("c", "d"),
        ) -> list[dict[str, object]]:
            bm = bounds_map or {
                "before-start": "b",
                "after-start": "c",
                "before-duration": "d",
                "after-duration": "e",
                "before-offset": "f",
                "after-offset": "g",
            }
            fm = fade_map or {
                "before-fade-in-msec": "b",
                "before-fade-out-msec": "c",
                "after-fade-in-msec": "d",
                "after-fade-out-msec": "e",
            }
            lo = legacy_overrides or {}
            rm = reorder_map or {
                "atlas.layer-order-edit": ("d", "c"),
                "domain.design-layer.jp-noids-design-layer-b-m-a": ("d", "c"),
                "domain.movie-editor.jp-noids-movie-ui-g-p-a": ("d", "c"),
            }
            reorder_owners = {
                "atlas.layer-order-edit": "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/b/m$a",
                "domain.design-layer.jp-noids-design-layer-b-m-a": "jp/noids/design/layer/b/m$a",
                "domain.movie-editor.jp-noids-movie-ui-g-p-a": "jp/noids/movie/ui/g/p$a",
            }
            sels: list[dict[str, object]] = [
                {
                    "alias": "cubism.editor-swing-history.movie-track.start-edit.class",
                    "ownerInternalName": start_owner,
                },
                {
                    "alias": "cubism.editor-swing-history.movie-track.start-edit.before",
                    "ownerInternalName": start_owner,
                    "memberName": "b",
                    "descriptor": "I",
                },
                {
                    "alias": "cubism.editor-swing-history.movie-track.start-edit.after",
                    "ownerInternalName": start_owner,
                    "memberName": "c",
                    "descriptor": "I",
                },
                {
                    "alias": "cubism.editor-swing-history.movie-track.duration-edit.class",
                    "ownerInternalName": duration_owner,
                },
                {
                    "alias": "cubism.editor-swing-history.movie-track.duration-edit.before",
                    "ownerInternalName": duration_owner,
                    "memberName": "b",
                    "descriptor": "I",
                },
                {
                    "alias": "cubism.editor-swing-history.movie-track.duration-edit.after",
                    "ownerInternalName": duration_owner,
                    "memberName": "c",
                    "descriptor": "I",
                },
                {
                    "alias": "cubism.editor-swing-history.movie-track.bounds-edit.class",
                    "ownerInternalName": "jp/noids/movie/ui/track/edit/a/c",
                },
                {
                    "alias": "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.class",
                    "ownerInternalName": "jp/live2d/anime/ctrl/a/f",
                },
            ]
            for suffix, field_name in bm.items():
                sels.append(
                    {
                        "alias": f"cubism.editor-swing-history.movie-track.bounds-edit.{suffix}",
                        "ownerInternalName": "jp/noids/movie/ui/track/edit/a/c",
                        "memberName": field_name,
                        "descriptor": "I",
                    }
                )
            for suffix, field_name in fm.items():
                sels.append(
                    {
                        "alias": f"cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.{suffix}",
                        "ownerInternalName": "jp/live2d/anime/ctrl/a/f",
                        "memberName": field_name,
                        "descriptor": "I",
                    }
                )
            sels.extend(
                [
                    {
                        "alias": "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.class",
                        "ownerInternalName": "jp/live2d/cubism/ui/morphEditor/a/a",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.manager",
                        "ownerInternalName": "jp/live2d/cubism/ui/morphEditor/a/a",
                        "memberName": "a",
                        "descriptor": "Ljp/live2d/cubism/ui/morphEditor/TextureManager;",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.texture",
                        "ownerInternalName": "jp/live2d/cubism/ui/morphEditor/a/a",
                        "memberName": "b",
                        "descriptor": "Ljp/live2d/cubism/ui/morphEditor/TextureImage;",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.index",
                        "ownerInternalName": "jp/live2d/cubism/ui/morphEditor/a/a",
                        "memberName": morph_index_field,
                        "descriptor": "I",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.class",
                        "ownerInternalName": "jp/live2d/cubism/view/event/aj$a",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-0.target",
                        "ownerInternalName": "jp/live2d/cubism/view/event/aj$a",
                        "memberName": "a",
                        "descriptor": "Ljp/noids/model3Dp/parts/draw/data/DDPointShapeFill;",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-1.target",
                        "ownerInternalName": "jp/live2d/cubism/view/event/aj$a",
                        "memberName": "b",
                        "descriptor": "Ljp/noids/model3Dp/parts/draw/data/DDPointShapeFill$a;",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-2.count",
                        "ownerInternalName": "jp/live2d/cubism/view/event/aj$a",
                        "memberName": "c",
                        "descriptor": "Ljp/noids/model3Dp/parts/draw/data/DDPointShapeFill$a;",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-3.count",
                        "ownerInternalName": "jp/live2d/cubism/view/event/aj$a",
                        "memberName": "d",
                        "descriptor": "Ljp/live2d/type_editor/g;",
                    },
                    {
                        "alias": "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-6.add-flag",
                        "ownerInternalName": "jp/live2d/cubism/view/event/aj$a",
                        "memberName": aj_add_flag_field,
                        "descriptor": "Z",
                    },
                ]
            )
            legacy_prefix = "cubism.editor-swing-history.domain.legacy-ui."
            legacy_defs = [
                (
                    "jp-live2d-cubism-ui-cap-a-g-g",
                    "jp/live2d/cubism/ui/A/g$g",
                    [
                        ("slot-0.target", "a", "Ljp/live2d/type_editor/a;"),
                        ("slot-1.before", "b", "Ljp/live2d/type_editor/a;"),
                        ("slot-2.after", "c", "Ljp/live2d/type_editor/a;"),
                    ],
                ),
                (
                    "jp-live2d-cubism-f-z",
                    "jp/live2d/cubism/f/z",
                    [
                        ("slot-0.before", "a", "Ljp/noids/model3Dp/Model;"),
                        ("slot-1.after", "b", "Ljp/noids/model3Dp/Model;"),
                        ("slot-2.target", "c", "Ljp/noids/model3Dp/Model;"),
                    ],
                ),
                (
                    "jp-live2d-cubism-f-e",
                    "jp/live2d/cubism/f/e",
                    [
                        (
                            "slot-0.target",
                            "a",
                            "Ljp/noids/model3Dp/parts/base/creator/IBaseDataCreator;",
                        ),
                        ("slot-1.after", "b", "Ljp/noids/model3Dp/IDa$BaseData;"),
                        ("slot-2.before", "c", "Ljp/noids/model3Dp/IDa$BaseData;"),
                    ],
                ),
                (
                    "jp-live2d-cubism-f-f",
                    "jp/live2d/cubism/f/f",
                    [
                        (
                            "slot-0.target",
                            "a",
                            "Ljp/noids/model3Dp/parts/draw/creator/DrawDataCreator;",
                        ),
                        ("slot-1.after", "b", "Ljp/noids/model3Dp/IDa$BaseData;"),
                        ("slot-2.before", "c", "Ljp/noids/model3Dp/IDa$BaseData;"),
                    ],
                ),
                (
                    "jp-live2d-cubism-f-a",
                    "jp/live2d/cubism/f/a",
                    [
                        ("slot-0.before", "a", "[D"),
                        ("slot-1.after", "b", "[D"),
                    ],
                ),
            ]
            for slug, owner, fields in legacy_defs:
                sels.append(
                    {
                        "alias": f"{legacy_prefix}{slug}.class",
                        "ownerInternalName": owner,
                    }
                )
                for slot_suffix, default_member, desc in fields:
                    key = f"{slug}.{slot_suffix}"
                    sels.append(
                        {
                            "alias": f"{legacy_prefix}{key}",
                            "ownerInternalName": owner,
                            "memberName": lo.get(key, default_member),
                            "descriptor": desc,
                        }
                    )
            for key, owner in reorder_owners.items():
                before_name, after_name = rm[key]
                sels.extend(
                    [
                        {
                            "alias": f"cubism.editor-swing-history.{key}.class",
                            "ownerInternalName": owner,
                        },
                        {
                            "alias": f"cubism.editor-swing-history.{key}.before-index",
                            "ownerInternalName": owner,
                            "memberName": before_name,
                            "descriptor": "I",
                        },
                        {
                            "alias": f"cubism.editor-swing-history.{key}.after-index",
                            "ownerInternalName": owner,
                            "memberName": after_name,
                            "descriptor": "I",
                        },
                    ]
                )
            relocator_owner = "jp/live2d/cubism/ui/morphTextureRelocator3/impl/a/a"
            relocator_region_field, relocator_index_field = relocator_fields
            sels.extend(
                [
                    {
                        "alias": (
                            "cubism.editor-swing-history.domain.morph-editor."
                            "jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.class"
                        ),
                        "ownerInternalName": relocator_owner,
                    },
                    {
                        "alias": (
                            "cubism.editor-swing-history.domain.morph-editor."
                            "jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.source-region"
                        ),
                        "ownerInternalName": relocator_owner,
                        "memberName": relocator_region_field,
                        "descriptor": "Ljp/live2d/cubism/ui/morphEditor/source/ISourceRegion;",
                    },
                    {
                        "alias": (
                            "cubism.editor-swing-history.domain.morph-editor."
                            "jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.index"
                        ),
                        "ownerInternalName": relocator_owner,
                        "memberName": relocator_index_field,
                        "descriptor": "I",
                    },
                ]
            )
            return sels

        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            src_dir = root / "src"
            out_dir = root / "classes"
            out_dir.mkdir(parents=True, exist_ok=True)
            java_files: list[str] = []
            for rel, code in sources.items():
                path = src_dir / rel
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(code, encoding="utf-8")
                java_files.append(str(path))
            subprocess.run(
                ["javac", "-d", str(out_dir), *java_files],
                check=True,
                capture_output=True,
                text=True,
            )
            jar_path = root / "Live2D_Cubism.jar"
            with zipfile.ZipFile(jar_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
                for cls_file in sorted(out_dir.rglob("*.class")):
                    zf.write(cls_file, cls_file.relative_to(out_dir).as_posix())

            bytecode = _load_bytecode_verifier()
            jar_index = bytecode.JarIndex(jar_path)
            try:
                # 1) Accurate selectors pass cleanly
                self.assertEqual(
                    _verify_editor_swing_history_undo_semantics(
                        "cubism-5.3.05-editor-swing-history.json",
                        "5.3.05",
                        jar_index,
                        make_selectors(),
                    ),
                    [],
                )

                # 2) Swapped start-edit / duration-edit owners fail
                swapped_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(
                        start_owner="jp/noids/movie/ui/track/edit/a/a",
                        duration_owner="jp/noids/movie/ui/track/edit/a/g",
                    ),
                )
                self.assertTrue(
                    any("movie-track.start-edit" in f for f in swapped_failures),
                    swapped_failures,
                )
                self.assertTrue(
                    any("movie-track.duration-edit" in f for f in swapped_failures),
                    swapped_failures,
                )

                # 3) Scrambled bounds-edit fields fail
                scrambled_bounds_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(
                        bounds_map={
                            "before-start": "b",
                            "before-offset": "c",
                            "before-duration": "d",
                            "after-start": "e",
                            "after-offset": "f",
                            "after-duration": "g",
                        }
                    ),
                )
                self.assertTrue(
                    any("movie-track.bounds-edit" in f for f in scrambled_bounds_failures),
                    scrambled_bounds_failures,
                )

                # 4) Swapped anime fade-in / fade-out fields fail
                swapped_fade_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(
                        fade_map={
                            "before-fade-in-msec": "c",
                            "before-fade-out-msec": "b",
                            "after-fade-in-msec": "e",
                            "after-fade-out-msec": "d",
                        }
                    ),
                )
                self.assertTrue(
                    any("anime.scene-fade" in f for f in swapped_fade_failures),
                    swapped_fade_failures,
                )

                # 5) Reversed or rotated legacy-ui slots fail for each of the 5 classes
                legacy_mutations = [
                    (
                        "jp-live2d-cubism-ui-cap-a-g-g",
                        {
                            "jp-live2d-cubism-ui-cap-a-g-g.slot-1.before": "c",
                            "jp-live2d-cubism-ui-cap-a-g-g.slot-2.after": "b",
                        },
                    ),
                    (
                        "jp-live2d-cubism-f-z",
                        {
                            "jp-live2d-cubism-f-z.slot-0.before": "b",
                            "jp-live2d-cubism-f-z.slot-1.after": "c",
                            "jp-live2d-cubism-f-z.slot-2.target": "a",
                        },
                    ),
                    (
                        "jp-live2d-cubism-f-e",
                        {
                            "jp-live2d-cubism-f-e.slot-1.after": "c",
                            "jp-live2d-cubism-f-e.slot-2.before": "b",
                        },
                    ),
                    (
                        "jp-live2d-cubism-f-f",
                        {
                            "jp-live2d-cubism-f-f.slot-1.after": "c",
                            "jp-live2d-cubism-f-f.slot-2.before": "b",
                        },
                    ),
                    (
                        "jp-live2d-cubism-f-a",
                        {
                            "jp-live2d-cubism-f-a.slot-0.before": "b",
                            "jp-live2d-cubism-f-a.slot-1.after": "a",
                        },
                    ),
                ]
                for slug, overrides in legacy_mutations:
                    legacy_failures = _verify_editor_swing_history_undo_semantics(
                        "cubism-5.3.05-editor-swing-history.json",
                        "5.3.05",
                        jar_index,
                        make_selectors(legacy_overrides=overrides),
                    )
                    self.assertTrue(
                        any(f"legacy-ui.{slug}" in f for f in legacy_failures),
                        f"expected legacy-ui.{slug} failure for {overrides}, got {legacy_failures}",
                    )

                # 6) Swapped reorder before-index / after-index fields fail for all 3 edits
                swapped_reorder_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(
                        reorder_map={
                            "atlas.layer-order-edit": ("c", "d"),
                            "domain.design-layer.jp-noids-design-layer-b-m-a": ("c", "d"),
                            "domain.movie-editor.jp-noids-movie-ui-g-p-a": ("c", "d"),
                        }
                    ),
                )
                for expected_label in (
                    "atlas.layer-order-edit",
                    "design-layer.reorder",
                    "movie-editor.group-reorder",
                ):
                    label_failures = [f for f in swapped_reorder_failures if expected_label in f]
                    self.assertTrue(
                        any("<init>" in f for f in label_failures),
                        f"expected <init> failure for {expected_label}, got: {swapped_reorder_failures}",
                    )
                    self.assertTrue(
                        any("redo()" in f for f in label_failures),
                        f"expected redo() failure for {expected_label}, got: {swapped_reorder_failures}",
                    )
                    self.assertTrue(
                        any("undo()" in f for f in label_failures),
                        f"expected undo() failure for {expected_label}, got: {swapped_reorder_failures}",
                    )

                # 7) Misbound morph relocator source-region / index fields fail redo() and undo() checks
                relocator_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(relocator_fields=("wrongRegion", "wrongIndex")),
                )
                self.assertTrue(
                    any(
                        "morph-editor.relocator" in f and "getSourceRegion()" in f
                        for f in relocator_failures
                    ),
                    f"expected getSourceRegion() failure, got: {relocator_failures}",
                )
                self.assertTrue(
                    any(
                        "morph-editor.relocator" in f and "getChildPos(ILayer)" in f
                        for f in relocator_failures
                    ),
                    f"expected getChildPos(ILayer) failure, got: {relocator_failures}",
                )
                self.assertTrue(
                    any(
                        "morph-editor.relocator" in f and "setSourceRegion(ISourceRegion)" in f
                        for f in relocator_failures
                    ),
                    f"expected setSourceRegion(ISourceRegion) failure, got: {relocator_failures}",
                )
                self.assertTrue(
                    any(
                        "morph-editor.relocator" in f and "addChild(ILayer, I)" in f
                        for f in relocator_failures
                    ),
                    f"expected addChild(ILayer, I) failure, got: {relocator_failures}",
                )

                # 8) Wrong morphEditor/a/a index field fails
                wrong_morph_idx_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(morph_index_field="wrongIdx"),
                )
                self.assertTrue(
                    any("morph-editor.texture-remove" in f for f in wrong_morph_idx_failures),
                    wrong_morph_idx_failures,
                )

                # 9) Wrong aj$a add-flag field fails
                wrong_aj_flag_failures = _verify_editor_swing_history_undo_semantics(
                    "cubism-5.3.05-editor-swing-history.json",
                    "5.3.05",
                    jar_index,
                    make_selectors(aj_add_flag_field="e"),
                )
                self.assertTrue(
                    any("legacy-ui.aj$a" in f for f in wrong_aj_flag_failures),
                    wrong_aj_flag_failures,
                )
            finally:
                jar_index.zf.close()
