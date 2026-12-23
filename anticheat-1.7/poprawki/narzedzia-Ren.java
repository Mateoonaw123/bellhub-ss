import java.io.*; import java.nio.file.*; import java.util.*; import java.util.zip.*;

/** Zmienia nazwe klasy w gotowych plikach .class (stala pula UTF8), bez zrodel. */
public class Ren {
    static String stara, nowa;

    public static void main(String[] a) throws Exception {
        stara = a[1]; nowa = a[2];                       // np. pl/bellhub/ac/BellHubAC pl/bellhub/ac/Vexorac
        Path in = Paths.get(a[0]), out = Paths.get(a[3]);
        if (a[0].endsWith(".jar")) {
            try (ZipInputStream z = new ZipInputStream(Files.newInputStream(in));
                 ZipOutputStream o = new ZipOutputStream(Files.newOutputStream(out))) {
                ZipEntry e;
                while ((e = z.getNextEntry()) != null) {
                    byte[] b = z.readAllBytes();
                    String n = e.getName();
                    if (n.endsWith(".class")) b = klasa(b);
                    if (n.startsWith(stara + ".class") || n.startsWith(stara + "$")) n = nowa + n.substring(stara.length());
                    ZipEntry ne = new ZipEntry(n); ne.setTime(e.getTime()); o.putNextEntry(ne); o.write(b); o.closeEntry();
                }
            }
        } else {                                          // katalog
            try (var st = Files.walk(in)) {
                for (Path p : st.filter(Files::isRegularFile).toList()) {
                    byte[] b = Files.readAllBytes(p);
                    if (p.toString().endsWith(".class")) b = klasa(b);
                    String rel = in.relativize(p).toString().replace('\\', '/');
                    if (rel.equals(stara + ".class") || rel.startsWith(stara + "$")) rel = nowa + rel.substring(stara.length());
                    Path d = out.resolve(rel); Files.createDirectories(d.getParent()); Files.write(d, b);
                }
            }
        }
        System.out.println("gotowe: " + out);
    }

    /** Przepisuje stala pule: kazdy napis UTF8 dostaje nowa nazwe klasy (dlugosc sie zmienia, wiec liczymy na nowo). */
    static byte[] klasa(byte[] b) throws IOException {
        DataInputStream d = new DataInputStream(new ByteArrayInputStream(b));
        ByteArrayOutputStream bo = new ByteArrayOutputStream(b.length + 64);
        DataOutputStream o = new DataOutputStream(bo);
        o.writeInt(d.readInt());                 // magic
        o.writeShort(d.readUnsignedShort()); o.writeShort(d.readUnsignedShort()); // minor, major
        int n = d.readUnsignedShort(); o.writeShort(n);
        for (int i = 1; i < n; i++) {
            int tag = d.readUnsignedByte(); o.writeByte(tag);
            switch (tag) {
                case 1 -> {                      // Utf8
                    int len = d.readUnsignedShort(); byte[] t = new byte[len]; d.readFully(t);
                    String s = new String(t, "UTF-8");
                    String s2 = s.replace(stara, nowa).replace(stara.replace('/', '.'), nowa.replace('/', '.'));
                    byte[] t2 = s2.getBytes("UTF-8"); o.writeShort(t2.length); o.write(t2);
                }
                case 7, 8, 16, 19, 20 -> o.writeShort(d.readUnsignedShort());
                case 15 -> { o.writeByte(d.readUnsignedByte()); o.writeShort(d.readUnsignedShort()); }
                case 3, 4, 9, 10, 11, 12, 17, 18 -> { o.writeInt(d.readInt()); }
                case 5, 6 -> { o.writeLong(d.readLong()); i++; }
                default -> throw new IOException("nieznany tag " + tag);
            }
        }
        byte[] reszta = d.readAllBytes(); o.write(reszta);
        return bo.toByteArray();
    }
}
