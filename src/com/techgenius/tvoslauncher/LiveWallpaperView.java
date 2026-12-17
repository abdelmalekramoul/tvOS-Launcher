package com.techgenius.tvoslauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * Procedural animated space wallpapers drawn live (no image assets):
 * deep space (twinkling stars + shooting stars), nebula (drifting colour clouds) and
 * interstellar (a distant black hole with a lensed glowing ring, slow star drift).
 */
final class LiveWallpaperView extends View {
    static final String OFF = "";
    static final String DEEP = "deep";
    static final String NEBULA = "nebula";
    static final String INTERSTELLAR = "interstellar";
    static final String VOYAGE = "voyage";
    static final String TELESCOPE = "telescope";
    static final String PULSAR = "pulsar";
    static final String[] MODES = {OFF, DEEP, NEBULA, INTERSTELLAR, VOYAGE, TELESCOPE, PULSAR};

    private static final long FRAME_MS = 33;

    private final String mode;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random(7);
    private final int N = 220;
    private final float[] sx = new float[N], sy = new float[N], sz = new float[N], sph = new float[N];
    private final int[] sc = new int[N];
    private float shootT = -1, shootX, shootY, shootDx, shootDy;
    private long nextShoot;
    private boolean running;
    private long t0;
    private int lastW, lastH;
    private Shader bgShader;

    static String get(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("live_wall", OFF);
    }

    static void set(Context c, String m) {
        c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("live_wall", m).apply();
    }

    static String title(Context c, String m) {
        switch (m) {
            case DEEP: return I18n.resourceString(c, R.string.live_deep);
            case NEBULA: return I18n.resourceString(c, R.string.live_nebula);
            case INTERSTELLAR: return I18n.resourceString(c, R.string.live_interstellar);
            case VOYAGE: return I18n.resourceString(c, R.string.live_voyage);
            case TELESCOPE: return I18n.resourceString(c, R.string.live_telescope);
            case PULSAR: return I18n.resourceString(c, R.string.live_pulsar);
            default: return I18n.resourceString(c, R.string.live_off);
        }
    }

    LiveWallpaperView(Context c, String mode) {
        super(c);
        this.mode = mode;
        setWillNotDraw(false);
        setFocusable(false);
        for (int i = 0; i < N; i++) {
            sx[i] = rnd.nextFloat();
            sy[i] = rnd.nextFloat();
            sz[i] = 0.25f + rnd.nextFloat() * 0.75f;   // depth: small/far .. big/near
            sph[i] = rnd.nextFloat() * 6.2832f;
            int k = rnd.nextInt(10);
            sc[i] = k < 6 ? 0xFFFFFFFF : k < 8 ? 0xFFBFD6FF : 0xFFFFE2B8;
        }
        t0 = SystemClock.uptimeMillis();
        nextShoot = t0 + 3000;
        if (real()) initReal();
    }

    // ---------------------------------------------------------------- realistic travel simulation
    // Stars live in 3D (x, y, depth z) and the camera glides forward, so near stars slide past
    // faster than far ones (parallax). Apparent brightness follows the inverse-square law, so far
    // stars stay sharp single-pixel points while the few near, bright ones grow halos and
    // diffraction spikes (4, 5, 6 or 8 rays, like real telescope images). Colours follow star
    // temperatures. Everything is vector-drawn at native resolution, so it stays crisp on a TV.
    private static final int[] PAL = {0xFFFFFFFF, 0xFFBCD2FF, 0xFFFFE9B8, 0xFFFFC48A, 0xFFFF9C7A};
    private static final int[] PAL_PICK = {0, 0, 0, 1, 1, 2, 2, 2, 3, 3, 4};
    private static final int[] SPIKE_PICK = {4, 6, 8, 5, 6, 8, 4, 6};
    private static final int SPR = 512;

