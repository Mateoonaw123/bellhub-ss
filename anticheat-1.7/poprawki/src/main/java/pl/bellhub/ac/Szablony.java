package pl.bellhub.ac;

/** Domyslne tresci plikow konfiguracji (anticheat.yml, wykrywanie/checki.yml, mozg.yml). */
final class Szablony {
    private Szablony() {}

    /** Wersja ukladu plikow mozg.yml i checki.yml. Starszy plik jest przenoszony do nowego ukladu (kopia w folderze kopie/). */
    static final int WERSJA = 10;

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

        wersja-configu: 10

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
            cele-naraz: 2               # tylu roznych graczy uderzonych w jednej chwili = cheat
            ban: { banowac: true }
          elytra:                       # AntyKomar
            wlaczony: true
            ban: { banowac: true }
          autoclicker:
            wlaczony: false
            ban: { banowac: true }
          velocity:                     # AntiKB: ignoruje odrzut
            wlaczony: true
            min-odrzut: 0.25            # odrzut slabszy niz tyle (w gore, kr/tick) nie jest sprawdzany; zwykly cios = 0.36
            ile-musi-przyjac: 0.35      # jaka czesc odrzutu gracz musi przyjac (0.35 = 35%); wiecej = ostrzej
            po-ilu-odrzutach: 4         # po tylu zignorowanych odrzutach alert
            oddaj-od: 2                 # od tylu zignorowanych odrzutow serwer sam odpycha gracza (0 = nigdy)
            czas-na-reakcje-ms: 450     # tyle czasu od chwili, gdy odrzut dotarl do gracza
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
            zapas-zasiegu: 0.15         # o ile kratek dalej niz normalnie mozna zniszczyc krysztal
            ban: { banowac: true }
          anchor:
            wlaczony: true
            ban: { banowac: true }
          aimlock:                      # Aura: celownik skacze na cel i wraca
            wlaczony: true
            ile-skokow: 3               # tyle skokow celownika na cel i z powrotem w 10 s = cheat
            blokada-ciosow-sekund: 3.0  # na tyle zabiera ciosy po wykryciu
            ciosy-z-przelaczanym-sprintem: 2  # tyle razy wylaczyl i wlaczyl sprint w chwili ciosu = cheat (starsze wersje gry; nowe od razu)
            kroki-w-inna-strone: 8      # tyle z 16 ostatnich krokow nie pasuje do kierunku patrzenia = cichy celownik aury
            max-dryf-celownika: 0.075   # celownik trzymany na ciele z dokladnoscia do tylu kratek = aura (ludzie: od 0.1 w gore)
            proste-tory-celownika: 5    # punkty za idealnie prosty ruch celownika po ciele gracza w ciagu minuty; tyle = zabiera ciosy, 2 razy tyle = wykrycie
            ban: { banowac: true }
          aim:                          # aim assist: celownik prowadzony przez program
            wlaczony: true
            max-blad-stopni: 0.35       # celownik trzymany na graczu dokladniej niz tyle = cheat (ludzie: od 0.6 w gore)
            pewnosc: 9.0                # wiecej = trzeba mocniejszych dowodow (ludzie: najwyzej 7.1)
            blokada-ciosow-sekund: 4.0  # na tyle zabiera ciosy za pierwszym razem
            kolejna-blokada-sekund: 15.0  # a na tyle, gdy powtorzy w ciagu 2 minut
            ban: { banowac: false }
          triggerbot:                   # gracz celuje sam, a program klika, gdy celownik najedzie na przeciwnika
            wlaczony: true
            pewnosc: 10.0               # wiecej = trzeba dluzszych dowodow (ludzie: najwyzej ok. 6); 10 to zwykle ok. minuta walki
            blokada-ciosow-sekund: 5.0  # na tyle zabiera ciosy za pierwszym razem
            kolejna-blokada-sekund: 20.0  # a na tyle, gdy powtorzy w ciagu 2 minut
            ban: { banowac: false }
          criticals:                    # krytyki bez skoku
            wlaczony: true
            ban: { banowac: true }
          autototem:
            wlaczony: true
            min-reakcja-ms: 90          # nowy totem szybciej niz ping + tyle po peknieciu = cheat (czlowiek: ok. 150)
            klikniecia-naraz: 2         # tyle klikniec w jednej chwili = cheat
            ban: { banowac: true }
          autoarmor:
            wlaczony: true
            klikniecia-naraz: 3         # tyle klikniec w jednej chwili = cheat
            ban: { banowac: true }
          # ------------------------------ RUCH ------------------------------
          fly:
            wlaczony: true
            max-wzniesienie-krat: 1.5   # najwyzej tyle nad ziemie zwyklym skokiem (skok = 1.25)
            na-poziom-jumpboost: 0.75   # +tyle za kazdy poziom Jump Boost
            prog-wznoszenia-tickow: 9   # po tylu tickach latania alert i cofniecie (20 = 1 sekunda)
            czas-lotu-sekund: 2.0       # tyle ciaglego latania = ban od razu
            elytra-dokladnosc: 0.35     # ElytraFly: im mniej, tym szybciej lapie lot na elytrze niezgodny z gra (najmniej 0.2)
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
            woda: 0.15                  # to samo, gdy plynie (mniej = ostrzej)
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
            nadmiar: 0.10               # ile kratek ponad to, co pozwala gra w powietrzu (mniej = ostrzej)
            ban: { banowac: true }
          inventorymove:                # biega z otwarta skrzynia
            wlaczony: true
            ban: { banowac: true }
          webbypass:                    # szybko w pajeczynie
            wlaczony: true
            max-predkosc: 0.13          # szybciej (kr/tick) w pajeczynie = cheat; Speed jest doliczany
            ban: { banowac: true }
          noslow:                       # biegnie, jedzac, pijac albo trzymajac tarcze czy luk
            wlaczony: true
            nadmiar: 0.15               # ile kratek ponad to, co pozwala gra (mniej = ostrzej)
            ban: { banowac: true }
          blink:                        # zatrzymuje swoje pakiety i oddaje je naraz
            wlaczony: true
            max-ruchow-naraz: 16        # tyle zatrzymanych ruchow moze przyjsc naraz (po zwyklym zacieciu gry: do 13)
            ban: { banowac: true }
          # ------------------------------ BLOKI -----------------------------
          scaffold:
            wlaczony: true
            min-blokow: 4
            okno-ms: 1600
            zapas-zasiegu: 0.12         # o ile kratek dalej niz normalnie mozna postawic blok
            max-chybienie: 0.08         # o ile kratki celownik moze mijac klikane miejsce
            blokada-stawiania-sekund: 3.0  # na tyle zabiera stawianie blokow (takze AutoTrap, AutoWeb i SelfTrap)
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
            min-czas-kopania: 0.92      # blok skopany w mniej niz tyle normalnego czasu = cheat (0.92 = 92%)
            ban: { banowac: true }
          nuker:
            wlaczony: true
            bloki-naraz: 2              # tyle blokow kopanych w jednej chwili = cheat
            zapas-zasiegu: 0.15         # o ile kratek dalej niz normalnie mozna kopac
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
          cheststealer:                 # program oproznia skrzynie za gracza
            wlaczony: true
            przedmioty-naraz: 3         # tyle przedmiotow zabranych w jednej chwili = cheat (zamyka skrzynie)
            przedmioty-na-sekunde: 15   # szybciej nie da sie zabierac, nadmiar zostaje w skrzyni
            min-reakcja-ms: 100         # pierwszy przedmiot zabrany szybciej po otwarciu (plus ping) = cheat
            ban: { banowac: false }
          fastuse:
            wlaczony: true
            rzuty-na-sekunde: 16        # butelki, sniezki i mikstury: kto rzuca szybciej, przez 2 sekundy nie rzuci nic
            ban: { banowac: true }
          # ------------------ ZASADY GRY (jak w GrimAC, od 1.7.114) ------------------
          # Zwykla gra nigdy tak nie robi. Wszystko jest blokowane i pokazywane, a bany sa na poczatek wylaczone:
          # gdy zobaczysz, ze lapie tylko cheaterow, ustaw banowac: true (albo prawy klik w /ac gui).
          packetorder:                  # bije albo stawia bloki juz po wyslaniu ruchu (aura i scaffold "post")
            wlaczony: true
            po-ilu-razach: 2            # za pierwszym razem tylko blokuje, a od tylu razy w minucie liczy jako wykrycie
            ban: { banowac: false }
          noswing:                      # uderza bez machniecia reka
            wlaczony: true
            po-ilu-razach: 2
            ban: { banowac: false }
          sprint:                       # sprint do tylu, na boki albo na glodniaka (OmniSprint)
            wlaczony: true
            ticki: 8                    # po tylu tickach takiego biegu (20 = 1 sekunda)
            ban: { banowac: false }
          boatfly:                      # lodka, ktora nie spada
            wlaczony: true
            ticki-w-powietrzu: 20       # tyle tickow w powietrzu, zanim sprawdzi, czy spada
            zapas-predkosci: 1.1        # o ile szybciej niz w grze moze jechac lodka albo wierzchowiec (1.1 = 10%)
            ban: { banowac: false }
          badpackets:                   # pakiety, ktorych zwykla gra nigdy nie wysyla
            wlaczony: true
            po-ilu-razach: 2
            ban: { banowac: false }
          packetspam:                   # proby zawieszenia serwera i zalewanie go pakietami
            wlaczony: true
            ban: { banowac: false }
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

