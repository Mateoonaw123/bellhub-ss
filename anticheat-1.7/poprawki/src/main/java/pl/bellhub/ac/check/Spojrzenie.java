package pl.bellhub.ac.check;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * Gdzie patrzy gracz, policzone dokladnie tak jak w grze: oczy w miejscu z ostatniego ruchu, kierunek z obrotu
 * wyslanego w tym samym ticku. Zwykly klient wybiera blok takim wlasnie promieniem, wiec trafiony punkt MUSI na nim lezec.
 */
final class Spojrzenie {
    private static final double[] OCZY = {1.62, 1.27, 1.54, 0.4}, OCZY_STOI = {1.62, 1.27, 1.54};
    private static final java.util.Map<Player, Long> LEZAL = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    final double[] ex;              // x, y1, y2, ... , z
    final Vector[] kierunki;

    private Spojrzenie(double[] ex, Vector[] kierunki) { this.ex = ex; this.kierunki = kierunki; }

    /** @param po czy znamy obrot wyslany zaraz po czynnosci (wlasnie nim klient celowal) */
    static Spojrzenie z(Player p, float yaw1, float pitch1, boolean po, float yaw2, float pitch2) {
        return z(p, p.getLocation(), yaw1, pitch1, po, yaw2, pitch2);
    }

    static Spojrzenie z(Player p, Location l, float yaw1, float pitch1, boolean po, float yaw2, float pitch2) {
        double skala = 1.0;
        try { skala = Math.max(0.05, p.getEyeHeight(true) / 1.62); } catch (Throwable stareApi) { }
        double[] oczy = mozeLezec(p, l, skala) ? OCZY : OCZY_STOI;
        double[] e = new double[oczy.length + 2];
        e[0] = l.getX();
        for (int i = 0; i < oczy.length; ++i) e[i + 1] = l.getY() + oczy[i] * skala;
        e[e.length - 1] = l.getZ();
        Vector a = kierunek(yaw1, pitch1);
        return new Spojrzenie(e, po ? new Vector[]{kierunek(yaw2, pitch2), a} : new Vector[]{a});
    }

    /** Gracz wlasnie wstal (albo polozyl sie): jeszcze przez chwile jego gra moze widziec to inaczej niz serwer. */
    static void lezal(Player p) { LEZAL.put(p, System.currentTimeMillis()); }

    /**
     * Czy oczy gracza moga byc tuz nad ziemia. Tak nisko patrzy tylko ten, kto plywa, czolga sie, leci na elytrze albo
     * wiruje z trojzebem. Gra decyduje o tym sama, przed serwerem, wiec poza serwerem patrzymy tez na to, co jest dookola.
     */
    static boolean mozeLezec(Player p, Location l, double skala) {
        try {
            if (p.getEyeHeight() < skala || p.isGliding() || p.isSwimming() || p.isRiptiding() || p.isInWater()) return true;
            Long kiedy = LEZAL.get(p);
            if (kiedy != null && System.currentTimeMillis() - kiedy < 1500L + Math.min(2000, p.getPing())) return true;
            org.bukkit.inventory.ItemStack klata = p.getInventory().getChestplate();
            if (klata != null && klata.getType() == org.bukkit.Material.ELYTRA) return true;
            World w = l.getWorld();
            int x = f(l.getX()), y = f(l.getY()), z = f(l.getZ());
            for (int dy = -1; dy <= 1; ++dy) if (w.getBlockAt(x, y + dy, z).isLiquid()) return true;
            // pod sufitem nizszym niz kucajacy gracz gra kladzie go na ziemi; ruchu z tego ticku serwer moze jeszcze nie znac
            for (int i = 0; i < 9; ++i) {
                double nx = l.getX() + (i % 3 - 1) * 0.35, nz = l.getZ() + (i / 3 - 1) * 0.35, ny = l.getY();
                if (zderza(w, nx, ny, nz, 0.3 * skala, 1.5 * skala) && !zderza(w, nx, ny, nz, 0.3 * skala, 0.6 * skala)) return true;
            }
            return false;
        } catch (Throwable stareApi) { return true; }
    }

