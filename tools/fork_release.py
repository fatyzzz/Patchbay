#!/usr/bin/env python3
"""Build this fork's release zips on a Mac or Linux from an upstream release, with bml_build.py release.

  gh release download <tag> -R shaboogen-dev/Patchbay -p 'BML-<tag>-*.zip' -D UPSTREAM
  python3 tools/fork_release.py UPSTREAM [--jdk DIR] [--out DIR]

UPSTREAM holds upstream's BML-<v>-windows.zip, -linux.zip, -macos.zip and -workspace-maps.zip. Upstream's
loader/build.py needs MSVC and WSL for the agents, and its release builder a workspace with the framework
zips and map packs, none of which are in git. This script takes those from the upstream zips: the three
agents (checked against upstream's RELEASE-MANIFEST.json and the dylib record), the bundled fonts, the
framework folders (zipped again into frameworks/<id>/releases/, ignored by git; a framework with src-6.2/ gets its
6.2 variant added by tools/build_variant.py, whose default inputs can be overridden there) and the map packs. Everything
else of the core is built from loader/src as loader/build.py builds it. A jar whose classes come out the
same as upstream's keeps upstream's bytes (only the JDK named in the manifest would differ), so only jars
built from changed source differ. Then it runs bml_build.py release --loader <our core> in that workspace
and lists, per platform, which files differ from upstream's zip.

Output in --out (default dist/fork): BML-<version>-core.zip, release/BML-<version>-<platform>.zip,
release/BML-<version>-workspace-maps.zip, workspace/.
"""
from __future__ import annotations
import argparse, hashlib, importlib.util, io, json, os, re, shutil, subprocess, sys, tempfile, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PLATFORMS = ("windows", "linux", "macos")
FONT_DIR = "dev/bitwigre/bml/fonts/"
FIXED = (2026, 1, 1, 0, 0, 0)


def load(name: str, path: Path):
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def classes(jar: bytes | Path) -> dict[str, bytes]:
    with zipfile.ZipFile(io.BytesIO(jar) if isinstance(jar, bytes) else jar) as z:
        return {n: z.read(n) for n in z.namelist() if n != "META-INF/MANIFEST.MF"}


