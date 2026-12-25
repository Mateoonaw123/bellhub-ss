package pl.bellhub.ac;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

/** Kto wylaczyl sobie alerty na czacie albo bossbar. Trzymane w pliku, zeby wybor zostal po restarcie serwera. */
public final class WyborAdminow {
    private final Vexorac plugin;
    private final File plik;
    private final Map<UUID, Boolean> bossbar = new HashMap<UUID, Boolean>();
    private int nr, zapisany;       // dwa szybkie klikniecia: starszy zapis nie moze przykryc nowszego

    WyborAdminow(Vexorac plugin) {
        this.plugin = plugin;
        this.plik = new File(plugin.getDataFolder(), "wybor-adminow.yml");
        if (!this.plik.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(this.plik);
        for (String s : y.getStringList("bez-alertow")) dodaj(s, id -> plugin.violations().alertsDisabled.add(id));
        for (String s : y.getStringList("bossbar-wlaczony")) dodaj(s, id -> this.bossbar.put(id, true));
        for (String s : y.getStringList("bossbar-wylaczony")) dodaj(s, id -> this.bossbar.put(id, false));
    }

    private static void dodaj(String s, java.util.function.Consumer<UUID> co) {
        try { co.accept(UUID.fromString(s.trim())); } catch (IllegalArgumentException zlyWpis) {}
    }

    /** Pokazuje albo chowa pasek zgodnie z ostatnim wyborem gracza. */
    void wejscie(Player p) {
        Boolean b = this.bossbar.get(p.getUniqueId());
        if (b != null) this.plugin.bossBar().toggle(p, b ? "on" : "off");
    }

    /** wlacz = null przelacza na odwrot. Zwraca, czy alerty sa teraz wlaczone. */
    boolean alerty(Player p, Boolean wlacz) {
        UUID id = p.getUniqueId();
        boolean on = wlacz != null ? wlacz : this.plugin.violations().alertsDisabled.contains(id);
        if (on) this.plugin.violations().alertsDisabled.remove(id);
        else this.plugin.violations().alertsDisabled.add(id);
        this.zapisz();
        return on;
    }

    /** wlacz = null przelacza na odwrot. Zwraca, czy pasek jest teraz widoczny. */
    boolean bossbar(Player p, Boolean wlacz) {
        boolean widac = this.plugin.bossBar().toggle(p, wlacz == null ? null : wlacz ? "on" : "off");
        this.bossbar.put(p.getUniqueId(), wlacz != null ? wlacz : widac);
        this.zapisz();
        return widac;
    }

    private void zapisz() {
        YamlConfiguration y = new YamlConfiguration();
        List<String> bez = new ArrayList<String>(), on = new ArrayList<String>(), off = new ArrayList<String>();
        for (UUID id : this.plugin.violations().alertsDisabled) bez.add(id.toString());
        for (Map.Entry<UUID, Boolean> e : this.bossbar.entrySet()) (e.getValue() ? on : off).add(e.getKey().toString());
        y.options().setHeader(List.of("Kto wyłączył sobie alerty (/ac alerts) i bossbar (/ac bossbar). Plik zmienia się sam."));
        y.set("bez-alertow", bez);
        y.set("bossbar-wlaczony", on);
        y.set("bossbar-wylaczony", off);
        String tresc = y.saveToString();
        int numer = ++this.nr;
        Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
            synchronized (this.plik) {
                if (numer < this.zapisany) return;
                this.zapisany = numer;
                try {
                    Pliki.zapisz(this.plik.toPath(), tresc);
                } catch (IOException e) {
                    this.plugin.getLogger().warning("Nie mogę zapisać " + this.plik.getName() + ": " + e.getMessage());
                }
            }
        });
    }
}
