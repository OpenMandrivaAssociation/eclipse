package org.eclipse.equinox.p2.engine;

import java.util.Collection;

import org.eclipse.equinox.p2.metadata.IInstallableUnit;

/** Compile stub for the About-dialog profile summary. Not a p2 implementation. */
public interface IProfile {
	String PROP_INSTALL_FOLDER = "org.eclipse.equinox.p2.installFolder";

	long getTimestamp();

	String getProperty(String key);

	Collection<IInstallableUnit> available(Object query, Object monitor);
}
