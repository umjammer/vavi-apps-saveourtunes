/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 */

package ourtunes.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.channels.ClosedByInterruptException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.jmdns.ServiceEvent;
import javax.jmdns.ServiceInfo;
import javax.jmdns.ServiceListener;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.LineBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.AbstractTableModel;

import ourtunes.Shared;
import ourtunes.music.PcmDecoder;
import ourtunes.net.DaapClient;
import ourtunes.net.DaapClient.Track;
import ourtunes.net.RaopClient;


/**
 * Lists the songs of the selected library. A click on a song downloads it, or sends it to the
 * AirPlay receiver which is selected in the combo box.
 */
class SongsPanel extends JPanel implements ServiceListener {

    private static final Logger logger = System.getLogger(SongsPanel.class.getName());

    /** what a click does, null address is download */
    record Target(String name, InetAddress address, int port) {
        @Override
        public String toString() {
            return address == null ? name : "Send to " + name;
        }
    }

    /** the configuration key for {@link #volume} */
    private static final String VOLUME = "volume";

    static final Target DOWNLOAD = new Target("Download", null, 0);

    private final OurTunesPanel panel;

    private final TrackTableModel tracks = new TrackTableModel();

    final JTable table = new JTable(tracks);

    final JComboBox<Target> targets = new JComboBox<>(new Target[] {DOWNLOAD});

    private final JSlider volume = new JSlider(0, 100, 60);

    /** the library the songs belong to */
    private DaapClient client;

    /** downloads are done one by one */
    private final ExecutorService downloader = executor("download");

    private final ExecutorService player = executor("airplay");

    /** one thread, for keeping the order */
    private final ExecutorService volumeSender = executor("airplay-volume");

    /** the song being sent */
    private Future<?> playing;

    private volatile RaopClient receiver;

