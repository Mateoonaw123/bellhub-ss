# 1.7.13 = 1.7.12 Mateusza + licencja

Mateusz przyslal swoj jar 1.7.12 (nowsza linia: zmieniony ViolationManager, PlayerData,
CheatCheck, InventoryCheck, MovementCheck, PacketCheck, Zegar; nowe klasy Kary, RuchWOknie).
Zrodel 1.7.12 nie mam - tylko ten jar.

Do 1.7.13 dolozono TYLKO licencje (bez ruszania jego logiki):
- dodane klasy Guard.class, Licencja.class (zrodla w ../poprawki),
- podmienione BellHubAC.class i AcCommand.class (licencja + /ac id + /ac acces),
  skompilowane PRZECIW temu jarowi 1.7.12 (wiec linkuja z jego API),
- cala reszta (ViolationManager, Kary, RuchWOknie, checki) = jego 1.7.12 bez zmian,
- podpisane kluczem integralnosci (Guard.PUB moj), Licencja.PUB = klucz Mateusza.
