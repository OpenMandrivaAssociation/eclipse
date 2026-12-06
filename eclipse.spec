# Eclipse 4.43 workbench, compiled here against the Qt SWT.
# This replaces the 4.4.1 Tycho package. The application is
# org.eclipse.ui.ide.workbench.

%define __jar_repack %{nil}
%global debug_package %{nil}

Epoch:		1
Name:		eclipse
Version:	4.43
Release:	1
Summary:	Eclipse IDE on the Qt SWT port
Group:		Development/Tools
License:	EPL-2.0 and Apache-2.0
URL:		https://www.eclipse.org/

Source0:	eclipse.platform.ui-6863d5e.tar.xz
Source1:	eclipse.platform-a399aac.tar.xz
Source2:	eclipse.equinox-24ff6c2.tar.xz
Source3:	eclipse.emf-b940729.tar.xz
Source4:	build-eclipse.py
Source5:	eclipse.sh
Source6:	eclipse.desktop
# Snapshot of the om/ directory in this repository.
Source7:	eclipse-om.tar.xz

Patch0:		eclipse-jface-qt-islinux.patch
Patch1:		eclipse-filesystem-natives.patch
Patch2:		eclipse-transfer-public.patch

BuildRequires:	java-current-devel
BuildRequires:	python
BuildRequires:	swt >= 1.0-3
BuildRequires:	osgi-annotation
BuildRequires:	osgi-compendium
BuildRequires:	org.osgi.service.prefs
BuildRequires:	org.osgi.service.event
BuildRequires:	jna
BuildRequires:	jna-platform
BuildRequires:	jakarta-inject-api
BuildRequires:	jakarta-annotation-api
Requires:	java-current
Requires:	swt >= 1.0-3

%description
Eclipse IDE workbench built on the OpenMandriva Qt port of SWT.
The platform name is qt. The help bookshelf is not included.
JNA and the OSGi service APIs this workbench starts are packed
from the system jars.

%prep
%setup -q -c -T -n eclipse-%{version}
tar -xf %{SOURCE0}
tar -xf %{SOURCE1}
tar -xf %{SOURCE2}
tar -xf %{SOURCE3}
pushd eclipse.platform.ui
%patch -P 0 -p1
%patch -P 2 -p1
popd
pushd eclipse.platform
%patch -P 1 -p1
popd
tar -xf %{SOURCE7}

%build
export JAVA_HOME=%{_jvmdir}/java-openjdk
python -u %{SOURCE4} \
	--ui eclipse.platform.ui \
	--platform eclipse.platform \
	--equinox eclipse.equinox \
	--emf eclipse.emf \
	--om om \
	--swt-jar %{_javadir}/swt.jar \
	--work %{_builddir}/eclipse-work \
	--dest %{_builddir}/eclipse-image

%install
mkdir -p %{buildroot}%{_libdir}/eclipse
cp -a %{_builddir}/eclipse-image/. %{buildroot}%{_libdir}/eclipse/
mkdir -p %{buildroot}%{_bindir}
sed 's|@LIBDIR@|%{_libdir}|g' %{SOURCE5} > %{buildroot}%{_bindir}/eclipse
chmod 755 %{buildroot}%{_bindir}/eclipse
mkdir -p %{buildroot}%{_datadir}/applications
install -m 644 %{SOURCE6} %{buildroot}%{_datadir}/applications/eclipse.desktop
cp eclipse.platform.ui/LICENSE LICENSE.ui
cp eclipse.platform/LICENSE LICENSE.platform
cp eclipse.equinox/LICENSE LICENSE.equinox
cp eclipse.emf/LICENSE LICENSE.emf

%files
%license LICENSE.ui LICENSE.platform LICENSE.equinox LICENSE.emf
%{_bindir}/eclipse
%{_libdir}/eclipse
%{_datadir}/applications/eclipse.desktop
