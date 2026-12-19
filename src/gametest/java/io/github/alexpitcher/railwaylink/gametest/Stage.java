package io.github.alexpitcher.railwaylink.gametest;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;

/** What the fixture needs from whoever runs it: a level, a way to wait server ticks, and a way to give up. A GameTest or the screenshot harness. */
public interface Stage {
    ServerLevel level();
    void after(int ticks, Runnable r);
    void fail(String message);

    static Stage of(GameTestHelper h) {
        return new Stage() {
            public ServerLevel level() { return h.getLevel(); }
            public void after(int ticks, Runnable r) { h.runAfterDelay(ticks, r); }
            public void fail(String message) { h.fail(message); }
        };
    }
}
