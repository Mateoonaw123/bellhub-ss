# Sprawdzanie BellHub.pl

Oficjalne sprawdzanie (SS) serwera **BellHub.pl**.

Komenda dla gracza (PowerShell, najlepiej jako administrator):

```
irm https://raw.githubusercontent.com/Mateoonaw123/bellhub-ss/main/skrypt.ps1 | iex
```

- `skrypt.ps1` – checker "na zywo": skanuje wlaczone Minecrafty (agenty Javy, wstrzykniete i ukryte DLL, stringi cheatow w pamieci) i pokazuje wynik na ekranie. Tylko odczyt, nic nie wysyla.
- `index.html` – strona z instrukcją dla gracza (GitHub Pages).

## Narzędzie dla administracji: snapshot i porównanie

`snapshot.ps1` – robi zdjęcie stanu procesu Minecrafta (DLL z hashami i podpisami, wątki z adresem startu, mapa pamięci, trafienia sygnatur z checkera, nazwy klas Javy w pamięci) i porównuje dwa takie zdjęcia. Służy do szukania nowych sygnatur: snapshot czystej gry, inject cheata na komputerze testowym, drugi snapshot, porównanie. Tylko odczyt.

```
irm https://raw.githubusercontent.com/Mateoonaw123/bellhub-ss/main/snapshot.ps1 | iex
```

Pliki lądują w folderze `BellHub-Snapshoty` na pulpicie (`snapshot-przed-*.json`, `snapshot-po-*.json`, `raport-porownanie-*.txt`, `nowe-klasy-*.txt`). Dodatkowe sygnatury do testów można wpisać do `BellHub-Snapshoty\sygnatury.txt` (ten sam format co w checkerze).
