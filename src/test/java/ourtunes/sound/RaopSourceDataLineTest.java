package ourtunes.sound;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.BooleanControl;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineEvent;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import ourtunes.net.RaopClientTest.Receiver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RaopSourceDataLineTest {

    static RaopMixer mixer(Receiver receiver) {
        RaopMixer mixer = new RaopMixer("test");
        mixer.setAddress(receiver.server.getInetAddress(), receiver.server.getLocalPort());
        return mixer;
    }

    static SourceDataLine line(RaopMixer mixer) {
        return (SourceDataLine) mixer.getLine(new DataLine.Info(SourceDataLine.class, RaopMixer.FORMAT));
    }

    static void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        while (!condition.getAsBoolean())
            Thread.sleep(10);
    }

    @Test
    void playAndDrain() throws Exception {
        List<LineEvent.Type> events = new CopyOnWriteArrayList<>();
        try (Receiver receiver = new Receiver("200 OK")) {
            RaopMixer mixer = mixer(receiver);
            SourceDataLine line = line(mixer);
            line.addLineListener(e -> events.add(e.getType()));
            line.open(RaopMixer.FORMAT, 40_002);
            assertEquals(40_000, line.getBufferSize());
            assertEquals(1, mixer.getSourceLines().length);

            // not started: only the buffer is filled
            assertEquals(40_000, line.write(new byte[88_200], 0, 88_200));
            assertEquals(0, line.available());
            line.start();
            assertEquals(88_200, line.write(new byte[88_200], 0, 88_200));
            long time = System.nanoTime();
            line.drain();
            assertTrue(System.nanoTime() - time > 3_000_000_000L, "until it's heard");
            assertEquals((40_000 + 88_200) / 4, line.getLongFramePosition());

            int volumes = receiver.methods.stream().filter("SET_PARAMETER"::equals).toList().size();
            ((FloatControl) line.getControl(FloatControl.Type.MASTER_GAIN)).setValue(-20);
            ((BooleanControl) line.getControl(BooleanControl.Type.MUTE)).setValue(true);
            await(() -> receiver.methods.stream().filter("SET_PARAMETER"::equals).count() == volumes + 2);

            line.close();
            assertFalse(line.isOpen());
            assertEquals(0, mixer.getSourceLines().length);
            assertEquals(List.of("ANNOUNCE", "SETUP", "RECORD", "SET_PARAMETER"), receiver.methods.subList(0, 4));
            await(() -> receiver.methods.getLast().equals("TEARDOWN"));
            assertTrue(receiver.methods.contains("FLUSH"));
        }
        assertEquals(List.of(LineEvent.Type.OPEN, LineEvent.Type.START, LineEvent.Type.STOP, LineEvent.Type.CLOSE), events);
    }

    @Test
    void closeReleasesBlockedWrite() throws Exception {
        try (Receiver receiver = new Receiver("200 OK")) {
            SourceDataLine line = line(mixer(receiver));
            line.open();
            line.start();
            Thread closer = new Thread(() -> {
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    return;
                }
                line.close();
            });
            closer.start();
            int length = 44100 * 4 * 20;
            assertTrue(line.write(new byte[length], 0, length) < length);
            closer.join();
            assertEquals(0, line.write(new byte[4], 0, 4));
        }
    }

    @Test
    void refused() throws Exception {
        try (Receiver receiver = new Receiver("453 Not Enough Bandwidth")) {
            SourceDataLine line = line(mixer(receiver));
            assertThrows(LineUnavailableException.class, line::open);
            assertFalse(line.isOpen());
        }
    }

    @Test
    void format() {
        RaopMixer mixer = new RaopMixer("test");
        assertFalse(mixer.isLineSupported(new DataLine.Info(SourceDataLine.class, new AudioFormat(48000, 16, 2, true, false))));
        assertTrue(mixer.isLineSupported(new DataLine.Info(SourceDataLine.class, new AudioFormat(44100, 16, 2, true, false))));
    }
}
