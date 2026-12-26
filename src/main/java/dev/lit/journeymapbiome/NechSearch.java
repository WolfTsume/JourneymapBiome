package dev.lit.journeymapbiome;

import java.lang.reflect.Method;

/** Optional NECH API. Resolve once and use the player's active keyboard and fuzzy rules. */
final class NechSearch {
    private static NechSearch api = load();
    private final Object instance;
    private final Method contains, equals;

    private NechSearch(Class<?> type) throws ReflectiveOperationException {
        instance = type.getField("INSTANCE").get(null);
        contains = type.getMethod("contains", String.class, String.class);
        equals = type.getMethod("equals", String.class, Object.class);
    }

    private static NechSearch load() {
        try {
            return new NechSearch(Class.forName("com.asdflj.nech.API"));
        } catch (ClassNotFoundException absent) {
            return null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            JourneyMapBiome.LOG.warn("NECH API unavailable, using literal search", ex);
            return null;
        }
    }

    static boolean contains(String label, String value) {
        return api != null && api.test(api.contains, label, value);
    }

    static boolean matches(String label, String value) {
        return label.equals(value) || (api != null && api.test(api.equals, label, value));
    }

    private boolean test(Method method, String label, String value) {
        // Literal matching already handled pure Chinese and numeric input.
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 'a' || c > 'z') continue;
            try {
                return Boolean.TRUE.equals(method.invoke(instance, label, value));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                api = null;
                JourneyMapBiome.LOG.warn("NECH search failed, using literal search", ex);
                return false;
            }
        }
        return false;
    }
}
