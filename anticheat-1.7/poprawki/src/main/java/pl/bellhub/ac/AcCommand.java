/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.kyori.adventure.text.Component
 *  net.kyori.adventure.text.format.NamedTextColor
 *  net.kyori.adventure.text.format.TextColor
 *  net.kyori.adventure.text.minimessage.MiniMessage
 *  org.bukkit.Bukkit
 *  org.bukkit.command.Command
 *  org.bukkit.command.CommandSender
 *  org.bukkit.command.TabExecutor
 *  org.bukkit.configuration.ConfigurationSection
 *  org.bukkit.entity.Player
 */
package pl.bellhub.ac;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.ViolationManager;
import pl.bellhub.ac.check.CheckType;
import pl.bellhub.ac.util.Kolory;

public final class AcCommand
implements TabExecutor {
    private static final List<String> SUBS = List.of("alerts", "info", "reset", "reload", "debug", "name", "prefix", "reason", "message", "bossbar", "acces", "id", "panel", "checks", "check", "testuj");
    private final BellHubAC plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();

    public AcCommand(BellHubAC bellHubAC) {
        this.plugin = bellHubAC;
    }

    private String msg(String string, String string2) {
        return this.plugin.settings().message(string, string2);
    }

    private void send(CommandSender commandSender, String string) {
        commandSender.sendMessage(Kolory.tekst(this.plugin.settings().prefix + string));
    }

    /** Dopisuje bufor nagrania celownika gracza do pliku (zeby krotkie nagrania tez sie zapisaly). Zwraca liczbe linii. */
    private int zapiszNagranie(Player player) {
        PlayerData pd = this.plugin.data(player);
        if (pd == null) {
            return 0;
        }
        String tekst = pd.nagranie.toString();
        pd.nagranie.setLength(0);
        if (tekst.isEmpty()) {
            return 0;
        }
        int linie = tekst.split("\n").length;
        String nazwa = player.getName().replaceAll("[^A-Za-z0-9_]", "_");
        try {
            Path dir = this.plugin.getDataFolder().toPath().resolve("nagrania");
            Files.createDirectories(dir);
            Files.write(dir.resolve(nazwa + ".csv"), tekst.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        catch (IOException iOException) {
            this.plugin.getLogger().warning("Nie zapisano nagrania: " + iOException.getMessage());
        }
        return linie;
    }

    private boolean can(CommandSender commandSender, String string) {
        return commandSender.hasPermission("bellhubac.command." + string) || commandSender.hasPermission("bellhubac.admin");
    }

    private boolean check(CommandSender commandSender, String string) {
        if (this.can(commandSender, string)) {
            return true;
        }
        this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
        return false;
    }

    private static String join(String[] stringArray, int n) {
        return String.join((CharSequence)" ", Arrays.copyOfRange(stringArray, n, stringArray.length));
    }

    private void save(CommandSender commandSender, String string, String string2) {
        if (!this.plugin.konfig().ustaw(string, string2)) {
            this.send(commandSender, "<red>Nie zapisano. Sprawd\u017a b\u0142\u0119dy w konsoli.");
            return;
        }
        this.plugin.reload();
        this.send(commandSender, this.msg("changed", "<green>Zmieniono. Tak to teraz wygl\u0105da."));
    }

    private void alerts(CommandSender commandSender, String string) {
        if (!(commandSender instanceof Player)) {
            this.send(commandSender, "<red>Tej komendy u\u017cywa si\u0119 w grze.");
            return;
        }
        Player player = (Player)commandSender;
        if (!ViolationManager.seesAlerts(player)) {
            this.send((CommandSender)player, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
            return;
        }
        if (string.equalsIgnoreCase("off")) {
            this.plugin.violations().alertsDisabled.add(player.getUniqueId());
            this.send((CommandSender)player, this.msg("alerts-off", "<red>Alerty wy\u0142\u0105czone.") + " <gray>W\u0142\u0105czysz: <white>/ac alerts");
        } else {
            this.plugin.violations().alertsDisabled.remove(player.getUniqueId());
            this.send((CommandSender)player, this.msg("alerts-on", "<green>Alerty w\u0142\u0105czone.") + " <gray>Wy\u0142\u0105czysz: <white>/ac alerts off");
        }
    }

    /*
     * Enabled force condition propagation
     * Lifted jumps to return sites
     */
    public boolean onCommand(CommandSender commandSender, Command command, String string, String[] stringArray) {
        String string2;
        if (command.getName().equalsIgnoreCase("alerts")) {
            this.alerts(commandSender, stringArray.length > 0 ? stringArray[0] : "on");
            return true;
        }
        switch (string2 = stringArray.length == 0 ? "help" : stringArray[0].toLowerCase()) {
            case "alerts": {
                this.alerts(commandSender, stringArray.length > 1 ? stringArray[1] : "on");
                return true;
            }
            case "debug": {
                if (stringArray.length > 1) {
                    boolean bl;
                    if (!this.check(commandSender, string2)) {
                        return true;
                    }
                    Player player = Bukkit.getPlayerExact((String)stringArray[1]);
                    if (player == null) {
                        this.send(commandSender, "<red>Nie ma takiego gracza.");
                        return true;
                    }
                    boolean bl2 = bl = !this.plugin.debugPlayers().remove(player.getUniqueId());
                    if (bl) {
                        this.plugin.debugPlayers().add(player.getUniqueId());
                    } else {
                        int zapisane = this.zapiszNagranie(player);
                        this.send(commandSender, "<red>Koniec nagrywania gracza " + player.getName() + ". <gray>Zapisano " + zapisane + " linii do plugins/BellHubAC/nagrania/" + player.getName().replaceAll("[^A-Za-z0-9_]", "_") + ".csv");
                        return true;
                    }
                    this.send(commandSender, "<green>Nagrywam celownik gracza " + player.getName() + ". Plik: plugins/BellHubAC/nagrania (wyslij go Claude po skonczeniu)");
                    return true;
                }
                if (!(commandSender instanceof Player)) return true;
                Player player = (Player)commandSender;
                if (!this.check(commandSender, string2)) {
                    return true;
                }
                if (this.plugin.debugPlayers().remove(player.getUniqueId())) {
                    this.send((CommandSender)player, this.msg("debug-off", "<red>Debug wy\u0142\u0105czony."));
                    return true;
                }
                this.plugin.debugPlayers().add(player.getUniqueId());
                this.send((CommandSender)player, this.msg("debug-on", "<green>Debug w\u0142\u0105czony - zobaczysz analiz\u0119 ka\u017cdego swojego uderzenia."));
                return true;
            }
            case "bossbar": {
                if (!(commandSender instanceof Player)) {
                    this.send(commandSender, "<red>Tej komendy u\u017cywa si\u0119 w grze.");
                    return true;
                }
                Player player = (Player)commandSender;
                if (!player.hasPermission("bellhubac.bossbar")) {
                    this.send((CommandSender)player, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                    return true;
                }
                boolean bl = this.plugin.bossBar().toggle(player, stringArray.length > 1 ? stringArray[1] : null);
                this.send((CommandSender)player, bl ? this.msg("bossbar-on", "<green>BossBar w\u0142\u0105czony.") : this.msg("bossbar-off", "<red>BossBar wy\u0142\u0105czony."));
                return true;
            }
            case "testuj":
            case "test": {
                if (!this.check(commandSender, "testuj")) {
                    return true;
                }
                boolean wl = stringArray.length > 1 ? stringArray[1].equalsIgnoreCase("on") || stringArray[1].equalsIgnoreCase("wlacz") : !ViolationManager.trybNauki;
                if (stringArray.length > 1 && (stringArray[1].equalsIgnoreCase("off") || stringArray[1].equalsIgnoreCase("wylacz"))) {
                    wl = false;
                }
                ViolationManager.trybNauki = wl;
                if (wl) {
                    this.send(commandSender, "<green>Tryb nauki W\u0141\u0104CZONY.</green> <gray>Nikt nie dostanie bana. Gram normalnie (jedzenie refek, picie, bieganie) a antycheat zapamietuje to jako POPRAWNE zachowanie.");
                    this.send(commandSender, "<gray>Gdy skonczysz, wpisz <white>/ac testuj off</white> - od tej pory takie zachowanie nie bedzie juz zg-\u0142aszane.");
                } else {
                    this.send(commandSender, "<red>Tryb nauki WY\u0141\u0104CZONY.</red> <gray>Antycheat znowu dziala normalnie. Nauczone (poprawne) wartosci sa zapamietane.");
                }
                return true;
            }
            case "reload": {
                if (!this.check(commandSender, string2)) {
                    return true;
                }
                this.plugin.reload();
                for (String string3 : this.plugin.konfig().bledy()) {
                    this.send(commandSender, "<red>B\u0142\u0105d w pliku <white>" + string3 + "</white>. Zostaj\u0105 poprzednie ustawienia, szczeg\u00f3\u0142y w konsoli.");
                }
                if (!this.plugin.konfig().bledy().isEmpty()) return true;
                this.send(commandSender, this.msg("reloaded", "<green>Config prze\u0142adowany."));
                return true;
            }
            case "name": {
                if (!this.check(commandSender, string2)) {
                    return true;
                }
                if (stringArray.length < 2) {
                    this.send(commandSender, "<gray>U\u017cycie: <white>/ac name <nazwa></white> <dark_gray>(teraz: " + this.mm.escapeTags(this.plugin.settings().name) + ")");
                    return true;
                }
                this.save(commandSender, "name", AcCommand.join(stringArray, 1));
                return true;
            }
            case "prefix": {
                if (!this.check(commandSender, string2)) {
                    return true;
                }
                if (stringArray.length < 2) {
                    this.send(commandSender, "<gray>U\u017cycie: <white>/ac prefix \\<tekst></white> albo <white>/ac prefix reset</white>");
                    commandSender.sendMessage((Component)Component.text((String)"Przyk\u0142ad: /ac prefix &8[&#ff5555%name%&8] &7", (TextColor)NamedTextColor.GRAY));
                    return true;
                }
                Object object = AcCommand.join(stringArray, 1);
                if (((String)object).equalsIgnoreCase("reset")) {
                    object = "&8[&c%name%&8] ";
                } else if (!((String)object).endsWith(" ")) {
                    object = (String)object + " ";
                }
                this.save(commandSender, "prefix", (String)object);
                return true;
            }
            case "reason": {
                if (!this.check(commandSender, string2)) {
                    return true;
                }
                if (stringArray.length < 2) {
                    this.send(commandSender, "<gray>U\u017cycie: <white>/ac reason <pow\u00f3d bana></white> <dark_gray>(teraz: " + this.mm.escapeTags(this.plugin.settings().banReason) + ")");
                    return true;
                }
                this.save(commandSender, "ban.reason", AcCommand.join(stringArray, 1));
                return true;
            }
            case "message": {
                ArrayList arrayList;
                if (!this.check(commandSender, string2)) {
                    return true;
                }
                ConfigurationSection configurationSection = this.plugin.getConfig().getConfigurationSection("messages");
                ArrayList arrayList2 = arrayList = configurationSection == null ? new ArrayList() : new ArrayList(configurationSection.getKeys(false));
                if (stringArray.length < 3 || !arrayList.contains(stringArray[1])) {
                    this.send(commandSender, "<gray>U\u017cycie: <white>/ac message <klucz> <tekst></white>");
                    this.send(commandSender, "<gray>Klucze: <white>" + String.join((CharSequence)", ", arrayList));
                    return true;
                }
                this.save(commandSender, "messages." + stringArray[1], AcCommand.join(stringArray, 2));
                return true;
            }
            case "info": 
            case "reset": {
                if (!this.check(commandSender, string2)) {
                    return true;
                }
                if (stringArray.length < 2) {
                    this.send(commandSender, "<gray>U\u017cycie: <white>/ac " + string2 + " <gracz>");
                    return true;
                }
                Player player = Bukkit.getPlayerExact((String)stringArray[1]);
                if (player == null) {
                    this.send(commandSender, this.msg("player-not-found", "<red>Nie ma takiego gracza online."));
                    return true;
                }
                PlayerData playerData = this.plugin.data(player);
                if (string2.equals("reset")) {
                    playerData.resetViolations();
                    this.send(commandSender, this.msg("reset", "<green>Wyzerowano punkty gracza %player%.").replace("%player%", player.getName()));
                    return true;
                }
                this.send(commandSender, "<gray>Gracz: <white>" + player.getName() + "</white> | ping: <white>" + player.getPing() + "ms</white> | CPS: <white>" + this.plugin.clicks().cps(playerData) + "</white> | klient: <white>" + this.mm.escapeTags(String.valueOf(player.getClientBrandName())) + "</white>");
                StringBuilder stringBuilder = new StringBuilder();
                for (CheckType checkType : CheckType.values()) {
                    double d = playerData.vl(checkType);
                    if (!(d > 0.0)) continue;
                    stringBuilder.append("<red>").append(checkType.display()).append("</red> <yellow>").append((int)Math.floor(d)).append("</yellow>  ");
                }
                if (!playerData.blatantHits.isEmpty()) {
                    this.send(commandSender, "<gray>Ra\u017c\u0105ce wykrycia: <red>" + playerData.blatantHits.size() + "</red>/" + this.plugin.settings().banAfter);
                }
                this.send(commandSender, (String)(stringBuilder.isEmpty() ? this.msg("no-violations", "<green>Brak narusze\u0144.") : "<gray>Naruszenia: " + String.valueOf(stringBuilder)));
                return true;
            }
            case "panel": {
                if (!this.check(commandSender, "id")) {
                    return true;
                }
                int port = this.plugin.panelPort();
                String token = this.plugin.panelToken();
                this.send(commandSender, "<gray>Panel API BellHubAC:");
                this.send(commandSender, "<gray>Port: <white>" + port);
                this.send(commandSender, "<gray>Token: <click:copy_to_clipboard:'" + token
                        + "'><hover:show_text:'<green>Kliknij, aby skopiowac'><white><u>" + token + "</u></white></hover></click>");
                this.send(commandSender, "<gray>Wpisz IP serwera + port + token w aplikacji. Port musi byc otwarty na hostingu.");
                return true;
            }
            case "checks":
            case "lista": {
                if (!this.check(commandSender, "id")) {
                    return true;
                }
                this.send(commandSender, "<gray>Checki (ON = serwer wykrywa, OFF = pomija):");
                for (pl.bellhub.ac.check.CheckType ct : this.plugin.panelChecki()) {
                    boolean on = this.plugin.panelAktywny(ct);
                    this.send(commandSender, " <white>" + ct.key() + "</white> <gray>- " + ct.display()
                            + " " + (on ? "<green>ON" : "<red>OFF"));
                }
                this.send(commandSender, "<gray>Zmiana: <white>/ac check <nazwa> <on|off></white>  albo  <white>/ac check all <on|off>");
                return true;
            }
            case "check": {
                if (!this.check(commandSender, "id")) {
                    return true;
                }
                if (stringArray.length < 3) {
                    this.send(commandSender, "<gray>U\u017cycie: <white>/ac check <nazwa|all> <on|off></white>");
                    this.send(commandSender, "<gray>Lista: <white>/ac checks");
                    return true;
                }
                String nazwa = stringArray[1].toLowerCase();
                String stan = stringArray[2].toLowerCase();
                boolean on;
                if (stan.equals("on") || stan.equals("wlacz") || stan.equals("true")) on = true;
                else if (stan.equals("off") || stan.equals("wylacz") || stan.equals("false")) on = false;
                else { this.send(commandSender, "<red>Podaj on lub off."); return true; }
                if (nazwa.equals("all") || nazwa.equals("wszystkie")) {
                    this.plugin.setWszystkieAktywne(on);
                    this.send(commandSender, "<gray>Wszystkie checki: " + (on ? "<green>ON" : "<red>OFF"));
                    return true;
                }
                pl.bellhub.ac.check.CheckType wybrany = null;
                for (pl.bellhub.ac.check.CheckType ct : this.plugin.panelChecki()) {
                    if (ct.key().equalsIgnoreCase(nazwa) || ct.name().equalsIgnoreCase(nazwa)) { wybrany = ct; break; }
                }
                if (wybrany == null) {
                    this.send(commandSender, "<red>Nie znam checka '" + nazwa + "'. Lista: /ac checks");
                    return true;
                }
                this.plugin.setCheckAktywny(wybrany, on);
                this.send(commandSender, "<gray>Check <white>" + wybrany.key() + "</white> ("
                        + wybrany.display() + "): " + (on ? "<green>ON" : "<red>OFF"));
                return true;
            }
            case "id": {
                if (!this.check(commandSender, string2)) {
                    return true;
                }
                String idSerwera = this.plugin.licencja().serverId();
                this.send(commandSender, "<gray>ID tego serwera: <click:copy_to_clipboard:'" + idSerwera
                        + "'><hover:show_text:'<green>Kliknij, aby skopiowac'><white><u>" + idSerwera + "</u></white></hover></click>");
                this.send(commandSender, "<gray>Kliknij ID powyzej - skopiuje sie samo. Wyslij je wlascicielowi.");
                return true;
            }
            case "acces":
            case "access": {
                if (!this.check(commandSender, "acces")) {
                    return true;
                }
                if (stringArray.length < 2) {
                    this.send(commandSender, "<gray>U\u017cycie: <white>/ac acces <klucz></white>");
                    this.send(commandSender, "<gray>ID tego serwera: <white>" + this.plugin.licencja().serverId());
                    return true;
                }
                if (this.plugin.licencja().aktywny()) {
                    this.send(commandSender, "<green>Licencja jest ju\u017c aktywna. Plugin dzia\u0142a.");
                    return true;
                }
                String klucz = AcCommand.join(stringArray, 1).replaceAll("\\s+", "");
                String err = this.plugin.licencja().zastosuj(klucz);
                if (err != null) {
                    this.send(commandSender, "<red>Licencja odrzucona: <white>" + err);
                    return true;
                }
                this.plugin.aktywuj();
                this.send(commandSender, "<green>Licencja OK! BellHubAC w\u0142\u0105czony na tym serwerze. Checki dzialaja.");
                return true;
            }
            default: {
                boolean bl = false;
                if (this.can(commandSender, "info")) {
                    this.send(commandSender, "<gray>Wersja <white>" + this.plugin.getPluginMeta().getVersion() + "</white>. " + this.mm.escapeTags(this.plugin.violations().banInfo()));
                }
                for (String[] stringArray2 : new String[][]{{"alerts", "/ac alerts [off]", "w\u0142\u0105cz alerty (off - wy\u0142\u0105cz)"}, {"info", "/ac info <gracz>", "punkty, ping, CPS gracza"}, {"reset", "/ac reset <gracz>", "wyzeruj punkty"}, {"reload", "/ac reload", "prze\u0142aduj config"}, {"debug", "/ac debug", "analiza Twoich uderze\u0144 (do test\u00f3w)"}, {"bossbar", "/ac bossbar [on|off]", "poka\u017c/ukryj BossBar"}, {"name", "/ac name <nazwa>", "zmie\u0144 nazw\u0119 antycheata"}, {"prefix", "/ac prefix <tekst>", "zmie\u0144 prefix wiadomo\u015bci"}, {"reason", "/ac reason <tekst>", "zmie\u0144 pow\u00f3d bana"}, {"message", "/ac message <klucz> <tekst>", "zmie\u0144 dowoln\u0105 wiadomo\u015b\u0107"}, {"id", "/ac id", "poka\u017c ID serwera (do licencji)"}, {"panel", "/ac panel", "poka\u017c port i token do aplikacji"}, {"checks", "/ac checks", "lista check\u00f3w ON/OFF"}, {"check", "/ac check <nazwa> <on|off>", "w\u0142\u0105cz/wy\u0142\u0105cz wykrywanie"}, {"acces", "/ac acces <klucz>", "aktywuj plugin licencj\u0105"}, {"testuj", "/ac testuj [on|off]", "tryb nauki - uczy sie co jest poprawne, bez banow"}}) {
                    if (!this.can(commandSender, stringArray2[0]) && (!stringArray2[0].equals("alerts") || !commandSender.hasPermission("bellhubac.alerts"))) continue;
                    this.send(commandSender, "<gray>" + this.mm.escapeTags(stringArray2[1]) + " <dark_gray>-</dark_gray> " + stringArray2[2]);
                    bl = true;
                }
                if (bl) return true;
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
            }
        }
        return true;
    }

    public List<String> onTabComplete(CommandSender commandSender, Command command, String string, String[] stringArray) {
        ArrayList<String> arrayList;
        block6: {
            ConfigurationSection configurationSection;
            block8: {
                block7: {
                    block5: {
                        arrayList = new ArrayList<String>();
                        if (command.getName().equalsIgnoreCase("alerts")) {
                            return stringArray.length == 1 ? List.of("on", "off") : arrayList;
                        }
                        if (stringArray.length != 1) break block5;
                        for (String string2 : SUBS) {
                            if (!string2.startsWith(stringArray[0].toLowerCase()) || !this.can(commandSender, string2) && (!string2.equals("alerts") || !commandSender.hasPermission("bellhubac.alerts"))) continue;
                            arrayList.add(string2);
                        }
                        break block6;
                    }
                    if (stringArray.length != 2 || !stringArray[0].equalsIgnoreCase("info") && !stringArray[0].equalsIgnoreCase("reset")) break block7;
                    for (Player player : Bukkit.getOnlinePlayers()) {
                        if (!player.getName().toLowerCase().startsWith(stringArray[1].toLowerCase())) continue;
                        arrayList.add(player.getName());
                    }
                    break block6;
                }
                if (stringArray.length != 2 || !stringArray[0].equalsIgnoreCase("bossbar") && !stringArray[0].equalsIgnoreCase("alerts")) break block8;
                for (String string3 : List.of("on", "off")) {
                    if (!string3.startsWith(stringArray[1].toLowerCase())) continue;
                    arrayList.add(string3);
                }
                break block6;
            }
            if (stringArray.length != 2 || !stringArray[0].equalsIgnoreCase("message") || (configurationSection = this.plugin.getConfig().getConfigurationSection("messages")) == null) break block6;
            for (String string4 : configurationSection.getKeys(false)) {
                if (!string4.startsWith(stringArray[1])) continue;
                arrayList.add(string4);
            }
        }
        return arrayList;
    }
}

