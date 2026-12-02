package com.p1nero.cobblemon.rumblecore.combat;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.johnn.realtimecobblemon.Smash;
import com.johnn.realtimecobblemon.moves.MoveInfo;
import com.johnn.realtimecobblemon.moves.MoveRegistry;
import com.johnn.realtimecobblemon.moves.MoveStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaMatch;
import com.p1nero.cobblemon.rumblecore.prologue.PrologueWorld;
import com.p1nero.misc.custom_instances.instance.InstanceManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Player-cast terrain and vanilla fire reactions; never runs in protected encounter dimensions. */
public final class RealtimeWorldInteractions {
    private static final double STREAM_SLOPE = Math.tan(Math.toRadians(25)); // RTC stream half-angle

    private RealtimeWorldInteractions() {}

    // Match the exact protection query, not all break events from a player during a cast.
    private static final ThreadLocal<BlockEvent.BreakEvent> TERRAIN_QUERY = new ThreadLocal<>();

    public static boolean isTerrainQuery(BlockEvent.BreakEvent event) { return TERRAIN_QUERY.get() == event; }

    private static boolean denied(BlockEvent.BreakEvent event) {
        var previous = TERRAIN_QUERY.get();
        TERRAIN_QUERY.set(event);
        try { return NeoForge.EVENT_BUS.post(event).isCanceled(); }
        finally {
            if (previous == null) TERRAIN_QUERY.remove();
            else TERRAIN_QUERY.set(previous);
        }
    }

    public static void onMoveHit(Smash.Session source, MoveInfo move, LivingEntity target) {
        if (!allowed(source) || target instanceof PokemonEntity || target.level() != source.player.level()
                || target instanceof ServerPlayer p && Smash.active(p)) return;
        if ("fire".equals(move.type()) && target.isAlive() && !target.fireImmune())
            target.setRemainingFireTicks(Math.max(target.getRemainingFireTicks(), 60));
        else if ("water".equals(move.type())) target.clearFire();
    }

    public static void melee(Smash.Session source, MoveInfo move, Vec3 facing) {
        var from = source.pokemon.getBoundingBox().getCenter();
        trace(source, move, from, from.add(facing.normalize().scale(Math.min(5, 2 + source.pokemon.getBbWidth() / 2))), true);
    }

    public static boolean spreads(MoveInfo move) {
        return !move.isStatus() && ("ice".equals(move.type()) || "fire".equals(move.type()));
    }

    public static void beam(Smash.Session source, MoveInfo move, Vec3 from, Vec3 to, float size) {
        if (!spreads(move)) {
            trace(source, move, from, to, false);
            return;
        }
        if (!allowed(source)) return;
        var area = new SurfaceArea(source, move, from);
        Vec3 direction = to.subtract(from).normalize();
        double length = Math.min(64, from.distanceTo(to));
        boolean stream = MoveRegistry.style(move).shape() == MoveStyle.Shape.STREAM;
        int steps = Math.max(1, (int) Math.ceil(length));
        for (int i = 0; i <= steps; i++) {
            double distance = length * i / steps;
            double radius = stream ? Math.clamp(.8 + distance * STREAM_SLOPE, 1, 5) : Math.clamp(size + .9, 1.5, 3);
            area.collect(from.add(direction.scale(distance)), radius, direction, length);
        }
        area.apply();
    }

    public static void burst(Smash.Session source, MoveInfo move, Vec3 center, double radius) {
        if (!allowed(source)) return;
        var area = new SurfaceArea(source, move, center);
        area.collect(center, Math.min(radius, 12), Vec3.ZERO, 0);
        area.apply();
    }

    /** Snapshot visible contacts before writing. Frost from one ray must not block another ray of the same cast. */
    private static final class SurfaceArea {
        final Smash.Session source;
        final ServerLevel level;
        final MoveInfo move;
        final Vec3 origin;
        final boolean ice;
        final Set<BlockPos> checked = new HashSet<>();
        final List<BlockHitResult> contacts = new ArrayList<>();

        SurfaceArea(Smash.Session source, MoveInfo move, Vec3 origin) {
            this.source = source;
            this.level = source.player.serverLevel();
            this.move = move;
            this.origin = origin;
            this.ice = "ice".equals(move.type());
        }

