/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 */

package ourtunes.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;


/**
 * A minimal DAAP client: gets the name and the songs of a library.
 */
public class DaapClient {

    /** the port iTunes shares its library on */
    public static final int DEFAULT_PORT = 3689;

    private static final int CONNECT_TIMEOUT = 5_000;

    /** a server may hold the response until its library is loaded */
    private static final int READ_TIMEOUT = 300_000;

    /** A song in a library, missing fields are empty strings. */
    public record Track(int id, String title, String artist, String album, String format) {
    }

    private final String host;

    private final int port;

    public DaapClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    /** @return the library name */
    public String getName() throws IOException {
        String name = string(child(get("/server-info"), "msrv"), "minm");
        return name.isEmpty() ? host + ":" + port : name;
    }

    /** @return all songs in the first database, which is the library itself */
    public List<Track> getTracks() throws IOException {
        String query = login();
        try {
            int database = database(query);
            ByteBuffer items = child(get("/databases/" + database + "/items?" + query +
                    "&meta=dmap.itemid,dmap.itemname,daap.songartist,daap.songalbum,daap.songformat"), "adbs");
            List<Track> tracks = new ArrayList<>();
            ByteBuffer listing = child(items, "mlcl");
            while (listing.remaining() >= 8) {
                String code = code(listing);
                ByteBuffer item = value(listing);
                if (code.equals("mlit"))
                    tracks.add(new Track(integer(item, "miid"),
                                         string(item, "minm"),
                                         string(item, "asar"),
                                         string(item, "asal"),
                                         string(item, "asfm")));
            }
            return tracks;
        } finally {
            logout(query);
        }
    }

    /**
     * Get the audio file of a song.
     *
     * @param progress receives percentage, not called when the server doesn't tell the size
     */
    public void download(Track track, OutputStream out, IntConsumer progress) throws IOException {
        String query = login();
        try {
            String format = track.format().isEmpty() ? "mp3" : track.format();
            HttpURLConnection connection = open("/databases/" + database(query) + "/items/" +
                    Integer.toUnsignedString(track.id()) + "." + format + "?" + query);
            try (InputStream in = connection.getInputStream()) {
                long total = connection.getContentLengthLong();
                long done = 0;
                int percent = -1;
                byte[] buffer = new byte[0x10000];
                int length;
                while ((length = in.read(buffer)) != -1) {
                    out.write(buffer, 0, length);
                    done += length;
                    if (total > 0 && percent != (int) (done * 100 / total)) {
                        percent = (int) (done * 100 / total);
                        progress.accept(percent);
                    }
                }
                if (total >= 0 && done != total)
                    throw new IOException("connection closed at " + done + " of " + total + " bytes");
            } finally {
                connection.disconnect();
            }
        } finally {
            logout(query);
        }
    }

    /** @return the query part every request needs */
    private String login() throws IOException {
        int session = integer(child(get("/login"), "mlog"), "mlid");
        return "session-id=" + Integer.toUnsignedString(session) + "&revision-number=1";
    }

    private void logout(String query) {
        try {
            get("/logout?" + query);
        } catch (IOException ignored) {
            // the session expires on the server anyway
        }
    }

    /** @return id of the first database, which is the library itself */
    private int database(String query) throws IOException {
        ByteBuffer databases = child(child(get("/databases?" + query), "avdb"), "mlcl");
        return integer(child(databases, "mlit"), "miid");
    }

    private ByteBuffer get(String path) throws IOException {
        HttpURLConnection connection = open(path);
        try (InputStream in = connection.getInputStream()) {
            return ByteBuffer.wrap(in.readAllBytes());
        } finally {
            connection.disconnect();
        }
    }

    private HttpURLConnection open(String path) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL("http", host, port, path).openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT);
        connection.setReadTimeout(READ_TIMEOUT);
        connection.setRequestProperty("Client-DAAP-Version", "3.12");
        int status = connection.getResponseCode();
        if (status / 100 != 2) {
            connection.disconnect();
            throw new IOException("HTTP " + status + " for " + path.replaceFirst("\\?.*", ""));
        }
        return connection;
    }

    // DMAP: 4 bytes code, 4 bytes length, value. containers have chunks as their value.

    private static String code(ByteBuffer b) {
        byte[] code = new byte[4];
        b.get(code);
        return new String(code, StandardCharsets.ISO_8859_1);
    }

    /** reads the length and the value, and moves to the next chunk */
    private static ByteBuffer value(ByteBuffer b) throws IOException {
        int length = b.getInt();
        if (length < 0 || length > b.remaining())
            throw new IOException("broken dmap chunk, length: " + length);
        ByteBuffer value = b.slice(b.position(), length);
        b.position(b.position() + length);
        return value;
    }

    /** @return null when not found */
    private static ByteBuffer find(ByteBuffer container, String code) throws IOException {
        ByteBuffer b = container.duplicate();
        while (b.remaining() >= 8) {
            String c = code(b);
            ByteBuffer value = value(b);
            if (c.equals(code))
                return value;
        }
        return null;
    }

    private static ByteBuffer child(ByteBuffer container, String code) throws IOException {
        ByteBuffer value = find(container, code);
        if (value == null)
            throw new IOException("not a daap response, no " + code);
        return value;
    }

    private static int integer(ByteBuffer container, String code) throws IOException {
        ByteBuffer value = child(container, code);
        if (value.remaining() != 4)
            throw new IOException("broken dmap integer: " + code);
        return value.getInt();
    }

    private static String string(ByteBuffer container, String code) throws IOException {
        ByteBuffer value = find(container, code);
        return value == null ? "" : StandardCharsets.UTF_8.decode(value).toString();
    }
}
