package io.github.homelouis.carops;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.opengl.GLES30;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Your car on a road. Units: the screen is 1250 x 750, the camera is 1.8 m above the road, the horizon is at y = 300.
 * The road bends by a curvature k (1/m): its centre line is x = k * z * z / 2.
 */
final class Road {
    static final float BEND = .0042f; // The sharpest bend that still looks right.
    private static final int CITY = 0, STARS = 1, MOON = 2, DUSK = 3, DAWN = 4, DAY = 5, RAIN = 6, OVERCAST = 7, NIGHT = -1;
    private static final String[] SKIES = {"night-city", "night-stars", "night-moon", "dusk", "dawn", "day", "rain", "overcast"};
    /** Hour; sky; light on the ground, red green blue; street lamps; brightness of the car picture. */
    private static final float[][] HOURS = {
            {0, NIGHT, .10f, .13f, .20f, 1, 1}, {4.9f, NIGHT, .10f, .13f, .20f, 1, 1}, {5.9f, DAWN, .42f, .38f, .40f, .55f, 1.2f},
            {7.2f, DAY, .95f, .93f, .90f, 0, 1.55f}, {12, DAY, 1.08f, 1.10f, 1.13f, 0, 1.65f}, {16.6f, DAY, 1, .98f, .94f, 0, 1.58f},
            {18.2f, DUSK, .42f, .31f, .30f, .45f, 1.2f}, {19.2f, NIGHT, .12f, .15f, .22f, 1, 1}, {24, NIGHT, .10f, .13f, .20f, 1, 1}};
    /** Hour; colour of the whole picture; colour of the sun. */
    private static final float[][] MOOD = {
            {0, .94f, .98f, 1.08f, 1, .5f, .3f}, {5, .94f, .96f, 1.08f, 1, .45f, .32f}, {6, 1.08f, .95f, .98f, 1, .52f, .34f},
            {7, 1.08f, 1, .90f, 1, .78f, .50f}, {9, 1.01f, 1, .98f, 1, .94f, .82f}, {12, 1, 1, 1, 1, .98f, .94f},
            {15.5f, 1.03f, 1, .95f, 1, .90f, .70f}, {17.2f, 1.14f, .98f, .80f, 1, .66f, .30f}, {18.1f, 1.15f, .90f, .82f, 1, .40f, .16f},
            {18.8f, .95f, .93f, 1.12f, 1, .30f, .16f}, {20, .94f, .98f, 1.08f, 1, .5f, .3f}, {24, .94f, .98f, 1.08f, 1, .5f, .3f}};
    private static final float RISE = 6.1f, SET = 18.25f;
    /** Wetness 0 to 1; rain; metres until the road fades; puddles; lightning. */
    private static final float[] DRY = {.06f, 0, 200, 0, 0}, WET = {.6f, 0, 190, .5f, 0}, SHOWER = {1, .75f, 125, .8f, 0},
            STORM = {1, 1.25f, 85, 1, 1}, FOG = {.4f, 0, 42, .1f, 0};
    private static final String[] PLANTS = {"tree-1.webp", "tree-2.webp", "palm-1.webp", "bush-1.webp"};
    private static final float[] LANES = {-3.5f, 3.5f, 0, -3.5f}, WARM = {1, .74f, .42f};
    private static final float CAR_X = 380, CAR_Y = 250, CAR_W = 520, CAR_H = 400;

    /**
     * How far the car's back moves between two neighbouring pictures of it, in the order of LiveView.CARS: nothing above the first line,
     * all of it below the second. Lines and distance in pixels of a 780x600 picture, measured from the pictures.
     */
    private static final float[][] TURNED = {{150, 270, 12}, {80, 270, 12}, {-150, 310, 12.3f}, {40, 280, 12}, {-100, 290, 14}, {60, 300, 13.5f}, {-100, 300, 12.5f},
            {-100, 290, 12}, {-200, 270, 14.8f}, {-250, 280, 14.8f}, {-250, 280, 14.8f}, {-250, 280, 14.8f}, {110, 240, 16.5f}, {-50, 310, 13.5f}, {-150, 310, 12.5f},
            {-150, 270, 12.5f}, {0, 320, 12.8f}, {110, 200, 16.5f}, {60, 300, 10}, {230, 400, 13.5f}};

