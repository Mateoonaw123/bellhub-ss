package pl.bellhub.ac;

/** Domyslne tresci plikow konfiguracji (anticheat.yml, wykrywanie/checki.yml, mozg.yml). */
final class Szablony {
    private Szablony() {}

    /** Wersja ukladu plikow mozg.yml i checki.yml. Starszy plik jest przenoszony do nowego ukladu (kopia w folderze kopie/). */
    static final int WERSJA = 4;

    static final String ANTICHEAT = """
        # Vexorac - ustawienia GLOBALNE.
        # Te same ustawienia sa w mozg.yml. Mozesz zmieniac w dowolnym z tych plikow: po /ac reload
        # wygrywa to, co zmieniles OSTATNIO, i jest przepisywane do drugiego pliku.

        nazwa: Vexorac            # nazwa w alertach: [NAZWA] Gracz: X | Check: Y | Alert: Z/5

        ban:
          prog-naruszen: 5        # tyle wykryc TEGO SAMEGO cheata = automatyczny ban
          wygasanie-sekund: 45    # co tyle sek. bez nowych wykryc spada 1 naruszenie
          dni-bana: 7             # 0 = na zawsze
          # placeholdery: {gracz} nick, {dni} dni, {powod} powod, {typ} cheat, {uuid}
          komenda: "tempban {gracz} {dni}d Cheaty - Vexorac"
          unban-komenda: "pardon {gracz}"

        alerty:
          kazda-blokada: true     # pokazuj na alertach KAZDE cofniecie/zablokowanie ruchu

        # --- DISCORD (webhook) ---
        # Wklej tu link webhooka z Discorda: ustawienia kanalu -> Integracje -> Webhooki -> Kopiuj link.
        discord:
          webhook-url: ""         # puste = nic nie wysylamy
          wejscia: true           # kto wszedl: nick, launcher, wersja gry, ping
          wykrycia: true          # co antycheat wykryl
          bany: true              # automatyczne bany
          od-ilu-naruszen: 1      # wysylaj wykrycia dopiero od tego naruszenia (2 = mniej spamu)
        """;

