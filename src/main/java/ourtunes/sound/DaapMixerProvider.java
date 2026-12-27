/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 */

package ourtunes.sound;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.InetAddress;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import javax.jmdns.ServiceEvent;
import javax.jmdns.ServiceListener;

import javax.sound.sampled.Mixer;
import javax.sound.sampled.spi.MixerProvider;

import org.dyndns.jkiddo.sound.JoliviaMixer;
import ourtunes.net.DaapClient;


/**
 * Provides a {@link JoliviaMixer} for each DAAP server (iTunes, Jolivia etc.) in the local network.
 * <p>
 * The search starts in background when the mixers are listed first, so the servers appear some seconds later.
 * Servers mDNS can't find are given by the system property {@value #SERVERS}.
 */
public class DaapMixerProvider extends MixerProvider {

    private static final Logger logger = System.getLogger(DaapMixerProvider.class.getName());

    /** the name of a mixer is this and the name of the server */
    public static final String PREFIX = "DAAP: ";

    /** system property, comma separated "host" or "host:port", same as the one for GUI */
    public static final String SERVERS = "ourtunes.servers";

    // static, java sound makes instances of this class again and again

    private record Server(String host, int port, JoliviaMixer mixer) {}

    /** by name */
    private static final Map<String, Server> servers = new ConcurrentSkipListMap<>();

    private static boolean started;

    private static synchronized void start() {
        if (started)
            return;
        started = true;
        Discovery.start("_daap._tcp.local.", new Listener());
        for (String server : System.getProperty(SERVERS, "").split(","))
            if (!server.isBlank())
                Thread.ofPlatform().name("daap-" + server).daemon().start(() -> add(server.trim()));
    }

    /** @param server "host" or "host:port" */
    private static void add(String server) {
        try {
            URI uri = URI.create("daap://" + server);
            if (uri.getHost() == null)
                throw new IllegalArgumentException("wrong address");
            int port = uri.getPort() == -1 ? DaapClient.DEFAULT_PORT : uri.getPort();
            add(new DaapClient(uri.getHost(), port).getName() + " (" + server + ")", uri.getHost(), port);
        } catch (IOException | IllegalArgumentException e) {
            logger.log(Level.WARNING, "server " + server + " is not available: " + e);
        }
    }

    private static void add(String name, String host, int port) {
        // the same server is announced repeatedly, keep its mixer
        servers.compute(name, (k, old) -> old != null && old.host().equals(host) && old.port() == port ? old
                : new Server(host, port, new JoliviaMixer(PREFIX + name, new DaapMusicStoreReader(name, new DaapClient(host, port)))));
    }

    private static class Listener implements ServiceListener {

        @Override
        public void serviceAdded(ServiceEvent event) {
            // serviceResolved follows
        }

        /** when the server comes back, it's a new mixer which loads the songs again */
        @Override
        public void serviceRemoved(ServiceEvent event) {
            servers.remove(event.getName());
        }

        @Override
        public void serviceResolved(ServiceEvent event) {
            InetAddress address = Discovery.address(event.getInfo().getInetAddresses());
            if (address != null && event.getInfo().getPort() != 0)
                add(event.getName(), address.getHostAddress(), event.getInfo().getPort());
        }
    }

    @Override
    public Mixer.Info[] getMixerInfo() {
        start();
        return servers.values().stream().map(s -> s.mixer().getMixerInfo()).toArray(Mixer.Info[]::new);
    }

    @Override
    public Mixer getMixer(Mixer.Info info) {
        return servers.values().stream().map(Server::mixer).filter(m -> m.getMixerInfo().equals(info)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("mixer not supported: " + info));
    }
}
