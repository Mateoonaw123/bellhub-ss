package pl.bellhub.ac.check;

import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.Vexorac;

/**
 * Ciosy przez pajeczyne. Pajeczyna nie zatrzymuje gracza, ale dla celownika to pelny blok: zwykla gra kopie wtedy
 * pajeczyne, zamiast bic gracza za nia (albo gracza, ktory siedzi w niej gleboko). Kto ma glowe w pajeczynie, nie
 * uderzy w ogole nikogo. Trafic mozna tylko w to, co wystaje przed pajeczyne.
 */
final class Pajeczyna {
    /** O tyle zmniejszamy pajeczyne: starszy klient nie wysyla ruchow ponizej 0.03 kratki. */
    private static final double BRZEG = 0.03;
    private static final double ZAPAS = 0.02;

    private Pajeczyna() {}

    /** Czy ten cios nie mial prawa sie udac, bo kazdy mozliwy promien wzroku wpada najpierw w pajeczyne. */
    static boolean zaslania(Vexorac plugin, Player p, Pakiety.Strumien str, Pakiety.Akcja a, Entity cel) {
        if (a == null || str == null || str.bezPajeczyn || Double.isNaN(a.px) || str.wTeleporcie(a) || p.isInsideVehicle() || cel.isInsideVehicle()) return false;
        World w = p.getWorld();
        if (w != cel.getWorld() || !blisko(w, a, cel.getLocation())) return false;
        List<BoundingBox> miejsca;
        if (cel instanceof Player q) miejsca = zPrzejsciami(CombatCheck.gdzieWidzi(plugin, p, q));
        else {
            Location l = cel.getLocation();
            miejsca = List.of(new BoundingBox(l.getX() - 1.0, l.getY(), l.getZ() - 1.0, l.getX() + 1.0, l.getY() + 2.0, l.getZ() + 1.0));
        }
        if (!a.obrotPo && !a.bezObrotu) return false;      // pakiety sie rwa i jeszcze nie wiadomo, gdzie naprawde patrzyl
        Vector po = a.obrotPo ? Spojrzenie.kierunek(a.yawPo, a.pitchPo) : null, przed = Spojrzenie.kierunek(a.yawPrzed, a.pitchPrzed);
        for (double oko : oczy(plugin, p)) {
            Vector o = new Vector(a.px, a.py + oko, a.pz);
            // zwykla gra celuje obrotem, ktory wysyla zaraz po ciosie; tylko u starszych klientow nie wiadomo tego na pewno
            if (po != null && !zaslania(w, str, a, o, po, miejsca)) return false;
            if ((po == null || !str.prawdziweTicki()) && !zaslania(w, str, a, o, przed, miejsca)) return false;
        }
        return true;
    }

    /** Gra przesuwa gracza plynnie miedzy miejscami, ktore dostala, wiec liczy sie tez kazde miejsce pomiedzy dwoma kolejnymi. */
    private static List<BoundingBox> zPrzejsciami(List<BoundingBox> m) {
        if (m.size() < 2) return m;
        List<BoundingBox> w = new java.util.ArrayList<>(m.size() - 1);
        for (int i = 1; i < m.size(); ++i) w.add(m.get(i - 1).clone().union(m.get(i)));
        return w;
    }

    /** Wysokosci oczu, z ktorych gracz mogl patrzec. Zmiana pozycji ciala dochodzi do serwera z opoznieniem. */
    private static double[] oczy(Vexorac plugin, Player p) {
        double skala = Math.max(0.05, p.getEyeHeight(true) / 1.62);
        PlayerData d = plugin.data(p);
        boolean stala = org.bukkit.Bukkit.getCurrentTick() - d.pozaTick >= 10, kuca = p.getPose() == Pose.SNEAKING;
        if (stala && kuca == p.isSneaking()) {
            if (kuca) return new double[]{1.27 * skala, 1.54 * skala};
            if (p.getPose() == Pose.STANDING) return new double[]{1.62 * skala};
        }
        return new double[]{1.62 * skala, 1.27 * skala, 1.54 * skala, 0.4 * skala};
    }

