package com.dex.gencosmetic;

import com.dex.gencore.api.GenMenuApi;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.util.Text;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The cosmetics of {@code cosmetics.yml}: ownership (free, bought with Xu, or permission {@code permission}),
 * selection (one per type) kept in GenCore's lifetime profile ({@code cos.<type>.<id>}, {@code cos-sel.<type>} - the
 * same keys GenCore 0.3.0 used, so old data stays), and their effects: kill messages (+ colour), join messages, glow
 * (static or animated). Tags and rank colours are shown through placeholders.
 */
public final class Cosmetics implements Listener {

    public enum Type {
        TAGS("tags"), RANK_COLORS("rank-colors"), KILL_MESSAGES("kill-messages"), KILL_COLORS("kill-colors"),
        GLOW("glow"), JOIN_MESSAGES("join-messages");

        public final String key;

        Type(String key) {
            this.key = key;
        }
    }

    private final GenCosmeticPlugin plugin;
    /** Placeholder values, read from any thread. */
    private final ConcurrentHashMap<UUID, String> tagShown = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, String> rankColorShown = new ConcurrentHashMap<>();
    private int glowTick;
    /** player -> legacy code of the glow colour shown now ({@code %gencosmetic_glowcolor%}), any thread. */
    private final java.util.Map<UUID, String> glowCode = new java.util.concurrent.ConcurrentHashMap<>();
    private TabGlow tabGlow;

    private TabGlow tabGlow() {
        if (tabGlow == null) tabGlow = new TabGlow(plugin.getLogger());
        return tabGlow;
    }

    public Cosmetics(GenCosmeticPlugin plugin) {
        this.plugin = plugin;
    }

    private Cfg cfg() {
        return plugin.data();
    }

    public Cfg entry(Type t, String id) {
        return cfg().section(t.key + "." + id);
    }

    public List<String> ids(Type t) {
        return cfg().keys(t.key);
    }

    /** {@code exclusive: true}: made for one player (rank CUSTOM), never from a random phiếu, hidden from others. */
    public boolean exclusive(Type t, String id) {
        Cfg e = entry(t, id);
        return e != null && e.bool("exclusive", false);
    }

    /** The ids the player may see in the menu: all but the exclusive ones of somebody else. */
    public List<String> visibleIds(Player p, Type t) {
        List<String> out = new ArrayList<>(ids(t));
        out.removeIf(id -> exclusive(t, id) && !owns(p, t, id));
        return out;
    }

    /**
     * Price in Xu, -1 = not sold. A rarity listed in {@code not-for-sale.<type>} is never sold (legendary tags, epic
     * kill / join messages: owner 27/11/2026); else the item's {@code price}, the {@code rarity-price.<type>.<rarity>},
     * then {@code default-price.<type>}.
     */
    public long price(Type t, String id) {
        Cfg e = entry(t, id);
        if (e == null) return -1;
        String r = e.str("rarity", "").toLowerCase(Locale.ROOT);
        if (!r.isEmpty()) {
            for (String x : cfg().list("not-for-sale." + t.key)) if (x.trim().equalsIgnoreCase(r)) return -1;
        }
        if (e.has("price")) return e.longValue("price", 0);
        if (!r.isEmpty() && cfg().has("rarity-price." + t.key + "." + r)) {
            return cfg().longValue("rarity-price." + t.key + "." + r, 0);
        }
        return cfg().longValue("default-price." + t.key, 0);
    }

    /** Shown name of an item's rarity (menu.yml goldshop.rarities), "" when it has none. */
    public String rarityName(Cfg e) {
        String r = e == null ? "" : e.str("rarity", "").toLowerCase(Locale.ROOT);
        return r.isEmpty() ? "" : plugin.menu().str("goldshop.rarities." + r, r);
    }

    public boolean owns(Player p, Type t, String id) {
        Cfg e = entry(t, id);
        if (e == null) return false;
        if (p.hasPermission("gencosmetic.admin")) return true;
        String perm = e.str("permission", "");
        if (!perm.isBlank() && p.hasPermission(perm)) return true;
        if (p.hasPermission("gencosmetic." + t.key + "." + id)) return true;
        if (GenMenuApi.profile(p.getUniqueId(), "cos." + t.key + "." + id) != null) return true;
        return price(t, id) == 0;
    }

