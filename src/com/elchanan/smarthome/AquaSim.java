package com.elchanan.smarthome;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Falquarium game logic: plain Java, no Android, deterministic for a given seed.
 * The world is 1000 units high and `width` units wide; the view scales it to the screen.
 * Time goes forward only through step(dt), in fixed substeps, so a video and a test replay the same game.
 * The view reads the public fields to draw, and drains `events` for particles and sound.
 *
 * Levels: 3 worlds (lagoon, reef, deep) of 3 levels. A level is won by filling the treasure chest with coins.
 * Everything (creatures, invaders, worlds) is Falquarium's own design.
 */
final class AquaSim {
    static final float H = 1000f;
    static final float STEP = 1f / 60f;

    // Creature kinds.
    /** Fish kinds (eat, can die, count toward the tank's room). */
    static final int ZARZIR = 0, LANTERN = 1, SPINE = 2, SEAHORSE = 3, FISH_KINDS = 4;
    /** Per fish kind: seconds until hungry; speed going for food; wandering speed; body size (the zarzir's depends on its stage). */
    static final float[] HUNGRY_AT = {7f, 10f, 18f, 9f};
    static final float[] CHASE = {230f, 190f, 250f, 150f}, WANDER = {80f, 55f, 70f, 45f};
    static final float[] BODY = {0.86f, 1.0f, 1.2f, 0.85f};
    /** Helpers: no food, never die, one of each, not counted as fish. */
    static final int PUFFER = 0, OCTOPUS = 1, TURTLE = 2, CLAM = 3, HELPER_KINDS = 4;
    // Coin kinds and their worth.
    static final int COPPER = 0, SILVER = 1, GOLD = 2, PEARL = 3;
    static final int[] COIN_VALUE = {15, 35, 120, 250};
    // Shop items.
    static final int BUY_ZARZIR = 0, BUY_LANTERN = 1, BUY_FOOD = 2, BUY_CORAL = 3, BUY_NET = 4, BUY_CURRENT = 5,
            BUY_SPINE = 6, BUY_SEAHORSE = 7, BUY_PUFFER = 8, BUY_OCTOPUS = 9, BUY_TURTLE = 10, BUY_CLAM = 11;
    static final int ITEMS = 12;
    static final int[] PRICE = {100, 750, 300, 400, 500, 600, 1000, 900, 550, 800, 700, 900};
    static final String[] ITEM_NAME = {"זרזיר", "דג-מנורה", "מזון", "אלמוג", "רשת", "זרם", "קוצן", "סוסון", "נפחון", "תמנונית", "צבון", "צדפה"};
    /** What each shop item does (the "?" on its button). -1, the chest, is CHEST_DESC. */
    static final String[] ITEM_DESC = {
            "דג בסיסי. אוכל מזון וגדל בשלושה שלבים. זרזיר בינוני מפיל מטבעות נחושת, וזרזיר גדול מפיל מטבעות כסף.",
            "מפיל מטבעות זהב. בלילה ובעולם המעמקים הוא מפיל אותם מהר יותר.",
            "משדרג את המזון: כל גרגר נחשב ליותר ארוחות, והדגים גדלים מהר יותר. נגיעה במים מפילה גרגר שעולה 5.",
            "גדל עם הזמן, מאט את הרעב של כל הדגים ומפנה מקום לעוד דגים. אלמוג בוגר מטיל פנינים.",
            "כל נגיעה בפולש מכה חזק יותר, כך שמגרשים אותו מהר יותר. נמכרת רק במצב אתגר.",
            "אוסף לבד מטבעות שנחתו על החול, לפני שהם נעלמים.",
            "דג טורף. הוא לא אוכל מזון אלא זרזירים קטנים, ואחרי כל ארוחה מפיל פנינה. בלי זרזירים קטנים הוא רעב ומת.",
            "אוכל מזון, וכשהוא שבע הוא ממליט זרזיר קטן בערך כל 40 שניות, אם יש מקום באקווריום.",
            "עוזר שלא צריך אוכל. כשיש דג רעב הוא מתנפח ומפזר לידו 3 גרגרי מזון בחינם, בערך כל 18 שניות.",
            "עוזרת שלא צריכה אוכל. כשפולש מגיע היא תוקפת אותו לצד הנגיעות שלכם, ומשפריצה דיו שמאט את צל הדיונון.",
            "עוזר שלא צריך אוכל. בערך כל 20 שניות הוא שוחה לדג החולה ביותר ומבריא אותו.",
            "עוזרת שלא צריכה אוכל. כל 20 שניות היא מוסיפה לקופה ריבית: 4% מהכסף שבה, עד 40.",
    };
    static final String CHEST_DESC = "מפקיד כסף מהקופה בתיבת האוצר. כשהתיבה מגיעה ליעד של השלב, השלב הושלם.";

    static boolean isFishItem(int item) {
        return item == BUY_ZARZIR || item == BUY_LANTERN || item == BUY_SPINE || item == BUY_SEAHORSE;
    }

    static boolean isHelperItem(int item) {
        return item >= BUY_PUFFER && item <= BUY_CLAM;
    }

    static int fishKindOf(int item) {
        return item == BUY_LANTERN ? LANTERN : item == BUY_SPINE ? SPINE : item == BUY_SEAHORSE ? SEAHORSE : ZARZIR;
    }
    static final int FOOD_COST = 5;
    static final int FOOD_MAX = 3, NET_MAX = 3, CORAL_MAX = 3;
    static final int MAX_PELLETS = 12;
    /** Seconds a coin lies on the sand before it is lost. */
    static final float COIN_LIFE = 5f;
    // Invader kinds.
    static final int SHADOW = 0, WHIRL = 1;

    /** One level: its world (0 lagoon, 1 reef, 2 deep), the chest goal, the shop, the invaders (challenge only). */
    static final class Level {
        final int world, goal, startMoney;
        final int[] items;
        final boolean shadow, whirl;
        final float invaderEvery;

        Level(int world, int goal, int startMoney, int[] items, boolean shadow, boolean whirl, float invaderEvery) {
            this.world = world;
            this.goal = goal;
            this.startMoney = startMoney;
            this.items = items;
            this.shadow = shadow;
            this.whirl = whirl;
            this.invaderEvery = invaderEvery;
        }
    }

