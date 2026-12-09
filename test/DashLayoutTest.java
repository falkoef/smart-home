package com.elchanan.smarthome;

import java.util.Arrays;
import java.util.List;

public class DashLayoutTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) {
        check(DashLayout.kindOf("w:ac") == DashLayout.AC, "ac kind");
        check(DashLayout.kindOf("t:vacuum") == DashLayout.VAC, "vacuum kind");
        check(DashLayout.kindOf("t:abc") == DashLayout.TILE, "tile kind");
        check(DashLayout.kindOf("w:sensor:x") == DashLayout.SENSOR, "sensor kind");
        check(DashLayout.kindOf("q:quick") == DashLayout.QUICK, "quick kind");

        // spans fit the grid on both form factors
        for (int k = 0; k <= 6; k++) for (boolean w : new boolean[]{true, false}) for (String s : new String[]{"", "s", "m", "l"}) {
            int[] sp = DashLayout.span(k, s, w);
            check(sp[0] >= 1 && sp[0] <= DashLayout.cols(w) && sp[1] >= 1, "span in grid " + k + s + w);
        }
        check(Arrays.equals(DashLayout.span(DashLayout.AC, "l", true), new int[]{6, 4}), "ac large span");
        check(Arrays.equals(DashLayout.span(DashLayout.TILE, "", true), DashLayout.span(DashLayout.TILE, "m", true)), "auto = default size");

        // the cycle starts and ends at automatic and skips equal spans
        List<String> c = DashLayout.cycle(DashLayout.CLOCK, true);
        check(c.get(0).isEmpty() && c.size() == 3, "clock cycle merges s/m: " + c);
        String s = "";
        for (int i = 0; i < c.size(); i++) s = DashLayout.nextSize(DashLayout.CLOCK, true, s);
        check(s.isEmpty(), "cycle returns to automatic");
        check("l".equals(DashLayout.nextSize(DashLayout.CLOCK, true, "s")) || "m".equals(DashLayout.nextSize(DashLayout.CLOCK, true, "s")), "merged size continues");

        // packing: no overlap, cursor never goes back, wraps
        int[][] sp = {{3, 1}, {3, 2}, {6, 1}, {3, 1}, {3, 1}};
        int[][] p = DashLayout.pack(sp, 12);
        check(Arrays.equals(p[0], new int[]{0, 0}) && Arrays.equals(p[1], new int[]{3, 0}), "first two side by side");
        check(Arrays.equals(p[2], new int[]{6, 0}), "third fits after: " + Arrays.toString(p[2]));
        check(Arrays.equals(p[3], new int[]{0, 1}), "wraps to the free spot below the first: " + Arrays.toString(p[3]));
        check(p[sp.length][1] == 2, "rows " + p[sp.length][1]);
        boolean[][] used = new boolean[10][12];
        boolean overlap = false;
        for (int i = 0; i < sp.length; i++) for (int r = 0; r < sp[i][1]; r++) for (int cc = 0; cc < sp[i][0]; cc++) {
            if (used[p[i][1] + r][p[i][0] + cc]) overlap = true;
            used[p[i][1] + r][p[i][0] + cc] = true;
        }
        check(!overlap, "no overlap");
        check(DashLayout.pack(new int[0][], 12)[0][1] == 0, "empty packs to zero rows");
        int[][] wide = DashLayout.pack(new int[][]{{20, 1}}, 6);
        check(wide[0][0] == 0 && wide[1][1] == 1, "an item wider than the grid is clamped");

        // dense packing: a big item that does not fit beside the others leaves no hole
        int[][] d = DashLayout.pack(new int[][]{{3, 1}, {4, 3}, {6, 2}, {3, 1}, {3, 1}}, 12);
        check(Arrays.equals(d[2], new int[]{0, 3}), "big item goes below: " + Arrays.toString(d[2]));
        check(Arrays.equals(d[3], new int[]{7, 0}), "small item backfills beside the weather: " + Arrays.toString(d[3]));

