package com.p1nero.cobblemon.rumblecore.combat.arena;

import com.cobblemon.mod.common.api.types.ElementalType;
import com.cobblemon.mod.common.api.moves.Move;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.johnn.realtimecobblemon.Smash;
import com.johnn.realtimecobblemon.TypeChart;
import com.johnn.realtimecobblemon.moves.Anims;
import com.johnn.realtimecobblemon.moves.Fx;
import com.johnn.realtimecobblemon.moves.Fx3D;
import com.johnn.realtimecobblemon.moves.MoveInfo;
import com.johnn.realtimecobblemon.moves.MoveRegistry;
import com.johnn.realtimecobblemon.moves.MoveStyle;
import com.johnn.realtimecobblemon.moves.Pops;
import com.johnn.realtimecobblemon.moves.Sounds;
import com.p1nero.cobblemon.rumblecore.combat.RealtimeAiDamage;
import com.p1nero.cobblemon.rumblecore.combat.RealtimeMoveWindup;
import com.p1nero.cobblemon.rumblecore.combat.RealtimeSignatureMoves;
import com.p1nero.cobblemon.rumblecore.mixin.realtimecobblemon.combat.CinemaMoveAccess;
import com.p1nero.cobblemon.rumblecore.mixin.realtimecobblemon.combat.CinemaSoundAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.stream.StreamSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** RTC's Brawl is locked to player targets; movie actors need the same cast flow for either kind of target. */
final class CinemaAi {
    private static final MoveInfo JAB = MoveInfo.basic("brawljab", "Tackle", "normal", "physical", 8, 100, 35, "normal");

    private record Attack(MoveInfo info, MoveStyle style, double range, Move slot) {}
    private record Cast(Attack move, LivingEntity target, long releaseAt) {}
    private record RangedSetup(Attack move, LivingEntity target, long deadline) {}
    private record Jabs(LivingEntity target, long startedAt) {}
    private record Shot(Attack move, LivingEntity target, Vec3 position, Vec3 velocity, double remaining, int seed) {}

    private final PokemonEntity pokemon;
    private final List<Attack> moves;
    private final List<Shot> shots = new ArrayList<>();
    private Cast cast;
    private Cast meleeImpact;
    private RangedSetup rangedSetup;
    private Jabs jabs;
    private long nextActionAt = -1;
    private final ArenaAiMovement movement;

    private final boolean limitedPp, practiceBot, hard;

    CinemaAi(PokemonEntity pokemon) { this(pokemon, false); }

    CinemaAi(PokemonEntity pokemon, boolean limitedPp) {
        this(pokemon, limitedPp, ArenaRules.of(pokemon).hard());
    }

    CinemaAi(PokemonEntity pokemon, boolean limitedPp, boolean hard) {
        this.pokemon = pokemon;
        this.hard = hard;
        this.practiceBot = limitedPp;
        this.limitedPp = limitedPp && !ArenaRules.of(pokemon).skillsOnly();
        this.movement = ArenaAiMovement.of(pokemon);
        moves = pokemon.getPokemon().getMoveSet().getMoves().stream()
                .map(move -> {
                    var info = RealtimeSignatureMoves.resolve(pokemon.getPokemon(), move, MoveRegistry.info(move));
                    return info.isStatus() || info.power() <= 0 ? null : attack(info, move);
                }).filter(java.util.Objects::nonNull).toList();
    }

    private static Attack attack(MoveInfo info, Move slot) {
        var style = MoveRegistry.style(info);
        return new Attack(info, style, Math.max(2, Math.max(style.range(), style.radius())), slot);
    }

