package pl.bellhub.ac.check;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import pl.bellhub.ac.Vexorac;

/**
 * Bezpiecznik regul "tego zwykla gra nie potrafi". Gdyby jakis launcher albo wersja gry robily cos inaczej niz
 * zakladamy, regula lapalaby nagle wielu roznych graczy naraz. Wtedy sama sie wylacza i pisze o tym w konsoli,
 * zamiast blokowac pol serwera. Jeden czy dwoch cheaterow nie jest w stanie jej wylaczyc.
 */
final class Zaufanie {
    private static final long OKNO = 600000L;

    private static final class Stan {
        long od;
        final Set<UUID> dobrzy = new HashSet<UUID>(), zlapani = new HashSet<UUID>();
        boolean wylaczona;
    }

    private final Vexorac plugin;
    private final Map<String, Stan> stany = new HashMap<String, Stan>();

    Zaufanie(Vexorac plugin) { this.plugin = plugin; }

    private Stan stan(String regula) {
        Stan s = this.stany.computeIfAbsent(regula, k -> new Stan());
        long teraz = System.currentTimeMillis();
        if (teraz - s.od > OKNO) {
            s.od = teraz;
            s.dobrzy.clear();
            s.zlapani.clear();
            s.wylaczona = false;
        }
        return s;
    }

    void dobrze(String regula, UUID kto) { this.stan(regula).dobrzy.add(kto); }

    /** @return czy regule mozna zastosowac */
    boolean zle(String regula, UUID kto) {
        Stan s = this.stan(regula);
        s.zlapani.add(kto);
        if (!s.wylaczona && s.zlapani.size() >= 4 && s.zlapani.size() * 2 >= Math.max(1, s.dobrzy.size())) {
            s.wylaczona = true;
            this.plugin.getLogger().warning("Vexorac: regula \"" + regula + "\" lapie " + s.zlapani.size()
                    + " roznych graczy naraz, wiec na 10 minut ja wylaczam (to nie wyglada na cheaty). Wyslij ten komunikat autorowi pluginu.");
        }
        return !s.wylaczona;
    }
}
