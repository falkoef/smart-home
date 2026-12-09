package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure logic of the custom dashboard layout (no Android): item kinds, the allowed sizes per kind, packing into a
 * grid, ordering and the content tier of a device card. The layout is "custom" only after the user resized or moved
 * an item across kinds; until then the dashboard keeps the automatic layout (see docs/dashboard-edit-spec.md).
 *
 * Item ids: "t:&lt;tile id&gt;" (a device tile, the vacuum is "t:vacuum"), "w:clock", "w:weather", "w:sensor:&lt;id&gt;",
 * "w:ac", and "q:quick" (quick actions).
 */
final class DashLayout {
    private DashLayout() {}

    static final int TILE = 0, AC = 1, VAC = 2, CLOCK = 3, WEATHER = 4, SENSOR = 5, QUICK = 6;
    static final String ID_AC = "w:ac", ID_QUICK = "q:quick";
    /** "" = the default size of the kind (what "automatic" means inside a custom layout). */
    static final String AUTO = "", S = "s", M = "m", L = "l";
    /** Grid columns: tablet 12, phone 6. */
    static int cols(boolean wide) {
        return wide ? 12 : 6;
    }

    static int kindOf(String id) {
        if (id == null) return TILE;
        if (id.equals(ID_QUICK)) return QUICK;
        if (id.equals(ID_AC)) return AC;
        if (id.equals("w:clock")) return CLOCK;
        if (id.equals("w:weather")) return WEATHER;
        if (id.startsWith("w:sensor:")) return SENSOR;
        if (id.equals("t:" + Model.VACUUM_TILE)) return VAC;
        return TILE;
    }

    /** What a kind gets when the user has not picked a size inside a custom layout. */
    static String defaultSize(int kind) {
        switch (kind) {
            case AC: return L;
            case WEATHER: return M;
            default: return M;
        }
    }

    // spans {cols, rows} for S, M, L
    private static final int[][][] WIDE = {
            /* TILE    */ {{2, 1}, {3, 1}, {3, 2}},
            /* AC      */ {{3, 1}, {4, 1}, {6, 2}},
            /* VAC     */ {{2, 1}, {3, 1}, {4, 2}},
            /* CLOCK   */ {{3, 1}, {3, 1}, {4, 2}},
            /* WEATHER */ {{3, 1}, {4, 2}, {4, 3}},
            /* SENSOR  */ {{2, 1}, {3, 1}, {3, 2}},
            /* QUICK   */ {{3, 1}, {3, 2}, {6, 2}},
    };
    private static final int[][][] PHONE = {
            /* TILE    */ {{2, 1}, {3, 1}, {3, 2}},
            /* AC      */ {{3, 1}, {6, 1}, {6, 2}},
            /* VAC     */ {{2, 1}, {3, 1}, {6, 2}},
            /* CLOCK   */ {{3, 1}, {6, 1}, {6, 2}},
            /* WEATHER */ {{6, 1}, {6, 2}, {6, 3}},
            /* SENSOR  */ {{3, 1}, {6, 1}, {6, 2}},
            /* QUICK   */ {{3, 1}, {6, 2}, {6, 2}},
    };

    private static int sizeIndex(String size) {
        return S.equals(size) ? 0 : L.equals(size) ? 2 : 1;
    }

    /** Span {cols, rows} of an item; AUTO or an unknown size means the default of its kind. */
    static int[] span(int kind, String size, boolean wide) {
        int[] free = parse(size);
        if (free != null) {
            int[] min = minSpan(kind, wide);
            return new int[]{Math.max(min[0], Math.min(free[0], cols(wide))), Math.max(min[1], free[1])};
        }
        String s = size == null || size.isEmpty() ? defaultSize(kind) : size;
        int[] sp = (wide ? WIDE : PHONE)[kind][sizeIndex(s)];
        return new int[]{Math.min(sp[0], cols(wide)), sp[1]};
    }

    static boolean validSize(String s) {
        return S.equals(s) || M.equals(s) || L.equals(s) || parse(s) != null;
    }

