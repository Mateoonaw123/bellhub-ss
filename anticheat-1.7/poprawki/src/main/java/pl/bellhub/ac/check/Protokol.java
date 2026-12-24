package pl.bellhub.ac.check;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Pakiety, ktorych zwykla gra NIGDY nie wysyla: patrzenie dalej niz prosto w gore, klikniecie punktu poza blokiem,
 * cios w samego siebie, wlaczanie latania bez pozwolenia, pozycja na koncu swiata. Sprawdza je watek sieciowy, zanim
 * dostanie je serwer, wiec taki pakiet niczego juz nie zdazy zrobic.
 *
 * Kazda regula ma swoja nazwe. Gdy jakiejs klasy albo pola nie ma na tej wersji serwera, wypada tylko ta jedna regula.
 */
final class Protokol {
    /** Jedno znalezisko dla watku glownego. */
    static final class Zly {
        final CheckType typ;
        final String regula, powod;
        final long ms;

        Zly(CheckType typ, String regula, String powod, long ms) { this.typ = typ; this.regula = regula; this.powod = powod; this.ms = ms; }
    }

    /** Klasy i pola pakietow; null = na tej wersji serwera tego nie ma. */
    static final class Pola {
        final Class<?> zdolnosci, kreatywny, podpowiedz;
        final Method leci, tresc;

        Pola(ClassLoader cl, String p) {
            String g = p + "network.protocol.game.";
            this.zdolnosci = klasa(cl, g + "ServerboundPlayerAbilitiesPacket");
            this.leci = metoda(this.zdolnosci, "isFlying");
            this.kreatywny = klasa(cl, g + "ServerboundSetCreativeModeSlotPacket");
            this.podpowiedz = klasa(cl, g + "ServerboundCommandSuggestionPacket");
            this.tresc = metoda(this.podpowiedz, "getCommand", "command");
        }

        private static Class<?> klasa(ClassLoader cl, String n) {
            try { return Class.forName(n, true, cl); } catch (ClassNotFoundException | LinkageError brak) { return null; }
        }

        private static Method metoda(Class<?> c, String... nazwy) {
            if (c != null) for (String n : nazwy) {
                try {
                    Method m = c.getMethod(n);
                    m.setAccessible(true);
                    return m;
                } catch (NoSuchMethodException | RuntimeException dalej) { }
            }
            return null;
        }
    }

    private static final double KONIEC_SWIATA = 3.2E7;
    /** Dluzszej podpowiedzi zwykly gracz nie wpisze: okno czatu przyjmuje 256 znakow. */
    private static final int DLUGA_PODPOWIEDZ = 300;
    /** Tyle czasu od zmiany trybu gry albo odebrania latania klient moze jeszcze o niej nie wiedziec. */
    private static final long SPOZNIENIE = 3000L;

    // to, co o graczu wie watek glowny (Zasady odswieza co tick)
    volatile boolean wlaczony, crash;           // czy pilnowac niemozliwych pakietow / pakietow psujacych serwer
    volatile long wolnoLatacOst, kreatywnyOst, pojazdOst;
    volatile boolean pulpit;                    // ma otwarty pulpit z ksiazka
    volatile int ping;

    private final int ja;
    private int slotOst = Integer.MIN_VALUE;
    private int sprint;                         // 1 = klient mowil, ze sprintuje, -1 = ze skonczyl, 0 = nie wiadomo
    private boolean maObrot;
    private float yaw, pitch;
    private int bezObrotu;                      // ile razy klient NIE wyslal obrotu, bo patrzyl tak samo
    private long obrotWolnyDo;

    Protokol(int ja) { this.ja = ja; }

    /** Po wejsciu, odrodzeniu, teleporcie i obrocie od serwera klient wysyla swoj stan od nowa. */
    void odNowa(boolean swiat, long ms) {
        this.obrotWolnyDo = ms + 2000L + this.ping;
        if (swiat) this.sprint = 0;
    }

    private Zly bad(String regula, String powod, long ms) { return this.wlaczony ? new Zly(CheckType.BADPACKETS, regula, powod, ms) : null; }

    private Zly psuje(String regula, String powod, long ms) { return this.crash ? new Zly(CheckType.PACKETSPAM, regula, powod, ms) : null; }

    Zly paczkaRuchow(long ms) { return this.bad("paczka-ruchow", "wysyła mnóstwo ruchów naraz", ms); }

    Zly pominalPytania(long ms) { return this.bad("pytania", "udaje laga (nie odpowiada na część pytań serwera)", ms); }

    // ---------------------------------------------------------------- pakiety, ktorych serwer nie powinien dostac

    /** @return powod, dla ktorego pakiet trzeba wyrzucic, albo null */
    Zly ruch(boolean maPoz, double x, double y, double z, boolean maObrot, float yaw, float pitch, long ms) {
        if (maPoz && !(Math.abs(x) < KONIEC_SWIATA && Math.abs(z) < KONIEC_SWIATA && Math.abs(y) < KONIEC_SWIATA)
                || maObrot && !(Float.isFinite(yaw) && Float.isFinite(pitch))) return this.psuje("pozycja", "wysyła pozycję, która może zawiesić serwer", ms);
        return maObrot && Math.abs(pitch) > 90.01f ? this.bad("glowa", String.format(Locale.US, "ma niemożliwie odchyloną głowę (%.0f stopni, gra pozwala na 90)", pitch), ms) : null;
    }

