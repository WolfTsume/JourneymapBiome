package dev.lit.journeymapbiome;

import java.io.File;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.gtnewhorizons.navigator.api.NavigatorApi;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.common.MinecraftForge;

@Mod(modid = JourneyMapBiome.ID, name = "JourneyMap Biome", version = Tags.VERSION,
     acceptableRemoteVersions = "*", acceptedMinecraftVersions = "[1.7.10]",
     dependencies = "required-after:navigator@[1.1.10,);required-after:journeymap@[5.2.24,6);required-after:endlessids")
public final class JourneyMapBiome {
    public static final String ID = "journeymapbiome";
    static final Logger LOG = LogManager.getLogger("JourneyMap Biome");
    private File config;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        config = event.getSuggestedConfigurationFile();
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        if (event.getSide().isClient()) Client.start(config);
    }

    private static final class Client {
        static void start(File config) {
            Settings settings = new Settings(config);
            Atlas atlas = new Atlas();
            FMLCommonHandler.instance().bus().register(atlas);
            MinecraftForge.EVENT_BUS.register(atlas);
            NavigatorApi.registerLayerManager(new BiomeLayer(atlas, settings));
            LOG.info("Registered fullscreen biome layer {}", Tags.VERSION);
            try {
                MinecraftForge.EVENT_BUS.register(new MapOptions(settings));
            } catch (RuntimeException | LinkageError e) {
                LOG.warn("JourneyMap settings unavailable, edit {} instead", config, e);
            }
        }
    }
}