    static final String[] WORLD_NAME = {"לגונה", "שונית", "מעמקים"};
    private static final int[] ALL_ITEMS_BUT_CLAM = {BUY_ZARZIR, BUY_FOOD, BUY_LANTERN, BUY_PUFFER, BUY_CORAL, BUY_TURTLE, BUY_NET,
            BUY_SEAHORSE, BUY_CURRENT, BUY_OCTOPUS, BUY_SPINE};
    private static final int[] ALL_ITEMS = {BUY_ZARZIR, BUY_FOOD, BUY_LANTERN, BUY_PUFFER, BUY_CORAL, BUY_TURTLE, BUY_NET,
            BUY_SEAHORSE, BUY_CURRENT, BUY_OCTOPUS, BUY_SPINE, BUY_CLAM};
    static final Level[] LEVELS = {
            new Level(0, 400, 200, new int[]{BUY_ZARZIR, BUY_FOOD}, false, false, 0f),
            new Level(0, 800, 200, new int[]{BUY_ZARZIR, BUY_FOOD, BUY_LANTERN, BUY_PUFFER}, false, false, 0f),
            new Level(0, 1400, 250, new int[]{BUY_ZARZIR, BUY_FOOD, BUY_LANTERN, BUY_PUFFER, BUY_CORAL, BUY_TURTLE}, true, false, 95f),
            new Level(1, 2300, 300, new int[]{BUY_ZARZIR, BUY_FOOD, BUY_LANTERN, BUY_PUFFER, BUY_CORAL, BUY_TURTLE, BUY_NET, BUY_SEAHORSE}, true, false, 80f),
            new Level(1, 3800, 300, new int[]{BUY_ZARZIR, BUY_FOOD, BUY_LANTERN, BUY_PUFFER, BUY_CORAL, BUY_TURTLE, BUY_NET, BUY_SEAHORSE, BUY_CURRENT, BUY_OCTOPUS}, true, false, 70f),
            new Level(1, 5500, 350, ALL_ITEMS_BUT_CLAM, true, true, 65f),
            new Level(2, 7600, 400, ALL_ITEMS, true, true, 60f),
            new Level(2, 10500, 400, ALL_ITEMS, true, true, 55f),
            new Level(2, 14000, 450, ALL_ITEMS, true, true, 50f),
    };

    // Event kinds (particles and sound in the view; the sound numbers match AquaSfx).
    static final int EV_DROP = 0, EV_EAT = 1, EV_GROW = 2, EV_COIN = 3, EV_PICK = 4, EV_BUY = 5,
            EV_ALARM = 6, EV_HIT = 7, EV_FLEE = 8, EV_DIE = 9, EV_LAND = 10, EV_SPLASH = 11, EV_DENY = 12, EV_CHOMP = 13,
            EV_DEPOSIT = 15, EV_WIN = 16, EV_LOSE = 17, EV_CORAL = 18, EV_SWIRL = 19, EV_SICK = 20, EV_GIFT = 21,
            EV_FEAST = 22, EV_BIRTH = 23, EV_PUFF = 24, EV_HEAL = 25, EV_INTEREST = 26, EV_INK = 27, EV_HELPER = 28;
    /** Seconds without food until a fish turns sick, and until it dies: challenge, then calm (later, but it does die). */
    static final float[] SICK_AT = {30f, 16f}, DIE_AT = {75f, 28f};

    static final class Event {
        int kind, value;
        float x, y;
    }

    static final class Fish {
        int kind, stage;
        float x, y, vx, vy;
        float face = 1f;          // -1 left .. 1 right, eased: passing through 0 is the turn
        float hunger;             // seconds since the last meal
        int fed;                  // meals in this stage
        float coinT;              // seconds to the next coin
        float tx, ty, retarget;   // wander target
        float phase;              // swim cycle, for the body wave
        float gulp;               // 1 just after a bite, decays
        float grow;               // 1 just after growing, decays
        float born;               // seconds alive (entry splash)
        float dieT = -1f;         // >= 0: dying, seconds since
        boolean alive = true;
        float look = 1f;          // drawn size factor (the view makes creatures bigger on a wide, short tank)
        boolean owe;              // the spine fish: a pearl to drop after its meal
        float size() { return (kind == ZARZIR ? (stage == 0 ? 0.62f : stage == 1 ? 0.86f : 1.12f) : BODY[kind]) * 62f * look; }
        boolean hungry() { return hunger > HUNGRY_AT[kind]; }
        float sick;               // 0 healthy .. 1 about to die of hunger (pale, slow, sinking)
        boolean sickSent;
    }

    /** A coral on the sand: grows in three steps, slows hunger and makes room for more fish; full grown it makes pearls. */
    static final class Coral {
        float x, t, pearlT, grow;
        int stage, seed;
    }

    static final class Pellet {
        float x, y, vy, age, wob;
        boolean alive = true;
    }

    static final class Coin {
        int kind;
        float x, y, vy, spin, age, floorT = -1f, landT = -1f, swirl;
        boolean alive = true;
        int value() { return COIN_VALUE[kind]; }
    }

    static final class Helper {
        int kind;
        float x, y, vx, vy, face = 1f, phase, t;
        float actT;               // seconds to its next action
        float inkT;               // the octopus: seconds until it can ink again
        float puff;               // the puffer: 1 just after puffing, decays (the view swells it)
        float homeX;
        Fish target;              // the turtle: the fish it is going to heal
    }

    static final class Invader {
        int kind;
        float x, y, vx, vy, t, hitT = -1f, fleeT = -1f, face = 1f, spin;
        int hp, maxHp;
        boolean alive = true;
        Fish target;              // the shadow's prey once it hunts (the view marks it)
        float slowT;              // seconds left of the octopus's ink (the shadow is slower)
        int ate;                  // fish taken this visit; full, it leaves
        boolean fleeing() { return fleeT >= 0f; }
        /** The shadow comes in for GRACE seconds before it hunts: time to see it and start tapping. */
        boolean hunting() { return kind == SHADOW && !fleeing() && t >= GRACE; }
        /** The whirlpool spins up for GRACE seconds before it pulls. */
        boolean pulling() { return kind == WHIRL && !fleeing() && t >= GRACE; }
    }
    static final float GRACE = 1.6f;
    /** Shadow speeds: cruising after its prey, and the lunge when close. Fleeing fish are slower than the lunge. */
    static final float HUNT_SPEED = 230f, LUNGE_SPEED = 345f, LUNGE_RANGE = 230f, FISH_FLEE = 190f;
    /** Fish an invader takes before it leaves on its own: the shadow, the whirlpool. */
    static final int SHADOW_FULL = 3, WHIRL_FULL = 3;

    float width;                  // changes only through resize() (the tablet turned)
    final float floor;
    final Random rnd;
    final List<Fish> fish = new ArrayList<>();
    final List<Helper> helpers = new ArrayList<>();
    private final List<float[]> births = new ArrayList<>();
    final List<Coral> corals = new ArrayList<>();
    final List<Pellet> pellets = new ArrayList<>();
    final List<Coin> coins = new ArrayList<>();
    final List<Event> events = new ArrayList<>();
    Invader invader;

