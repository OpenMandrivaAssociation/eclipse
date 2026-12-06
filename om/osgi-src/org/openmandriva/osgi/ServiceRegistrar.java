package org.openmandriva.osgi;

import java.util.Collection;
import java.util.Hashtable;

import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Constants;
import org.osgi.framework.InvalidSyntaxException;
import org.osgi.framework.ServiceReference;
import org.osgi.service.event.Event;
import org.osgi.service.event.EventAdmin;
import org.osgi.service.event.EventConstants;
import org.osgi.service.event.EventHandler;

/**
 * Equinox here has no SCR implementation. The e4 workbench still expects the
 * context functions, model processors, and content-type manager that SCR would
 * have registered.
 */
public class ServiceRegistrar implements BundleActivator {
	@Override
	public void start(BundleContext context) {
		Hashtable<String, Object> props = new Hashtable<>();
		props.put(Constants.SERVICE_RANKING, Integer.MAX_VALUE);
		context.registerService(EventAdmin.class, new DispatchingEventAdmin(context), props);
		new ComponentScanner(context).install();
	}

	@Override
	public void stop(BundleContext context) {
	}

	/**
	 * Delivers OSGi events to EventHandler services. SCR is absent, so the
	 * Equinox EventAdmin component is not the one that runs. Synchronous
	 * delivery is enough for the e4 broker: UI handlers hop back to the display
	 * thread themselves.
	 */
	static final class DispatchingEventAdmin implements EventAdmin {
		private final BundleContext context;

		DispatchingEventAdmin(BundleContext context) {
			this.context = context;
		}

		@Override
		public void postEvent(Event event) {
			sendEvent(event);
		}

		@Override
		public void sendEvent(Event event) {
			if (event == null || event.getTopic() == null) {
				return;
			}
			Collection<ServiceReference<EventHandler>> refs;
			try {
				refs = context.getServiceReferences(EventHandler.class, null);
			} catch (InvalidSyntaxException e) {
				return;
			}
			if (refs == null || refs.isEmpty()) {
				return;
			}
			for (ServiceReference<EventHandler> ref : refs) {
				if (!wants(ref.getProperty(EventConstants.EVENT_TOPIC), event.getTopic())) {
					continue;
				}
				EventHandler handler = context.getService(ref);
				if (handler == null) {
					continue;
				}
				try {
					handler.handleEvent(event);
				} catch (Throwable t) {
					System.out.println("eclipse-qt-event " + event.getTopic() + " " + t);
					t.printStackTrace(System.out);
				} finally {
					context.ungetService(ref);
				}
			}
		}

		private static boolean wants(Object property, String topic) {
			if (property instanceof String pattern) {
				return matches(pattern, topic);
			}
			if (property instanceof String[] patterns) {
				for (String pattern : patterns) {
					if (matches(pattern, topic)) {
						return true;
					}
				}
			}
			if (property instanceof Object[] values) {
				for (Object value : values) {
					if (value instanceof String pattern && matches(pattern, topic)) {
						return true;
					}
				}
			}
			return false;
		}

		private static boolean matches(String pattern, String topic) {
			if (pattern == null || topic == null) {
				return false;
			}
			if ("*".equals(pattern)) {
				return true;
			}
			if (pattern.endsWith("/*")) {
				String prefix = pattern.substring(0, pattern.length() - 2);
				return topic.equals(prefix) || topic.startsWith(prefix + "/");
			}
			return pattern.equals(topic);
		}
	}
}
