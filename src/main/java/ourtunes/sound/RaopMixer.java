/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 */

package ourtunes.sound;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Control;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Line;
import javax.sound.sampled.LineListener;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;

import ourtunes.net.RaopClient;


/**
 * An AirPlay client. Its {@link SourceDataLine} sends audio to it.
 */
public class RaopMixer implements Mixer {

    /** the name of a mixer is this and the name of the client */
    public static final String PREFIX = "AirPlay: ";

    /** the only format RAOP accepts */
    static final AudioFormat FORMAT = new AudioFormat(RaopClient.SAMPLE_RATE, 16, 2, true, false);

    static final DataLine.Info LINE_INFO = new DataLine.Info(SourceDataLine.class, new AudioFormat[] {FORMAT},
                                                             AudioSystem.NOT_SPECIFIED, AudioSystem.NOT_SPECIFIED);

    private final Info info;
    private final List<RaopSourceDataLine> openLines = new CopyOnWriteArrayList<>();
    /** a client may come back with another address */
    private volatile InetSocketAddress address;
    private volatile boolean available;

    RaopMixer(String name) {
        info = new Info(PREFIX + name, "ourtunes", "AirPlay client", "0.0.2") {};
    }

    void setAddress(InetAddress address, int port) {
        this.address = new InetSocketAddress(address, port);
        available = true;
    }

    void setAvailable(boolean available) {
        this.available = available;
    }

    boolean isAvailable() {
        return available;
    }

    RaopClient connect() throws IOException {
        InetSocketAddress address = this.address;
        return new RaopClient(address.getAddress(), address.getPort());
    }

    void opened(RaopSourceDataLine line) {
        openLines.add(line);
    }

    void closed(RaopSourceDataLine line) {
        openLines.remove(line);
    }

    @Override
    public Info getMixerInfo() {
        return info;
    }

    @Override
    public Line.Info[] getSourceLineInfo() {
        return new Line.Info[] {LINE_INFO};
    }

    @Override
    public Line.Info[] getTargetLineInfo() {
        return new Line.Info[0];
    }

    @Override
    public Line.Info[] getSourceLineInfo(Line.Info info) {
        return isLineSupported(info) ? getSourceLineInfo() : new Line.Info[0];
    }

    @Override
    public Line.Info[] getTargetLineInfo(Line.Info info) {
        return new Line.Info[0];
    }

    @Override
    public boolean isLineSupported(Line.Info info) {
        return info.matches(LINE_INFO);
    }

    @Override
    public Line getLine(Line.Info info) {
        if (!isLineSupported(info))
            throw new IllegalArgumentException("line not supported: " + info);
        return new RaopSourceDataLine(this, info instanceof DataLine.Info i ? i.getMaxBufferSize() : AudioSystem.NOT_SPECIFIED);
    }

    /** a client plays one stream at a time */
    @Override
    public int getMaxLines(Line.Info info) {
        return isLineSupported(info) ? 1 : 0;
    }

    @Override
    public Line[] getSourceLines() {
        return openLines.toArray(Line[]::new);
    }

    @Override
    public Line[] getTargetLines() {
        return new Line[0];
    }

    @Override
    public void synchronize(Line[] lines, boolean maintainSync) {
        throw new IllegalArgumentException("synchronization is not supported");
    }

    @Override
    public void unsynchronize(Line[] lines) {
        throw new IllegalArgumentException("synchronization is not supported");
    }

    @Override
    public boolean isSynchronizationSupported(Line[] lines, boolean maintainSync) {
        return false;
    }

    // as a line, the mixer itself has no resource

    @Override
    public Line.Info getLineInfo() {
        return new Line.Info(Mixer.class);
    }

    @Override
    public void open() {
    }

    @Override
    public void close() {
        openLines.forEach(Line::close);
    }

    @Override
    public boolean isOpen() {
        return !openLines.isEmpty();
    }

    @Override
    public Control[] getControls() {
        return new Control[0];
    }

    @Override
    public boolean isControlSupported(Control.Type control) {
        return false;
    }

    @Override
    public Control getControl(Control.Type control) {
        throw new IllegalArgumentException("control not supported: " + control);
    }

    @Override
    public void addLineListener(LineListener listener) {
    }

    @Override
    public void removeLineListener(LineListener listener) {
    }
}
