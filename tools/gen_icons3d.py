#!/usr/bin/env python3
"""Generates the "3D" (shaded, gradient) icons: res/drawable/ic3_<id>.xml for every picker icon
and the weather states, plus a preview sheet (out/icons3d.html) drawn from the same shapes.

The icons are full-colour VectorDrawables (gradients need API 24, the app's minimum) and must NOT
be tinted in code. Shapes are described once here, in a 48x48 box, and written both as Android
<vector> XML (gradients via aapt:attr) and as SVG for the preview.

Run from smart-home/:  python3 tools/gen_icons3d.py
"""
import math, os

# ---------- shape helpers (all return SVG/VectorDrawable path data) ----------

def circle(cx, cy, r):
    return f"M{cx - r:g},{cy:g}a{r:g},{r:g} 0 1,0 {2 * r:g},0a{r:g},{r:g} 0 1,0 {-2 * r:g},0z"

def ellipse(cx, cy, rx, ry):
    return f"M{cx - rx:g},{cy:g}a{rx:g},{ry:g} 0 1,0 {2 * rx:g},0a{rx:g},{ry:g} 0 1,0 {-2 * rx:g},0z"

def rrect(x, y, w, h, r):
    r = min(r, w / 2, h / 2)
    return (f"M{x + r:g},{y:g}h{w - 2 * r:g}a{r:g},{r:g} 0 0 1 {r:g},{r:g}v{h - 2 * r:g}"
            f"a{r:g},{r:g} 0 0 1 {-r:g},{r:g}h{-(w - 2 * r):g}a{r:g},{r:g} 0 0 1 {-r:g},{-r:g}"
            f"v{-(h - 2 * r):g}a{r:g},{r:g} 0 0 1 {r:g},{-r:g}z")

def lin(x1, y1, x2, y2, *stops):
    return ("lin", (x1, y1, x2, y2), stops)

def rad(cx, cy, r, *stops):
    return ("rad", (cx, cy, r), stops)

def P(d, fill, alpha=1.0):
    return ("path", d, fill, alpha)

def S(d, color, width, alpha=1.0):
    return ("stroke", d, color, width, alpha)

def G(angle, cx, cy, *kids):
    return ("group", angle, cx, cy, kids)

# ---------- palette pieces ----------

def white(x1=0, y1=0, x2=48, y2=48):
    return lin(x1, y1, x2, y2, (0, "#FFFFFF"), (.7, "#DDE2EA"), (1, "#A9B1BE"))

def metal(x1, x2, y=0):
    return lin(x1, y, x2, y, (0, "#7A7A7A"), (.45, "#F2F2F2"), (1, "#6D6D6D"))

def gold(y1, y2):
    return lin(0, y1, 0, y2, (0, "#FFE9A6"), (.5, "#F2B63C"), (1, "#B9790F"))

def wood(y1, y2):
    return lin(0, y1, 0, y2, (0, "#D99A5B"), (1, "#8A5427"))

HL = "#FFFFFF"  # highlights

def drop_path(x, y, s=1.0):
    return (f"M{x:g},{y:g}c{-1.6 * s:g},{2.4 * s:g} {-2 * s:g},{3.4 * s:g} {-2 * s:g},{4.3 * s:g}"
            f"a{2 * s:g},{2 * s:g} 0 0 0 {4 * s:g},0c0,{-.9 * s:g} {-.4 * s:g},{-1.9 * s:g} {-2 * s:g},{-4.3 * s:g}z")

CLOUD = "M11,42h22a8.5,8.5 0 0 0 1.3,-16.9A11.5,11.5 0 0 0 12.4,27 7.6,7.6 0 0 0 11,42z"
CLOUD_HI = "M11,32h24a8.5,8.5 0 0 0 1.3,-16.9A11.5,11.5 0 0 0 12.4,17 7.6,7.6 0 0 0 11,32z"
CLOUD_FILL = lin(0, 15, 0, 42, (0, "#FFFFFF"), (.6, "#E4EAF3"), (1, "#AAB6C9"))
DCLOUD = lin(0, 6, 0, 32, (0, "#D4DBE6"), (1, "#6F7C92"))

