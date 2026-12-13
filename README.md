# Sprawdzanie BellHub.pl

Oficjalne sprawdzanie (SS) serwera **BellHub.pl**.

Komenda dla gracza (PowerShell, najlepiej jako administrator):

```
irm https://raw.githubusercontent.com/Mateoonaw123/bellhub-ss/main/skrypt.ps1 | iex
```

- `skrypt.ps1` – checker: tylko odczytuje informacje z systemu i zapisuje raport `.txt` na Pulpicie. Nic nie usuwa i nic nie wysyła.
- `index.html` – strona z instrukcją dla gracza (GitHub Pages).
