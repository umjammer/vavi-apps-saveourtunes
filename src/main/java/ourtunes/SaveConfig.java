/** This code is under the GPL, viewable at http://www.gnu.org/copyleft/gpl.html
 *  You are free to modify and redistribute the code as you see fit, but three main 
 *  conditions exist for usage of this code:
 *  1.  You may only pass on this code with the same rights and priveleges that were given
 *      to you (In other words, you must redistribute this license)
 *  2.  You may NOT distribute this code for sale or for profit.
 *  3.  There are no warranties about this code.  It is designed not to screw up your computer,
 *      but in the case that it does, the writer cannot be held responsible for losses.
 *
 *  Code author:  flug_m (post comments/questions to http://www.saveourtunes.com/forum/ In future
 *                versions, I'll make available alternative means of contact.)
 *  Code Revision date:  August 30, 2007
 *  Code Revision version: 0.5
 *
 *  A class that does nothing more than save the configuration file to disk.
 *
 */
 
package ourtunes;

import ourtunes.os.*;

public class SaveConfig extends Thread
{
	public void run()
	{
		java.util.Properties p = Shared.config;
		OS opSys = Shared.getOS();
		opSys.saveConfiguration(p); 
	}
}