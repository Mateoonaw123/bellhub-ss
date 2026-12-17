# BellHubAC 1.7.x

Wersja 1.7.5 przyszla od Mateusza jako gotowy jar, bez zrodel.
1.7.6+ = jar 1.7.5 z podmienionymi klasami (zrodla w poprawki/, zdekompilowane CFR i poprawione):
ViolationManager, AimCheck, CombatExtraCheck, FlyCheck, NoSlowCheck.
Budowanie poprawek: w poprawki/ wloz lib/orig.jar (1.7.5) i `gradle compileJava`, potem podmien klasy w jarze.
