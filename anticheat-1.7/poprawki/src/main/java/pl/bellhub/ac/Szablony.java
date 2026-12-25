package pl.bellhub.ac;

/** Domyslne tresci plikow konfiguracji (anticheat.yml, wykrywanie/checki.yml, mozg.yml). */
final class Szablony {
    private Szablony() {}

    /** Wersja ukladu plikow mozg.yml i checki.yml. Starszy plik jest przenoszony do nowego ukladu (kopia w folderze kopie/). */
    static final int WERSJA = 14;

    static final String ANTICHEAT = """
        # Vexorac - ustawienia ogólne.
        # To samo jest w pliku mozg.yml. Zmieniaj tam, gdzie Ci wygodniej, i wpisz /ac reload.
        # Zostaje to, co zmieniłeś OSTATNIO, a drugi plik sam się dopasuje.

        nazwa: Vexorac            # tak antycheat podpisuje się w alertach, w panelu i na bossbarze

        ban:
          prog-naruszen: 5        # tyle wykryć TEGO SAMEGO cheata = automatyczny ban
          wygasanie-sekund: 45    # po tylu sekundach spokoju spada 1 wykrycie
          dni-bana: 7             # 0 = na zawsze
          # możesz wstawić: {gracz} nick, {dni} liczba dni, {powod} co robił, {typ} nazwa cheata, {uuid}
          komenda: "tempban {gracz} {dni}d Cheaty - Vexorac"
          unban-komenda: "pardon {gracz}"

        alerty:
          kazda-blokada: true     # true = widać KAŻDE cofnięcie i każdą blokadę, false = tylko to, co liczy się do bana

        # --- DISCORD (webhook) ---
        # Na Discordzie wejdź w ustawienia kanału, potem Integracje, Webhooki, Nowy webhook i Kopiuj link. Wklej go niżej.
        discord:
          webhook-url: ""         # puste = nic nie wysyłamy
          wejscia: true           # kto wszedł: nick, launcher, wersja gry, ping
          wykrycia: true          # co antycheat wykrył
          bany: true              # automatyczne bany
          od-ilu-naruszen: 1      # 1 = wysyłaj każde wykrycie, 2 = dopiero od drugiego (mniej spamu)
        """;

