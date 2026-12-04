package com.example.backrooms.world.gen.level0;

import com.example.backrooms.world.gen.GenerationTestSupport;
import com.example.backrooms.world.gen.PrefabRooms;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import static com.example.backrooms.world.gen.GenerationTestSupport.check;
import static com.example.backrooms.world.gen.level0.Level0Constants.CELL;

public final class Level0PrefabRotationTest {
    private static final int ORIGIN_Y = 19;

    public static void main(String[] args) throws IOException {
        GenerationTestSupport.bootstrap();
        checkSparseTemplate();
        ClassLoader resources = Level0PrefabRotationTest.class.getClassLoader();
        int rotations = 0;
        for (var prefab : PrefabRooms.all()) {
            String resource = "data/" + prefab.id().getNamespace() + "/structures/" + prefab.id().getPath() + ".nbt";
            try (var stream = resources.getResourceAsStream(resource)) {
                check(stream != null, "Missing prefab: " + prefab.id());
                CompoundTag tag = NbtIo.readCompressed(stream);
                StructureTemplate template = load(tag);
                Set<BlockPos> source = sourcePositions(tag);
                Vec3i size = template.getSize();
                check(size.equals(new Vec3i(prefab.sizeX(), prefab.sizeY(), prefab.sizeZ())),
                        "Template/registry size mismatch: " + prefab.id());
                for (Rotation rotation : Rotation.values()) {
                    checkRotation(prefab, template, source, rotation);
                    rotations++;
                }
            }
        }
        System.out.println("Level0PrefabRotationTest: PASS (" + rotations + " bundled prefab rotations)");
    }

    private static void checkSparseTemplate() {
        CompoundTag tag = new CompoundTag();
        tag.put("size", ints(5, 2, 8));
        ListTag palette = new ListTag();
        CompoundTag stairs = new CompoundTag();
        stairs.putString("Name", "minecraft:oak_stairs");
        CompoundTag properties = new CompoundTag();
        properties.putString("facing", "north");
        stairs.put("Properties", properties);
        palette.add(stairs);
        CompoundTag air = new CompoundTag();
        air.putString("Name", "minecraft:air");
        palette.add(air);
        tag.put("palette", palette);
        ListTag blocks = new ListTag();
        blocks.add(block(0, 1, 1, 2));
        blocks.add(block(1, 2, 0, 3));
        tag.put("blocks", blocks);

        StructureTemplate template = load(tag);
        for (Rotation rotation : Rotation.values()) {
            var entries = Level0PrefabPlace.blocksForPlacement(template, rotation, ORIGIN_Y, true);
            Direction facing = switch (rotation) {
                case NONE -> Direction.NORTH;
                case CLOCKWISE_90 -> Direction.EAST;
                case CLOCKWISE_180 -> Direction.SOUTH;
                case COUNTERCLOCKWISE_90 -> Direction.WEST;
            };
            check(entries.size() == 2, "Sparse template lost entries: " + rotation);
            check(entries.stream().anyMatch(entry -> entry.state().is(Blocks.OAK_STAIRS)
                            && entry.state().getValue(BlockStateProperties.HORIZONTAL_FACING) == facing
                            && entry.pos().equals(expectedPosition(new BlockPos(1, 1, 2), template.getSize(), rotation))),
                    "Sparse template stairs were not rotated inside full bounds: " + rotation);
            check(entries.stream().anyMatch(entry -> entry.state().isAir()
                            && entry.pos().equals(expectedPosition(new BlockPos(2, 0, 3), template.getSize(), rotation))),
                    "Floor AIR did not follow the rotation: " + rotation);
        }
    }

    private static StructureTemplate load(CompoundTag tag) {
        StructureTemplate template = new StructureTemplate();
        template.load(BuiltInRegistries.BLOCK.asLookup(), tag);
        return template;
    }

    private static void checkRotation(PrefabRooms.Prefab prefab, StructureTemplate template,
                                      Set<BlockPos> source, Rotation rotation) {
        Vec3i size = template.getSize();
        Vec3i rotatedSize = Level0Prefabs.rotatedSize(prefab, rotation);
        int[] footprint = Level0Prefabs.centeredPrefabFootprint(-CELL, -2 * CELL, rotatedSize);
        String context = prefab.id() + " " + rotation;
        var entries = Level0PrefabPlace.blocksForPlacement(template, rotation, ORIGIN_Y, true);
        Set<BlockPos> expected = new HashSet<>();
        for (BlockPos pos : source) {
            expected.add(expectedPosition(pos, size, rotation));
        }
        check(entries.size() == source.size(), "Block count changed: " + context);
        for (var entry : entries) {
            BlockPos pos = entry.pos();
            int x = footprint[0] + pos.getX();
            int z = footprint[1] + pos.getZ();
            if (x < footprint[0] || x >= footprint[2] || z < footprint[1] || z >= footprint[3]
                    || pos.getY() < ORIGIN_Y || pos.getY() >= ORIGIN_Y + size.getY()) {
                throw new AssertionError("Block outside planned footprint: " + context + " " + pos);
            }
            if (!expected.remove(pos)) {
                throw new AssertionError("Unexpected rotated position: " + context + " " + pos);
            }
        }
        check(expected.isEmpty(), "Missing rotated positions: " + context);
    }

    private static BlockPos expectedPosition(BlockPos pos, Vec3i size, Rotation rotation) {
        int x = pos.getX();
        int y = ORIGIN_Y + pos.getY();
        int z = pos.getZ();
        return switch (rotation) {
            case NONE -> new BlockPos(x, y, z);
            case CLOCKWISE_90 -> new BlockPos(size.getZ() - 1 - z, y, x);
            case CLOCKWISE_180 -> new BlockPos(size.getX() - 1 - x, y, size.getZ() - 1 - z);
            case COUNTERCLOCKWISE_90 -> new BlockPos(z, y, size.getX() - 1 - x);
        };
    }

    private static Set<BlockPos> sourcePositions(CompoundTag tag) {
        Set<BlockPos> positions = new HashSet<>();
        ListTag blocks = tag.getList("blocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < blocks.size(); i++) {
            ListTag pos = blocks.getCompound(i).getList("pos", Tag.TAG_INT);
            positions.add(new BlockPos(pos.getInt(0), pos.getInt(1), pos.getInt(2)));
        }
        check(!positions.isEmpty() && positions.size() == blocks.size(), "Invalid bundled block list");
        return positions;
    }

    private static CompoundTag block(int state, int x, int y, int z) {
        CompoundTag block = new CompoundTag();
        block.put("pos", ints(x, y, z));
        block.putInt("state", state);
        return block;
    }

    private static ListTag ints(int... values) {
        ListTag list = new ListTag();
        for (int value : values) {
            list.add(IntTag.valueOf(value));
        }
        return list;
    }
}
