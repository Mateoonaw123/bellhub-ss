package pl.bellhub.ac;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Wysylka na Discorda (webhook). Dwie rzeczy:
 *  - kto wszedl na serwer: nick, launcher (brand klienta), wersja gry i ping,
 *  - co antycheat na nim wykryl.
 * Wszystko leci z osobnego watku i jest laczone w paczki, zeby nie zamulic serwera ani nie
 * wpasc w limity Discorda (najwyzej jedna wiadomosc na 2 sekundy, do 10 wpisow w jednej).
 */
public final class Webhook {
    private static final int MAX_KOLEJKA = 200;
    private static final int NA_WIADOMOSC = 10;

    /** Kolory wpisow na Discordzie. */
    private static final int ZIELONY = 0x3BA55D, ZOLTY = 0xFAA61A, CZERWONY = 0xED4245;

    private final Vexorac plugin;
    private final java.util.concurrent.atomic.AtomicBoolean wysyla = new java.util.concurrent.atomic.AtomicBoolean();
    private final ConcurrentLinkedDeque<String> kolejka = new ConcurrentLinkedDeque<String>();
    private final AtomicInteger ile = new AtomicInteger();
    private volatile boolean ostrzezonoOBledzie;
    private HttpClient klient;

    public Webhook(Vexorac plugin) {
        this.plugin = plugin;
    }

    private KonfigAC kf() { return this.plugin.konfigAC(); }

    /** Czy webhook ma w ogole dzialac (jest link w configu). */
    public boolean wlaczony() {
        KonfigAC k = this.kf();
        return k != null && k.webhookUrl != null && (k.webhookUrl.startsWith("https://") || k.webhookUrl.startsWith("http://"));
    }

    // ===================== CO WYSYLAMY =====================

    /** Gracz wszedl na serwer. Launcher i wersja przychodza chwile po wejsciu, wiec czekamy ~2 s. */
    public void wejscie(Player p) {
        if (!this.wlaczony() || !this.kf().webhookWejscia) return;
        UUID id = p.getUniqueId();
        Bukkit.getScheduler().runTaskLater((Plugin) this.plugin, () -> {
            Player gracz = Bukkit.getPlayer(id);
            if (gracz == null || !this.wlaczony() || !this.kf().webhookWejscia) return;
            String launcher = launcher(gracz);
            String wersja = wersja(gracz);
            this.dodaj(embed("Gracz wszedł na serwer", ZIELONY, gracz,
                    pole("Launcher", launcher, true),
                    pole("Wersja gry", wersja, true),
                    pole("Ping", gracz.getPing() + " ms", true)));
        }, 40L);
    }

    /** Antycheat cos wykryl (to samo, co widza admini na czacie). */
    public void wykrycie(Player p, String nazwaChecka, int x, int prog, String powod, boolean ban) {
        KonfigAC k = this.kf();
        if (!this.wlaczony()) return;
        if (ban ? !k.webhookBany : !k.webhookWykrycia) return;
        if (!ban && x < k.webhookOdVl) return;
        this.dodaj(embed(ban ? "Automatyczny ban" : "Wykryto cheata", ban ? CZERWONY : ZOLTY, p,
                pole("Cheat", nazwaChecka, true),
                pole("Wykrycia", x + "/" + prog, true),
                pole("Ping", p.getPing() + " ms", true),
                pole("Co robił", powod == null || powod.isBlank() ? "-" : powod, false),
                pole("Launcher", launcher(p), true),
                pole("Wersja gry", wersja(p), true),
                pole("Miejsce", miejsce(p), true)), ban);     // ban idzie nawet przy pelnej kolejce
    }

    // ===================== LAUNCHER I WERSJA =====================

