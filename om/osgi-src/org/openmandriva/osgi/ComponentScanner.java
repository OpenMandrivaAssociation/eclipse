package org.openmandriva.osgi;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.framework.Constants;
import org.osgi.framework.InvalidSyntaxException;
import org.osgi.framework.ServiceEvent;
import org.osgi.framework.ServiceReference;

/**
 * Reads OSGi Declarative Services annotations from bundle class files and
 * registers the components. Equinox is running without an SCR implementation,
 * and the Eclipse workbench now publishes almost every service that way,
 * including {@code IContentTypeManager}. The annotations are class-retention,
 * so they live in {@code RuntimeInvisibleAnnotations} rather than reflection.
 */
public final class ComponentScanner {
	private static final String COMPONENT = "org/osgi/service/component/annotations/Component";
	private static final String REFERENCE = "org/osgi/service/component/annotations/Reference";
	private static final String ACTIVATE = "org/osgi/service/component/annotations/Activate";
	private static final String PROPERTY_TYPE = "org/osgi/service/component/annotations/ComponentPropertyType";
	private static final String SKIP = "org.eclipse.equinox.internal.event.EventComponent";
	private static final String CONTENT = "org.eclipse.core.runtime.content.IContentTypeManager";
	private static final String RESOURCES = "org.eclipse.core.resources";

	private final BundleContext context;
	private final List<Comp> pending = new ArrayList<>();
	private final List<Live> live = new ArrayList<>();
	private final Set<String> seen = new LinkedHashSet<>();
	private final Map<String, byte[]> classBytes = new HashMap<>();
	private final Set<String> classMisses = new LinkedHashSet<>();
	private boolean pumping;
	private boolean allowStart = true;

	public ComponentScanner(BundleContext context) {
		this.context = context;
	}

	public void install() {
		context.addServiceListener(event -> {
			if (event.getType() == ServiceEvent.REGISTERED) {
				boolean previous = allowStart;
				allowStart = false;
				try {
					pump();
					bindDynamic(event.getServiceReference());
				} finally {
					allowStart = previous;
				}
			}
		});
		context.addBundleListener(event -> {
			int type = event.getType();
			if (type == BundleEvent.STARTING || type == BundleEvent.STARTED) {
				boolean previous = allowStart;
				allowStart = false;
				try {
					discover(event.getBundle());
					pump();
				} finally {
					allowStart = previous;
				}
			}
		});
		for (Bundle bundle : context.getBundles()) {
			discover(bundle);
		}
		// The resources activator calls Platform.getContentTypeManager() and
		// aborts the whole IDE when that service is still missing.
		for (Comp comp : new ArrayList<>(pending)) {
			if (comp.className.contains(".content.ContentTypeManager")) {
				activate(comp);
			}
		}
		pump();
		int waiting = 0;
		synchronized (this) {
			waiting = pending.size();
		}
		System.out.println("eclipse-ds live=" + live.size() + " waiting=" + waiting);
		for (Comp comp : pending) {
			System.out.println("eclipse-ds waiting " + comp.className + " " + missing(comp));
		}
	}

	private void discover(Bundle bundle) {
		if (bundle.getBundleId() == 0 || bundle.getSymbolicName() == null) {
			return;
		}
		if ("org.openmandriva.osgi.services".equals(bundle.getSymbolicName())) {
			return;
		}
		Enumeration<URL> entries = bundle.findEntries("/", "*.class", true);
		if (entries == null) {
			return;
		}
		Map<String, byte[]> bytes = new HashMap<>();
		while (entries.hasMoreElements()) {
			URL url = entries.nextElement();
			String path = url.getPath();
			int slash = path.lastIndexOf('/');
			String file = slash < 0 ? path : path.substring(slash + 1);
			if (!file.endsWith(".class") || file.equals("package-info.class") || file.equals("module-info.class")) {
				continue;
			}
			try (InputStream in = url.openStream()) {
				byte[] data = in.readAllBytes();
				if (!mentions(data, "annotations/Component")) {
					continue;
				}
				String internal = path;
				int bang = internal.indexOf("!/");
				if (bang >= 0) {
					internal = internal.substring(bang + 2);
				}
				while (internal.startsWith("/")) {
					internal = internal.substring(1);
				}
				if (internal.endsWith(".class")) {
					internal = internal.substring(0, internal.length() - 6);
				}
				bytes.put(internal, data);
				classBytes.putIfAbsent(internal, data);
			} catch (IOException e) {
				System.out.println("eclipse-ds read " + url + " " + e);
			}
		}
		if (bytes.isEmpty()) {
			return;
		}
		for (Map.Entry<String, byte[]> entry : bytes.entrySet()) {
			try {
				Comp comp = parse(entry.getValue(), this::loadBytes);
				if (comp == null || SKIP.equals(comp.className) || !seen.add(comp.className)) {
					continue;
				}
				comp.bundle = bundle;
				pending.add(comp);
			} catch (RuntimeException | IOException e) {
				System.out.println("eclipse-ds parse " + entry.getKey() + " " + e);
			}
		}
	}

	private void pump() {
		synchronized (this) {
			if (pumping) {
				return;
			}
			pumping = true;
		}
		try {
			boolean progress = true;
			while (progress) {
				progress = false;
				List<Comp> snapshot;
				synchronized (this) {
					snapshot = new ArrayList<>(pending);
				}
				for (Comp comp : snapshot) {
					if (!ready(comp)) {
						continue;
					}
					if (activate(comp)) {
						progress = true;
					}
				}
			}
		} finally {
			synchronized (this) {
				pumping = false;
			}
		}
	}

