package dev.lit.journeymapbiome;

import java.awt.Color;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class BiomeInfo {
    static final Properties NAMES = names();
    private static Properties names() {
        Properties names = new Properties();
        try (InputStream input = BiomeInfo.class.getResourceAsStream("/assets/journeymapbiome/biomes.properties")) {
            if (input != null) names.load(new InputStreamReader(input, StandardCharsets.UTF_8));
        } catch (IOException e) { throw new IllegalStateException(e); }
        return names;
    }

    final int id, rgb;
    final String name, chinese, temp, humidity;
    final String[] tags;
    final float degrees, rainfall;
    final boolean known;

    BiomeInfo(int id, String name, float degrees, float rainfall, String... tags) {
        this.id = id;
        this.known = name != null;
        this.name = known ? name : "#" + id;
        String code = normalize(this.name);
        chinese = NAMES.getProperty(code, this.name);
        this.degrees = degrees;
        this.rainfall = rainfall;
        this.tags = tags;
        temp = !known ? "unknown" : Arrays.asList(tags).contains("NETHER") ? "hellish" :
            degrees > 1f ? "hot" : degrees > .85f ? "warm" : degrees > .35f ? "normal" : degrees > 0 ? "cold" : "icy";
        humidity = !known ? "unknown" : rainfall > .85f ? "damp" : rainfall >= .3f ? "normal" : "arid";
        rgb = color(code, id);
    }

    String label(boolean zh) { return zh ? chinese : name; }
    static String display(String s, boolean zh) { return zh ? NAMES.getProperty("@" + normalize(s), s) : s; }
    static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "").replace("-", "");
    }

    private static int color(String key, int id) {
        if (key.equals("magicalforest")) return 0xFF68CC;
        if (key.equals("frostforest")) return 0x48D7C2;
        if (key.equals("tundra")) return 0xF99B47;
        if (key.equals("iceriver")) return 0x339BFF;
        if (key.equals("eerie")) return 0xAE78FF;
        int hash = key.hashCode() * 31 + id * 101;
        float hue = (float)((id * .61803398875 + .075) % 1);
        if (key.contains("river") || key.contains("ocean")) hue = .50f + (id % 7) * .027f;
        return Color.HSBtoRGB(hue, .50f + (hash & 3)*.09f, .77f + ((hash >>> 2)&3)*.07f) & 0xffffff;
    }

    int fill(boolean searching, boolean matched, boolean dim, int opacity) {
        if (!searching) return (opacity * 255 / 100 << 24) | rgb;
        if (!matched) return dim ? 0x98090d13 : 0;
        return (Math.max(196,opacity * 255 / 100) << 24) | rgb;
    }

    boolean matches(String query) {
        if (query.isEmpty()) return true;
        if (query.indexOf(' ') >= 0 && matchesName(normalize(query))) return true;
        for (String word : query.toLowerCase(Locale.ROOT).trim().split("\\s+")) {
            if (!matchesWord(word)) return false;
        }
        return true;
    }

    private boolean matchesName(String value) {
        return normalize(name).contains(value) || normalize(chinese).contains(value)
            || NechSearch.contains(chinese, value);
    }

    private boolean matchesWord(String word) {
        String[] part = word.split("[=:：＝]",2);
        String field = part.length == 1 ? "" : part[0];
        String value = normalize(part[part.length-1]);
        if (value.isEmpty()) return false;
        switch (field) {
            case "":
                if (value.equals(Integer.toString(id)) || matchesName(value)) return true;
                // WET in the Forge dictionary need not be DAMP in Forestry.
                if (NechSearch.matches("潮湿",value) || NechSearch.matches("干旱",value) || NechSearch.matches("干燥",value))
                    return climate(humidity,value);
                if (NechSearch.matches("温暖",value) || NechSearch.matches("炎热",value)
                        || NechSearch.matches("寒冷",value) || NechSearch.matches("严寒",value))
                    return climate(temp,value);
                return climate(temp,value) || climate(humidity,value) || tag(value);
            case "id": case "编号": return value.equals(Integer.toString(id));
            case "name": case "名称": return matchesName(value);
            case "t": case "temp": case "temperature": case "温度": return climate(temp,value);
            case "h": case "humidity": case "湿度": return climate(humidity,value);
            case "tag": case "标签": return tag(value);
            default: return false;
        }
    }

    private boolean tag(String value) {
        for (String tag : tags) {
            String n = normalize(tag);
            String label = NAMES.getProperty("#" + n);
            if (n.equals(value) || (label != null && NechSearch.matches(label,value))) return true;
        }
        return false;
    }

    private static boolean climate(String k, String value) {
        return value.equals(k) || NechSearch.matches(display(k,true),value)
            || (k.equals("normal") && NechSearch.matches("普通",value))
            || (k.equals("arid") && NechSearch.matches("干燥",value))
            || (k.equals("icy") && NechSearch.matches("冰冷",value));
    }
}
