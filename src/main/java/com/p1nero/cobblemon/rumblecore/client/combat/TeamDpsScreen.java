package com.p1nero.cobblemon.rumblecore.client.combat;

import com.p1nero.cobblemon.rumblecore.client.ui.ore.OreTheme;
import com.p1nero.misc.custom_instances.api.battle.BattleReport;
import com.p1nero.cobblemon.rumblecore.client.ui.ore.TrialPortraits;
import com.p1nero.cobblemon.rumblecore.combat.arena.frontier.FrontierRoster;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

public final class TeamDpsScreen extends Screen {
    private static final int SCORE_ROW_HEIGHT = 20;
    private final TrialPortraits portraits = new TrialPortraits();
    private final Screen parent;
    private final CompoundTag roster;
    private final BattleReport report;
    private final ResourceLocation arena;
    private int left, top, panelWidth, panelHeight, ticks = 600, firstRow;
    private CompoundTag live = new CompoundTag();
    private TeamDpsChart.Legend legend;
    private TeamDpsChart chart;
    private FrontierResultShow reveal;
    private net.minecraft.client.gui.components.Button exitButton;
    private boolean hasSamples;

    private TeamDpsScreen(Screen parent, CompoundTag roster, BattleReport report, ResourceLocation arena) {
        super(Component.translatable("rumble.gym.team_dps"));
        this.parent = parent;
        this.roster = roster;
        this.report = report;
        this.arena = arena;
    }

