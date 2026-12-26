/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 */

package ourtunes.music;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;


/**
 * Decodes any audio file by a command: afconvert which is a part of macOS, or ffmpeg on others.
 */
public final class PcmDecoder {

    private PcmDecoder() {
    }

    /** @param pcm to be written, headerless 44100Hz, 16bit, stereo, little endian */
    public static void decode(Path file, Path pcm) throws IOException, InterruptedException {
        boolean mac = System.getProperty("os.name").toLowerCase().contains("mac");
        Path output = mac ? Files.createTempFile("ourtunes", ".wav") : pcm;
        try {
            run(mac ? List.of("/usr/bin/afconvert", "-f", "WAVE", "-d", "LEI16@44100", "-c", "2",
                              file.toString(), output.toString())
                    : List.of("ffmpeg", "-nostdin", "-v", "error", "-y", "-i", file.toString(),
                              "-f", "s16le", "-ar", "44100", "-ac", "2", output.toString()));
            if (mac)
                stripWaveHeader(output, pcm);
        } finally {
            if (mac)
                Files.deleteIfExists(output);
        }
    }

    private static void stripWaveHeader(Path wave, Path pcm) throws IOException {
        try (InputStream in = javax.sound.sampled.AudioSystem.getAudioInputStream(wave.toFile())) {
            Files.copy(in, pcm, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (javax.sound.sampled.UnsupportedAudioFileException e) {
            throw new IOException(e);
        }
    }

    private static void run(List<String> command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try {
            process.getOutputStream().close();
            String message = new String(process.getInputStream().readAllBytes());
            if (process.waitFor() != 0)
                throw new IOException("could not decode the song: " + message.trim());
        } finally {
            process.destroy();
        }
    }
}
