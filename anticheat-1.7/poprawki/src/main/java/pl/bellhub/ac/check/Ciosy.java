package pl.bellhub.ac.check;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import pl.bellhub.ac.Vexorac;

/**
 * Ciosy, ktorych zwykla gra nie potrafi zadac: obrot na cel i z powrotem w jednym ticku (Aura), dwa cele naraz,
 * krytyk bez skoku (Criticals), krysztal, na ktory gracz nie patrzy (AutoCrystal), oraz paczki zatrzymanych
 * pakietow (Blink).
 */
public final class Ciosy implements Listener {
    private static final class Stan {
        long blokadaDo, blokadaAlert, celMs, aimMs, triggerMs;
        int cel = -1;
        CheckType blokadaTyp = CheckType.AIMLOCK;
        final ArrayDeque<Long> powroty = new ArrayDeque<Long>(), krytyki = new ArrayDeque<Long>(), krysztaly = new ArrayDeque<Long>();
    }

    private final Vexorac plugin;
    private final Zaufanie zaufanie;
    private final Map<UUID, Stan> stany = new HashMap<UUID, Stan>();

    public Ciosy(Vexorac plugin, Zaufanie zaufanie) {
        this.plugin = plugin;
        this.zaufanie = zaufanie;
    }

    private Stan stan(Player p) { return this.stany.computeIfAbsent(p.getUniqueId(), k -> new Stan()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) { this.stany.remove(e.getPlayer().getUniqueId()); }

    private static int slad(ArrayDeque<Long> q, long okno) {
        long t = System.currentTimeMillis();
        q.addLast(t);
        while (t - q.peekFirst() > okno) q.removeFirst();
        return q.size();
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCios(PrePlayerAttackEntityEvent e) {
        Player p = e.getPlayer();
        Entity cel = e.getAttacked();
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        final int nr = cel.getEntityId();
        Pakiety.Akcja a = str == null ? null : str.wez(Pakiety.Typ.ATAK, q -> q.encja == nr);
        if (Bloki.pomijaj(p)) return;
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        if (cel instanceof Player) { s.cel = nr; s.celMs = now; }
        if (now < s.blokadaDo) {
            e.setCancelled(true);
            if (now - s.blokadaAlert > 500L) {
                s.blokadaAlert = now;
                this.plugin.violations().blokada(p, this.plugin.data(p), s.blokadaTyp, "ciosy zablokowane po wykryciu cheata");
            }
            return;
        }
        if (str != null && str.wysypuje() && this.plugin.panelAktywny(CheckType.BLINK) && !this.plugin.kalibracja().testuje(p)) {
            e.setCancelled(true);
            this.plugin.violations().blokada(p, this.plugin.data(p), CheckType.BLINK, "cios z zatrzymanych pakietow");
            return;
        }
        CheckType typ = null;
        String zle = null;
        if (a != null) {
            Pakiety.Klatka k = a.klatka;
            if (k.wieloruch()) {
                typ = k.obroty > 0 ? CheckType.AIMLOCK : CheckType.CRITICALS;
                zle = k.obroty > 0 ? "obraca sie na cel i z powrotem w jednej chwili" : "wysyla falszywe podskoki przed ciosem";
            } else if (k.koniec && k.atakiRozne >= this.plugin.konfigAC().auraCele) {
                typ = CheckType.MULTIAURA;
                zle = "bije " + k.atakiRozne + " cele w jednej chwili";
            } else if (k.slotWrocil) {
                typ = CheckType.WEAPONSWAP;
                zle = "podmienia bron tylko na chwile ciosu";
            }
        }
        if (zle != null && !this.plugin.panelAktywny(typ)) zle = null;
        if (zle == null && cel instanceof EnderCrystal && this.plugin.panelAktywny(CheckType.CRYSTAL)) {
            typ = CheckType.CRYSTAL;
            zle = this.krysztal(p, s, a, cel);
        }
        if (zle == null || this.test(p, typ, zle)) return;
        e.setCancelled(true);
        this.zglos(p, typ, zle);
    }

    /** Krysztal stoi nieruchomo, wiec klient i serwer widza go w tym samym miejscu: celownik musi w niego trafiac. */
    private String krysztal(Player p, Stan s, Pakiety.Akcja a, Entity cel) {
        Location l = cel.getLocation();
        BoundingBox b = new BoundingBox(l.getX() - 1.0, l.getY(), l.getZ() - 1.0, l.getX() + 1.0, l.getY() + 2.0, l.getZ() + 1.0).expand(0.1);
        float yaw = p.getLocation().getYaw(), pitch = p.getLocation().getPitch();
        boolean po = a != null && a.obrotPo;
        Spojrzenie oko = a == null ? Spojrzenie.z(p, yaw, pitch, false, 0f, 0f) : Spojrzenie.z(p, a.yawPrzed, a.pitchPrzed, po, a.yawPo, a.pitchPo);
        Vector w = oko.wejscie(b, 8.0);
        UUID id = p.getUniqueId();
        if (w == null) {
            Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
            if (str != null && str.wTeleporcie(a) || !this.zaufanie.zle("wzrok-krysztal", id)) return null;
            boolean pewne = a != null && (a.klatka.koniec || po);
            if (!pewne && slad(s.krysztaly, 5000L) < 2) return "?niszczy krysztal, na ktory nie patrzy";
            return "niszczy krysztal, na ktory nie patrzy";
        }
        this.zaufanie.dobrze("wzrok-krysztal", id);
        double d = oko.odleglosc(w.getX(), w.getY(), w.getZ()), zasieg = Spojrzenie.zasiegCiosu(p);
        return d > zasieg + this.plugin.konfigAC().krysztalZapas ? String.format(Locale.US, "niszczy krysztal z %.1f kratki", d) : null;
    }

    // ==================================================================================
    //  CRITICALS
    // ==================================================================================

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onKrytyk(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !e.isCritical() || Bloki.pomijaj(p)) return;
        if (!this.plugin.panelAktywny(CheckType.CRITICALS) || !this.plugin.ruch().udawanySkok(p)) return;
        String pw = "krytyk bez skoku";
        if (this.test(p, CheckType.CRITICALS, pw)) return;
        e.setCancelled(true);
        this.zglos(p, CheckType.CRITICALS, slad(this.stan(p).krytyki, 30000L) >= 2 ? pw : "?" + pw);
    }

    // ==================================================================================
    //  CO TICK
    // ==================================================================================

    /** Celownik skoczyl na cel, uderzyl i wrocil. Czlowiek tak nie potrafi raz za razem. */
    void powrot(Player p, Pakiety.Akcja w) {
        if (Bloki.pomijaj(p) || !this.plugin.panelAktywny(CheckType.AIMLOCK)) return;
        Stan s = this.stan(p);
        if (slad(s.powroty, 10000L) < this.plugin.konfigAC().skokIle && !w.szybko) return;
        s.powroty.clear();
        String pw = String.format(Locale.US, "celownik skacze na cel tylko na chwile ciosu (%.0f stopni i z powrotem)", w.kat);
        if (this.test(p, CheckType.AIMLOCK, pw)) return;
        this.zablokuj(s, CheckType.AIMLOCK, (long) (this.plugin.konfigAC().skokBlokada * 1000.0));
        this.zglos(p, CheckType.AIMLOCK, pw);
    }

    private void zablokuj(Stan s, CheckType t, long ile) {
        long now = System.currentTimeMillis();
        s.blokadaDo = Math.max(s.blokadaDo, now + ile);
        s.blokadaAlert = now;
        s.blokadaTyp = t;
    }

    /** Miejsca graczy z ostatnich 64 tickow serwera: [tick, x, z, y, wysokosc]. */
    private final Map<Integer, double[][]> miejsca = new HashMap<Integer, double[][]>();
    private int miejscaTick = -1;

    private void zapiszMiejsca(int tick) {
        if (this.miejscaTick == tick) return;
        this.miejscaTick = tick;
        for (Player q : org.bukkit.Bukkit.getOnlinePlayers()) {
            Location l = q.getLocation();
            this.miejsca.computeIfAbsent(q.getEntityId(), k -> new double[64][])[tick & 63] = new double[]{tick, l.getX(), l.getZ(), l.getY(), q.getHeight()};
        }
        if (tick % 200 == 0) this.miejsca.values().removeIf(m -> m[tick & 63] == null || m[tick & 63][0] != tick);
    }

    /** Aim assist i TriggerBot: porownanie celownika i ciosow z tym, co gracz widzi, przez cala walke. */
    void celownik(Player p, Pakiety.Strumien str) {
        int tick = this.plugin.tickNow();
        this.zapiszMiejsca(tick);
        Celownik c = str.celownik;
        Stan s = this.stany.get(p.getUniqueId());
        if (s == null || s.cel == -1 && c.cel == -1) return;
        if (s.cel != -1 && System.currentTimeMillis() - s.celMs > 5000L) s.cel = -1;
        c.zmienCel(s.cel);
        double[][] m = this.miejsca.get(s.cel);
        if (m == null) return;
        c.oko = p.getEyeHeight();
        c.zasieg = Spojrzenie.zasiegCiosu(p);
        c.spust.ladowanie = Spojrzenie.ladowanie(p);
        boolean licz = !Bloki.pomijaj(p) && !p.isGliding() && !p.isInsideVehicle() && !this.plugin.lagging();
        c.licz(t -> m[t & 63] != null && m[t & 63][0] == t ? java.util.Arrays.copyOfRange(m[t & 63], 1, 5) : null, licz);
        if ((tick + p.getEntityId()) % 10 != 0) return;
        this.trigger(p, s, c.spust);
        if (!this.plugin.panelAktywny(CheckType.AIM)) return;
        pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
        String pw = c.wyrok(kf.aimBlad, kf.aimPewnosc);
        if (pw == null || this.test(p, CheckType.AIM, pw)) return;
        long now = System.currentTimeMillis();
        this.zablokuj(s, CheckType.AIM, (long) ((now - s.aimMs < 120000L ? kf.aimBlokada2 : kf.aimBlokada) * 1000.0));
        s.aimMs = now;
        this.zglos(p, CheckType.AIM, pw);
    }

    /** TriggerBot: ciosy padaja za kazdym razem dokladnie wtedy, gdy staja sie mozliwe. */
    private void trigger(Player p, Stan s, Spust spust) {
        if (!this.plugin.panelAktywny(CheckType.TRIGGERBOT)) return;
        pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
        String pw = spust.wyrok(kf.triggerPewnosc);
        if (pw == null || this.test(p, CheckType.TRIGGERBOT, pw)) return;
        long now = System.currentTimeMillis();
        this.zablokuj(s, CheckType.TRIGGERBOT, (long) ((now - s.triggerMs < 120000L ? kf.triggerBlokada2 : kf.triggerBlokada) * 1000.0));
        s.triggerMs = now;
        this.zglos(p, CheckType.TRIGGERBOT, pw);
    }

    private boolean test(Player p, CheckType t, String pw) {
        if (!this.plugin.kalibracja().testuje(p)) return false;
        this.plugin.debug(p, "<aqua>[test]</aqua> " + t.nazwaAlert() + ": " + pw);
        return true;
    }

    private void zglos(Player p, CheckType t, String pw) {
        if (pw.startsWith("?")) this.plugin.violations().blokada(p, this.plugin.data(p), t, pw.substring(1));
        else this.plugin.violations().alertRuchBan(p, this.plugin.data(p), t, pw);
    }
}