def keep_upstream(built: Path, upstream: bytes | None) -> bool:
    """Puts upstream's jar in place of ours when both hold the same classes; True when it did."""
    if upstream is None or classes(built) != classes(upstream):
        return False
    built.write_bytes(upstream)
    return True


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("upstream", type=Path)
    ap.add_argument("--jdk", type=Path, default=Path("/opt/homebrew/opt/openjdk@25"), help="a JDK 25 (default: %(default)s)")
    ap.add_argument("--out", type=Path, default=ROOT / "dist" / "fork")
    a = ap.parse_args()
    core = load("core_build", ROOT / "loader" / "build.py")
    kit = load("modkit_build", ROOT / "modkit" / "build.py")
    core.JDK = kit.JDK = a.jdk / "bin"
    javac = subprocess.run([str(core.JDK / "javac"), "-version"], capture_output=True, text=True).stdout.strip()
    if not javac.startswith("javac 25."):
        raise SystemExit(f"need JDK 25 (upstream builds with 25.0.4.1), found {javac!r}; pass --jdk")

    up = {p: next(a.upstream.glob(f"BML-*-{p}.zip"), None) for p in (*PLATFORMS, "workspace-maps")}
    if None in up.values():
        raise SystemExit(f"{a.upstream} must hold BML-<v>-windows/linux/macos/workspace-maps.zip, found {up}")
    upstream_version = re.sub(r"^BML-|-macos$", "", up["macos"].stem)
    zips = {p: zipfile.ZipFile(up[p]) for p in PLATFORMS}
    tops = {p: f"BML-{upstream_version}-{p}/" for p in PLATFORMS}
    upfile = lambda p, path: zips[p].read(tops[p] + path) if tops[p] + path in zips[p].namelist() else None
    manifest = json.loads(upfile("macos", "RELEASE-MANIFEST.json"))
    version = core.version()
    if version == upstream_version:
        raise SystemExit(f"LOADER_VERSION is still upstream's {version}: give the fork its own version")
    out = a.out.resolve()
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)

    # ---- the loader core, as loader/build.py main() builds it, with upstream's agents
    fonts = ROOT / "loader/src/loader/app/resources" / FONT_DIR  # ignored by git
    with zipfile.ZipFile(io.BytesIO(upfile("macos", "loader/app/bml-control.jar"))) as z:
        for n in z.namelist():
            if n.startswith(FONT_DIR) and not n.endswith(("/", "FONTS.md")):
                (fonts / n[len(FONT_DIR):]).write_bytes(z.read(n))
    name = f"BML-{version}-core"
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        cls = tmp / "classes"; cls.mkdir()
        if core.build_app(tmp, cls):
            raise SystemExit("bundled fonts missing")
        (tmp / "manifest.mf").write_text("Main-Class: dev.bitwigre.bml.BmlControlApp\n")
        stage = tmp / name
        shutil.copytree(core.SRC, stage, ignore=shutil.ignore_patterns("*.jar", "*.class", "*.so", "*.dylib", "jdk-include",
                                                                       "build-invoke", "build-helper-remap", "__pycache__"))
        core.build_tools(tmp, stage / "loader/tools")
        jar = stage / "loader/app/bml-control.jar"
        subprocess.run([str(core.JDK / "jar"), "--create", "--file", str(jar), f"--date={core.FIXED_DATE}",
                        "--manifest", str(tmp / "manifest.mf"), "-C", str(cls), "."], check=True)
        modules = core.check_modules(jar)
        core.build_api(tmp, stage / "loader/api/bml-api.jar")
        kept = [j.relative_to(stage).as_posix() for j in [jar, stage / "loader/api/bml-api.jar", *sorted((stage / "loader/tools").glob("*.jar"))]
                if keep_upstream(j, upfile("macos", j.relative_to(stage).as_posix()))]
        bin_dir = stage / "loader/jvmti/bin"
        bin_dir.mkdir(parents=True, exist_ok=True)
        for platform, agent, key in (("windows", "dll", "jvmti_dll_sha256"), ("linux", "so", "jvmti_so_sha256"),
                                     ("macos", "dylib", "jvmti_dylib_sha256")):
            data = upfile(platform, f"loader/jvmti/bin/bitwig-jvmti-tracer.{agent}")
            if data is None or sha(data) != manifest[key]:
                raise SystemExit(f"upstream {platform} zip: agent missing or not the one RELEASE-MANIFEST.json names")
            (bin_dir / f"bitwig-jvmti-tracer.{agent}").write_bytes(data)
        # the agent's source is still the one the dylib was built from (the JDK headers are another JDK's here)
        stale = [k for k in core.mac_record_stale() if not k.startswith("jdk-include/")]
        if stale or core.sha(bin_dir / "bitwig-jvmti-tracer.dylib") != core.mac_record()["dylib"]:
            raise SystemExit(f"the macOS agent's record doesn't match its source ({stale}) or the dylib")
        tool_hashes = {j.name: core.sha(j) for j in sorted((stage / "loader/tools").glob("*.jar"))}
        (stage / "RELEASE-MANIFEST.json").write_text(json.dumps({
            "name": name, "loader_version": version,
            "control_jar_sha256": core.sha(jar), "jvmti_dll_sha256": manifest["jvmti_dll_sha256"],
            "jvmti_so_sha256": manifest["jvmti_so_sha256"], "jvmti_dylib_sha256": manifest["jvmti_dylib_sha256"],
            "tool_jar_sha256": tool_hashes, "api_jar_sha256": core.sha(stage / "loader/api/bml-api.jar"),
            "control_jar_modules": modules, "control_jar_fonts": "bundled",
            "built_with": f"{javac} --release 21 (DarkTitleBar.java --release 22); unchanged jars and the agents "
                          f"from upstream's {upstream_version} release",
            "source": "loader/src",
        }, indent=2) + "\n", "utf8")
        core_zip = out / f"{name}.zip"
        with zipfile.ZipFile(core_zip, "w", zipfile.ZIP_DEFLATED) as z:
            for f in sorted(stage.rglob("*")):
                if f.is_file():
                    info = zipfile.ZipInfo(f"{name}/{f.relative_to(stage).as_posix()}", FIXED)
                    info.compress_type = zipfile.ZIP_DEFLATED
                    if f.suffix in core.EXECUTABLE:
                        info.create_system, info.external_attr = 3, 0o100755 << 16
                    z.writestr(info, f.read_bytes())
    print("CORE", core_zip.name, "upstream bytes kept:", ", ".join(kept))

    # ---- the mod kit: modkit/out with upstream's jars when ours have the same classes
    kit.OUT.mkdir(exist_ok=True)
    for jar, (src, release, main_class) in kit.PARTS.items():
        target = kit.OUT / jar
        kit.build_jar(src, release, main_class, target)
        if not keep_upstream(target, upfile("macos", f"modkit/{jar}")):
            print("MODKIT", jar, "differs from upstream's")
        (kit.OUT / (jar + ".src-sha256")).write_text(kit.source_hash(src) + "\n")

    # ---- the workspace: map packs and the accepted mods (the frameworks), from upstream's zips
    wsdir = out / "workspace"
    with zipfile.ZipFile(up["workspace-maps"]) as z:
        z.extractall(wsdir)
    info = json.loads(upfile("macos", "BUILD-INFO.json"))
    rows = []
    for m in info["mods"]:
        folder = ROOT / "frameworks" / m["id"]
        if not (folder / "mod.json").is_file():
            raise SystemExit(f"{m['id']} is not a framework in this repository; add it to the workspace's Mods/ by hand")
        (folder / "releases").mkdir(exist_ok=True)
        prefix = f"{tops['macos']}mods/{m['id']}/"
        with zipfile.ZipFile(folder / "releases" / f"{m['id']}-{m['version']}.zip", "w", zipfile.ZIP_DEFLATED) as z:
            for i in sorted(zips["macos"].infolist(), key=lambda i: i.filename):
                if i.filename.startswith(prefix) and i.filename != prefix:
                    entry = zipfile.ZipInfo(m["id"] + "/" + i.filename[len(prefix):], FIXED)
                    entry.compress_type, entry.external_attr = zipfile.ZIP_DEFLATED, i.external_attr
                    z.writestr(entry, b"" if i.is_dir() else zips["macos"].read(i))
        rows.append(f"| {m['id']} | `{m['id']}` | {m['version']} |")
    for m in info["mods"]:  # a framework with src-6.2/ also ships its Bitwig 6.2 build in variants/<build-key>/
        if (ROOT / "frameworks" / m["id"] / "src-6.2").is_dir():
            subprocess.run([sys.executable, str(ROOT / "tools/build_variant.py"), m["id"], "--jdk", str(a.jdk)], check=True)
    (wsdir / "Mods").mkdir()
    (wsdir / "Mods/README.md").write_text("| Mod | ID | Accepted |\n|---|---|---|\n" + "\n".join(rows) + "\n", "utf8")
    (wsdir / "workspace.json").write_text(json.dumps({"bml": str(ROOT), "maps": "maps"}) + "\n", "utf8")

    # ---- the release, with the repository's own builder
    rel = out / "release"
    subprocess.run([sys.executable, str(ROOT / "tools/bml_build.py"), "release", "--loader", str(core_zip), "--out", str(rel)],
                   check=True, env={**os.environ, "BML_WORKSPACE": str(wsdir)})
    for p in PLATFORMS:
        with zipfile.ZipFile(rel / f"BML-{version}-{p}.zip") as z:
            ours = {n[len(f"BML-{version}-{p}/"):]: z.read(n) for n in z.namelist() if not n.endswith("/")}
        theirs = {n[len(tops[p]):]: zips[p].read(n) for n in zips[p].namelist() if not n.endswith("/")}
        changed = sorted(n for n in ours.keys() & theirs.keys() if ours[n] != theirs[n])
        print(f"DIFF {p}: {len(ours)} files; changed {changed}; only ours {sorted(ours.keys() - theirs.keys())}; "
              f"only upstream's {sorted(theirs.keys() - ours.keys())}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
