package com.elchanan.smarthome;

import java.util.Calendar;

/** Pure-logic tests of the school menu (package com.elchanan.smarthome: the classes are package-private). */
public class SchoolMenuTest {
    static int failed;

    static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    public static void main(String[] a) {
        SchoolMenu m = new SchoolMenu();
        SchoolMenu.Child x = m.addChild("ילד א");
        SchoolMenu.Child y = m.addChild("ילד ב");
        y.meals[0] = false;
        check(!x.id.equals(y.id), "school: ids differ");
        check(x.has(0, 0) && x.has(4, 1) && !x.has(5, 0), "school: new child has Sunday-Thursday, no Friday");
        check(!y.has(0, 0) && y.has(0, 1), "school: meal off for a child");

        check(m.missing(0) == 3 && m.missing(5) == 0, "school: missing counts only the meals that exist");
        SchoolMenu.Cell c = new SchoolMenu.Cell();
        c.items.add("פיתה עם גבינה");
        c.items.add("ירקות");
        m.put(x.id, 0, 0, c);
        SchoolMenu.Cell off = new SchoolMenu.Cell();
        off.off = true;
        m.put(x.id, 0, 1, off);
        check(m.missing(0) == 1, "school: filled and 'nothing to prepare' are not missing");
        m.put(y.id, 0, 1, new SchoolMenu.Cell());
        check(m.cell(y.id, 0, 1) == null, "school: an empty cell is not stored");

        m.touch("ירקות");
        m.touch("פומלה");
        m.know("אוכמניות");
        m.know("פומלה");
        check(m.recent.size() == 3 && m.recent.get(0).equals("פומלה") && m.recent.get(2).equals("אוכמניות"), "school: recent order");
        for (int i = 0; i < 60; i++) m.touch("פריט " + i);
        check(m.recent.size() == SchoolMenu.RECENT_MAX && m.recent.get(0).equals("פריט 59"), "school: recent is capped");

        SchoolMenu back = SchoolMenu.fromJson(m.toJson());
        check(back.children.size() == 2 && back.children.get(1).name.equals("ילד ב") && !back.children.get(1).meals[0], "school: children survive a round trip");
        check(back.cell(x.id, 0, 0) != null && back.cell(x.id, 0, 0).items.size() == 2, "school: items survive a round trip");
        check(back.cell(x.id, 0, 1) != null && back.cell(x.id, 0, 1).off, "school: 'nothing to prepare' survives a round trip");
        SchoolMenu.Child z = back.addChild("ילד ג");
        check(!z.id.equals(x.id) && !z.id.equals(y.id), "school: ids keep counting after a reload");

        back.move(z.id, -1);
        check(back.children.get(1).id.equals(z.id), "school: move earlier");
        back.move(z.id, 5);
        check(back.children.get(1).id.equals(z.id), "school: move past the end does nothing");
        back.clearWeek();
        check(back.weekEmpty() && back.children.size() == 3 && !back.recent.isEmpty(), "school: clearing the week keeps children and recent items");
        // previous week: a clear keeps what was there, a second clear of an empty week keeps it, copy skips what no longer exists
        SchoolMenu w = new SchoolMenu();
        SchoolMenu.Child p = w.addChild("ילד א"), q = w.addChild("ילד ב");
        SchoolMenu.Cell pc = new SchoolMenu.Cell();
        pc.items.add("פסטה");
        w.put(p.id, 1, 1, pc);
        SchoolMenu.Cell qc = new SchoolMenu.Cell();
        qc.items.add("אורז");
        w.put(q.id, 2, 0, qc);
        check(!w.hasPrev(), "school: no previous week at first");
        w.clearWeek();
        check(w.hasPrev() && w.weekEmpty(), "school: clearing keeps the week as the previous one");
        w.clearWeek();
        check(w.hasPrev(), "school: clearing an empty week does not wipe the previous one");
        SchoolMenu again = SchoolMenu.fromJson(w.toJson());
        check(again.hasPrev(), "school: the previous week survives a round trip");
        check(SchoolMenu.fromJson(new SchoolMenu().toJson()).hasPrev() == false, "school: old data without a previous week loads");
        again.removeChild(q.id);
        again.child(p.id).meals[1] = true;
        SchoolMenu.Child r = again.addChild("ילד חדש");
        check(again.copyFromPrev() == 1, "school: copy skips a removed child");
        check(again.cell(p.id, 1, 1) != null && again.cell(p.id, 1, 1).items.get(0).equals("פסטה"), "school: copy brings the cells back");
        check(again.cell(r.id, 1, 1) == null, "school: a child added since gets nothing");
        again.child(p.id).meals[1] = false;
        check(again.copyFromPrev() == 0 && again.weekEmpty(), "school: copy skips a meal the child no longer has");
        check(again.hasPrev(), "school: copying keeps the previous week for another copy");
        SchoolMenu.Cell mid = new SchoolMenu.Cell();
        mid.items.add("חדש");
        again.put(p.id, 0, 0, mid);
        again.copyFromPrev();
        check(again.cell(p.id, 0, 0) == null, "school: copy replaces the current week");

        back.removeChild(x.id);
        check(back.child(x.id) == null && back.children.size() == 2, "school: remove child");

        check(SchoolMenu.fromJson("not json").children.isEmpty(), "school: damaged data gives an empty menu");
        check(SchoolMenu.fromJson("").children.isEmpty() && SchoolMenu.fromJson(null).children.isEmpty(), "school: empty data gives an empty menu");

        int sun = Calendar.SUNDAY, thu = Calendar.THURSDAY, fri = Calendar.FRIDAY, sat = Calendar.SATURDAY;
        check(SchoolMenu.defaultDay(sun, 8) == 0, "school: Sunday morning shows Sunday");
        check(SchoolMenu.defaultDay(sun, 17) == 1, "school: Sunday evening shows Monday");
        check(SchoolMenu.defaultDay(thu, 9) == 4 && SchoolMenu.defaultDay(thu, 18) == 5, "school: Thursday evening shows Friday");
        check(SchoolMenu.defaultDay(fri, 9) == 5 && SchoolMenu.defaultDay(fri, 15) == 0, "school: Friday afternoon shows Sunday");
        check(SchoolMenu.defaultDay(sat, 12) == 0, "school: Saturday shows Sunday");

        System.out.println(failed == 0 ? "SCHOOL PASSED" : failed + " SCHOOL FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
