package pl.bellhub.ac.check;

import com.destroystokyo.paper.event.player.PlayerElytraBoostEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;

/**
 * "Komar": gonienie na elytrze z fajerwerkami odpalanymi szybciej niz pozwala gra
 * i lot szybszy niz da sie osiagnac fajerwerkami. Bicie bez patrzenia w locie lapie Hitbox.
 */
public final class ElytraCheck implements Listener {

    private static final int WINDOW = 20;
    private final BellHubAC plugin;

    public ElytraCheck(BellHubAC plugin) {
        this.plugin = plugin;
    }

    /** Gra pozwala uzyc fajerwerki najwyzej co 4 ticki, czyli 5 na sekunde. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBoost(PlayerElytraBoostEvent e) {
        Player p = e.getPlayer();
        var cs = plugin.settings().check(CheckType.ELYTRA);
        if (!cs.enabled || p.getGameMode() == GameMode.CREATIVE) return;
        PlayerData d = plugin.data(p);
        long now = System.currentTimeMillis();
        d.boosts.addLast(now);
        d.lastBoostMs = now;
        while (!d.boosts.isEmpty() && now - d.boosts.peekFirst() > 2000) d.boosts.removeFirst();

        // spam fajerwerkami jest legalny (gra daje max ~5/s) - nic nie blokujemy,
        // wykrywamy tylko tempo niemozliwe do wyklikania, liczone z 2 sekund (lag nie przeszkadza)
        double perSecond = d.boosts.size() / 2.0;
        double max = cs.d("max-fireworks-per-second", 10);
        if (perSecond > max && now - d.lastBoostFlag > 2000) {
            d.lastBoostFlag = now;
            plugin.violations().flag(p, d, CheckType.ELYTRA,
                    String.format("%.0f fajerwerkow/s (gra pozwala na ok. 5)", perSecond));
        }
    }

    // ================= KOMAR (elytra + aura) =================

    /**
     * Wywolywane przy kazdym ciosie. Zwraca true, gdy cios ma sie nie liczyc.
     * Blokujemy ciosy w locie, gdy gracz: krazy wokol celu (orbita), ma celownik "przyklejony"
     * do szybko przesuwajacego sie celu, albo celownik skacze na cel tylko na moment ciosu.
     */
    public boolean onGlideAttack(Player p, PlayerData d, LivingEntity victim, int tick) {
        var cs = plugin.settings().check(CheckType.ELYTRA);
        if (!cs.enabled || !cs.b("komar-enabled", true) || !p.isGliding()) return false;
        if (d.komarTarget != victim.getEntityId()) {
            d.komarTarget = victim.getEntityId();
            d.komarAz = Double.NaN;
            d.komarOrbit.clear();
            d.komarLock.clear();
            d.komarPrevToTarget = null;
        }
        d.komarTargetTick = tick;
        boolean cancel = false;

        Vector attackDir = p.getEyeLocation().getDirection();
        double snap = d.curLookDir == null ? 0 : Math.toDegrees(attackDir.angle(d.curLookDir));
        long sinceBoost = System.currentTimeMillis() - d.lastBoostMs;
        plugin.debug(p, String.format("<gray>[komar] cios w locie: skok celownika %.0f°, fajerwerka %d ms temu, orbita %.0f°",
                snap, Math.min(sinceBoost, 99999), orbitSum(d)));

        double snapAngle = cs.d("snap-angle", 90);
        if (snap > snapAngle) {
            // celownik przeskoczyl na cel w 1 tick - sprawdzimy, czy zaraz wroci (cicha rotacja aury)
            d.komarSnapDir = attackDir.clone();
            d.komarSnapTick = tick;
            cancel = true;
            plugin.debug(p, "<red>[komar] cios zablokowany (celownik przeskoczyl o " + (int) snap + "°)");
        }
        if (tick < d.komarBlockUntil) {
            cancel = true;
            plugin.debug(p, "<red>[komar] cios zablokowany (wykryty komar)");
        }
        return cancel;
    }

    private static double orbitSum(PlayerData d) {
        double sum = 0;
        for (double[] o : d.komarOrbit) sum += o[1];
        return Math.abs(sum);
    }

    private void komarFlag(Player p, PlayerData d, int tick, String info, boolean blatant) {
        var cs = plugin.settings().check(CheckType.ELYTRA);
        d.komarBlockUntil = tick + (int) cs.d("block-ticks", 100);
        long now = System.currentTimeMillis();
        if (now - d.lastKomarFlag < 1000) return;
        d.lastKomarFlag = now;
        plugin.violations().flag(p, d, CheckType.ELYTRA, "komar: " + info, blatant);
    }

