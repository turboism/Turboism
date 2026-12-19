package dev.turboism.adapter.cubism.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.turboism.adapter.cubism.guide.RuntimeModelingGuideState.GuideMetadata;
import dev.turboism.sdk.cubism.guide.GuideOrientation;
import java.util.List;
import org.junit.jupiter.api.Test;

final class NativeModelingGuideBridgeTest {

    @Test
    void constrainsDragDeltaToTheClosestGuideDirection() {
        final ModelingGuideHostProfile profile =
                ModelingGuideHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final RuntimeModelingGuideState state = RuntimeModelingGuideState.shared();
        state.resetSession();
        try {
            state.updateGuides("model-guide-test", List.of(new GuideMetadata("g1", GuideOrientation.HORIZONTAL, 0.0f)));
            state.setConstraintEnabled(true);
            NativeModelingGuideBridge.install(profile, state);

            final FakeVector horizontal = new FakeVector(5.0f, 4.0f);
            NativeModelingGuideBridge.constrainDelta(horizontal, null);
            assertEquals(5.0f, horizontal.getX(), 0.0001f);
            assertEquals(0.0f, horizontal.getY(), 0.0001f);

            state.updateGuides("model-guide-test", List.of(new GuideMetadata("g1", GuideOrientation.VERTICAL, 0.0f)));
            final FakeVector vertical = new FakeVector(5.0f, 4.0f);
            NativeModelingGuideBridge.constrainDelta(vertical, null);
            assertEquals(0.0f, vertical.getX(), 0.0001f);
            assertEquals(4.0f, vertical.getY(), 0.0001f);

            state.setConstraintEnabled(false);
            final FakeVector unconstrained = new FakeVector(5.0f, 4.0f);
            NativeModelingGuideBridge.constrainDelta(unconstrained, null);
            assertEquals(5.0f, unconstrained.getX(), 0.0001f);
            assertEquals(4.0f, unconstrained.getY(), 0.0001f);

            state.setConstraintEnabled(true);
            final FakeVector foreignView = new FakeVector(5.0f, 4.0f);
            NativeModelingGuideBridge.constrainDelta(foreignView, new ForeignActionPack());
            assertEquals(5.0f, foreignView.getX(), 0.0001f);
            assertEquals(4.0f, foreignView.getY(), 0.0001f);
        } finally {
            NativeModelingGuideBridge.uninstall();
        }
    }

    public static final class ForeignActionPack {
        public Object ae() {
            return new Object();
        }
    }

    public static final class FakeVector {
        private float x;
        private float y;

        public FakeVector(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public void setX(final float x) {
            this.x = x;
        }

        public float getY() {
            return y;
        }

        public void setY(final float y) {
            this.y = y;
        }
    }
}