    int level;                    // index into LEVELS
    int money = 200;
    int chest;                    // coins deposited toward the goal
    int food = 1;                 // food level 1..FOOD_MAX: each pellet counts this many meals
    int net = 1;                  // tap power on invaders, 1..NET_MAX
    boolean current;              // the current: coins on the sand drift to you by themselves
    boolean challenge;            // calm: no invaders, fish die later, food is free when broke
    boolean dark;                 // set by the view from the local clock (after sunset): the lantern fish shines
    boolean won, lost;
    float time;
    float invaderT = 55f;         // seconds to the next invader (challenge only)
    float look = 1f;              // see Fish.look: taps and bites follow the drawn size
    private float acc;
    private int nextInvader;      // alternates the kinds where both may come

    AquaSim(float width, long seed) {
        this.width = Math.max(400f, width);
        this.floor = H * 0.86f;
        this.rnd = new Random(seed);
    }

    /**
     * The screen changed size during a level (turned, or the system bars came and went): the tank takes the new
     * width, everything in it moves along proportionally, and the creatures take the new drawn size.
     */
    void resize(float newWidth, float newLook) {
        float nw = Math.max(400f, newWidth);
        float kx = nw / width;
        width = nw;
        look = newLook;
        for (Fish f : fish) {
            f.x *= kx;
            f.tx *= kx;
            f.look = newLook;
        }
        for (Pellet p : pellets) p.x *= kx;
        for (Coin c : coins) c.x *= kx;
        for (Coral c : corals) c.x *= kx;
        for (Helper h : helpers) {
            h.x *= kx;
            h.homeX *= kx;
            if (h.kind == CLAM) h.y = floor - 26f * look;
        }
        if (invader != null) invader.x *= kx;
    }

    /** A fresh tank: two small fish (the first level). */
    static AquaSim start(float width, long seed, boolean challenge) {
        return start(width, seed, challenge, 0, 1f);
    }

    static AquaSim start(float width, long seed, boolean challenge, int level, float look) {
        AquaSim s = new AquaSim(width, seed);
        s.challenge = challenge;
        s.look = look;
        s.level = Math.max(0, Math.min(LEVELS.length - 1, level));
        Level lv = s.lv();
        s.money = lv.startMoney;
        s.invaderT = lv.invaderEvery > 0f ? Math.max(40f, lv.invaderEvery * 0.7f) : 1e9f;
        s.addFish(ZARZIR, s.width * 0.35f, H * 0.45f);
        s.addFish(ZARZIR, s.width * 0.62f, H * 0.55f);
        return s;
    }

    Level lv() { return LEVELS[level]; }
    int goal() { return lv().goal; }
    int world() { return lv().world; }

    Fish addFish(int kind, float x, float y) {
        Fish f = new Fish();
        f.kind = kind;
        f.look = look;
        f.x = x;
        f.y = y;
        f.face = rnd.nextBoolean() ? 1f : -1f;
        f.coinT = 4f + rnd.nextFloat() * 4f;
        f.phase = rnd.nextFloat() * 6.28f;
        f.tx = x;
        f.ty = y;
        f.hunger = 3f;
        fish.add(f);
        return f;
    }

    /** Where the chest sits (world units), on the sand at the left. */
    float chestX() { return Math.max(150f, width * 0.1f); }
    float chestY() { return floor + 10f; }

    // ---------------- input ----------------

    /** A tap in world units: hit an invader, else pick a coin, else the chest, else drop food. Returns the event kind, or -1. */
    int tap(float x, float y) {
        if (won || lost) return -1;
        Invader v = invader;
        if (v != null && v.alive && !v.fleeing()) {
            float r = v.kind == WHIRL ? 90f : 110f;
            if (dist2(x, y, v.x, v.y) < sq(r * look)) {
                hitInvader(x, y);
                return EV_HIT;
            }
        }
        Coin best = null;
        float bd = sq(70f * look);
        for (Coin c : coins) {
            if (!c.alive) continue;
            float d = dist2(x, y, c.x, c.y);
            if (d < bd) {
                bd = d;
                best = c;
            }
        }
        if (best != null) {
            pick(best);
            return EV_PICK;
        }
        if (Math.abs(x - chestX()) < 90f * look && y > floor - 120f * look) return deposit() > 0 ? EV_DEPOSIT : EV_DENY;
        if (v != null && v.alive && !v.fleeing() && v.kind == SHADOW) return -1;   // tap the shadow, no feeding now
        if (y < H * 0.08f || y > floor) return -1;
        boolean free = !challenge && money < FOOD_COST;   // calm mode never gets stuck
        if (countAlivePellets() >= MAX_PELLETS || (money < FOOD_COST && !free)) {
            emit(EV_DENY, x, y, 0);
            return EV_DENY;
        }
        if (!free) money -= FOOD_COST;
        Pellet p = addPellet(x, y);
        emit(EV_DROP, p.x, p.y, 0);
        return EV_DROP;
    }

    private Pellet addPellet(float x, float y) {
        Pellet p = new Pellet();
        p.x = clamp(x, 20f, width - 20f);
        p.y = y;
        p.vy = 40f;
        p.wob = rnd.nextFloat() * 6.28f;
        pellets.add(p);
        return p;
    }

    private void pick(Coin c) {
        c.alive = false;
        money += c.value();
        emit(EV_PICK, c.x, c.y, c.value());
    }

    /** Puts coins in the chest (a handful per tap); filling it wins the level. Returns the amount put in. */
    int deposit() {
        if (won || lost) return 0;
        int need = goal() - chest;
        int amount = Math.min(money, Math.min(need, 100 + goal() / 20));
        if (amount <= 0) {
            emit(EV_DENY, chestX(), chestY(), 0);
            return 0;
        }
        money -= amount;
        chest += amount;
        emit(EV_DEPOSIT, chestX(), chestY(), amount);
        if (chest >= goal()) {
            won = true;
            emit(EV_WIN, chestX(), chestY(), level);
        }
        return amount;
    }

    boolean offers(int item) {
        if ((item == BUY_NET || item == BUY_OCTOPUS) && !challenge) return false;   // both fight invaders, and calm mode has none
        for (int i : lv().items) if (i == item) return true;
        return false;
    }

    int price(int item) {
        if (item == BUY_FOOD) return PRICE[item] * food;
        if (item == BUY_NET) return PRICE[item] * net;
        return PRICE[item];
    }

