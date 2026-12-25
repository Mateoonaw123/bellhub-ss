package pl.bellhub.ac;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import pl.bellhub.ac.check.CheckType;

/**
 * Lekki serwer HTTP wbudowany w plugin - do zdalnego panelu Vexorac (aplikacja na PC).
 * Wszystko jest ADDITIVE: jesli sie nie uruchomi (zajety port itd.), tylko loguje ostrzezenie,
 * a reszta antycheata dziala normalnie. Autoryzacja tokenem w query (?token=...).
 * CORS "*" zeby panel otwarty z pliku (file://) mogl sie laczyc.
 */
public final class ApiServer {
    private final Vexorac plugin;
    private final int port;
    private final String token;
    private HttpServer server;

    public ApiServer(Vexorac plugin, int port, String token) {
        this.plugin = plugin;
        this.port = port;
        this.token = token;
    }

    public void start() {
        try {
            this.server = HttpServer.create(new InetSocketAddress("0.0.0.0", this.port), 0);
            this.server.createContext("/api/", this::handle);
            this.server.setExecutor(null);
            this.server.start();
            this.plugin.getLogger().info("Vexorac: panel API wystartował na porcie " + this.port + ".");
        } catch (IOException e) {
            this.plugin.getLogger().warning("Vexorac: nie mogę wystartować panelu API na porcie " + this.port
                    + " (" + e.getMessage() + "). Zdalny panel nie będzie działać, reszta antycheata OK.");
        }
    }

    public void stop() {
        if (this.server != null) {
            try { this.server.stop(0); } catch (Exception ignored) {}
        }
    }

    private void handle(HttpExchange ex) throws IOException {
        Headers h = ex.getResponseHeaders();
        h.set("Access-Control-Allow-Origin", "*");
        h.set("Access-Control-Allow-Headers", "Content-Type, X-Auth");
        h.set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) { send(ex, 204, ""); return; }

        Map<String, String> q = query(ex.getRequestURI().getRawQuery());
        String auth = ex.getRequestHeaders().getFirst("X-Auth");
        if (auth == null) auth = q.get("token");
        if (this.token != null && !this.token.isEmpty() && !this.token.equals(auth)) {
            send(ex, 401, "{\"error\":\"zly token\"}");
            return;
        }

        String path = ex.getRequestURI().getPath();
        try {
            if (path.endsWith("/status")) {
                send(ex, 200, statusJson());
            } else if (path.endsWith("/check")) {
                CheckType ct = byId(q.get("id"));
                if (ct == null) { send(ex, 400, "{\"error\":\"nieznany check\"}"); return; }
                boolean on = "true".equalsIgnoreCase(q.get("enabled"));
                this.plugin.setCheckAktywny(ct, on);
                send(ex, 200, "{\"ok\":true}");
            } else if (path.endsWith("/all")) {
                boolean on = "true".equalsIgnoreCase(q.get("enabled"));
                this.plugin.setWszystkieAktywne(on);
                send(ex, 200, "{\"ok\":true}");
            } else {
                send(ex, 404, "{\"error\":\"nie ma takiej sciezki\"}");
            }
        } catch (Exception e) {
            send(ex, 500, "{\"error\":\"" + esc(String.valueOf(e.getMessage())) + "\"}");
        }
    }

    /** Lista checkow pokazywanych w panelu (id, nazwa, opis, czy wlaczony). */
    private static final String[][] PANEL = {
        {"hitbox",      "Hitbox Check",      "Wykrywa zmienione hitboxy (większe/mniejsze)."},
        {"reach",       "Reach Check",       "Wykrywa bicie z za dużej odległości."},
        {"multiaura",   "KillAura Check",    "Wykrywa automatyczne atakowanie graczy."},
        {"elytra",      "Komar (Elytra)",    "Wykrywa aim-assist / komara w locie."},
        {"speed",       "Speed Check",       "Wykrywa nienaturalną prędkość ruchu."},
        {"fly",         "Fly Check",         "Wykrywa latanie bez uprawnień."},
        {"timer",       "Timer Check",       "Wykrywa przyspieszony lub zwolniony zegar gry."},
        {"autoclicker", "AutoClicker Check", "Wykrywa nienaturalnie równe kliknięcia (CPS)."},
        {"scaffold",    "Scaffold Check",    "Wykrywa automatyczne stawianie bloków."},
    };

    private String statusJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"serwer\":\"").append(esc(this.plugin.konfigAC().nazwaAC)).append("\",\"wersja\":\"").append(esc(this.plugin.wersja()))
          .append("\",\"online\":").append(this.plugin.onlineCount())
          .append(",\"flagi\":").append(this.plugin.flagiDzis())
          .append(",\"bany\":").append(this.plugin.banyDzis())
          .append(",\"checki\":[");
        for (int i = 0; i < PANEL.length; i++) {
            String[] c = PANEL[i];
            CheckType ct = byId(c[0]);
            boolean on = ct != null && this.plugin.panelAktywny(ct);
            if (i > 0) sb.append(',');
            sb.append("{\"id\":\"").append(c[0]).append("\",\"nazwa\":\"").append(esc(c[1]))
              .append("\",\"opis\":\"").append(esc(c[2])).append("\",\"on\":").append(on).append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    private static CheckType byId(String id) {
        if (id == null) return null;
        for (CheckType ct : CheckType.values()) {
            if (ct.key().equalsIgnoreCase(id)) return ct;
        }
        return null;
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> m = new HashMap<>();
        if (raw == null) return m;
        for (String part : raw.split("&")) {
            int i = part.indexOf('=');
            if (i > 0) {
                m.put(urlDecode(part.substring(0, i)), urlDecode(part.substring(i + 1)));
            }
        }
        return m;
    }

    private static String urlDecode(String s) {
        try { return java.net.URLDecoder.decode(s, StandardCharsets.UTF_8); }
        catch (Exception e) { return s; }
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static void send(HttpExchange ex, int code, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(code, b.length == 0 ? -1 : b.length);
        if (b.length > 0) {
            try (OutputStream os = ex.getResponseBody()) { os.write(b); }
        } else {
            ex.close();
        }
    }
}
