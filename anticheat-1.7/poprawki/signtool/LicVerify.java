package pl.bellhub.ac;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/** Sprawdza licencje tak jak Licencja.sprawdz, ale dla podanego ID (test). */
public final class LicVerify {
    public static void main(String[] args) throws Exception {
        String key = args[0];
        String serverId = args[1];
        Field f = Licencja.class.getDeclaredField("PUB");
        f.setAccessible(true);
        String pub = (String) f.get(null);
        System.out.println("ID=" + serverId + " -> " + check(key, serverId, pub));
    }
    static String check(String key, String serverId, String pub) {
        try {
            int dot = key.lastIndexOf('.');
            byte[] payload = Base64.getUrlDecoder().decode(key.substring(0, dot));
            byte[] sig = Base64.getUrlDecoder().decode(key.substring(dot + 1));
            PublicKey pk = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(pub)));
            Signature v = Signature.getInstance("SHA256withRSA");
            v.initVerify(pk); v.update(payload);
            if (!v.verify(sig)) return "ODRZUCONA (podpis)";
            String[] p = new String(payload, StandardCharsets.UTF_8).split("\\|", 2);
            if (!p[0].equals(serverId)) return "ODRZUCONA (inny serwer)";
            long w = Long.parseLong(p[1].trim());
            if (w != 0 && System.currentTimeMillis() > w) return "ODRZUCONA (wygasla)";
            return "OK (plugin sie wlaczy)";
        } catch (Exception e) { return "ODRZUCONA (" + e.getClass().getSimpleName() + ")"; }
    }
}