    static final String CHECKI = """
        # ######################################################################
        # #              WYKRYWANIE - wszystkie checki w JEDNYM pliku          #
        # ######################################################################
        # Te same progi sa w mozg.yml. Zmieniaj gdzie wolisz: po /ac reload wygrywa to,
        # co zmieniles OSTATNIO, i jest przepisywane do drugiego pliku.
        #
        # KAZDY check moze miec:
        #   wlaczony: true/false                    (to samo co przycisk w /ac gui)
        #   ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: "" }
        #        (czego nie wpiszesz, bierze sie z sekcji ban: w mozg.yml)
        #   wiadomosc-alertu: "&c{gracz} - {check} {x}/{prog}"
        #   punishments: { 3: "warn {gracz} Uwazaj" }     (komenda przy tym poziomie naruszen)
        # banowac: false = blokuje i pokazuje na alertach, ale nigdy nie banuje.
        # Placeholdery wiadomosci: {gracz} {check} {x} {prog} {typ} {uuid}. Kolory kodem & (np. &c).
        # Placeholdery komend: {gracz} {dni} {powod} {typ} {vl} {prog} {uuid}.

        wersja-configu: 4

        checki:
          # ----------------------------- WALKA -----------------------------
          reach:
            wlaczony: true
            max-bloki: 3.01             # z ilu kratek mozna uderzyc gracza
            ban: { banowac: true }
          hitbox:                       # tolerancje hitboxow sa w mozg.yml (sekcja hitbox)
            wlaczony: true
            ban: { banowac: true }
          multiaura:
            wlaczony: true
            ban: { banowac: true }
          elytra:                       # AntyKomar
            wlaczony: true
            ban: { banowac: true }
          autoclicker:
            wlaczony: false
            ban: { banowac: true }
          velocity:                     # AntiKB: ignoruje odrzut
            wlaczony: true
            ban: { banowac: false }
          wallhit:                      # bije przez sciane
            wlaczony: true
            ban: { banowac: false }
          multitask:                    # bije w trakcie jedzenia albo z otwarta skrzynia
            wlaczony: true
            ban: { banowac: false }
          weaponswap:                   # automatyczna zmiana broni do ciosu
            wlaczony: true
            ban: { banowac: true }
          crystal:
            wlaczony: true
            ban: { banowac: true }
          anchor:
            wlaczony: true
            ban: { banowac: true }
          aimlock:                      # Aura: celownik skacze na cel i wraca
            wlaczony: true
            ban: { banowac: true }
          aim:                          # aim assist: celownik prowadzony przez program
            wlaczony: true
            ban: { banowac: false }
          criticals:                    # krytyki bez skoku
            wlaczony: true
            ban: { banowac: true }
          autototem:
            wlaczony: true
            ban: { banowac: true }
          autoarmor:
            wlaczony: true
            ban: { banowac: true }
          # ------------------------------ RUCH ------------------------------
          fly:
            wlaczony: true
            max-wzniesienie-krat: 1.5   # najwyzej tyle nad ziemie zwyklym skokiem (skok = 1.25)
            na-poziom-jumpboost: 0.75   # +tyle za kazdy poziom Jump Boost
            prog-wznoszenia-tickow: 9   # po tylu tickach latania alert i cofniecie (20 = 1 sekunda)
            czas-lotu-sekund: 2.0       # tyle ciaglego latania = ban od razu
            ban: { banowac: true }
          airwalk:
            wlaczony: true
            ban: { banowac: true }
          speed:
            wlaczony: true
            ziemia: 0.32                # ponizej tej predkosci (kratki na tick) nigdy nie ma alertu
            powietrze: 0.36
            lod: 0.45
            nadmiar: 0.35               # o ile kratek w sumie gracz moze wyprzedzic to, na co pozwala gra
            ban: { banowac: true }
          timer:
            wlaczony: true
            deny-ratio: 1.05            # od takiego przyspieszenia gry nadmiarowe ruchy sa cofane
            ban-ratio: 1.20             # od takiego kazde cofniecie liczy sie do bana
            ban: { banowac: true }
          highjump:                     # wysokosc skoku liczona z fizyki gry, bez progu do ustawiania
            wlaczony: true
            ban: { banowac: true }
          step:
            wlaczony: true
            max-wysokosc: 0.70          # na tyle mozna wejsc bez skoku (gra pozwala na 0.6)
            ban: { banowac: true }
          spider:
            wlaczony: true
            ban: { banowac: true }
          phase:
            wlaczony: true
            ticki-w-bloku: 5
            ban: { banowac: true }
          waterwalk:
            wlaczony: true
            ticki-na-wodzie: 7
            ban: { banowac: true }
          fastclimb:
            wlaczony: true
            max-predkosc: 0.20          # po drabinie w gore (gra: 0.12)
            ticki: 4
            ban: { banowac: true }
          nofall:
            wlaczony: true
            min-upadek: 4.0
            max-falldistance: 3.0
            ban: { banowac: true }
          strafe:
            wlaczony: true
            max-przyspieszenie: 0.20
            ticki: 3
            ban: { banowac: true }
          inventorymove:                # biega z otwarta skrzynia
            wlaczony: true
            ban: { banowac: true }
          webbypass:                    # szybko w pajeczynie albo bieg podczas jedzenia (noslow)
            wlaczony: true
            ban: { banowac: true }
          blink:                        # zatrzymuje swoje pakiety i oddaje je naraz
            wlaczony: true
            ban: { banowac: true }
          # ------------------------------ BLOKI -----------------------------
          scaffold:
            wlaczony: true
            min-blokow: 4
            okno-ms: 1600
            ban: { banowac: true }
          autotrap:                     # obudowuje innego gracza blokami
            wlaczony: true
            ban: { banowac: true }
          autoweb:                      # zarzuca graczy pajeczynami
            wlaczony: true
            ban: { banowac: true }
          selftrap:                     # obudowuje sie sam (SelfTrap, Surround)
            wlaczony: true
            ban: { banowac: true }
          speedmine:                    # kopie szybciej, niz pozwala narzedzie
            wlaczony: true
            ban: { banowac: true }
          nuker:
            wlaczony: true
            ban: { banowac: true }
          fastplace:
            wlaczony: true
            ban: { banowac: false }
          airplace:
            wlaczony: true
            ban: { banowac: false }
          ghosthand:                    # otwiera skrzynie przez sciane
            wlaczony: true
            ban: { banowac: true }
          cheststealer:
            wlaczony: true
            ban: { banowac: false }
          fastuse:
            wlaczony: true
            ban: { banowac: true }
        """;

