package pl.bellhub.ac.check;

/**
 * TriggerBot: gracz celuje sam, a program klika za niego. Czlowiek klika troche przed albo troche po tym, jak celownik
 * wjedzie na przeciwnika, co ktorys raz macha w powietrze i nie trafia rowno w naladowanie broni. Program bije zawsze
 * tyle samo tickow po tym, jak cios stal sie mozliwy (zwykle od razu), i nigdy za wczesnie.
 *
 * Kazdy cios, chybienie i niewykorzystana okazja to jeden dowod za programem albo przeciw niemu. Dowody sie sumuja,
 * suma nie schodzi ponizej zera, a wyrok zapada po przekroczeniu progu (checki.triggerbot.pewnosc).
 */
final class Spust {
    /** Co gracz zrobil w danym ticku. */
    static final int NIC = 0, CIOS = 1, PUDLO = 2, INNE = 3;

    /** Najdluzsze stale opoznienie programu (ticki), ktore sprawdzamy. */
    private static final int OPOZNIEN = 4;
    /** Okazja, na ktora gracz nie zareagowal. */
    private static final int WCALE = 99;

    // Wagi dowodow: ln(jak czesto robi tak program / jak czesto robi tak najlepszy czlowiek), zmierzone w symulatorze.
    static final double ZGODNY = 0.5, OBOK = -0.7, NIEZGODNY = -1.7, OPAD_ZGODNY = 0.25, ROWNO = 0.55, NIEROWNO = -1.6, POZNO = -0.5, CHYBIONY = -0.8;

    /** Suma dowodow dla programu o jednym, stalym opoznieniu. */
    private static final class Dowody {
        double suma;
        int zgodne, wejsc, rowne;

        void dodaj(double ile) {
            this.suma += ile;
            if (this.suma > 0.0) return;
            this.zeruj();
        }

        void zeruj() {
            this.suma = 0.0;
            this.zgodne = this.wejsc = this.rowne = 0;
        }

        void wejscie(int wiek, int opoznienie, boolean opad) {
            ++this.wejsc;
            boolean zgodne = wiek == opoznienie;
            if (zgodne) ++this.zgodne;
            this.dodaj(zgodne ? (opad ? OPAD_ZGODNY : ZGODNY) : Math.abs(wiek - opoznienie) == 1 ? OBOK : NIEZGODNY);
        }
    }

    /** Na co czeka program: tylko na celownik albo dodatkowo na opadanie, zeby bic same krytyki. */
    private static final class Brama {
        boolean otwarta;
        int wiek, przerwa = 9;      // ile tickow brama jest otwarta i ile byla zamknieta przed otwarciem
        boolean wejscie;            // otwarcie, na ktore bron juz czekala
        boolean opad;               // otworzylo ja opadanie, a nie celownik
        boolean osadzone;           // ta okazja ma juz swoj dowod
        private final int[] odstepy = new int[12];
        private int ileOdstepow;
        final Rytm rytm = new Rytm();
        /** [opoznienie][0 = z rownym naladowaniem, 1 = same wejscia celownika (program z losowa przerwa miedzy ciosami)] */
        final Dowody[][] dowody = new Dowody[OPOZNIEN][2];

        Brama() { for (Dowody[] d : this.dowody) { d[0] = new Dowody(); d[1] = new Dowody(); } }

        /** Najczestszy odstep miedzy ciosami albo -1. */
        int wzor() {
            int n = Math.min(this.ileOdstepow, this.odstepy.length), naj = -1, ile = 3;
            for (int i = 0; i < n; ++i) {
                int c = 0;
                for (int j = 0; j < n; ++j) if (this.odstepy[j] == this.odstepy[i]) ++c;
                if (c > ile) { ile = c; naj = this.odstepy[i]; }
            }
            return naj;
        }

        void odstep(int ile) { this.odstepy[this.ileOdstepow++ % this.odstepy.length] = ile; }

        void wejscie(int wiek) { for (int i = 0; i < OPOZNIEN; ++i) for (Dowody d : this.dowody[i]) d.wejscie(wiek, i, this.opad); }

        /** @param ile o ile tickow pozniej (albo wczesniej, na minusie) niz zwykle padl cios */
        void naladowanie(int ile) {
            boolean rowno = ile == 0;
            this.rytm(ile);
            for (Dowody[] d : this.dowody) {
                if (rowno) ++d[0].rowne;
                d[0].dodaj(rowno ? ROWNO : ile > 0 ? POZNO : NIEROWNO);
            }
        }

        void rytm(int ile) { this.rytm.dodaj(ile == 0 ? Rytm.ROWNO : ile > 0 ? Rytm.POZNO : Rytm.NIEROWNO, ile == 0); }

        void chybiony() { this.rytm.dodaj(false); for (Dowody[] d : this.dowody) for (Dowody e : d) e.dodaj(CHYBIONY); }

        void przerwij() {
            this.otwarta = false;
            this.wiek = this.przerwa = 0;
            this.wejscie = false;
            this.osadzone = true;
        }
    }

