package dev.lit.journeymapbiome;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.BitSet;
import java.util.function.BooleanSupplier;
import java.util.zip.*;
import javax.imageio.ImageIO;

// Only this class reads save files. Minecraft's RegionFile opens them for writing
// and can expand them, so use a separate read-only handle even in singleplayer.
final class RegionIO {
    static final int UNKNOWN = 65535;
    static final int SIZE = 512;
    private static final int MAGIC = 0x4a424d01;

    static BitSet mapped(File map, int rx, int rz) throws IOException {
        String file = rx + "," + rz + ".png";
        BitSet bits = new BitSet(1024);
        // Surface maps share the same footprint. Nether and cave-only regions
        // can instead have just numbered vertical slices.
        for (String layer : new String[]{"day","night","topo"}) {
            if (mask(new File(new File(map, layer), file), bits)) return bits;
        }
        for (int i = 0; i < 16; i++) mask(new File(new File(map, Integer.toString(i)), file), bits);
        return bits;
    }

    private static boolean mask(File file, BitSet bits) throws IOException {
        if (!file.isFile()) return false;
        BufferedImage image = ImageIO.read(file);
        if (image == null || image.getWidth() != SIZE || image.getHeight() != SIZE
                || !image.getColorModel().hasAlpha()) return false;
        // Require a fully mapped chunk. A partial image must never reveal its unknown columns.
        for (int z = 0; z < SIZE; z += 16) {
            next: for (int x = 0; x < SIZE; x += 16) {
                for (int v = z; v < z+16; v++)
                    for (int u = x; u < x+16; u++)
                        if ((image.getRGB(u, v) >>> 24) == 0) continue next;
                bits.set((z << 1) + (x >> 4));
            }
        }
        return true;
    }

    static int readHistory(File map, File region, int rx, int rz, short[][] out, BooleanSupplier cancelled)
            throws IOException {
        return readHistory(mapped(map, rx, rz),region,rx,rz,out,cancelled);
    }