    /**
     * Launcher/klient gracza. Gra sama mowi serwerowi swoja nazwe ("brand"): vanilla, fabric,
     * lunarclient, forge... Nazwa jest od klienta, wiec cheat moze klamac - to poszlaka, nie dowod.
     */
    public static String launcher(Player p) {
        String brand = null;
        try { brand = p.getClientBrandName(); } catch (Throwable ignore) {}
        if (brand == null || brand.isBlank()) return "nieznany (gra go nie podała)";
        String b = brand.toLowerCase(Locale.ROOT);
        String ladna =
                b.contains("lunar") ? "Lunar Client" :
                b.contains("badlion") ? "Badlion Client" :
                b.contains("labymod") ? "LabyMod" :
                b.contains("feather") ? "Feather Client" :
                b.contains("salwyrr") ? "Salwyrr" :
                b.contains("pvplounge") ? "PvPLounge" :
                b.contains("cheatbreaker") ? "CheatBreaker" :
                b.contains("fabric") ? "Fabric" :
                b.contains("quilt") ? "Quilt" :
                b.contains("neoforge") ? "NeoForge" :
                b.contains("forge") ? "Forge" :
                b.contains("optifine") ? "OptiFine" :
                b.equals("vanilla") ? "Vanilla (zwykły launcher)" : null;
        String surowy = brand.length() > 60 ? brand.substring(0, 60) : brand;
        return ladna == null ? surowy : ladna + " (" + surowy + ")";
    }

    /** Wersja gry gracza. Bierzemy ja z ViaVersion (jesli serwer go ma), inaczej z wersji serwera. */
    public static String wersja(Player p) {
        Integer protokol = protokol(p);
        if (protokol == null) return Bukkit.getMinecraftVersion() + " (jak serwer)";
        String nazwa = nazwaWersji(protokol);
        if (nazwa == null) nazwa = nazwaZVia(protokol);
        if (nazwa != null) return nazwa;
        return protokol > NAJNOWSZY ? "nowsza niż " + nazwaWersji(NAJNOWSZY) : "nieznana";
    }

    /** Wersja, ktorej nie ma na naszej liscie: aktualny ViaVersion zna jej nazwe. */
    private static String nazwaZVia(int protokol) {
        try {
            Class<?> c = Class.forName("com.viaversion.viaversion.api.protocol.version.ProtocolVersion");
            if (!(Boolean) c.getMethod("isRegistered", int.class).invoke(null, protokol)) return null;
            Object v = c.getMethod("getProtocol", int.class).invoke(null, protokol);
            String n = (String) c.getMethod("getName").invoke(v);
            return n == null || n.isBlank() || n.toLowerCase(Locale.ROOT).contains("unknown") ? null : n;
        } catch (Throwable brakVia) { return null; }
    }

    /** Numer protokolu klienta z ViaVersion - przez refleksje, zeby plugin dzialal takze bez Via. */
    private static Integer protokol(Player p) {
        for (String klasa : new String[]{"com.viaversion.viaversion.api.Via", "us.myles.ViaVersion.api.Via"}) {
            try {
                Object api = Class.forName(klasa).getMethod("getAPI").invoke(null);
                Object v = api.getClass().getMethod("getPlayerVersion", UUID.class).invoke(api, p.getUniqueId());
                if (v instanceof Number n && n.intValue() > 0) return n.intValue();
            } catch (Throwable ignore) {}
        }
        return null;
    }

    private static final int NAJNOWSZY = 779;

