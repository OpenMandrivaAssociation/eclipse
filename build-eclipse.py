#!/usr/bin/python
"""Compile the OpenMandriva Eclipse workbench against the Qt SWT jar.

The bundle set is the one the IDE was proven with: Equinox, the platform
runtime and resources, EMF, the e4 UI, and the IDE workbench. It is not a
Tycho build and it does not ship prebuilt Eclipse jars.
"""
import argparse
import os
import shutil
import subprocess
import sys

SKIP_DIRS = {
    ".git", ".settings", "bin", "target", "src_ant", "src-ant", "src-gen",
    "src_test", "src-test", "test", "tests", ".github", "about_files", "scripts",
}
SKIP_FILES = {
    "build.properties", "pom.xml", ".project", ".classpath", ".gitignore",
    "forceQualifierUpdate.txt", "customBuildCallbacks.xml", "MANIFEST.MF",
    "README.md", "readme.txt",
}
EXTRA_IMPORTS = {
    "org.eclipse.e4.ui.css.core": ["org.w3c.dom", "org.w3c.dom.css"],
    "org.eclipse.e4.ui.css.swt": ["org.w3c.dom", "org.w3c.dom.css"],
    "org.eclipse.e4.ui.css.swt.theme": ["org.w3c.dom", "org.w3c.dom.css"],
    "org.eclipse.e4.ui.workbench.swt": ["org.w3c.dom", "org.w3c.dom.css"],
}
UI_IMPORTS = {
    "org.eclipse.ui.workbench": ["org.eclipse.core.expressions"],
    "org.eclipse.ui.ide": ["org.eclipse.core.expressions"],
}
OPTIONAL_REQUIRES = {
    "org.eclipse.ltk.ui.refactoring": [
        "org.eclipse.compare",
        "org.eclipse.team.core",
        "org.eclipse.team.ui",
    ],
    "org.eclipse.ui.genericeditor": ["org.eclipse.compare"],
}

# (root, path under that root, flags)
# Flags: skip_compare, shrink, ltk_stub
BUNDLES = [
    ("equinox", "bundles/org.eclipse.osgi", ""),
    ("equinox", "bundles/org.eclipse.equinox.common", ""),
    ("platform", "runtime/bundles/org.eclipse.core.jobs", ""),
    ("equinox", "bundles/org.eclipse.equinox.registry", ""),
    ("equinox", "bundles/org.eclipse.equinox.preferences", ""),
    ("equinox", "bundles/org.eclipse.equinox.app", ""),
    ("equinox", "bundles/org.eclipse.equinox.bidi", ""),
    ("equinox", "bundles/org.eclipse.equinox.event", ""),
    ("platform", "runtime/bundles/org.eclipse.core.contenttype", ""),
    ("platform", "runtime/bundles/org.eclipse.core.runtime", ""),
    ("platform", "runtime/bundles/org.eclipse.core.expressions", ""),
    ("platform", "runtime/bundles/org.eclipse.e4.core.di.annotations", ""),
    ("platform", "runtime/bundles/org.eclipse.e4.core.di", ""),
    ("platform", "runtime/bundles/org.eclipse.e4.core.contexts", ""),
    ("platform", "runtime/bundles/org.eclipse.e4.core.services", ""),
    ("platform", "runtime/bundles/org.eclipse.e4.core.di.extensions", ""),
    ("platform", "runtime/bundles/org.eclipse.e4.core.di.extensions.supplier", ""),
    ("platform", "resources/bundles/org.eclipse.core.filesystem", "win32"),
    ("platform", "resources/bundles/org.eclipse.core.resources", ""),
    ("emf", "plugins/org.eclipse.emf.common", ""),
    ("emf", "plugins/org.eclipse.emf.ecore", ""),
    ("emf", "plugins/org.eclipse.emf.ecore.xmi", ""),
    ("emf", "plugins/org.eclipse.emf.ecore.change", ""),
    ("ui", "bundles/org.eclipse.core.commands", ""),
    ("ui", "bundles/org.eclipse.jface", ""),
    ("ui", "bundles/org.eclipse.e4.core.commands", ""),
    ("ui", "bundles/org.eclipse.e4.emf.xpath", ""),
    ("ui", "bundles/org.eclipse.e4.ui.di", ""),
    ("ui", "bundles/org.eclipse.e4.ui.services", ""),
    ("ui", "bundles/org.eclipse.core.databinding.observable", ""),
    ("ui", "bundles/org.eclipse.core.databinding.property", ""),
    ("ui", "bundles/org.eclipse.core.databinding", ""),
    ("ui", "bundles/org.eclipse.e4.ui.model.workbench", ""),
    ("ui", "bundles/org.eclipse.e4.ui.css.core", ""),
    ("ui", "bundles/org.eclipse.e4.ui.css.swt", ""),
    ("ui", "bundles/org.eclipse.e4.ui.css.swt.theme", ""),
    ("ui", "bundles/org.eclipse.e4.ui.bindings", ""),
    ("ui", "bundles/org.eclipse.e4.ui.widgets", ""),
    ("ui", "bundles/org.eclipse.e4.ui.workbench3", ""),
    ("ui", "bundles/org.eclipse.e4.ui.dialogs", ""),
    ("ui", "bundles/org.eclipse.urischeme", ""),
    ("ui", "bundles/org.eclipse.jface.databinding", ""),
    ("ui", "bundles/org.eclipse.e4.ui.workbench", ""),
    ("ui", "bundles/org.eclipse.e4.ui.workbench.swt", ""),
    ("ui", "bundles/org.eclipse.e4.ui.workbench.renderers.swt", ""),
    ("ui", "bundles/org.eclipse.e4.ui.workbench.addons.swt", ""),
    ("ui", "bundles/org.eclipse.text", ""),
    ("ui", "bundles/org.eclipse.jface.text", ""),
    # views and the workbench import each other. Compile them as one unit.
    ("ui", "bundles/org.eclipse.ui.workbench", "with_views"),
    ("ui", "bundles/org.eclipse.ui.views", "prebuilt"),
    ("ui", "bundles/org.eclipse.ui.forms", ""),
    ("ui", "bundles/org.eclipse.ui.navigator", ""),
    ("ui", "bundles/org.eclipse.ui", ""),
    ("ui", "bundles/org.eclipse.e4.ui.ide", ""),
    ("ui", "bundles/org.eclipse.ui.ide", ""),
    ("ui", "bundles/org.eclipse.core.filebuffers", ""),
    ("platform", "team/bundles/org.eclipse.compare.core", ""),
    ("ui", "bundles/org.eclipse.jface.notifications", ""),
    ("ui", "bundles/org.eclipse.ltk.core.refactoring", ""),
    ("ui", "bundles/org.eclipse.ui.views.properties.tabbed", ""),
    ("ui", "bundles/org.eclipse.ui.workbench.texteditor", ""),
    ("ui", "bundles/org.eclipse.ui.editors", ""),
    ("ui", "bundles/org.eclipse.ui.genericeditor", "skip_compare"),
    ("ui", "bundles/org.eclipse.ltk.ui.refactoring", "skip_compare,shrink,ltk_stub"),
    ("ui", "bundles/org.eclipse.ui.navigator.resources", ""),
    # ProjectExplorer lives in navigator.resources. That bundle imports ui.ide,
    # so the application bundle is compiled after both.
    ("ui", "bundles/org.eclipse.ui.ide.application", ""),
]

