/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 */

package ourtunes.sound;

import java.io.IOException;
import java.io.InputStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.BooleanControl;
import javax.sound.sampled.Control;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.Line;
import javax.sound.sampled.LineEvent;
import javax.sound.sampled.LineListener;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

import ourtunes.net.RaopClient;


/**
 * Sends audio to the AirPlay client of its {@link RaopMixer}. {@link #open} connects to the client.
 * <p>
 * An AirPlay client buffers about 3 seconds, so what is written is heard after that, {@link #stop} and the
 * controls are late too. {@link #drain} waits for the end of the playback, {@link #close} discards the rest.
 * <p>
 * Controls are {@link FloatControl.Type#MASTER_GAIN} and {@link BooleanControl.Type#MUTE}, those change the
 * volume of the client.
 */
public class RaopSourceDataLine implements SourceDataLine {

    private static final Logger logger = System.getLogger(RaopSourceDataLine.class.getName());

    private static final int FRAME_SIZE = RaopMixer.FORMAT.getFrameSize();

    /** half a second */
    private static final int DEFAULT_BUFFER_SIZE = RaopClient.SAMPLE_RATE / 2 * FRAME_SIZE;

    /** from sending to hearing: what RaopClient sends ahead of the playback, and a margin */
    private static final long LATENCY = TimeUnit.MILLISECONDS.toNanos(3300);

    /** silence is sent when nothing is written for this time, shorter than what the client buffers */
    private static final long MAX_STALL = TimeUnit.MILLISECONDS.toNanos(1500);

    /** in dB, 0 is the maximum volume of the client, that's too loud for the default */
    private static final float DEFAULT_GAIN = -12;
    private static final double MUTE = -144;

    private final RaopMixer mixer;
    private final List<LineListener> listeners = new CopyOnWriteArrayList<>();

    private final FloatControl gain = new FloatControl(FloatControl.Type.MASTER_GAIN, -30, 0, 0.1f, -1, DEFAULT_GAIN, "dB") {
        @Override
        public void setValue(float value) {
            super.setValue(value);
            sendVolume();
        }
    };

    private final BooleanControl mute = new BooleanControl(BooleanControl.Type.MUTE, false) {
        @Override
        public void setValue(boolean value) {
            super.setValue(value);
            sendVolume();
        }
    };

    private final Object volumeLock = new Object();

    /** guards all below */
    private final Object lock = new Object();
    private byte[] ring;
    private int start;
    private int count;
    private RaopClient client;
    private Thread player;
    private boolean running;
    private boolean draining;
    /** the client has gone */
    private IOException failure;
    /** frames sent to the client, without silence */
    private long sent;
    /** when the last frame was sent */
    private long sentAt;

    RaopSourceDataLine(RaopMixer mixer, int bufferSize) {
        this.mixer = mixer;
        this.ring = new byte[bufferSize(bufferSize)];
    }

    private static int bufferSize(int bufferSize) {
        return bufferSize < FRAME_SIZE ? DEFAULT_BUFFER_SIZE : bufferSize / FRAME_SIZE * FRAME_SIZE;
    }

    // line -> client

    /** endless, silence while the line is stopped or has nothing to play. always reads as much as requested */
    private class Source extends InputStream {

        @Override
        public int read() {
            throw new UnsupportedOperationException();
        }

