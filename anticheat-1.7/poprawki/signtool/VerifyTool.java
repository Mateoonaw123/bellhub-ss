package pl.bellhub.ac;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

/** Sprawdza jar tak samo jak Guard, ale po sciezce pliku (do testu). Uzywa prawdziwego Guard.canonical i wbudowanego klucza PUB. */
public final class VerifyTool {
    public static void main(String[] args) throws Exception {
        Field f = Guard.class.getDeclaredField("PUB");
        f.setAccessible(true);
        String pub = (String) f.get(null);
        for (String path : args) {
            System.out.println(path + " -> " + check(path, pub));
        }
    }
    static String check(String path, String pub) {
        try (JarFile jar = new JarFile(path)) {
            ZipEntry se = jar.getEntry("META-INF/bellhub.sig");
            if (se == null) return "BRAK PODPISU";
            byte[] sig = Base64.getDecoder().decode(new String(jar.getInputStream(se).readAllBytes(), StandardCharsets.UTF_8).trim());
            String canon = Guard.canonical(jar);
            PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(pub)));
            Signature v = Signature.getInstance("SHA256withRSA");
            v.initVerify(key);
            v.update(canon.getBytes(StandardCharsets.UTF_8));
            return v.verify(sig) ? "OK (podpis zgodny)" : "ZABLOKOWANY (podpis sie nie zgadza)";
        } catch (Exception e) { return "ZABLOKOWANY (" + e + ")"; }
    }
}
