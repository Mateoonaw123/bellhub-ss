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
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.check.CheckType;

/**
 * Wykrywacz FLY odporny na oszustwa. NIE ufa p.isOnGround() (fly klamie onGround=true).
 * Opiera sie na fizyce i realnym bloku pod nogami. Lapie 3 niemozliwe-w-vanilla wzorce,
 * ignoruje skok, elytre, custom-knock, wode, drabiny, knockback, lag.
 *
 * Sygnaly:
 *  A) WZNOSZENIE: dy > ~0 przez >= PROG_WZNOS ticikow z rzedu. W vanilla skok ma max ~5 ticikow
 *     dodatniego dy; ciagle wznoszenie = tylko fly (creative/motion fly trzyma spacje).
 *  B) HOVER: realnie w powietrzu (luka pod nogami) i |dy| male (nie spada) przez >= PROG_HOVER.
 *  C) BRAK GRAWITACJI: w powietrzu >= PROG_NOGRAV ticikow i ANI RAZU nie spadl mocno
 *     (min dy > -0.3). Prawdziwy spadek szybko osiaga dy << -0.3; fly nigdy.
 *
 * Reakcja: setback - sciaga gracza w dol (nie zezwala na lot) + alert + liczy do bana po 5.
 */
public class FlyMonitor implements Listener {
    private final BellHubAC plugin;

    private static final int PROG_WZNOS = 10;     // ticikow ciaglego wznoszenia = fly
    private static final int PROG_HOVER = 24;     // ticikow hoveru w powietrzu = fly
    private static final int PROG_NOGRAV = 30;    // ticikow w powietrzu bez realnego spadku
    private static final int PROG_ANTIGRAV = 7;   // ticikow bez grawitacji (predykcja) = fly - najszybszy sygnal
    private static final double GRAW = 0.08;      // vanilla: przyspieszenie grawitacyjne (kr/tick^2)
    private static final double DRAG = 0.98;      // vanilla: opor pionowy
    private static final double LUKA = 0.30;      // tyle musi byc wolnej przestrzeni pod nogami = "w powietrzu"
    private static final double ALT_FIRE = 1.6;   // dopiero powyzej tej wysokosci liczymy sygnaly fly (zwykly skok siega ~1.25) - chroni czystego gracza po skoku
    private static final double SKAN_DOL = 4.0;   // jak gleboko szukamy podlogi
    private static final long GRACE_MS = 2500L;

    private final WeakHashMap<Player, Integer> wznos = new WeakHashMap<Player, Integer>();   // ticki wznoszenia
    private final WeakHashMap<Player, Integer> airT = new WeakHashMap<Player, Integer>();     // ticki w powietrzu
    private final WeakHashMap<Player, Integer> hoverT = new WeakHashMap<Player, Integer>();   // ticki hoveru
    private final WeakHashMap<Player, Double> minDy = new WeakHashMap<Player, Double>();       // najnizsze dy w serii lotu
    private final WeakHashMap<Player, Double> lastDy = new WeakHashMap<Player, Double>();      // dy z poprzedniego ticka (predykcja)
    private final WeakHashMap<Player, Integer> antiGrav = new WeakHashMap<Player, Integer>();  // ticki lamania grawitacji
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
        this.wznos.put(p, 0);
        this.airT.put(p, 0);
        this.hoverT.put(p, 0);
        this.minDy.put(p, 0.0);
        this.antiGrav.put(p, 0);
        this.lastDy.remove(p);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;
        Player p = e.getPlayer();

        if (this.pomijaj(p)) { this.reset(p); return; }
        Long g = this.graceDo.get(p);
        if (g != null && System.currentTimeMillis() < g) { this.reset(p); return; }

        double dy = to.getY() - from.getY();
        // ogromny skok pozycji = teleport/korekta/setback, nie lot - zerujemy serie
        if (Math.abs(dy) > 4.0 || from.distanceSquared(to) > 64.0) { this.reset(p); return; }
        double luka = this.lukaPodNogami(to);
        boolean wPowietrzu = luka > LUKA;

