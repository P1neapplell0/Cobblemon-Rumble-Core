package com.p1nero.cobblemon.rumblecore.client.combat;

import com.p1nero.cobblemon.rumblecore.client.ui.ore.OreTheme;
import com.p1nero.misc.custom_instances.api.battle.BattleReport;
import com.p1nero.misc.custom_instances.client.screen.information.InstanceInformationScreen;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;

/** Renders the team's samples and legend in separate areas. */
final class TeamDpsChart {
    private static final int[] COLORS = {0xFF86D562, 0xFF63B8E8, 0xFFF2B84B, 0xFFE477A7,
            0xFFB58CF2, 0xFF6ED3C1, 0xFFE8835B, 0xFFB9C95A};
    private static final int ROW_HEIGHT = 12;


    static Legend layoutLegend(Font font, BattleReport report, int width, net.minecraft.nbt.CompoundTag deaths) {
        List<Label> labels = new ArrayList<>();
        int x = 0, y = 0;
        for (int index = 0; index < report.players().size(); index++) {
            String name = report.players().get(index).name();
            if (deaths != null) name += " · " + net.minecraft.network.chat.Component.translatable("rumble.rules.deaths",
                    deaths.getInt(report.players().get(index).id().toString())).getString();
            int nameWidth = width - 13;
            if (font.width(name) > nameWidth) {
                name = font.plainSubstrByWidth(name, Math.max(0, nameWidth - font.width("…"))) + "…";
            }
            int labelWidth = 13 + font.width(name);
            if (x > 0 && x + labelWidth > width) {
                x = 0;
                y += ROW_HEIGHT;
            }
            labels.add(new Label(report.players().get(index).id(), name, x, y, color(index)));
            x += labelWidth + 10;
        }
        return new Legend(List.copyOf(labels), labels.isEmpty() ? 0 : y + ROW_HEIGHT);
    }

    private record Label(java.util.UUID player, String name, int x, int y, int color) {}

    record Legend(List<Label> labels, int height) {
        void render(GuiGraphics g, Font font, int left, int top) {
            for (Label label : labels) {
                int x = left + label.x(), y = top + label.y();
                g.fill(x, y, x + 10, y + 10, label.color());
                FrontierConsole.playerFace(g, label.player(), x + 1, y + 1, 8);
                g.drawString(font, label.name(), x + 13, y + 1, OreTheme.TEXT);
            }
        }
    }

    private final List<double[]> rates = new ArrayList<>();
    private final long elapsed;
    private final int steps;
    private double peak = 1;

    TeamDpsChart(BattleReport report, int width) {
        elapsed = Math.max(1, report.elapsedTicks());
        steps = Math.max(1, width - 1);
        for (var player : report.players()) {
            var samples = player.damageSamples();
            double[] sums = new double[samples.size() + 1];
            for (int i = 0; i < samples.size(); i++) sums[i + 1] = sums[i] + samples.get(i);
            double[] series = new double[steps + 1];
            for (int i = 1; i <= steps; i++) {
                double end = elapsed * (i / (double) steps);
                double start = Math.max(0, end - 200);
                series[i] = (totalAt(sums, end, report.sampleTicks()) - totalAt(sums, start, report.sampleTicks())) * 20 / (end - start);
                peak = Math.max(peak, series[i]);
            }
            rates.add(series);
        }
    }

    private double totalAt(double[] sums, double tick, long interval) {
        int bucket = (int) Math.min(sums.length - 1, tick / interval);
        if (bucket == sums.length - 1) return sums[bucket];
        double begin = bucket * (double) interval;
        double duration = Math.min(interval, elapsed - begin);
        if (duration <= 0) return sums[bucket];
        return sums[bucket] + (sums[bucket + 1] - sums[bucket]) * ((tick - begin) / duration);
    }

    void render(GuiGraphics g, Font font, int left, int top, int width, int height, int mouseX, int mouseY) {
        g.fill(left, top, left + width, top + height, 0xFF18191A);
        for (int index = 0; index <= 2; index++) {
            int y = top + index * (height - 1) / 2;
            g.fill(left, y, left + width, y + 1, 0xFF48494A);
        }
        var vertices = g.bufferSource().getBuffer(net.minecraft.client.renderer.RenderType.gui());
        var matrix = g.pose().last().pose();
        for (int player = 0; player < rates.size(); player++) {
            var series = rates.get(player);
            for (int i = 0; i < steps; i++) {
                double y0 = top + height - 2 - series[i] / peak * (height - 3);
                double y1 = top + height - 2 - series[i + 1] / peak * (height - 3);
                float thickness = (float) Math.min(3, .72 * Math.hypot(1, y1 - y0));
                float x = left + i;
                vertices.addVertex(matrix, x, (float)y0 - thickness, 0).setColor(color(player));
                vertices.addVertex(matrix, x, (float)y0 + thickness, 0).setColor(color(player));
                vertices.addVertex(matrix, x + 1, (float)y1 + thickness, 0).setColor(color(player));
                vertices.addVertex(matrix, x + 1, (float)y1 - thickness, 0).setColor(color(player));
            }
        }
        g.flush();
        g.drawString(font, InstanceInformationScreen.number(peak) + " DPS", left + 3, top + 3, OreTheme.TEXT);
        int axisY = top + height + 3;
        g.drawString(font, "0", left, axisY, OreTheme.MUTED);
        String duration = InstanceInformationScreen.duration(elapsed);
        g.drawString(font, duration, left + width - font.width(duration), axisY, OreTheme.MUTED);
        if (mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + height)
            g.fill(mouseX, top, mouseX + 1, top + height, 0x77FFFFFF);
    }

    void tooltip(GuiGraphics g, Font font, BattleReport report, int left, int top, int height, int mx, int my) {
        int index = mx - left;
        if (index < 0 || index > steps || my < top || my >= top + height) return;
        var lines = new ArrayList<net.minecraft.network.chat.Component>();
        lines.add(net.minecraft.network.chat.Component.translatable("rumble.gym.rolling_dps", InstanceInformationScreen.duration(Math.round(elapsed * (index / (double) steps)))));
        for (int player = 0; player < rates.size(); player++) {
            var label = report.players().get(player).name() + "  " + InstanceInformationScreen.number(rates.get(player)[index]);
            lines.add(net.minecraft.network.chat.Component.literal(label).withColor(color(player) & 0xffffff));
        }
        g.renderComponentTooltip(font, lines, mx, my);
    }

    private static int color(int index) { return COLORS[index % COLORS.length]; }
}