def sun(scale=1.0, dx=0, dy=0):
    s = scale
    def t(v, o):
        return v * s + o
    rays = []
    for a in range(0, 360, 45):
        rays.append(G(a, t(24, dx), t(24, dy), P(rrect(t(22, dx), t(1.5, dy), 4 * s, 9 * s, 2 * s),
                                                  lin(0, t(1.5, dy), 0, t(10.5, dy), (0, "#FFE680"), (1, "#F29100")))))
    return rays + [
        P(circle(t(24, dx), t(24, dy), 11.5 * s), rad(t(20, dx), t(19.5, dy), 15 * s, (0, "#FFFBD2"), (.45, "#FFD84A"), (1, "#F08C00"))),
        P(ellipse(t(20, dx), t(19, dy), 5 * s, 3.2 * s), HL, .6),
    ]

def moon(scale=1.0, dx=0, dy=0):
    """The crescent of ICONS["moon"], scaled and moved like sun() (without its sparkle), for partly-cloudy nights."""
    s = scale
    def t(x, y):
        return f"{x * s + dx:g},{y * s + dy:g}"
    return [
        P(f"M{t(39, 30.5)}A{17 * s:g},{17 * s:g} 0 0 1 {t(17.5, 7)} {18 * s:g},{18 * s:g} 0 1 0 {t(39, 30.5)}z",
          rad(16 * s + dx, 16 * s + dy, 30 * s, (0, "#F6EEFF"), (.5, "#B893FF"), (1, "#6A3DD2"))),
        G(20, 14 * s + dx, 20 * s + dy, P(ellipse(14 * s + dx, 20 * s + dy, 3 * s, 6 * s), HL, .45)),
    ]

# ---------- icons ----------

ICONS = {}

ICONS["sun"] = sun()

ICONS["bulb"] = [
    P("M24,3a14,14 0 0 0 -8.6,25c1.4,1.2 2.1,2.6 2.1,5h13c0,-2.4 .7,-3.8 2.1,-5A14,14 0 0 0 24,3z",
      rad(20, 12, 22, (0, "#FFFDF0"), (.5, "#FFE27A"), (1, "#EEA300"))),
    S("M20,27l2,-6 2,6 2,-6 2,6", "#C96A00", 1.4),
    G(-22, 18.5, 12, P(ellipse(18.5, 12, 3.6, 6), HL, .6)),
    P(rrect(17.5, 33, 13, 9, 2), metal(17.5, 30.5)),
    S("M17.5,36h13M17.5,39h13", "#6A6A6A", 1),
    P(rrect(21, 42, 6, 3.5, 1.6), "#4A4A4A"),
]

ICONS["lamp"] = [
    P(ellipse(24, 26, 14, 4), "#FFF1A6", .75),
    P("M14,5h20l7,18H7z", lin(7, 5, 41, 23, (0, "#FFF6DD"), (.6, "#F0CC88"), (1, "#C4924A"))),
    P("M16,7h5l-4.5,14H11z", HL, .45),
    P(rrect(22.8, 23, 2.6, 16, 1), metal(22.8, 25.4)),
    P(ellipse(24, 41, 10, 3.6), metal(14, 34)),
]

ICONS["ceiling"] = [
    S("M24,2v9", "#8A8A8A", 1.6),
    P(ellipse(24, 33, 17, 6), "#FFF1A6", .55),
    P("M9,28a15,15 0 0 1 30,0z", lin(9, 13, 39, 28, (0, "#FFF6DD"), (.6, "#F0CC88"), (1, "#C4924A"))),
    P(rrect(8, 27, 32, 3, 1.5), metal(8, 40)),
    P(ellipse(24, 31, 6, 3), rad(24, 31, 6, (0, "#FFFFFF"), (1, "#FFD84A"))),
    P("M14,24a10,10 0 0 1 6,-8", "#FFFFFF", 0),
    G(-35, 17, 20, P(ellipse(17, 20, 2.4, 5), HL, .5)),
    P(rrect(21, 10, 6, 4, 1.5), metal(21, 27)),
]

ICONS["switch"] = [
    P(rrect(8, 4, 32, 40, 7), white(8, 4, 40, 44)),
    P(rrect(14.5, 10, 19, 28, 4), "#C7CED8"),
    P(rrect(16.5, 12, 15, 24, 3), white(16.5, 12, 31.5, 36)),
    P(rrect(17.5, 13, 13, 9, 2.5), HL, .85),
    P(circle(24, 31, 1.7), "#FFAE3B"),
]

ICONS["plug"] = [
    P(rrect(5, 5, 38, 38, 10), white(5, 5, 43, 43)),
    P(circle(24, 24, 13), "#CFD5DE"),
    P(circle(24, 24, 11), white(13, 13, 35, 35)),
    P(circle(19, 24, 2.5), "#3F444C"), P(circle(29, 24, 2.5), "#3F444C"),
    P(ellipse(15, 11, 6, 2.4), HL, .8),
]

