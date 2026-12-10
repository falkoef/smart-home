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
        // calm: an unfed fish gets sick first, and dies later than in the challenge
        AquaSim calm = AquaSim.start(1700f, 1, false);
        run(calm, 40f);
        check(calm.countAliveFish() == 2 && calm.fish.get(0).sick > 0f, "calm: unfed fish are sick but alive at 40 s, " + calm.countAliveFish());
        check(calm.invader == null, "calm: no invader");
        calm.money = 0;
        AquaSim.Fish c0 = calm.fish.get(0), c1 = calm.fish.get(1);
        run(calm, 50f);
        check(!c0.alive && !c1.alive, "calm: unfed fish die in the end");
        check(calm.countAliveFish() == 1 && calm.fish.get(calm.fish.size() - 1).stage == 0, "calm: an empty tank with no money gets a young zarzir, " + calm.countAliveFish());
        check(!calm.lost, "calm: never lost");
        // challenge: sick sooner
        AquaSim sk = AquaSim.start(1700f, 1, true);
        sk.invaderT = 1e9f;
        run(sk, 20f);
        check(sk.countAliveFish() == 2 && sk.fish.get(0).sick > 0f, "challenge: sick at 20 s, alive");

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
        AquaSim shop = AquaSim.start(1700f, 3, false, 1, 1f);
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
        AquaSim fd = AquaSim.start(1700f, 4, true);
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

        // invaders are a real threat in the challenge: left alone they take fish; a quick player with a strong net loses none
        check(invaderLoss(AquaSim.SHADOW, -1f, 1) >= 1, "an untouched shadow takes a fish");
        check(invaderLoss(AquaSim.SHADOW, 1.2f, 3) == 0, "a quick player with net 3 loses nothing to the shadow");
        check(invaderLoss(AquaSim.WHIRL, -1f, 1) >= 1, "an untouched whirlpool takes a fish");
        check(invaderLoss(AquaSim.WHIRL, 1.2f, 3) == 0, "a quick player with net 3 loses nothing to the whirlpool");
        AquaSim wp = AquaSim.start(1700f, 31, true, 6, 1f);
        wp.invaderT = 1e9f;
        wp.fish.clear();
        AquaSim.Fish med = wp.addFish(AquaSim.ZARZIR, 850f, 450f), big = wp.addFish(AquaSim.ZARZIR, 860f, 455f), lan = wp.addFish(AquaSim.LANTERN, 840f, 445f);
        med.stage = 1;
        big.stage = 2;
        wp.spawnInvader(AquaSim.WHIRL);
        wp.invader.x = 850f;
        wp.invader.y = 450f;
        for (int i = 0; i < 60 * 40 && wp.invader != null; i++) { for (AquaSim.Fish f0 : wp.fish) f0.hunger = 0f; wp.invader.x = 850f; wp.invader.y = 450f; wp.step(1f / 60f); }
        check(!med.alive && !big.alive && !lan.alive, "the whirlpool swallows any fish at its eye, big ones and lanterns too");
        check(AquaSim.whirlPull(big) < AquaSim.whirlPull(med) && AquaSim.whirlPull(lan) < AquaSim.whirlPull(med), "big fish fight the pull better");
        AquaSim calmInv = AquaSim.start(1700f, 3, false, 8, 1f);
        run(calmInv, 200f);
        check(calmInv.invader == null, "calm mode: no invaders on the last level either");

        // an old calm save with endless hunger loads with hungry fish, not dead ones
        AquaSim old = AquaSim.start(1700f, 5, false);
        for (AquaSim.Fish f0 : old.fish) f0.hunger = 500f;
        AquaSim oldBack = AquaSim.fromJson(old.toJson(), 1700f, 1f, 9);
        run(oldBack, 1f);
        check(oldBack.countAliveFish() == old.fish.size(), "an old save's starving fish come back alive, " + oldBack.countAliveFish());

        // the background loop: the right length, quiet, and it joins its own start without a click
        short[] mu = AquaMusic.pcm();
        check(mu.length == (int) (AquaMusic.seconds() * AquaSfx.RATE), "music length");
        int mpk = 0;
        for (short v : mu) mpk = Math.max(mpk, Math.abs(v));
        check(mpk <= AquaMusic.PEAK * 32767 + 1 && mpk > 1000, "music is quiet but audible, peak " + mpk);
        check(Math.abs(mu[0] - mu[mu.length - 1]) < 1200, "music loops smoothly, " + mu[0] + " .. " + mu[mu.length - 1]);
        check(java.util.Arrays.equals(mu, AquaMusic.pcm()), "music is the same every time");

        // every level can be won in calm mode by a simple player, in reasonable time
        // and not too easy: even a perfect bot needs minutes, and later levels take longer
        float[] calmT = new float[AquaSim.LEVELS.length];
        for (int lv = 0; lv < AquaSim.LEVELS.length; lv++) {
            float t = bot(lv, false);
            calmT[lv] = t;
            check(t > 90f && t < 15 * 60f, "calm level " + (lv + 1) + " won by the bot in 1.5..15 min, " + t + " s");
        }
        check(calmT[8] > calmT[2] * 1.4f && calmT[5] > calmT[0] * 2f, "the levels get longer, " + calmT[0] + " " + calmT[2] + " " + calmT[5] + " " + calmT[8]);
        // and every challenge level too (invaders tapped away)
        for (int lv = 0; lv < AquaSim.LEVELS.length; lv++) {
            float t = bot(lv, true);
            check(t > 0f, "challenge level " + (lv + 1) + " won by the bot, " + t + " s");
        }

        // calm mode never gets stuck: free food when broke
        AquaSim broke = AquaSim.start(1700f, 12, false);
        broke.money = 0;
        check(broke.tap(800f, 400f) == AquaSim.EV_DROP && broke.money == 0, "calm: free food when broke");

        // the chest: a full chest wins
        AquaSim ch = AquaSim.start(1700f, 13, false);
        ch.money = 10000;
        for (int i = 0; i < 50 && !ch.won; i++) ch.deposit();
        check(ch.won && ch.chest == ch.goal(), "full chest wins, " + ch.chest);

        // challenge: no fish and no money is a loss
        AquaSim lose = AquaSim.start(1700f, 14, true);
        lose.invaderT = 1e9f;
        lose.money = 0;
        run(lose, 40f);
        check(lose.lost, "challenge: lost with no fish and no money");

        // coral: slows hunger, grows, makes room
        AquaSim co = AquaSim.start(1700f, 15, false, 2, 1f);
        co.money = 1000;
        int cap = co.maxFish();
        check(co.buy(AquaSim.BUY_CORAL), "buy coral on level 3");
        check(co.hungerRate() < 1f && co.maxFish() > cap, "coral slows hunger and adds room");
        run(co, 80f);
        check(co.corals.get(0).stage == 2, "coral grows to full, " + co.corals.get(0).stage);
        check(!AquaSim.start(1700f, 1, false, 0, 1f).offers(AquaSim.BUY_CORAL), "no coral on level 1");

        // whirlpool swallows coins, and taps on its eye drive it off
        AquaSim wh = AquaSim.start(1700f, 16, true, 5, 1f);
        wh.invaderT = 1e9f;
        wh.spawnInvader(AquaSim.WHIRL);
        wh.dropCoin(AquaSim.GOLD, wh.invader.x + 120f, wh.invader.y);
        run(wh, 4f);
        check(wh.coins.isEmpty(), "whirlpool swallows a coin");
        int whHits = 0;
        while (wh.invader != null && !wh.invader.fleeing() && whHits < 20) { wh.tap(wh.invader.x, wh.invader.y); whHits++; }
        check(whHits == 6, "whirlpool leaves after 6 hits, " + whHits);

        // the current collects coins from the sand
        AquaSim cu = AquaSim.start(1700f, 17, false, 4, 1f);
        cu.money = 600;
        check(cu.buy(AquaSim.BUY_CURRENT) && cu.current, "buy the current");
        cu.dropCoin(AquaSim.SILVER, 500f, 820f);
        int m0 = cu.money;
        run(cu, 3f);
        check(cu.money == m0 + 35, "the current picks coins up, " + (cu.money - m0));

        // save: a round trip keeps the level; a broken save is a fresh start
        AquaSim sv = AquaSim.start(1700f, 18, true, 4, 1f);
        sv.money = 777; sv.chest = 300; sv.food = 2; sv.current = true;
        sv.fish.get(0).stage = 2;
        sv.corals.add(new AquaSim.Coral());
        AquaSim back = AquaSim.fromJson(new org.json.JSONObject(sv.toJson().toString()), 1700f, 1f, 1);
        check(back != null && back.level == 4 && back.money == 777 && back.chest == 300 && back.food == 2 && back.current
                && back.challenge && back.fish.size() == 2 && back.fish.get(0).stage == 2 && back.corals.size() == 1, "sim json round trip");
        AquaSim wide = AquaSim.fromJson(sv.toJson(), 3400f, 1f, 1);
        check(wide != null && Math.abs(wide.fish.get(0).x - sv.fish.get(0).x * 2) < 0.01f, "positions follow a wider screen");
        check(AquaSim.fromJson(new org.json.JSONObject("{\"level\":\"x\"}"), 1700f, 1f, 1) == null, "bad sim json is null");
        AquaSave save = new AquaSave();
        save.challenge = true;
        save.won(2);
        save.game = sv.toJson();
        AquaSave sb = AquaSave.parse(save.toJson());
        check(sb.challenge && sb.unlocked() == 4 && sb.unlocked[0] == 1 && sb.game != null, "save round trip");
        check(AquaSave.parse("{broken").unlocked() == 1 && AquaSave.parse("{broken").game == null, "broken save: fresh start");
        check(AquaSave.parse("{\"v\":99}").unlocked() == 1, "unknown version: fresh start");
        save.won(8);
        check(save.unlocked() == AquaSim.LEVELS.length, "last level does not overflow");

        if (fails > 0) { System.out.println(fails + " AquaSim checks failed"); System.exit(1); }
        System.out.println("AquaSim ok");
    }

    /** A plain player: picks every coin, feeds hungry fish, buys a few fish, deposits the rest. Seconds to win, or -1. */
    static float bot(int level, boolean challenge) {
        AquaSim s = AquaSim.start(1700f, 100 + level, challenge, level, 1f);
        float t = 0f;
        while (t < 40 * 60f) {
            for (int i = 0; i < 15; i++) s.step(1f / 60f);
            t += 0.25f;
            s.events.clear();
            if (s.won) return t;
            if (s.lost) return -1f;
            if (s.invader != null && !s.invader.fleeing()) s.tap(s.invader.x, s.invader.y);
            for (AquaSim.Coin c : new java.util.ArrayList<>(s.coins)) if (c.alive) s.tap(c.x, c.y);
            if (s.pellets.size() < 2) {
                for (AquaSim.Fish f : s.fish) {
                    if (f.alive && f.hungry()) { s.tap(f.x, Math.max(120f, f.y - 50f)); break; }
                }
            }
            int fishN = s.countAliveFish();
            if (fishN < 5 && s.canBuy(AquaSim.BUY_ZARZIR) && s.money >= 160) s.buy(AquaSim.BUY_ZARZIR);   // keep some for food
            else if (s.canBuy(AquaSim.BUY_LANTERN) && fishN < 8) s.buy(AquaSim.BUY_LANTERN);
            else if (s.canBuy(AquaSim.BUY_FOOD)) s.buy(AquaSim.BUY_FOOD);
            else if (s.canBuy(AquaSim.BUY_NET) && challenge) s.buy(AquaSim.BUY_NET);
            else if (s.canBuy(AquaSim.BUY_CORAL) && s.corals.isEmpty()) s.buy(AquaSim.BUY_CORAL);
            else if (s.canBuy(AquaSim.BUY_CURRENT)) s.buy(AquaSim.BUY_CURRENT);
            int keep = s.offers(AquaSim.BUY_LANTERN) && fishN < 8 ? 800 : 150;
            if (s.money > keep) s.deposit();
        }
        return -1f;
    }

    /** Fish lost to one invader visit in a mixed tank; firstTap < 0: never tapped, else a tap every 0.4 s from then. */
    static int invaderLoss(int kind, float firstTap, int net) {
        AquaSim s = AquaSim.start(1700f, 300, true, 6, 1f);
        s.invaderT = 1e9f;
        s.fish.clear();
        int[][] tank = {{0, 0}, {0, 0}, {0, 1}, {0, 1}, {0, 2}, {1, 0}};
        for (int i = 0; i < tank.length; i++) {
            AquaSim.Fish f = s.addFish(tank[i][0], 250f + i * 240f, 300f + (i % 3) * 150f);
            f.stage = tank[i][1];
            f.born = 5f;
        }
        s.net = net;
        java.util.List<AquaSim.Fish> start = new java.util.ArrayList<>(s.fish);
        s.spawnInvader(kind);
        float t = 0f, next = firstTap;
        while (t < 40f && s.invader != null) {
            for (AquaSim.Fish f : s.fish) { f.hunger = 0f; f.coinT = 99f; }
            s.step(1f / 60f);
            t += 1f / 60f;
            if (firstTap >= 0f && t >= next && s.invader != null && !s.invader.fleeing()) { s.tap(s.invader.x, s.invader.y); next += 0.4f; }
        }
        int lost = 0;
        for (AquaSim.Fish f : start) if (!f.alive) lost++;
        return lost;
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
