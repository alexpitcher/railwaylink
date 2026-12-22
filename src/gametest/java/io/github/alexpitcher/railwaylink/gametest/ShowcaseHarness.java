package io.github.alexpitcher.railwaylink.gametest;

import io.github.alexpitcher.railwaylink.Content;
import io.github.alexpitcher.railwaylink.RailwayLink;
import io.github.alexpitcher.railwaylink.client.DashboardScreen;
import io.github.alexpitcher.railwaylink.client.studio.StudioScreen;
import io.github.alexpitcher.railwaylink.core.operator.AssetRef;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService;
import io.github.alexpitcher.railwaylink.dashboard.DashboardService.Viewer;
import io.github.alexpitcher.railwaylink.network.DashboardNet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * DEV ONLY (gametest source set, never shipped). With {@code -Drailwaylink.showcase=true} it creates a fresh singleplayer world with cheats
 * OFF, as a new player would, and walks the Railway Administration screen through first run, a real MTR network (the same fixture the
 * GameTests build), company creation and asset assignment, saving screenshots at GUI scales 2, 3 and 4 to {@code run/screenshots}. Meant
 * for CI (xvfb + software GL) and for a developer machine: {@code ./gradlew runClient -Pshowcase}.
 */
@Mod.EventBusSubscriber(modid = RailwayLink.MOD_ID, value = Dist.CLIENT)
public final class ShowcaseHarness {
    private static final boolean ON = Boolean.getBoolean("railwaylink.showcase");
    private static volatile BlockPos ADMIN = new BlockPos(3, -60, 0);

    private record Job(int delay, BooleanSupplier run) {}

    private static final ArrayDeque<Job> JOBS = new ArrayDeque<>();
    private static int wait, tick, serverTick, joinedAt = -1, waited;
    private static boolean worldRequested, queued;
    private static final List<Runnable> DUE = new ArrayList<>();
    private static final List<Integer> DUE_AT = new ArrayList<>();
    private static volatile TwoOperatorFixture fixture;
    private static volatile String failure;

    private ShowcaseHarness() {}

    private static int steps, openTries;
    private static volatile boolean openPending;
    private static volatile String openErr;
    private static void server(Runnable r) { mc().getSingleplayerServer().execute(r); }
    private static void job(int delay, Runnable r) { final int n = ++steps; JOBS.add(new Job(delay, () -> { LOG.info("showcase step {} runs", n); r.run(); return true; })); }
    private static void until(int delay, BooleanSupplier ok) { final int n = ++steps; JOBS.add(new Job(delay, () -> { boolean r = ok.getAsBoolean(); if (r) LOG.info("showcase wait {} satisfied", n); return r; })); }
    private static final org.apache.logging.log4j.Logger LOG = org.apache.logging.log4j.LogManager.getLogger("RailwayLinkShowcase");

    private static Minecraft mc() { return Minecraft.getInstance(); }
    private static ServerLevel level() { return mc().getSingleplayerServer().overworld(); }
    private static DashboardScreen screen() { return mc().screen instanceof DashboardScreen s ? s : null; }

    private static Stage stage() {
        return new Stage() {
            public ServerLevel level() { return ShowcaseHarness.level(); }
            public void after(int ticks, Runnable r) { synchronized (DUE) { DUE.add(r); DUE_AT.add(serverTick + ticks); } }
            public void fail(String message) { failure = message; }
        };
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (!ON || e.phase != TickEvent.Phase.END) return;
        serverTick++;
        List<Runnable> run = new ArrayList<>();
        synchronized (DUE) {
            for (int i = DUE.size() - 1; i >= 0; i--) if (DUE_AT.get(i) <= serverTick) { run.add(0, DUE.remove(i)); DUE_AT.remove(i); }
        }
        run.forEach(Runnable::run);
    }

    private static Viewer owner() { return new Viewer(mc().player.getUUID(), "owner", true, fixture.sim.dimension); }

    private static void act(String json) { server(() -> actNow(json)); }

    private static void actNow(String json) {
        var r = DashboardService.act(owner(), com.google.gson.JsonParser.parseString(json).getAsJsonObject());
        if (!r.get("ok").getAsBoolean()) failure = "action failed: " + json + " -> " + r;
    }

    /** One screenshot at each common GUI scale. */
    /** #126: at every GUI scale of every dashboard screenshot, no meaningful text is cut off and no toolbar buttons overlap. */
    /** Every layout problem of the whole run, reported together at the end (one CI round shows them all instead of the first). */
    private static final java.util.List<String> layoutProblems = new java.util.ArrayList<>();

    private static void checkLayoutAtThisScale(String name, int scale) {
        var sc = screen();
        if (sc == null) return;
        var overlaps = sc.showcaseOverlappingControls();
        if (!overlaps.isEmpty()) layoutProblems.add("at GUI scale " + scale + " in '" + name + "' controls overlap: " + overlaps);
        var clipped = sc.showcaseClippedRows();
        if (!clipped.isEmpty()) layoutProblems.add("at GUI scale " + scale + " in '" + name + "' text is cut off: " + (clipped.size() > 3 ? clipped.subList(0, 3) + " (+" + (clipped.size() - 3) + " more)" : clipped));
    }

    private static void shoot(String name) {
        for (int scale : new int[] {2, 3, 4}) {
            job(2, () -> { mc().options.guiScale().set(scale); mc().resizeDisplay(); });
            job(2, () -> {
                // Minecraft clamps the GUI scale to what the window can hold; if the run asked for 4 and got 3 the "scale 4" pictures would be scale 3 again
                int got = (int) mc().getWindow().getGuiScale();
                if (got != scale && failure == null) failure = "GUI scale " + scale + " was requested but the window gives " + got + " (window " + mc().getWindow().getWidth() + "x" + mc().getWindow().getHeight() + ")";
            });
            job(2, () -> checkLayoutAtThisScale(name, scale));
            job(40, () -> grab(name + "_gui" + scale));
        }
    }

    private static void grab(String name) {
        Screenshot.grab(mc().gameDirectory, name + ".png", mc().getMainRenderTarget(), c -> {});
    }

    /** #148: the country selector arrives with a refresh (a second country appearing), after the screen's first layout. The list must still start below it. */
    private static void checkSelectorClearOfList() {
        var sc = screen();
        if (sc == null) { failure = "selector layout: the dashboard is not open"; return; }
        int bottom = sc.showcaseSelectorBottom();
        if (bottom < 0) { failure = "selector layout: the country selector did not appear after two countries were set"; return; }
        int top = sc.showcaseListTop();
        if (top < bottom) failure = "selector layout: the company list starts at y=" + top + ", inside the country selector (bottom edge y=" + bottom + ")";
        else LOG.info("selector layout: selector bottom {} <= list top {}", bottom, top);
    }

    /**
     * #132: drive the real asset selection and refresh path of the open dashboard over every asset in the live snapshot (each kind,
     * assigned and unassigned), then over damaged copies of it: no rectangle, wrong-typed or null fields, a stale selection after a
     * refresh that no longer lists the asset, and a hex the snapshot never had. Any exception is a failure of the whole run.
     */
    private static void sweepAssetSelection() {
        var sc = screen();
        if (sc == null) { failure = "asset selection sweep: the dashboard is not open"; return; }
        int clicks = 0;
        try {
            com.google.gson.JsonObject good = sc.showcaseSnapshot().deepCopy();
            var assets = good.has("map") && good.getAsJsonObject("map").has("assets") ? good.getAsJsonObject("map").getAsJsonArray("assets") : new com.google.gson.JsonArray();
            if (assets.size() == 0) { failure = "asset selection sweep: the snapshot has no map assets to select"; return; }
            clicks += selectAll(sc, good);
            for (String damage : new String[] {"nobox", "strings", "nulls", "noowner"}) {
                com.google.gson.JsonObject bad = good.deepCopy();
                var damaged = new java.util.ArrayList<com.google.gson.JsonElement>();
                bad.getAsJsonObject("map").getAsJsonArray("assets").forEach(damaged::add);
                if (bad.getAsJsonObject("map").has("routes")) bad.getAsJsonObject("map").getAsJsonArray("routes").forEach(damaged::add);
                for (var e : damaged) {
                    var a = e.getAsJsonObject();
                    switch (damage) {
                        case "nobox" -> { for (String k : new String[] {"minX", "minZ", "maxX", "maxZ"}) a.remove(k); }
                        case "strings" -> { for (String k : new String[] {"minX", "minZ", "maxX", "maxZ"}) a.addProperty(k, "x"); }
                        case "nulls" -> { for (String k : new String[] {"minX", "minZ", "maxX", "maxZ", "owner"}) a.add(k, com.google.gson.JsonNull.INSTANCE); }
                        default -> { a.remove("owner"); }
                    }
                }
                com.google.gson.JsonObject reply = new com.google.gson.JsonObject(); reply.add("snapshot", bad);
                sc.update(reply);
                clicks += selectAll(sc, bad);
            }
            // a selection whose asset disappears in the next refresh, then a hex that never existed
            var first = assets.get(0).getAsJsonObject();
            sc.update(wrap(good));
            sc.showcaseClickAsset(first.get("kind").getAsString(), first.get("hex").getAsString()); clicks++;
            com.google.gson.JsonObject gone = good.deepCopy(); gone.getAsJsonObject("map").add("assets", new com.google.gson.JsonArray()); gone.getAsJsonObject("map").add("routes", new com.google.gson.JsonArray());
            sc.update(wrap(gone));
            sc.showcaseClickAsset(first.get("kind").getAsString(), "ffffffffffff"); clicks++;
            sc.showcaseClickAsset("route", "ffffffffffff"); clicks++;
            sc.update(wrap(good));
            LOG.info("asset selection sweep: {} selections, no exception", clicks);
        } catch (Throwable t) {
            failure = "asset selection sweep failed after " + clicks + " selections: " + t;
            LOG.error(failure, t);
        }
    }

