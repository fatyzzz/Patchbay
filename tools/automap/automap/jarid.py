"""What Bitwig build a bitwig.jar is, read from the jar itself.

BitwigStudioMain (never obfuscated) logs "Starting application version <V> revision <git sha>"
at start-up; that string sits in its constant pool. The version alone is not enough: an
early-access 6.1 and the released 6.1 both say "6.1", the revision tells them apart. The
platform comes from which windowing system package the jar carries.
"""
import re
import zipfile

MAIN = "com/bitwig/flt/app/BitwigStudioMain.class"
_START = re.compile(rb"Starting application version ([^\x00-\x1f]+?) revision ([0-9a-f]{40})")
_PLATFORMS = (("com/bitwig/mac_windowing_system/", "macos"), ("com/bitwig/win32_windowing_system/", "windows"),
              ("com/bitwig/x11_windowing_system/", "linux"))


def identify(path):
    """{"version": "6.1.10", "revision": "<40 hex>", "platform": "macos"|"windows"|"linux"|None}, or None."""
    with zipfile.ZipFile(path) as z:
        try:
            m = _START.search(z.read(MAIN))
        except KeyError:
            return None
        names = z.namelist()
    if not m:
        return None
    platform = next((p for prefix, p in _PLATFORMS if any(n.startswith(prefix) for n in names)), None)
    return {"version": m.group(1).decode("utf-8"), "revision": m.group(2).decode(), "platform": platform}


def build_key(ident, known):
    """Build key for an identified jar that matched no known jar hash. known: {build_key: jar sha256}.
    "<platform>-<version>", or with "+<revision[:8]>" when that key already names a different jar
    (an early-access or rebuilt jar of a released version)."""
    key = "%s-%s" % (ident["platform"] or "unknown", ident["version"].replace(" ", "-"))
    return key + "+" + ident["revision"][:8] if key in known else key
