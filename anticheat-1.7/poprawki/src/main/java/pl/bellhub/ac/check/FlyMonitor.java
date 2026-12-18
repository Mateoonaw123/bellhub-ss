package pl.bellhub.ac.check;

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

/**
 * Ostrozny wykrywacz FLY. Celowo lapie TYLKO ewidentne latanie, NIE skakanie ani elytre.
 * ALERT-ONLY (przez ViolationManager.alertFly) - nigdy nie banuje.
 *
 * Zasada rozroznienia:
 *  - skok: trwa krotko (<~1s), zawsze opada i laduje -> airborneTicks nie dobija do progu.
 *  - spadanie: dy mocno ujemne -> odrzucone (hoverowanie wymaga dy ~ 0).
 *  - elytra: isGliding() -> pomijane.
 *  - custom-knock (lod na patyku): LEVITATION/SLOW_FALLING -> pomijane.
 *  - stanie (gdy detekcja podloza zawodzi): onGround klienta = true -> traktowane jak podparte,
 *    wiec stojacy gracz NIGDY sie nie wyswietla (to byl stary bug).
 *  Fly = w powietrzu (niepodparty) ciagiem >= PROG_TICKI przy dy ~ 0 lub rosnacym.
 */
public class FlyMonitor implements Listener {
    private final BellHubAC plugin;
    private static final int PROG_TICKI = 40;        // ~2 s ciaglego lotu (niepodparty)
    private static final double PODP_ZASIEG = 1.0;   // ile w dol szukamy bloku = "podparty"
    private static final int OKNO = 20;              // ile ostatnich dy patrzymy
    private static final double DY_HOVER = -0.03;    // dy >= to = nie spada (hover/wznoszenie)
    private static final long GRACE_MS = 3000L;      // karencja po join/teleporcie

    private final WeakHashMap<Player, Integer> airborne = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, double[]> dyRing = new WeakHashMap<Player, double[]>();
    private final WeakHashMap<Player, Integer> dyIdx = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, Long> graceDo = new WeakHashMap<Player, Long>();

    public FlyMonitor(BellHubAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        this.graceDo.put(e.getPlayer(), System.currentTimeMillis() + GRACE_MS);
        this.reset(e.getPlayer());
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        this.graceDo.put(e.getPlayer(), System.currentTimeMillis() + GRACE_MS);
        this.reset(e.getPlayer());
    }

    private void reset(Player p) {
        this.airborne.put(p, 0);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;
        Player p = e.getPlayer();

        // Warunki, przy ktorych w ogole nie liczymy (legalne powody bycia w powietrzu)
        if (this.pomijaj(p)) {
            this.reset(p);
            return;
        }
        Long g = this.graceDo.get(p);
        if (g != null && System.currentTimeMillis() < g) {
            this.reset(p);
            return;
        }

        // Podparty? (REALNY blok pod nogami - NIE ufamy onGround, bo fly go klamie)
        if (this.podparty(p, to)) {
            this.reset(p);
            return;
        }

        double dy = to.getY() - from.getY();
        this.pushDy(p, dy);
        int a = this.airborne.getOrDefault(p, 0) + 1;
        this.airborne.put(p, a);

        if (a >= PROG_TICKI) {
            // czy w oknie gracz hoveruje/wznosi sie (nie spada)
            double maxDy = this.maxDy(p);
            if (maxDy >= DY_HOVER && this.plugin.panelAktywny(CheckType.FLY)) {
                int sek = a / 20;
                this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.FLY,
                        "lata (w powietrzu " + sek + "s bez opadania)");
                // nie spamuj alertu co tick - throttle jest w alert(), ale zetnijmy licznik
                this.airborne.put(p, PROG_TICKI - 20);
            }
            // NIEZEZWOLENIE NA LOT: gdy w powietrzu bez opadania >= prog i check aktywny,
            // wymuszamy opadanie (zabieramy wznoszenie/hover). Pod graczem jest powietrze
            // (podparty()==false), wiec sciagniecie w dol o 0.6 jest bezpieczne (nie wbija w blok).
            if (maxDy >= DY_HOVER && this.plugin.panelAktywny(CheckType.FLY)) {
                Location nowe = to.clone();
                nowe.setY(from.getY() - 0.6);
                e.setTo(nowe);
            }
        }
    }

    private boolean pomijaj(Player p) {
        if (p.isGliding() || p.isFlying() || p.getAllowFlight()) return true;
        if (p.isInsideVehicle()) return true;
        if (p.isRiptiding()) return true;
        if (p.getNoDamageTicks() > 0) return true;                 // knockback/obrazenia
        if (p.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
        if (p.hasPotionEffect(PotionEffectType.SLOW_FALLING)) return true;
        if (p.isInWater() || p.isInLava()) return true;
        if (this.plugin.lagging()) return true;
        return false;
    }

    private boolean podparty(Player p, Location loc) {
        // UWAGA: NIE ufamy p.isOnGround() - fly-cheat klamie onGround=true, zeby oszukac AC.
        // Sprawdzamy REALNY blok pod nogami przez swiat (odporne na spoofing).
        // drabina/pnacza/scaffolding w miejscu nog
        Material feet = loc.getBlock().getType();
        if (this.climb(feet)) return true;
        Material glowa = loc.clone().add(0, 1, 0).getBlock().getType();
        if (this.climb(glowa)) return true;
        // jakikolwiek solidny blok do PODP_ZASIEG w dol (rogi hitboxa + srodek).
        // Stojacy gracz ma blok tuz pod soba (dy~0). Lecacy wysoko - nic na >1 kratke w dol.
        double[] offx = {-0.3, 0.0, 0.3};
        double[] offz = {-0.3, 0.0, 0.3};
        for (double dyOff = -0.02; dyOff >= -PODP_ZASIEG; dyOff -= 0.25) {
            for (double ox : offx) {
                for (double oz : offz) {
                    int bx = (int) Math.floor(loc.getX() + ox);
                    int by = (int) Math.floor(loc.getY() + dyOff);
                    int bz = (int) Math.floor(loc.getZ() + oz);
                    Block b = loc.getWorld().getBlockAt(bx, by, bz);
                    Material m = b.getType();
                    if (m.isSolid() || this.climb(m)) return true;
                }
            }
        }
        return false;
    }

    private boolean climb(Material m) {
        String n = m.name();
        return n.equals("LADDER") || n.contains("VINE") || n.contains("SCAFFOLDING")
                || n.contains("TWISTING_VINES") || n.contains("WEEPING_VINES");
    }

    private void pushDy(Player p, double dy) {
        double[] ring = this.dyRing.get(p);
        if (ring == null) { ring = new double[OKNO]; java.util.Arrays.fill(ring, -99.0); this.dyRing.put(p, ring); this.dyIdx.put(p, 0); }
        int i = this.dyIdx.getOrDefault(p, 0);
        ring[i % OKNO] = dy;
        this.dyIdx.put(p, i + 1);
    }

    private double maxDy(Player p) {
        double[] ring = this.dyRing.get(p);
        if (ring == null) return -99.0;
        double mx = -99.0;
        for (double v : ring) if (v > -98.0 && v > mx) mx = v;
        return mx;
    }
}