    private static boolean zderza(World w, double x, double y, double z, double r, double wys) {
        return w.hasCollisionsIn(new BoundingBox(x - r + 0.001, y + 0.001, z - r + 0.001, x + r - 0.001, y + wys - 0.001, z + r - 0.001));
    }

    static Vector kierunek(float yaw, float pitch) {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch), c = Math.cos(p);
        return new Vector(-Math.sin(y) * c, -Math.sin(p), Math.cos(y) * c);
    }

    double x() { return this.ex[0]; }
    double z() { return this.ex[this.ex.length - 1]; }
    int ileOczu() { return this.ex.length - 2; }
    double y(int i) { return this.ex[i + 1]; }

    /** Najmniejsza odleglosc punktu od ktoregokolwiek z mozliwych promieni wzroku. */
    double odPromienia(double px, double py, double pz) {
        double naj = Double.MAX_VALUE;
        for (int i = 0; i < this.ileOczu(); ++i) {
            double dx = px - this.x(), dy = py - this.y(i), dz = pz - this.z();
            for (Vector k : this.kierunki) {
                double t = Math.max(0.0, dx * k.getX() + dy * k.getY() + dz * k.getZ());
                double a = dx - t * k.getX(), b = dy - t * k.getY(), c = dz - t * k.getZ();
                naj = Math.min(naj, Math.sqrt(a * a + b * b + c * c));
            }
        }
        return naj;
    }

    /** Najblizszy punkt wejscia promienia w pudlo albo null, gdy zaden promien go nie dotyka. */
    Vector wejscie(BoundingBox b, double zasieg) {
        Vector naj = null;
        double d = Double.MAX_VALUE;
        for (int i = 0; i < this.ileOczu(); ++i) {
            Vector o = new Vector(this.x(), this.y(i), this.z());
            if (b.contains(o)) return o;
            for (Vector k : this.kierunki) {
                org.bukkit.util.RayTraceResult r = b.rayTrace(o, k, zasieg);
                if (r == null) continue;
                double q = r.getHitPosition().distanceSquared(o);
                if (q < d) { d = q; naj = r.getHitPosition(); }
            }
        }
        return naj;
    }

    static final int MIMO = 0, ZASLONIETY = 1, WIDAC = 2;

    /**
     * Czy gracz widzi blok, w ktory uderza. Kazdy mozliwy promien (wysokosc oczu i obrot) sprawdzamy OSOBNO, od oka do
     * tego bloku. Punkt trafienia z jednej wysokosci oczu nie moze byc oceniany z innej: promien z oczu lezacego gracza
     * wchodzi w podloge duzo blizej i z oczu stojacego ten punkt jest pod ziemia.
     */
    int widzi(World w, Block b, java.util.Set<Block> pomin, double zasieg) {
        BoundingBox pudlo = BoundingBox.of(b).expand(0.06);
        int wynik = MIMO;
        for (int i = 0; i < this.ileOczu(); ++i) {
            Vector o = new Vector(this.x(), this.y(i), this.z());
            if (pudlo.contains(o)) return WIDAC;
            for (Vector k : this.kierunki) {
                org.bukkit.util.RayTraceResult r = pudlo.rayTrace(o, k, zasieg);
                if (r == null) continue;
                Vector h = r.getHitPosition();
                if (!zasloniete(w, b, pomin, o.getX(), o.getY(), o.getZ(), h.getX(), h.getY(), h.getZ())) return WIDAC;
                wynik = ZASLONIETY;
            }
        }
        return wynik;
    }

    double odleglosc(double px, double py, double pz) {
        double naj = Double.MAX_VALUE;
        for (int i = 0; i < this.ileOczu(); ++i) {
            double dx = px - this.x(), dy = py - this.y(i), dz = pz - this.z();
            naj = Math.min(naj, Math.sqrt(dx * dx + dy * dy + dz * dz));
        }
        return naj;
    }

    /** Czy z zadnej mozliwej wysokosci oczu nie widac strony bloku o tej normalnej. */
    boolean zaSciana(double px, double py, double pz, int nx, int ny, int nz) {
        for (int i = 0; i < this.ileOczu(); ++i) {
            double s = (px - this.x()) * nx + (py - this.y(i)) * ny + (pz - this.z()) * nz;
            if (s < 0.02) return false;
        }
        return true;
    }

    /** Czy miedzy oczami a punktem stoi pelny blok (inny niz ten klikniety). */
    boolean zasloniete(World w, Block cel, double px, double py, double pz) { return this.zasloniete(w, cel, java.util.Set.of(), px, py, pz); }

    /** @param pomin bloki, ktorych u klienta juz nie ma (skopal je, a serwer jeszcze liczy) */
    boolean zasloniete(World w, Block cel, java.util.Set<Block> pomin, double px, double py, double pz) {
        for (int i = 0; i < this.ileOczu(); ++i) {
            if (!zasloniete(w, cel, pomin, this.x(), this.y(i), this.z(), px, py, pz)) return false;
        }
        return true;
    }

    private static boolean zasloniete(World w, Block cel, java.util.Set<Block> pomin, double ax, double ay, double az, double bx, double by, double bz) {
        double dx = bx - ax, dy = by - ay, dz = bz - az, dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dl < 0.05) return false;
        int x = f(ax), y = f(ay), z = f(az), kx = f(bx), ky = f(by), kz = f(bz);
        if (w.getBlockAt(x, y, z).getType().isOccluding()) return false;       // glowa w bloku: gra tez wtedy klika "zza sciany"
        int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
        double tx = dx == 0 ? 9e9 : ((sx > 0 ? x + 1 : x) - ax) / dx, ty = dy == 0 ? 9e9 : ((sy > 0 ? y + 1 : y) - ay) / dy, tz = dz == 0 ? 9e9 : ((sz > 0 ? z + 1 : z) - az) / dz;
        double kr = 0.0;
        for (int n = 0; n < 24; ++n) {
            double t = Math.min(tx, Math.min(ty, tz));
            if (t >= 1.0) return false;
            if (t == tx) { x += sx; tx += sx / dx; }
            else if (t == ty) { y += sy; ty += sy / dy; }
            else { z += sz; tz += sz / dz; }
            kr = Math.min(1.0, Math.min(tx, Math.min(ty, tz))) - t;
            if (cel != null && cel.getX() == x && cel.getY() == y && cel.getZ() == z) return false;
            if (kr * dl > 0.08 && w.getBlockAt(x, y, z).getType().isOccluding() && !pomin.contains(w.getBlockAt(x, y, z))) return true;
        }
        return false;
    }

    private static int f(double d) { return (int) Math.floor(d); }

    static double zasiegBlokow(Player p) { return atrybut(p, "BLOCK_INTERACTION_RANGE", 4.5); }
    static double zasiegCiosu(Player p) { return atrybut(p, "ENTITY_INTERACTION_RANGE", 3.0); }

    /** Po ilu tickach bron w rece jest w pelni naladowana. */
    static int ladowanie(Player p) {
        try {
            AttributeInstance i = p.getAttribute(Attribute.ATTACK_SPEED);
            return i == null || i.getValue() < 0.2 ? 13 : (int) Math.ceil(20.0 / i.getValue());
        } catch (Throwable t) { return 13; }
    }

    private static double atrybut(Player p, String nazwa, double domyslnie) {
        try {
            Attribute a = nazwa.startsWith("BLOCK") ? Attribute.BLOCK_INTERACTION_RANGE : Attribute.ENTITY_INTERACTION_RANGE;
            AttributeInstance i = p.getAttribute(a);
            return i == null ? domyslnie : Math.max(domyslnie, i.getValue());
        } catch (Throwable t) { return domyslnie; }
    }
}
