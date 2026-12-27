/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 */

package ourtunes.sound;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.HashMap;
import java.util.Map;
import javax.jmdns.JmDNS;
import javax.jmdns.ServiceListener;


/**
 * Searches services by mDNS in background, shared by the mixer providers.
 */
final class Discovery {

    private static final Logger logger = System.getLogger(Discovery.class.getName());

    /** by service type */
    private static final Map<String, ServiceListener> listeners = new HashMap<>();
    private static JmDNS jmdns;
    private static boolean started;

    private Discovery() {
    }

    /** returns immediately. the second listener of the same type is ignored */
    static synchronized void start(String type, ServiceListener listener) {
        if (listeners.putIfAbsent(type, listener) != null)
            return;
        if (jmdns != null)
            jmdns.addServiceListener(type, listener);
        if (started)
            return;
        started = true;
        // this is called by every application which lists mixers, don't let it wait
        Thread.ofPlatform().name("mixer-discovery").daemon().start(Discovery::run);
    }

    private static void run() {
        try (JmDNS jmdns = JmDNS.create(InetAddress.getLocalHost())) {
            synchronized (Discovery.class) {
                Discovery.jmdns = jmdns;
                listeners.forEach(jmdns::addServiceListener);
            }
            // JmDNS has non-daemon threads, those would keep the application from exiting
            while (isApplicationAlive())
                Thread.sleep(500);
        } catch (IOException e) {
            logger.log(Level.WARNING, "could not search services: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            // nobody does
        }
    }

    /** @return false when java would exit without JmDNS */
    private static boolean isApplicationAlive() {
        return Thread.getAllStackTraces().keySet().stream()
                .anyMatch(t -> !t.isDaemon() && !t.getName().startsWith("JmDNS") && !t.getName().equals("DestroyJavaVM"));
    }

    /** @return IPv4 is preferred, null when there is no address */
    static InetAddress address(InetAddress[] addresses) {
        for (InetAddress address : addresses)
            if (address instanceof Inet4Address)
                return address;
        return addresses.length == 0 ? null : addresses[0];
    }
}
