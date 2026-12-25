package pl.bellhub.ac;

import java.util.HashMap;
import java.util.Map;

/** Nazwy ustawien pokazywane w panelu i przez /ac ustaw. Klucz to sciezka ustawienia albo sama jej koncowka. */
final class NazwyUstawien {
    private NazwyUstawien() {}

    private static final Map<String, String[]> NAZWY = wczytaj("""
            ban-ratio = Przyspieszenie, od którego liczy do bana
            bez-otwierania-czatu = Wiadomości bez otwierania czatu
            blokada-ciosow-sekund = Na ile sekund zabiera ciosy
            blokada-stawiania-sekund = Na ile sekund zabiera stawianie
            bloki-naraz = Bloki kopane naraz
            cele-naraz = Gracze uderzeni naraz
            ciosy-przez-pajeczyne = Ciosy przez pajęczynę
            ciosy-z-przelaczanym-sprintem = Ciosy z przełączanym sprintem
            czas-lotu-sekund = Ile sekund lotu do bana
            czas-na-reakcje-ms = Czas na reakcję na odrzut (ms)
            deny-ratio = Przyspieszenie, od którego cofa
            dowod-bez-ciosow = Dowód bez ciosów
            dowod-wyliczonego-punktu = Dowód wyliczonego punktu
            elytra-dokladnosc = Dokładność lotu na elytrze
            ile-musi-przyjac = Ile odrzutu musi przyjąć
            ile-skokow = Ile skoków celownika
            klikniecia-naraz = Kliknięcia naraz
            kolejna-blokada-sekund = Kolejna blokada ciosów (sekundy)
            kroki-w-inna-strone = Kroki w inną stronę niż patrzy
            max-blad-stopni = Najmniejszy błąd celownika (stopnie)
            max-bloki = Zasięg ciosu (kratki)
            max-chybienie = Ile może minąć klikane miejsce
            max-dryf-celownika = Najmniejsze ruchy celownika po ciele
            max-falldistance = Upadek, który musi widzieć serwer | Gracz spadł z wysoka, a serwer widzi mniej niż tyle kratek upadku = NoFall.
            max-predkosc = Największa prędkość
            max-przyspieszenie = Skręcanie w powietrzu | O ile kratek na tick gracz może zmienić ruch w powietrzu (mniej = ostrzej).
            max-ruchow-naraz = Zatrzymane ruchy naraz
            max-wysokosc = Wysokość wejścia bez skoku
            max-wzniesienie-krat = Wysokość zwykłego skoku
            min-blokow = Od ilu bloków mostu sprawdza | Tyle bloków postawionych pod sobą w podanym czasie.
            min-czas-kopania = Najkrótszy czas kopania
            min-odrzut = Najsłabszy sprawdzany odrzut
            min-reakcja-ms = Najszybsza reakcja (ms)
            min-upadek = Od jakiego upadku sprawdza | Krótszych upadków (w kratkach) nie sprawdza.
            na-poziom-jumpboost = Dodatek za poziom Jump Boost
            nadmiar = O ile kratek może wyprzedzić grę
            oddaj-od = Od ilu odrzutów serwer sam odpycha
            okno-ms = W jakim czasie liczy bloki (ms) | 1600 = 1,6 sekundy.
            aim.pewnosc = Jak mocne muszą być dowody
            triggerbot.pewnosc = Jak mocne muszą być dowody
            pewnosc-aury = Kilka śladów aury naraz
            pewnosc-kamery = Kamera zbyt równa w ruchu
            po-ilu-odrzutach = Po ilu odrzutach alert
            po-ilu-razach = Po ilu razach w minucie wykrycie | Wcześniej tylko blokuje, a od tylu razy w minucie liczy jako wykrycie.
            powtorki = Ile razy ta sama wiadomość
            powtorki-okno-sekund = W ilu sekundach liczy powtórki | Po takim czasie tę samą wiadomość można napisać znowu.
            prog-wznoszenia-tickow = Po ilu tickach lotu cofa
            proste-tory-celownika = Idealnie proste ruchy celownika
            przedmioty-na-sekunde = Przedmioty na sekundę
            przedmioty-naraz = Przedmioty zabrane naraz
            rowny-odstep = Wiadomości w równych odstępach
            ruchy-tylko-w-pionie = Ruchy kamery tylko w pionie
            rzuty-na-sekunde = Rzuty na sekundę
            ticki = Po ilu tickach reaguje | 20 ticków = 1 sekunda (mniej = szybciej łapie).
            ticki-na-wodzie = Po ilu tickach na wodzie reaguje | 20 ticków = 1 sekunda (mniej = szybciej łapie).
            ticki-w-bloku = Po ilu tickach w bloku reaguje | 20 ticków = 1 sekunda (mniej = szybciej łapie).
            unoszenie-krat = O ile może się unieść łódka
            speed.ziemia = Prędkość bez alertu: na ziemi | Wolniej niż tyle kratek na tick nigdy nie ma alertu.
            speed.powietrze = Prędkość bez alertu: w skoku | Wolniej niż tyle kratek na tick nigdy nie ma alertu.
            speed.lod = Prędkość bez alertu: na lodzie | Wolniej niż tyle kratek na tick nigdy nie ma alertu.
            speed.woda = O ile kratek może wyprzedzić grę w wodzie | Tyle zapasu ma gracz, gdy płynie (mniej = ostrzej).
            wspolny-licznik = Liczy razem z KillAurą
            wyciszenie-sekund = Na ile sekund wycisza
            zakaz-wsiadania-sekund = Na ile sekund nie wsiądzie
            zapas-predkosci = Zapas prędkości łódki
            zapas-zasiegu = Zapas zasięgu (kratki)
            ban.unban-komenda = Komenda odbanowania | Wykonuje ją przycisk odbanuj na liście banów.
            kara.zamrozenie = Cheater stoi w miejscu | Kto zbliża się do bana, ten po wykryciu przez chwilę się nie ruszy.
            discord.wejscia = Discord: wejścia graczy | Kto wszedł, z jakim pingiem, wersją gry i launcherem.
            discord.wykrycia = Discord: wykrycia | Kogo i na czym złapał antycheat.
            discord.bany = Discord: bany | Kto dostał bana i za co.
            lag.lagodniej = Łagodniej dla graczy z lagiem | Przy dużym pingu do bana liczą się tylko niektóre wykrycia.
            nauka.wlaczona = Samouczenie | Uczy się zwykłego biegania na tym serwerze. Może tylko zaostrzyć Speed.
            nauka.margines = Samouczenie: zapas | 1.12 = 12% ponad to, czego się nauczył (mniej = ostrzej).
            nauka.min-probek = Samouczenie: ile próbek | Tyle ruchów musi zobaczyć, zanim zacznie z nich korzystać.
            bossbar.enabled = BossBar działa | Pasek z wykryciami u góry ekranu administracji.
            bossbar.visible-by-default = BossBar od razu po wejściu | Nie = każdy włącza go sobie przez /ac bossbar.
            bossbar.update-interval-ticks = BossBar: co ile ticków się odświeża | 20 = co sekundę.
            bossbar.page-seconds = BossBar: ile sekund trwa strona | Po tylu sekundach pasek pokazuje następne informacje.
            bossbar.window-seconds = BossBar: z ilu ostatnich sekund liczy | Starsze wykrycia znikają z paska.
            bossbar.yellow-detections = BossBar: od ilu wykryć żółty | Tyle wykryć w liczonym czasie.
            bossbar.red-detections = BossBar: od ilu wykryć czerwony | Tyle wykryć w liczonym czasie.
            bossbar.suspect-detections = BossBar: kiedy gracz jest podejrzany | Od tylu punktów. Zwykłe wykrycie to 1, a rażące 3.
            bossbar.status.green = BossBar: napis, gdy spokój | Tak pasek nazywa zielony stan.
            bossbar.status.yellow = BossBar: napis, gdy podejrzanie | Tak pasek nazywa żółty stan.
            bossbar.status.red = BossBar: napis, gdy alarm | Tak pasek nazywa czerwony stan.
            wiadomosci.no-permission = Wiadomość: brak uprawnień | Widzi ją gracz, który nie może użyć komendy.
            wiadomosci.ban-broadcast = Wiadomość: ogłoszenie o banie | Widzą ją wszyscy na serwerze.
            """);

