package dev.lit.journeymapbiome;

import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.*;

public class NechSearchTest {
    private final BiomeInfo forest = new BiomeInfo(192, "Magical Forest", .89f, .88f, "MAGICAL", "FOREST");
    private final BiomeInfo river = new BiomeInfo(300, "Ice River", .35f, .85f, "RIVER", "WET");

    @BeforeClass public static void loadNech() throws Exception {
        Assume.assumeNotNull(NechSearchTest.class.getResource("/com/asdflj/nech/API.class"));
        // NECH normally applies the keyboard and fuzzy options during game startup.
        Class.forName("com.asdflj.nech.utils.Match").getMethod("refresh").invoke(null);
    }

    @Test public void names() {
        for (String text : new String[]{"mofasenlin", "MFSL", "mofa", "mofasl", "senlin", "魔法sl",
                "名称=mfsl", "name:mofasenlin", "mfsl 192", "mfsl 标签=森林"}) {
            assertTrue(text,forest.matches(text));
            assertFalse(text,river.matches(text));
        }
        assertTrue(river.matches("binghe"));
        assertTrue(river.matches("bh"));
        assertTrue(river.matches("binhe")); // ing / in fuzzy matching in NECH
        assertFalse(forest.matches("id=mfsl"));
        assertFalse(forest.matches("19"));
        assertFalse(forest.matches("mfsl 300"));
        assertFalse(forest.matches("name=chaoshi"));
    }

    @Test public void fieldsRemainDistinct() {
        assertTrue(forest.matches("t=wennuan h=chaoshi tag=senlin"));
        assertTrue(forest.matches("mfsl 温度=wn 湿度=cs 标签=mf"));
        assertTrue(forest.matches("wennuan chaoshi"));
        assertTrue(river.matches("标签=chaoshi"));
        assertTrue(river.matches("bh tag=hl t=hanleng"));
        assertFalse(river.matches("湿度=chaoshi"));
        assertFalse(river.matches("chaoshi"));
        assertFalse(river.matches("t=chaoshi"));
        assertFalse(river.matches("tag=binghe"));
    }

    @Test public void matchingNamesAcrossDictionary() {
        for (String key : BiomeInfo.NAMES.stringPropertyNames()) {
            if (key.startsWith("@") || key.startsWith("#")) continue;
            BiomeInfo biome = new BiomeInfo(0,key,0,0);
            assertEquals(key,biome.matches("魔法森林"),biome.matches("mfsl"));
            assertEquals(key,biome.matches("魔法森林"),biome.matches("mofasenlin"));
            assertEquals(key,biome.matches("名称=森林"),biome.matches("name=senlin"));
        }
    }
}
