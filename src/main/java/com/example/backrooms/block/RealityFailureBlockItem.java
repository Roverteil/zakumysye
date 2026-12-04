package com.example.backrooms.block;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import java.util.Random;

/**
 * Animates the translated item name with character substitutions and obfuscated edges.
 * The description ID remains unchanged for translation and search.
 */
public class RealityFailureBlockItem extends BlockItem {
    /** Glyphs for the obfuscated edges and random substitutions. */
    private static final char[] NOISE = {'#', '%', '$', '@', '&', 'X', '*', '~'};
    /** Refresh the glitch effect roughly three times per second. */
    private static final long FRAME_MS = 350L;

    public RealityFailureBlockItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        // Resolve the inherited translatable block name before animating its glyphs.
        String plain = ChatFormatting.stripFormatting(super.getName(stack).getString());
        // Replace the static edge markers from the translation with animated ones.
        String core = plain.replace("#", "").trim();
        if (core.isEmpty()) {
            core = plain.trim();
        }
        long frame = System.currentTimeMillis() / FRAME_MS;
        Random rng = new Random(frame * 0x9E3779B97F4A7C15L + core.hashCode());
        String glitched = glitchLetters(core, rng);
        // Use bold dark red for the first half and struck-through dark gray for the second.
        int split = findSplit(glitched);
        String first = glitched.substring(0, split);
        String second = glitched.substring(split).stripLeading();
        String edgeL = "§8§k" + noise(rng, 2 + rng.nextInt(3)) + "§r";
        String edgeR = "§8§k" + noise(rng, 2 + rng.nextInt(3)) + "§r";
        return Component.literal(edgeL + " §4§l" + first + "§r §8§m" + second + "§r " + edgeR);
    }

    /** Random lookalike substitutions for both Latin and Cyrillic translations. */
    private static String glitchLetters(String in, Random rng) {
        StringBuilder sb = new StringBuilder(in.length());
        for (int i = 0; i < in.length(); i++) {
            char c = in.charAt(i);
            if (c == ' ' || rng.nextFloat() > 0.30f) {
                sb.append(c);
                continue;
            }
            sb.append(glitchChar(c, rng));
        }
        return sb.toString();
    }

    private static char glitchChar(char c, Random rng) {
        return switch (Character.toLowerCase(c)) {
            case 'а', 'a' -> pick(rng, '4', '@');
            case 'е', 'ё', 'e' -> '3';
            case 'о', 'o' -> '0';
            case 'с', 'c', 's' -> pick(rng, '$', '5');
            case 'р', 'p' -> pick(rng, 'P', '9');
            case 'н', 'h' -> pick(rng, 'H', '#');
            case 'л' -> pick(rng, 'n', 'π');
            case 'т', 't' -> pick(rng, '7', '+');
            case 'б' -> pick(rng, '6', 'Б');
            case 'й' -> pick(rng, 'й', '#');
            case 'ь', 'b' -> pick(rng, 'b', '6');
            case 'i', 'и' -> pick(rng, '1', '!');
            case 'l' -> pick(rng, '1', '|');
            case 'y', 'у' -> pick(rng, 'Y', '¥');
            case 'f' -> pick(rng, 'F', '#');
            case 'r' -> pick(rng, 'R', '#');
            case 'u' -> pick(rng, 'u', '%');
            default -> {
                // Otherwise, letters have equal odds of staying intact or becoming noise.
                if (Character.isLetter(c) && rng.nextBoolean()) {
                    yield pick(rng, NOISE);
                }
                yield c;
            }
        };
    }

    private static char pick(Random rng, char... opts) {
        return opts[rng.nextInt(opts.length)];
    }

    private static String noise(Random rng, int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(NOISE[rng.nextInt(NOISE.length)]);
        }
        return sb.toString();
    }

    /** Split near the middle, preferably at a word boundary. */
    private static int findSplit(String s) {
        int mid = s.length() / 2;
        int space = s.indexOf(' ', mid - 3);
        if (space > 0 && space < s.length() - 1) {
            return space;
        }
        return Math.min(s.length(), Math.max(1, mid));
    }
}
