package pl.bellhub.ac.check;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;

/** ChestStealer, AutoTotem i InventoryMove. */
public final class InventoryCheck implements Listener {

    private final BellHubAC plugin;

    public InventoryCheck(BellHubAC plugin) {
        this.plugin = plugin;
    }

    private boolean skip(Player p) {
        return p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR
                || p.hasPermission("bellhubac.bypass");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        if (e.getPlayer() instanceof Player p) plugin.data(p).containerOpened = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || skip(p)) return;
        PlayerData d = plugin.data(p);
        long now = System.currentTimeMillis();

        // ---- ChestStealer: klik w skrzynce szybciej, niz czlowiek zdazy ja zobaczyc
        var stealer = plugin.settings().check(CheckType.CHESTSTEALER);
        InventoryType type = e.getView().getTopInventory().getType();
        if (stealer.enabled && type != InventoryType.CRAFTING && type != InventoryType.CREATIVE && d.containerOpened > 0) {
            long since = now - d.containerOpened;
            long minHuman = p.getPing() + (long) stealer.d("min-reaction-ms", 80);
            if (since < minHuman) {
                e.setCancelled(true);
                double buf = d.addBuffer(CheckType.CHESTSTEALER, 1);
                if (buf >= 2) {
                    d.setBuffer(CheckType.CHESTSTEALER, 0);
                    plugin.violations().flag(p, d, CheckType.CHESTSTEALER, "klik " + since + "ms po otwarciu skrzyni");
                }
            }
            d.containerOpened = 0; // sprawdzamy tylko pierwszy klik
        }

        // ---- InventoryMove: po kliknieciu w ekwipunku sprawdzamy, czy gracz dalej idzie
        // (sam bieg w chwili klikniecia nie wystarcza - ped i spozniony sprint dawaly falszywki)
        var move = plugin.settings().check(CheckType.INVMOVE);
        int tick = Bukkit.getCurrentTick();
        if (move.enabled && d.invMoveCheckTick < 0 && p.isOnGround() && !p.isInsideVehicle() && !p.isGliding()
                && e.getClick() != org.bukkit.event.inventory.ClickType.NUMBER_KEY
                && e.getClick() != org.bukkit.event.inventory.ClickType.SWAP_OFFHAND) {
            d.invMoveCheckTick = tick + 3;
            d.invMoveFrom = null;
        }
    }

    /** Ruch od 3 do 9 ticka po kliknieciu - bez wcisnietych klawiszy ruchu ped wygasa po ok. 3 tickach. */
    private void invMoveTick(Player p, PlayerData d, int tick) {
        if (d.invMoveCheckTick < 0) return;
        var move = plugin.settings().check(CheckType.INVMOVE);
        if (!move.enabled || tick < d.velocityExemptUntil || tick < d.iceUntil || tick < d.specialUntil
                || tick < d.exemptUntil || tick - d.lastDamagedTick < 20 || !p.isOnGround() || p.isInsideVehicle()) {
            d.invMoveCheckTick = -1;
            return;
        }
        if (tick == d.invMoveCheckTick) {
            d.invMoveFrom = p.getLocation();
            return;
        }
        if (tick < d.invMoveCheckTick + 6 || d.invMoveFrom == null) return;
        var to = p.getLocation();
        double dist = d.invMoveFrom.getWorld() == to.getWorld()
                ? Math.hypot(to.getX() - d.invMoveFrom.getX(), to.getZ() - d.invMoveFrom.getZ()) : 0;
        d.invMoveCheckTick = -1;
        double min = move.d("min-distance", 0.9);
        plugin.debug(p, String.format("<gray>[inv] po kliknieciu przeszedl %.2f kratki (limit %.2f)", dist, min));
        if (dist > min) {
            if (tick - d.invMoveCountTick > 400) d.invMoveCount = 0;
            d.invMoveCountTick = tick;
            int n = ++d.invMoveCount;
            int need = (int) move.d("detections", 5);
            if (n >= need) {
                d.invMoveCount = 0;
                plugin.violations().flag(p, d, CheckType.INVMOVE, String.format("chodzi z otwartym ekwipunkiem (%.1f kratki po kliknieciu)", dist));
            }
        }
    }

    // ---- AutoTotem: nowy totem w drugiej rece szybciej niz czlowiek zdazy
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onResurrect(EntityResurrectEvent e) {
        if (e.getEntity() instanceof Player p && !skip(p)) {
            PlayerData d = plugin.data(p);
            d.totemPopTick = Bukkit.getCurrentTick();
            d.totemPopMs = System.currentTimeMillis();
        }
    }

    public void tick(Player p, PlayerData d, int tick) {
        // licznik tickow ciaglego biegu (dla InventoryMove)
        if (p.isSprinting() && d.lastLoc != null) d.runningTicks++;
        else d.runningTicks = 0;
        invMoveTick(p, d, tick);

        if (d.totemPopTick == 0) return;
        if (tick - d.totemPopTick > 40) {
            d.totemPopTick = 0;
            return;
        }
        if (tick - d.totemPopTick < 2) return; // ten sam tick: totem jeszcze sie zuzywa
        var cs = plugin.settings().check(CheckType.AUTOTOTEM);
        if (!cs.enabled) return;
        if (p.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING) {
            long took = System.currentTimeMillis() - d.totemPopMs;
            d.totemPopTick = 0;
            long minHuman = p.getPing() + (long) cs.d("min-reaction-ms", 150);
            if (took < minHuman) {
                plugin.violations().flag(p, d, CheckType.AUTOTOTEM, "nowy totem po " + took + "ms");
            }
        }
    }
}