    boolean maxed(int item) {
        switch (item) {
            case BUY_FOOD: return food >= FOOD_MAX;
            case BUY_NET: return net >= NET_MAX;
            case BUY_CURRENT: return current;
            case BUY_CORAL: return corals.size() >= CORAL_MAX;
            default:
                if (isHelperItem(item)) return hasHelper(item - BUY_PUFFER);
                return countAliveFish() >= maxFish();
        }
    }

    boolean canBuy(int item) {
        return !won && !lost && offers(item) && !maxed(item) && money >= price(item);
    }

    int maxFish() {
        int n = 7;
        for (Coral c : corals) n += 1 + c.stage;
        return n;
    }

    /** Hunger runs slower with coral in the tank. */
    float hungerRate() {
        float k = 0f;
        for (Coral c : corals) k += 0.12f * (1 + c.stage);
        return 1f / (1f + k);
    }

    /** Buys an item from the shop. A bought fish drops in from the surface. */
    boolean buy(int item) {
        if (!canBuy(item)) {
            emit(EV_DENY, width / 2, H, item);
            return false;
        }
        money -= price(item);
        switch (item) {
            case BUY_FOOD:
                food++;
                break;
            case BUY_NET:
                net++;
                break;
            case BUY_CURRENT:
                current = true;
                break;
            case BUY_CORAL: {
                Coral c = new Coral();
                c.x = coralSpot();
                c.seed = rnd.nextInt(1000);
                c.grow = 1f;
                corals.add(c);
                emit(EV_CORAL, c.x, floor, 0);
                break;
            }
            default: {
                if (isHelperItem(item)) {
                    Helper h = addHelper(item - BUY_PUFFER);
                    emit(EV_HELPER, h.x, h.y, h.kind);
                    break;
                }
                Fish f = addFish(fishKindOf(item), width * (0.2f + 0.6f * rnd.nextFloat()), -40f);
                if (f.kind == SEAHORSE) f.coinT = 40f;
                f.vy = 260f;
                f.ty = H * 0.35f + rnd.nextFloat() * H * 0.3f;
                f.tx = f.x;
                f.retarget = 1.5f;
                emit(EV_SPLASH, f.x, 0f, item);
            }
        }
        emit(EV_BUY, width / 2, H, item);
        return true;
    }

    boolean hasHelper(int kind) {
        for (Helper h : helpers) if (h.kind == kind) return true;
        return false;
    }

    Helper addHelper(int kind) {
        Helper h = new Helper();
        h.kind = kind;
        h.homeX = width * (kind == PUFFER ? 0.5f : kind == OCTOPUS ? 0.7f : kind == TURTLE ? 0.3f : 0.9f);
        h.x = h.homeX;
        h.y = kind == CLAM ? floor - 26f * look : kind == PUFFER ? H * 0.3f : H * 0.6f;
        h.actT = kind == CLAM ? 20f : kind == PUFFER ? 6f : 2f;
        h.phase = rnd.nextFloat() * 6f;
        helpers.add(h);
        return h;
    }

    private float coralSpot() {
        float[] spots = {0.32f, 0.58f, 0.8f};
        for (float s : spots) {
            float x = width * s;
            boolean taken = false;
            for (Coral c : corals) if (Math.abs(c.x - x) < 50f) taken = true;
            if (!taken) return x;
        }
        return width * (0.25f + 0.6f * rnd.nextFloat());
    }

    /** Brings an invader in now (the demo and the tests use it). */
    void spawnInvader() {
        spawnInvader(SHADOW);
    }

    void spawnInvader(int kind) {
        if (invader != null && invader.alive) return;
        Invader v = new Invader();
        v.kind = kind;
        if (kind == WHIRL) {
            v.x = width * (0.3f + 0.4f * rnd.nextFloat());
            v.y = H * 0.45f;
            v.maxHp = 6;
        } else {
            boolean left = rnd.nextBoolean();
            v.x = left ? -160f : width + 160f;
            v.y = H * 0.4f;
            v.face = left ? 1f : -1f;
            v.maxHp = 12;
        }
        v.hp = v.maxHp;
        invader = v;
        emit(EV_ALARM, v.x, v.y, kind);
    }

    private void hitInvader(float x, float y) {
        hitInvader(x, y, net);
    }

    private void hitInvader(float x, float y, int damage) {
        Invader v = invader;
        v.hp -= damage;
        v.hitT = 0f;
        if (v.kind == SHADOW) {
            float dx = v.x - x, dy = v.y - y;
            float d = (float) Math.max(1.0, Math.sqrt(dx * dx + dy * dy));
            v.vx += dx / d * 260f;
            v.vy += dy / d * 260f;
        }
        emit(EV_HIT, x, y, Math.max(0, v.hp));
        if (v.hp <= 0) {
            v.fleeT = 0f;
            emit(EV_FLEE, v.x, v.y, v.kind);
            for (int i = 0; i < 3; i++) dropCoin(i < 1 ? GOLD : SILVER, v.x + (rnd.nextFloat() - 0.5f) * 120f, v.y + (rnd.nextFloat() - 0.5f) * 60f);
        }
    }

    // ---------------- time ----------------

    void step(float dt) {
        acc += Math.min(dt, 0.25f);
        while (acc >= STEP) {
            acc -= STEP;
            tick(STEP);
        }
    }

    private void tick(float dt) {
        time += dt;
        if (won || lost) {   // the tank keeps living behind the end card, nothing else happens
            for (int i = 0; i < fish.size(); i++) moveFish(fish.get(i), dt, true);
            for (Helper h : helpers) h.phase += dt * 3f;
            return;
        }
        for (Pellet p : pellets) movePellet(p, dt);
        for (int i = 0; i < fish.size(); i++) moveFish(fish.get(i), dt, false);
        for (float[] b : births) {   // the seahorse's young, added after the loop over the fish
            if (countAliveFish() >= maxFish()) break;
            Fish f = addFish(ZARZIR, b[0], b[1]);
            f.hunger = 2f;
            emit(EV_BIRTH, f.x, f.y, ZARZIR);
        }
        births.clear();
        for (Helper h : helpers) moveHelper(h, dt);
        for (Coral c : corals) growCoral(c, dt);
        for (Coin c : coins) moveCoin(c, dt);
        moveInvader(dt);
        Level lv = lv();
        if (challenge && (lv.shadow || lv.whirl) && (invader == null || !invader.alive)) {
            invaderT -= dt;
            if (invaderT <= 0f) {
                int kind = lv.whirl && (!lv.shadow || nextInvader % 2 == 1) ? WHIRL : SHADOW;
                nextInvader++;
                spawnInvader(kind);
                invaderT = lv.invaderEvery * (0.85f + 0.3f * rnd.nextFloat());
            }
        }
        sweep();
        if (!won && !lost && countAliveFish() == 0 && countDying() == 0 && money < PRICE[BUY_ZARZIR] && coins.isEmpty()) {
            lost = true;   // both modes: an empty tank and no money to start again
            emit(EV_LOSE, width / 2, H / 2, level);
        }
    }

