package com.dex.gencosmetic;

import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

/**
 * GenPvP cosmetics, drawn inside GenCore's main menu (Cosmetics group): Tags, Rank Color, Kill Messages (+ colours),
 * Glow, Join Messages. Bought with Xu, kept forever. GenColor adds the Chat / Nickname Colors tab.
 */
public final class GenCosmeticPlugin extends JavaPlugin {

    private static final List<String> TABS = List.of("tags", "kill-messages", "glow", "join-messages");

    private volatile Cfg data;
    private volatile Cfg menu;
    private volatile Cfg messages;
    private Cosmetics cosmetics;
    private Vouchers vouchers;
    private Object papi;

    @Override
    public void onEnable() {
        for (String f : new String[]{"cosmetics.yml", "menu.yml", "messages.yml"}) {
            if (!new File(getDataFolder(), f).exists()) saveResource(f, false);
        }
        reload();
        cosmetics = new Cosmetics(this);
        getServer().getPluginManager().registerEvents(cosmetics, this);
        vouchers = new Vouchers(this);
        getServer().getPluginManager().registerEvents(vouchers, this);
        getServer().getScheduler().runTaskTimer(this, cosmetics::tickGlow, 20L,
                Math.max(2, data.integer("glow-animation-ticks", 10)));
        Bukkit.getScheduler().runTask(this, () -> {
            String group = data.str("menu-group", "cosmetics");
            for (String t : TABS) {
                if (menu.section("tabs." + t) != null) GenMenuApi.registerTab(group, new GridTab(this, t));
            }
            for (Player p : Bukkit.getOnlinePlayers()) cosmetics.update(p);
            try {
                ShopSource.register(this);
            } catch (Throwable t) {
                getLogger().log(Level.WARNING, "Could not add the cosmetics to the Goldshop", t);
            }
        });
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                PapiHook hook = new PapiHook(this);
                if (hook.register()) papi = hook;
            } catch (Throwable t) {
                getLogger().log(Level.WARNING, "Could not register PlaceholderAPI expansion", t);
            }
        }
    }

    @Override
    public void onDisable() {
        try {
            for (String t : TABS) GenMenuApi.unregisterTab(t);
            GenMenuApi.unregisterTab("rank-color");
            ShopSource.unregister();
        } catch (Throwable ignored) {
            // GenCore already gone
        }
        if (cosmetics != null) cosmetics.clearGlow();
        if (papi != null) {
            try {
                ((PapiHook) papi).unregister();
            } catch (Throwable ignored) {
                // gone
            }
        }
    }

    public void reload() {
        data = Cfg.load(this, "cosmetics.yml");
        migrateLayout();
        menu = Cfg.load(this, "menu.yml");
        messages = Cfg.load(this, "messages.yml");
    }

    public Cfg data() {
        return data;
    }

    /**
     * Owner 29/11/2026: arrows to 29 / 35, the info button to 51 (the hopper filter takes 49). A menu.yml older than
     * layout-version 2 is moved once: only buttons still where the old layout had them (prev 48/49, next 51/52,
     * footer 50), anything edited by hand stays; a copy is kept as menu.yml.bak-layout.
     */
    private void migrateLayout() {
        java.io.File f = new java.io.File(getDataFolder(), "menu.yml");
        if (!f.isFile()) return;
        org.bukkit.configuration.file.YamlConfiguration y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(f);
        int version = y.getInt("layout-version", 1);
        String join = "tabs.join-messages.footer.51";
        // the join book is checked on its own (a server file could reach layout-version 3 without it): added once,
        // join-info-book: true marks it so a book removed by hand stays removed
        boolean needBook = !y.getBoolean("join-info-book", false) && y.isConfigurationSection("tabs.join-messages.footer")
                && !y.isSet(join);
        if (version >= 3 && !needBook) return;
        if (version < 2) moveButtons(y);
        // layout 3 (owner 30/11/2026): the info book of Thông báo khi vào (ô 51) when the server file has none there
        if (needBook) {
            try (var in = getResource("menu.yml")) {
                if (in != null) {
                    var bundled = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                            new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
                    if (bundled.isConfigurationSection(join)) {
                        y.createSection(join, bundled.getConfigurationSection(join).getValues(true));
                        y.set("join-info-book", true);
                    }
                }
            } catch (java.io.IOException ignored) {
                // keep going without it
            }
        }
        y.set("layout-version", 3);
        try {
            java.nio.file.Files.copy(f.toPath(), new java.io.File(getDataFolder(), "menu.yml.bak-layout").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            y.save(f);
            getLogger().info("menu.yml: layout updated (arrows 29 / 35, info 51, filter 49, join info book)");
        } catch (java.io.IOException ex) {
            getLogger().warning("Cannot update menu.yml layout: " + ex.getMessage());
        }
    }

    /** Layout 2: arrows 48/49 and 51/52 to 29 / 35, footer button 50 to 51. */
    private void moveButtons(org.bukkit.configuration.file.YamlConfiguration y) {
        org.bukkit.configuration.ConfigurationSection tabs = y.getConfigurationSection("tabs");
        if (tabs != null) {
            for (String id : tabs.getKeys(false)) {
                for (String base : java.util.List.of("tabs." + id, "tabs." + id + ".view2")) {
                    if (!y.isConfigurationSection(base)) continue;
                    int prev = y.getInt(base + ".prev", -1);
                    int next = y.getInt(base + ".next", -1);
                    if (prev == 48 || prev == 49) y.set(base + ".prev", 29);
                    if (next == 51 || next == 52) y.set(base + ".next", 35);
                    String foot = base + ".footer";
                    if (y.isConfigurationSection(foot + ".50") && !y.isSet(foot + ".51")) {
                        Object button = y.get(foot + ".50");
                        y.set(foot + ".50", null);
                        y.set(foot + ".51", button);
                    }
                }
            }
        }
    }

    public Cfg menu() {
        return menu;
    }

    public Cosmetics cosmetics() {
        return cosmetics;
    }

    public void messages(CommandSender to, String key, Object... ph) {
        String prefix = messages.str("prefix", "");
        // the Cosmetic tag of an older jar, untouched: the GenPvP prefix
        if (prefix.equals("&8(&#FF6EC7Cosmetic&8) ") || prefix.equals("&8(&#E09A00G&#E6AA1Ce&#ECB938n&#F3C954P&#F9D870v&#FFE88CP&8) ")
                || prefix.equals("&8(&#E09A00G&#E6AA1CE&#ECB938N&#F3C954P&#F9D870V&#FFE88CP&8) ")
                || prefix.equals("&8&l(&#E09A00&lG&#E6AA1C&le&#ECB938&ln&#F3C954&lP&#F9D870&lv&#FFE88C&lP&8&l)&8 ") || prefix.equals("&8(&#E09A00&lG&#E6AA1C&le&#ECB938&ln&#F3C954&lP&#F9D870&lv&#FFE88C&lP&8)&8 ") || prefix.equals("&8(&#E09A00&lG&#E6AA1C&le&#ECB938&ln&#F3C954&lP&#F9D870&lv&#FFE88C&lP&8)  ")) prefix = "&8(&#E09A00&lG&#E6AA1C&le&#ECB938&ln&#F3C954&lP&#F9D870&lv&#FFE88C&lP&8) ";
        for (String line : messages.list(key)) {
            if (!line.isEmpty()) to.sendMessage(Text.color(prefix + Text.fill(line, ph)));
        }
    }

    // ------------------------------------------------------------------ commands

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (command.getName().equalsIgnoreCase("tags")) {
            if (s instanceof Player p) GenMenuApi.openTab(p, "tags");
            return true;
        }
        if (!s.hasPermission("gencosmetic.admin")) {
            messages(s, "no-permission");
            return true;
        }
        String sub = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                reload();
                for (Player p : Bukkit.getOnlinePlayers()) cosmetics.update(p);
                messages(s, "reloaded");
            }
            case "give", "take" -> {
                if (a.length < 4) break;
                OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(a[1]);
                Cosmetics.Type type = null;
                for (Cosmetics.Type t : Cosmetics.Type.values()) if (t.key.equalsIgnoreCase(a[2])) type = t;
                if (target == null || type == null || cosmetics.entry(type, a[3]) == null) {
                    messages(s, "admin-bad-args");
                    return true;
                }
                if (sub.equals("give")) cosmetics.give(target.getUniqueId(), type, a[3]);
                else cosmetics.take(target.getUniqueId(), type, a[3]);
                if (target.getPlayer() != null) cosmetics.update(target.getPlayer());
                messages(s, "admin-done", "player", a[1], "type", type.key, "id", a[3]);
                return true;
            }
            case "randomitem" -> {
                if (a.length < 3) break;
                Player target = Bukkit.getPlayerExact(a[1]);
                Cosmetics.Type type = null;
                for (Cosmetics.Type t : Cosmetics.Type.values()) if (t.key.equalsIgnoreCase(a[2])) type = t;
                if (type == null) {
                    messages(s, "admin-bad-args");
                    return true;
                }
                if (target == null) {
                    messages(s, "voucher-offline");
                    return true;
                }
                int amount = 1;
                try {
                    if (a.length > 3) amount = Math.max(1, Math.min(64, Integer.parseInt(a[3])));
                } catch (NumberFormatException ignored) {
                    // 1
                }
                for (var left : target.getInventory().addItem(vouchers.createRandom(type, amount)).values()) {
                    target.getWorld().dropItemNaturally(target.getLocation(), left);
                }
                messages(s, "voucher-given", "player", target.getName(), "amount", amount, "type", vouchers.typeName(type),
                        "name", "?");
                return true;
            }
            case "item" -> {
                if (a.length < 4) break;
                Player target = Bukkit.getPlayerExact(a[1]);
                Cosmetics.Type type = null;
                for (Cosmetics.Type t : Cosmetics.Type.values()) if (t.key.equalsIgnoreCase(a[2])) type = t;
                if (type == null || cosmetics.entry(type, a[3]) == null) {
                    messages(s, "admin-bad-args");
                    return true;
                }
                if (target == null) {
                    messages(s, "voucher-offline");
                    return true;
                }
                int amount = 1;
                try {
                    if (a.length > 4) amount = Math.max(1, Math.min(64, Integer.parseInt(a[4])));
                } catch (NumberFormatException ignored) {
                    // 1
                }
                var item = vouchers.create(type, a[3], amount);
                // full inventory: the rest drops at his feet
                for (var left : target.getInventory().addItem(item).values()) {
                    target.getWorld().dropItemNaturally(target.getLocation(), left);
                }
                Cfg e = cosmetics.entry(type, a[3]);
                messages(s, "voucher-given", "player", target.getName(), "amount", amount, "type", vouchers.typeName(type),
                        "name", e.str("display", e.str("name", a[3])));
                return true;
            }
            default -> {
            }
        }
        messages(s, "admin-help");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String alias, String[] a) {
        List<String> out = new ArrayList<>();
        if (!command.getName().equalsIgnoreCase("gencosmetic") || !s.hasPermission("gencosmetic.admin")) return out;
        if (a.length == 1) out.addAll(List.of("reload", "give", "take", "item", "randomitem"));
        else if (a.length == 2) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        else if (a.length == 3) for (Cosmetics.Type t : Cosmetics.Type.values()) out.add(t.key);
        else if (a.length == 4) {
            for (Cosmetics.Type t : Cosmetics.Type.values()) if (t.key.equalsIgnoreCase(a[2])) out.addAll(cosmetics.ids(t));
        } else if (a.length == 4 && a[0].equalsIgnoreCase("randomitem")) {
            out.addAll(List.of("1", "2", "5"));
        } else if (a.length == 5 && a[0].equalsIgnoreCase("item")) {
            out.addAll(List.of("1", "5", "10", "64"));
        }
        String last = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
