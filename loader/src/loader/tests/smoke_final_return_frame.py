"""INSERT_BEFORE_FINAL_RETURN (patch-class-final of bitwig-mod-preparer.jar) where the final RETURN is a branch target
whose StackMapTable frame dropped a dead parameter, as Bitwig 6.2's obfuscated cMC.addMenuItems does:
`if (x != null) ...; return` with the frame at the return holding only "this". The bridge loads this and arg1, so the
frame must carry local 1 again or the patched method fails verification ("Bad local variable type ... aload_1").

Run from an install (or a release folder): python loader/tests/smoke_final_return_frame.py. Needs javac and java on PATH.
"""
from pathlib import Path
import shutil, subprocess, tempfile

S = Path(__file__).resolve().parents[2]
TOOL = S / "loader/tools/bitwig-mod-preparer.jar"
T = Path(tempfile.mkdtemp(prefix="bml-final-frame-"))
src = T / "src/t"; src.mkdir(parents=True)
(src / "Menu.java").write_text("""package t;
import java.util.List;
public class Menu { public Object f; public void fill(List<String> out) { out.add("body"); if (f != null) out.add("f"); } }
""")
(src / "Bridge.java").write_text("""package t;
import java.util.List;
public class Bridge { @SuppressWarnings("unchecked") public static void after(Object self, Object out) { ((List<String>) out).add("after"); } }
""")
(src / "Main.java").write_text("""package t;
import java.util.*;
public class Main { public static void main(String[] a) {
    Menu m = new Menu(); List<String> x = new ArrayList<>(); m.fill(x); m.f = "y"; List<String> y = new ArrayList<>(); m.fill(y);
    System.out.println(x + " " + y);
}}
""")
classes = T / "classes"
subprocess.run(["javac", "--release", "21", "-d", str(classes), *map(str, src.glob("*.java"))], check=True)

u2 = lambda b, o: int.from_bytes(b[o:o + 2], "big")
u4 = lambda b, o: int.from_bytes(b[o:o + 4], "big")


def drop_dead_param(b: bytes, method: str) -> bytes:
    """Rewrite the method's single same_frame (at its final RETURN) to a full_frame with only "this", like an obfuscator."""
    utf8, i, o = {}, 1, 10
    while i < u2(b, 8):
        tag = b[o]
        if tag == 1: n = u2(b, o + 1); utf8[i] = b[o + 3:o + 3 + n].decode(); o += 3 + n
        elif tag in (5, 6): o += 9; i += 1
        elif tag in (7, 8, 16, 19, 20): o += 3
        elif tag == 15: o += 4
        else: o += 5
        i += 1
    this_class = u2(b, o + 2); o += 6; o += 2 + 2 * u2(b, o)

    def attrs(o):  # [(attribute start, name)], end offset
        out, n, o = [], u2(b, o), o + 2
        for _ in range(n): out.append((o, utf8[u2(b, o)])); o += 6 + u4(b, o + 2)
        return out, o
    fields, o = u2(b, o), o + 2
    for _ in range(fields): o = attrs(o + 6)[1]
    methods, o = u2(b, o), o + 2
    for _ in range(methods):
        name = utf8[u2(b, o + 2)]; found, end = attrs(o + 6)
        for at, an in found:
            if name == method and an == "Code":
                info = at + 6; tail = info + 8 + u4(b, info + 4); tail += 2 + 8 * u2(b, tail)
                for st, sn in attrs(tail)[0]:
                    if sn == "StackMapTable":
                        payload = b[st + 6:st + 6 + u4(b, st + 2)]
                        assert u2(payload, 0) == 1 and payload[2] <= 63, payload.hex()
                        new = bytes([0, 1, 255, 0, payload[2], 0, 1, 7]) + this_class.to_bytes(2, "big") + bytes([0, 0])
                        grow = len(new) - len(payload)
                        return (b[:at + 2] + (u4(b, at + 2) + grow).to_bytes(4, "big") + b[at + 6:st + 2]
                                + len(new).to_bytes(4, "big") + new + b[st + 6 + len(payload):])
        o = end
    raise AssertionError("no StackMapTable for " + method)


def run(cp):
    p = subprocess.run(["java", "-Xverify:all", "-cp", str(cp), "t.Main"], capture_output=True, text=True)
    assert p.returncode == 0, p.stdout + p.stderr
    return p.stdout.strip()


stock = T / "stock"; shutil.copytree(classes, stock)
(stock / "t/Menu.class").write_bytes(drop_dead_param((classes / "t/Menu.class").read_bytes(), "fill"))
assert run(stock) == "[body] [body, f]"  # the trimmed frame is valid before patching
patched = T / "patched.class"
p = subprocess.run(["java", "-jar", str(TOOL), "patch-class-final", str(stock / "t/Menu.class"), str(patched), "fill",
                    "(Ljava/util/List;)V", "t.Bridge", "after", "(Ljava/lang/Object;Ljava/lang/Object;)V", "this,arg1"],
                   capture_output=True, text=True)
assert p.returncode == 0 and "PATCH_OK" in p.stdout, p.stdout + p.stderr
shutil.copy(patched, stock / "t/Menu.class")
assert run(stock) == "[body, after] [body, f, after]", run(stock)
print("FINAL_RETURN_FRAME_SMOKE_OK")
