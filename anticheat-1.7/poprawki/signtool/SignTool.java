package pl.bellhub.ac;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;

/** Podpisuje jar BellHubAC kluczem prywatnym wlasciciela. */
public final class SignTool {
    static final String SIG = "META-INF/bellhub.sig";

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("uzycie: SignTool <priv.der(PKCS8)> <in.jar> <out.jar>");
            System.exit(2);
        }
        Path privPath = Path.of(args[0]);
        Path inJar = Path.of(args[1]);
        Path outJar = Path.of(args[2]);

        PrivateKey key = KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(privPath)));

        String canon;
        try (JarFile jar = new JarFile(inJar.toFile())) {
            canon = Guard.canonical(jar);
        }
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(key);
        s.update(canon.getBytes(StandardCharsets.UTF_8));
        byte[] sig = s.sign();
        String sigB64 = Base64.getEncoder().encodeToString(sig);

        // przepisz jar + wpis z podpisem
        try (JarFile jar = new JarFile(inJar.toFile());
             JarOutputStream jos = new JarOutputStream(Files.newOutputStream(outJar))) {
            Enumeration<JarEntry> en = jar.entries();
            byte[] buf = new byte[8192];
            while (en.hasMoreElements()) {
                JarEntry e = en.nextElement();
                if (e.getName().equals(SIG)) continue;
                JarEntry ne = new JarEntry(e.getName());
                jos.putNextEntry(ne);
                if (!e.isDirectory()) {
                    try (java.io.InputStream in = jar.getInputStream(e)) {
                        int n;
                        while ((n = in.read(buf)) > 0) jos.write(buf, 0, n);
                    }
                }
                jos.closeEntry();
            }
            jos.putNextEntry(new JarEntry(SIG));
            jos.write(sigB64.getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }
        System.out.println("podpisano -> " + outJar);
    }
}
