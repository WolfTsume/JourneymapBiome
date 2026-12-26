package dev.lit.journeymapbiome;

import java.awt.Rectangle;
import java.util.*;
import org.lwjgl.opengl.GL11;
import com.gtnewhorizons.navigator.api.util.DrawUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.common.BiomeDictionary;

import static dev.lit.journeymapbiome.RegionIO.SIZE;
import static dev.lit.journeymapbiome.RegionIO.UNKNOWN;
import static dev.lit.journeymapbiome.Settings.tr;

final class BiomeRenderer {
    private final Atlas atlas;
    private final Settings settings;
    private final BiomeRaster raster = new BiomeRaster();
    private final BiomeInfo[] info = new BiomeInfo[65536];
    private final int[] fills = new int[65536];
    private final boolean[] matched = new boolean[65536];
    private final Map<Long, Tile> tiles = new LinkedHashMap<>(64, .75f, true);
    private final List<Tile> visible = new ArrayList<>();
    private final List<Rectangle> labels = new ArrayList<>();
    private double originX, originY, scale;
    private int width, height, generation = -1, revision = -1, style;
    private boolean zh, lowZoom, searching, failed, loading, warnedTags;
    private String query = "";

    BiomeRenderer(Atlas atlas, Settings settings) { this.atlas=atlas; this.settings=settings; }

    void search(String text) {
        text = text.trim();
        if (!text.equals(query)) {
            query=text;
            searching=!query.isEmpty();
            revision=-1;
        }
    }

    private BiomeInfo resolve(int id) {
        if (info[id] != null) return info[id];
        BiomeGenBase[] registry = BiomeGenBase.getBiomeGenArray();
        BiomeGenBase b = id < registry.length ? registry[id] : null;
        BiomeInfo meta;
        if (b == null) {
            meta = new BiomeInfo(id, null, 0, 0);
        } else {
            String[] tags = new String[0];
            try {
                BiomeDictionary.Type[] types = BiomeDictionary.getTypesForBiome(b);
                if (types != null) tags = Arrays.stream(types).map(Enum::name).toArray(String[]::new);
            } catch (RuntimeException ex) {
                if (!warnedTags) JourneyMapBiome.LOG.warn("Missing Forge tags for biome " + id, ex);
                warnedTags = true;
            }
            meta = new BiomeInfo(id, b.biomeName, b.temperature, b.rainfall, tags);
        }
        info[id]=meta;
        paint(meta);
        return meta;
    }

    private void paint(BiomeInfo biome) {
        int id=biome.id;
        matched[id] = biome.matches(query);
        fills[id] = biome.fill(searching, matched[id], settings.dim.get(), settings.opacity.get());
    }

    BiomeInfo at(int x, int y) {
        if (failed || scale <= 0 || generation != atlas.generation()) return null;
        int id=atlas.at((int)Math.floor((x-originX)/scale), (int)Math.floor((y-originY)/scale));
        return id == UNKNOWN ? null : resolve(id);
    }

    void tooltip(BiomeInfo b, List<String> lines) {
        String name=b.label(zh);
        if (zh && !name.equals(b.name)) name += " §7" + b.name;
        lines.add("§f" + name + (settings.ids.get() && b.known ? " §7#" + b.id : ""));
        if (!b.known) return;
        if (settings.climate.get()) {
            lines.add("§6" + tr("temp") + " §f" + BiomeInfo.display(b.temp,zh) + " §7" + format(b.degrees)
                    + "   §b" + tr("humidity") + " §f" + BiomeInfo.display(b.humidity,zh) + " §7" + format(b.rainfall));
        }
        if (settings.tags.get()) {
            StringJoiner line = new StringJoiner("  ");
            for (String tag : b.tags) {
                String local = BiomeInfo.NAMES.getProperty("#"+BiomeInfo.normalize(tag));
                if (line.length() > 31) { lines.add("§a" + line); line = new StringJoiner("  "); }
                line.add(zh && local != null ? local + "§7/" + tag + "§a" : tag);
            }
            if (line.length() != 0) lines.add("§a" + line);
        }
    }

    private static String format(float f) { return String.format(Locale.ROOT, "%.2f", f); }

    void clear() {
        for (Tile tile : tiles.values()) tile.delete();
        tiles.clear();
        visible.clear();
        scale=0;
        failed=false;
    }

