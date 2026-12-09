# fatyzzz/Patchbay fork

This fork is upstream [shaboogen-dev/Patchbay](https://github.com/shaboogen-dev/Patchbay) plus faster mod
preparation. Nothing here is sent upstream. Releases are tagged `<upstream version>-fz.<n>`, e.g.
`0.36.0-dev.17-fz.1`, with assets named like upstream's (`BML-<tag>-windows.zip`, `-linux.zip`, `-macos.zip`,
`-workspace-maps.zip`).

## What differs from upstream

Branch `fast-prepare` (on top of `main`, which tracks upstream `main`):

1. `Cache parsed remap maps and class hierarchy in the classfile tools`:
   `loader/src/loader/tools/src/HelperBytecodeRemapper.java` keeps parsed `remap/*.tsv.gz` maps in a static
   map (each run gets a copy), `AccessWidener.java` keeps the Bitwig class hierarchy per jar.
2. `Run classfile tools in parallel and keep their class loaders`:
   `loader/src/loader/app/src/dev/bitwigre/bml/JavaPreparer.java` loads each tool jar once per preparation,
   runs helper remaps and per-class transforms on a thread pool (one thread per CPU) and collects results in
   the original order. `BML_TOOLS_IN_PROCESS=0` restores one `java -jar` process per tool, one at a time.
3. `tools/fork_release.py` and this file: build the release on a Mac (upstream's `loader/build.py` needs
   MSVC and WSL).
4. `Choose the map by the jar's revision or version when its hash is unknown` (branch `jar-identity`, on top of
   `fast-prepare`, from `0.36.0-dev.17-fz.2`): `MapPackCatalog.java` reads the version, revision and platform a
   bitwig.jar names and, when no map has the jar's SHA-256, picks the map whose target build in `builds.json`
   has that `bitwig_revision`, else the one map for the same patch version; `JavaPreparer.java` uses its
   target build. Test: `loader/src/loader/tests/MapPackIdentitySmoke.java`.
5. `Prepare a mod's variant when its root build isn't available`: a mod folder may hold other builds in
   `variants/<build-key>/`; `RemapCheck.variant` picks the first available one (newest Bitwig first) for
   `JavaPreparer.discover` and the window's `PackageInventory.markUnavailable`. From `0.36.0-dev.17-fz.4` an
   available variant is prepared even when the root build would translate too. Docs: `docs/sdk/mods.md`
   (Running on several Bitwig versions). Test: `loader/src/loader/tests/ModVariantsSmoke.java`.
6. The version commit: `LOADER_VERSION` in `JavaPreparer.java` is `<upstream>-fz.<n>`, and a
   `CHANGELOG.md` entry.

Result (64 mods, Bitwig 6.1.7, macOS, Apple silicon): cold preparation about 37 s -> 7 s. The prepared
`loader/mod-runtime` is the same as upstream's apart from the loader version (in `build-info.txt`,
`cache-key.txt`) and the time stamps inside zip files.

`tools/fork_release.py` builds the core from `loader/src` like `loader/build.py`, but takes from upstream's
release zips what needs Windows or is not in git: the three JVMTI agents (checked against upstream's
`RELEASE-MANIFEST.json` and the dylib record), the bundled fonts, the framework zips and the map packs. A
built jar with the same classes as upstream's keeps upstream's bytes, so only `bml-control.jar`,
`bitwig-access-widener.jar` and `bitwig-helper-remapper.jar` differ. It then runs upstream's own
`tools/bml_build.py release` and prints, per platform, which files differ from upstream's zip.

Needs: JDK 25 (`brew install openjdk@25`), python3, `gh` logged in as fatyzzz, ~6 GB free in /tmp.

## Redo for a new upstream release (about 10 minutes plus downloads)

