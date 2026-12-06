/**
 * EclipseStarter.main forces osgi.noShutdown=true and then returns without
 * System.exit, so closing the workbench leaves the process parked forever.
 * run() shuts the framework down when that property is unset.
 */
public class WorkbenchLaunch {
	public static void main(String[] args) throws Exception {
		if (System.getProperty("eclipse.startTime") == null) {
			System.setProperty("eclipse.startTime", Long.toString(System.currentTimeMillis()));
		}
		Object result = org.eclipse.core.runtime.adaptor.EclipseStarter.run(args, null);
		int code = result instanceof Integer ? ((Integer) result).intValue() : 0;
		System.exit(code);
	}
}
