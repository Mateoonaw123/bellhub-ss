package pl.bellhub.ac.check;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import pl.bellhub.ac.KonfigAC;
import pl.bellhub.ac.Vexorac;

/**
 * BoatFly. Lodke prowadzi komputer gracza i w kazdym swoim ticku wysyla jeden pakiet z jej miejscem, wiec liczymy ja
 * dokladnie tak jak gra, pakiet po pakiecie (lag nic tu nie zmienia, bo pakiety przychodza wtedy pozniej, ale wszystkie):
 * w powietrzu z kazdym tickiem spada o 0.04 kratki szybciej, sama nigdy nie rusza w gore, a w bok wioslo doklada najwyzej 0.04.
 */
final class Lodki implements Listener {
    private static final double GRAWITACJA = 0.04, WIOSLO = 0.06;
    private static final int POWIETRZE = 0, BLOK = 1, WODA = 2, NIESIE = 3;

    private static final class Stan {
        UUID lodka;
        boolean zna;                    // mamy juz pierwszy pakiet z tej jazdy
        double x, y, z, dy;
        double spada;                   // najszybciej w gore, jak moze teraz leciec
        double rozped;                  // najszybciej w bok, jak moze teraz plynac
        double ponad, bokiem;           // ile kratek nazbieralo sie ponad to, co pozwala gra
        int oparcie, bezRuchu;
        Location dobre;                 // ostatnie miejsce, w ktorym stala albo plywala jak nalezy
        long karencjaDo, niesieOst, zakazDo, ostatnio;
        int razy;
    }

    private final Vexorac plugin;
    private final Map<UUID, Stan> stany = new HashMap<UUID, Stan>();

    Lodki(Vexorac plugin) { this.plugin = plugin; }

    void zapomnij(UUID id) { this.stany.remove(id); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) { this.zapomnij(e.getPlayer().getUniqueId()); }