    /** Szybkie sito: bez pajeczyny miedzy graczami nie ma czego liczyc. */
    private static boolean blisko(World w, Pakiety.Akcja a, Location cel) {
        int x1 = f(Math.min(a.px, cel.getX()) - 0.8), x2 = f(Math.max(a.px, cel.getX()) + 0.8), z1 = f(Math.min(a.pz, cel.getZ()) - 0.8), z2 = f(Math.max(a.pz, cel.getZ()) + 0.8);
        int y1 = Math.max(w.getMinHeight(), f(Math.min(a.py, cel.getY()))), y2 = Math.min(w.getMaxHeight() - 1, f(Math.max(a.py, cel.getY()) + 2.0));
        if (x2 - x1 > 10 || z2 - z1 > 10 || y2 - y1 > 10) return false;
        for (int x = x1; x <= x2; ++x) for (int z = z1; z <= z2; ++z) for (int y = y1; y <= y2; ++y) if (w.getBlockAt(x, y, z).getType() == Material.COBWEB) return true;
        return false;
    }

    private static boolean zaslania(World w, Pakiety.Strumien str, Pakiety.Akcja a, Vector o, Vector k, List<BoundingBox> miejsca) {
        double wzdluz = Double.MAX_VALUE, najblizej = Double.MAX_VALUE;
        for (BoundingBox b : miejsca) {
            if (b.contains(o)) return false;
            RayTraceResult r = b.rayTrace(o, k, 8.0);
            if (r != null) wzdluz = Math.min(wzdluz, r.getHitPosition().distance(o));
            najblizej = Math.min(najblizej, pl.bellhub.ac.util.Collision.distance(o.getX(), o.getY(), o.getZ(), b));
        }
        // gdy promien w ogole mija cel, liczy sie najblizszy punkt ciala: dalej celu na pewno nie bylo
        return doPajeczyny(w, str, a, o, k, wzdluz == Double.MAX_VALUE ? najblizej : wzdluz) >= 0.0;
    }

    /** Ile kratek od oka jest pierwsza pajeczyna, ktora klient juz zna, albo -1, gdy blizej niz "limit" zadnej nie ma. */
    private static double doPajeczyny(World w, Pakiety.Strumien str, Pakiety.Akcja a, Vector o, Vector k, double limit) {
        double t = 0.0;
        int px = Integer.MIN_VALUE, py = 0, pz = 0;
        for (int n = 0; n < 40 && t < limit; ++n) {
            int x = f(o.getX() + k.getX() * (t + 1.0E-6)), y = f(o.getY() + k.getY() * (t + 1.0E-6)), z = f(o.getZ() + k.getZ() * (t + 1.0E-6));
            if ((x != px || y != py || z != pz) && w.getBlockAt(x, y, z).getType() == Material.COBWEB && str.znaPajeczyne(a, x, y, z)) {
                double[] c = przeciecie(o, k, x, y, z);
                if (c != null && c[0] < limit - ZAPAS) return c[0];
            }
            px = x; py = y; pz = z;
            t = Math.max(t + 1.0E-5, wyjscie(o, k, x, y, z));
        }
        return -1.0;
    }

    /** Gdzie promien wchodzi w troche zmniejszona pajeczyne i gdzie z niej wychodzi. */
    private static double[] przeciecie(Vector o, Vector k, int x, int y, int z) {
        double[] p = {o.getX(), o.getY(), o.getZ()}, d = {k.getX(), k.getY(), k.getZ()}, m = {x, y, z};
        double od = 0.0, dod = Double.MAX_VALUE;
        for (int i = 0; i < 3; ++i) {
            double a = m[i] + BRZEG, b = m[i] + 1.0 - BRZEG;
            if (Math.abs(d[i]) < 1.0E-9) {
                if (p[i] < a || p[i] > b) return null;
                continue;
            }
            double t1 = (a - p[i]) / d[i], t2 = (b - p[i]) / d[i];
            od = Math.max(od, Math.min(t1, t2));
            dod = Math.min(dod, Math.max(t1, t2));
        }
        return od < dod ? new double[]{od, dod} : null;
    }

    private static double wyjscie(Vector o, Vector k, int x, int y, int z) {
        double[] p = {o.getX(), o.getY(), o.getZ()}, d = {k.getX(), k.getY(), k.getZ()}, m = {x, y, z};
        double t = Double.MAX_VALUE;
        for (int i = 0; i < 3; ++i) if (Math.abs(d[i]) > 1.0E-9) t = Math.min(t, ((d[i] > 0.0 ? m[i] + 1.0 : m[i]) - p[i]) / d[i]);
        return t;
    }

    private static int f(double d) { return (int) Math.floor(d); }
}