ICONS["fan"] = [
    G(0, 24, 24, P(ellipse(24, 13, 6.5, 10.5), rad(22, 8, 14, (0, "#E6FEFF"), (.5, "#46D6EA"), (1, "#0C7F9E")))),
    G(120, 24, 24, P(ellipse(24, 13, 6.5, 10.5), rad(22, 8, 14, (0, "#E6FEFF"), (.5, "#46D6EA"), (1, "#0C7F9E")))),
    G(240, 24, 24, P(ellipse(24, 13, 6.5, 10.5), rad(22, 8, 14, (0, "#E6FEFF"), (.5, "#46D6EA"), (1, "#0C7F9E")))),
    P(ellipse(21.5, 9, 2, 4.5), HL, .6),
    P(circle(24, 24, 5.5), metal(18.5, 29.5)),
    P(circle(22.8, 22.6, 1.6), HL, .8),
]

ICONS["heater"] = [
    P(rrect(11, 3, 26, 42, 11), white(11, 3, 37, 45)),
    P(rrect(11, 14, 26, 3, 0), "#A9B1BE"),
    P("M24,21c-4.5,5.5 -5.6,8 -5.6,10.6a5.6,5.6 0 0 0 11.2,0c0,-2.6 -1.1,-5.1 -5.6,-10.6z",
      lin(0, 21, 0, 37, (0, "#FFF2A8"), (.5, "#FF9A3C"), (1, "#E23F1C"))),
    P("M24,28c-1.7,2.2 -2.2,3.2 -2.2,4.2a2.2,2.2 0 0 0 4.4,0c0,-1 -.5,-2 -2.2,-4.2z", "#FFF6C4"),
    P(rrect(14.5, 6, 4, 34, 2), HL, .65),
]

ICONS["moon"] = [
    P("M39,30.5A17,17 0 0 1 17.5,7 18,18 0 1 0 39,30.5z", rad(16, 16, 30, (0, "#F6EEFF"), (.5, "#B893FF"), (1, "#6A3DD2"))),
    G(20, 14, 20, P(ellipse(14, 20, 3, 6), HL, .45)),
    P("M34,6l1.4,3.2 3.2,1.4 -3.2,1.4 -1.4,3.2 -1.4,-3.2 -3.2,-1.4 3.2,-1.4z", "#FFF1A8"),
]

ICONS["bed"] = [
    P(rrect(5, 12, 9, 28, 3), wood(12, 40)),
    P(rrect(5, 26, 38, 10, 3), wood(26, 36)),
    P(rrect(14, 19, 11, 8, 3.5), white(14, 19, 25, 27)),
    P(rrect(21, 21, 22, 9, 3), lin(0, 21, 0, 30, (0, "#9CC8FF"), (1, "#3E77D6"))),
    P(rrect(22, 22, 18, 2.5, 1.2), HL, .45),
    P(rrect(6, 36, 3, 5, 1), "#6B3F1D"), P(rrect(39, 36, 3, 5, 1), "#6B3F1D"),
    P(rrect(6.5, 14, 2, 20, 1), HL, .35),
]

ICONS["sofa"] = [
    P(rrect(9, 12, 30, 16, 6), lin(0, 12, 0, 28, (0, "#F2A86A"), (1, "#B8612A"))),
    P(rrect(8, 25, 32, 10, 4), lin(0, 25, 0, 35, (0, "#FFC28C"), (1, "#C46A2E"))),
    P(rrect(3, 21, 9, 17, 4.5), lin(0, 21, 0, 38, (0, "#F2A86A"), (1, "#A9541F"))),
    P(rrect(36, 21, 9, 17, 4.5), lin(0, 21, 0, 38, (0, "#F2A86A"), (1, "#A9541F"))),
    P(rrect(12, 14, 24, 3, 1.5), HL, .4),
    P(rrect(6, 38, 3, 4, 1), "#5A3416"), P(rrect(39, 38, 3, 4, 1), "#5A3416"),
]

ICONS["kitchen"] = [
    S("M18,12c-2,-3 2,-4 0,-7M24,12c-2,-3 2,-4 0,-7M30,12c-2,-3 2,-4 0,-7", "#FFFFFF", 1.6, .7),
    P(rrect(8, 19, 32, 21, 6), lin(0, 19, 0, 40, (0, "#FF8A73"), (1, "#B8271A"))),
    P(rrect(6, 16, 36, 5, 2.5), metal(6, 42)),
    P(rrect(21, 12.5, 6, 4, 2), metal(21, 27)),
    P(rrect(2, 23, 7, 3.5, 1.7), "#3F3F3F"), P(rrect(39, 23, 7, 3.5, 1.7), "#3F3F3F"),
    P(rrect(11, 23, 4, 13, 2), HL, .45),
]