    void tick(ServerLevel level, LivingEntity target, BiPredicate<Entity, Entity> opponents, boolean playerHit) {
        for (var it = shots.listIterator(); it.hasNext();) {
            var next = advance(level, it.next(), opponents, playerHit);
            if (next == null) it.remove(); else it.set(next);
        }

        long now = level.getGameTime();
        if (RealtimeMoveWindup.npcActionBlocked(pokemon) || pokemon.isNoAi()) {
            cancel();
            return;
        }
        if (meleeImpact != null && now >= meleeImpact.releaseAt()) {
            var pending = meleeImpact;
            meleeImpact = null;
            var victim = pending.target();
            if (valid(victim, opponents) && inRange(pending.move(), victim, pokemon.distanceTo(victim)) && pokemon.hasLineOfSight(victim)) {
                var center = victim.getBoundingBox().getCenter();
                Fx3D.withPalette(pokemon, () -> impact(level, pending.move(), victim, center,
                        center.subtract(pokemon.getBoundingBox().getCenter()).normalize(), playerHit));
            }
        }
        if (cast != null) {
            if (!valid(cast.target(), opponents)) { cancel(); return; }
            face(cast.target());
            if (now >= cast.releaseAt()) {
                var released = cast;
                cast = null;
                var slot = released.move().slot();
                if (limitedPp) slot.setCurrentPp(Math.max(0, slot.getCurrentPp() - 1));
                RealtimeMoveWindup.npcReleased(pokemon, now);
                nextActionAt = now + (hard ? 4 : 18);
                Fx3D.withPalette(pokemon, () -> release(level, released, playerHit));
            }
            return;
        }
        if (jabs != null) {
            tickJabs(level, now, opponents, playerHit);
            if (jabs != null) return;
        }
        if (!valid(target, opponents)) {
            cancel();
            return;
        }
        if (meleeImpact != null) return;

        // Stagger the opening so opposing actors do not wind up on the same tick.
        if (nextActionAt < 0) nextActionAt = now + 3 + pokemon.getRandom().nextInt(13);
        var targetBody = body(target);
        face(target);
        double distance = pokemon.distanceTo(target);
        boolean visible = pokemon.hasLineOfSight(target);
        var incoming = ArenaTactics.incoming(pokemon, target);
        if (rangedSetup != null && (rangedSetup.target() != target || !available(rangedSetup.move()))) rangedSetup = null;
        if (movement.dodge(level, pokemon, incoming, now, hard)) return;

        if (rangedSetup != null) {
            var setup = rangedSetup;
            if (movement.backOff(pokemon, target, targetBody, ArenaAiMovement.rangedSpacing(setup.move().style()), now, setup.deadline())) return;
            rangedSetup = null;
            if (visible && inRange(setup.move(), target, distance) && windUp(level, setup.move(), target, now)) return;
        }
        if (visible && now >= nextActionAt && !RealtimeMoveWindup.locked(pokemon)) {
            double jabReach = 1.8 + ArenaAiMovement.widthAllowance(pokemon, targetBody);
            boolean close = distance <= jabReach;
            if (!RealtimeMoveWindup.npcCoolingDown(pokemon, now)) {
                var choices = ArenaTactics.of(pokemon).choices(moves.stream().filter(this::available).toList(),
                        Attack::info, move -> inRange(move, target, distance), now);
                if (!choices.isEmpty() && (!close || ArenaRules.of(pokemon).skillsOnly() || pokemon.getRandom().nextFloat() >= .25F)) {
                    var move = choices.get(pokemon.getRandom().nextInt(choices.size()));
                    long deadline = now + ArenaAiMovement.RANGED_SETUP_TICKS;
                    if (movement.backOff(pokemon, target, targetBody, ArenaAiMovement.rangedSpacing(move.style()), now, deadline)) {
                        rangedSetup = new RangedSetup(move, target, deadline);
                        return;
                    }
                    if (windUp(level, move, target, now)) return;
                }
            }
            if (close && !ArenaRules.of(pokemon).skillsOnly()) {
                jabs = new Jabs(target, now);
                ArenaAiMovement.stop(pokemon);
                Anims.send(pokemon, 1);
                return;
            }
        }
        movement.pursue(pokemon, target, targetBody, visible, now);
    }

    private boolean available(Attack move) {
        return !limitedPp || move.slot().getCurrentPp() > 0;
    }

    private boolean windUp(ServerLevel level, Attack move, LivingEntity target, long now) {
        int ticks = RealtimeMoveWindup.npcMove(pokemon, level, now, move.info());
        if (ticks == 0) return false;
        cast = new Cast(move, target, now + ticks);
        Anims.send(pokemon, 4);
        Fx3D.withPalette(pokemon, () -> Fx3D.chargeTint(pokemon, move.info(), ticks));
        return true;
    }