        void collect(Vec3 center, double outer, Vec3 axis, double length) {
            double height = 2.5;
            for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(center.add(-outer, -height, -outer)),
                    BlockPos.containing(center.add(outer, height, outer)))) {
                Vec3 middle = Vec3.atCenterOf(pos);
                double dx = middle.x - center.x, dz = middle.z - center.z;
                double distanceSq = dx * dx + dz * dz;
                if (distanceSq > outer * outer || Math.abs(middle.y - center.y) > height + .5) continue;
                double along = middle.subtract(origin).dot(axis);
                if (along < -.5 || along > length + .5 || !checked.add(pos.immutable()) || !level.hasChunkAt(pos)) continue;
                var state = level.getBlockState(pos);
                if (ice ? !state.is(Blocks.WATER) || !level.isEmptyBlock(pos.above()) : state.isAir() || !state.getFluidState().isEmpty()) continue;
                // Aim just inside the exposed surface, so adjacent cells on a flat lake or wooden floor remain visible.
                double top = ice ? state.getFluidState().getHeight(level, pos) : 1;
                Vec3 point = new Vec3(middle.x, Math.clamp(origin.y, pos.getY() + .001, pos.getY() + Math.max(.002, top) - .001), middle.z);
                var hit = firstContact(level, source.pokemon, origin, point, ice ? ClipContext.Fluid.ANY : ClipContext.Fluid.NONE);
                if (hit != null && hit.getBlockPos().equals(pos)) contacts.add(hit);
            }
        }

        void apply() {
            for (var hit : contacts) {
                if (ice) freezeSurface(level, source.player, hit.getBlockPos());
                else applyHit(source, move, hit, false);
            }
        }
    }

    public static boolean trace(Smash.Session source, MoveInfo move, Vec3 from, Vec3 to, boolean physical) {
        if (!allowed(source) || move.isStatus()) return false;
        String type = move.type();
        boolean elemental = "fire".equals(type) || "ice".equals(type) || "water".equals(type);
        if (!elemental && !physical) return false;
        var level = source.player.serverLevel();
        // Trace to the cast's own endpoint. Checking short sections lets a contact in a
        // loaded chunk succeed even if the far end of a beam lies beyond loaded terrain.
        var fluids = "ice".equals(type) ? ClipContext.Fluid.ANY : ClipContext.Fluid.NONE;
        var hit = firstContact(level, source.pokemon, from, to, fluids);
        return hit != null && applyHit(source, move, hit, physical);
    }

    private static boolean applyHit(Smash.Session source, MoveInfo move, BlockHitResult hit, boolean physical) {
        var level = source.player.serverLevel();
        String type = move.type();
        var pos = hit.getBlockPos();
        var state = level.getBlockState(pos);
        var player = source.player;
        if ("fire".equals(type)) {
            if (state.is(Blocks.ICE) || state.is(Blocks.FROSTED_ICE)) return replace(level, player, pos, level.dimensionType().ultraWarm()
                    ? Blocks.AIR.defaultBlockState() : Blocks.WATER.defaultBlockState(), hit.getDirection());
            var next = pos.relative(hit.getDirection());
            if (state.isFlammable(level, pos, hit.getDirection()) && level.hasChunkAt(next) && level.isEmptyBlock(next)) {
                var fire = net.minecraft.world.level.block.BaseFireBlock.getState(level, next);
                if (fire.canSurvive(level, next)) return replace(level, player, next, fire, hit.getDirection());
            }
        } else if ("ice".equals(type) && state.is(Blocks.WATER)) {
            if (!freezeSurface(level, player, pos)) return false;
            for (Direction side : Direction.Plane.HORIZONTAL) freezeSurface(level, player, pos.relative(side));
            return true;
        } else if ("water".equals(type) && state.is(BlockTags.FIRE)) {
            return replace(level, player, pos, Blocks.AIR.defaultBlockState(), hit.getDirection());
        }
        return physical && (state.is(BlockTags.LEAVES) || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.FERN) || state.is(Blocks.LARGE_FERN) || state.is(Blocks.COBWEB))
                && replace(level, player, pos, Blocks.AIR.defaultBlockState(), hit.getDirection());
    }

    private static BlockHitResult firstContact(ServerLevel level, PokemonEntity pokemon,
            Vec3 from, Vec3 to, ClipContext.Fluid fluids) {
        int sections = Math.max(1, (int) Math.ceil(from.distanceTo(to) / 8));
        Vec3 start = from;
        for (int i = 1; i <= sections; i++) {
            Vec3 end = from.lerp(to, (double) i / sections);
            var a = BlockPos.containing(start);
            var b = BlockPos.containing(end);
            if (!level.hasChunksAt(BlockPos.min(a, b), BlockPos.max(a, b))) return null;
            var hit = level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, fluids, pokemon));
            if (hit.getType() == HitResult.Type.BLOCK) return hit;
            start = end;
        }
        return null;
    }

    private static boolean freezeSurface(ServerLevel level, ServerPlayer player, BlockPos pos) {
        if (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(Blocks.WATER) || !level.isEmptyBlock(pos.above())) return false;
        if (!replace(level, player, pos, Blocks.FROSTED_ICE.defaultBlockState(), Direction.UP)) return false;
        level.scheduleTick(pos, Blocks.FROSTED_ICE, 40);
        return true;
    }

    private static boolean replace(ServerLevel level, ServerPlayer player, BlockPos pos, BlockState next, Direction face) {
        if (!level.hasChunkAt(pos) || !level.mayInteract(player, pos) || !player.mayBuild() || player.isSpectator()
                || !level.getWorldBorder().isWithinBounds(pos)) return false;
        var current = level.getBlockState(pos);
        if (current == next || current.hasBlockEntity() || current.getDestroySpeed(level, pos) < 0) return false;
        if (!current.isAir() && denied(new BlockEvent.BreakEvent(level, pos, current, player))) return false;
        if (next.isAir()) return level.destroyBlock(pos, false, player);
        var snapshot = BlockSnapshot.create(level.dimension(), level, pos);
        if (!level.setBlock(pos, next, 0)) return false;
        if (EventHooks.onBlockPlace(player, snapshot, face)) {
            snapshot.restore();
            return false;
        }
        level.markAndNotifyBlock(pos, level.getChunkAt(pos), current, next, 3, 512);
        return true;
    }

    private static boolean allowed(Smash.Session source) {
        var level = source.player.serverLevel();
        return source.pokemon.level() == level && Smash.session(source.player) == source
                && !PrologueWorld.GYMS.equals(level.dimension()) && !InstanceManager.isInstanceDimension(level.dimension())
                && !ArenaMatch.isArena(level) && !com.p1nero.cobblemon.rumblecore.prologue.PrologueTraining.isTrainingLevel(level);
    }
}
