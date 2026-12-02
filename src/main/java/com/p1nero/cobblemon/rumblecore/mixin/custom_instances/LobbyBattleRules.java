package com.p1nero.cobblemon.rumblecore.mixin.custom_instances;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaRules;
import com.p1nero.misc.custom_instances.instance.InstanceManager;
import com.p1nero.misc.custom_instances.network.InstanceNetwork;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = InstanceNetwork.class, remap = false)
abstract class LobbyBattleRules {
    // Attach only to the room created by the authorized lobby request, after creation succeeds.
    @WrapOperation(method = "handleAction", at = @At(value = "INVOKE", target = "Lcom/p1nero/misc/custom_instances/instance/InstanceManager;create(Lnet/minecraft/server/level/ServerPlayer;Ljava/lang/String;Ljava/lang/String;ZI)Ljava/util/UUID;"))
    private static UUID rumble$rules(InstanceManager manager, ServerPlayer owner, String template, String password,
            boolean friendlyFire, int capacity, Operation<UUID> create, InstanceNetwork.Action packet) {
        UUID id = create.call(manager, owner, template, password, friendlyFire, capacity);
        if (id != null) ArenaRules.read(packet.data()).apply(manager.byId(id));
        return id;
    }
}
