package pl.bellhub.ac;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.util.Kolory;

/**
 * 1.7.59: caly antycheat w GUI (/bellhubac gui). Zostaja TYLKO dwie komendy licencji,
 * bo sa potrzebne do wdrazania na innych serwerach:
 *   /ac id            - pokazuje ID serwera (do wygenerowania licencji)
 *   /ac acces <klucz> - aktywuje plugin licencja
 * Wszystko inne (checki, tryb nauki, reload, alerty, bossbar) jest w GUI.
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

    private boolean can(CommandSender s, String perm) {
        return s.hasPermission("bellhubac.command." + perm) || s.hasPermission("bellhubac.admin");
    }

    public boolean onCommand(CommandSender commandSender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase();

        // /ac id - pokaz ID serwera (do generowania licencji)
        if (sub.equals("id")) {
            if (!this.can(commandSender, "id")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            String idSerwera = this.plugin.licencja().serverId();
            this.send(commandSender, "<gray>ID tego serwera: <click:copy_to_clipboard:'" + idSerwera
                    + "'><hover:show_text:'<green>Kliknij, aby skopiowac'><white><u>" + idSerwera + "</u></white></hover></click>");
            this.send(commandSender, "<gray>Kliknij ID powyzej - skopiuje sie samo. Wyslij je wlascicielowi do licencji.");
            return true;
        }

        // /ac acces <klucz> - aktywuj licencja
        if (sub.equals("acces") || sub.equals("access")) {
            if (!this.can(commandSender, "acces")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            if (args.length < 2) {
                this.send(commandSender, "<gray>U\u017cycie: <white>/ac acces <klucz></white>");
                this.send(commandSender, "<gray>ID tego serwera: <white>" + this.plugin.licencja().serverId());
                return true;
            }
            if (this.plugin.licencja().aktywny()) {
                this.send(commandSender, "<green>Licencja jest ju\u017c aktywna. Plugin dzia\u0142a.");
                return true;
            }
            String klucz = String.join("", Arrays.copyOfRange(args, 1, args.length)).replaceAll("\\s+", "");
            String err = this.plugin.licencja().zastosuj(klucz);
            if (err != null) {
                this.send(commandSender, "<red>Licencja odrzucona: <white>" + err);
                return true;
            }
            this.plugin.aktywuj();
            this.send(commandSender, "<green>Licencja OK! BellHubAC w\u0142\u0105czony na tym serwerze. Checki dzialaja.");
            return true;
        }

        // wszystko inne (brak argumentu lub 'gui') -> otworz panel GUI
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
        if (!this.plugin.aktywowany()) {
            this.send(player, "<red><bold>BellHubAC nie jest aktywny - brak licencji!</bold></red> Plugin nikogo nie sprawdza.");
            this.send(player, "<gray>Pokaz ID: <white>/ac id</white> -> wyslij wlascicielowi -> aktywuj <white>/ac acces <klucz>");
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
        if (args.length == 1) {
            for (String s : List.of("gui", "id", "acces")) {
                if (s.startsWith(args[0].toLowerCase())) lista.add(s);
            }
        }
        return lista;
    }
}
