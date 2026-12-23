package pl.bellhub.ac.check;

import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.ViolationManager;

/**
 * Zamrozony gracz (blisko bana) nie moze NIC: ani chodzic (pilnuje tego RuchMonitor), ani bic, stawiac,
 * kopac, jesc, rzucac perel, uzywac przedmiotow i komend. Wczesniej dalo sie uciec np. perla.
 */
public final class Zamrozenie implements Listener {
    private final BellHubAC plugin;

    public Zamrozenie(BellHubAC plugin) { this.plugin = plugin; }

    private void stop(Object kto, Cancellable e) {
        if (kto instanceof Player p && this.plugin.violations().zamrozony(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) { this.stop(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) { this.stop(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        Object kto = e.getDamager();
        if (kto instanceof Projectile pocisk) kto = pocisk.getShooter();
        this.stop(kto, e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent e) { this.stop(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onUseEntity(PlayerInteractEntityEvent e) { this.stop(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent e) { this.stop(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onThrow(ProjectileLaunchEvent e) { this.stop(e.getEntity().getShooter(), e); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) { this.stop(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent e) { if (e.isGliding()) this.stop(e.getEntity(), e); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onVehicle(VehicleEnterEvent e) { this.stop(e.getEntered(), e); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPearl(PlayerTeleportEvent e) {
        String c = e.getCause().name();
        if (c.equals("ENDER_PEARL") || c.contains("CHORUS") || c.equals("CONSUMABLE_EFFECT")) this.stop(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!ViolationManager.seesAlerts(e.getPlayer())) this.stop(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) { this.plugin.violations().odmroz(e.getPlayer()); }
}
