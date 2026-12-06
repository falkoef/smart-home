package com.elchanan.smarthome;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Equal-width grid whose row height follows the number of tiles: few tiles get big ones that fill
 * the space, many tiles get small ones (see Model.gridCols / Model.rowHeight). A last row that is not
 * full shares the whole width, so no empty slot is left. Lays out RTL: the first tile is at the right.
 */
final class TileGrid extends ViewGroup {

    int availHeight;     // px of the visible area, set by the host; 0 = unknown
    int minRow, maxRow, gap, maxCols = 5;
    private int cols = 1, rowH, n;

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
        n = 0;
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i).getVisibility() != GONE) n++;
        cols = Math.min(maxCols, Model.gridCols(n));
        int rows = n == 0 ? 0 : (n + cols - 1) / cols;
        rowH = Model.rowHeight(availHeight, rows, gap, minRow, maxRow);
        int k = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            int cw = cellWidth(w, k / cols);
            v.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rowH, MeasureSpec.EXACTLY));
            k++;
        }
        int h = rows == 0 ? 0 : rows * rowH + (rows - 1) * gap;
        setMeasuredDimension(w, h + getPaddingTop() + getPaddingBottom());
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        int k = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            int row = k / cols, col = k % cols;
            int cw = cellWidth(w, row);
            int x = rtl ? w - (col + 1) * cw - col * gap : col * (cw + gap);
            int y = getPaddingTop() + row * (rowH + gap);
            v.layout(x, y, x + cw, y + rowH);
            k++;
        }
    }

    /** Tiles in a row: `cols`, except a short last row. */
    private int inRow(int row) {
        int rows = (n + cols - 1) / cols;
        return row == rows - 1 && n % cols != 0 ? n % cols : cols;
    }

    private int cellWidth(int w, int row) {
        int k = Math.max(1, inRow(row));
        return (w - gap * (k - 1)) / k;
    }

    int rowHeight() {
        return rowH;
    }
}