    /** Gra podaje serwerowi tylko numer protokolu; kilka wersji ma czasem ten sam numer. */
    private static String nazwaWersji(int v) {
        return switch (v) {
            case 47 -> "1.8.x";
            case 107 -> "1.9"; case 108 -> "1.9.1"; case 109 -> "1.9.2"; case 110 -> "1.9.4";
            case 210 -> "1.10.x"; case 315 -> "1.11"; case 316 -> "1.11.2";
            case 335 -> "1.12"; case 338 -> "1.12.1"; case 340 -> "1.12.2";
            case 393 -> "1.13"; case 401 -> "1.13.1"; case 404 -> "1.13.2";
            case 477 -> "1.14"; case 480 -> "1.14.1"; case 485 -> "1.14.2"; case 490 -> "1.14.3"; case 498 -> "1.14.4";
            case 573 -> "1.15"; case 575 -> "1.15.1"; case 578 -> "1.15.2";
            case 735 -> "1.16"; case 736 -> "1.16.1"; case 751 -> "1.16.2"; case 753 -> "1.16.3"; case 754 -> "1.16.4-1.16.5";
            case 755 -> "1.17"; case 756 -> "1.17.1"; case 757 -> "1.18-1.18.1"; case 758 -> "1.18.2";
            case 759 -> "1.19"; case 760 -> "1.19.1-1.19.2"; case 761 -> "1.19.3"; case 762 -> "1.19.4";
            case 763 -> "1.20-1.20.1"; case 764 -> "1.20.2"; case 765 -> "1.20.3-1.20.4"; case 766 -> "1.20.5-1.20.6";
            case 767 -> "1.21-1.21.1"; case 768 -> "1.21.2-1.21.3"; case 769 -> "1.21.4";
            case 770 -> "1.21.5"; case 771 -> "1.21.6"; case 772 -> "1.21.7-1.21.8"; case 773 -> "1.21.9-1.21.10";
            case 774 -> "1.21.11"; case 775 -> "26.1-26.1.2"; case 776 -> "26.2"; case 777 -> "26.3";
            case 778 -> "26.4"; case 779 -> "26.4.1";
            default -> null;
        };
    }

    private static String miejsce(Player p) {
        try {
            var l = p.getLocation();
            return String.format(Locale.US, "%s %.0f, %.0f, %.0f",
                    l.getWorld() == null ? "?" : l.getWorld().getName(), l.getX(), l.getY(), l.getZ());
        } catch (RuntimeException e) {
            return "-";
        }
    }

    // ===================== BUDOWANIE JSON =====================

