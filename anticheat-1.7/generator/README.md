# Generator licencji BellHubAC (dla wlasciciela)

Program z okienkiem (Swing). Przy pierwszym uruchomieniu tworzy wlasna pare kluczy RSA:
- `klucz-prywatny-BellHubAC.key` - TAJNY, zostaje na komputerze wlasciciela.
- `klucz-publiczny-BellHubAC.txt` - publiczny, trafia do pluginu (klasa Guard i Licencja).

Program NIE zawiera zadnego klucza - klucze powstaja lokalnie u wlasciciela.
Aby plugin akceptowal licencje z tego generatora, w pluginie musi byc wbudowany
TEN klucz publiczny (rebuild Guard.PUB i Licencja.PUB).

Uruchomienie: `java -jar GeneratorLicencji.jar` (albo plik .bat).
