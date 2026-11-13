package com.dex.gencosmetic;

import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.api.ShopEntry;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Goldshop &gt; Cosmetics categories of GenCosmetic (tags, glow, kill / join messages), Pika "voucher" look
 * (menu.yml {@code goldshop.<category>}). Buying unlocks the cosmetic at once.
 */
final class ShopSource {

    static final String[][] CATEGORIES = {
            {"tags", "TAGS"}, {"glow", "GLOW"}, {"kill-messages", "KILL_MESSAGES"}, {"join-messages", "JOIN_MESSAGES"}};

    private ShopSource() {
    }

    static void register(GenCosmeticPlugin plugin) {
        for (String[] c : CATEGORIES) {
            Cosmetics.Type t = Cosmetics.Type.valueOf(c[1]);
            GenMenuApi.registerShopCategory(c[0], p -> entries(plugin, c[0], t));
            // same button as the Cosmetics menu tab (item, name, colour)
            GenMenuApi.registerShopCategoryIcon(c[0], p -> Icons.of(plugin.menu(), "tabs." + c[0] + ".icon",
                    Material.PAPER));
        }
    }

    static void unregister() {
        for (String[] c : CATEGORIES) {
            GenMenuApi.registerShopCategory(c[0], null);
            GenMenuApi.registerShopCategoryIcon(c[0], null);
        }
    }

    private static List<ShopEntry> entries(GenCosmeticPlugin plugin, String key, Cosmetics.Type t) {
        Cfg menu = plugin.menu();
        String base = "goldshop." + key;
        List<ShopEntry> out = new ArrayList<>();
        Cosmetics cos = plugin.cosmetics();
        for (String id : cos.ids(t)) {
            Cfg e = cos.entry(t, id);
            long price = cos.price(t, id);
            if (e == null || price <= 0) continue;
            String name = e.str("name", id);
            String display = e.str("display", name);
            String rarity = e.str("rarity", "").toLowerCase(Locale.ROOT);
            String color = colorOf(e);
            Object[] ph = {"name", name, "display", display, "color", color,
                    "rarity", menu.str("goldshop.rarities." + rarity, rarity), "tier", e.str("tier", ""),
                    "desc", e.list("lore").isEmpty() ? "" : e.list("lore").get(0)};
            String title = Text.fill(menu.str(base + ".name", "%display%"), ph);
            List<String> lore = Text.fill(menu.list(base + ".lore"), ph);
            Material icon = Icons.material(menu.str(base + ".material", e.str("material", "PAPER")), Material.PAPER);
            if (t != Cosmetics.Type.TAGS) icon = Icons.material(e.str("material", icon.name()), icon);
            out.add(new ShopEntry(id, title, icon, lore, price, p -> cos.owns(p, t, id),
                    p -> cos.give(p.getUniqueId(), t, id)));
        }
        return out;
    }

    /** Glow colour name -> & code (first colour of an animated glow). */
    private static String colorOf(Cfg e) {
        List<String> cs = e.list("colors");
        String c = cs.isEmpty() ? e.str("color", "white") : cs.get(0);
        return switch (c.toLowerCase(Locale.ROOT)) {
            case "black" -> "&0";
            case "dark_blue" -> "&1";
            case "dark_green" -> "&2";
            case "dark_aqua" -> "&3";
            case "dark_red" -> "&4";
            case "dark_purple" -> "&5";
            case "gold" -> "&6";
            case "gray" -> "&7";
            case "dark_gray" -> "&8";
            case "blue" -> "&9";
            case "green" -> "&a";
            case "aqua" -> "&b";
            case "red" -> "&c";
            case "light_purple" -> "&d";
            case "yellow" -> "&e";
            default -> "&f";
        };
    }
}
