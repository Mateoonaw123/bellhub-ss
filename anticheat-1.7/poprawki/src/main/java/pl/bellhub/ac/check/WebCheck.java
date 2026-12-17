package pl.bellhub.ac.check;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.permissions.Permissible;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.Settings;

/**
 * Wykrywa "przechodzenie przez pajeczyny" (web bypass).
 * W pajeczynie kazdy gracz vanilla pelza bardzo wolno (~0.02 kratki/tick poziomo).
 * Cheat ignoruje to spowolnienie i porusza sie normalnie. Lapiemy tylko wtedy,
 * gdy gracz jest FIZYCZNIE w bloku pajeczyny i przez kilka ticikow z rzedu rusza
 * sie o wiele szybciej niz pozwala pajeczyna - to niemozliwe legalnie.
 */
public final class WebCheck implements Listener {
    private static final double PROG_SZYBKOSC = 0.12; // kratki/tick poziomo w pajeczynie
    private static final int POTRZEBA_TICKOW = 4;      // tyle ticikow z rzedu, zeby bylo pewne
    private final BellHubAC plugin;
    private final Map<UUID, Integer> licznik = new HashMap<UUID, Integer>();

    public WebCheck(BellHubAC plugin) {
        this.plugin = plugin;
        // Upewnij sie, ze ustawienia dla WEBBYPASS istnieja (nie ma pliku w configu -> domyslne).
        this.plugin.settings().checks.putIfAbsent(CheckType.WEBBYPASS, new Settings.CheckSettings());
    }

    private static boolean wPajeczynie(Player player) {
        Location loc = player.getLocation();
        if (loc.getWorld() == null) {
            return false;
        }
        Block stopy = loc.getBlock();
        if (stopy.getType() == Material.COBWEB) {
            return true;
        }
        Block glowa = stopy.getRelative(0, 1, 0);
        return glowa.getType() == Material.COBWEB;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (BellHubAC.bypass((Permissible)player) || this.plugin.lagging()) {
            this.licznik.remove(id);
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) {
            return;
        }
        if (!WebCheck.wPajeczynie(player)) {
            this.licznik.remove(id);
            return;
        }
        // gracz, ktorego przed chwila odrzucilo (knockback) tez jest spowolniony w pajeczynie,
        // wiec szybki ruch w pajeczynie i tak jest nielegalny; wymagamy jednak kilku ticikow z rzedu.
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double szybkosc = Math.sqrt(dx * dx + dz * dz);
        if (szybkosc <= PROG_SZYBKOSC) {
            this.licznik.remove(id);
            return;
        }
        int ile = this.licznik.getOrDefault(id, 0) + 1;
        this.licznik.put(id, ile);
        this.plugin.debug(player, "<yellow>[web] ruch w pajeczynie " + String.format(java.util.Locale.US, "%.3f", szybkosc) + " kr/tick (" + ile + "/" + POTRZEBA_TICKOW + ")");
        if (ile >= POTRZEBA_TICKOW) {
            this.licznik.put(id, 0);
            PlayerData data = this.plugin.data(player);
            this.plugin.violations().flag(player, data, CheckType.WEBBYPASS, "przechodzi przez pajeczyne (" + String.format(java.util.Locale.US, "%.2f", szybkosc) + " kr/tick, limit ~0.02)");
        }
    }
}
