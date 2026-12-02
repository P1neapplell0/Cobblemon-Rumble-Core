package com.p1nero.cobblemon.rumblecore.mixin.realtimecobblemon.combat;

import com.johnn.realtimecobblemon.Smash;
import com.johnn.realtimecobblemon.moves.Clash;
import net.minecraft.server.level.ServerLevel;
import com.llamalad7.mixinextras.sugar.Local;
import com.johnn.realtimecobblemon.moves.MoveEngine;
import com.p1nero.cobblemon.rumblecore.combat.RealtimeWorldInteractions;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** RTC 1.0.3alpha.1: uses actual beam spans, shockwave rings and projectile wall contacts; review lambda indices on update. */
@Mixin(value = MoveEngine.class, remap = false)
abstract class RealtimeTerrainImpact {
    @WrapOperation(method = "deal(Lcom/johnn/realtimecobblemon/moves/MoveEngine$Cast;Lnet/minecraft/world/entity/LivingEntity;F)F",
            at = @At(value = "INVOKE", target =
                    "Lcom/johnn/realtimecobblemon/moves/MoveEngine;deal(Lcom/johnn/realtimecobblemon/Smash$Session;Lnet/minecraft/world/entity/LivingEntity;F)F"))
    private static float rumble$elementOnDamage(Smash.Session session, LivingEntity target, float amount,
                                                Operation<Float> original, @Coerce Object cast) {
        float before = target.getHealth() + target.getAbsorptionAmount();
        float result = original.call(session, target, amount);
        if (target.getHealth() + target.getAbsorptionAmount() < before)
            RealtimeWorldInteractions.onMoveHit(session, ((RealtimeMeleeCastAccess) cast).rumble$info(), target);
        return result;
    }

    @Inject(method = "lambda$shockwave$30", at = @At("HEAD"))
    private static void rumble$shockwave(double radius, double max, int rings, @Coerce Object cast, Vec3 center,
                                         boolean dust, boolean water, Smash.Session session, double previous, CallbackInfo ci) {
        var access = (RealtimeMeleeCastAccess) cast;
        if (!access.rumble$alive()) return;
        if (RealtimeWorldInteractions.spreads(access.rumble$info())) {
            // Apply once when the ring reaches its full radius.
            if (radius == max) RealtimeWorldInteractions.burst(session, access.rumble$info(), center.add(0, .6, 0), radius);
            return;
        }
        if (radius != max / rings) return;
        var start = center.add(0, .4, 0);
        var forward = session.player.getLookAngle().multiply(1, 0, 1).normalize().add(0, -.25, 0);
        RealtimeWorldInteractions.trace(session, access.rumble$info(), start, start.add(forward.scale(Math.min(5, max))), true);
    }

    // RTC registers the actual span for every beam/stream here, including custom Looks and
    // casts with no entity target. The fallback particle lambda only runs for some beams.
    @WrapOperation(method = {"beam", "stream"}, at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/Clash;beam(Lnet/minecraft/server/level/ServerLevel;Lcom/johnn/realtimecobblemon/moves/Clash$Side;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/entity/LivingEntity;)V"))
    private static void rumble$beamTerrain(ServerLevel level, Clash.Side side, Vec3 from, Vec3 end, LivingEntity target,
                                          Operation<Void> original, @Coerce Object cast) {
        original.call(level, side, from, end, target);
        var access = (RealtimeMeleeCastAccess) cast;
        if (!access.rumble$clashed() && access.rumble$alive()) {
            Vec3 contact = target == null ? end.add(end.subtract(from).normalize().scale(.02)) : end;
            RealtimeWorldInteractions.beam(access.rumble$session(), access.rumble$info(), from, contact, side.size());
        }
    }

}

/** RTC 1.0.3alpha.1: tick's land call is reached only after a wall collision, not on entity hits. */
@Mixin(targets = "com.johnn.realtimecobblemon.moves.MoveEngine$Projectile", remap = false)
abstract class RealtimeProjectileTerrainImpact {
    @Inject(method = "tick", at = @At(value = "INVOKE", target =
            "Lcom/johnn/realtimecobblemon/moves/MoveEngine$Projectile;land(Lnet/minecraft/world/phys/Vec3;)V"))
    private void rumble$contact(CallbackInfoReturnable<Boolean> ci, @Local(index = 5) Vec3 contact) {
        rumble$trace(contact, .03);
    }

    // RTC ignores fluids and non-solid fire. Check a traveled segment only if the shot did not hit an entity.
    @Inject(method = "tick", at = @At(value = "FIELD", target =
            "Lcom/johnn/realtimecobblemon/moves/MoveEngine$Projectile;pos:Lnet/minecraft/world/phys/Vec3;",
            opcode = org.objectweb.asm.Opcodes.PUTFIELD))
    private void rumble$travel(CallbackInfoReturnable<Boolean> ci, @Local(index = 5) Vec3 end) {
        var ball = (com.johnn.realtimecobblemon.moves.Clash.Ball) (Object) this;
        if ("ice".equals(ball.move().type()) || "water".equals(ball.move().type())) rumble$trace(end, 0);
    }

    @org.spongepowered.asm.mixin.Unique
    private void rumble$trace(Vec3 contact, double extension) {
        var ball = (com.johnn.realtimecobblemon.moves.Clash.Ball) (Object) this;
        if (!(ball.owner() instanceof net.minecraft.server.level.ServerPlayer player)) return;
        var session = Smash.session(player);
        if (session != null) RealtimeWorldInteractions.trace(session, ball.move(), ball.pos(),
                contact.add(contact.subtract(ball.pos()).normalize().scale(extension)), false);
    }
}

/** RTC 1.0.3alpha.1 prevents hand-mining while controlling a Pokémon. Keep that ban for
 * real clicks, but let other protection listeners decide our move's block change. */
@Mixin(value = Smash.class, remap = false)
abstract class RealtimeTerrainBreakGate {
    @Inject(method = "onBreak", at = @At("HEAD"), cancellable = true)
    private static void rumble$notHandMining(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent event, CallbackInfo ci) {
        if (RealtimeWorldInteractions.isTerrainQuery(event)) ci.cancel();
    }
}
