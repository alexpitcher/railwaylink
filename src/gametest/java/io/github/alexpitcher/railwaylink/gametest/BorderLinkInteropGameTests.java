package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.compat.BorderLinkCountries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * RailwayLink against the real BorderLink jar. Only meaningful in the interop run ({@code -PborderlinkJar=...}, which sets
 * {@code railwaylink.expectBorderLink}); in the ordinary run BorderLink is not on the classpath and this test says so and does nothing. In the interop run it fails
 * if BorderLink is missing or if any accessor the integration reflects on has changed.
 */
@GameTestHolder(RailwayLink.MOD_ID)
@PrefixGameTestTemplate(false)
public class BorderLinkInteropGameTests {
    @GameTest(template = "empty", batch = "interop", timeoutTicks = 200)
    public static void railwayLinkReadsTheRealBorderLink(GameTestHelper h) {
        boolean expected = Boolean.getBoolean("railwaylink.expectBorderLink");
        var dir = BorderLinkCountries.directory();
        if (!expected) {
            com.mojang.logging.LogUtils.getLogger().info("BorderLink interop test not applicable: this run has no BorderLink jar (run with -PborderlinkJar to exercise it)");
            h.succeed();
            return;
        }
        if (!dir.available()) { h.fail("the interop run expects BorderLink on the classpath but RailwayLink does not see it"); return; }
        var server = h.getLevel().getServer();
        var player = java.util.UUID.nameUUIDFromBytes("interop".getBytes());
        try {
            BorderLinkCountries.verifyContract(server, player);
        } catch (ReflectiveOperationException | RuntimeException e) {
            h.fail("BorderLink's API no longer matches what RailwayLink reads: " + e);
            return;
        }
        try { io.github.alexpitcher.railwaylink.compat.BorderLinkApprovals.verifyContract(server); }
        catch (ReflectiveOperationException | RuntimeException e) { h.fail("BorderLink's public API no longer matches what RailwayLink reads for approvals: " + e); return; }
        try { io.github.alexpitcher.railwaylink.compat.BorderLinkAdvisories.verifyContract(server); }
        catch (ReflectiveOperationException | RuntimeException e) { h.fail("BorderLink's public API no longer matches what RailwayLink reads for advisories: " + e); return; }
        // the approvals adapter, against the real BorderLink: every call decodes what the real API returns (an unknown country is reported, never read as approved)
        var src = io.github.alexpitcher.railwaylink.compat.BorderLinkApprovals.source();
        String service = "railwaylink:interop:" + java.util.UUID.randomUUID();
        var asked = src.request(server, service, java.util.List.of("railwaylink_interop:nowhere"), "interop");
        if (asked.complete() || !asked.unknown().equals(java.util.List.of("railwaylink_interop:nowhere"))) { h.fail("the real BorderLink should report the unknown country as not asked, got " + asked); return; }
        if (!src.approvals(server, service).isEmpty() || src.cleared(server, service, java.util.List.of("railwaylink_interop:nowhere"))) { h.fail("a service nobody approved is empty and not cleared"); return; }
        src.forget(server, service);
        dir.all(server);
        dir.borders(server, "minecraft:overworld", 64);
        h.succeed();
    }
}
