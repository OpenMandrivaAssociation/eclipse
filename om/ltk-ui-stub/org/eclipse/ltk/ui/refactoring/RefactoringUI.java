package org.eclipse.ltk.ui.refactoring;
import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.ltk.core.refactoring.RefactoringStatus;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
public final class RefactoringUI {
	private RefactoringUI() {}
	public static Dialog createLightWeightStatusDialog(RefactoringStatus status, Shell parent, String windowTitle) {
		return new StatusDialog(parent, windowTitle, status);
	}
	private static final class StatusDialog extends Dialog {
		private final String title;
		private final RefactoringStatus status;
		StatusDialog(Shell parent, String title, RefactoringStatus status) {
			super(parent);
			this.title = title == null ? "" : title;
			this.status = status;
		}
		@Override protected void configureShell(Shell shell) {
			super.configureShell(shell);
			shell.setText(title);
		}
		@Override protected Control createDialogArea(Composite parent) {
			Composite area = (Composite) super.createDialogArea(parent);
			Label label = new Label(area, SWT.WRAP);
			label.setText(status == null ? "" : status.toString());
			return area;
		}
	}
}