PRODUCT_ID = "org.openmandriva.eclipse.product.ide"
ABOUT = (
    "Eclipse IDE on Qt.&#10;"
    "Workbench application org.eclipse.ui.ide.workbench.&#10;"
    "OpenMandriva Qt port of SWT (platform qt).&#10;"
    "https://openmandriva.org"
)

# Start order from the configuration the workbench was launched with.
# The framework jar itself is not listed.
START_ORDER = [
    "org.eclipse.swt",
    "org.osgi.service.event",
    "org.osgi.service.prefs",
    "jakarta.inject",
    "jakarta.annotation-api",
    "com.sun.jna",
    "com.sun.jna.platform",
    "org.eclipse.equinox.common",
    "org.eclipse.equinox.registry",
    "org.openmandriva.eclipse.product",
    "org.eclipse.equinox.preferences",
    "org.eclipse.equinox.app",
    "org.eclipse.equinox.bidi",
    "org.eclipse.equinox.event",
    "org.eclipse.core.jobs",
    "org.eclipse.core.contenttype",
    "org.eclipse.core.runtime",
    "org.eclipse.core.expressions",
    "org.eclipse.e4.core.services",
    "org.eclipse.e4.core.di",
    "org.eclipse.e4.core.di.annotations",
    "org.eclipse.e4.core.contexts",
    "org.eclipse.e4.core.di.extensions",
    "org.eclipse.e4.core.di.extensions.supplier",
    "org.eclipse.core.filesystem",
    "org.eclipse.core.resources",
    "org.eclipse.emf.common",
    "org.eclipse.emf.ecore",
    "org.eclipse.emf.ecore.xmi",
    "org.eclipse.emf.ecore.change",
    "org.eclipse.core.commands",
    "org.eclipse.e4.core.commands",
    "org.eclipse.e4.emf.xpath",
    "org.eclipse.e4.ui.model.workbench",
    "org.eclipse.e4.ui.css.core",
    "org.eclipse.e4.ui.css.swt",
    "org.eclipse.e4.ui.css.swt.theme",
    "org.eclipse.e4.ui.bindings",
    "org.eclipse.e4.ui.di",
    "org.eclipse.e4.ui.services",
    "org.eclipse.e4.ui.dialogs",
    "org.eclipse.e4.ui.widgets",
    "org.eclipse.e4.ui.workbench3",
    "org.eclipse.e4.ui.workbench",
    "org.eclipse.jface",
    "org.eclipse.core.databinding.observable",
    "org.eclipse.core.databinding.property",
    "org.eclipse.core.databinding",
    "org.eclipse.jface.databinding",
    "org.eclipse.urischeme",
    "org.eclipse.e4.ui.workbench.swt",
    "org.eclipse.e4.ui.workbench.renderers.swt",
    "org.eclipse.e4.ui.workbench.addons.swt",
    "org.openmandriva.eclipse.qt",
    "org.openmandriva.osgi.services",
    "org.eclipse.ui.workbench",
    "org.eclipse.ui",
    "org.eclipse.text",
    "org.eclipse.jface.text",
    "org.eclipse.ui.forms",
    "org.eclipse.ui.views",
    "org.eclipse.ui.navigator",
    "org.eclipse.e4.ui.ide",
    "org.eclipse.ui.ide",
    "org.eclipse.ui.ide.application",
    "org.eclipse.help",
    "org.eclipse.equinox.p2.engine",
    "org.eclipse.equinox.p2.metadata",
    "org.eclipse.core.net",
    "org.eclipse.ui.navigator.resources",
    "org.eclipse.core.filebuffers",
    "org.eclipse.compare.core",
    "org.eclipse.jface.notifications",
    "org.eclipse.ltk.core.refactoring",
    "org.eclipse.ltk.ui.refactoring",
    "org.eclipse.ui.views.properties.tabbed",
    "org.eclipse.ui.workbench.texteditor",
    "org.eclipse.ui.editors",
    "org.eclipse.ui.genericeditor",
]


def javac_bin(java_home):
    return os.path.join(java_home, "bin", "javac")


def jar_bin(java_home):
    return os.path.join(java_home, "bin", "jar")


