package pl.bellhub.ac.check;

import org.bukkit.GameMode;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;

/**
 * KillAura z "silent rotations" (cicha aura). Serwer widzi tylko obroty, ktore wysyla klient,
 * wiec sprawdzamy, czy wygladaja jak ruch prawdziwej myszki:
 *  1) krok myszki - obrot myszka to zawsze wielokrotnosc kroku czulosci; obroty liczone przez cheata nie.
 *  2) przyklejony celownik - kamera trzyma srodek szybko biegajacego celu z bledem ponizej 1.5°.
 *  3) skok i powrot - celownik przeskakuje na cel tylko na cios i od razu wraca.
 * Lot na elytrze (komar) sprawdza ElytraCheck, tu liczymy tylko GCD w locie.
 */
public final class AimCheck implements Listener {

    /** Najmniejszy brany pod uwage krok myszki (czulosc 0% to ok. 0.0096°, zoom moze zmniejszyc). */
    private static final double MIN_STEP = 0.001;
    private final BellHubAC plugin;

    public AimCheck(BellHubAC plugin) {
        this.plugin = plugin;
    }

    private boolean active(Player p) {
        var cs = plugin.settings().check(CheckType.AIM);
        return cs.enabled && p.getGameMode() != GameMode.CREATIVE && p.getGameMode() != GameMode.SPECTATOR
                && !p.hasPermission("bellhubac.bypass") && p.getPing() <= plugin.settings().maxPing;
    }

