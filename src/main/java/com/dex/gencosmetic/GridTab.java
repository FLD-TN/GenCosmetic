package com.dex.gencosmetic;

import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.menu.MenuTab;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * One cosmetic tab of GenCore's menu, laid out by {@code menu.yml tabs.<id>} (Pika layouts): item slots, page arrows,
 * footer buttons (info / goldshop / another view / a tab), the category row of the tags tab, and an optional second
 * view (kill message colours). Pages are kept per viewer and shown in the title.
 */
public final class GridTab implements MenuTab {

    private final GenCosmeticPlugin plugin;
    private final String id;
    private final Map<UUID, Integer> pages = new HashMap<>();
    private final Map<UUID, String> category = new HashMap<>();
    /** Viewers looking at the second view ({@code view2}). */
    private final Map<UUID, Boolean> second = new HashMap<>();
    /** Owned filter (owner 29/11/2026): 0 = all, 1 = owned, 2 = not owned; kept while the viewer stays on the tab. */
    private final Map<UUID, Integer> filter = new HashMap<>();
    private static final String[] FILTERS = {"all", "owned", "not-owned"};

    public GridTab(GenCosmeticPlugin plugin, String id) {
        this.plugin = plugin;
        this.id = id;
    }

    private Cfg menu() {
        return plugin.menu();
    }

    /** tabs.<id> or tabs.<id>.view2 for the second view. */
    private String base(Player p) {
        return "tabs." + id + (second.getOrDefault(p.getUniqueId(), false) ? ".view2" : "");
    }