ICONS["dining"] = [
    P(rrect(9, 24, 5, 18, 2.5), lin(0, 24, 0, 42, (0, "#B97A3E"), (1, "#6E3F18"))),
    P(rrect(34, 24, 5, 18, 2.5), lin(0, 24, 0, 42, (0, "#B97A3E"), (1, "#6E3F18"))),
    P(rrect(4, 20, 40, 7, 3.5), wood(20, 27)),
    P(rrect(7, 21.3, 34, 1.8, 0.9), HL, .4),
    P(ellipse(24, 15.5, 8, 2.6), white(16, 13, 32, 18)),
    P(ellipse(24, 15, 4.6, 1.3), "#C9D1DC"),
    P(rrect(8, 10, 5, 8, 2), lin(0, 10, 0, 18, (0, "#FFFFFF"), (1, "#A9B1BE"))),
]

ICONS["bath"] = [
    P("M10,24V11a4,4 0 0 1 8,0", "#FFFFFF", 0),
    S("M11,24V11a4,4 0 0 1 8,0v2", "#BFC5CC", 2.6),
    P(ellipse(24, 23, 20, 3.5), lin(0, 20, 0, 26, (0, "#BFE9FF"), (1, "#4AA3FF"))),
    P("M3,24h42v4a10,10 0 0 1 -10,10H13A10,10 0 0 1 3,28z", white(3, 24, 45, 38)),
    P(circle(30, 18, 3), HL, .75), P(circle(36, 15, 2), HL, .6), P(circle(25, 15, 1.6), HL, .6),
    P(rrect(11, 38, 4, 5, 1.5), "#9AA3AF"), P(rrect(33, 38, 4, 5, 1.5), "#9AA3AF"),
    P(rrect(6, 27, 30, 2.5, 1.2), HL, .6),
]

ICONS["plant"] = [
    G(-30, 17, 18, P(ellipse(17, 18, 5, 11), lin(12, 8, 22, 28, (0, "#A6F07A"), (1, "#2E9A3A")))),
    G(30, 31, 18, P(ellipse(31, 18, 5, 11), lin(26, 8, 36, 28, (0, "#A6F07A"), (1, "#2E9A3A")))),
    P(ellipse(24, 14, 4.5, 11), lin(20, 3, 28, 25, (0, "#C2F59A"), (1, "#3BAA45"))),
    P("M12,27h24l-3,16H15z", lin(0, 27, 0, 43, (0, "#F0A070"), (1, "#A8532A"))),
    P(rrect(10, 25, 28, 5, 2), lin(0, 25, 0, 30, (0, "#F7B587"), (1, "#C0683A"))),
    P(rrect(15, 31, 3, 9, 1.5), HL, .35),
]

ICONS["clock"] = [
    P(circle(24, 24, 20), metal(4, 44)),
    P(circle(24, 24, 16.5), white(7, 7, 41, 41)),
    S("M24,11v2.5M24,34.5v2.5M11,24h2.5M34.5,24h2.5", "#7A8392", 1.6),
    S("M24,24V15", "#2B2F36", 2.4), S("M24,24l6.5,4", "#2B2F36", 2.4),
    P(circle(24, 24, 2), "#E2402A"),
    G(-35, 15, 15, P(ellipse(15, 15, 6, 2.6), HL, .7)),
]

ICONS["ac"] = [
    P(rrect(4, 9, 40, 18, 6), white(4, 9, 44, 27)),
    P(rrect(8, 22, 32, 2.5, 1.2), "#B4BCC8"),
    P(rrect(7, 11.5, 26, 3, 1.5), HL, .9),
    P(circle(38, 15, 1.4), "#46D6EA"),
    S("M13,31c0,3 3,3 3,6s-3,3 -3,6M24,31c0,3 3,3 3,6s-3,3 -3,6M35,31c0,3 3,3 3,6s-3,3 -3,6", "#5FE3F5", 2.2, .9),
]

