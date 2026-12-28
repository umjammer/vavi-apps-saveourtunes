/*
 * This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 * You are free to modify and redistribute the code as you see fit, but three main 
 * conditions exist for usage of this code:
 * 1.  You may only pass on this code with the same rights and priveleges that were given
 *     to you (In other words, you must redistribute this license)
 * 2.  You may NOT distribute this code for sale or for profit.
 * 3.  There are no warranties about this code.  It is designed not to screw up your computer,
 *     but in the case that it does, the writer cannot be held responsible for losses.
 */

package ourtunes.gui;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.Properties;

import javax.jmdns.JmDNS;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import ourtunes.Shared;
import ourtunes.net.DaapClient;
import ourtunes.net.RaopClient;
import ourtunes.net.Host;
import ourtunes.net.DaapService;
import ourtunes.os.OS;


/**
 * The GUI class launches the program.
 *
 * <pre>
 *  Changes:
 *  8/30/07  The configuration file is created from this class.  It also creates the thread that
 *           saves the config settings at program death.
 *  9/03/07  Uses system look and feel.
 *  3/26/08  On Mac OSX, the menu bar is now placed in the Screen Menu Bar.
 * </pre>
 *
 * @author flug_m (post comments/questions to http://www.saveourtunes.com/forum/
 *         In future versions, I'll make available alternative means of
 *         contact.)
 * @since September 1, 2007
 * @version 0.5
 */
public class GUI {

    private static final Logger logger = System.getLogger(GUI.class.getName());

    /** the configuration key and the system property (with prefix "ourtunes.") for {@link #addServer} */
    private static final String SERVERS = "servers";

    /**
     * Add a library by its address, for servers mDNS can't find.
     *
     * @param server "host" or "host:port"
     * @throws java.io.IOException the server is not available
     */
    static void addServer(OurTunesPanel panel, String server) throws java.io.IOException {
        java.net.URI uri;
        try {
            uri = new java.net.URI("daap://" + server.trim());
        } catch (java.net.URISyntaxException e) {
            throw new java.io.IOException("wrong address: " + server, e);
        }
        if (uri.getHost() == null)
            throw new java.io.IOException("wrong address: " + server);
        int port = uri.getPort() == -1 ? DaapClient.DEFAULT_PORT : uri.getPort();
        String name = new DaapClient(uri.getHost(), port).getName();
        panel.addtoList(new ListItem(name + " (" + server.trim() + ")", uri.getHost(), port));
    }

    /** Remember a server for the next launch. */
    static void saveServer(String server) {
        String servers = Shared.getProperty(SERVERS);
        if (servers == null || servers.isBlank())
            Shared.setProperty(SERVERS, server.trim());
        else if (!java.util.Arrays.asList(servers.split(",")).contains(server.trim()))
            Shared.setProperty(SERVERS, servers + "," + server.trim());
    }

    private static void addConfiguredServers(OurTunesPanel panel) {
        String servers = Shared.getProperty(SERVERS) + "," + System.getProperty("ourtunes." + SERVERS);
        java.util.Arrays.stream(servers.split(",")).map(String::trim)
                .filter(s -> !s.isEmpty() && !s.equals("null")).distinct()
                .forEach(server -> new Thread(() -> {
                    try {
                        addServer(panel, server);
                    } catch (java.io.IOException e) {
                        logger.log(Level.WARNING, "server " + server + " is not available: " + e);
                    }
                }, "addServer-" + server).start());
    }

    public static void main(String[] args) {
        System.setProperty("apple.laf.useScreenMenuBar", "true");

        OurTunesFrame o = new OurTunesFrame();
        o.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        JmDNS bonjour = Shared.getJmDNSInstance();

        if (bonjour == null)
            System.exit(1);

        OurTunesPanel op = new OurTunesPanel();

        // create the service listener responsible for reporting .local iTunes
        // Libraries.
        DaapService daap = new DaapService(op);
        o.addPanel(op);
        bonjour.addServiceListener("_daap._tcp.local.", daap);
        bonjour.addServiceListener(RaopClient.SERVICE_TYPE, op.getSongsPanel());

        o.setVisible(true);
        System.out.println(bonjour.getHostName());

        // create the Host thread responsible for listening with the
        // pass-through.
        Host h;
        try {
            h = new Host();
            h.start();
        } catch (java.io.IOException e) {
            JOptionPane.showMessageDialog(o,
                                          "An error occurred while launching the iTunesHost " +
                                             "thread.\nLaunch ourTunes from the console or terminal for more info.");
            logger.log(Level.ERROR, e.getMessage(), e);
        }

        // Create the Properties object which manages the preferences for
        // ourTunes.

        OS opSys = Shared.getOS();
        Properties p = opSys.loadConfiguration();

        if (p == null) {
            // We need to create the properties file
            p = new Properties();
            p.setProperty("home", opSys.getDefaultDirectory());
            p.setProperty("format", op.getFmtText());
            p.setProperty("counter", "1");
        } else {
            // We need to update the fields from config file
            op.setFmtText(p.getProperty("format"));
        }
        // set the properties object in the Shared class
        Shared.setConfiguration(p);
        SwingUtilities.invokeLater(op.getSongsPanel()::restoreVolume);

        // Set the ourTunes panel in the Shared class
        Shared.panel = op;

        addConfiguredServers(op);

        // At program closing, run a thread to save the configuration settings.
        Runtime.getRuntime().addShutdownHook(new ourtunes.SaveConfig());

        // Use the system look and feel
//        opSys.changeLookAndFeel();

        // Debug: watch the threads presently running
//        java.util.Timer timer = new java.util.Timer();
//        timer.scheduleAtFixedRate(new listThreads(),3000,6000);
    }
}

//This class is primarily for debugging.  
//Use this with a java.util.Timer, and not a javax.swing.Timer
//They are two different classes!)
class listThreads extends java.util.TimerTask {
    public void run() {
        int count = Thread.activeCount();

        Thread[] arr = new Thread[count];

        Thread.enumerate(arr);
        System.out.println("------------------------------------");
        for (Thread t : arr)
            System.out.println("\t" + t + " Active:  " + t.isAlive());
    }
}
