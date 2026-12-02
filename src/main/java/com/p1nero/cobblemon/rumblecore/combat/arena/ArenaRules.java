package com.p1nero.cobblemon.rumblecore.combat.arena;

import com.johnn.realtimecobblemon.moves.Brawl;
import com.p1nero.misc.custom_instances.api.InstanceApi;
import com.p1nero.misc.custom_instances.instance.InstanceSession;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

public record ArenaRules(boolean hard, boolean skillsOnly) {
    public static final ArenaRules DEFAULT = new ArenaRules(false, false);
    private static final Map<InstanceSession, ArenaRules> ROOMS = new WeakHashMap<>();

    public static ArenaRules read(CompoundTag tag) {
        return new ArenaRules(tag.getBoolean("hardAI"), tag.getBoolean("skillsOnly"));
    }
    public void write(CompoundTag tag) {
        tag.putBoolean("hardAI", hard);
        tag.putBoolean("skillsOnly", skillsOnly);
    }
    public void apply(InstanceSession session) { if (session != null) ROOMS.put(session, this); }
    public static Brawl.Difficulty npcDifficulty(Entity actor, Brawl.Difficulty fallback) {
        ArenaRules rules = configured(actor);
        return rules == null ? fallback : rules.hard ? Brawl.Difficulty.HARD : Brawl.Difficulty.EASY;
    }
    public static ArenaRules of(Entity actor) {
        var rules = configured(actor);
        return rules == null ? DEFAULT : rules;
    }
    private static ArenaRules configured(Entity actor) {
        if (!(actor.level() instanceof ServerLevel level)) return null;
        var session = InstanceApi.find(level).orElse(null);
        return session == null ? null : ROOMS.get(session);
    }
}