    static int readHistory(BitSet bits, File region, int rx, int rz, short[][] out, BooleanSupplier cancelled)
            throws IOException {
        File file = new File(region, "r." + rx + "." + rz + ".mca");
        if (!file.isFile()) return 0;
        if (bits.isEmpty()) return 0;
        int errors = 0;
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            int[] offsets = new int[1024];
            for (int i = 0; i < 1024; i++) offsets[i] = in.readInt();
            for (int i = bits.nextSetBit(0); i >= 0 && !cancelled.getAsBoolean(); i = bits.nextSetBit(i+1)) {
                if (offsets[i] == 0) continue;
                try {
                    out[i] = readChunk(in, offsets[i], rx * 32 + (i & 31), rz * 32 + (i >> 5));
                } catch (IOException ex) {
                    // A save may be in progress. Never repair, write back or guess a biome.
                    errors++;
                }
            }
        }
        return errors;
    }

    private static short[] readChunk(RandomAccessFile in, int entry, int x, int z) throws IOException {
        long offset = (entry >>> 8) * 4096L;
        if (offset < 8192) throw new IOException("Bad sector");
        in.seek(offset);
        int len = in.readInt();
        int type = in.readUnsignedByte();
        if (len < 2 || len > (entry & 255) * 4096 - 4 || (type != 1 && type != 2))
            throw new IOException("Bad chunk header");
        byte[] bytes = new byte[len-1];
        in.readFully(bytes);
        InputStream packed = new ByteArrayInputStream(bytes);
        try (InputStream stream = type == 1 ? new GZIPInputStream(packed) : new InflaterInputStream(packed)) {
            return new Reader(new DataInputStream(new BufferedInputStream(stream))).read(x, z);
        }
    }

    // Read only Level.{xPos,zPos,Biomes*}. Skip large sections and mod-specific NBT
    // without instantiating any Minecraft classes or deserialising entities.
    private static final class Reader {
        private final DataInputStream in;
        private int budget = 16 * 1024 * 1024;
        private static final int[] WIDTH = {0,1,2,4,8,4,8};

        Reader(DataInputStream input) { in = input; }

        short[] read(int x, int z) throws IOException {
            if (in.readUnsignedByte() != 10) return null;
            in.readUTF();
            for (int type; (type = in.readUnsignedByte()) != 0;) {
                String key = in.readUTF();
                if (type == 10 && "Level".equals(key)) return level(x, z);
                skip(type, 0);
            }
            return null;
        }

        short[] level(int x, int z) throws IOException {
            boolean hasX = false, hasZ = false;
            short[] ids = null;
            int priority = 0;
            for (int type; (type = in.readUnsignedByte()) != 0;) {
                String key = in.readUTF();
                if (type == 3 && key.equals("xPos")) hasX = in.readInt() == x;
                else if (type == 3 && key.equals("zPos")) hasZ = in.readInt() == z;
                else if (type == 7 && (key.equals("Biomes16v2") || key.equals("Biomes16") || key.equals("Biomes"))) {
                    int format = key.equals("Biomes16v2") ? 3 : key.equals("Biomes16") ? 2 : 1;
                    if (in.readInt() != (format == 1 ? 256 : 512)) throw new IOException("Bad biome length");
                    byte[] data = new byte[format == 1 ? 256 : 512];
                    in.readFully(data);
                    if (format > priority) {
                        ids = decode(data, format);
                        priority = format;
                    }
                } else skip(type, 0);
                if (hasX && hasZ && priority == 3) return ids;
            }
            return hasX && hasZ ? ids : null;
        }

        private void bytes(long count) throws IOException {
            if (count < 0 || count > budget) throw new IOException("Invalid NBT size");
            budget -= (int) count;
            if (in.skipBytes((int) count) != count) throw new EOFException();
        }

        private void skip(int type, int depth) throws IOException {
            if (depth > 64 || --budget < 0) throw new IOException("NBT limit exceeded");
            if (type > 0 && type <= 6) bytes(WIDTH[type]);
            else if (type == 7 || type == 11 || type == 12) bytes(in.readInt() * (type == 7 ? 1L : type == 11 ? 4L : 8L));
            else if (type == 8) bytes(in.readUnsignedShort());
            else if (type == 9) {
                int child = in.readUnsignedByte(), count = in.readInt();
                if (count < 0 || count > budget) throw new IOException("Invalid list length");
                if (child > 0 && child <= 6) bytes((long) count * WIDTH[child]);
                else for (int i = 0; i < count; i++) skip(child, depth+1);
            } else if (type == 10) {
                for (int child; (child = in.readUnsignedByte()) != 0;) {
                    bytes(in.readUnsignedShort());
                    skip(child, depth+1);
                }
            } else throw new IOException("Unknown NBT type");
        }
    }

    static short[] decode(byte[] data, int format) {
        short[] ids = new short[256];
        for (int i = 0; i < ids.length; i++) {
            if (format == 3) ids[i] = (short) ((data[i*2] & 255) | (data[i*2+1] << 8));
            else if (format == 2) ids[i] = (short) ((data[i] & 255) | (data[i+256] << 8));
            else ids[i] = data[i] == -1 ? -1 : (short) (data[i] & 255);
        }
        return ids;
    }

    static short[][] readCache(File file) throws IOException {
        short[][] chunks = new short[1024][];
        if (!file.isFile()) return chunks;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(file))))) {
            if (in.readInt() != MAGIC) throw new IOException("Invalid biome cache");
            for (int i=0; i<1024; i++) {
                if (!in.readBoolean()) continue;
                chunks[i] = new short[256];
                for (int k=0; k<256; k++) chunks[i][k] = in.readShort();
            }
            if (in.read() != -1) throw new IOException("Trailing cache data");
        }
        return chunks;
    }

    static void saveCache(File file, short[][] changes) throws IOException {
        short[][] existing = readCache(file);
        Path parent = Files.createDirectories(file.toPath().getParent());
        Path temp = Files.createTempFile(parent, "jmb", ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(temp))))) {
                out.writeInt(MAGIC);
                for (int i=0; i<1024; i++) {
                    short[] data = changes[i] == null ? existing[i] : changes[i];
                    out.writeBoolean(data != null);
                    if (data != null) for (short id : data) out.writeShort(id);
                }
            }
            try {
                Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(temp); }
    }
}