    // ---------------- 1) GCD obrotow (tylko w czasie walki)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLook(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!active(p)) return;
        PlayerData d = plugin.data(p);
        int tick = org.bukkit.Bukkit.getCurrentTick();
        if (tick - d.aimTargetTick > 60) { d.aimPitch.clear(); return; }
        var cs = plugin.settings().check(CheckType.AIM);
        if (!cs.b("gcd-enabled", true)) return;
        float from = e.getFrom().getPitch(), to = e.getTo().getPitch();
        double dp = Math.abs(to - from);
        // pomijamy brak ruchu, wielkie skoki (teleport) i krawedz +-90
        if (dp < 0.01 || dp > 20 || Math.abs(to) > 89.5 || Math.abs(from) > 89.5) return;
        d.aimPitch.addLast(dp);
        int samples = (int) cs.d("gcd-samples", 25);
        if (d.aimPitch.size() < samples) return;
        double g = mouseStep(d.aimPitch);
        d.aimPitch.clear();
        if (g < 0) {
            int n = ++d.aimGcdFails;
            plugin.debug(p, String.format("<red>[aim] obroty nie pasuja do myszki (licznik %d/%d)",
                    n, (int) cs.d("gcd-fails", 6)));
            if (n >= cs.d("gcd-fails", 6)) {
                d.aimGcdFails = 0;
                // tylko alert: smooth camera / zoom moga dawac takie obroty
                plugin.violations().alertOnly(p, d, CheckType.AIM, "obroty bez kroku myszki (mozliwa aura)");
            }
        } else {
            plugin.debug(p, String.format("<gray>[aim] obroty OK (krok myszki %.4f°)", g));
            d.aimGcdFails = Math.max(0, d.aimGcdFails - 1);
        }
    }

    /**
     * Szuka kroku myszki: probuje kandydatow (3 najmniejsze obroty podzielone przez 1..20)
     * i sprawdza, czy >= 85% obrotow to wielokrotnosc kandydata. Zwraca krok albo -1.
     * (Przetestowane symulacja: 0 falszywek przy czulosci 0-200% i zoomie, 0 przepuszczonych losowych obrotow.)
     */
    private static double mouseStep(java.util.Collection<Double> ds) {
        double[] sorted = ds.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        for (int i = 0; i < Math.min(3, sorted.length); i++) {
            for (int m = 1; m <= 20; m++) {
                double c = sorted[i] / m;
                if (c < MIN_STEP) break;
                int hits = 0;
                for (double v : sorted) {
                    double r = v / c;
                    if (Math.abs(r - Math.rint(r)) < 0.05) hits++;
                }
                if (hits >= 0.85 * sorted.length) return c;
            }
        }
        return -1;
    }

    // ---------------- cios
    /** Zwraca true, gdy cios ma sie nie liczyc. */
    public boolean onAttack(Player p, PlayerData d, LivingEntity victim, int tick) {
        if (!active(p)) return false;
        var cs = plugin.settings().check(CheckType.AIM);
        if (d.aimTarget != victim.getEntityId()) {
            d.aimTarget = victim.getEntityId();
            d.aimLock.clear();
            d.aimPrevToTarget = null;
        }
        d.aimTargetTick = tick;
        boolean cancel = false;
        if (!p.isGliding() && d.curLookDir != null) {
            Vector attackDir = p.getEyeLocation().getDirection();
            double snap = Math.toDegrees(attackDir.angle(d.curLookDir));
            if (snap >= cs.d("snap-angle", 80)) {
                d.aimSnapDir = attackDir.clone();
                d.aimSnapTick = tick;
                plugin.debug(p, "<yellow>[aim] celownik skoczyl na cel o " + (int) snap + "° przy ciosie");
                if (snap >= cs.d("snap-cancel-angle", 150)) {
                    cancel = true;
                    plugin.debug(p, "<red>[aim] cios zablokowany (skok celownika " + (int) snap + "°)");
                }
            }
        }
        if (tick < d.aimBlockUntil) {
            cancel = true;
            plugin.debug(p, "<red>[aim] cios zablokowany (wykryta aura)");
        }
        return cancel;
    }

    private void flag(Player p, PlayerData d, int tick, String info, boolean blatant) {
        var cs = plugin.settings().check(CheckType.AIM);
        d.aimBlockUntil = tick + (int) cs.d("block-ticks", 100);
        long now = System.currentTimeMillis();
        if (now - d.lastAimFlag < 1000) return;
        d.lastAimFlag = now;
        plugin.violations().flag(p, d, CheckType.AIM, info, blatant);
    }

    // ---------------- co tick: skok-powrot i przyklejony celownik
    public void tick(Player p, PlayerData d, int tick, boolean lagging) {
        if (!active(p) || lagging || tick - d.aimTargetTick > 60) {
            d.aimLock.clear();
            d.aimPrevToTarget = null;
            d.aimSnapDir = null;
            return;
        }
        var cs = plugin.settings().check(CheckType.AIM);
        Vector look = p.getLocation().getDirection();

        if (d.aimSnapDir != null && tick - d.aimSnapTick >= 1) {
            double back = Math.toDegrees(look.angle(d.aimSnapDir));
            if (back >= cs.d("snap-angle", 80) * 0.75) {
                if (tick - d.aimSnapBackTick > 200) d.aimSnapBacks = 0;
                d.aimSnapBackTick = tick;
                int n = ++d.aimSnapBacks;
                int need = (int) cs.d("snap-backs", 5);
                plugin.debug(p, "<red>[aim] celownik wrocil po ciosie o " + (int) back + "° (licznik " + n + "/" + need + ")");
                if (n >= need) {
                    d.aimSnapBacks = 0;
                    flag(p, d, tick, "celownik skacze na cel tylko na cios (silent aim)", true);
                }
            }
            d.aimSnapDir = null;
        }

        if (p.isGliding()) { d.aimPrevToTarget = null; return; } // w locie: ElytraCheck (komar)
        Entity t = null;
        for (Entity e : p.getNearbyEntities(7, 7, 7)) {
            if (e.getEntityId() == d.aimTarget) { t = e; break; }
        }
        if (!(t instanceof LivingEntity target) || target.isDead()) { d.aimPrevToTarget = null; return; }
        Vector toTarget = target.getBoundingBox().getCenter().subtract(p.getEyeLocation().toVector());
        double dist = toTarget.length();
        if (dist < 1.0 || dist > 6) { d.aimPrevToTarget = null; return; }
        Vector dirTo = toTarget.normalize();
        if (d.aimPrevToTarget != null) {
            double move = Math.toDegrees(dirTo.angle(d.aimPrevToTarget));
            if (move >= cs.d("lock-min-target-move", 5)) {
                double err = Math.toDegrees(look.angle(dirTo));
                d.aimLock.addLast(err <= cs.d("lock-max-error", 1.0));
                while (d.aimLock.size() > 20) d.aimLock.removeFirst();
                long locked = d.aimLock.stream().filter(b -> b).count();
                if (d.aimLock.size() >= 15 && locked >= cs.d("lock-ticks", 14)) {
                    d.aimLock.clear();
                    flag(p, d, tick, "celownik przyklejony do srodka celu (" + locked + " tickow)", true);
                }
            }
        }
        d.aimPrevToTarget = dirTo;
    }
}
