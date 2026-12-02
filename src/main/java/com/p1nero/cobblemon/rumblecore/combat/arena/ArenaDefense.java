package com.p1nero.cobblemon.rumblecore.combat.arena;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.johnn.realtimecobblemon.Smash;
import com.johnn.realtimecobblemon.moves.Anims;
import com.johnn.realtimecobblemon.moves.Fx3D;
import com.johnn.realtimecobblemon.moves.Sounds;
import com.p1nero.cobblemon.rumblecore.combat.RealtimeMoveWindup;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** React to released contact attacks and approaching live projectiles. */
public final class ArenaDefense {
    private static final Map<PokemonEntity, Reaction> REACTIONS = new WeakHashMap<>();
    private static final ThreadLocal<LivingEntity> CHIP_RECEIVER = new ThreadLocal<>();

    private ArenaDefense() {}

    /** Keep a held guard through successive chip hits, including vanilla hurt() knockback. */
    public static boolean applyGuardChip(LivingEntity target, BooleanSupplier damage) {
        var previous = CHIP_RECEIVER.get();
        CHIP_RECEIVER.set(target);
        try {
            return damage.getAsBoolean();
        } finally {
            if (previous == null) CHIP_RECEIVER.remove();
            else CHIP_RECEIVER.set(previous);
        }
    }

    public static boolean receivingGuardChip(LivingEntity target) { return CHIP_RECEIVER.get() == target; }

    public static boolean react(PokemonEntity foe, Smash.Session attacker, ServerLevel level) {
        int tier = ArenaMatch.defenseTier(foe);
        if (tier == 0) return false;
        long now = level.getGameTime();
        var state = REACTIONS.computeIfAbsent(foe, ignored -> new Reaction());
        if (now < state.activeUntil) return true;
        if (now < state.readyAt) return false;
        Vec3 towardsFoe = ArenaTactics.incoming(foe, attacker.player);
        if (towardsFoe == null) return false;
        state.readyAt = now + 9;
        state.attacker = attacker.player.getUUID();
        if (foe.getRandom().nextFloat() >= (tier == 2 ? .55f : .30f)) return false;
        state.readyAt = now + (tier == 2 ? 46 : 64);
        boolean dodge = foe.onGround() && foe.getRandom().nextFloat() < .85f;
        if (dodge) {
            Vec3 sideways = new Vec3(-towardsFoe.z, 0, towardsFoe.x).normalize().scale(.85);
            if (foe.getRandom().nextBoolean()) sideways = sideways.reverse();
            if (!clear(level, foe, sideways)) sideways = sideways.reverse();
            if (clear(level, foe, sideways)) {
                ArenaAiMovement.stop(foe);
                state.activeUntil = now + 7;
                state.guard = false;
                foe.setDeltaMovement(sideways.x, .10, sideways.z);
                foe.hurtMarked = true;
                Anims.send(foe, 0);
                Fx3D.dust(level, foe.position(), .5f);
                Sounds.play(level, foe.position(), "whoosh", .8f, 1.2f);
                return true;
            }
        }
        // A missed dodge opportunity should not almost always become a guard on a skill cast.
        if (foe.getRandom().nextFloat() >= .10f) return false;
        ArenaAiMovement.stop(foe);
        state.activeUntil = now + 6;
        state.guard = true;
        foe.setDeltaMovement(0, foe.getDeltaMovement().y, 0);
        Vec3 center = foe.getBoundingBox().getCenter();
        float radius = Math.max(foe.getBbWidth(), foe.getBbHeight()) * .75f + .35f;
        Fx3D.send(level, 40, center, Vec3.ZERO, 0, 0, radius, Math.max(6, (int) (state.activeUntil - now)), foe.getId());
        Fx3D.send(level, 42, center, Vec3.ZERO, 0, 0, radius, 6, foe.getId());
        Sounds.play(level, foe.position(), "shield_hit", .45f, .85f);
        return true;
    }

    private static boolean clear(ServerLevel level, PokemonEntity foe, Vec3 delta) {
        var box = foe.getBoundingBox().move(delta.scale(2));
        return level.getWorldBorder().isWithinBounds(box) && level.noCollision(foe, box);
    }

    public static boolean blocksReaction(LivingEntity target, Smash.Session attacker) {
        return target instanceof PokemonEntity pokemon && guards(pokemon, attacker)
                && ArenaMatch.group(attacker.player) == ArenaMatch.group(pokemon);
    }

    private static boolean guards(PokemonEntity foe, Smash.Session attacker) {
        var state = REACTIONS.get(foe);
        if (state == null || !state.guard || foe.level().getGameTime() >= state.activeUntil
                || !attacker.player.getUUID().equals(state.attacker) || ArenaMatch.defenseTier(foe) == 0) return false;
        return !RealtimeMoveWindup.npcActionBlocked(foe);
    }

    private static final class Reaction {
        UUID attacker;
        long activeUntil, readyAt;
        boolean guard;
    }
}