        @Override
        public int read(byte[] b, int offset, int length) {
            synchronized (lock) {
                int total = 0;
                long limit = System.nanoTime() + MAX_STALL;
                while (total < length) {
                    int n = running ? Math.min(Math.min(length - total, count), ring.length - start) : 0;
                    if (n > 0) {
                        System.arraycopy(ring, start, b, offset + total, n);
                        start = (start + n) % ring.length;
                        count -= n;
                        total += n;
                        sent += n / FRAME_SIZE;
                        sentAt = System.nanoTime();
                        starving = false;
                        lock.notifyAll();
                        continue;
                    }
                    long wait = limit - System.nanoTime();
                    // once it stalled, go on with silence immediately to fill the buffer of the client again
                    if (!running || draining || starving || wait <= 0) {
                        starving = true;
                        break;
                    }
                    try {
                        TimeUnit.NANOSECONDS.timedWait(lock, wait);
                    } catch (InterruptedException e) {
                        // RaopClient#play handles it at the next sleep
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                Arrays.fill(b, offset + total, offset + length, (byte) 0);
                return length;
            }
        }

        private boolean starving;
    }

    private void play(RaopClient client) {
        try {
            client.play(new Source(), volume());
        } catch (InterruptedException e) {
            // closed
        } catch (IOException e) {
            synchronized (lock) {
                if (this.client != client)
                    return; // closed
                failure = e;
                running = false;
                lock.notifyAll();
            }
            logger.log(Level.WARNING, "the AirPlay client has gone: " + e.getMessage(), e);
            fire(LineEvent.Type.STOP);
        }
    }

    private double volume() {
        return mute.getValue() ? MUTE : gain.getValue();
    }

    private void sendVolume() {
        RaopClient client;
        synchronized (lock) {
            if (player == null || failure != null)
                return; // sent at the start
            client = this.client;
        }
        // the caller may be a gui
        Thread.startVirtualThread(() -> {
            synchronized (volumeLock) { // the last one sends the last value
                try {
                    client.setVolume(volume());
                } catch (IOException e) {
                    logger.log(Level.DEBUG, "volume: " + e.getMessage(), e);
                }
            }
        });
    }

    // data line

    @Override
    public void open(AudioFormat format, int bufferSize) throws LineUnavailableException {
        if (!format.matches(RaopMixer.FORMAT))
            throw new IllegalArgumentException("format not supported: " + format);
        synchronized (lock) {
            if (client != null)
                throw new IllegalStateException("the line is already open");
            try {
                client = mixer.connect();
            } catch (IOException e) {
                throw (LineUnavailableException) new LineUnavailableException(
                        mixer.getMixerInfo().getName() + ": " + e.getMessage()).initCause(e);
            }
            ring = new byte[bufferSize(bufferSize)];
            start = 0;
            count = 0;
            failure = null;
            sent = 0;
        }
        mixer.opened(this);
        fire(LineEvent.Type.OPEN);
    }

    @Override
    public void open(AudioFormat format) throws LineUnavailableException {
        open(format, AudioSystem.NOT_SPECIFIED);
    }

    @Override
    public void open() throws LineUnavailableException {
        open(RaopMixer.FORMAT, getBufferSize());
    }

    @Override
    public void close() {
        stop();
        RaopClient client;
        Thread player;
        synchronized (lock) {
            if (this.client == null)
                return;
            client = this.client;
            player = this.player;
            this.client = null;
            this.player = null;
            count = 0;
            lock.notifyAll();
        }
        try {
            if (player != null) {
                player.interrupt();
                player.join(1000); // it tells the client to stop
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            client.close();
        } catch (IOException e) {
            logger.log(Level.DEBUG, e.getMessage(), e);
        }
        mixer.closed(this);
        fire(LineEvent.Type.CLOSE);
    }

    @Override
    public boolean isOpen() {
        synchronized (lock) {
            return client != null;
        }
    }

    @Override
    public void start() {
        synchronized (lock) {
            if (client == null || running || failure != null)
                return;
            running = true;
            if (player == null) {
                RaopClient client = this.client;
                player = new Thread(() -> play(client), "raop-line");
                player.setDaemon(true);
                player.start();
            }
            lock.notifyAll();
        }
        fire(LineEvent.Type.START);
    }

    /** pauses, what is not sent yet is kept */
    @Override
    public void stop() {
        synchronized (lock) {
            if (!running)
                return;
            running = false;
            lock.notifyAll();
        }
        fire(LineEvent.Type.STOP);
    }

    /**
     * Waits while the buffer is full.
     *
     * @return less than len when the line is stopped, flushed or closed
     * @throws IllegalStateException the client has gone. returning less would let applications throw away the
     *         rest of their audio unnoticed
     */
    @Override
    public int write(byte[] b, int off, int len) {
        Objects.checkFromIndexSize(off, len, b.length);
        if (len % FRAME_SIZE != 0)
            throw new IllegalArgumentException("not an integral number of frames: " + len);
        synchronized (lock) {
            int total = 0;
            while (total < len) {
                if (failure != null)
                    throw new IllegalStateException(mixer.getMixerInfo().getName() + " has gone: " + failure.getMessage(), failure);
                if (client == null)
                    break;
                int end = (start + count) % ring.length;
                int n = Math.min(Math.min(len - total, ring.length - count), ring.length - end);
                if (n > 0) {
                    System.arraycopy(b, off + total, ring, end, n);
                    count += n;
                    total += n;
                    lock.notifyAll();
                    continue;
                }
                if (!running)
                    break;
                try {
                    lock.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return total;
        }
    }

    /** waits until all is played by the client */
    @Override
    public void drain() {
        synchronized (lock) {
            draining = true;
            lock.notifyAll();
            try {
                while (running && count > 0)
                    lock.wait();
                long wait;
                while (running && sent > 0 && (wait = sentAt + LATENCY - System.nanoTime()) > 0)
                    TimeUnit.NANOSECONDS.timedWait(lock, wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                draining = false;
            }
        }
    }

    /** discards what is not sent yet */
    @Override
    public void flush() {
        synchronized (lock) {
            count = 0;
            lock.notifyAll();
        }
    }

    @Override
    public int available() {
        synchronized (lock) {
            return ring.length - count;
        }
    }

    @Override
    public boolean isRunning() {
        synchronized (lock) {
            return running;
        }
    }

    @Override
    public boolean isActive() {
        return isRunning();
    }

    @Override
    public AudioFormat getFormat() {
        return RaopMixer.FORMAT;
    }

    @Override
    public int getBufferSize() {
        synchronized (lock) {
            return ring.length;
        }
    }

    @Override
    public int getFramePosition() {
        return (int) getLongFramePosition();
    }

    /** about what is heard now */
    @Override
    public long getLongFramePosition() {
        synchronized (lock) {
            long rest = Math.max(0, sentAt + LATENCY - System.nanoTime());
            return sent == 0 ? 0 : Math.max(0, sent - rest / 1000 * RaopClient.SAMPLE_RATE / 1_000_000);
        }
    }

    @Override
    public long getMicrosecondPosition() {
        return getLongFramePosition() * 1_000_000 / RaopClient.SAMPLE_RATE;
    }

    @Override
    public float getLevel() {
        return AudioSystem.NOT_SPECIFIED;
    }

    @Override
    public Line.Info getLineInfo() {
        return RaopMixer.LINE_INFO;
    }

    @Override
    public Control[] getControls() {
        return new Control[] {gain, mute};
    }

    @Override
    public boolean isControlSupported(Control.Type control) {
        return control == FloatControl.Type.MASTER_GAIN || control == BooleanControl.Type.MUTE;
    }

    @Override
    public Control getControl(Control.Type control) {
        if (!isControlSupported(control))
            throw new IllegalArgumentException("control not supported: " + control);
        return control == BooleanControl.Type.MUTE ? mute : gain;
    }

    @Override
    public void addLineListener(LineListener listener) {
        listeners.add(listener);
    }

    @Override
    public void removeLineListener(LineListener listener) {
        listeners.remove(listener);
    }

    private void fire(LineEvent.Type type) {
        LineEvent event = new LineEvent(this, type, getLongFramePosition());
        listeners.forEach(l -> l.update(event));
    }
}
