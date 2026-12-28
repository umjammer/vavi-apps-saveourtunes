/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 */

package ourtunes.gui;

import java.awt.BorderLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.prefs.Preferences;
import java.util.stream.Stream;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.BooleanControl;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;

import org.dyndns.jkiddo.dmp.model.MediaItem;
import org.dyndns.jkiddo.sound.JoliviaMixer;
import org.dyndns.jkiddo.sound.SongListControl;
import org.dyndns.jkiddo.sound.SongListControlType;
import ourtunes.sound.DaapMixerProvider;
import ourtunes.sound.RaopMixer;
import ourtunes.sound.RaopSourceDataLine;


/**
 * Same as {@link GUI} but consists of java sound lines: songs are read from the {@link TargetDataLine} of
 * a source and written to the {@link SourceDataLine} of an AirPlay client or of this computer.
 * Sources and clients are chosen as mixers.
 * <p>
 * Sources are the DAAP servers in the local network, and "Jolivia", which reads YouTube Music etc. by itself.
 */
public class LineGUI extends JPanel {

    private static final Logger logger = System.getLogger(LineGUI.class.getName());

    private static final AudioFormat FORMAT = new AudioFormat(44100, 16, 2, true, false);

    /** settings remembered for the next launch */
    private static final Preferences prefs = Preferences.userNodeForPackage(LineGUI.class);

    /** the preference key for {@link #volume} */
    private static final String VOLUME = "volume";

    /** where songs come from */
    record Source(Mixer.Info mixer) {
        @Override
        public String toString() {
            return mixer.getName().startsWith(DaapMixerProvider.PREFIX) ?
                    mixer.getName().substring(DaapMixerProvider.PREFIX.length()) : mixer.getName();
        }
    }

    /** what a click does, client is null unless it is sending */
    record Target(String name, Mixer.Info client) {

        Target(Mixer.Info client) {
            this(client.getName().substring(RaopMixer.PREFIX.length()), client);
        }

        @Override
        public String toString() {
            return client == null ? name : "Send to " + name;
        }
    }

    static final Target DOWNLOAD = new Target("Download", null);
    /** by the default output of this computer */
    static final Target PLAY = new Target("Play", null);

    private final DefaultListModel<Source> sourceModel = new DefaultListModel<>();
    final JList<Source> sources = new JList<>(sourceModel);
    private final SongTableModel songs = new SongTableModel();
    final JTable table = new JTable(songs);
    final JComboBox<Target> targets = new JComboBox<>(new Target[] {DOWNLOAD, PLAY});
    final JSlider volume = new JSlider(0, 100, Math.clamp(prefs.getInt(VOLUME, 60), 0, 100));
    final JButton stop = new JButton("Stop");
    final JLabel status = new JLabel(" ");

    /** downloads are done one by one */
    private final ExecutorService downloader = executor("download");
    private final ExecutorService player = executor("player");

    /** where downloaded files go */
    private final Path directory;

    /** the song being played or sent */
    private Future<?> playing;
    /** tells {@link #playing} to stop, an interrupt is not enough because the lines of the jdk swallow it */
    private AtomicBoolean stopped;
    /** the line of the song being played or sent */
    private volatile SourceDataLine output;

