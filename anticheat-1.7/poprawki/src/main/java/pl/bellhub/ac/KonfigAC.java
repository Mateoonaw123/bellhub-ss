package pl.bellhub.ac;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Konfiguracja antycheata w osobnym pliku plugins/BellHubAC/anticheat.yml.
 * Limity dostrojone do wartosci vanilla (kr/tick = bloki/s / 20). Czytane raz przy
 * starcie i przy /anticheat reload; detektory czytaja gotowe pola (bez IO na tick).
 */
public final class KonfigAC {
    private final File plik;
    private final Logger log;

    // --- system kar ---
    public volatile int progBan = 5;            // tyle VL tego samego typu = auto-ban
    public volatile double wygasanieSek = 45.0; // co tyle sekund bez nowych wykryc spada 1 VL
    public volatile int dniBana = 7;
    // komenda bana - kazdy serwer ma inny plugin do banow. Placeholdery:
    // {gracz}/{player}=nick, {dni}=dni-bana, {powod}=powod wykrycia, {typ}=nazwa cheata, {uuid}
    public volatile String banKomenda = "tempban {gracz} {dni}d Cheaty - Vexorac";
    // komenda odbanowania (do /anticheat unban) - placeholdery {gracz}/{player}/{uuid}
    public volatile String unbanKomenda = "pardon {gracz}";
    // czy KAZDA blokada ruchu (setback/deny) ma sie pokazac na alertach (Mateusz: tak)
    public volatile boolean alertKazdaBlokada = true;
    // nazwa antycheata w alertach: [NAZWA] Gracz: X | Check: Y | Alert: Z/5
    public volatile String nazwaAC = "Vexorac";

    // --- speed (kr/tick, gra 20/s) ---
    public volatile double speedZiemia = 0.45;
    public volatile double speedPowietrze = 0.62;   // bunnyhop/sprint-skok peak ~0.56 + zapas na ping/ViaVersion
    public volatile double speedSlime = 0.55;
    public volatile double speedLod = 0.70;

    // --- reach (bloki) ---
    public volatile double reachMax = 3.1;

    // --- timer (krotnosc normy 20/s) ---
    public volatile double timerDeny = 1.22;
    public volatile double timerBan = 1.45;

    // --- fly ---
    public volatile int flyProgWznos = 9;       // ticikow ciaglego wznoszenia = fly
    // Fly Time Detection: po ilu sekundach POTWIERDZONEGO lotu (ciagla nienaturalna fizyka,
    // nie samo przebywanie nad ziemia) nastepuje natychmiastowy ban, niezaleznie od licznika 5.
    public volatile double flyCzasSek = 2.0;

    // --- skok (wysokosc w blokach) ---
    public volatile double skokBaza = 1.25;
    public volatile double skokNaPoziom = 0.63; // na poziom Jump Boost
    public volatile double skokMargines = 1.25;  // zapas: parkour / wskok na blok / ping (highjump-cheat wznosi duzo wiecej)

    public KonfigAC(File dataFolder, Logger log) {
        this.plik = new File(dataFolder, "anticheat.yml");
        this.log = log;
    }

    public long wygasanieMs() {
        return (long) Math.max(1000.0, this.wygasanieSek * 1000.0);
    }

    /** Prog Fly Time Detection w ms (min 0.5 s, by lag nie banowal natychmiast). */
    public long flyCzasMs() {
        return (long) Math.max(500.0, this.flyCzasSek * 1000.0);
    }

    /** Ustaw nazwe antycheata (alerty/ban) w locie i zapisz do anticheat.yml (przezyje restart). */
    public void ustawNazwa(String nowa) {
        if (nowa == null || nowa.trim().isEmpty()) return;
        this.nazwaAC = nowa.trim();
        try {
            if (!this.plik.exists()) {
                this.plik.getParentFile().mkdirs();
                Files.write(this.plik.toPath(), DOMYSLNY.getBytes(StandardCharsets.UTF_8));
            }
            YamlConfiguration c = YamlConfiguration.loadConfiguration(this.plik);
            c.set("nazwa", this.nazwaAC);
            c.save(this.plik);
        } catch (Exception e) {
            this.log.warning("Nie moge zapisac nazwy do anticheat.yml: " + e.getMessage());
        }
    }

