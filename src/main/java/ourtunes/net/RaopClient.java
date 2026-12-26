/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 */

package ourtunes.net;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.SecureRandom;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;


/**
 * Sends audio to an AirPlay 1 (RAOP) receiver, e.g. vavi-sound-airplay, shairport or AirPort Express.
 * <p>
 * RTSP over tcp controls the session, the audio is sent as rtp packets of AES encrypted ALAC over udp.
 * The receiver asks for our clock at the timing port, and for lost packets at the control port.
 */
public class RaopClient implements AutoCloseable {

    public static final String SERVICE_TYPE = "_raop._tcp.local.";

    /** 44100Hz, 16bit, stereo, little endian */
    public static final int SAMPLE_RATE = 44100;
    private static final int FRAME_SIZE = 4;

    private static final int FRAMES_PER_PACKET = 352;
    private static final int PACKET_BYTES = FRAMES_PER_PACKET * FRAME_SIZE;

    /**
     * How many packets are sent ahead of the playback (2.8 seconds). vavi-sound-airplay (and other shairport
     * descendants) starts playing when it has 282 packets, and overruns at 512.
     */
    private static final int LEAD = 350;

    /** the playback position we tell is behind of the clock by this */
    private static final int DELAY_FRAMES = SAMPLE_RATE / 2;

    /** about a second */
    private static final int SYNC_INTERVAL = 126;

    /** sent after the audio, a receiver may drop its buffer at the end of a session */
    private static final int TRAILING_SILENCE = SYNC_INTERVAL;

    /** packets kept for resending, more than LEAD */
    private static final int HISTORY = 1024;

    private static final int TIMEOUT = 10_000;

    /** seconds between 1900 and 1970 */
    private static final long NTP_EPOCH_OFFSET = 2_208_988_800L;

    /** the public key of AirPort Express, every AirPlay 1 receiver has its private key */
    private static final String MODULUS =
            "59dE8qLieItsH1WgjrcFRKj6eUWqi+bGLOX1HL3U3GhC/j0Qg90u3sG/1CUtwC5vOYvfDmFI6oSFXi5ELabWJmT2dK" +
            "HzBJKa3k9ok+8t9ucRqMd6DZHJ2YCCLlDRKSKv6kDqnw4UwPdpOMXziC/AMj3Z/lUVX1G7WSHCAWKf1zNS1eLvqr+b" +
            "oEjXuBOitnZ/bDzPHrTOZz0Dew0uowxf/+sG+NCK3eQJVxqcaJ/vEHKIVd2M+5qL71yJQ+87X6oV3eaYvt3zWZYD6z" +
            "5vYTcrtij2VZ9Zmni/UAaHqn9JdsBWLUEpVviYnhimNVvYFZeCXg/IdTQ+x4IRdiXNv5hEew==";

    private final SecureRandom random = new SecureRandom();
    private final byte[] aesKey = new byte[16];
    private final byte[] aesIv = new byte[16];

    private final InetAddress address;
    private final Socket socket = new Socket();
    private final InputStream in;
    private final DatagramSocket audio;
    private final DatagramSocket control;
    private final DatagramSocket timing;
    private final String url;
    private final String clientInstance;
    private final byte[][] history = new byte[HISTORY][];

    private final int ssrc = random.nextInt();
    private final int startTime = random.nextInt();

    private int cseq;
    private String session;
    private int serverPort;
    private int controlPort;

    /** starts a session */
    public RaopClient(InetAddress address, int port) throws IOException {
        this.address = address;
        random.nextBytes(aesKey);
        random.nextBytes(aesIv);
        clientInstance = "%016X".formatted(random.nextLong());
        try {
            socket.connect(new InetSocketAddress(address, port), TIMEOUT);
            socket.setSoTimeout(TIMEOUT);
            in = new BufferedInputStream(socket.getInputStream());
            audio = new DatagramSocket();
            control = new DatagramSocket();
            timing = new DatagramSocket();
            String local = socket.getLocalAddress().getHostAddress();
            String id = Integer.toUnsignedString(random.nextInt());
            url = "rtsp://" + local + "/" + id;

            announce(local, id);
            setup();
        } catch (IOException | RuntimeException e) {
            socket.close();
            closeUdp();
            throw e;
        }
        listen("raop-timing", timing, this::timingRequested);
        listen("raop-control", control, this::resendRequested);
    }