    private void movePellet(Pellet p, float dt) {
        if (!p.alive) return;
        p.age += dt;
        p.vy = Math.min(70f, p.vy + 30f * dt);
        p.y += p.vy * dt;
        p.x += (float) Math.sin(p.age * 3f + p.wob) * 12f * dt;
        if (p.y >= floor - 6f) {
            p.y = floor - 6f;
            p.vy = 0f;
            if (p.age > 14f) p.alive = false;   // rots on the sand
        }
    }

    private void growCoral(Coral c, float dt) {
        c.t += dt;
        c.grow = Math.max(0f, c.grow - dt * 1.2f);
        if (c.stage < 2 && c.t > 35f * (c.stage + 1)) {
            c.stage++;
            c.grow = 1f;
            emit(EV_GROW, c.x, floor - 60f, 9);
        }
        if (c.stage == 2) {
            c.pearlT += dt;
            if (c.pearlT > 25f) {
                c.pearlT = 0f;
                dropCoin(PEARL, c.x, floor - 90f * look);
            }
        }
    }

    private void moveFish(Fish f, float dt, boolean idle) {
        if (!f.alive) return;
        f.born += dt;
        f.gulp = Math.max(0f, f.gulp - dt * 3f);
        f.grow = Math.max(0f, f.grow - dt * 1.2f);
        if (f.dieT >= 0f) {   // belly up and float to the surface, then gone
            f.dieT += dt;
            f.vx *= 1f - dt * 2f;
            f.y -= 40f * dt;
            f.face += (0f - f.face) * dt;
            if (f.dieT > 2.6f) f.alive = false;
            return;
        }
        if (!idle) f.hunger += dt * hungerRate();
        int m = challenge ? 1 : 0;
        // a fish gets at least 6 s of plain hunger before it is sick (only the slow-hungering spine fish needs the push)
        float sickAt = Math.max(SICK_AT[m], HUNGRY_AT[f.kind] + 6f), dieAt = DIE_AT[m] + (sickAt - SICK_AT[m]);
        f.sick = f.hunger <= sickAt ? 0f : Math.min(1f, (f.hunger - sickAt) / (dieAt - sickAt));
        if (f.sick > 0f && !f.sickSent && !idle) {
            f.sickSent = true;
            emit(EV_SICK, f.x, f.y, f.kind);
        } else if (f.sick == 0f) f.sickSent = false;
        if (!idle && f.hunger > dieAt) {
            f.dieT = 0f;
            emit(EV_DIE, f.x, f.y, f.kind);
            return;
        }
        float speed;
        float gx, gy;
        Pellet food = !idle && f.hungry() && f.kind != SPINE ? nearestPellet(f.x, f.y) : null;
        Fish meal = !idle && f.hungry() && f.kind == SPINE ? nearestPrey(f) : null;   // the spine fish hunts small zarzir
        Invader v = !idle && invader != null && invader.alive && !invader.fleeing() ? invader : null;
        float pullX = 0f, pullY = 0f;
        if (v != null && v.pulling() && dist2(f.x, f.y, v.x, v.y) < sq(380f)) {
            float dx = v.x - f.x, dy = v.y - f.y;
            float d = (float) Math.max(1.0, Math.sqrt(dx * dx + dy * dy));
            float k = whirlPull(f);   // big fish and lantern fish fight the pull better
            pullX = (dx / d * 70f - dy / d * 60f) * k;   // drawn in and around
            pullY = (dy / d * 70f + dx / d * 60f) * k;
        }
        if (v != null && v.kind == SHADOW && dist2(f.x, f.y, v.x, v.y) < sq(260f)) {   // flee the shadow
            float dx = f.x - v.x, dy = f.y - v.y;
            float d = (float) Math.max(1.0, Math.sqrt(dx * dx + dy * dy));
            gx = f.x + dx / d * 200f;
            gy = f.y + dy / d * 200f;
            speed = FISH_FLEE;
        } else if (meal != null) {
            gx = meal.x;
            gy = meal.y;
            speed = CHASE[f.kind] * (1f - 0.5f * f.sick);
            if (dist2(f.x + f.face * f.size() * 0.45f, f.y, meal.x, meal.y) < sq(f.size() * 0.45f + meal.size() * 0.3f)) feast(f, meal);
        } else if (food != null) {
            gx = food.x;
            gy = food.y;
            speed = CHASE[f.kind] * (1f - 0.5f * f.sick);
            if (dist2(f.x + f.face * f.size() * 0.45f, f.y, food.x, food.y) < sq(f.size() * 0.45f + 10f)) eat(f, food);
        } else {
            f.retarget -= dt;
            if (f.retarget <= 0f || dist2(f.x, f.y, f.tx, f.ty) < sq(30f)) {
                f.tx = 60f + rnd.nextFloat() * (width - 120f);
                f.ty = H * 0.15f + rnd.nextFloat() * (floor - H * 0.25f);
                f.retarget = 3f + rnd.nextFloat() * 5f;
            }
            gx = f.tx;
            gy = f.ty + f.sick * (floor - f.ty) * 0.7f;   // a sick fish sinks toward the sand
            speed = WANDER[f.kind] * (1f - 0.6f * f.sick);
        }
        steer(f, gx, gy, speed, dt);
        f.x = clamp(f.x + (f.vx + pullX) * dt, 30f, width - 30f);
        f.y = clamp(f.y + (f.vy + pullY) * dt, H * 0.1f, floor - f.size() * 0.35f);
        float want = Math.abs(f.vx) > 8f ? Math.signum(f.vx) : f.face >= 0f ? 1f : -1f;
        f.face += (want - f.face) * Math.min(1f, dt * 5f);
        float sp = (float) Math.sqrt(f.vx * f.vx + f.vy * f.vy);
        f.phase += dt * (4f + sp * 0.045f);
        if (idle) return;
        // coins: medium and big zarzir, and the lantern fish; not while hungry
        if (f.kind == SPINE) {   // a pearl a little after each meal
            if (f.owe) {
                f.coinT -= dt;
                if (f.coinT <= 0f) {
                    f.owe = false;
                    dropCoin(PEARL, f.x, f.y + f.size() * 0.2f);
                }
            }
            return;
        }
        if (f.kind == SEAHORSE) {   // fed, it has a young zarzir now and then
            if (!f.hungry()) {
                f.coinT -= dt;
                if (f.coinT <= 0f) {
                    births.add(new float[]{f.x, f.y + f.size() * 0.3f});
                    f.coinT = 40f + rnd.nextFloat() * 8f;
                }
            }
            return;
        }
        boolean drops = f.kind == LANTERN || f.stage >= 1;
        if (drops && !f.hungry()) {
            f.coinT -= dt * (f.kind == LANTERN && (dark || world() == 2) ? 1.6f : 1f);
            if (f.coinT <= 0f) {
                int kind = f.kind == LANTERN ? GOLD : f.stage == 1 ? COPPER : SILVER;
                dropCoin(kind, f.x, f.y + f.size() * 0.2f);
                f.coinT = f.kind == LANTERN ? 16f + rnd.nextFloat() * 6f : 9f + rnd.nextFloat() * 4f;
            }
        }
    }

