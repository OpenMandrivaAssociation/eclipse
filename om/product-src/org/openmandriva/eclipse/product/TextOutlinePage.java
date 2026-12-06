package org.openmandriva.eclipse.product;

import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.DocumentEvent;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IDocumentListener;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.viewers.ITreeContentProvider;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.viewers.SelectionChangedEvent;
import org.eclipse.jface.viewers.TreeViewer;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.texteditor.ITextEditor;
import org.eclipse.ui.views.contentoutline.ContentOutlinePage;

/**
 * Outline of a text editor: one row per document line, capped so a huge file stays usable.
 */
public class TextOutlinePage extends ContentOutlinePage {
	private static final int MAX_LINES = 400;

	private final ITextEditor editor;
	private IDocument document;
	private final IDocumentListener listener = new IDocumentListener() {
		@Override
		public void documentAboutToBeChanged(DocumentEvent event) {
		}

		@Override
		public void documentChanged(DocumentEvent event) {
			schedule();
		}
	};

	public TextOutlinePage(ITextEditor editor) {
		this.editor = editor;
	}

	@Override
	public void createControl(Composite parent) {
		super.createControl(parent);
		TreeViewer viewer = getTreeViewer();
		viewer.setContentProvider(new LineTree());
		viewer.setLabelProvider(new LabelProvider());
		hook();
		refresh();
		schedule();
	}

	@Override
	public void selectionChanged(SelectionChangedEvent event) {
		super.selectionChanged(event);
		reveal(event.getSelection());
	}

	@Override
	public void dispose() {
		if (document != null) {
			document.removeDocumentListener(listener);
			document = null;
		}
		super.dispose();
	}

	private void schedule() {
		try {
			Display display = PlatformUI.getWorkbench().getDisplay();
			if (display != null && !display.isDisposed()) {
				display.asyncExec(this::refresh);
			}
		} catch (IllegalStateException ex) {
			// The workbench is already gone.
		}
	}

	private void hook() {
		if (document != null || editor == null || editor.getDocumentProvider() == null) {
			return;
		}
		IDocument found = editor.getDocumentProvider().getDocument(editor.getEditorInput());
		if (found == null) {
			return;
		}
		document = found;
		document.addDocumentListener(listener);
	}

	private void refresh() {
		TreeViewer viewer = getTreeViewer();
		if (viewer == null || viewer.getControl() == null || viewer.getControl().isDisposed()) {
			return;
		}
		hook();
		viewer.setInput(lines());
	}

	private Line[] lines() {
		if (document == null) {
			return new Line[0];
		}
		int count = document.getNumberOfLines();
		int shown = Math.min(count, MAX_LINES);
		Line[] rows = new Line[shown + (count > shown ? 1 : 0)];
		for (int i = 0; i < shown; i++) {
			rows[i] = lineAt(i);
		}
		if (count > shown) {
			rows[shown] = new Line(-1, 0, "(more lines)");
		}
		return rows;
	}

	private Line lineAt(int index) {
		try {
			int offset = document.getLineOffset(index);
			int length = document.getLineLength(index);
			String text = document.get(offset, length);
			int span = text.length();
			if (text.endsWith("\n")) {
				text = text.substring(0, text.length() - 1);
				span--;
			}
			if (text.endsWith("\r")) {
				text = text.substring(0, text.length() - 1);
				span--;
			}
			if (text.isEmpty()) {
				text = " ";
			}
			return new Line(offset, Math.max(0, span), text);
		} catch (BadLocationException ex) {
			return new Line(0, 0, "");
		}
	}

	private void reveal(ISelection selection) {
		if (!(selection instanceof IStructuredSelection structured) || editor == null) {
			return;
		}
		Object first = structured.getFirstElement();
		if (first instanceof Line line && line.offset >= 0) {
			editor.selectAndReveal(line.offset, line.span);
		}
	}

	private static final class LineTree implements ITreeContentProvider {
		@Override
		public Object[] getElements(Object input) {
			if (input instanceof Line[] lines) {
				return lines.clone();
			}
			return new Object[0];
		}

		@Override
		public Object[] getChildren(Object parent) {
			return new Object[0];
		}

		@Override
		public Object getParent(Object element) {
			return null;
		}

		@Override
		public boolean hasChildren(Object element) {
			return false;
		}
	}

	private static final class Line {
		final int offset;
		final int span;
		final String text;

		Line(int offset, int span, String text) {
			this.offset = offset;
			this.span = span;
			this.text = text;
		}

		@Override
		public String toString() {
			return text;
		}
	}
}
