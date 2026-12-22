package io.github.alexpitcher.railwaylink.client.studio;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Who runs a train, read from its name, so nothing has to be mapped by hand. {@code tokens} are the words an installed
 * sign pack is likely to use in the id of that company's logo sign. No artwork is shipped with the mod.
 */
public final class StudioOperators {
    public record Operator(String name, List<String> tokens) {}

    private record Rule(Pattern pattern, Operator operator) {}

    // First match wins, so the more specific names come first.
    private static final List<Rule> RULES = List.of(
            rule("lnwr|london north ?western", "London Northwestern Railway", "lnwr"),
            rule("london midland", "London Midland", "london_midland", "londonmidland"),
            rule("central trains", "Central Trains", "central_trains", "centraltrains"),
            rule("capitalstar|overground|class 378|class 710", "London Overground", "overground"),
            rule("elizabeth|class 345|tfl rail", "Elizabeth line", "elizabeth"),
            rule("piccadilly|central line|underground|tube stock|\\d{4} ?(ts|stock)", "London Underground", "underground", "lul"),
            rule("\\bdlr\\b|b90 stock|b07 stock", "Docklands Light Railway", "dlr"),
            rule("metrolink|m5000|\\bt68\\b", "Manchester Metrolink", "metrolink"),
            rule("greater anglia", "Greater Anglia", "greater_anglia", "greateranglia"),
            rule("\\bc2c\\b", "c2c", "c2c"),
            rule("south ?eastern", "Southeastern", "southeastern"),
            rule("\\bswr\\b|\\bswt\\b|south west(ern)? (trains|railway)", "South Western Railway", "swr"),
            rule("\\bsouthern\\b", "Southern", "southern"),
            rule("\\bgwr\\b|great western", "Great Western Railway", "gwr"),
            rule("\\btpe\\b|transpennine|nova 3", "TransPennine Express", "tpe", "transpennine"),
            rule("\\blner\\b", "LNER", "lner"),
            rule("avanti", "Avanti West Coast", "avanti"),
            rule("cross ?country", "CrossCountry", "crosscountry"),
            rule("east midlands|\\bemr\\b", "East Midlands Railway", "emr"),
            rule("west midlands|\\bwmr\\b", "West Midlands Railway", "wmr"),
            rule("trans ?link|\\bnir\\b", "NI Railways", "nir"),
            rule("irish rail|\\bie ?22|iarnr", "Iarnród Éireann", "irish_rail"),
            rule("\\bdart\\b", "DART", "dart"),
            rule("scot ?rail", "ScotRail", "scotrail"),
            rule("\\bnorthern\\b", "Northern", "northern"),
            rule("thameslink", "Thameslink", "thameslink"),
            rule("merseyrail|class 777", "Merseyrail", "merseyrail"),
            rule("eurostar|class 373|tmst", "Eurostar", "eurostar"),
            rule("\\bchiltern\\b", "Chiltern Railways", "chiltern"),
            rule("hull trains", "Hull Trains", "hull_trains", "hulltrains"),
            rule("grand central", "Grand Central", "grand_central", "grandcentral"),
            rule("\\blumo\\b", "Lumo", "lumo"),
            rule("gatwick express", "Gatwick Express", "gatwick"),
            rule("great northern", "Great Northern", "great_northern"),
            rule("transport for wales|\\btfw\\b", "Transport for Wales", "tfw"),
            rule("caledonian sleeper", "Caledonian Sleeper", "caledonian"),
            rule("\\bsncf\\b|\\btgv\\b|\\bter\\b|transilien|\\brer\\b|corail|\\bbb ?\\d{4,5}", "SNCF", "sncf", "tgv"),
            rule("\\bsncb\\b|\\bnmbs\\b", "SNCB", "sncb"),
            rule("\\bdb\\b|deutsche bahn|\\bice ?\\d?\\b|s-?bahn", "Deutsche Bahn", "db"),
            rule("\\bbvg\\b|u-?bahn berlin", "BVG", "bvg"),
            rule("wien|\\bjsc\\b", "Wiener Linien", "wien"),
            rule("renfe|cercanías|cercanias", "Renfe", "renfe"),
            rule("\\bfgv\\b|metrovalencia", "Metrovalencia", "fgv"),
            rule("flixtrain", "FlixTrain", "flix"),
            rule("\\bcr\\d{3}|\\bcrh\\d", "China Railway", "china_railway", "crh"),
            rule("\\beidan\\b|tokyo metro", "Tokyo Metro", "tokyo_metro", "eidan"),
            rule("\\bjr\\b|shinkansen|e131|n700|kamome|^e5-\\d", "Japan Railways", "jr"),
            rule("moscow|81-7\\d\\d|monorail", "Moscow Metro", "moscow"),
            rule("airport express|disneyland resort|c-?train|c1141a|sp1900|\\bmlr\\b|\\be44\\b|drl|kcr|\\bsil\\b|\\btcl\\b|m-?train|r-?train|k-?train|tml|light rail", "MTR Hong Kong", "mtr"),
            // A class only one British operator ran, for packs that name no livery. A named livery above wins.
            rule("class (375|376|395|465|466)\\b", "Southeastern", "southeastern"),
            rule("class 377\\b", "Southern", "southern"));

    // "(Ex-Southern)" says who had the train before, not who runs it.
    private static final Pattern FORMER = Pattern.compile("\\bex[- ][^(),]*");

    private StudioOperators() {}

    private static Rule rule(String pattern, String name, String... tokens) {
        return new Rule(Pattern.compile(pattern), new Operator(name, List.of(tokens)));
    }

    public static Optional<Operator> of(String trainName) {
        String name = FORMER.matcher(trainName.toLowerCase(Locale.ROOT)).replaceAll(" ");
        return RULES.stream().filter(r -> r.pattern().matcher(name).find()).map(Rule::operator).findFirst();
    }

    /** True when a sign id names this operator's logo: one of its tokens as a whole word, together with "logo". */
    public static boolean isLogoSign(Operator operator, String signId) {
        String id = "_" + signId.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_") + "_";
        return id.contains("logo") && operator.tokens().stream().anyMatch(t -> id.contains("_" + t + "_"));
    }
}
