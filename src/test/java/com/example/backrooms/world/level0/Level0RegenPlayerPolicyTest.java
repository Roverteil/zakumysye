package com.example.backrooms.world.level0;

/** Pure Java 17 policy regression; no Minecraft, server, JUnit or bootstrap. */
public final class Level0RegenPlayerPolicyTest {
    public static void main(String[] args) {
        int[] room = {2, 2, 14, 14};
        var writeSet = Level0RegenGeometry.resetBounds(0, 0, 32, 16, null, null).wholeChunks();
        check(!bump(25, 16, 8, room, null), "legacy playerNear=8 must allow centre distance 9 outside room");
        check(Level0RegenPlayerPolicy.blocksCatchup(25, 16, 8, writeSet),
                "catch-up must still protect that player inside wholeChunks write-set");
        check(bump(23.99, 16, 8, room, null) && !bump(24, 16, 8, room, null),
                "legacy strict centre distance threshold changed");

        check(bump(2.5, 2.5, 8, room, null), "occupied room far from centre must block bump");
        check(bump(2.5, 2.5, 0, room, null), "occupancy veto must survive playerNear=0");
        check(bump(2, 3, 8, room, null), "half-open rect minimum edge is inside");
        check(!bump(14, 3, 8, room, null), "half-open rect maximum edge is outside");
        check(!bump(1.5, 4, 8, room, null), "must not grow an exterior playerNear halo around roomRect");

        int[] prefab = {64, 64, 96, 96};
        check(bump(100, 80, 8, prefab, prefab), "legacy current-prefab distance must protect protrusions");
        check(!bump(103, 80, 8, prefab, prefab), "legacy prefab edge strict threshold changed");
        var expanded = Level0RegenGeometry.resetBounds(0, 0, 32, 16, null, prefab).wholeChunks();
        check(!bump(80, 80, 8, room, null), "new-phase-only write-set must not enlarge proposed player guard");
        check(Level0RegenPlayerPolicy.blocksCatchup(80, 80, 8, expanded),
                "old/new write-set must still enlarge catch-up player guard");

        // Vary margin/phase union: proposed policy has no write-set parameter.
        // Anchor freezing uses that independent write-set, not player distance.
        for (int margin : new int[]{0, 2, 16, 32}) {
            var bounds = Level0RegenGeometry.resetBounds(0, 0, 32, margin, null, prefab).wholeChunks();
            check(!bump(25, 16, 8, room, null), "anchor/write-set extent leaked into bump gameplay");
            check(Level0RegenPlayerPolicy.blocksCatchup(25, 16, 8, bounds), "strict catch-up weakened");
        }
        for (int shift : new int[]{-320, 0, 320}) {
            int[] rect = {2 + shift, 2 - shift, 14 + shift, 14 - shift};
            int[] fp = {64 + shift, 64 - shift, 96 + shift, 96 - shift};
            for (double near : new double[]{0, 8, 48}) {
                for (double x = -10; x <= 110; x += 0.5) {
                    for (double z = -10; z <= 110; z += 0.5) {
                        double px = x + shift;
                        double pz = z - shift;
                        boolean occupied = px >= rect[0] && px < rect[2] && pz >= rect[1] && pz < rect[3];
                        boolean expected = occupied || legacy(px, pz, near, 16 + shift, 16 - shift, fp);
                        check(Level0RegenPlayerPolicy.blocksProposedBump(px, pz, near,
                                16 + shift, 16 - shift, rect, fp) == expected,
                                "proposed policy must equal legacy plus rect occupancy only");
                    }
                }
            }
        }
        System.out.println("Level0RegenPlayerPolicyTest: PASS");
    }

    private static boolean bump(double x, double z, double near, int[] room, int[] prefab) {
        return Level0RegenPlayerPolicy.blocksProposedBump(x, z, near, 16, 16, room, prefab);
    }

    private static boolean legacy(double x, double z, double near, int cx, int cz, int[] fp) {
        double dx = x - cx;
        double dz = z - cz;
        if (dx * dx + dz * dz < near * near) return true;
        double ex = x < fp[0] ? fp[0] - x : (x >= fp[2] ? x - (fp[2] - 1) : 0);
        double ez = z < fp[1] ? fp[1] - z : (z >= fp[3] ? z - (fp[3] - 1) : 0);
        return ex * ex + ez * ez < near * near;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
