package org.eclipse.help;

/**
 * Help context for a UI part. Enough of the Eclipse contract for the IDE
 * marker adapter to compile. The numeric mask values match the platform API.
 */
public interface IContextProvider {
	int NONE = 0;
	int SELECTION = 1;

	int getContextChangeMask();

	IContext getContext(Object target);

	String getSearchExpression(Object target);
}
