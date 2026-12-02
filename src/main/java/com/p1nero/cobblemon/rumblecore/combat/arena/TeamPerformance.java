package com.p1nero.cobblemon.rumblecore.combat.arena;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/** Match-owned combat log. Damage uses Pokémon HP; each life has its own assist window. */
final class TeamPerformance {
    private static final class Row {
        final String name;
        final int side;
        final boolean bot;
        final CompoundTag pokemon;
        final Map<UUID, Long> hits = new HashMap<>();
        int kills, deaths, assists;
        double damage, taken;
        Row(String name, int side, boolean bot, CompoundTag pokemon) {
            this.name = name;
            this.side = side;
            this.bot = bot;
            this.pokemon = pokemon.copy();
        }
    }
    private final Map<UUID, Row> rows = new LinkedHashMap<>();
    void add(UUID id, String name, int side, boolean bot, CompoundTag pokemon) {
        rows.putIfAbsent(id, new Row(name, side, bot, pokemon));
    }
    void damage(UUID source, UUID target, double amount, long now) {
        Row a = rows.get(source), b = rows.get(target);
        if (a == null || b == null || a.side == b.side || amount <= 0) return;
        a.damage += amount;
        b.taken += amount;
        b.hits.put(source, now);
    }
    CompoundTag knockout(UUID source, UUID target, long now) {
        Row victim = rows.get(target);
        if (victim == null) return null;
        Row killer = rows.get(source);
        if (killer == null || killer.side == victim.side) {
            source = victim.hits.entrySet().stream().filter(e -> now - e.getValue() <= 160)
                    .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
            killer = rows.get(source);
        }
        victim.deaths++;
        if (killer != null) {
            killer.kills++;
            for (var hit : victim.hits.entrySet()) if (!hit.getKey().equals(source) && now - hit.getValue() <= 160)
                rows.get(hit.getKey()).assists++;
        }
        victim.hits.clear();
        CompoundTag cue = new CompoundTag();
        cue.putString("killer", killer == null ? "—" : killer.name);
        cue.putString("victim", victim.name);
        cue.putInt("side", victim.side);
        return cue;
    }
    CompoundTag report(int winner, int[] score) {
        var data = new CompoundTag();
        data.putBoolean("scoreboard", true);
        data.putInt("winner", winner);
        data.putIntArray("score", score.clone());
        double peak = Math.max(1, rows.values().stream().mapToDouble(r -> r.damage).max().orElse(0));
        var list = new ArrayList<CompoundTag>();
        rows.forEach((id, r) -> {
            var entry = new CompoundTag();
            entry.putUUID("player", id);
            entry.putBoolean("bot", r.bot);
            entry.putString("name", r.name);
            entry.put("pokemon", r.pokemon.copy());
            entry.putInt("side", r.side);
            entry.putInt("k", r.kills); entry.putInt("d", r.deaths); entry.putInt("a", r.assists);
            entry.putInt("damage", (int)Math.round(r.damage)); entry.putInt("taken", (int)Math.round(r.taken));
            entry.putInt("rating", Math.clamp((int)Math.round(40 + 8*r.kills + 4*r.assists - 4*r.deaths + 30*r.damage/peak), 0, 100));
            list.add(entry);
        });
        list.sort(Comparator.<CompoundTag>comparingInt(r -> r.getInt("rating")).reversed()
                .thenComparing(Comparator.<CompoundTag>comparingInt(r -> r.getInt("damage")).reversed()).thenComparing(r -> r.getString("name")));
        list.stream().filter(r -> winner < 0 || r.getInt("side") == winner).findFirst().ifPresent(r -> r.putBoolean("mvp", true));
        var entries = new ListTag(); entries.addAll(list); data.put("rows", entries);
        return data;
    }
}
