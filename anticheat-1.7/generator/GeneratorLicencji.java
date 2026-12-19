import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Generator licencji BellHubAC - dziala na komputerze wlasciciela.
 * Przy pierwszym uruchomieniu tworzy wlasna pare kluczy (prywatny zapisuje obok programu).
 * Klucz PRYWATNY nigdy nie opuszcza tego komputera. Klucz PUBLICZNY wysylasz Claude,
 * zeby wbudowal go w plugin.
 */
public class GeneratorLicencji {

    static final File KEY_FILE = new File("klucz-prywatny-BellHubAC.key");
    static final File PUB_FILE = new File("klucz-publiczny-BellHubAC.txt");
    static PrivateKey priv;
    static PublicKey pub;

    public static void main(String[] args) throws Exception {
        wczytajLubUtworzKlucz();
        SwingUtilities.invokeLater(GeneratorLicencji::okno);
    }

    static void wczytajLubUtworzKlucz() throws Exception {
        KeyFactory kf = KeyFactory.getInstance("RSA");
        if (KEY_FILE.isFile()) {
            byte[] der = Base64.getDecoder().decode(new String(Files.readAllBytes(KEY_FILE.toPath()), StandardCharsets.UTF_8).trim());
            priv = kf.generatePrivate(new PKCS8EncodedKeySpec(der));
            byte[] pubDer = Base64.getDecoder().decode(new String(Files.readAllBytes(PUB_FILE.toPath()), StandardCharsets.UTF_8).trim());
            pub = kf.generatePublic(new X509EncodedKeySpec(pubDer));
        } else {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair kp = g.generateKeyPair();
            priv = kp.getPrivate();
            pub = kp.getPublic();
            Files.write(KEY_FILE.toPath(), Base64.getEncoder().encodeToString(priv.getEncoded()).getBytes(StandardCharsets.UTF_8));
            Files.write(PUB_FILE.toPath(), Base64.getEncoder().encodeToString(pub.getEncoded()).getBytes(StandardCharsets.UTF_8));
        }
    }

    static String pubBase64() {
        return Base64.getEncoder().encodeToString(pub.getEncoded());
    }

    static String generuj(String serverId, long wygasaMillis) throws Exception {
        byte[] payload = (serverId.trim() + "|" + wygasaMillis).getBytes(StandardCharsets.UTF_8);
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(priv);
        s.update(payload);
        byte[] sig = s.sign();
        return Base64.getUrlEncoder().encodeToString(payload) + "." + Base64.getUrlEncoder().encodeToString(sig);
    }

    static void kopiuj(String txt) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(txt), null);
    }

    static void okno() {
        JFrame f = new JFrame("Generator licencji BellHubAC");
        f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(new EmptyBorder(14, 14, 14, 14));

        JLabel tytul = new JLabel("<html><b>Generator licencji BellHubAC</b><br>" +
                "Klucz prywatny jest tylko na tym komputerze (plik klucz-prywatny-BellHubAC.key).<br>" +
                "Nie wysylaj go nikomu.</html>");
        tytul.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(tytul);
        p.add(Box.createVerticalStrut(12));

        // KROK 1 - klucz publiczny
        JButton pokazPub = new JButton("KROK 1: Pokaz moj klucz publiczny (wyslij Claude)");
        pokazPub.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(pokazPub);
        p.add(Box.createVerticalStrut(12));

        p.add(new JLabel("KROK 2: Wklej ID serwera (z komendy /ac id):"));
        JTextField idPole = new JTextField();
        idPole.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        idPole.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(idPole);
        p.add(Box.createVerticalStrut(8));

        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(new JLabel("Waznosc: "));
        JComboBox<String> waznosc = new JComboBox<>(new String[]{"Na zawsze", "30 dni", "90 dni", "365 dni"});
        row.add(waznosc);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        p.add(row);
        p.add(Box.createVerticalStrut(8));

        JButton gen = new JButton("KROK 3: Generuj licencje");
        gen.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(gen);
        p.add(Box.createVerticalStrut(10));

        p.add(new JLabel("Wynik (skopiuj i wyslij adminowi serwera):"));
        JTextArea wynik = new JTextArea(5, 40);
        wynik.setLineWrap(true);
        wynik.setEditable(false);
        JScrollPane sp = new JScrollPane(wynik);
        sp.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(sp);
        p.add(Box.createVerticalStrut(6));
        JButton kopiuj = new JButton("Kopiuj wynik");
        kopiuj.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(kopiuj);

        pokazPub.addActionListener(e -> {
            kopiuj(pubBase64());
            JTextArea ta = new JTextArea(pubBase64(), 6, 40);
            ta.setLineWrap(true);
            JOptionPane.showMessageDialog(f, new JScrollPane(ta),
                    "Twoj klucz publiczny (juz skopiowany - wyslij Claude)", JOptionPane.INFORMATION_MESSAGE);
        });

        gen.addActionListener(e -> {
            String id = idPole.getText().trim();
            if (id.isEmpty()) {
                JOptionPane.showMessageDialog(f, "Najpierw wklej ID serwera.", "Brak ID", JOptionPane.WARNING_MESSAGE);
                return;
            }
            long wygasa = 0;
            int sel = waznosc.getSelectedIndex();
            if (sel == 1) wygasa = System.currentTimeMillis() + 30L*24*3600*1000;
            else if (sel == 2) wygasa = System.currentTimeMillis() + 90L*24*3600*1000;
            else if (sel == 3) wygasa = System.currentTimeMillis() + 365L*24*3600*1000;
            try {
                String lic = generuj(id, wygasa);
                wynik.setText(lic);
                kopiuj(lic);
            } catch (Exception ex) {
                wynik.setText("Blad: " + ex);
            }
        });

        kopiuj.addActionListener(e -> {
            if (!wynik.getText().isEmpty()) kopiuj(wynik.getText());
        });

        f.setContentPane(new JScrollPane(p));
        f.setSize(560, 560);
        f.setLocationRelativeTo(null);
        f.setVisible(true);
    }
}
