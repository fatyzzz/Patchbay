package dev.bitwigre.bml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;
import java.util.stream.Stream;
import java.util.zip.*;

/**
 * Independent compatibility map packages installed below BML_ROOT/maps.
 * Map data is discovered on every prepare; rebuilding BML is never required
 * just to add, replace, or correct a Bitwig version map.
 */
final class MapPackCatalog {
    /** {@code chosenBy}: "SHA-256", or how a jar that matched no map hash was matched ("revision ...", "version ..."). */
    record Selected(Path directory, String id, String version, String targetBuild, String chosenBy) {}
    /** What a bitwig.jar says it is; {@code platform} is null when no known windowing package is in it. */
    record JarId(String version, String revision, String platform) {}
    private static final String SCHEMA_V1 = "bml-map-pack-v1";
    private static final String SCHEMA_V2 = "bml-map-pack-v2";

    /** A name a file manager or the OS leaves behind: hidden (".DS_Store", "._x" AppleDouble files),
     *  "Thumbs.db" or "desktop.ini". */
    static boolean junkName(Path p) {
        Path name = p.getFileName();
        if (name == null) return false;
        String n = name.toString();
        return n.startsWith(".") || n.equalsIgnoreCase("Thumbs.db") || n.equalsIgnoreCase("desktop.ini");
    }

