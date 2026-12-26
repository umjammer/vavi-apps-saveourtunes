/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 */

package ourtunes.music;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;


/**
 * Decodes an audio file by java sound. mp4 (aac, alac) and mp3 are done by the service providers
 * vavi-sound-aac, vavi-sound-alac and mp3spi.
 */
public final class PcmDecoder {

    private static final AudioFormat TARGET = new AudioFormat(44100, 16, 2, true, false);

    private PcmDecoder() {
    }

    /** @param pcm to be written, headerless 44100Hz, 16bit, stereo, little endian */
    public static void decode(Path file, Path pcm) throws IOException, InterruptedException {
        try (AudioInputStream encoded = AudioSystem.getAudioInputStream(file.toFile());
             AudioInputStream decoded = toPcm(encoded);
             AudioInputStream converted = matches(decoded.getFormat()) ? decoded
                     : AudioSystem.getAudioInputStream(TARGET, decoded);
             OutputStream out = Files.newOutputStream(pcm)) {
            byte[] buffer = new byte[0x10000];
            int length;
            while ((length = converted.read(buffer)) != -1) {
                if (Thread.interrupted())
                    throw new InterruptedException();
                out.write(buffer, 0, length);
            }
        } catch (UnsupportedAudioFileException | IllegalArgumentException e) {
            throw new IOException("could not decode the song: " + e.getMessage(), e);
        }
    }

    private static AudioInputStream toPcm(AudioInputStream in) {
        AudioFormat format = in.getFormat();
        if (format.getEncoding().equals(AudioFormat.Encoding.PCM_SIGNED))
            return in;
        // the actual format is up to the decoder
        AudioInputStream decoded = AudioSystem.getAudioInputStream(AudioFormat.Encoding.PCM_SIGNED, in);
        AudioFormat actual = decoded.getFormat();
        if (format.getEncoding().toString().equals("ALAC") && format.getSampleSizeInBits() == 24 && actual.getSampleSizeInBits() == 16)
            // vavi-sound-alac 0.3.7 tells 16bit even if it decodes to 24bit, that would be a loud noise
            return new AudioInputStream(decoded, new AudioFormat(actual.getSampleRate(), format.getSampleSizeInBits(),
                                                                 actual.getChannels(), true, actual.isBigEndian()),
                                        AudioSystem.NOT_SPECIFIED);
        return decoded;
    }

    private static boolean matches(AudioFormat format) {
        return format.getEncoding().equals(AudioFormat.Encoding.PCM_SIGNED) && format.getSampleRate() == 44100 &&
                format.getSampleSizeInBits() == 16 && format.getChannels() == 2 && !format.isBigEndian();
    }
}
