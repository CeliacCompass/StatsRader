package local.bedwarstab.config;

import java.util.*;
import local.bedwarstab.config.DisplaySettings.Category;

/**
 * Order of the Tab columns, chosen in /config and stored as "columnOrder" (header names, comma separated).
 * Always holds every column, also hidden ones, so a column that is switched on again returns to its place.
 * Java 8 compatible: shared by the Badlion and Forge mods.
 */
public final class ColumnOrder {
    public static final String SETTING = "columnOrder", STARS = "Tag", NAME = "Name", PING = "Ping", HP = "HP";
    /** Table header of every column in the original order; these names are also what is stored. */
    public static final List<String> DEFAULT = Collections.unmodifiableList(Arrays.asList(STARS, NAME, "FKDR", "BBLR", "WLR",
        "Wins", "Finals", "F. Deaths", "Beds", "B. Lost", "KDR", PING, "Blacklist", HP));
    private ColumnOrder() { }

    public static String header(Category category) {
        switch (category) {
            case STARS: return STARS;
            case WINS: return "Wins";
            case FINAL_KILLS: return "Finals";
            case FINAL_DEATHS: return "F. Deaths";
            case BEDS_BROKEN: return "Beds";
            case BEDS_LOST: return "B. Lost";
            case BLACKLIST: return "Blacklist";
            default: return category.name();
        }
    }
    /** Unknown and repeated names are dropped; missing ones go behind the column they normally follow. */
    public static List<String> parse(String saved) {
        List<String> order = new ArrayList<String>();
        if (saved != null) for (String name : saved.split(",")) {
            String column = name.trim();
            if (DEFAULT.contains(column) && !order.contains(column)) order.add(column);
        }
        for (int i = 0; i < DEFAULT.size(); i++) if (!order.contains(DEFAULT.get(i)))
            order.add(i == 0 ? 0 : order.indexOf(DEFAULT.get(i - 1)) + 1, DEFAULT.get(i));
        return Collections.unmodifiableList(order);
    }
    public static String text(List<String> order) { return String.join(",", order); }

    /** The columns that are switched on, in order. Tag, name, ping and HP have no switch. */
    public static List<String> visible(List<String> order, DisplaySettings settings) {
        List<String> hidden = new ArrayList<String>();
        for (Category category : Category.values())
            if (category != Category.STARS && !settings.enabled(category)) hidden.add(header(category));
        List<String> result = new ArrayList<String>(order); result.removeAll(hidden);
        return result;
    }
    /** Moves a column past its visible neighbour (step -1 left, 1 right); unchanged at the edge. */
    public static List<String> move(List<String> order, List<String> visible, String column, int step) {
        int from = visible.indexOf(column), to = from + step;
        if (from < 0 || to < 0 || to >= visible.size()) return order;
        List<String> result = new ArrayList<String>(order); result.remove(column);
        result.add(result.indexOf(visible.get(to)) + (step > 0 ? 1 : 0), column);
        return Collections.unmodifiableList(result);
    }
}
