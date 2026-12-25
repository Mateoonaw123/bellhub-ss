package pl.bellhub.ac.check;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Zapis jednej walki (/ac nagraj): kazdy pakiet gracza, miejsca przeciwnikow, ciosy, wykrycia i dowody. Z takiego pliku
 * da sie potem odtworzyc cala walke pakiet po pakiecie. Nie ma w nim adresow IP, czatu ani licencji.
 *
 * Jedna linia to jedno zdarzenie: litera, czas w ms od poczatku i wartosci. Znaczenie liter jest na poczatku pliku.
 */
public final class Nagranie {
    static final String OPIS = """
            # r ruch: pozycja? x y z obrot? yaw pitch ziemia | t koniec ticku | a cios: istota | m machniecie reka | s sprint: 1/0
            # p opuszcza przedmiot | u uzycie | b blok: x y z sciana hx hy hz wewnatrz | k kopanie: start x y z sciana | q przerywa kopanie: x y z
            # l slot | w zamiana rak | c klik w oknie: slot przycisk zwykly zabiera | z zamyka okno | e rozwija elytre
            # T teleport od serwera | O obrot od serwera | A klient potwierdza teleport | i ping | o odpowiedz | I keep-alive | J odpowiedz
            # x ruch celu wyslany: tick numer | y klient go zobaczyl: numer | v odrzut: x y z dodaje numer | V odrzut doszedl: numer
            # + nowa pajeczyna: x y z | - pajeczyna znika: x y z
            # M gracz w poblizu: tick istota x z y wysokosc | G przeliczenie celownika: tick cel oko zasieg ladowanie licz
            # H cios na serwerze: istota rodzaj odleglosc zablokowany | S pajeczyny miedzy graczami | D obrazenia: istota ile zablokowane krytyk
            # P stan gracza | E slady aury | ! wykrycie: rodzaj licznik powod
            """;
    private static final long MAKS_ZNAKOW = 60_000_000L;

    public final UUID gracz;
    public final String nick;
    public final File plik;
    final long start = System.currentTimeMillis();
    private final long koniec;
    private final ConcurrentLinkedQueue<String> linie = new ConcurrentLinkedQueue<String>();
    private final AtomicLong znaki = new AtomicLong();
    private final Thread pisarz;
    private volatile boolean zamkniete;
    private volatile String blad;

    // podsumowanie (tylko glowny watek serwera)
    int ciosy, zabrane;
    private final Map<CheckType, Integer> wykrycia = new EnumMap<CheckType, Integer>(CheckType.class);
    private final Map<CheckType, double[]> licznik = new EnumMap<CheckType, double[]>(CheckType.class);
    private CheckType banZa;
    private long banPo;
    String stanGracza = "";

