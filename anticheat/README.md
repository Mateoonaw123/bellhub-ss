# BellHubAC – antycheat PvP dla BellHub

Plugin do serwera **Purpur / Paper 1.21.4** (Java 21).

## Jak wrzucić na serwer
1. Wyłącz serwer.
2. Wrzuć plik `BellHubAC-1.2.0.jar` do folderu `plugins/`.
3. Włącz serwer. Plugin sam stworzy `plugins/BellHubAC/config.yml`.
4. Sprawdź w konsoli: `plugins` – BellHubAC powinien być na zielono.

## Komendy
| Komenda | Co robi |
|---|---|
| `/ac alerts` | włącza / wyłącza Ci alerty |
| `/ac info <nick>` | punkty, ping, CPS gracza |
| `/ac reset <nick>` | zeruje punkty gracza |
| `/ac reload` | przeładowuje config |
| `/ac debug` | pokazuje analizę Twoich uderzeń (do testów) |

## Uprawnienia
- `bellhubac.alerts` – widzi alerty (domyślnie OP)
- `bellhubac.admin` – komendy info / reset / reload (domyślnie OP)
- `bellhubac.bypass` – antycheat ignoruje gracza

## Co wykrywa
Reach, KillAura (hitbox + kilka celów naraz), AutoClicker (CPS i zbyt równe klikanie),
Speed, Fly (wysoki skok, wznoszenie, szybowanie, wiszenie), NoFall, AntiKB (velocity),
Elytra „komar” (za szybkie fajerwerki i za szybki lot), NoSlow (pajęczyny, jedzenie refów/koxów – cofa gracza).

Każde wykrycie daje punkty (VL). Alert widzą admini, wszystko trafia do
`plugins/BellHubAC/violations.log`, a po przekroczeniu progu wykonuje się komenda z configu
(zwykłe wykrycia tylko blokują akcje; ban 7 dni tylko za 5 rażących wykryć w 2 minuty). Punkty same spadają z czasem.

## Budowanie ze źródeł
```
cd anticheat
gradle build
```
Gotowy plik: `build/libs/BellHubAC-1.2.0.jar`.
