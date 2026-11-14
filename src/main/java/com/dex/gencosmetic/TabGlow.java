package com.dex.gencosmetic;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Glow colour with TAB installed. The glow colour of a player is the colour of their scoreboard team, and TAB puts
 * everyone in its own team coloured from the last colour code of the nametag prefix (the rank colour). While a
 * player glows, their TAB prefix becomes "original prefix + glow colour code" through TAB's API (NameTagManager),
 * so TAB's team takes the glow colour; without glow the custom prefix is cleared (back to the rank colour).
 * Reflection: no compile dependency on TAB, nothing happens when TAB or its nametag feature is missing.
 */
final class TabGlow {

    private final Logger log;
    /** player -> custom prefix we set (to set it again after /tab reload, and not twice). */
    private final Map<UUID, String> applied = new ConcurrentHashMap<>();
    private boolean warned;
    /** TAB's API objects and methods, looked up once. */
    private Method getInstance;
    private Method getPlayer;
    private Method getNameTagManager;
    private Method getCustomPrefix;
    private Method setPrefix;
    private Method getOriginalRawPrefix;

    private void lookup(Object ntm) throws ReflectiveOperationException {
        if (setPrefix != null && setPrefix.getDeclaringClass().isInstance(ntm)) return;
        Class<?> tpClass = Class.forName("me.neznamy.tab.api.TabPlayer");
        getCustomPrefix = ntm.getClass().getMethod("getCustomPrefix", tpClass);
        setPrefix = ntm.getClass().getMethod("setPrefix", tpClass, String.class);
        getOriginalRawPrefix = ntm.getClass().getMethod("getOriginalRawPrefix", tpClass);
    }

    TabGlow(Logger log) {
        this.log = log;
    }

    static boolean present() {
        return Bukkit.getPluginManager().isPluginEnabled("TAB");
    }

    /** {@code code} = legacy colour ({@code &c}) while glowing, {@code null} = no glow. */
    void apply(Player p, String code) {
        if (!present()) return;
        try {
            if (getInstance == null) {
                Class<?> apiClass = Class.forName("me.neznamy.tab.api.TabAPI");
                getInstance = apiClass.getMethod("getInstance");
                getPlayer = apiClass.getMethod("getPlayer", UUID.class);
                getNameTagManager = apiClass.getMethod("getNameTagManager");
            }
            Object api = getInstance.invoke(null);
            if (api == null) return;
            Object tp = getPlayer.invoke(api, p.getUniqueId());
            Object ntm = getNameTagManager.invoke(api);
            if (tp == null || ntm == null) return;
            lookup(ntm);
            Method set = setPrefix;
            String current = (String) getCustomPrefix.invoke(ntm, tp);
            if (code == null) {
                String mine = applied.remove(p.getUniqueId());
                if (mine != null && mine.equals(current)) set.invoke(ntm, tp, null);
                return;
            }
            String raw = (String) getOriginalRawPrefix.invoke(ntm, tp);
            String want = (raw == null ? "" : raw) + code;
            if (want.equals(current)) {
                applied.put(p.getUniqueId(), want);
                return;
            }
            set.invoke(ntm, tp, want);
            applied.put(p.getUniqueId(), want);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            if (!warned) {
                warned = true;
                log.warning("Could not set the glow colour through TAB's API: " + ex);
            }
        }
    }

    void forget(UUID p) {
        applied.remove(p);
    }
}
