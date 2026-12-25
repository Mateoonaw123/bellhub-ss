package pl.bellhub.ac.check;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import pl.bellhub.ac.Vexorac;

/** Uruchamia checki oparte na kolejnosci pakietow (Bloki, Rece, Ciosy, Zasady) i raz na tick odbiera to, co nie ma zdarzenia Bukkita. */
public final class Straz {
    private final Vexorac plugin;
    private final Zaufanie zaufanie;
    private final Bloki bloki;
    private final Ciosy ciosy;
    private final Zasady zasady;
    private final Rece rece;
    private final Lodki lodki;
    private final Czat czat;

    public Straz(Vexorac plugin) {
        this.plugin = plugin;
        this.zaufanie = new Zaufanie(plugin);
        this.zasady = new Zasady(plugin, this.zaufanie);
        this.bloki = new Bloki(plugin, this.zaufanie, this.zasady);
        this.ciosy = new Ciosy(plugin, this.zaufanie, this.zasady);
        Bukkit.getPluginManager().registerEvents(this.zasady, plugin);
        try { Bukkit.getPluginManager().registerEvents(new Sciana(plugin), plugin); } catch (Throwable ignore) { /* serwer bez tego zdarzenia */ }
        Bukkit.getPluginManager().registerEvents(this.bloki, plugin);
        this.rece = new Rece(plugin, this.zaufanie);
        Bukkit.getPluginManager().registerEvents(this.rece, plugin);
        Bukkit.getPluginManager().registerEvents(this.rece.skrzynie, plugin);
        Bukkit.getPluginManager().registerEvents(this.ciosy, plugin);
        this.lodki = new Lodki(plugin);
        Bukkit.getPluginManager().registerEvents(this.lodki, plugin);
        this.czat = new Czat(plugin);
        Bukkit.getPluginManager().registerEvents(this.czat, plugin);
    }

    /** Gracz zaczyna od zera, jakby dopiero wszedl na serwer: koniec zebranych dowodow i blokad. */
    public void zapomnij(java.util.UUID id) {
        this.bloki.zapomnij(id);
        this.ciosy.zapomnij(id);
        this.zasady.zapomnij(id);
        this.rece.zapomnij(id);
        this.rece.skrzynie.zapomnij(id);
        this.lodki.zapomnij(id);
        this.czat.zapomnij(id);
        Player p = org.bukkit.Bukkit.getPlayer(id);
        Pakiety.Strumien str = p == null ? null : this.plugin.pakiety().strumien(p);
        if (str != null) str.celownikOdNowa();
    }

    public void tick(Player p) {
        this.bloki.tick(p);
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        if (str == null) return;
        str.paczka = this.plugin.konfigAC().blinkPaczka;
        int nadmiar = str.nadmiarTickow();
        if (nadmiar > 0 && !this.plugin.lagging() && !p.isInsideVehicle()) this.plugin.ruch().nadmiarTickow(p, nadmiar);
        str.zapomnijStare(System.currentTimeMillis());
        this.plugin.ruch().dopilnujUpadku(p);
        this.lodki.tick(p, str);
        this.zasady.tick(p, str);
        for (Pakiety.Akcja a; (a = str.wez(Pakiety.Typ.POWROT)) != null; ) {
            if (a.zrodlo.typ == Pakiety.Typ.ATAK) this.ciosy.powrot(p, a);
            else this.bloki.powrot(p, a);
        }
        this.plugin.nagrania().tick(p, str);
        this.ciosy.krok(p, str);
        this.ciosy.celownik(p, str);
        GameMode g = p.getGameMode();
        boolean wolny = g == GameMode.CREATIVE || g == GameMode.SPECTATOR || Vexorac.bypass(p) || p.isDead();
        for (Pakiety.Akcja a; (a = str.wez(Pakiety.Typ.WIELORUCH)) != null; ) {
            if (wolny || p.isInsideVehicle() || !this.zaufanie.zle("kilka-ruchow", p.getUniqueId())) continue;
            this.plugin.ruch().cofnijZa(p, CheckType.TIMER, "wysyła " + pl.bellhub.ac.Slowa.ile(a.ile, "ruch", "ruchy", "ruchów") + " w jednym ticku", true, Double.NaN, 0.0, 0.0);
        }
        for (Pakiety.Akcja a; (a = str.wez(Pakiety.Typ.BLINK)) != null; ) {
            if (wolny || p.isInsideVehicle()) continue;
            this.plugin.ruch().cofnijZa(p, CheckType.BLINK, "zniknął na " + String.format(java.util.Locale.US, "%.1f", a.ile / 20.0) + " s, a potem przeskoczył (zatrzymał swoje pakiety)",
                    true, a.px, a.py, a.pz);
        }
    }
}
