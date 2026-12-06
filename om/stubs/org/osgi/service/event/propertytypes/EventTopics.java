package org.osgi.service.event.propertytypes;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.osgi.service.component.annotations.ComponentPropertyType;

/**
 * Compile-time stand-in for the OSGi R7 event property type. Cooker's
 * osgi-compendium is R6 and does not ship this annotation.
 */
@ComponentPropertyType
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface EventTopics {
	String PREFIX_ = "event.topics";

	String[] value();
}