    /** Something standing or driving beside us, drawn far to near. */
    private static final class Thing {
        final float z, a, seed;
        final int kind; // Below zero: lamp, tail lamps, head lamps. Else a plant.
        Thing(float z, int kind, float a, float seed) { this.z = z; this.kind = kind; this.a = a; this.seed = seed; }
    }
    private static final int LAMP = -1, TAIL = -2, HEAD = -3;

    private final Gl gl;
    private final Gl.Program world, quad;
    private final Gl.Picture lamp;
    private final float[] view, seen; // The visible part, x y w h; and the same as drawn, mirrored where cars keep to the right.

    // Goals, set from outside.
    float hour = 12, speed, steer;
    String air = "dry", night = "city", car = "civic", colour = "grey";
    boolean gentle, thrifty; // thrifty: keep only the skies in use.

    private final float[] now = DRY.clone(), sky = new float[SKIES.length], amb = new float[3], tint = new float[3], sun = new float[3];
    private float v, turn, bend, brake, flash, lamps, carGain, pan, sunX, sunY, sunUp, sunLow;
    private double t, distance, traffic;
    private boolean fresh = true;

    Road(Gl gl, float[] view, float[] seen) throws IOException {
        this.gl = gl;
        this.view = view;
        this.seen = seen;
        world = gl.program(LiveView.WHOLE, "ground.glsl");
        quad = gl.program("#version 300 es\nin vec2 p;uniform vec4 r,v;out vec2 q;void main(){q=p*.5+.5;vec2 a=(r.xy+q*r.zw-v.xy)/v.zw;gl_Position=vec4(a.x*2.-1.,1.-a.y*2.,0,1);}", "quad.glsl");
        Bitmap b = lampPicture();
        lamp = Gl.upload(b, Gl.CLAMP, Gl.CLAMP);
        b.recycle();
    }

    /** How this weather changes the road. The codes are WMO's, as sent by Open-Meteo. */
    static String airFor(int code) { return code == 45 || code == 48 ? "fog" : code >= 95 ? "storm" : code > 57 ? "rain" : code > 48 ? "wet" : "dry"; }

    private static float[] airs(String name) {
        switch (name) {
            case "wet": return WET;
            case "rain": return SHOWER;
            case "storm": return STORM;
            case "fog": return FOG;
            default: return DRY;
        }
    }

    private static float ease(float a, float b, float dt, float rate) { return mix(a, b, 1 - (float) Math.exp(-dt * rate)); }
    private static float mix(float a, float b, float share) { return a + (b - a) * share; }
    private static float in01(float x) { return Math.max(0, Math.min(1, x)); }

    /** True while something is still changing, so that a parked car on a dry road costs almost nothing to show. */
    boolean moving() {
        float[] goal = airs(air);
        return v > 0 || speed >= 3 || now[1] > .02f || goal[1] > 0 || brake > .02f || Math.abs(now[0] - goal[0]) > .02f || Math.abs(now[2] - goal[2]) > 2
                || Math.abs(steer - turn) > 1 || !gl.idle();
    }

    void step(float dt) {
        t += dt;
        // GPS gives a speed about twice a second and wavers when parked, so ease towards it and come to a full stop below 3 km/h.
        float goal = speed < 3 ? 0 : speed;
        boolean slowing = goal < v - 3;
        brake = ease(brake, slowing ? 1 : 0, dt, slowing ? 14 : 3);
        v = ease(v, goal, dt, 2.6f);
        if (Math.abs(goal - v) < .4f) v = goal;
        turn = ease(turn, steer, dt, 3.2f);
        bend = BEND * (float) Math.tanh(turn / 70);
        float metres = v / 3.6f * (gentle ? .5f : 1) * dt;
        distance += metres;
        traffic += dt * Math.min(1, v / 40);
        pan += bend * metres * .42f;
        float[] a = airs(air);
        for (int i = 0; i < now.length; i++) now[i] = fresh ? a[i] : ease(now[i], a[i], dt, i == 1 ? 1.4f : .7f);
        float s = (float) (t % 7.3);
        flash = gentle ? 0 : now[4] * (strike(s, 2, 9) + .7f * strike(s, 2.22f, 6) + .45f * strike(s, 5.6f, 7));
        light(dt);
        fresh = false;
    }