	private boolean ready(Comp comp) {
		if (RESOURCES.equals(comp.bundle.getSymbolicName()) && !contentReady()) {
			return false;
		}
		for (Bind bind : comp.binds) {
			if (!bind.mandatory) {
				continue;
			}
			ServiceReference<?>[] refs = lookup(bind);
			if (refs == null || refs.length == 0) {
				return false;
			}
		}
		return true;
	}

	private boolean contentReady() {
		try {
			ServiceReference<?>[] refs = context.getServiceReferences(CONTENT, null);
			return refs != null && refs.length > 0;
		} catch (InvalidSyntaxException e) {
			return false;
		}
	}

	private String missing(Comp comp) {
		List<String> names = new ArrayList<>();
		for (Bind bind : comp.binds) {
			if (!bind.mandatory) {
				continue;
			}
			ServiceReference<?>[] refs = lookup(bind);
			if (refs == null || refs.length == 0) {
				names.add(bind.service);
			}
		}
		return names.isEmpty() ? "blocked" : "missing " + names;
	}

	private boolean activate(Comp comp) {
		synchronized (this) {
			if (!pending.contains(comp)) {
				return false;
			}
		}
		Bundle bundle = comp.bundle;
		try {
			if (!ensureStarted(bundle)) {
				return false;
			}
			BundleContext provider = bundle.getBundleContext();
			if (provider == null) {
				System.out.println("eclipse-ds no-context " + comp.className);
				return false;
			}
			Class<?> type = bundle.loadClass(comp.className);
			Object instance = construct(comp, type, provider);
			if (instance == null) {
				return false;
			}
			List<Bound> bound = new ArrayList<>();
			for (Bind bind : comp.binds) {
				if ("param".equals(bind.kind)) {
					continue;
				}
				bound.addAll(apply(comp, bind, instance, provider, false));
			}
			if (comp.activateName != null) {
				invokeHook(type, instance, comp.activateName, comp.activateDesc, provider, comp.properties);
			}
			if (!comp.services.isEmpty()) {
				provider.registerService(comp.services.toArray(String[]::new), instance, dictionary(comp.properties));
			}
			Live row = new Live(comp, instance, provider, bound);
			synchronized (this) {
				pending.remove(comp);
				live.add(row);
			}
			System.out.println("eclipse-ds on " + comp.className);
			return true;
		} catch (Throwable t) {
			System.out.println("eclipse-ds fail " + comp.className + " " + t);
			synchronized (this) {
				pending.remove(comp);
			}
			return false;
		}
	}

	private boolean ensureStarted(Bundle bundle) {
		int state = bundle.getState();
		if (state == Bundle.ACTIVE || state == Bundle.STARTING || state == Bundle.STOPPING) {
			return true;
		}
		if (!allowStart) {
			return false;
		}
		if (RESOURCES.equals(bundle.getSymbolicName()) && !contentReady()) {
			return false;
		}
		try {
			bundle.start();
			return true;
		} catch (Throwable t) {
			System.out.println("eclipse-ds start " + bundle.getSymbolicName() + " " + t);
			return false;
		}
	}

	private Object construct(Comp comp, Class<?> type, BundleContext provider) throws Exception {
		if (comp.ctorDesc == null) {
			Constructor<?> ctor = type.getDeclaredConstructor();
			ctor.setAccessible(true);
			return ctor.newInstance();
		}
		List<String> params = paramDescs(comp.ctorDesc);
		Class<?>[] types = new Class<?>[params.size()];
		Object[] args = new Object[params.size()];
		for (int i = 0; i < params.size(); i++) {
			types[i] = classOf(type, params.get(i));
			Bind bind = paramBind(comp, i);
			if (bind != null) {
				ServiceReference<?>[] refs = lookup(bind);
				args[i] = (refs == null || refs.length == 0) ? null : serviceArg(bind, refs[0], provider);
			} else {
				args[i] = contextArg(types[i], provider, comp.properties);
			}
		}
		for (Constructor<?> ctor : type.getDeclaredConstructors()) {
			if (ctor.getParameterCount() != types.length) {
				continue;
			}
			ctor.setAccessible(true);
			return ctor.newInstance(args);
		}
		throw new NoSuchMethodException(comp.className + comp.ctorDesc);
	}

	private static Bind paramBind(Comp comp, int index) {
		for (Bind bind : comp.binds) {
			if ("param".equals(bind.kind) && bind.param == index) {
				return bind;
			}
		}
		return null;
	}

