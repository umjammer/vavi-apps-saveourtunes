import java.util.Enumeration;
import java.util.Properties;


public class test {
    public static void main(String[] args) {
        Properties p = System.getProperties();
        Enumeration<?> names = p.propertyNames();

        while (names.hasMoreElements()) {
            Object prop = names.nextElement();
            System.out.println(prop + "\t" + System.getProperty(prop.toString()));
        }
    }
}
