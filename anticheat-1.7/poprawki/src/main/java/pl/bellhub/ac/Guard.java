package pl.bellhub.ac;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

/**
 * Ochrona przed podmiana plikow: przy starcie liczy skrot kazdej klasy w jarze i sprawdza
 * podpis RSA zrobiony kluczem prywatnym wlasciciela. Podpisu nie da sie podrobic bez tego klucza,
 * wiec kazda zmiana jakiegokolwiek pliku w srodku unieważnia podpis i plugin sie nie wlacza.
 */
public final class Guard {
    private Guard() {}

    /** Nazwa wpisu z podpisem w jarze. */
    private static final String SIG = "META-INF/bellhub.sig";

    /** Publiczny klucz wlasciciela (X.509, base64). Prywatny zostaje u wlasciciela. */
    private static final String PUB = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAkpzk1YPVWyCfrZKhVnwdFILxliShgDEKF+xIZw6M2U2CENhU2by+n0BLTrulgO0B8dTfCuykcyTa44ffEPOSQaSImxgA4BHAbvqR4xiw68F6JLLav2xiQWhuvrUditRcMVtlC+tQdhM6XAoEbBHAr5B4wArwTmMVNNL8QP0pevdUFWb5yhihY4PM6xmPSgzDsdzfmiGYDGvqIksPl1XGnCNUKvrLREPKYyZGbDrBEC1ooew8LfeQeaokWzluO08AEBwGDeiLAbObE0va6utiVNVWm3QM8SmeB+lrJU5HsqdDWM5aB/AynqhMfiE69ASy2DCmtA+CrceXPoX7UIT/HQIDAQAB";

    /** @return null gdy OK, albo tekst bledu gdy pliki sa zmienione / podpis sie nie zgadza. */
    public static String check(Object plugin) {
        try {
            java.io.File file = oryginalnyJar(plugin);
            if (file == null || !file.isFile()) return "nie mogę znaleźć pliku jar (" + file + ")";
            byte[] sig;
            String canon;
            try (JarFile jar = new JarFile(file)) {
                ZipEntry se = jar.getEntry(SIG);
                if (se == null) return "brak podpisu w jarze (plik nie jest oryginalny)";
                sig = Base64.getDecoder().decode(new String(readAll(jar.getInputStream(se)), StandardCharsets.UTF_8).trim());
                canon = canonical(jar);
            }
            PublicKey key = KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(PUB)));
            Signature v = Signature.getInstance("SHA256withRSA");
            v.initVerify(key);
            v.update(canon.getBytes(StandardCharsets.UTF_8));
            if (!v.verify(sig)) return "podpis się nie zgadza - pliki w środku zostały zmienione";
            return null;
        } catch (Exception e) {
            return "błąd sprawdzania podpisu: " + e;
        }
    }

    /**
     * Zwraca ORYGINALNY plik jar na dysku (w folderze plugins). Na Paper/Purpur CodeSource moze
     * wskazywac na przemapowany jar w cache (inne bajty klas), dlatego najpierw probujemy
     * JavaPlugin.getFile() (oryginalny plik), potem CodeSource.
     */
    private static java.io.File oryginalnyJar(Object plugin) {
        // 1) JavaPlugin.getFile() - chroniona metoda zwracajaca oryginalny jar z plugins/
        try {
            java.lang.reflect.Method m = org.bukkit.plugin.java.JavaPlugin.class.getDeclaredMethod("getFile");
            m.setAccessible(true);
            Object f = m.invoke(plugin);
            if (f instanceof java.io.File file && file.isFile()) return zPlugins(file);
        } catch (Throwable ignored) {}
        // 2) fallback: CodeSource
        try {
            URI uri = plugin.getClass().getProtectionDomain().getCodeSource().getLocation().toURI();
            return zPlugins(new java.io.File(uri));
        } catch (Throwable ignored) {}
        return null;
    }

    /** Paper trzyma swoja przerobiona kopie w plugins/.paper-remapped; podpisany jest plik obok, w plugins. */
    private static java.io.File zPlugins(java.io.File f) {
        java.io.File dir = f.getAbsoluteFile().getParentFile();
        if (dir == null || !dir.getName().equals(".paper-remapped")) return f;
        java.io.File o = new java.io.File(dir.getParentFile(), f.getName());
        return o.isFile() ? o : f;
    }

    /** Ten sam porzadek po stronie podpisywania i sprawdzania: posortowane "nazwa:sha256\n". */
    static String canonical(JarFile jar) throws Exception {
        List<String> lines = new ArrayList<>();
        Enumeration<JarEntry> en = jar.entries();
        while (en.hasMoreElements()) {
            JarEntry e = en.nextElement();
            if (e.isDirectory() || e.getName().equals(SIG)) continue;
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int n;
            try (InputStream in = jar.getInputStream(e)) {
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            }
            lines.add(e.getName() + ":" + hex(md.digest()));
        }
        Collections.sort(lines);
        return String.join("\n", lines);
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toByteArray();
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(Character.forDigit((x >> 4) & 0xF, 16)).append(Character.forDigit(x & 0xF, 16));
        return sb.toString();
    }
}