    /** How hard the whirlpool pulls a fish: every fish can be swallowed, the big ones resist longer. */
    static float whirlPull(Fish f) {
        switch (f.kind) {
            case LANTERN: return 0.8f;
            case SPINE: return 0.75f;
            case SEAHORSE: return 1f;
            default: return f.stage == 0 ? 1f : f.stage == 1 ? 0.95f : 0.85f;
        }
    }

    private Fish nearestPrey(Fish hunter) {
        Fish best = null;
        float bd = Float.MAX_VALUE;
        for (Fish f : fish) {
            if (f == hunter || !f.alive || f.dieT >= 0f || f.kind != ZARZIR || f.stage != 0 || f.born < 1f) continue;
            float d = dist2(hunter.x, hunter.y, f.x, f.y);
            if (d < bd) {
                bd = d;
                best = f;
            }
        }
        return best;
    }

    private void feast(Fish f, Fish prey) {
        prey.alive = false;
        f.hunger = 0f;
        f.gulp = 1f;
        f.owe = true;
        f.coinT = 2.5f;
        emit(EV_FEAST, prey.x, prey.y, prey.kind);
    }

    // ---------------- helpers ----------------

    private void moveHelper(Helper h, float dt) {
        h.t += dt;
        h.phase += dt * 3f;
        h.puff = Math.max(0f, h.puff - dt * 1.5f);
        h.actT -= dt;
        h.inkT -= dt;
        float gx, gy, sp;
        switch (h.kind) {
            case PUFFER: {
                gx = h.homeX + (float) Math.sin(h.t * 0.21f) * width * 0.3f;
                gy = H * 0.28f + (float) Math.sin(h.t * 0.37f) * 60f;
                sp = 50f;
                if (h.actT <= 0f) {
                    Fish hf = hungriest();
                    if (hf != null && countAlivePellets() + 3 <= MAX_PELLETS) {
                        for (int k = 0; k < 3; k++) addPellet(hf.x + (k - 1) * 45f, Math.max(H * 0.1f, hf.y - 140f));
                        h.puff = 1f;
                        emit(EV_PUFF, h.x, h.y, 3);
                        h.actT = 18f;
                    } else h.actT = 1.5f;
                }
                break;
            }
            case OCTOPUS: {
                Invader v = invader;
                boolean fight = v != null && v.alive && !v.fleeing() && (v.hunting() || v.pulling());
                if (fight) {
                    gx = v.x;
                    gy = v.y + 40f;
                    sp = 210f;
                    if (dist2(h.x, h.y, v.x, v.y) < sq(140f * look) && h.actT <= 0f) {
                        hitInvader(h.x, h.y, 1);
                        h.actT = 1.0f;
                        if (v.kind == SHADOW && h.inkT <= 0f) {
                            v.slowT = 2.5f;
                            h.inkT = 6f;
                            emit(EV_INK, h.x, h.y, 0);
                        }
                    }
                } else {
                    gx = h.homeX + (float) Math.sin(h.t * 0.3f) * 90f;
                    gy = floor - 70f * look;
                    sp = 60f;
                }
                break;
            }
            case TURTLE: {
                Fish tf = h.target != null && h.target.alive && h.target.dieT < 0f && h.target.sick > 0f ? h.target : null;
                if (tf == null && h.actT <= 0f) {
                    tf = sickest();
                    if (tf == null) h.actT = 1f;
                }
                h.target = tf;
                if (tf != null) {
                    gx = tf.x;
                    gy = tf.y;
                    sp = 150f;
                    if (dist2(h.x, h.y, tf.x, tf.y) < sq(60f * look)) {
                        tf.hunger = 0f;
                        tf.sick = 0f;
                        emit(EV_HEAL, tf.x, tf.y, tf.kind);
                        h.target = null;
                        h.actT = 20f;
                    }
                } else {
                    gx = h.homeX + (float) Math.sin(h.t * 0.17f) * width * 0.25f;
                    gy = H * 0.62f + (float) Math.sin(h.t * 0.29f) * 50f;
                    sp = 40f;
                }
                break;
            }
            default: {   // the clam sits on the sand and pays interest
                gx = h.homeX;
                gy = floor - 26f * look;
                sp = 0f;
                if (h.actT <= 0f) {
                    int add = Math.min(40, money * 4 / 100);
                    if (add > 0) {
                        money += add;
                        h.puff = 1f;
                        emit(EV_INTEREST, h.x, h.y - 40f, add);
                    }
                    h.actT = 20f;
                }
            }
        }
        if (sp > 0f) {
            float dx = gx - h.x, dy = gy - h.y;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            float wx = d > 1f ? dx / d * sp : 0f, wy = d > 1f ? dy / d * sp * 0.8f : 0f;
            if (d < 50f) {
                wx *= d / 50f;
                wy *= d / 50f;
            }
            float k = Math.min(1f, dt * 2f);
            h.vx += (wx - h.vx) * k;
            h.vy += (wy - h.vy) * k;
            h.x = clamp(h.x + h.vx * dt, 40f, width - 40f);
            h.y = clamp(h.y + h.vy * dt, H * 0.1f, floor - 20f);
            if (Math.abs(h.vx) > 8f) h.face += (Math.signum(h.vx) - h.face) * Math.min(1f, dt * 4f);
        }
    }

    private Fish hungriest() {
        Fish best = null;
        for (Fish f : fish) if (f.alive && f.dieT < 0f && f.hungry() && f.kind != SPINE && (best == null || f.hunger > best.hunger)) best = f;
        return best;
    }

    private Fish sickest() {
        Fish best = null;
        for (Fish f : fish) if (f.alive && f.dieT < 0f && f.sick > 0f && (best == null || f.sick > best.sick)) best = f;
        return best;
    }

