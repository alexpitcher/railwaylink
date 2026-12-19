// Adapted from BorderLink io.github.alexpitcher.console.ConsoleProvider at 0ade85ad; the action argument is a string here (railway targets are not UUIDs).
package io.github.alexpitcher.railwaylink.console;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.UUID;

/** The domain owns discovery, scoped subscriptions, authorisation and commands. */
public interface ConsoleProvider {
    interface Context {
        String suggest(ServerPlayer placer, BlockPos anchor);
    }
    interface Station {
        boolean owns(ServerPlayer player);
        void update(ServerPlayer player);
    }
    /** Register a domain once, then resolve it explicitly. A desk never changes providers on a loaded world. */
    final class Registry<D> {
        private record Entry<D>(Context context, Function<D, ConsoleProvider> factory) {}
        private final Map<String, Entry<D>> domains = new LinkedHashMap<>();
        public void register(String name, Context context, Function<D, ConsoleProvider> factory) {
            if (domains.putIfAbsent(name, new Entry<>(context,factory)) != null)
                throw new IllegalArgumentException("Duplicate console provider: "+name);
        }
        public String suggest(String name, ServerPlayer player, BlockPos anchor) {
            return domains.get(name).context().suggest(player,anchor);
        }
        public ConsoleProvider open(String name, D desk) { return domains.get(name).factory().apply(desk); }
    }
    void tick(ServerPlayer operator);
    void handle(ServerPlayer operator, String action, String arg);
}