    /** Po wykryciu cheat wsiada z powrotem w tym samym ticku, wiec przez chwile nie wsiadzie do zadnej lodki. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onWsiada(VehicleEnterEvent e) {
        if (!(e.getVehicle() instanceof Boat) || !(e.getEntered() instanceof Player p)) return;
        Stan s = this.stany.get(p.getUniqueId());
        if (s != null && System.currentTimeMillis() < s.zakazDo && !Vexorac.bypass(p)) e.setCancelled(true);
    }

    void tick(Player p, Pakiety.Strumien str) {
        if (!(p.getVehicle() instanceof Boat v) || v.getPassengers().isEmpty() || v.getPassengers().get(0) != p) {
            if (str.pojazd == -1) return;
            str.pojazd = -1;
            while (str.ruchPojazdu() != null);
            Stan s = this.stany.get(p.getUniqueId());
            if (s != null) s.lodka = null;
            return;
        }
        long now = System.currentTimeMillis();
        Stan s = this.stany.computeIfAbsent(p.getUniqueId(), k -> new Stan());
        boolean nowa = !v.getUniqueId().equals(s.lodka);
        if (nowa || p.getGameMode() == GameMode.CREATIVE || !v.hasGravity() || this.plugin.lagging() || Vexorac.bypass(p) || Pakiety.bedrock(p) || Pakiety.geyser(p)
                || !this.plugin.panelAktywny(CheckType.BOATFLY)) {
            str.pojazd = v.getEntityId();
            while (str.ruchPojazdu() != null);
            s.lodka = v.getUniqueId();
            s.zna = false;
            s.bezRuchu = 0;
            if (nowa) s.dobre = null;
            return;
        }
        // blok zniknal spod stojacej lodki: gracz dowie sie o tym dopiero, gdy dojdzie do niego pakiet
        if (s.zna && s.oparcie != POWIETRZE && oparcie(v, s.x, s.y, s.z) == POWIETRZE) s.karencjaDo = now + this.plugin.ping(p) * 3L / 2L + 600L;
        int ile = 0;
        for (double[] r; (r = str.ruchPojazdu()) != null; ++ile) if (this.ruch(p, v, s, str, r, now)) return;
        if (ile > 0 || !s.zna || s.oparcie != POWIETRZE) s.bezRuchu = 0;
        else if (++s.bezRuchu >= 40 && str.lagMs(now) >= 0L && str.lagMs(now) < 150L && p.isChunkSent(v.getLocation().getChunk())) {
            this.zlapany(p, v, s, "?łódka wisi w powietrzu, a gra gracza nic o niej nie mówi", now);
        }
    }

    /** Jeden tick lodki u gracza. @return true = zlapany, reszta pakietow jest juz niewazna */
    private boolean ruch(Player p, Boat v, Stan s, Pakiety.Strumien str, double[] r, long now) {
        double[] cofniety = str.pojazdCofniety;
        boolean serwer = cofniety != null && Math.abs(r[0] - cofniety[0]) + Math.abs(r[1] - cofniety[1]) + Math.abs(r[2] - cofniety[2]) < 0.003;
        if (!s.zna || serwer) {
            s.x = r[0]; s.y = r[1]; s.z = r[2];
            s.dy = s.spada = s.ponad = s.bokiem = 0.0;
            s.rozped = s.zna ? 0.0 : 1.0;       // ktos mogl wsiasc do lodki, ktora juz plynela
            s.oparcie = Math.abs(s.x - v.getX()) + Math.abs(s.z - v.getZ()) > 32.0 ? POWIETRZE : oparcie(v, s.x, s.y, s.z);
            s.zna = true;
            return false;
        }
        double dx = r[0] - s.x, dy = r[1] - s.y, dz = r[2] - s.z, h = Math.hypot(dx, dz), px = s.x, py = s.y, pz = s.z;
        KonfigAC kf = this.plugin.konfigAC();
        double tarcie = Math.max(0.9, Geo.sliskosc(v.getWorld(), px, py + 0.3, pz, v.getWidth() / 2.0 + 0.3));
        double wolno = (s.rozped * tarcie + WIOSLO) * kf.jazdaZapas;
        s.bokiem = Math.max(0.0, s.bokiem - 0.02 + Math.max(0.0, h - wolno));
        s.rozped = Math.min(h, wolno);
        int przed = s.oparcie, o = h > 8.0 || Math.abs(dy) > 12.0 ? POWIETRZE : oparcie(v, r[0], r[1], r[2]);
        s.x = r[0]; s.y = r[1]; s.z = r[2];
        s.oparcie = o;
        int naj = Math.max(przed, o);
        if (naj == NIESIE) s.niesieOst = now;
        boolean karencja = now < s.karencjaDo || now - s.niesieOst < 5000L || now - str.pojazdPchniety < 1500L + 2L * this.plugin.ping(p);
        double ponad = 0.0;
        if (karencja) {
            s.spada = Math.max(0.0, dy);
            s.ponad = s.bokiem = 0.0;
        } else if (naj == WODA) {               // woda wypycha lodke, a po wpadnieciu do niej gra stawia ja od razu na powierzchni
            ponad = dy - 0.3 - Math.max(0.0, -s.dy);
            s.spada = 0.15;
        } else if (naj == BLOK) {               // lodka nie umie wjechac nawet na polowke bloku
            ponad = dy - 0.05;
            s.spada = 0.0;
        } else {
            s.spada -= GRAWITACJA;
            ponad = dy - s.spada - 0.003;
            s.spada = Math.min(s.spada, dy);
        }
        s.dy = dy;
        s.ponad = Math.max(0.0, s.ponad + (ponad > 0.0 ? ponad : -0.02));
        if (s.ponad == 0.0 && s.bokiem == 0.0) {
            if (naj != POWIETRZE) s.dobre = new Location(v.getWorld(), s.x, s.y, s.z, v.getLocation().getYaw(), 0.0f);
            return false;
        }
        boolean lata = s.ponad >= kf.lodkaUnosi, pedzi = s.bokiem >= 1.0;
        if (!lata && !pedzi) return false;
        BoundingBox b = pudlo(v, s.x, s.y, s.z);
        for (Entity e : v.getWorld().getNearbyEntities(b.clone().expand(0.5, 1.0, 0.5))) {
            if (e == v || v.getPassengers().contains(e)) continue;
            // na innej lodce albo shulkerze mozna stac, a tlum istot potrafi popchnac
            if (e instanceof Boat || e instanceof org.bukkit.entity.Shulker || e.getType().name().equals("HAPPY_GHAST")) lata = false;
            pedzi = pedzi && s.bokiem >= 3.0;
        }
        if (!lata && !pedzi) return false;
        this.zlapany(p, v, s, lata ? (dy > 0.05 ? "leci łódką w górę" : naj == POWIETRZE ? "łódka wisi w powietrzu zamiast spadać" : "łódka unosi się nad ziemią")
                : String.format(Locale.US, "łódka płynie %.1f kratki/s (gra pozwala na %.1f)", 20.0 * h, 20.0 * wolno), now);
        return true;
    }

