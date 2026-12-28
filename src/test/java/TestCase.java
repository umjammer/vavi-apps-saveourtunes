import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Enumeration;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;

import ourtunes.gui.GUI;
import ourtunes.gui.LineGUI;
import vavi.util.properties.annotation.Property;
import vavi.util.properties.annotation.PropsEntity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;


@PropsEntity(url = "file:local.properties")
class TestCase {

    static boolean localPropertiesExists() {
        return Files.exists(Paths.get("local.properties"));
    }

    @Property
    String album;

    @Property
    String artist;

    @BeforeEach
    void setup() throws Exception {
        if (localPropertiesExists()) {
            PropsEntity.Util.bind(this);
        }

        if (album != null && !album.isEmpty()) {
            System.setProperty("ytmusic.album", album);
        }
        if (artist != null && !artist.isEmpty()) {
            System.setProperty("ytmusic.artist", artist);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "vaiv.test", matches = "ide")
    void test1() throws Exception {
        // jolivia.example's JoliviaMainer, mDNS might not work between processes
//        if (System.getProperty("ourtunes.servers") == null)
//            System.setProperty("ourtunes.servers", "localhost:4000");

        GUI.main(new String[] {});

        CountDownLatch cdl = new CountDownLatch(1);
        cdl.await();
    }

    @Test
    @EnabledIfSystemProperty(named = "vaiv.test", matches = "ide")
    void test2() throws Exception {
        // jolivia.example's JoliviaMainer, mDNS might not work between processes
//        if (System.getProperty("ourtunes.servers") == null)
//            System.setProperty("ourtunes.servers", "localhost:4000");

        LineGUI.main(new String[] {});

        CountDownLatch cdl = new CountDownLatch(1);
        cdl.await();
    }

    public static void main(String[] args) {
        Properties p = System.getProperties();
        Enumeration<?> names = p.propertyNames();

        while (names.hasMoreElements()) {
            Object prop = names.nextElement();
            System.out.println(prop + "\t" + System.getProperty(prop.toString()));
        }
    }
}
