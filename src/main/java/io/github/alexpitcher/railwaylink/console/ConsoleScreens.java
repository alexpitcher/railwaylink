// Adapted from BorderLink io.github.alexpitcher.console.ConsoleScreens at 0ade85ad (same owner; to be extracted into a shared consolecore library). Package renamed so both mods can load together.
package io.github.alexpitcher.railwaylink.console;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Maps stable page keys to renderers. A repeated page is laid out just once per snapshot. */
public final class ConsoleScreens<V, P> {
    private final Map<Character, Function<V, P>> pages = new HashMap<>();

    public void register(char key, Function<V, P> renderer) {
        if (pages.putIfAbsent(key, renderer) != null) throw new IllegalArgumentException("Duplicate page "+key);
    }

    public List<P> render(String preset, V view) {
        if (preset.length() != 3) throw new IllegalArgumentException("Expected three displays");
        Map<Character, P> prepared = new HashMap<>();
        return preset.chars().mapToObj(index -> prepared.computeIfAbsent((char)index, key -> {
            var renderer = pages.get(key);
            if (renderer == null) throw new IllegalArgumentException("Unknown console page "+key);
            return renderer.apply(view);
        })).toList();
    }
}