ICONS["curtain"] = [
    P(rrect(9, 8, 30, 32, 2), lin(0, 8, 0, 40, (0, "#CDEBFF"), (1, "#6FA8DC"))),
    P("M6,7h11c0,10 -1,22 3,34H6z", lin(6, 0, 20, 0, (0, "#B07BE8"), (.5, "#E4C6FF"), (1, "#7A44C4"))),
    P("M42,7H31c0,10 1,22 -3,34h14z", lin(28, 0, 42, 0, (0, "#7A44C4"), (.5, "#E4C6FF"), (1, "#B07BE8"))),
    P(rrect(3, 4, 42, 4, 2), metal(3, 45)),
    P(circle(4, 6, 2.4), "#D9B45A"), P(circle(44, 6, 2.4), "#D9B45A"),
]

ICONS["tv"] = [
    P(rrect(3, 7, 42, 28, 4), "#23262D"),
    P(rrect(6, 10, 36, 22, 2), lin(6, 10, 42, 32, (0, "#5AB0FF"), (.55, "#5B4BD6"), (1, "#C04FD0"))),
    P("M6,10h20l-11,22H6z", HL, .18),
    P(rrect(20, 35, 8, 4, 1), metal(20, 28)),
    P(rrect(13, 39, 22, 3, 1.5), metal(13, 35)),
]

ICONS["door"] = [
    P(rrect(10, 3, 28, 42, 3), wood(3, 45)),
    P(rrect(14, 7, 20, 14, 2), "#000000", .18),
    P(rrect(14, 25, 20, 16, 2), "#000000", .18),
    P(circle(32, 26, 2.4), rad(31, 25, 4, (0, "#FFF1B0"), (1, "#C28A1A"))),
    P(rrect(12, 5, 3, 38, 1.5), HL, .3),
]

ICONS["lock"] = [
    S("M16,22v-6a8,8 0 0 1 16,0v6", "#AEB4BC", 4.5),
    S("M17.5,21v-5a6.5,6.5 0 0 1 6.5,-6.5", "#FFFFFF", 1.4, .55),
    P(rrect(10, 21, 28, 23, 6), gold(21, 44)),
    P(circle(24, 30, 3), "#5A3A0A"),
    P(rrect(22.6, 31, 2.8, 7, 1.4), "#5A3A0A"),
    P(rrect(13, 23, 22, 3, 1.5), HL, .5),
]

ICONS["camera"] = [
    P(rrect(20, 32, 6, 10, 2), metal(20, 26)),
    P(rrect(12, 40, 22, 4, 2), metal(12, 34)),
    G(-12, 24, 20, P(rrect(5, 12, 34, 16, 6), white(5, 12, 39, 28)),
      P(circle(33, 20, 5.5), "#1E2229"),
      P(circle(33, 20, 3.4), rad(32, 19, 4, (0, "#9CE3FF"), (1, "#1D5FBF"))),
      P(circle(31.8, 18.8, 1.1), HL, .9),
      P(rrect(8, 14, 18, 3, 1.5), HL, .8),
      P(circle(10, 23, 1.2), "#FF4D4D")),
]

ICONS["sensor"] = [
    P(rrect(19, 3, 10, 32, 5), white(19, 3, 29, 35)),
    P(circle(24, 37, 8), rad(22, 35, 9, (0, "#FFB0A0"), (.5, "#F0412A"), (1, "#A8160A"))),
    P(rrect(22, 14, 4, 22, 2), lin(0, 14, 0, 36, (0, "#FF7A66"), (1, "#C21E0E"))),
    S("M29,10h3M29,15h3M29,20h3M29,25h3", "#9AA3AF", 1.4),
    P(rrect(20.5, 5, 2.5, 26, 1.2), HL, .7),
    P(circle(21.5, 35, 1.8), HL, .6),
]

ICONS["water"] = [
    P("M24,3c8,10 13,17 13,24a13,13 0 0 1 -26,0c0,-7 5,-14 13,-24z", rad(20, 22, 22, (0, "#D9F4FF"), (.5, "#46A9FF"), (1, "#1050C8"))),
    G(-20, 18, 28, P(ellipse(18, 28, 3, 7), HL, .55)),
    P(circle(29, 34, 1.8), HL, .45),
]

ICONS["power"] = [
    P(circle(24, 24, 20), rad(20, 18, 26, (0, "#6A6F78"), (1, "#1F2228"))),
    P(circle(24, 24, 17), rad(22, 20, 22, (0, "#4A4F58"), (1, "#25282E"))),
    S("M24,13v10M16.5,17.5a10,10 0 1 0 15,0", "#7CF0FF", 3),
    G(-30, 16, 14, P(ellipse(16, 14, 6, 2.4), HL, .35)),
]