    /** @param gotowe wykona sie w watku zapisu, gdy plik jest juz zamkniety */
    Nagranie(UUID gracz, String nick, File plik, int sekundy, String naglowek, Runnable gotowe) throws IOException {
        this.gracz = gracz;
        this.nick = nick;
        this.plik = plik;
        this.koniec = this.start + sekundy * 1000L;
        Files.createDirectories(plik.getParentFile().toPath());
        ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(plik.toPath()));
        Writer w;
        try {
            zip.putNextEntry(new ZipEntry(plik.getName().replaceFirst("\\.zip$", ".txt")));
            w = new BufferedWriter(new OutputStreamWriter(zip, StandardCharsets.UTF_8));
            w.write(naglowek);
            w.write(OPIS);
        } catch (IOException e) {
            zip.close();
            throw e;
        }
        this.pisarz = new Thread(() -> this.zapisuj(w, gotowe), "Vexorac-nagranie");
        this.pisarz.setDaemon(true);
        this.pisarz.start();
    }

    private void zapisuj(Writer w, Runnable gotowe) {
        try (w) {
            while (true) {
                boolean ostatni = this.zamkniete;       // sprawdzone przed oproznieniem kolejki, zeby nic w niej nie zostalo
                for (String s; (s = this.linie.poll()) != null; ) w.write(s);
                if (ostatni) break;
                synchronized (this.linie) { if (!this.zamkniete) this.linie.wait(500L); }
            }
        } catch (IOException | InterruptedException e) {
            this.blad = String.valueOf(e.getMessage());
            this.zamkniete = true;
            this.linie.clear();
        }
        gotowe.run();
    }

    /** Dopisuje zdarzenie. Mozna wolac z kazdego watku. */
    void pisz(char co, long ms, Object... dane) {
        if (this.zamkniete) return;
        StringBuilder b = new StringBuilder(24 + dane.length * 10).append(co).append(' ').append(ms - this.start);
        for (Object o : dane) {
            b.append(' ');
            if (o instanceof Boolean t) b.append(t ? '1' : '0');
            else b.append(o);
        }
        if (this.znaki.addAndGet(b.append('\n').length()) <= MAKS_ZNAKOW) this.linie.add(b.toString());
    }

    boolean minelo(long teraz) { return this.zamkniete || teraz >= this.koniec || this.znaki.get() > MAKS_ZNAKOW; }

    /** Konczy zapis. Plik zamyka osobny watek. */
    void zamknij(boolean czekaj) {
        synchronized (this.linie) {
            this.zamkniete = true;
            this.linie.notifyAll();
        }
        if (czekaj) try { this.pisarz.join(5000L); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    public String blad() { return this.blad; }

    /** Wszystko, co antycheat pokazal o tym graczu, takze blokady, ktore nie licza sie do bana. */
    public void zablokowano(CheckType t, String powod) { this.pisz('!', System.currentTimeMillis(), t.key(), "-", powod); }

    /**
     * Wykrycie, ktore normalnie liczyloby sie do bana. Nagrywany gracz ma osobny licznik i nie dostaje kary, zeby walka
     * nagrala sie do konca, ale zapamietujemy, kiedy by ja dostal.
     * @return stan licznika po tym wykryciu
     */
    public int policz(CheckType t, String powod, int prog, long wygasa, boolean banuje) {
        long now = System.currentTimeMillis();
        this.wykrycia.merge(t, 1, Integer::sum);
        double[] v = this.licznik.computeIfAbsent(t, k -> new double[]{0.0, now});
        v[0] = Math.min(prog, Math.max(0.0, v[0] - Math.floor((now - v[1]) / (double) Math.max(1L, wygasa))) + 1.0);
        v[1] = now;
        int n = (int) v[0];
        this.pisz('!', now, t.key(), n + "/" + prog, powod);
        if (n >= prog && banuje) this.ban(t);
        return n;
    }

    /** W tej chwili gracz dostalby bana, gdyby nie nagranie. */
    public void ban(CheckType t) {
        this.licznik.remove(t);
        long now = System.currentTimeMillis();
        this.pisz('!', now, t.key(), "BAN");
        if (this.banZa != null) return;
        this.banZa = t;
        this.banPo = now - this.start;
    }

    /** Dwa zdania dla administratora. */
    String podsumowanie(java.util.function.Function<CheckType, String> nazwa) {
        StringBuilder b = new StringBuilder("Ciosy: ").append(this.ciosy).append(", zablokowane: ").append(this.zabrane).append(". Wykrycia: ");
        if (this.wykrycia.isEmpty()) b.append("brak");
        int i = 0;
        for (Map.Entry<CheckType, Integer> e : this.wykrycia.entrySet()) b.append(i++ == 0 ? "" : ", ").append(nazwa.apply(e.getKey())).append(' ').append(e.getValue());
        b.append(". ");
        return (this.banZa == null ? b.append("Do bana by nie doszło.")
                : b.append("Bez nagrywania dostałby bana po ").append(pl.bellhub.ac.Slowa.ile((int) (this.banPo / 1000L), "sekundzie", "sekundach", "sekundach")).append(" (").append(nazwa.apply(this.banZa)).append(").")).toString();
    }
}