    void draw(double x, double y, double blockSize) {
        if (failed) return;
        Minecraft mc=Minecraft.getMinecraft();
        if (generation != atlas.generation()) {
            clear();
            generation=atlas.generation();
            Arrays.fill(info,null);
        }
        originX=x;
        originY=y;
        scale=blockSize;
        width=mc.displayWidth;
        height=mc.displayHeight;
        zh=mc.gameSettings.language.startsWith("zh");
        if (revision != settings.revision || lowZoom != (scale==1)) {
            revision=settings.revision;
            lowZoom=scale==1;
            style++;
            for (BiomeInfo b : info) if (b!=null) paint(b);
        }

        int bound=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        boolean alpha=GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
        try {
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            atlas.applyLoaded();
            collect();
            for (Tile tile : visible) tile.fill();
            if (!lowZoom && settings.borders.get()) outlines();
            annotations();
            String status = null;
            if (loading) status = "loading";
            else if (visible.isEmpty()) status = "unknown";
            else if (searching && visible.stream().noneMatch(Tile::hasResult)) status = "none";
            if (status!=null) DrawUtils.drawLabel(tr(status),width/2.0,height*.14,0xffffffff,0xcb131923,true,1.6);
        } catch (RuntimeException | LinkageError ex) {
            failed=true;
            JourneyMapBiome.LOG.error("Biome overlay disabled until next map open", ex);
        } finally {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound);
            GL11.glColor4f(1,1,1,1);
            if (alpha) GL11.glEnable(GL11.GL_ALPHA_TEST);
            else GL11.glDisable(GL11.GL_ALPHA_TEST);
        }
    }

    private void collect() {
        visible.clear();
        loading = false;
        int minX=(int)Math.floor(-originX/scale/SIZE), minZ=(int)Math.floor(-originY/scale/SIZE);
        int maxX=(int)Math.floor((width-originX)/scale/SIZE), maxZ=(int)Math.floor((height-originY)/scale/SIZE);
        int budget=2;
        for (int z=minZ; z<=maxZ; z++) for (int x=minX; x<=maxX; x++) {
            Atlas.Region region=atlas.request(x,z);
            loading |= region.loading;
            if (region.revision==0) continue;
            long key=Atlas.key(x,z);
            Tile tile=tiles.get(key);
            if (tile==null) { tile=new Tile(x,z); tiles.put(key,tile); }
            int west=atlas.revision(x-1,z), north=atlas.revision(x,z-1);
            if (tile.version!=region.revision || tile.left!=west || tile.top!=north || tile.paint!=style) {
                if (budget<=0) { loading=true; continue; }
                tile.rebuild(region,west,north);
                budget--;
            }
            if (tile.texture!=0) visible.add(tile);
        }
        int limit=Math.max(32, (maxX-minX+1)*(maxZ-minZ+1));
        while (tiles.size()>limit) {
            Iterator<Tile> it=tiles.values().iterator();
            it.next().delete();
            it.remove();
        }
    }

    private final class Tile {
        final int x,z;
        int texture, version, left, top, paint;
        BiomeRaster.Mesh mesh;

        Tile(int rx, int rz) { x=rx*SIZE; z=rz*SIZE; }
        double sx() { return originX+x*scale; }
        double sy() { return originY+z*scale; }

        boolean hasResult() {
            return mesh.hasResult(Math.max(0,(int)Math.floor(-sx()/scale)),
                Math.max(0,(int)Math.floor(-sy()/scale)),
                Math.min(SIZE,(int)Math.ceil((width-sx())/scale)),
                Math.min(SIZE,(int)Math.ceil((height-sy())/scale)));
        }

        void rebuild(Atlas.Region region, int west, int north) {
            region.blit(raster.ids);
            for (int i=0; i<SIZE; i++) {
                raster.west[i]=atlas.at(x-1,z+i);
                raster.north[i]=atlas.at(x+i,z-1);
                if (raster.west[i]!=UNKNOWN) resolve(raster.west[i]);
                if (raster.north[i]!=UNKNOWN) resolve(raster.north[i]);
            }
            for (int id : raster.ids) if (id!=UNKNOWN && info[id]==null) resolve(id);
            mesh=raster.build(fills,matched,searching,settings.borders.get(),lowZoom,
                    settings.borderColor.get().rgb,settings.highlight.get().rgb);
            if (texture==0) {
                texture=TextureUtil.glGenTextures();
                TextureUtil.allocateTexture(texture,SIZE,SIZE);
            }
            TextureUtil.uploadTexture(texture,raster.pixels,SIZE,SIZE);
            version=region.revision;
            left=west;
            top=north;
            paint=style;
        }

        void delete() { if (texture!=0) TextureUtil.deleteTexture(texture); }

        void fill() {
            double x0=sx(), y0=sy(), x1=x0+SIZE*scale, y1=y0+SIZE*scale;
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            Tessellator t=Tessellator.instance;
            t.startDrawingQuads();
            t.setColorRGBA(255,255,255,255);
            t.addVertexWithUV(x0,y1,0,0,1);
            t.addVertexWithUV(x1,y1,0,1,1);
            t.addVertexWithUV(x1,y0,0,1,0);
            t.addVertexWithUV(x0,y0,0,0,0);
            t.draw();
        }
    }

    private void outlines() {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        Tessellator t=Tessellator.instance;
        double line=Math.min(settings.width.get(),scale-1);
        int ink=(searching ? settings.highlight : settings.borderColor).get().rgb;
        t.startDrawingQuads();
        t.setColorRGBA_I(ink, searching ? 255 : 222);
        for (Tile tile : visible) {
            double ox=tile.sx(), oy=tile.sy();
            for (int k=0; k<tile.mesh.count; k++) {
                int edge=tile.mesh.edges[k];
                double x=ox+(edge & 511)*scale, y=oy+((edge >> 9)&511)*scale;
                if (x < -scale || x>width || y < -scale || y>height) continue;
                boolean across=(edge & BiomeRaster.COUNT)!=0;
                double x0=x-(across ? 0 : Math.floor(line/2)), y0=y-(across ? Math.floor(line/2) : 0);
                double x1=x0+(across ? scale : line), y1=y0+(across ? line : scale);
                t.addVertex(x0,y1,0); t.addVertex(x1,y1,0);
                t.addVertex(x1,y0,0); t.addVertex(x0,y0,0);
            }
        }
        t.draw();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }

    private void annotations() {
        labels.clear();
        for (Tile tile : visible) for (BiomeRaster.Mark m : tile.mesh.marks) {
            if (labels.size() >= 240) return;
            double x=tile.sx()+(m.x+.5)*scale, y=tile.sy()+(m.z+.5)*scale;
            if (x<0 || y<0 || x>=width || y>=height) continue;
            double area=m.area*scale*scale;
            if (searching && area<580) {
                if (free(x,y,26,26)) ring(x,y,settings.highlight.get().rgb);
            } else if (settings.names.get() && area>= (searching ? 1000 : 3600)) {
                String text=info[m.id].label(zh);
                double font=Math.min(2,1.15+scale*.12);
                int w=(int)(Minecraft.getMinecraft().fontRenderer.getStringWidth(text)*font);
                if (free(x,y,w+42,40)) DrawUtils.drawLabel(text,x,y-4*font,0xffffffff,0xb4131923,true,font);
            }
        }
    }

    private boolean free(double x,double y,int w,int h) {
        Rectangle box=new Rectangle((int)x-w/2,(int)y-h/2,w,h);
        for (Rectangle r : labels) if (r.intersects(box)) return false;
        labels.add(box);
        return true;
    }

    private static void ring(double x,double y,int rgb) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        Tessellator t=Tessellator.instance;
        t.startDrawingQuads();
        for (int pass=0; pass<2; pass++) {
            t.setColorRGBA_I(pass==0 ? 0x101215 : rgb,240);
            double inner=pass==0 ? 8 : 9, outer=pass==0 ? 13 : 12;
            for (int k=0; k<24; k++) {
                double a=k*Math.PI/12, b=(k+1)*Math.PI/12;
                t.addVertex(x+inner*Math.cos(a),y+inner*Math.sin(a),0);
                t.addVertex(x+inner*Math.cos(b),y+inner*Math.sin(b),0);
                t.addVertex(x+outer*Math.cos(b),y+outer*Math.sin(b),0);
                t.addVertex(x+outer*Math.cos(a),y+outer*Math.sin(a),0);
            }
        }
        t.draw();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }
}
