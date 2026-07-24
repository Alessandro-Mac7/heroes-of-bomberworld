package dev.macri.bomberworld.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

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
 * per una pipeline che deve girare su più sistemi operativi in CI. Il suo unico limite noto è che
 * non accetta sorgenti mono, da cui il forzare l'output a due canali con {@code -ac 2}.
 */
public final class AudioConverter {

    private AudioConverter() {}

    public static boolean isFfmpegAvailable() {
        try {
            Process p = new ProcessBuilder("ffmpeg", "-version")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** @param qualityLevel scala Vorbis di ffmpeg, da -1 a 10. Per effetti sonori 4 è abbondante. */
    public static void convert(Path wav, Path ogg, int qualityLevel) throws IOException {
        if (!Files.isRegularFile(wav)) {
            throw new IOException("sorgente non trovato: " + wav);
        }
        if (qualityLevel < -1 || qualityLevel > 10) {
            throw new IllegalArgumentException("qualityLevel fuori dall'intervallo -1..10: " + qualityLevel);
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
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!p.waitFor(120, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IOException("ffmpeg in timeout su " + wav);
            }
            if (p.exitValue() != 0) {
                throw new IOException("ffmpeg uscito con codice " + p.exitValue() + " su " + wav);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("conversione interrotta: " + wav, e);
        }
    }
}
