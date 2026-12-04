package dev.bitwigre.bml;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Offline check of how a map is chosen for a bitwig.jar: by its hash, else by the revision or (a patch
 *  version only, one map only) the version the jar names. Synthetic jars and packs; never loads Bitwig. */
public final class MapPackIdentitySmoke {
    static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
    static String sha(Path p) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p)));
    }
    static String rev(char c){return String.valueOf(c).repeat(40);}
    /** A jar holding only what identify reads; {@code extra} changes its bytes, not what it says it is. */
    static Path jar(Path dir,String name,String version,String revision,String windowing,String extra) throws Exception {
        Path p=dir.resolve(name);
        try(ZipOutputStream z=new ZipOutputStream(Files.newOutputStream(p))){
            z.putNextEntry(new ZipEntry("com/bitwig/flt/app/BitwigStudioMain.class"));
            z.write(("\u0001\u0000\u0040Starting application version "+version+" revision "+revision+"\u0001")
                .getBytes(StandardCharsets.ISO_8859_1));
            z.putNextEntry(new ZipEntry("com/bitwig/"+windowing+"/A.class"));z.write(1);
            z.putNextEntry(new ZipEntry("extra.txt"));z.write(extra.getBytes(StandardCharsets.UTF_8));
        }
        return p;
    }
    /** A v2 pack targeting {@code key}; {@code revision} null leaves bitwig_revision out. */
    static void pack(Path maps,String key,String version,String jarSha,String revision) throws Exception {
        String id=key+"-map1";
        Path dir=Files.createDirectories(maps.resolve(id).resolve("remap")).getParent();
        String platform=key.substring(0,key.indexOf('-'));
        Files.writeString(dir.resolve("builds.json"),"{\"format_version\":2,\"builds\":[{\"build_key\":\""+key+
            "\",\"bitwig_version\":\""+version+"\",\"platform\":\""+platform+"\",\"architecture\":\"universal\",\"bitwig_jar_sha256\":\""+
            jarSha+"\""+(revision==null?"":",\"bitwig_revision\":\""+revision+"\"")+"}]}");
        Path remap=dir.resolve("remap/other__"+key+".tsv.gz");
        try(OutputStream o=new GZIPOutputStream(Files.newOutputStream(remap))){o.write('x');}
        Files.writeString(dir.resolve("map.json"),"{\"format\":\"bml-map-pack-v2\",\"id\":\""+id+"\",\"version\":\"1\","+
            "\"target_build_key\":\""+key+"\",\"target_jar_sha256\":\""+jarSha+"\",\"file_sha256\":{\"builds.json\":\""+
            sha(dir.resolve("builds.json"))+"\",\"remap/"+remap.getFileName()+"\":\""+sha(remap)+"\"}}");
    }
    static MapPackCatalog.Selected select(Path root,Path jar) throws Exception {return MapPackCatalog.select(root,sha(jar),jar);}
    static String refused(Path root,Path jar) throws Exception {
        try{MapPackCatalog.Selected s=select(root,jar);throw new AssertionError("expected fail-closed, got "+s.id()+" by "+s.chosenBy());}
        catch(IOException ex){check(ex.getMessage().contains("fail-closed")||ex.getMessage().startsWith("Conflicting"),ex.getMessage());return ex.getMessage();}
    }
    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("bml-map-identity-test");
        try{
            Path maps=Files.createDirectories(root.resolve("maps")),jars=Files.createDirectories(root.resolve("jars"));
            Path stock617=jar(jars,"617.jar","6.1.7",rev('a'),"mac_windowing_system","stock");
            Path stock614=jar(jars,"614.jar","6.1.4",rev('b'),"mac_windowing_system","stock");
            Path stock61=jar(jars,"61.jar","6.1",rev('c'),"mac_windowing_system","stock");
            pack(maps,"macos-6.1.7","6.1.7",sha(stock617),rev('a'));
            pack(maps,"macos-6.1.4","6.1.4",sha(stock614),null);
            pack(maps,"macos-6.1","6.1",sha(stock61),null);
            pack(maps,"macos-6.1.3","6.1.3",sha(stock61).replace('0','1').replace('a','0'),rev('d'));

            MapPackCatalog.JarId id=MapPackCatalog.identify(stock617);
            check(id.equals(new MapPackCatalog.JarId("6.1.7",rev('a'),"macos")),"identify: "+id);
            check(MapPackCatalog.identify(jar(jars,"x.jar","6.1.7",rev('a'),"x11_windowing_system","")).platform().equals("linux"),"linux platform");

            MapPackCatalog.Selected s=select(root,stock617);
            check(s.id().equals("macos-6.1.7-map1")&&s.chosenBy().equals("SHA-256"),"hash match: "+s);
            s=MapPackCatalog.select(root,sha(stock614));
            check(s.id().equals("macos-6.1.4-map1")&&s.chosenBy().equals("SHA-256"),"hash match without a jar: "+s);

            s=select(root,jar(jars,"617-patched.jar","6.1.7",rev('a'),"mac_windowing_system","patched"));
            check(s.id().equals("macos-6.1.7-map1")&&s.chosenBy().equals("revision "+rev('a')),"revision match: "+s);

            s=select(root,jar(jars,"614-patched.jar","6.1.4",rev('e'),"mac_windowing_system","patched"));
            check(s.id().equals("macos-6.1.4-map1")&&s.chosenBy().equals("version 6.1.4"),"unique version: "+s);

            String m=refused(root,jar(jars,"61-early.jar","6.1",rev('f'),"mac_windowing_system","early access"));
            check(m.contains("6.1 revision "+rev('f'))&&m.contains("doesn't tell builds apart"),"6.1 fail-closed: "+m);

            m=refused(root,jar(jars,"613-other.jar","6.1.3",rev('9'),"mac_windowing_system","other"));
            check(m.contains("6.1.3 revision "+rev('9')),"a map naming another revision is not used by version: "+m);
            refused(root,jar(jars,"617-win.jar","6.1.7",rev('a'),"win32_windowing_system","windows"));
            refused(root,jar(jars,"618.jar","6.1.8",rev('8'),"mac_windowing_system",""));
            m=refused(root,jar(jars,"nothing.jar","6.1.7",rev('a'),"unknown_system",""));
            check(m.contains("unknown platform"),"no platform: "+m);

            pack(maps,"macos-6.1.4b","6.1.4",sha(stock614).replace('0','2').replace('a','0'),null);
            m=refused(root,jar(jars,"614-twice.jar","6.1.4",rev('e'),"mac_windowing_system","twice"));
            check(m.contains("2 maps are for version 6.1.4"),"two maps for one version: "+m);
            System.out.println("MAP_IDENTITY_SMOKE_OK");
        }finally{
            try(var w=Files.walk(root)){w.sorted(Comparator.reverseOrder()).forEach(p->p.toFile().delete());}
        }
    }
}
