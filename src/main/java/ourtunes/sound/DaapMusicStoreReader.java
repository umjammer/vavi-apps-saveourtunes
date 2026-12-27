/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 */

package ourtunes.sound;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.dyndns.jkiddo.dmp.chunks.media.Listing;
import org.dyndns.jkiddo.dmp.model.MediaItem;
import org.dyndns.jkiddo.logic.interfaces.IMusicStoreReader;
import ourtunes.net.DaapClient;
import ourtunes.net.DaapClient.Track;


/**
 * Reads the songs which a DAAP server shares.
 */
class DaapMusicStoreReader implements IMusicStoreReader {

    private final String name;
    private final DaapClient client;
    private final Map<String, Track> tracks = new ConcurrentHashMap<>();

    DaapMusicStoreReader(String name, DaapClient client) {
        this.name = name;
        this.client = client;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public Collection<MediaItem> readTunes() throws IOException {
        List<MediaItem> items = new ArrayList<>();
        for (Track track : client.getTracks()) {
            String id = Integer.toUnsignedString(track.id());
            tracks.put(id, track);
            MediaItem item = new MediaItem();
            item.setExternalIdentifer(id);
            item.setItemName(track.title());
            item.setSongArtist(track.artist());
            item.setSongAlbum(track.album());
            items.add(item);
        }
        return items;
    }

    /** a song needs a session, so it's downloaded into a temporary file, which is deleted by closing the stream */
    @Override
    public InputStream openTune(String tuneIdentifier) throws IOException {
        Track track = tracks.get(tuneIdentifier);
        if (track == null)
            throw new IOException("no such song: " + tuneIdentifier);
        Path file = Files.createTempFile("ourtunes", null);
        try {
            try (OutputStream out = Files.newOutputStream(file)) {
                client.download(track, out, percent -> {});
            }
            return Files.newInputStream(file, StandardOpenOption.DELETE_ON_CLOSE);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(file);
            throw e;
        }
    }

    @Override
    public URI getTune(String tuneIdentifier) {
        throw new UnsupportedOperationException("use openTune");
    }

    /** only for sharing by Jolivia */
    @Override
    public void readTunesMemoryOptimized(Listing listing, Map<Long, String> map) {
        throw new UnsupportedOperationException();
    }
}