        // Na ziemi / tuz nad blokiem -> reset (stojacy i skaczacy-ladujacy nie licza sie dlugo)
        if (!wPowietrzu) { this.reset(p); return; }

        int air = this.airT.getOrDefault(p, 0) + 1;
        this.airT.put(p, air);
        this.minDy.put(p, Math.min(this.minDy.getOrDefault(p, 0.0), dy));

        // Zwykly skok siega tylko ~1.25 kratki nad blok. Dopoki gracz nie jest WYRAZNIE
        // wyzej (luka > ALT_FIRE), NIE liczymy sygnalow fly - inaczej czysty gracz po skoku
        // dostawalby cofniecie. Prawdziwy lot utrzymuje sie wysoko, wiec i tak go zlapiemy.
        if (luka <= ALT_FIRE) {
            this.wznos.put(p, 0);
            this.hoverT.put(p, 0);
            this.antiGrav.put(p, 0);
            this.lastDy.put(p, dy);
            return;
        }

        // A) wznoszenie
        if (dy > 0.015) {
            this.wznos.put(p, this.wznos.getOrDefault(p, 0) + 1);
        } else {
            this.wznos.put(p, 0);
        }
        // B) hover (prawie zero w pionie, w powietrzu)
        if (Math.abs(dy) < 0.08) {
            this.hoverT.put(p, this.hoverT.getOrDefault(p, 0) + 1);
        } else {
            this.hoverT.put(p, 0);
        }
        // D) PREDYKCJA GRAWITACJI (jak Grim): w powietrzu bez skoku dy MUSI maleć wg wzoru vanilla
        //    dy_next = dy_prev*0.98 - 0.08. Jesli gracz NIE przyspiesza w dol tak jak wymaga grawitacja
        //    (dy zostaje wyzej niz oczekiwane) przez >= PROG_ANTIGRAV ticikow = anty-grawitacja = fly.
        //    To najszybszy i najpewniejszy sygnal: lapie hover, powolne opadanie i trzymanie wysokosci.
        boolean maPrev = this.lastDy.containsKey(p);
        double prevDy = maPrev ? this.lastDy.get(p) : dy;
        if (maPrev) {
            double oczekiwane = prevDy * DRAG - GRAW;   // na ile dy powinno spasc w tym ticku
            // dy wyraznie wyzsze od oczekiwanego = grawitacja nie dziala; -0.5 chroni przed realnym szybkim spadkiem
            if (dy > oczekiwane + 0.06 && dy > -0.5) {
                this.antiGrav.put(p, this.antiGrav.getOrDefault(p, 0) + 1);
            } else {
                this.antiGrav.put(p, 0);
            }
        }
        // E) AIR-JUMP: nagly impuls w gore (dy z <=0 na >0.25) gdy juz od kilku ticikow w powietrzu.
        //    W vanilla nie da sie odbic w powietrzu (poza bubble/levitation/slime - pomijane/przy ziemi).
        boolean airJump = maPrev && prevDy <= 0.0 && dy > 0.25 && air > 3;
        this.lastDy.put(p, dy);

        if (this.plugin.debugging(p) && air % 5 == 0) {
            this.plugin.debug(p, String.format("[fly] luka=%.2f dy=%.3f powietrze=%ds wznos=%d hover=%d antigrav=%d minDy=%.2f",
                    luka, dy, air / 20, this.wznos.getOrDefault(p, 0), this.hoverT.getOrDefault(p, 0),
                    this.antiGrav.getOrDefault(p, 0), this.minDy.getOrDefault(p, 0.0)));
        }

