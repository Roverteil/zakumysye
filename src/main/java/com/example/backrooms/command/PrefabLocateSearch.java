package com.example.backrooms.command;

import com.example.backrooms.config.PrefabManifest;
import com.example.backrooms.config.PrefabRarity;
import com.example.backrooms.world.gen.Level0Layout;
import com.example.backrooms.world.gen.PrefabRooms;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Owner;
import com.example.backrooms.world.gen.level0.Level0PrefabSlices.Slice;

/** Search the current generation plan without reading or loading any chunks. */
final class PrefabLocateSearch {
    record Match(Slice slice, String id, PrefabRarity rarity, double distanceSquared) {
    }

    static Match nearest(Level0PrefabSlices plan, PrefabManifest manifest, boolean manifestSelection,
                         int x, int z, int radius, String wantedId, PrefabRarity wantedRarity) {
        int cellX = Level0Layout.cellOf(x), cellZ = Level0Layout.cellOf(z);
        Match best = null;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                var owner = new Owner(cellX + dx, cellZ + dz);
                var candidate = plan.raw(owner);
                if (candidate == null) continue;
                String id = PrefabRooms.shortId(candidate.prefab());
                var entry = manifestSelection ? manifest.get(id) : null;
                PrefabRarity rarity = entry == null ? null : entry.rarity;
                if (wantedRarity != null ? rarity != wantedRarity : !id.equals(wantedId)) continue;
                var fp = candidate.footprint();
                double dxBlock = (fp.x0() + fp.x1()) / 2.0 - (x + 0.5);
                double dzBlock = (fp.z0() + fp.z1()) / 2.0 - (z + 0.5);
                double distanceSquared = dxBlock * dxBlock + dzBlock * dzBlock;
                if (best != null && distanceSquared >= best.distanceSquared()) continue;
                var accepted = plan.accepted(owner.x(), owner.z());
                if (accepted != null) best = new Match(accepted, id, rarity, distanceSquared);
            }
        }
        return best;
    }
}
