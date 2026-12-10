package com.example.backrooms.client.bbmodel.animation;

import java.util.List;
import java.util.Locale;

import com.example.backrooms.client.bbmodel.animation.BBAnimations.Channel;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Key;
import com.example.backrooms.client.bbmodel.animation.BBAnimations.Vec;

final class AnimationSampling {
    private static final Vec HIDDEN = new Vec(0, 0, 0);
    private static final Vec VISIBLE = new Vec(1, 0, 0);
    private static final double BACK = 1.70158;

    private AnimationSampling() {}

    static Vec sample(Channel channel, List<Key> keys, double tick) {
        int lo = 0;
        int hi = keys.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (keys.get(mid).tick() <= tick) lo = mid + 1;
            else hi = mid;
        }
        if (lo == 0) return discrete(channel, keys.get(0).incoming());
        Key left = keys.get(lo - 1);
        if (tick == left.tick() || lo == keys.size() || channel == Channel.VISIBILITY) {
            return discrete(channel, left.value());
        }
        String easing = left.easing();
        if (easing.equalsIgnoreCase("step") || easing.equalsIgnoreCase("constant")) return left.value();

        Key right = keys.get(lo);
        double t = (tick - left.tick()) / (right.tick() - left.tick());
        if (catmull(left.easing()) || catmull(right.easing())) {
            Vec p1 = left.value();
            Vec p2 = right.incoming();
            Vec p0 = lo > 1 && p1.equals(left.incoming()) ? keys.get(lo - 2).value() : p1;
            Vec p3 = lo + 1 < keys.size() && p2.equals(right.value()) ? keys.get(lo + 1).incoming() : p2;
            return new Vec(catmull(p0.x(), p1.x(), p2.x(), p3.x(), t),
                           catmull(p0.y(), p1.y(), p2.y(), p3.y(), t),
                           catmull(p0.z(), p1.z(), p2.z(), p3.z(), t));
        }
        return lerp(left.value(), right.incoming(), ease(easing, t));
    }

    private static Vec discrete(Channel channel, Vec value) {
        return channel == Channel.VISIBILITY ? (value.x() >= 0.5f ? VISIBLE : HIDDEN) : value;
    }

    private static boolean catmull(String name) {
        return name.equalsIgnoreCase("catmullrom") || name.equalsIgnoreCase("catmull_rom");
    }

    private static float catmull(double p0, double p1, double p2, double p3, double t) {
        double m1 = (p2 - p0) * 0.5;
        double m2 = (p3 - p1) * 0.5;
        return (float) (p1 + t * (m1 + t * (3 * (p2 - p1) - 2 * m1 - m2
                + t * (2 * (p1 - p2) + m1 + m2))));
    }

    static Vec lerp(Vec from, Vec to, double t) {
        if (t == 0 || from.equals(to)) return from;
        if (t == 1) return to;
        return new Vec((float) lerp(from.x(), to.x(), t), (float) lerp(from.y(), to.y(), t),
                       (float) lerp(from.z(), to.z(), t));
    }

    static double lerp(double from, double to, double t) {
        return from + (to - from) * t;
    }

    private static double ease(String name, double t) {
        if (t <= 0 || t >= 1 || name.equalsIgnoreCase("linear")) return t;
        String mode = name.toLowerCase(Locale.ROOT);
        if (mode.equals("easeinoutback")) {
            double s = BACK * 1.525;
            double x = t < 0.5 ? 2 * t : 2 * t - 2;
            return t < 0.5 ? x * x * ((s + 1) * x - s) * 0.5 : (x * x * ((s + 1) * x + s) + 2) * 0.5;
        }
        if (mode.equals("easeinoutelastic")) {
            double wave = Math.sin((20 * t - 11.125) * (2 * Math.PI / 4.5));
            return t < 0.5 ? -power(2, 20 * t - 10) * wave * 0.5
                           : power(2, -20 * t + 10) * wave * 0.5 + 1;
        }
        if (mode.startsWith("easeinout")) {
            return t < 0.5 ? easeIn(mode.substring(9), 2 * t) * 0.5
                           : 1 - easeIn(mode.substring(9), 2 - 2 * t) * 0.5;
        }
        if (mode.startsWith("easeout")) return 1 - easeIn(mode.substring(7), 1 - t);
        if (mode.startsWith("easein")) return easeIn(mode.substring(6), t);
        return t;
    }

    private static double easeIn(String family, double t) {
        return switch (family) {
            case "sine" -> 1 - Math.cos(t * Math.PI * 0.5);
            case "quad" -> t * t;
            case "cubic" -> t * t * t;
            case "quart" -> t * t * t * t;
            case "quint" -> t * t * t * t * t;
            case "expo" -> power(2, 10 * t - 10);
            case "circ" -> 1 - Math.sqrt(1 - t * t);
            case "back" -> t * t * ((BACK + 1) * t - BACK);
            case "elastic" -> -power(2, 10 * t - 10) * Math.sin((10 * t - 10.75) * (2 * Math.PI / 3));
            case "bounce" -> 1 - bounceOut(1 - t);
            default -> t;
        };
    }

    private static double power(double base, double exp) {
        return Math.pow(base, exp);
    }

    private static double bounceOut(double t) {
        if (t < 1 / 2.75) return 7.5625 * t * t;
        if (t < 2 / 2.75) {
            t -= 1.5 / 2.75;
            return 7.5625 * t * t + 0.75;
        }
        if (t < 2.5 / 2.75) {
            t -= 2.25 / 2.75;
            return 7.5625 * t * t + 0.9375;
        }
        t -= 2.625 / 2.75;
        return 7.5625 * t * t + 0.984375;
    }
}