        boolean fly = false;
        String powod = null;
        if (airJump) {
            fly = true; powod = "fly (skok w powietrzu - niemozliwy w vanilla)";
        } else if (this.antiGrav.getOrDefault(p, 0) >= PROG_ANTIGRAV) {
            fly = true; powod = "fly (lamie grawitacje " + this.antiGrav.get(p) + " ticikow - predykcja)";
        } else if (this.wznos.getOrDefault(p, 0) >= PROG_WZNOS) {
            fly = true; powod = "fly (wznosi sie " + this.wznos.get(p) + " ticikow z rzedu)";
        } else if (this.hoverT.getOrDefault(p, 0) >= PROG_HOVER) {
            fly = true; powod = "fly (wisi w powietrzu " + (this.hoverT.get(p) / 20) + "s)";
        } else if (air >= PROG_NOGRAV && this.minDy.getOrDefault(p, 0.0) > -0.3) {
            fly = true; powod = "fly (w powietrzu " + (air / 20) + "s bez opadania)";
        }

        if (fly && this.plugin.panelAktywny(CheckType.FLY)) {
            this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.FLY, powod);
            // NIE ZEZWOL NA LOT: sciagnij w dol (pod graczem jest luka, wiec bezpieczne)
            Location nowe = to.clone();
            nowe.setY(from.getY() - 0.5);
            e.setTo(nowe);
            p.setVelocity(new Vector(0.0, -0.4, 0.0));
            // zbij liczniki, zeby alert nie szedl co tick (ale zostaw lekki zapas na kolejne cofanie)
            this.wznos.put(p, 0);
            this.antiGrav.put(p, Math.max(0, PROG_ANTIGRAV - 4));
            this.hoverT.put(p, Math.max(0, PROG_HOVER - 10));
            this.airT.put(p, Math.max(0, PROG_NOGRAV - 10));
        }
    }

    private boolean pomijaj(Player p) {
        if (p.isGliding() || p.isFlying() || p.getAllowFlight()) return true;
        if (p.isInsideVehicle()) return true;
        if (p.isRiptiding()) return true;
        if (p.getNoDamageTicks() > 0) return true;
        if (p.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
        if (p.hasPotionEffect(PotionEffectType.SLOW_FALLING)) return true;
        if (p.isInWater() || p.isInLava()) return true;
        if (this.plugin.lagging()) return true;
        // custom-knock / eventowki serwera (lod na patyku, hak, bomba) - launch nie jest cheatem
        if (this.plugin.violations().podEventowka(this.plugin.data(p))) return true;
        // sasiad z lewitacja = ktos obok uzyl lodu na patyku, moze nas tez wyrzucic
        for (org.bukkit.entity.Entity ent : p.getNearbyEntities(6.0, 6.0, 6.0)) {
            if (ent instanceof org.bukkit.entity.LivingEntity) {
                org.bukkit.entity.LivingEntity le = (org.bukkit.entity.LivingEntity) ent;
                if (le.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
            }
        }
        return false;
    }

    /** Odleglosc od nog do najblizszego solidnego bloku w dol. Duza = w powietrzu. NIE ufa onGround. */
    private double lukaPodNogami(Location loc) {
        Material feet = loc.getBlock().getType();
        if (this.climb(feet)) return 0.0;
        Material glowa = loc.clone().add(0, 1, 0).getBlock().getType();
        if (this.climb(glowa)) return 0.0;
        double[] offx = {-0.3, 0.0, 0.3};
        double[] offz = {-0.3, 0.0, 0.3};
        for (double d = 0.0; d <= SKAN_DOL; d += 0.25) {
            for (double ox : offx) {
                for (double oz : offz) {
                    int bx = (int) Math.floor(loc.getX() + ox);
                    int by = (int) Math.floor(loc.getY() - 0.02 - d);
                    int bz = (int) Math.floor(loc.getZ() + oz);
                    Block b = loc.getWorld().getBlockAt(bx, by, bz);
                    Material m = b.getType();
                    if (m.isSolid() || this.climb(m)) return d;
                }
            }
        }
        return SKAN_DOL + 1.0;
    }

    private boolean climb(Material m) {
        String n = m.name();
        return n.equals("LADDER") || n.contains("VINE") || n.contains("SCAFFOLDING")
                || n.contains("TWISTING_VINES") || n.contains("WEEPING_VINES");
    }
}
