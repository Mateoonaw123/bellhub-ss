# Podpis / ochrona plików BellHubAC (1.8.0)

Plugin przy starcie sprawdza podpis RSA wszystkich plików w jarze (klasa `Guard`).
Jeśli ktoś zmieni cokolwiek w środku (klasy, config, wiadomości), podpis się nie zgadza
i plugin **nie wystartuje**.

## Klucz
- `pub.der` – klucz publiczny (jest wbudowany w `Guard.java`, można go rozdawać).
- **Klucz prywatny (`priv.der`) ma TYLKO właściciel** – NIE wrzucać do repo ani nikomu.
  Kto ma klucz prywatny, może podpisać własną (zmienioną) wersję.

## Jak podpisać nowy build
1. Zbuduj jar (bez podpisu).
2. `javac -d out -cp <klasy> SignTool.java`
3. `java -cp out:<klasy> pl.bellhub.ac.SignTool priv.der wejscie.jar wyjscie.jar`
   -> dodaje wpis `META-INF/bellhub.sig`.

## Sprawdzenie
`java -cp out:<klasy> pl.bellhub.ac.VerifyTool wyjscie.jar`
-> "OK (podpis zgodny)" albo "ZABLOKOWANY".
