package ourtunes.net;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ourtunes.net.DaapClient.Track;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;


public class DaapClientTest {

    HttpServer server;
    DaapClient client;

    @BeforeEach
    void setup() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
        client = new DaapClient("127.0.0.1", server.getAddress().getPort());
    }

    @AfterEach
    void teardown() {
        server.stop(0);
    }

    /** a library which has a song */
    public static void serveLibrary(HttpServer server, byte[] song) throws IOException {
        serve(server, "/login", chunk("mlog", chunk("mlid", 5)));
        serve(server, "/databases", chunk("avdb", chunk("mlcl", chunk("mlit", chunk("miid", 7)))));
        serve(server, "/databases/7/items", chunk("adbs", chunk("mlcl",
                chunk("mlit", chunk("miid", 3), chunk("minm", "曲"), chunk("asar", "artist"), chunk("asfm", "m4a")))));
        serve(server, "/databases/7/items/3.m4a", song);
    }

    void serve(String path, byte[] body) {
        serve(server, path, body);
    }

    static void serve(HttpServer server, String path, byte[] body) {
        server.createContext(path, exchange -> {
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
    }

    static byte[] chunk(String code, byte[]... values) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (byte[] value : values)
            body.write(value);
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(result);
        out.writeBytes(code);
        out.writeInt(body.size());
        body.writeTo(out);
        return result.toByteArray();
    }

    static byte[] chunk(String code, int value) throws IOException {
        return chunk(code, ByteBuffer.allocate(4).putInt(value).array());
    }

    static byte[] chunk(String code, String value) throws IOException {
        return chunk(code, value.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void name() throws Exception {
        serve("/server-info", chunk("msrv", chunk("mstt", 200), chunk("minm", "ライブラリ")));
        assertEquals("ライブラリ", client.getName());
    }

    @Test
    void tracks() throws Exception {
        serve("/login", chunk("mlog", chunk("mstt", 200), chunk("mlid", -2)));
        serve("/databases", chunk("avdb", chunk("mlcl", chunk("mlit", chunk("miid", 7)))));
        serve("/databases/7/items", chunk("adbs", chunk("mstt", 200), chunk("mlcl",
                chunk("mlit", chunk("mikd", new byte[] {2}), chunk("miid", 1), chunk("minm", "曲"),
                      chunk("asar", "artist"), chunk("asal", "album"), chunk("asfm", "m4a")),
                chunk("mlit", chunk("miid", 2), chunk("minm", "no tags")))));
        assertEquals(List.of(new Track(1, "曲", "artist", "album", "m4a"),
                             new Track(2, "no tags", "", "", "")), client.getTracks());
    }

    @Test
    void notDaap() {
        serve("/server-info", "<html>hello, world</html>".getBytes(StandardCharsets.US_ASCII));
        assertThrows(IOException.class, client::getName);
    }

    @Test
    void download() throws Exception {
        byte[] song = new byte[200_000];
        new java.util.Random(1).nextBytes(song);
        serve("/login", chunk("mlog", chunk("mlid", 5)));
        serve("/databases", chunk("avdb", chunk("mlcl", chunk("mlit", chunk("miid", 7)))));
        serve("/databases/7/items/3.m4a", song);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        java.util.concurrent.atomic.AtomicInteger last = new java.util.concurrent.atomic.AtomicInteger();
        client.download(new Track(3, "title", "artist", "album", "m4a"), out, last::set);
        assertArrayEquals(song, out.toByteArray());
        assertEquals(100, last.get());
    }
}