    public void wczytaj() {
        try {
            if (!this.plik.exists()) {
                this.plik.getParentFile().mkdirs();
                Files.write(this.plik.toPath(), DOMYSLNY.getBytes(StandardCharsets.UTF_8));
                this.log.info("Utworzono domyslny anticheat.yml");
            }
            YamlConfiguration c = YamlConfiguration.loadConfiguration(this.plik);
            this.progBan = c.getInt("ban.prog-naruszen", this.progBan);
            this.wygasanieSek = c.getDouble("ban.wygasanie-sekund", this.wygasanieSek);
            this.dniBana = c.getInt("ban.dni-bana", this.dniBana);
            this.banKomenda = c.getString("ban.komenda", this.banKomenda);
            this.unbanKomenda = c.getString("ban.unban-komenda", this.unbanKomenda);
            this.nazwaAC = c.getString("nazwa", this.nazwaAC);
            // MIGRACJA: stara nazwa "BellHubAC" -> "Vexorac" (Mateusz chce Vexorac wszedzie,
            // bez recznego ustawiania). Zapisujemy z powrotem do pliku, zeby bylo trwale.
            if (this.nazwaAC == null || this.nazwaAC.trim().isEmpty()
                    || this.nazwaAC.trim().equalsIgnoreCase("BellHubAC")) {
                this.nazwaAC = "Vexorac";
                try { c.set("nazwa", this.nazwaAC); c.save(this.plik); } catch (Exception ignore) {}
            }
            // MIGRACJA powodu bana: stara nazwa w komendzie -> Vexorac
            if (this.banKomenda != null && this.banKomenda.contains("BellHubAC")) {
                this.banKomenda = this.banKomenda.replace("BellHubAC", "Vexorac");
                try { c.set("ban.komenda", this.banKomenda); c.save(this.plik); } catch (Exception ignore) {}
            }
            this.alertKazdaBlokada = c.getBoolean("alerty.kazda-blokada", this.alertKazdaBlokada);
            this.speedZiemia = c.getDouble("speed.ziemia", this.speedZiemia);
            this.speedPowietrze = c.getDouble("speed.powietrze", this.speedPowietrze);
            this.speedSlime = c.getDouble("speed.slime", this.speedSlime);
            this.speedLod = c.getDouble("speed.lod", this.speedLod);
            this.reachMax = c.getDouble("reach.max-bloki", this.reachMax);
            this.timerDeny = c.getDouble("timer.deny-ratio", this.timerDeny);
            this.timerBan = c.getDouble("timer.ban-ratio", this.timerBan);
            this.flyProgWznos = c.getInt("fly.prog-wznoszenia-tickow", this.flyProgWznos);
            this.flyCzasSek = c.getDouble("fly.czas-lotu-sekund", this.flyCzasSek);
            this.skokBaza = c.getDouble("skok.bazowa-wysokosc", this.skokBaza);
            this.skokNaPoziom = c.getDouble("skok.na-poziom-jumpboost", this.skokNaPoziom);
            this.skokMargines = c.getDouble("skok.margines", this.skokMargines);
        } catch (Exception e) {
            this.log.warning("Nie moge wczytac anticheat.yml: " + e.getMessage());
        }
    }

    private static final String DOMYSLNY =
        "# Vexorac - konfiguracja antycheata.\n"
      + "# Limity w kr/tick (gra dziala 20 tickow/s, wiec bloki/s / 20).\n"
      + "# Wartosci vanilla: chod 4.317 b/s, sprint 5.612 b/s, sprint+skok ~7.127 b/s.\n\n"
      + "nazwa: Vexorac            # nazwa w alertach: [NAZWA] Gracz: X | Check: Y | Alert: Z/5 (np. NIGHTAC)\n\n"
      + "ban:\n"
      + "  prog-naruszen: 5        # tyle wykryc TEGO SAMEGO cheata = automatyczny ban\n"
      + "  wygasanie-sekund: 45    # co tyle sekund bez nowych wykryc spada 1 naruszenie (VL)\n"
      + "  dni-bana: 7\n"
      + "  # komenda bana - kazdy serwer ma inny plugin. Placeholdery:\n"
      + "  # {gracz} nick, {dni} dni-bana, {powod} powod, {typ} nazwa cheata, {uuid}\n"
      + "  komenda: \"tempban {gracz} {dni}d Cheaty - Vexorac\"\n"
      + "  unban-komenda: \"pardon {gracz}\"   # /anticheat unban - placeholdery {gracz}/{player}/{uuid}\n\n"
      + "alerty:\n"
      + "  kazda-blokada: true     # pokazuj na alertach KAZDE cofniecie/zablokowanie ruchu\n\n"
      + "speed:                    # sufit poziomej predkosci (kr/tick); sprint+skok ~0.356\n"
      + "  ziemia: 0.45\n"
      + "  powietrze: 0.62         # bunnyhop/sprint-skok w powietrzu dochodzi ~0.56 - zapas, by nie falszowac\n"
      + "  slime: 0.55\n"
      + "  lod: 0.70\n\n"
      + "reach:\n"
      + "  max-bloki: 3.1          # maks. zasieg ataku (powyzej = cios blokowany; powtarzane = VL do bana)\n\n"
      + "timer:                    # krotnosc normy 20 ruchow/s\n"
      + "  deny-ratio: 1.22        # powyzej = blokuj nadmiarowe ruchy\n"
      + "  ban-ratio: 1.45         # powyzej, utrzymane = do bana\n\n"
      + "fly:\n"
      + "  prog-wznoszenia-tickow: 9   # tyle ticikow ciaglego wznoszenia = fly\n"
      + "  czas-lotu-sekund: 2.0       # po tylu sek. potwierdzonego lotu = natychmiastowy ban (Airborne Violation)\n\n"
      + "skok:                     # wysokosc skoku w blokach\n"
      + "  bazowa-wysokosc: 1.25   # bez efektu\n"
      + "  na-poziom-jumpboost: 0.63   # +tyle na kazdy poziom Jump Boost (I=1.84, II=2.52)\n"
      + "  margines: 1.25          # zapas na parkour / wskok na blok / ping (highjump-cheat wznosi duzo wiecej)\n";
}
