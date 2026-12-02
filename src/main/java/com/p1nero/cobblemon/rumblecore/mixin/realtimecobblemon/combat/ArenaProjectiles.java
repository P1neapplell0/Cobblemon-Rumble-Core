package com.p1nero.cobblemon.rumblecore.mixin.realtimecobblemon.combat;

import com.johnn.realtimecobblemon.moves.Clash;
import com.johnn.realtimecobblemon.moves.MoveEngine;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** RTC 1.0.3alpha.1: Projectile implements Clash.Ball. Inspect live shots on the server tick only. */
@Mixin(value = MoveEngine.class, remap = false)
public interface ArenaProjectiles {
    @Accessor("PROJECTILES") static List<Clash.Ball> rumble$liveShots() { throw new AssertionError(); }
}