    private static float strike(float s, float at, float fade) { return s > at ? (float) Math.exp(-(s - at) * fade) : 0; }

    private static int after(float[][] table, float hour) { int n = 1; while (n < table.length - 1 && table[n][0] <= hour) n++; return n; }

    private void light(float dt) {
        float h = ((hour % 24) + 24) % 24;
        int n = after(HOURS, h);
        float[] a = HOURS[n - 1], b = HOURS[n];
        float f = (h - a[0]) / (b[0] - a[0]), cloudy = Math.min(1, now[1] * 1.5f), dim = 1 - .45f * cloudy;
        float[] goal = new float[SKIES.length];
        for (int i = 0; i < 2; i++) {
            int s = (int) (i == 0 ? a : b)[1];
            float w = i == 0 ? 1 - f : f;
            goal[s != NIGHT ? s : night.equals("stars") ? STARS : night.equals("moon") ? MOON : CITY] += w * (1 - cloudy);
            goal[s == NIGHT ? RAIN : OVERCAST] += w * cloudy;
        }
        for (int i = 0; i < sky.length; i++) sky[i] = fresh ? goal[i] : ease(sky[i], goal[i], dt, 3);
        for (int i = 0; i < 3; i++) amb[i] = mix(a[2 + i], b[2 + i], f) * dim;
        lamps = Math.max(Math.max(mix(a[5], b[5], f), now[4] * .8f), Math.max(Math.min(.7f, now[1] * .5f), now[2] < 70 ? .6f : 0));
        carGain = 1 + (mix(a[6], b[6], f) - 1) * dim;

        // The sun climbs from the left and sets on the right. Only the lowest part of the sky shows, so it is out of sight around noon.
        float day = (h - RISE) / (SET - RISE), up = (float) Math.sin(Math.max(-.12f, Math.min(1.12f, day)) * Math.PI);
        float clear = Math.max(0, 1 - now[1] * 1.6f) * Math.min(1, (now[2] + 20) / 150);
        n = after(MOOD, h);
        a = MOOD[n - 1];
        b = MOOD[n];
        f = (h - a[0]) / (b[0] - a[0]);
        for (int i = 0; i < 3; i++) {
            tint[i] = 1 + (mix(a[1 + i], b[1 + i], f) - 1) * (.35f + .65f * clear);
            sun[i] = mix(a[4 + i], b[4 + i], f);
        }
        sunX = 640 + (day - .5f) * 400 - (float) Math.sin(pan * 6.283f) * 70;
        sunY = 226 - up * 430;
        sunUp = in01((up + .10f) * 5) * clear;
        sunLow = Math.max(0, 1 - Math.max(0, up) * 1.6f);
    }

    private Gl.Picture sky(int i) { return gl.picture(SKIES[i] + ".webp", Gl.MIRROR, Gl.CLAMP); }

