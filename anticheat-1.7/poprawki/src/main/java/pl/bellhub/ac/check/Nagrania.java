package pl.bellhub.ac.check;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import pl.bellhub.ac.KonfigAC;
import pl.bellhub.ac.Vexorac;
import pl.bellhub.ac.ViolationManager;

/** Nagrywanie walk na polecenie administratora (/ac nagraj). Gdy nikt nie jest nagrywany, nic nie robi. */
public final class Nagrania implements Listener {
    public static final int DOMYSLNIE = 120, NAJKROCEJ = 20, NAJDLUZEJ = 600;
    private static final double BLISKO = 24.0;

    private final Vexorac plugin;
    private final Map<UUID, Nagranie> trwaja = new ConcurrentHashMap<UUID, Nagranie>();

    public Nagrania(Vexorac plugin) { this.plugin = plugin; }

    /** Trwajace nagranie gracza albo null. */
    public Nagranie trwa(Player p) { return this.trwaja.isEmpty() ? null : this.trwaja.get(p.getUniqueId()); }

    public Collection<Nagranie> wszystkie() { return this.trwaja.values(); }

    // ================================================================== start i koniec

    /**
     * Zaczyna nagrywac gracza.
     * @param mow dokad napisac, gdy plik bedzie gotowy (zawsze w glownym watku)
     */
    public void start(Player p, int sekundy, Consumer<String> mow) throws IOException {
        this.stop(p.getUniqueId(), false);
        this.plugin.wyczysc(p.getUniqueId());       // w nagraniu ma byc widac tylko to, co gracz robi teraz
        String nick = p.getName().replaceAll("[^A-Za-z0-9_.]", "_");
        File plik = new File(new File(this.plugin.getDataFolder(), "nagrania"), nick + "_" + new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date()) + ".zip");
        Nagranie[] n = new Nagranie[1];
        n[0] = new Nagranie(p.getUniqueId(), p.getName(), plik, sekundy, this.naglowek(p), () -> this.wGlownym(() -> this.gotowe(n[0], mow)));
        this.trwaja.put(p.getUniqueId(), n[0]);
        this.podlacz(p.getUniqueId(), n[0]);
    }

    private void wGlownym(Runnable r) { if (this.plugin.isEnabled()) Bukkit.getScheduler().runTask((Plugin) this.plugin, r); }

    private void gotowe(Nagranie n, Consumer<String> mow) {
        if (n.blad() != null) mow.accept("<red>Nagranie gracza <white>" + n.nick + "</white> nie zapisało się: " + n.blad().replace("<", "\\<"));
        else {
            mow.accept("<green><bold>Nagranie gotowe.</bold></green> <gray>Wyślij plik <white>plugins/" + this.plugin.getDataFolder().getName() + "/nagrania/" + n.plik.getName()
                    + "</white> (" + Math.max(1L, n.plik.length() / 1024L) + " KB).");
            mow.accept("<gray>" + n.podsumowanie(this.plugin.konfigAC()::nazwaBezpieczna));
        }
    }

    private void podlacz(UUID id, Nagranie n) {
        Player p = Bukkit.getPlayer(id);
        Pakiety.Strumien s = p == null || this.plugin.pakiety() == null ? null : this.plugin.pakiety().strumien(p);
        if (s != null) s.celownik.zapis = s.zapis = n;
    }

    public boolean stop(UUID id, boolean czekaj) {
        Nagranie n = this.trwaja.remove(id);
        if (n == null) return false;
        this.podlacz(id, null);
        n.zamknij(czekaj);
        return true;
    }

    /** Wylaczenie serwera: pliki musza byc zamkniete, zanim znikna klasy pluginu. */
    public void stopWszystkie() { for (UUID id : new ArrayList<UUID>(this.trwaja.keySet())) this.stop(id, true); }

    // ================================================================== co wiemy o graczu

    /** Powody, dla ktorych antycheat moze nie lapac albo nie banowac tego gracza. */
    public List<String> uwagi(Player p) {
        List<String> w = new ArrayList<String>();
        KonfigAC k = this.plugin.konfigAC();
        if (Vexorac.pomijany(p.getUniqueId()) > 0L) w.add("Ten gracz jest teraz pomijany przez /ac pomin, więc antycheat go nie sprawdza. Wpisz /ac pilnuj " + p.getName() + ".");
        else if (Vexorac.bypass(p)) w.add("Ten gracz ma uprawnienie vexorac.bypass, więc antycheat w ogóle go nie sprawdza. Zabierz mu je na czas testu.");
        if (p.hasPermission("vexorac.noban")) w.add((p.isOp() ? "Ten gracz jest OP-em" : "Ten gracz ma uprawnienie vexorac.noban") + ", więc antycheat blokuje i pokazuje alerty, ale nigdy go nie zbanuje.");
        GameMode g = p.getGameMode();
        if (g == GameMode.CREATIVE || g == GameMode.SPECTATOR) w.add("Ten gracz jest w trybie " + (g == GameMode.CREATIVE ? "kreatywnym" : "widza") + ", a wtedy antycheat go nie sprawdza.");
        if (Pakiety.bedrock(p)) w.add("Ten gracz gra z telefonu albo konsoli (Bedrock), więc jego pakietów nie da się czytać.");
        else if (this.plugin.pakiety() == null || this.plugin.pakiety().strumien(p) == null) w.add("Nie mogę czytać pakietów tego gracza, więc wykrywanie aury nie działa. Sprawdź w konsoli, czy Vexorac nie pokazał błędu.");
        List<String> off = new ArrayList<String>(), bezBana = new ArrayList<String>();
        for (CheckType t : new CheckType[]{CheckType.AIMLOCK, CheckType.TRIGGERBOT, CheckType.AIM, CheckType.MULTIAURA, CheckType.WALLHIT, CheckType.REACH, CheckType.HITBOX}) {
            if (!this.plugin.panelAktywny(t)) off.add(k.nazwaBezpieczna(t));
            else if (t == CheckType.AIMLOCK && !k.banujeFor(t)) bezBana.add(k.nazwaBezpieczna(t));
        }
        if (!off.isEmpty()) w.add("Wyłączone w ustawieniach: " + String.join(", ", off) + ". Włączysz je przez /ac wlacz <nazwa>.".replace("<nazwa>", "nazwa"));
        if (!bezBana.isEmpty()) w.add(String.join(", ", bezBana) + " jest ustawiona tak, że nie banuje.");
        if (ViolationManager.trybNauki) w.add("Włączony jest tryb nauki, w którym nic nie liczy się do bana.");
        if (this.plugin.kalibracja().testuje(p)) w.add("Trwa /ac test tego gracza, a wtedy antycheat go nie blokuje. Wpisz /ac test stop.");
        if (this.plugin.lagging()) w.add("Serwer teraz się zacina, a wtedy antycheat jest łagodniejszy.");
        if (k.lagLagodniej && this.plugin.ping(p) >= k.lagPing) w.add("Gracz ma laga (ping " + this.plugin.ping(p) + "), więc do bana liczy się tylko część wykryć.");
        return w;
    }

    private String naglowek(Player p) {
        StringBuilder b = new StringBuilder("# Vexorac ").append(this.plugin.getDescription().getVersion()).append(", nagranie 1\n");
        KonfigAC k = this.plugin.konfigAC();
        Pakiety.Strumien s = this.plugin.pakiety() == null ? null : this.plugin.pakiety().strumien(p);
        long t = System.currentTimeMillis();
        linia(b, "serwer", Bukkit.getVersion() + " / " + Bukkit.getBukkitVersion());
        linia(b, "gracz", p.getName() + ", istota " + p.getEntityId() + ", ping " + p.getPing() + ", gra " + p.getProtocolVersion() + ", program " + p.getClientBrandName() + ", OP " + p.isOp());
        linia(b, "strumien", s == null ? "brak" : "stary " + s.stary + ", prawdziwe ticki " + s.prawdziweTicki() + ", sztuczne pongi " + s.falszywePongi + ", bez pajeczyn " + s.bezPajeczyn
                + ", ping " + s.pingMin(t) + "-" + s.pingMax(t) + ", lag " + s.lagMs(t));
        for (String u : this.uwagi(p)) linia(b, "uwaga", u);
        for (CheckType c : CheckType.values()) linia(b, "check", c.key() + " wlaczony " + this.plugin.panelAktywny(c) + ", ban " + k.banujeFor(c) + ", prog " + k.progFor(c));
        if (this.plugin.ustawienia() != null) for (String z : this.plugin.ustawienia().zmienione()) linia(b, "zmienione", z);
        List<String> inne = new ArrayList<String>();
        for (Plugin q : Bukkit.getPluginManager().getPlugins()) inne.add(q.getName() + " " + q.getDescription().getVersion());
        linia(b, "pluginy", String.join(", ", inne));
        return b.toString();
    }

    private static void linia(StringBuilder b, String co, Object v) { b.append("# ").append(co).append(": ").append(String.valueOf(v).replace('\n', ' ')).append('\n'); }

    // ================================================================== co tick

    /** Przed przeliczeniem celownika: gdzie w tym ticku sa gracze dookola. */
    void tick(Player p, Pakiety.Strumien str) {
        Nagranie n = this.trwa(p);
        if (n == null) return;
        long now = System.currentTimeMillis();
        if (n.minelo(now)) {
            this.stop(p.getUniqueId(), false);
            return;
        }
        if (str.zapis != n) str.celownik.zapis = str.zapis = n;
        int tick = this.plugin.tickNow();
        Location l = p.getLocation();
        for (Player q : p.getWorld().getPlayers()) {
            Location m = q.getLocation();
            if (q == p || m.distanceSquared(l) > BLISKO * BLISKO) continue;
            n.pisz('M', now, tick, q.getEntityId(), m.getX(), m.getZ(), m.getY(), q.getHeight());
        }
        if (tick % 20 == 0) this.stan(n, p, str, now);
    }

    private void stan(Nagranie n, Player p, Pakiety.Strumien str, long now) {
        StringBuilder ef = new StringBuilder();
        for (PotionEffect e : p.getActivePotionEffects()) ef.append(e.getType().getKey().getKey()).append(e.getAmplifier()).append(',');
        String s = p.getGameMode() + " reka " + p.getInventory().getItemInMainHand().getType() + " druga " + p.getInventory().getItemInOffHand().getType() + " elytra " + p.isGliding() + " efekty " + ef;
        if (!s.equals(n.stanGracza)) n.pisz('P', now, n.stanGracza = s);
        Celownik c = str.celownik;
        n.pisz('E', now, String.format(Locale.US, "razem %.2f | reakcja %s | rytm %s | skok %.2f bok %.2f | zwroty %s | trzyma %s | prosto %s | pion %s | punkt %s | ping %d-%d lag %d tps %.1f serwer-lag %s cel %d",
                c.obaNaraz(this.plugin.konfigAC().auraSkok), String.format(Locale.US, "%.2f z %d", c.pewnosc(), c.reakcja.ile()), c.spust.stan(), c.skok.slad(), c.bok.slad(), c.zwroty.stan(), c.trzyma.stan(), c.plynie.stan(), c.pion.stan(now), c.punkt.stan(),
                str.pingMin(now), str.pingMax(now), str.lagMs(now), Bukkit.getTPS()[0], this.plugin.lagging(), c.cel));
    }

    // ================================================================== ciosy

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCios(PrePlayerAttackEntityEvent e) {
        Nagranie n = this.trwa(e.getPlayer());
        if (n == null) return;
        Entity cel = e.getAttacked();
        long now = System.currentTimeMillis();
        ++n.ciosy;
        if (e.isCancelled()) ++n.zabrane;
        Location o = e.getPlayer().getEyeLocation();
        n.pisz('H', now, cel.getEntityId(), rodzaj(cel), String.format(Locale.US, "%.3f",
                pl.bellhub.ac.util.Collision.distance(o.getX(), o.getY(), o.getZ(), cel.getBoundingBox())), e.isCancelled());
        String s = pajeczyny(e.getPlayer().getLocation(), cel.getLocation());
        if (!s.isEmpty()) n.pisz('S', now, s);
    }

    /** Zwykly gracz, bot z pluginu (NPC tez udaje gracza, ale nie ma go na liscie) albo rodzaj potwora. */
    private static String rodzaj(Entity e) {
        if (!(e instanceof Player)) return e.getType().name();
        return Bukkit.getPlayer(e.getUniqueId()) == null || e.hasMetadata("NPC") ? "NPC" : "GRACZ";
    }

    private static String pajeczyny(Location a, Location b) {
        World w = a.getWorld();
        if (w != b.getWorld() || a.distanceSquared(b) > 64.0) return "";
        StringBuilder s = new StringBuilder();
        int ile = 0;
        for (int x = f(Math.min(a.getX(), b.getX()) - 1.0); x <= f(Math.max(a.getX(), b.getX()) + 1.0); ++x)
            for (int z = f(Math.min(a.getZ(), b.getZ()) - 1.0); z <= f(Math.max(a.getZ(), b.getZ()) + 1.0); ++z)
                for (int y = Math.max(w.getMinHeight(), f(Math.min(a.getY(), b.getY()))); y <= Math.min(w.getMaxHeight() - 1, f(Math.max(a.getY(), b.getY()) + 2.0)); ++y)
                    if (w.getBlockAt(x, y, z).getType() == Material.COBWEB && ile++ < 40) s.append(x).append(',').append(y).append(',').append(z).append(';');
        return s.toString();
    }

    private static int f(double d) { return (int) Math.floor(d); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onObrazenia(EntityDamageByEntityEvent e) {
        if (this.trwaja.isEmpty() || !(e.getDamager() instanceof Player p)) return;
        Nagranie n = this.trwa(p);
        if (n != null) n.pisz('D', System.currentTimeMillis(), e.getEntity().getEntityId(), String.format(Locale.US, "%.2f", e.getFinalDamage()), e.isCancelled(), e.isCritical());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) { if (!this.trwaja.isEmpty()) this.stop(e.getPlayer().getUniqueId(), false); }
}