    private Cosmetics.Type type(Player p) {
        String t = menu().str(base(p) + ".type", menu().str("tabs." + id + ".type", "tags"));
        for (Cosmetics.Type x : Cosmetics.Type.values()) if (x.key.equalsIgnoreCase(t)) return x;
        return Cosmetics.Type.TAGS;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public void left(Player viewer) {
        pages.remove(viewer.getUniqueId());
        category.remove(viewer.getUniqueId());
        second.remove(viewer.getUniqueId());
        filter.remove(viewer.getUniqueId());
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(menu(), "tabs." + id + ".icon", Material.NAME_TAG);
    }

    private List<Integer> slots(Player p) {
        List<Integer> out = new ArrayList<>();
        List<String> raw = menu().list(base(p) + ".slots");
        if (raw.isEmpty()) raw = menu().list("tabs." + id + ".slots");
        for (String s : raw) {
            try {
                out.add(Integer.parseInt(s.trim()));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        return out;
    }

    private List<String> entries(Player p) {
        int f = filter.getOrDefault(p.getUniqueId(), 0);
        List<String> list = byCategory(p);
        if (f == 0) return list;
        Cosmetics.Type t = type(p);
        List<String> out = new ArrayList<>();
        for (String e : list) if (plugin.cosmetics().owns(p, t, e) == (f == 1)) out.add(e);
        return out;
    }

    private List<String> byCategory(Player p) {
        Cosmetics.Type t = type(p);
        List<String> all = plugin.cosmetics().visibleIds(p, t);
        String cat = category.get(p.getUniqueId());
        if (cat == null || menu().section(base(p) + ".categories") == null) return all;
        String rarity = menu().str(base(p) + ".categories." + cat + ".rarity", "all");
        if (rarity.equalsIgnoreCase("all")) return all;
        List<String> out = new ArrayList<>();
        for (String e : all) {
            if (rarity.equalsIgnoreCase(plugin.cosmetics().entry(t, e).str("rarity", ""))) out.add(e);
        }
        return out;
    }

    private int pageCount(Player p) {
        int per = Math.max(1, slots(p).size());
        return Math.max(1, (entries(p).size() + per - 1) / per);
    }

    @Override
    public String title(Player viewer) {
        String t = menu().str(base(viewer) + ".title", id);
        int pc = pageCount(viewer);
        if (pc <= 1 && !menu().bool(base(viewer) + ".always-page", false)) return t;
        return t + Text.fill(menu().str(base(viewer) + ".page-format", " (Trang %page%/%pages%)"),
                "page", pages.getOrDefault(viewer.getUniqueId(), 0) + 1, "pages", pc);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(Player viewer, int ignored, Pane pane) {
        UUID u = viewer.getUniqueId();
        Cosmetics.Type t = type(viewer);
        if (menu().section(base(viewer) + ".categories") != null) drawCategories(viewer, pane);
        List<Integer> slots = slots(viewer);
        List<String> all = entries(viewer);
        int pc = pageCount(viewer);
        int page = Math.max(0, Math.min(pages.getOrDefault(u, 0), pc - 1));
        String sel = plugin.cosmetics().selected(u, t);
        for (int i = 0; i < slots.size(); i++) {
            int index = page * slots.size() + i;
            if (index >= all.size()) break;
            String e = all.get(index);
            pane.slot(slots.get(i), item(viewer, t, e, e.equals(sel)), click -> {
                if (click == ClickType.LEFT) click(viewer, t, e, pane);
            });
        }
        int prev = menu().integer("tabs." + id + ".prev", 29);
        int next = menu().integer("tabs." + id + ".next", 35);
        if (page > 0) pane.slot(prev, Icons.of(menu(), "prev", Material.ARROW), click -> {
            pages.put(u, page - 1);
            pane.redraw();
        });
        if (page + 1 < pc) pane.slot(next, Icons.of(menu(), "next", Material.ARROW), click -> {
            pages.put(u, page + 1);
            pane.redraw();
        });
        drawFilter(viewer, pane);
        Cfg footer = menu().section(base(viewer) + ".footer");
        if (footer == null) footer = menu().section("tabs." + id + ".footer");
        if (footer != null) {
            for (String key : footer.keys()) {
                int slot;
                try {
                    slot = Integer.parseInt(key.trim());
                } catch (NumberFormatException ex) {
                    continue;
                }
                Cfg b = footer.section(key);
                if (b == null) continue;
                String action = b.str("action", "");
                ItemStack icon = Icons.of(Icons.material(b.str("material", "BOOK"), Material.BOOK), b.str("name", ""), b.list("lore"));
                pane.slot(slot, icon, click -> action(viewer, action, pane));
            }
        }
    }

    /** The hopper (menu.yml filter): left = next mode, right = previous; the page goes back to 1. */
    private void drawFilter(Player p, Pane pane) {
        if (!menu().bool("filter.enabled", true)) return;
        UUID u = p.getUniqueId();
        int cur = filter.getOrDefault(u, 0);
        List<String> lore = new ArrayList<>();
        for (String line : menu().list("filter.lore")) {
            if (!line.contains("%modes%")) {
                lore.add(line);
                continue;
            }
            for (int i = 0; i < FILTERS.length; i++) {
                String name = menu().str("filter.modes." + FILTERS[i], FILTERS[i]);
                lore.add(Text.fill(menu().str(i == cur ? "filter.active" : "filter.inactive",
                        i == cur ? "&a&l◦&a %mode%" : "&7&l◦&7 %mode%"), "mode", name));
            }
        }
        String mode = menu().str("filter.modes." + FILTERS[cur], FILTERS[cur]);
        ItemStack icon = Icons.of(Icons.material(menu().str("filter.material", "HOPPER"), Material.HOPPER),
                Text.fill(menu().str("filter.name", "&#7FDBFFBộ lọc &8(%mode%&8)"), "mode", mode), lore);
        pane.slot(menu().integer("filter.slot", 49), icon, click -> {
            int n = click == ClickType.RIGHT ? (cur + FILTERS.length - 1) % FILTERS.length : (cur + 1) % FILTERS.length;
            filter.put(u, n);
            pages.put(u, 0);
            pane.redraw();
        });
    }

    private void action(Player p, String action, Pane pane) {
        UUID u = p.getUniqueId();
        if (action.equals("goldshop")) pane.openTab(menu().str("goldshop-tab", "xushop:ranks"));
        else if (action.equals("view2")) {
            second.put(u, true);
            pages.put(u, 0);
            pane.redraw();
        } else if (action.equals("view1")) {
            second.remove(u);
            pages.put(u, 0);
            pane.redraw();
        } else if (action.startsWith("tab:")) pane.openTab(action.substring(4));
        else if (action.startsWith("command:")) {
            p.closeInventory();
            Bukkit.dispatchCommand(p, action.substring(8));
        }
    }

    private void drawCategories(Player p, Pane pane) {
        Cfg cats = menu().section(base(p) + ".categories");
        if (cats == null) return;
        UUID u = p.getUniqueId();
        String current = category.getOrDefault(u, cats.keys().isEmpty() ? null : cats.keys().get(0));
        ItemStack gray = Icons.filler(Icons.material(menu().str("tabs." + id + ".marker", "GRAY_STAINED_GLASS_PANE"),
                Material.GRAY_STAINED_GLASS_PANE));
        ItemStack lit = Icons.filler(Icons.material(menu().str("tabs." + id + ".marker-selected",
                "LIME_STAINED_GLASS_PANE"), Material.LIME_STAINED_GLASS_PANE));
        // tabs.<id>.bar-slots of menu.yml (slots of the default frame), default the row under the categories
        List<String> bar = menu().list("tabs." + id + ".bar-slots");
        if (bar.isEmpty()) for (int s = 11; s <= 17; s++) pane.slot(s, gray, null);
        else for (String s : bar) {
            try {
                pane.slot(Integer.parseInt(s.trim()), gray, null);
            } catch (NumberFormatException ignored) {
                // not a slot
            }
        }
        Cosmetics.Type t = type(p);
        for (String key : cats.keys()) {
            Cfg c = cats.section(key);
            if (c == null) continue;
            String rarity = c.str("rarity", "all");
            List<String> ids = new ArrayList<>();
            for (String e : plugin.cosmetics().visibleIds(p, t)) {
                if (rarity.equalsIgnoreCase("all") || rarity.equalsIgnoreCase(plugin.cosmetics().entry(t, e).str("rarity", ""))) ids.add(e);
            }
            // a rarity no tag has any more (seasonal / special of an older menu.yml) is not shown
            if (ids.isEmpty() && !rarity.equalsIgnoreCase("all")) continue;
            int slot = c.integer("slot", 2);
            if (key.equals(current)) pane.slot(slot + 9, lit, null);
            pane.slot(slot, Icons.of(cats, key, Material.WHITE_CONCRETE, "owned", plugin.cosmetics().owned(p, t, ids),
                    "total", ids.size()), click -> {
                category.put(u, key);
                pages.put(u, 0);
                pane.redraw();
            });
        }
    }

    private ItemStack item(Player p, Cosmetics.Type t, String e, boolean selected) {
        Cfg c = plugin.cosmetics().entry(t, e);
        boolean owned = plugin.cosmetics().owns(p, t, e);
        long price = plugin.cosmetics().price(t, e);
        String color = c.str("color", "");
        Object[] ph = new Object[]{"name", c.str("name", e), "display", c.str("display", c.str("name", e)), "price",
                Numbers.grouped(Math.max(0, price)), "color", color.startsWith("&") ? color : "", "player", p.getName(),
                "rank", rank(p), "rarity", plugin.cosmetics().rarityName(c), "tier", plugin.cosmetics().rarityName(c)};
        String gcolor = "";
        String gpreview = "";
        if (t == Cosmetics.Type.GLOW) {
            List<String> cs = new ArrayList<>(c.list("colors"));
            if (cs.isEmpty()) cs.add(c.str("color", "white"));
            gcolor = legacy(cs.get(0));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < cs.size(); i++) {
                if (i > 0) sb.append(" &8> ");
                sb.append(legacy(cs.get(i))).append(p.getName());
            }
            gpreview = sb.toString();
        }
        Object[] more = {"gcolor", gcolor, "gpreview", gpreview};
        Object[] all = new Object[ph.length + more.length];
        System.arraycopy(ph, 0, all, 0, ph.length);
        System.arraycopy(more, 0, all, ph.length, more.length);
        ph = all;
        String b = base(p) + ".item";
        List<String> lore = new ArrayList<>();
        for (String line : menu().list(b + ".lore")) {
            if (line.trim().equals("%messages%")) {
                for (String m : c.list("messages")) lore.addAll(List.of(messageLine(t, c, m, p).split("\n")));
            } else if (line.trim().equals("%lore%")) {
                lore.addAll(Text.fill(c.list("lore"), ph));
            } else {
                lore.add(Text.fill(line, ph));
            }
        }
        String state = selected ? "selected" : owned ? "owned" : price > 0 ? "buy" : "locked";
        lore.addAll(Text.fill(menu().list(b + ".state-" + state), ph));
        // owned: entry material-owned > menu material-owned > entry material > menu material
        String mat = c.str("material", menu().str(b + ".material", "PAPER"));
        if (owned) mat = c.str("material-owned", menu().str(b + ".material-owned", mat));
        Material m = Icons.material(mat, Material.PAPER);
        ItemStack icon = Icons.of(m, Text.fill(menu().str(b + ".name", "%name%"), ph), lore);
        if (m == Material.PLAYER_HEAD && icon.getItemMeta() instanceof SkullMeta sm) {
            com.dex.gencore.util.Heads.owner(sm, p.getUniqueId(), p.getName());
            icon.setItemMeta(sm);
        }
        if (selected) {
            ItemMeta meta = icon.getItemMeta();
            meta.setEnchantmentGlintOverride(true);
            icon.setItemMeta(meta);
        }
        return icon;
    }

    private String messageLine(Cosmetics.Type t, Cfg c, String m, Player p) {
        if (t == Cosmetics.Type.JOIN_MESSAGES) return plugin.cosmetics().joinPrefix() + Text.fill(m, "player", p.getName());
        return plugin.cosmetics().render(m, menu().str("preview-victim", "Người chơi"), p.getName(),
                plugin.data().str("kill-colors-default", "&f"), plugin.cosmetics().textColor(c));
    }

    /** The rank prefix without colours ({@code rank-placeholder}), for the rank colour preview. */
    private String rank(Player p) {
        String ph = plugin.data().str("rank-placeholder", "%luckperms_prefix%");
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return "Rank";
        try {
            String v = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(p, ph);
            v = Text.plain(v).replace("[", "").replace("]", "").trim();
            return v.isEmpty() || v.equals(ph) ? "Rank" : v;
        } catch (Throwable ex) {
            return "Rank";
        }
    }

    private void click(Player p, Cosmetics.Type t, String e, Pane pane) {
        Cosmetics cos = plugin.cosmetics();
        Cfg c = cos.entry(t, e);
        if (c == null) return;
        if (e.equals(cos.selected(p.getUniqueId(), t))) {
            cos.select(p, t, null);
            plugin.messages(p, "cleared");
            pane.redraw();
            return;
        }
        if (cos.owns(p, t, e)) {
            cos.select(p, t, e);
            plugin.messages(p, "selected", "name", c.str("display", c.str("name", e)));
            pane.redraw();
            return;
        }
        long price = cos.price(t, e);
        if (price <= 0) {
            plugin.messages(p, "locked");
            return;
        }
        pane.confirm("buy", c.str("display", c.str("name", e)), "&e" + Numbers.grouped(price) + " Xu", () -> {
            if (!GenMenuApi.takeXu(p, price)) return;
            cos.give(p.getUniqueId(), t, e);
            cos.select(p, t, e);
            plugin.messages(p, "bought", "name", c.str("display", c.str("name", e)), "price", Numbers.grouped(price));
        });
    }

    /** Minecraft colour name (glow) -> &amp; code. */
    private static String legacy(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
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