	private List<Bound> apply(Comp comp, Bind bind, Object instance, BundleContext provider, boolean dynamicOnly) {
		if (dynamicOnly && !bind.dynamic) {
			return List.of();
		}
		ServiceReference<?>[] refs = lookup(bind);
		if (refs == null || refs.length == 0) {
			return List.of();
		}
		int limit = bind.multiple ? refs.length : 1;
		List<Bound> bound = new ArrayList<>();
		try {
			if ("field".equals(bind.kind)) {
				Field field = findField(instance.getClass(), bind.member);
				field.setAccessible(true);
				if (bind.multiple) {
					List<Object> values = new ArrayList<>();
					for (int i = 0; i < limit; i++) {
						values.add(serviceArg(bind, refs[i], provider));
						bound.add(new Bound(bind, refs[i]));
					}
					field.set(instance, values);
				} else {
					field.set(instance, serviceArg(bind, refs[0], provider));
					bound.add(new Bound(bind, refs[0]));
				}
				return bound;
			}
			Method method = findMethod(instance.getClass(), bind.member, bind.desc);
			method.setAccessible(true);
			for (int i = 0; i < limit; i++) {
				method.invoke(instance, methodArgs(method, bind, refs[i], provider));
				bound.add(new Bound(bind, refs[i]));
			}
		} catch (Throwable t) {
			System.out.println("eclipse-ds bind " + comp.className + "." + bind.member + " " + t);
		}
		return bound;
	}

	private void bindDynamic(ServiceReference<?> reference) {
		if (reference == null) {
			return;
		}
		String[] names = objectClass(reference);
		List<Live> rows;
		synchronized (this) {
			rows = new ArrayList<>(live);
		}
		for (Live row : rows) {
			for (Bind bind : row.comp.binds) {
				if (!bind.dynamic || "param".equals(bind.kind) || !accepts(bind, names)) {
					continue;
				}
				if (!bind.multiple && already(row, bind)) {
					continue;
				}
				if (bind.multiple && containsRef(row, reference)) {
					continue;
				}
				row.bound.addAll(apply(row.comp, bind, row.instance, row.provider, true));
			}
		}
	}

	private static boolean already(Live row, Bind bind) {
		for (Bound bound : row.bound) {
			if (bound.bind == bind) {
				return true;
			}
		}
		return false;
	}

	private static boolean containsRef(Live row, ServiceReference<?> reference) {
		for (Bound bound : row.bound) {
			if (bound.reference.equals(reference)) {
				return true;
			}
		}
		return false;
	}

	private static boolean accepts(Bind bind, String[] names) {
		for (String name : names) {
			if (bind.service.equals(name)) {
				return true;
			}
		}
		return false;
	}

	private static String[] objectClass(ServiceReference<?> reference) {
		Object value = reference.getProperty(Constants.OBJECTCLASS);
		if (value instanceof String[] names) {
			return names;
		}
		return new String[0];
	}

	private Object[] methodArgs(Method method, Bind bind, ServiceReference<?> reference, BundleContext provider) {
		Class<?>[] types = method.getParameterTypes();
		Object[] args = new Object[types.length];
		if (types.length == 0) {
			return args;
		}
		args[0] = ServiceReference.class.isAssignableFrom(types[0]) ? reference : serviceArg(bind, reference, provider);
		if (types.length > 1 && Map.class.isAssignableFrom(types[1])) {
			args[1] = propertiesOf(reference);
		}
		return args;
	}

	private Object serviceArg(Bind bind, ServiceReference<?> reference, BundleContext provider) {
		if (bind.passReference) {
			return reference;
		}
		return provider.getService(reference);
	}

	private static Map<String, Object> propertiesOf(ServiceReference<?> reference) {
		Map<String, Object> map = new HashMap<>();
		for (String key : reference.getPropertyKeys()) {
			map.put(key, reference.getProperty(key));
		}
		return map;
	}

	private byte[] loadBytes(String internal) {
		if (classBytes.containsKey(internal)) {
			return classBytes.get(internal);
		}
		if (classMisses.contains(internal)) {
			return null;
		}
		for (Bundle bundle : context.getBundles()) {
			URL url = bundle.getEntry(internal + ".class");
			if (url == null) {
				continue;
			}
			try (InputStream in = url.openStream()) {
				byte[] data = in.readAllBytes();
				classBytes.put(internal, data);
				return data;
			} catch (IOException e) {
				System.out.println("eclipse-ds class " + internal + " " + e.getMessage());
				return null;
			}
		}
		classMisses.add(internal);
		return null;
	}

	private ServiceReference<?>[] lookup(Bind bind) {
		try {
			return context.getServiceReferences(bind.service, bind.target);
		} catch (InvalidSyntaxException e) {
			System.out.println("eclipse-ds filter " + bind.target + " " + e.getMessage());
			return null;
		}
	}

	private static Object contextArg(Class<?> type, BundleContext provider, Map<String, Object> properties) {
		if (type == BundleContext.class) {
			return provider;
		}
		if (type == Bundle.class) {
			return provider.getBundle();
		}
		if (Map.class.isAssignableFrom(type)) {
			return properties;
		}
		return null;
	}

	private static void invokeHook(Class<?> type, Object instance, String name, String desc, BundleContext provider,
			Map<String, Object> properties) throws Exception {
		Method method = findMethod(type, name, desc);
		method.setAccessible(true);
		Class<?>[] types = method.getParameterTypes();
		Object[] args = new Object[types.length];
		for (int i = 0; i < types.length; i++) {
			args[i] = contextArg(types[i], provider, properties);
		}
		method.invoke(instance, args);
	}

	private static Class<?> classOf(Class<?> owner, String desc) throws ClassNotFoundException {
		if (desc.startsWith("L") && desc.endsWith(";")) {
			return owner.getClassLoader().loadClass(desc.substring(1, desc.length() - 1).replace('/', '.'));
		}
		return switch (desc) {
			case "I" -> int.class;
			case "Z" -> boolean.class;
			case "J" -> long.class;
			case "D" -> double.class;
			case "F" -> float.class;
			case "B" -> byte.class;
			case "C" -> char.class;
			case "S" -> short.class;
			default -> Object.class;
		};
	}