    private void steer(Fish f, float gx, float gy, float speed, float dt) {
        float dx = gx - f.x, dy = gy - f.y;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        float wx = d > 1f ? dx / d * speed : 0f, wy = d > 1f ? dy / d * speed * 0.7f : 0f;
        if (d < 60f) {   // arrive gently
            wx *= d / 60f;
            wy *= d / 60f;
        }
        float k = Math.min(1f, dt * 2.6f);
        f.vx += (wx - f.vx) * k;
        f.vy += (wy - f.vy) * k;
    }

    private void eat(Fish f, Pellet p) {
        p.alive = false;
        f.hunger = 0f;
        f.gulp = 1f;
        f.fed += food;
        emit(EV_EAT, p.x, p.y, f.kind);
        int need = f.stage == 0 ? 3 : 5;
        if (f.kind == ZARZIR && f.stage < 2 && f.fed >= need) {
            f.stage++;
            f.fed = 0;
            f.grow = 1f;
            f.coinT = Math.min(f.coinT, 3f);
            emit(EV_GROW, f.x, f.y, f.stage);
        }
    }

    void dropCoin(int kind, float x, float y) {
        Coin c = new Coin();
        c.kind = kind;
        c.x = clamp(x, 20f, width - 20f);
        c.y = y;
        c.vy = 20f;
        c.spin = rnd.nextFloat() * 6.28f;
        coins.add(c);
        emit(EV_COIN, c.x, c.y, kind);
    }

    private void moveCoin(Coin c, float dt) {
        if (!c.alive) return;
        c.age += dt;
        c.spin += dt * 5f;
        Invader v = invader;
        if (v != null && v.alive && !v.fleeing() && v.kind == WHIRL && dist2(c.x, c.y, v.x, v.y) < sq(380f)) {
            // the whirlpool pulls coins in, round and round, and swallows them
            float dx = v.x - c.x, dy = v.y - c.y;
            float d = (float) Math.max(1.0, Math.sqrt(dx * dx + dy * dy));
            c.x += (dx / d * 110f - dy / d * 140f) * dt;
            c.y += (dy / d * 110f + dx / d * 140f) * dt;
            c.floorT = -1f;
            c.swirl += dt;
            if (d < 30f) {
                c.alive = false;
                emit(EV_SWIRL, c.x, c.y, c.kind);
            }
            return;
        }
        if (c.floorT < 0f) {
            c.vy = Math.min(95f, c.vy + 60f * dt);
            c.y += c.vy * dt;
            if (c.y >= floor - 14f) {
                c.y = floor - 14f;
                c.floorT = 0f;
                c.landT = 0f;
                emit(EV_LAND, c.x, c.y, c.kind);
            }
        } else {
            c.floorT += dt;
            c.landT += dt;
            if (current && c.floorT > 1.5f) pick(c);   // the current brings it home
            else if (c.floorT > COIN_LIFE) c.alive = false;   // lost in the sand
        }
    }

    private void moveInvader(float dt) {
        Invader v = invader;
        if (v == null || !v.alive) return;
        v.t += dt;
        v.spin += dt * (v.fleeing() ? 14f : 4f);
        if (v.hitT >= 0f) {
            v.hitT += dt;
            if (v.hitT > 0.35f) v.hitT = -1f;
        }
        if (v.fleeing()) {
            v.fleeT += dt;
            if (v.kind == SHADOW) {
                v.vy -= 400f * dt;
                v.x += v.vx * dt;
                v.y += v.vy * dt;
            }
            if (v.fleeT > 1.6f) v.alive = false;
            return;
        }
        if (v.kind == WHIRL) {
            // drifts slowly; swallows the small fish that reach its eye; gives up after a while
            v.x += (float) Math.sin(v.t * 0.5f) * 40f * dt;
            v.y += (float) Math.cos(v.t * 0.37f) * 25f * dt;
            if (challenge && v.pulling()) {
                for (Fish f : fish) {
                    if (f.alive && f.dieT < 0f && dist2(f.x, f.y, v.x, v.y) < sq(40f + f.size() * 0.15f)) {
                        f.alive = false;
                        v.ate++;
                        emit(EV_CHOMP, f.x, f.y, f.kind);
                    }
                }
            }
            if (v.t > 32f || v.ate >= WHIRL_FULL) {
                v.fleeT = 0f;
                emit(EV_FLEE, v.x, v.y, -1);
            }
            return;
        }
        // the prey: kept while it lives (so the marked fish is the one in danger), else the nearest
        Fish prey = v.target != null && v.target.alive && v.target.dieT < 0f ? v.target : null;
        if (prey == null) {
            float nd = Float.MAX_VALUE;
            for (Fish f : fish) {
                if (!f.alive || f.dieT >= 0f) continue;
                float d = dist2(v.x, v.y, f.x, f.y);
                if (d < nd) {
                    nd = d;
                    prey = f;
                }
            }
        }
        v.target = v.hunting() ? prey : null;
        float bd = prey != null ? dist2(v.x, v.y, prey.x, prey.y) : Float.MAX_VALUE;
        float gx = prey != null ? prey.x : width / 2, gy = prey != null ? prey.y : H * 0.4f;
        if (!v.hunting()) {   // coming in: slowly toward the middle of the tank, no catching yet
            gx = width / 2f;
            gy = H * 0.4f;
        }
        float dx = gx - v.x, dy = gy - v.y;
        float d = (float) Math.max(1.0, Math.sqrt(dx * dx + dy * dy));
        float sp = !v.hunting() ? 130f : d < LUNGE_RANGE ? LUNGE_SPEED : HUNT_SPEED;
        if (v.slowT > 0f) {
            v.slowT -= dt;
            sp *= 0.55f;
        }
        sp *= 0.7f + 0.6f * (float) Math.max(0.0, Math.sin(v.t * 2.4f));   // pulses: a jet then a glide
        float k = Math.min(1f, dt * 1.8f);
        v.vx += (dx / d * sp - v.vx) * k;
        v.vy += (dy / d * sp - v.vy) * k;
        v.x += v.vx * dt;
        v.y += v.vy * dt;
        v.y = clamp(v.y, H * 0.12f, floor - 80f);
        if (Math.abs(v.vx) > 10f) v.face += (Math.signum(v.vx) - v.face) * Math.min(1f, dt * 3f);
        if (prey != null && challenge && v.hunting() && bd < sq(55f * look + prey.size() * 0.3f)) {
            prey.alive = false;
            v.target = null;
            v.ate++;
            emit(EV_CHOMP, prey.x, prey.y, prey.kind);
            if (v.ate >= SHADOW_FULL) {   // full: it swims off
                v.fleeT = 0f;
                v.vx = (v.x < width / 2 ? -1f : 1f) * 200f;
                emit(EV_FLEE, v.x, v.y, -1);
            }
        }
    }