    /** Selects every asset and every route listed in the snapshot's map, as a click on the map or the list would. */
    private static int selectAll(DashboardScreen sc, com.google.gson.JsonObject snapshot) {
        int n = 0;
        var map = snapshot.getAsJsonObject("map");
        for (String list : new String[] {"assets", "routes"}) {
            if (!map.has(list)) continue;
            for (var e : map.getAsJsonArray(list)) { var a = e.getAsJsonObject(); sc.showcaseClickAsset(a.get("kind").getAsString(), a.get("hex").getAsString()); n++; }
        }
        return n;
    }

    private static com.google.gson.JsonObject wrap(com.google.gson.JsonObject snapshot) { var r = new com.google.gson.JsonObject(); r.add("snapshot", snapshot); return r; }

    /** #126: a click on a company's triangle only expands or collapses it; a click on the rest of its row only selects it. Real mouse clicks. */
    private static void checkTreeClickSplit() {
        var sc = screen();
        String id = "red-line";
        if (sc == null) { failure = "tree click split: the dashboard is not open"; return; }
        boolean was = sc.showcaseCompanyExpanded(id);
        String sel0 = sc.showcaseSelection();
        if (!sc.showcaseClickCompanyRow(id, true)) { failure = "tree click split: the company row is not clickable"; return; }
        if (sc.showcaseCompanyExpanded(id) == was) { failure = "tree click split: the triangle did not expand or collapse the company"; return; }
        if (!sc.showcaseSelection().equals(sel0)) { failure = "tree click split: the triangle also changed the selection: " + sc.showcaseSelection(); return; }
        sc.showcaseClickCompanyRow(id, true);
        if (sc.showcaseCompanyExpanded(id) != was) { failure = "tree click split: the triangle did not toggle back"; return; }
        sc.showcaseClickCompanyRow(id, false);
        if (!sc.showcaseSelection().equals("operator:" + id)) { failure = "tree click split: clicking the row did not select the company: " + sc.showcaseSelection(); return; }
        if (sc.showcaseCompanyExpanded(id) != was) { failure = "tree click split: clicking the row also expanded or collapsed it"; return; }
        LOG.info("tree click split: ok");
    }

    /** #126: an open Layers menu closes on a click elsewhere on the map, and that click neither starts a pan nor selects anything. */
    private static void checkLayersDismissal() {
        var sc = screen();
        if (sc == null) { failure = "layers dismissal: the dashboard is not open"; return; }
        boolean details = sc.showcaseDetailsShown();
        sc.showcaseMapView(true);
        sc.showcaseLayers(true);
        if (!sc.showcaseLayersOpen()) { failure = "layers dismissal: the menu did not open"; return; }
        String sel = sc.showcaseSelection();
        sc.showcaseClickMapCentre();
        if (sc.showcaseLayersOpen()) { failure = "layers dismissal: a click on the map did not close the menu"; return; }
        if (sc.showcasePanning()) { failure = "layers dismissal: the dismissing click also started a map pan"; return; }
        if (!sc.showcaseSelection().equals(sel)) { failure = "layers dismissal: the dismissing click changed the selection to " + sc.showcaseSelection(); return; }
        sc.showcaseMapView(!details);
        LOG.info("layers dismissal: ok");
    }

    private static int claimWaits;

    /** #WS1: the claim buttons on an unassigned item each name the company they act for (nothing is claimed for a company picked earlier and forgotten), and a real click on one does that. */
    private static void checkClaimNamesItsTarget() {
        var sc = screen();
        if (sc == null) { failure = "claim targets: the dashboard is not open"; return; }
        var labels = sc.showcaseInspectorButtons();
        if (labels.stream().anyMatch(l -> l.equals("Claim") || l.equals("Claim it for:"))) { failure = "claim targets: a claim button does not say who it claims for: " + labels; return; }
        if (labels.stream().noneMatch(l -> l.startsWith("Claim for Blue"))) { failure = "claim targets: no button names Blue Line Rail: " + labels; return; }
        if (labels.stream().noneMatch(l -> l.startsWith("Claim for Red"))) { failure = "claim targets: no button names Red Express: " + labels; return; }
        if (!sc.showcaseClickLastInspectorButton("  With depots")) { failure = "claim targets: a real click on Red Express's 'With depots and stations' did nothing: " + labels; return; }
        if (labels.stream().anyMatch(l -> l.endsWith("..."))) { failure = "claim targets: a button label is cut off with an ellipsis: " + labels; return; }
        LOG.info("claim targets: buttons {} ; clicked the Red Express bulk one", labels);
    }

    /** #176: a station owned by another of the viewer's own companies can be asked for, by name; the request reaches the server, and nothing is granted by it. */
    /** #93: the Unassigned filter and the click hit-test use one rule: with it on, nothing owned can be clicked. */
    private static void checkUnassignedFilterHidesWhatItHides() {
        var sc = screen();
        if (sc == null) { failure = "unassigned filter: the dashboard is not open"; return; }
        int before = sc.showcaseClickableOwnedAssets();
        sc.showcaseUnassignedOnly(true);
        int during = sc.showcaseClickableOwnedAssets();
        sc.showcaseUnassignedOnly(false);
        if (before == 0) failure = "unassigned filter: the showcase world has no clickable owned asset to test with";
        else if (during != 0) failure = "unassigned filter: " + during + " owned assets are still clickable while the filter hides them";
        else LOG.info("unassigned filter: {} owned assets clickable normally, {} with the filter on", before, during);
    }

    private static void checkRequestAccessBetweenOwnCompanies() {
        var sc = screen();
        if (sc == null) { failure = "request access: the dashboard is not open"; return; }
        var labels = sc.showcaseInspectorButtons();
        if (labels.stream().noneMatch(l -> l.startsWith("Request access for Blue"))) { failure = "request access: Beta Terminal belongs to Red Express and the viewer also manages Blue Line Rail, but no button asks for it on Blue Line's behalf: " + labels; return; }
        if (!labels.contains("30 days")) { failure = "request access: the length of the request is not offered (expected a For: 30 days button): " + labels; return; }
        if (labels.stream().anyMatch(l -> l.startsWith("Request access for Red"))) { failure = "request access: a company is offered access to its own station: " + labels; return; }
        if (!sc.showcaseClickInspectorButton("Request access for Blue")) { failure = "request access: a real click on the request button did nothing: " + labels; return; }
        accessWaits = 0;
    }

    private static int accessWaits;

    /** #176: once Blue Line has asked, the station shows that it is waiting, and no longer offers the same request again. */
    private static void checkPendingAccessIsShownNotOffered() {
        var sc = screen();
        if (sc == null) { failure = "pending access: the dashboard is not open"; return; }
        boolean waiting = sc.showcaseInspectorTexts().stream().anyMatch(t -> t.contains("Waiting for an answer"));
        boolean offered = sc.showcaseInspectorButtons().stream().anyMatch(t -> t.startsWith("Request access for Blue"));
        if (!waiting) failure = "pending access: the station does not say Blue Line is waiting: " + sc.showcaseInspectorTexts();
        else if (offered) failure = "pending access: the request is still offered after it was made";
        else LOG.info("pending access shown: {}", sc.showcaseInspectorTexts());
    }

    /** #95: Unassign is destructive, so a real click must open a confirmation, not act. */
    private static void pressUnassignAndOpenTheConfirmation() {
        var sc = screen();
        if (sc == null) { failure = "unassign confirmation: the dashboard is not open"; return; }
        if (!sc.showcaseClickInspectorButton("Unassign")) failure = "unassign confirmation: no Unassign button on the selected station: " + sc.showcaseInspectorButtons();
    }

    private static boolean announceWas, announceWasRead;
    private static void pressTheAnnouncementSwitch() {
        if (failure != null) return;
        if (!announceWasRead) { announceWas = io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.PUBLIC_ANNOUNCEMENTS.get(); announceWasRead = true; }
        var sc = screen();
        if (sc == null || !sc.showcaseClickListButton("Public announcements")) failure = "announcements: the server administrator's list has no 'Public announcements' switch";
    }
    private static boolean announcementSwitchFlipped() { return failure != null || io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.PUBLIC_ANNOUNCEMENTS.get() != announceWas; }
    private static boolean announcementSwitchRestored() { return failure != null || io.github.alexpitcher.railwaylink.mtr.NoticeDelivery.PUBLIC_ANNOUNCEMENTS.get() == announceWas; }

    private static void answerNoToTheConfirmation() {
        if (failure != null) return;
        var s = mc().screen;
        if (!(s instanceof net.minecraft.client.gui.screens.ConfirmScreen)) { failure = "unassign confirmation: clicking Unassign did not open a confirmation (screen is " + (s == null ? "none" : s.getClass().getSimpleName()) + ")"; return; }
        for (var w : s.children()) if (w instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().equals("No")) { b.onPress(); break; }
        if (mc().screen instanceof net.minecraft.client.gui.screens.ConfirmScreen) failure = "unassign confirmation: answering No did not leave the confirmation";
        else if (screen() == null || screen().showcaseInspectorButtons().stream().noneMatch(l -> l.equals("Unassign"))) failure = "unassign confirmation: after No the station is no longer assigned";
        else LOG.info("unassign confirmation: opened, answered No, station still assigned");
    }

    private static int foundWaits;
    /** #126: founding a company through the form needs only a name; the id is worked out from it. */
    private static boolean foundedWithoutTypingAnId() {
        if (io.github.alexpitcher.railwaylink.ServerState.operators().get("harness-rail").isPresent()) { LOG.info("company form: 'Harness Rail' founded with the generated id harness-rail"); return true; }
        if (++foundWaits > 100) { failure = "company form: pressing Create with only a name did not found the company (expected id harness-rail); the dashboard said: '" + (screen() == null ? "(not open)" : screen().showcaseMessage()) + "'"; return true; }
        return false;
    }

