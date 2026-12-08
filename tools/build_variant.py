#!/usr/bin/env python3
"""Add a kit mod's Bitwig 6.2 variant (variants/<build-key>/, docs/sdk/mods.md "Variants") to its release ZIP. macOS or Linux.

  python3 tools/build_variant.py <mod-id> [--zip RELEASE.zip] [--jdk DIR] [--pack ZIP] [--to-bitwig DIR] [--from-bitwig DIR]

For a mod folder with src-6.2/ (Java in the names of the pack's target build): src/ (in the names of mod.json's
built_against) is ported with tools/porter/SourcePorter.java, src-6.2/ is copied over it (same path replaces the
ported file), and the result is compiled against the target's compile jar and finished with `modkit finish` against
the target's bitwig.jar, which stops on any @Hook or opened member the target lacks. The variant folder holds what a
release folder holds (build_mod.release_files: mod.json built against the target with the hooks and opens of this
build, helper.jar, uses.tsv, README.md, package/ files, SHA256SUMS.txt) plus src-6.2/; same mod.id and mod.version.
The ZIP's other entries are kept as they are; an earlier variants/<build-key>/ is replaced. Deterministic.
--from-bitwig / --to-bitwig are folders with bitwig.jar and libs.jar.
"""
from __future__ import annotations
import argparse, hashlib, json, shutil, subprocess, sys, tempfile, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))
import build_mod  # noqa: E402
from build_mod import modkit, mod_uses, ws  # noqa: E402

CACHE = Path.home() / "Projects/fatyzzz-tools-public/.cache"
FIXED = (2026, 1, 1, 0, 0, 0)


def run(cmd: list, ok=(0,)) -> str:
    p = subprocess.run([str(c) for c in cmd], capture_output=True, text=True, errors="replace")
    if p.returncode not in ok:
        raise SystemExit(f"{Path(str(cmd[0])).name} {cmd[1]} failed ({p.returncode}):\n{p.stdout}{p.stderr}")
    return p.stdout


def compile_jar(java: Path, bitwig: Path) -> Path:
    """Signatures-only jar for javac, cached by the hash of Bitwig's jar and the kit."""
    kit = modkit.ensure()["bml-modkit.jar"]
    key = hashlib.sha256(bitwig.read_bytes() + kit.read_bytes()).hexdigest()[:16]
    target = modkit.CACHE / "variants" / f"{key}-compile.jar"
    if not target.is_file():
        target.parent.mkdir(parents=True, exist_ok=True)
        run([java, "-jar", kit, "compile-jar", bitwig, target.with_suffix(".tmp")])
        target.with_suffix(".tmp").replace(target)
    return target