    /** An entry of maps/ that isn't a map pack and is passed over: a plain file, or a hidden folder.
     *  A symbolic link, or anything else that isn't a plain file or folder, is never passed over. */
    static boolean strayEntry(Path p) {
        if (Files.isSymbolicLink(p)) return false;
        return Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)
            || (junkName(p) && Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS));
    }

    /** For hashing maps/ into the prepare key: files that are no part of a pack (plain files directly in
     *  maps/, anything under a hidden folder, and junk names anywhere). */
    static boolean strayFile(Path maps, Path file) {
        Path rel = maps.relativize(file);
        if (rel.getNameCount() == 1) return true;
        for (Path part : rel) if (junkName(part)) return true;
        return false;
    }

    static Selected select(Path packageRoot, String actualJarSha) throws IOException {
        return select(packageRoot, actualJarSha, null);
    }

    /** As select(root, sha), but when no map targets that hash and {@code jar} is given, the map is chosen
     *  by what the jar says it is (see byIdentity). */
    static Selected select(Path packageRoot, String actualJarSha, Path jar) throws IOException {
        Path maps = packageRoot.resolve("maps");
        if (!Files.exists(maps, LinkOption.NOFOLLOW_LINKS)) {
            // Transitional fallback for older BML distributions only.
            Path legacy = packageRoot.resolve("loader/compatibility");
            if (!Files.isRegularFile(legacy.resolve("builds.json")))
                throw new IOException("No external maps/ and no legacy compatibility data");
            return new Selected(legacy, "legacy-bundled", "legacy", "", "SHA-256");
        }
        if (!Files.isDirectory(maps, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(maps))
            throw new IOException("Map installation root must be a real directory: " + maps);
        ArrayList<Selected> matches = new ArrayList<>(), valid = new ArrayList<>();
        int installed = 0;
        try (Stream<Path> dirs = Files.list(maps)) {
            for (Path dir : dirs.sorted().toList()) {
                if (strayEntry(dir)) continue;
                if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(dir))
                    throw new IOException("Invalid map package directory: " + dir);
                Path metadata = dir.resolve("map.json");
                if (!Files.isRegularFile(metadata, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(metadata))
                    throw new IOException("Map package missing map.json: " + dir);
                if (Files.size(metadata) > 65536)
                    throw new IOException("Map package manifest exceeds 64 KiB: " + metadata);
                Map<String,Object> m;
                try {
                    m = SimpleJson.object(SimpleJson.parse(Files.readString(metadata,StandardCharsets.UTF_8)));
                } catch (RuntimeException ex) {
                    throw new IOException("Invalid map.json: " + metadata + ": " + ex.getMessage(),ex);
                }
                String schema = String.valueOf(m.getOrDefault("format",""));
                String id = String.valueOf(m.getOrDefault("id",""));
                String version = String.valueOf(m.getOrDefault("version",""));
                String build = String.valueOf(m.getOrDefault("target_build_key",""));
                String sha = String.valueOf(m.getOrDefault("target_jar_sha256",""));
                boolean streaming = SCHEMA_V2.equals(schema);
                if (!(SCHEMA_V1.equals(schema) || streaming) || !id.matches("[A-Za-z][A-Za-z0-9_.-]*")
                        || !version.matches("[A-Za-z0-9][A-Za-z0-9_.-]*")
                        || !build.matches("[A-Za-z0-9][A-Za-z0-9_.-]*")
                        || !sha.matches("[a-fA-F0-9]{64}") || !dir.getFileName().toString().equals(id))
                    throw new IOException("Invalid map package schema/identity: " + metadata);
                for (String name : streaming ? List.of("builds.json") : List.of("builds.json","compatibility-v2.json")) {
                    Path file = dir.resolve(name);
                    if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(file))
                        throw new IOException("Map package lacks regular " + name + ": " + dir);
                }
                Path remap = dir.resolve("remap");
                if (!Files.isDirectory(remap,LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(remap))
                    throw new IOException("Map package lacks remap directory: " + dir);
                Object checks = m.get("file_sha256");
                if (!(checks instanceof Map<?,?> hashes) || hashes.size() < (streaming ? 2 : 3))
                    throw new IOException("Map package must provide payload SHA-256 checksums: " + dir);
                for (var entry : hashes.entrySet()) {
                    if (!(entry.getKey() instanceof String rel) || !(entry.getValue() instanceof String expected)
                        || !rel.matches("(?:builds\\.json|compatibility-v2\\.json|remap/[A-Za-z0-9_.-]+__"
                                        +"[A-Za-z0-9_.-]+\\.tsv\\.gz)")
                        || !expected.matches("[a-fA-F0-9]{64}"))
                        throw new IOException("Invalid map payload checksum declaration: " + entry);
                    Path file=dir.resolve(rel).normalize();
                    if (!file.startsWith(dir) || !Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)
                        || Files.isSymbolicLink(file))
                        throw new IOException("Missing or unsafe map payload: "+file);
                    try {
                        MessageDigest d=MessageDigest.getInstance("SHA-256");
                        try (var input=Files.newInputStream(file)) {
                            byte[] bytes=new byte[65536]; int n;
                            while((n=input.read(bytes))!=-1) d.update(bytes,0,n);
                        }
                        if(!HexFormat.of().formatHex(d.digest()).equalsIgnoreCase(expected))
                            throw new IOException("Map payload checksum mismatch: "+file);
                    } catch (java.security.NoSuchAlgorithmException ex) {
                        throw new IOException("SHA-256 unavailable",ex);
                    }
                }
                if (!hashes.containsKey("builds.json") || (!streaming && !hashes.containsKey("compatibility-v2.json")) || (streaming && hashes.containsKey("compatibility-v2.json")))
                    throw new IOException("Map package missing essential payload hashes: "+dir);
                try (Stream<Path> remapFiles=Files.list(remap)) {
                    for(Path file:remapFiles.toList()) {
                        if(junkName(file) && Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(file))continue;
                        if(!hashes.containsKey("remap/"+file.getFileName()))
                            throw new IOException("Map remap file lacks checksum: "+file);
                    }
                }
                if (streaming && hashes.keySet().stream().noneMatch(k -> k.toString().startsWith("remap/")))
                    throw new IOException("Streaming map declares no remap file: "+dir);
                installed++;
                valid.add(new Selected(dir,id,version,build,""));
                if (sha.equalsIgnoreCase(actualJarSha))
                    matches.add(new Selected(dir,id,version,build,"SHA-256"));
            }
        }
        if (installed == 0)
            throw new IOException("No map packages installed in " + maps);
        if (matches.isEmpty() && jar != null)
            return byIdentity(valid, actualJarSha, identify(jar));
        if (matches.size() != 1)
            throw new IOException(matches.isEmpty()
                ? "No installed map supports bitwig.jar SHA-256 " + actualJarSha
                : "Conflicting installed maps for bitwig.jar SHA-256 " + actualJarSha);
        return matches.get(0);
    }

    /** A jar of a build whose exact hash no map targets (a re-packed or patched bitwig.jar): the map whose
     *  target build in builds.json has the jar's "bitwig_revision" and platform. Without one, a map whose
     *  target build has no revision but the jar's exact version and platform, only when that version has a
     *  patch number and exactly one map has it: an early-access 6.1 and the released 6.1 both say "6.1". */
    static Selected byIdentity(List<Selected> packs, String jarSha, JarId jar) throws IOException {
        String what = "bitwig.jar SHA-256 " + jarSha;
        if (jar == null || jar.platform() == null)
            throw new IOException("No installed map supports " + what + (jar == null ? "; the jar doesn't say which Bitwig build it is"
                : " (Bitwig " + jar.version() + " revision " + jar.revision() + ", unknown platform)") + " (fail-closed)");
        what += " (Bitwig " + jar.version() + " revision " + jar.revision() + ", " + jar.platform() + ")";
        List<Selected> byRevision = new ArrayList<>(), byVersion = new ArrayList<>();
        for (Selected p : packs) {
            Map<String,Object> target = null;
            try {
                for (Object o : (List<?>) SimpleJson.object(SimpleJson.parse(Files.readString(p.directory().resolve("builds.json"),
                        StandardCharsets.UTF_8))).get("builds")) {
                    Map<String,Object> b = SimpleJson.object(o);
                    if (p.targetBuild().equals(b.get("build_key"))) target = b;
                }
            } catch (RuntimeException ex) {
                throw new IOException("Invalid builds.json in " + p.directory() + ": " + ex.getMessage(), ex);
            }
            if (target == null || !jar.platform().equalsIgnoreCase(String.valueOf(target.get("platform")))) continue;
            String revision = String.valueOf(target.getOrDefault("bitwig_revision", ""));
            if (revision.equalsIgnoreCase(jar.revision()))
                byRevision.add(new Selected(p.directory(), p.id(), p.version(), p.targetBuild(), "revision " + jar.revision()));
            else if (revision.isEmpty() && jar.version().equals(target.get("bitwig_version")))
                byVersion.add(new Selected(p.directory(), p.id(), p.version(), p.targetBuild(), "version " + jar.version()));
        }
        if (byRevision.size() == 1) return byRevision.get(0);
        if (byRevision.size() > 1) throw new IOException("Conflicting installed maps for " + what);
        boolean patch = jar.version().matches("\\d+\\.\\d+\\.\\d+");
        if (patch && byVersion.size() == 1) return byVersion.get(0);
        throw new IOException("No installed map supports " + what + (byVersion.isEmpty() ? ""
            : patch ? ": " + byVersion.size() + " maps are for version " + jar.version() + " and none names this revision"
            : ": version " + jar.version() + " alone doesn't tell builds apart, the map's builds.json must name this revision")
            + " (fail-closed)");
    }

    private static final Pattern STARTING = Pattern.compile("Starting application version ([^\\x00-\\x1f]+?) revision ([0-9a-f]{40})");
    private static final String[][] WINDOWING = {{"com/bitwig/mac_windowing_system/","macos"},
        {"com/bitwig/win32_windowing_system/","windows"},{"com/bitwig/x11_windowing_system/","linux"}};

    /** What a bitwig.jar says it is: BitwigStudioMain (never obfuscated) logs "Starting application version
     *  <V> revision <git sha>", so the string is in its constant pool; the platform is the windowing package
     *  the jar carries. Null when the jar has no such class or string. */
    static JarId identify(Path jar) throws IOException {
        try (ZipFile z = new ZipFile(jar.toFile())) {
            ZipEntry main = z.getEntry("com/bitwig/flt/app/BitwigStudioMain.class");
            if (main == null) return null;
            Matcher m;
            try (var in = z.getInputStream(main)) {
                m = STARTING.matcher(new String(in.readAllBytes(), StandardCharsets.ISO_8859_1));
            }
            if (!m.find()) return null;
            String platform = null;
            for (String[] w : WINDOWING)
                if (platform == null && z.stream().anyMatch(e -> e.getName().startsWith(w[0]))) platform = w[1];
            return new JarId(m.group(1), m.group(2), platform);
        }
    }

    /** Optional offline diagnostic; normal BML preparation calls select directly. With a jar, a map is
     *  also chosen by the jar's version and revision when no map targets its hash. */
    public static void main(String[] args) throws Exception {
        if(args.length!=2 && args.length!=3) throw new IllegalArgumentException("Usage: MapPackCatalog <bml-root> <bitwig-jar-sha256> [bitwig.jar]");
        Selected map=select(Path.of(args[0]),args[1],args.length==3?Path.of(args[2]):null);
        System.out.println("MAP_SELECTED id="+map.id()+" version="+map.version()+
            " target="+map.targetBuild()+" directory="+map.directory()+(args.length==3?" chosen_by="+map.chosenBy().replace(' ','_'):""));
    }
}