```sh
cd ~/Projects/patchbay-fork
NEW=0.36.0-dev.18          # upstream's new loader tag
TAG=$NEW-fz.1

# 1. main = upstream main (the commit upstream built the release from; check
#    `gh release view $NEW -R shaboogen-dev/Patchbay` and `git log $NEW..upstream/main`)
git fetch upstream --tags
git checkout main && git merge --ff-only upstream/main && git push origin main

# 2. Put our commits on it. A conflict in LOADER_VERSION or CHANGELOG.md: take upstream's text, then step 3.
#    A conflict in the three Java files: upstream changed them; port our change by hand.
git checkout fast-prepare && git rebase main

# 3. Version and changelog
sed -i '' "s/LOADER_VERSION = \"[^\"]*\"/LOADER_VERSION = \"$TAG\"/" loader/src/loader/app/src/dev/bitwigre/bml/JavaPreparer.java
#    edit the fork entry at the top of CHANGELOG.md (version, date), then
git commit -am "Version $TAG"      # or amend the old version commit during the rebase

# 4. Build
gh release download $NEW -R shaboogen-dev/Patchbay -p "BML-$NEW-*.zip" -D /tmp/fz-upstream/$NEW
python3 tools/fork_release.py /tmp/fz-upstream/$NEW
#    -> dist/fork/release/BML-$TAG-{windows,linux,macos,workspace-maps}.zip
#    The DIFF lines must list only bml-control.jar, the two tool jars, the three Java sources,
#    RELEASE-MANIFEST.json, BUILD-INFO.json and INSTALL.md.

# 5. Check on this Mac (never in the user's install); same folder name for both runs so paths match
I="$HOME/Library/Application Support/PatchbayLauncher/installs/BML-$NEW-macos"   # a stock install
check() {  # $1 = install folder to copy the loader from, $2 = where to keep the result
  rm -rf /tmp/fzrun && cp -cR "$1" /tmp/fzrun && rm -rf /tmp/fzrun/{mods,maps,components,loader/mod-runtime}
  cp -cR "$I/mods" "$I/maps" "$I/components" /tmp/fzrun/ && mkdir -p /tmp/fzrun/state && cp "$I/state/launch-enabled-mods.txt" /tmp/fzrun/state/
  (cd /tmp/fzrun && L=$PWD/state/launch-enabled-mods.txt && time env BML_MOD_SELECTION_ACTIVE=1 BML_ENABLED_MODS_FILE=$L \
    BML_ENABLED_MOD_IDS=$(paste -sd, $L) BML_TRACE_ENABLED=0 \
    sh loader/prepare-mod.sh "/Applications/Bitwig Studio.app/Contents/Java" /tmp/fzrun/mods | grep PREPARE_OK)
  rm -rf "$2" && mv /tmp/fzrun "$2"
}
check "$I" /tmp/fz-ref-stock
rm -rf /tmp/fz-ours && unzip -q dist/fork/release/BML-$TAG-macos.zip -d /tmp/fz-ours
check /tmp/fz-ours/BML-$TAG-macos /tmp/fz-ref-ours
#    compare /tmp/fz-ref-stock/loader/mod-runtime with /tmp/fz-ref-ours/loader/mod-runtime: same files,
#    jars equal entry by entry; only build-info.txt and cache-key.txt differ (loader version).
#    Run the second check once more with BML_TOOLS_IN_PROCESS=0 in the env.

# 6. Publish (the upload is about 2.6 GB; run it in the background and watch the log)
git push origin fast-prepare
git tag $TAG && git push origin $TAG
gh release view <previous fork tag> -R fatyzzz/Patchbay --json body -q .body > /tmp/notes.md   # then edit versions and timings
cd dist/fork/release && nohup gh release create $TAG -R fatyzzz/Patchbay --verify-tag \
  --title "Patchbay Mod Loader $TAG: fast mod preparation" --notes-file /tmp/notes.md BML-$TAG-*.zip > /tmp/fz-upload.log 2>&1 &
```

## Launcher

The launcher takes Patchbay from the source `shaboogen-dev/Patchbay` with the file pattern
`BML-*-<platform>.zip` (`Sources.java`). To use this fork, that source's repo must be `fatyzzz/Patchbay`
(same pattern). `0.36.0-dev.17-fz.1` sorts after `0.36.0-dev.17` and before `0.36.0-dev.18` in its
`compareVersions`. The launcher does not look for map packs in this repository: it reads its automap packs
from `fatyzzz/fatyzzz-tools` (`MAPS_URL`), and upstream's map packs are added by hand with **Import Map…**.

Map packs for newer Bitwig versions stay on upstream's `maps` release; Patchbay imports them with
**Import Map…**, so they are not copied here.