    /**
     * Program, ktory miedzy ciosami czeka losowo (ThunderHack: 2-13 tickow, a z naladowana bronia wcale). Odstepy nie sa ani
     * rowne, ani "na pelna bron", ani seryjne, a przy tym ani razu nie macha obok i nigdy nie czeka dluzej niz bron.
     * Liczymy dwa dowody naraz: przeciw komus, kto bije na pelna bron, i przeciw komus, kto klika seriami.
     */
    private static final class Losowo {
        double naBron, seria, urywa;
        private boolean caly;               // celownik nie zszedl z przeciwnika od ostatniego ciosu
        private final int[] ost = new int[3];
        private int ile, cisza = -1;

        void dodaj(double b, double s) {
            this.naBron = Math.max(0.0, Math.min(12.0, this.naBron + b));
            this.seria = Math.max(0.0, Math.min(12.0, this.seria + s));
        }

        void tick(boolean na, boolean blisko, int czyn, int od, int ladowanie) {
            if (czyn == CIOS) {
                if (this.caly && ladowanie >= 10) {
                    if (od <= 4) this.dodaj(1.6, -0.95);
                    else if (od <= 10) this.dodaj(1.6, 0.5);
                    else if (od <= ladowanie + 1) this.dodaj(-0.7, 2.0);
                    else this.dodaj(-3.0, -3.0);
                }
                this.ost[this.ile++ % 3] = this.caly ? od : 99;
                this.caly = na;
                this.cisza = -1;
                return;
            }
            if (czyn == PUDLO) {
                this.dodaj(-1.5, -1.5);
                if (this.cisza >= 0) this.urywa = Math.max(0.0, this.urywa - 2.0);
                this.cisza = -1;
                this.caly = false;
                return;
            }
            if (this.caly && !na) {         // celownik zjechal: serii klikniec nikt nie urywa co do ticku
                int m = Math.max(this.ost[0], Math.max(this.ost[1], this.ost[2]));
                this.cisza = this.ile >= 3 && m <= 5 ? 2 * m + 2 : -1;
                this.caly = false;
            } else if (this.caly && od == Math.max(15, ladowanie + 2)) this.dodaj(-3.0, -3.0);
            if (this.cisza < 0) return;
            if (na || !blisko) this.cisza = -1;
            else if (this.cisza-- == 0) this.urywa = Math.min(8.0, this.urywa + 1.2);
        }

        void przerwa() { this.caly = false; this.cisza = -1; }
        void reset() { this.przerwa(); this.naBron = this.seria = this.urywa = 0.0; this.ile = 0; }
    }

    /**
     * Sam rowny rytm: aura stoi celownikiem na przeciwniku i bije co do ticku tak samo czesto. Najrowniejszy czlowiek trafia
     * w ten sam tick 3 razy na 4, zwykly raz na dwa. Za wczesnie program nie bije nigdy, wiec taki cios kasuje kilka rownych;
     * troche za pozno moze sie zdarzyc i jemu, gdy na chwile zgubi cel.
     */
    private static final class Rytm {
        static final double ROWNO = 0.3, NIEROWNO = -2.5, POZNO = -1.2;
        double suma;
        int rowne;

        void dodaj(boolean rowno) { this.dodaj(rowno ? ROWNO : NIEROWNO, rowno); }

        void dodaj(double waga, boolean rowno) {
            this.suma = Math.max(0.0, this.suma + waga);
            this.rowne = this.suma == 0.0 ? 0 : this.rowne + (rowno ? 1 : 0);
        }
    }

    private final Losowo losowo = new Losowo();
    /** Na co czeka program: na sam celownik, na opadanie (same krytyki) albo na to, zeby nie leciec w gore (woli krytyki). */
    private final Brama[] bramy = {new Brama(), new Brama(), new Brama()};
    private int od = 100;                   // ticki od ostatniego zamachu
    private boolean naPrzed;
    /** Po ilu tickach bron jest naladowana. */
    int ladowanie = 13;

    /**
     * @param ciagla  tick bez teleportu i laga
     * @param na      celownik na przeciwniku i przeciwnik w zasiegu, tak jak widzial to gracz w chwili klikania
     * @param blisko  celownik niedaleko przeciwnika (chybienie jest wtedy proba ciosu)
     * @param spada   gracz opadal, wiec cios bylby krytykiem
     * @param leci    gracz lecial w gore, wiec za chwile bedzie krytyk
     */
    void tick(boolean ciagla, boolean na, boolean blisko, boolean spada, boolean leci, int czyn) {
        if (this.od < 1000) ++this.od;
        if (ciagla) {
            this.losowo.tick(na, blisko, czyn, this.od, this.ladowanie);
            this.licz(this.bramy[0], na, na, blisko, czyn);
            this.licz(this.bramy[1], na && spada, na, blisko, czyn);
            this.licz(this.bramy[2], na && !leci, na, blisko, czyn);
        } else this.przerwa();
        this.naPrzed = na;
        if (czyn != NIC) this.od = 0;
    }

    /** Ostatni cios padl naprawde w tym ticku: od niego laduje sie bron. */
    void odTeraz() { this.od = 0; }

