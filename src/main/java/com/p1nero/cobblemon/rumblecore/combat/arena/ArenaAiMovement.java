package com.p1nero.cobblemon.rumblecore.combat.arena;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.johnn.realtimecobblemon.moves.Anims;
import com.johnn.realtimecobblemon.moves.Fx3D;
import com.johnn.realtimecobblemon.moves.MoveStyle;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.phys.Vec3;

/** Shared arena footwork for Brawl opponents and actors that can also fight other AI. */
public final class ArenaAiMovement {
    private static final Map<PokemonEntity, ArenaAiMovement> STATES = new WeakHashMap<>();
    public static final int RANGED_SETUP_TICKS = 12;
    private static final double PRESSURE_GAP = .9;
    private long nextPathAt, changeSideAt, dodgeReadyAt, dodgingUntil;
    private boolean retreating;
    private int side = 1;
    private int targetId = -1;

    private ArenaAiMovement() {}

    public static ArenaAiMovement of(PokemonEntity pokemon) {
        return STATES.computeIfAbsent(pokemon, ignored -> new ArenaAiMovement());
    }

    public static void stop(PokemonEntity pokemon) {
        pokemon.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        pokemon.getNavigation().stop();
    }

    public static double widthAllowance(PokemonEntity pokemon, Entity targetBody) {
        return (pokemon.getBbWidth() + targetBody.getBbWidth()) * .5;
    }

    public static double rangedSpacing(MoveStyle style) {
        // Point-blank projectiles, beams and charges benefit from a run-up. Self-centered moves do not.
        return switch (style.shape()) {
            case PROJECTILE, BEAM, BOLT, STREAM, STRIKE, RAIN, DASH -> Math.clamp(style.range() * .45, 2.5, 4.0);
            default -> 0;
        };
    }

    private static double gap(PokemonEntity pokemon, Entity target, Entity targetBody) {
        return target.position().subtract(pokemon.position()).horizontalDistance() - widthAllowance(pokemon, targetBody);
    }

    public void pursue(PokemonEntity pokemon, Entity target, Entity targetBody, boolean visible, long now) {
        boolean changed = updateTarget(pokemon, target, false, now);
        if (now < dodgingUntil) return;
        if (visible && gap(pokemon, target, targetBody) <= PRESSURE_GAP && Math.abs(pokemon.getY() - target.getY()) < 1.5) {
            stop(pokemon);
            nextPathAt = now;
            return;
        }
        if (!changed && now < nextPathAt) return;
        nextPathAt = now + 4;
        var toward = direction(pokemon, target);
        var contact = target.position().subtract(toward.scale(widthAllowance(pokemon, targetBody) + .25));
        // Close directly instead of orbiting outside jab range. Flank when terrain blocks the approach.
        if (visible && path(pokemon, contact, 1.42)) return;
        if (!path(pokemon, contact.add(lateral(toward).scale(1.8)), 1.35)) {
            side = -side;
            path(pokemon, target.position(), 1.35);
        }
    }

    /** True while making space before a cast. The caller still checks range and line of sight before windup. */
    public boolean backOff(PokemonEntity pokemon, Entity target, Entity targetBody, double spacing, long now, long deadline) {
        double missing = spacing - gap(pokemon, target, targetBody);
        if (spacing <= 0 || missing <= .15 || now >= deadline) return false;
        boolean changed = updateTarget(pokemon, target, true, now);
        if (now < dodgingUntil || !changed && now < nextPathAt) return true;
        nextPathAt = now + 4;

        var toward = direction(pokemon, target);
        if (changed) {
            stop(pokemon);
            // Get off the old pursuit line immediately instead of waiting on the brain's next path update.
            if (openingBackstep(pokemon, toward.reverse(), missing)) return true;
        }
        var away = toward.scale(-Math.min(4.5, missing + .4));
        var base = pokemon.position().add(away);
        var flank = lateral(toward).scale(1.6);
        if (retreatPath(pokemon, base, 1.48) || retreatPath(pokemon, base.add(flank), 1.42)) return true;
        side = -side;
        return retreatPath(pokemon, base.subtract(flank), 1.42)
                || retreatPath(pokemon, pokemon.position().add(flank.scale(-1.5)), 1.42);
    }