    private static void pressLinkToAnotherStation() {
        if (failure != null) return;
        var sc = screen();
        if (sc == null || !sc.showcaseClickInspectorButton("Link to another")) failure = "walking link: no 'Link to another station' button on the selected station: " + (sc == null ? "(no dashboard)" : sc.showcaseInspectorButtons());
    }

    private static int linkWaits;
    private static boolean walkingLinkExists() {
        if (failure != null) return true;
        if (io.github.alexpitcher.railwaylink.ServerState.operators().interchanges().size() == 1) { LOG.info("walking link: made by selecting the other station after pressing 'Link to another station'"); return true; }
        if (++linkWaits > 200) { failure = "walking link: selecting the other station did not create the link"; return true; }
        return false;
    }

    private static void pressRemoveOnTheLink() {
        if (failure != null) return;
        var sc = screen();
        if (sc == null || !sc.showcaseClickInspectorButton("Remove")) failure = "walking link: the station does not offer to remove its link: " + (sc == null ? "(no dashboard)" : sc.showcaseInspectorButtons());
    }

    private static int unlinkWaits;
    private static boolean walkingLinkIsGone() {
        if (failure != null) return true;
        if (io.github.alexpitcher.railwaylink.ServerState.operators().interchanges().isEmpty()) { LOG.info("walking link: removed with the Remove button"); return true; }
        if (++unlinkWaits > 200) { failure = "walking link: Remove did not remove it"; return true; }
        return false;
    }

    private static boolean accessRequestedByBlueLine() {
        if (failure != null) return true;
        var reg = io.github.alexpitcher.railwaylink.ServerState.operators();   // its methods are synchronized, so this is safe from the render thread
        boolean found = reg.requests().stream().anyMatch(q -> q.requester().equals("blue-line") && q.owner().equals("red-line"));
        if (found) {
            if (reg.agreements().stream().anyMatch(x -> x.grantee().equals("blue-line"))) failure = "request access: asking granted access by itself";
            return true;
        }
        if (++accessWaits > 400) { failure = "request access: the server never recorded Blue Line Rail's request to Red Express"; return true; }
        return false;
    }

    private static int claimConfirmWaits;
    /** #95: a bulk claim first shows what it would take and skip, and does nothing until the player answers Yes. */
    private static boolean claimConfirmationIsOpen() {
        if (failure != null) return true;
        if (mc().screen instanceof net.minecraft.client.gui.screens.ConfirmScreen) return true;
        if (++claimConfirmWaits > 200) { failure = "claim preview: pressing 'With depots and stations' did not open a confirmation"; return true; }
        return false;
    }

    private static void answerYesToTheClaimConfirmation() {
        if (failure != null) return;
        if (!(mc().screen instanceof net.minecraft.client.gui.screens.ConfirmScreen cs)) { failure = "claim preview: the confirmation is gone before it was answered"; return; }
        var map = screen() == null ? null : cs.children();
        for (var w : cs.children()) if (w instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().equals("Yes")) { b.onPress(); LOG.info("claim preview: confirmation shown, answered Yes"); return; }
        failure = "claim preview: the confirmation has no Yes button";
    }

    private static boolean routeClaimedByRedExpress() {
        var sc = screen();
        if (failure != null || sc == null) return true;
        var map = sc.showcaseLiveSnapshot().has("map") ? sc.showcaseLiveSnapshot().getAsJsonObject("map") : null;
        if (map != null && map.has("routes")) for (var e : map.getAsJsonArray("routes")) {
            var r = e.getAsJsonObject();
            if (r.has("hex") && r.get("hex").getAsString().equals(fixture.betaRoute.getHexId()) && r.has("owner") && r.get("owner").getAsString().equals("red-line")) return true;
        }
        if (++claimWaits > 400) { failure = "claim targets: the server did not show Red Express as the route's owner after the click"; return true; }
        return false;
    }

    /** #126: the country selector is a real dropdown: it lists every scope, a click on an entry picks it and closes the menu, Escape closes it. */
    private static void checkCountryMenu() {
        var sc = screen();
        if (sc == null) { failure = "country menu: the dashboard is not open"; return; }
        if (!sc.showcaseCountryMenuOpen()) { failure = "country menu: it did not open"; return; }
        int items = sc.showcaseCountryMenuItems();
        if (items < 3) { failure = "country menu: expected All, My companies and the countries, saw " + items + " entries"; return; }
        String before = sc.showcaseCountryScope();
        if (!sc.showcaseClickCountryItem(1)) { failure = "country menu: the second entry is not clickable"; return; }
        if (sc.showcaseCountryMenuOpen()) { failure = "country menu: picking an entry did not close the menu"; return; }
        if (sc.showcaseCountryScope().equals(before)) { failure = "country menu: picking an entry did not change the scope (still '" + before + "')"; return; }
        sc.showcaseCountryMenu(true);
        if (!sc.showcaseEscape() || sc.showcaseCountryMenuOpen()) { failure = "country menu: Escape did not close it"; return; }
        sc.showcaseCountry("");
        LOG.info("country menu: ok ({} entries)", items);
    }

    /** #126: the company form's country choice is a dropdown: it lists the countries, a real click on one picks it, Escape closes the list without picking. */
    private static void checkCompanyFormDropdown() {
        var f = io.github.alexpitcher.railwaylink.client.DashboardScreen.FormProbe.of(mc().screen);
        if (f == null) { failure = "company form dropdown: the company form is not open"; return; }
        if (!f.hasBox()) { failure = "company form dropdown: there is no country choice although BorderLink countries exist"; return; }
        if (!f.open()) { failure = "company form dropdown: it did not open"; return; }
        int n = f.size(), before = f.choice();
        if (n < 2) { failure = "company form dropdown: expected several countries, saw " + n; return; }
        int pick = before == 0 ? 1 : 0;
        if (!f.click(pick)) { failure = "company form dropdown: entry " + pick + " is not clickable"; return; }
        if (f.open()) { failure = "company form dropdown: picking an entry did not close the list"; return; }
        if (f.choice() != pick) { failure = "company form dropdown: picked entry " + pick + " but the choice is " + f.choice(); return; }
        f.toggle();
        if (!f.escape() || f.open()) { failure = "company form dropdown: Escape did not close the list"; return; }
        if (f.choice() != pick) { failure = "company form dropdown: Escape changed the choice"; return; }
        LOG.info("company form dropdown: ok ({} countries)", n);
    }

    private static int replyWaits;

    /** Workstream 3: an action reply must say what it was about when the player has selected something else by the time it arrives. */
    private static void sendActionThenChangeSelection() {
        var sc = screen();
        if (sc == null) { failure = "reply anchoring: the dashboard is not open"; return; }
        var q = new com.google.gson.JsonObject();
        q.addProperty("type", "asset_assign");
        q.addProperty("operator", "no-such-company");   // the server refuses this with a plain message, which is all this check needs
        q.addProperty("kind", "route");
        q.addProperty("hex", fixture.betaRoute.getHexId());
        sc.showcaseSelect("route", fixture.betaRoute.getHexId());
        sc.showcaseSendTagged(q);
        sc.showcaseSelect("operator", "blue-line");   // the player moves on before the reply comes back
    }

    private static boolean replyArrived() {
        var sc = screen();
        if (failure != null || sc == null) return true;
        if (!sc.showcaseMessage().isEmpty()) return true;
        if (++replyWaits > 400) { failure = "reply anchoring: no reply to the action arrived"; return true; }
        return false;
    }

    private static void checkReplyAnchoredToItsTarget() {
        var sc = screen();
        if (failure != null || sc == null) return;
        String msg = sc.showcaseMessage();
        if (!msg.endsWith(": No such operator.")) { failure = "reply anchoring: a reply about the route, arriving while another item was selected, did not name the route: '" + msg + "'"; return; }
        LOG.info("reply anchoring: '{}'", msg);
        sc.showcaseClearMessage();   // that error was staged on purpose; the screenshots after it should show an honest footer
    }

    /**
     * #160: below 520 logical pixels the inspector replaces the map in the same space. The hidden map must not start a pan, select an asset or zoom when the
     * pointer is over the inspector. Real mouse events at the spot where the map would be.
     */
    private static void checkHiddenMapTakesNoInput() {
        var sc = screen();
        if (sc == null) { failure = "hidden map input: the dashboard is not open"; return; }
        if (sc.showcaseWide()) { failure = "hidden map input: GUI scale 4 did not give a narrow layout, so the check could not run"; return; }
        boolean details = sc.showcaseDetailsShown();
        sc.showcaseMapView(false);
        if (sc.showcaseMapShown()) { failure = "hidden map input: the map is still shown with the details open"; return; }
        String sel = sc.showcaseSelection();
        double scale = sc.showcaseMapScale();
        sc.showcaseClickMapCentre();
        if (sc.showcasePanning()) { failure = "hidden map input: a click on the inspector started a pan of the hidden map"; return; }
        sc.showcaseReleaseMapCentre();
        if (!sc.showcaseSelection().equals(sel)) { failure = "hidden map input: a click on the inspector selected an asset on the hidden map: " + sel + " -> " + sc.showcaseSelection(); return; }
        sc.showcaseScrollAtMapCentre(1);
        if (sc.showcaseMapScale() != scale) { failure = "hidden map input: scrolling over the inspector zoomed the hidden map (" + scale + " -> " + sc.showcaseMapScale() + ")"; return; }
        sc.showcaseMapView(!details);
        LOG.info("hidden map input: ok");
    }