    /** Gdzie w bloku kliknal, liczac od jego rogu. Kilka blokow (plot, pulpit) wystaje troche poza swoja kratke. */
    Zly klik(double u, double v, double w, long ms) {
        return wBloku(u) && wBloku(v) && wBloku(w) ? null : this.bad("punkt", "klika w punkt poza blokiem", ms);
    }

    private static boolean wBloku(double c) { return c >= -0.51 && c <= 1.51; }

    Zly atak(int encja, long ms) { return encja == this.ja ? this.bad("sam-siebie", "bije samego siebie", ms) : null; }

    Zly slot(int nr, long ms) {
        return nr < 0 || nr > 8 ? this.bad("slot", "wybiera slot, którego nie ma (" + nr + ")", ms) : null;
    }

    /** Puszczenie przedmiotu, wyrzucenie i zamiana rak nie dotycza zadnego bloku, wiec gra wpisuje tam same zera. */
    Zly bezBloku(int x, int y, int z, int sciana, long ms) {
        return x == 0 && y == 0 && z == 0 && sciana == 0 ? null : this.bad("puszczenie", "puszcza przedmiot fałszywym pakietem", ms);
    }

    Zly klikOkna(String tryb, int przycisk, long ms) {
        if (this.pulpit && tryb.equals("QUICK_MOVE")) return this.psuje("pulpit", "klika w pulpicie tak, żeby zawiesić serwer", ms);
        return tryb.equals("SWAP") && (przycisk < 0 || przycisk > 8) && przycisk != 40
                ? this.bad("zamiana", "przekłada przedmiot do slotu, którego nie ma (" + przycisk + ")", ms) : null;
    }

    /** Pakiety, ktorych reszta wtyczki nie czyta. */
    Zly inne(Class<?> c, Object o, Pola k, long ms) throws ReflectiveOperationException {
        if (c == k.zdolnosci && k.leci != null) {
            return (Boolean) k.leci.invoke(o) && ms - this.wolnoLatacOst > SPOZNIENIE + 2L * this.ping
                    ? this.bad("latanie", "włącza latanie, na które serwer nie pozwolił", ms) : null;
        }
        if (c == k.kreatywny) {
            return ms - this.kreatywnyOst > SPOZNIENIE + 2L * this.ping ? this.bad("kreatywny", "wyciąga przedmioty jak w trybie kreatywnym", ms) : null;
        }
        if (c == k.podpowiedz && k.tresc != null) {
            return ((String) k.tresc.invoke(o)).length() > DLUGA_PODPOWIEDZ ? this.psuje("podpowiedz", "wysyła ogromną komendę, żeby zawiesić serwer", ms) : null;
        }
        return null;
    }

    // ---------------------------------------------------------------- pakiety nieszkodliwe, ale zdradzajace program

    /** Gra mowi o slocie tylko wtedy, gdy sie zmienil. */
    Zly tenSamSlot(int nr, long ms) {
        boolean powtorka = nr == this.slotOst;
        this.slotOst = nr;
        return powtorka ? this.bad("ten-sam-slot", "wybiera slot, który już ma w ręce", ms) : null;
    }

    /** Poczatek i koniec sprintu ida zawsze na zmiane. */
    boolean mowiSprint() { return this.sprint == 1; }

    Zly sprint(boolean start, long ms) {
        int teraz = start ? 1 : -1;
        boolean powtorka = this.sprint == teraz;
        this.sprint = teraz;
        return powtorka && start ? this.bad("sprint", "włącza sprint, choć już biegnie sprintem", ms) : null;
    }

    /**
     * Gra wysyla obrot tylko wtedy, gdy gracz sie obrocil, a kat liczy bez konca (po pelnym kole jest 361, nie 1).
     * Program wysyla obrot co tick i sprowadza go do -180..180, wiec przy przejsciu przez polnoc skacze o cale kolo.
     */
    Zly obrot(boolean ma, float yaw, float pitch, boolean pewnyTick, long ms) {
        if (!ma) {
            if (this.bezObrotu < 1000) ++this.bezObrotu;
            return null;
        }
        boolean wolne = !this.maObrot || ms < this.obrotWolnyDo || ms - this.pojazdOst < SPOZNIENIE;
        float y0 = this.yaw, p0 = this.pitch;
        this.maObrot = true;
        this.yaw = yaw;
        this.pitch = pitch;
        if (wolne || !pewnyTick) return null;
        // ten klient udowodnil juz, ze bez obrotu go nie wysyla
        if (yaw == y0 && pitch == p0) return this.bezObrotu >= 40 ? this.bad("ten-sam-obrot", "wysyła obrót głowy, choć jej nie ruszył", ms) : null;
        double d = Math.abs(yaw - y0);
        return d > 320.0 && d < 400.0 && Math.abs(yaw) <= 180.0f && Math.abs(y0) <= 180.0f
                ? this.bad("pelne-kolo", "celownikiem rusza program (przeskok o pełne koło)", ms) : null;
    }
}
