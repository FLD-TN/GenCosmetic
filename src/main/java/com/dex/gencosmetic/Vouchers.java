package com.dex.gencosmetic;

import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * Phiếu cosmetic (owner 27/11/2026, like GenColor's colour vouchers): {@code /gencosmetic item} hands out an item
 * (gift, crate reward); right click unlocks that cosmetic and uses one phiếu. Already owned = nothing taken. Known by
 * hidden data ({@code gencosmetic:voucher} = {@code <type>:<id>}), never by its name or lore, so menu.yml texts can change.
 */
final class Vouchers implements Listener {

    private final GenCosmeticPlugin plugin;
    private final NamespacedKey key;

    Vouchers(GenCosmeticPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "voucher");
    }

    private Cfg menu() {
        return plugin.menu();
    }

    String typeName(Cosmetics.Type t) {
        return menu().str("voucher.types." + t.key, t.key);
    }

    /** The phiếu of one cosmetic, null when the cosmetic does not exist. */
    ItemStack create(Cosmetics.Type t, String id, int amount) {
        Cosmetics cos = plugin.cosmetics();
        Cfg e = cos.entry(t, id);
        if (e == null) return null;
        String base = "voucher." + t.key;
        String name = e.str("name", id);
        String color = e.str("color", "");
        if (!color.startsWith("&")) color = t == Cosmetics.Type.GLOW ? glowCode(e) : "";
        Object[] ph = {"name", name, "display", e.str("display", name), "color", color, "rarity", cos.rarityName(e),
                "desc", e.list("lore").isEmpty() ? "" : e.list("lore").get(0), "type", typeName(t)};
        List<String> lore = new ArrayList<>();
        for (String line : menu().list(base + ".lore")) {
            if (line.trim().equals("%messages%")) {
                for (String m : e.list("messages")) lore.addAll(List.of(sample(t, e, m).split("\n")));
            } else {
                lore.add(Text.fill(line, ph));
            }
        }
        lore.addAll(Text.fill(menu().list("voucher.lore-end"), ph));
        String mat = menu().str(base + ".material", "");
        if (mat.isBlank()) mat = e.str("material", "PAPER");
        ItemStack item = Icons.of(Icons.material(mat, Material.PAPER), Text.fill(menu().str(base + ".name", "%name%"), ph), lore);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, t.key + ":" + id);
        meta.setMaxStackSize(64);
        item.setItemMeta(meta);
        item.setAmount(Math.max(1, Math.min(64, amount)));
        return item;
    }

    private String sample(Cosmetics.Type t, Cfg e, String m) {
        String me = menu().str("voucher.sample-player", "Bạn");
        if (t == Cosmetics.Type.JOIN_MESSAGES) return plugin.cosmetics().joinPrefix() + Text.fill(m, "player", me);
        return plugin.cosmetics().render(m, menu().str("voucher.sample-victim", "Người chơi"), me,
                plugin.data().str("kill-colors-default", "&f"), plugin.cosmetics().textColor(e));
    }

    /** First colour of a glow as a legacy code. */
    private static String glowCode(Cfg e) {
        List<String> cs = e.list("colors");
        String c = cs.isEmpty() ? e.str("color", "white") : cs.get(0);
        try {
            var named = net.kyori.adventure.text.format.NamedTextColor.NAMES.value(c.toLowerCase(java.util.Locale.ROOT));
            if (named != null) {
                return "&#" + String.format("%06X", named.value());
            }
        } catch (Throwable ignored) {
            // older adventure
        }
        return "&f";
    }

    /**
     * A random phiếu (owner 28/11/2026, rank rewards): right click = one cosmetic of that type picked at random among
     * all of them, any rarity, owned or not (owner: owning it already does not matter).
     */
    ItemStack createRandom(Cosmetics.Type t, int amount) {
        String base = "voucher-random";
        Object[] ph = {"type", typeName(t)};
        String mat = menu().str(base + ".materials." + t.key, t == Cosmetics.Type.TAGS ? "NAME_TAG" : "PAPER");
        List<String> lore = new ArrayList<>(Text.fill(menu().list(base + ".lore"), ph));
        ItemStack item = Icons.of(Icons.material(mat, Material.PAPER),
                Text.fill(menu().str(base + ".name", "&fPhiếu &e%type% &fngẫu nhiên"), ph), lore);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, "random:" + t.key);
        meta.setEnchantmentGlintOverride(true);
        meta.setMaxStackSize(64);
        item.setItemMeta(meta);
        item.setAmount(Math.max(1, Math.min(64, amount)));
        return item;
    }

    private void redeemRandom(Player p, ItemStack item, String typeKey) {
        Cosmetics.Type t = null;
        for (Cosmetics.Type x : Cosmetics.Type.values()) if (x.key.equals(typeKey)) t = x;
        if (t == null) {
            plugin.messages(p, "voucher-invalid");
            return;
        }
        Cosmetics cos = plugin.cosmetics();
        List<String> all = new ArrayList<>(cos.ids(t));
        Cosmetics.Type type = t;
        all.removeIf(x -> cos.exclusive(type, x));
        if (all.isEmpty()) {
            plugin.messages(p, "voucher-invalid");
            return;
        }
        String id = all.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(all.size()));
        Cfg e = cos.entry(t, id);
        boolean had = cos.owns(p, t, id);
        cos.give(p.getUniqueId(), t, id);
        item.setAmount(item.getAmount() - 1);
        cos.update(p);
        String rarity = cos.rarityName(e);
        plugin.messages(p, "voucher-random-got", "type", typeName(t), "name", e.str("display", e.str("name", id)),
                "rarity", rarity.isEmpty() ? "" : " &8(" + rarity + "&8)");
        if (had) plugin.messages(p, "voucher-random-had");
        p.playSound(p.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.4f);
    }

    /** {@code <type>:<id>} of a phiếu, null when the item is none. */
    String read(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        String tag = read(item);
        if (tag == null) return;
        event.setUseItemInHand(Event.Result.DENY);
        event.setUseInteractedBlock(Event.Result.DENY);
        event.setCancelled(true);
        Player p = event.getPlayer();
        // fired for both hands: only the hand holding the phiếu, once
        if (event.getHand() == EquipmentSlot.OFF_HAND && read(p.getInventory().getItemInMainHand()) != null) return;
        redeem(p, item, tag);
    }

    private void redeem(Player p, ItemStack item, String tag) {
        if (tag.startsWith("random:")) {
            redeemRandom(p, item, tag.substring(7));
            return;
        }
        String[] parts = tag.split(":", 2);
        Cosmetics.Type t = null;
        for (Cosmetics.Type x : Cosmetics.Type.values()) if (x.key.equals(parts[0])) t = x;
        Cosmetics cos = plugin.cosmetics();
        Cfg e = t == null || parts.length < 2 ? null : cos.entry(t, parts[1]);
        if (e == null) {
            plugin.messages(p, "voucher-invalid");
            return;
        }
        String name = e.str("display", e.str("name", parts[1]));
        if (cos.owns(p, t, parts[1])) {
            plugin.messages(p, "voucher-already", "type", typeName(t), "name", name);
            return;
        }
        cos.give(p.getUniqueId(), t, parts[1]);
        item.setAmount(item.getAmount() - 1);
        cos.update(p);
        plugin.messages(p, "voucher-redeemed", "type", typeName(t), "name", name);
    }
}
