package com.elchanan.smarthome;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * The custom dashboard layout: children with a span (columns x rows) packed row by row by {@link DashLayout#pack}.
 * The row height fills the visible height when everything fits and falls back to the minimum when it does not, so the
 * host (a ScrollView) scrolls. Lays out RTL: the first child is at the right.
 */
final class FlowGrid extends ViewGroup {
    static final class LP extends ViewGroup.LayoutParams {
        final int cols, rows;
        LP(int cols, int rows) {
            super(-1, -1);
            this.cols = cols;
            this.rows = rows;
        }
    }

    int availHeight;   // px of the visible area, 0 = unknown (minimum rows)
    int gridCols = 12;
    int minRow, maxRow, gap;
    private int rowH, unitW;
    private int[][] pos = new int[0][];

    FlowGrid(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        minRow = Math.round(118 * d);
        maxRow = Math.round(260 * d);
        gap = Math.round(10 * d);
    }

    private int span(View v, boolean cols) {
        LayoutParams lp = v.getLayoutParams();
        if (lp instanceof LP) return cols ? ((LP) lp).cols : ((LP) lp).rows;
        return 1;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int n = 0;
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i).getVisibility() != GONE) n++;
        int[][] spans = new int[n][];
        int k = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            spans[k++] = new int[]{span(v, true), span(v, false)};
        }
        pos = DashLayout.pack(spans, gridCols);
        int rows = pos[n][1];
        unitW = (w - gap * (gridCols - 1)) / gridCols;
        rowH = unitW;   // square cells: a row is as tall as a column is wide
        k = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            int cw = Math.min(spans[k][0], gridCols) * unitW + (Math.min(spans[k][0], gridCols) - 1) * gap;
            int ch = spans[k][1] * rowH + (spans[k][1] - 1) * gap;
            v.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY));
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
            int cw = v.getMeasuredWidth();
            int x0 = pos[k][0] * (unitW + gap);
            int x = rtl ? w - x0 - cw : x0;
            int y = getPaddingTop() + pos[k][1] * (rowH + gap);
            v.layout(x, y, x + cw, y + v.getMeasuredHeight());
            k++;
        }
    }

    int rowHeight() {
        return rowH;
    }
}