    private void zlapany(Player p, Boat v, Stan s, String pw, long now) {
        s.zna = false;
        s.bezRuchu = 0;
        if (this.plugin.kalibracja().testuje(p)) {
            this.plugin.debug(p, "<aqua>[test]</aqua> " + CheckType.BOATFLY.nazwaAlert() + ": " + pw);
            return;
        }
        s.razy = now - s.ostatnio < 180000L ? Math.min(6, s.razy + 1) : 1;
        s.ostatnio = now;
        s.zakazDo = now + (long) (1000.0 * this.plugin.konfigAC().lodkaZakaz * s.razy);
        s.lodka = null;
        Location dobre = s.dobre;
        s.dobre = null;
        p.leaveVehicle();
        v.setVelocity(new Vector(0.0, -0.4, 0.0));
        Location l = p.getLocation();
        if (dobre != null && dobre.getWorld() == l.getWorld() && dobre.distanceSquared(l) < 10000.0) {
            v.teleport(dobre);
            Location g = dobre.clone();
            g.setYaw(l.getYaw());
            g.setPitch(l.getPitch());
            p.teleport(g);
        }
        if (pw.startsWith("?")) this.plugin.violations().blokada(p, this.plugin.data(p), CheckType.BOATFLY, pw.substring(1));
        else this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.BOATFLY, pw);
    }

    private static BoundingBox pudlo(Boat v, double x, double y, double z) {
        double pol = v.getWidth() / 2.0;
        return new BoundingBox(x - pol, y, z - pol, x + pol, y + v.getHeight(), z + pol);
    }

    /** Co trzyma lodke w tym miejscu (z zapasem kratki w dol i 0.3 w bok): nic, blok, woda albo cos, co niesie ja w gore. */
    private static int oparcie(Boat v, double x, double y, double z) {
        World w = v.getWorld();
        BoundingBox b = pudlo(v, x, y, z);
        int wynik = POWIETRZE;
        for (int bx = (int) Math.floor(b.getMinX() - 0.3); bx <= (int) Math.floor(b.getMaxX() + 0.3); ++bx) {
            for (int bz = (int) Math.floor(b.getMinZ() - 0.3); bz <= (int) Math.floor(b.getMaxZ() + 0.3); ++bz) {
                for (int by = (int) Math.floor(b.getMinY() - 1.0); by <= (int) Math.floor(b.getMaxY() + 0.3); ++by) {
                    Block k = w.getBlockAt(bx, by, bz);
                    Material m = k.getType();
                    if (m.isAir()) continue;
                    if (m == Material.BUBBLE_COLUMN || m == Material.SLIME_BLOCK || m.name().contains("PISTON") || m.name().contains("SHULKER_BOX")) return NIESIE;
                    if (k.isLiquid() || k.getBlockData() instanceof org.bukkit.block.data.Waterlogged q && q.isWaterlogged()
                            || m == Material.KELP || m == Material.KELP_PLANT || m == Material.SEAGRASS || m == Material.TALL_SEAGRASS) wynik = WODA;
                    else if (wynik == POWIETRZE && (!k.isPassable() || m == Material.COBWEB || m == Material.POWDER_SNOW || m == Material.SWEET_BERRY_BUSH || m == Material.LILY_PAD)) wynik = BLOK;
                }
            }
        }
        return wynik;
    }
}
