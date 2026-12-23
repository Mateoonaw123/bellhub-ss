package pl.bellhub.ac.check;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import pl.bellhub.ac.BellHubAC;

/**
 * Wykrywa uzycie EVENTOWKI z BellCore (np. lod na patyku / popsicle, hak, bomba, granaty...).
 * Eventowki to itemy z tagiem PersistentData "bellcore:event_item" (albo "bellcore:event_projectile").
 * Gdy gracz uzyje takiego itemu, on ORAZ gracze w poblizu (bo ich moze wyrzucic/zamrozic) dostaja luz
 * na jeden mocny rzut, a wykrycia walki sa na chwile pomijane. Dawniej kazdy klik wylaczal cale
 * wykrywanie na 8 sekund w promieniu 10 kratek, wiec wystarczylo klikac eventowka, zeby latac bezkarnie.
 */
public final class EventowkaCheck implements Listener {
    private final BellHubAC plugin;
    private final NamespacedKey eventItem = new NamespacedKey("bellcore", "event_item");
    private final NamespacedKey eventProjectile = new NamespacedKey("bellcore", "event_projectile");
    private static final double PROMIEN = 10.0;
    private static final long PRZERWA_MS = 5000L;      // najwyzej jeden luz na 5 s, chocby klikal bez przerwy
    private final java.util.Map<java.util.UUID, Long> ostatnio = new java.util.HashMap<java.util.UUID, Long>();

    public EventowkaCheck(BellHubAC plugin) {
        this.plugin = plugin;
    }

    private boolean jestEventowka(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        return pdc.has(this.eventItem, PersistentDataType.STRING) || pdc.has(this.eventProjectile, PersistentDataType.STRING);
    }

    private void luz(Player p) {
        this.plugin.violations().markEventowka(this.plugin.data(p));
        if (this.plugin.ruch() != null) this.plugin.ruch().rzut(p);
    }

    private void oznacz(Player uzytkownik, ItemStack item) {
        long now = System.currentTimeMillis();
        Long ost = this.ostatnio.get(uzytkownik.getUniqueId());
        if (ost != null && now - ost < PRZERWA_MS || uzytkownik.hasCooldown(item.getType())) return;
        this.ostatnio.put(uzytkownik.getUniqueId(), now);
        this.luz(uzytkownik);
        double r2 = PROMIEN * PROMIEN;
        for (Player p : uzytkownik.getWorld().getPlayers()) {
            if (p == uzytkownik || p.getLocation().distanceSquared(uzytkownik.getLocation()) > r2) {
                continue;
            }
            this.luz(p);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (this.jestEventowka(e.getItem())) {
            this.oznacz(e.getPlayer(), e.getItem());
        }
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        this.ostatnio.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        ItemStack inHand = e.getPlayer().getInventory().getItem(e.getHand());
        if (this.jestEventowka(inHand)) {
            this.oznacz(e.getPlayer(), inHand);
        }
    }
}
