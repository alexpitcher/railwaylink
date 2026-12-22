package io.github.alexpitcher.railwaylink.client.studio;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * MTR lists every car of a train as its own vehicle ("Class 378 (Black Livery) Cab (Forwards)", "... (Trailer)"). This
 * groups those names into one train family with car roles, and picks which car goes where in a formation.
 */
public final class StudioNames {
    public enum Role { FRONT, REAR, DOUBLE, TRAILER, SINGLE }

    /** {@code family} is the train's name without the car role; {@code variant} is what is left in brackets (a livery, a size). */
    public record Car(String family, String title, String variant, Role role) {}

    private static final Pattern GROUP = Pattern.compile("\\(([^()]*)\\)");
    private static final Pattern ROLE_TOKEN = Pattern.compile("(?i)forwards|backwards|double|trailer(\\b.*)?|seating \\d+|with(out)? pantograph\\)*|driving|middle");
    private static final Pattern ROLE_WORD = Pattern.compile("(?i)\\b(cab|trailer)\\b");

    private StudioNames() {}

    public static Car parse(String name) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        Role role = lower.contains("forwards") ? Role.FRONT
                : lower.contains("backwards") ? Role.REAR
                : lower.matches(".*\\bdouble\\b.*") ? Role.DOUBLE
                : lower.matches(".*\\btrailer\\b.*") ? Role.TRAILER
                : Role.SINGLE;
        List<String> kept = new ArrayList<>();
        var groups = GROUP.matcher(name);
        while (groups.find()) {
            for (String token : groups.group(1).split(",")) {
                String t = token.trim();
                if (!t.isEmpty() && !ROLE_TOKEN.matcher(t).matches()) kept.add(t);
            }
        }
        // Stray brackets happen in real packs ("(Trailer, without pantograph))").
        String title = ROLE_WORD.matcher(GROUP.matcher(name).replaceAll(" ")).replaceAll(" ").replaceAll("[()]", " ").replaceAll("\\s+", " ").trim();
        if (title.isEmpty()) title = name;
        String variant = String.join(", ", kept);
        return new Car(variant.isEmpty() ? title : title + " (" + variant + ")", title, variant, role);
    }

    /** One train family: its name without car roles, and which vehicle plays each role. */
    public record Group<T>(String family, String title, String variant, Map<Role, T> cars) {}

    /**
     * Some packs name cabs more precisely than trailers ("(Central Trains, yellow doors)" cabs, "(Central Trains)"
     * trailers). Each family without trailers borrows them from the closest same-titled family, and a trailer-only family
     * that lent its cars is no longer listed on its own.
     */
    public static <T> List<Group<T>> shareTrailers(List<Group<T>> groups) {
        List<Group<T>> lenders = new ArrayList<>();
        for (Group<T> group : groups) {
            if (group.cars().containsKey(Role.TRAILER)) continue;
            Group<T> best = null;
            for (Group<T> other : groups) {
                if (other.cars().containsKey(Role.TRAILER) && other.title().equals(group.title()) && group.variant().startsWith(other.variant())
                        && (best == null || other.variant().length() > best.variant().length())) best = other;
            }
            if (best != null) {
                group.cars().put(Role.TRAILER, best.cars().get(Role.TRAILER));
                lenders.add(best);
            }
        }
        List<Group<T>> kept = new ArrayList<>(groups);
        kept.removeIf(g -> lenders.contains(g) && g.cars().size() == 1);
        return kept;
    }

    /**
     * Search rank of a family name for what the player typed: 0 when every word appears, starting with the first; 1 when
     * every word appears somewhere; -1 when one is missing. Case does not matter.
     */
    public static int match(String family, String query) {
        String name = family.toLowerCase(java.util.Locale.ROOT);
        String[] words = query.trim().toLowerCase(java.util.Locale.ROOT).split("\\s+");
        for (String word : words) if (!name.contains(word)) return -1;
        return name.startsWith(words[0]) ? 0 : 1;
    }

    private static final Pattern CLASS_NUMBER = Pattern.compile("(?i)\\bclass (\\d{2,4})");

    /** Packs sometimes link a sister train's article (the 378 links the 377's); false when the class number is not in it. */
    public static boolean describesSameClass(String title, String about) {
        var number = CLASS_NUMBER.matcher(title);
        return !number.find() || Pattern.compile("\\b" + number.group(1) + "\\b").matcher(about).find();
    }

    /** Which role to use at {@code position} of a formation of {@code cars}, given the roles the family actually has. */
    public static <T> T pick(Map<Role, T> available, int position, int cars) {
        Role[] order;
        if (cars == 1) order = new Role[] {Role.DOUBLE, Role.SINGLE, Role.FRONT, Role.TRAILER, Role.REAR};
        else if (position == 0) order = new Role[] {Role.FRONT, Role.DOUBLE, Role.SINGLE, Role.TRAILER, Role.REAR};
        else if (position == cars - 1) order = new Role[] {Role.REAR, Role.DOUBLE, Role.SINGLE, Role.TRAILER, Role.FRONT};
        else order = new Role[] {Role.TRAILER, Role.SINGLE, Role.DOUBLE, Role.FRONT, Role.REAR};
        for (Role role : order) {
            T found = available.get(role);
            if (found != null) return found;
        }
        return null;
    }
}
