package pl.bellhub.ac;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.UUID;

/**
 * System licencji. Bez waznej licencji plugin NIE dziala (nie rejestruje checkow).
 * Licencja to podpis RSA wlasciciela na: "ID_serwera|wygasa". Sprawdzany kluczem publicznym
 * wbudowanym tu i w Guard. Usuniecie tej klasy zmienia jar -> Guard nie przepusci -> plugin nie wstaje.
 */
public final class Licencja {

    /** Ten sam klucz publiczny wlasciciela co w Guard. Prywatny zostaje tylko u wlasciciela. */
    private static final String PUB = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA3LFR5WYRSwdAoKPyihlJwDK4a0GUCAOLGUT27+ZvhZX6ThK8BiTopB8tVHIRUUhpW60GQsHk+S315tSxF0sp7WCI5jui4cdd+EGxBWFbz9mAU/FrUwQgsicTqCJtFodDIc1uQWlP5m0D73akDJKz413nqYRqYlnvFL5DH928gKr04wvrXPH3MbEpBJdJoMU2Thherco1jfpkLA+OZ1j8aE3Il2Td5GCeqnlKS3BFJ2WfC1OEsZyrrum3mvBW/C4Of7vUDOJ5Z5EjcJjDasdr8/kKCwKOwtDs77M2iuvNL++1FcWxWoyj+GjSHU2LDmBMzhs3fl1N84F0bwFGC2tZ0wIDAQAB";

    private final Vexorac plugin;
    private final File idFile;
    private final File licFile;
    private String serverId;
    private volatile boolean aktywny;
    private volatile String klucz;          // klucz, na ktorym dziala teraz plugin
    private volatile long wygasa;           // koniec tego klucza w ms, 0 = bez konca

    /** Serwer wlasciciela dziala bez klucza i bez konca. */
    private static final String SERWER_WLASCICIELA = "ecc74fa5-bd46-4d47-9ef5-f07d97015fe6";
    private static final long DZIEN = 86_400_000L;
    /** Od tylu dni przed koncem przypominamy administratorom. */
    static final int PRZYPOMNIENIE_DNI = 7;

    private final long startMs = System.currentTimeMillis(), startNano = System.nanoTime();

    /** Czas, ktorego nie da sie cofnac, przestawiajac zegar w trakcie dzialania serwera. */
    private long teraz() { return Math.max(System.currentTimeMillis(), this.startMs + (System.nanoTime() - this.startNano) / 1_000_000L); }

    public Licencja(Vexorac plugin) {
        this.plugin = plugin;
        File dir = plugin.getDataFolder();
        if (!dir.exists()) dir.mkdirs();
        this.idFile = new File(dir, "id.txt");
        this.licFile = new File(dir, "licencja.txt");
    }

