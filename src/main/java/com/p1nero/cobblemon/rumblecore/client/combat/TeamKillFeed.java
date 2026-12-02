package com.p1nero.cobblemon.rumblecore.client.combat;

import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaPackets;
import java.util.ArrayDeque;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

@EventBusSubscriber(modid = "cobblemon_rumble_core", value = Dist.CLIENT)
public final class TeamKillFeed {
    private record Line(String killer, String victim, int victimSide, long until) {}
    private static final ArrayDeque<Line> lines = new ArrayDeque<>();
    private static ClientLevel world;
    private static final int BLUE = 0x79d7ff, RED = 0xff9199;
    public static void push(ArenaPackets.KillFeed packet) {
        var level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(packet.dimension())) return;
        if (world != level) lines.clear();
        world = level;
        var row = packet.row();
        lines.addFirst(new Line(row.getString("killer"), row.getString("victim"), row.getInt("side"), level.getGameTime() + 100));
        if (lines.size() > 5) lines.removeLast();
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { lines.clear(); world = null; }
    @SubscribeEvent public static void draw(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (world != mc.level) { lines.clear(); world = null; }
        if (lines.isEmpty() || mc.options.hideGui) return;
        long now = world.getGameTime();
        lines.removeIf(row -> row.until <= now);
        var g = event.getGuiGraphics(); var font = mc.font;
        int left = 7, y = Math.min(82, g.guiHeight() / 3);
        int nameWidth = Math.min(96, g.guiWidth() / 5);
        for (var row : lines) {
            String killer = font.plainSubstrByWidth(row.killer, nameWidth), victim = font.plainSubstrByWidth(row.victim, nameWidth);
            int alpha = Math.min(255, (int)(row.until - now) * 17), fg = alpha << 24;
            int right = left + font.width(killer) + font.width(victim) + 32;
            g.fill(left, y, right, y + 15, (alpha * 4 / 5 << 24) | 0x16181d);
            g.fill(left, y, left + 2, y + 15, fg | (row.victimSide == 0 ? RED : BLUE));
            g.drawString(font, killer, left + 5, y + 3, fg | (row.victimSide == 0 ? RED : BLUE));
            g.drawString(font, "KO", left + 10 + font.width(killer), y + 3, fg | 0xffdb76);
            g.drawString(font, victim, right - 4 - font.width(victim), y + 3, fg | (row.victimSide == 0 ? BLUE : RED));
            y += 17;
        }
    }
}
