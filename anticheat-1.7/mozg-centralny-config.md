# Vexorac (BellHubAC) — mozg.yml jako centralny config (wersja 1.7.98)

Od 1.7.98 `plugins/BellHubAC/mozg.yml` jest **nadrzędnym** źródłem konfiguracji.
Co ustawisz w `mozg.yml`, wygrywa z plikami `wykrywanie/*.yml` i z `anticheat.yml`.
Czego w `mozg.yml` nie ma — bierze się z tamtych plików (fallback). `/ac reload`
przeładowuje bezpiecznie (błędy YAML są łapane, plugin się nie wywala).

## (a) Klasy i metody, które zmieniłem

**`KonfigAC.java`**
- Nowe mapy + metody:
  - `nazwyFallback` + `nazwaFor(CheckType)` / `nazwaBezpieczna(CheckType)` — nazwa checka nigdy pusta/"Unknown" (mozg → `nazwaAlert()` → klucz).
  - `punishmenty` (TreeMap VL→komenda) + `punishmentFor(CheckType, vl)` — komenda przy dokładnym poziomie naruszeń.
- Nowa metoda `nadpiszZMozgu(ConfigurationSection, klucz)` — nakłada z `mozg.yml → checki.<klucz>`:
  `wlaczony`, wszystkie progi danego checka, sekcję `ban:`, `wiadomosc-alertu`, `punishments:`.
- `wczytaj()`: po wczytaniu `wykrywanie/*.yml` i reach/hitbox z mozg, dodatkowo czyta z `mozg.yml`:
  `nazwa`, globalne `ban:`, `alerty.kazda-blokada`, `nazwy:` (fallback nazw), `checki:` (per-check overrides).
  Mapy `nazwyFallback` i `punishmenty` czyszczone na starcie wczytywania (reload cofa usunięte nadpisania).
- `MOZG_YML` (domyślna treść) przepisany na realny config: sekcje `reach/hitbox/nazwa/ban/alerty/nazwy/checki`.

**`ViolationManager.java`**
- `alertSpec(...)`: nazwa checka z `kf.nazwaBezpieczna(...)` (fallback), nowe placeholdery `{typ}` `{uuid}` w `wiadomosc-alertu`.
- `naliczNaruszenie(...)`: po alercie wykonuje `punishmentFor(check, VL)` — komendę przypisaną dokładnie temu poziomowi VL (placeholdery `{gracz} {dni} {powod} {typ} {vl} {prog} {uuid}`). Ban po progu działa jak dotąd.

**`FlyMonitor.java`** — tylko bump stringu debug (v1.7.98).

**Bez zmian (świadomie):** `id.txt`, `licencja.txt`, format tokenu/portu w `panel.yml`, nazwa pluginu, `/ac`, perms `bellhubac.*`, folder `plugins/BellHubAC`.

## (b) Jak działa loader (kolejność)

1. `anticheat.yml` — globalne (nazwa, ban, alerty).
2. `wykrywanie/<check>.yml` — enable + progi + sekcja `ban:` per check.
3. `mozg.yml` — **ostatni = nadrzędny**: reach/hitbox, `nazwa`, globalne `ban:`,
   `nazwy:` (fallback), `checki.<check>` (progi/enable/ban/wiadomosc/punishments).

Tylko klucze, które w `mozg.yml` **istnieją**, coś nadpisują — reszta zostaje z kroków 1–2.
Dlatego możesz prowadzić całą konfigurację z `mozg.yml` albo zostawić część w plikach `wykrywanie/`.

> Uwaga o enable: jeśli odkomentujesz `wlaczony:` w `mozg.yml`, wygrywa on nad przyciskiem w `/ac gui`.
> Jeśli wolisz włączać/wyłączać checki z GUI, zostaw `wlaczony` zakomentowane.

## (c) Przykładowy kompletny mozg.yml

Taki plik generuje się przy pierwszym starcie (jak masz stary — usuń `mozg.yml` i zrób restart):

```yaml
# --- WALKA ---
reach:
  max-bloki: 3.1            # z ilu kratek można hitnąć gracza
hitbox:
  tolerancja-gracz: 0.04    # trafienia w gracza (mniej = ostrzej na hitbox-cheat)
  tolerancja-ogolna: 0.2    # moby / reszta

# --- NAZWA + KARA GLOBALNA (fallback) ---
nazwa: Vexorac
ban:
  prog-naruszen: 5
  wygasanie-sekund: 45
  dni-bana: 7
  komenda: "tempban {gracz} {dni}d Cheaty - Vexorac"   # {gracz} {dni} {powod} {typ} {uuid}
  unban-komenda: "pardon {gracz}"
alerty:
  kazda-blokada: true

# --- FALLBACK NAZW (gdy check nie zna nazwy naruszenia) ---
nazwy:
  reach: Reach
  hitbox: KillAura
  multiaura: KillAura
  elytra: AntyKomar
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
  scaffold: Scaffold

# --- CENTRALNE PROGI PER CHECK ---
# Każdy check może mieć też: ban:, wiadomosc-alertu, punishments: {VL: komenda}
checki:
  reach:
    # wlaczony: true
    max-bloki: 3.1
    # wiadomosc-alertu: "&cReach! {gracz} bije z dystansu ({x}/{prog})"
    # ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: "" }
    # punishments:
    #   3: "warn {gracz} Reach - obserwujemy"
    #   5: "tempban {gracz} 7d Reach - Vexorac"
  speed:
    ziemia: 0.45
    powietrze: 0.62
    slime: 0.55
    lod: 0.70
  fly:
    max-wzniesienie-krat: 1.5
    na-poziom-jumpboost: 0.75
    prog-wznoszenia-tickow: 9
    czas-lotu-sekund: 2.0
  highjump:
    bazowa-wysokosc: 1.25
    na-poziom-jumpboost: 0.63
    margines: 0.5
  timer:
    deny-ratio: 1.22
    ban-ratio: 1.45
  step:        { max-wysokosc: 0.70 }
  spider:      { ticki-przy-scianie: 6 }
  phase:       { ticki-w-bloku: 5 }
  waterwalk:   { ticki-na-wodzie: 7 }
  fastclimb:   { max-predkosc: 0.24, ticki: 4 }
  nofall:      { min-upadek: 4.0, max-falldistance: 3.0 }
  strafe:      { max-przyspieszenie: 0.20, ticki: 3 }
  inventorymove: { max-ruch-blink: 1.25 }
  scaffold:    { min-blokow: 4, okno-ms: 1600 }
  webbypass:   {}   # tylko enable + ban + wiadomosc
  hitbox:      {}
  multiaura:   {}
  elytra:      {}
```

### Placeholdery
- Komendy (`ban.komenda`, `punishments`): `{gracz}` `{player}` `{dni}` `{powod}` `{typ}` `{vl}` `{prog}` `{uuid}`
- Wiadomość alertu (`wiadomosc-alertu`): `{gracz}` `{check}` `{x}` `{prog}` `{typ}` `{uuid}`, kolory kodami `&` (np. `&c`)

### Granica (uczciwie)
"Prędkość na sekundę / bloki na sekundę" liczę wewnętrznie w kr/tick (1 blok/s = 0.05 kr/tick) — podaję to w komentarzach dla przeliczenia. Wymyślony własny klucz (np. `max-blokow-na-sekunde`) nie zadziała, dopóki nie podepnę go do konkretnego checka — ale wszystkie opcje wypisane wyżej są realnie wczytywane i działają.