    static final String CHECKI = """
        # ######################################################################
        # #              WYKRYWANIE - wszystkie checki w JEDNYM pliku          #
        # ######################################################################
        # Te same progi są w mozg.yml. Zmieniaj tam, gdzie Ci wygodniej, i wpisz /ac reload.
        # Zostaje to, co zmieniłeś OSTATNIO, a drugi plik sam się dopasuje.
        #
        # KAŻDY check może mieć:
        #   wlaczony: true/false                    (to samo co przycisk w /ac gui)
        #   ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: "" }
        #        (czego nie wpiszesz, bierze się z sekcji ban: w mozg.yml)
        #   wiadomosc-alertu: "&c{gracz} &7{powod} &8({check} {x}/{prog}, {ping} ms)"
        #   punishments: { 3: "warn {gracz} Uważaj" }     (komenda przy tylu wykryciach)
        # banowac: false = blokuje i pokazuje na alertach, ale nigdy nie banuje.
        # Do wiadomości możesz wstawić: {gracz} {check} {powod} {ping} {x} {prog} {typ} {uuid}. Kolory kodem & (np. &c).
        # Do komend możesz wstawić: {gracz} {dni} {powod} {typ} {vl} {prog} {uuid}.

        wersja-configu: 14

        checki:
          # ----------------------------- WALKA -----------------------------
          reach:
            wlaczony: true
            max-bloki: 3.01             # z ilu kratek można uderzyć gracza
            ban: { banowac: true }
          hitbox:                       # tolerancje hitboxów są w mozg.yml (sekcja hitbox)
            wlaczony: true
            ban: { banowac: true }
          multiaura:
            wlaczony: true
            cele-naraz: 2               # tylu różnych graczy uderzonych w jednej chwili = cheat
            ban: { banowac: true }
          elytra:                       # AntyKomar
            wlaczony: true
            ban: { banowac: true }
          autoclicker:
            wlaczony: false
            ban: { banowac: true }
          velocity:                     # AntiKB: ignoruje odrzut
            wlaczony: true
            min-odrzut: 0.25            # odrzut słabszy niż tyle (w górę, kr/tick) nie jest sprawdzany; zwykły cios = 0.36
            ile-musi-przyjac: 0.35      # jaka część odrzutu gracz musi przyjąć (0.35 = 35%); więcej = ostrzej
            po-ilu-odrzutach: 4         # po tylu zignorowanych odrzutach alert
            oddaj-od: 2                 # od tylu zignorowanych odrzutów serwer sam odpycha gracza (0 = nigdy)
            czas-na-reakcje-ms: 450     # tyle czasu od chwili, gdy odrzut dotarł do gracza
            ban: { banowac: false }
          wallhit:                      # bije przez ścianę albo przez pajęczynę
            wlaczony: true
            ciosy-przez-pajeczyne: 2    # każdy cios przez pajęczynę jest blokowany od razu, a od tylu w ciągu minuty liczy się wykrycie (0 = nie sprawdza)
            ban: { banowac: false }
          multitask:                    # bije w trakcie jedzenia albo z otwartą skrzynią
            wlaczony: true
            ban: { banowac: false }
          weaponswap:                   # automatyczna zmiana broni do ciosu
            wlaczony: true
            ban: { banowac: true }
          crystal:
            wlaczony: true
            zapas-zasiegu: 0.15         # o ile kratek dalej niż normalnie można zniszczyć kryształ
            ban: { banowac: true }
          anchor:
            wlaczony: true
            ban: { banowac: true }
          aimlock:                      # Aura: celownik skacze na cel i wraca
            wlaczony: true
            ile-skokow: 3               # tyle skoków celownika na cel i z powrotem w 10 s = cheat
            blokada-ciosow-sekund: 3.0  # na tyle zabiera ciosy po wykryciu
            ciosy-z-przelaczanym-sprintem: 2  # tyle razy wyłączył i włączył sprint w chwili ciosu = cheat (starsze wersje gry; nowe od razu)
            kroki-w-inna-strone: 8      # tyle z 16 ostatnich kroków nie pasuje do kierunku patrzenia = cichy celownik aury
            pewnosc-aury: 0.7           # kilka śladów aury naraz: reakcja celownika, rytm ciosów, kamera w skoku, sprint tuż przed ciosem; więcej = trzeba dłuższych dowodów (ludzie: 0)
            pewnosc-kamery: 1.0         # kamera wyrównuje każdy skok i bieg dookoła celu co do ticku; więcej = trzeba dłuższych dowodów (ludzie: najwyżej 0.8)
            max-dryf-celownika: 0.075   # celownik trzymany na ciele z dokładnością do tylu kratek = aura (ludzie: od 0.1 w górę)
            wspolny-licznik: 1          # 1 = AimAssist i TriggerBot złapane drugi raz w ciągu 3 minut liczą się do bana jako KillAura, 0 = każdy osobno
            proste-tory-celownika: 5    # punkty za idealnie prosty ruch celownika po ciele gracza w ciągu minuty; tyle = zabiera ciosy, 2 razy tyle = wykrycie
            ruchy-tylko-w-pionie: 2     # kamera szybko jeździ w górę i w dół, a w bok nie rusza się ani o krok myszy; tyle takich ruchów w ciągu minuty = wykrycie, pojedynczy nic nie znaczy
            dowod-wyliczonego-punktu: 14.0 # celownik trafia co do kroku myszy w punkt wyliczony na ciele gracza, już przed pierwszym ciosem (najlepsi ludzie do 8.5); mniej = szybciej łapie
            ban: { banowac: true }
          aim:                          # aim assist: celownik prowadzony przez program
            wlaczony: true
            max-blad-stopni: 0.35       # celownik trzymany na graczu dokładniej niż tyle = cheat (ludzie: od 0.6 w górę)
            pewnosc: 9.0                # więcej = trzeba mocniejszych dowodów (ludzie: najwyżej 7.1)
            dowod-bez-ciosow: 14.0      # ktoś tylko chodzi, a kamera co do kroku myszy sama idzie za graczem (ludzie: do 8.5); mniej = szybciej łapie
            blokada-ciosow-sekund: 4.0  # na tyle zabiera ciosy za pierwszym razem
            kolejna-blokada-sekund: 15.0  # a na tyle, gdy powtórzy w ciągu 3 minut (potem 2x i 3x dłużej)
            ban: { banowac: false }
          triggerbot:                   # gracz celuje sam, a program klika, gdy celownik najedzie na przeciwnika
            wlaczony: true
            pewnosc: 10.0               # więcej = trzeba dłuższych dowodów (ludzie: najwyżej ok. 6); 10 to zwykle od kilkunastu sekund do minuty walki
            blokada-ciosow-sekund: 5.0  # na tyle zabiera ciosy za pierwszym razem
            kolejna-blokada-sekund: 20.0  # a na tyle, gdy powtórzy w ciągu 3 minut (potem 2x i 3x dłużej)
            ban: { banowac: false }
          criticals:                    # krytyki bez skoku
            wlaczony: true
            ban: { banowac: true }
          autototem:
            wlaczony: true
            min-reakcja-ms: 90          # nowy totem szybciej niż ping + tyle po pęknięciu = cheat (człowiek: ok. 150)
            klikniecia-naraz: 2         # tyle kliknięć w jednej chwili = cheat
            ban: { banowac: true }
          autoarmor:
            wlaczony: true
            klikniecia-naraz: 3         # tyle kliknięć w jednej chwili = cheat
            ban: { banowac: true }
          # ------------------------------ RUCH ------------------------------
          fly:
            wlaczony: true
            max-wzniesienie-krat: 1.5   # najwyżej tyle nad ziemię zwykłym skokiem (skok = 1.25)
            na-poziom-jumpboost: 0.75   # +tyle za każdy poziom Jump Boost
            prog-wznoszenia-tickow: 9   # po tylu tickach latania alert i cofnięcie (20 = 1 sekunda)
            czas-lotu-sekund: 2.0       # tyle ciągłego latania = ban od razu
            elytra-dokladnosc: 0.35     # ElytraFly: im mniej, tym szybciej łapie lot na elytrze niezgodny z grą (najmniej 0.2)
            ban: { banowac: true }
          airwalk:
            wlaczony: true
            ban: { banowac: true }
          speed:
            wlaczony: true
            ziemia: 0.32                # poniżej tej prędkości (kratki na tick) nigdy nie ma alertu
            powietrze: 0.36
            lod: 0.45
            nadmiar: 0.35               # o ile kratek w sumie gracz może wyprzedzić to, na co pozwala gra
            woda: 0.15                  # to samo, gdy płynie (mniej = ostrzej)
            ban: { banowac: true }
          timer:
            wlaczony: true
            deny-ratio: 1.05            # od takiego przyspieszenia gry nadmiarowe ruchy są cofane
            ban-ratio: 1.20             # od takiego każde cofnięcie liczy się do bana
            ban: { banowac: true }
          highjump:                     # wysokość skoku liczona z fizyki gry, bez progu do ustawiania
            wlaczony: true
            ban: { banowac: true }
          step:
            wlaczony: true
            max-wysokosc: 0.70          # na tyle można wejść bez skoku (gra pozwala na 0.6)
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
            max-predkosc: 0.20          # po drabinie w górę (gra: 0.12)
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
          inventorymove:                # biega z otwartą skrzynią
            wlaczony: true
            ban: { banowac: true }
          webbypass:                    # szybko w pajęczynie
            wlaczony: true
            max-predkosc: 0.13          # szybciej (kr/tick) w pajęczynie = cheat; Speed jest doliczany
            ban: { banowac: true }
          noslow:                       # biegnie, jedząc, pijąc albo trzymając tarczę czy łuk
            wlaczony: true
            nadmiar: 0.15               # ile kratek ponad to, co pozwala gra (mniej = ostrzej)
            ban: { banowac: true }
          blink:                        # zatrzymuje swoje pakiety i oddaje je naraz
            wlaczony: true
            max-ruchow-naraz: 16        # tyle zatrzymanych ruchów może przyjść naraz (po zwykłym zacięciu gry: do 13)
            ban: { banowac: true }
          # ------------------------------ BLOKI -----------------------------
          scaffold:
            wlaczony: true
            min-blokow: 4
            okno-ms: 1600
            zapas-zasiegu: 0.12         # o ile kratek dalej niż normalnie można postawić blok
            max-chybienie: 0.08         # o ile kratki celownik może mijać klikane miejsce
            blokada-stawiania-sekund: 3.0  # na tyle zabiera stawianie bloków (także AutoTrap, AutoWeb i SelfTrap)
            ban: { banowac: true }
          autotrap:                     # obudowuje innego gracza blokami
            wlaczony: true
            ban: { banowac: true }
          autoweb:                      # zarzuca graczy pajęczynami
            wlaczony: true
            ban: { banowac: true }
          selftrap:                     # obudowuje się sam (SelfTrap, Surround)
            wlaczony: true
            ban: { banowac: true }
          speedmine:                    # kopie szybciej, niż pozwala narzędzie
            wlaczony: true
            min-czas-kopania: 0.92      # blok skopany w mniej niż tyle normalnego czasu = cheat (0.92 = 92%)
            ban: { banowac: true }
          nuker:
            wlaczony: true
            bloki-naraz: 2              # tyle bloków kopanych w jednej chwili = cheat
            zapas-zasiegu: 0.15         # o ile kratek dalej niż normalnie można kopać
            ban: { banowac: true }
          fastplace:
            wlaczony: true
            ban: { banowac: false }
          airplace:
            wlaczony: true
            ban: { banowac: false }
          ghosthand:                    # otwiera skrzynie przez ścianę
            wlaczony: true
            ban: { banowac: true }
          cheststealer:                 # program opróżnia skrzynie za gracza
            wlaczony: true
            przedmioty-naraz: 3         # tyle przedmiotów zabranych w jednej chwili = cheat (zamyka skrzynie)
            przedmioty-na-sekunde: 15   # szybciej nie da się zabierać, nadmiar zostaje w skrzyni
            min-reakcja-ms: 100         # pierwszy przedmiot zabrany szybciej po otwarciu (plus ping) = cheat
            ban: { banowac: false }
          fastuse:
            wlaczony: true
            rzuty-na-sekunde: 16        # butelki, śnieżki i mikstury: kto rzuca szybciej, przez 2 sekundy nie rzuci nic
            ban: { banowac: true }
          # ------------------ ZASADY GRY (jak w GrimAC, od 1.7.114) ------------------
          # Zwykła gra nigdy tak nie robi. Wszystko jest blokowane i pokazywane, a bany są na początek wyłączone:
          # gdy zobaczysz, że łapie tylko cheaterów, ustaw banowac: true (albo prawy klik w /ac gui).
          packetorder:                  # bije albo stawia bloki już po wysłaniu ruchu (aura i scaffold "post")
            wlaczony: true
            po-ilu-razach: 2            # za pierwszym razem tylko blokuje, a od tylu razy w minucie liczy jako wykrycie
            ban: { banowac: false }
          noswing:                      # uderza bez machnięcia ręką
            wlaczony: true
            po-ilu-razach: 2
            ban: { banowac: false }
          sprint:                       # sprint do tyłu, na boki albo na głodniaka (OmniSprint)
            wlaczony: true
            ticki: 8                    # po tylu tickach takiego biegu (20 = 1 sekunda)
            ban: { banowac: false }
          boatfly:                      # łódka, która lata albo wisi w powietrzu
            wlaczony: true
            unoszenie-krat: 0.35        # ile kratek łódka może unieść się ponad to, co pozwala gra (mniej = ostrzej)
            zakaz-wsiadania-sekund: 10  # po wykryciu gracz wypada z łódki i przez tyle sekund nie wsiądzie do żadnej (za każdym następnym razem dłużej)
            zapas-predkosci: 1.1        # o ile szybciej niż w grze może jechać łódka albo wierzchowiec (1.1 = 10%)
            ban: { banowac: false }
          badpackets:                   # pakiety, których zwykła gra nigdy nie wysyła
            wlaczony: true
            po-ilu-razach: 2
            ban: { banowac: false }
          packetspam:                   # próby zawieszenia serwera i zalewanie go pakietami
            wlaczony: true
            ban: { banowac: false }
          spammer:                      # program pisze za gracza na czacie i w prywatnych wiadomościach
            wlaczony: true
            powtorki: 3                 # ta sama (albo prawie ta sama) wiadomość tyle razy w podanym czasie nie przejdzie; krótkie jak "gg" dwa razy tyle
            powtorki-okno-sekund: 60
            wiadomosci-na-10-sekund: 6  # szybciej piszącym zatrzymuje nadmiar
            rowny-odstep: 6             # tyle wiadomości równo co tyle samo czasu = pisze program (0 = nie sprawdza)
            bez-otwierania-czatu: 3     # tyle wiadomości wysłanych w trakcie rozglądania się (z otwartym czatem się nie da) = pisze program (0 = nie sprawdza)
            wyciszenie-sekund: 30       # na tyle wycisza po wykryciu programu, za każdym następnym razem dłużej
            ban: { banowac: false }
        """;

