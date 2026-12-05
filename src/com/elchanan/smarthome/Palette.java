package com.elchanan.smarthome;

/** Colour tokens for the two themes. */
final class Palette {
    final boolean dark;
    final int top, bottom, glass, stroke, text, sub, on, offThumb, track, error, accent, widgetGlass;

    private Palette(boolean dark) {
        this.dark = dark;
        if (dark) {
            top = 0xFF081634; bottom = 0xFF1B3F86;
            glass = 0x29FFFFFF; widgetGlass = 0x1FFFFFFF; stroke = 0x38FFFFFF;
            text = 0xFFF2F6FF; sub = 0xB3E4ECFF;
            on = 0xFFFFC857; offThumb = 0xFF7083A6; track = 0x40000000;
            error = 0xFFFF8A80; accent = 0xFF5B9DFF;
        } else {
            top = 0xFFE6F0FF; bottom = 0xFF9CC1F4;
            glass = 0xB3FFFFFF; widgetGlass = 0x99FFFFFF; stroke = 0x80FFFFFF;
            text = 0xFF0F1E3D; sub = 0xFF4B5B7A;
            on = 0xFFF59E0B; offThumb = 0xFF9AA8C2; track = 0x1F000000;
            error = 0xFFC62828; accent = 0xFF1E66F5;
        }
    }

    static Palette of(String theme) {
        return new Palette(!"light".equals(theme));
    }
}
