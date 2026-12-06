package org.openmandriva.eclipse.product;

import org.eclipse.help.IContext;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.help.AbstractHelpUI;

/**
 * Help actions for a workbench that has no help bookshelf installed.
 */
public class QtHelpUI extends AbstractHelpUI {
	private static final String MISSING = "The Eclipse help bookshelf is not installed in this build.";

	@Override
	public void displayHelp() {
		show("Help", MISSING);
	}

	@Override
	public void displaySearch() {
		show("Help Search", MISSING);
	}

	@Override
	public void search(String expression) {
		String query = expression == null ? "" : expression.trim();
		show("Help Search", query.isEmpty() ? MISSING : MISSING + "\n" + query);
	}

	@Override
	public void displayContext(IContext context, int x, int y) {
		String text = context == null || context.getText() == null ? "" : context.getText().trim();
		show("Context Help", text.isEmpty() ? MISSING : text);
	}

	@Override
	public void displayHelpResource(String href) {
		show("Help", MISSING);
	}

	@Override
	public boolean isContextHelpDisplayed() {
		return false;
	}

	private void show(String title, String message) {
		Shell shell = null;
		try {
			IWorkbenchWindow window = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
			if (window != null) {
				shell = window.getShell();
			}
		} catch (RuntimeException ex) {
			shell = null;
		}
		MessageDialog.openInformation(shell, title, message);
	}
}
