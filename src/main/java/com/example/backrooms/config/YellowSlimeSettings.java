package com.example.backrooms.config;

import com.example.backrooms.world.ModDimensions;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class YellowSlimeSettings {
    private static final String SECTION = "yellowSlime";
    private static final double DEFAULT_SPAWN_CHANCE = 0.01;
    private static volatile YellowSlimeSettings configured =
            new YellowSlimeSettings(false, DEFAULT_SPAWN_CHANCE, List.of(), Map.of());

    private final boolean disableGlobal;
    private final double spawnChance;
    private final List<Entry> globalLoot;
    private final Map<ResourceKey<Level>, List<Entry>> levelLoot;

    private YellowSlimeSettings(boolean disableGlobal, double spawnChance, List<Entry> globalLoot,
                                Map<ResourceKey<Level>, List<Entry>> levelLoot) {
        this.disableGlobal = disableGlobal;
        this.spawnChance = spawnChance;
        this.globalLoot = globalLoot;
        this.levelLoot = Map.copyOf(levelLoot);
    }

    public static void load() {
        var global = BackroomsConfig.loadMobSettings("mobs.yml");
        var levels = new HashMap<String, Map<String, Object>>();
        for (String alias : ModDimensions.ALIASES.keySet()) {
            levels.put(alias, BackroomsConfig.loadMobSettings("levels/" + alias + "/mobs.yml"));
        }
        configured = fromRoots(global, BackroomsConfig.bundledMobSettings(), levels);
    }

    public static YellowSlimeSettings configured() {
        return configured;
    }

    static YellowSlimeSettings fromRoots(Map<String, Object> globalRoot, Map<String, Object> bundledRoot,
                                         Map<String, Map<String, Object>> levelRoots) {
        String globalSource = "mobs.yml";
        var global = BackroomsConfig.section(globalRoot, SECTION, globalSource);
        boolean disableGlobal = BackroomsConfig.bool(global, "disable-global", false, globalSource + ": " + SECTION);
        List<Entry> globalLoot = global.containsKey("loot") ? readLoot(global, globalSource)
                : readLoot(BackroomsConfig.section(bundledRoot, SECTION, "default/mobs.yml"), "default/mobs.yml");
        var overrides = new HashMap<ResourceKey<Level>, List<Entry>>();
        double spawnChance = DEFAULT_SPAWN_CHANCE;
        for (var entry : ModDimensions.ALIASES.entrySet()) {
            String alias = entry.getKey();
            String source = "levels/" + alias + "/mobs.yml";
            var local = BackroomsConfig.section(levelRoots.get(alias), SECTION, source);
            if (ModDimensions.LEVEL0.equals(entry.getValue())) {
                spawnChance = BackroomsConfig.prob(local, "spawnChance", DEFAULT_SPAWN_CHANCE, source + ": " + SECTION);
            }
            if (local.containsKey("loot")) {
                overrides.put(entry.getValue(), readLoot(local, source));
            }
        }
        return new YellowSlimeSettings(disableGlobal, spawnChance, globalLoot, overrides);
    }

    private static List<Entry> readLoot(Map<String, Object> section, String source) {
        String origin = source + ": " + SECTION;
        String lootOrigin = origin + ".loot";
        Map<String, Object> loot = BackroomsConfig.section(section, "loot", origin);
        List<Entry> entries = new ArrayList<>();
        for (String key : loot.keySet()) {
            String where = lootOrigin + "." + key;
            Map<String, Object> row = BackroomsConfig.section(loot, key, lootOrigin);
            ResourceLocation itemId = id(row.get("item"));
            if (itemId == null || !ForgeRegistries.ITEMS.containsKey(itemId)) {
                BackroomsConfig.warn(where + ": invalid or unknown item ID '" + row.get("item") + "'; entry skipped");
                continue;
            }
            double chance = chance(row.get("chance"), where);
            if (!Double.isNaN(chance)) {
                Item item = ForgeRegistries.ITEMS.getValue(itemId);
                CompoundTag tag = readSnbt(row.get("snbt"), where);
                Range damage = readDamage(row, item, where);
                entries.add(new Entry(item, chance, tag, damage, readEnchantments(row, where)));
            }
        }
        return List.copyOf(entries);
    }

    public boolean permitsSpawn(@Nullable MobSpawnType reason) {
        return !disableGlobal || reason == MobSpawnType.SPAWN_EGG || reason == MobSpawnType.DISPENSER;
    }

    public boolean passesSpawnRoll(RandomSource random) {
        return random.nextDouble() < spawnChance;
    }

    public ItemStack rollLoot(ResourceKey<Level> dimension, RandomSource random) {
        for (Entry entry : levelLoot.getOrDefault(dimension, globalLoot)) {
            if (random.nextDouble() < entry.chance()) {
                return entry.createStack(random);
            }
        }
        return ItemStack.EMPTY;
    }

    private static double chance(Object value, String where) {
        if (value instanceof Number number) {
            double chance = number.doubleValue();
            if (chance >= 0.0 && chance <= 1.0) {
                return chance;
            }
        }
        BackroomsConfig.warn(where + ": chance must be a number from 0 to 1; entry skipped");
        return Double.NaN;
    }

    @Nullable
    private static ResourceLocation id(Object value) {
        return value instanceof String text && !text.isBlank() ? ResourceLocation.tryParse(text) : null;
    }

    @Nullable
    private static CompoundTag readSnbt(Object value, String where) {
        if (value == null) {
            return null;
        }
        if (value instanceof String text) {
            try {
                CompoundTag tag = TagParser.parseTag(text);
                validateEnchantmentTags(tag, "Enchantments", where);
                validateEnchantmentTags(tag, "StoredEnchantments", where);
                return tag;
            } catch (CommandSyntaxException e) {
                BackroomsConfig.warn(where + ": invalid SNBT, ignored: " + e.getMessage());
                return null;
            }
        }
        BackroomsConfig.warn(where + ": snbt must be a quoted string; ignored");
        return null;
    }

    private static void validateEnchantmentTags(CompoundTag tag, String key, String where) {
        if (!tag.contains(key)) {
            return;
        }
        if (!(tag.get(key) instanceof ListTag list) || (!list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND)) {
            BackroomsConfig.warn(where + ": snbt." + key + " must be a list of compounds; ignored");
            tag.remove(key);
            return;
        }
        for (int i = list.size() - 1; i >= 0; i--) {
            String value = list.getCompound(i).getString("id");
            ResourceLocation id = id(value);
            if (id == null || !ForgeRegistries.ENCHANTMENTS.containsKey(id)) {
                BackroomsConfig.warn(where + ": unknown or invalid enchantment ID '" + value + "' in snbt." + key);
                list.remove(i);
            }
        }
    }

    @Nullable
    private static Range readDamage(Map<String, Object> row, Item item, String where) {
        if (!row.containsKey("damage")) {
            return null;
        }
        Map<String, Object> block = BackroomsConfig.section(row, "damage", where);
        Range range = range(block, 0, Integer.MAX_VALUE, where + ".damage");
        if (range == null) {
            return null;
        }
        int maxDamage = new ItemStack(item).getMaxDamage();
        if (maxDamage <= 0) {
            BackroomsConfig.warn(where + ": random damage ignored for an item without durability");
            return null;
        }
        // Keep at least one point of durability.
        return new Range(Math.min(range.min(), maxDamage - 1), Math.min(range.max(), maxDamage - 1));
    }

    private static List<RandomEnchantment> readEnchantments(Map<String, Object> row, String where) {
        Map<String, Object> pool = BackroomsConfig.section(row, "enchantments", where);
        List<RandomEnchantment> result = new ArrayList<>();
        for (String key : pool.keySet()) {
            String entryWhere = where + ".enchantments." + key;
            Map<String, Object> spec = BackroomsConfig.section(pool, key, where + ".enchantments");
            ResourceLocation enchantment = id(spec.get("id"));
            if (enchantment == null || !ForgeRegistries.ENCHANTMENTS.containsKey(enchantment)) {
                BackroomsConfig.warn(entryWhere + ": invalid or unknown enchantment ID '" + spec.get("id") + "'; skipped");
                continue;
            }
            double chance = chance(spec.getOrDefault("chance", 1), entryWhere);
            Range levels = range(spec, 1, 255, entryWhere);
            if (levels != null && !Double.isNaN(chance)) {
                result.add(new RandomEnchantment(enchantment, chance, levels));
            }
        }
        return List.copyOf(result);
    }

    @Nullable
    private static Range range(Map<String, Object> spec, int lower, int upper, String where) {
        int min = BackroomsConfig.intRange(spec, "min", -1, lower, upper, where);
        int max = BackroomsConfig.intRange(spec, "max", -1, lower, upper, where);
        if (min < lower || max < min) {
            BackroomsConfig.warn(where + ": expected integer bounds min <= max in [" + lower + "," + upper + "]; ignored");
            return null;
        }
        return new Range(min, max);
    }

    private record Range(int min, int max) {
        int roll(RandomSource random) {
            return min + random.nextInt(max - min + 1);
        }
    }

    private record RandomEnchantment(ResourceLocation id, double chance, Range levels) {
    }

    private record Entry(Item item, double chance, @Nullable CompoundTag tag, @Nullable Range damage,
                         List<RandomEnchantment> enchantments) {
        ItemStack createStack(RandomSource random) {
            if (item == Items.AIR) {
                return ItemStack.EMPTY;
            }
            ItemStack stack = new ItemStack(item);
            if (tag != null) {
                stack.setTag(tag.copy());
            }
            if (damage != null) {
                stack.setDamageValue(damage.roll(random));
            }
            for (RandomEnchantment enchantment : enchantments) {
                if (random.nextDouble() < enchantment.chance()) {
                    putEnchantment(stack, enchantment.id(), enchantment.levels().roll(random));
                }
            }
            return stack;
        }

        private static void putEnchantment(ItemStack stack, ResourceLocation id, int level) {
            String key = stack.is(Items.ENCHANTED_BOOK) ? "StoredEnchantments" : "Enchantments";
            CompoundTag tag = stack.getOrCreateTag();
            ListTag list = tag.getList(key, Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag existing = list.getCompound(i);
                if (id.equals(EnchantmentHelper.getEnchantmentId(existing))) {
                    existing.putShort("lvl", (short) level);
                    return;
                }
            }
            list.add(EnchantmentHelper.storeEnchantment(id, level));
            tag.put(key, list);
        }
    }
}
