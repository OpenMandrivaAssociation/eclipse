package org.openmandriva.eclipse.qt;

import jakarta.annotation.PostConstruct;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;

/** One page so the e4 workbench has something to show on the Qt SWT. */
public class WelcomePart {
    @PostConstruct
    public void create(Composite parent) {
        parent.setLayout(new GridLayout(1, false));
        Label title = new Label(parent, SWT.NONE);
        title.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        title.setText("Eclipse workbench on Qt SWT");
        Label detail = new Label(parent, SWT.NONE);
        detail.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        detail.setText("platform=" + SWT.getPlatform());
        System.out.println("eclipse-qt-part platform=" + SWT.getPlatform());
    }
}