    // rtsp

    private void announce(String local, String id) throws IOException {
        Base64.Encoder base64 = Base64.getEncoder().withoutPadding();
        String sdp = String.join("\r\n",
                "v=0",
                "o=iTunes " + id + " 0 IN IP4 " + local,
                "s=iTunes",
                "c=IN IP4 " + address.getHostAddress(),
                "t=0 0",
                "m=audio 0 RTP/AVP 96",
                "a=rtpmap:96 AppleLossless",
                "a=fmtp:96 " + FRAMES_PER_PACKET + " 0 16 40 10 14 2 255 0 0 " + SAMPLE_RATE,
                "a=rsaaeskey:" + base64.encodeToString(encryptKey(aesKey)),
                "a=aesiv:" + base64.encodeToString(aesIv),
                "");
        request("ANNOUNCE", Map.of("Content-Type", "application/sdp"), sdp);
    }

    private void setup() throws IOException {
        Map<String, String> response = request("SETUP", Map.of("Transport",
                "RTP/AVP/UDP;unicast;interleaved=0-1;mode=record;control_port=" + control.getLocalPort() +
                ";timing_port=" + timing.getLocalPort()), null);
        String transport = response.getOrDefault("transport", "");
        serverPort = port(transport, "server_port");
        controlPort = port(transport, "control_port");
        if (serverPort == 0)
            throw new IOException("no server_port in the response: " + transport);
        session = response.get("session");
    }

