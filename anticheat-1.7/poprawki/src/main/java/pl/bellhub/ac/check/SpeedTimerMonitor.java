package pl.bellhub.ac.check;

import java.util.ArrayDeque;
import java.util.WeakHashMap;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.potion.PotionEffectType;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.check.CheckType;

/**
 * Ostrozny, ALERT-ONLY wykrywacz SPEED i TIMER. Wysokie progi, zeby NIE lapac legalnej gry
 * (sprint, sprint-jump, lod, potiony, custom-knock). Nigdy nie banuje.
 *
 * SPEED: utrzymana wysoka predkosc pozioma po ziemi, powyzej tego co daje sprint + potion + lod.
 * TIMER: wiecej pakietow ruchu na sekunde niz pozwala realny czas (klient "przyspieszony").
 */
public class SpeedTimerMonitor implements Listener {
    private final BellHubAC plugin;

    // SPEED
    private static final double PROG_BPT = 0.72;   // blokow/tick (sprint ~0.28, Speed II sprint ~0.37, lod/jump bursty)
    private static final int SPEED_POD_RZAD = 8;   // tyle ticikow z rzedu ponad prog
    // TIMER
    private static final int TIMER_OKNO_MS = 1000;
    private static final int TIMER_PROG = 28;      // ruchow/sek (norma ~20); 28 = wyraznie przyspieszony
    private static final int TIMER_POD_RZAD = 3;   // tyle sekund z rzedu

    private static final long GRACE_MS = 3000L;

    private final WeakHashMap<Player, Integer> speedPod = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, ArrayDeque<Long>> ruchy = new WeakHashMap<Player, ArrayDeque<Long>>();
    private final WeakHashMap<Player, Integer> timerPod = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, Long> ostTimerSek = new WeakHashMap<Player, Long>();
    private final WeakHashMap<Player, Long> graceDo = new WeakHashMap<Player, Long>();

    public SpeedTimerMonitor(BellHubAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        this.graceDo.put(e.getPlayer(), System.currentTimeMillis() + GRACE_MS);
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        this.graceDo.put(e.getPlayer(), System.currentTimeMillis() + GRACE_MS);
        this.speedPod.put(e.getPlayer(), 0);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;
        Player p = e.getPlayer();

        Long g = this.graceDo.get(p);
        boolean wGrace = g != null && System.currentTimeMillis() < g;
        boolean pomin = this.pomijaj(p);

        // ---------- TIMER ---------- (liczymy ruchy niezaleznie od predkosci)
        long now = System.currentTimeMillis();
        if (!wGrace && !this.plugin.lagging()) {
            ArrayDeque<Long> q = this.ruchy.computeIfAbsent(p, k -> new ArrayDeque<Long>());
            q.addLast(now);
            while (!q.isEmpty() && now - q.peekFirst() > TIMER_OKNO_MS) q.removeFirst();
            // oceniaj raz na sekunde
            Long ost = this.ostTimerSek.get(p);
            if (ost == null || now - ost >= TIMER_OKNO_MS) {
                this.ostTimerSek.put(p, now);
                if (q.size() >= TIMER_PROG && !pomin && this.plugin.panelAktywny(CheckType.TIMER)) {
                    int c = this.timerPod.getOrDefault(p, 0) + 1;
                    this.timerPod.put(p, c);
                    if (c >= TIMER_POD_RZAD) {
                        this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.TIMER,
                                "timer (" + q.size() + " ruchow/s, norma ~20)");
                        this.timerPod.put(p, 0);
                    }
                } else {
                    this.timerPod.put(p, 0);
                }
            }
        }

        // ---------- SPEED ----------
        if (wGrace || pomin) { this.speedPod.put(p, 0); return; }
        // tylko po ziemi (lot lapie FlyMonitor; w powietrzu sprint-jump daje bursty)
        if (!p.isOnGround()) { this.speedPod.put(p, 0); return; }
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double pozioma = Math.sqrt(dx * dx + dz * dz);
        double prog = PROG_BPT + this.bonusSpeed(p);
        if (pozioma > prog && this.plugin.panelAktywny(CheckType.SPEED)) {
            int c = this.speedPod.getOrDefault(p, 0) + 1;
            this.speedPod.put(p, c);
            if (c >= SPEED_POD_RZAD) {
                this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.SPEED,
                        String.format("speed (%.2f kr/tick, prog %.2f)", pozioma, prog));
                this.speedPod.put(p, 0);
            }
            // NIEZEZWOLENIE: przytnij ruch do dozwolonej predkosci (gracz nie zyskuje nadmiaru).
            double skala = prog / pozioma;
            Location nowe = to.clone();
            nowe.setX(from.getX() + dx * skala);
            nowe.setZ(from.getZ() + dz * skala);
            e.setTo(nowe);
        } else {
            this.speedPod.put(p, 0);
        }
    }

    // dodatkowy zapas na Speed potion (kazdy poziom ~+20% predkosci biegu ~0.056 kr/tick)
    private double bonusSpeed(Player p) {
        if (p.hasPotionEffect(PotionEffectType.SPEED)) {
            int amp = p.getPotionEffect(PotionEffectType.SPEED).getAmplifier() + 1;
            return 0.06 * amp;
        }
        return 0.0;
    }

    private boolean pomijaj(Player p) {
        if (p.isGliding() || p.isFlying() || p.getAllowFlight()) return true;
        if (p.isInsideVehicle()) return true;
        if (p.isRiptiding()) return true;
        if (p.getNoDamageTicks() > 0) return true;                 // knockback
        if (p.hasPotionEffect(PotionEffectType.LEVITATION)) return true;   // custom-knock
        if (p.isInWater() || p.isInLava()) return true;
        return false;
    }
}
