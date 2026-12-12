package com.elchanan.smarthome;

public class FaceFocusTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    static boolean near(float a, float b) { return Math.abs(a - b) < 0.01f; }

    public static void main(String[] a) {
        // no faces, or none trusted
        check(FaceFocus.box(new float[0][], 400, 300) == null, "no faces");
        check(FaceFocus.box(new float[][]{{100, 100, 20, 0.2f}}, 400, 300) == null, "low confidence ignored");
        check(FaceFocus.box(null, 400, 300) == null, "null");

        // one face: centred on it, a little below the eyes
        float[] b = FaceFocus.box(new float[][]{{100, 100, 20, 0.5f}}, 400, 300);
        check(near(b[0], 0.25f), "face x " + b[0]);
        check(b[1] > 100 / 300f, "face y below the eyes " + b[1]);
        check(near(b[2], 52 / 400f) && near(b[3], 66 / 300f), "face size");

        // two faces: one box around both
        b = FaceFocus.box(new float[][]{{100, 100, 20, 0.5f}, {300, 100, 20, 0.6f}, {200, 250, 30, 0.1f}}, 400, 300);
        check(near(b[0], 0.5f), "group centre " + b[0]);
        check(near(b[2], (326 - 74) / 400f), "group width " + b[2]);

        // the box stays inside the image
        b = FaceFocus.box(new float[][]{{5, 5, 20, 0.9f}}, 400, 300);
        check(b[0] - b[2] / 2 >= -0.001f && b[1] - b[3] / 2 >= -0.001f, "clamped to the image");

        // shift: a face to the left moves right, never past the edge; a narrow image does not move
        check(FaceFocus.shift(1000, 1000, 0.5f, 1.1f) == 0, "centre stays");
        float s = FaceFocus.shift(1000, 1000, 0.2f, 1.1f);
        check(s > 0 && near(s, 50), "left face moves right as far as the edge allows " + s);
        check(near(FaceFocus.shift(1000, 1000, 0.45f, 1.2f), 60), "small move, not clamped");
        check(FaceFocus.shift(1000, 600, 0.1f, 1.5f) == 0, "shorter than the view: stays in the middle");
        check(FaceFocus.shift(1000, 1000, 0.9f, 1f) == 0, "no zoom: no room to move");
        check(FaceFocus.shift(1040, 1200, 0.2f, 1f) == 0, "a cropped part does not come back: no zoom, no move");
        check(near(FaceFocus.shift(1040, 1200, 0.2f, 1.2f), 104), "only the zoom makes room");

        // plan on a landscape tablet with a landscape photo (fills the screen)
        float[] p = FaceFocus.plan(1920, 1040, 1600, 1000, false, 1f, new float[]{0.3f, 0.3f, 0.1f, 0.15f});
        check(p[0] == 1f && p[1] == 0 && p[2] == 0 && p[3] >= FaceFocus.ZOOM && p[3] <= FaceFocus.MAX_ZOOM, "starts at 1, zooms within limits " + p[3]);
        check(p[4] > 0 && p[5] > 0, "moves toward an upper-left face " + p[4] + "," + p[5]);
        // every edge stays covered at the end
        float dw = 1920 * p[3], dh = 1040 * p[3];   // what the view drew (its own bounds), scaled
        check(960 - dw / 2 + p[4] <= 0.5f && 960 + dw / 2 + p[4] >= 1919.5f, "x edges covered");
        check(520 - dh / 2 + p[5] <= 0.5f && 520 + dh / 2 + p[5] >= 1039.5f, "y edges covered");

        // a big group: the zoom does not go past the usual one
        p = FaceFocus.plan(1920, 1040, 1600, 1000, false, 1f, new float[]{0.5f, 0.5f, 0.95f, 0.9f});
        check(near(p[3], FaceFocus.ZOOM), "wide group keeps the usual zoom " + p[3]);
        // a small face: the most zoom
        p = FaceFocus.plan(1920, 1040, 1600, 1000, false, 1f, new float[]{0.5f, 0.5f, 0.05f, 0.08f});
        check(near(p[3], FaceFocus.MAX_ZOOM), "small face gets the most zoom " + p[3]);

        // portrait photo on a landscape screen at 150%: a face near the top comes down into view from the start
        p = FaceFocus.plan(1920, 1040, 1000, 1600, true, 1.5f, new float[]{0.5f, 0.15f, 0.2f, 0.12f});
        check(p[0] == 1.5f && p[1] == 0, "portrait starts at its base size, centred across");
        check(p[2] > 0, "a face near the top moves down " + p[2]);
        float ph = 1600 * (1040 / 1600f) * p[0];
        check(520 - ph / 2 + p[2] <= 0.5f, "top edge stays covered " + p[2]);
        check(p[3] / p[0] >= FaceFocus.ZOOM, "and still zooms");

        if (fails > 0) { System.out.println(fails + " failures"); System.exit(1); }
        System.out.println("FaceFocusTest ok");
    }
}