    SongsPanel(OurTunesPanel panel) {
        super(new BorderLayout());
        this.panel = panel;

        table.setAutoCreateRowSorter(true);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                int row = table.rowAtPoint(event.getPoint());
                // a double click is also counted as a click
                if (row >= 0 && event.getClickCount() == 1 && SwingUtilities.isLeftMouseButton(event))
                    clicked(tracks.list.get(table.convertRowIndexToModel(row)));
            }
        });

        JButton stop = new JButton("Stop");
        stop.addActionListener(event -> stop());
        // follows the knob while it's moving, but doesn't flood the receiver
        Timer volumeTimer = new Timer(50, event -> {
            RaopClient receiver = this.receiver;
            if (receiver != null) {
                double db = decibel();
                volumeSender.submit(() -> {
                    try {
                        receiver.setVolume(db);
                    } catch (IOException e) {
                        logger.log(Level.DEBUG, e.getMessage(), e);
                    }
                });
            }
        });
        volumeTimer.setRepeats(false);
        volume.addChangeListener(event -> {
            if (!volumeTimer.isRunning())
                volumeTimer.start();
        });

        JPanel controls = new JPanel();
        controls.setLayout(new BoxLayout(controls, BoxLayout.X_AXIS));
        controls.add(new JLabel("Click a song to: "));
        controls.add(targets);
        controls.add(Box.createHorizontalStrut(10));
        controls.add(new JLabel("AirPlay volume"));
        controls.add(volume);
        controls.add(stop);

        add(controls, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        setBorder(BorderFactory.createTitledBorder(new LineBorder(Color.GREEN, 1, true),
                                                   "Songs",
                                                   TitledBorder.LEFT,
                                                   TitledBorder.TOP,
                                                   new Font("Arial", Font.ITALIC | Font.BOLD, 12)));
    }

    /** Restore the volume of the last launch and remember changes from now on, call after the configuration is set. */
    void restoreVolume() {
        String value = Shared.getProperty(VOLUME);
        if (value != null) {
            try {
                volume.setValue(Integer.parseInt(value)); // limited to the range by the slider
            } catch (NumberFormatException e) {
                logger.log(Level.WARNING, "wrong volume in the configuration: " + value);
            }
        }
        volume.addChangeListener(event -> Shared.setProperty(VOLUME, String.valueOf(volume.getValue())));
    }

    private static ExecutorService executor(String name) {
        return Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    void setTracks(DaapClient client, List<Track> list) {
        this.client = client;
        tracks.list = list;
        tracks.fireTableDataChanged();
    }

    private void clicked(Track track) {
        DaapClient client = this.client;
        Target target = (Target) targets.getSelectedItem();
        if (client == null || target == null)
            return;
        if (target.address() == null) {
            downloader.submit(() -> download(client, track));
        } else {
            double db = decibel();
            stop();
            playing = player.submit(() -> play(client, track, target, db));
        }
    }

    private void stop() {
        if (playing != null)
            playing.cancel(true);
    }

    /** -30dB is the minimum of AirPlay, -144dB is mute */
    private double decibel() {
        return volume.getValue() == 0 ? -144 : volume.getValue() * 0.3 - 30;
    }

    private void download(DaapClient client, Track track) {
        try {
            Path directory = Path.of(Shared.getProperty("home"));
            Files.createDirectories(directory);
            // not createTempFile, that makes a file only the owner can read
            Path part = directory.resolve("ourtunes-" + System.nanoTime() + ".part");
            Path file;
            try {
                fetch(client, track, part, "Downloading");
                String extension = track.format().isEmpty() ? "mp3" : track.format();
                file = unused(directory.resolve(
                        Shared.formatFileName(panel.getFmtText(), track.artist(), track.title(), extension)));
                Files.move(part, file);
            } finally {
                Files.deleteIfExists(part);
            }
            status("green", "Downloaded " + file);
        } catch (Exception e) {
            failed("Could not download", track, e);
        }
    }

    /** never overwrites, the user's format might make the same name for different songs */
    private static Path unused(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; Files.exists(file); i++)
            file = file.resolveSibling(base + " (" + i + ")" + extension);
        return file;
    }

    private void play(DaapClient client, Track track, Target target, double db) {
        try {
            Path file = Files.createTempFile("ourtunes", "." + (track.format().isEmpty() ? "mp3" : track.format()));
            Path pcm = Files.createTempFile("ourtunes", ".pcm");
            try {
                fetch(client, track, file, "Loading");
                if (Thread.interrupted())
                    throw new InterruptedException();
                PcmDecoder.decode(file, pcm);
                try (RaopClient receiver = new RaopClient(target.address(), target.port());
                     InputStream in = new java.io.BufferedInputStream(Files.newInputStream(pcm))) {
                    this.receiver = receiver;
                    status("green", "Playing " + describe(track) + " on " + target.name());
                    receiver.play(in, db);
                } finally {
                    this.receiver = null;
                }
                status("green", "Finished " + describe(track));
            } finally {
                Files.deleteIfExists(file);
                Files.deleteIfExists(pcm);
            }
        } catch (InterruptedException | ClosedByInterruptException e) {
            status("green", "Stopped " + describe(track));
        } catch (Exception e) {
            failed("Could not play", track, e);
        }
    }

    private void fetch(DaapClient client, Track track, Path file, String verb) throws IOException {
        status("green", verb + " " + describe(track) + "...");
        try (OutputStream out = Files.newOutputStream(file)) {
            client.download(track, out, percent -> {
                if (percent % 10 == 0)
                    status("green", verb + " " + describe(track) + "... " + percent + "%");
            });
        }
    }

    private void failed(String message, Track track, Exception e) {
        logger.log(Level.ERROR, message + " " + describe(track) + ": " + e, e);
        status("red", message + " " + describe(track) + ": " + e.getMessage());
    }

    private static String describe(Track track) {
        return track.artist().isEmpty() ? track.title() : track.artist() + " - " + track.title();
    }

    private void status(String color, String text) {
        // the lock is held while a song of iTunes passes through
        if (panel.isStatusAvailable())
            panel.setStatus("<p style=\"color:" + color + "\">" +
                            text.replace("&", "&amp;").replace("<", "&lt;") + "</p>");
    }

    // AirPlay receivers

    @Override
    public void serviceAdded(ServiceEvent event) {
        // serviceResolved follows
    }

    @Override
    public void serviceRemoved(ServiceEvent event) {
        String name = name(event);
        SwingUtilities.invokeLater(() -> remove(name));
    }

    @Override
    public void serviceResolved(ServiceEvent event) {
        ServiceInfo info = event.getInfo();
        InetAddress[] addresses = info.getInetAddresses();
        if (addresses.length == 0 || info.getPort() == 0 || !isSupported(info.getPropertyString("et"), info.getPropertyString("pw")))
            return;
        InetAddress address = addresses[0];
        for (InetAddress a : addresses)
            if (a instanceof Inet4Address) {
                address = a;
                break;
            }
        Target target = new Target(name(event), address, info.getPort());
        SwingUtilities.invokeLater(() -> {
            Target selected = (Target) targets.getSelectedItem();
            for (int i = 0; i < targets.getItemCount(); i++)
                if (targets.getItemAt(i).equals(target))
                    return;
            remove(target.name());
            targets.addItem(target);
            if (selected != null && selected.address() != null && selected.name().equals(target.name()))
                targets.setSelectedItem(target);
        });
    }

    /**
     * @param encryptions comma separated, 1 is RSA. AirPlay 2 only devices (including macOS) don't have it
     * @param password "true" when a password is needed
     */
    static boolean isSupported(String encryptions, String password) {
        return encryptions != null && List.of(encryptions.split(",")).contains("1") && !"true".equals(password);
    }

    private void remove(String name) {
        for (int i = targets.getItemCount() - 1; i > 0; i--)
            if (targets.getItemAt(i).name().equals(name))
                targets.removeItemAt(i);
    }

    /** the instance name is "hardware address@name" */
    private static String name(ServiceEvent event) {
        return event.getName().substring(event.getName().indexOf('@') + 1);
    }

    private static class TrackTableModel extends AbstractTableModel {

        private static final String[] columns = {"Title", "Artist", "Album", "Format"};

        private List<Track> list = List.of();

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
            Track track = list.get(row);
            return switch (column) {
                case 0 -> track.title();
                case 1 -> track.artist();
                case 2 -> track.album();
                default -> track.format();
            };
        }
    }
}
