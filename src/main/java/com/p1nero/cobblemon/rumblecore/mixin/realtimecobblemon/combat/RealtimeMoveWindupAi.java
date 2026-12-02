package com.p1nero.cobblemon.rumblecore.mixin.realtimecobblemon.combat;

import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaRules;
import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaTactics;
import com.cobblemon.mod.common.api.moves.Move;
import com.cobblemon.mod.common.entity.ai.OmniPathNavigation;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.johnn.realtimecobblemon.Smash;
import com.johnn.realtimecobblemon.moves.Brawl;
import com.johnn.realtimecobblemon.moves.MoveInfo;
import com.johnn.realtimecobblemon.moves.MoveStyle;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.p1nero.cobblemon.rumblecore.combat.RealtimeMoveWindup;
import com.p1nero.cobblemon.rumblecore.combat.RealtimeSignatureMoves;
import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaAiMovement;
import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaMatch;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Brawl.class, remap = false)
abstract class RealtimeMoveWindupAi {
    @Unique private static final Map<Object, Boolean> rumble$meleePicks = new WeakHashMap<>();
    @Unique private static final Map<Object, RangedSetup> rumble$rangedSetups = new WeakHashMap<>();

    private record RangedSetup(Object pick, Operation<Void> startMove, int playerId, int bodyId, long deadline) {
        public boolean matches(Smash.Session target) {
            return playerId == target.player.getId() && bodyId == target.pokemon.getId();
        }
    }

