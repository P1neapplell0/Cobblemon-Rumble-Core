package com.p1nero.cobblemon.rumblecore.client.combat;

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.mojang.logging.LogUtils;
import com.p1nero.cceib.api.HallOfFameApi;
import com.p1nero.cceib.client.halloffame.HallOfFameCinematicManager;
import com.p1nero.cceib.client.halloffame.HallOfFameCinematicScreen;
import com.p1nero.cobblemon.rumblecore.CobblemonRumbleCore;
import com.p1nero.cobblemon.rumblecore.combat.arena.HallOfFame;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;

/** Connects the story's completion token to the optional Cinematics 1.5 Hall of Fame API. */
@EventBusSubscriber(modid = CobblemonRumbleCore.MOD_ID, value = Dist.CLIENT)
public final class ChampionCeremony {
    private record Playing(HallOfFame.Show packet, ClientLevel level) {}
    private static final DefaultArtifactVersion API_VERSION = new DefaultArtifactVersion("1.5.0");
    private static Playing current;

    private ChampionCeremony() {}

    static boolean play(HallOfFame.Show packet) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null
                || ModList.get().getModContainerById("cobblemoncinematics")
                .filter(mod -> mod.getModInfo().getVersion().compareTo(API_VERSION) >= 0).isEmpty()) return false;
        try {
            if (current != null) Native.stop();
            current = null;
            if (!Native.play(packet)) return false;
            current = new Playing(packet, minecraft.level);
            return true;
        } catch (RuntimeException | LinkageError error) {
            current = null;
            LogUtils.getLogger().warn("Unable to play the Cinematics Hall of Fame", error);
            return false;
        }
    }

    public static boolean isPlaying() {
        return current != null || Minecraft.getInstance().screen instanceof HallOfFameScreen screen && screen.isCeremony();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var playing = current;
        if (playing == null) return;
        var minecraft = Minecraft.getInstance();
        if (minecraft.level != playing.level() || minecraft.player == null || !minecraft.player.isAlive()) {
            clear();
            return;
        }
        if (Native.isPlaying()) return;
        current = null;
        var token = playing.packet().token();
        if (!HallOfFame.isPreview(token)) PacketDistributor.sendToServer(new HallOfFame.Finish(token));
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }

    private static void clear() {
        if (current == null) return;
        current = null;
        Native.stop();
    }

    // Keep all direct references to the optional dependency behind the version check.
    private static final class Native {
        static boolean play(HallOfFame.Show packet) {
            var minecraft = Minecraft.getInstance();
            // The champion record stores appearance and level as plain data. Reconstruct display
            // Pokémon locally so the ceremony can replay that team after the real party changes.
            var roster = packet.data().getList("roster", Tag.TAG_COMPOUND);
            var pokemon = new ArrayList<Pokemon>();
            for (int i = 0; i < Math.min(6, roster.size()); i++) {
                var entry = roster.getCompound(i);
                var id = ResourceLocation.tryParse(entry.getString("species"));
                var species = id == null ? null : PokemonSpecies.getByIdentifier(id);
                if (species == null) continue;
                var member = new Pokemon();
                member.setSpecies(species);
                member.setLevel(Math.clamp(entry.getInt("level"), 1, 100));
                var aspects = entry.getString("aspects");
                if (!aspects.isEmpty()) {
                    member.setForcedAspects(Set.copyOf(List.of(aspects.split(","))));
                    member.updateAspects();
                }
                pokemon.add(member);
            }
            var name = packet.data().getString("player");
            var trainer = name.isBlank() ? minecraft.player.getName() : Component.literal(name);
            if (isPlaying() || !HallOfFameApi.playClient(pokemon, trainer)) return false;
            minecraft.setScreen(new HallOfFameCinematicScreen());
            return true;
        }

        static boolean isPlaying() { return HallOfFameCinematicManager.INSTANCE.isPlaying(); }
        static void stop() { HallOfFameCinematicManager.INSTANCE.stop(); }
    }
}