    public void give(UUID p, Type t, String id) {
        GenMenuApi.profile(p, "cos." + t.key + "." + id, 1);
    }

    public void take(UUID p, Type t, String id) {
        GenMenuApi.profile(p, "cos." + t.key + "." + id, null);
    }

    public String selected(UUID p, Type t) {
        String id = GenMenuApi.profile(p, "cos-sel." + t.key);
        return id == null || entry(t, id) == null ? null : id;
    }

    public void select(Player p, Type t, String id) {
        GenMenuApi.profile(p.getUniqueId(), "cos-sel." + t.key, id);
        update(p);
    }

    public int owned(Player p, Type t, List<String> ids) {
        int n = 0;
        for (String id : ids) if (owns(p, t, id)) n++;
        return n;
    }

    // ------------------------------------------------------------------ placeholders

    /** Recomputes the placeholder values and the glow (main thread). */
    public void update(Player p) {
        UUID u = p.getUniqueId();
        String tag = selected(u, Type.TAGS);
        if (tag != null && owns(p, Type.TAGS, tag)) {
            tagShown.put(u, Text.fill(cfg().str("tag-format", " %tag%"), "tag", entry(Type.TAGS, tag).str("display", tag)));
        } else {
            tagShown.remove(u);
        }
        String rc = selected(u, Type.RANK_COLORS);
        if (rc != null && owns(p, Type.RANK_COLORS, rc)) rankColorShown.put(u, entry(Type.RANK_COLORS, rc).str("color", "&f"));
        else rankColorShown.remove(u);
        applyGlow(p);
    }

    public String tag(UUID p) {
        return tagShown.getOrDefault(p, "");
    }

    /** The chosen rank colour code, "" when none. */
    public String rankColor(UUID p) {
        return rankColorShown.getOrDefault(p, "");
    }