    static final String MOZG = """
        # ######################################################################
        # #                         MÓZG OPERACJI                              #
        # #     Tu jest WSZYSTKO, co antycheat wie o ruchu, walce i blokach     #
        # ######################################################################
        # Zmień wartość, zapisz plik i wpisz /ac reload. Nie trzeba restartować serwera.
        # Progi są też w wykrywanie/checki.yml. Zostaje to, co zmieniłeś OSTATNIO.
        #
        # =============== CO GRACZ MOŻE ROBIĆ (gra bez cheatów) ================
        # 1 kratka/s = 0.05 kratki na tick (20 ticków = 1 sekunda).
        #   chód .................... 0.216 kr/tick  (4.3 kratki/s)
        #   sprint .................. 0.281 kr/tick  (5.6 kratki/s)
        #   sprint + skoki .......... 0.356 kr/tick  (7.1 kratki/s, chwilowo 0.61 w ticku wybicia)
        #   sprint + skoki po lodzie  do ok. 0.8 kr/tick
        #   Speed I / II ............ +20% / +40%
        #   wysokość skoku .......... 1.25 kratki (Jump Boost I 1.84, II 2.52)
        #   wejście bez skoku ....... 0.6 kratki
        #   drabina w górę .......... 0.12 kr/tick
        #   spadanie ................ każdy tick szybciej o 0.08, najwyżej 3.92 kr/tick
        #   zasięg uderzenia ........ 3.0 kratki
        #   pajęczyna ............... 0.02-0.05 kr/tick
        #
        # Silnik ruchu liczy te granice z fizyki gry w każdym ticku: uwzględnia odrzut, wybuchy,
        # slime, lód, efekty, drabiny i ping. Poniżej ustawiasz tylko, ile luzu dostaje gracz.

        wersja-configu: 14

        # --- NAZWA W ALERTACH I NA BOSSBARZE ---
        nazwa: Vexorac

        # --- BAN (dla checków, które nie mają własnego ustawienia) ---
        ban:
          prog-naruszen: 5          # tyle wykryć TEGO SAMEGO cheata = ban
          wygasanie-sekund: 45      # po tylu sekundach spokoju spada 1 wykrycie
          dni-bana: 7               # 0 = na zawsze
          # {gracz} {dni} {powod} {typ} {uuid}. Gdy serwer nie zna tej komendy albo nie wyrzuci
          # nią gracza w 3 sekundy, antycheat sam da zwykłego bana serwera.
          komenda: "tempban {gracz} {dni}d Cheaty - Vexorac"
          unban-komenda: "pardon {gracz}"

        # --- ALERTY ---
        alerty:
          kazda-blokada: true       # true = widać KAŻDE cofnięcie i każdą blokadę, false = tylko to, co liczy się do bana
          throttle-blokady-ms: 0    # 0 = pokazuj wszystkie, 500 = najwyżej 2 na sekundę od jednego gracza

        # --- DISCORD (webhook) ---
        # Na Discordzie wejdź w ustawienia kanału, potem Integracje, Webhooki, Nowy webhook i Kopiuj link. Wklej go niżej.
        # Wejście pokazuje nick, launcher (nazwę, którą podaje gra), wersję gry i ping.
        # Uwaga: nazwę launchera podaje sam klient, więc cheat może ją zmienić. To podpowiedź, a nie dowód.
        discord:
          webhook-url: ""         # puste = nic nie wysyłamy
          wejscia: true
          wykrycia: true
          bany: true
          od-ilu-naruszen: 1      # 1 = każde wykrycie, 2 = dopiero od drugiego (mniej spamu)

        # --- ZAMROŻENIE (kto zbliża się do bana, ten przez chwilę stoi w miejscu) ---
        kara:
          zamrozenie: true
          zamrozenie-ms: 2000       # na ile milisekund po wykryciu (2000 = 2 sekundy)
          zamrozenie-od-vl: 2       # od którego wykrycia (ban jest zwykle przy 5)

        # --- SAMOUCZENIE (uczy się zwykłego biegania na TYM serwerze i może tylko zaostrzyć Speed) ---
        nauka:
          wlaczona: true
          margines: 1.12
          min-probek: 3000

        # --- GRACZE Z LAGIEM I WYSOKIM PINGIEM ---
        # Gdy komuś tnie internet, jego ruchy przychodzą naraz i wyglądają inaczej niż zwykle. Takiemu graczowi antycheat
        # dalej blokuje każde złe zagranie i pokazuje je na alertach, ale wolniej liczy je do bana. Checki, które patrzą
        # tylko na szybkość, są wtedy pomijane, a źle trafiony cios (Reach, KillAura) nie liczy się wcale.
        lag:
          lagodniej: true
          od-pingu: 250             # od takiego pingu gracz jest traktowany łagodniej
          od-zaciecia-ms: 400       # albo gdy łącze zacięło się na tyle w ostatnich 3 sekundach
          co-ktore-liczyc: 3        # w lagu tylko co trzecie wykrycie liczy się do bana (1 = każde, 0 = żadne)

        # --- HITBOXY ---
        hitbox:
          tolerancja-gracz: 0.04    # o ile kratki można chybić GRACZA (mniej = ostrzej)
          tolerancja-ogolna: 0.2    # moby i reszta

        # --- NAZWY CHECKÓW W ALERTACH ---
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
          spammer: Spammer

        # --- PROGI CHECKÓW ---
        # Do każdego checka możesz dopisać (tak samo jak w wykrywanie/checki.yml):
        #   wlaczony: true/false
        #   ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: "" }
        #   wiadomosc-alertu: "&c{gracz} &7{powod} &8({x}/{prog})"
        #   punishments: { 3: "warn {gracz} Reach", 5: "tempban {gracz} 7d Reach" }
        checki:
          reach:
            max-bloki: 3.01             # z ILU kratek gracz może uderzyć gracza (powyżej = cios zablokowany)
          fly:
            max-wzniesienie-krat: 1.5   # najwyżej tyle nad ziemię zwykłym skokiem
            na-poziom-jumpboost: 0.75   # +tyle za każdy poziom Jump Boost
            prog-wznoszenia-tickow: 9   # po tylu tickach latania alert i cofnięcie
            czas-lotu-sekund: 2.0       # tyle ciągłego latania = ban od razu
            elytra-dokladnosc: 0.35     # ElytraFly: im mniej, tym szybciej łapie lot na elytrze niezgodny z grą (najmniej 0.2)
          speed:
            ziemia: 0.32                # poniżej tej prędkości nigdy nie ma alertu
            powietrze: 0.36
            lod: 0.45
            nadmiar: 0.35               # o ile kratek w sumie można wyprzedzić to, na co pozwala gra
            woda: 0.15                  # to samo, gdy płynie (mniej = ostrzej)
          timer:
            deny-ratio: 1.05            # od takiego przyspieszenia nadmiarowe ruchy są cofane
            ban-ratio: 1.20             # od takiego każde cofnięcie liczy się do bana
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
            zapas-zasiegu: 0.12         # o ile kratek dalej niż normalnie można postawić blok
            max-chybienie: 0.08         # o ile kratki celownik może mijać klikane miejsce
            blokada-stawiania-sekund: 3.0  # na tyle zabiera stawianie bloków (także AutoTrap, AutoWeb i SelfTrap)
          multiaura:
            cele-naraz: 2               # tylu różnych graczy uderzonych w jednej chwili = cheat
          velocity:
            min-odrzut: 0.25            # odrzut słabszy niż tyle (w górę, kr/tick) nie jest sprawdzany; zwykły cios = 0.36
            ile-musi-przyjac: 0.35      # jaka część odrzutu gracz musi przyjąć (0.35 = 35%); więcej = ostrzej
            po-ilu-odrzutach: 4         # po tylu zignorowanych odrzutach alert
            oddaj-od: 2                 # od tylu zignorowanych odrzutów serwer sam odpycha gracza (0 = nigdy)
            czas-na-reakcje-ms: 450     # tyle czasu od chwili, gdy odrzut dotarł do gracza
          wallhit:
            ciosy-przez-pajeczyne: 2    # każdy cios przez pajęczynę jest blokowany od razu, a od tylu w ciągu minuty liczy się wykrycie (0 = nie sprawdza)
          crystal:
            zapas-zasiegu: 0.15         # o ile kratek dalej niż normalnie można zniszczyć kryształ
          aimlock:
            ile-skokow: 3               # tyle skoków celownika na cel i z powrotem w 10 s = cheat
            blokada-ciosow-sekund: 3.0  # na tyle zabiera ciosy po wykryciu
            ciosy-z-przelaczanym-sprintem: 2  # tyle razy wyłączył i włączył sprint w chwili ciosu = cheat (starsze wersje gry; nowe od razu)
            kroki-w-inna-strone: 8      # tyle z 16 ostatnich kroków nie pasuje do kierunku patrzenia = cichy celownik aury
            pewnosc-aury: 0.7           # kilka śladów aury naraz: reakcja celownika, rytm ciosów, kamera w skoku, sprint tuż przed ciosem; więcej = trzeba dłuższych dowodów (ludzie: 0)
            pewnosc-kamery: 1.0         # kamera wyrównuje każdy skok i bieg dookoła celu co do ticku; więcej = trzeba dłuższych dowodów (ludzie: najwyżej 0.8)
            max-dryf-celownika: 0.075   # celownik trzymany na ciele z dokładnością do tylu kratek = aura (ludzie: od 0.1 w górę)
            wspolny-licznik: 1          # 1 = AimAssist i TriggerBot złapane drugi raz w ciągu 3 minut liczą się do bana jako KillAura, 0 = każdy osobno
            proste-tory-celownika: 5    # punkty za idealnie prosty ruch celownika po ciele gracza w ciągu minuty; tyle = zabiera ciosy, 2 razy tyle = wykrycie
            ruchy-tylko-w-pionie: 2     # kamera szybko jeździ w górę i w dół, a w bok nie rusza się ani o krok myszy; tyle takich ruchów w ciągu minuty = wykrycie, pojedynczy nic nie znaczy
            dowod-wyliczonego-punktu: 14.0 # celownik trafia co do kroku myszy w punkt wyliczony na ciele gracza, już przed pierwszym ciosem (najlepsi ludzie do 8.5); mniej = szybciej łapie
          aim:
            max-blad-stopni: 0.35       # celownik trzymany na graczu dokładniej niż tyle = cheat (ludzie: od 0.6 w górę)
            pewnosc: 9.0                # więcej = trzeba mocniejszych dowodów (ludzie: najwyżej 7.1)
            dowod-bez-ciosow: 14.0      # ktoś tylko chodzi, a kamera co do kroku myszy sama idzie za graczem (ludzie: do 8.5); mniej = szybciej łapie
            blokada-ciosow-sekund: 4.0  # na tyle zabiera ciosy za pierwszym razem
            kolejna-blokada-sekund: 15.0  # a na tyle, gdy powtórzy w ciągu 3 minut (potem 2x i 3x dłużej)
          triggerbot:
            pewnosc: 10.0               # więcej = trzeba dłuższych dowodów (ludzie: najwyżej ok. 6); 10 to zwykle od kilkunastu sekund do minuty walki
            blokada-ciosow-sekund: 5.0  # na tyle zabiera ciosy za pierwszym razem
            kolejna-blokada-sekund: 20.0  # a na tyle, gdy powtórzy w ciągu 3 minut (potem 2x i 3x dłużej)
          autototem:
            min-reakcja-ms: 90          # nowy totem szybciej niż ping + tyle po pęknięciu = cheat (człowiek: ok. 150)
            klikniecia-naraz: 2         # tyle kliknięć w jednej chwili = cheat
          cheststealer:
            przedmioty-naraz: 3         # tyle przedmiotów zabranych w jednej chwili = cheat (zamyka skrzynie)
            przedmioty-na-sekunde: 15   # szybciej nie da się zabierać, nadmiar zostaje w skrzyni
            min-reakcja-ms: 100         # pierwszy przedmiot zabrany szybciej po otwarciu (plus ping) = cheat
          autoarmor:
            klikniecia-naraz: 3         # tyle kliknięć w jednej chwili = cheat
          webbypass:
            max-predkosc: 0.13          # szybciej (kr/tick) w pajęczynie = cheat; Speed jest doliczany
          noslow:                       # biegnie, jedząc, pijąc albo trzymając tarczę czy łuk
            nadmiar: 0.15               # ile kratek ponad to, co pozwala gra (mniej = ostrzej)
          blink:
            max-ruchow-naraz: 16        # tyle zatrzymanych ruchów może przyjść naraz (po zwykłym zacięciu gry: do 13)
          speedmine:
            min-czas-kopania: 0.92      # blok skopany w mniej niż tyle normalnego czasu = cheat (0.92 = 92%)
          nuker:
            bloki-naraz: 2              # tyle bloków kopanych w jednej chwili = cheat
            zapas-zasiegu: 0.15         # o ile kratek dalej niż normalnie można kopać
          fastuse:
            rzuty-na-sekunde: 16        # butelki, śnieżki i mikstury: kto rzuca szybciej, przez 2 sekundy nie rzuci nic
          packetorder:                  # bije albo stawia bloki już po wysłaniu ruchu
            po-ilu-razach: 2            # za pierwszym razem tylko blokuje, a od tylu razy w minucie liczy jako wykrycie
          noswing:                      # uderza bez machnięcia ręką
            po-ilu-razach: 2
          sprint:                       # sprint do tyłu, na boki albo na głodniaka
            ticki: 8                    # po tylu tickach takiego biegu (20 = 1 sekunda)
          boatfly:
            unoszenie-krat: 0.35        # ile kratek łódka może unieść się ponad to, co pozwala gra (mniej = ostrzej)
            zakaz-wsiadania-sekund: 10  # po wykryciu gracz wypada z łódki i przez tyle sekund nie wsiądzie do żadnej
            zapas-predkosci: 1.1        # o ile szybciej niż w grze może jechać łódka albo wierzchowiec (1.1 = 10%)
          badpackets:                   # pakiety, których zwykła gra nigdy nie wysyła
            po-ilu-razach: 2
          spammer:                      # program pisze za gracza na czacie i w prywatnych wiadomościach
            powtorki: 3                 # ta sama (albo prawie ta sama) wiadomość tyle razy w podanym czasie nie przejdzie; krótkie jak "gg" dwa razy tyle
            powtorki-okno-sekund: 60
            wiadomosci-na-10-sekund: 6  # szybciej piszącym zatrzymuje nadmiar
            rowny-odstep: 6             # tyle wiadomości równo co tyle samo czasu = pisze program (0 = nie sprawdza)
            bez-otwierania-czatu: 3     # tyle wiadomości wysłanych w trakcie rozglądania się (z otwartym czatem się nie da) = pisze program (0 = nie sprawdza)
            wyciszenie-sekund: 30       # na tyle wycisza po wykryciu programu, za każdym następnym razem dłużej
        """;
}
