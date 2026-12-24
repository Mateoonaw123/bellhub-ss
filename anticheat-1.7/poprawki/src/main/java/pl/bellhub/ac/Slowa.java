package pl.bellhub.ac;

/** Odmiana po polsku: 1 blok, 2 bloki, 5 bloków. */
public final class Slowa {
    private Slowa() {}

    private static final String Z_PROBA = "ąęłż";

    public static String ile(int n, String jeden, String kilka, String wiele) {
        int d = Math.abs(n) % 100, j = d % 10;
        return n + " " + (Math.abs(n) == 1 ? jeden : j >= 2 && j <= 4 && (d < 12 || d > 14) ? kilka : wiele);
    }

    /** Czy konsola serwera umie wypisac polskie litery. Na czesci hostingow zamiast nich widac pytajniki. */
    private static final boolean POLSKA_KONSOLA = polskaKonsola();
    private static final String Z = "ąćęłńóśźżĄĆĘŁŃÓŚŹŻ", NA = "acelnoszzACELNOSZZ";

    private static boolean polskaKonsola() {
        try {
            String k = System.getProperty("stdout.encoding", System.getProperty("native.encoding", "UTF-8"));
            return java.nio.charset.Charset.forName(k).newEncoder().canEncode(Z_PROBA);
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** Ten sam tekst dla konsoli: bez ogonkow, jesli konsola pokazalaby pytajniki. */
    public static String konsola(String s) {
        if (POLSKA_KONSOLA || s == null) return s;
        StringBuilder b = new StringBuilder(s);
        for (int i = 0; i < b.length(); ++i) {
            int k = Z.indexOf(b.charAt(i));
            if (k >= 0) b.setCharAt(i, NA.charAt(k));
        }
        return b.toString();
    }

    static net.kyori.adventure.text.Component konsola(net.kyori.adventure.text.Component c) {
        return POLSKA_KONSOLA ? c : c.replaceText(b -> b.match("[" + Z + "]").replacement((m, x) -> x.content(konsola(m.group()))));
    }

    static String dni(int n) { return ile(n, "dzień", "dni", "dni"); }
}