    private void sweep() {
        for (int i = pellets.size() - 1; i >= 0; i--) if (!pellets.get(i).alive) pellets.remove(i);
        for (int i = coins.size() - 1; i >= 0; i--) if (!coins.get(i).alive) coins.remove(i);
        for (int i = fish.size() - 1; i >= 0; i--) if (!fish.get(i).alive) fish.remove(i);
        if (invader != null && !invader.alive) invader = null;
    }

    // ---------------- save ----------------

    /** The level in progress as JSON (fish, corals, coins on the way, upgrades). Pellets and an invader are not kept. */
    JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("level", level).put("challenge", challenge).put("money", money).put("chest", chest).put("food", food)
                    .put("net", net).put("current", current).put("time", (double) time).put("invaderT", (double) invaderT)
                    .put("width", (double) width).put("won", won).put("lost", lost);
            JSONArray fa = new JSONArray();
            for (Fish f : fish) {
                if (!f.alive || f.dieT >= 0f) continue;
                fa.put(new JSONArray().put(f.kind).put(f.stage).put((double) f.x).put((double) f.y).put((double) f.hunger)
                        .put(f.fed).put((double) f.coinT));
            }
            o.put("fish", fa);
            JSONArray ca = new JSONArray();
            for (Coral c : corals) ca.put(new JSONArray().put((double) c.x).put(c.stage).put((double) c.t).put((double) c.pearlT).put(c.seed));
            o.put("corals", ca);
            JSONArray ka = new JSONArray();
            for (Coin c : coins) if (c.alive) ka.put(new JSONArray().put(c.kind).put((double) c.x).put((double) c.y));
            o.put("coins", ka);
            JSONArray ha = new JSONArray();
            for (Helper h : helpers) ha.put(new JSONArray().put(h.kind).put((double) h.x).put((double) h.y).put((double) h.actT));
            o.put("helpers", ha);
        } catch (org.json.JSONException ignored) {
        }
        return o;
    }

    /** A level back from toJson, in a tank `width` wide (positions are scaled if the screen changed). Null if unreadable. */
    static AquaSim fromJson(JSONObject o, float width, float look, long seed) {
        try {
            AquaSim s = new AquaSim(width, seed);
            s.look = look;
            s.level = Math.max(0, Math.min(LEVELS.length - 1, o.getInt("level")));
            s.challenge = o.getBoolean("challenge");
            s.money = Math.max(0, o.getInt("money"));
            s.chest = Math.max(0, o.getInt("chest"));
            s.food = Math.max(1, Math.min(FOOD_MAX, o.optInt("food", 1)));
            s.net = Math.max(1, Math.min(NET_MAX, o.optInt("net", 1)));
            s.current = o.optBoolean("current", false);
            s.time = (float) o.optDouble("time", 0);
            s.invaderT = (float) o.optDouble("invaderT", 60);
            s.won = o.optBoolean("won", false);
            s.lost = o.optBoolean("lost", false);
            float kx = s.width / (float) Math.max(400.0, o.optDouble("width", s.width));
            JSONArray fa = o.getJSONArray("fish");
            for (int i = 0; i < fa.length(); i++) {
                JSONArray a = fa.getJSONArray(i);
                int fk = a.getInt(0);
                if (fk < 0 || fk >= FISH_KINDS) continue;   // a kind this version does not know
                Fish f = s.addFish(fk, (float) a.getDouble(2) * kx, (float) a.getDouble(3));
                f.stage = Math.max(0, Math.min(2, a.getInt(1)));
                f.hunger = Math.min((float) a.getDouble(4), 10f);   // a save from before fish could die: hungry, not dead
                f.fed = a.getInt(5);
                f.coinT = (float) a.getDouble(6);
            }
            JSONArray ca = o.optJSONArray("corals");
            for (int i = 0; ca != null && i < ca.length() && i < CORAL_MAX; i++) {
                JSONArray a = ca.getJSONArray(i);
                Coral c = new Coral();
                c.x = (float) a.getDouble(0) * kx;
                c.stage = Math.max(0, Math.min(2, a.getInt(1)));
                c.t = (float) a.getDouble(2);
                c.pearlT = (float) a.getDouble(3);
                c.seed = a.getInt(4);
                s.corals.add(c);
            }
            JSONArray ka = o.optJSONArray("coins");
            for (int i = 0; ka != null && i < ka.length(); i++) {
                JSONArray a = ka.getJSONArray(i);
                Coin c = new Coin();
                c.kind = Math.max(0, Math.min(PEARL, a.getInt(0)));
                c.x = (float) a.getDouble(1) * kx;
                c.y = (float) a.getDouble(2);
                s.coins.add(c);
            }
            JSONArray ha = o.optJSONArray("helpers");
            for (int i = 0; ha != null && i < ha.length(); i++) {
                JSONArray a = ha.getJSONArray(i);
                int hk = a.getInt(0);
                if (hk < 0 || hk >= HELPER_KINDS || s.hasHelper(hk)) continue;
                Helper h = s.addHelper(hk);
                h.x = (float) a.getDouble(1) * kx;
                h.y = (float) a.getDouble(2);
                h.actT = Math.max(0f, (float) a.getDouble(3));
            }
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------- helpers ----------------

    private int countDying() {
        int n = 0;
        for (Fish f : fish) if (f.alive && f.dieT >= 0f) n++;
        return n;
    }

    int countAliveFish() {
        int n = 0;
        for (Fish f : fish) if (f.alive && f.dieT < 0f) n++;
        return n;
    }

    private int countAlivePellets() {
        int n = 0;
        for (Pellet p : pellets) if (p.alive) n++;
        return n;
    }

    private Pellet nearestPellet(float x, float y) {
        Pellet best = null;
        float bd = Float.MAX_VALUE;
        for (Pellet p : pellets) {
            if (!p.alive) continue;
            float d = dist2(x, y, p.x, p.y);
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    private void emit(int kind, float x, float y, int value) {
        if (events.size() > 200) events.remove(0);
        Event e = new Event();
        e.kind = kind;
        e.x = x;
        e.y = y;
        e.value = value;
        events.add(e);
    }

    static float clamp(float v, float lo, float hi) { return v < lo ? lo : v > hi ? hi : v; }
    static float sq(float v) { return v * v; }
    static float dist2(float ax, float ay, float bx, float by) { return sq(ax - bx) + sq(ay - by); }
}
