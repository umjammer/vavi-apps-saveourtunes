import java.util.Enumeration;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;

import ourtunes.gui.GUI;
import ourtunes.gui.LineGUI;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;


class TestCase {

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