    /** A free size is "WxH" in grid cells; null when s is not one. */
    static int[] parse(String s) {
        if (s == null) return null;
        int x = s.indexOf('x');
        if (x <= 0 || x >= s.length() - 1 || s.length() > 5) return null;
        try {
            int w = Integer.parseInt(s.substring(0, x)), h = Integer.parseInt(s.substring(x + 1));
            return w >= 1 && w <= 12 && h >= 1 && h <= MAX_ROWS ? new int[]{w, h} : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static final int MAX_ROWS = 6;

    /** Smallest span a kind can be given: its content has to stay usable. */
    static int[] minSpan(int kind, boolean wide) {
        switch (kind) {
            case TILE: return new int[]{1, 1};
            case SENSOR: case VAC: return new int[]{2, 1};
            case QUICK: return new int[]{wide ? 3 : 3, 1};
            default: return new int[]{wide ? 3 : 3, 1};
        }
    }

    /** Span after growing the given span by dCols/dRows, kept inside the limits of the kind and of the grid. */
    static int[] resize(int[] start, int dCols, int dRows, int kind, boolean wide) {
        int[] min = minSpan(kind, wide);
        int w = Math.max(min[0], Math.min(cols(wide), start[0] + dCols));
        int h = Math.max(min[1], Math.min(MAX_ROWS, start[1] + dRows));
        return new int[]{w, h};
    }

    static String sizeOf(int[] span) {
        return span[0] + "x" + span[1];
    }

    /** The size chip's cycle: automatic, then every size with a span of its own. */
    static List<String> cycle(int kind, boolean wide) {
        List<String> out = new ArrayList<>();
        out.add(AUTO);
        int[] prev = null;
        for (String s : new String[]{S, M, L}) {
            int[] sp = span(kind, s, wide);
            if (prev != null && Arrays.equals(prev, sp)) continue;
            out.add(s);
            prev = sp;
        }
        return out;
    }

    static String nextSize(int kind, boolean wide, String current) {
        List<String> c = cycle(kind, wide);
        int i = c.indexOf(current == null ? AUTO : current);
        if (i < 0) {
            // a stored size that was merged into its neighbour: continue from the one with the same span
            int[] cur = span(kind, current, wide);
            for (int k = 1; k < c.size(); k++) if (Arrays.equals(span(kind, c.get(k), wide), cur)) i = k;
            if (i < 0) i = 0;
        }
        return c.get((i + 1) % c.size());
    }

    /** Short Hebrew name of a size for the chip. */
    static String sizeLabel(String size) {
        int[] f = parse(size);
        if (f != null) return f[0] + "×" + f[1];
        return S.equals(size) ? "קטן" : M.equals(size) ? "בינוני" : L.equals(size) ? "גדול" : "אוטומטי";
    }

    // ---------------- packing ----------------

    /**
     * Dense row-major packing: every item takes the first free spot scanning from the top, so a big item that did
     * not fit beside the previous ones leaves no hole behind it (later, smaller items fill it).
     * @return per item {col, row}, and as the last element {0, rows}
     */
    static int[][] pack(int[][] spans, int cols) {
        int n = spans.length;
        int[][] out = new int[n + 1][];
        List<boolean[]> grid = new ArrayList<>();
        int cr = 0, cc = 0, rows = 0;
        for (int i = 0; i < n; i++) {
            int w = Math.max(1, Math.min(spans[i][0], cols)), h = Math.max(1, spans[i][1]);
            cr = 0;
            cc = 0;
            while (true) {
                if (cc + w > cols) { cc = 0; cr++; continue; }
                if (free(grid, cr, cc, w, h)) break;
                cc++;
            }
            for (int r = cr; r < cr + h; r++) {
                while (grid.size() <= r) grid.add(new boolean[cols]);
                for (int c = cc; c < cc + w; c++) grid.get(r)[c] = true;
            }
            out[i] = new int[]{cc, cr};
            rows = Math.max(rows, cr + h);
            cc += w;
        }
        out[n] = new int[]{0, rows};
        return out;
    }

    private static boolean free(List<boolean[]> grid, int r0, int c0, int w, int h) {
        for (int r = r0; r < r0 + h; r++) {
            if (r >= grid.size()) continue;
            for (int c = c0; c < c0 + w; c++) if (grid.get(r)[c]) return false;
        }
        return true;
    }

    // ---------------- order ----------------

    /**
     * The saved order restricted to what is available now, then the available ids that are not saved yet (in the
     * order given). Nothing is pruned from the saved list itself: a device that has not loaded yet keeps its place.
     */
    static List<String> arrange(List<String> saved, List<String> available) {
        Set<String> avail = new HashSet<>(available);
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String id : saved) if (avail.contains(id) && seen.add(id)) out.add(id);
        for (String id : available) if (seen.add(id)) out.add(id);
        return out;
    }

    /**
     * The first custom order, close to the automatic look: the widgets, the air conditioner, the tiles and the quick
     * actions last.
     */
    static List<String> initialOrder(List<String> widgetIds, boolean ac, List<String> tileIds) {
        List<String> out = new ArrayList<>();
        for (String w : widgetIds) if (!w.equals("w:ac")) out.add(w);
        if (ac) out.add(ID_AC);
        out.addAll(tileIds);
        out.add(ID_QUICK);
        return out;
    }

    // ---------------- device card tiers ----------------

    /** Weather content from the cell height in dp: small = the temperature, medium = + the days, large = + humidity and air quality. */
    static int weatherTier(float hDp) {
        return hDp < 150 ? TIER_SMALL : hDp < 300 ? TIER_MEDIUM : TIER_LARGE;
    }

    /** Weather content from the width and the height together (free sizes make narrow-tall and wide-short cells). */
    static int weatherTier(float wDp, float hDp) {
        int t = weatherTier(hDp);
        if (wDp < 240 && t == TIER_LARGE) t = TIER_MEDIUM;
        return t;
    }

    /** Whether the small card still has the width for the title and the condition beside the temperature. */
    static boolean weatherTitleFits(float wDp) {
        return wDp >= 250;
    }

    /** How many forecast days fit side by side. */
    static int weatherDays(float wDp) {
        return wDp < 200 ? 3 : wDp < 300 ? 4 : 5;
    }

    static final int TIER_SMALL = 0, TIER_MEDIUM = 1, TIER_LARGE = 2;

    /** Content tier of the air conditioner / vacuum card from the area it really gets, in dp. */
    static int tier(int kind, float wDp, float hDp) {
        float mediumW = kind == AC ? 270 : 180;
        if (hDp >= 190 && wDp >= 300) return TIER_LARGE;
        if (hDp >= 110 && wDp >= mediumW) return TIER_MEDIUM;
        return TIER_SMALL;
    }
}
