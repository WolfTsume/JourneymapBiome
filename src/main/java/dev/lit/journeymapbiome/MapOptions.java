package dev.lit.journeymapbiome;

import static dev.lit.journeymapbiome.Settings.tr;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import journeymap.client.properties.PropertiesBase;
import journeymap.client.properties.config.Config.Category;
import journeymap.client.ui.component.BooleanPropertyButton;
import journeymap.client.ui.component.Button;
import journeymap.client.ui.component.IntSliderButton;
import journeymap.client.ui.component.ListPropertyButton;
import journeymap.client.ui.dialog.OptionsManager;
import journeymap.client.ui.option.SlotMetadata;
import net.minecraftforge.client.event.GuiScreenEvent;

// The only dependency on JourneyMap's settings internals. The controls use the
// same value holders as the renderer. JourneyMap never owns our config file.
public final class MapOptions {
    private final Settings settings;
    private boolean failed;

    MapOptions(Settings settings) { this.settings = settings; }

    @SubscribeEvent
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void beforeInit(GuiScreenEvent.InitGuiEvent.Pre event) {
        if (failed || !(event.gui instanceof OptionsManager)) return;
        try {
            Field field = OptionsManager.class.getDeclaredField("toolbars");
            field.setAccessible(true);
            Map<Category, List<SlotMetadata>> existing = (Map<Category, List<SlotMetadata>>) field.get(event.gui);
            List<SlotMetadata> slots = new ArrayList<>();
            if (existing != null && existing.get(Category.FullMap) != null) {
                slots.addAll(existing.get(Category.FullMap));
                for (SlotMetadata slot : slots) if (slot instanceof BiomeSlot) return;
            }
            Store store = new Store(settings);
            slots.add(slider(store, "opacity", settings.opacity, 65, 0, 100, "%"));
            slots.add(toggle(store, "borders", settings.borders, true));
            slots.add(color(store, "borderColor", settings.borderColor, Settings.Color.BLACK));
            slots.add(slider(store, "width", settings.width, 1, 1, 3, " px"));
            slots.add(toggle(store, "names", settings.names, true));
            slots.add(toggle(store, "ids", settings.ids, false));
            slots.add(toggle(store, "climate", settings.climate, true));
            slots.add(toggle(store, "tags", settings.tags, true));
            slots.add(toggle(store, "dim", settings.dim, true));
            slots.add(color(store, "highlight", settings.highlight, Settings.Color.GOLD));
            Map<Category, List<SlotMetadata>> merged = existing == null ? new HashMap<>() : new HashMap<>(existing);
            merged.put(Category.FullMap, slots);
            field.set(event.gui, merged);
            JourneyMapBiome.LOG.debug("Added biome controls to FullMap");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            failed = true;
            JourneyMapBiome.LOG.warn("Could not integrate settings. Use config/journeymapbiome.cfg", ex);
        }
    }

    private static BiomeSlot<Boolean> toggle(Store store, String key, AtomicBoolean value, boolean def) {
        String prefix = tr(key) + "  ";
        return new BiomeSlot<>(new BooleanPropertyButton(prefix + tr("on"), prefix + tr("off"), store, value), key, def);
    }

    private static BiomeSlot<Integer> slider(Store store, String key, AtomicInteger value, int def, int min, int max, String unit) {
        return new BiomeSlot<>(new IntSliderButton(store, value, tr(key) + "  ", unit, min, max, true), key, def);
    }

    private static BiomeSlot<Settings.Color> color(Store store, String key, AtomicReference<Settings.Color> value,
                                                  Settings.Color def) {
        List<Settings.Color> choices = Arrays.asList(Settings.Color.values());
        BiomeSlot<Settings.Color> slot = new BiomeSlot<>(new ListPropertyButton<>(choices, tr(key), store, value), key, def);
        slot.setValueList(choices);
        return slot;
    }

    private static final class BiomeSlot<T> extends SlotMetadata<T> {
        BiomeSlot(Button button, String key, T def) {
            super(button, tr(key), tr(key + ".tip"), null, def, false);
            button.setTooltip(tr(key + ".tip"));
            setOrder(1000);
        }
    }

    private static final class Store extends PropertiesBase {
        private final Settings settings;
        Store(Settings settings) { this.settings = settings; }
        @Override public String getName() { return JourneyMapBiome.ID; }
        @Override public boolean save() { settings.save(); return true; }
    }
}
