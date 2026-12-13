# Sprawdzanie BellHub.pl

Oficjalne sprawdzanie (SS) serwera **BellHub.pl**.

Komenda dla gracza (PowerShell, najlepiej jako administrator):

```
irm https://raw.githubusercontent.com/Mateoonaw123/bellhub-ss/main/skrypt.ps1 | iex
```

- `skrypt.ps1` – checker v2: pamiec (javaw, explorer, DPS, PcaSvc), USN Journal, BAM, Prefetch, zawartosc plikow .jar, slady czyszczenia. Tylko odczyt, raport `.txt` z podsumowaniem MOCNE/SLABE na Pulpicie.
- `index.html` – strona z instrukcją dla gracza (GitHub Pages).
