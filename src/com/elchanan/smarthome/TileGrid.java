package com.elchanan.smarthome;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Equal-width grid whose row height follows the number of tiles: few tiles get big ones that fill
 * the space, many tiles get small ones (see Model.gridCols / Model.rowHeight). Lays out RTL: the
 * first tile is at the right.
 */
final class TileGrid extends ViewGroup {

    int availHeight;     // px of the visible area, set by the host; 0 = unknown
    int minRow, maxRow, gap, maxCols = 5;
    private int cols = 1, rowH;

    TileGrid(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        minRow = Math.round(118 * d);
        maxRow = Math.round(260 * d);
        gap = Math.round(10 * d);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int n = 0;
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i).getVisibility() != GONE) n++;
        cols = Math.min(maxCols, Model.gridCols(n));
        int rows = n == 0 ? 0 : (n + cols - 1) / cols;
        rowH = Model.rowHeight(availHeight, rows, gap, minRow, maxRow);
        int cw = cols == 0 ? w : (w - gap * (cols - 1)) / cols;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            v.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rowH, MeasureSpec.EXACTLY));
        }
        int h = rows == 0 ? 0 : rows * rowH + (rows - 1) * gap;
        setMeasuredDimension(w, h + getPaddingTop() + getPaddingBottom());
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l;
        int cw = (w - gap * (cols - 1)) / cols;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        int k = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            int row = k / cols, col = k % cols;
            int x = rtl ? w - (col + 1) * cw - col * gap : col * (cw + gap);
            int y = getPaddingTop() + row * (rowH + gap);
            v.layout(x, y, x + cw, y + rowH);
            k++;
        }
    }

    int rowHeight() {
        return rowH;
    }
}