def build(mod: str, jdk: Path, pack: Path, to_bw: Path, from_bw: Path, tmp: Path) -> tuple[str, dict[str, bytes]]:
    d, manifest, build_json = build_mod.load_mod(mod)
    java, javac, jar = (jdk / "bin" / t for t in ("java", "javac", "jar"))
    modkit.JDK = jdk / "bin"
    with zipfile.ZipFile(pack) as z:
        top = next(n for n in z.namelist() if n.endswith("/map.json")).rpartition("/")[0] + "/"
        key = json.loads(z.read(top + "map.json"))["target_build_key"]
        version = next(b["bitwig_version"] for b in json.loads(z.read(top + "builds.json"))["builds"] if b["build_key"] == key)
        ba = manifest["built_against"]
        remap = tmp / "remap.tsv.gz"
        remap.write_bytes(z.read(f"{top}remap/{ba['platform']}-{ba['bitwig_version']}__{key}.tsv.gz"))
    platform = key.split("-", 1)[0]
    deps = []
    for dep in build_json.get("classpath_mods", []):  # framework APIs name no Bitwig class: the root jars serve both builds
        dep, _, acc = dep.partition("@")
        rel = ws.mod_dir(dep) / "releases"
        z = rel / f"{dep}-{acc}.zip" if acc else None
        if not (z and z.is_file()):  # the fork keeps only the bundled release of each framework
            found = sorted(rel.glob(f"{dep}-*.zip"))
            if len(found) != 1:
                raise SystemExit(f"{dep}: want one release in {rel}, found {found}")
            z = found[0]
        deps.append(tmp / f"cp-{dep}.jar")
        deps[-1].write_bytes(build_mod.release_member(z, "helper.jar"))
    api = modkit.ensure()["bml-api.jar"]
    from_cp = [compile_jar(java, from_bw / "bitwig.jar"), from_bw / "libs.jar", api, *deps]
    to_cp = [compile_jar(java, to_bw / "bitwig.jar"), to_bw / "libs.jar", api, *deps]

    src = tmp / "src"
    out = run([java, ROOT / "tools/porter/SourcePorter.java", "--cp", ":".join(map(str, from_cp)), "--map", remap,
               "--src", d / "src", "--out", src], ok=(0, 2))  # 2: items for review, which src-6.2/ answers
    print(f"{mod}: {out.splitlines()[-1] if out.strip() else 'ported'}")
    for f in sorted((d / "src").rglob("*")):  # resources ship unchanged
        if f.is_file() and f.suffix != ".java":
            (src / f.relative_to(d / "src")).parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(f, src / f.relative_to(d / "src"))
    over = sorted(f for f in (d / "src-6.2").rglob("*") if f.is_file() and f.name != ".DS_Store")
    for f in over:
        (src / f.relative_to(d / "src-6.2")).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(f, src / f.relative_to(d / "src-6.2"))

    classes = tmp / "classes"; classes.mkdir()
    (tmp / "sources.txt").write_text("\n".join(f'"{f}"' for f in sorted(src.rglob("*.java"))))
    run([javac, "--release", str(build_json["release"]), "-nowarn", "-proc:none", "-encoding", "UTF-8"]
        + (["-g"] if build_json.get("debug") else []) + ["-implicit:none", "-sourcepath", src,
        "-cp", ":".join(map(str, to_cp)), "-d", classes, f"@{tmp / 'sources.txt'}"])
    print(run([java, "-jar", modkit.ensure()["bml-modkit.jar"], "finish", classes, tmp / "hooks.json",
               to_bw / "bitwig.jar", to_bw / "libs.jar", *deps]).strip())
    for f in sorted(src.rglob("*")):
        if f.is_file() and f.suffix != ".java":
            (classes / f.relative_to(src)).parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(f, classes / f.relative_to(src))
    run([jar, "--create", "--file", tmp / "helper.jar", f"--date={build_mod.FIXED_DATE}", "-C", classes, "."])
    helper = (tmp / "helper.jar").read_bytes()

    declared = json.loads(json.dumps(manifest))
    declared["built_against"] = {"bitwig_version": version, "platform": platform,
                                 "architecture": "universal" if platform == "macos" else "x64"}
    shipped = build_mod.kit_manifest(mod, declared, json.loads((tmp / "hooks.json").read_text("utf8")))
    uses = mod_uses.with_fields(mod_uses.uses(helper, to_bw / "bitwig.jar"), json.loads(shipped))
    files = {n: b for n, b in build_mod.release_files(d, helper, uses, shipped).items()
             if n != "build.json" and not n.startswith("src/")}  # SHA256SUMS.txt never covered those
    for f in over:
        files["src-6.2/" + f.relative_to(d / "src-6.2").as_posix()] = f.read_bytes()
    return key, files


def add_to_zip(zip_path: Path, mod: str, key: str, files: dict[str, bytes]) -> None:
    prefix = f"{mod}/variants/{key}/"
    entries = []
    with zipfile.ZipFile(zip_path) as z:
        for i in z.infolist():
            if not i.filename.startswith(prefix) and i.filename != f"{mod}/variants/":
                entries.append((i, z.read(i)))
    for n, b in files.items():
        i = zipfile.ZipInfo(prefix + n, FIXED)
        i.compress_type, i.external_attr = zipfile.ZIP_DEFLATED, 0o100644 << 16
        entries.append((i, b))
    tmp = zip_path.with_suffix(".tmp")
    with zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as z:
        for i, b in sorted(entries, key=lambda e: e[0].filename):
            z.writestr(i, b)
    tmp.replace(zip_path)


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("mod")
    ap.add_argument("--zip", type=Path, help="release ZIP to add the variant to (default: releases/<id>-<version>.zip)")
    ap.add_argument("--jdk", type=Path, default=CACHE / "jdk25/Contents/Home")
    ap.add_argument("--pack", type=Path, default=Path.home() / "Projects/fatyzzz-tools/automap/results/chain-62b1/release/macos-6.2-Beta-1-auto1_map.zip")
    ap.add_argument("--to-bitwig", type=Path, default=CACHE / "bitwig-6.2-beta1")
    ap.add_argument("--from-bitwig", type=Path, default=CACHE / "bitwig-6.1.4-win")
    a = ap.parse_args()
    d = ws.mod_dir(a.mod)
    if not (d / "src-6.2").is_dir():
        raise SystemExit(f"{a.mod}: no src-6.2/, nothing to build")
    for p in (a.pack, a.to_bitwig / "bitwig.jar", a.to_bitwig / "libs.jar", a.from_bitwig / "bitwig.jar", a.jdk / "bin/java"):
        if not p.exists():
            raise SystemExit(f"missing {p}")
    zip_path = a.zip or d / "releases" / f"{a.mod}-{json.loads((d / 'mod.json').read_text('utf-8-sig'))['mod']['version']}.zip"
    with tempfile.TemporaryDirectory() as tmp:
        key, files = build(a.mod, a.jdk, a.pack, a.to_bitwig, a.from_bitwig, Path(tmp))
    add_to_zip(zip_path, a.mod, key, files)
    print(f"{a.mod}: variants/{key}/ ({len(files)} files) -> {zip_path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
