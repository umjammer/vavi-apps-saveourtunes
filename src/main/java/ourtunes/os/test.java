import java.util.Properties;
import java.util.*;

public class test
{
	public static void main(String[] args)
	{
		Properties p = System.getProperties();
		Enumeration<?> names = p.propertyNames();
		
		while (names.hasMoreElements())
		{
			Object prop = names.nextElement();
			System.out.println(prop+"\t"+System.getProperty(prop.toString()));
		}
	}
}