def unfold(text):
    logical = []
    for line in text.splitlines():
        if line.startswith(" ") or line.startswith("\t"):
            if not logical:
                raise SystemExit("manifest continuation without a header")
            logical[-1] += line[1:]
        elif line.strip() == "":
            break
        else:
            logical.append(line.rstrip("\r"))
    return logical


def fold(logical):
    out = []
    for line in logical:
        raw = line
        while len(raw.encode("utf-8")) > 72:
            out.append(raw[:72])
            raw = " " + raw[72:]
        out.append(raw)
    return "\r\n".join(out) + "\r\n\r\n"


def header_map(logical):
    headers = []
    for line in logical:
        if ":" not in line:
            raise SystemExit("bad manifest line: " + line[:80])
        name, value = line.split(":", 1)
        headers.append((name, value.lstrip()))
    return headers


def bsn_of(headers):
    for name, value in headers:
        if name == "Bundle-SymbolicName":
            return value.split(";")[0].strip()
    raise SystemExit("manifest has no Bundle-SymbolicName")


def add_imports(headers, packages):
    if not packages:
        return headers
    found = False
    out = []
    for name, value in headers:
        if name == "Import-Package":
            found = True
            extra = [p for p in packages if p not in value]
            if extra:
                value = value.rstrip() + "," + ",".join(extra)
        out.append((name, value))
    if not found:
        out.append(("Import-Package", ",".join(packages)))
    return out


def split_clauses(value):
    parts = []
    current = []
    quoted = False
    for ch in value:
        if ch == '"':
            quoted = not quoted
        if ch == "," and not quoted:
            parts.append("".join(current).strip())
            current = []
            continue
        current.append(ch)
    tail = "".join(current).strip()
    if tail:
        parts.append(tail)
    return parts


def soften_requires(headers):
    name = bsn_of(headers)
    optional = OPTIONAL_REQUIRES.get(name)
    if not optional:
        return headers
    out = []
    for key, value in headers:
        if key == "Require-Bundle":
            parts = []
            for token in split_clauses(value):
                bsn = token.split(";")[0].strip()
                if bsn in optional and "resolution:=optional" not in token:
                    token += ";resolution:=optional"
                parts.append(token)
            value = ",".join(parts)
        out.append((key, value))
    return out


def drop_missing_activator(headers):
    if bsn_of(headers) != "org.eclipse.ltk.ui.refactoring":
        return headers
    return [(key, value) for key, value in headers if key != "Bundle-Activator"]


def write_manifest(path, headers):
    data = fold([f"{name}: {value}" for name, value in headers])
    with open(path, "w", encoding="utf-8", newline="") as fh:
        fh.write(data)


def source_dirs(bundle):
    path = os.path.join(bundle, "build.properties")
    if not os.path.isfile(path):
        src = os.path.join(bundle, "src")
        return [src] if os.path.isdir(src) else []
    lines = open(path, encoding="utf-8", errors="replace").read().splitlines()
    collecting = False
    buf = []
    for line in lines:
        if not collecting:
            if line.startswith("source.."):
                collecting = True
                buf.append(line.split("=", 1)[1])
                if not line.rstrip().endswith("\\"):
                    break
            continue
        if line[:1].isspace():
            buf.append(line)
            if not line.rstrip().endswith("\\"):
                break
            continue
        break
    raw = " ".join(buf).replace("\\", " ")
    dirs = []
    for part in raw.split(","):
        part = part.strip().strip("/")
        if not part or part.startswith("#"):
            continue
        # src-gen is the Windows jextract output. Do not compile it.
        if part == "src-gen" or part.startswith("src-gen/"):
            continue
        dirs.append(os.path.join(bundle, part))
    return dirs


def walk_java(dirs, pred):
    files = []
    for root_dir in dirs:
        if not os.path.isdir(root_dir):
            continue
        for dp, dns, fns in os.walk(root_dir):
            dns[:] = [d for d in dns if d not in SKIP_DIRS and not d.startswith(".")]
            for fn in fns:
                if not fn.endswith(".java") or fn == "module-info.java":
                    continue
                if fn == "Win32Handler.java":
                    continue
                path = os.path.join(dp, fn)
                if pred(path):
                    files.append(path)
    return files


def keep_all(path):
    return True


def skip_compare(path):
    with open(path, encoding="utf-8", errors="replace") as fh:
        text = fh.read()
    return "import org.eclipse.compare" not in text and "import org.eclipse.team" not in text


def summarize(err):
    pkgs = []
    for line in err.splitlines():
        if " error:" in line and len(pkgs) < 12:
            pkgs.append(line.strip()[:200])
    return pkgs


def run_javac(java_home, name, files, classpath, classes, release, work):
    os.makedirs(classes, exist_ok=True)
    listing = os.path.join(work, name.replace("/", "_") + ".srclist")
    with open(listing, "w", encoding="utf-8") as fh:
        fh.write("\n".join(files))
        fh.write("\n")
    cmd = [
        javac_bin(java_home), "--release", release, "-encoding", "UTF-8",
        "-proc:none", "-Xmaxerrs", "10000", "-d", classes,
        "-cp", classpath, "@" + listing,
    ]
    proc = subprocess.run(cmd, capture_output=True, text=True)
    err = proc.stderr or ""
    err_path = os.path.join(work, name.replace("/", "_") + ".err")
    with open(err_path, "w", encoding="utf-8") as fh:
        fh.write(err)
    return proc.returncode == 0, err


def jar_classes(java_home, classes, dest):
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    if os.path.isfile(dest):
        os.remove(dest)
    subprocess.check_call(
        [jar_bin(java_home), "--create", "--file", dest, "-C", classes, "."],
        stdout=subprocess.DEVNULL,
    )


