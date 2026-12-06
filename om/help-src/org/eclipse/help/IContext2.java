
package org.eclipse.help;
public interface IContext2 extends IContext {
	String getTitle();
	String getStyledText();
	String getCategory(IHelpResource topic);
}
