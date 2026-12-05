package com.elchanan.smarthome;

/** Colour tokens for the two themes: warm "smoked glass" over a soft, lamp-lit background. */
final class Palette {
    final boolean dark;
    // background
    final int top, bottom, glowWarm, glowCool, glowTeal;
    // glass cards
    final int glass, glassTop, glassBottom, widgetGlass, stroke, chip, chipStroke;
    // text
    final int text, sub, shadow;
    // "on" tiles and the accent (tabs, primary buttons)
    final int on, onTop, onBottom, onStroke, onSub;
    // misc
    final int offThumb, track, error, accent, danger, dangerStroke, good;

    private Palette(boolean dark) {
        this.dark = dark;
        if (dark) {
            top = 0xFF3A2A1C; bottom = 0xFF120C08;
            glowWarm = 0xCCFFB84D; glowCool = 0x806F86A8; glowTeal = 0x6640968C;
            glass = 0x80463E36; glassTop = 0x804E463E; glassBottom = 0x80302A24; widgetGlass = glass;
            stroke = 0x57FFFFFF; chip = 0x33000000; chipStroke = 0x38FFFFFF;
            text = 0xFFFFFFFF; sub = 0xFFF0E4D2; shadow = 0x73000000;
            on = 0xFFF0B23E; onTop = 0x8CF0B23E; onBottom = 0x80784E14; onStroke = 0xFFF0B23E; onSub = 0xFFFFD24A;
            offThumb = 0xFF7083A6; track = 0x33FFFFFF; error = 0xFFFF8A80; accent = 0xFFF0B23E;
            danger = 0x9ED63E34; dangerStroke = 0xD9FF7D70; good = 0xFF6FF0A8;
        } else {
            top = 0xFFF6E7D2; bottom = 0xFFE2C9A8;
            glowWarm = 0x99FFC870; glowCool = 0x66A8C4E6; glowTeal = 0x4D7CCFC4;
            glass = 0x9EFFFFFF; glassTop = 0xB3FFFFFF; glassBottom = 0x8CFFF8F0; widgetGlass = glass;
            stroke = 0xB3FFFFFF; chip = 0x14000000; chipStroke = 0x29000000;
            text = 0xFF2A1A0C; sub = 0xFF6B5440; shadow = 0x00000000;
            on = 0xFFD9921C; onTop = 0x99F5C35A; onBottom = 0x80E0A040; onStroke = 0xFFD9921C; onSub = 0xFF7A4A08;
            offThumb = 0xFF9AA8C2; track = 0x1F000000; error = 0xFFC62828; accent = 0xFFD9921C;
            danger = 0xCCE0524A; dangerStroke = 0xFFB8322A; good = 0xFF1E8A50;
        }
    }

    static Palette of(String theme) {
        return new Palette(!"light".equals(theme));
    }
}
