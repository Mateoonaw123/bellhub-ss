package pl.bellhub.ac.check;

import org.bukkit.GameMode;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;

/**
 * FastPlace: stawianie blokow szybciej niz pozwala gra (najwyzej 5/s).
 * Scaffold: stawianie bloku na scianie, na ktora gracz w ogole nie patrzy.
 */
public final class BlockCheck implements Listener {

    private final BellHubAC plugin;

    public BlockCheck(BellHubAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) return;
        if (p.hasPermission("bellhubac.bypass")) return;
        PlayerData d = plugin.data(p);
        long now = System.currentTimeMillis();

        // ---- FastPlace
        var fast = plugin.settings().check(CheckType.FASTPLACE);
        if (fast.enabled) {
            d.places.addLast(now);
            while (!d.places.isEmpty() && now - d.places.peekFirst() > 1000) d.places.removeFirst();
            int max = (int) fast.d("max-per-second", 9);
            if (d.places.size() > max) {
                e.setCancelled(true);
                if (now - d.lastPlaceFlag > 1000) {
                    d.lastPlaceFlag = now;
                    plugin.violations().flag(p, d, CheckType.FASTPLACE, d.places.size() + " blokow/s (gra pozwala na 5)");
                }
                return;
            }
        }

        // ---- Scaffold (patrzenie na sciane, o ktora stawiany jest blok)
        var scaffold = plugin.settings().check(CheckType.SCAFFOLD);
        if (!scaffold.enabled || p.getPing() > plugin.settings().maxPing) return;
        Block against = e.getBlockAgainst();
        if (against.equals(e.getBlockPlaced())) return; // np. podmiana trawy/wody
        Vector eye = p.getEyeLocation().toVector();
        Vector dir = p.getEyeLocation().getDirection();
        BoundingBox box = BoundingBox.of(against).expand(scaffold.d("expand", 0.3));
        boolean looking = box.contains(eye) || box.rayTrace(eye, dir, 6.0) != null;
        if (!looking && d.prevPlaceDir != null) {
            // klient moze postawic blok tuz przed wyslaniem obrotu - sprawdzamy poprzedni kierunek
            looking = box.rayTrace(eye, d.prevPlaceDir, 6.0) != null;
        }
        d.prevPlaceDir = dir.clone();
        if (!looking) {
            double buf = d.addBuffer(CheckType.SCAFFOLD, 1);
            if (scaffold.b("cancel", true)) e.setCancelled(true);
            if (buf >= 3) {
                d.setBuffer(CheckType.SCAFFOLD, 1);
                plugin.violations().flag(p, d, CheckType.SCAFFOLD, "stawia blok nie patrzac na niego");
            }
        } else {
            d.addBuffer(CheckType.SCAFFOLD, -0.5);
        }
    }
}