	private static Field findField(Class<?> type, String name) throws NoSuchFieldException {
		for (Class<?> cursor = type; cursor != null; cursor = cursor.getSuperclass()) {
			try {
				return cursor.getDeclaredField(name);
			} catch (NoSuchFieldException ignored) {
				// keep walking
			}
		}
		throw new NoSuchFieldException(name);
	}

	private static Method findMethod(Class<?> type, String name, String desc) throws NoSuchMethodException {
		List<String> want = desc == null ? List.of() : paramDescs(desc);
		for (Class<?> cursor = type; cursor != null; cursor = cursor.getSuperclass()) {
			for (Method method : cursor.getDeclaredMethods()) {
				if (!method.getName().equals(name)) {
					continue;
				}
				if (desc == null || method.getParameterCount() == want.size()) {
					return method;
				}
			}
		}
		throw new NoSuchMethodException(type.getName() + "#" + name);
	}

	private static java.util.Dictionary<String, Object> dictionary(Map<String, Object> properties) {
		java.util.Hashtable<String, Object> table = new java.util.Hashtable<>();
		for (Map.Entry<String, Object> entry : properties.entrySet()) {
			if (entry.getValue() != null) {
				table.put(entry.getKey(), entry.getValue());
			}
		}
		return table;
	}

	static final class Live {
		final Comp comp;
		final Object instance;
		final BundleContext provider;
		final List<Bound> bound;

		Live(Comp comp, Object instance, BundleContext provider, List<Bound> bound) {
			this.comp = comp;
			this.instance = instance;
			this.provider = provider;
			this.bound = bound;
		}
	}

	static final class Bound {
		final Bind bind;
		final ServiceReference<?> reference;

		Bound(Bind bind, ServiceReference<?> reference) {
			this.bind = bind;
			this.reference = reference;
		}
	}

	static final class Comp {
		Bundle bundle;
		String className;
		List<String> services = new ArrayList<>();
		Map<String, Object> properties = new LinkedHashMap<>();
		List<Bind> binds = new ArrayList<>();
		String ctorDesc;
		String activateName;
		String activateDesc;
	}

	static final class Bind {
		String kind;
		String member;
		String desc;
		int param = -1;
		String service;
		boolean mandatory = true;
		boolean multiple;
		boolean dynamic;
		boolean passReference;
		String target;
	}

	interface Bytes {
		byte[] get(String internalName);
	}

	static final class ClassIndex implements Bytes {
		private final Map<String, byte[]> local;
		private final Map<String, byte[]> extra = new HashMap<>();

		ClassIndex(Map<String, byte[]> local) {
			this.local = local;
		}

		@Override
		public byte[] get(String internalName) {
			byte[] data = local.get(internalName);
			if (data != null) {
				return data;
			}
			return extra.get(internalName);
		}
	}

	static Comp parse(byte[] data, Bytes bytes) throws IOException {
		ClassFile file = ClassFile.read(data);
		Ann component = file.ann(COMPONENT);
		if (component == null || file.isInterface()) {
			return null;
		}
		Comp comp = new Comp();
		comp.className = file.thisName.replace('/', '.');
		Object service = component.values.get("service");
		if (service instanceof List<?> list && !list.isEmpty()) {
			for (Object item : list) {
				if (item instanceof ClassName name) {
					comp.services.add(name.dotted);
				}
			}
		} else if (service instanceof ClassName name) {
			comp.services.add(name.dotted);
		} else {
			comp.services.addAll(interfaces(file, bytes));
		}
		for (Map.Entry<String, Object> entry : component.values.entrySet()) {
			if ("property".equals(entry.getKey()) && entry.getValue() instanceof List<?> list) {
				for (Object item : list) {
					if (item instanceof String text) {
						addProperty(comp.properties, text);
					}
				}
			}
		}
		for (Ann ann : file.invisible) {
			if (COMPONENT.equals(ann.type) || !isPropertyType(ann.type, bytes)) {
				continue;
			}
			applyPropertyType(comp.properties, ann, bytes);
		}
		for (Member field : file.fields) {
			Ann ref = field.ann(REFERENCE);
			if (ref != null) {
				comp.binds.add(bindOf("field", field.name, field.descriptor, field.signature, -1, ref));
			}
		}
		for (Member method : file.methods) {
			if ("<clinit>".equals(method.name)) {
				continue;
			}
			Ann activate = method.ann(ACTIVATE);
			if (activate != null && "<init>".equals(method.name)) {
				comp.ctorDesc = method.descriptor;
			} else if (activate != null && comp.activateName == null) {
				comp.activateName = method.name;
				comp.activateDesc = method.descriptor;
			}
			Ann ref = method.ann(REFERENCE);
			if (ref != null && !"<init>".equals(method.name)) {
				comp.binds.add(bindOf("method", method.name, method.descriptor, method.signature, -1, ref));
			}
			if (method.paramAnns == null) {
				continue;
			}
			List<String> params = paramDescs(method.descriptor);
			for (int i = 0; i < method.paramAnns.size() && i < params.size(); i++) {
				Ann pref = find(method.paramAnns.get(i), REFERENCE);
				if (pref == null) {
					continue;
				}
				if ("<init>".equals(method.name)) {
					comp.ctorDesc = method.descriptor;
				}
				String one = params.get(i);
				comp.binds.add(bindOf("param", method.name, "(" + one + ")V", null, i, pref));
			}
		}
		return comp;
	}

