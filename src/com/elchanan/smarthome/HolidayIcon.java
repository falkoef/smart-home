package com.elchanan.smarthome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** A small flat icon for a holiday ({@link HolidayGreeting} kinds), drawn in a 100x100 box (the menorah is 150 wide). */
final class HolidayIcon extends View {
    private int kind, candles;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    HolidayIcon(Context c) {
        super(c);
    }

    void set(int kind, int candles) {
        this.kind = kind;
        this.candles = candles;
        requestLayout();
        invalidate();
    }

    /** Width for a given height, in the same units. */
    static float aspect(int kind) {
        return kind == HolidayGreeting.MENORAH ? 1.5f : 1f;
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(Math.round(h * aspect(kind)), h);
    }

    private void fill(int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
    }

    private void line(int color, float width) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
    }

    @Override protected void onDraw(Canvas cv) {
        float s = getHeight() / 100f, wu = getWidth() / s;
        cv.scale(s, s);
        switch (kind) {
            case HolidayGreeting.MENORAH: menorah(cv, wu); break;
            case HolidayGreeting.SUKKAH: sukkah(cv); break;
            case HolidayGreeting.MATZAH: matzah(cv); break;
            case HolidayGreeting.FLAG: flag(cv); break;
            case HolidayGreeting.APPLE: apple(cv); break;
            case HolidayGreeting.SHOFAR: shofar(cv); break;
            case HolidayGreeting.TORAH: torah(cv); break;
            case HolidayGreeting.HAMANTASH: hamantash(cv); break;
            case HolidayGreeting.TREE: tree(cv); break;
            case HolidayGreeting.FIRE: fire(cv); break;
            case HolidayGreeting.WHEAT: wheat(cv); break;
            default: break;
        }
    }

    /** Nine branches (shamash in the middle, higher); day n lights the n rightmost candles, the shamash always. */
    private void menorah(Canvas cv, float w) {
        float step = w / 10f, baseY = 94, armY = 68;
        line(0xFFE9C46A, 4.5f);
        cv.drawLine(step, armY, w - step, armY, p);
        cv.drawLine(w / 2, armY, w / 2, baseY, p);
        cv.drawLine(w / 2 - step * 2, baseY, w / 2 + step * 2, baseY, p);
        for (int i = 0; i < 9; i++) {
            float x = step * (i + 1);
            boolean shamash = i == 4;
            float top = shamash ? 24 : 44;
            fill(0xFFF4F1E8);
            cv.drawRect(x - 3, top + 10, x + 3, armY, p);
            int slot = i < 4 ? i + 1 : i;
            if (shamash || slot > 8 - candles) {
                fill(0xFFFFB703);
                r.set(x - 4.5f, top - 8, x + 4.5f, top + 10);
                cv.drawOval(r, p);
                fill(0xFFFFE8A3);
                r.set(x - 2.2f, top - 1, x + 2.2f, top + 9);
                cv.drawOval(r, p);
            }
        }
    }

    private void sukkah(Canvas cv) {
        fill(0xFFC8A165);
        cv.drawRect(18, 44, 82, 90, p);
        line(0xFF7A5230, 5);
        cv.drawLine(18, 40, 18, 90, p);
        cv.drawLine(82, 40, 82, 90, p);
        cv.drawLine(10, 90, 90, 90, p);
        // The schach: green branches laid across the top.
        line(0xFF4F9A45, 9);
        cv.drawLine(8, 34, 92, 34, p);
        line(0xFF2F6F34, 4);
        for (int x = 12; x <= 90; x += 13) cv.drawLine(x, 40, x + 8, 22, p);
        fill(0xFFF2C94C); // a hanging fruit
        cv.drawCircle(50, 56, 7, p);
        line(0xFF7A5230, 2);
        cv.drawLine(50, 40, 50, 49, p);
    }

    private void matzah(Canvas cv) {
        r.set(12, 16, 88, 84);
        fill(0xFFEBD3A0);
        cv.drawRoundRect(r, 8, 8, p);
        line(0xFFB98A4A, 3);
        cv.drawRoundRect(r, 8, 8, p);
        fill(0xFFB98A4A);
        for (int row = 0; row < 5; row++)
            for (int col = 0; col < 6; col++) cv.drawCircle(24 + col * 10.4f, 28 + row * 11, 1.9f, p);
        line(0xFFCDA264, 2.5f);
        cv.drawLine(16, 32, 30, 36, p);
        cv.drawLine(60, 66, 80, 62, p);
    }

    private void flag(Canvas cv) {
        fill(0xFFFFFFFF);
        cv.drawRect(8, 22, 92, 78, p);
        fill(0xFF0038B8);
        cv.drawRect(8, 28, 92, 37, p);
        cv.drawRect(8, 63, 92, 72, p);
        line(0xFF0038B8, 2.8f);
        for (int d = -1; d <= 1; d += 2) {
            path.reset();
            for (int k = 0; k < 3; k++) {
                double a = Math.toRadians(90 + d * 90 + k * 120);
                float x = 50 + (float) Math.cos(a) * 12.5f, y = 50 - (float) Math.sin(a) * 12.5f;
                if (k == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            path.close();
            cv.drawPath(path, p);
        }
    }

    private void apple(Canvas cv) {
        fill(0xFFD32F2F);
        cv.drawCircle(37, 58, 25, p);
        cv.drawCircle(63, 58, 25, p);
        fill(0xFFE95353);
        cv.drawCircle(34, 52, 7, p);
        line(0xFF6D4C2F, 4);
        cv.drawLine(50, 40, 54, 22, p);
        fill(0xFF4CA64C);
        path.reset();
        path.moveTo(55, 28);
        path.quadTo(66, 12, 82, 20);
        path.quadTo(70, 34, 55, 28);
        cv.drawPath(path, p);
    }

    private void shofar(Canvas cv) {
        path.reset();
        path.moveTo(8, 74);
        path.cubicTo(20, 40, 55, 20, 92, 28);
        path.lineTo(95, 54);
        path.cubicTo(64, 44, 40, 58, 26, 84);
        path.close();
        fill(0xFFD9A441);
        cv.drawPath(path, p);
        line(0xFF9C6D1F, 2.5f);
        cv.drawPath(path, p);
        fill(0xFF6D4C2F);
        cv.drawCircle(15, 79, 6, p);
        line(0xFFF0CD7E, 2.5f);
        path.reset();
        path.moveTo(22, 66);
        path.cubicTo(36, 42, 58, 32, 84, 36);
        cv.drawPath(path, p);
    }

    private void torah(Canvas cv) {
        fill(0xFFF3EBD3);
        cv.drawRect(26, 24, 74, 76, p);
        line(0xFF8A7A55, 2.5f);
        for (int i = 0; i < 5; i++) cv.drawLine(33, 34 + i * 9, 67, 34 + i * 9, p);
        for (int x : new int[]{22, 78}) {
            line(0xFFD9A441, 7);
            cv.drawLine(x, 22, x, 78, p);
            fill(0xFF9C6D1F);
            cv.drawCircle(x, 16, 6, p);
            cv.drawCircle(x, 84, 6, p);
        }
    }

    private void hamantash(Canvas cv) {
        path.reset();
        path.moveTo(50, 14);
        path.lineTo(90, 80);
        path.lineTo(10, 80);
        path.close();
        fill(0xFFDDAA6C);
        cv.drawPath(path, p);
        line(0xFFB07A3E, 4);
        cv.drawPath(path, p);
        fill(0xFF7A2E4F);
        cv.drawCircle(50, 58, 11, p);
    }

    private void tree(Canvas cv) {
        fill(0xFF7A5230);
        cv.drawRect(44, 52, 56, 92, p);
        fill(0xFF4F9A45);
        cv.drawCircle(50, 36, 25, p);
        cv.drawCircle(30, 54, 17, p);
        cv.drawCircle(70, 54, 17, p);
        fill(0xFF7FC26F);
        cv.drawCircle(42, 28, 8, p);
    }

    private void fire(Canvas cv) {
        line(0xFF7A5230, 8);
        cv.drawLine(18, 88, 82, 72, p);
        cv.drawLine(18, 72, 82, 88, p);
        path.reset();
        path.moveTo(50, 8);
        path.cubicTo(82, 38, 76, 70, 50, 76);
        path.cubicTo(24, 70, 18, 38, 50, 8);
        fill(0xFFFF8F1F);
        cv.drawPath(path, p);
        path.reset();
        path.moveTo(50, 36);
        path.cubicTo(66, 52, 62, 68, 50, 70);
        path.cubicTo(38, 68, 34, 52, 50, 36);
        fill(0xFFFFE066);
        cv.drawPath(path, p);
    }

    private void wheat(Canvas cv) {
        line(0xFFD9B44A, 3.5f);
        cv.drawLine(50, 94, 50, 26, p);
        fill(0xFFE9C46A);
        r.set(-5, -11, 5, 11);
        for (int i = 0; i < 4; i++) {
            float y = 30 + i * 15;
            for (int d = -1; d <= 1; d += 2) {
                cv.save();
                cv.translate(50 + d * 11, y);
                cv.rotate(d * 32);
                cv.drawOval(r, p);
                cv.restore();
            }
        }
        cv.save();
        cv.translate(50, 14);
        cv.drawOval(r, p);
        cv.restore();
    }
}
