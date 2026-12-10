package com.elchanan.smarthome;

public class AquaSimTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    static void run(AquaSim s, float sec) { for (int i = 0; i < (int) (sec * 60); i++) s.step(1f / 60f); }

    /** Drops food right in front of a fish until it has eaten `n` times. */
    static void feed(AquaSim s, AquaSim.Fish f, int n) {
        for (int k = 0; k < n; k++) {
            int fed = f.fed, stage = f.stage;
            f.hunger = 20f;
            s.money += AquaSim.FOOD_COST;
            s.tap(f.x + f.face * 40f, f.y);
            for (int i = 0; i < 600 && f.fed == fed && f.stage == stage; i++) s.step(1f / 60f);
        }
    }

    public static void main(String[] a) {
        // calm: a fish that is never fed does not die
        AquaSim calm = AquaSim.start(1700f, 1, false);
        run(calm, 60f);
        check(calm.countAliveFish() == 2, "calm: fish live without food, " + calm.countAliveFish());
        check(calm.invader == null, "calm: no invader");

        // challenge: unfed fish starve
        AquaSim hard = AquaSim.start(1700f, 1, true);
        hard.invaderT = 1e9f;
        run(hard, 40f);
        check(hard.countAliveFish() == 0, "challenge: unfed fish die, " + hard.countAliveFish());

        // growth after 3 meals, then 5
        AquaSim g = AquaSim.start(1700f, 2, false);
        AquaSim.Fish f = g.fish.get(0);
        g.fish.remove(1);
        feed(g, f, 3);
        check(f.stage == 1, "grows to medium after 3 meals, stage " + f.stage);
        feed(g, f, 5);
        check(f.stage == 2, "grows to big after 5 more, stage " + f.stage);

        // a grown fish drops coins, and a coin on the sand is gone after a while
        f.hunger = 0f;
        f.coinT = 0.01f;
        run(g, 0.2f);
        check(!g.coins.isEmpty(), "big fish drops a coin");
        AquaSim.Coin c = g.coins.get(0);
        check(c.kind == AquaSim.SILVER, "big zarzir drops silver");
        int before = g.money;
        g.tap(c.x, c.y);
        check(g.money == before + AquaSim.COIN_VALUE[AquaSim.SILVER], "tap picks the coin up");
        g.dropCoin(AquaSim.COPPER, 500f, 800f);
        f.coinT = 1e9f;
        run(g, 12f);
        check(g.coins.isEmpty(), "coin on the sand disappears");

        // the shop
        AquaSim shop = AquaSim.start(1700f, 3, false);
        shop.money = 50;
        check(!shop.buy(AquaSim.BUY_ZARZIR), "no buying without money");
        check(shop.fish.size() == 2, "nothing added");
        shop.money = 1000;
        check(shop.buy(AquaSim.BUY_LANTERN) && shop.money == 250, "buy lantern fish");
        check(shop.fish.get(2).kind == AquaSim.LANTERN, "lantern fish added");

        // the lantern fish drops more coins in the dark
        int light = lanternCoins(false), dark = lanternCoins(true);
        check(dark > light, "lantern: more coins in the dark, " + light + " vs " + dark);

        // food costs money; no food without it
        AquaSim fd = AquaSim.start(1700f, 4, false);
        fd.money = 3;
        check(fd.tap(500f, 400f) == AquaSim.EV_DENY && fd.pellets.isEmpty(), "no food without money");

        // the invader leaves after 12 taps and drops coins
        AquaSim inv = AquaSim.start(1700f, 5, true);
        inv.spawnInvader();
        run(inv, 3f);
        int hits = 0;
        for (int i = 0; i < 40 && inv.invader != null && !inv.invader.fleeing(); i++) {
            if (inv.tap(inv.invader.x, inv.invader.y) == AquaSim.EV_HIT) hits++;
            inv.step(1f / 60f);
        }
        check(hits == 12, "invader flees after 12 hits, " + hits);
        run(inv, 3f);
        check(inv.invader == null, "invader gone");
        check(inv.coins.size() >= 1 || inv.money > 200, "invader drops coins");

        // determinism
        AquaSim d1 = AquaSim.start(1700f, 9, true), d2 = AquaSim.start(1700f, 9, true);
        run(d1, 10f);
        run(d2, 10f);
        check(d1.fish.size() == d2.fish.size() && d1.fish.get(0).x == d2.fish.get(0).x, "same seed, same game");

        // sounds render
        for (int k = 0; k < AquaSfx.COUNT; k++) check(AquaSfx.pcm(k).length > 100, "sound " + k);
        byte[] w = AquaSfx.wav(AquaSfx.mix(new int[]{AquaSfx.PICK}, new float[]{0.1f}, 1f));
        check(w.length == 44 + AquaSfx.RATE * 2 && w[0] == 'R', "wav");

        if (fails > 0) { System.out.println(fails + " AquaSim checks failed"); System.exit(1); }
        System.out.println("AquaSim ok");
    }

    static int lanternCoins(boolean dark) {
        AquaSim s = new AquaSim(1700f, 7);
        AquaSim.Fish l = s.addFish(AquaSim.LANTERN, 800f, 400f);
        s.dark = dark;
        int n = 0;
        for (int i = 0; i < 60 * 60; i++) {
            l.hunger = 0f;
            int before = s.coins.size();
            s.step(1f / 60f);
            if (s.coins.size() > before) n++;
        }
        return n;
    }
}
