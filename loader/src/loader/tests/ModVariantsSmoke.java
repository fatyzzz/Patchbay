package dev.bitwigre.bml;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Offline check of mod variants: a mod uses the first variants/<build-key>/ build available on the installed
 *  Bitwig, newest Bitwig version first, even when its root build is available too; with none it uses the root,
 *  or stays not available for the root's reason. Synthetic mods and remap; never loads Bitwig. */
public final class ModVariantsSmoke {
    static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
    /** A minimal v2 mod built against macOS {@code version}, hooking class {@code cls}. */
    static void mod(Path dir,String id,String version,String cls) throws Exception {
        Files.createDirectories(dir);
        try(ZipOutputStream z=new ZipOutputStream(Files.newOutputStream(dir.resolve("helper.jar")))){z.putNextEntry(new ZipEntry("H.class"));z.write(0);}
        Files.writeString(dir.resolve("mod.json"),"{\"manifest_version\":2,\"mod\":{\"id\":\""+id+"\",\"name\":\""+id+"\",\"version\":\"1.0\","+
            "\"author\":\"t\",\"description\":\"t\"},\"built_against\":{\"bitwig_version\":\""+version+"\",\"platform\":\"macos\","+
            "\"architecture\":\"universal\"},\"helper\":{\"jar\":\"helper.jar\",\"class\":\"H\"},"+
            "\"targets\":{\"t\":{\"kind\":\"class\",\"class\":\""+cls+"\"}},"+
            "\"hooks\":[{\"id\":\"h\",\"transform\":\"ENTRY\",\"target\":\"t\"}],\"trace_targets\":[]}");
    }
    public static void main(String[] args) throws Exception {
        List<String> keys=new ArrayList<>(List.of("macos-6.1.10","macos-6.2-Beta-1","macos-6.2","macos-6.2-Beta-2","macos-6.1.7"));
        keys.sort(RemapCheck::newerFirst);
        check(keys.equals(List.of("macos-6.2","macos-6.2-Beta-2","macos-6.2-Beta-1","macos-6.1.10","macos-6.1.7")),"order "+keys);

        Path root=Files.createTempDirectory("bml-variants-test");
        try{
            Path mods=Files.createDirectories(root.resolve("mods")),map=Files.createDirectories(root.resolve("map/remap"));
            // Installed Bitwig: macOS 6.2 Beta 1. The 6.1.7 remap knows a/Kept but not a/Gone.
            try(Writer w=new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(map.resolve("macos-6.1.7__macos-6.2-Beta-1.tsv.gz"))),StandardCharsets.UTF_8)){
                w.write("C\ta/Kept\tb/Kept\n");
            }
            mod(mods.resolve("plain"),"plain","6.1.7","a/Kept");                         // root available
            mod(mods.resolve("moved"),"moved","6.1.7","a/Gone");                         // root not available ...
            mod(mods.resolve("moved/variants/macos-6.2-Beta-1"),"moved","6.2-Beta-1","b/New"); // ... its 6.2 variant is
            mod(mods.resolve("moved/variants/macos-6.1.10"),"moved","6.1.10","a/Kept");  // no remap from 6.1.10
            mod(mods.resolve("stuck"),"stuck","6.1.7","a/Gone");
            mod(mods.resolve("stuck/variants/macos-6.1.10"),"stuck","6.1.10","a/Kept");
            Map<String,String> sources=Map.of(MapPacks.buildId("6.1.7","macos","universal"),"macos-6.1.7",
                MapPacks.buildId("6.2-Beta-1","macos","universal"),"macos-6.2-Beta-1");
            MapPacks.Pack pack=new MapPacks.Pack("p","1","00","6.2 Beta 1","macos","",sources,"macos-6.2-Beta-1",root.resolve("map"),null);

            // The window: available as the variant is, otherwise the root's reason.
            PackageInventory.Snapshot snapshot=PackageInventory.inspect(mods);
            PackageInventory.markUnavailable(snapshot,pack);
            check(snapshot.find("plain").unavailable==null,"plain: "+snapshot.find("plain").unavailable);
            check(snapshot.find("moved").unavailable==null,"moved: "+snapshot.find("moved").unavailable);
            String stuck=snapshot.find("stuck").unavailable;
            check(stuck!=null&&stuck.contains("made for Bitwig 6.1.7")&&stuck.contains("a.Gone"),"stuck: "+stuck);

            // The chooser: newest available first; a variant with another mod.id is refused.
            Path moved=mods.resolve("moved");
            check(RemapCheck.variant(moved,"moved",(d,m)->null).endsWith("variants/macos-6.2-Beta-1"),"newest first");
            check(RemapCheck.variant(moved,"moved",(d,m)->d.endsWith("macos-6.2-Beta-1")?"no":null).endsWith("variants/macos-6.1.10"),"next one");
            check(RemapCheck.variant(moved,"moved",(d,m)->"no")==null,"none fits");
            check(RemapCheck.variant(mods.resolve("plain"),"plain",(d,m)->null)==null,"no variants folder");
            // The preparer: an available variant wins even over an available root; the root only without one.
            Path both=mods.resolve("both");
            mod(both,"both","6.1.7","a/Kept");
            mod(both.resolve("variants/macos-6.2-Beta-1"),"both","6.2-Beta-1","b/Kept");
            check(RemapCheck.build(both,"both",(d,m)->null).endsWith("variants/macos-6.2-Beta-1"),"variant over available root");
            check(RemapCheck.build(both,"both",(d,m)->d.equals(both)?null:"no").equals(both),"root when no variant fits");
            check(RemapCheck.build(mods.resolve("plain"),"plain",(d,m)->null).equals(mods.resolve("plain")),"root without variants");
            try{RemapCheck.variant(moved,"other",(d,m)->null);throw new AssertionError("mod.id mismatch accepted");}
            catch(IOException expected){check(expected.getMessage().contains("has mod.id moved"),expected.getMessage());}
        }finally{
            try(var s=Files.walk(root)){s.sorted(Comparator.reverseOrder()).forEach(p->p.toFile().delete());}
        }
        System.out.println("MOD_VARIANTS_SMOKE_OK");
    }
}
