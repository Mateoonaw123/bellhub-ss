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

    private final BellHubAC plugin;
    private final File idFile;
    private final File licFile;
    private String serverId;
    private boolean aktywny;

    public Licencja(BellHubAC plugin) {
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
            if (sprawdz(key) == null) this.aktywny = true;
        } catch (Exception ignored) {}
    }

    /**
     * Sprawdza klucz licencji dla TEGO serwera.
     * @return null gdy OK, albo tekst bledu (po polsku) gdy licencja zla.
     */
    public String sprawdz(String key) {
        if (key == null) return "pusty klucz";
        key = key.replaceAll("\\s+", "");
        if (key.isEmpty()) return "pusty klucz";
        int dot = key.lastIndexOf('.');
        if (dot <= 0 || dot >= key.length() - 1) return "zly format klucza";
        try {
            byte[] payload = Base64.getUrlDecoder().decode(key.substring(0, dot));
            byte[] sig = Base64.getUrlDecoder().decode(key.substring(dot + 1));
            PublicKey pk = KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(PUB)));
            Signature v = Signature.getInstance("SHA256withRSA");
            v.initVerify(pk);
            v.update(payload);
            if (!v.verify(sig)) return "klucz nieprawidlowy (podpis sie nie zgadza)";
            String[] parts = new String(payload, StandardCharsets.UTF_8).split("\\|", 2);
            if (parts.length < 2) return "zly format danych w kluczu";
            if (!parts[0].equals(serverId())) return "klucz jest dla innego serwera (ID sie nie zgadza)";
            long wygasa = Long.parseLong(parts[1].trim());
            if (wygasa != 0L && System.currentTimeMillis() > wygasa) return "licencja wygasla";
            return null;
        } catch (Exception e) {
            return "blad odczytu klucza: " + e.getClass().getSimpleName();
        }
    }

    /** Zapisuje i wlacza licencje, jesli poprawna. @return null gdy OK, inaczej tekst bledu. */
    public String zastosuj(String key) {
        String err = sprawdz(key);
        if (err != null) return err;
        try {
            Files.write(this.licFile.toPath(), key.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return "nie moge zapisac licencji: " + e.getClass().getSimpleName();
        }
        this.aktywny = true;
        return null;
    }
}
