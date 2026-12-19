package pl.bellhub.ac;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/** Generuje klucz licencji dla danego ID serwera. Uzywa klucza PRYWATNEGO wlasciciela. */
public final class GenLicense {
    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("uzycie: GenLicense <priv.der> <serverId> [wygasaMillis|0]");
            System.exit(2);
        }
        PrivateKey key = KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(Path.of(args[0]))));
        String serverId = args[1];
        String expiry = args.length > 2 ? args[2] : "0";
        byte[] payload = (serverId + "|" + expiry).getBytes(StandardCharsets.UTF_8);
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(key);
        s.update(payload);
        byte[] sig = s.sign();
        String lic = Base64.getUrlEncoder().encodeToString(payload) + "." + Base64.getUrlEncoder().encodeToString(sig);
        System.out.println(lic);
    }
}
