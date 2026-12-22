package pl.bellhub.ac.check;

import java.util.ArrayDeque;
import java.util.WeakHashMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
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
 * Wykrywacz SPEED, TIMER i NOSLOW/WEB. Wszystkie z setbackiem (nie zezwalaja na czynnosc)
 * oraz alertem i liczeniem do bana po 5. Wysokie progi + pomijanie legalnych przyczyn,
 * zeby minimalizowac falszywki na cross-version + custom-knock.
 */
public class SpeedTimerMonitor implements Listener {
    private final BellHubAC plugin;

    // SPEED - model przewidywanej maks. predkosci (jak Grim: stan gracza -> limit).
    // Vanilla: chod ~0.216, sprint ~0.281, szczyt sprint-jumpa ~0.33 kr/tick. PROG_BAZA to
    // twardy sufit z zapasem (0.40), ponizej tego nigdy nie flagujemy. Efekt Speed i lod podnosza prog.
    private static final double PROG_BAZA = 0.40;  // kr/tick - sufit legalnego sprint-jumpa + zapas na ping
    private static final int SPEED_POD_RZAD = 6;

    // TIMER (ruchy/sek; norma ~20). DENY od TIMER_DENY, BAN od TIMER_BAN przez TIMER_SEK sekund.
    private static final int TIMER_OKNO_MS = 1000;
    private static final int TIMER_DENY = 24;      // powyzej tylu ruchow/s zaczynamy odrzucac nadmiarowe
    private static final int TIMER_BAN = 27;       // powyzej tylu ruchow/s = podejrzenie do alertu/bana
    private static final int TIMER_SEK = 3;

    // NOSLOW / WEB (pajeczyna): vanilla ~0.021 kr/tick w cobweb
    private static final double WEB_PROG = 0.10;
    private static final int WEB_POD_RZAD = 3;

    private static final long GRACE_MS = 2500L;

    private final WeakHashMap<Player, Integer> speedPod = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, Integer> webPod = new WeakHashMap<Player, Integer>();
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
        boolean lag = this.plugin.lagging();
        long now = System.currentTimeMillis();

        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double pozioma = Math.sqrt(dx * dx + dz * dz);

