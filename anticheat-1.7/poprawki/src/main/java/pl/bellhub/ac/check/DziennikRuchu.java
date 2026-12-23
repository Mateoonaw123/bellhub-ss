package pl.bellhub.ac.check;

import java.io.BufferedWriter;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.entity.Player;
import pl.bellhub.ac.BellHubAC;

/** Zapis kazdego ticku ruchu do plugins/BellHubAC/flytest-NICK.csv (tylko przy /ac flydebug NICK). */
final class DziennikRuchu {
    private static final long MAX = 5L * 1024L * 1024L;
    private final BellHubAC plugin;
    private final Map<UUID, BufferedWriter> pliki = new HashMap<UUID, BufferedWriter>();
    private final Map<UUID, Integer> linie = new HashMap<UUID, Integer>();

    DziennikRuchu(BellHubAC plugin) { this.plugin = plugin; }

    void zapisz(Player p, String linia) {
        try {
            BufferedWriter w = this.pliki.get(p.getUniqueId());
            if (w == null) {
                File f = new File(this.plugin.getDataFolder(), "flytest-" + p.getName().replaceAll("[^A-Za-z0-9_.]", "_") + ".csv");
                if (f.length() > MAX) Files.delete(f.toPath());
                boolean nowy = !f.exists();
                w = Files.newBufferedWriter(f.toPath(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                if (nowy) w.write("czasMs;klientNaZiemi;naZiemi;srodowisko;y;dy;poziomo;granicaY;antyG;nadmiar;timer;odrzutMs;odrzuty;pominiete\n");
                this.pliki.put(p.getUniqueId(), w);
            }
            w.write(linia);
            w.write('\n');
            int n = this.linie.merge(p.getUniqueId(), 1, Integer::sum);
            if (n % 40 == 0) w.flush();
        } catch (Exception ignore) {}
    }

    void zamknij(Player p) {
        this.linie.remove(p.getUniqueId());
        BufferedWriter w = this.pliki.remove(p.getUniqueId());
        if (w != null) try { w.close(); } catch (Exception ignore) {}
    }
}