    private int rn;
    private float[] rx, ry, rz, rb, rph, rrot;
    private int[] rcol, rsp;
    private final android.graphics.Bitmap[] sprite = new android.graphics.Bitmap[9];
    private final android.graphics.PorterDuffColorFilter[] tint = new android.graphics.PorterDuffColorFilter[5];
    private final Paint spr = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final android.graphics.Matrix mx = new android.graphics.Matrix();
    private final float[] gx = new float[16], gy = new float[16], gz = new float[16], gs = new float[16],
            gr = new float[16], gt = new float[16];
    private final int[] gc = new int[16];
    private Shader galWarm, galBlue;
    private final float[] pX = new float[3], pY = new float[3], pZ = new float[3], pP = new float[3], pPh = new float[3];
    private long lastMs;

    private boolean real() {
        return VOYAGE.equals(mode) || TELESCOPE.equals(mode) || PULSAR.equals(mode);
    }

    private void respawn(int i, boolean anywhere) {
        rz[i] = anywhere ? 0.04f + rnd.nextFloat() * 0.96f : 1f;
        rx[i] = (rnd.nextFloat() - 0.5f) * 4.8f;
        ry[i] = (rnd.nextFloat() - 0.5f) * 3.2f;
        float r = rnd.nextFloat();
        // most stars are faint; a few are intrinsically very bright
        float bright = TELESCOPE.equals(mode) ? 0.09f : 0.045f;
        rb[i] = r > 1f - bright ? 0.5f + rnd.nextFloat() * 1.1f : 0.03f + (float) Math.pow(rnd.nextFloat(), 2.2) * 0.30f;
        rcol[i] = PAL_PICK[rnd.nextInt(PAL_PICK.length)];
        rsp[i] = SPIKE_PICK[rnd.nextInt(SPIKE_PICK.length)];
        rrot[i] = rnd.nextFloat() * 360f;
        rph[i] = rnd.nextFloat();
    }

    private void initReal() {
        rn = TELESCOPE.equals(mode) ? 420 : PULSAR.equals(mode) ? 560 : 720;
        rx = new float[rn]; ry = new float[rn]; rz = new float[rn]; rb = new float[rn];
        rph = new float[rn]; rrot = new float[rn]; rcol = new int[rn]; rsp = new int[rn];
        for (int i = 0; i < rn; i++) respawn(i, true);
        for (int i = 0; i < 5; i++) {
            tint[i] = new android.graphics.PorterDuffColorFilter(PAL[i], android.graphics.PorterDuff.Mode.MULTIPLY);
        }
        for (int n : new int[]{4, 5, 6, 8}) sprite[n] = makeSpikes(n);
        for (int i = 0; i < gx.length; i++) respawnGalaxy(i, true);
        for (int i = 0; i < 3; i++) respawnPulsar(i, true);
        galWarm = new RadialGradient(0, 0, 1f, new int[]{0xC8FFE6B8, 0x50FFC890, 0x00000000},
                new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP);
        galBlue = new RadialGradient(0, 0, 1f, new int[]{0xC8D2E4FF, 0x508AA8FF, 0x00000000},
                new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP);
    }

