package org.openmandriva.eclipse.product;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import org.eclipse.core.filebuffers.FileBuffers;
import org.eclipse.core.filebuffers.ITextFileBuffer;
import org.eclipse.core.filebuffers.ITextFileBufferManager;
import org.eclipse.core.filebuffers.LocationKind;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.DocumentEvent;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IDocumentExtension4;
import org.eclipse.jface.text.IDocumentListener;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IPartListener;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchPart;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.IWindowListener;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.part.FileEditorInput;
import org.eclipse.ui.texteditor.ITextEditor;

/**
 * Qt text edits update the editor document, but the file buffer's dirty flag
 * does not stay set, so File &gt; Save and the toolbar Save stay disabled.
 * After each document change, compare the document with the file and mark the
 * buffer when they differ.
 */
public final class EditorDirtyGuard {
	private static final Set<IDocument> WATCHED = Collections.newSetFromMap(new WeakHashMap<>());
	private static boolean installed;

	private EditorDirtyGuard() {
	}

	public static void install() {
		if (installed) {
			return;
		}
		installed = true;
		try {
			PlatformUI.getWorkbench().getDisplay().asyncExec(EditorDirtyGuard::hookAll);
		} catch (IllegalStateException ex) {
			System.err.println("dirty guard: " + ex.getMessage());
		}
	}

	private static void hookAll() {
		IWorkbench workbench = PlatformUI.getWorkbench();
		if (workbench == null) {
			return;
		}
		for (IWorkbenchWindow window : workbench.getWorkbenchWindows()) {
			hook(window);
		}
		workbench.addWindowListener(new IWindowListener() {
			@Override
			public void windowActivated(IWorkbenchWindow window) {
			}

			@Override
			public void windowDeactivated(IWorkbenchWindow window) {
			}

			@Override
			public void windowClosed(IWorkbenchWindow window) {
			}

			@Override
			public void windowOpened(IWorkbenchWindow window) {
				hook(window);
			}
		});
	}

	private static void hook(IWorkbenchWindow window) {
		if (window == null) {
			return;
		}
		window.getPartService().addPartListener(new IPartListener() {
			@Override
			public void partActivated(IWorkbenchPart part) {
				watch(part);
			}

			@Override
			public void partBroughtToTop(IWorkbenchPart part) {
				watch(part);
			}

			@Override
			public void partClosed(IWorkbenchPart part) {
			}

			@Override
			public void partDeactivated(IWorkbenchPart part) {
			}

			@Override
			public void partOpened(IWorkbenchPart part) {
				watch(part);
			}
		});
		IWorkbenchPage page = window.getActivePage();
		if (page == null) {
			return;
		}
		for (IEditorPart editor : page.getEditorReferences().length == 0
				? new IEditorPart[0]
				: page.getEditors()) {
			watch(editor);
		}
	}

	private static void watch(IWorkbenchPart part) {
		if (!(part instanceof ITextEditor editor)) {
			return;
		}
		if (!(editor.getEditorInput() instanceof FileEditorInput input)) {
			return;
		}
		if (editor.getDocumentProvider() == null) {
			return;
		}
		IDocument document = editor.getDocumentProvider().getDocument(editor.getEditorInput());
		if (document == null || !WATCHED.add(document)) {
			return;
		}
		IFile file = input.getFile();
		document.addDocumentListener(new IDocumentListener() {
			@Override
			public void documentAboutToBeChanged(DocumentEvent event) {
			}

			@Override
			public void documentChanged(DocumentEvent event) {
				markLater(file, document);
			}
		});
		markLater(file, document);
	}

	private static void markLater(IFile file, IDocument document) {
		Display display = Display.getCurrent();
		if (display == null || display.isDisposed()) {
			mark(file, document);
			return;
		}
		// Let the file-buffer listener finish, including a second event that
		// clears the dirty flag, then repair.
		display.timerExec(120, () -> mark(file, document));
	}

	private static void mark(IFile file, IDocument document) {
		if (file == null || document == null) {
			return;
		}
		try {
			ITextFileBufferManager manager = FileBuffers.getTextFileBufferManager();
			if (manager == null) {
				System.err.println("dirty guard: no manager");
				return;
			}
			ITextFileBuffer buffer = manager.getTextFileBuffer(document);
			if (buffer == null) {
				buffer = manager.getTextFileBuffer(file.getFullPath(), LocationKind.IFILE);
			}
			if (buffer == null) {
				System.err.println("dirty guard: no buffer doc=" + document.getLength());
				return;
			}
			if (buffer.isDirty()) {
				return;
			}
			String disk = read(file);
			String current = document.get();
			if (disk == null || disk.equals(current)) {
				return;
			}
			long stamp = document instanceof IDocumentExtension4 ext
					? ext.getModificationStamp() : -1L;
			// An empty replace notifies the file buffer. While the buffer is clean
			// that sets the dirty flag and fires PROP_DIRTY, so Save and the toolbar
			// update. It does not change the text.
			try {
				document.replace(0, 0, "");
			} catch (BadLocationException ex) {
				System.err.println("dirty guard: " + ex.getMessage());
			}
			if (!buffer.isDirty()) {
				buffer.setDirty(true);
				System.err.println("dirty guard: setDirty fallback doc=" + current.length()
						+ " disk=" + disk.length() + " stamp=" + stamp);
				return;
			}
			System.err.println("dirty guard: marked dirty doc=" + current.length()
					+ " disk=" + disk.length() + " stamp=" + stamp);
		} catch (CoreException | IOException ex) {
			System.err.println("dirty guard: " + ex.getMessage());
		}
	}

	private static String read(IFile file) throws CoreException, IOException {
		String charset = file.getCharset();
		try (InputStream in = file.getContents(false)) {
			return new String(in.readAllBytes(), charset);
		}
	}
}