ICONS["generic"] = [
    S("M17,4v6M24,4v6M31,4v6M17,38v6M24,38v6M31,38v6M4,17h6M4,24h6M4,31h6M38,17h6M38,24h6M38,31h6", "#E2B24A", 2.4),
    P(rrect(9, 9, 30, 30, 6), lin(9, 9, 39, 39, (0, "#5E6A7A"), (1, "#252B34"))),
    P(rrect(15, 15, 18, 18, 3), lin(15, 15, 33, 33, (0, "#7DE3FF"), (1, "#2A78D6"))),
    P(rrect(11, 11, 20, 3, 1.5), HL, .3),
]

# ---------- weather ----------

ICONS["w_partly"] = sun(0.62, -2, -2) + [
    P(CLOUD.replace("M11,42", "M14,42").replace("A11.5,11.5 0 0 0 12.4,27 7.6,7.6 0 0 0 11,42z", "A11.5,11.5 0 0 0 15.4,27 7.6,7.6 0 0 0 14,42z").replace("h22", "h22"), CLOUD_FILL),
    P(ellipse(24, 29, 6, 2.2), HL, .9),
]
ICONS["w_partly_night"] = moon(0.62, -2, -2) + ICONS["w_partly"][-2:]
ICONS["w_cloud"] = [
    P("M20,30h18a7,7 0 0 0 1,-13.9A9.5,9.5 0 0 0 21,17.5 6.3,6.3 0 0 0 20,30z", DCLOUD),
    P(CLOUD, CLOUD_FILL),
    P(ellipse(21, 29, 6, 2.2), HL, .9),
]
ICONS["w_rain"] = [
    P(CLOUD_HI, DCLOUD),
    P(ellipse(21, 19, 6, 2.2), HL, .6),
    P(drop_path(15, 35), lin(0, 35, 0, 42, (0, "#D4F1FF"), (1, "#2F8CFF"))),
    P(drop_path(24, 37), lin(0, 37, 0, 44, (0, "#D4F1FF"), (1, "#2F8CFF"))),
    P(drop_path(33, 35), lin(0, 35, 0, 42, (0, "#D4F1FF"), (1, "#2F8CFF"))),
]
ICONS["w_snow"] = [
    P(CLOUD_HI, CLOUD_FILL),
    P(ellipse(21, 19, 6, 2.2), HL, .9),
    P(circle(15, 38, 2.2), "#FFFFFF"), P(circle(24, 42, 2.2), "#FFFFFF"), P(circle(33, 38, 2.2), "#FFFFFF"),
    P(circle(19.5, 45, 1.5), "#E6F4FF"), P(circle(28.5, 46, 1.5), "#E6F4FF"),
]
ICONS["w_bolt"] = [
    P(CLOUD_HI, lin(0, 6, 0, 32, (0, "#9AA4B4"), (1, "#3E4757"))),
    P(ellipse(21, 19, 6, 2.2), HL, .35),
    P("M26,29l-7,9h5l-3,8 9,-11h-5l3,-6z", lin(0, 29, 0, 46, (0, "#FFF6A0"), (1, "#F2A000"))),
]
ICONS["w_fog"] = [
    P(CLOUD.replace("42", "32", 1).replace("A11.5,11.5 0 0 0 12.4,27 7.6,7.6 0 0 0 11,42z", "A11.5,11.5 0 0 0 12.4,17 7.6,7.6 0 0 0 11,32z").replace("a8.5,8.5 0 0 0 1.3,-16.9", "a8.5,8.5 0 0 0 1.3,-16.9"), CLOUD_FILL),
    P(rrect(6, 35, 36, 3.5, 1.75), "#D7DEE8", .9),
    P(rrect(10, 41, 28, 3.5, 1.75), "#C3CCD8", .8),
]

