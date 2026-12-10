package com.example.backrooms.client.bbmodel;

import com.example.backrooms.client.bbmodel.model.BBModel;
import com.example.backrooms.client.bbmodel.model.BBModelParser;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static com.example.backrooms.block.entity.RealityAnchorBlockEntity.NO_ANIMATION;

public final class RealityAnchorVisualRegression {
    public static void main(String[] args) throws Exception {
        var stream = RealityAnchorVisualRegression.class.getResourceAsStream("/assets/backrooms/bbmodels/reality_anchor.bbmodel");
        assert stream != null;
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            var model = BBModelParser.parse(reader);
            var off = sample(model, false, false, false, NO_ANIMATION, NO_ANIMATION, 100);
            assert off.needleDegrees() < -50 && off.anchor() == 0 && off.lock() == 0 && off.stabilize() == 0;
            var deploy = sample(model, true, false, false, 100, NO_ANIMATION, 108);
            assert deploy.needleDegrees() > 50 && deploy.anchor() == 1 && deploy.lock() == 0 && deploy.stabilize() == 0;
            var idle = sample(model, true, true, false, 100, NO_ANIMATION, 147);
            assert idle.anchor() == 1 && idle.lock() == 1 && idle.stabilize() == 0;
            var loop = sample(model, true, true, false, 100, NO_ANIMATION, 195);
            assert idle.equals(loop) : "Idle phase must loop from the deployment timestamp";
            var test = sample(model, true, true, true, 100, 180, 198);
            assert test.anchor() == 0 && test.lock() == 0 && test.stabilize() == 0;
            var after = sample(model, true, true, true, 100, 180, 219);
            assert after.anchor() == 1 && after.lock() == 1 && after.stabilize() == 1;

            var mixed = sample(model, true, false, true, 100, 180, 198);
            assert mixed.anchor() == 0 && mixed.lock() == 1 && mixed.stabilize() == 0;
            mixed = sample(model, true, false, true, 100, 180, 219);
            assert mixed.anchor() == 1 && mixed.lock() == 0 && mixed.stabilize() == 1;
            var offTest = sample(model, false, false, false, NO_ANIMATION, 180, 198);
            assert offTest.anchor() == 1 && offTest.lock() == 1 && offTest.stabilize() == 1;
            assert sample(model, false, false, false, NO_ANIMATION, 180, 219).equals(off);

            needleReturn(model, NO_ANIMATION, 108, off.needleDegrees());
            needleReturn(model, NO_ANIMATION, 147, off.needleDegrees());
            needleReturn(model, 180, 188, off.needleDegrees());
            var retracted = sample(model, false, false, false, 220, NO_ANIMATION, 260);
            assert retracted.equals(off) : "Retracted controls must rest with no idle animation";
        }
    }

    private static RealityAnchorVisuals.Controls sample(BBModel model, boolean on, boolean locked, boolean stabilized,
                                                         long motion, long test, double now) {
        return RealityAnchorVisuals.sample(model, on, locked, stabilized, motion, test, NO_ANIMATION, NO_ANIMATION, now);
    }

    private static void needleReturn(BBModel model, long previousTest, long offTick, float left) {
        float powered = sample(model, true, false, false, 100, previousTest, offTick).needleDegrees();
        float previous = RealityAnchorVisuals.sample(model, false, false, false, offTick, NO_ANIMATION,
                100, previousTest, offTick).needleDegrees();
        assert previous == powered : "Retraction must start at the current powered angle";
        for (double elapsed : new double[]{0.5, 2, 4, 6, 8}) {
            float next = RealityAnchorVisuals.sample(model, false, false, false, offTick, NO_ANIMATION,
                    100, previousTest, offTick + elapsed).needleDegrees();
            assert next < previous && next >= left : "The needle must return left without jumping or overshooting";
            previous = next;
        }
        assert previous == left;
    }
}
