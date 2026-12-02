package com.p1nero.cobblemon.rumblecore.mixin.realtimecobblemon.combat;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.johnn.realtimecobblemon.Smash;
import com.johnn.realtimecobblemon.moves.Anims;
import com.johnn.realtimecobblemon.moves.Combo;
import com.johnn.realtimecobblemon.moves.Fighting;
import com.johnn.realtimecobblemon.moves.Fx3D;
import com.johnn.realtimecobblemon.moves.MoveEngine;
import com.johnn.realtimecobblemon.moves.Pops;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalFloatRef;
import com.p1nero.cobblemon.rumblecore.combat.RealtimeKnockout;
import com.p1nero.cobblemon.rumblecore.prologue.PrologueTraining;
import com.p1nero.cobblemon.rumblecore.combat.RealtimeMoveWindup;
import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaDefense;
import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaTenacity;
import com.p1nero.cobblemon.rumblecore.combat.arena.RealtimeProtection;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MoveEngine.class, remap = false)
abstract class RealtimeHitReactions {
    private static final String DEAL = "deal(Lcom/johnn/realtimecobblemon/Smash$Session;Lnet/minecraft/world/entity/LivingEntity;F)F";

    // RTC 1.0.3alpha.1 sends the flinch before checking parry. Pokémon get it only on accepted damage.
    @WrapOperation(method = DEAL, at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/Anims;send(Lnet/minecraft/world/entity/Entity;I)V"))
    private static void rumble$waitForDamage(Entity target, int animation, Operation<Void> original) {
        if (!(target instanceof PokemonEntity)) original.call(target, animation);
    }

    // RTC also sends a separate Cobblemon recoil clip before hurt().
    @WrapOperation(method = DEAL, at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/Fx;flinch(Lcom/cobblemon/mod/common/entity/pokemon/PokemonEntity;F)V"))
    private static void rumble$skipGuardRecoil(PokemonEntity target, float fraction, Operation<Void> original,
            @Local(argsOnly = true) Smash.Session attacker) {
        if (!ArenaDefense.blocksReaction(target, attacker)) original.call(target, fraction);
    }

    @WrapOperation(method = DEAL, at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/entity/LivingEntity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private static boolean rumble$trackAcceptedDamage(LivingEntity target, DamageSource source, float amount,
            Operation<Boolean> original, @Local(argsOnly = true) Smash.Session attacker,
            @Share("rejected") LocalBooleanRef rejected, @Share("chip") LocalFloatRef chip) {
        boolean guarded = ArenaDefense.blocksReaction(target, attacker);
        float before = target.getHealth();
        boolean hit = guarded ? ArenaDefense.applyGuardChip(target, () -> original.call(target, source, amount))
                : original.call(target, source, amount);
        rejected.set(!hit);
        if (hit && target instanceof PokemonEntity pokemon) {
            if (guarded) {
                chip.set((before - pokemon.getHealth()) * pokemon.getPokemon().getMaxHealth() / pokemon.getMaxHealth());
            } else Anims.send(target, 2);
        }
        return hit;
    }

    @ModifyReturnValue(method = DEAL, at = @At("RETURN"))
    private static float rumble$reportAcceptedDamage(float damage, @Share("rejected") LocalBooleanRef rejected,
            @Share("chip") LocalFloatRef chip) {
        if (rejected.get()) return 0;
        return chip.get() > 0 ? Math.min(damage, chip.get()) : damage;
    }

    @WrapOperation(method = "hit", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/MoveEngine;deal(Lcom/johnn/realtimecobblemon/moves/MoveEngine$Cast;Lnet/minecraft/world/entity/LivingEntity;F)F"))
    private static float rumble$captureMoveDamage(@Coerce Object cast, LivingEntity target, float damage,
            Operation<Float> original, @Local Smash.Session attacker, @Share("dealt") LocalFloatRef result,
            @Share("guarded") LocalBooleanRef guarded) {
        guarded.set(ArenaDefense.blocksReaction(target, attacker));
        float dealt = original.call(cast, target, damage);
        result.set(dealt);
        return dealt;
    }

    // Positive guard chip contributes to the damage meter, then stops before any on-hit reactions.
    @Inject(method = "hit", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target =
            "Lcom/johnn/realtimecobblemon/moves/ZMoves;dealt(Lcom/johnn/realtimecobblemon/Smash$Session;Lnet/minecraft/world/entity/LivingEntity;F)V"), cancellable = true)
    private static void rumble$endGuardedMoveHit(CallbackInfo ci, @Local(argsOnly = true) LivingEntity target,
            @Share("dealt") LocalFloatRef result, @Share("guarded") LocalBooleanRef guarded) {
        if (guarded.get()) {
            Pops.damage(target, result.get(), 1, false);
            ci.cancel();
        }
    }

    @Inject(method = "hit", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/Pops;damage(Lnet/minecraft/world/entity/Entity;FFZ)V"), cancellable = true)
    private static void rumble$skipRejectedMoveHit(CallbackInfo ci, @Share("dealt") LocalFloatRef result) {
        if (result.get() <= 0) ci.cancel();
    }
}

@Mixin(value = Combo.class, remap = false)
abstract class RealtimeComboHitReactions {
    @WrapOperation(method = "strike", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/MoveEngine;deal(Lcom/johnn/realtimecobblemon/Smash$Session;Lnet/minecraft/world/entity/LivingEntity;F)F"))
    private static float rumble$captureComboDamage(Smash.Session attacker, LivingEntity target, float damage,
            Operation<Float> original, @Share("dealt") LocalFloatRef result, @Share("guarded") LocalBooleanRef guarded) {
        guarded.set(ArenaDefense.blocksReaction(target, attacker));
        float dealt = original.call(attacker, target, damage);
        result.set(dealt);
        return dealt;
    }

    // Combo.strike discards deal's return value, then schedules the launcher four ticks later.
    @Inject(method = "strike", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/Pops;damage(Lnet/minecraft/world/entity/Entity;FFZ)V"), cancellable = true)
    private static void rumble$skipRejectedComboHit(Smash.Session attacker, LivingEntity target, int step, boolean finisher, CallbackInfo ci,
            @Share("dealt") LocalFloatRef result, @Share("guarded") LocalBooleanRef guarded) {
        if (result.get() <= 0) PrologueTraining.practiceContact(attacker, target);
        if (guarded.get() && result.get() > 0) Pops.damage(target, result.get(), 1, false);
        if (guarded.get() || result.get() <= 0) ci.cancel();
    }
}

@Mixin(value = Fighting.class, remap = false)
abstract class RealtimeHeavyHitReactions {
    // Heavy uses the same damage API, then applies its own stun and knockback.
    @WrapOperation(method = "fireHeavy", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/MoveEngine;deal(Lcom/johnn/realtimecobblemon/Smash$Session;Lnet/minecraft/world/entity/LivingEntity;F)F"))
    private static float rumble$checkHeavyGuard(Smash.Session attacker, LivingEntity target, float damage,
            Operation<Float> original, @Share("guarded") LocalBooleanRef guarded) {
        guarded.set(ArenaDefense.blocksReaction(target, attacker));
        return original.call(attacker, target, damage);
    }

    @Inject(method = "fireHeavy", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/Pops;damage(Lnet/minecraft/world/entity/Entity;FFZ)V"), cancellable = true)
    private static void rumble$skipRejectedHeavy(Smash.Session attacker, CallbackInfo ci, @Local(ordinal = 1) float dealt,
            @Local LivingEntity target, @Share("guarded") LocalBooleanRef guarded) {
        if (dealt <= 0) PrologueTraining.practiceContact(attacker, target);
        if (guarded.get() && dealt > 0) Pops.damage(target, dealt, 1, false);
        if (guarded.get() || dealt <= 0) {
            Smash.sendHud(attacker);
            ci.cancel();
        }
    }
}

@Mixin(value = Fx3D.class, remap = false)
abstract class RealtimeFallRecovery {
    // RTC renders kind 9 for this full duration, including the last third of the get-up animation.
    @Inject(method = "fall", at = @At("HEAD"), cancellable = true)
    private static void rumble$trackFallRecovery(Entity target, Vec3 direction, int ticks, CallbackInfo ci) {
        if (!(target instanceof PokemonEntity pokemon)) return;
        if (!RealtimeKnockout.applyingTo(pokemon) && (RealtimeMoveWindup.locked(pokemon)
                || ArenaTenacity.active(pokemon) || RealtimeProtection.megaProtected(pokemon))) {
            ci.cancel();
            return;
        }
        RealtimeMoveWindup.recordKnockback(pokemon, ticks, false);
    }
}