        // free sizes
        check(Arrays.equals(DashLayout.parse("5x2"), new int[]{5, 2}) && DashLayout.parse("x2") == null && DashLayout.parse("13x1") == null
                && DashLayout.parse("3x0") == null && DashLayout.parse("3x13") == null && DashLayout.parse("m") == null && DashLayout.parse("3xa") == null, "parse");
        check(DashLayout.validSize("5x2") && DashLayout.validSize("s") && !DashLayout.validSize("0x2"), "validSize");
        check(Arrays.equals(DashLayout.span(DashLayout.TILE, "5x2", true), new int[]{5, 2}), "free span");
        check(Arrays.equals(DashLayout.span(DashLayout.TILE, "9x2", false), new int[]{6, 2}), "free span clamped to the grid");
        check(Arrays.equals(DashLayout.span(DashLayout.WEATHER, "1x1", true), DashLayout.minSpan(DashLayout.WEATHER, true)), "free span raised to the minimum");
        check(Arrays.equals(DashLayout.resize(new int[]{3, 1}, -5, 9, DashLayout.TILE, true), new int[]{1, 10}), "resize clamps");
        check(Arrays.equals(DashLayout.minSpan(DashLayout.TILE, false), new int[]{1, 1}) && Arrays.equals(DashLayout.span(DashLayout.TILE, "1x1", true), new int[]{1, 1}), "tiles go down to 1x1");
        check(Arrays.equals(DashLayout.resize(new int[]{3, 1}, 20, 0, DashLayout.TILE, false), new int[]{6, 1}), "resize clamps to phone columns");
        check("4x2".equals(DashLayout.sizeOf(new int[]{4, 2})) && "4×2".equals(DashLayout.sizeLabel("4x2")), "size text");

        check(DashLayout.weatherTier(360, 113) == DashLayout.TIER_SMALL && DashLayout.weatherTitleFits(360) && !DashLayout.weatherTitleFits(150), "weather wide-short");
        check(DashLayout.weatherTier(200, 400) == DashLayout.TIER_MEDIUM && DashLayout.weatherTier(400, 400) == DashLayout.TIER_LARGE, "weather narrow-tall");
        check(DashLayout.weatherDays(150) == 3 && DashLayout.weatherDays(250) == 4 && DashLayout.weatherDays(400) == 5, "weather days");

        // order
        List<String> arr = DashLayout.arrange(Arrays.asList("t:b", "t:gone", "t:a"), Arrays.asList("t:a", "t:b", "t:c"));
        check(arr.equals(Arrays.asList("t:b", "t:a", "t:c")), "arrange " + arr);
        check(DashLayout.arrange(Arrays.asList("t:a", "t:a"), Arrays.asList("t:a")).size() == 1, "arrange dedups");
        List<String> init = DashLayout.initialOrder(Arrays.asList("w:clock", "w:ac", "w:weather"), true, Arrays.asList("t:x", "t:y"));
        check(init.equals(Arrays.asList("w:clock", "w:weather", "w:ac", "t:x", "t:y", "q:quick")), "initial order " + init);

        // tiers
        check(DashLayout.tier(DashLayout.AC, 400, 220) == DashLayout.TIER_LARGE, "large");
        check(DashLayout.tier(DashLayout.AC, 300, 118) == DashLayout.TIER_MEDIUM, "medium");
        check(DashLayout.tier(DashLayout.AC, 224, 118) == DashLayout.TIER_SMALL, "an air conditioner 3 columns wide is small");
        check(DashLayout.tier(DashLayout.VAC, 224, 118) == DashLayout.TIER_MEDIUM, "a vacuum 3 columns wide is medium");
        check(DashLayout.tier(DashLayout.VAC, 120, 150) == DashLayout.TIER_SMALL, "narrow is small");
        check(DashLayout.tier(DashLayout.AC, 400, 80) == DashLayout.TIER_SMALL, "short is small");

        check(DashLayout.weatherTier(118) == DashLayout.TIER_SMALL && DashLayout.weatherTier(246) == DashLayout.TIER_MEDIUM && DashLayout.weatherTier(374) == DashLayout.TIER_LARGE, "weather tiers by height");
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