	private static Bind bindOf(String kind, String member, String desc, String signature, int param, Ann ref) {
		Bind bind = new Bind();
		bind.kind = kind;
		bind.member = member;
		bind.desc = desc;
		bind.param = param;
		String cardinality = enumName(ref.values.get("cardinality"));
		if (cardinality == null) {
			cardinality = "MANDATORY";
		}
		bind.multiple = "MULTIPLE".equals(cardinality) || "AT_LEAST_ONE".equals(cardinality);
		bind.mandatory = "MANDATORY".equals(cardinality) || "AT_LEAST_ONE".equals(cardinality);
		bind.dynamic = "DYNAMIC".equals(enumName(ref.values.get("policy")));
		Object target = ref.values.get("target");
		if (target instanceof String text && !text.isEmpty()) {
			bind.target = text;
		}
		boolean method = desc != null && desc.indexOf('(') >= 0;
		String raw = method ? firstParam(desc) : stripDesc(desc);
		bind.passReference = raw != null && raw.contains("org/osgi/framework/ServiceReference");
		Object declared = ref.values.get("service");
		if (declared instanceof ClassName name && !"java.lang.Object".equals(name.dotted)) {
			bind.service = name.dotted;
		} else if (bind.passReference || (raw != null && (raw.contains("java/util/List") || raw.contains("java/util/Collection")))) {
			String arg = signature == null ? null : firstTypeArg(signature);
			bind.service = arg == null ? "java.lang.Object" : arg;
		} else {
			bind.service = raw == null ? "java.lang.Object" : raw.replace('/', '.');
		}
		return bind;
	}

	private static String stripDesc(String desc) {
		if (desc == null) {
			return null;
		}
		String raw = desc;
		while (raw.startsWith("[")) {
			raw = raw.substring(1);
		}
		if (raw.startsWith("L") && raw.endsWith(";")) {
			raw = raw.substring(1, raw.length() - 1);
		}
		return raw;
	}

	private static String firstParam(String desc) {
		if (desc == null) {
			return null;
		}
		List<String> params = paramDescs(desc);
		if (params.isEmpty()) {
			return null;
		}
		String raw = params.get(0);
		while (raw.startsWith("[")) {
			raw = raw.substring(1);
		}
		if (raw.startsWith("L") && raw.endsWith(";")) {
			return raw.substring(1, raw.length() - 1);
		}
		return raw;
	}

	private static String firstTypeArg(String signature) {
		int lt = signature.indexOf('<');
		if (lt < 0 || lt + 1 >= signature.length() || signature.charAt(lt + 1) != 'L') {
			return null;
		}
		int semi = signature.indexOf(';', lt + 2);
		if (semi < 0) {
			return null;
		}
		return signature.substring(lt + 2, semi).replace('/', '.');
	}

	private static List<String> interfaces(ClassFile file, Bytes bytes) throws IOException {
		Set<String> names = new LinkedHashSet<>();
		ClassFile cursor = file;
		while (cursor != null) {
			for (String iface : cursor.interfaces) {
				names.add(iface.replace('/', '.'));
			}
			if (cursor.superName == null || "java/lang/Object".equals(cursor.superName)) {
				break;
			}
			byte[] superBytes = bytes.get(cursor.superName);
			cursor = superBytes == null ? null : ClassFile.read(superBytes);
		}
		names.removeIf(name -> name.startsWith("java."));
		return new ArrayList<>(names);
	}

	private static boolean isPropertyType(String internal, Bytes bytes) throws IOException {
		byte[] data = bytes.get(internal);
		if (data == null) {
			return false;
		}
		ClassFile file = ClassFile.read(data);
		return file.ann(PROPERTY_TYPE) != null;
	}

	private static void applyPropertyType(Map<String, Object> properties, Ann ann, Bytes bytes) throws IOException {
		byte[] data = bytes.get(ann.type);
		if (data == null) {
			return;
		}
		ClassFile file = ClassFile.read(data);
		String prefix = null;
		Map<String, Object> defaults = new HashMap<>();
		Map<String, String> returns = new HashMap<>();
		for (Member field : file.fields) {
			if ("PREFIX_".equals(field.name) && field.constant instanceof String text) {
				prefix = text;
			}
		}
		for (Member method : file.methods) {
			if (method.defaultValue != null) {
				defaults.put(method.name, method.defaultValue);
			}
			returns.put(method.name, method.descriptor);
		}
		Map<String, Object> values = new HashMap<>(defaults);
		values.putAll(ann.values);
		boolean single = values.size() == 1 && values.containsKey("value");
		String simple = ann.type.substring(ann.type.lastIndexOf('/') + 1);
		int dollar = simple.lastIndexOf('$');
		if (dollar >= 0) {
			simple = simple.substring(dollar + 1);
		}
		for (Map.Entry<String, Object> entry : values.entrySet()) {
			String key;
			if (single && "value".equals(entry.getKey())) {
				if (prefix == null || prefix.isEmpty()) {
					key = camel(simple);
				} else if (prefix.endsWith(".")) {
					key = prefix + camel(simple);
				} else {
					key = prefix;
				}
			} else {
				String base = camel(entry.getKey());
				if (prefix == null || prefix.isEmpty()) {
					key = base;
				} else if (prefix.endsWith(".")) {
					key = prefix + base;
				} else {
					key = prefix + "." + base;
				}
			}
			Object value = propertyValue(entry.getValue(), returns.get(entry.getKey()));
			if (value != null && !properties.containsKey(key)) {
				properties.put(key, value);
			}
		}
	}