def compile_bundle(java_home, name, files, classpath, classes, work, shrink):
    release = "22"
    dropped = []
    if not files:
        os.makedirs(classes, exist_ok=True)
        print(f"{name}: no java")
        return True
    while True:
        ok, err = run_javac(java_home, name, files, classpath, classes, release, work)
        if ok:
            print(f"{name}: OK {len(files)} dropped={len(dropped)}")
            return True
        if not shrink:
            print(f"{name}: FAIL files={len(files)} errors={err.count(' error:')}")
            print("\n".join(summarize(err)))
            return False
        bad = set()
        for line in err.splitlines():
            if ".java:" in line and " error:" in line:
                bad.add(line.split(":", 1)[0])
        if not bad:
            print(f"{name}: FAIL with no file list")
            print("\n".join(err.splitlines()[:30]))
            return False
        kept = [path for path in files if path not in bad]
        if len(kept) == len(files):
            print(f"{name}: FAIL could not drop")
            return False
        dropped.extend(sorted(bad))
        print(f"{name}: drop {len(bad)} keep {len(kept)}")
        files = kept
        shutil.rmtree(classes, ignore_errors=True)
        if not files or len(dropped) > 400:
            print(f"{name}: shrink gave up")
            return False


def copy_tree(src, dest, skip_java):
    if not src or not os.path.isdir(src):
        return
    for dp, dns, fns in os.walk(src):
        dns[:] = [d for d in dns if d not in SKIP_DIRS and not d.startswith(".")]
        rel = os.path.relpath(dp, src)
        parts = [] if rel == "." else rel.split(os.sep)
        if "src" in parts:
            i = parts.index("src")
            parts = parts[:i] + parts[i + 1:]
        for fn in fns:
            if fn.startswith("."):
                continue
            if skip_java and (fn.endswith(".java") or fn in SKIP_FILES):
                continue
            if not skip_java and not fn.endswith(".class") and fn != "Application.e4xmi":
                if fn.endswith(".java"):
                    continue
            outdir = os.path.join(dest, *parts) if parts else dest
            os.makedirs(outdir, exist_ok=True)
            shutil.copy2(os.path.join(dp, fn), os.path.join(outdir, fn))


def flatten_resources(src_dirs, dest):
    for root in src_dirs:
        if not os.path.isdir(root):
            continue
        for dp, dns, fns in os.walk(root):
            dns[:] = [d for d in dns if d not in SKIP_DIRS and not d.startswith(".")]
            rel = os.path.relpath(dp, root)
            for fn in fns:
                if fn.endswith(".java") or fn in SKIP_FILES or fn.startswith("."):
                    continue
                outdir = dest if rel == "." else os.path.join(dest, rel)
                os.makedirs(outdir, exist_ok=True)
                shutil.copy2(os.path.join(dp, fn), os.path.join(outdir, fn))


def stage_dir(work):
    stage = os.path.join(work, "stage")
    if os.path.isdir(stage):
        shutil.rmtree(stage)
    os.makedirs(stage)
    return stage


def jar_cfm(java_home, dest, manifest, stage):
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    subprocess.check_call(
        [jar_bin(java_home), "cfm", dest, manifest, "-C", stage, "."],
        stdout=subprocess.DEVNULL,
    )


def read_headers(bundle):
    path = os.path.join(bundle, "META-INF", "MANIFEST.MF")
    text = open(path, encoding="utf-8", errors="replace").read()
    return header_map(unfold(text))


def assemble_bundle(java_home, bundle, classes, plugins, work):
    headers = read_headers(bundle)
    name = bsn_of(headers)
    headers = add_imports(headers, EXTRA_IMPORTS.get(name, []))
    headers = add_imports(headers, UI_IMPORTS.get(name, []))
    headers = soften_requires(headers)
    headers = drop_missing_activator(headers)
    stage = stage_dir(work)
    copy_tree(bundle, stage, True)
    flatten_resources(source_dirs(bundle), stage)
    copy_tree(classes, stage, False)
    mf = os.path.join(work, "MANIFEST.MF")
    write_manifest(mf, headers)
    dest = os.path.join(plugins, name + ".jar")
    jar_cfm(java_home, dest, mf, stage)
    print("bundle", name, os.path.getsize(dest))
    return name


def simple_headers(name, version, exports, require=None, extra=None):
    headers = [
        ("Manifest-Version", "1.0"),
        ("Bundle-ManifestVersion", "2"),
        ("Bundle-Name", name),
        ("Bundle-SymbolicName", name),
        ("Bundle-Version", version),
        ("Bundle-Vendor", "OpenMandriva"),
    ]
    if exports:
        headers.append(("Export-Package", ",".join(f'{p};version="{version}"' for p in exports)))
    if require:
        headers.append(("Require-Bundle", require))
    if extra:
        headers.extend(extra)
    return headers


def packages_in(root):
    pkgs = set()
    for dp, dns, fns in os.walk(root):
        if any(fn.endswith(".class") for fn in fns):
            rel = os.path.relpath(dp, root)
            if rel != ".":
                pkgs.add(rel.replace(os.sep, "."))
    return pkgs


def write_bundle(java_home, plugins, work, name, version, stage, exports, require=None, extra=None):
    mf = os.path.join(work, "MANIFEST.MF")
    write_manifest(mf, simple_headers(name, version, exports, require, extra))
    dest = os.path.join(plugins, name + ".jar")
    jar_cfm(java_home, dest, mf, stage)
    print("bundle", name, os.path.getsize(dest))
    return name


def wrap_jar(java_home, src_jar, symbolic, version, plugins, work, require=None):
    import zipfile
    stage = stage_dir(work)
    with zipfile.ZipFile(src_jar) as zf:
        zf.extractall(stage)
    man = os.path.join(stage, "META-INF", "MANIFEST.MF")
    if os.path.isfile(man):
        os.remove(man)
    exports = sorted(packages_in(stage))
    return write_bundle(java_home, plugins, work, symbolic, version, stage, exports, require)


