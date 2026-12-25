package pl.bellhub.ac.check;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import pl.bellhub.ac.KonfigAC;
import pl.bellhub.ac.Slowa;
import pl.bellhub.ac.Vexorac;
import pl.bellhub.ac.util.Kolory;

/**
 * Spammer: program pisze za gracza na czacie albo w prywatnych wiadomosciach. Zdradza go to, ze pisze rowno co tyle samo
 * czasu, szybciej, niz da sie stukac w klawisze, albo w trakcie rozgladania sie: gdy czat jest otwarty, mysz nie rusza kamera,
 * wiec wiadomosc wyslana tuz po ruchu kamery nie wyszla z klawiatury.
 */
final class Czat implements Listener {
    /** Komendy, ktorymi pisze sie do ludzi. Pozostalych nie ruszamy. */
    private static final Set<String> WIADOMOSCI = Set.of("msg", "tell", "w", "whisper", "m", "pm", "dm", "t", "message", "wiadomosc", "r", "reply", "odp", "me", "say", "helpop");
    /** Te odpowiadaja ostatniej osobie albo pisza do wszystkich, wiec pierwsze slowo to juz tresc. */
    private static final Set<String> BEZ_NICKU = Set.of("r", "reply", "odp", "me", "say", "helpop");
    private static final long OKNO_RYTMU = 180000L, ROWNO_MS = 100L;

    private record Wpis(long ms, String tresc) {}

    private static final class Stan {
        final ArrayDeque<Wpis> wpisy = new ArrayDeque<Wpis>();
        final ArrayDeque<Long> wBiegu = new ArrayDeque<Long>();
        long wyciszonyDo, ostatnio, alertMs, infoMs;
        int razy;
    }

    private final Vexorac plugin;
    private final Map<UUID, Stan> stany = new ConcurrentHashMap<UUID, Stan>();

    Czat(Vexorac plugin) { this.plugin = plugin; }