    LineGUI(Path directory) {
        super(new BorderLayout(4, 4));
        this.directory = directory;

        sources.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        sources.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting())
                selected(sources.getSelectedValue());
        });

        targets.setSelectedItem(PLAY);

        table.setAutoCreateRowSorter(true);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                int row = table.rowAtPoint(event.getPoint());
                // a double click is also counted as a click
                if (row >= 0 && event.getClickCount() == 1 && SwingUtilities.isLeftMouseButton(event))
                    clicked(songs.list.get(table.convertRowIndexToModel(row)));
            }
        });
        stop.addActionListener(event -> stop());
        // follows the knob while it's moving, but doesn't flood an AirPlay client
        Timer volumeTimer = new Timer(50, event -> {
            SourceDataLine output = this.output;
            if (output != null)
                setVolume(output, volume.getValue());
        });
        volumeTimer.setRepeats(false);
        volume.addChangeListener(event -> {
            if (!volumeTimer.isRunning())
                volumeTimer.start();
            if (!volume.getValueIsAdjusting())
                prefs.putInt(VOLUME, volume.getValue());
        });

        JPanel controls = new JPanel();
        controls.setLayout(new BoxLayout(controls, BoxLayout.X_AXIS));
        controls.add(new JLabel("Click a song to: "));
        controls.add(targets);
        controls.add(Box.createHorizontalStrut(10));
        controls.add(new JLabel("Volume"));
        controls.add(volume);
        controls.add(stop);

        add(controls, BorderLayout.NORTH);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(sources), new JScrollPane(table));
        split.setDividerLocation(200);
        add(split, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
    }

    private static ExecutorService executor(String name) {
        return Executors.newSingleThreadExecutor(Thread.ofPlatform().name(name).daemon().factory());
    }

    /** updates the sources and the clients every 2 seconds */
    void start() {
        status("Select a source");
        Timer timer = new Timer(2000, event -> {
            updateSources();
            updateClients();
        });
        timer.setInitialDelay(0);
        timer.start();
    }

    // sources

    private static Stream<Mixer.Info> mixers(Predicate<String> name) {
        return Arrays.stream(AudioSystem.getMixerInfo()).filter(i -> name.test(i.getName()));
    }

    private void updateSources() {
        List<Source> found = mixers(n -> n.equals(JoliviaMixer.NAME) || n.startsWith(DaapMixerProvider.PREFIX)).map(Source::new).toList();
        for (int i = sourceModel.size() - 1; i >= 0; i--)
            if (!found.contains(sourceModel.get(i)))
                sourceModel.remove(i); // the selection is also cleared
        for (int i = 0; i < found.size(); i++)
            if (i >= sourceModel.size() || !sourceModel.get(i).equals(found.get(i)))
                sourceModel.add(i, found.get(i));
    }

    /** opened */
    private static TargetDataLine open(Source source) throws LineUnavailableException {
        TargetDataLine line = AudioSystem.getTargetDataLine(FORMAT, source.mixer());
        line.open(FORMAT);
        return line;
    }

    private static SongListControl songList(TargetDataLine line) {
        return (SongListControl) line.getControl(SongListControlType.SONG_LIST);
    }

    /** @param source null when nothing is selected */
    private void selected(Source source) {
        songs.set(source, List.of());
        if (source != null)
            Thread.ofPlatform().name("library").daemon().start(() -> load(source));
    }

    private void load(Source source) {
        status("Loading songs of " + source + ", it may take minutes...");
        try (TargetDataLine line = open(source)) {
            List<MediaItem> list = songList(line).getItems();
            SwingUtilities.invokeLater(() -> {
                // another one may have been selected meanwhile
                if (source.equals(sources.getSelectedValue())) {
                    songs.set(source, list);
                    status.setText(list.size() + " songs");
                }
            });
        } catch (Exception e) {
            failed("Could not load songs of " + source, e);
            SwingUtilities.invokeLater(() -> {
                // for trying again by a click
                if (source.equals(sources.getSelectedValue()))
                    sources.clearSelection();
            });
        }
    }

    // clients

    private void updateClients() {
        List<Target> found = Stream.concat(Stream.of(DOWNLOAD, PLAY), mixers(n -> n.startsWith(RaopMixer.PREFIX)).map(Target::new)).toList();
        for (int i = targets.getItemCount() - 1; i >= 0; i--)
            if (!found.contains(targets.getItemAt(i)))
                targets.removeItemAt(i);
        for (int i = 0; i < found.size(); i++)
            if (i >= targets.getItemCount() || !targets.getItemAt(i).equals(found.get(i)))
                targets.insertItemAt(found.get(i), i);
    }

    // songs

    private void clicked(MediaItem song) {
        Source source = songs.source;
        Target target = (Target) targets.getSelectedItem();
        if (target == null)
            return;
        if (target.equals(DOWNLOAD)) {
            downloader.submit(() -> download(source, song));
        } else {
            stop();
            AtomicBoolean stopped = new AtomicBoolean();
            this.stopped = stopped;
            playing = player.submit(() -> play(source, song, target, stopped));
        }
    }

    private void stop() {
        if (playing == null)
            return;
        stopped.set(true);
        playing.cancel(true);
        // releases write and drain
        SourceDataLine output = this.output;
        if (output != null)
            output.stop();
    }

    /** TargetDataLine -> SourceDataLine */
    private void play(Source source, MediaItem song, Target target, AtomicBoolean stopped) {
        status("Loading " + song + "...");
        try (TargetDataLine in = open(source);
             SourceDataLine out = target.client() == null ? AudioSystem.getSourceDataLine(FORMAT)
                     : AudioSystem.getSourceDataLine(FORMAT, target.client())) {
            songList(in).setSelectedItems(List.of(song));
            in.start();
            byte[] buffer = new byte[8192];
            // connect after the song is ready
            int length = in.read(buffer, 0, buffer.length);
            if (length == -1)
                throw new IOException("no audio, see the log");
            if (!stopped.get()) {
                out.open(FORMAT);
                setVolume(out, volume.getValue());
                output = out;
                out.start();
                status("Playing " + song + (target.client() == null ? "" : " on " + target.name()));
                while (length != -1 && !stopped.get()) {
                    out.write(buffer, 0, length);
                    length = in.read(buffer, 0, buffer.length);
                }
                if (!stopped.get())
                    out.drain();
            }
            Thread.interrupted(); // cleared, for closing the lines properly
            status((stopped.get() ? "Stopped " : "Finished ") + song);
        } catch (Exception e) {
            failed("Could not play " + song, e);
        } finally {
            output = null;
        }
    }

    /** @param value 0 ~ 100, 0 is mute */
    private static void setVolume(SourceDataLine line, int value) {
        if (line.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
            FloatControl gain = (FloatControl) line.getControl(FloatControl.Type.MASTER_GAIN);
            // the range of a client is its volume, the one of a local line is -80 ~ +6 dB, so 100 is 0 dB there
            float db = line instanceof RaopSourceDataLine ?
                    gain.getMinimum() + (gain.getMaximum() - gain.getMinimum()) * value / 100 :
                    (float) (20 * Math.log10(Math.max(value, 1) / 100.0));
            gain.setValue(Math.clamp(db, gain.getMinimum(), gain.getMaximum()));
        }
        if (line.isControlSupported(BooleanControl.Type.MUTE)) {
            BooleanControl mute = (BooleanControl) line.getControl(BooleanControl.Type.MUTE);
            if (mute.getValue() != (value == 0)) // every set is a request to a client
                mute.setValue(value == 0);
        }
    }

    /** TargetDataLine -> wav file */
    private void download(Source source, MediaItem song) {
        status("Downloading " + song + "...");
        try {
            Files.createDirectories(directory);
            Path part = directory.resolve("ourtunes-" + System.nanoTime() + ".part");
            Path file;
            try (TargetDataLine in = open(source)) {
                songList(in).setSelectedItems(List.of(song));
                in.start();
                AudioSystem.write(new AudioInputStream(in), AudioFileFormat.Type.WAVE, part.toFile());
                if (in.getLongFramePosition() == 0)
                    throw new IOException("no audio, see the log");
                file = unused(directory, song.toString().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_"));
                Files.move(part, file);
            } finally {
                Files.deleteIfExists(part);
            }
            status("Downloaded " + file);
        } catch (Exception e) {
            failed("Could not download " + song, e);
        }
    }

    /** never overwrites */
    private static Path unused(Path directory, String name) {
        Path file = directory.resolve(name + ".wav");
        for (int i = 2; Files.exists(file); i++)
            file = directory.resolve(name + " (" + i + ").wav");
        return file;
    }

    private void failed(String message, Exception e) {
        logger.log(Level.ERROR, message + ": " + e, e);
        status(message + ": " + e.getMessage());
    }

    private void status(String text) {
        SwingUtilities.invokeLater(() -> status.setText(text));
    }

    private static class SongTableModel extends AbstractTableModel {

        private static final String[] columns = {"Title", "Artist", "Album"};

        /** the source the songs belong to */
        private Source source;
        private List<MediaItem> list = List.of();

        private void set(Source source, List<MediaItem> list) {
            this.source = source;
            this.list = list;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return list.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return String.class;
        }

        @Override
        public Object getValueAt(int row, int column) {
            MediaItem song = list.get(row);
            return switch (column) {
                case 0 -> song.getItemName();
                case 1 -> song.getSongArtist();
                default -> song.getSongAlbum();
            };
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            LineGUI gui = new LineGUI(Path.of(System.getProperty("user.home"), "Music", "ourTunes"));
            JFrame frame = new JFrame("ourTunes");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.add(gui);
            frame.setSize(800, 600);
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
            gui.start();
        });
    }
}
