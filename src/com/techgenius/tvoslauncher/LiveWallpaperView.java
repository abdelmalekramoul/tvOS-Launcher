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
    static final String[] MODES = {OFF, DEEP, NEBULA, INTERSTELLAR};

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
            if (NEBULA.equals(mode)) { top = 0xFF05030F; bot = 0xFF0B0620; }
            else if (INTERSTELLAR.equals(mode)) { top = 0xFF000000; bot = 0xFF03050A; }
            else { top = 0xFF000208; bot = 0xFF040716; }
            bgShader = new LinearGradient(0, 0, 0, h, top, bot, Shader.TileMode.CLAMP);
        }
        p.setShader(bgShader);
        p.setStyle(Paint.Style.FILL);
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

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