def wrap_packages(java_home, src_jar, prefixes, symbolic, version, plugins, work, extra_dir=None):
    """Pack selected packages from a system jar into one OSGi bundle."""
    import zipfile
    stage = stage_dir(work)
    with zipfile.ZipFile(src_jar) as zf:
        for info in zf.infolist():
            name = info.filename
            if info.is_dir():
                continue
            if any(name.startswith(prefix) for prefix in prefixes):
                zf.extract(info, stage)
    if extra_dir and os.path.isdir(extra_dir):
        for dp, dns, fns in os.walk(extra_dir):
            rel = os.path.relpath(dp, extra_dir)
            dest = stage if rel == "." else os.path.join(stage, rel)
            os.makedirs(dest, exist_ok=True)
            for fn in fns:
                if fn.endswith(".class"):
                    shutil.copy2(os.path.join(dp, fn), os.path.join(dest, fn))
    exports = sorted(packages_in(stage))
    if not exports:
        raise SystemExit("no packages wrapped from " + src_jar + " for " + symbolic)
    return write_bundle(java_home, plugins, work, symbolic, version, stage, exports)


def wrap_swt(java_home, swt_jar, plugins, work):
    import zipfile
    stage = stage_dir(work)
    with zipfile.ZipFile(swt_jar) as zf:
        zf.extractall(stage)
    man = os.path.join(stage, "META-INF", "MANIFEST.MF")
    if os.path.isfile(man):
        os.remove(man)
    pkgs = sorted(packages_in(stage))
    export = ",".join(f'{p};version="3.136.0"' for p in pkgs)
    headers = [
        ("Manifest-Version", "1.0"),
        ("Bundle-ManifestVersion", "2"),
        ("Bundle-Name", "SWT"),
        ("Bundle-SymbolicName", "org.eclipse.swt; singleton:=true"),
        ("Bundle-Version", "3.136.0.om"),
        ("Bundle-Vendor", "OpenMandriva"),
        ("Bundle-RequiredExecutionEnvironment", "JavaSE-21"),
        ("Export-Package", export),
        ("DynamicImport-Package", "javax.imageio"),
        ("Provide-Capability", "eclipse.swt;image.format=svg"),
        ("Automatic-Module-Name", "org.eclipse.swt"),
    ]
    mf = os.path.join(work, "MANIFEST.MF")
    write_manifest(mf, headers)
    dest = os.path.join(plugins, "org.eclipse.swt.jar")
    jar_cfm(java_home, dest, mf, stage)
    print("bundle org.eclipse.swt", os.path.getsize(dest))


def compile_tree(java_home, name, src, classpath, classes, work):
    files = walk_java([src], keep_all)
    if not files:
        raise SystemExit(name + " has no Java sources")
    ok = compile_bundle(java_home, name, files, classpath, classes, work, False)
    if not ok:
        raise SystemExit("compile failed: " + name)


def build_stubs(java_home, om, work):
    # Cooker's osgi-compendium is R6. It has @Component and @Reference, and it
    # does not have ComponentPropertyType or EventTopics. The IBM shared-class
    # types and the PDE API tools annotations are not packaged either.
    ann = os.path.join(work, "ann")
    os.makedirs(ann, exist_ok=True)
    stub_root = os.path.join(om, "stubs")
    files = []
    files.extend(walk_java([os.path.join(stub_root, "com/ibm/oti/shared")], keep_all))
    files.extend(walk_java([os.path.join(stub_root, "org/eclipse/pde/api/tools/annotations")], keep_all))
    # R7 DS annotations. These override the R6 copies in osgi-compendium,
    # which reject @Activate and @Reference on constructors.
    files.extend(walk_java([
        os.path.join(stub_root, "org/osgi/service/component/annotations")
    ], keep_all))
    ok, err = run_javac(java_home, "ann", files, "/usr/share/java/osgi-annotation.jar", ann, "21", work)
    if not ok:
        print(err)
        raise SystemExit("annotation stubs failed")
    jdt = os.path.join(work, "jdtann")
    os.makedirs(jdt, exist_ok=True)
    jdt_files = walk_java([os.path.join(om, "jdtann-src")], keep_all)
    ok, err = run_javac(java_home, "jdtann", jdt_files, "", jdt, "21", work)
    if not ok:
        print(err)
        raise SystemExit("jdt annotation stubs failed")
    ext = os.path.join(work, "osgiext")
    os.makedirs(ext, exist_ok=True)
    event = os.path.join(stub_root, "org/osgi/service/event/propertytypes/EventTopics.java")
    ok, err = run_javac(
        java_home, "osgiext", [event],
        ann + ":/usr/share/java/osgi-compendium.jar", ext, "21", work,
    )
    if not ok:
        print(err)
        raise SystemExit("EventTopics stub failed")
    # Workbench and the IDE import org.eclipse.help. The real help
    # bundles are not built; these types are enough for those imports.
    help_classes = os.path.join(work, "helpstub")
    os.makedirs(help_classes, exist_ok=True)
    help_files = walk_java([os.path.join(om, "help-src")], keep_all)
    ok, err = run_javac(java_home, "helpstub", help_files, "", help_classes, "21", work)
    if not ok:
        print(err)
        raise SystemExit("help stubs failed")
    # ide imports p2 types for the configuration log. ide.application
    # imports the proxy service. The real bundles are assembled later.
    p2_classes = os.path.join(work, "p2stub")
    os.makedirs(p2_classes, exist_ok=True)
    p2_files = walk_java([os.path.join(om, "p2-src")], keep_all)
    ok, err = run_javac(java_home, "p2stub", p2_files, "", p2_classes, "21", work)
    if not ok:
        print(err)
        raise SystemExit("p2 stubs failed")
    net_classes = os.path.join(work, "netstub")
    os.makedirs(net_classes, exist_ok=True)
    net_files = walk_java([os.path.join(om, "net-src")], keep_all)
    ok, err = run_javac(java_home, "netstub", net_files, "", net_classes, "21", work)
    if not ok:
        print(err)
        raise SystemExit("net stubs failed")
    print("stubs: OK")
    return [ann, jdt, ext, help_classes, p2_classes, net_classes]


