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

package ourtunes;

import java.io.File;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.Enumeration;
import java.util.Properties;

import javax.jmdns.JmDNS;
import javax.jmdns.ServiceInfo;
import javax.jmdns.ServiceListener;
import javax.swing.JOptionPane;

import ourtunes.gui.OurTunesPanel;
import ourtunes.music.AAC;
import ourtunes.music.GenericSong;
import ourtunes.music.ID3Tag;
import ourtunes.music.Song;
import ourtunes.os.Mac;
import ourtunes.os.OS;
import ourtunes.os.Windows;


/**
 * As its name implies, all the objects stored in this class should be shared
 * between all the classes, particularly the threads, of this program.
 *
 * Any object registered in this class should provide a means that make it
 * accessible to all classes in the program.
 * 
 * <pre>
 *  Changes:
 *   8/30/07  Added support for saving ourTunes configuration.
 *   8/30/07  The ourTunes frame registers in the shared.  This permits updating of the status pane.
 *   8/30/07  Networking classes will throw errors if no connected NIC exists.  ourTunes displays
 *            this error message and closes out.
 *   8/31/07  Added support for the ourtunes.os package.  Essentially, you must be using Windows or
 *            Mac. (For all Linux users, implement the ourtunes.os.OS interface and leave me a note
 *            asking for its inclusion).
 *   8/31/07  Changed the way sequential numbers are generated; they interact with the config object.
 *   9/06/07  the variable server switched from a string to an InetAddress.
 *  11/16/07  MP3 tagging support added.
 *  11/17/07  M4A tagging support added.
 *  12/05/07  Auto-generated filenames are no longer illegal in Windows XP or greater (assumption is
 *              made that the filenames will be sanitized under Mac OS X also).
 *  1/11/08  Discovered Socket execption error in the static block.  Rewrote an error message.
 *  3/21/08  Due to changes between v1 and v2 of JmDNS library, code that instantiated the library
 *           was re-written to correctly call methods out of the library.
 *
 *  7/23/08  Support added for midi and wav files (generic song files).
 *  8/24/08  Fix problems with String.replaceAll() - eseentially needed to replace each char with the regex pattern string.
 * </pre>
 * 
 * @author flug_m (post comments/questions to http://www.saveourtunes.com/forum/
 *         In future versions, I'll make available alternative means of
 *         contact.)
 * @since September 1, 2007
 * @version 0.5
 */
public class Shared {

    private static final Logger logger = System.getLogger(Shared.class.getName());

    // class objects

    private static NumberFormat fmt;

    private static JmDNS bonjour;

    private static InetAddress server;

    private static int serverPort;

    private static OS opSys;

    protected static Properties config;

    public static OurTunesPanel panel;

    static {
        String host = null;
        try {
            host = InetAddress.getLocalHost().toString();
            System.out.println(InetAddress.getLocalHost());
            bonjour = JmDNS.create(InetAddress.getLocalHost());
            fmt = new DecimalFormat("0000");

        } catch (SocketException e) {
            JOptionPane.showMessageDialog(null,
                                          "ourtunes could not open a socket on the " +
                                                "\nnetwork interface with this IP address:  " + (host == null ? "none" : host) +
                                                "." + " Check your firewall and connection and try again.");
            logger.log(Level.ERROR, e.getMessage(), e);
            System.exit(1);
        } catch (Exception e) {
            System.out.println("could not start ourTunes:  ");
            logger.log(Level.ERROR, e.getMessage(), e);
            System.exit(1);
        }

        // Provide support for the configuration of ourTunes.
        String os = System.getProperty("os.name").toLowerCase();
        if (os.contains("windows"))
            opSys = new Windows();
        else if (os.contains("mac"))
            opSys = new Mac();
        else {
            JOptionPane.showMessageDialog(null,
                                          "You are not using a mac/windows computer.  " +
                                                "\nYou'll need iTunes to use ourTunes.  This program will exit.\n" +
                                                "Detected Operating System:  " + System.getProperty("os.name"));
            System.exit(0);
        }
    }

    /**
     * Generate a random number, and format as a 4 digits (use leading 0s)
     * Return as a formatted String.
     */
    public static String getRandom() {
        int x = (int) (Math.random() * 10000);
        return fmt.format(x);

    }

    /**
     * Generate a sequential number, based off of program settings Return a
     * formatted String.
     */
    public static String getSequential() {
        int count = Integer.parseInt(config.getProperty("counter"));
        config.setProperty("counter", Integer.toString(++count));
        return fmt.format(count);
    }

    /**
     * Convenience method to format any number into the common 4-digit string.
     * This method will modulus by 10,000 to get 4 digits.
     * 
     * @returns the appropriately formatted string.
     */
    public static String formatAny(int x) {
        return fmt.format(x % 10000);
    }