    @WrapOperation(method = "land(Lcom/johnn/realtimecobblemon/moves/Brawl$Foe;Lcom/johnn/realtimecobblemon/Smash$Session;"
            + "Lnet/minecraft/server/level/ServerLevel;Lcom/johnn/realtimecobblemon/moves/MoveInfo;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;ZF)F",
            at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/MoveEngine;receive(Lcom/johnn/realtimecobblemon/Smash$Session;Lnet/minecraft/world/damagesource/DamageSource;FLcom/johnn/realtimecobblemon/moves/MoveInfo;)F"))
    private static float rumble$scaleLegendaryDamage(Smash.Session defender, DamageSource source, float damage,
                                                     MoveInfo move, Operation<Float> original) {
        if (source.getEntity() instanceof PokemonEntity attacker && ArenaMatch.isLegendaryFoe(attacker)) damage *= 1.5F;
        return original.call(defender, source, damage, move);
    }

    @WrapOperation(method = "picks", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/MoveRegistry;info(Lcom/cobblemon/mod/common/api/moves/Move;)Lcom/johnn/realtimecobblemon/moves/MoveInfo;"))
    private static MoveInfo rumble$heldItemMove(Move move, Operation<MoveInfo> original, PokemonEntity pokemon) {
        return RealtimeSignatureMoves.resolve(pokemon.getPokemon(), move, original.call(move));
    }

    // Use Brawl's interruption branch for the entire recovery animation and all incapacitating conditions.
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/Conditions;stunned(Lnet/minecraft/world/entity/Entity;)Z"))
    private static boolean rumble$checkAiControl(Entity entity, Operation<Boolean> original, @Coerce Object foe) {
        if (!(entity instanceof PokemonEntity pokemon)) return original.call(entity);
        if (!RealtimeMoveWindup.npcActionBlocked(pokemon)) return false;
        rumble$interrupt(pokemon, foe);
        return true;
    }

    // Brawl handles a clash before testing stun, so it must also clear the shared windup lock.
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/Clash;locked(Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private static boolean rumble$interruptForClash(LivingEntity entity, Operation<Boolean> original, @Coerce Object foe) {
        boolean clashing = original.call(entity);
        if (clashing && entity instanceof PokemonEntity pokemon) rumble$interrupt(pokemon, foe);
        return clashing;
    }

    @Unique
    private static void rumble$interrupt(PokemonEntity pokemon, Object foe) {
        rumble$rangedSetups.remove(foe);
        RealtimeMoveWindup.npcInterrupted(pokemon);
        ArenaAiMovement.stop(pokemon);
    }

    // RTC 1.0.3alpha.1: Brawl calculates its own action timing and move choice. Replace only idle footwork in arenas.
    @Inject(method = "walk", at = @At("HEAD"), cancellable = true)
    private static void rumble$arenaFootwork(@Coerce Object foe, Smash.Session target, double distance, long now, CallbackInfo ci) {
        var pokemon = ((BrawlFoeAccess) foe).rumble$mon();
        if (!(pokemon.level() instanceof ServerLevel level) || !ArenaMatch.isArena(level)) return;
        var setup = rumble$rangedSetups.get(foe);
        if (setup == null || !setup.matches(target)) {
            rumble$rangedSetups.remove(foe);
            ArenaAiMovement.of(pokemon).pursue(pokemon, target.player, target.pokemon, pokemon.hasLineOfSight(target.player), now);
        }
        ci.cancel();
    }

    @Inject(method = "decide", at = @At("HEAD"), cancellable = true)
    private static void rumble$continueArenaSetup(@Coerce Object foe, Smash.Session target, ServerLevel level,
            double distance, long now, CallbackInfo ci) {
        if (!ArenaMatch.isArena(level)) return;
        var pokemon = ((BrawlFoeAccess) foe).rumble$mon();
        var movement = ArenaAiMovement.of(pokemon);
        boolean visible = pokemon.hasLineOfSight(target.player);
        if (movement.dodge(level, pokemon,
                ArenaMatch.defenseTier(pokemon) == 0 ? ArenaTactics.incoming(pokemon, target.player) : null, now, ArenaRules.of(pokemon).hard())) {
            ci.cancel();
            return;
        }
        var setup = rumble$rangedSetups.get(foe);
        if (setup != null) {
            var style = ((BrawlPickAccess) setup.pick()).rumble$style();
            if (movement.backOff(pokemon, target.player, target.pokemon, rumble$rangedSpacing(pokemon, target, style), now, setup.deadline())) {
                ci.cancel();
                return;
            }
            rumble$rangedSetups.remove(foe);
            if (visible && rumble$canReach(pokemon, target, style, distance)) {
                setup.startMove().call(foe, target, level, now, setup.pick());
                ci.cancel();
                return;
            }
        }
        if (!visible) ci.cancel();
    }

    // RTC 1.0.3alpha.1: both the guarding branch and normal move choice dispatch through startMove.
    // Save that dispatch so backing away cannot reroll the selected move. Windup starts only on dispatch.
    @WrapOperation(method = "decide", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/Brawl;startMove(Lcom/johnn/realtimecobblemon/moves/Brawl$Foe;Lcom/johnn/realtimecobblemon/Smash$Session;Lnet/minecraft/server/level/ServerLevel;JLcom/johnn/realtimecobblemon/moves/Brawl$Pick;)V"), require = 2)
    private static void rumble$prepareArenaMove(@Coerce Object foe, Smash.Session target, ServerLevel level,
            long now, @Coerce Object pick, Operation<Void> startMove) {
        if (ArenaMatch.isArena(level)) {
            var pokemon = ((BrawlFoeAccess) foe).rumble$mon();
            var style = ((BrawlPickAccess) pick).rumble$style();
            long deadline = now + ArenaAiMovement.RANGED_SETUP_TICKS;
            if (ArenaAiMovement.of(pokemon).backOff(pokemon, target.player, target.pokemon,
                    rumble$rangedSpacing(pokemon, target, style), now, deadline)) {
                rumble$rangedSetups.put(foe, new RangedSetup(pick, startMove, target.player.getId(), target.pokemon.getId(), deadline));
                return;
            }
        }
        startMove.call(foe, target, level, now, pick);
    }

    @Unique
    private static double rumble$rangedSpacing(PokemonEntity pokemon, Smash.Session target, MoveStyle style) {
        double spacing = ArenaAiMovement.rangedSpacing(style);
        // Brawl's native dash selection is limited to 8 center-to-center blocks.
        return style.shape() == MoveStyle.Shape.DASH
                ? Math.min(spacing, 7.5 - ArenaAiMovement.widthAllowance(pokemon, target.pokemon)) : spacing;
    }

    // Both native close attacks stop the navigator. Clear the brain's destination as well.
    @WrapOperation(method = "decide", at = @At(value = "INVOKE", target =
            "Lcom/cobblemon/mod/common/entity/ai/OmniPathNavigation;stop()V"), require = 2)
    private static void rumble$holdCloseAttack(OmniPathNavigation navigation, Operation<Void> stop, @Coerce Object foe,
            Smash.Session target, ServerLevel level) {
        if (ArenaMatch.isArena(level)) ArenaAiMovement.stop(((BrawlFoeAccess) foe).rumble$mon());
        else stop.call(navigation);
    }

    // Keep native combos and anti-guard attacks. Shorten their idle pause independently of skill cooldown.
    @Inject(method = "finish", at = @At("RETURN"))
    private static void rumble$resumeArenaPressure(@Coerce Object foe, long now, CallbackInfo ci) {
        var state = (BrawlFoeAccess) foe;
        if (state.rumble$mon().level() instanceof ServerLevel level && ArenaMatch.isArena(level)) {
            state.rumble$nextAct(ArenaRules.of(state.rumble$mon()).hard() ? now + 7 : now + 22);
        }
    }

    @WrapOperation(method = "decide", at = @At(value = "FIELD", target =
            "Lcom/johnn/realtimecobblemon/moves/Brawl$Foe;moves:Ljava/util/List;", opcode = Opcodes.GETFIELD), require = 2)
    private static List<?> rumble$hideCoolingDownMoves(@Coerce Object foe, Operation<List<?>> original, @Coerce Object sameFoe,
                                                         Smash.Session target, ServerLevel level, double distance, long now) {
        var access = (BrawlFoeAccess) foe;
        var pokemon = access.rumble$mon();
        if (RealtimeMoveWindup.npcCoolingDown(pokemon, pokemon.level().getGameTime())) return List.of();
        var moves = original.call(foe);
        if (!ArenaMatch.isArena(level)) return moves;
        var types = java.util.stream.StreamSupport.stream(target.pokemon.getPokemon().getTypes().spliterator(), false)
                .map(com.cobblemon.mod.common.api.types.ElementalType::getName).toList();
        var usable = moves.stream().filter(pick -> com.johnn.realtimecobblemon.TypeChart.multiplier(((BrawlPickAccess) pick).rumble$move().type(), types) > 0).toList();
        return ArenaTactics.of(pokemon).choices(usable, pick -> ((BrawlPickAccess) pick).rumble$move(),
                pick -> rumble$canReach(pokemon, target, ((BrawlPickAccess) pick).rumble$style(), distance), now);
    }

    // In skills-only rooms skip RTC's close jab/guard-break branch and its leap-into-jabs branch.
    @ModifyExpressionValue(method = "decide", at = @At(value = "INVOKE", target = "Lcom/johnn/realtimecobblemon/moves/Brawl;reach(Lcom/johnn/realtimecobblemon/moves/Brawl$Foe;Lcom/johnn/realtimecobblemon/Smash$Session;)D"))
    private static double rumble$basicReach(double reach, @Coerce Object foe) {
        return ArenaRules.of(((BrawlFoeAccess) foe).rumble$mon()).skillsOnly() ? -2 : reach;
    }
    @ModifyExpressionValue(method = "decide", at = @At(value = "FIELD", target = "Lcom/johnn/realtimecobblemon/moves/Brawl$Foe;ranged:Z"))
    private static boolean rumble$skipLeap(boolean ranged, @Coerce Object foe) {
        return ranged || ArenaRules.of(((BrawlFoeAccess) foe).rumble$mon()).skillsOnly();
    }

    @Unique
    private static boolean rumble$canReach(PokemonEntity pokemon, Smash.Session target, MoveStyle style, double distance) {
        double widths = ArenaAiMovement.widthAllowance(pokemon, target.pokemon);
        return switch (style.shape()) {
            case MELEE -> distance <= Math.min(8, 2.3 + widths);
            case DASH -> distance <= 8;
            case SHOCKWAVE, EXPLODE -> distance <= Math.max(3, style.radius());
            case PROJECTILE, BEAM, BOLT, STREAM -> distance <= style.range();
            case STRIKE, RAIN -> distance <= Math.max(8, style.range());
            default -> true;
        };
    }

    @Inject(method = "startMove", at = @At("HEAD"), cancellable = true)
    private static void rumble$warnBeforeAiMove(@Coerce Object foe, Smash.Session target,
            ServerLevel level, long now, @Coerce Object pick, CallbackInfo ci,
            @Share("windupTicks") LocalIntRef windupTicks) {
        var pokemon = ((BrawlFoeAccess) foe).rumble$mon();
        var move = ((BrawlPickAccess) pick).rumble$move();
        int ticks = RealtimeMoveWindup.npcMove(pokemon, level, now, move);
        if (ticks == 0) ci.cancel();
        else {
            windupTicks.set(ticks);
            rumble$meleePicks.put(foe, RealtimeMoveWindup.isMelee(move));
        }
    }

    @ModifyExpressionValue(method = "startMove", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;clamp(III)I"))
    private static int rumble$useWarningDuration(int original, @Share("windupTicks") LocalIntRef windupTicks) {
        return windupTicks.get();
    }

    // The first read is AI tracking during the windup. The second actually launches the attack.
    @ModifyExpressionValue(method = "move", at = @At(value = "FIELD", ordinal = 1, target =
            "Lcom/johnn/realtimecobblemon/moves/Brawl$Foe;seen:Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 rumble$aimAtRelease(Vec3 tracked, @Coerce Object foe, Smash.Session target) {
        return target.player.getBoundingBox().getCenter();
    }

    // RTC 1.0.3alpha.1: the first landed read gates contact damage and the follow-up push.
    @ModifyExpressionValue(method = "move", at = @At(value = "FIELD", ordinal = 0, target =
            "Lcom/johnn/realtimecobblemon/moves/Brawl$Foe;landed:Z"))
    private static boolean rumble$waitForMeleeImpact(boolean landed, @Coerce Object foe, Smash.Session target,
                                                     ServerLevel level, long now) {
        var state = (BrawlFoeAccess) foe;
        return landed || Boolean.TRUE.equals(rumble$meleePicks.get(foe))
                && (now - state.rumble$actAt() < state.rumble$windup() + RealtimeMoveWindup.MELEE_IMPACT_TICKS
                    || !state.rumble$mon().hasLineOfSight(target.player));
    }

    @Inject(method = "move", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/Fx;animateMove(Lcom/cobblemon/mod/common/entity/pokemon/PokemonEntity;Lcom/johnn/realtimecobblemon/moves/MoveInfo;I)V"))
    private static void rumble$startCooldownOnRelease(CallbackInfo ci, @Local PokemonEntity pokemon) {
        RealtimeMoveWindup.npcReleased(pokemon, pokemon.level().getGameTime());
    }
}
