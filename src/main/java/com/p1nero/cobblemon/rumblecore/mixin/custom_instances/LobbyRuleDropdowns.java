package com.p1nero.cobblemon.rumblecore.mixin.custom_instances;

import com.p1nero.cobblemon.rumblecore.client.ui.ore.OreTheme;
import com.p1nero.misc.custom_instances.client.widget.FantasyButton;
import net.minecraft.client.gui.GuiGraphics;
import com.p1nero.cobblemon.rumblecore.combat.arena.ArenaRules;
import com.p1nero.misc.custom_instances.client.screen.FantasyScreen;
import com.p1nero.misc.custom_instances.client.screen.LobbyScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.nbt.CompoundTag;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LobbyScreen.class, remap = false)
abstract class LobbyRuleDropdowns extends FantasyScreen {
    @Shadow private int menu;
    @Shadow @Final private boolean compact;
    @Shadow private FantasyButton pulseTarget;
    @Unique private boolean rumble$hard, rumble$skillsOnly;
    private LobbyRuleDropdowns(Component title) { super(title); }

    @Unique private Button rumble$anchor;
    @Unique private Button[] rumble$options;
    @Unique private int rumble$cursor;

    // Custom Instances builds its creation form in menu 1. Keep its password and capacity widgets live.
    @Inject(method = "init", at = @At("TAIL"))
    private void rumble$addDropdowns(CallbackInfo ci) {
        rumble$options = null;
        rumble$anchor = null;
        if (menu != 1) return;
        // Use the space between the capacity/friendly-fire row and the Back button.
        int y = rumble$firstRow();
        int w = Math.min(240, panelWidth - 32);
        int inputWidth = w * 2 / 3;
        int x = width / 2 + w / 2 - inputWidth;
        rumble$dropdown(x, y, inputWidth, true);
        rumble$dropdown(x, y + 24, inputWidth, false);
        if (pulseTarget != null) pulseTarget.setY(y + 49);
    }

    @Unique private int rumble$firstRow() { return top + (compact ? 129 : 154); }

    @Inject(method = "render", at = @At("TAIL"))
    private void rumble$labels(GuiGraphics g, int mx, int my, float partial, CallbackInfo ci) {
        if (menu != 1) return;
        int x = width / 2 - Math.min(240, panelWidth - 32) / 2;
        g.drawString(font, Component.translatable("rumble.rules.difficulty"), x, rumble$firstRow() + 6, OreTheme.TEXT, false);
        g.drawString(font, Component.translatable("rumble.rules.basic_label"), x, rumble$firstRow() + 30, OreTheme.TEXT, false);
    }

    @Unique private static Component rumble$label(boolean difficulty, boolean high) {
        String key = difficulty ? (high ? "hard_short" : "easy_short") : (high ? "skills" : "basic");
        return Component.translatable("rumble.rules." + key);
    }

    @Unique private void rumble$dropdown(int x, int y, int w, boolean difficulty) {
        boolean current = difficulty ? rumble$hard : rumble$skillsOnly;
        addRenderableWidget(OreTheme.roomOption(x, y, w, 20, rumble$label(difficulty, current).copy().append("  ▾"), false, anchor -> {
            rumble$anchor = anchor;
            int listY = y + 58 <= height ? y + 20 : y - 38;
            rumble$options = new Button[2];
            for (int i = 0; i < 2; i++) {
                boolean high = i == 1;
                Component label = rumble$label(difficulty, high);
                rumble$options[i] = addRenderableWidget(OreTheme.roomOption(x, listY + 19 * i, w, 19, label,
                        high == (difficulty ? rumble$hard : rumble$skillsOnly), choice -> {
                            if (difficulty) rumble$hard = high;
                            else rumble$skillsOnly = high;
                            anchor.setMessage(label.copy().append("  ▾"));
                            rumble$closeList();
                        }));
            }
            rumble$cursor = (difficulty ? rumble$hard : rumble$skillsOnly) ? 1 : 0;
            setFocused(rumble$options[rumble$cursor]);
        }));
    }

    @Unique private void rumble$closeList() {
        for (Button option : rumble$options) removeWidget(option);
        rumble$options = null;
        setFocused(rumble$anchor);
        rumble$anchor = null;
    }

    // A list may overlap Create or Back. Dispatch to its own rows before the underlying form.
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void rumble$clickList(double x, double y, int button, CallbackInfoReturnable<Boolean> cir) {
        if (rumble$options == null) return;
        for (Button option : rumble$options) if (option.mouseClicked(x, y, button)) {
            cir.setReturnValue(true);
            return;
        }
        rumble$closeList();
        cir.setReturnValue(true);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (rumble$options == null) return super.keyPressed(key, scan, modifiers);
        switch (key) {
            case GLFW.GLFW_KEY_ESCAPE -> rumble$closeList();
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_TAB -> {
                rumble$cursor = 1 - rumble$cursor;
                setFocused(rumble$options[rumble$cursor]);
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE -> rumble$options[rumble$cursor].onPress();
        }
        return true;
    }
    // This lambda submits both create and join. Scope the extra fields to the create form.
    @ModifyArg(method = "lambda$init$13", at = @At(value = "INVOKE", target = "Lcom/p1nero/misc/custom_instances/network/InstanceNetwork;request(Ljava/lang/String;Ljava/util/UUID;Lnet/minecraft/nbt/CompoundTag;)V"), index = 2)
    private CompoundTag rumble$writeRules(CompoundTag data) {
        if (menu == 1) new ArenaRules(rumble$hard, rumble$skillsOnly).write(data);
        return data;
    }
}
