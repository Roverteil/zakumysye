package com.example.backrooms.world.level0.seclusion;

import java.util.Objects;

/** Pure restoration policy: a later external assignment wins over our saved original. */
public record SeclusionTeamLease(String original, String managed) {
    public SeclusionTeamLease observe(String current) {
        return Objects.equals(current, managed) ? this : new SeclusionTeamLease(current, managed);
    }

    public String restore(String current) {
        return Objects.equals(current, managed) ? original : current;
    }
}