    private void licz(Brama b, boolean otwarta, boolean na, boolean blisko, int czyn) {
        int wzor = b.wzor(), zapas = this.od - (wzor > 0 ? wzor : this.ladowanie + 1);
        boolean byla = b.otwarta;
        if (otwarta && !byla) {
            b.wejscie = b.przerwa >= 2 && zapas >= 2;
            b.opad = this.naPrzed;
            b.osadzone = false;
            b.wiek = 0;
        } else if (otwarta) ++b.wiek;
        else b.przerwa = byla ? 1 : b.przerwa + 1;
        b.otwarta = otwarta;
        switch (czyn) {
            case PUDLO -> {
                if (blisko && !na) b.chybiony();
                b.osadzone = true;
            }
            case INNE -> b.osadzone = true;
            case CIOS -> {
                if (otwarta) this.cios(b, wzor);
                else if (byla && b.wejscie && !b.osadzone) b.wejscie(b.wiek + 1);      // celownik zdazyl zjechac
                else if (na) b.chybiony();
                b.osadzone = !otwarta;      // nastepny cios z tej samej okazji oceni naladowanie
                b.wejscie = false;
            }
            default -> {
                if (!otwarta || b.osadzone) return;
                if (b.wejscie && b.wiek == OPOZNIEN + 1) {
                    b.wejscie(WCALE);
                    b.osadzone = true;
                } else if (!b.wejscie && wzor > 0 && b.wiek >= 5 && this.od == wzor + 3) {
                    b.naladowanie(3);
                    b.osadzone = true;
                }
            }
        }
    }

    private void cios(Brama b, int wzor) {
        if (b.osadzone) return;
        if (b.wejscie) { b.wejscie(b.wiek); return; }
        // celownik juz byl na przeciwniku, wiec program czekal tylko na bron
        boolean szybka = this.ladowanie < 10;       // piesc i szybka bron nie musza czekac, wiec liczy sie tylko sam rowny rytm
        if (b.wiek < 2 || this.od > 60 || this.od < (szybka ? 8.0 : 0.7 * this.ladowanie)) return;
        if (wzor > 0 && szybka) b.rytm(this.od - wzor);
        else if (wzor > 0) b.naladowanie(this.od - wzor);
        b.odstep(this.od);
    }

    double suma() {
        double s = 0.0;
        for (Brama b : this.bramy) for (Dowody[] d : b.dowody) s = Math.max(s, Math.max(d[0].suma, d[1].suma));
        return s;
    }

    double rytm() {
        double s = 0.0;
        for (Brama b : this.bramy) s = Math.max(s, b.rytm.suma);
        return s;
    }

    /** Co jest nie tak albo null. */
    String wyrok(double pewne) {
        for (Brama b : this.bramy) for (Dowody[] w : b.dowody) for (Dowody d : w) {
            // gdy celownik nigdy nie schodzi z przeciwnika, okazji nie ma, ale kilkanascie ciosow zaraz po naladowaniu broni mowi to samo
            if (d.suma < pewne || d.zgodne < 3 && d.rowne < 12) continue;
            String o = "program klika za gracza (" + (d.zgodne + d.rowne) + " ciosów co do ticku w chwili, gdy można było uderzyć)";
            this.reset();
            return o;
        }
        for (Brama b : this.bramy) {
            if (b.rytm.suma < 0.6 * pewne) continue;
            String o = "bije jak metronom (" + b.rytm.rowne + " ciosów z rzędu w równych odstępach co do ticku)";
            this.reset();
            return o;
        }
        Dowody d = this.bramy[0].dowody[0][1];
        if (d.zgodne < 3 || d.zgodne * 5 < d.wejsc * 4 || Math.min(this.losowo.naBron, this.losowo.seria) < 0.45 * pewne && this.losowo.urywa < 0.35 * pewne) return null;
        String o = "program klika za gracza (" + d.zgodne + " z " + d.wejsc + " razy uderzył dokładnie wtedy, gdy celownik najechał na cel, i ani razu nie chybił)";
        this.reset();
        return o;
    }

    void przerwa() { this.losowo.przerwa(); for (Brama b : this.bramy) b.przerwij(); }

    void reset() { this.losowo.reset(); for (Brama b : this.bramy) { b.rytm.suma = 0.0; b.rytm.rowne = 0; for (Dowody[] d : b.dowody) { d[0].zeruj(); d[1].zeruj(); } } }

    /** Do podgladu w /ac debug. */
    String stan() {
        Dowody n = this.bramy[0].dowody[0][0];
        for (Brama b : this.bramy) for (Dowody[] w : b.dowody) for (Dowody d : w) if (d.suma > n.suma) n = d;
        return String.format(java.util.Locale.US, "%.1f (wejścia %d z %d, równo z bronią %d, odstęp %d, losowo %.1f/%.1f, urywa %.1f)", n.suma, n.zgodne, n.wejsc, n.rowne, this.bramy[0].wzor(),
                this.losowo.naBron, this.losowo.seria, this.losowo.urywa);
    }
}