    private boolean updateTarget(PokemonEntity pokemon, Entity target, boolean retreat, long now) {
        boolean changed = targetId != target.getId() || retreating != retreat;
        retreating = retreat;
        if (targetId != target.getId()) {
            targetId = target.getId();
            side = pokemon.getRandom().nextBoolean() ? 1 : -1;
            changeSideAt = now + 20;
        } else if (now >= changeSideAt) {
            if (pokemon.getRandom().nextBoolean()) side = -side;
            changeSideAt = now + 22 + pokemon.getRandom().nextInt(24);
        }
        return changed;
    }

    private Vec3 lateral(Vec3 toward) {
        return new Vec3(-toward.z, 0, toward.x).scale(side);
    }

    public boolean dodge(ServerLevel level, PokemonEntity pokemon, Vec3 incoming, long now, boolean hard) {
        if (now < dodgingUntil) return true;
        if (incoming == null || now < dodgeReadyAt || !pokemon.onGround()) return false;
        dodgeReadyAt = now + 8;
        if (pokemon.getRandom().nextFloat() >= (hard ? .58F : .24F)) return false;

        var toward = incoming.multiply(1, 0, 1).normalize();
        if (toward.lengthSqr() < .01) return false;
        var step = lateral(toward).scale(.85);
        if (!level.noCollision(pokemon, pokemon.getBoundingBox().move(step))) step = step.reverse();
        if (!level.noCollision(pokemon, pokemon.getBoundingBox().move(step))) return false;
        stop(pokemon);
        pokemon.setDeltaMovement(step.add(0, .26, 0));
        pokemon.hurtMarked = true;
        dodgingUntil = now + 7;
        dodgeReadyAt = now + (hard ? 27 : 46) + pokemon.getRandom().nextInt(16);
        Anims.send(pokemon, 0);
        Fx3D.dust(level, pokemon.position(), .5F);
        return true;
    }

    private static Vec3 direction(PokemonEntity pokemon, Entity target) {
        var towards = target.position().subtract(pokemon.position()).multiply(1, 0, 1);
        return (towards.lengthSqr() < .001 ? pokemon.getLookAngle().multiply(1, 0, 1) : towards).normalize();
    }

    private static boolean openingBackstep(PokemonEntity pokemon, Vec3 away, double missing) {
        if (!pokemon.onGround() || missing < .6 || away.lengthSqr() < .001) return false;
        var level = pokemon.level();
        var step = away.scale(Math.min(1.2, missing));
        var box = pokemon.getBoundingBox();
        var end = box.move(step);
        if (!level.getWorldBorder().isWithinBounds(end) || !level.noCollision(pokemon, box.expandTowards(step))
                || !level.getBlockCollisions(pokemon, end.move(0, -.18, 0)).iterator().hasNext()) return false;
        pokemon.setDeltaMovement(away.scale(.56).add(0, .05, 0));
        pokemon.hurtMarked = true;
        return true;
    }

    private static boolean retreatPath(PokemonEntity pokemon, Vec3 goal, double speed) {
        var navigation = pokemon.getNavigation();
        // A partial path ending at the wall can report success. Try the other lanes in that case.
        var path = navigation.createPath(BlockPos.containing(goal), 0);
        if (path == null || !path.canReach() || !navigation.moveTo(path, speed)) return false;
        pokemon.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(goal, (float) speed, 0));
        return true;
    }

    private static boolean path(PokemonEntity pokemon, Vec3 goal, double speed) {
        // Cobblemon's brain and the vanilla navigator must agree on the same destination.
        if (!pokemon.getNavigation().moveTo(goal.x, goal.y, goal.z, speed)) return false;
        pokemon.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(goal, (float) speed, 0));
        return true;
    }
}
