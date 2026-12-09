package com.example.backrooms.config;

import com.example.backrooms.world.ModDimensions;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;

import java.util.Map;

public final class YellowSlimeLootRegression {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        spawnChance();
        dimensions();
        globalToggle();
        cascade();
        properties();
        badInput();
        System.out.println("YellowSlimeLootRegression: PASS");
    }

    private static void spawnChance() {
        for (String value : new String[]{"", "0.01", "-0.1", "1.1", "invalid", "0", "1", "0.5"}) {
            String yaml = value.isEmpty() ? "yellowSlime:\n  loot:\n" : "yellowSlime:\n  spawnChance: " + value;
            YellowSlimeSettings settings = local(yaml);
            double expected = switch (value) {
                case "0" -> 0.0;
                case "1" -> 1.0;
                case "0.5" -> 0.5;
                default -> 0.01;
            };
            RandomSource random = RandomSource.create(724);
            RandomSource oracle = RandomSource.create(724);
            for (int i = 0; i < 512; i++) {
                assert settings.passesSpawnRoll(random) == (oracle.nextDouble() < expected) : value;
            }
        }
    }

    private static void dimensions() {
        var defaults = root("""
                yellowSlime:
                  loot:
                    stick:
                      item: minecraft:stick
                      chance: 1
                """);
        var global = root("""
                yellowSlime:
                  loot:
                    stone:
                      item: minecraft:stone
                      chance: 1
                """);
        var level0 = root("""
                yellowSlime:
                  spawnChance: 0
                  loot:
                    apple:
                      item: minecraft:apple
                      chance: 1
                """);
        var random = RandomSource.create(724);
        var settings = YellowSlimeSettings.fromRoots(global, defaults, Map.of("level0", level0,
                "level0_icyrooms", root("otherMob:\n  enabled: true\n")));
        assert settings.rollLoot(ModDimensions.LEVEL0, random).is(Items.APPLE);
        assert settings.rollLoot(ModDimensions.ICY_ROOMS, random).is(Items.STONE);
        assert settings.rollLoot(Level.OVERWORLD, random).is(Items.STONE);
        assert settings.rollLoot(Level.NETHER, random).is(Items.STONE);
        var noLocalLoot = root("yellowSlime:\n  spawnChance: 0\n");
        var emptyLocalLoot = root("yellowSlime:\n  loot:\n");
        var oldGlobalFile = YellowSlimeSettings.fromRoots(Map.of(), defaults,
                Map.of("level0", noLocalLoot, "level0_icyrooms", emptyLocalLoot));
        assert oldGlobalFile.rollLoot(ModDimensions.LEVEL0, random).is(Items.STICK);
        assert oldGlobalFile.rollLoot(ModDimensions.ICY_ROOMS, random).isEmpty();
        assert oldGlobalFile.rollLoot(Level.OVERWORLD, random).is(Items.STICK);
        var missingLevelFile = YellowSlimeSettings.fromRoots(global, defaults, Map.of());
        assert missingLevelFile.rollLoot(ModDimensions.LEVEL0, random).is(Items.STONE);
        var misses = root("yellowSlime:\n  loot:\n    never:\n      item: minecraft:apple\n      chance: 0\n");
        var noHit = YellowSlimeSettings.fromRoots(global, defaults, Map.of("level0", misses));
        assert noHit.rollLoot(ModDimensions.LEVEL0, random).isEmpty();
        var emptyGlobal = YellowSlimeSettings.fromRoots(emptyLocalLoot, defaults, Map.of());
        assert emptyGlobal.rollLoot(Level.OVERWORLD, random).isEmpty();
    }

    private static void globalToggle() {
        var options = root("yellowSlime:\n  disable-global: true\n  spawnChance: 1\n");
        var settings = YellowSlimeSettings.fromRoots(options, Map.of(), Map.of());
        for (MobSpawnType type : MobSpawnType.values()) {
            assert settings.permitsSpawn(type) == (type == MobSpawnType.SPAWN_EGG || type == MobSpawnType.DISPENSER) : type;
        }
        assert !settings.permitsSpawn(null);
        assert local("yellowSlime:\n  disable-global: true\n").permitsSpawn(null);
        RandomSource random = RandomSource.create(1);
        RandomSource oracle = RandomSource.create(1);
        for (int i = 0; i < 128; i++) {
            assert settings.passesSpawnRoll(random) == (oracle.nextDouble() < 0.01);
        }
    }

    private static void cascade() {
        YellowSlimeSettings loot = loot("""
                z_first:
                  item: minecraft:stick
                  chance: 0.4
                a_second:
                  item: minecraft:apple
                  chance: 0.8
                """);
        RandomSource random = RandomSource.create(724);
        RandomSource oracle = RandomSource.create(724);
        for (int i = 0; i < 128; i++) {
            ItemStack actual = roll(loot, random);
            if (oracle.nextDouble() < 0.4) {
                assert actual.is(Items.STICK) : actual;
            } else if (oracle.nextDouble() < 0.8) {
                assert actual.is(Items.APPLE) : actual;
            } else {
                assert actual.isEmpty() : actual;
            }
        }
        for (String id : new String[]{"air", "minecraft:air"}) {
            assert roll(loot("""
                    empty:
                      item: %s
                      chance: 1
                    never:
                      item: minecraft:diamond
                      chance: 1
                    """.formatted(id)), random).isEmpty();
        }
    }

    private static void properties() {
        YellowSlimeSettings pickaxes = loot("""
                pickaxe:
                  item: minecraft:iron_pickaxe
                  chance: 1
                  snbt: '{Damage:3,display:{color:16766720,Name:''{"text":"Inside"}''},Custom:42,Enchantments:[{id:"minecraft:unbreaking",lvl:2s},{id:"minecraft:efficiency",lvl:5s}]}'
                  damage:
                    min: 248
                    max: 400
                  enchantments:
                    fast:
                      id: minecraft:efficiency
                      min: 1
                      max: 3
                    never:
                      id: minecraft:mending
                      chance: 0
                      min: 1
                      max: 1
                """);
        RandomSource random = RandomSource.create(731);
        int levelsSeen = 0;
        int damageSeen = 0;
        for (int i = 0; i < 64; i++) {
            ItemStack stack = roll(pickaxes, random);
            assert stack.is(Items.IRON_PICKAXE) : stack;
            int damage = stack.getDamageValue();
            assert damage >= 248 && damage < stack.getMaxDamage() : damage;
            damageSeen |= 1 << (damage - 248);
            int efficiency = EnchantmentHelper.getTagEnchantmentLevel(Enchantments.BLOCK_EFFICIENCY, stack);
            assert efficiency >= 1 && efficiency <= 3 : efficiency;
            levelsSeen |= 1 << efficiency;
            assert EnchantmentHelper.getTagEnchantmentLevel(Enchantments.UNBREAKING, stack) == 2;
            assert EnchantmentHelper.getTagEnchantmentLevel(Enchantments.MENDING, stack) == 0;
            assert stack.getTag().getList("Enchantments", Tag.TAG_COMPOUND).size() == 2;
            assert stack.getTag().getInt("Custom") == 42;
            assert stack.getTag().getCompound("display").getInt("color") == 16766720;
            assert stack.getHoverName().getString().equals("Inside");
            ItemStack reloaded = ItemStack.of(stack.save(new CompoundTag()));
            assert ItemStack.matches(stack, reloaded);
            stack.getTag().putInt("Custom", -1);
        }
        assert Integer.bitCount(damageSeen) == 2 : damageSeen;
        assert Integer.bitCount(levelsSeen) == 3 : levelsSeen;

        ItemStack book = roll(loot("""
                book:
                  item: minecraft:enchanted_book
                  chance: 1
                  enchantments:
                    repair:
                      id: minecraft:mending
                      min: 1
                      max: 1
                """), random);
        assert EnchantmentHelper.getEnchantments(book).get(Enchantments.MENDING) == 1;
    }

    private static void badInput() {
        YellowSlimeSettings loot = loot("""
                malformed_item:
                  item: bad:item?
                  chance: 1
                unknown_item:
                  item: minecraft:not_registered
                  chance: 1
                bad_chance:
                  item: minecraft:diamond
                  chance: 1.5
                safe:
                  item: minecraft:stone
                  chance: 1
                  snbt: '{missing_end:42'
                  damage:
                    min: 1
                    max: 5
                  enchantments:
                    unknown:
                      id: minecraft:not_registered
                    reversed:
                      id: minecraft:unbreaking
                      min: 3
                      max: 1
                """);
        RandomSource random = RandomSource.create(42);
        ItemStack stack = roll(loot, random);
        assert stack.is(Items.STONE) : stack;
        assert !stack.hasTag() : stack.getTag();
        ItemStack helmet = roll(loot("""
                helmet:
                  item: minecraft:leather_helmet
                  chance: 1
                  snbt: '{display:{color:16766720},Enchantments:[{id:"bad:id?",lvl:2s},{id:"minecraft:unbreaking",lvl:1s}]}'
                """), random);
        assert helmet.getTag().getCompound("display").getInt("color") == 16766720;
        assert helmet.getTag().getList("Enchantments", Tag.TAG_COMPOUND).size() == 1;
    }

    private static YellowSlimeSettings loot(String yaml) {
        return local("yellowSlime:\n  loot:\n" + yaml.indent(4));
    }

    private static YellowSlimeSettings local(String yaml) {
        return YellowSlimeSettings.fromRoots(Map.of(), Map.of(), Map.of("level0", root(yaml)));
    }

    private static Map<String, Object> root(String yaml) {
        return YamlMini.read(yaml, "test mobs.yml");
    }

    private static ItemStack roll(YellowSlimeSettings settings, RandomSource random) {
        return settings.rollLoot(ModDimensions.LEVEL0, random);
    }
}