def ltk_stub(java_home, om, classes, classpath, work):
    src = os.path.join(om, "ltk-ui-stub")
    files = walk_java([src], keep_all)
    ok, err = run_javac(java_home, "ltk.ui.stub", files, classpath + ":" + classes, classes, "22", work)
    if not ok:
        print(err)
        raise SystemExit("RefactoringUI stub failed")
    print("RefactoringUI stub: OK")


def system_jars():
    names = [
        "/usr/share/java/osgi-annotation.jar",
        "/usr/share/java/osgi-compendium.jar",
        "/usr/share/java/jna.jar",
        "/usr/share/java/jna-platform.jar",
        "/usr/share/java/jakarta.inject-api.jar",
        "/usr/share/java/jakarta.annotation-api.jar",
    ]
    missing = [path for path in names if not os.path.isfile(path)]
    if missing:
        raise SystemExit("missing jars: " + " ".join(missing))
    return names


def write_config(dest, names):
    have = set(names)
    entries = []
    for name in START_ORDER:
        if name not in have:
            raise SystemExit("start list names a bundle that was not built: " + name)
        entries.append("reference\\:file\\:" + name + ".jar@start")
    cfg = os.path.join(dest, "configuration")
    os.makedirs(cfg, exist_ok=True)
    body = "\n".join([
        "osgi.bundles.defaultStartLevel=4",
        "eclipse.product=" + PRODUCT_ID,
        "eclipse.application=org.eclipse.ui.ide.workbench",
        "eclipse.consoleLog=true",
        "osgi.bundles=" + ",".join(entries),
        "",
    ])
    with open(os.path.join(cfg, "config.ini"), "w", encoding="utf-8") as fh:
        fh.write(body)


def build_product(java_home, om, plugins, work):
    stage = stage_dir(work)
    classpath = [os.path.join(plugins, name) for name in sorted(os.listdir(plugins)) if name.endswith(".jar")]
    compile_tree(java_home, "product", os.path.join(om, "product-src"), ":".join(classpath), stage, work)
    xml = (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<?eclipse version="3.4"?>\n'
        "<plugin>\n"
        '   <extension id="ide" point="org.eclipse.core.runtime.products">\n'
        '      <product application="org.eclipse.ui.ide.workbench" name="Eclipse IDE">\n'
        f'         <property name="aboutText" value="{ABOUT}"/>\n'
        "      </product>\n"
        "   </extension>\n"
        '   <extension point="org.eclipse.ui.helpSupport">\n'
        '      <config class="org.openmandriva.eclipse.product.QtHelpUI"/>\n'
        "   </extension>\n"
        '   <extension point="org.eclipse.core.runtime.adapters">\n'
        '      <factory class="org.openmandriva.eclipse.product.TextOutlineFactory"'
        ' adaptableType="org.eclipse.ui.texteditor.ITextEditor">\n'
        '         <adapter type="org.eclipse.ui.views.contentoutline.IContentOutlinePage"/>\n'
        "      </factory>\n"
        "   </extension>\n"
        '   <extension point="org.eclipse.ui.startup">\n'
        '      <startup class="org.openmandriva.eclipse.product.WorkspaceSeed"/>\n'
        "   </extension>\n"
        "</plugin>\n"
    )
    with open(os.path.join(stage, "plugin.xml"), "w", encoding="utf-8") as fh:
        fh.write(xml)
    extra = [
        ("Bundle-SymbolicName", "org.openmandriva.eclipse.product; singleton:=true"),
    ]
    # simple_headers also sets Bundle-SymbolicName. Override by building headers here.
    headers = [
        ("Manifest-Version", "1.0"),
        ("Bundle-ManifestVersion", "2"),
        ("Bundle-Name", "Eclipse IDE on Qt"),
        ("Bundle-SymbolicName", "org.openmandriva.eclipse.product; singleton:=true"),
        ("Bundle-Version", "1.0.0"),
        ("Bundle-Vendor", "OpenMandriva"),
        ("Bundle-ActivationPolicy", "lazy"),
        ("Require-Bundle",
         "org.eclipse.swt,"
         "org.eclipse.jface,"
         "org.eclipse.ui,"
         "org.eclipse.ui.workbench,"
         "org.eclipse.ui.views,"
         "org.eclipse.ui.workbench.texteditor,"
         "org.eclipse.ui.ide,"
         "org.eclipse.text,"
         "org.eclipse.core.runtime,"
         "org.eclipse.equinox.common,"
         "org.eclipse.core.resources,"
         "org.eclipse.core.filebuffers,"
         "org.eclipse.help"),
    ]
    del extra
    mf = os.path.join(work, "MANIFEST.MF")
    write_manifest(mf, headers)
    dest = os.path.join(plugins, "org.openmandriva.eclipse.product.jar")
    jar_cfm(java_home, dest, mf, stage)
    print("bundle org.openmandriva.eclipse.product", os.path.getsize(dest))