    // ------------------------------------------------------------------ effects

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) return;
        String style = selected(killer.getUniqueId(), Type.KILL_MESSAGES);
        if (style == null || !owns(killer, Type.KILL_MESSAGES, style)) return;
        List<String> lines = entry(Type.KILL_MESSAGES, style).list("messages");
        if (lines.isEmpty()) return;
        String nameColor = cfg().str("kill-colors-default", "&f");
        String cid = selected(killer.getUniqueId(), Type.KILL_COLORS);
        if (cid != null && owns(killer, Type.KILL_COLORS, cid)) nameColor = entry(Type.KILL_COLORS, cid).str("color", nameColor);
        String line = lines.get(ThreadLocalRandom.current().nextInt(lines.size()));
        event.deathMessage(Text.color(render(line, victim.getName(), killer.getName(), nameColor,
                textColor(entry(Type.KILL_MESSAGES, style)))));
    }

    /** "%victim% got microwaved by %killer%": names in the kill colour, the rest in {@code kill-text-color}. */
    /** Text colour of a kill message: its own {@code text-color}, else {@code kill-text-color}. */
    public String textColor(Cfg e) {
        String own = e == null ? "" : e.str("text-color", "");
        return own.isBlank() ? cfg().str("kill-text-color", "&f") : own;
    }

    public String render(String line, String victim, String killer, String nameColor, String text) {
        return text + line.replace("%victim%", nameColor + victim + text).replace("%killer%", nameColor + killer + text);
    }

    /** Written before a join message of an item ({@code join-prefix}, "[+]"): also in every preview. */
    public String joinPrefix() {
        return cfg().str("join-prefix", "&8[&a+&8] ");
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        update(p);
        String id = selected(p.getUniqueId(), Type.JOIN_MESSAGES);
        List<String> lines = id == null || !owns(p, Type.JOIN_MESSAGES, id) ? List.of()
                : entry(Type.JOIN_MESSAGES, id).list("messages");
        String line = lines.isEmpty() ? cfg().str("default-join-message", "&8[&a+&8] &e%player% &bvừa gia nhập chiến trường!")
                : joinPrefix() + lines.get(ThreadLocalRandom.current().nextInt(lines.size()));
        if (line.isEmpty()) return;
        event.joinMessage(Text.color(Text.fill(line, "player", p.getName())));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onQuit(PlayerQuitEvent event) {
        String quit = cfg().str("quit-message", "&8[&c-&8] &e%player% &bđã rời khỏi chiến trường!");
        if (!quit.isEmpty()) event.quitMessage(Text.color(Text.fill(quit, "player", event.getPlayer().getName())));
        tagShown.remove(event.getPlayer().getUniqueId());
        glowCode.remove(event.getPlayer().getUniqueId());
        tabGlow().forget(event.getPlayer().getUniqueId());
        rankColorShown.remove(event.getPlayer().getUniqueId());
    }

    /** The glowing flag can be lost on respawn / world change: set again a tick later. */
    @EventHandler
    public void onRespawn(org.bukkit.event.player.PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) applyGlow(p);
        });
    }

    @EventHandler
    public void onWorld(org.bukkit.event.player.PlayerChangedWorldEvent event) {
        applyGlow(event.getPlayer());
    }

    /** Animated glows change colour every {@code glow-animation-ticks}. */
    public void tickGlow() {
        glowTick++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            String id = selected(p.getUniqueId(), Type.GLOW);
            // every glow, not only animated ones: TAB loses the colour after /tab reload, set it again
            if (id != null) applyGlow(p);
        }
    }

    /** The glow colour as a legacy code ({@code &c}), "" without glow: put at the end of TAB's tagprefix. */
    public String glowColor(UUID p) {
        return glowCode.getOrDefault(p, "");
    }

    /**
     * Whether GenCosmetic puts players in its own scoreboard teams for the glow colour. The glow colour is the
     * colour of the player's team on the client; TAB (scoreboard-teams) puts everyone in its own team coloured
     * like the rank, which wins over these teams - the glow then showed the rank colour (overlord = purple).
     * {@code glow-teams: auto} = only without TAB; with TAB the colour goes to TAB's team through its API
     * ({@link TabGlow}).
     */
    private boolean ownTeams() {
        String mode = cfg().str("glow-teams", "auto").toLowerCase(Locale.ROOT);
        if (mode.equals("true")) return true;
        if (mode.equals("false")) return false;
        return !Bukkit.getPluginManager().isPluginEnabled("TAB");
    }

    private static String legacy(NamedTextColor c) {
        String[] names = {"black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
                "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white"};
        String codes = "0123456789abcdef";
        String n = NamedTextColor.NAMES.key(c);
        for (int i = 0; i < names.length; i++) if (names[i].equals(n)) return "&" + codes.charAt(i);
        return "&f";
    }

    /** Glow: the player glows; the colour = their team colour (own team, or TAB's team via the placeholder). */
    public void applyGlow(Player p) {
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        for (Team t : board.getTeams()) {
            if (t.getName().startsWith("gcglow_") && t.hasEntry(p.getName())) t.removeEntry(p.getName());
        }
        String id = selected(p.getUniqueId(), Type.GLOW);
        if (id == null || !owns(p, Type.GLOW, id)) {
            glowCode.remove(p.getUniqueId());
            p.setGlowing(false);
            tabGlow().apply(p, null);
            return;
        }
        Cfg e = entry(Type.GLOW, id);
        List<String> colors = new ArrayList<>(e.list("colors"));
        if (colors.isEmpty()) colors.add(e.str("color", "white"));
        String c = colors.get(glowTick % colors.size());
        NamedTextColor colour = NamedTextColor.NAMES.value(c.toLowerCase(Locale.ROOT));
        if (colour == null) colour = NamedTextColor.WHITE;
        glowCode.put(p.getUniqueId(), legacy(colour));
        p.setGlowing(true);
        if (!ownTeams()) {
            tabGlow().apply(p, legacy(colour));
            return;
        }
        String name = "gcglow_" + NamedTextColor.NAMES.key(colour);
        Team team = board.getTeam(name);
        if (team == null) {
            team = board.registerNewTeam(name);
            team.color(colour);
        }
        team.addEntry(p.getName());
        p.setGlowing(true);
    }

    public void clearGlow() {
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        for (Team t : new ArrayList<>(board.getTeams())) if (t.getName().startsWith("gcglow_")) t.unregister();
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.setGlowing(false);
            tabGlow().apply(p, null);
        }
    }
}
