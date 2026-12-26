package dev.lit.journeymapbiome;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

import com.gtnewhorizons.navigator.api.model.SupportedMods;
import com.gtnewhorizons.navigator.api.model.buttons.ButtonManager;
import com.gtnewhorizons.navigator.api.model.layers.InteractableLayerManager;
import com.gtnewhorizons.navigator.api.model.layers.LayerRenderer;
import com.gtnewhorizons.navigator.api.model.layers.UniversalInteractableRenderer;
import com.gtnewhorizons.navigator.api.model.locations.ILocationProvider;
import com.gtnewhorizons.navigator.api.model.steps.UniversalLocationInteractableStep;
import journeymap.client.ui.fullscreen.Fullscreen;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;

final class BiomeLayer extends InteractableLayerManager {
    private final BiomeRenderer renderer;

    BiomeLayer(Atlas atlas, Settings settings) {
        super(new ButtonManager() {
            @Override public ResourceLocation getIcon(SupportedMods mod, String theme) {
                return new ResourceLocation(JourneyMapBiome.ID, "textures/icons/biomes.png");
            }
            @Override public String getButtonText() { return Settings.tr("layer"); }
        });
        renderer = new BiomeRenderer(atlas, settings);
        setHasSearchField(true);
    }

    @Override protected LayerRenderer addLayerRenderer(InteractableLayerManager manager, SupportedMods mod) {
        if (mod != SupportedMods.JourneyMap) return null;
        return new UniversalInteractableRenderer(manager).withRenderStep(Step::new);
    }

    @Override public boolean isLayerActive() {
        return super.isLayerActive() && Minecraft.getMinecraft().currentScreen instanceof Fullscreen;
    }

    @Override public void onSearch(String text) { renderer.search(text); }

    @Override public void onCloseMap() { renderer.clear(); }

    @Override public void onLayerToggled(boolean enabled) {
        super.onLayerToggled(enabled);
        if (!enabled) renderer.clear();
    }

    // A single anchor gives us JourneyMap's current world-to-screen transform.
    // Batch all visible regions, then draw labels above the entire result.
    @Override protected Collection<? extends ILocationProvider> generateVisibleLocations(
            int minX, int minZ, int maxX, int maxZ, int dimension) {
        return Collections.singletonList(new ILocationProvider() {
            public int getDimensionId() { return dimension; }
            public double getBlockX() { return 0; }
            public double getBlockZ() { return 0; }
        });
    }

    private final class Step extends UniversalLocationInteractableStep<ILocationProvider> {
        Step(ILocationProvider location) { super(location); }
        private BiomeInfo hovered;

        @Override public void draw(double x, double y, float scale, double zoom) {
            if (isJourneyMap && isLayerActive() && blockSize > 0) renderer.draw(x, y, blockSize);
        }

        @Override public boolean isMouseOver(int mouseX, int mouseY) {
            hovered = renderer.at(mouseX, mouseY);
            return hovered != null;
        }

        @Override public boolean onKeyPressed(int key) { return false; }
        @Override public void getTooltip(List<String> tooltip) {
            if (hovered != null) renderer.tooltip(hovered, tooltip);
        }
    }
}
