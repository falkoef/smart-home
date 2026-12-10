package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Falquarium game logic: plain Java, no Android, deterministic for a given seed.
 * The world is 1000 units high and `width` units wide; the view scales it to the screen.
 * Time goes forward only through step(dt), in fixed substeps, so a video and a test replay the same game.
 * The view reads the public fields to draw, and drains `events` for particles and sound.
 */
final class AquaSim {
    static final float H = 1000f;
    static final float STEP = 1f / 60f;

    // Creature kinds (original Falquarium roster; this slice has the first two).
    static final int ZARZIR = 0, LANTERN = 1;
    // Coin kinds and their worth.
    static final int COPPER = 0, SILVER = 1, GOLD = 2, PEARL = 3;
    static final int[] COIN_VALUE = {15, 35, 120, 250};
    // Shop items.
    static final int BUY_ZARZIR = 0, BUY_LANTERN = 1, BUY_FOOD = 2;
    static final int[] PRICE = {100, 750, 300};
    static final int FOOD_COST = 5;
    static final int FOOD_MAX = 3;
    static final int MAX_FISH = 24;
    static final int MAX_PELLETS = 12;

    // Event kinds (particles and sound in the view).
    static final int EV_DROP = 0, EV_EAT = 1, EV_GROW = 2, EV_COIN = 3, EV_PICK = 4, EV_BUY = 5,
            EV_ALARM = 6, EV_HIT = 7, EV_FLEE = 8, EV_DIE = 9, EV_LAND = 10, EV_SPLASH = 11, EV_DENY = 12, EV_CHOMP = 13;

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
        float size() { return (kind == LANTERN ? 1.0f : (stage == 0 ? 0.62f : stage == 1 ? 0.86f : 1.12f)) * 62f * look; }
        boolean hungry() { return hunger > (kind == LANTERN ? 10f : 7f); }
        boolean starving() { return hunger > 26f; }
    }

    static final class Pellet {
        float x, y, vy, age, wob;
        boolean alive = true;
    }

    static final class Coin {
        int kind;
        float x, y, vy, spin, age, floorT = -1f, landT = -1f;
        boolean alive = true;
        int value() { return COIN_VALUE[kind]; }
    }

    static final class Invader {
        float x, y, vx, vy, t, hitT = -1f, fleeT = -1f, face = 1f;
        int hp, maxHp;
        boolean alive = true;
        boolean fleeing() { return fleeT >= 0f; }
    }

    final float width, floor;
    final Random rnd;
    final List<Fish> fish = new ArrayList<>();
    final List<Pellet> pellets = new ArrayList<>();
    final List<Coin> coins = new ArrayList<>();
    final List<Event> events = new ArrayList<>();
    Invader invader;

    int money = 200;
    int food = 1;                 // food level 1..FOOD_MAX: each pellet counts this many meals
    boolean challenge;            // calm: no invaders, fish only stop dropping coins when hungry
    boolean dark;                 // set by the view from the local clock (after sunset): the lantern fish shines
    float time;
    float invaderT = 55f;         // seconds to the next invader (challenge only)
    float hitPower = 1f;
    float look = 1f;              // see Fish.look: taps and bites follow the drawn size
    private float acc;

    AquaSim(float width, long seed) {
        this.width = Math.max(400f, width);
        this.floor = H * 0.86f;
        this.rnd = new Random(seed);
    }

    /** A fresh tank: two small fish. */
    static AquaSim start(float width, long seed, boolean challenge) {
        AquaSim s = new AquaSim(width, seed);
        s.challenge = challenge;
        s.addFish(ZARZIR, s.width * 0.35f, H * 0.45f);
        s.addFish(ZARZIR, s.width * 0.62f, H * 0.55f);
        return s;
    }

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

    // ---------------- input ----------------

    /** A tap in world units: hit the invader, else pick a coin, else drop food. Returns the event kind it caused, or -1. */
    int tap(float x, float y) {
        Invader v = invader;
        if (v != null && v.alive && !v.fleeing() && dist2(x, y, v.x, v.y) < sq(110f * look)) {
            hitInvader(x, y);
            return EV_HIT;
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
            best.alive = false;
            money += best.value();
            emit(EV_PICK, best.x, best.y, best.value());
            return EV_PICK;
        }
        if (v != null && v.alive && !v.fleeing()) return -1;   // no feeding while the shadow is in the tank: tap it
        if (y < H * 0.08f || y > floor) return -1;
        if (countAlive(pellets) >= MAX_PELLETS || money < FOOD_COST) {
            emit(EV_DENY, x, y, 0);
            return EV_DENY;
        }
        money -= FOOD_COST;
        Pellet p = new Pellet();
        p.x = clamp(x, 20f, width - 20f);
        p.y = y;
        p.vy = 40f;
        p.wob = rnd.nextFloat() * 6.28f;
        pellets.add(p);
        emit(EV_DROP, p.x, p.y, 0);
        return EV_DROP;
    }

    boolean canBuy(int item) {
        if (money < PRICE[item]) return false;
        if (item == BUY_FOOD) return food < FOOD_MAX;
        return countAliveFish() < MAX_FISH;
    }

    /** Buys an item from the shop. A bought fish drops in from the surface. */
    boolean buy(int item) {
        if (!canBuy(item)) {
            emit(EV_DENY, width / 2, H / 2, item);
            return false;
        }
        money -= PRICE[item];
        if (item == BUY_FOOD) {
            food++;
        } else {
            Fish f = addFish(item == BUY_LANTERN ? LANTERN : ZARZIR, width * (0.2f + 0.6f * rnd.nextFloat()), -40f);
            f.vy = 260f;
            f.ty = H * 0.35f + rnd.nextFloat() * H * 0.3f;
            f.tx = f.x;
            f.retarget = 1.5f;
            emit(EV_SPLASH, f.x, 0f, item);
        }
        emit(EV_BUY, width / 2, H, item);
        return true;
    }

    /** Brings the shadow in now (challenge mode; the demo and tests use it). */
    void spawnInvader() {
        if (invader != null && invader.alive) return;
        Invader v = new Invader();
        boolean left = rnd.nextBoolean();
        v.x = left ? -160f : width + 160f;
        v.y = H * 0.4f;
        v.face = left ? 1f : -1f;
        v.maxHp = 12;
        v.hp = v.maxHp;
        invader = v;
        emit(EV_ALARM, v.x, v.y, 0);
    }

    private void hitInvader(float x, float y) {
        Invader v = invader;
        v.hp -= (int) hitPower;
        v.hitT = 0f;
        float dx = v.x - x, dy = v.y - y;
        float d = (float) Math.max(1.0, Math.sqrt(dx * dx + dy * dy));
        v.vx += dx / d * 260f;
        v.vy += dy / d * 260f;
        emit(EV_HIT, x, y, v.hp);
        if (v.hp <= 0) {
            v.fleeT = 0f;
            emit(EV_FLEE, v.x, v.y, 0);
            // a shower of coins as it bursts away
            for (int i = 0; i < 6; i++) dropCoin(i < 2 ? GOLD : SILVER, v.x + (rnd.nextFloat() - 0.5f) * 120f, v.y + (rnd.nextFloat() - 0.5f) * 60f);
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
        for (Pellet p : pellets) movePellet(p, dt);
        for (int i = 0; i < fish.size(); i++) moveFish(fish.get(i), dt);
        for (Coin c : coins) moveCoin(c, dt);
        moveInvader(dt);
        if (challenge && (invader == null || !invader.alive)) {
            invaderT -= dt;
            if (invaderT <= 0f) {
                spawnInvader();
                invaderT = 70f + rnd.nextFloat() * 40f;
            }
        }
        sweep();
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

    private void moveFish(Fish f, float dt) {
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
        f.hunger += dt;
        if (challenge && f.starving()) {
            f.dieT = 0f;
            emit(EV_DIE, f.x, f.y, f.kind);
            return;
        }
        float speed;
        float gx, gy;
        Pellet food = f.hungry() ? nearestPellet(f.x, f.y) : null;
        Invader v = invader != null && invader.alive && !invader.fleeing() ? invader : null;
        if (v != null && dist2(f.x, f.y, v.x, v.y) < sq(260f)) {   // flee the shadow
            float dx = f.x - v.x, dy = f.y - v.y;
            float d = (float) Math.max(1.0, Math.sqrt(dx * dx + dy * dy));
            gx = f.x + dx / d * 200f;
            gy = f.y + dy / d * 200f;
            speed = 300f;
        } else if (food != null) {
            gx = food.x;
            gy = food.y;
            speed = f.kind == LANTERN ? 190f : 230f;
            if (dist2(f.x + f.face * f.size() * 0.45f, f.y, food.x, food.y) < sq(f.size() * 0.45f + 10f)) eat(f, food);
        } else {
            f.retarget -= dt;
            if (f.retarget <= 0f || dist2(f.x, f.y, f.tx, f.ty) < sq(30f)) {
                f.tx = 60f + rnd.nextFloat() * (width - 120f);
                f.ty = H * 0.15f + rnd.nextFloat() * (floor - H * 0.25f);
                f.retarget = 3f + rnd.nextFloat() * 5f;
            }
            gx = f.tx;
            gy = f.ty;
            speed = f.kind == LANTERN ? 55f : 80f;
        }
        steer(f, gx, gy, speed, dt);
        f.x = clamp(f.x + f.vx * dt, 30f, width - 30f);
        f.y = clamp(f.y + f.vy * dt, H * 0.1f, floor - f.size() * 0.35f);
        float want = Math.abs(f.vx) > 8f ? Math.signum(f.vx) : f.face >= 0f ? 1f : -1f;
        f.face += (want - f.face) * Math.min(1f, dt * 5f);
        float sp = (float) Math.sqrt(f.vx * f.vx + f.vy * f.vy);
        f.phase += dt * (4f + sp * 0.045f);
        // coins: medium and big zarzir, and the lantern fish; not while hungry
        boolean drops = f.kind == LANTERN || f.stage >= 1;
        if (drops && !f.hungry()) {
            f.coinT -= dt * (f.kind == LANTERN && dark ? 2.5f : 1f);
            if (f.coinT <= 0f) {
                int kind = f.kind == LANTERN ? GOLD : f.stage == 1 ? COPPER : SILVER;
                dropCoin(kind, f.x, f.y + f.size() * 0.2f);
                f.coinT = f.kind == LANTERN ? 9f + rnd.nextFloat() * 4f : 6f + rnd.nextFloat() * 4f;
            }
        }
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
            if (c.floorT > 7f) c.alive = false;   // lost in the sand
        }
    }

    private void moveInvader(float dt) {
        Invader v = invader;
        if (v == null || !v.alive) return;
        v.t += dt;
        if (v.hitT >= 0f) {
            v.hitT += dt;
            if (v.hitT > 0.35f) v.hitT = -1f;
        }
        if (v.fleeing()) {
            v.fleeT += dt;
            v.vy -= 400f * dt;
            v.x += v.vx * dt;
            v.y += v.vy * dt;
            if (v.fleeT > 1.6f) v.alive = false;
            return;
        }
        Fish prey = null;
        float bd = Float.MAX_VALUE;
        for (Fish f : fish) {
            if (!f.alive || f.dieT >= 0f) continue;
            float d = dist2(v.x, v.y, f.x, f.y);
            if (d < bd) {
                bd = d;
                prey = f;
            }
        }
        float gx = prey != null ? prey.x : width / 2, gy = prey != null ? prey.y : H * 0.4f;
        float dx = gx - v.x, dy = gy - v.y;
        float d = (float) Math.max(1.0, Math.sqrt(dx * dx + dy * dy));
        float sp = v.t < 2f ? 160f : 95f;   // pulses: a jet then a glide
        sp *= 0.6f + 0.8f * (float) Math.max(0.0, Math.sin(v.t * 2.4f));
        float k = Math.min(1f, dt * 1.8f);
        v.vx += (dx / d * sp - v.vx) * k;
        v.vy += (dy / d * sp - v.vy) * k;
        v.x += v.vx * dt;
        v.y += v.vy * dt;
        v.y = clamp(v.y, H * 0.12f, floor - 80f);
        if (Math.abs(v.vx) > 10f) v.face += (Math.signum(v.vx) - v.face) * Math.min(1f, dt * 3f);
        if (prey != null && challenge && bd < sq(55f * look + prey.size() * 0.3f)) {
            prey.alive = false;
            emit(EV_CHOMP, prey.x, prey.y, prey.kind);
        }
    }

    private void sweep() {
        for (int i = pellets.size() - 1; i >= 0; i--) if (!pellets.get(i).alive) pellets.remove(i);
        for (int i = coins.size() - 1; i >= 0; i--) if (!coins.get(i).alive) coins.remove(i);
        for (int i = fish.size() - 1; i >= 0; i--) if (!fish.get(i).alive) fish.remove(i);
        if (invader != null && !invader.alive) invader = null;
    }

    // ---------------- helpers ----------------

    int countAliveFish() {
        int n = 0;
        for (Fish f : fish) if (f.alive && f.dieT < 0f) n++;
        return n;
    }

    private static int countAlive(List<Pellet> ps) {
        int n = 0;
        for (Pellet p : ps) if (p.alive) n++;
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
