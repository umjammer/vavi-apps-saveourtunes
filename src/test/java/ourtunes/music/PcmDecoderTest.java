package ourtunes.music;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;


/**
 * The files are a second of sine waves, left: 440Hz, amplitude 0.4, right: 660Hz, amplitude 0.3.
 */
class PcmDecoderTest {

    @TempDir
    Path dir;

    /** @return amplitude of the frequency in the middle of the samples */
    static double amplitude(ShortBuffer samples, int channel, double frequency) {
        double re = 0;
        double im = 0;
        int length = 22050;
        for (int i = 11025; i < 11025 + length; i++) {
            double w = 2 * Math.PI * frequency * i / 44100;
            re += samples.get(i * 2 + channel) / 32768. * Math.cos(w);
            im += samples.get(i * 2 + channel) / 32768. * Math.sin(w);
        }
        return 2 * Math.hypot(re, im) / length;
    }

    @ParameterizedTest
    @ValueSource(strings = {"fragmented.m4a", "48000.mp3", "alac16.m4a", "alac24.m4a"})
    void decode(String name) throws Exception {
        Path pcm = dir.resolve("pcm");
        PcmDecoder.decode(Path.of("src/test/resources/audio", name), pcm);
        ShortBuffer samples = ByteBuffer.wrap(Files.readAllBytes(pcm)).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        assertEquals(1, samples.remaining() / 2 / 44100., 0.1);
        assertEquals(0.4, amplitude(samples, 0, 440), 0.03);
        assertEquals(0.3, amplitude(samples, 1, 660), 0.03);
        assertEquals(0, amplitude(samples, 0, 660), 0.01);
    }

    @Test
    void notAudio() throws Exception {
        Path file = Files.writeString(dir.resolve("a.m4a"), "this is not an audio file, but long enough to be read");
        assertThrows(IOException.class, () -> PcmDecoder.decode(file, dir.resolve("pcm")));
    }
}
