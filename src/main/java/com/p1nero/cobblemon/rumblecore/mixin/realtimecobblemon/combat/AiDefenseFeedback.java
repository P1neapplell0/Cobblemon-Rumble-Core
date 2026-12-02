package com.p1nero.cobblemon.rumblecore.mixin.realtimecobblemon.combat;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.johnn.realtimecobblemon.Smash;
import com.johnn.realtimecobblemon.moves.Brawl;
import com.p1nero.cobblemon.rumblecore.combat.RealtimeMoveWindup;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Brawl.class, remap = false)
abstract class AiDefenseFeedback {
    // RTC considers an interrupted action idle. It still cannot parry while down or asleep.
    @Inject(method = "parries", at = @At("HEAD"), cancellable = true)
    private static void rumble$requireActiveDefender(Smash.Session attacker, LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
        if (target instanceof PokemonEntity pokemon && RealtimeMoveWindup.npcActionBlocked(pokemon)) cir.setReturnValue(false);
    }

    @ModifyExpressionValue(method = "parries", at = @At(value = "FIELD",
            target = "Lcom/johnn/realtimecobblemon/moves/Brawl$Difficulty;parry:F"))
    private static float rumble$lessParry(float chance) { return chance * (RealtimeLandingMove.rumble$landing() == null ? .35F : .10F); }

    @ModifyExpressionValue(method = "tick", at = @At(value = "FIELD",
            target = "Lcom/johnn/realtimecobblemon/moves/Brawl$Difficulty;dodge:F"))
    private static float rumble$preferDodging(float chance, @org.spongepowered.asm.mixin.injection.Coerce Object foe) {
        // Arena footwork owns the lateral dodge and its recovery. Avoid rolling a second native sidestep.
        var mon = ((BrawlFoeAccess) foe).rumble$mon();
        return mon.level() instanceof ServerLevel level && com.p1nero.cobblemon.rumblecore.combat.arena.ArenaMatch.isArena(level)
                ? 0 : Math.min(.9f, chance + .15f);
    }

    @WrapOperation(method = "parries", at = @At(value = "INVOKE",
            target = "Lcom/johnn/realtimecobblemon/moves/Fx3D;send(Lnet/minecraft/server/level/ServerLevel;ILnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;IIFII)V"))
    private static void rumble$raiseShield(ServerLevel level, int kind, Vec3 at, Vec3 direction, int primary,
                                           int secondary, float radius, int life, int entityId, Operation<Void> send) {
        send.call(level, 40, at, direction, primary, secondary, radius, 6, entityId);
        send.call(level, kind, at, direction, primary, secondary, radius, life, entityId);
    }
}
