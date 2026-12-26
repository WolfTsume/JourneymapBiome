package dev.lit.journeymapbiome;

import java.io.File;
import java.io.IOException;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.concurrent.*;
import com.falsepattern.endlessids.mixin.helpers.ChunkBiomeHook;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import journeymap.client.JourneymapClient;
import journeymap.client.io.FileHandler;
import journeymap.client.model.MapType;
import journeymap.client.model.RegionCoord;
import journeymap.client.model.RegionImageCache;
import journeymap.client.model.RegionImageSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.event.world.ChunkEvent;

// Mutate the atlas only on the client thread. Workers see immutable snapshots,
// never a World, a live Chunk, or a GL object.
public final class Atlas {
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "JM-Biome-IO");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });
    private final Queue<Chunk> incoming = new ConcurrentLinkedQueue<>();
    private final Queue<Runnable> ready = new ConcurrentLinkedQueue<>();
    private final Map<Long,Region> regions = new LinkedHashMap<>(64, .75f, true);
    private WorldClient world;
    private File map, save, cache;
    private String worldId;
    private int ticks, scan;
    private volatile int generation;
    private int version;
    private boolean warned;

    static long key(int x, int z) { return ((long)x << 32) | (z & 0xffffffffL); }
    static int index(int cx, int cz) { return ((cz & 31) << 5) | (cx & 31); }

    static final class Region {
        final int x,z;
        final short[][] data = new short[1024][];
        final short[][] pending = new short[1024][];
        final BitSet mapped = new BitSet(1024);
        boolean requested, dirty, loading;
        long nextCheck;
        int revision;
        Region(int x, int z) { this.x=x; this.z=z; }

        boolean reveal(int i) {
            mapped.set(i);
            if (pending[i] == null) return false;
            data[i] = pending[i];
            pending[i] = null;
            return true;
        }

        void blit(int[] output) {
            Arrays.fill(output, RegionIO.UNKNOWN);
            for (int i=0; i<1024; i++) {
                if (data[i] == null) continue;
                int origin = ((i >> 5) << 13) + ((i & 31) << 4);
                for (int k=0; k<256; k++)
                    output[origin + ((k >> 4) << 9) + (k & 15)] = data[i][k] & 65535;
            }
        }
    }

    @SubscribeEvent
    public void load(ChunkEvent.Load event) {
        // Forge posts Load before the network handler has filled the biome array.
        if (event.world.isRemote && event.world instanceof WorldClient) incoming.add(event.getChunk());
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld != world) reset(mc.theWorld);
        if (world == null || mc.thePlayer == null) return;
        ticks++;
        if (ticks % 40 == 0 && !mc.isSingleplayer()
                && !Objects.equals(worldId, JourneymapClient.getInstance().getCurrentWorldId())) reset(mc.theWorld);
        if (map == null && !setup(mc)) {
            for (int overflow=incoming.size()-2048; overflow>0; overflow--) incoming.poll();
            return;
        }
        applyLoaded();
        for (int i=0; i<96; i++) {
            Chunk chunk = incoming.poll();
            if (chunk == null) break;
            if (chunk.worldObj == world) capture(chunk);
        }
        // Also refresh biomes edited in place, e.g. by a silverwood tree.
        for (int i=0; i<24; i++) {
            scan = (scan+1) % (65*65);
            int x = mc.thePlayer.chunkCoordX + scan%65 - 32;
            int z = mc.thePlayer.chunkCoordZ + scan/65 - 32;
            Chunk c = world.getChunkProvider().provideChunk(x,z);
            if (c != null && !c.isEmpty() && c.xPosition == x && c.zPosition == z) capture(c);
        }
        if (ticks % 200 == 0) flush();
    }

    private boolean setup(Minecraft mc) {
        if (!Boolean.TRUE.equals(JourneymapClient.getInstance().isMapping())) return false;
        worldId = JourneymapClient.getInstance().getCurrentWorldId();
        File dir = FileHandler.getJMWorldDirForWorldId(mc, worldId);
        if (dir == null) return false;
        int dim = world.provider.dimensionId;
        map = new File(dir, "DIM" + dim);
        if (mc.isSingleplayer()) {
            File root = FileHandler.getMCWorldDir(mc);
            if (root != null) {
                String folder = world.provider.getSaveFolder();
                save = new File(folder == null ? root : new File(root, folder), "region");
            }
        } else {
            cache = new File(new File(new File(mc.mcDataDir, "journeymapbiome/mp"), dir.getName()), "DIM" + dim);
        }
        JourneyMapBiome.LOG.info("Biome map for {} ({} history)", map, save == null ? "local cache" : "read-only save");
        return true;
    }

    private void reset(WorldClient current) {
        flush();
        generation++;
        ready.clear();
        regions.clear();
        world = current;
        map = save = cache = null;
        worldId = null;
        if (current == null) incoming.clear();
    }

    private Region region(int x, int z) {
        long key = key(x,z);
        Region region = regions.get(key);
        if (region == null) {
            if (regions.size() >= 192) {
                Iterator<Region> it = regions.values().iterator();
                Region oldest = it.next();
                persist(oldest);
                it.remove();
            }
            region = new Region(x,z);
            regions.put(key, region);
        }
        return region;
    }

    private void capture(Chunk chunk) {
        if (!(chunk instanceof ChunkBiomeHook) || chunk.isEmpty()) return;
        short[] ids = ((ChunkBiomeHook) chunk).getBiomeShortArray();
        if (ids == null || ids.length != 256) return;
        for (short id : ids) if (id == -1) return;
        int x = chunk.xPosition, z = chunk.zPosition;
        Region region = region(x >> 5, z >> 5);
        int i = index(x,z);
        // A server may send chunks beyond JourneyMap's mapping radius.
        if (!region.mapped.get(i)) {
            if (!Arrays.equals(ids, region.pending[i])) {
                region.pending[i] = ids.clone();
                region.dirty = cache != null;
            }
        } else if (!Arrays.equals(ids, region.data[i])) {
            region.data[i] = ids.clone();
            region.revision = ++version;
            region.dirty = cache != null;
        }
    }

    void applyLoaded() {
        for (Runnable task; (task = ready.poll()) != null;) task.run();
    }

    Region request(int x, int z) {
        Region region = region(x,z);
        if (map != null && !warned && System.nanoTime() >= region.nextCheck) {
            region.nextCheck = System.nanoTime() + 1000000000L;
            try { revealLive(region); }
            catch (RuntimeException | LinkageError ex) {
                warned = true;
                JourneyMapBiome.LOG.warn("Live map unavailable. Using saved JourneyMap tiles.", ex);
            }
        }
        if (region.requested || map == null) return region;
        region.requested = true;
        region.loading = true;
        final File tiles = map, mca = save, cached = cacheFile(region);
        final int session = generation;
        io.execute(() -> {
            if (generation != session) return;
            try {
                BitSet mapped = RegionIO.mapped(tiles,x,z);
                short[][] history = cached != null ? loadCached(cached) : new short[1024][];
                if (mca != null) {
                    int errors = RegionIO.readHistory(mapped, mca, x,z, history, () -> generation != session);
                    if (errors != 0) JourneyMapBiome.LOG.warn("Skipped {} unreadable chunks in region {},{}", errors,x,z);
                }
                if (session != generation) return;
                ready.add(() -> {
                    if (session != generation || regions.get(key(x,z)) != region) return;
                    for (int i=0; i<1024; i++) {
                        if (mapped.get(i) && region.reveal(i)) region.revision = ++version;
                        if (!region.mapped.get(i)) {
                            if (region.pending[i] == null) region.pending[i] = history[i];
                        } else if (region.data[i] == null && history[i] != null) {
                            region.data[i] = history[i];
                            region.revision = ++version;
                        }
                    }
                    region.loading=false;
                });
            } catch (IOException | RuntimeException ex) {
                JourneyMapBiome.LOG.warn("Cannot read biome region " + x + "," + z, ex);
                ready.add(() -> region.loading=false);
            }
        });
        return region;
    }

    private short[][] loadCached(File file) {
        try { return RegionIO.readCache(file); }
        catch (IOException ex) {
            JourneyMapBiome.LOG.warn("Ignoring unreadable biome cache " + file, ex);
            return new short[1024][];
        }
    }

    // Only inspect images JourneyMap already has in memory. updatedSince()
    // checks for a holder without creating a missing image or reading the disk.
    private void revealLive(Region region) {
        if (region.mapped.cardinality() == 1024) return;
        boolean waiting = false;
        for (short[] chunk : region.pending) if (chunk != null) { waiting = true; break; }
        if (!waiting) return;
        int dim = world.provider.dimensionId;
        RegionCoord coord = RegionCoord.fromRegionPos(map.getParentFile(),region.x,region.z,dim);
        RegionImageSet images = RegionImageCache.instance().getRegionImageSet(coord);
        if (images == null) return;
        revealImage(region,images,MapType.day(dim));
        if (world.provider.hasNoSky) {
            for (int i=0; i<16; i++) revealImage(region,images,MapType.underground(i,dim));
        }
    }

    private void revealImage(Region region, RegionImageSet images, MapType type) {
        if (!images.updatedSince(type,1L)) return;
        BufferedImage image = images.getImage(type);
        if (image == null || image.getWidth()!=512 || image.getHeight()!=512 || !image.getColorModel().hasAlpha()) return;
        for (int i=0; i<1024; i++) {
            if (region.pending[i] == null || region.mapped.get(i)) continue;
            int x=(i & 31)*16, z=(i >> 5)*16;
            boolean known=true;
            for (int v=z; v<z+16 && known; v++) for (int u=x; u<x+16; u++) {
                if ((image.getRGB(u,v) >>> 24)==0) { known=false; break; }
            }
            if (known && region.reveal(i)) region.revision=++version;
        }
    }

    int generation() { return generation; }

    int revision(int x, int z) {
        Region region = regions.get(key(x,z));
        return region == null ? 0 : region.revision;
    }

    int at(int x, int z) {
        Region region = regions.get(key(x >> 9,z >> 9));
        short[] data = region == null ? null : region.data[index(x >> 4,z >> 4)];
        return data == null ? RegionIO.UNKNOWN : data[((z & 15) << 4) | (x & 15)] & 65535;
    }

    private File cacheFile(Region region) {
        return cache == null ? null : new File(cache, region.x + "," + region.z + ".jmb");
    }

    private void flush() {
        if (cache != null) for (Region region : regions.values()) persist(region);
    }

    private void persist(Region region) {
        if (!region.dirty) return;
        File file = cacheFile(region);
        short[][] snapshot = region.data.clone();
        for (int i=0; i<1024; i++) if (snapshot[i]==null) snapshot[i]=region.pending[i];
        region.dirty = false;
        io.execute(() -> {
            try { RegionIO.saveCache(file, snapshot); }
            catch (IOException ex) { JourneyMapBiome.LOG.warn("Cannot save biome cache " + file, ex); }
        });
    }
}
