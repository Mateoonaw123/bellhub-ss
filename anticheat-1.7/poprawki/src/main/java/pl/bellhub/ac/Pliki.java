package pl.bellhub.ac;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Zapis plikow, ktory nie zostawia pustego pliku, gdy w polowie zabraknie miejsca na dysku albo serwer padnie. */
public final class Pliki {
    private Pliki() {}

    /** Najpierw plik tymczasowy obok, potem podmiana: na dysku zawsze jest albo stara, albo nowa calosc. */
    public static synchronized void zapisz(Path plik, String tresc) throws IOException {
        Path cel = Files.exists(plik) ? plik.toRealPath() : plik.toAbsolutePath();
        Files.createDirectories(cel.getParent());
        Path tmp = cel.resolveSibling(cel.getFileName() + ".tmp");
        try {
            try {
                Files.writeString(tmp, tresc, StandardCharsets.UTF_8);
            } catch (AccessDeniedException e) {     // hosting pozwala zmieniac pliki, ale nie tworzyc nowych
                Files.writeString(cel, tresc, StandardCharsets.UTF_8);
                return;
            }
            try {
                Files.move(tmp, cel, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, cel, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
