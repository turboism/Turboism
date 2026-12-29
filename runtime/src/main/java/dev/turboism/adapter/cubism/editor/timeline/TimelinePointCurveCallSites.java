package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/** Prebound 2D point-sequence ({@code CXY_TNSSequence} / {@code CPtTNS}) call sites for timeline attributes. */
final class TimelinePointCurveCallSites {

    final VerifiedMethodCallSite attrPtValueData;
    final VerifiedClassCheck xyTnsSequenceClass;
    final VerifiedMethodCallSite xyTnsSequencePoints;
    final VerifiedMethodCallSite xyTnsSequenceSetDirty;
    final VerifiedClassCheck ptTnsClass;
    final VerifiedMethodCallSite ptTnsPos;
    final VerifiedMethodCallSite ptTnsCorner;
    final VerifiedMethodCallSite ptTnsSetCorner;

    TimelinePointCurveCallSites(final VerifiedCallSiteBundle bundle) {
        this.attrPtValueData = bundle.bindOptional("cubism.editor-model.attr-pt.value-data");
        this.xyTnsSequenceClass = bundle.bindClassOptional("cubism.editor-model.xy-tns-sequence.class");
        this.xyTnsSequencePoints = bundle.bindOptional("cubism.editor-model.xy-tns-sequence.points");
        this.xyTnsSequenceSetDirty = bundle.bindOptional("cubism.editor-model.xy-tns-sequence.set-dirty");
        this.ptTnsClass = bundle.bindClassOptional("cubism.editor-model.pt-tns.class");
        this.ptTnsPos = bundle.bindOptional("cubism.editor-model.pt-tns.pos");
        this.ptTnsCorner = bundle.bindOptional("cubism.editor-model.pt-tns.corner");
        this.ptTnsSetCorner = bundle.bindOptional("cubism.editor-model.pt-tns.set-corner");
    }

    VerifiedMethodCallSite attrPtValueData() {
        return EditorTimelineCallSites.require(attrPtValueData, "cubism.editor-model.attr-pt.value-data");
    }

    VerifiedClassCheck xyTnsSequenceClass() {
        return EditorTimelineCallSites.require(xyTnsSequenceClass, "cubism.editor-model.xy-tns-sequence.class");
    }

    VerifiedMethodCallSite xyTnsSequencePoints() {
        return EditorTimelineCallSites.require(xyTnsSequencePoints, "cubism.editor-model.xy-tns-sequence.points");
    }

    VerifiedMethodCallSite xyTnsSequenceSetDirty() {
        return EditorTimelineCallSites.require(xyTnsSequenceSetDirty, "cubism.editor-model.xy-tns-sequence.set-dirty");
    }

    VerifiedClassCheck ptTnsClass() {
        return EditorTimelineCallSites.require(ptTnsClass, "cubism.editor-model.pt-tns.class");
    }

    VerifiedMethodCallSite ptTnsPos() {
        return EditorTimelineCallSites.require(ptTnsPos, "cubism.editor-model.pt-tns.pos");
    }

    VerifiedMethodCallSite ptTnsCorner() {
        return EditorTimelineCallSites.require(ptTnsCorner, "cubism.editor-model.pt-tns.corner");
    }

    VerifiedMethodCallSite ptTnsSetCorner() {
        return EditorTimelineCallSites.require(ptTnsSetCorner, "cubism.editor-model.pt-tns.set-corner");
    }
}
