package dev.macri.bomberworld.tools;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Conversione WAV → OGG Vorbis, eseguita una volta sola in fase di build.
 *
 * <p>Delega a ffmpeg perché in Java non esistono encoder Vorbis maturi. È una dipendenza di build,
 * non di runtime: il gioco decodifica con stb_vorbis di LWJGL.
 *
 * <p>Usa l'encoder nativo {@code vorbis} di ffmpeg (richiede {@code -strict -2}, essendo ancora
 * segnalato come sperimentale) invece di {@code libvorbis}: quest'ultimo dipende da una libreria
 * esterna facoltativa in fase di compilazione di ffmpeg — la build Homebrew standard di questa
 * macchina, per esempio, non la include (serve la formula {@code ffmpeg-full}). L'encoder nativo
 * è invece sempre presente in qualunque build di ffmpeg, il che lo rende la scelta più portabile
 * per una pipeline che deve girare su più sistemi operativi in CI. Non accetta però sorgenti mono,
 * da cui il forzare l'output a due canali con {@code -ac 2} — conseguenza non innocua: OpenAL
 * spazializza in 3D solo le sorgenti mono, quindi convertire con questa classe preclude il
 * posizionamento 3D degli effetti sonori attualmente mono. Vedi la riga di rischio corrispondente
 * nello spec di modernizzazione prima di usarla sulla conversione di massa della fase 4.
 *
 * <p><b>Nota sulla scala di qualità:</b> a differenza di {@code libvorbis}, che accetta un range
 * continuo -1..10 dove -1 è il valore più basso, l'encoder nativo {@code vorbis} è stato misurato
 * produrre risultati anomali a -1: con la stessa sorgente, q=0/1/2 danno rispettivamente
 * 7.548 / 12.643 / 13.043 byte (monotono crescente, come atteso), ma q=-1 dà 14.117 byte —
 * più pesante di q=0..6 — senza alcun warning da ffmpeg. Il range accettato da questa classe è
 * quindi ristretto a 0..10.
 */
public final class AudioConverter {

    /** Righe finali dell'output di ffmpeg conservate per la diagnostica in caso di fallimento. */
    private static final int OUTPUT_TAIL_LINES = 20;

    private AudioConverter() {}

    public static boolean isFfmpegAvailable() {
        try {
            Process p = new ProcessBuilder("ffmpeg", "-version")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!p.waitFor(10, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * @param qualityLevel scala di qualità dell'encoder vorbis nativo di ffmpeg, da 0 (peggiore)
     *     a 10 (migliore/più pesante). Per effetti sonori 4 è abbondante.
     */
    public static void convert(Path wav, Path ogg, int qualityLevel) throws IOException {
        if (qualityLevel < 0 || qualityLevel > 10) {
            throw new IllegalArgumentException("qualityLevel fuori dall'intervallo 0..10: " + qualityLevel);
        }
        if (!Files.isRegularFile(wav)) {
            throw new IOException("sorgente non trovato: " + wav);
        }

        Path parent = ogg.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        List<String> cmd = List.of(
                "ffmpeg", "-y", "-i", wav.toString(),
                "-ac", "2",
                "-c:a", "vorbis", "-strict", "-2", "-q:a", Integer.toString(qualityLevel),
                ogg.toString());

        try {
            Process p = new ProcessBuilder(cmd)
                    .redirectErrorStream(true)
                    .start();

            // Si legge l'output man mano che il processo produce, in un thread separato, per
            // evitare il classico deadlock da pipe piena: se nessuno consuma stdout/stderr
            // mentre ffmpeg scrive (versione, stream info, progresso), il processo può bloccarsi
            // in scrittura e waitFor non torna mai. Si tiene solo la coda delle ultime righe:
            // l'errore di ffmpeg è tipicamente poche righe, non serve accumulare tutto in memoria.
            AtomicReference<String> outputTail = new AtomicReference<>("");
            Thread outputReader = new Thread(
                    () -> outputTail.set(readTail(p)), "ffmpeg-output-reader");
            outputReader.setDaemon(true);
            outputReader.start();

            if (!p.waitFor(120, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IOException("ffmpeg in timeout su " + wav);
            }
            // Il processo è già terminato: lo stream si chiude a breve, l'attesa qui è solo
            // per dare al reader il tempo di svuotare il buffer residuo, non per bloccare.
            outputReader.join(5_000);
            if (p.exitValue() != 0) {
                throw new IOException("ffmpeg uscito con codice " + p.exitValue() + " su " + wav
                        + System.lineSeparator() + "Ultime righe di output ffmpeg:"
                        + System.lineSeparator() + outputTail.get());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("conversione interrotta: " + wav, e);
        }
    }

    /** Legge stdout+stderr (uniti da {@code redirectErrorStream}) tenendo solo le ultime righe. */
    private static String readTail(Process p) {
        ArrayDeque<String> lines = new ArrayDeque<>(OUTPUT_TAIL_LINES + 1);
        try (BufferedReader reader =
                new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.addLast(line);
                if (lines.size() > OUTPUT_TAIL_LINES) {
                    lines.removeFirst();
                }
            }
        } catch (IOException e) {
            lines.addLast("[lettura output ffmpeg interrotta: " + e.getMessage() + "]");
        }
        return String.join(System.lineSeparator(), lines);
    }
}
