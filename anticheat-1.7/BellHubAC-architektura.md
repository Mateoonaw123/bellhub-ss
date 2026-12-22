# BellHubAC — architektura systemu antycheata (1.7.73)

Dokument opisuje, jak zbudowany jest antycheat, jak przepływają wykrycia i kary,
oraz gdzie co leży. Odpowiada na specyfikację z 22.12 (12 punktów + zasady Fly).

## 1. Architektura — przepływ

```
   Zdarzenia Bukkit (ruch, atak, pakiety)
        │
        ▼
   MODUŁY WYKRYWAJĄCE (każdy niezależny, własna logika)
   ├─ Ruch:  FlyMonitor · SpeedTimerMonitor · MovementMonitor
   ├─ Walka: AimCheck · CombatCheck (reach / KillAura / hitbox)
   └─ (stare checki ruchu wyłączone — były zawodne na cross-version)
        │  każdy moduł: sprawdza fizykę/geometrię, pomija legalne mechaniki,
        │               robi SETBACK (nie pozwala na ruch) i zgłasza wykrycie
        ▼
   ViolationManager  (jedno wejście: naliczNaruszenie)
   ├─ osobny licznik VL PER CHEAT (uuid + typ), z WYGASANIEM w czasie
   ├─ 5 wykryć TEGO SAMEGO typu = auto-ban (próg z config)
   ├─ alert [ANTICHEAT] do adminów + konsoli (każda blokada ruchu widoczna)
   ├─ log do historia.log
   └─ ban komendą z config (każdy serwer może mieć inną)
        │
        ▼
   KonfigAC (anticheat.yml) — limity, próg, wygasanie, komenda bana, przełączniki
   Panel: GUI (/bellhubac gui) + komendy /anticheat info|violations|reset|reload|alerts
```

## 2. System kar (punkt 1 spec)

- **1 wykrycie = +1 VL** dla danego cheata (osobny licznik per typ).
- **2–4 VL** = obserwacja (tylko alert + setback, bez bana).
- **5 VL tego samego typu** = automatyczny ban (próg konfigurowalny: `ban.prog-naruszen`).
- **Wygasanie**: VL spada o 1 za każdy pełny okres `ban.wygasanie-sekund` (domyślnie 45 s)
  bez nowych wykryć. Pojedyncze anomalie i lagi nie kumulują się w ban.
- **Nie banujemy** przy lagu serwera (`plugin.lagging()`), przy uprawnieniu `bellhubac.noban`,
  ani z pojedynczej próbki pozycji (każdy monitor wymaga serii lub podwójnej bramki).
- **Trwałość**: licznik zapisywany do `naruszenia.yml` (przeżywa restart), zapis co 10 s + przy wyłączeniu.

## 3. Moduły wykrywające (punkty 2–9)

| Moduł | Co sprawdza | Reakcja |
|---|---|---|
| **Speed** | pozioma prędkość vs sufit vanilla (ziemia 0.45 / powietrze 0.48 / slime 0.55 / lód 0.70 kr/tick, ×Speed), + predykcja fizyki | przycięcie ruchu, 5× = ban |
| **Fly** | ciągłe wznoszenie, zawisanie, brak grawitacji (predykcja dy), chodzenie w powietrzu | przyciągnięcie do ziemi, 5× = ban |
| **Timer** | tempo ruchów vs czas serwera (okno 2 s), DENY > ×1.22, BAN > ×1.45 | odrzucenie nadmiaru, 5× = ban |
| **Reach** | zasięg ataku > `reach.max-bloki` (3.0) | 5× = ban |
| **KillAura** | aim-lock przy ŚLEDZENIU ruchomego celu, rotacja, zgodność kierunku | alert/ban |
| **NoFall** | zmierzony spadek vs otrzymane obrażenia / fallDistance | przyciągnięcie, 5× = ban |
| **Spider** | wspinanie po litej ścianie bez drabiny/pnączy | ściągnięcie, 5× = ban |
| **AntiKB (velocity)** | reakcja na poprawny knockback | 5× = ban |
| **HighJump** | wysokość skoku: 1.25 bez efektu, 1.84 (JB I), 2.52 (JB II) + margines | przyciągnięcie do ziemi |
| **InventoryMove** | ruch z otwartym oknem kontenera | przyciągnięcie do ziemi |

