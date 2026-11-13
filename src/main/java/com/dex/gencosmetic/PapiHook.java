package com.dex.gencosmetic;

import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * {@code %gencosmetic_tag%} (space + selected tag, shown after the name; "" when none), {@code %gencosmetic_rankcolor%} (colour code of the
 * chosen rank colour, "" when none), {@code %gencosmetic_rank%} (the rank prefix recoloured with it, else the prefix
 * as it is - {@code rank-placeholder} of cosmetics.yml).
 */
public final class PapiHook extends PlaceholderExpansion {

    private final GenCosmeticPlugin plugin;

    PapiHook(GenCosmeticPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "gencosmetic";
    }

    @Override
    public String getAuthor() {
        return "Dex";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (player == null) return "";
        return switch (params.toLowerCase()) {
            case "tag" -> plugin.cosmetics().tag(player.getUniqueId());
            case "rankcolor" -> plugin.cosmetics().rankColor(player.getUniqueId());
            // glow colour code (&c...), "" without glow: end of TAB's tagprefix so the TAB team gets this colour
            case "glowcolor" -> plugin.cosmetics().glowColor(player.getUniqueId());
            case "rank" -> {
                String ph = plugin.data().str("rank-placeholder", "%luckperms_prefix%");
                String prefix = player instanceof Player p ? PlaceholderAPI.setPlaceholders(p, ph) : "";
                String color = plugin.cosmetics().rankColor(player.getUniqueId());
                if (color.isEmpty()) yield prefix;
                yield color + com.dex.gencore.util.Text.plain(prefix);
            }
            default -> null;
        };
    }
}