def build_ours(java_home, om, plugins, work, swt_jar):
    classes = os.path.join(work, "classes", "om")
    welcome = os.path.join(om, "welcome")
    reg = os.path.join(om, "osgi-src")
    cp = ":".join([
        swt_jar,
        "/usr/share/java/jakarta.annotation-api.jar",
        os.path.join(plugins, "org.eclipse.osgi.jar"),
        "/usr/share/java/osgi-compendium.jar",
    ])
    files = walk_java([welcome, reg], keep_all)
    ok = compile_bundle(java_home, "om", files, cp, classes, work, False)
    if not ok:
        raise SystemExit("openmandriva bundles failed")
    model = os.path.join(welcome, "Application.e4xmi")
    shutil.copy2(model, os.path.join(classes, "Application.e4xmi"))

    stage = stage_dir(work)
    shutil.copytree(
        os.path.join(classes, "org/openmandriva/eclipse"),
        os.path.join(stage, "org/openmandriva/eclipse"),
    )
    shutil.copy2(os.path.join(classes, "Application.e4xmi"), os.path.join(stage, "Application.e4xmi"))
    headers = [
        ("Manifest-Version", "1.0"),
        ("Bundle-ManifestVersion", "2"),
        ("Bundle-SymbolicName", "org.openmandriva.eclipse.qt; singleton:=true"),
        ("Bundle-Version", "1.0.0"),
        ("Bundle-Name", "Eclipse on Qt"),
        ("Bundle-Vendor", "OpenMandriva"),
        ("Require-Bundle", 'org.eclipse.swt;bundle-version="[3.136.0,4.0.0)"'),
        ("Import-Package", 'jakarta.annotation;version="[2.0.0,4.0.0)"'),
        ("Bundle-ActivationPolicy", "lazy"),
    ]
    mf = os.path.join(work, "MANIFEST.MF")
    write_manifest(mf, headers)
    jar_cfm(java_home, os.path.join(plugins, "org.openmandriva.eclipse.qt.jar"), mf, stage)

    stage = stage_dir(work)
    shutil.copytree(
        os.path.join(classes, "org/openmandriva/osgi"),
        os.path.join(stage, "org/openmandriva/osgi"),
    )
    headers = [
        ("Manifest-Version", "1.0"),
        ("Bundle-ManifestVersion", "2"),
        ("Bundle-SymbolicName", "org.openmandriva.osgi.services"),
        ("Bundle-Version", "1.0.0"),
        ("Bundle-Name", "OSGi service stand-ins"),
        ("Bundle-Vendor", "OpenMandriva"),
        ("Bundle-Activator", "org.openmandriva.osgi.ServiceRegistrar"),
        ("Import-Package", 'org.osgi.framework,org.osgi.service.event;version="[1.3,2)"'),
        ("Provide-Capability",
         'osgi.extender;osgi.extender="osgi.component";version:Version="1.5",osgi.service;objectClass:List<String>="org.osgi.service.event.EventAdmin"'),
    ]
    write_manifest(mf, headers)
    jar_cfm(java_home, os.path.join(plugins, "org.openmandriva.osgi.services.jar"), mf, stage)


def build_help_p2_net(java_home, om, plugins, work):
    help_classes = os.path.join(work, "classes", "help")
    compile_tree(java_home, "help", os.path.join(om, "help-src"), "", help_classes, work)
    stage = stage_dir(work)
    copy_tree(help_classes, stage, False)
    write_bundle(java_home, plugins, work, "org.eclipse.help", "3.10.0", stage, sorted(packages_in(stage)))

    p2_classes = os.path.join(work, "classes", "p2")
    compile_tree(java_home, "p2", os.path.join(om, "p2-src"), "", p2_classes, work)
    stage = stage_dir(work)
    engine = os.path.join(p2_classes, "org/eclipse/equinox/p2/engine")
    copy_tree(engine, os.path.join(stage, "org/eclipse/equinox/p2/engine"), False)
    write_bundle(
        java_home, plugins, work, "org.eclipse.equinox.p2.engine", "2.8.0", stage,
        ["org.eclipse.equinox.p2.engine"],
    )
    stage = stage_dir(work)
    os.makedirs(os.path.join(stage, "META-INF"))
    write_bundle(java_home, plugins, work, "org.eclipse.equinox.p2.metadata", "2.7.0", stage, [])
    # The metadata stub classes are not in that empty jar. ide only needs the
    # engine types plus an empty metadata bundle on the start list. The
    # IInstallableUnit class still has to be visible, so export it from engine
    # by including the class there too.
    stage = stage_dir(work)
    copy_tree(p2_classes, stage, False)
    write_bundle(
        java_home, plugins, work, "org.eclipse.equinox.p2.engine", "2.8.0", stage,
        sorted(packages_in(stage)),
    )

    net_classes = os.path.join(work, "classes", "net")
    compile_tree(java_home, "net", os.path.join(om, "net-src"), "", net_classes, work)
    stage = stage_dir(work)
    copy_tree(net_classes, stage, False)
    write_bundle(
        java_home, plugins, work, "org.eclipse.core.net", "1.5.0", stage,
        sorted(packages_in(stage)),
    )