    /** Tekst w JSON: cudzyslowy, backslashe i znaki sterujace musza byc zapisane bezpiecznie. */
    public static String json(String s) {
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); ++i) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.toString();
    }

    private static String pole(String nazwa, String wartosc, boolean obok) {
        String w = wartosc == null || wartosc.isBlank() ? "-" : wartosc;
        if (w.length() > 1000) w = w.substring(0, 1000);
        return "{\"name\":\"" + json(nazwa) + "\",\"value\":\"" + json(w) + "\",\"inline\":" + obok + "}";
    }

    private static String embed(String tytul, int kolor, Player p, String... pola) {
        StringBuilder b = new StringBuilder();
        b.append("{\"title\":\"").append(json(tytul)).append("\",\"color\":").append(kolor);
        b.append(",\"author\":{\"name\":\"").append(json(p.getName())).append("\",\"icon_url\":\"https://mc-heads.net/avatar/")
                .append(json(p.getUniqueId().toString())).append("/64\"}");
        b.append(",\"fields\":[");
        for (int i = 0; i < pola.length; ++i) {
            if (i > 0) b.append(',');
            b.append(pola[i]);
        }
        b.append("],\"footer\":{\"text\":\"").append(json(p.getUniqueId().toString())).append("\"}");
        b.append(",\"timestamp\":\"").append(java.time.Instant.now().toString()).append("\"}");
        return b.toString();
    }

    // ===================== WYSYLKA =====================

    private void dodaj(String embed) { this.dodaj(embed, false); }

    private void dodaj(String embed, boolean zawsze) {
        if (!zawsze && this.ile.get() >= MAX_KOLEJKA) return;      // Discord nie nadaza: reszta idzie tylko na alerty i do historii
        this.ile.incrementAndGet();
        this.kolejka.add(embed);
    }

    /** Wolane co 2 sekundy z osobnego watku (nigdy z glownego - wysylka czeka na odpowiedz Discorda). */
    public void wyslijCzekajace() {
        if (!this.wysyla.compareAndSet(false, true)) return;     // poprzednia paczka jeszcze czeka na Discorda: kolejnosc zostaje
        try { this.wyslijPaczke(); } finally { this.wysyla.set(false); }
    }

    private void wyslijPaczke() {
        if (System.currentTimeMillis() < this.przerwaDo) return;
        if (this.kolejka.isEmpty() || !this.wlaczony()) {
            if (!this.wlaczony()) { this.kolejka.clear(); this.ile.set(0); }
            return;
        }
        List<String> paczka = new ArrayList<String>(NA_WIADOMOSC);
        String e;
        while (paczka.size() < NA_WIADOMOSC && (e = this.kolejka.poll()) != null) {
            this.ile.decrementAndGet();
            paczka.add(e);
        }
        if (paczka.isEmpty()) return;
        KonfigAC k = this.kf();
        String nazwa = k.nazwaAC == null || k.nazwaAC.isBlank() ? "Vexorac" : k.nazwaAC;
        String tresc = "{\"username\":\"" + json(nazwa) + "\",\"allowed_mentions\":{\"parse\":[]},\"embeds\":["
                + String.join(",", paczka) + "]}";
        if (this.posli(k.webhookUrl, tresc)) {      // limit albo awaria Discorda: ta sama paczka jeszcze raz, na poczatek kolejki
            for (int i = paczka.size() - 1; i >= 0; --i) this.kolejka.addFirst(paczka.get(i));
            this.ile.addAndGet(paczka.size());
        }
    }

    /** Do kiedy nie probujemy, bo Discord albo internet nie dziala. */
    private volatile long przerwaDo;
    private volatile boolean zamykanie;

    /** true = nie poszlo, ale warto sprobowac jeszcze raz (limit Discorda, jego awaria, brak internetu). */
    private boolean posli(String url, String tresc) {
        try {
            if (this.klient == null) {
                this.klient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
            }
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(this.zamykanie ? 3 : 12))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "Vexorac-Webhook")
                    .POST(HttpRequest.BodyPublishers.ofString(tresc, java.nio.charset.StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> odp = this.klient.send(req, HttpResponse.BodyHandlers.ofString());
            int kod = odp.statusCode();
            if (kod == 429) {        // limit Discorda: sprobuj za chwile
                try { Thread.sleep(2000L); } catch (InterruptedException ignore) { Thread.currentThread().interrupt(); }
                return true;
            }
            if (kod >= 500) {
                this.przerwaDo = System.currentTimeMillis() + 30000L;
                this.blad("Discord ma awarię (kod " + kod + "). Wyślę wiadomości, gdy wróci.");
                return true;
            }
            if (kod >= 400) {
                this.blad("Discord odrzucił wiadomość (kod " + kod + "). Sprawdź link discord.webhook-url w pliku mozg.yml.");
                return false;
            }
            this.ostrzezonoOBledzie = false;
        } catch (java.io.IOException ex) {
            this.przerwaDo = System.currentTimeMillis() + 30000L;
            this.blad("Nie mogę połączyć się z Discordem. Spróbuję znowu za chwilę. (" + ex + ")");
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return true;
        } catch (RuntimeException ex) {     // zly link; samego linku nie pokazujemy w konsoli
            this.blad("Link discord.webhook-url w pliku mozg.yml jest zły. Skopiuj go jeszcze raz z Discorda.");
        }
        return false;
    }

    /** O bledzie mowimy raz, zeby nie zasypac konsoli przy wylaczonym internecie. */
    private void blad(String tekst) {
        if (this.ostrzezonoOBledzie) return;
        this.ostrzezonoOBledzie = true;
        this.plugin.getLogger().warning("Vexorac webhook: " + tekst);
    }

    /** Przy wylaczaniu serwera: dopchnij, co zostalo (najwyzej kilka paczek, zeby nie blokowac stopu). */
    public void zamknij() {
        this.zamykanie = true;
        long koniec = System.currentTimeMillis() + 5000L;
        for (int i = 0; i < 5 && !this.kolejka.isEmpty(); ++i) {
            long t = System.currentTimeMillis();
            if (t > koniec || t < this.przerwaDo) return;
            this.wyslijCzekajace();
        }
    }
}