    /**
     * #92: a network far bigger than the two-company fixture. SYNTHETIC: the snapshot is the live one with its first company cloned into 14 companies of 8
     * stations, 5 routes and 3 depots each, so this proves layout and state handling (rows, scrolling, search, state kept across a refresh), not a real MTR network.
     */
    private static com.google.gson.JsonObject syntheticLarge(com.google.gson.JsonObject live) {
        var snap = live.deepCopy();
        var ops = snap.getAsJsonArray("operators");
        var template = ops.get(0).getAsJsonObject();
        var out = new com.google.gson.JsonArray();
        for (int c = 0; c < 14; c++) {
            var o = template.deepCopy();
            o.addProperty("id", "syn" + c); o.addProperty("name", "Synthetic Co " + c); o.addProperty("colour", 0x303030 + c * 0x0B1722 & 0xFFFFFF);
            for (var kind : new String[][] {{"stations", "8", "Station"}, {"routes", "5", "Route"}, {"depots", "3", "Depot"}}) {
                var arr = new com.google.gson.JsonArray();
                var proto = o.getAsJsonArray(kind[0]).size() > 0 ? o.getAsJsonArray(kind[0]).get(0).getAsJsonObject() : null;
                if (proto == null) { o.add(kind[0], arr); continue; }
                for (int i = 0; i < Integer.parseInt(kind[1]); i++) {
                    var e = proto.deepCopy();
                    e.addProperty("hex", kind[2].toLowerCase().charAt(0) + "syn" + c + "x" + i);
                    e.addProperty("name", kind[2] + " " + c + "-" + i);
                    arr.add(e);
                }
                o.add(kind[0], arr);
            }
            out.add(o);
        }
        snap.add("operators", out);
        return snap;
    }

    private static com.google.gson.JsonObject snapReply(com.google.gson.JsonObject snapshot) { var r = new com.google.gson.JsonObject(); r.add("snapshot", snapshot); return r; }

    private static com.google.gson.JsonObject LIVE;

    private static void checkLargeNetwork() {
        var sc = screen();
        if (sc == null) { failure = "large network: the dashboard is not open"; return; }
        try {
            var live = LIVE != null ? LIVE : sc.showcaseLiveSnapshot().deepCopy();
            if (!live.has("operators") || live.getAsJsonArray("operators").size() == 0) { failure = "large network: no company to clone"; return; }
            sc.showcaseUpdate(snapReply(syntheticLarge(live)));
            sc.showcaseExpandAll();
            int rows = sc.showcaseListRows().size();
            if (rows < 150) { failure = "large network: expected a long tree, got " + rows + " rows"; return; }
            if (sc.showcaseListScrollMax() <= 0) { failure = "large network: " + rows + " rows but nothing to scroll"; return; }
            if (sc.showcaseListScroll(Integer.MAX_VALUE) != sc.showcaseListScrollMax()) { failure = "large network: scroll is not clamped to the end of the list"; return; }
            sc.showcaseListScroll(0);
            // search keeps the hierarchy around the hit and hides everything else
            sc.showcaseSearch("Station 7-3");
            var hit = sc.showcaseListRows();
            if (hit.stream().noneMatch(t -> t.contains("Station 7-3"))) { failure = "large network: search did not find Station 7-3: " + hit; return; }
            if (hit.stream().noneMatch(t -> t.contains("Synthetic Co 7"))) { failure = "large network: the hit lost its company: " + hit; return; }
            if (hit.stream().anyMatch(t -> t.contains("Station 3-1") || t.contains("Synthetic Co 2"))) { failure = "large network: search left unrelated rows: " + hit; return; }
            if (hit.size() > 12) { failure = "large network: a one-station search shows " + hit.size() + " rows"; return; }
            // a server refresh keeps the search, the expansion and the selection
            sc.showcaseSelect("station", "ssyn7x3");
            String sel = sc.showcaseSelection();
            boolean exp = sc.showcaseCompanyExpanded("syn7");
            var rowsBefore = sc.showcaseListRows();
            sc.showcaseUpdate(snapReply(syntheticLarge(live)));
            if (!sc.showcaseSearchText().equals("Station 7-3")) { failure = "large network: a refresh cleared the search: '" + sc.showcaseSearchText() + "'"; return; }
            if (!sc.showcaseSelection().equals(sel)) { failure = "large network: a refresh changed the selection to " + sc.showcaseSelection(); return; }
            if (sc.showcaseCompanyExpanded("syn7") != exp) { failure = "large network: a refresh changed a company's expansion"; return; }
            var rowsAfter = sc.showcaseListRows();
            if (!rowsAfter.equals(rowsBefore)) { failure = "large network: a refresh changed the filtered list. before=" + rowsBefore + " after=" + rowsAfter; return; }
            LOG.info("large network: {} rows, search and refresh ok", rows);
        } catch (Throwable t) {
            failure = "large network failed: " + t;
            LOG.error(failure, t);
        }
    }

    /** Workstream 4: on an empty world the first-run guidance is one checklist. "Found a company" is a step once, not a step and a sentence and a card. */
    private static void checkFirstRunSaysItOnce() {
        var sc = screen();
        if (sc == null) { failure = "first run: the dashboard is not open"; return; }
        int n = sc.showcaseGuidanceCount("found a company");
        if (n != 1) { failure = "first run: the panes say 'found a company' " + n + " times in words; the checklist step should be the only one"; return; }
        var cut = sc.showcaseClippedRows();
        if (!cut.isEmpty()) { failure = "first run: these rows are cut off with an ellipsis: " + cut; return; }
        LOG.info("first run: guidance appears once");
    }

    private static int lineCountAll;

    /** Workstream 2: a departure offers only the actions that can apply to its state. */
    private static void checkDepartureActionsMatchState() {
        var sc = screen();
        if (sc == null) { failure = "departure actions: the dashboard is not open"; return; }
        var rows = sc.showcaseDepartureActions();
        if (rows.isEmpty()) { failure = "departure actions: no departure rows were found to check"; return; }
        for (String row : rows) {
            String state = row.substring(0, row.indexOf(':')), buttons = row.substring(row.indexOf(':') + 2);
            boolean ok = switch (state) {
                case "scheduled" -> buttons.equals("Hold, Cancel");
                case "cancelled", "cancel requested" -> buttons.equals("Reinstate");
                default -> (state.equals("held") || state.equals("hold requested") || state.equals("release requested")) && buttons.equals("Release, Cancel");
            };
            if (!ok) { failure = "departure actions: a '" + state + "' departure offers '" + buttons + "'; all rows: " + rows; return; }
        }
        LOG.info("departure actions: {} rows match their state", rows.size());
    }

    private static boolean adminViewWas;

    /** #174: another member's row offers a role change and Remove, the viewer's own row only Leave. */
    private static void checkStaffRowsOfferTheRightActions() {
        var sc = screen();
        if (sc == null) { failure = "staff rows: the dashboard is not open"; return; }
        for (String row : sc.showcaseStaffRows()) {
            String buttons = row.substring(row.indexOf('|') + 2);
            if (row.contains("(you)")) { if (!buttons.equals("Leave")) failure = "staff rows: the viewer's own row offers '" + buttons + "', expected Leave only: " + row; }
            else if (!buttons.isEmpty() && !(buttons.startsWith("Make ") && buttons.endsWith(", Remove"))) failure = "staff rows: another member's row offers '" + buttons + "': " + row;
        }
        LOG.info("staff rows: {}", sc.showcaseStaffRows());
    }

    /**
     * Every installed train family, drawn one by one. Nothing stops the run: each family gets a line in sweep.tsv (roles,
     * cars, length, share of the view the train covers, load time, memory, error) and a picture.
     */
    private static void sweepSteps() {
        // A heavy train can take longer to draw than several ticks; a listed re-check waits long enough for fresh frames.
        int settle = System.getProperty("railwaylink.showcase.sweepList") == null ? 3 : 25;
        job(2, () -> {
            mc().setScreen(new StudioScreen(null, fixture.alphaSiding, () -> {}));
            var s = studio();
            int count = s.familyNames().size();
            LOG.info("sweep: {} train families", count);
            sweepLine("index\tfamily\troles\tcars\tlength\twidth\tcovers\tload_ms\theap_mb\terror", false);
            if (System.getProperty("railwaylink.showcase.sweepList") != null) {
                expirySteps(sweepIndices(count));
                finish();
                return;
            }
            for (int i : sweepIndices(count)) {
                final int at = i;
                job(1, () -> {
                    LOG.info("sweep: {} of {}", at + 1, count);
                    long from = System.currentTimeMillis();
                    studio().selectIndex(at);
                    sweepStarted = from;
                });
                // The stage for a new train is only built when it is first drawn, so hide the train after that.
                job(settle, () -> studio().holdStill(false));
                job(settle, () -> {
                    sweepLoad = System.currentTimeMillis() - sweepStarted;
                    emptyStage = Screenshot.takeScreenshot(mc().getMainRenderTarget());
                    studio().holdStill(true);
                });
                job(settle, () -> sweepRecord(at));
            }
            finish();
        });
    }

    private static long sweepMark;

    /** Live GPU objects, to show what is freed when MTR lets go of models it has not drawn for a minute (#230). */
    private static void logGpu(String label) {
        int buffers = 0, arrays = 0, textures = 0;
        for (int id = 1; id < 600_000; id++) {
            if (org.lwjgl.opengl.GL15.glIsBuffer(id)) buffers++;
            if (org.lwjgl.opengl.GL30.glIsVertexArray(id)) arrays++;
            if (org.lwjgl.opengl.GL11.glIsTexture(id)) textures++;
        }
        LOG.info("sweep: gpu {}: buffers={} vertexArrays={} textures={}", label, buffers, arrays, textures);
    }

