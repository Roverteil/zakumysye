package com.example.backrooms.world.level0;

import com.example.backrooms.world.gen.Level0Layout;
import net.minecraft.world.level.ChunkPos;

import java.lang.reflect.Method;

import static com.example.backrooms.world.level0.Level0RegenHelpersTest.check;

/** Real SavedData bookkeeping and frozen guards, without a running level. */
public final class Level0RegenBookkeepingTest {
    public static void main(String[] args) throws Exception {
        Level0SaveData data = new Level0SaveData();
        String target = Level0Layout.roomId(-10, 10);
        String foreign = Level0Layout.roomId(-9, 10);
        long chunk = ChunkPos.asLong(-20, 20);
        long connectorChunk = ChunkPos.asLong(-21, 20);
        data.setCarvedPhase(chunk, target, 1);
        data.setCarvedPhase(chunk, foreign, 1);
        data.setCarvedPhase(connectorChunk, target, 1);
        Level0RegenBookkeeping.completed(data, -20, 20, -10, 10, 1, 3);
        check(data.getCarvedPhase(chunk, target) == 3, "full target interior must advance");
        check(data.getCarvedPhase(chunk, foreign) == 1, "foreign stale interior marked current");
        data.setDirty(false);
        Level0RegenBookkeeping.completed(data, -21, 20, -10, 10, 1, 3);
        check(data.getCarvedPhase(connectorChunk, target) == 1 && !data.isDirty(),
                "connector-only work is not a full interior");
        Level0RegenBookkeeping.completed(data, -20, 20, -10, 10, 1, 4);
        check(data.getCarvedPhase(chunk, target) == 3, "different old phase needs its own reset");
        // A newly generated chunk may have decorated phase 1 while current phase
        // has advanced. completed must use actual carved=1, not assume current.
        check(data.getCarvedPhase(connectorChunk, target) == 1, "actual decorated phase changed");

        Method frozen = Level0Instability.class.getDeclaredMethod("isWriteSetFrozen",
                Level0SaveData.class, Level0RegenGeometry.Bounds.class);
        frozen.setAccessible(true);
        int[] oldFp = {320, 320, 352, 352};
        int[] newFp = {400, 320, 448, 352};
        var bounds = Level0RegenGeometry.resetBounds(10, 10, 32, 0, oldFp, newFp).wholeChunks();
        check(!(boolean) frozen.invoke(null, data, bounds), "empty unanchored write-set");
        var anchor = new net.minecraft.core.BlockPos(440, 31, 330);
        data.addAnchor(anchor, 0);
        check((boolean) frozen.invoke(null, data, bounds), "anchor in new-only footprint must block");
        data.removeAnchor(anchor);
        data.addAnchor(new net.minecraft.core.BlockPos(325, 31, 330), 0);
        check((boolean) frozen.invoke(null, data, bounds), "anchor in old footprint must block");
        System.out.println("Level0RegenBookkeepingTest: PASS (not a live catch-up integration test)");
    }
}
