package ourtunes.net;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;


public class RaopClientTest {

    /** reads bits of a big endian bit stream */
    static int bits(byte[] data, int position, int count) {
        int value = 0;
        for (int i = position; i < position + count; i++)
            value = value << 1 | data[i / 8] >> 7 - i % 8 & 1;
        return value;
    }

    @Test
    void alac() {
        byte[] samples = {0x34, 0x12, (byte) 0xcd, (byte) 0xab, (byte) 0xff, 0x7f, 0x00, (byte) 0x80};
        byte[] frame = RaopClient.alac(samples);
        assertEquals(1, bits(frame, 0, 3)); // stereo
        assertEquals(0, bits(frame, 3, 19));
        assertEquals(1, bits(frame, 22, 1)); // not compressed
        assertEquals(0x1234, bits(frame, 23, 16));
        assertEquals(0xabcd, bits(frame, 39, 16));
        assertEquals(0x7fff, bits(frame, 55, 16));
        assertEquals(0x8000, bits(frame, 71, 16));
        assertEquals(7, bits(frame, 87, 3)); // end
    }

    /** a receiver which answers every request */
    public static class Receiver implements AutoCloseable {
        public final ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        public final DatagramSocket audio = new DatagramSocket(0, InetAddress.getLoopbackAddress());
        final DatagramSocket control = new DatagramSocket(0, InetAddress.getLoopbackAddress());
        public final List<String> methods = new CopyOnWriteArrayList<>();
        final CompletableFuture<Integer> senderControlPort = new CompletableFuture<>();

        public Receiver(String status) throws IOException {
            audio.setSoTimeout(5000);
            control.setSoTimeout(5000);
            Thread thread = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                    String line;
                    while ((line = in.readLine()) != null) {
                        String method = line.split(" ")[0];
                        int length = 0;
                        while (!(line = in.readLine()).isEmpty()) {
                            if (line.startsWith("Content-Length: "))
                                length = Integer.parseInt(line.substring(16));
                            if (line.startsWith("Transport: "))
                                senderControlPort.complete(Integer.parseInt(line.replaceFirst(".*control_port=(\\d+).*", "$1")));
                        }
                        in.skip(length);
                        methods.add(method);
                        socket.getOutputStream().write(("RTSP/1.0 " + status + "\r\nSession: 1\r\n" +
                                "Transport: RTP/AVP/UDP;unicast;server_port=" + audio.getLocalPort() +
                                ";control_port=" + control.getLocalPort() + "\r\n\r\n").getBytes());
                    }
                } catch (IOException e) {
                    // closed
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        @Override
        public void close() throws IOException {
            server.close();
            audio.close();
            control.close();
        }
    }

    static ByteBuffer receive(DatagramSocket socket) throws IOException {
        DatagramPacket packet = new DatagramPacket(new byte[2048], 2048);
        socket.receive(packet);
        return ByteBuffer.wrap(packet.getData(), 0, packet.getLength());
    }

    @Test
    void sendsAudioAndResends() throws Exception {
        try (Receiver receiver = new Receiver("200 OK");
             RaopClient client = new RaopClient(InetAddress.getLoopbackAddress(), receiver.server.getLocalPort())) {
            Thread player = new Thread(() -> {
                try {
                    client.play(new ByteArrayInputStream(new byte[100_000]), -10);
                } catch (IOException | InterruptedException e) {
                    // stopped
                }
            });
            player.start();

            ByteBuffer first = receive(receiver.audio);
            ByteBuffer second = receive(receiver.audio);
            assertEquals(12 + RaopClient.alac(new byte[1408]).length, first.remaining());
            assertEquals(0, first.getShort(2));
            assertEquals(1, second.getShort(2));
            assertEquals(352, second.getInt(4) - first.getInt(4));
            assertEquals(0x54, receive(receiver.control).get(1) & 0x7f); // sync

            // ask for the first packet again
            byte[] request = {(byte) 0x80, (byte) 0xd5, 0, 1, 0, 0, 0, 1};
            receiver.control.send(new DatagramPacket(request, request.length, InetAddress.getLoopbackAddress(),
                                                     receiver.senderControlPort.get(5, TimeUnit.SECONDS)));
            ByteBuffer resent;
            do {
                resent = receive(receiver.control);
            } while ((resent.get(1) & 0x7f) != 0x56);
            byte[] body = new byte[resent.remaining() - 4];
            resent.position(4).get(body);
            byte[] original = new byte[first.remaining()];
            first.get(original);
            assertArrayEquals(original, body);

            player.interrupt();
            player.join(5000);
            assertEquals(List.of("ANNOUNCE", "SETUP", "RECORD", "SET_PARAMETER"), receiver.methods.subList(0, 4));
            assertEquals("FLUSH", receiver.methods.get(receiver.methods.size() - 1));
        }
    }

    @Test
    void refused() throws Exception {
        try (Receiver receiver = new Receiver("453 Not Enough Bandwidth")) {
            assertThrows(IOException.class,
                         () -> new RaopClient(InetAddress.getLoopbackAddress(), receiver.server.getLocalPort()));
        }
    }
}
