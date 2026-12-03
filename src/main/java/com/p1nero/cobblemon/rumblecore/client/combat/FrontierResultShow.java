package com.p1nero.cobblemon.rumblecore.client.combat;

import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaIntro;
import com.p1nero.cobblemon.rumblecore.combat.arena.frontier.FrontierRoster;
import com.p1nero.cobblemon.rumblecore.prologue.PrologueWorld;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

final class FrontierResultShow {
    private static final int TITLE_END = 42, MVP_END = 124;
    private static final ResourceLocation STAGE = art("stage"), MVP = art("mvp");
    private final String verdict;
    private final ResourceLocation title;
    private final Component caption;
    private final CompoundTag star;
    private final boolean red;
    private int age;
    private LivingEntity trainer, partner;
    private Component speciesName = Component.empty();

    FrontierResultShow(CompoundTag report, UUID viewer) {
        int winner = report.getInt("winner"), side = -1;
        CompoundTag best = null;
        for (var tag : report.getList("rows", 10)) {
            var row = (CompoundTag) tag;
            if (row.hasUUID("player") && viewer.equals(row.getUUID("player"))) side = row.getInt("side");
            if (row.getBoolean("mvp")) best = row;
        }
        star = best;
        red = winner == 1;
        verdict = winner < 0 ? "draw" : side < 0 || side == winner ? "victory" : "defeat";
        title = art(verdict);
        caption = Component.translatable(winner < 0 ? "rumble.rules.draw" : side < 0 ?
                (red ? "rumble.rules.red" : "rumble.rules.blue") : "rumble.result." + verdict);
        ArenaCinematicAudio.play("frontier_results." + verdict, .85f);
    }

    boolean finished() { return age >= (star == null ? TITLE_END : MVP_END); }

    void tick() {
        if (++age != TITLE_END || star == null) return;
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        ArenaCinematicAudio.play("frontier_results.mvp", .7f);
        if (star.hasUUID("player")) trainer = ArenaIntroOverlay.create(ArenaIntro.Portrait.player(
                star.getUUID("player"), Component.literal(star.getString("name"))), level);
        var icon = star.getCompound("pokemon");
        var species = ResourceLocation.tryParse(icon.getString("species"));
        var type = species == null ? null : FrontierRoster.species(species);
        if (type != null) {
            speciesName = type.getTranslatedName();
            String aspects = icon.getString("aspects");
            partner = ArenaIntroOverlay.create(ArenaIntro.Portrait.pokemon(species, speciesName,
                    aspects.isBlank() ? List.of() : List.of(aspects.split(","))), level);
        }
    }

    private static ResourceLocation art(String name) { return PrologueWorld.id("textures/gui/frontier_results/" + name + ".png"); }

    void render(GuiGraphics g, int w, int h, float partial) {
        float time = age + partial;
        boolean hero = age >= TITLE_END;
        boolean warm = hero ? red : verdict.equals("defeat") || red && verdict.equals("victory");
        g.blit(STAGE, 0, 0, w, h, 0, 0, 1024, 576, 1024, 576);
        float entrance = Mth.clamp((hero ? time - TITLE_END : time) / 8f, 0, 1);
        float drift = (1 - entrance) * (1 - entrance);
        var quad = g.bufferSource().getBuffer(net.minecraft.client.renderer.RenderType.gui());
        var matrix = g.pose().last().pose();
        float shift = drift * h * .18f;
        int dark = warm ? 0xc0652343 : 0xc017486e, light = warm ? 0xddf17b80 : 0xdd66c9df;
        quad.addVertex(matrix, 0, h * .64f + shift, 0).setColor(dark);
        quad.addVertex(matrix, 0, h * .86f + shift, 0).setColor(dark);
        quad.addVertex(matrix, w, h * .53f + shift, 0).setColor(light);
        quad.addVertex(matrix, w, h * .19f + shift, 0).setColor(light);
        g.flush();
        if (!hero) {
            int size = (int)(Math.min(w * .96f, h * 1.75f) * (1 + .26f * drift));
            g.pose().pushPose();
            g.pose().translate(w * .5f - w * .08f * drift, h * .49f, 0);
            g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(-6));
            word(g, title, -size / 2, -size / 8, size);
            g.pose().popPose();
            label(g, caption, w * .5f, h * .67f, h * .007f, w * .65f, 0xffeffaff, true);
        } else {
            int width = (int)Math.min(w * .46f, h * .86f);
            word(g, MVP, (int)(w * .22f - width / 2f), (int)(h * .22f), width);
            label(g, Component.literal(star.getString("name")), w*.08f, h*.46f, h*.013f, w*.30f, 0xfffff3c7, false);
            label(g, speciesName, w*.08f, h*.59f, h*.008f, w*.30f, 0xffeffaff, false);
            label(g, Component.translatable("rumble.result.stats", star.getInt("k"), star.getInt("damage")), w*.08f, h*.72f, h*.005f, w*.30f, 0xffd2eaff, false);
            model(g, trainer, w, h, .47f, .22f, .55f, time, drift);
            model(g, partner, w, h, .76f, .44f, .65f, time, drift);
        }
    }

    private static void model(GuiGraphics g, LivingEntity model, int w, int h, float x, float span, float height, float time, float drift) {
        if (model == null) return;
        float scale = Math.min(w * span * .75f / Math.max(.65f, model.getBbWidth()), h * height / Math.max(.6f, model.getBbHeight()));
        ArenaIntroOverlay.renderModel(g, model, 0, 0, w, h, w * (x + drift * .09f), h * .84f, scale,
                (long)(time * 50), 156 + Mth.sin(time * .034f) * 5, 1);
    }

    private static void word(GuiGraphics g, ResourceLocation texture, int x, int y, int width) {
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.blit(texture, x, y, width, width / 4, 0, 0, 1024, 256, 1024, 256);
    }

    private static void label(GuiGraphics g, Component text, float x, float y, float scale, float maxWidth, int color, boolean centered) {
        var font = Minecraft.getInstance().font;
        scale = Math.min(scale, maxWidth / Math.max(1, font.width(text)));
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, text, centered ? -font.width(text) / 2 : 0, 0, color);
        g.pose().popPose();
    }
}