    private void komarTick(Player p, PlayerData d, int tick) {
        var cs = plugin.settings().check(CheckType.ELYTRA);
        if (!cs.b("komar-enabled", true)) return;
        // co sprawdzamy tylko, gdy gracz leci na elytrze i niedawno (3 s) uderzyl cel
        if (!p.isGliding() || tick - d.komarTargetTick > 60 || p.getGameMode() == GameMode.CREATIVE) {
            d.komarAz = Double.NaN;
            d.komarOrbit.clear();
            d.komarLock.clear();
            d.komarPrevToTarget = null;
            return;
        }
        Entity t = null;
        for (Entity e : p.getNearbyEntities(8, 8, 8)) {
            if (e.getEntityId() == d.komarTarget) { t = e; break; }
        }
        if (!(t instanceof LivingEntity target) || target.isDead()) {
            d.komarAz = Double.NaN;
            d.komarPrevToTarget = null;
            return;
        }
        Vector look = p.getLocation().getDirection();

        // 1) cicha rotacja: celownik skoczyl na cel przy ciosie i od razu wrocil
        if (d.komarSnapDir != null && tick - d.komarSnapTick >= 1) {
            double back = Math.toDegrees(look.angle(d.komarSnapDir));
            if (back > cs.d("snap-angle", 90) * 0.75) {
                // licznik zeruje sie po 10 s bez takiego ciosu
                if (tick - d.komarSnapBackTick > 200) d.komarSnapBacks = 0;
                d.komarSnapBackTick = tick;
                int n = ++d.komarSnapBacks;
                plugin.debug(p, "<red>[komar] celownik wrocil po ciosie o " + (int) back + "° (licznik " + n + "/2)");
                if (n >= 2) {
                    d.komarSnapBacks = 0;
                    komarFlag(p, d, tick, "celownik skacze na cel tylko na cios (cicha aura)", true);
                }
            }
            d.komarSnapDir = null;
        }

        Vector center = target.getBoundingBox().getCenter();
        Vector eye = p.getEyeLocation().toVector();
        Vector toTarget = center.clone().subtract(eye);
        double dist = toTarget.length();
        if (dist < 0.5 || dist > cs.d("orbit-distance", 6)) {
            d.komarAz = Double.NaN;
            d.komarPrevToTarget = null;
            return;
        }

        // 2) orbita: krazenie dookola celu
        Vector rel = p.getLocation().toVector().subtract(target.getLocation().toVector());
        double az = Math.toDegrees(Math.atan2(rel.getZ(), rel.getX()));
        if (!Double.isNaN(d.komarAz)) {
            double delta = ((az - d.komarAz) % 360 + 540) % 360 - 180;
            d.komarOrbit.addLast(new double[]{tick, delta});
        }
        d.komarAz = az;
        int window = (int) cs.d("orbit-window-ticks", 60);
        while (!d.komarOrbit.isEmpty() && tick - d.komarOrbit.peekFirst()[0] > window) d.komarOrbit.removeFirst();
        double orbit = orbitSum(d);
        double orbitMax = cs.d("orbit-degrees", 360);
        if (orbit >= orbitMax) {
            d.komarOrbit.clear();
            komarFlag(p, d, tick, String.format("krazy wokol celu (%.0f° w %.1f s)", orbit, window / 20.0), orbit >= orbitMax * 2);
        }

        // 3) celownik przyklejony do szybko przesuwajacego sie celu
        Vector dirTo = toTarget.clone().normalize();
        if (d.komarPrevToTarget != null) {
            double move = Math.toDegrees(dirTo.angle(d.komarPrevToTarget));
            if (move >= cs.d("lock-min-target-move", 5)) {
                double err = Math.toDegrees(look.angle(dirTo));
                d.komarLock.addLast(err <= cs.d("lock-max-error", 1.5));
                while (d.komarLock.size() > 20) d.komarLock.removeFirst();
                long locked = d.komarLock.stream().filter(b -> b).count();
                if (d.komarLock.size() >= 15 && locked >= cs.d("lock-ticks", 12)) {
                    d.komarLock.clear();
                    komarFlag(p, d, tick, "celownik przyklejony do celu w locie (" + locked + " tickow)", true);
                }
            }
        }
        d.komarPrevToTarget = dirTo;
    }

    public void tick(Player p, PlayerData d, int tick, boolean lagging) {
        var cs = plugin.settings().check(CheckType.ELYTRA);
        if (cs.enabled && !lagging && p.getPing() <= plugin.settings().maxPing) komarTick(p, d, tick);
        if (!cs.enabled || !p.isGliding() || p.isRiptiding() || lagging
                || p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR
                || p.getPing() > plugin.settings().maxPing
                || tick < d.exemptUntil || tick < d.velocityExemptUntil) {
            d.glide.clear();
            return;
        }
        Location l = p.getLocation();
        d.glide.addLast(new double[]{l.getX(), l.getY(), l.getZ()});
        while (d.glide.size() > WINDOW + 1) d.glide.removeFirst();
        if (d.glide.size() < WINDOW + 1) return;

        double[] a = d.glide.peekFirst();
        double[] b = d.glide.peekLast();
        double horizontal = Math.hypot(b[0] - a[0], b[2] - a[2]); // kratki na sekunde
        double dy = b[1] - a[1];
        double limit = cs.d("max-speed", 45);
        // nurkowanie legalnie daje duza predkosc, wiec liczymy tylko lot poziomy / w gore
        if (horizontal > limit && dy > -2.0) {
            double buf = d.addBuffer(CheckType.ELYTRA, 1);
            if (buf >= 5) {
                d.setBuffer(CheckType.ELYTRA, 0);
                d.glide.clear();
                plugin.violations().flag(p, d, CheckType.ELYTRA,
                        String.format("lot %.0f kratek/s (max ok. 34 z fajerwerkami)", horizontal), horizontal > 70);
            }
        } else {
            d.addBuffer(CheckType.ELYTRA, -0.2);
        }
    }
}
