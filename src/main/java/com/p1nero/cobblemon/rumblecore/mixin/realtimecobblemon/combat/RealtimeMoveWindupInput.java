package com.p1nero.cobblemon.rumblecore.mixin.realtimecobblemon.combat;

import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaRules;
import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaTactics;
import com.p1nero.cobblemon.rumblecore.combat.arena.GimmickCinematics;
import com.johnn.realtimecobblemon.Smash;
import com.cobblemon.mod.common.api.moves.Move;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.network.chat.Component;
import com.johnn.realtimecobblemon.moves.MoveEngine;
import com.johnn.realtimecobblemon.moves.MoveInfo;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.p1nero.cobblemon.rumblecore.combat.RealtimeMoveWindup;
import com.p1nero.cobblemon.rumblecore.combat.RealtimeSignatureMoves;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MoveEngine.class, remap = false)
abstract class RealtimeMoveWindupInput {
    @Inject(method = "use0", at = @At("HEAD"), cancellable = true)
    private static void rumble$blockUnavailableMove(ServerPlayer player, int slot, float charge, CallbackInfo ci) {
        if (RealtimeMoveWindup.playerCastBlocked(player)) ci.cancel();
    }

    // RTC 1.0.3alpha.1: the first level() access is after slot lookup and before control/cooldown checks.
    // Leave existing wisp detonation ahead of this hook: it reuses an already-paid cast.
    @Inject(method = "use0", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/server/level/ServerPlayer;level()Lnet/minecraft/world/level/Level;", ordinal = 0), cancellable = true)
    private static void rumble$requirePp(ServerPlayer player, int slot, float charge, CallbackInfo ci, @Local Move move) {
        if (ArenaRules.of(player).skillsOnly() || move.getCurrentPp() > 0) return;
        player.displayClientMessage(Component.translatable("rumble.realtime.no_pp", move.getDisplayName()), true);
        ci.cancel();
    }

    @WrapOperation(method = "use0", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/MoveRegistry;info(Lcom/cobblemon/mod/common/api/moves/Move;)Lcom/johnn/realtimecobblemon/moves/MoveInfo;"))
    private static MoveInfo rumble$heldItemMove(Move move, Operation<MoveInfo> original, @Local Smash.Session session) {
        return RealtimeSignatureMoves.resolve(session.pokemon.getPokemon(), move, original.call(move));
    }

    // This is after validation and after the windup; cancelled casts never spend PP.
    @Inject(method = "use0", at = @At(value = "FIELD", target =
            "Lcom/johnn/realtimecobblemon/Smash$Session;cooldownTotal:[I"))
    private static void rumble$spendPp(ServerPlayer player, int slot, float charge, CallbackInfo ci, @Local Move move, @Local MoveInfo info) {
        ArenaTactics.contactReleased(player, info);
        if (!ArenaRules.of(player).skillsOnly()) move.setCurrentPp(Math.max(0, move.getCurrentPp() - 1));
    }

    @Inject(method = "use0", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/MoveRegistry;style(Lcom/johnn/realtimecobblemon/moves/MoveInfo;)Lcom/johnn/realtimecobblemon/moves/MoveStyle;"),
            cancellable = true)
    private static void rumble$windUpValidatedMove(ServerPlayer player, int slot, float charge, CallbackInfo ci, @Local MoveInfo move) {
        if (RealtimeMoveWindup.releasingPlayerMove(player)) return;
        RealtimeMoveWindup.playerMove(player, move, () -> MoveEngine.use(player, slot, charge));
        ci.cancel();
    }

    @WrapOperation(method = "use0", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/Fighting;spinFree(Lcom/johnn/realtimecobblemon/Smash$Session;)Z"))
    private static boolean rumble$deferRapidSpin(Smash.Session session, Operation<Boolean> original) {
        return RealtimeMoveWindup.releasingPlayerMove(session.player) && original.call(session);
    }

    // RTC 1.0.3alpha.1: hit() plays impact VFX and audio even when its damage branch
    // returns zero. Preserve the cast/trail and the earlier guard/immune feedback.
    @Inject(method = "hit", at = @At(value = "INVOKE_ASSIGN", target =
            "Lcom/johnn/realtimecobblemon/moves/MoveEngine;deal(Lcom/johnn/realtimecobblemon/moves/MoveEngine$Cast;Lnet/minecraft/world/entity/LivingEntity;F)F"), cancellable = true)
    private static void rumble$skipRejectedImpact(@org.spongepowered.asm.mixin.injection.Coerce Object cast, LivingEntity target,
            int hit, CallbackInfo ci, @Local(index = 9) float dealt, @Local MoveInfo move) {
        if (dealt <= 0 && !move.isStatus() && target instanceof com.cobblemon.mod.common.entity.pokemon.PokemonEntity
                && target.level() instanceof net.minecraft.server.level.ServerLevel level
                && com.p1nero.cobblemon.rumblecore.combat.arena.ArenaMatch.isArena(level)) ci.cancel();
    }

    @Inject(method = "deal(Lcom/johnn/realtimecobblemon/Smash$Session;Lnet/minecraft/world/entity/LivingEntity;F)F",
            at = @At("HEAD"), cancellable = true)
    private static void rumble$blockDamageAndFlinch(Smash.Session source, LivingEntity target, float damage,
            CallbackInfoReturnable<Float> cir) {
        if (RealtimeMoveWindup.locked(target)
                || GimmickCinematics.locked(source.pokemon)) cir.setReturnValue(0.0F);
    }
}
