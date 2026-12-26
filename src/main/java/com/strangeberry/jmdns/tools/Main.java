
package com.strangeberry.jmdns.tools;

import java.io.IOException;
import java.net.InetAddress;
import java.util.Hashtable;
import java.util.Map;

import javax.jmdns.JmDNS;
import javax.jmdns.ServiceEvent;
import javax.jmdns.ServiceInfo;
import javax.jmdns.ServiceListener;
import javax.jmdns.ServiceTypeListener;


public class Main {

    static class SampleListener implements ServiceListener, ServiceTypeListener {

        public void serviceAdded(ServiceEvent event) {
            System.out.println("ADD: " + event.getDNS().getServiceInfo(event.getType(), event.getName(), 3000));
        }

        public void serviceRemoved(ServiceEvent event) {
            System.out.println("REMOVE: " + event.getName());
        }

        public void serviceResolved(ServiceEvent event) {
            System.out.println("RESOLVED: " + event.getInfo());
        }

        public void serviceTypeAdded(ServiceEvent event) {
            System.out.println("TYPE: " + event.getType());
        }

        public void subTypeForServiceTypeAdded(ServiceEvent event) {
            System.out.println("SUBTYPE: " + event.getType());
        }
    }

    public static void main(String[] args) throws IOException {
        int length = args.length;
        boolean debug = false;
        InetAddress inetAddress = null;
        if (length > 0 && "-d".equals(args[0])) {
            System.arraycopy(args, 1, args, 0, --length);
            System.getProperties().put("jmdns.debug", "1");
            debug = true;
        }
        if (length > 1 && "-i".equals(args[0])) {
            inetAddress = InetAddress.getByName(args[1]);
            System.arraycopy(args, 2, args, 0, length -= 2);
        }
        if (inetAddress == null)
            inetAddress = InetAddress.getLocalHost();
        JmDNS jmdns = JmDNS.create(inetAddress);
        if (length == 0 || length >= 1 && "-browse".equals(args[0])) {
            for (int i = 2; i < length; i++) {
System.err.println("add: " + args[i]);
                jmdns.registerServiceType(args[i]);
            }
            new Browser(jmdns);

        } else if (length == 1 && "-bt".equals(args[0]))
            jmdns.addServiceTypeListener(new SampleListener());
        else if (length == 3 && "-bs".equals(args[0]))
            jmdns.addServiceListener(args[1] + "." + args[2], new SampleListener());
        else if (length > 4 && "-rs".equals(args[0])) {
            String type = args[2] + "." + args[3];
            String name = args[1];
            Map<String, String> props = null;
            for (int i = 5; i < length; i++) {
                int p = args[i].indexOf('=');
                if (p < 0)
                    throw new RuntimeException("not key=val: " + args[i]);
                if (props == null)
                    props = new Hashtable<>();
                props.put(args[i].substring(0, p), args[i].substring(p + 1));
            }

            jmdns.registerService(ServiceInfo.create(type, name, Integer.parseInt(args[4]), 0, 0, props));
            try {
                while (true) {
                    Thread.sleep(0x7fffffffL);
                }
            } catch (InterruptedException e) {
            }
        } else if (length == 2 && "-f".equals(args[0]))
            new Responder(jmdns, args[1]);
        else if (!debug) {
            System.out.println();
            System.out.println("jmdns:");
            System.out.println("     -d                                       - output debugging info");
            System.out.println("     -i <addr>                                - specify the interface address");
            System.out.println("     -browse [<type>...]                      - GUI browser (default)");
            System.out.println("     -bt                                      - browse service types");
            System.out.println("     -bs <type> <domain>                      - browse services by type");
            System.out.println("     -rs <name> <type> <domain> <port> <txt>  - register service");
            System.out.println("     -f <file>                                - rendezvous responder");
            System.out.println();
            System.exit(1);
        }
    }
}
