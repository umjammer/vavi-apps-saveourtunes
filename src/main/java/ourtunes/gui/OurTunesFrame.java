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

import java.awt.BorderLayout;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import javax.swing.ImageIcon;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;

import ourtunes.Shared;
import ourtunes.about.AboutFrame;


/**
 * The OurTunesFrame is the high-level container that presents the GUI. It will
 * display itself as 1/4 the total screen size and centered on screen. Since
 * every monitor has a different resolution, a future version will specify the
 * size of the frame exactly.
 *
 * All of the components are drawn into the OurTunesPanel object.
 *
 * <pre>
 * Changes:
 *  8/30/07 The frame displays an icon image. Title changed to
 *          reflect current iteration of product.
 * </pre>
 *
 * @author flug_m (post comments/questions to http://www.saveourtunes.com/forum/
 *         In future versions, I'll make available alternative means of
 *         contact.)
 * @since September 1, 2007
 * @version 0.5
 */
public class OurTunesFrame extends JFrame {

    private static final Logger logger = System.getLogger(OurTunesFrame.class.getName());

    public OurTunesFrame() {
        setTitle("ourTunes build 1.7g");
        setResizable(false);
        // Center the frame on screen.
        Dimension d = Toolkit.getDefaultToolkit().getScreenSize();
        int x = (d.width) / 4;
        int y = (d.height) / 4;
        setLocation(x, y);
        setSize(d.width / 2, d.height / 2);

        ImageIcon icon = new ImageIcon(ourtunes.about.ObtainIcon.getIcon());
        setIconImage(icon.getImage());

        Container pane = getRootPane();
        JPanel p = new JPanel();
        p.add(new JLabel(icon), BorderLayout.CENTER);
        pane.add(p);

        pane.add(p);

        // Build the MenuBar
        buildMenu();

    }

    public void buildMenu() {
        JMenuBar menuBar = new JMenuBar();
        JMenu options = new JMenu("Options");
        JMenuItem view = new JMenuItem("View Services");
        JMenuItem interrupt = new JMenuItem("Interrupt Pass-through");
        JMenuItem server = new JMenuItem("Add Server...");
        JMenuItem folders = new JMenuItem("Set Download Directory");
        JMenuItem about = new JMenuItem("About");
        JMenuItem exit = new JMenuItem("Exit");
        options.add(about);
        options.add(view);
        options.add(server);
        options.add(folders);
        options.add(interrupt);
        options.add(exit);
        menuBar.add(options);
        exit.addActionListener(event -> {
            int choice = JOptionPane.showConfirmDialog(OurTunesFrame.this,
                                                       "Are you sure you" + " want to exit?",
                                                       "Exit",
                                                       JOptionPane.YES_NO_OPTION);
            if (choice == JOptionPane.YES_OPTION)
                System.exit(0);
        });

        about.addActionListener(event -> {
            Point p = OurTunesFrame.this.getLocation();
            if (p.x >= 600 || p.x < 0)
                p.x = 400;
            if (p.y >= 800 || p.y < 0)
                p.y = 400;

            JFrame f = new AboutFrame();
            f.setLocation(p.x, p.y);
            f.setVisible(true);
        });
        view.addActionListener(event -> {
            Point p = OurTunesFrame.this.getLocation();
            if (p.x >= 600 || p.x < 0)
                p.x = 400;
            if (p.y >= 800 || p.y < 0)
                p.y = 400;
            try {

                // Note: I made the constructor to this class public, and
                // added
                // a few known services to the list.
                JFrame browser = new com.strangeberry.jmdns.tools.Browser(Shared.getJmDNSInstance());
                browser.setLocation(p.x, p.y);
                browser.setVisible(true);
            } catch (Exception e) {
                logger.log(Level.ERROR, e.getMessage(), e);
                JOptionPane.showMessageDialog(OurTunesFrame.this,
                                              "Could not launch the Bonjour discovery." +
                                                                  "  launch ourTunes from the console for more info.");
            }
        });
        interrupt.addActionListener(event -> {
            Thread[] arr = new Thread[Thread.activeCount() + 1];
            Thread.enumerate(arr);

            for (Thread t : arr) {
                if (t == null)
                    continue;
                if (t.getName().startsWith("Pass-through")) {
                    System.out.println(t);
                    t.interrupt();
                }
            }
        });
        server.addActionListener(event -> {
            String address = JOptionPane.showInputDialog(OurTunesFrame.this, "Address of the daap server (host:port)");
            if (address == null || address.isBlank())
                return;
            new Thread(() -> {
                try {
                    GUI.addServer(Shared.panel, address);
                    GUI.saveServer(address);
                } catch (java.io.IOException e) {
                    logger.log(Level.ERROR, e.getMessage(), e);
                    Shared.panel.setStatus("<p style=\"color:red\">Could not connect to the server: " +
                                           e.getMessage() + "</p>");
                }
            }, "addServer").start();
        });
        folders.addActionListener(event -> {
            FolderChooser fc = new FolderChooser(OurTunesFrame.this);
            String directory = fc.selectFolder();
            if (directory != null)
                Shared.setProperty("home", directory);
        });

        setJMenuBar(menuBar);
    }

    public void addPanel(JPanel panel) {
        getContentPane().add(panel);
    }
}