        wersja-configu: 10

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

        # --- GRACZE Z LAGIEM I WYSOKIM PINGIEM ---
        # Komu tnie lacze, temu pakiety przychodza naraz i to samo zagranie wyglada inaczej. Takiemu graczowi antycheat
        # dalej blokuje kazde zle zagranie i pokazuje je na alertach, ale wolniej liczy je do bana. Checki, ktore patrza
        # tylko na szybkosc, sa wtedy pomijane, a zle trafiony cios (Reach, KillAura) nie liczy sie wcale.
        lag:
          lagodniej: true
          od-pingu: 250             # od takiego pingu gracz jest traktowany lagodniej
          od-zaciecia-ms: 400       # albo gdy lacze zacielo sie na tyle w ostatnich 3 sekundach
          co-ktore-liczyc: 3        # w lagu tylko co trzecie wykrycie liczy sie do bana (1 = kazde, 0 = zadne)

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
          triggerbot: TriggerBot
          criticals: Criticals
          autototem: AutoTotem
          autoarmor: AutoArmor
          fly: Fly
          airwalk: AirWalk
          speed: Speed
          timer: Timer
          webbypass: WebBypass
          noslow: NoSlow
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
          packetorder: PacketOrder
          noswing: NoSwing
          sprint: Sprint
          boatfly: BoatFly
          badpackets: BadPackets
          packetspam: Crash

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
            elytra-dokladnosc: 0.35     # ElytraFly: im mniej, tym szybciej lapie lot na elytrze niezgodny z gra (najmniej 0.2)
          speed:
            ziemia: 0.32                # ponizej tej predkosci nigdy nie ma alertu
            powietrze: 0.36
            lod: 0.45
            nadmiar: 0.35               # o ile kratek w sumie mozna wyprzedzic to, na co pozwala gra
            woda: 0.15                  # to samo, gdy plynie (mniej = ostrzej)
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
            nadmiar: 0.10               # ile kratek ponad to, co pozwala gra w powietrzu (mniej = ostrzej)
          scaffold:
            min-blokow: 4
            okno-ms: 1600
            zapas-zasiegu: 0.12         # o ile kratek dalej niz normalnie mozna postawic blok
            max-chybienie: 0.08         # o ile kratki celownik moze mijac klikane miejsce
            blokada-stawiania-sekund: 3.0  # na tyle zabiera stawianie blokow (takze AutoTrap, AutoWeb i SelfTrap)
          multiaura:
            cele-naraz: 2               # tylu roznych graczy uderzonych w jednej chwili = cheat
          velocity:
            min-odrzut: 0.25            # odrzut slabszy niz tyle (w gore, kr/tick) nie jest sprawdzany; zwykly cios = 0.36
            ile-musi-przyjac: 0.35      # jaka czesc odrzutu gracz musi przyjac (0.35 = 35%); wiecej = ostrzej
            po-ilu-odrzutach: 4         # po tylu zignorowanych odrzutach alert
            oddaj-od: 2                 # od tylu zignorowanych odrzutow serwer sam odpycha gracza (0 = nigdy)
            czas-na-reakcje-ms: 450     # tyle czasu od chwili, gdy odrzut dotarl do gracza
          crystal:
            zapas-zasiegu: 0.15         # o ile kratek dalej niz normalnie mozna zniszczyc krysztal
          aimlock:
            ile-skokow: 3               # tyle skokow celownika na cel i z powrotem w 10 s = cheat
            blokada-ciosow-sekund: 3.0  # na tyle zabiera ciosy po wykryciu
            ciosy-z-przelaczanym-sprintem: 2  # tyle razy wylaczyl i wlaczyl sprint w chwili ciosu = cheat (starsze wersje gry; nowe od razu)
            kroki-w-inna-strone: 8      # tyle z 16 ostatnich krokow nie pasuje do kierunku patrzenia = cichy celownik aury
            max-dryf-celownika: 0.075   # celownik trzymany na ciele z dokladnoscia do tylu kratek = aura (ludzie: od 0.1 w gore)
            proste-tory-celownika: 5    # punkty za idealnie prosty ruch celownika po ciele gracza w ciagu minuty; tyle = zabiera ciosy, 2 razy tyle = wykrycie
          aim:
            max-blad-stopni: 0.35       # celownik trzymany na graczu dokladniej niz tyle = cheat (ludzie: od 0.6 w gore)
            pewnosc: 9.0                # wiecej = trzeba mocniejszych dowodow (ludzie: najwyzej 7.1)
            blokada-ciosow-sekund: 4.0  # na tyle zabiera ciosy za pierwszym razem
            kolejna-blokada-sekund: 15.0  # a na tyle, gdy powtorzy w ciagu 2 minut
          triggerbot:
            pewnosc: 10.0               # wiecej = trzeba dluzszych dowodow (ludzie: najwyzej ok. 6); 10 to zwykle ok. minuta walki
            blokada-ciosow-sekund: 5.0  # na tyle zabiera ciosy za pierwszym razem
            kolejna-blokada-sekund: 20.0  # a na tyle, gdy powtorzy w ciagu 2 minut
          autototem:
            min-reakcja-ms: 90          # nowy totem szybciej niz ping + tyle po peknieciu = cheat (czlowiek: ok. 150)
            klikniecia-naraz: 2         # tyle klikniec w jednej chwili = cheat
          cheststealer:
            przedmioty-naraz: 3         # tyle przedmiotow zabranych w jednej chwili = cheat (zamyka skrzynie)
            przedmioty-na-sekunde: 15   # szybciej nie da sie zabierac, nadmiar zostaje w skrzyni
            min-reakcja-ms: 100         # pierwszy przedmiot zabrany szybciej po otwarciu (plus ping) = cheat
          autoarmor:
            klikniecia-naraz: 3         # tyle klikniec w jednej chwili = cheat
          webbypass:
            max-predkosc: 0.13          # szybciej (kr/tick) w pajeczynie = cheat; Speed jest doliczany
          noslow:                       # biegnie, jedzac, pijac albo trzymajac tarcze czy luk
            nadmiar: 0.15               # ile kratek ponad to, co pozwala gra (mniej = ostrzej)
          blink:
            max-ruchow-naraz: 16        # tyle zatrzymanych ruchow moze przyjsc naraz (po zwyklym zacieciu gry: do 13)
          speedmine:
            min-czas-kopania: 0.92      # blok skopany w mniej niz tyle normalnego czasu = cheat (0.92 = 92%)
          nuker:
            bloki-naraz: 2              # tyle blokow kopanych w jednej chwili = cheat
            zapas-zasiegu: 0.15         # o ile kratek dalej niz normalnie mozna kopac
          fastuse:
            rzuty-na-sekunde: 16        # butelki, sniezki i mikstury: kto rzuca szybciej, przez 2 sekundy nie rzuci nic
          packetorder:                  # bije albo stawia bloki juz po wyslaniu ruchu
            po-ilu-razach: 2            # za pierwszym razem tylko blokuje, a od tylu razy w minucie liczy jako wykrycie
          noswing:                      # uderza bez machniecia reka
            po-ilu-razach: 2
          sprint:                       # sprint do tylu, na boki albo na glodniaka
            ticki: 8                    # po tylu tickach takiego biegu (20 = 1 sekunda)
          boatfly:
            ticki-w-powietrzu: 20       # tyle tickow w powietrzu, zanim sprawdzi, czy lodka spada
            zapas-predkosci: 1.1        # o ile szybciej niz w grze moze jechac lodka albo wierzchowiec (1.1 = 10%)
          badpackets:                   # pakiety, ktorych zwykla gra nigdy nie wysyla
            po-ilu-razach: 2
        """;
}