    private static Map<String, String[]> wczytaj(String tekst) {
        Map<String, String[]> m = new HashMap<String, String[]>();
        for (String l : tekst.split("\n")) {
            String[] k = l.split(" = ", 2), n = k[1].split(" \\| ", 2);
            m.put(k[0].trim(), new String[]{n[0].trim(), n.length > 1 ? n[1].trim() : ""});
        }
        return m;
    }

    private static String[] znajdz(String sciezka) {
        String s = sciezka.startsWith("checki.") ? sciezka.substring(7) : sciezka;
        String[] n = NAZWY.get(s);
        return n != null ? n : NAZWY.get(s.substring(s.lastIndexOf('.') + 1));
    }

    /** Nazwa ustawienia; gdy nie ma jej na liscie, robi ja z klucza. */
    static String nazwa(String sciezka) {
        String[] n = znajdz(sciezka);
        if (n != null) return n[0];
        String s = sciezka.substring(sciezka.lastIndexOf('.') + 1).replace('-', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Czy ta sciezka ma wlasna nazwe (sprawdzaja to testy). */
    static boolean zna(String sciezka) { return znajdz(sciezka) != null; }

    /** Opis dla ustawien, ktore w pliku nie maja zrozumialego (pusty = zostaje ten z pliku). */
    static String opis(String sciezka) {
        String[] n = znajdz(sciezka);
        return n == null ? "" : n[1];
    }
}
