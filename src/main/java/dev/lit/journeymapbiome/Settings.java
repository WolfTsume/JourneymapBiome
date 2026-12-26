package dev.lit.journeymapbiome;

import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraftforge.common.config.Configuration;
import net.minecraft.util.StatCollector;

final class Settings {
    enum Color {
        BLACK(0x090D10), WHITE(0xFFFFFF), GOLD(0xFFDF2B), PINK(0xFF57BC), CYAN(0x40FFFF);
        final int rgb;
        Color(int rgb) { this.rgb = rgb; }
        @Override public String toString() { return tr(name()); }
    }

    static String tr(String key) { return StatCollector.translateToLocal("jmb." + key); }

    final AtomicInteger opacity = new AtomicInteger(65);
    final AtomicBoolean borders = new AtomicBoolean(true);
    final AtomicReference<Color> borderColor = new AtomicReference<>(Color.BLACK);
    final AtomicInteger width = new AtomicInteger(1);
    final AtomicBoolean names = new AtomicBoolean(true);
    final AtomicBoolean ids = new AtomicBoolean(false);
    final AtomicBoolean climate = new AtomicBoolean(true);
    final AtomicBoolean tags = new AtomicBoolean(true);
    final AtomicBoolean dim = new AtomicBoolean(true);
    final AtomicReference<Color> highlight = new AtomicReference<>(Color.GOLD);
    private final Configuration config;
    int revision;

    Settings(File file) {
        config = new Configuration(file);
        config.load();
        sync(true);
    }

    void save() {
        revision++;
        sync(false);
    }

    private void sync(boolean read) {
        number("opacity", opacity, 65, 0, 100, read);
        bool("showBorders", borders, true, read);
        color("borderColor", borderColor, Color.BLACK, read);
        number("borderWidth", width, 1, 1, 3, read);
        bool("showNames", names, true, read);
        bool("showIds", ids, false, read);
        bool("showClimate", climate, true, read);
        bool("showTags", tags, true, read);
        bool("dimOthers", dim, true, read);
        color("highlightColor", highlight, Color.GOLD, read);
        if (config.hasChanged()) config.save();
    }

    private void number(String key, AtomicInteger value, int def, int min, int max, boolean read) {
        if (read) value.set(config.getInt(key, "overlay", def, min, max, "Display setting"));
        else config.get("overlay", key, def).set(value.get());
    }

    private void bool(String key, AtomicBoolean value, boolean def, boolean read) {
        if (read) value.set(config.getBoolean(key, "overlay", def, ""));
        else config.get("overlay", key, def).set(value.get());
    }

    private void color(String key, AtomicReference<Color> value, Color def, boolean read) {
        if (read) {
            String name = config.getString(key, "overlay", def.name(), "BLACK, WHITE, GOLD, PINK, CYAN");
            try { value.set(Color.valueOf(name)); }
            catch (IllegalArgumentException ignored) { value.set(def); }
        } else config.get("overlay", key, def.name()).set(value.get().name());
    }
}