def _vacuum(black=False, cx=24, cy=24, rx=20, ry=8.5, h=9, tx=4.5):
    """The robot vacuum (X20+) in 3/4 view, facing left: the dark front bumper on the left, the lidar turret
    toward the back on the right. White like the X20+, or the same robot in black (a choice in the app)."""
    if black:
        wall = ((0, "#121418"), (.3, "#3E444E"), (.6, "#1A1D22"), (.85, "#2E333A"), (1, "#0F1114"))
        bump = ((0, "#07080A"), (.5, "#000000"), (1, "#0B0C0F"))
        seam, top_c, rim, hl = "#5E6673", ((0, "#5C636E"), (.5, "#252930"), (1, "#101215")), "#A9B2BF", .12
        tur_wall, tur_top = ((0, "#0E1013"), (.5, "#3A4049"), (1, "#0C0E10")), ((0, "#4A505A"), (1, "#15171B"))
    else:
        wall = ((0, "#C9CED6"), (.3, "#F4F6F9"), (.65, "#D3D8DF"), (1, "#8E96A2"))
        bump = ((0, "#3A404A"), (.5, "#20242A"), (1, "#2C3138"))
        seam, top_c, rim, hl = "#7C8591", ((0, "#FFFFFF"), (.6, "#E6E9EE"), (1, "#BCC3CD")), "#FFFFFF", .25
        tur_wall, tur_top = ((0, "#2B3038"), (.4, "#555C67"), (1, "#22262C")), ((0, "#FFFFFF"), (1, "#C7CDD6"))
    x0 = cx - rx
    def arc(t0, t1, dy, n=14):
        return [(cx + rx * math.cos(math.radians(t0 + (t1 - t0) * i / n)),
                 cy + dy + ry * math.sin(math.radians(t0 + (t1 - t0) * i / n))) for i in range(n + 1)]
    poly = lambda pts: "M" + "L".join(f"{x:.2f},{y:.2f}" for x, y in pts)
    top, bot = arc(180, 128, 1.8), arc(128, 180, h - 2)
    (ex1, ey1), (ex2, ey2) = top[-1], bot[0]
    bumper = poly(top) + f"A1.6,{(ey2 - ey1) / 2:.2f} 0 0 1 {ex2:.2f},{ey2:.2f}" + "L" + poly(bot)[1:] + "z"
    tc = cx + tx
    return [
        P(ellipse(cx, cy + h + 4.5, rx, 3.4), "#000000", .32),
        P(f"M{x0},{cy}v{h}a{rx},{ry} 0 0 0 {2*rx},0v{-h}z",
          lin(x0, 0, x0 + 2*rx, 0, *wall)),
        P(bumper, lin(x0, 0, cx - 6, 0, *bump)),
        S(poly(arc(176, 134, 2.8, 10)), "#9FB4C8", .7, .6),
        S(f"M{x0+.6},{cy+h-.4}a{rx-.6},{ry-.3} 0 0 0 {2*rx-1.2},0", seam, 1.1, .9),
        P(ellipse(cx, cy, rx, ry), rad(cx - 8, cy - 4, 26, *top_c)),
        S(f"M{x0+.3},{cy}a{rx-.3},{ry} 0 0 1 {2*rx-.6},0a{rx-.3},{ry} 0 0 1 {-(2*rx-.6)},0", rim, .9, .55),
        P(ellipse(cx - 8, cy - 2.6, 7, 2), HL, hl),
        P(f"M{tc-7},{cy-5}v4.2a7,2.9 0 0 0 14,0v-4.2z",
          lin(tc - 7, 0, tc + 7, 0, *tur_wall)),
        P(ellipse(tc, cy - 5, 7, 2.9), rad(tc - 3, cy - 6, 8, *tur_top)),
        S(f"M{tc-6.8},{cy-5}a6.8,2.8 0 0 1 13.6,0a6.8,2.8 0 0 1 -13.6,0", rim, .8, .5),
    ]

ICONS["vacuum"] = _vacuum()
ICONS["vacuum_black"] = _vacuum(black=True)


PICKER = ["bulb", "ceiling", "lamp", "switch", "bed", "sofa", "kitchen", "dining", "bath", "plant", "plug",
          "clock", "heater", "ac", "fan", "curtain", "tv", "door", "lock", "camera", "sensor",
          "water", "power", "sun", "moon", "generic"]

# ---------- writers ----------

def _hex_alpha(color, alpha):
    a = max(0, min(255, round(alpha * 255)))
    return f"#{a:02X}{color[1:]}"

def vd_fill_attr(fill, alpha):
    if isinstance(fill, str):
        return f' android:fillColor="{fill}"' + (f' android:fillAlpha="{alpha:g}"' if alpha != 1 else ""), ""
    kind, g, stops = fill
    items = "".join(f'<item android:offset="{o:g}" android:color="{c}"/>' for o, c in stops)
    if kind == "lin":
        geo = f'android:type="linear" android:startX="{g[0]:g}" android:startY="{g[1]:g}" android:endX="{g[2]:g}" android:endY="{g[3]:g}"'
    else:
        geo = f'android:type="radial" android:centerX="{g[0]:g}" android:centerY="{g[1]:g}" android:gradientRadius="{g[2]:g}"'
    extra = f' android:fillAlpha="{alpha:g}"' if alpha != 1 else ""
    return extra, f'<aapt:attr name="android:fillColor"><gradient {geo}>{items}</gradient></aapt:attr>'

