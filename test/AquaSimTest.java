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
        run(calm, 6f);
        check(calm.countAliveFish() == 0 && calm.lost, "calm: an empty tank with no money is a loss");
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
        check(invaderLoss(AquaSim.SHADOW, -1f, 1) >= 2, "an untouched shadow takes fish");
        check(invaderLoss(AquaSim.SHADOW, 1.2f, 3) == 0, "a quick player with net 3 loses nothing to the shadow");
        check(invaderLoss(AquaSim.WHIRL, -1f, 1) >= 2, "an untouched whirlpool takes fish");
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
        // the new fish and helpers do not break the economy: buying all of them never makes a level much faster,
        // and a slower person (acting once a second) still wins every level in both modes
        for (int lv = 0; lv < AquaSim.LEVELS.length; lv++) {
            for (int m = 0; m < 2; m++) {
                boolean ch = m == 1;
                float base = bot(lv, ch), greedy = bot(lv, ch, true, 0), slow = bot(lv, ch, true, 4);
                check(greedy > 0f && greedy >= base * 0.7f, (ch ? "challenge" : "calm") + " level " + (lv + 1) + ": buying everything is not a shortcut, " + greedy + " vs " + base);
                check(slow > 0f && slow < 20 * 60f, (ch ? "challenge" : "calm") + " level " + (lv + 1) + ": a slower player wins, " + slow);
            }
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

        creatures();
        // the tablet turned mid-level: everything follows the new width and the new drawn size
        AquaSim rz = AquaSim.start(600f, 50, false, 2, 1f);
        rz.addHelper(AquaSim.PUFFER);
        float fx0 = rz.fish.get(0).x;
        rz.resize(1800f, 1.9f);
        check(rz.width == 1800f && Math.abs(rz.fish.get(0).x - fx0 * 3f) < 0.01f && rz.fish.get(0).look == 1.9f && rz.look == 1.9f, "resize moves and scales the tank");
        rz.pellets.clear();
        rz.tap(1500f, 300f);
        check(!rz.pellets.isEmpty() && rz.pellets.get(0).x == 1500f, "after a resize, food falls where tapped");
        if (fails > 0) { System.out.println(fails + " AquaSim checks failed"); System.exit(1); }
        System.out.println("AquaSim ok");
    }

    /** The fish kinds and helpers beyond the zarzir and the lantern, and the shop's help texts. */
    static void creatures() {
        check(AquaSim.PRICE.length == AquaSim.ITEMS && AquaSim.ITEM_NAME.length == AquaSim.ITEMS && AquaSim.ITEM_DESC.length == AquaSim.ITEMS, "a price, name and help text per item");
        for (int i = 0; i < AquaSim.ITEMS; i++) check(AquaSim.ITEM_DESC[i].length() > 20, "help text for " + AquaSim.ITEM_NAME[i]);
        boolean[] sold = new boolean[AquaSim.ITEMS];
        for (AquaSim.Level l : AquaSim.LEVELS) for (int i : l.items) sold[i] = true;
        for (int i = 0; i < AquaSim.ITEMS; i++) check(sold[i], AquaSim.ITEM_NAME[i] + " is sold on some level");
        check(!AquaSim.start(1700f, 1, false, 8, 1f).offers(AquaSim.BUY_OCTOPUS) && AquaSim.start(1700f, 1, true, 8, 1f).offers(AquaSim.BUY_OCTOPUS), "the octopus is sold in challenge mode only");
        check(!AquaSim.start(1700f, 1, false, 0, 1f).offers(AquaSim.BUY_PUFFER) && AquaSim.start(1700f, 1, false, 1, 1f).offers(AquaSim.BUY_PUFFER), "helpers unlock level by level");

        // spine fish: eats a small zarzir when hungry, then drops a pearl
        AquaSim sp = new AquaSim(1700f, 31);
        AquaSim.Fish spine = sp.addFish(AquaSim.SPINE, 600f, 500f);
        AquaSim.Fish prey = sp.addFish(AquaSim.ZARZIR, 800f, 500f);
        AquaSim.Fish big = sp.addFish(AquaSim.ZARZIR, 400f, 500f);
        big.stage = 2;
        spine.hunger = 20f;
        boolean pearl = false;
        for (int i = 0; i < 60 * 15 && !pearl; i++) {
            prey.hunger = 0f;
            big.hunger = 0f;
            big.coinT = 99f;
            sp.step(1f / 60f);
            for (AquaSim.Coin c : sp.coins) if (c.kind == AquaSim.PEARL) pearl = true;
        }
        check(!prey.alive && big.alive && pearl, "spine fish eats a small zarzir (not a big one) and drops a pearl");
        // in challenge mode too: it hunts before it gets sick, and lives on
        for (int m = 0; m < 2; m++) {
            AquaSim cs = AquaSim.start(1700f, 40 + m, m == 1, 5, 1f);
            cs.invaderT = 1e9f;
            cs.fish.clear();
            AquaSim.Fish csp = cs.addFish(AquaSim.SPINE, 600f, 400f);
            csp.born = 5f;
            int feasts = 0;
            boolean sickFirst = false;
            for (int i = 0; i < 60 * 60; i++) {
                while (AquaSimTest.count(cs, AquaSim.ZARZIR) < 2) cs.addFish(AquaSim.ZARZIR, 300f + 300f * cs.fish.size(), 500f).born = 5f;
                for (AquaSim.Fish f : cs.fish) if (f.kind == AquaSim.ZARZIR) { f.hunger = 0f; f.stage = 0; f.coinT = 99f; }
                cs.step(1f / 60f);
                for (AquaSim.Event e : cs.events) if (e.kind == AquaSim.EV_FEAST) feasts++;
                if (feasts == 0 && csp.sick > 0f) sickFirst = true;
                cs.events.clear();
            }
            check(csp.alive && feasts >= 2 && !sickFirst, (m == 1 ? "challenge" : "calm") + ": the spine fish hunts before it is sick and lives, feasts " + feasts);
        }
        AquaSim sp2 = new AquaSim(1700f, 32);
        AquaSim.Fish sp2f = sp2.addFish(AquaSim.SPINE, 600f, 500f);
        sp2f.hunger = 20f;
        sp2.pellets.clear();
        sp2.tap(600f, 300f);
        run(sp2, 6f);
        check(sp2f.hunger > 20f, "spine fish does not eat pellets");

        // seahorse: fed, it has a young zarzir
        AquaSim sh = new AquaSim(1700f, 33);
        AquaSim.Fish horse = sh.addFish(AquaSim.SEAHORSE, 600f, 500f);
        for (int i = 0; i < 60 * 60; i++) {
            horse.hunger = 0f;
            sh.step(1f / 60f);
        }
        check(count(sh, AquaSim.ZARZIR) >= 1 && count(sh, AquaSim.ZARZIR) <= 2, "a fed seahorse has a young zarzir or two in a minute, " + count(sh, AquaSim.ZARZIR));

        // helpers: one of each, never hungry, not fish
        AquaSim hp = AquaSim.start(1700f, 34, true, 8, 1f);
        hp.money = 5000;
        check(hp.buy(AquaSim.BUY_PUFFER) && !hp.canBuy(AquaSim.BUY_PUFFER) && hp.helpers.size() == 1, "one puffer at most");
        int fishBefore = hp.countAliveFish();
        check(fishBefore == hp.fish.size(), "a helper is not a fish");

        // puffer: free pellets over a hungry fish
        AquaSim pu = new AquaSim(1700f, 35);
        pu.addFish(AquaSim.ZARZIR, 700f, 500f).hunger = 8f;
        pu.addHelper(AquaSim.PUFFER);
        pu.money = 0;
        boolean puffed = false;
        for (int i = 0; i < 60 * 10 && !puffed; i++) {
            pu.step(1f / 60f);
            for (AquaSim.Event e : pu.events) if (e.kind == AquaSim.EV_PUFF) puffed = true;
            pu.events.clear();
        }
        check(puffed && pu.money == 0, "the puffer drops free food for a hungry fish");

        // turtle: heals the sickest fish
        AquaSim tu = new AquaSim(1700f, 36);
        AquaSim.Fish sick = tu.addFish(AquaSim.ZARZIR, 900f, 500f);
        sick.hunger = 40f;
        tu.addHelper(AquaSim.TURTLE);
        for (int i = 0; i < 60 * 15 && sick.hunger > 1f; i++) {
            if (sick.hunger > 1f) sick.hunger = 40f;
            tu.step(1f / 60f);
        }
        check(sick.alive && sick.hunger <= 1f && sick.sick == 0f, "the turtle heals a sick fish");

        // clam: interest, capped
        AquaSim cl = new AquaSim(1700f, 37);
        cl.addHelper(AquaSim.CLAM);
        cl.money = 500;
        run(cl, 20.5f);
        check(cl.money == 520, "clam pays 4% interest, " + cl.money);
        cl.money = 5000;
        run(cl, 20f);
        check(cl.money == 5040, "clam interest is capped at 40, " + cl.money);

        // octopus: fights an invader by itself
        AquaSim oc = AquaSim.start(1700f, 38, true, 6, 1f);
        oc.invaderT = 1e9f;
        oc.addHelper(AquaSim.OCTOPUS);
        oc.spawnInvader(AquaSim.SHADOW);
        int hp0 = oc.invader.hp;
        boolean inked = false;
        for (int i = 0; i < 60 * 20 && oc.invader != null && oc.invader.hp == hp0; i++) {
            oc.step(1f / 60f);
            for (AquaSim.Event e : oc.events) if (e.kind == AquaSim.EV_INK) inked = true;
            oc.events.clear();
        }
        check(oc.invader == null || oc.invader.hp < hp0, "the octopus hits the invader");
        check(inked, "the octopus inks the shadow");

        // save: new kinds and helpers come back; unknown kinds are skipped
        AquaSim sv = AquaSim.start(1700f, 39, true, 8, 1f);
        sv.addFish(AquaSim.SPINE, 300f, 400f);
        sv.addFish(AquaSim.SEAHORSE, 500f, 400f);
        sv.addHelper(AquaSim.TURTLE);
        sv.addHelper(AquaSim.CLAM);
        try {
            org.json.JSONObject j = sv.toJson();
            j.getJSONArray("fish").put(new org.json.JSONArray().put(9).put(0).put(1.0).put(1.0).put(0.0).put(0).put(1.0));
            j.getJSONArray("helpers").put(new org.json.JSONArray().put(9).put(1.0).put(1.0).put(1.0));
            AquaSim back = AquaSim.fromJson(j, 1700f, 1f, 1);
            check(back != null && count(back, AquaSim.SPINE) == 1 && count(back, AquaSim.SEAHORSE) == 1 && back.fish.size() == sv.fish.size(), "new fish kinds saved, unknown skipped");
            check(back != null && back.helpers.size() == 2 && back.hasHelper(AquaSim.TURTLE) && back.hasHelper(AquaSim.CLAM), "helpers saved");
        } catch (org.json.JSONException e) {
            check(false, "json " + e);
        }
    }

    /** A plain player: picks every coin, feeds hungry fish, buys a few fish, deposits the rest. Seconds to win, or -1. */
    static float bot(int level, boolean challenge) {
        return bot(level, challenge, false, 0);
    }

    /**
     * A player bot; the time to win the level in seconds, -1 if lost. greedy: also buys every new fish and helper
     * the level sells (to see that none of them breaks the economy). slow: acts only every `slow` quarter-seconds
     * (a person, not a machine), so coins and invaders wait for it.
     */
    static float bot(int level, boolean challenge, boolean greedy, int slow) {
        AquaSim s = AquaSim.start(1700f, 100 + level, challenge, level, 1f);
        float t = 0f;
        int tick = 0;
        while (t < 40 * 60f) {
            for (int i = 0; i < 15; i++) s.step(1f / 60f);
            t += 0.25f;
            s.events.clear();
            if (s.won) return t;
            if (s.lost) return -1f;
            boolean act = slow <= 0 || (tick++ % slow) == 0;
            if (!act) {   // a person taps a visiting invader fast, but sees coins, food and the shop slower
                if (s.invader != null && !s.invader.fleeing() && tick % 2 == 0) s.tap(s.invader.x, s.invader.y);
                continue;
            }
            if (greedy) {
                int[] extra = {AquaSim.BUY_PUFFER, AquaSim.BUY_TURTLE, AquaSim.BUY_OCTOPUS, AquaSim.BUY_SEAHORSE, AquaSim.BUY_SPINE, AquaSim.BUY_CLAM};
                for (int it : extra) {
                    boolean have = AquaSim.isHelperItem(it) ? s.hasHelper(it - AquaSim.BUY_PUFFER) : count(s, AquaSim.fishKindOf(it)) >= 1;
                    if (!have && s.canBuy(it) && s.money >= s.price(it) + 150) { s.buy(it); break; }
                }
            }
            if (s.invader != null && !s.invader.fleeing()) s.tap(s.invader.x, s.invader.y);
            for (AquaSim.Coin c : new java.util.ArrayList<>(s.coins)) if (c.alive) s.tap(c.x, c.y);
            if (s.pellets.size() < 2) {
                for (AquaSim.Fish f : s.fish) {
                    if (f.alive && f.hungry()) { s.tap(f.x, Math.max(120f, f.y - 50f)); break; }
                }
            }
            int fishN = s.countAliveFish();
            int spare = slow > 0 ? 60 : 0;   // a person does not spend the last coins needed for food
            if (fishN < 5 && s.canBuy(AquaSim.BUY_ZARZIR) && s.money >= 160) s.buy(AquaSim.BUY_ZARZIR);   // keep some for food
            else if (s.canBuy(AquaSim.BUY_LANTERN) && fishN < 8) s.buy(AquaSim.BUY_LANTERN);
            else if (s.canBuy(AquaSim.BUY_FOOD) && s.money >= s.price(AquaSim.BUY_FOOD) + spare) s.buy(AquaSim.BUY_FOOD);
            else if (s.canBuy(AquaSim.BUY_NET) && challenge) s.buy(AquaSim.BUY_NET);
            else if (s.canBuy(AquaSim.BUY_CORAL) && s.corals.isEmpty()) s.buy(AquaSim.BUY_CORAL);
            else if (s.canBuy(AquaSim.BUY_CURRENT)) s.buy(AquaSim.BUY_CURRENT);
            int keep = s.offers(AquaSim.BUY_LANTERN) && fishN < 8 ? 800 : slow > 0 ? 300 : 150;   // a person keeps cash for food
            if (s.money > keep) s.deposit();
        }
        return -1f;
    }

    static int count(AquaSim s, int kind) {
        int n = 0;
        for (AquaSim.Fish f : s.fish) if (f.alive && f.kind == kind) n++;
        return n;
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
