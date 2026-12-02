package com.p1nero.cobblemon.rumblecore.combat.arena;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.johnn.realtimecobblemon.Smash;
import com.p1nero.cobblemon.rumblecore.mixin.realtimecobblemon.combat.ArenaProjectiles;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import com.johnn.realtimecobblemon.moves.MoveInfo;
import com.johnn.realtimecobblemon.moves.MoveRegistry;
import com.johnn.realtimecobblemon.moves.MoveStyle;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;

/** Choose a range before choosing a move. Bound pursuit so a kiting opponent cannot starve ranged casts. */
public final class ArenaTactics {
    private static final Map<PokemonEntity, ArenaTactics> STATES = new WeakHashMap<>();
    private static final Map<Entity, Long> CONTACT = new WeakHashMap<>();
    private record Incoming(Vec3 velocity, long until) {}
    private static final Map<Entity, Incoming> ACTOR_SHOTS = new WeakHashMap<>();
    private final Map<String, Long> lastUse = new java.util.HashMap<>();
    private long sequence;
    private boolean lastRanged;
    private long approachUntil;

    public static ArenaTactics of(PokemonEntity pokemon) { return STATES.computeIfAbsent(pokemon, k -> new ArenaTactics()); }

    public void released(MoveInfo move) {
        lastUse.put(move.id(), ++sequence);
        lastRanged = ranged(move);
        approachUntil = 0;
    }
    public static void contactReleased(Entity caster, MoveInfo move) {
        if (!move.isStatus() && (!ranged(move) || MoveRegistry.style(move).shape() == MoveStyle.Shape.DASH))
            CONTACT.put(caster, caster.level().getGameTime() + 3);
    }
    // Forecast the next three flight ticks up to the first wall, rather than reading a player's windup.
    private static boolean crosses(PokemonEntity defender, Vec3 from, Vec3 travel, double radius) {
        var box = defender.getBoundingBox().inflate(radius);
        var end = from.add(travel);
        if (!box.contains(from) && box.clip(from, end).isEmpty()) return false;
        var block = defender.level().clip(new ClipContext(from, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, defender));
        return block.getType() == HitResult.Type.MISS || box.contains(from) || box.clip(from, block.getLocation()).isPresent();
    }

    static void actorShot(PokemonEntity defender, Vec3 from, Vec3 velocity, double remaining, double radius) {
        if (crosses(defender, from, velocity.normalize().scale(Math.min(remaining, velocity.length() * 3)), radius))
            ACTOR_SHOTS.put(defender, new Incoming(velocity, defender.level().getGameTime() + 1));
    }

    public static Vec3 incoming(PokemonEntity defender, Entity opponent) {
        long now = defender.level().getGameTime();
        var shot = ACTOR_SHOTS.get(defender);
        if (shot != null && shot.until >= now) return shot.velocity;
        for (var ball : ArenaProjectiles.rumble$liveShots()) {
            var owner = ball.owner();
            if (owner == null || owner.level() != defender.level() || !ball.alive()
                    || !crosses(defender, ball.pos(), ball.vel().scale(3), Math.min(1.5, ball.size()))) continue;
            var session = owner instanceof net.minecraft.server.level.ServerPlayer p ? Smash.session(p) : Smash.sessionOf(owner);
            if (session != null && Boolean.TRUE.equals(ArenaMatch.canHit(session, defender))) return ball.vel();
        }
        if (CONTACT.getOrDefault(opponent, -1L) < now || !defender.hasLineOfSight(opponent)) return null;
        var offset = defender.position().subtract(opponent.position());
        return offset.length() < 4 + (defender.getBbWidth() + opponent.getBbWidth()) * .5 ? offset : null;
    }
    private static boolean ranged(MoveInfo move) { return ArenaAiMovement.rangedSpacing(MoveRegistry.style(move)) > 0; }

    public <T> List<T> choices(List<T> usable, Function<T, MoveInfo> info, Predicate<T> reachable, long now) {
        var inRange = usable.stream().filter(reachable).toList();
        if (lastUse.isEmpty()) return inRange;
        var alternate = inRange.stream().filter(p -> ranged(info.apply(p)) != lastRanged).toList();
        if (!alternate.isEmpty()) return leastRecentlyUsed(alternate, info);
        if (lastRanged && usable.stream().anyMatch(p -> !ranged(info.apply(p)))) {
            if (approachUntil == 0) approachUntil = now + 30;
            if (now < approachUntil) return List.of();
        }
        return leastRecentlyUsed(inRange, info);
    }

    // Alternating ranges alone can still repeat the same two moves forever. Rotate within each range too.
    private <T> List<T> leastRecentlyUsed(List<T> candidates, Function<T, MoveInfo> info) {
        if (candidates.size() < 2) return candidates;
        long oldest = candidates.stream().mapToLong(p -> lastUse.getOrDefault(info.apply(p).id(), 0L)).min().orElse(0);
        return candidates.stream().filter(p -> lastUse.getOrDefault(info.apply(p).id(), 0L) == oldest).toList();
    }
}