def to_vd(items, ind="    "):
    out = []
    for it in items:
        if it[0] == "path":
            _, d, fill, alpha = it
            if alpha == 0:
                continue
            attrs, child = vd_fill_attr(fill, alpha)
            if child:
                out.append(f'{ind}<path android:pathData="{d}"{attrs}>{child}</path>')
            else:
                out.append(f'{ind}<path android:pathData="{d}"{attrs}/>')
        elif it[0] == "stroke":
            _, d, color, w, alpha = it
            a = f' android:strokeAlpha="{alpha:g}"' if alpha != 1 else ""
            out.append(f'{ind}<path android:pathData="{d}" android:strokeColor="{color}" android:strokeWidth="{w:g}"'
                       f' android:strokeLineCap="round" android:strokeLineJoin="round"{a}/>')
        else:
            _, ang, cx, cy, kids = it
            out.append(f'{ind}<group android:rotation="{ang:g}" android:pivotX="{cx:g}" android:pivotY="{cy:g}">')
            out.extend(to_vd(kids, ind + "    "))
            out.append(f"{ind}</group>")
    return out

def vector_xml(items):
    body = "\n".join(to_vd(items))
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- Generated by tools/gen_icons3d.py. Full colour: do not tint. -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    xmlns:aapt="http://schemas.android.com/aapt"\n'
            '    android:width="48dp" android:height="48dp"\n'
            '    android:viewportWidth="48" android:viewportHeight="48">\n'
            f"{body}\n</vector>\n")

_gid = [0]

def to_svg(items, defs):
    out = []
    for it in items:
        if it[0] == "path":
            _, d, fill, alpha = it
            if alpha == 0:
                continue
            if isinstance(fill, str):
                f = fill
            else:
                _gid[0] += 1
                gid = f"g{_gid[0]}"
                kind, g, stops = fill
                st = "".join(f'<stop offset="{o}" stop-color="{c}"/>' for o, c in stops)
                if kind == "lin":
                    defs.append(f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{g[0]}" y1="{g[1]}" x2="{g[2]}" y2="{g[3]}">{st}</linearGradient>')
                else:
                    defs.append(f'<radialGradient id="{gid}" gradientUnits="userSpaceOnUse" cx="{g[0]}" cy="{g[1]}" r="{g[2]}">{st}</radialGradient>')
                f = f"url(#{gid})"
            out.append(f'<path d="{d}" fill="{f}" fill-opacity="{alpha}"/>')
        elif it[0] == "stroke":
            _, d, color, w, alpha = it
            out.append(f'<path d="{d}" fill="none" stroke="{color}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round" stroke-opacity="{alpha}"/>')
        else:
            _, ang, cx, cy, kids = it
            out.append(f'<g transform="rotate({ang} {cx} {cy})">' + "".join(to_svg(kids, defs)) + "</g>")
    return out

def main():
    here = os.path.dirname(os.path.abspath(__file__))
    root = os.path.dirname(here)
    dr = os.path.join(root, "res", "drawable")
    names = PICKER + ["vacuum", "vacuum_black", "w_partly", "w_partly_night", "w_cloud", "w_rain", "w_snow", "w_bolt", "w_fog"]
    for n in names:
        with open(os.path.join(dr, f"ic3_{n}.xml"), "w") as f:
            f.write(vector_xml(ICONS[n]))
    cells = []
    for n in names:
        defs = []
        body = "".join(to_svg(ICONS[n], defs))
        cells.append(f'<figure><svg viewBox="0 0 48 48" width="96" height="96"><defs>{"".join(defs)}</defs>{body}</svg>'
                     f"<figcaption>{n}</figcaption></figure>")
    os.makedirs(os.path.join(root, "out"), exist_ok=True)
    with open(os.path.join(root, "out", "icons3d.html"), "w") as f:
        f.write('<!doctype html><meta charset="utf-8"><style>body{margin:0;padding:16px;display:flex;flex-wrap:wrap;gap:10px;'
                'background:#2a1d13;font:12px sans-serif;color:#eee}figure{margin:0;padding:8px;border-radius:14px;'
                'background:rgba(255,255,255,.1);text-align:center}</style>' + "".join(cells))
    print(f"wrote {len(names)} icons")

if __name__ == "__main__":
    main()
