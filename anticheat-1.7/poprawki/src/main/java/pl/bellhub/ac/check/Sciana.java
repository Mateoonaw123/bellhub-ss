package pl.bellhub.ac.check;

import io.papermc.paper.event.player.PlayerFailMoveEvent;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import pl.bellhub.ac.Vexorac;

/**
 * Kto probuje wejsc w sciane, tego cofa juz sam serwer, zanim gra powie o tym pluginom. Bez tej klasy takie proby
 * (Phase, NoClip) byly zatrzymywane, ale nikt ich nie widzial na alertach.
 */
final class Sciana implements Listener {
    /** Tyle prob w tym czasie. Zwykly gracz po jednym cofnieciu widzi juz prawdziwy blok i drugi raz w niego nie wejdzie. */
    private static final int PROB = 4;
    private static final long OKNO = 4000L;
    /** Po dalekim teleporcie klient nie ma jeszcze blokow pod nogami i co tick zapada sie o 0.1 kratki w ziemie. */
    private static final long WCZYTYWANIE = 12000L;

    private final Vexorac plugin;
    private final Map<UUID, ArrayDeque<Long>> proby = new HashMap<UUID, ArrayDeque<Long>>();
    private final Map<UUID, Long> alert = new HashMap<UUID, Long>(), daleko = new HashMap<UUID, Long>();

    Sciana(Vexorac plugin) { this.plugin = plugin; }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        this.proby.remove(e.getPlayer().getUniqueId());
        this.alert.remove(e.getPlayer().getUniqueId());
        this.daleko.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) { this.daleko.put(e.getPlayer().getUniqueId(), System.currentTimeMillis()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) { this.daleko.put(e.getPlayer().getUniqueId(), System.currentTimeMillis()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Location a = e.getFrom(), b = e.getTo();
        if (b == null || a.getWorld() == b.getWorld() && Math.abs(a.getX() - b.getX()) < 48.0 && Math.abs(a.getZ() - b.getZ()) < 48.0) return;
        this.daleko.put(e.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onFail(PlayerFailMoveEvent e) {
        if (e.isAllowed() || e.getFailReason() != PlayerFailMoveEvent.FailReason.CLIPPED_INTO_BLOCK) return;
        Player p = e.getPlayer();
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR || p.isInsideVehicle()
                || Vexorac.bypass(p) || Pakiety.bedrock(p) || Pakiety.geyser(p) || !this.plugin.panelAktywny(CheckType.PHASE)) return;
        Location a = e.getFrom(), b = e.getTo();
        if (Math.abs(b.getX() - a.getX()) + Math.abs(b.getZ() - a.getZ()) < 0.02 && Math.abs(b.getY() - a.getY()) < 0.02) return;
        long now = System.currentTimeMillis();
        double dy = b.getY() - a.getY();
        if (this.plugin.ruch().przyTloku(p)) return;     // pchany blok jest u gracza i na serwerze przez chwile w innym miejscu
        if (dy < 0.0 && dy > -0.2 && now - this.daleko.getOrDefault(p.getUniqueId(), 0L) < WCZYTYWANIE) return;
        ArrayDeque<Long> q = this.proby.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<Long>());
        q.addLast(now);
        while (now - q.peekFirst() > OKNO) q.removeFirst();
        Long ost = this.alert.get(p.getUniqueId());
        if (q.size() < Math.max(PROB, this.plugin.konfigAC().phasePod - 1) || ost != null && now - ost < 1000L) return;
        this.alert.put(p.getUniqueId(), now);
        this.plugin.violations().blokada(p, this.plugin.data(p), CheckType.PHASE, "próbuje przejść przez ścianę (" + q.size() + " razy w 4 sekundy)");
    }
}