    /** White diffraction-spike sprite with n rays (alternating long/short for 8), sharp at the core. */
    private android.graphics.Bitmap makeSpikes(int n) {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(SPR, SPR, android.graphics.Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float m = SPR / 2f;
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int k = 0; k < n; k++) {
            float len = (n == 8 && k % 2 == 1) ? m * 0.62f : (n == 5 && k % 2 == 1 ? m * 0.8f : m);
            c.save();
            c.rotate(k * 360f / n - 90f, m, m);
            q.setShader(new LinearGradient(m, m, m + len, m, new int[]{0xFFFFFFFF, 0x66FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.25f, 1f}, Shader.TileMode.CLAMP));
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(m, m - 2.4f);
            path.lineTo(m + len, m - 0.3f);
            path.lineTo(m + len, m + 0.3f);
            path.lineTo(m, m + 2.4f);
            path.close();
            c.drawPath(path, q);
            c.restore();
        }
        q.setShader(new RadialGradient(m, m, 34f, new int[]{0xFFFFFFFF, 0x80FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.25f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(m, m, 34f, q);
        return b;
    }

    private void respawnGalaxy(int i, boolean anywhere) {
        gz[i] = anywhere ? 0.45f + rnd.nextFloat() * 0.55f : 1f;
        gx[i] = (rnd.nextFloat() - 0.5f) * 4.4f;
        gy[i] = (rnd.nextFloat() - 0.5f) * 3.0f;
        gs[i] = 0.006f + rnd.nextFloat() * 0.016f;      // angular size (fraction of screen height / z)
        gr[i] = rnd.nextFloat() * 180f;
        gt[i] = 0.25f + rnd.nextFloat() * 0.6f;         // tilt (ellipse flattening)
        gc[i] = rnd.nextInt(3) == 0 ? 1 : 0;
    }

    private void respawnPulsar(int i, boolean anywhere) {
        pZ[i] = anywhere ? 0.5f + rnd.nextFloat() * 0.45f : 1f;
        pX[i] = (rnd.nextFloat() - 0.5f) * 2.6f;
        pY[i] = (rnd.nextFloat() - 0.5f) * 1.5f;
        pP[i] = 1.1f + rnd.nextFloat() * 2.2f;           // rotation period in seconds
        pPh[i] = rnd.nextFloat() * 6.2832f;
    }

    private void drawReal(Canvas c, int w, int h, float t) {
        long now = SystemClock.uptimeMillis();
        float dt = lastMs == 0 ? 0.033f : Math.min(0.1f, (now - lastMs) / 1000f);
        lastMs = now;
        float speed = TELESCOPE.equals(mode) ? 0.0055f : PULSAR.equals(mode) ? 0.0075f : 0.0095f;
        float s = Math.max(0.6f, h / 1080f);
        float cx = w / 2f, cy = h / 2f, f = h * 0.62f;
        c.save();
        c.rotate(t * 0.10f, cx, cy);   // very slow camera roll

        if (!TELESCOPE.equals(mode)) drawDust(c, w, h, t);

        // distant galaxies (deep-field view)
        if (TELESCOPE.equals(mode)) {
            p.setStyle(Paint.Style.FILL);
            for (int i = 0; i < gx.length; i++) {
                gz[i] -= speed * 0.6f * dt;
                float z = gz[i];
                float gxp = cx + gx[i] / z * f, gyp = cy + gy[i] / z * f;
                if (z < 0.3f || gxp < -0.3f * w || gxp > 1.3f * w || gyp < -0.3f * h || gyp > 1.3f * h) {
                    respawnGalaxy(i, false);
                    continue;
                }
                float size = gs[i] * h / z;
                c.save();
                c.translate(gxp, gyp);
                c.rotate(gr[i]);
                c.scale(size, size * gt[i]);
                p.setShader(gc[i] == 1 ? galBlue : galWarm);
                p.setAlpha((int) (255 * Math.min(1f, (1f - z) * 10f) * Math.min(1f, (z - 0.3f) * 6f)));
                c.drawCircle(0, 0, 1f, p);
                c.restore();
            }
            p.setShader(null);
            p.setAlpha(255);
        }

        p.setStyle(Paint.Style.FILL);
        int spikeBudget = 36;
        for (int i = 0; i < rn; i++) {
            rz[i] -= speed * dt;
            float z = rz[i];
            float px = cx + rx[i] / z * f, py = cy + ry[i] / z * f;
            if (z < 0.035f || px < -0.45f * w || px > 1.45f * w || py < -0.45f * h || py > 1.45f * h) {
                respawn(i, false);
                continue;
            }
            float m = rb[i] / (z * z);
            float tw = 1f - 0.12f * (float) Math.sin(t * (1.2f + rph[i] * 1.6f) + rph[i] * 40f) * (m < 1.2f ? 1f : 0.35f);
            float a = (0.20f + 0.80f * Math.min(1f, m / 1.4f)) * tw;
            a *= Math.min(1f, (1f - z) * 12f) * Math.min(1f, (z - 0.035f) * 25f);
            if (a <= 0.01f) continue;
            float r = (0.55f + 0.45f * (float) Math.sqrt(Math.min(m, 9f))) * s;
            int col = PAL[rcol[i]];
            if (m > 1.2f) {
                p.setColor((col & 0x00FFFFFF) | ((int) (a * 34) << 24));
                c.drawCircle(px, py, r * 4.5f, p);
            }
            p.setColor((col & 0x00FFFFFF) | ((int) (Math.min(1f, a) * 255) << 24));
            c.drawCircle(px, py, r, p);
            if (m > 2.2f && spikeBudget > 0) {
                spikeBudget--;
                float half = Math.min(300f, (36f + 30f * Math.min(m, 12f))) * s * 0.7f;
                float sc = half / (SPR / 2f);
                mx.reset();
                mx.postTranslate(-SPR / 2f, -SPR / 2f);
                mx.postRotate(rrot[i]);
                mx.postScale(sc, sc);
                mx.postTranslate(px, py);
                spr.setColorFilter(tint[rcol[i]]);
                spr.setAlpha((int) (255 * Math.min(1f, a) * Math.min(1f, (m - 2.2f) / 3f)));
                c.drawBitmap(sprite[rsp[i]], mx, spr);
            }
        }

        if (PULSAR.equals(mode)) drawPulsars(c, w, h, t, dt, speed, s, cx, cy, f);
        c.restore();
    }

    /** Faint Milky-Way-like dust band: soft overlapping clouds along a diagonal. */
    private void drawDust(Canvas c, int w, int h, float t) {
        float len = (float) Math.hypot(w, h);
        for (int i = 0; i < 14; i++) {
            float u = i / 13f - 0.5f;
            float x = w / 2f + u * len * 1.1f + (float) Math.sin(t * 0.03f + i) * w * 0.02f;
            float y = h / 2f + u * len * 0.45f + (float) Math.cos(t * 0.025f + i * 2f) * h * 0.04f;
            float r = h * (0.30f + 0.08f * (float) Math.sin(i * 1.9f));
            int base = (i % 3 == 0) ? 0xFF8E78B8 : (i % 3 == 1) ? 0xFF6F86B8 : 0xFFB89A86;
            p.setShader(new RadialGradient(x, y, r, new int[]{(base & 0x00FFFFFF) | (26 << 24), (base & 0x00FFFFFF) | (10 << 24), 0x00000000},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, r, p);
        }
        p.setShader(null);
    }

    private void drawPulsars(Canvas c, int w, int h, float t, float dt, float speed, float s,
                             float cx, float cy, float f) {
        for (int i = 0; i < 3; i++) {
            pZ[i] -= speed * 0.8f * dt;
            float z = pZ[i];
            float px = cx + pX[i] / z * f, py = cy + pY[i] / z * f;
            if (z < 0.3f || px < -0.2f * w || px > 1.2f * w || py < -0.2f * h || py > 1.2f * h) {
                respawnPulsar(i, false);
                continue;
            }
            float fade = Math.min(1f, (1f - z) * 8f) * Math.min(1f, (z - 0.3f) * 5f);
            float ang = pPh[i] + t * 6.2832f / pP[i];
            float flash = (float) Math.pow(0.5f + 0.5f * Math.cos(2f * ang), 10);
            float beam = Math.min(w, h) * 0.34f / (0.55f + z * 0.6f);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int k = 0; k < 2; k++) {
                float a = ang + k * 3.14159f;
                float tx = px + (float) Math.cos(a) * beam, ty = py + (float) Math.sin(a) * beam;
                p.setShader(new LinearGradient(px, py, tx, ty, 0xE6B4D8FF, 0x00B4D8FF, Shader.TileMode.CLAMP));
                p.setAlpha((int) (255 * fade * 0.28f));
                p.setStrokeWidth(9f * s);
                c.drawLine(px, py, tx, ty, p);
                p.setAlpha((int) (255 * fade));
                p.setStrokeWidth(2.2f * s);
                c.drawLine(px, py, tx, ty, p);
            }
            p.setShader(null);
            p.setAlpha(255);
            p.setStyle(Paint.Style.FILL);
            float halo = (16f + 40f * flash) * s;
            p.setShader(new RadialGradient(px, py, halo, new int[]{((int) (150 * fade) << 24) | 0x9CC8FF, 0x00000000},
                    null, Shader.TileMode.CLAMP));
            c.drawCircle(px, py, halo, p);
            p.setShader(null);
            p.setColor(((int) (255 * fade) << 24) | 0xFFFFFF);
            c.drawCircle(px, py, (1.8f + 1.6f * flash) * s, p);
        }
    }

    private void go() {
        if (!running && isAttachedToWindow() && getWindowVisibility() == VISIBLE && getVisibility() == VISIBLE) {
            running = true;
            postOnAnimation(tick);
        }
    }

    private final Runnable tick = new Runnable() {
        long last;

        @Override
        public void run() {
            if (!running) return;
            long now = SystemClock.uptimeMillis();
            if (now - last >= FRAME_MS) {
                last = now;
                invalidate();
            }
            postOnAnimation(this);
        }
    };

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        go();
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int v) {
        super.onWindowVisibilityChanged(v);
        if (v == VISIBLE) go(); else running = false;
    }

    @Override
    protected void onVisibilityChanged(View changed, int v) {
        super.onVisibilityChanged(changed, v);
        if (v == VISIBLE) go(); else running = false;
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float t = (SystemClock.uptimeMillis() - t0) / 1000f;
        if (w != lastW || h != lastH) {
            lastW = w;
            lastH = h;
            int top, bot;
            if (real()) { top = 0xFF000104; bot = 0xFF02040B; }
            else if (NEBULA.equals(mode)) { top = 0xFF05030F; bot = 0xFF0B0620; }
            else if (INTERSTELLAR.equals(mode)) { top = 0xFF000000; bot = 0xFF03050A; }
            else { top = 0xFF000208; bot = 0xFF040716; }
            bgShader = new LinearGradient(0, 0, 0, h, top, bot, Shader.TileMode.CLAMP);
        }
        p.setShader(bgShader);
        p.setStyle(Paint.Style.FILL);
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        if (real()) {
            drawReal(c, w, h, t);
            return;
        }
        if (NEBULA.equals(mode)) drawNebula(c, w, h, t);
        if (INTERSTELLAR.equals(mode)) drawBlackHole(c, w, h, t);
        drawStars(c, w, h, t);
        if (DEEP.equals(mode)) drawShooting(c, w, h, t);
    }

    private void cloud(Canvas c, float cx, float cy, float r, int color, int alpha) {
        int mid = (color & 0x00FFFFFF) | (alpha << 24);
        p.setShader(new RadialGradient(cx, cy, r, new int[]{mid, (color & 0x00FFFFFF) | ((alpha / 3) << 24), 0x00000000},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);
    }

    private void drawNebula(Canvas c, int w, int h, float t) {
        float s = Math.max(w, h);
        int[] cols = {0xFF6A2BD9, 0xFF1F6BFF, 0xFFD4268F, 0xFF12B5C9, 0xFF5B2CB0, 0xFF2A4BD0};
        for (int i = 0; i < cols.length; i++) {
            float ph = i * 1.7f;
            float cx = w * (0.18f + 0.64f * ((i * 0.37f) % 1f)) + (float) Math.sin(t * 0.07f + ph) * w * 0.10f;
            float cy = h * (0.2f + 0.6f * ((i * 0.53f + 0.1f) % 1f)) + (float) Math.cos(t * 0.05f + ph) * h * 0.12f;
            float r = s * (0.38f + 0.10f * (float) Math.sin(t * 0.11f + ph));
            cloud(c, cx, cy, r, cols[i], 70);
        }
    }

    private void drawBlackHole(Canvas c, int w, int h, float t) {
        float cx = w * 0.70f, cy = h * 0.46f, R = h * 0.17f;
        // soft outer glow
        cloud(c, cx, cy, R * 4.2f, 0xFFFF9A3C, 46);
        // lensed accretion disk: bright flattened ellipse crossing the hole + halo ring around it
        c.save();
        c.rotate(-14f, cx, cy);
        float pulse = 0.88f + 0.12f * (float) Math.sin(t * 0.6f);
        p.setShader(new RadialGradient(cx, cy, R * 3.0f,
                new int[]{0x00000000, 0xEEFFE2B0, 0xCCFF8A2A, 0x00FF5A10},
                new float[]{0.28f, 0.42f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        c.save();
        c.scale(1f, 0.16f, cx, cy);
        c.drawCircle(cx, cy, R * 3.0f, p);
        c.restore();
        p.setShader(null);
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, R * 0.07f));
        p.setColor(Color.argb((int) (230 * pulse), 255, 214, 160));
        c.drawCircle(cx, cy, R * 1.08f, p);
        p.setStrokeWidth(R * 0.30f);
        p.setColor(Color.argb((int) (70 * pulse), 255, 150, 60));
        c.drawCircle(cx, cy, R * 1.18f, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.BLACK);
        c.drawCircle(cx, cy, R, p);
    }

    private void drawStars(Canvas c, int w, int h, float t) {
        boolean inter = INTERSTELLAR.equals(mode);
        p.setStyle(Paint.Style.FILL);
        float base = Math.min(w, h) / 540f;
        for (int i = 0; i < N; i++) {
            float z = sz[i];
            // slow parallax drift: near stars move faster
            float speed = (inter ? 0.012f : 0.006f) * z;
            float x = (sx[i] - t * speed) % 1f;
            if (x < 0) x += 1f;
            float y = sy[i] + (float) Math.sin(t * 0.05f + sph[i]) * 0.004f * z;
            float tw = 0.55f + 0.45f * (float) Math.sin(t * (0.8f + z * 1.6f) + sph[i]);
            int a = (int) (255 * (0.25f + 0.75f * z) * tw);
            p.setColor((sc[i] & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24));
            float r = (0.6f + 1.6f * z) * base;
            c.drawCircle(x * w, y * h, r, p);
            if (z > 0.9f && tw > 0.8f) {   // few bright stars get a faint glow
                p.setColor((sc[i] & 0x00FFFFFF) | (40 << 24));
                c.drawCircle(x * w, y * h, r * 3.2f, p);
            }
        }
    }

    private void drawShooting(Canvas c, int w, int h, float t) {
        long now = SystemClock.uptimeMillis();
        if (shootT < 0 && now >= nextShoot) {
            shootT = 0;
            shootX = w * (0.2f + rnd.nextFloat() * 0.7f);
            shootY = h * (0.05f + rnd.nextFloat() * 0.4f);
            float ang = (float) Math.toRadians(25 + rnd.nextInt(25));
            shootDx = -(float) Math.cos(ang);
            shootDy = (float) Math.sin(ang);
        }
        if (shootT >= 0) {
            shootT += FRAME_MS / 1000f;
            float len = Math.min(w, h) * 0.22f;
            float head = shootT * w * 0.9f;
            float hx = shootX + shootDx * head, hy = shootY + shootDy * head;
            float tx = hx - shootDx * len, ty = hy - shootDy * len;
            float fade = Math.max(0f, 1f - shootT / 0.9f);
            p.setShader(new LinearGradient(tx, ty, hx, hy, 0x00FFFFFF,
                    ((int) (230 * fade) << 24) | 0xFFFFFF, Shader.TileMode.CLAMP));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, h / 270f));
            p.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(tx, ty, hx, hy, p);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            if (shootT > 0.9f) {
                shootT = -1;
                nextShoot = now + 4000 + rnd.nextInt(7000);
            }
        }
    }
}