    private static int port(String transport, String name) {
        Matcher m = Pattern.compile("(?:^|;)" + name + "=(\\d+)").matcher(transport);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** @param db 0 is the maximum, -30 is the minimum, -144 is mute */
    public void setVolume(double db) throws IOException {
        request("SET_PARAMETER", Map.of("Content-Type", "text/parameters"),
                "volume: " + String.format(Locale.ROOT, "%.6f", db) + "\r\n");
    }

    /**
     * @return lower cased header names and values
     * @throws IOException also when the receiver refuses it
     */
    private synchronized Map<String, String> request(String method, Map<String, String> headers, String body) throws IOException {
        byte[] content = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        sb.append(method).append(' ').append(method.equals("OPTIONS") ? "*" : url).append(" RTSP/1.0\r\n");
        sb.append("CSeq: ").append(++cseq).append("\r\n");
        sb.append("User-Agent: iTunes/10.6 (ourTunes)\r\n");
        sb.append("Client-Instance: ").append(clientInstance).append("\r\n");
        if (session != null)
            sb.append("Session: ").append(session).append("\r\n");
        headers.forEach((k, v) -> sb.append(k).append(": ").append(v).append("\r\n"));
        if (content.length > 0)
            sb.append("Content-Length: ").append(content.length).append("\r\n");
        sb.append("\r\n");

        byte[] head = sb.toString().getBytes(StandardCharsets.ISO_8859_1);
        byte[] message = new byte[head.length + content.length];
        System.arraycopy(head, 0, message, 0, head.length);
        System.arraycopy(content, 0, message, head.length, content.length);
        socket.getOutputStream().write(message);

        String status = readLine();
        Map<String, String> response = new LinkedHashMap<>();
        String line;
        while (!(line = readLine()).isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0)
                response.put(line.substring(0, colon).toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
        }
        in.skipNBytes(Long.parseLong(response.getOrDefault("content-length", "0")));
        if (!status.matches("RTSP/1\\.\\d 200.*"))
            throw new IOException("the receiver refused " + method + ": " + status);
        return response;
    }

    private String readLine() throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != '\n') {
            if (c == -1)
                throw new IOException("the receiver closed the connection");
            if (c != '\r')
                sb.append((char) c);
        }
        return sb.toString();
    }

    // audio

    /**
     * Sends audio in real time, returns when all of it is played.
     *
     * @param pcm 44100Hz, 16bit, stereo, little endian
     * @param volume in dB
     * @throws InterruptedException the thread is interrupted, the receiver is told to stop
     */
    public void play(InputStream pcm, double volume) throws IOException, InterruptedException {
        request("RECORD", Map.of("Range", "npt=0-", "RTP-Info", "seq=0;rtptime=" + Integer.toUnsignedString(startTime)), null);
        setVolume(volume);

        long start = System.nanoTime();
        long end = Long.MAX_VALUE;
        try {
            for (long i = 0; i < end; i++) {
                byte[] samples = new byte[PACKET_BYTES];
                if (end == Long.MAX_VALUE && pcm.readNBytes(samples, 0, PACKET_BYTES) < PACKET_BYTES)
                    // a receiver doesn't start with less than LEAD
                    end = Math.max(i + 1 + TRAILING_SILENCE, LEAD);

                long wait = start + nanos(i - LEAD) - System.nanoTime();
                if (wait > 0)
                    Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000));
                else if (i % 2 == 0)
                    Thread.sleep(1); // don't flood the receiver at the beginning

                if (i % SYNC_INTERVAL == 0)
                    sync(i, start);
                if (i % (SYNC_INTERVAL * 5) == SYNC_INTERVAL)
                    request("OPTIONS", Map.of(), null); // udp doesn't tell when the receiver is gone
                send(audio, audioPacket(i, samples), serverPort);
            }
            long rest = start + nanos(end) + 500_000_000 - System.nanoTime();
            Thread.sleep(Math.max(0, rest / 1_000_000));
        } catch (InterruptedException e) {
            request("FLUSH", Map.of("RTP-Info", "seq=0;rtptime=" + Integer.toUnsignedString(startTime)), null);
            throw e;
        }
    }

    private static long nanos(long packets) {
        return packets * FRAMES_PER_PACKET * 1_000_000_000L / SAMPLE_RATE;
    }

    private byte[] audioPacket(long index, byte[] samples) throws IOException {
        byte[] alac = alac(samples);
        ByteBuffer packet = ByteBuffer.allocate(12 + alac.length);
        packet.put((byte) 0x80).put((byte) (index == 0 ? 0xe0 : 0x60)).putShort((short) index);
        packet.putInt(startTime + (int) (index * FRAMES_PER_PACKET)).putInt(ssrc);
        packet.put(encrypt(alac));
        synchronized (history) {
            history[(int) (index % HISTORY)] = packet.array();
        }
        return packet.array();
    }

    /**
     * Makes an uncompressed ALAC frame.
     *
     * @param samples 16bit stereo little endian
     */
    static byte[] alac(byte[] samples) {
        // 3 bits: channels - 1, 16 bits: unused, 1 bit: has size, 2 bits: 0, 1 bit: not compressed,
        // then big endian samples, 3 bits: end mark. so samples are shifted by 23 bits
        byte[] frame = new byte[3 + samples.length + 1];
        frame[0] = 0x20;
        frame[2] = 0x02;
        for (int i = 0; i < samples.length; i++) {
            int b = samples[i ^ 1] & 0xff;
            frame[2 + i] |= (byte) (b >> 7);
            frame[3 + i] = (byte) (b << 1);
        }
        frame[2 + samples.length] |= 0x01;
        frame[3 + samples.length] = (byte) 0xc0;
        return frame;
    }

    /** the remainder of 16 bytes blocks isn't encrypted, every packet starts with the same iv */
    private byte[] encrypt(byte[] data) throws IOException {
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new IvParameterSpec(aesIv));
            byte[] result = data.clone();
            cipher.doFinal(data, 0, data.length / 16 * 16, result, 0);
            return result;
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    private static byte[] encryptKey(byte[] key) throws IOException {
        try {
            RSAPublicKey rsa = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(
                    new BigInteger(1, Base64.getDecoder().decode(MODULUS)), BigInteger.valueOf(65537)));
            Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA1AndMGF1Padding");
            cipher.init(Cipher.ENCRYPT_MODE, rsa);
            return cipher.doFinal(key);
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    /** tells which sample is played now */
    private void sync(long index, long start) throws IOException {
        if (controlPort == 0)
            return;
        long elapsed = (System.nanoTime() - start) / 1000 * SAMPLE_RATE / 1_000_000;
        ByteBuffer packet = ByteBuffer.allocate(20);
        packet.put((byte) (index == 0 ? 0x90 : 0x80)).put((byte) 0xd4).putShort((short) 7);
        packet.putInt(startTime + (int) (elapsed - DELAY_FRAMES));
        packet.putLong(ntpTime());
        packet.putInt(startTime + (int) (index * FRAMES_PER_PACKET));
        send(control, packet.array(), controlPort);
    }

    private void timingRequested(DatagramPacket request) throws IOException {
        long received = ntpTime();
        ByteBuffer r = ByteBuffer.wrap(request.getData(), 0, request.getLength());
        if (request.getLength() < 32 || (r.get(1) & 0x7f) != 0x52)
            return;
        ByteBuffer packet = ByteBuffer.allocate(32);
        packet.put((byte) 0x80).put((byte) 0xd3).putShort(r.getShort(2)).putInt(0);
        packet.putLong(r.getLong(24)).putLong(received).putLong(ntpTime());
        timing.send(new DatagramPacket(packet.array(), 32, request.getSocketAddress()));
    }

    private void resendRequested(DatagramPacket request) throws IOException {
        ByteBuffer r = ByteBuffer.wrap(request.getData(), 0, request.getLength());
        if (request.getLength() < 8 || (r.get(1) & 0x7f) != 0x55)
            return;
        int first = r.getShort(4) & 0xffff;
        int count = Math.min(r.getShort(6) & 0xffff, HISTORY);
        for (int i = 0; i < count; i++) {
            int seq = first + i & 0xffff;
            byte[] lost;
            synchronized (history) {
                lost = history[seq % HISTORY];
            }
            if (lost == null || (ByteBuffer.wrap(lost).getShort(2) & 0xffff) != seq)
                continue;
            ByteBuffer packet = ByteBuffer.allocate(4 + lost.length);
            packet.put((byte) 0x80).put((byte) 0xd6).putShort((short) 1).put(lost);
            control.send(new DatagramPacket(packet.array(), packet.capacity(), request.getSocketAddress()));
        }
    }

    private static long ntpTime() {
        long now = System.currentTimeMillis();
        return now / 1000 + NTP_EPOCH_OFFSET << 32 | (now % 1000 << 32) / 1000;
    }

    private void send(DatagramSocket from, byte[] packet, int port) throws IOException {
        from.send(new DatagramPacket(packet, packet.length, address, port));
    }

    private interface Handler {
        void handle(DatagramPacket packet) throws IOException;
    }

    private static void listen(String name, DatagramSocket socket, Handler handler) {
        Thread thread = new Thread(() -> {
            DatagramPacket packet = new DatagramPacket(new byte[2048], 2048);
            while (!socket.isClosed()) {
                try {
                    packet.setLength(2048);
                    socket.receive(packet);
                    handler.handle(packet);
                } catch (IOException e) {
                    // closed, or an answer couldn't be sent, the receiver asks again
                }
            }
        }, name);
        thread.setDaemon(true);
        thread.start();
    }

    private void closeUdp() {
        for (DatagramSocket s : new DatagramSocket[] {audio, control, timing})
            if (s != null)
                s.close();
    }

    @Override
    public void close() throws IOException {
        try {
            request("TEARDOWN", Map.of(), null);
        } catch (IOException e) {
            // already disconnected
        } finally {
            closeUdp();
            socket.close();
        }
    }
}
