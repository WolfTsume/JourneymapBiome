package dev.lit.journeymapbiome;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import static dev.lit.journeymapbiome.RegionIO.UNKNOWN;
import static dev.lit.journeymapbiome.RegionIO.SIZE;

// Reusable scratch space. Pixel and edge generation is independent of OpenGL.
final class BiomeRaster {
    static final int COUNT = SIZE*SIZE;
    final int[] ids = new int[COUNT];
    final int[] pixels = new int[COUNT];
    private final int[] queue = new int[COUNT];
    private final boolean[] visited = new boolean[COUNT];
    final int[] west = new int[SIZE], north = new int[SIZE];

    static final class Mark {
        final int x, z, area, id;
        Mark(int pos, int area, int id) {
            x = pos % SIZE;
            z = pos / SIZE;
            this.area = area;
            this.id = id;
        }
    }

    static final class Mesh {
        final List<Mark> marks = new ArrayList<>();
        final BitSet results = new BitSet();
        int[] edges = new int[512];
        int count;
        boolean hasData;

        boolean hasResult(int x0, int z0, int x1, int z1) {
            if (results.isEmpty() || x0 >= x1 || z0 >= z1) return false;
            int p = results.nextSetBit(z0*SIZE + x0);
            while (p >= 0 && p < z1*SIZE) {
                if (p % SIZE < x0) p = results.nextSetBit((p / SIZE)*SIZE + x0);
                else if (p % SIZE >= x1) p = results.nextSetBit((p / SIZE+1)*SIZE + x0);
                else return true;
            }
            return false;
        }

        // One edge per shared block face, including the seams with adjacent regions.
        void edge(int pos, boolean horizontal, boolean highlight) {
            if (count == edges.length) edges = Arrays.copyOf(edges, count*2);
            edges[count++] = pos | (horizontal ? COUNT : 0) | (highlight ? COUNT*2 : 0);
        }
    }

    Mesh build(int[] fills, boolean[] matched, boolean search, boolean outline, boolean lowZoom,
               int borderColor, int highlightColor) {
        Mesh mesh = new Mesh();
        for (int p=0; p<COUNT; p++) {
            int id = ids[p];
            if (id == UNKNOWN) {
                pixels[p] = 0;
                continue;
            }
            mesh.hasData = true;
            if (search && matched[id]) mesh.results.set(p);
            pixels[p] = fills[id];
            if (!outline) continue;
            int a = (p & 511) == 0 ? west[p >> 9] : ids[p-1];
            int b = p < SIZE ? north[p] : ids[p-SIZE];
            boolean vertical = a != UNKNOWN && id != a && (!search || matched[id] || matched[a]);
            boolean horizontal = b != UNKNOWN && id != b && (!search || matched[id] || matched[b]);
            if (!vertical && !horizontal) continue;
            if (lowZoom) {
                // Leave part of the fill visible even for a one-block island.
                pixels[p] = search ? 0xff000000 | highlightColor :
                    0xdf000000 | ((borderColor & 0xfcfcfc) >>> 2) * 3 + ((fills[id] & 0xfcfcfc) >>> 2);
            } else {
                if (vertical) mesh.edge(p, false, search);
                if (horizontal) mesh.edge(p, true, search);
            }
        }
        if (mesh.hasData) markAreas(mesh, search, matched);
        return mesh;
    }

    // Pick the actual column nearest each component's centroid. A centroid alone
    // can fall in a river or in the hole of a ring-shaped biome.
    private void markAreas(Mesh mesh, boolean search, boolean[] matched) {
        Arrays.fill(visited, false);
        for (int p=0; p<COUNT; p++) {
            int id=ids[p];
            if (visited[p] || id == UNKNOWN || (search && !matched[id])) continue;
            int end=0, sumX=0, sumZ=0;
            queue[end++] = p;
            visited[p] = true;
            for (int k=0; k<end; k++) {
                int i = queue[k], x=i & 511, z=i >> 9;
                sumX += x;
                sumZ += z;
                if (x>0) end = visit(i-1,id,end);
                if (x<511) end = visit(i+1,id,end);
                if (z>0) end = visit(i-512,id,end);
                if (z<511) end = visit(i+512,id,end);
            }
            if (end < 128 && !search) continue;
            int best=p, score=Integer.MAX_VALUE;
            int cx=sumX/end, cz=sumZ/end;
            for (int k=0; k<end; k++) {
                int i=queue[k], dx=(i & 511)-cx, dz=(i >> 9)-cz;
                int d=dx*dx+dz*dz;
                if (d<score) { best=i; score=d; }
            }
            mesh.marks.add(new Mark(best,end,id));
        }
        mesh.marks.sort((a,b) -> Integer.compare(b.area,a.area));
    }

    private int visit(int i, int id, int size) {
        if (!visited[i] && ids[i] == id) {
            visited[i]=true;
            queue[size++]=i;
        }
        return size;
    }
}
