package dev.lit.journeymapbiome;

import java.io.*;
import java.awt.Graphics2D;
import java.nio.file.Files;
import java.util.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class BiomeTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void newlyReceivedChunkIsHiddenUntilMapped() {
        Atlas.Region region = new Atlas.Region(-1,-1);
        int i = Atlas.index(-1,-1);
        region.pending[i] = new short[256];
        region.pending[i][255] = 327;
        int[] output = new int[512*512];
        region.blit(output);
        assertEquals(RegionIO.UNKNOWN,output[output.length-1]);
        assertFalse(region.reveal(i-1));
        assertTrue(region.reveal(i));
        assertNull(region.pending[i]);
        region.blit(output);
        assertEquals(327,output[output.length-1]);
        assertFalse(region.reveal(i));
    }

    @Test public void configPersistsAcrossSessions() throws Exception {
        java.lang.reflect.Field home = cpw.mods.fml.relauncher.FMLInjectionData.class.getDeclaredField("minecraftHome");
        home.setAccessible(true);
        Object previous = home.get(null);
        try {
            home.set(null, folder.getRoot());
            File cfg = new File(folder.getRoot(), "journeymapbiome.cfg");
            Settings s = new Settings(cfg);
            assertTrue(s.borders.get());
            s.width.set(3);
            s.ids.set(true);
            s.opacity.set(28);
            s.highlight.set(Settings.Color.PINK);
            s.save();
            Settings read = new Settings(cfg);
            assertEquals(3, read.width.get());
            assertTrue(read.ids.get());
            assertEquals(28, read.opacity.get());
            assertEquals(Settings.Color.PINK, read.highlight.get());
        } finally {
            home.set(null,previous);
        }
    }

    @Test public void installedJourneyMapHasFullMapOptions() throws Exception {
        Class<?> options = Class.forName("journeymap.client.ui.dialog.OptionsManager",false,getClass().getClassLoader());
        java.lang.reflect.Field toolbars = options.getDeclaredField("toolbars");
        assertTrue(Map.class.isAssignableFrom(toolbars.getType()));
        assertTrue(journeymap.client.properties.config.Config.Category.class.getField("FullMap").isEnumConstant());
    }

    @Test public void bilingualQuery() {
        BiomeInfo b = new BiomeInfo(192, "Magical Forest", .89f, .88f, "MAGICAL", "FOREST");
        for (String text : new String[]{"", "魔法森林", "magical forest", "192", "id:192", "WARM damp",
                "温暖 潮湿", "温度=温暖 湿度=潮湿", "标签=魔法 标签=森林", "tag:magical t:warm", "标签：森林"})
            assertTrue(text,b.matches(text));
        assertFalse(b.matches("湿度=正常"));
        assertFalse(b.matches("forest arid"));
        assertFalse(b.matches("19"));
        assertFalse(b.matches("温度=潮湿"));
    }

    @Test public void forestryBandsAndTagsAreDifferent() {
        BiomeInfo b = new BiomeInfo(300, "Ice River", .35f, .85f, "RIVER", "WET");
        assertTrue(b.matches("冰河"));
        assertTrue(b.matches("t:cold h:normal tag:wet"));
        assertFalse(b.matches("寒冷 潮湿"));
        assertTrue(b.matches("标签=潮湿"));
        assertFalse(b.matches("h:damp"));
        assertEquals("normal", new BiomeInfo(1,"Plains",.85f,.3f).temp);
        assertEquals("normal", new BiomeInfo(1,"Plains",.85f,.3f).humidity);
        assertEquals("hellish", new BiomeInfo(8,"Hell",2,0,"NETHER").temp);
        assertEquals("icy", new BiomeInfo(312,"Snow Desert",0,0).temp);
    }

    @Test public void highIdsAndUnknownColumns() {
        byte[] b=new byte[512];
        b[0]=44; b[1]=1; b[2]=-2; b[3]=-1; b[4]=-1; b[5]=-1;
        short[] decoded=RegionIO.decode(b,3);
        assertEquals(300, decoded[0]);
        assertEquals(65534, decoded[1] & 65535);
        assertEquals(RegionIO.UNKNOWN, decoded[2] & 65535);
        b[256]=1;
        assertEquals(300,RegionIO.decode(b,2)[0]);
        assertEquals(254,RegionIO.decode(b,1)[2]);
    }

    @Test public void noRevealOfBlankOrPartialChunks() throws Exception {
        File dir=folder.newFolder("day");
        BufferedImage image = new BufferedImage(512,512,BufferedImage.TYPE_INT_ARGB);
        for (int z=0; z<16; z++) for (int x=0; x<31; x++) image.setRGB(x,z,0xff000000);
        ImageIO.write(image,"png",new File(dir,"-1,0.png"));
        BitSet mask=RegionIO.mapped(folder.getRoot(),-1,0);
        assertTrue(mask.get(0));
        assertEquals(1,mask.cardinality());
        assertTrue(RegionIO.mapped(folder.getRoot(),0,0).isEmpty());
    }

    @Test public void cacheRoundTripMergesAndRejectsCorruption() throws Exception {
        File cache=new File(folder.getRoot(),"cache.jmb");
        short[][] data=new short[1024][];
        data[0]=new short[256]; data[0][255]=327;
        RegionIO.saveCache(cache,data);
        data[0]=null; data[1023]=new short[256]; data[1023][11]=(short)60000;
        RegionIO.saveCache(cache,data);
        short[][] result=RegionIO.readCache(cache);
        assertEquals(327,result[0][255]);
        assertEquals(60000,result[1023][11]&65535);
        assertNull(result[1]);
        Files.write(cache.toPath(),new byte[]{0,1});
        assertThrows(IOException.class,()->RegionIO.readCache(cache));
    }

    @Test public void boundaryAcrossRegionsAndNegativeCoordinates() {
        assertEquals(1023, Atlas.index(-1,-1));
        assertNotEquals(Atlas.key(-1,0), Atlas.key(0,-1));
        BiomeRaster r=new BiomeRaster();
        Arrays.fill(r.ids,300); Arrays.fill(r.west,300); Arrays.fill(r.north,RegionIO.UNKNOWN);
        int[] colors=new int[65536]; boolean[] matches=new boolean[65536];
        colors[300]=0x883366ff;
        assertEquals(0,r.build(colors,matches,false,true,false,0,0).count);
        Arrays.fill(r.west,301);
        assertEquals(512,r.build(colors,matches,false,true,false,0,0).count);
        r.ids[16*512+16]=192;
        assertEquals(516,r.build(colors,matches,false,true,false,0,0).count);
        matches[192]=true;
        BiomeRaster.Mesh m=r.build(colors,matches,true,true,false,0,0xffff00);
        assertEquals(4,m.count);
        assertEquals(1,m.marks.size());
        assertEquals(1,m.marks.get(0).area);
        assertEquals(16,m.marks.get(0).x);
        assertEquals(16,m.marks.get(0).z);
        assertTrue(m.hasResult(16,16,17,17));
        assertFalse(m.hasResult(17,16,512,512));
        assertFalse(m.hasResult(0,16,16,512));
        assertFalse(m.hasResult(0,0,512,16));
        m.results.set(24*512+20);
        assertTrue(m.hasResult(17,16,21,25));
        assertFalse(m.hasResult(17,16,20,25));
        r.build(colors,matches,true,true,true,0,0xffff00);
        assertEquals(0xffffff00,r.pixels[16*512+16]);
        assertEquals(0x883366ff,r.pixels[0]);
    }

    @Test public void realWorldHistory() throws Exception {
        String path=System.getProperty("sampleWorld");
        Assume.assumeNotNull(path);
        File world=new File(path).getCanonicalFile();
        File saves=world.getParentFile();
        assertTrue("-PsampleWorld must point to a world under the instance's saves directory: " + world,
                world.isDirectory() && saves!=null && "saves".equals(saves.getName()));
        File regionDir=new File(world,"region");
        assertTrue("No region directory in " + world,regionDir.isDirectory());
        File map=new File(saves.getParentFile(),"journeymap/data/sp/" + world.getName() + "/DIM0");
        File day=new File(map,"day");
        int count=0, expected=0, errors=0, mixed=0, high=0;
        boolean previewWritten=false;
        Set<Integer> all=new HashSet<>();
        File[] files=day.listFiles((dir,name)->name.matches("-?\\d+,-?\\d+\\.png"));
        assertTrue("No JourneyMap day tiles in " + day,files!=null && files.length>0);
        Arrays.sort(files);
        for (File file:files) {
            String[] coord=file.getName().replace(".png","").split(",");
            int x=Integer.parseInt(coord[0]), z=Integer.parseInt(coord[1]);
            Atlas.Region region=new Atlas.Region(x,z);
            BitSet mask=RegionIO.mapped(map,x,z);
            expected+=mask.cardinality();
            errors+=RegionIO.readHistory(mask,regionDir,x,z,region.data,()->false);
            boolean hasData=false;
            for (int i=0;i<1024;i++) {
                short[] data=region.data[i];
                if (data==null) continue;
                assertTrue(mask.get(i));
                hasData=true;
                count++;
                boolean multi=false, over=false;
                for (short id:data) {
                    if (data[0]!=id) multi=true;
                    if ((id&65535)>255) over=true;
                    all.add(id & 65535);
                }
                if (multi) mixed++;
                if (over) high++;
            }
            if (!previewWritten && hasData) {
                writePreviews(file,region);
                previewWritten=true;
            }
        }
        System.out.printf("Tiles=%d mapped=%d imported=%d mixed=%d high=%d IDs=%d IO errors=%d%n",
            files.length,expected,count,mixed,high,all.size(),errors);
        assertEquals(expected,count);
        assertTrue(count>0);
        assertEquals(0,errors);
        assertFalse(all.contains(65535));
    }

    private static void writePreviews(File tile, Atlas.Region region) throws IOException {
        final int size=RegionIO.SIZE;
        BiomeRaster raster=new BiomeRaster();
        region.blit(raster.ids);
        Arrays.fill(raster.west,RegionIO.UNKNOWN);
        Arrays.fill(raster.north,RegionIO.UNKNOWN);
        int[] counts=new int[65536];
        for (int id:raster.ids) if (id!=RegionIO.UNKNOWN) counts[id]++;
        // Highlight the least common biome in the tile so small patches stand out.
        int target=RegionIO.UNKNOWN;
        for (int id=0; id<counts.length; id++) {
            if (counts[id]>0 && (target==RegionIO.UNKNOWN || counts[id]<counts[target])) target=id;
        }
        assertNotEquals(RegionIO.UNKNOWN,target);

        int[] colors=new int[65536];
        boolean[] matched=new boolean[65536];
        for (boolean search:new boolean[]{false,true}) {
            for (int id=0; id<counts.length; id++) {
                if (counts[id]==0) continue;
                BiomeInfo biome=new BiomeInfo(id,null,0,0);
                matched[id]=biome.matches(search ? "id=" + target : "");
                colors[id]=biome.fill(search,matched[id],true,65);
            }
            BiomeRaster.Mesh mesh=raster.build(colors,matched,search,true,true,0x090d10,0xffdf2b);
            if (search) {
                BitSet expected=new BitSet(raster.ids.length);
                for (int i=0; i<raster.ids.length; i++) if (raster.ids[i]==target) expected.set(i);
                assertEquals(expected,mesh.results);
            }
            BufferedImage out=ImageIO.read(tile);
            BufferedImage layer=new BufferedImage(size,size,BufferedImage.TYPE_INT_ARGB);
            layer.setRGB(0,0,size,size,raster.pixels,0,size);
            Graphics2D graphics=out.createGraphics();
            try {
                graphics.drawImage(layer,0,0,null);
            } finally {
                graphics.dispose();
            }
            File dst=new File("build/reports/biome-" + (search ? "search" : "all") + ".png");
            Files.createDirectories(dst.toPath().getParent());
            assertTrue(ImageIO.write(out,"png",dst));
        }
    }
}