    /** Staly, losowy identyfikator tego serwera (zapisany w id.txt). */
    public String serverId() {
        if (this.serverId != null) return this.serverId;
        try {
            if (this.idFile.isFile()) {
                String s = new String(Files.readAllBytes(this.idFile.toPath()), StandardCharsets.UTF_8).trim();
                if (!s.isEmpty()) return this.serverId = s;
            }
        } catch (Exception ignored) {}
        String id = UUID.randomUUID().toString();
        try { Files.write(this.idFile.toPath(), id.getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) {}
        return this.serverId = id;
    }

    public boolean aktywny() { return this.aktywny && !this.minela(); }

    public boolean serwerWlasciciela() { return SERWER_WLASCICIELA.equals(this.serverId()); }

    /** Czy klucz tego serwera juz sie skonczyl. */
    public boolean minela() { return this.klucz != null && this.wygasa != 0L && this.teraz() >= this.wygasa && !this.serwerWlasciciela(); }

    /** Ile dni zostalo (zaokraglone w gore) albo -1, gdy licencja nie ma konca lub nie dziala. */
    public int zostaloDni() {
        return !this.aktywny || this.wygasa == 0L || this.serwerWlasciciela() ? -1 : (int) Math.max(0L, (this.wygasa - this.teraz() + DZIEN - 1L) / DZIEN);
    }

    /** Do kiedy dziala, do pokazania w grze i w konsoli. */
    public String doKiedy() {
        if (this.serwerWlasciciela()) return "bez końca, ten serwer nie potrzebuje klucza";
        if (this.klucz == null) return "brak klucza";
        if (this.wygasa == 0L) return "bez końca";
        return (this.minela() ? "skończyła się " : "do ") + data(this.wygasa);
    }

    static String data(long ms) { return new java.text.SimpleDateFormat("dd.MM.yyyy 'o' HH:mm").format(new java.util.Date(ms)); }

    /** Przy starcie: wczytaj zapisana licencje i sprawdz. */
    public void loadStored() {
        this.aktywny = false;
        try {
            if (!this.licFile.isFile()) return;
            String key = new String(Files.readAllBytes(this.licFile.toPath()), StandardCharsets.UTF_8).trim();
            String blad = sprawdz(key);
            if (blad != null && !blad.equals(PO_CZASIE)) return;
            // klucz po terminie tez zapamietujemy: aktywny() i tak powie "nie", ale wiadomo, kiedy licencja sie skonczyla
            this.wygasa = koniec(key);
            this.klucz = key;
            this.aktywny = true;
        } catch (Exception ignored) {}
    }

    static final String PO_CZASIE = "licencja wygasła, poproś właściciela o nowy klucz";

    /** Koniec waznosci zapisany w kluczu (0 = bez konca). Tylko dla klucza, ktory przeszedl juz sprawdz(). */
    private static long koniec(String key) {
        String k = key.replaceAll("\\s+", "");
        String[] p = new String(Base64.getUrlDecoder().decode(k.substring(0, k.lastIndexOf('.'))), StandardCharsets.UTF_8).split("\\|", 2);
        return Long.parseLong(p[1].trim());
    }

    /** Czy klucz z takim koncem daje mniej czasu niz ten, ktory juz dziala. */
    private boolean krotszy(long koniec) { return this.aktywny() && koniec != 0L && (this.wygasa == 0L || koniec < this.wygasa); }

    /**
     * Sprawdza klucz licencji dla TEGO serwera.
     * @return null gdy OK, albo tekst bledu (po polsku) gdy licencja zla.
     */
    public String sprawdz(String key) { return this.sprawdz(key, this.serverId()); }

    private String sprawdz(String key, String id) {
        if (key == null) return "nie podano klucza";
        key = key.replaceAll("\\s+", "");
        if (key.isEmpty()) return "nie podano klucza";
        int dot = key.lastIndexOf('.');
        if (dot <= 0 || dot >= key.length() - 1) return "klucz jest niepełny albo źle skopiowany";
        try {
            byte[] payload = Base64.getUrlDecoder().decode(key.substring(0, dot));
            byte[] sig = Base64.getUrlDecoder().decode(key.substring(dot + 1));
            PublicKey pk = KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(PUB)));
            Signature v = Signature.getInstance("SHA256withRSA");
            v.initVerify(pk);
            v.update(payload);
            if (!v.verify(sig)) return "klucz jest nieprawidłowy (podpis się nie zgadza)";
            String[] parts = new String(payload, StandardCharsets.UTF_8).split("\\|", 2);
            if (parts.length < 2) return "klucz jest uszkodzony";
            if (!parts[0].equals(id)) return "ten klucz jest dla innego serwera (ID się nie zgadza)";
            long wygasa = Long.parseLong(parts[1].trim());
            if (wygasa != 0L && this.teraz() >= wygasa) return PO_CZASIE;
            return null;
        } catch (Exception e) {
            return "nie mogę odczytać klucza: " + e.getClass().getSimpleName();
        }
    }

    /** Zapisuje i wlacza licencje, jesli poprawna. @return null gdy OK, inaczej tekst bledu. */
    public synchronized String zastosuj(String key) {
        String err = sprawdz(key);
        if (err != null) return err;
        long koniec = koniec(key);
        if (this.krotszy(koniec)) return "ten klucz kończy się wcześniej niż obecny (" + this.doKiedy() + ")";
        try {
            Files.write(this.licFile.toPath(), key.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return "nie mogę zapisać licencji: " + e.getClass().getSimpleName();
        }
        this.klucz = key.trim();
        this.wygasa = koniec;
        this.aktywny = true;
        return null;
    }

    /**
     * Licencji nie da sie usunac, dopoki serwer dziala: skasowany albo popsuty id.txt i licencja.txt wracaja z pamieci
     * (co 20 s i przy wylaczaniu serwera). Poprawny nowy klucz albo cala nowa para plikow zostaje.
     */
    public synchronized void pilnuj() {
        String id = tekst(this.idFile), lic = tekst(this.licFile);
        if (this.serverId != null && !this.serverId.equals(id)) {
            if (id != null && !id.isEmpty() && lic != null && this.sprawdz(lic, id) == null) return;
            this.przywroc(this.idFile, this.serverId);
        }
        if (!this.aktywny || this.klucz == null || this.klucz.equals(lic)) return;
        if (lic != null && this.sprawdz(lic) == null && !this.krotszy(koniec(lic))) {
            this.klucz = lic;
            this.wygasa = koniec(lic);
        } else this.przywroc(this.licFile, this.klucz);
    }

    private void przywroc(File f, String tresc) {
        try {
            this.plugin.getDataFolder().mkdirs();
            Files.write(f.toPath(), tresc.getBytes(StandardCharsets.UTF_8));
            this.plugin.getLogger().warning("Plik " + f.getName() + " został usunięty albo zmieniony. Licencji nie da się tak usunąć, więc plik wrócił.");
        } catch (Exception e) {
            this.plugin.getLogger().warning("Nie mogę przywrócić pliku " + f.getName() + ": " + e.getMessage());
        }
    }

    private static String tekst(File f) {
        try { return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim() : null; }
        catch (Exception e) { return null; }
    }
}
