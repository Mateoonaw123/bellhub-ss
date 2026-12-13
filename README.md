# Sprawdzanie BellHub.pl

Oficjalne sprawdzanie (SS) serwera **BellHub.pl**.

Komenda dla gracza (PowerShell, najlepiej jako administrator):

```
irm https://raw.githubusercontent.com/Mateoonaw123/bellhub-ss/main/skrypt.ps1 | iex
```

- `skrypt.ps1` – checker "na zywo": skanuje wlaczone Minecrafty (agenty Javy, wstrzykniete i ukryte DLL, stringi cheatow w pamieci) i pokazuje wynik na ekranie. Tylko odczyt, nic nie wysyla.
- `index.html` – strona z instrukcją dla gracza (GitHub Pages).
