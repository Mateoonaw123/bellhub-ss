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
    private boolean aktywny;
    private String klucz;           // klucz, na ktorym dziala teraz plugin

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

    public boolean aktywny() { return this.aktywny; }

    /** Przy starcie: wczytaj zapisana licencje i sprawdz. */
    public void loadStored() {
        this.aktywny = false;
        try {
            if (!this.licFile.isFile()) return;
            String key = new String(Files.readAllBytes(this.licFile.toPath()), StandardCharsets.UTF_8).trim();
            if (sprawdz(key) == null) {
                this.aktywny = true;
                this.klucz = key;
            }
        } catch (Exception ignored) {}
    }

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
            if (wygasa != 0L && System.currentTimeMillis() > wygasa) return "licencja wygasła, poproś właściciela o nowy klucz";
            return null;
        } catch (Exception e) {
            return "nie mogę odczytać klucza: " + e.getClass().getSimpleName();
        }
    }

    /** Zapisuje i wlacza licencje, jesli poprawna. @return null gdy OK, inaczej tekst bledu. */
    public String zastosuj(String key) {
        String err = sprawdz(key);
        if (err != null) return err;
        try {
            Files.write(this.licFile.toPath(), key.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return "nie mogę zapisać licencji: " + e.getClass().getSimpleName();
        }
        this.klucz = key.trim();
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
        if (lic != null && this.sprawdz(lic) == null) this.klucz = lic;
        else this.przywroc(this.licFile, this.klucz);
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