    void zapomnij(UUID id) { this.stany.remove(id); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        // kto wychodzi i wraca, zeby pisac dalej, zostaje wyciszony
        Stan s = this.stany.get(e.getPlayer().getUniqueId());
        if (s != null && System.currentTimeMillis() >= s.wyciszonyDo) this.zapomnij(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCzat(AsyncPlayerChatEvent e) { this.wiadomosc(e.getPlayer(), e.getMessage(), e.getMessage(), e); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onKomenda(PlayerCommandPreprocessEvent e) {
        String cala = e.getMessage().startsWith("/") ? e.getMessage().substring(1) : e.getMessage();
        String[] w = cala.trim().split("\\s+", 3);
        String k = w[0].toLowerCase(Locale.ROOT);
        k = k.substring(k.indexOf(':') + 1);
        if (w.length < 2 || !WIADOMOSCI.contains(k)) return;
        String tresc = BEZ_NICKU.contains(k) ? cala.trim().substring(w[0].length()).trim() : w.length > 2 ? w[2] : "";
        if (!tresc.isEmpty()) this.wiadomosc(e.getPlayer(), cala, tresc, e);
    }

    /** Czat przychodzi z osobnego watku, a komendy z glownego, dlatego stan gracza jest pilnowany blokada. */
    private void wiadomosc(Player p, String pakiet, String tekst, Cancellable e) {
        if (!this.plugin.panelAktywny(CheckType.SPAMMER) || Vexorac.bypass(p)) return;
        Pakiety.Strumien str = this.plugin.pakiety() == null ? null : this.plugin.pakiety().strumien(p);
        int odRuchu = str == null || Pakiety.bedrock(p) || Pakiety.geyser(p) || p.isInsideVehicle() ? -1 : str.odRuchuKamery(pakiet);
        long now = System.currentTimeMillis();
        KonfigAC kf = this.plugin.konfigAC();
        String tresc = prosto(tekst), pw = null, info = null;
        Stan s = this.stany.computeIfAbsent(p.getUniqueId(), k -> new Stan());
        synchronized (s) {
            if (now < s.wyciszonyDo) {
                e.setCancelled(true);
                if (now - s.infoMs > 3000L) { s.infoMs = now; info = "Pisałeś za dużo. Możesz pisać dalej za " + Slowa.ile((int) ((s.wyciszonyDo - now + 999L) / 1000L), "sekundę", "sekundy", "sekund") + "."; }
            } else {
                s.wpisy.addLast(new Wpis(now, tresc));
                while (now - s.wpisy.peekFirst().ms > OKNO_RYTMU || s.wpisy.size() > 60) s.wpisy.removeFirst();
                if (odRuchu >= 0 && odRuchu <= 1 && tekst.length() >= 8) s.wBiegu.addLast(now);
                while (!s.wBiegu.isEmpty() && now - s.wBiegu.peekFirst() > OKNO_RYTMU) s.wBiegu.removeFirst();
                pw = this.ocen(s, tresc, now, kf);
                if (pw != null) {
                    if (!pw.startsWith("?")) {
                        s.razy = now - s.ostatnio < 600000L ? Math.min(10, s.razy + 1) : 1;
                        s.ostatnio = now;
                        s.wyciszonyDo = now + (long) (1000.0 * kf.czatCisza * s.razy);
                        s.wpisy.clear();
                        s.wBiegu.clear();
                    } else {
                        info = pw.contains("tę samą") ? "Nie powtarzaj w kółko tej samej wiadomości." : "Piszesz za szybko. Zwolnij trochę.";
                        if (now - s.alertMs < 3000L) pw = "";
                        else s.alertMs = now;
                    }
                }
            }
        }
        if (this.plugin.kalibracja().testuje(p)) {
            if (pw != null && !pw.isEmpty()) this.plugin.debug(p, "<aqua>[test]</aqua> " + CheckType.SPAMMER.nazwaAlert() + ": " + pw);
            e.setCancelled(false);
            return;
        }
        if (pw != null) e.setCancelled(true);
        if (info != null) p.sendMessage(Kolory.tekst(this.plugin.settings().prefix + "<red>" + info));
        if (pw == null || pw.isEmpty()) return;
        String powod = pw;
        if (Bukkit.isPrimaryThread()) this.zglos(p, powod);
        else Bukkit.getScheduler().runTask(this.plugin, () -> { if (p.isOnline()) this.zglos(p, powod); });
    }

    private void zglos(Player p, String pw) {
        if (pw.startsWith("?")) this.plugin.violations().blokada(p, this.plugin.data(p), CheckType.SPAMMER, pw.substring(1));
        else this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.SPAMMER, pw);
    }

    /** null = w porzadku, "?..." = ta wiadomosc nie przejdzie, inaczej pewny program. */
    private String ocen(Stan s, String tresc, long now, KonfigAC kf) {
        if (kf.czatWBiegu > 0 && s.wBiegu.size() >= kf.czatWBiegu) return "pisze na czacie, nie otwierając go (w trakcie rozglądania się, " + s.wBiegu.size() + " razy)";
        int sekunda = 0, dziesiec = 0, tych = 0;
        for (Wpis w : s.wpisy) {
            if (now - w.ms <= 1000L) ++sekunda;
            if (now - w.ms <= 10000L) ++dziesiec;
            if (now - w.ms <= kf.czatOkno * 1000.0 && podobne(w.tresc, tresc)) ++tych;
        }
        if (sekunda >= 4) return "wysyła " + Slowa.ile(sekunda, "wiadomość", "wiadomości", "wiadomości") + " w sekundę";
        if (kf.czatRowno > 0 && s.wpisy.size() >= kf.czatRowno) {
            long poprz = -1L, min = Long.MAX_VALUE, max = 0L;
            int i = 0, od = s.wpisy.size() - kf.czatRowno;
            for (Wpis w : s.wpisy) if (i++ >= od) {
                if (poprz >= 0L) { min = Math.min(min, w.ms - poprz); max = Math.max(max, w.ms - poprz); }
                poprz = w.ms;
            }
            if (min >= 400L && max - min <= 2L * ROWNO_MS) return String.format(Locale.US, "pisze na czacie równo co %.1f s", (min + max) / 2000.0);
        }
        // "gg" albo "xd" kazdy pisze czesto, wiec krotkim wiadomosciom wolno wiecej
        if (tych >= (tresc.length() < 6 ? 2 * kf.czatPowtorki : kf.czatPowtorki)) return "?wysyła w kółko tę samą wiadomość (" + tych + " razy w " + (int) kf.czatOkno + " s)";
        return dziesiec > kf.czatNaraz ? "?wysyła " + Slowa.ile(dziesiec, "wiadomość", "wiadomości", "wiadomości") + " w 10 sekund" : null;
    }

    /** Sama tresc: bez wielkosci liter, polskich znakow i losowych dopiskow, ktorymi spammery oszukuja filtry ("kup vip [k3f]"). */
    private static String prosto(String t) {
        String s = Normalizer.normalize(t.toLowerCase(Locale.ROOT).replace('ł', 'l'), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        s = s.replaceAll("[\\[({<|][a-z0-9]{1,12}[])}>|]\\s*$", "").replaceAll("\\s\\S*\\d\\S*\\s*$", "");
        String litery = s.replaceAll("[^a-z]+", "").replaceAll("(.)\\1{2,}", "$1");
        return litery.isEmpty() ? t.trim() : litery;
    }

    private static boolean podobne(String a, String b) {
        if (a.equals(b)) return true;
        if (Math.min(a.length(), b.length()) < 10) return false;
        Set<String> x = pary(a), y = pary(b);
        int wspolne = 0;
        for (String q : x) if (y.contains(q)) ++wspolne;
        return 2.0 * wspolne / (x.size() + y.size()) >= 0.85;
    }

    private static Set<String> pary(String s) {
        Set<String> w = new HashSet<String>();
        for (int i = 0; i + 1 < s.length(); ++i) w.add(s.substring(i, i + 2));
        return w;
    }
}