    private void tickJabs(ServerLevel level, long now, BiPredicate<Entity, Entity> opponents, boolean playerHit) {
        var target = jabs.target();
        long age = now - jabs.startedAt();
        if (age >= 17 || !valid(target, opponents)) {
            jabs = null;
            nextActionAt = now + (hard ? 6 : 20);
            return;
        }
        face(target);
        if (age != 6 && age != 15) return;
        int blow = age == 6 ? 0 : 1;
        var direction = target.position().subtract(pokemon.position()).multiply(1, 0, 1).normalize();
        if (direction.lengthSqr() < .001) direction = pokemon.getLookAngle().multiply(1, 0, 1).normalize();
        var forward = direction;
        var eye = pokemon.getBoundingBox().getCenter().add(0, pokemon.getBbHeight() * .15, 0);
        Fx3D.withPalette(pokemon, () -> {
            if (blow == 0) Fx.strike(pokemon, 0, "physical", "physical_attack", "attack");
            Anims.send(pokemon, 0);
            Fx3D.m1Arc(level, pokemon, eye.add(forward.scale(.4)), forward, (1.2F + pokemon.getBbWidth()) * .9F,
                    blow == 0 ? 20 : 160, false);
            Sounds.play(level, eye, "swing", .7F, 1.05F + blow * .06F);
            if (pokemon.distanceTo(target) <= 1.8 + ArenaAiMovement.widthAllowance(pokemon, body(target))
                    && pokemon.hasLineOfSight(target) && damage(level, JAB, target, playerHit)) {
                var at = target.getBoundingBox().getCenter();
                Fx3D.m1Impact(level, pokemon, at, forward, blow, false);
                Sounds.play(level, at, blow == 0 ? "punch" : "punch2", .9F, 1);
            }
        });
    }

    private void cancel() {
        if (cast != null) RealtimeMoveWindup.npcInterrupted(pokemon);
        ArenaAiMovement.stop(pokemon);
        cast = null;
        meleeImpact = null;
        rangedSetup = null;
        jabs = null;
    }

    private void face(Entity target) { pokemon.getLookControl().setLookAt(target, 30, 30); }

    private boolean valid(LivingEntity target, BiPredicate<Entity, Entity> opponents) {
        return target != null && target.level() == pokemon.level() && target.isAlive() && !target.isSpectator()
                && (!(target instanceof PokemonEntity body) || !body.getPokemon().isFainted())
                && (!(target instanceof ServerPlayer player) || Smash.active(player)) && opponents.test(pokemon, target);
    }

    private boolean inRange(Attack move, LivingEntity target, double distance) {
        return distance <= move.range() + ArenaAiMovement.widthAllowance(pokemon, body(target));
    }

    private Entity body(LivingEntity target) {
        var session = target instanceof ServerPlayer player ? Smash.session(player) : null;
        return session == null ? target : session.pokemon;
    }

    private void release(ServerLevel level, Cast released, boolean playerHit) {
        var move = released.move();
        var target = released.target();
        Vec3 from = pokemon.getBoundingBox().getCenter(), center = target.getBoundingBox().getCenter();
        Vec3 direction = center.subtract(from).normalize();
        Fx.animateMove(pokemon, move.info(), 0);
        Anims.send(pokemon, 5);
        Fx3D.cast(level, move.info(), pokemon.position(), direction, Math.max(0.8F, pokemon.getBbHeight()));
        CinemaSoundAccess.rumble$move(level, move.info(), false, from);
        switch (move.style().shape()) {
            case MELEE -> meleeImpact = new Cast(move, target, level.getGameTime() + RealtimeMoveWindup.MELEE_IMPACT_TICKS);
            case PROJECTILE -> {
                double speed = Math.clamp(move.style().speed(), 0.6, 1.5);
                shots.add(new Shot(move, target, from, direction.scale(speed), move.range() + target.getBbWidth(), pokemon.getRandom().nextInt()));
            }
            case BEAM, STREAM -> {
                Vec3 end = blockEnd(level, from, from.add(direction.scale(move.range())));
                var hitbox = target.getBoundingBox().inflate(.25);
                boolean hits = hitbox.contains(from) || hitbox.clip(from, end).isPresent();
                var span = (hits ? center : end).subtract(from);
                if (!Fx3D.stream(level, move.info(), from, span, move.style().size(), 0))
                    Fx3D.send(level, 3, from, span, move.info().type(), .22F * move.style().size(), 9);
                if (hits) impact(level, move, target, center, direction, playerHit);
            }
            default -> {
                if (inRange(move, target, pokemon.distanceTo(target)) && pokemon.hasLineOfSight(target)) {
                    if (move.style().shape() == MoveStyle.Shape.DASH) {
                        var flat = direction.multiply(1, 0, 1).normalize();
                        pokemon.setDeltaMovement(flat.scale(.8).add(0, .1, 0));
                        pokemon.hurtMarked = true;
                    }
                    impact(level, move, target, center, direction, playerHit);
                }
            }
        }
    }

