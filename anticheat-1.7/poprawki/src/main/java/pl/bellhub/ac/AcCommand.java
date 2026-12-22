package pl.bellhub.ac;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.util.Kolory;

/**
 * 1.7.56: wszystkie komendy usuniete - caly antycheat obslugiwany przez GUI.
 * /bellhubac (lub /bellhubac gui, /ac, /bac, /anticheat) otwiera panel w grze.
 */
public final class AcCommand implements TabExecutor {
    private final BellHubAC plugin;

    public AcCommand(BellHubAC bellHubAC) {
        this.plugin = bellHubAC;
    }

    private String msg(String string, String string2) {
        return this.plugin.settings().message(string, string2);
    }

    private void send(CommandSender commandSender, String string) {
        commandSender.sendMessage(Kolory.tekst(this.plugin.settings().prefix + string));
    }

    public boolean onCommand(CommandSender commandSender, Command command, String label, String[] args) {
        if (!(commandSender instanceof Player)) {
            this.send(commandSender, "<gray>Panel otworzysz w grze: <white>/bellhubac gui");
            return true;
        }
        Player player = (Player)commandSender;
        if (!(player.hasPermission("bellhubac.admin")
                || player.hasPermission("bellhubac.command.id")
                || player.hasPermission("bellhubac.command.reload")
                || player.hasPermission("bellhubac.bossbar"))) {
            this.send(player, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
            return true;
        }
        if (this.plugin.gui() == null) {
            this.send(player, "<red>Panel jeszcze si\u0119 nie uruchomi\u0142. Spr\u00f3buj za chwil\u0119.");
            return true;
        }
        this.plugin.gui().otworz(player);
        return true;
    }

    public List<String> onTabComplete(CommandSender commandSender, Command command, String label, String[] args) {
        ArrayList<String> lista = new ArrayList<String>();
        if (args.length == 1 && "gui".startsWith(args[0].toLowerCase())) {
            lista.add("gui");
        }
        return lista;
    }
}