	private static Object propertyValue(Object value, String descriptor) {
		if (value instanceof ClassName name) {
			return name.dotted;
		}
		if (value instanceof EnumConst en) {
			return en.name;
		}
		if (value instanceof List<?> list) {
			boolean array = descriptor != null && descriptor.contains("[");
			if (!array && list.size() == 1) {
				return propertyValue(list.get(0), descriptor);
			}
			if (list.isEmpty()) {
				return new String[0];
			}
			Object first = propertyValue(list.get(0), null);
			if (first instanceof String) {
				String[] out = new String[list.size()];
				for (int i = 0; i < list.size(); i++) {
					Object item = propertyValue(list.get(i), null);
					out[i] = item == null ? null : String.valueOf(item);
				}
				return out;
			}
			return list.toArray();
		}
		return value;
	}

	private static void addProperty(Map<String, Object> properties, String text) {
		int eq = text.indexOf('=');
		if (eq < 0) {
			return;
		}
		String left = text.substring(0, eq);
		String raw = text.substring(eq + 1);
		String name = left;
		String type = "String";
		int colon = left.indexOf(':');
		if (colon >= 0) {
			name = left.substring(0, colon);
			type = left.substring(colon + 1);
		}
		Object value = switch (type) {
			case "Integer" -> Integer.valueOf(raw);
			case "Long" -> Long.valueOf(raw);
			case "Float" -> Float.valueOf(raw);
			case "Double" -> Double.valueOf(raw);
			case "Byte" -> Byte.valueOf(raw);
			case "Short" -> Short.valueOf(raw);
			case "Character" -> raw.isEmpty() ? '\0' : raw.charAt(0);
			case "Boolean" -> Boolean.valueOf(raw);
			default -> raw;
		};
		Object existing = properties.get(name);
		if (existing == null) {
			properties.put(name, value);
		} else if (existing instanceof List<?> list) {
			@SuppressWarnings("unchecked")
			List<Object> copy = (List<Object>) existing;
			copy.add(value);
		} else {
			List<Object> copy = new ArrayList<>();
			copy.add(existing);
			copy.add(value);
			properties.put(name, copy);
		}
	}