        // ---------- TIMER ---------- liczymy tylko REALNE przemieszczenie (nie samo obracanie kamera!)
        double dyMove = to.getY() - from.getY();
        boolean ruszylSie = (Math.abs(dx) + Math.abs(dz) + Math.abs(dyMove)) > 0.003;
        if (!wGrace && !lag && ruszylSie) {
            ArrayDeque<Long> q = this.ruchy.computeIfAbsent(p, k -> new ArrayDeque<Long>());
            q.addLast(now);
            while (!q.isEmpty() && now - q.peekFirst() > TIMER_OKNO_MS) q.removeFirst();
            int ruchNaSek = q.size();
            // DENY: ponad limit = odrzuc ten (nadmiarowy) ruch -> gracz nie zyskuje na timerze
            if (ruchNaSek > TIMER_DENY && !pomin && this.plugin.panelAktywny(CheckType.TIMER)) {
                e.setTo(from);
            }
            // ALERT/BAN: ocena raz na sekunde
            Long ost = this.ostTimerSek.get(p);
            if (ost == null || now - ost >= TIMER_OKNO_MS) {
                this.ostTimerSek.put(p, now);
                if (this.plugin.debugging(p)) {
                    this.plugin.debug(p, "[timer] " + ruchNaSek + " ruchow/s (deny>" + TIMER_DENY + ", ban>=" + TIMER_BAN + ")");
                }
                if (ruchNaSek >= TIMER_BAN && !pomin && this.plugin.panelAktywny(CheckType.TIMER)) {
                    int c = this.timerPod.getOrDefault(p, 0) + 1;
                    this.timerPod.put(p, c);
                    if (c >= TIMER_SEK) {
                        this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.TIMER,
                                "timer (" + ruchNaSek + " ruchow/s, norma ~20)");
                        this.timerPod.put(p, 0);
                    }
                } else {
                    this.timerPod.put(p, 0);
                }
            }
        }

        if (wGrace || pomin) { this.speedPod.put(p, 0); this.webPod.put(p, 0); return; }
        // ogromny skok w jednym ruchu = teleport/korekta serwera/setback, NIE speed - pomijamy
        if (pozioma > 8.0) { this.speedPod.put(p, 0); this.webPod.put(p, 0); return; }

        // ---------- NOSLOW / WEB (pajeczyna) ----------
        if (this.wPajeczynie(to) && pozioma > WEB_PROG && this.plugin.panelAktywny(CheckType.WEBBYPASS)) {
            int c = this.webPod.getOrDefault(p, 0) + 1;
            this.webPod.put(p, c);
            // DENY: przytnij do predkosci pajeczyny
            double skala = 0.04 / Math.max(pozioma, 1.0E-4);
            Location nowe = to.clone();
            nowe.setX(from.getX() + dx * skala);
            nowe.setZ(from.getZ() + dz * skala);
            e.setTo(nowe);
            if (c >= WEB_POD_RZAD) {
                this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.WEBBYPASS,
                        String.format("noslow/web (%.2f kr/tick w pajeczynie)", pozioma));
                this.webPod.put(p, 0);
            }
            return;
        } else {
            this.webPod.put(p, 0);
        }

        // ---------- SPEED ---------- (po ziemi i w powietrzu; fly lapie FlyMonitor)
        double prog = this.maksPredkosc(p, to);
        if (this.plugin.debugging(p) && pozioma > 0.15) {
            this.plugin.debug(p, String.format("[speed] %.3f kr/tick (prog %.3f)", pozioma, prog));
        }
        if (pozioma > prog && this.plugin.panelAktywny(CheckType.SPEED)) {
            int c = this.speedPod.getOrDefault(p, 0) + 1;
            this.speedPod.put(p, c);
            // DENY: przytnij ruch do dozwolonej predkosci
            double skala = prog / pozioma;
            Location nowe = to.clone();
            nowe.setX(from.getX() + dx * skala);
            nowe.setZ(from.getZ() + dz * skala);
            e.setTo(nowe);
            if (c >= SPEED_POD_RZAD) {
                this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.SPEED,
                        String.format("speed (%.2f kr/tick, prog %.2f)", pozioma, prog));
                this.speedPod.put(p, 0);
            }
        } else {
            this.speedPod.put(p, 0);
        }
    }

    private boolean wPajeczynie(Location loc) {
        return this.blokSpowalniajacy(loc.getBlock().getType())
                || this.blokSpowalniajacy(loc.clone().add(0, 1, 0).getBlock().getType());
    }

    /** Bloki ktore vanilla mocno spowalniaja - szybki ruch w nich = noslow. */
    private boolean blokSpowalniajacy(Material m) {
        return m == Material.COBWEB || m == Material.SWEET_BERRY_BUSH || m == Material.POWDER_SNOW;
    }

    /**
     * Przewidywana maks. pozioma predkosc dla stanu gracza (jak Grim: stan -> limit).
     * Bazowy sufit sprint-jumpa + modyfikatory: efekt Speed (~+20%/poziom) i lod (slizg).
     */
    private double maksPredkosc(Player p, Location to) {
        double prog = PROG_BAZA;
        if (p.hasPotionEffect(PotionEffectType.SPEED)) {
            int amp = p.getPotionEffect(PotionEffectType.SPEED).getAmplifier() + 1; // poziom 1,2,...
            prog *= (1.0 + 0.20 * amp);  // Speed zwieksza atrybut ruchu ~20% na poziom
        }
        // Dolphin's Grace dziala tylko w wodzie (tam i tak pomijamy). Lod: sprint-slizg jest duzo szybszy.
        if (this.naLodzie(to)) prog += 0.25;
        return prog;
    }

    private boolean pomijaj(Player p) {
        if (p.isGliding()) return true;
        if (p.isFlying() || p.getAllowFlight()) return true;
        if (p.isInsideVehicle()) return true;
        if (p.isRiptiding()) return true;
        if (p.getNoDamageTicks() > 0) return true;
        if (p.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
        if (p.isInWater() || p.isInLava()) return true;
        if (this.plugin.violations().podEventowka(this.plugin.data(p))) return true;
        for (org.bukkit.entity.Entity ent : p.getNearbyEntities(6.0, 6.0, 6.0)) {
            if (ent instanceof org.bukkit.entity.LivingEntity
                    && ((org.bukkit.entity.LivingEntity) ent).hasPotionEffect(PotionEffectType.LEVITATION)) return true;
        }
        return false;
    }

    /** Czy pod nogami jest lod (sprint po lodzie jest szybszy - podnosimy prog speed). */
    private boolean naLodzie(Location loc) {
        for (double d = 0.02; d <= 1.0; d += 0.5) {
            Material m = loc.clone().subtract(0, d, 0).getBlock().getType();
            String n = m.name();
            if (n.equals("ICE") || n.contains("PACKED_ICE") || n.contains("BLUE_ICE") || n.contains("FROSTED_ICE")) return true;
        }
        return false;
    }
}