    private Shot advance(ServerLevel level, Shot shot, BiPredicate<Entity, Entity> opponents, boolean playerHit) {
        var move = shot.move();
        if (!valid(shot.target(), opponents) || shot.remaining() <= 0) return null;
        var next = shot.position().add(shot.velocity().normalize().scale(Math.min(shot.remaining(), shot.velocity().length())));
        var end = blockEnd(level, shot.position(), next);
        var box = shot.target().getBoundingBox().inflate(.15 + move.style().size() * .2);
        var hit = box.contains(shot.position()) ? shot.position() : box.clip(shot.position(), end).orElse(null);
        if (hit != null) {
            Fx3D.withPalette(pokemon, () -> impact(level, move, shot.target(), hit, shot.velocity().normalize(), playerHit));
            return null;
        }
        Fx3D.withPalette(pokemon, () -> {
            if (!Fx3D.head(level, move.info(), end, shot.velocity(), move.style().size(), shot.seed()))
                Fx3D.send(level, 8, end, Vec3.ZERO, move.info().type(), .25F * move.style().size(), 2);
        });
        if (end.equals(next) && shot.target() instanceof PokemonEntity defender)
            ArenaTactics.actorShot(defender, end, shot.velocity(), Math.max(0, shot.remaining() - shot.velocity().length()), .15 + move.style().size() * .2);
        return end.equals(next) ? new Shot(move, shot.target(), end, shot.velocity(), shot.remaining() - shot.velocity().length(), shot.seed()) : null;
    }

    private Vec3 blockEnd(ServerLevel level, Vec3 from, Vec3 to) {
        var block = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, pokemon));
        return block.getType() == HitResult.Type.MISS ? to : block.getLocation();
    }

    private void impact(ServerLevel level, Attack move, LivingEntity target, Vec3 position, Vec3 direction, boolean playerHit) {
        var info = move.info();
        if (!damage(level, info, target, playerHit)) return;
        Fx3D.impact(level, info, position, direction, move.style().size());
        CinemaSoundAccess.rumble$move(level, info, true, position);
    }

    private boolean damage(ServerLevel level, MoveInfo info, LivingEntity target, boolean playerHit) {
        var session = target instanceof ServerPlayer player ? Smash.session(player) : null;
        var body = session != null ? session.pokemon : target instanceof PokemonEntity entity ? entity : null;
        if (body == null || RealtimeMoveWindup.locked(target) || RealtimeMoveWindup.locked(body)) return false;
        // Actors perform their moves from the start, but don't drain one another's HP before a player lands a hit.
        if (session == null && !playerHit) { Anims.send(body, 2); return true; }
        var user = pokemon.getPokemon();
        var userTypes = StreamSupport.stream(user.getTypes().spliterator(), false).map(ElementalType::getName).toList();
        var types = StreamSupport.stream(body.getPokemon().getTypes().spliterator(), false).map(ElementalType::getName).toList();
        boolean basic = RealtimeAiDamage.basic(info);
        float effectiveness = basic ? 1 : TypeChart.multiplier(info.type(), types);
        if (effectiveness == 0) { Pops.word(body, "no_effect", 0xBBBDBB, false); return false; }
        boolean crit = RealtimeAiDamage.critical(info, level.random);
        // Keep supporting actors' pacing, but use the same combat stats and critical rules as Brawl.
        float damage = RealtimeAiDamage.calculate(pokemon, body, target, info.power() * (basic ? 1 : 1.15), !info.isPhysical(),
                !basic && userTypes.contains(info.type()), effectiveness, .85F + level.random.nextFloat() * .15F, crit)
                * (practiceBot || session != null ? .85F : .45F);
        var source = level.damageSources().mobAttack(pokemon);
        if (session != null) {
            if (CinemaMoveAccess.rumble$receive(session, source, damage, info) <= 0) return false;
            Anims.send(body, 2);
        } else {
            float amount = damage * body.getMaxHealth() / Math.max(1, body.getPokemon().getMaxHealth());
            body.invulnerableTime = 0;
            if (!body.hurt(source, amount)) return false;
            Fx.flinch(body, damage / body.getPokemon().getMaxHealth());
        }
        return true;
    }
}