    static final String MOZG = """
        # ######################################################################
        # #                        MOZG OPERACJI                               #
        # #   Jedno miejsce z WSZYSTKIM co antycheat wie o graczu i walce.      #
        # ######################################################################
        # Zmien wartosc i wpisz /ac reload. WSZYSTKO w tym pliku naprawde dziala.
        # Progi checkow sa tez w wykrywanie/checki.yml: wygrywa to, co zmieniles OSTATNIO.
        #
        # =============== CO GRACZ MOZE ROBIC (gra bez cheatow) ================
        # 1 kratka/s = 0.05 kratki na tick (20 tickow = 1 sekunda).
        #   chod .................... 0.216 kr/tick  (4.3 kratki/s)
        #   sprint .................. 0.281 kr/tick  (5.6 kratki/s)
        #   sprint + skoki .......... 0.356 kr/tick  (7.1 kratki/s, chwilowo 0.61 w ticku wybicia)
        #   sprint + skoki po lodzie  do ok. 0.8 kr/tick
        #   Speed I / II ............ +20% / +40%
        #   wysokosc skoku .......... 1.25 kratki (Jump Boost I 1.84, II 2.52)
        #   wejscie bez skoku ....... 0.6 kratki
        #   drabina w gore .......... 0.12 kr/tick
        #   spadanie ................ kazdy tick szybciej o 0.08, najwyzej 3.92 kr/tick
        #   zasieg uderzenia ........ 3.0 kratki
        #   pajeczyna ............... 0.02-0.05 kr/tick
        #
        # Silnik ruchu liczy te granice z fizyki gry w kazdym ticku: uwzglednia odrzut, wybuchy,
        # slime, lod, efekty, drabiny i ping. Ponizej ustawiasz tylko, ile luzu dostaje gracz.

        wersja-configu: 4

        # --- NAZWA W ALERTACH I NA BOSSBARZE ---
        nazwa: Vexorac

        # --- BAN (dla checkow, ktore nie maja wlasnego ustawienia) ---
        ban:
          prog-naruszen: 5          # tyle wykryc TEGO SAMEGO cheata = ban
          wygasanie-sekund: 45      # co tyle sekund bez wykryc spada 1 naruszenie
          dni-bana: 7               # 0 = na zawsze
          # {gracz} {dni} {powod} {typ} {uuid}. Gdy serwer nie zna tej komendy albo nie wyrzuci
          # ona gracza w 3 sekundy, antycheat sam uzyje zwyklego bana serwera.
          komenda: "tempban {gracz} {dni}d Cheaty - Vexorac"
          unban-komenda: "pardon {gracz}"

        # --- ALERTY ---
        alerty:
          kazda-blokada: true       # pokazuj KAZDE cofniecie i zablokowanie ruchu
          throttle-blokady-ms: 0    # 0 = doslownie kazde; np. 500 = najwyzej 2 na sekunde

        # --- DISCORD (webhook) ---
        # Link webhooka: w Discordzie ustawienia kanalu -> Integracje -> Webhooki -> Nowy webhook -> Kopiuj link.
        # Wejscie pokazuje nick, launcher (nazwe klienta, ktora przysyla gra), wersje gry i ping.
        # Uwaga: nazwe launchera podaje sam klient, wiec cheat moze ja podmienic - to poszlaka, nie dowod.
        discord:
          webhook-url: ""         # puste = nic nie wysylamy
          wejscia: true
          wykrycia: true
          bany: true
          od-ilu-naruszen: 1      # 1 = kazde wykrycie, 2 = dopiero od drugiego (mniej spamu)

        # --- ZAMROZENIE (kto zbliza sie do bana, stoi w miejscu) ---
        kara:
          zamrozenie: true
          zamrozenie-ms: 2000       # na ile po wykryciu
          zamrozenie-od-vl: 2       # od ktorego naruszenia (ban zwykle przy 5)

        # --- SAMOUCZENIE (uczy sie zwyklego ruchu na TYM serwerze; moze tylko zaostrzyc progi speed) ---
        nauka:
          wlaczona: true
          margines: 1.12
          min-probek: 3000

        # --- HITBOXY ---
        hitbox:
          tolerancja-gracz: 0.04    # o ile kratki mozna chybic GRACZA (mniej = ostrzej)
          tolerancja-ogolna: 0.2    # moby i reszta

        # --- NAZWY CHECKOW W ALERTACH ---
        nazwy:
          reach: Reach
          hitbox: KillAura
          multiaura: KillAura
          elytra: AntyKomar
          autoclicker: AutoClicker
          velocity: AntiKB
          wallhit: WallHit
          multitask: MultiTask
          weaponswap: WeaponSwap
          crystal: CrystalAura
          anchor: AnchorAura
          aimlock: KillAura
          aim: AimAssist
          criticals: Criticals
          autototem: AutoTotem
          autoarmor: AutoArmor
          fly: Fly
          airwalk: AirWalk
          speed: Speed
          timer: Timer
          webbypass: WebBypass
          step: Step
          highjump: Jump
          waterwalk: Jesus
          phase: Phase
          spider: Spider
          fastclimb: FastClimb
          nofall: NoFall
          strafe: AirMove
          inventorymove: InventoryMove
          blink: Blink
          scaffold: Scaffold
          autotrap: AutoTrap
          autoweb: AutoWeb
          selftrap: SelfTrap
          speedmine: SpeedMine
          nuker: Nuker
          fastplace: FastPlace
          airplace: AirPlace
          ghosthand: GhostHand
          cheststealer: ChestStealer
          fastuse: FastUse

        # --- PROGI CHECKOW ---
        # Do kazdego checka mozesz dopisac (tak samo jak w wykrywanie/checki.yml):
        #   wlaczony: true/false
        #   ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: "" }
        #   wiadomosc-alertu: "&cReach! {gracz} bije z dystansu ({x}/{prog})"
        #   punishments: { 3: "warn {gracz} Reach", 5: "tempban {gracz} 7d Reach" }
        checki:
          reach:
            max-bloki: 3.01             # z ILU kratek gracz moze uderzyc gracza (powyzej = cios zablokowany)
          fly:
            max-wzniesienie-krat: 1.5   # najwyzej tyle nad ziemie zwyklym skokiem
            na-poziom-jumpboost: 0.75   # +tyle za kazdy poziom Jump Boost
            prog-wznoszenia-tickow: 9   # po tylu tickach latania alert i cofniecie
            czas-lotu-sekund: 2.0       # tyle ciaglego latania = ban od razu
          speed:
            ziemia: 0.32                # ponizej tej predkosci nigdy nie ma alertu
            powietrze: 0.36
            lod: 0.45
            nadmiar: 0.35               # o ile kratek w sumie mozna wyprzedzic to, na co pozwala gra
          timer:
            deny-ratio: 1.05            # od takiego przyspieszenia nadmiarowe ruchy sa cofane
            ban-ratio: 1.20             # od takiego kazde cofniecie liczy sie do bana
          step:
            max-wysokosc: 0.70
          phase:
            ticki-w-bloku: 5
          waterwalk:
            ticki-na-wodzie: 7
          fastclimb:
            max-predkosc: 0.20
            ticki: 4
          nofall:
            min-upadek: 4.0
            max-falldistance: 3.0
          strafe:
            max-przyspieszenie: 0.20
            ticki: 3
          scaffold:
            min-blokow: 4
            okno-ms: 1600
        """;
}
