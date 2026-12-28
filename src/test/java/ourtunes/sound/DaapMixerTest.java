package ourtunes.sound;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.TargetDataLine;

import com.sun.net.httpserver.HttpServer;
import org.dyndns.jkiddo.dmp.model.MediaItem;
import org.dyndns.jkiddo.sound.JoliviaMixer;
import org.dyndns.jkiddo.sound.SongListControl;
import org.dyndns.jkiddo.sound.SongListControlType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import ourtunes.net.DaapClient;
import ourtunes.net.DaapClientTest;

import static org.junit.jupiter.api.Assertions.assertEquals;


/** a DAAP server as a source of java sound */
class DaapMixerTest {

    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void playSongOfServer() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        DaapClientTest.serveLibrary(server, Files.readAllBytes(Path.of("src/test/resources/audio/fragmented.m4a")));
        server.start();
        AudioFormat format = new AudioFormat(44100, 16, 2, true, false);
        JoliviaMixer mixer = new JoliviaMixer("DAAP: test",
                new DaapMusicStoreReader("test", new DaapClient("127.0.0.1", server.getAddress().getPort())));
        try (TargetDataLine line = (TargetDataLine) mixer.getLine(mixer.getTargetLineInfo()[0])) {
            line.open(format);
            List<MediaItem> songs = ((SongListControl) line.getControl(SongListControlType.SONG_LIST)).getItems();
            assertEquals("曲 - artist", songs.getFirst().toString());
            line.start();
            byte[] buffer = new byte[44100 * 4 * 3];
            assertEquals(1, line.read(buffer, 0, buffer.length) / 4 / 44100., 0.1);
        } finally {
            server.stop(0);
        }
    }
}