    public static void preview(ResourceLocation dimension, CompoundTag data) {
        var mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.dimension().location().equals(dimension))
        {
            var screen = new TeamDpsScreen(null, null, data.getBoolean("scoreboard") ? null : BattleReport.fromTag(data), dimension);
            screen.live = data;
            if (data.getBoolean("scoreboard") && mc.player != null)
                screen.reveal = new FrontierResultShow(data, mc.player.getUUID());
            mc.setScreen(screen);
        }
    }

    public static Screen ranking(Screen parent, CompoundTag roster, CompoundTag report) {
        return new TeamDpsScreen(parent, roster, report.isEmpty() ? null : BattleReport.fromTag(report), null);
    }

    @Override protected void init() {
        panelWidth = Math.min(live.getBoolean("scoreboard") ? 510 : 426, width - 12);
        panelHeight = Math.min(210, height - 12);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        hasSamples = report != null && report.players().stream().anyMatch(p -> !p.damageSamples().isEmpty());
        chart = hasSamples ? new TeamDpsChart(report, panelWidth - 24) : null;
        legend = hasSamples && panelWidth > 36 ? TeamDpsChart.layoutLegend(font, report, panelWidth - 24, arena == null ? null : live.getCompound("deaths")) : null;
        if (arena != null && live.hasUUID("room")) {
            exitButton = addRenderableWidget(OreTheme.action(left + panelWidth - 99, top + panelHeight - 25, 87, 18,
                    Component.translatable("rumble.rules.exit"), true, b -> {
                        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new com.p1nero.cobblemon.rumblecore.combat.arena.ArenaPackets.ExitReport(live.getUUID("room")));
                        b.active = false;
                    }));
            exitButton.visible = reveal == null || reveal.finished();
        } else if (arena == null) {
            addRenderableWidget(OreTheme.action(left + 10, top + panelHeight - 25, 84, 18,
                    Component.translatable("gui.back"), false, b -> onClose()));
            addRenderableWidget(OreTheme.action(left + panelWidth - 114, top + panelHeight - 25, 104, 18,
                    Component.translatable("rumble.champion.roster"), true,
                    b -> minecraft.setScreen(HallOfFameScreen.roster(this, roster))));
        }
    }

    @Override public void tick() {
        if (arena != null) {
            ticks = Math.max(0, ticks - 1);
            if (minecraft.level == null || !minecraft.level.dimension().location().equals(arena)) { onClose(); return; }
            if (reveal != null && !reveal.finished()) {
                reveal.tick();
                if (exitButton != null) exitButton.visible = reveal.finished();
            }
        }
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean shouldCloseOnEsc() { return arena == null; }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) {}

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        if (reveal != null && !reveal.finished()) {
            reveal.render(g, width, height, partial);
            return;
        }
        g.fill(0, 0, width, height, 0x9C141418);
        OreTheme.panel(g, left, top, panelWidth, panelHeight, 22);
        if (live.getBoolean("scoreboard")) {
            drawScores(g, partial);
            super.render(g, mx, my, partial);
            return;
        }
        g.drawCenteredString(font, title, width / 2, top + 8, OreTheme.TEXT);
        int chartX = left + 12, chartY = top + 30, chartW = panelWidth - 24;
        int chartH = panelHeight - 72 - (legend == null ? 0 : legend.height());
        boolean showChart = legend != null && chartH > 16;
        if (showChart) {
            chart.render(g, font, chartX, chartY, chartW, chartH, mx, my);
            legend.render(g, font, chartX, chartY + chartH + 16);
        } else if (!hasSamples) {
            if (arena != null && report != null) TeamDpsChart.layoutLegend(font, report, panelWidth - 24, live.getCompound("deaths"))
                    .render(g, font, chartX, chartY);
            g.drawCenteredString(font, Component.translatable("rumble.gym.no_dps_samples"), width / 2, height / 2, OreTheme.MUTED);
        }
        if (arena != null) g.drawCenteredString(font, Component.translatable("rumble.gym.report_countdown", (ticks + 19) / 20),
                left + (panelWidth - 90) / 2, top + panelHeight - 17, OreTheme.MUTED);
        super.render(g, mx, my, partial);
        if (showChart) chart.tooltip(g, font, report, chartX, chartY, chartH, mx, my);
    }
    private int visibleRows() { return Math.max(1, (panelHeight - 73) / SCORE_ROW_HEIGHT); }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (reveal != null && !reveal.finished()) return false;
        if (!live.getBoolean("scoreboard")) return super.mouseScrolled(mx, my, dx, dy);
        int count = live.getList("rows", 10).size();
        firstRow = Math.clamp(firstRow - (int)Math.signum(dy), 0, Math.max(0, count - visibleRows()));
        return true;
    }
    private void drawScores(GuiGraphics g, float partial) {
        var score = live.getIntArray("score");
        int winner = live.getInt("winner");
        var title = Component.translatable("rumble.rules." + (winner < 0 ? "draw" : winner == 0 ? "blue" : "red"));
        if (score.length == 2) title.append("   " + score[0] + " – " + score[1]);
        g.drawCenteredString(font, title, width / 2, top + 8, OreTheme.TEXT);
        int x = left + 9, y = top + 30, w = panelWidth - 18;
        int[] cols = {0, w * 23 / 100, w * 50 / 100, w * 63 / 100, w * 76 / 100, w * 88 / 100, w};
        String[] keys = {"player", "pokemon", "kda", "damage", "taken", "rating"};
        for (int j = 0; j < keys.length; j++) FrontierConsole.moveLabel(g, font, Component.translatable("rumble.rules." + keys[j]),
                x + cols[j] + 3, y, cols[j + 1] - cols[j] - 6, OreTheme.MUTED);
        var rows = live.getList("rows", 10);
        for (int i = firstRow; i < Math.min(rows.size(), firstRow + visibleRows()); i++) {
            var row = rows.getCompound(i); int ry = y + 13 + (i - firstRow) * SCORE_ROW_HEIGHT;
            OreTheme.well(g, x, ry, w, SCORE_ROW_HEIGHT - 1);
            int accent = row.getInt("side") == 0 ? 0xff79d7ff : 0xffff9199;
            g.fill(x, ry, x + 2, ry + SCORE_ROW_HEIGHT - 2, accent);
            FrontierConsole.player(g, row, x + 5, ry + 3, 13, accent);
            g.drawString(font, font.plainSubstrByWidth(row.getString("name"), cols[1] - 24), x + 21, ry + 5, accent);
            drawScorePokemon(g, row.getCompound("pokemon"), x + cols[1] + 3, ry,
                    cols[2] - cols[1] - 6, accent, partial);
            String[] values = {row.getInt("k") + "/" + row.getInt("d") + "/" + row.getInt("a"), "" + row.getInt("damage"),
                    "" + row.getInt("taken"), row.getInt("rating") + (row.getBoolean("mvp") ? " MVP" : "")};
            for (int j = 0; j < values.length; j++) FrontierConsole.moveLabel(g, font, Component.literal(values[j]),
                    x + cols[j + 2] + 3, ry + 5, cols[j + 3] - cols[j + 2] - 6,
                    j == 3 && row.getBoolean("mvp") ? OreTheme.COINS : OreTheme.TEXT);
        }
        g.drawString(font, Component.translatable("rumble.gym.report_countdown", (ticks + 19) / 20), x + 2, top + panelHeight - 19, OreTheme.MUTED);
    }

    private void drawScorePokemon(GuiGraphics g, CompoundTag icon, int x, int y, int cellWidth, int accent, float partial) {
        var id = ResourceLocation.tryParse(icon.getString("species"));
        var species = id == null ? null : FrontierRoster.species(id);
        var rawAspects = icon.getString("aspects");
        var aspects = rawAspects.isEmpty() ? Set.<String>of() : Set.copyOf(List.of(rawAspects.split(",")));
        if (species == null || !FrontierConsole.partyFace(g, portraits, id, aspects, x, y + 1, 17, partial, false, accent))
            FrontierConsole.placeholder(g, font, x, y + 1, 17);
        var name = species == null ? Component.literal("—") : species.getTranslatedName();
        FrontierConsole.moveLabel(g, font, name, x + 20, y + 5, cellWidth - 20, OreTheme.TEXT);
    }
}