def build_launcher(java_home, om, dest, plugins, work):
    classes = os.path.join(work, "launcher")
    src = os.path.join(om, "WorkbenchLaunch.java")
    os.makedirs(classes, exist_ok=True)
    cp = os.path.join(plugins, "org.eclipse.osgi.jar")
    proc = subprocess.run(
        [javac_bin(java_home), "--release", "21", "-encoding", "UTF-8", "-proc:none",
         "-d", classes, "-cp", cp, src],
        capture_output=True, text=True,
    )
    if proc.returncode != 0:
        print(proc.stderr)
        raise SystemExit("WorkbenchLaunch failed")
    shutil.copy2(os.path.join(classes, "WorkbenchLaunch.class"), os.path.join(dest, "WorkbenchLaunch.class"))
    print("launcher: OK")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--ui", required=True)
    parser.add_argument("--platform", required=True)
    parser.add_argument("--equinox", required=True)
    parser.add_argument("--emf", required=True)
    parser.add_argument("--om", required=True)
    parser.add_argument("--swt-jar", required=True)
    parser.add_argument("--work", required=True)
    parser.add_argument("--dest", required=True)
    args = parser.parse_args()
    java_home = os.environ.get("JAVA_HOME", "/usr/lib/jvm/java-openjdk")
    roots = {
        "ui": args.ui,
        "platform": args.platform,
        "equinox": args.equinox,
        "emf": args.emf,
    }
    os.makedirs(args.work, exist_ok=True)
    plugins = os.path.join(args.dest, "plugins")
    if os.path.isdir(args.dest):
        shutil.rmtree(args.dest)
    os.makedirs(plugins)
    stubs = build_stubs(java_home, args.om, args.work)
    sys_jars = system_jars()
    built = []
    classes_for = {}
    for root_key, rel, flags in BUNDLES:
        bundle = os.path.join(roots[root_key], rel)
        if not os.path.isdir(bundle):
            raise SystemExit("missing bundle " + bundle)
        name = os.path.basename(bundle)
        flagset = set(filter(None, flags.split(",")))
        if "prebuilt" in flagset:
            if bundle not in classes_for:
                raise SystemExit("prebuilt bundle was not compiled: " + bundle)
            continue
        pred = skip_compare if "skip_compare" in flagset else keep_all
        if "win32" in flagset:
            pred = keep_all
        files = walk_java(source_dirs(bundle), pred)
        views_bundle = None
        if "with_views" in flagset:
            views_bundle = os.path.join(roots["ui"], "bundles/org.eclipse.ui.views")
            files.extend(walk_java(source_dirs(views_bundle), keep_all))
        classes = os.path.join(args.work, "classes", name)
        # The framework jar carries the OSGi R7 API. The system
        # osgi-compendium is R6 and must not hide those packages.
        cp_parts = stubs + built + [args.swt_jar] + sys_jars
        ok = compile_bundle(
            java_home, name, files, ":".join(cp_parts), classes, args.work,
            "shrink" in flagset,
        )
        if not ok:
            return 1
        if "ltk_stub" in flagset:
            ltk_stub(java_home, args.om, classes, ":".join(cp_parts), args.work)
        if views_bundle is not None:
            views_classes = os.path.join(args.work, "classes", "org.eclipse.ui.views")
            os.makedirs(views_classes, exist_ok=True)
            for dp, dns, fns in os.walk(classes):
                rel = os.path.relpath(dp, classes)
                # IViewRegistry and the other org.eclipse.ui.views types are
                # workbench API. Only the views bundle's subpackages move.
                view_pkg = (
                    rel.startswith("org/eclipse/ui/views/")
                    or rel == "org/eclipse/ui/internal/views"
                    or rel.startswith("org/eclipse/ui/internal/views/")
                )
                if not view_pkg:
                    continue
                dest = os.path.join(views_classes, rel)
                os.makedirs(dest, exist_ok=True)
                for fn in fns:
                    shutil.move(os.path.join(dp, fn), os.path.join(dest, fn))
            views_jar = os.path.join(args.work, "lib", "org.eclipse.ui.views.jar")
            jar_classes(java_home, views_classes, views_jar)
            built.append(views_jar)
            classes_for[views_bundle] = views_classes
        jar_path = os.path.join(args.work, "lib", name + ".jar")
        jar_classes(java_home, classes, jar_path)
        built.append(jar_path)
        classes_for[bundle] = classes
    print("compiled", len(built))
    wrap_swt(java_home, args.swt_jar, plugins, args.work)
    # aarch64 cooker does not publish the standalone event and prefs jars.
    # osgi-compendium has the same service classes. EventTopics is compiled
    # with the stubs and added so the 1.4 import range stays satisfied.
    compendium = "/usr/share/java/osgi-compendium.jar"
    wrap_packages(
        java_home, compendium, ["org/osgi/service/event/"],
        "org.osgi.service.event", "1.4.1", plugins, args.work,
        extra_dir=os.path.join(args.work, "osgiext"),
    )
    wrap_packages(
        java_home, compendium, ["org/osgi/service/prefs/"],
        "org.osgi.service.prefs", "1.1.2", plugins, args.work,
    )
    wrap_jar(java_home, "/usr/share/java/jakarta.inject-api.jar", "jakarta.inject", "2.0.1", plugins, args.work)
    wrap_jar(java_home, "/usr/share/java/jakarta.annotation-api.jar", "jakarta.annotation-api", "3.0.0", plugins, args.work)
    wrap_jar(java_home, "/usr/share/java/jna.jar", "com.sun.jna", "5.19.1", plugins, args.work)
    wrap_jar(
        java_home, "/usr/share/java/jna-platform.jar", "com.sun.jna.platform", "5.19.1",
        plugins, args.work,
        'com.sun.jna;bundle-version="[5.8.0,6.0.0)";visibility:=reexport',
    )
    names = ["org.eclipse.swt", "org.osgi.service.event", "org.osgi.service.prefs",
             "jakarta.inject", "jakarta.annotation-api", "com.sun.jna", "com.sun.jna.platform"]
    for root_key, rel, flags in BUNDLES:
        bundle = os.path.join(roots[root_key], rel)
        names.append(assemble_bundle(java_home, bundle, classes_for[bundle], plugins, args.work))
    build_ours(java_home, args.om, plugins, args.work, args.swt_jar)
    names += ["org.openmandriva.eclipse.qt", "org.openmandriva.osgi.services"]
    build_help_p2_net(java_home, args.om, plugins, args.work)
    names += [
        "org.eclipse.help", "org.eclipse.equinox.p2.engine",
        "org.eclipse.equinox.p2.metadata", "org.eclipse.core.net",
    ]
    build_product(java_home, args.om, plugins, args.work)
    names.append("org.openmandriva.eclipse.product")
    build_launcher(java_home, args.om, args.dest, plugins, args.work)
    write_config(args.dest, names)
    print("plugins", len([n for n in os.listdir(plugins) if n.endswith(".jar")]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
