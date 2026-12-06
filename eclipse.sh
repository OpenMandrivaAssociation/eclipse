#!/bin/sh
# Launch the Eclipse workbench on the Qt SWT.
JAVA="${JAVA_HOME:-/usr/lib/jvm/java-openjdk}/bin/java"
INSTALL="@LIBDIR@/eclipse"
LIBDIR="@LIBDIR@"
CONFIG="${XDG_CONFIG_HOME:-$HOME/.config}/eclipse"
DATA="${ECLIPSE_WORKSPACE:-$HOME/eclipse-workspace}"
mkdir -p "$CONFIG/configuration" "$DATA" || exit 1
exec "$JAVA" \
	--enable-native-access=ALL-UNNAMED \
	--enable-final-field-mutation=ALL-UNNAMED \
	--add-modules jdk.xml.dom \
	-Dswt.library.path="$LIBDIR/libswt-qt.so" \
	-Djava.library.path="$LIBDIR" \
	-Dosgi.install.area="file:${INSTALL}/" \
	-Dosgi.framework="file:${INSTALL}/plugins/org.eclipse.osgi.jar" \
	-Dosgi.configuration.area="file:${CONFIG}/configuration/" \
	-Dosgi.sharedConfiguration.area="file:${INSTALL}/configuration/" \
	-Declipse.application=org.eclipse.ui.ide.workbench \
	-Declipse.product=org.openmandriva.eclipse.product.ide \
	-Declipse.consoleLog=true \
	-cp "${INSTALL}:${INSTALL}/plugins/org.eclipse.osgi.jar" \
	WorkbenchLaunch \
	-consoleLog -nosplash \
	-data "$DATA" \
	"$@"
