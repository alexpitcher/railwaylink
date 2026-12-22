package io.github.alexpitcher.railwaylink.client.studio;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.mtr.mod.client.CustomResourceLoader;
import org.mtr.mod.resource.VehicleResource;

/**
 * What the installed packs can tell about a train's operator: its logo, taken from a sign pack's own logo sign, and a
 * few lines about the train from the Wikipedia article the pack links.
 */
final class StudioBrand {
    record Logo(ResourceLocation texture, int width, int height) {}

    private final Map<String, Logo> logos = new HashMap<>();

    /** Null when no installed pack has this operator's logo. */
    Logo logo(StudioOperators.Operator operator) {
        if (logos.containsKey(operator.name())) return logos.get(operator.name());
        Logo[] found = {null};
        for (String id : CustomResourceLoader.getSortedSignIds()) {
            if (found[0] != null) break;
            if (!StudioOperators.isLogoSign(operator, id)) continue;
            CustomResourceLoader.getSignById(id, sign -> {
                if (found[0] != null || sign.getTexture() == null) return;
                ResourceLocation texture = sign.getTexture().data;
                try (var stream = Minecraft.getInstance().getResourceManager().open(texture); NativeImage image = NativeImage.read(stream)) {
                    found[0] = new Logo(texture, image.getWidth(), image.getHeight());
                } catch (java.io.IOException ignored) {
                    // A sign whose picture is missing is no logo; look at the next one.
                }
            });
        }
        logos.put(operator.name(), found[0]);
        return found[0];
    }

    private static final Map<String, String> ARTICLES = new ConcurrentHashMap<>();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    /**
     * The first paragraph of the Wikipedia article the pack names for this train, or an empty string. Fetched once in the
     * background, so it is empty until it arrives, and stays empty when there is no network. MTR's own fetch is refused
     * by Wikipedia because it does not say who is asking, so this one does.
     */
    static String about(VehicleResource vehicle) {
        String article = vehicle.getWikipediaArticle();
        if (article == null || article.isEmpty()) return "";
        String known = ARTICLES.putIfAbsent(article, "");
        if (known != null) return known;
        String title = article.contains("%") ? article : URLEncoder.encode(article, StandardCharsets.UTF_8);
        var request = HttpRequest.newBuilder(URI.create(
                        "https://en.wikipedia.org/w/api.php?format=json&action=query&prop=extracts&explaintext&exintro&titles=" + title))
                .header("User-Agent", "RailwayLink (https://github.com/alexpitcher/railwaylink)")
                .timeout(Duration.ofSeconds(10))
                .build();
        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenAccept(response -> {
            if (response.statusCode() != 200) return;
            var pages = JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonObject("query").getAsJsonObject("pages");
            for (var page : pages.entrySet()) {
                var extract = page.getValue().getAsJsonObject().get("extract");
                if (extract != null) ARTICLES.put(article, extract.getAsString().split("\n")[0].trim());
            }
        });
        return "";
    }
}