	private static String camel(String name) {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < name.length(); i++) {
			char c = name.charAt(i);
			if (Character.isUpperCase(c)) {
				if (i > 0) {
					out.append('.');
				}
				out.append(Character.toLowerCase(c));
			} else {
				out.append(c);
			}
		}
		return out.toString();
	}

	private static String enumName(Object value) {
		if (value instanceof EnumConst en) {
			return en.name;
		}
		return null;
	}

	private static Ann find(List<Ann> anns, String type) {
		if (anns == null) {
			return null;
		}
		for (Ann ann : anns) {
			if (type.equals(ann.type)) {
				return ann;
			}
		}
		return null;
	}

	static List<String> paramDescs(String desc) {
		List<String> out = new ArrayList<>();
		int i = desc.indexOf('(');
		if (i < 0) {
			return out;
		}
		i++;
		while (i < desc.length() && desc.charAt(i) != ')') {
			int start = i;
			while (desc.charAt(i) == '[') {
				i++;
			}
			if (desc.charAt(i) == 'L') {
				i = desc.indexOf(';', i) + 1;
			} else {
				i++;
			}
			out.add(desc.substring(start, i));
		}
		return out;
	}

	private static boolean mentions(byte[] data, String needle) {
		byte[] want = needle.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
		outer:
		for (int i = 0; i + want.length <= data.length; i++) {
			for (int j = 0; j < want.length; j++) {
				if (data[i + j] != want[j]) {
					continue outer;
				}
			}
			return true;
		}
		return false;
	}

	record ClassName(String dotted) {
	}

	record EnumConst(String type, String name) {
	}

	static final class Ann {
		final String type;
		final Map<String, Object> values = new LinkedHashMap<>();

		Ann(String type) {
			this.type = type;
		}
	}

	static final class Member {
		String name;
		String descriptor;
		String signature;
		Object constant;
		Object defaultValue;
		List<Ann> invisible = List.of();
		List<List<Ann>> paramAnns;

		Ann ann(String type) {
			return find(invisible, type);
		}
	}

	static final class ClassFile {
		String thisName;
		String superName;
		final List<String> interfaces = new ArrayList<>();
		final List<Member> fields = new ArrayList<>();
		final List<Member> methods = new ArrayList<>();
		List<Ann> invisible = List.of();
		int access;

		boolean isInterface() {
			return (access & 0x0200) != 0;
		}

		Ann ann(String type) {
			return find(invisible, type);
		}

		static ClassFile read(byte[] data) throws IOException {
			DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
			if (in.readInt() != 0xCAFEBABE) {
				throw new IOException("not a class");
			}
			in.readUnsignedShort();
			in.readUnsignedShort();
			int count = in.readUnsignedShort();
			Object[] pool = new Object[count];
			byte[] tags = new byte[count];
			for (int i = 1; i < count; i++) {
				int tag = in.readUnsignedByte();
				tags[i] = (byte) tag;
				switch (tag) {
					case 1 -> pool[i] = in.readUTF();
					case 3 -> pool[i] = in.readInt();
					case 4 -> pool[i] = in.readFloat();
					case 5 -> {
						pool[i] = in.readLong();
						i++;
					}
					case 6 -> {
						pool[i] = in.readDouble();
						i++;
					}
					case 7, 8, 16, 19, 20 -> pool[i] = in.readUnsignedShort();
					case 9, 10, 11, 12, 17, 18 -> {
						in.readUnsignedShort();
						in.readUnsignedShort();
					}
					case 15 -> {
						in.readUnsignedByte();
						in.readUnsignedShort();
					}
					default -> throw new IOException("cp tag " + tag);
				}
			}
			ClassFile file = new ClassFile();
			file.access = in.readUnsignedShort();
			file.thisName = utf(pool, in.readUnsignedShort());
			int superIndex = in.readUnsignedShort();
			file.superName = superIndex == 0 ? null : utf(pool, superIndex);
			int ifaceCount = in.readUnsignedShort();
			for (int i = 0; i < ifaceCount; i++) {
				file.interfaces.add(utf(pool, in.readUnsignedShort()));
			}
			int fieldCount = in.readUnsignedShort();
			for (int i = 0; i < fieldCount; i++) {
				file.fields.add(readMember(in, pool, tags, false));
			}
			int methodCount = in.readUnsignedShort();
			for (int i = 0; i < methodCount; i++) {
				file.methods.add(readMember(in, pool, tags, true));
			}
			file.invisible = readAttributes(in, pool, tags, null).invisible;
			return file;
		}

		private static Member readMember(DataInputStream in, Object[] pool, byte[] tags, boolean method) throws IOException {
			Member member = new Member();
			in.readUnsignedShort();
			member.name = utf(pool, in.readUnsignedShort());
			member.descriptor = utf(pool, in.readUnsignedShort());
			Attr attr = readAttributes(in, pool, tags, member);
			member.invisible = attr.invisible;
			member.paramAnns = method ? attr.paramAnns : null;
			return member;
		}
	}

	static final class Attr {
		List<Ann> invisible = List.of();
		List<List<Ann>> paramAnns;
	}

	private static Attr readAttributes(DataInputStream in, Object[] pool, byte[] tags, Member member) throws IOException {
		Attr attr = new Attr();
		int count = in.readUnsignedShort();
		for (int i = 0; i < count; i++) {
			String name = utf(pool, in.readUnsignedShort());
			int len = in.readInt();
			byte[] body = in.readNBytes(len);
			DataInputStream data = new DataInputStream(new ByteArrayInputStream(body));
			switch (name) {
				case "RuntimeInvisibleAnnotations" -> attr.invisible = readAnns(data, pool);
				case "RuntimeVisibleAnnotations" -> {
					if (attr.invisible.isEmpty()) {
						attr.invisible = readAnns(data, pool);
					}
				}
				case "RuntimeInvisibleParameterAnnotations", "RuntimeVisibleParameterAnnotations" ->
					attr.paramAnns = readParamAnns(data, pool);
				case "Signature" -> {
					if (member != null) {
						member.signature = utf(pool, data.readUnsignedShort());
					}
				}
				case "ConstantValue" -> {
					if (member != null) {
						int index = data.readUnsignedShort();
						Object entry = pool[index];
						if (tags[index] == 8 && entry instanceof Integer utfIndex && pool[utfIndex] instanceof String text) {
							member.constant = text;
						} else {
							member.constant = entry;
						}
					}
				}
				case "AnnotationDefault" -> {
					if (member != null) {
						member.defaultValue = readValue(data, pool);
					}
				}
				default -> {
					// skipped
				}
			}
		}
		return attr;
	}

	private static List<List<Ann>> readParamAnns(DataInputStream in, Object[] pool) throws IOException {
		int n = in.readUnsignedByte();
		List<List<Ann>> out = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			out.add(readAnns(in, pool));
		}
		return out;
	}

	private static List<Ann> readAnns(DataInputStream in, Object[] pool) throws IOException {
		int n = in.readUnsignedShort();
		List<Ann> out = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			String desc = utf(pool, in.readUnsignedShort());
			String type = desc.startsWith("L") && desc.endsWith(";") ? desc.substring(1, desc.length() - 1) : desc;
			Ann ann = new Ann(type);
			int pairs = in.readUnsignedShort();
			for (int p = 0; p < pairs; p++) {
				String key = utf(pool, in.readUnsignedShort());
				ann.values.put(key, readValue(in, pool));
			}
			out.add(ann);
		}
		return out;
	}

	private static Object readValue(DataInputStream in, Object[] pool) throws IOException {
		int tag = in.readUnsignedByte();
		return switch (tag) {
			case 'B', 'C', 'I', 'S', 'Z' -> {
				Object v = pool[in.readUnsignedShort()];
				if (tag == 'Z' && v instanceof Integer n) {
					yield n.intValue() != 0;
				}
				if (tag == 'C' && v instanceof Integer n) {
					yield (char) n.intValue();
				}
				yield v;
			}
			case 'D', 'F', 'J' -> pool[in.readUnsignedShort()];
			case 's' -> utf(pool, in.readUnsignedShort());
			case 'c' -> new ClassName(className(utf(pool, in.readUnsignedShort())));
			case 'e' -> new EnumConst(utf(pool, in.readUnsignedShort()), utf(pool, in.readUnsignedShort()));
			case '@' -> {
				readAnns(new DataInputStream(new ByteArrayInputStream(singleAnn(in))), pool);
				yield null;
			}
			case '[' -> {
				int n = in.readUnsignedShort();
				List<Object> list = new ArrayList<>();
				for (int i = 0; i < n; i++) {
					list.add(readValue(in, pool));
				}
				yield list;
			}
			default -> throw new IOException("value tag " + tag);
		};
	}

	private static byte[] singleAnn(DataInputStream in) throws IOException {
		// Nested annotations are unused. Consume one annotation by reparsing is hard
		// once the stream position is inside it, so this path is not expected.
		throw new IOException("nested annotation");
	}

	private static String className(String desc) {
		String raw = desc;
		while (raw.startsWith("[")) {
			raw = raw.substring(1);
		}
		if (raw.startsWith("L") && raw.endsWith(";")) {
			raw = raw.substring(1, raw.length() - 1);
		}
		return raw.replace('/', '.');
	}

	private static String utf(Object[] pool, int index) throws IOException {
		Object value = pool[index];
		if (value instanceof String text) {
			return text;
		}
		if (value instanceof Integer next) {
			Object inner = pool[next];
			if (inner instanceof String text) {
				return text;
			}
		}
		throw new IOException("utf " + index + " " + (value == null ? "null" : value.getClass().getName()));
	}

	public static void main(String[] args) throws Exception {
		String dir = args.length == 0 ? "/tmp/eclipse-run/plugins" : args[0];
		Map<String, byte[]> all = new HashMap<>();
		try (var files = java.nio.file.Files.list(java.nio.file.Path.of(dir))) {
			for (java.nio.file.Path path : files.filter(p -> p.toString().endsWith(".jar")).toList()) {
				try (ZipFile zip = new ZipFile(path.toFile())) {
					Enumeration<? extends ZipEntry> entries = zip.entries();
					while (entries.hasMoreElements()) {
						ZipEntry entry = entries.nextElement();
						if (!entry.getName().endsWith(".class")) {
							continue;
						}
						try (InputStream in = zip.getInputStream(entry)) {
							byte[] data = in.readAllBytes();
							if (mentions(data, "annotations/Component")) {
								all.put(entry.getName().substring(0, entry.getName().length() - 6), data);
							}
						}
					}
				}
			}
		}
		// Property-type annotations are not themselves components. Pull any class the
		// component annotations name if it was missed by the filter.
		Bytes bytes = internal -> {
			byte[] data = all.get(internal);
			if (data != null) {
				return data;
			}
			return readOne(dir, internal);
		};
		List<String> lines = new ArrayList<>();
		for (Map.Entry<String, byte[]> entry : all.entrySet()) {
			try {
				Comp comp = parse(entry.getValue(), bytes);
				if (comp == null) {
					continue;
				}
				lines.add(comp.className + " svc=" + comp.services + " props=" + showProps(comp.properties) + " binds=" + describe(comp.binds)
						+ (comp.activateName == null ? "" : " activate=" + comp.activateName)
						+ (comp.ctorDesc == null ? "" : " ctor=" + comp.ctorDesc));
			} catch (Throwable t) {
				if (entry.getKey().endsWith("ContentTypeManager")) {
					t.printStackTrace(System.out);
				}
				lines.add("FAIL " + entry.getKey() + " " + t);
			}
		}
		Collections.sort(lines);
		for (String line : lines) {
			System.out.println(line);
		}
		System.out.println("count=" + lines.size());
	}

	private static String showProps(Map<String, Object> properties) {
		StringBuilder out = new StringBuilder("{");
		boolean first = true;
		for (Map.Entry<String, Object> entry : properties.entrySet()) {
			if (!first) {
				out.append(", ");
			}
			first = false;
			out.append(entry.getKey()).append('=');
			Object value = entry.getValue();
			if (value instanceof Object[] array) {
				out.append(java.util.Arrays.toString(array));
			} else {
				out.append(value);
			}
		}
		return out.append('}').toString();
	}

	private static String describe(List<Bind> binds) {
		List<String> out = new ArrayList<>();
		for (Bind bind : binds) {
			out.add(bind.kind + ":" + bind.member + ":" + bind.service + ":" + (bind.mandatory ? "req" : "opt")
					+ (bind.multiple ? "*" : "") + (bind.dynamic ? "~" : "") + (bind.passReference ? "&" : "")
					+ (bind.target == null ? "" : " target"));
		}
		return out.toString();
	}

	private static byte[] readOne(String dir, String internal) {
		try (var files = java.nio.file.Files.list(java.nio.file.Path.of(dir))) {
			for (java.nio.file.Path path : files.filter(p -> p.toString().endsWith(".jar")).toList()) {
				try (ZipFile zip = new ZipFile(path.toFile())) {
					ZipEntry entry = zip.getEntry(internal + ".class");
					if (entry == null) {
						continue;
					}
					try (InputStream in = zip.getInputStream(entry)) {
						return in.readAllBytes();
					}
				}
			}
		} catch (IOException e) {
			return null;
		}
		return null;
	}
}