    /** The road and everything along it. False while the first pictures are still being read. */
    boolean drawRoad() {
        int one = -1, two = -1;
        for (int i = 0; i < sky.length; i++) {
            if (sky[i] < .004f || sky(i) == null) continue;
            if (one < 0 || sky[i] > sky[one]) { two = one; one = i; } else if (two < 0 || sky[i] > sky[two]) two = i;
        }
        Gl.Picture asphalt = gl.picture("road.jpg", Gl.REPEAT, Gl.REPEAT), bumps = gl.picture("normal.jpg", Gl.REPEAT, Gl.REPEAT);
        Xpander model = Xpander.find(car);
        String bodyFile = carBodyFile(model);
        String lightsFile = model == null ? car + "-lights.webp" : model.brakeFile();
        Gl.Picture body = gl.picture(bodyFile, Gl.CLAMP, Gl.CLAMP);
        gl.picture(lightsFile, Gl.CLAMP, Gl.CLAMP);
        for (String p : PLANTS) gl.picture(p, Gl.CLAMP, Gl.CLAMP);
        if (one < 0 || asphalt == null || bumps == null) return false;
        if (body != null) {
            Set<String> keep = Set.of(bodyFile, lightsFile);
            for (String c : LiveView.CARS) gl.keepOnly(c + "-", keep);
            gl.keepOnly("xpander_", keep);
        }
        if (two < 0) two = one;
        if (thrifty) for (int i = 0; i < sky.length; i++) if (sky[i] < .004f) gl.keepOnly(SKIES[i] + ".", Set.of());

        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glUseProgram(world.id);
        Gl.bind(3, sky(two));
        Gl.bind(2, bumps);
        Gl.bind(1, asphalt);
        Gl.bind(0, sky(one));
        GLES30.glUniform1i(world.at("sky"), 0);
        GLES30.glUniform1i(world.at("road"), 1);
        GLES30.glUniform1i(world.at("nor"), 2);
        GLES30.glUniform1i(world.at("sky2"), 3);
        GLES30.glUniform4fv(world.at("v"), 1, seen, 0);
        GLES30.glUniform1f(world.at("sm"), two == one ? 0 : sky[two] / (sky[one] + sky[two]));
        GLES30.glUniform4f(world.at("sun"), sunX, sunY, sunUp, sunLow);
        GLES30.glUniform3fv(world.at("sc"), 1, sun, 0);
        GLES30.glUniform3fv(world.at("tint"), 1, tint, 0);
        GLES30.glUniform4f(world.at("m"), bend, (float) (distance % 4080), pan, v); // 4080 m is a whole number of lines, lamps and texture repeats.
        GLES30.glUniform3f(world.at("o"), now[0], lamps, (float) (t % 600));
        GLES30.glUniform3fv(world.at("amb"), 1, amb, 0);
        GLES30.glUniform1f(world.at("brake"), brake);
        GLES30.glUniform4f(world.at("air"), now[1], now[2], flash, now[3]);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);

        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glUseProgram(quad.id);
        GLES30.glUniform4fv(quad.at("v"), 1, seen, 0);
        GLES30.glUniform1i(quad.at("a"), 0);
        GLES30.glUniform1i(quad.at("b"), 1);
        for (Thing o : things()) drawThing(o);
        put(6, view[0], view[1], view[2], view[3], 0, 0, 0, 1);
        return true;
    }

    /** The car and what lies in front of it. Apart from the road, so that it can be drawn with every pixel of the screen. */
    void drawCar() {
        Xpander model = Xpander.find(car);
        String bodyFile = carBodyFile(model);
        String lightsFile = model == null ? car + "-lights.webp" : model.brakeFile();
        Gl.Picture body = gl.picture(bodyFile, Gl.CLAMP, Gl.CLAMP);
        Gl.Picture lights = gl.picture(lightsFile, Gl.CLAMP, Gl.CLAMP);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glUseProgram(quad.id);
        if (body != null) drawCar(body, lights, model);
        if (sunUp * sunLow > .05f && sunY < 330) {
            float[][] flares = {{.55f, 34, .05f}, {.9f, 16, .09f}, {1.35f, 58, .035f}, {1.7f, 24, .06f}};
            for (float[] f : flares) round(sunX + (640 - sunX) * f[0] * 1.6f, sunY + (420 - sunY) * f[0], f[1], sun, f[2] * sunUp * sunLow);
        }
        if (body != null && now[1] > .05f && v > 25) spray();
        if (now[1] > .02f) {
            float g = now[1] * .75f * (1 + flash);
            GLES30.glUniform2f(quad.at("f"), (float) (t % 600), v);
            put(5, view[0], view[1], view[2], view[3], .62f * g, .72f * g, .85f * g, 1);
        }
    }

    /** How far along the road the pattern that repeats every "step" metres has come. */
    private float past(float step) { return (float) (distance % step); }

    private List<Thing> things() {
        List<Thing> list = new ArrayList<>();
        for (int i = 0; i < 9; i++) for (int d = -1; d <= 1; d += 2) {
            float z = (i + (d > 0 ? .5f : 0)) * 34 - past(34);
            if (z > 4) list.add(new Thing(z, LAMP, d, 0));
        }
        long cell = (long) Math.floor(distance / 17);
        for (int i = 0; i < 20; i++) for (int d = -1; d <= 1; d += 2) {
            float z = i * 17 - past(17);
            double r = Math.sin((cell + i) % 100_000 * 91.7 + d * 37.3) * 4375.5;
            float f = (float) (r - Math.floor(r));
            if (z > 6 && f < .8f) list.add(new Thing(z + f * 6, (int) (f * 97) % PLANTS.length, d * (10.8f + f * 9), f));
        }
        for (int i = 0; i < 4; i++) list.add(new Thing(26 + i * 41 + (float) Math.sin(traffic * .11 + i * 2.1) * 11, TAIL, LANES[i], 0));
        for (int i = 0; i < 6; i++) {
            float z = 300 - (float) ((traffic * (16 + i * 2) + distance + i * 67) % 300);
            if (z > 12) list.add(new Thing(z, HEAD, 14 + i % 2 * 3.6f, 0));
        }
        list.sort((x, y) -> Float.compare(y.z, x.z));
        return list;
    }

    // Screen place of a point beside the road: u metres from the centre line, z ahead, y up.
    private float sx(float u, float z) { return 640 + (u + bend * z * z / 2) * 1166 / z; }
    private float sy(float y, float z) { return 300 + (1.8f - y) * 1166 / z; }

    private void drawThing(Thing o) {
        float z = o.z, m = 1166 / z, mist = (float) Math.exp(-Math.pow(z / now[2], 1.5) * (o.kind < 0 ? .45 : 1)), fade = in01((300 - z) / 90) * mist;
        if (o.kind == LAMP) {
            float x = sx(o.a * 8.3f, z), y = sy(0, z), h = 9 * m, w = h / 4 * -o.a, lx = sx(o.a * 6.5f, z), ly = sy(8.6f, z), r = m * 2.6f + 5;
            Gl.bind(0, lamp);
            float day = 1 + amb[1] * .4f;
            put(0, x - w * .15f, y - h, w, h, .75f * day, .78f * day, .85f * day, fade);
            round(lx, ly, r, WARM, .85f * lamps * fade);
            round(lx, ly, r * 4, WARM, .10f * lamps * fade);
            float wet = .30f * now[0] * lamps * fade;
            put(2, lx - m * .9f - 2, y, m * 1.8f + 4, (750 - y) * .75f + 20, WARM[0] * wet, WARM[1] * wet, WARM[2] * wet, 1);
        } else if (o.kind == TAIL || o.kind == HEAD) {
            boolean red = o.kind == TAIL;
            float[] c = red ? new float[]{1, .10f, .05f} : new float[]{.85f, .92f, 1};
            for (int d = -1; d <= 1; d += 2) {
                float x = sx(o.a + d * .7f, z), r = m * (red ? .28f : .5f) + 1.6f, y = sy(0, z), wet = .28f * now[0] * fade;
                round(x, sy(.75f, z), r * 2.2f, c, fade);
                if (red) put(2, x - r * 1.3f, y, r * 2.6f, (750 - y) * .35f, c[0] * wet, c[1] * wet, c[2] * wet, 1);
            }
        } else {
            Gl.Picture p = gl.picture(PLANTS[o.kind], Gl.CLAMP, Gl.CLAMP);
            if (p == null) return;
            float h = (o.kind == 3 ? 1.8f : o.kind == 2 ? 10 : 7 + o.seed * 3) * m, w = h * p.aspect * (o.seed > .4f ? 1 : -1);
            float near = .5f + .5f * (float) Math.cos((z + distance % 34) / 17 * Math.PI), b = (.22f + near * .30f) * lamps;
            Gl.bind(0, p);
            put(0, sx(o.a, z) - w / 2, sy(0, z) - h + .12f * m, w, h, b * 1.05f + amb[0] * .75f, b * .9f + amb[1] * .8f, b * .66f + amb[2] * .8f, fade);
        }
    }

    private String carBodyFile(Xpander model) {
        return model == null ? car + "-" + colour + ".webp" : model.turnFile();
    }

    private void drawCar(Gl.Picture body, Gl.Picture lights, Xpander model) {
        float at = Math.max(0, Math.min(12, 6 + bend / BEND * 6));
        float run = Math.min(1, v / 90), x = CAR_X + bend * 700, y = CAR_Y + (float) (Math.sin(t * 9.1) * Math.sin(t * 3.7)) * .7f * run;
        put(1, x + CAR_W * .12f, 575, CAR_W * .76f, 150, (.34f + .5f * brake) * Math.max(.12f, 1 - amb[1]), .03f, .015f, 1);
        float pale = model == null ? CarPaint.pale(colour) : 0;
        float g = carGain * (1 - .28f * pale * in01(carGain - .9f)) + flash * .7f;
        float low = sunUp * sunLow * (.45f - .25f * pale);
        float w = CAR_W, h = CAR_H;
        if (model != null) {
            // The atlas camera faces the tailgate. A positive road curve shows the opposite viewing angle.
            float cornering = bend / BEND;
            at = 15 - cornering * 12;
            float scale = 1.12f * (1 - .14f * Math.abs(cornering));
            w *= scale;
            h *= scale;
            float center = x + CAR_W / 2, ground = y + CAR_H * .80f;
            put(7, center - w * .32f, ground - h * .105f, w * .64f, h * .21f, 0, 0, 0, .75f);
            put(7, center + cornering * w * .28f - w * .09f, ground - h * .16f,
                    w * .18f, h * .12f, 0, 0, 0, .62f * Math.abs(cornering));
            x = center - w / 2;
            y = ground - h * .85f;
            GLES30.glUniform3f(quad.at("k"), 0, 1, 0);
        } else {
            float[] turned = TURNED[Math.max(0, LiveView.CARS.indexOf(car))];
            GLES30.glUniform3f(quad.at("k"), turned[0] / 600, turned[1] / 600, turned[2] / 780);
        }
        GLES30.glUniform1f(quad.at("tiles"), model == null ? 4 : 6);
        if (model == null) {
            int n = Math.min(11, (int) at);
            GLES30.glUniform2f(quad.at("f"), n, at - n);
        } else {
            // Closely spaced angles stay sharp even with distinctive taillights and wheel spokes.
            GLES30.glUniform2f(quad.at("f"), Math.round(at), 0);
        }
        Gl.bind(0, body);
        Gl.bind(1, body);
        put(3, x, y, w, h, tint[0] * g + low * sun[0], tint[1] * g + low * sun[1], tint[2] * g + low * sun[2], 1);
        if (lights == null || brake < .01f) return;
        Gl.bind(1, lights);
        Gl.bind(0, lights);
        put(4, x, y, w, h, brake, brake, brake, 1);
    }

    private void spray() {
        float p = Math.min(1, (v - 25) / 70) * now[1];
        for (int i = 0; i < 14; i++) {
            float f = (float) ((t * 1.7 + i * .137) % 1), x = 640 + bend * 700 + (i % 2 == 0 ? -1 : 1) * (104 + f * 46 + i * 37 % 23), r = 26 + f * 74;
            put(7, x - r, 592 - r * .7f - f * 18, 2 * r, 1.5f * r, .60f, .66f, .74f, p * .20f * (1 - f) * Math.min(1, f * 5));
        }
    }

    private void round(float x, float y, float r, float[] c, float g) { put(1, x - r, y - r, 2 * r, 2 * r, c[0] * g, c[1] * g, c[2] * g, 1); }

    private void put(int mode, float x, float y, float w, float h, float r, float g, float b, float a) {
        if (Math.min(x, x + w) > view[0] + view[2] || Math.max(x, x + w) < view[0] || y > view[1] + view[3] || y + h < view[1] || Math.abs(w) < .3f) return;
        GLES30.glUniform1i(quad.at("mode"), mode);
        GLES30.glUniform4f(quad.at("r"), x, y, w, h);
        GLES30.glUniform4f(quad.at("c"), r, g, b, a);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
    }

    private static Bitmap lampPicture() {
        Bitmap b = Bitmap.createBitmap(256, 1024, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(30, 0, 46, 0, new int[]{0xFF59616B, 0xFF2A3037, 0xFF11151A}, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP));
        Path pole = new Path();
        pole.moveTo(30, 1024);
        pole.lineTo(46, 1024);
        pole.lineTo(42, 120);
        pole.lineTo(34, 120);
        pole.close();
        c.drawPath(pole, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(8);
        p.setColor(0xFF3C444D);
        Path arm = new Path();
        arm.moveTo(38, 130);
        arm.quadTo(44, 46, 176, 40);
        c.drawPath(arm, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF4A525B);
        c.drawRoundRect(160, 30, 248, 44, 7, 7, p);
        p.setColor(0xFFFFF2D8);
        c.drawRoundRect(170, 43, 242, 49, 3, 3, p);
        return b;
    }
}
