package org.eclipse.equinox.p2.engine;

/** Compile stub. The About dialog asks for the running profile. */
public interface IProfileRegistry {
	String SELF = "SELF";

	IProfile getProfile(String id);
}
