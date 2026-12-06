package com.example.backrooms.world.level0;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static com.example.backrooms.world.gen.level0.Level0Constants.CEIL_Y;
import static com.example.backrooms.world.gen.level0.Level0Constants.FLOOR_Y;

/** Exact generated-state transitions for dependent blocks in a single chunk. */
public final class Level0DependencyPatch {
    private static final int KEY_LIMIT = (CEIL_Y - FLOOR_Y + 1) << 8;

    private Level0DependencyPatch() {
    }

    public record Change(BlockState before, BlockState after) {
        public Change {
            Objects.requireNonNull(before);
            Objects.requireNonNull(after);
        }
    }

    public static int key(BlockPos pos) {
        int y = pos.getY();
        if (y < FLOOR_Y || y > CEIL_Y) {
            throw new IllegalArgumentException("Dependency block is outside the patch height: " + pos);
        }
        return ((y - FLOOR_Y) << 8) | ((pos.getZ() & 15) << 4) | (pos.getX() & 15);
    }

    public static boolean isValidKey(int key) {
        return key >= 0 && key < KEY_LIMIT;
    }

    public static BlockPos position(ChunkPos chunk, int key) {
        if (!isValidKey(key)) {
            throw new IllegalArgumentException("Invalid dependency block key: " + key);
        }
        return new BlockPos(chunk.getMinBlockX() + (key & 15), FLOOR_Y + (key >>> 8),
                chunk.getMinBlockZ() + ((key >>> 4) & 15));
    }

    static Change compose(Change previous, Change next) {
        if (next.before().equals(next.after())) return previous;
        if (previous == null) return next;
        // A broken chain gives no evidence that the new expected state belongs to this chunk.
        if (!previous.after().equals(next.before()) || previous.before().equals(next.after())) return null;
        return new Change(previous.before(), next.after());
    }

    static CompoundTag write(long chunk, Map<Integer, Change> changes) {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Chunk", chunk);
        ListTag palette = new ListTag();
        Map<BlockState, Integer> indices = new HashMap<>();
        int[] triples = new int[changes.size() * 3];
        int i = 0;
        for (var entry : changes.entrySet()) {
            Change change = entry.getValue();
            triples[i++] = entry.getKey();
            triples[i++] = paletteIndex(change.before(), indices, palette);
            triples[i++] = paletteIndex(change.after(), indices, palette);
        }
        tag.put("Palette", palette);
        tag.putIntArray("Changes", triples);
        return tag;
    }

    private static int paletteIndex(BlockState state, Map<BlockState, Integer> indices, ListTag palette) {
        return indices.computeIfAbsent(state, s -> {
            int index = palette.size();
            palette.add(NbtUtils.writeBlockState(s));
            return index;
        });
    }

    static Map<Integer, Change> read(CompoundTag tag) {
        ListTag paletteTag = tag.getList("Palette", Tag.TAG_COMPOUND);
        int[] triples = tag.getIntArray("Changes");
        Map<Integer, Change> changes = new HashMap<>();
        if (triples.length == 0 || triples.length % 3 != 0 || triples.length > KEY_LIMIT * 3
                || paletteTag.isEmpty() || paletteTag.size() > KEY_LIMIT * 2) return changes;
        BlockState[] palette = new BlockState[paletteTag.size()];
        for (int i = 0; i < palette.length; i++) {
            palette[i] = readExactState(paletteTag.getCompound(i));
        }
        BitSet seen = new BitSet(KEY_LIMIT);
        for (int i = 0; i < triples.length; i += 3) {
            int key = triples[i];
            if (!isValidKey(key)) continue;
            if (seen.get(key)) {
                changes.remove(key);
                continue;
            }
            seen.set(key);
            int from = triples[i + 1];
            int to = triples[i + 2];
            if (from < 0 || to < 0 || from >= palette.length || to >= palette.length) continue;
            BlockState before = palette[from];
            BlockState after = palette[to];
            if (before == null || after == null || before.equals(after)) continue;
            changes.put(key, new Change(before, after));
        }
        return changes;
    }

    private static BlockState readExactState(CompoundTag tag) {
        if (!tag.contains("Name", Tag.TAG_STRING)) return null;
        ResourceLocation id = ResourceLocation.tryParse(tag.getString("Name"));
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return null;
        BlockState state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), tag);
        // Do not turn missing or invalid properties into default-state provenance.
        return NbtUtils.writeBlockState(state).equals(tag) ? state : null;
    }
}
