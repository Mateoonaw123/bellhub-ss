package pl.bellhub.ac;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import pl.bellhub.ac.check.CheckType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Wczytany config.yml. */
public final class Settings {

    public static final class CheckSettings {
        public boolean enabled = true;
        public double decay = 1;
        public double alertFromVl = 1;
        public final TreeMap<Integer, List<String>> punishments = new TreeMap<>();
        public ConfigurationSection section;

        public double d(String path, double def) {
            return section == null ? def : section.getDouble(path, def);
        }

        public boolean b(String path, boolean def) {
            return section == null ? def : section.getBoolean(path, def);
        }
    }

    public String prefix;
    public String name;
    public int decayEverySeconds;
    public int maxPing;
    public double minTps;
    public boolean logToFile;
    public boolean banEnabled;
    public int banAfter;
    public int banDays;
    public int banWindowSeconds;
    public String banReason;
    public final Map<CheckType, CheckSettings> checks = new EnumMap<>(CheckType.class);
    public ConfigurationSection messages;

    public Settings(FileConfiguration cfg) {
        name = cfg.getString("name", "BellHubAC");
        prefix = cfg.getString("prefix", "<dark_gray>[<red>%name%</red>]</dark_gray> ").replace("%name%", name);
        decayEverySeconds = Math.max(1, cfg.getInt("decay-every-seconds", 30));
        maxPing = cfg.getInt("max-ping-for-movement-checks", 400);
        minTps = cfg.getDouble("min-tps", 18.0);
        logToFile = cfg.getBoolean("log-to-file", true);
        messages = cfg.getConfigurationSection("messages");
        banEnabled = cfg.getBoolean("ban.enabled", true);
        banAfter = Math.max(1, cfg.getInt("ban.blatant-detections", 5));
        banWindowSeconds = Math.max(5, cfg.getInt("ban.within-seconds", 120));
        banDays = Math.max(1, cfg.getInt("ban.days", 7));
        banReason = cfg.getString("ban.reason", "Cheaty - %name%").replace("%name%", name);
        for (CheckType type : CheckType.values()) {
            CheckSettings cs = new CheckSettings();
            ConfigurationSection sec = cfg.getConfigurationSection("checks." + type.key());
            cs.section = sec;
            if (sec != null) {
                cs.enabled = sec.getBoolean("enabled", true);
                cs.decay = sec.getDouble("decay", 1);
                cs.alertFromVl = sec.getDouble("alert-from-vl", 1);
                ConfigurationSection pun = sec.getConfigurationSection("punishments");
                if (pun != null) {
                    for (String key : pun.getKeys(false)) {
                        try {
                            cs.punishments.put(Integer.parseInt(key), new ArrayList<>(pun.getStringList(key)));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
            checks.put(type, cs);
        }
    }

    public CheckSettings check(CheckType type) {
        return checks.get(type);
    }

    public String message(String key, String def) {
        String m = messages == null ? def : messages.getString(key, def);
        return m == null ? "" : m.replace("%name%", name);
    }
}
