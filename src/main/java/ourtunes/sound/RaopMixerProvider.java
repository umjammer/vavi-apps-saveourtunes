/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 */

package ourtunes.sound;

import java.net.InetAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import javax.jmdns.ServiceEvent;
import javax.jmdns.ServiceInfo;
import javax.jmdns.ServiceListener;

import javax.sound.sampled.Mixer;
import javax.sound.sampled.spi.MixerProvider;

import ourtunes.net.RaopClient;


/**
 * Provides a {@link RaopMixer} for each AirPlay client in the local network.
 * <p>
 * The search starts in background when the mixers are listed first, so the clients appear some seconds later.
 */
public class RaopMixerProvider extends MixerProvider {

    // static, java sound makes instances of this class again and again

    /** by name. ones which have gone are kept, because an application may have its info */
    private static final Map<String, RaopMixer> mixers = new ConcurrentSkipListMap<>();

    static class Listener implements ServiceListener {

        @Override
        public void serviceAdded(ServiceEvent event) {
            // serviceResolved follows
        }

        @Override
        public void serviceRemoved(ServiceEvent event) {
            RaopMixer mixer = mixers.get(name(event));
            if (mixer != null)
                mixer.setAvailable(false);
        }

        @Override
        public void serviceResolved(ServiceEvent event) {
            ServiceInfo info = event.getInfo();
            InetAddress address = Discovery.address(info.getInetAddresses());
            if (address != null && info.getPort() != 0 && isSupported(info.getPropertyString("et"), info.getPropertyString("pw")))
                mixers.computeIfAbsent(name(event), RaopMixer::new).setAddress(address, info.getPort());
        }

        /** the instance name is "hardware address@name" */
        private static String name(ServiceEvent event) {
            return event.getName().substring(event.getName().indexOf('@') + 1);
        }

        /**
         * @param encryptions comma separated, 1 is RSA. AirPlay 2 only devices (including macOS) don't have it
         * @param password "true" when a password is needed
         */
        static boolean isSupported(String encryptions, String password) {
            return encryptions != null && List.of(encryptions.split(",")).contains("1") && !"true".equals(password);
        }
    }

    @Override
    public Mixer.Info[] getMixerInfo() {
        Discovery.start(RaopClient.SERVICE_TYPE, new Listener());
        return mixers.values().stream().filter(RaopMixer::isAvailable).map(RaopMixer::getMixerInfo).toArray(Mixer.Info[]::new);
    }

    @Override
    public Mixer getMixer(Mixer.Info info) {
        // null means the default mixer, that should be the one of the system
        return mixers.values().stream().filter(m -> m.getMixerInfo().equals(info)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("mixer not supported: " + info));
    }
}