    private static void expirySteps(int[] shown) {
        job(20, () -> { logGpu("before any train was chosen"); });
        for (int from = 0; from < shown.length; from += 120) {
            int to = Math.min(shown.length, from + 120);
            for (int n = from; n < to; n++) {
                final int at = shown[n];
                job(6, () -> studio().selectIndex(at));
            }
            final int loaded = to;
            job(20, () -> {
                logGpu("after loading " + loaded + " trains");
                // A screen with no train on it, so nothing keeps a model in use.
                mc().setScreen(null);
                sweepMark = System.currentTimeMillis();
            });
            until(20, () -> System.currentTimeMillis() - sweepMark > 90_000);
            job(20, () -> {
                logGpu("90 s after " + loaded + " trains");
                mc().setScreen(new StudioScreen(null, fixture.alphaSiding, () -> {}));
            });
        }
        // The first trains again, after their models were dropped: they must still draw.
        for (int n = 0; n < Math.min(5, shown.length); n++) {
            final int at = shown[n];
            job(25, () -> studio().selectIndex(at));
            job(25, () -> studio().holdStill(false));
            job(25, () -> {
                emptyStage = Screenshot.takeScreenshot(mc().getMainRenderTarget());
                studio().holdStill(true);
            });
            job(25, () -> sweepRecord(at));
        }
    }

    private static long sweepStarted, sweepLoad;

