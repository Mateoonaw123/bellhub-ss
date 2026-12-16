package pl.bellhub.ac.check;

import com.destroystokyo.paper.event.player.PlayerElytraBoostEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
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

    public void tick(Player p, PlayerData d, int tick, boolean lagging) {
        var cs = plugin.settings().check(CheckType.ELYTRA);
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