    /**
     * fix the file name. remove the illegal characters from the expression, and
     * place it into a specified directory. Have yet to come up with that, so it
     * goes into the current directory.
     *
     * A purposely placed this method here so that it can be quickly expanded to
     * place a file into any directory. This method should also provide support
     * for user defined file names (not supported in build a).
     *
     * While I'm at it, I need all the illegal characters for all Operating
     * Systems, and those need to be removed. I haven't tested the current
     * implementation to remove those illegal characters.
     */
    public static void fixFile(File f, String extension) {

        Song s = null;
        String name = panel.getFmtText();
        // name = name.replaceAll("[/?<>\\:*|^\"]", "_");
        try {
            if (extension.equalsIgnoreCase("mp3")) {
                s = new ID3Tag(f);
            } else if (extension.equalsIgnoreCase("m4a")) {
                s = new AAC(f);
            } else if (extension.equalsIgnoreCase("midi") || extension.equalsIgnoreCase("mid") ||
                       extension.equalsIgnoreCase("wav"))

            {
                String fname = JOptionPane
                        .showInputDialog(panel, "What is the name of the " + extension + " file?", "File Name...");
                s = new GenericSong(f, fname);
            } else {
                System.out.println("Unknown file:  " + extension);
                name = getRandom() + extension;
            }
            if (name.contains("%R"))
                name = name.replaceAll("%R", getSequential());
            name = name.replace("%r", getRandom());
            name = name.replace("%e", extension);
            name = name.replace("%a", s.getArtist());
            name = name.replace("%t", s.getTitle());
            if (s instanceof GenericSong)
                name = name.concat(s.toString());
            System.out.println(name);
            // If the filename contains illegal characters, replace them
            name = sanitize(name);

            s.close();
        } catch (java.io.IOException e) {
            name = getRandom() + "." + extension;
        }

        f.renameTo(new File(getProperty("home"), name));
    }

    /** Replace the characters which are illegal in a file name. */
    private static String sanitize(String name) {
        return name.replaceAll("[\\\\/<>\"?|*:%\\p{Cntrl}]", "_");
    }

    /** Make a file name in the user defined format, from the metadata the library has. */
    public static String formatFileName(String format, String artist, String title, String extension) {
        String name = format;
        if (name.contains("%R"))
            name = name.replace("%R", getSequential());
        // the values come last, they might contain a "%"
        name = name.replace("%r", getRandom()).replace("%e", extension);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("%[at]").matcher(name);
        name = m.replaceAll(r -> java.util.regex.Matcher.quoteReplacement(r.group().equals("%a") ? artist : title));
        return sanitize(name);
    }

    /**
     * Determine if an InetAddress belongs to a NetworkInterface on this
     * computer. Using the loopback address should return true.
     *
     * @returns true if any NIC owns the InetAddress, false otherwise.
     */
    public static boolean isHostAddress(InetAddress addr) {
        try {
            NetworkInterface nic = NetworkInterface.getByInetAddress(addr);
            return (nic != null);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Set the server address for the pass-through thread. This is data that
     * needs to be passed from a GUI thread to a networking thread, and this is
     * the easist way to do that.
     */
    public static void setServer(InetAddress svr, int port) {
        System.out.println("setServer:  " + svr + ":" + port);
        server = svr;
        serverPort = port;
    }

    /**
     * Obtain the server address registered last registered with this class. If
     * no address has been registered, this method will return null.
     */
    public static InetAddress getServer() {
        return server;
    }

    /** Obtain the port of the server last registered with this class. */
    public static int getServerPort() {
        return serverPort;
    }

    /**
     * Conveience method for formatting a ServiceInfo's data into HTML (all
     * swing components except the JTextArea support HTML 3.2 + CSS1).
     *
     * This method has a very narrow purpose.
     */
    public static String getHTMLText(ServiceInfo info) {
        // Note, this method just inserts "<br>" instead of line breaks for
        // display purposes.
        StringBuilder buf = new StringBuilder();

        // code copy: com.strangeberry.jmdns.tools.Browser
        for (Enumeration<String> names = info.getPropertyNames(); names.hasMoreElements();) {
            String prop = (String) names.nextElement();
            buf.append(prop);
            buf.append('=');
            buf.append(info.getPropertyString(prop));
            buf.append("<br>");
        }
        return buf.toString();
    }

    /**
     * Get the shared JmDNS object for the program. This is designed to prevent
     * multiple mDNS objects from running.
     */
    public static JmDNS getJmDNSInstance() {
        return bonjour;
    }

    /**
     * Get the OS for registered in this Shared class. The OS will list the
     * default directory, but the Configuration file will list the directory the
     * user wants the music to be downloaded to.
     */
    public static OS getOS() {
        return opSys;
    }

    /**
     * set the properties object. The properties object manages the
     * configuration of ourTunes.
     */
    public static void setConfiguration(Properties p) {
        config = p;
    }

    /**
     * get a property from the configuration settings
     *
     * @returns The associated property of the given key, null if no value
     *          exists.
     */
    public static String getProperty(String key) {
        return config.getProperty(key);
    }

    /**
     * set a property in the configuration settings.
     */
    public static void setProperty(String key, String value) {
        config.setProperty(key, value);
    }

    // Convenience methods for adding Services/ServiceListeners.
    public static void addServiceListener(String service, ServiceListener listener) {
        bonjour.addServiceListener(service, listener);
    }

    public static void registerService(ServiceInfo info) throws Exception {
        bonjour.registerService(info);
    }
}