    /** All families, or the ones listed (one index per line) in the file named by railwaylink.showcase.sweepList. */
    private static int[] sweepIndices(int count) {
        String list = System.getProperty("railwaylink.showcase.sweepList");
        if (list == null) return java.util.stream.IntStream.range(0, count).toArray();
        try {
            return java.nio.file.Files.readAllLines(java.nio.file.Path.of(list)).stream().map(String::trim)
                    .filter(line -> !line.isEmpty()).mapToInt(Integer::parseInt).filter(i -> i < count).toArray();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static void sweepRecord(int at) {
        var s = studio();
        try (var image = Screenshot.takeScreenshot(mc().getMainRenderTarget()); var before = emptyStage) {
            int changed = 0, total = 0;
            for (int y = image.getHeight() / 5; y < image.getHeight() * 4 / 5; y += 2) {
                for (int x = 0; x < image.getWidth(); x += 2) {
                    total++;
                    if (differs(image.getPixelRGBA(x, y), before.getPixelRGBA(x, y))) changed++;
                }
            }
            emptyStage = null;
            var runtime = Runtime.getRuntime();
            sweepLine(at + "\t" + s.describe() + "\t" + changed * 1000 / Math.max(1, total) + "\t" + sweepLoad + "\t"
                    + (runtime.totalMemory() - runtime.freeMemory()) / 1048576 + "\t" + s.renderError().replace('\n', ' '), true);
            image.writeToFile(mc().gameDirectory.toPath().resolve(String.format("screenshots/sweep_%04d.png", at)));
        } catch (java.io.IOException e) {
            LOG.warn("sweep: could not keep picture {}", at, e);
        }
    }

    private static void sweepLine(String line, boolean append) {
        try {
            var file = mc().gameDirectory.toPath().resolve("screenshots/sweep.tsv");
            java.nio.file.Files.createDirectories(file.getParent());
            if (append) java.nio.file.Files.writeString(file, line + "\n", java.nio.file.StandardOpenOption.APPEND);
            else java.nio.file.Files.writeString(file, line + "\n");
        } catch (java.io.IOException e) { LOG.warn("sweep: could not write the report", e); }
    }

    private static void script() {
        if ("sweep".equals(System.getProperty("railwaylink.showcase.only"))) {
            job(60, () -> { mc().options.pauseOnLostFocus = false; server(() -> TwoOperatorFixture.build(stage(), f -> fixture = f)); });
            until(20, () -> fixture != null || failure != null);
            job(100, () -> {});
            sweepSteps();
            return;
        }
        if ("studio".equals(System.getProperty("railwaylink.showcase.only"))) {
            // Short loop for Studio work: build the railway, then only the Studio steps.
            job(60, () -> { mc().options.pauseOnLostFocus = false; server(() -> TwoOperatorFixture.build(stage(), f -> fixture = f)); });
            until(20, () -> fixture != null || failure != null);
            job(100, () -> {});
            studioSteps();
            finish();
            return;
        }
        job(60, () -> {
            server(() -> { ADMIN = mc().getSingleplayerServer().getPlayerList().getPlayers().get(0).blockPosition().relative(net.minecraft.core.Direction.EAST, 2); level().setBlockAndUpdate(ADMIN, Content.RAILWAY_ADMIN.get().defaultBlockState()); });
            mc().options.pauseOnLostFocus = false;
        });
        until(10, () -> {
            if (screen() != null) return true;
            if (!openPending) { openPending = true; server(() -> { openErr = DashboardNet.open(mc().getSingleplayerServer().getPlayerList().getPlayers().get(0), ADMIN); openPending = false; if (openErr != null && ++openTries > 40) failure = "open refused: " + openErr; }); }
            return false;
        });
        until(10, () -> screen() != null);
        job(60, () -> {});
        job(2, ShowcaseHarness::checkFirstRunSaysItOnce);
        shoot("01_first_run_empty_world");
        job(5, () -> server(() -> TwoOperatorFixture.build(stage(), f -> fixture = f)));
        until(20, () -> fixture != null || failure != null);
        job(100, () -> {});
        shoot("02_network_unassigned");
        job(5, () -> act("{\"type\":\"operator_create\",\"id\":\"blue-line\",\"name\":\"Blue Line Rail\",\"colour\":" + 0x4FA3FF + "}"));
        job(2, () -> act("{\"type\":\"operator_create\",\"id\":\"red-line\",\"name\":\"Red Express\",\"colour\":" + 0xE5484D + "}"));
        job(60, () -> {});
        shoot("03_companies_created");
        // Without BorderLink there are no countries: no selector is drawn, even for a server admin with Admin view on (who used to get "Country: All")
        job(2, () -> { var sc = screen(); if (sc != null) adminViewWas = sc.showcaseAdminView(true); });
        job(40, () -> {});
        job(2, () -> {
            var sc = screen();
            if (sc == null) { failure = "country selector: the dashboard is not open"; return; }
            if (sc.showcaseCountrySelectorShown()) failure = "country selector: shown with BorderLink absent (Admin view on)";
            else if (!sc.showcaseCountryScope().isEmpty()) failure = "country selector: a country scope is active with BorderLink absent: " + sc.showcaseCountryScope();
        });
        shoot("03b_no_country_selector_without_borderlink");
        job(2, () -> { var sc = screen(); if (sc != null) sc.showcaseAdminView(adminViewWas); });
        job(40, () -> {});
        job(2, () -> server(() -> {
            var reg = io.github.alexpitcher.railwaylink.ServerState.operators();
            String dim = fixture.sim.dimension;
            var alpha = fixture.sim.depots.stream().filter(d -> d.getName().equals(fixture.alphaDepot)).findFirst().orElseThrow();
            var beta = fixture.sim.depots.stream().filter(d -> d.getName().equals(fixture.betaDepot)).findFirst().orElseThrow();
            for (var s : fixture.sim.stations) reg.assign("showcase", s.getName().equals(fixture.stationA) ? "blue-line" : "red-line", new AssetRef(AssetRef.Kind.STATION, dim, s.getId()), 0);
            reg.assign("showcase", "blue-line", new AssetRef(AssetRef.Kind.DEPOT, dim, alpha.getId()), 0);
            reg.assign("showcase", "red-line", new AssetRef(AssetRef.Kind.DEPOT, dim, beta.getId()), 0);
            reg.assign("showcase", "blue-line", new AssetRef(AssetRef.Kind.ROUTE, dim, fixture.alphaRoute.getId()), 0);
        }));
        job(60, () -> screen().showcaseSelect("operator", "blue-line"));
        job(20, () -> {});
        shoot("04_company_inspector_map");
        job(2, () -> {
            var alpha = fixture.sim.depots.stream().filter(d -> d.getName().equals(fixture.alphaDepot)).findFirst().orElseThrow();
            screen().showcaseSelect("depot", alpha.getHexId());
        });
        job(20, () -> {});
        job(2, ShowcaseHarness::checkDepartureActionsMatchState);
        shoot("05_depot_services");
        job(2, () -> {
            var beta = fixture.sim.stations.stream().filter(s -> s.getName().equals(fixture.stationB)).findFirst().orElseThrow();
            screen().showcaseSelect("station", beta.getHexId());
        });
        job(20, () -> {});
        job(2, ShowcaseHarness::checkUnassignedFilterHidesWhatItHides);
        job(2, ShowcaseHarness::checkRequestAccessBetweenOwnCompanies);
        until(10, ShowcaseHarness::accessRequestedByBlueLine);
        job(40, () -> {});
        job(2, ShowcaseHarness::checkPendingAccessIsShownNotOffered);
        shoot("06_station_inspector");
        job(2, ShowcaseHarness::pressTheAnnouncementSwitch);
        until(10, ShowcaseHarness::announcementSwitchFlipped);
        job(60, () -> {});   // the refresh that carries the new state back to the screen
        job(2, ShowcaseHarness::pressTheAnnouncementSwitch);
        until(10, ShowcaseHarness::announcementSwitchRestored);
        job(2, ShowcaseHarness::pressUnassignAndOpenTheConfirmation);
        job(15, ShowcaseHarness::answerNoToTheConfirmation);
        job(2, ShowcaseHarness::pressLinkToAnotherStation);
        job(10, () -> {});
        job(2, () -> screen().showcasePick("station", fixture.sim.stations.stream().filter(x -> x.getName().equals(fixture.stationA)).findFirst().orElseThrow().getHexId()));
        until(10, ShowcaseHarness::walkingLinkExists);
        job(60, () -> {});
        shoot("06a_station_connections");
        job(2, ShowcaseHarness::pressRemoveOnTheLink);
        until(10, ShowcaseHarness::walkingLinkIsGone);
        job(2, () -> { screen().showcaseSelect("operator", "red-line"); screen().showcaseSelect("route", fixture.betaRoute.getHexId()); });
        job(20, () -> {});
        shoot("06b_unassigned_route_inspector");
        job(2, ShowcaseHarness::checkClaimNamesItsTarget);
        until(10, ShowcaseHarness::claimConfirmationIsOpen);
        job(2, ShowcaseHarness::answerYesToTheClaimConfirmation);
        until(10, ShowcaseHarness::routeClaimedByRedExpress);
        job(40, () -> {});
        shoot("06c_route_assigned");
        job(2, ShowcaseHarness::sendActionThenChangeSelection);
        until(10, ShowcaseHarness::replyArrived);
        job(2, ShowcaseHarness::checkReplyAnchoredToItsTarget);
        job(2, ShowcaseHarness::sweepAssetSelection);
        job(10, () -> {});
        job(2, () -> { screen().showcaseMapView(true); screen().showcaseLayers(true); });
        job(20, () -> {});
        shoot("06d_layers_menu");
        job(2, () -> { screen().showcaseMapView(false); screen().showcaseClear(); });
        job(20, () -> {});
        shoot("06e_network_overview");
        job(2, () -> screen().showcaseLayers(false));
        job(2, () -> screen().showcaseOpenCompanyForm());
        job(20, () -> {});
        shoot("07_company_form");
        job(2, () -> mc().screen.onClose());
        job(2, () -> server(() -> {
            io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.directory(new io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.Directory() {
                public boolean available() { return true; }
                public java.util.List<io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.Country> all(net.minecraft.server.MinecraftServer s) { return java.util.List.of(new io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.Country("uk", "United Kingdom", 0x2255AA), new io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.Country("fr", "France", 0xAA2255)); }
                public java.util.Set<String> administeredBy(net.minecraft.server.level.ServerPlayer p) { return java.util.Set.of("uk", "fr"); }
                @Override public java.util.List<io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.Border> borders(net.minecraft.server.MinecraftServer s, String dim, int limit) { return java.util.List.of(new io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.Border("uk", -150, -150, 140, 150), new io.github.alexpitcher.railwaylink.compat.BorderLinkCountries.Border("fr", 141, -150, 700, 150)); }
            });
            var reg = io.github.alexpitcher.railwaylink.ServerState.operators();
            reg.setCountry("showcase", "blue-line", "uk", 0); reg.setCountry("showcase", "red-line", "fr", 0);
        }));
        job(120, () -> {});
        job(2, ShowcaseHarness::checkSelectorClearOfList);
        shoot("08_country_selector");
        job(2, () -> screen().showcaseCountryMenu(true));
        job(20, () -> {});
        shoot("08a_country_menu");
        job(2, ShowcaseHarness::checkCountryMenu);
        job(10, () -> {});
        job(2, () -> screen().showcaseOpenCompanyForm());
        job(10, () -> {});
        job(2, () -> { var f = io.github.alexpitcher.railwaylink.client.DashboardScreen.FormProbe.of(mc().screen); if (f != null && f.hasBox()) f.toggle(); });
        job(20, () -> {});
        shoot("08a2_company_form_country_dropdown");
        job(2, ShowcaseHarness::checkCompanyFormDropdown);
        job(10, () -> {});
        job(2, () -> mc().screen.onClose());
        job(2, () -> screen().showcaseOpenCompanyForm());
        job(10, () -> {});
        job(2, () -> { var f = io.github.alexpitcher.railwaylink.client.DashboardScreen.FormProbe.of(mc().screen); if (f.hasBox()) f.toggle(); });   // with BorderLink a company is founded in a country, so a player picks one
        job(4, () -> { var f = io.github.alexpitcher.railwaylink.client.DashboardScreen.FormProbe.of(mc().screen); if (f.hasBox() && !f.click(1)) failure = "company form: could not pick a country"; });
        job(2, () -> io.github.alexpitcher.railwaylink.client.DashboardScreen.FormProbe.of(mc().screen).found("Harness Rail"));
        until(10, ShowcaseHarness::foundedWithoutTypingAnId);
        job(2, () -> { io.github.alexpitcher.railwaylink.ServerState.operators().delete("showcase", "harness-rail", System.currentTimeMillis()); });   // leave the world as it was
        job(2, () -> screen().showcaseExpandAll());
        job(20, () -> {});
        shoot("08b_tree_expanded");
        job(2, ShowcaseHarness::checkTreeClickSplit);
        job(10, () -> {});
        job(2, ShowcaseHarness::checkLayersDismissal);
        job(2, () -> { mc().options.guiScale().set(4); mc().resizeDisplay(); });
        job(40, () -> {});
        job(2, ShowcaseHarness::checkHiddenMapTakesNoInput);
        job(10, () -> {});
        job(10, () -> {});
        job(2, () -> { var sc = screen(); if (sc != null) { LIVE = sc.showcaseLiveSnapshot().deepCopy(); sc.showcaseFreeze(true); sc.showcaseUpdate(snapReply(syntheticLarge(LIVE))); sc.showcaseExpandAll(); } });
        job(20, () -> {});
        shoot("08e_large_network_synthetic");
        job(2, () -> { var sc = screen(); if (sc != null) sc.showcaseSearch("Station 7-3"); });
        job(20, () -> {});
        shoot("08f_large_network_search_synthetic");
        job(2, () -> { var sc = screen(); if (sc != null) sc.showcaseSearch(""); });
        job(2, ShowcaseHarness::checkLargeNetwork);
        job(10, () -> {});
        job(2, () -> { var sc = screen(); if (sc != null) { sc.showcaseSearch(""); sc.showcaseFreeze(false); if (LIVE != null) sc.showcaseUpdate(snapReply(LIVE)); } });
        job(2, () -> { screen().showcaseSelect("operator", "blue-line"); screen().showcaseTab("deals"); });
        job(20, () -> {});
        shoot("08c_company_deals");
        job(2, () -> screen().showcaseTab("staff"));
        job(20, () -> {});
        job(2, ShowcaseHarness::checkStaffRowsOfferTheRightActions);
        shoot("08d_company_staff");
        job(2, () -> { var all = screen().showcaseVisibleLines(); lineCountAll = all; screen().showcaseCountry("fr"); });
        job(20, () -> {});
        job(2, () -> {
            int fr = screen().showcaseVisibleLines();
            if (lineCountAll > 0 && fr >= lineCountAll) failure = "route lines: under the France scope the map still draws " + fr + " of " + lineCountAll + " track lines, including routes that are not French";
            else LOG.info("route lines: {} track lines drawn for all, {} under France", lineCountAll, fr);
            if (!screen().showcaseSelectionInScope()) failure = "country scope: the selection '" + screen().showcaseSelection() + "' is still selected although France hides it";
            else LOG.info("country scope: selection after France is '{}'", screen().showcaseSelection());
        });
        shoot("09_country_filtered");
        job(2, () -> mc().setScreen(null));
        // the physical control-room console: placed, set up for Blue Line, sat at, then each monitor focused
        job(5, () -> server(() -> {
            var player = mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
            var anchor = player.blockPosition().relative(net.minecraft.core.Direction.NORTH, 7).relative(net.minecraft.core.Direction.WEST, 3);
            var lvl = level();
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int dy = 0; dy < 4; dy++) lvl.setBlockAndUpdate(anchor.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            var state = Content.CONSOLE.get().defaultBlockState().setValue(io.github.alexpitcher.railwaylink.block.ConsoleBlock.FACING, net.minecraft.core.Direction.NORTH);
            lvl.setBlock(anchor, state, 3);
            Content.CONSOLE.get().setPlacedBy(lvl, anchor, state, null, net.minecraft.world.item.ItemStack.EMPTY);
            if (lvl.getBlockEntity(anchor) instanceof io.github.alexpitcher.railwaylink.block.ConsoleDesk desk) {
                consoleDesk = desk;
                desk.configure("blue-line", "045");
                desk.sit(player);
                var view = io.github.alexpitcher.railwaylink.console.RailwayConsole.preview(new Viewer(player.getUUID(), "owner", true, fixture.sim.dimension, "blue-line"), "045");
                var deps = view.getList("deps", 10);
                if (!deps.isEmpty()) { desk.handle(player, player.getVehicle().getId(), "select", "d:" + deps.getCompound(2).getString("key")); desk.handle(player, player.getVehicle().getId(), "hold", ""); }
            }
        }));
        job(140, () -> {});
        shoot("10_console_seated");
        for (int i = 0; i < 3; i++) {
            final int monitor = i;
            job(2, () -> io.github.alexpitcher.railwaylink.client.ConsoleClient.showcaseFocus(monitor));
            job(60, () -> {});
            shoot("10" + (char) ('a' + i) + "_console_screen_" + i);
            job(2, () -> io.github.alexpitcher.railwaylink.client.ConsoleClient.showcaseUnfocus());
            job(30, () -> {});
        }
        // a live train picked on the map: the same train is ringed on the map and offered for withdrawal on the right
        job(5, () -> server(() -> {
            var player = mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
            if (player.getVehicle() == null) return;
            var view = io.github.alexpitcher.railwaylink.console.RailwayConsole.preview(new Viewer(player.getUUID(), "owner", true, fixture.sim.dimension, "blue-line"), "045");
            var live = view.getCompound("map").getList("trains", 10);
            LOG.info("console map: {} live train(s) drawn", live.size());
            if (live.isEmpty()) failure = failure == null ? "console map: no live train position was drawn" : failure;
            else consoleDesk.handle(player, player.getVehicle().getId(), "select", live.getCompound(0).getString("key"));
        }));
        job(60, () -> {});
        shoot("10d_console_train_selected");
        job(2, () -> io.github.alexpitcher.railwaylink.client.ConsoleClient.showcaseFocus(1));
        job(60, () -> {});
        shoot("10e_console_map_train");
        // a real aimed click on each kind of marker: the ray-to-page mapping must leave a usable target, and the click must make it the selection
        for (String[] m : new String[][] {{"s", "station"}, {"p", "depot"}, {"t", "train"}}) {
            job(5, () -> server(() -> {
                var player = mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
                var view = io.github.alexpitcher.railwaylink.console.RailwayConsole.preview(new Viewer(player.getUUID(), "owner", true, fixture.sim.dimension, "blue-line"), "045");
                markerKey = "";
                var pins = view.getCompound("map").getList(m[0].equals("t") ? "trains" : "pins", 10);
                for (int i = 0; i < pins.size(); i++) { var k = pins.getCompound(i).getString("key"); if (k.startsWith(m[0] + ":")) { markerKey = k; break; } }
            }));
            job(2, () -> {
                if (markerKey.isEmpty()) { LOG.info("console click: no {} marker in this fixture", m[1]); markerResult = "none"; return; }
                markerResult = io.github.alexpitcher.railwaylink.client.ConsoleClient.showcaseClickMarker("select", markerKey);
                LOG.info("console click: {} marker {} -> {}", m[1], markerKey, markerResult);
                if (!markerResult.contains("gui px")) failure = failure == null ? "console click: the " + m[1] + " marker cannot be clicked on the real screen (" + markerResult + ")" : failure;
                else { int from = markerResult.indexOf(", ") + 2; int w = Integer.parseInt(markerResult.substring(from, markerResult.indexOf('x', from))); if (w < 6) failure = failure == null ? "console click: the " + m[1] + " marker is only " + markerResult + " on the real screen" : failure; }
            });
            job(40, () -> {});
            job(2, () -> server(() -> {
                var player = mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
                if (markerKey.isEmpty() || player.getVehicle() == null) return;
                var chosen = consoleDesk.selectionOf(player);
                if (!markerKey.equals(chosen)) failure = failure == null ? "console click: clicking the " + m[1] + " marker selected '" + chosen + "', not " + markerKey : failure;
                else LOG.info("console click: {} marker selected by a real click", m[1]);
            }));
            shoot("10g_console_click_" + m[1]);
        }
        // zoomed in once: the same selection stays ringed, places outside the window drop out
        job(5, () -> server(() -> {
            var player = mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
            if (player.getVehicle() != null) consoleDesk.handle(player, player.getVehicle().getId(), "mzoom+", "");
        }));
        job(60, () -> {});
        shoot("10f_console_map_zoomed");
        job(2, () -> io.github.alexpitcher.railwaylink.client.ConsoleClient.showcaseUnfocus());
        job(30, () -> {});
        studioSteps();
        finish();
    }

    private static void finish() {
        job(20, () -> {
            if (failure == null && !layoutProblems.isEmpty()) failure = "layout: " + layoutProblems.size() + " problem(s): " + String.join(" | ", layoutProblems);
            try { java.nio.file.Files.writeString(mc().gameDirectory.toPath().resolve("screenshots/DONE.txt"), failure == null ? "ok" : failure); } catch (java.io.IOException ignored) { }
            mc().stop();
        });
    }

    /** Rolling Stock Studio (#227 spike), driven the way a player would: MTR's siding screen, the Studio button, mouse and Esc. */
    private static void studioSteps() {
        boolean saving = "studio".equals(System.getProperty("railwaylink.showcase.only"));   // the full run assigns this depot, so saving is checked alone
        job(2, ShowcaseHarness::requestDashboard);
        until(10, ShowcaseHarness::clientSidingArrived);
        job(20, ShowcaseHarness::openSidingScreen);
        job(20, () -> {});
        shoot1("12_siding_screen_with_studio_button");
        job(2, ShowcaseHarness::clickStudioButton);
        studioLook("opened_from_siding", "13_studio_from_siding");
        job(2, () -> studioShow("378"));
        job(2, () -> { var s = studio(); if (s != null) s.showCars(3); });
        studioLook("378 three cars, too long for the siding", "13b_studio_class_378");
        job(2, ShowcaseHarness::dragAndZoom);
        job(20, () -> {});
        shoot1("13c_studio_class_378_orbited_zoomed");
        job(2, () -> { var s = studio(); if (s != null) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_R, 0, 0); });
        job(2, () -> studioShow("350"));
        job(2, () -> { var s = studio(); if (s != null) s.showCars(6); });
        studioLook("350 six cars", "13d_studio_class_350_six_cars");
        job(2, () -> studioShow("SP1900"));
        job(2, () -> { var s = studio(); if (s != null) s.showCars(1); });
        studioLook("bundled one car", "13e_studio_bundled_one_car");
        job(2, () -> { var s = studio(); if (s != null) { s.charTyped('/', 0); for (char c : "class 3".toCharArray()) s.charTyped(c, 0); s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN, 0, 0); } });
        job(20, () -> {});
        shoot1("14_search");
        job(2, () -> { var s = studio(); if (s != null) { s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0); s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0); } });
        job(20, () -> { if (failure == null && studio() == null) failure = "studio: Esc closed the viewer with an unsaved train instead of asking"; });
        shoot1("15_discard_question");
        job(2, () -> { var s = studio(); if (s != null) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0); });
        nightAndMovingSteps();
        record();
        if (saving) saveSteps();
        job(2, () -> { var s = studio(); if (s != null) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0); });
        job(10, ShowcaseHarness::clickDiscardIfAsked);
        job(10, () -> {
            if (failure != null) return;
            if (mc().screen != sidingScreen) failure = "studio: closing did not return to the siding screen, got " + mc().screen;
            else LOG.info("studio: returned to the siding screen");
        });
        job(2, () -> mc().setScreen(null));
    }

    /** Leaving with changes asks first; answer "Discard" with a real click where that button is drawn. */
    private static void clickDiscardIfAsked() {
        var s = studio();
        if (s == null || !s.dirty()) return;
        var window = mc().getWindow();
        float u = Math.max(0.72F, window.getHeight() / 1080F);
        int bw = Math.round(190 * u), bh = Math.round(52 * u), gap = Math.round(12 * u);
        double x = window.getWidth() / 2 - bw / 2.0 - gap / 2.0, y = window.getHeight() - bh / 2.0 - Math.round(44 * u);
        s.mouseClicked(x / window.getGuiScale(), y / window.getGuiScale(), 0);
    }

    /** Save for real: the server's siding must change, and a company the player does not belong to must refuse it. */
    private static void saveSteps() {
        job(2, () -> studioShow("378"));
        job(2, () -> { var s = studio(); if (s != null) s.showCars(3); });
        job(10, () -> { var s = studio(); if (s != null) s.save(); });
        job(40, () -> expectServerSiding("too long a train is not sent", null));
        job(2, () -> { var s = studio(); if (s != null) s.showCars(2); });
        job(40, () -> {});
        shoot1("16_ready_to_save");
        job(2, () -> { var s = studio(); if (s != null) s.save(); });
        until(5, () -> failure != null || studio() == null || !studio().notice().equals("Saving"));
        job(40, () -> expectServerSiding("saved", "capitalstar"));
        job(2, () -> { var s = studio(); if (s != null && !s.notice().equals("Saved")) failure = "studio: Save did not report success: " + s.notice(); });
        shoot1("17_saved");
        // A refusal cannot be staged here: the owner of a single-player world is always an admin. The server's refusal of this
        // packet is covered by NativeEditGuardGameTests.
    }

    /** {@code family}: a piece of the vehicle id every car on the server's siding must now contain, or null to only report it. */
    private static void expectServerSiding(String label, String family) {
        server(() -> {
            var ids = fixture.alphaSiding.getVehicleCars().stream().map(c -> c.getVehicleId()).toList();
            LOG.info("studio: server siding after '{}' ({} m): {}", label, Math.round(fixture.alphaSiding.getRailLength()), ids);
            if (family != null && (ids.size() != 2 || !ids.stream().allMatch(id -> id.contains(family)))) failure = "studio: " + label + ": the server's siding holds " + ids;
            if (family == null && ids.size() == 3) failure = "studio: " + label + ": the server's siding holds " + ids;
        });
    }

    private static void requestDashboard() {
        if (fixture == null || fixture.alphaSiding == null) { failure = "studio: the showcase world has no siding"; return; }
        server(() -> org.mtr.mod.packet.PacketOpenDashboardScreen.sendDirectlyToServer(new org.mtr.mapping.holder.ServerWorld(level()),
                new org.mtr.mapping.holder.ServerPlayerEntity(mc().getSingleplayerServer().getPlayerList().getPlayers().get(0)), org.mtr.core.data.TransportMode.TRAIN));
    }

    private static org.mtr.core.data.Siding clientSiding;

    /** The client's own copy of the siding, as MTR's dashboard holds it for a player. */
    private static boolean clientSidingArrived() {
        if (failure != null) return true;
        clientSiding = org.mtr.mod.client.MinecraftClientData.getDashboardInstance().sidingIdMap.get(fixture.alphaSiding.getId());
        return clientSiding != null;
    }

    /** A short walk-through saved as numbered frames (rec_000.png ...), one every two ticks, for a video of the Studio in motion. */
    private static void record() {
        job(2, () -> studioShow("378"));
        job(2, () -> { var s = studio(); if (s != null) { s.showCars(2); s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_R, 0, 0); } });
        job(40, () -> {});
        for (int i = 0; i < 120; i++) {
            final int frame = i;
            job(2, () -> {
                var s = studio();
                if (s == null) return;
                double x = s.width / 2.0, y = s.height / 2.0;
                if (frame >= 6 && frame < 24) {
                    s.mouseClicked(x, y, 0);
                    s.mouseDragged(x + 4, y, 0, 4, 0);
                    s.mouseReleased(x + 4, y, 0);
                }
                if (frame == 28) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_N, 0, 0);
                if (frame == 52) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_M, 0, 0);
                if (frame >= 72 && frame < 82) s.mouseScrolled(x, y, 0.7);
                if (frame == 96) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_N, 0, 0);
                if (frame == 100) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_R, 0, 0);
                if (frame == 108) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_M, 0, 0);
                grab(String.format("rec_%03d", frame));
            });
        }
    }

    /** Night, then moving: a standing train must give the same picture twice, a moving one must not. */
    /** The same view with the picture effects off, for comparison. */
    private static void plainShot(String name) {
        job(2, () -> { var s = studio(); if (s != null) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_X, 0, 0); });
        shoot1(name);
        job(2, () -> { var s = studio(); if (s != null) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_X, 0, 0); });
    }

    private static void nightAndMovingSteps() {
        job(2, () -> studioShow("378"));
        job(2, () -> { var s = studio(); if (s != null) { s.showCars(2); s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_R, 0, 0); } });
        studioLook("day, two cars", "19_day");
        plainShot("19_day_plain");
        job(2, () -> { var s = studio(); if (s != null) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_N, 0, 0); });
        job(60, () -> {});
        studioLook("night", "20_night");
        plainShot("20_night_plain");
        job(20, () -> { if (studio() != null) emptyStage = Screenshot.takeScreenshot(mc().getMainRenderTarget()); });
        // Long enough for a fresh frame between the two photos, even on a software renderer running a shader pack.
        job(30, () -> expectMotion("standing", false));
        job(2, () -> { var s = studio(); if (s != null) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_M, 0, 0); });
        job(100, () -> { if (studio() != null) emptyStage = Screenshot.takeScreenshot(mc().getMainRenderTarget()); });
        job(30, () -> expectMotion("moving", true));
        shoot1("21_night_moving");
        job(2, () -> { var s = studio(); if (s != null) { s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_M, 0, 0); s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_N, 0, 0); } });
        job(80, () -> {});
        job(2, () -> { var s = studio(); if (s != null) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_I, 0, 0); });
        studioLook("inside, from the front", "22_inside");
        plainShot("22_inside_plain");
        job(2, () -> { var s = studio(); if (s != null) { for (int i = 0; i < 5; i++) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_W, 0, 0);
            double x = s.width / 2.0, y = s.height / 2.0; s.mouseClicked(x, y, 0); s.mouseDragged(x + 110, y + 10, 0, 110, 10); s.mouseReleased(x + 110, y + 10, 0); } });
        job(40, () -> {});
        shoot1("23_inside_walked_and_looked");
        job(2, () -> { var s = studio(); if (s != null) s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_N, 0, 0); });
        job(60, () -> {});
        shoot1("24_inside_night");
        job(2, () -> { var s = studio(); if (s != null) { s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_N, 0, 0); s.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0, 0); } });
        job(20, () -> { if (failure == null && studio() == null) failure = "studio: Esc inside the train closed the viewer instead of stepping out"; });
    }

    /** More than the faint flicker Minecraft gives lamp light. */
    private static boolean differs(int a, int b) {
        for (int shift = 0; shift < 24; shift += 8) if (Math.abs((a >>> shift & 255) - (b >>> shift & 255)) > 20) return true;
        return false;
    }

    private static void expectMotion(String label, boolean expected) {
        if (studio() == null || emptyStage == null) return;
        try (var image = Screenshot.takeScreenshot(mc().getMainRenderTarget()); var before = emptyStage) {
            int changed = 0, total = 0;
            var shots = mc().gameDirectory.toPath().resolve("screenshots");
            try {
                before.writeToFile(shots.resolve("motion_" + label + "_a.png"));
                image.writeToFile(shots.resolve("motion_" + label + "_b.png"));
            } catch (java.io.IOException e) { LOG.warn("studio: could not keep the motion frames", e); }
            for (int y = image.getHeight() / 5; y < image.getHeight() * 3 / 4; y += 2) {
                for (int x = 0; x < image.getWidth(); x += 2) {
                    total++;
                    if (differs(image.getPixelRGBA(x, y), before.getPixelRGBA(x, y))) changed++;
                }
            }
            emptyStage = null;
            int permille = changed * 1000 / Math.max(1, total);
            LOG.info("studio: {} train changes {} per mille of the view", label, permille);
            if ((permille > 4) != expected) failure = failure == null ? "studio: " + label + " train changed " + permille + " per mille of the view" : failure;
        }
    }

    private static net.minecraft.client.gui.screens.Screen sidingScreen;
    private static com.mojang.blaze3d.platform.NativeImage emptyStage;

    /**
     * No exception is not proof of a picture. Photograph the stage with the cars hidden, then shown: they must differ over a
     * real share of the screen, or the train is not being drawn.
     */
    private static void studioLook(String label, String shot) {
        job(40, () -> { var s = studio(); if (s != null) s.holdStill(false); });
        job(30, () -> { if (studio() != null) emptyStage = Screenshot.takeScreenshot(mc().getMainRenderTarget()); });
        job(2, () -> { var s = studio(); if (s != null) s.holdStill(true); });
        job(30, () -> studioCheckTrain(label));
        shoot1(shot);
    }

    private static void studioCheckTrain(String label) {
        var s = studio();
        if (s == null || emptyStage == null) { failure = failure == null ? "studio: the viewer is not open (" + label + ")" : failure; return; }
        if (!s.renderError().isEmpty()) { failure = failure == null ? "studio: the preview failed (" + label + "): " + s.renderError() : failure; return; }
        try (var image = Screenshot.takeScreenshot(mc().getMainRenderTarget()); var before = emptyStage) {
            int changed = 0, total = 0;
            for (int y = image.getHeight() / 5; y < image.getHeight() * 4 / 5; y += 2) {
                for (int x = 0; x < image.getWidth(); x += 2) {
                    total++;
                    if (image.getPixelRGBA(x, y) != before.getPixelRGBA(x, y)) changed++;
                }
            }
            emptyStage = null;
            int permille = changed * 1000 / Math.max(1, total);
            LOG.info("studio: the train in '{}' covers {} per mille of the view", label, permille);
            if (permille < 8) failure = failure == null ? "studio: no train visible (" + label + "), only " + permille + " per mille changed" : failure;
        }
    }

    private static void openSidingScreen() {
        if (clientSiding == null) return;
        sidingScreen = new org.mtr.mod.screen.SidingScreen(clientSiding, clientSiding.getTransportMode(), null);
        mc().setScreen(sidingScreen);
    }

    private static void clickStudioButton() {
        for (var child : mc().screen.children()) {
            // MTR's own "Selected Vehicle" button, replaced in place.
            if (child instanceof net.minecraft.client.gui.components.Button b && b.getClass() == net.minecraft.client.gui.components.Button.class) {
                mc().screen.mouseClicked(b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0, 0);
                if (studio() == null) failure = "studio: clicking the siding screen's Edit button did not open the viewer";
                else listFamilies();
                return;
            }
        }
        failure = "studio: MTR's siding screen has no replaced Edit button";
    }

    private static void dragAndZoom() {
        var s = studio();
        if (s == null) return;
        double x = s.width / 2.0, y = s.height / 2.0;
        s.mouseClicked(x, y, 0);
        s.mouseDragged(x + 90, y + 20, 0, 90, -30);
        s.mouseReleased(x + 90, y + 20, 0);
        for (int i = 0; i < 6; i++) s.mouseScrolled(x, y, 1);
    }

    private static void listFamilies() {
        var s = studio();
        try {
            java.nio.file.Files.createDirectories(mc().gameDirectory.toPath().resolve("screenshots"));
            java.nio.file.Files.writeString(mc().gameDirectory.toPath().resolve("screenshots/studio-families.txt"), String.join("\n", s.familyNames()) + "\n");
        } catch (java.io.IOException e) { LOG.warn("studio: could not list train families", e); }
        LOG.info("studio: opened with {} train families", s.familyNames().size());
    }

    private static StudioScreen studio() { return mc().screen instanceof StudioScreen s ? s : null; }

    private static void studioShow(String text) {
        var s = studio();
        if (s == null) { failure = failure == null ? "studio: the viewer is not open" : failure; return; }
        if (!s.selectMatching(text)) failure = failure == null ? "studio: no train family matches '" + text + "' (is its resource pack loaded?)" : failure;
        else LOG.info("studio: showing a train matching '{}'", text);
    }

    private static void shoot1(String name) {
        job(10, () -> {
            var s = mc().screen;
            LOG.info("studio shot {}: screen={} level={}", name, s == null ? "none" : s.getClass().getSimpleName(), mc().level != null);
            grab(name);
        });
    }

    private static io.github.alexpitcher.railwaylink.block.ConsoleDesk consoleDesk;
    private static String markerKey = "", markerResult = "";

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (!ON || e.phase != TickEvent.Phase.END) return;
        Minecraft mc = mc();
        tick++;
        if (mc.level == null) {
            if (!worldRequested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen) && tick > 60) {
                worldRequested = true;
                mc.createWorldOpenFlows().createFreshLevel("rl_shots",
                        new LevelSettings("rl_shots", GameType.CREATIVE, false, Difficulty.PEACEFUL, false, new GameRules(), WorldDataConfiguration.DEFAULT), // cheats OFF
                        new WorldOptions(1L, false, false),
                        reg -> reg.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
            }
            return;
        }
        if (mc.player == null || mc.getSingleplayerServer() == null) return;
        if (joinedAt < 0) joinedAt = tick;
        if (!queued) { queued = true; script(); }
        if (failure != null && !failure.startsWith("action failed")) { try { java.nio.file.Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots")); java.nio.file.Files.writeString(mc.gameDirectory.toPath().resolve("screenshots/DONE.txt"), failure); } catch (java.io.IOException ignored) { } mc.stop(); return; }
        if (wait > 0) { wait--; return; }
        Job j = JOBS.peek();
        if (j == null) return;
        if (waited < j.delay()) { waited++; return; }
        if (j.run().getAsBoolean()) { JOBS.poll(); waited = 0; } else if (++waited > j.delay() + 6000) { failure = "timed out waiting for showcase wait step " + steps + " of " + JOBS.size() + " remaining"; }
    }
}
