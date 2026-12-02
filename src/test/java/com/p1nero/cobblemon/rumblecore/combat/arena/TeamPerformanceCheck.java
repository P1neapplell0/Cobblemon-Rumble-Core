package com.p1nero.cobblemon.rumblecore.combat.arena;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** A life cannot award a previous life's assists. Friendly fire and expired tags earn no credit. */
public final class TeamPerformanceCheck {
    public static void main(String[] args) {
        var game = new TeamPerformance();
        var lead = UUID.randomUUID(); var ally = UUID.randomUUID(); var red = UUID.randomUUID();
        game.add(lead, "Lead", 0, false, portrait("lucario", "shiny"));
        game.add(ally, "Ally", 0, false, portrait("pikachu", ""));
        game.add(red, "Red", 1, true, portrait("sylveon", ""));
        game.damage(lead, ally, 900, 15);
        game.damage(lead, red, 80, 20); game.damage(ally, red, 20, 24);
        check(game.knockout(lead, red, 25).getString("killer").equals("Lead"));
        game.damage(ally, red, 8, 100); game.damage(lead, red, 40, 261);
        check(game.knockout(null, red, 262).getString("killer").equals("Lead"));
        check(game.knockout(null, red, 264).getString("killer").equals("—"));
        var rows = game.report(0, new int[]{3, 0}).getList("rows", 10);
        for (var tag : rows) {
            var r = (CompoundTag) tag;
            switch (r.getString("name")) {
                case "Lead" -> check(portrait("lucario", "shiny").equals(r.getCompound("pokemon")) && lead.equals(r.getUUID("player")) && !r.getBoolean("bot") && r.getInt("k") == 2 && r.getInt("damage") == 120 && r.getBoolean("mvp"));
                case "Ally" -> check(r.getInt("a") == 1 && r.getInt("taken") == 0 && !r.getBoolean("mvp"));
                case "Red" -> check(portrait("sylveon", "").equals(r.getCompound("pokemon")) && red.equals(r.getUUID("player")) && r.getBoolean("bot") && r.getInt("d") == 3 && r.getInt("taken") == 148 && !r.getBoolean("mvp"));
                default -> throw new AssertionError(r);
            }
        }
        check(rows.size() == 3);
        System.out.println("K/D/A, HP totals, assist expiry, life isolation and MVP passed");
    }
    private static CompoundTag portrait(String species, String aspects) {
        var tag = new CompoundTag();
        tag.putString("species", "cobblemon:" + species);
        tag.putString("aspects", aspects);
        return tag;
    }
    private static void check(boolean value) { if (!value) throw new AssertionError("Team score regression"); }
}
