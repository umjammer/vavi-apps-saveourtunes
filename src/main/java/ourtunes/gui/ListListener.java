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

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.InetAddress;
import java.util.List;
import javax.jmdns.JmDNS;
import javax.jmdns.ServiceInfo;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;

import ourtunes.Shared;
import ourtunes.net.DaapClient;
import ourtunes.net.DaapClient.Track;


/**
 * The ListListener is responsible for coordinating the DaapService class and
 * the GUI list of iTunes libraries. It shouldn't change much from its current
 * form.
 *
 * <pre>
 *  Changes:
 *  8/31/07  minor changes to html formatted strings.
 *  9/06/07  We leave an InetAddress in the Shared class instead of a string (with server name).
 * 11/30/07  Update to prevent an exception on the class.  An update to ourTunesPanel affected
 *              how the listener responds to events.
 *  3/26/08  Due to changes between v1 and v2 of the JmDNS library, all code referencing the library was
 *           rewritten to correctly invoke the library.  
 *  7/23/08  Changed a port number: ourTunes no longer pirates the port away from iTunes.
 *  7/23/08  Minor change to the text string for Windows OS
 * 10/21/08  Changed a method call from replace() to replaceFirst() to change the machine name value
 *           Insert:  first run property, set when a new bonjour service is registered.
 * </pre>
 *
 * @author flug_m (post comments/questions to http://www.saveourtunes.com/forum/
 *         In future versions, I'll make available alternative means of
 *         contact.)
 * @since March 26, 2008
 * @version 0.7
 */
public class ListListener implements ListSelectionListener {

    private static final Logger logger = System.getLogger(ListListener.class.getName());

    public ListListener(OurTunesPanel panel) {
        this.panel = panel;
    }

    public void valueChanged(ListSelectionEvent event) {
        if (event.getValueIsAdjusting()) {
            System.out.println("Value changed");
            panel.acknowledgeListChanged();
            return;
        }
        if (panel.getListChanged()) {
            System.out.println("Caught on list-changed");
            panel.acknowledgeListChanged();
            return;
        }

        JmDNS bonjour = Shared.getJmDNSInstance();
        bonjour.unregisterAllServices();

        // get the element selected.
        JList<ListItem> dlist = (JList) event.getSource();
        ListItem item = (ListItem) dlist.getSelectedValue();
        if (item == null)
            return;
        // request the service for hosting our service with mDNS.
        Runnable r = () -> {
            panel.setTracks(item, null, List.of());
            panel.setStatus("<code style=\"color:red\"> Loading songs...</code>");
            InetAddress address;
            int port;
            String text;
            String songs;
            try {
                if (item.getHost() != null) {
                    address = InetAddress.getByName(item.getHost());
                    port = item.getPort();
                    text = "txtvers=1\nMachine Name=" + item;
                } else {
                    ServiceInfo old = bonjour.getServiceInfo("_daap._tcp.local.", item.toString());
                    if (old == null || old.getInetAddresses().length == 0)
                        throw new IOException("could not resolve the address of " + item);
                    address = old.getInetAddresses()[0];
                    port = old.getPort();
                    text = old.getTextString();
                }
                DaapClient client = new DaapClient(address.getHostAddress(), port);
                List<Track> tracks = client.getTracks();
                panel.setTracks(item, client, tracks);
                songs = tracks.size() + " songs";
            } catch (IOException e) {
                logger.log(Level.ERROR, e.getMessage(), e);
                panel.setStatus("<p style=\"color:red\">Could not load songs: " + e.getMessage() + "</p>");
                return;
            }
            Shared.setServer(address, port);
            // Because this was called in response to a selection,
            // we should register the service in mDNS and
            // update the status pane.
            // if (Shared.getOS() instanceof ourtunes.os.Windows) text =
            // text.replaceAll("\n","\r\n");
            text = text.replaceFirst("\\QMachine Name=\\E", "Machine Name=+");
            ServiceInfo info = ServiceInfo.create("_daap._tcp.local.", "Tunnel", 3688, text);
            Shared.setProperty("port.FirstOpen", "1");
            try {
                bonjour.registerService(info);
            } catch (IOException ex) {
                logger.log(Level.ERROR, ex.getMessage(), ex);
                JOptionPane.showMessageDialog(panel,
                                              "An error occurred registering the Tunnel.\nRun ourTunes from" +
                                                     " the console or terminal to see more details.");
            }

            // ...and update the status
            String status = "<p>" + songs + "</p><P STYLE=\"color: red;\">**Note:  Do not select another library<br>" +
                            "while connected to this one.**</p><p>";

            status = status + Shared.getHTMLText(info) + "</P>";
            panel.setStatus(status);

        };
        Thread t = new Thread(r, "valueChanged-serviceInfo");
        t.start();
    }

    private final OurTunesPanel panel;
}