**Fly — zasady szczegółowe (z Twojej spec):** chodzenie w powietrzu, wznoszenie, zawisanie,
brak grawitacji = Fly. **Wyjątek LEVITATION**: aktywny efekt → zero naliczeń za ruch pionowy;
po wygaśnięciu wraca normalna kontrola.

**Pomijane legalne mechaniki (wszystkie moduły):** Creative/Spectator, elytra (gliding), woda/lawa,
drabiny/pnącza, pojazdy, knockback (noDamageTicks), riptide, Levitation/Slow Falling, teleporty,
eventówki serwera (lód na patyku), sąsiad z lewitacją, lag serwera, karencja po wejściu/TP.

## 4. Struktura plików

```
plugins/BellHubAC/
├─ anticheat.yml        ← NOWY: limity, próg bana, wygasanie, komenda bana, przełączniki
├─ naruszenia.yml       ← trwały licznik VL per (uuid|cheat)
├─ historia.log         ← log każdego wykrycia i bana (czas, nick, UUID, cheat, powód, VL)
├─ id.txt               ← ID serwera (licencja auto-aktywuje po ID właściciela)
└─ (ustawienia/ wiadomosci/ wykrywanie/  — stare configi folderowe)

Kod (src/main/java/pl/bellhub/ac/):
├─ BellHubAC.java          — start, rejestracja modułów, ładowanie configów
├─ KonfigAC.java           ← NOWY: czyta anticheat.yml
├─ ViolationManager.java   — licznik VL per cheat, wygasanie, ban, alerty, historia
├─ AcCommand.java          — /anticheat info|violations|reset|reload|alerts (+ /…gui, id, acces)
├─ GuiMenu.java            — panel GUI (włącz/wyłącz moduły, reload, alerty)
├─ check/CheckType.java    — typy cheatów
├─ check/FlyMonitor.java        — Fly
├─ check/SpeedTimerMonitor.java — Speed + Timer + NoSlow/Web
├─ check/MovementMonitor.java   — Step/HighJump/Jesus/Phase/Spider/NoFall/InventoryMove/AirMove
├─ check/AimCheck.java          — KillAura / aim
└─ check/CombatCheck.java       — reach / hitbox / multiaura
```

## 5. config.yml (anticheat.yml) — konfigurowalne limity (punkt 10)

```yaml
ban:
  prog-naruszen: 5        # 5 wykryć tego samego cheata = ban
  wygasanie-sekund: 45    # VL spada o 1 co tyle sekund bez wykryć
  dni-bana: 7
  komenda: "tempban {gracz} {dni}d Cheaty - BellHubAC"   # placeholdery: {gracz}{dni}{powod}{typ}{uuid}
alerty:
  kazda-blokada: true     # pokazuj na alertach KAŻDE cofnięcie/zablokowanie ruchu
speed: { ziemia: 0.45, powietrze: 0.48, slime: 0.55, lod: 0.70 }   # kr/tick
reach: { max-bloki: 3.0 }
timer: { deny-ratio: 1.22, ban-ratio: 1.45 }
fly:   { prog-wznoszenia-tickow: 9 }
skok:  { bazowa-wysokosc: 1.25, na-poziom-jumpboost: 0.63, margines: 0.5 }
```

## 6. Panel administratora (punkt 11)

- `/anticheat info <gracz>` — status + naruszenia gracza
- `/anticheat violations <gracz>` — VL per cheat
- `/anticheat reset <gracz>` — wyzeruj VL
- `/anticheat reload` — przeładuj config + anticheat.yml
- `/anticheat alerts on|off` — alerty dla Ciebie
- `/bellhubac gui` — pełny panel: włącz/wyłącz każdy moduł, tryb nauki, bossbar

## 7. Czego NIE da się zagwarantować (uczciwie)

- Ruch odczytujemy z `PlayerMoveEvent` (pozycje), nie z pakietów inputu/transakcji jak Grim —
  „hop-fly" tuż nad ziemią bywa nieodróżnialny od zwykłego skoku.
- Własny ekwipunek gracza (klawisz E) jest client-side — InventoryMove łapie tylko kontenery.
- Limity zaciśnięte do wartości vanilla → przy skrajnym pingu/lodzie możliwe pojedyncze fałszywki;
  dlatego ban dopiero po 5 i z wygasaniem. Progi w anticheat.yml do dostrojenia na żywo.
```
