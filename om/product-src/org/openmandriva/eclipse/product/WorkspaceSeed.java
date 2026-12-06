package org.openmandriva.eclipse.product;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.resources.IWorkspaceRunnable;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.ui.IStartup;

/**
 * Creates one sample project when the workspace has none, so Project Explorer has something to show.
 */
public class WorkspaceSeed implements IStartup {
	@Override
	public void earlyStartup() {
		EditorDirtyGuard.install();
		try {
			IWorkspace workspace = ResourcesPlugin.getWorkspace();
			if (workspace.getRoot().getProjects().length > 0) {
				return;
			}
			workspace.run(new IWorkspaceRunnable() {
				@Override
				public void run(IProgressMonitor monitor) throws CoreException {
					seed(workspace);
				}
			}, null);
		} catch (CoreException | IllegalStateException ex) {
			System.err.println("workspace seed: " + ex.getMessage());
		}
	}

	private void seed(IWorkspace workspace) throws CoreException {
		if (workspace.getRoot().getProjects().length > 0) {
			return;
		}
		IProject project = workspace.getRoot().getProject("hello");
		if (!project.exists()) {
			IProjectDescription description = workspace.newProjectDescription(project.getName());
			project.create(description, null);
		}
		if (!project.isOpen()) {
			project.open(null);
		}
		IFile file = project.getFile("hello.txt");
		if (!file.exists()) {
			byte[] bytes = "hello from Qt SWT\nsecond line\n".getBytes(StandardCharsets.UTF_8);
			file.create(new ByteArrayInputStream(bytes), true, null);
		}
	}
}
