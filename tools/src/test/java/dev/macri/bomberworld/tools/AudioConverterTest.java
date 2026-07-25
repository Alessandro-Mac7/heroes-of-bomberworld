package dev.macri.bomberworld.tools;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AudioConverterTest {

    @TempDir
    Path tmp;

    @Test
    void convertePcmWavInOggPiuPiccolo() throws IOException, InterruptedException {
        assumeTrue(AudioConverter.isFfmpegAvailable(), "ffmpeg non disponibile");

        Path wav = tmp.resolve("tono.wav");
        generaTonoWav(wav);
        Path ogg = tmp.resolve("tono.ogg");

        AudioConverter.convert(wav, ogg, 4);

        assertTrue(Files.exists(ogg), "l'ogg non è stato prodotto");
        assertTrue(Files.size(ogg) > 0, "l'ogg è vuoto");
        assertTrue(Files.size(ogg) < Files.size(wav), "l'ogg non è più piccolo del wav");
    }

    @Test
    void fallisceSeIlSorgenteNonEsiste() {
        assumeTrue(AudioConverter.isFfmpegAvailable(), "ffmpeg non disponibile");

        Path assente = tmp.resolve("non-esiste.wav");
        assertThrows(IOException.class,
                () -> AudioConverter.convert(assente, tmp.resolve("out.ogg"), 4));
    }

    @Test
    void rilevaLaPresenzaDiFfmpegSenzaLanciare() {
        assertDoesNotThrow(AudioConverter::isFfmpegAvailable);
    }

    @Test
    void rifiutaQualityLevelFuoriDallIntervallo() {
        // Nessun assumeTrue: la convalida di qualityLevel è economica e deve rifiutare prima
        // di toccare il filesystem o avviare ffmpeg, quindi questo test gira ovunque, anche
        // senza ffmpeg installato.
        Path wav = tmp.resolve("non-esiste.wav");
        Path ogg = tmp.resolve("out.ogg");

        assertThrows(IllegalArgumentException.class, () -> AudioConverter.convert(wav, ogg, -1));
        assertThrows(IllegalArgumentException.class, () -> AudioConverter.convert(wav, ogg, 11));
    }

    @Test
    void accettaGliEstremiDellIntervalloValidoDiQualityLevel() {
        // 0 e 10 devono superare la convalida: il fallimento successivo è per sorgente
        // assente (IOException), non per IllegalArgumentException. Anche questo non richiede
        // ffmpeg, perché il controllo sul file avviene prima di avviare qualunque processo.
        Path wav = tmp.resolve("non-esiste.wav");
        Path ogg = tmp.resolve("out.ogg");

        assertThrows(IOException.class, () -> AudioConverter.convert(wav, ogg, 0));
        assertThrows(IOException.class, () -> AudioConverter.convert(wav, ogg, 10));
    }

    /** Genera 2 secondi di sinusoide a 440 Hz come WAV PCM 16 bit mono, senza dipendenze. */
    private static void generaTonoWav(Path dest) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(
                        "ffmpeg", "-y", "-f", "lavfi", "-i", "sine=frequency=440:duration=2",
                        "-c:a", "pcm_s16le", dest.toString())
                .redirectErrorStream(true)
                .start();
        if (p.waitFor() != 0) {
            throw new IOException("generazione del wav di prova fallita");
        }
    }
}
