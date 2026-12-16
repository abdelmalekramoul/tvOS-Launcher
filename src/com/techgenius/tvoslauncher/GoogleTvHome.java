package com.techgenius.tvoslauncher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Google TV style home page for the Scenes look.
 *
 * One tall page made of fixed-size sections, each a single horizontal row:
 *   1. YouTube: big 16:9 Continue Watching cards (always shown, not only while YouTube is focused)
 *   2. Your apps: round icons
 *   3. Widgets: round icons (prayer times, football ...) that open in a fixed floating window
 *
 * The page is taller than the screen. Moving between sections never scrolls smoothly through them:
 * the page only jumps by whole sections, and only when the section you move to would not fit.
 * (With room for two sections, going from the first to the second changes nothing; going on to the
 * third hides the first and the second becomes the top one.)
 *
 * Item sizes are constants, so many apps or widgets just make a row longer; they never shrink icons
 * or previews.
 */
final class GoogleTvHome {

    /** Design units: the launcher's 960x540 grid (see Ui). */
    static final float VIEW_TOP = 100f;       // below the greeting / date / time header
    static final float SIDE = 44f;
    static final float TITLE_H = 26f;
    static final float ROW_PAD = 10f;         // room around items for the focus lift
    static final float SECTION_GAP = 8f;

    static final float VID_W = 232f, VID_H = 130f, VID_GAP = 16f, VID_TEXT_H = 38f;
    static final float ICON = 70f, ICON_GAP = 18f, ICON_W = 84f, ICON_LABEL_H = 18f;

    static final float PANEL_SCALE = 1.5f;    // widget card is designed at 290 x 96
    static final float CARD_W = 290f, CARD_H = 96f;

    static final float CELL_GAP = 4f;
    static final int MAX_VIDEOS = 12;
    static final String YT_PKG = "com.google.android.youtube.tv";

    static final String LAUNCHERX = "com.google.android.apps.tv.launcherx";
    static final String[] SECTION_IDS = {"video", "apps", "widgets"};

    // ---- user settings (per profile) ----
    private static SharedPreferences gp(Context c) {
        return Profiles.homePrefs(c);
    }

    static List<String> sectionOrder(Context c) {
        List<String> out = new ArrayList<>();
        String csv = gp(c).getString("gtv_sec_order", "video,apps,widgets");
        for (String id : csv.split(",")) {
            id = id.trim();
            if (!id.isEmpty() && !out.contains(id) && java.util.Arrays.asList(SECTION_IDS).contains(id)) out.add(id);
        }
        for (String id : SECTION_IDS) if (!out.contains(id)) out.add(id);
        return out;
    }

    static void moveSection(Context c, String id, int dir) {
        List<String> o = sectionOrder(c);
        int i = o.indexOf(id);
        int j = i + dir;
        if (i < 0 || j < 0 || j >= o.size()) return;
        o.remove(i);
        o.add(j, id);
        gp(c).edit().putString("gtv_sec_order", TextUtils.join(",", o)).apply();
    }

    static boolean sectionOn(Context c, String id) {
        return !gp(c).getBoolean("gtv_sec_off_" + id, false);
    }

    static void setSectionOn(Context c, String id, boolean on) {
        gp(c).edit().putBoolean("gtv_sec_off_" + id, !on).apply();
    }

    static String sectionTitle(Context c, String id) {
        if ("video".equals(id)) return I18n.resourceString(c, R.string.gtv_section_video);
        if ("apps".equals(id)) return I18n.resourceString(c, R.string.gtv_section_apps);
        return I18n.resourceString(c, R.string.gtv_section_widgets);
    }

    static boolean gridMode(Context c) {
        return "grid".equals(gp(c).getString("gtv_apps_mode", "row"));
    }

    static void setGridMode(Context c, boolean grid) {
        gp(c).edit().putString("gtv_apps_mode", grid ? "grid" : "row").apply();
    }

    /** 0 = automatic: as many columns as fit the screen width at the chosen icon size. */
    static int cols(Context c) {
        return Math.max(0, Math.min(20, gp(c).getInt("gtv_cols", 0)));
    }

    static int rows(Context c) {
        return Math.max(1, Math.min(10, gp(c).getInt("gtv_rows", 3)));
    }

    static int iconPct(Context c) {
        return Math.max(40, Math.min(200, gp(c).getInt("gtv_icon_pct", 100)));
    }

    static void setInt(Context c, String key, int v) {
        gp(c).edit().putInt(key, v).apply();
    }

    static String appsLayoutSummary(Context c) {
        return gridMode(c) ? ((cols(c) == 0 ? "auto" : String.valueOf(cols(c))) + " \u00D7 " + rows(c)) : I18n.resourceString(c, R.string.gtv_mode_row);
    }

    final MainActivity host;
    final SceneHome sh;
    final FrameLayout root;
    private final FrameLayout viewport;
    private final LinearLayout stack;

    boolean active;

    private final class Section {
        final String id;
        final LinearLayout box;
        final TextView title;
        final HorizontalScrollView scroll;
        final LinearLayout row;
        final List<View> items = new ArrayList<>();
        int focusIdx = 0;
        int heightPx;
        int topPx;
        FrameLayout gridHost;       // apps section only: app-drawer style grid
        LinearLayout gridStack;
        int gridTopRow = 0;

        Section(String id, float itemAreaU) {
            this.id = id;
            box = new LinearLayout(host);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setClipChildren(false);
            box.setClipToPadding(false);

            title = new TextView(host);
            Ui.textSize(title, 12.5f);
            title.setTypeface(Ui.font(host, "semibold"));
            title.setTextColor(0xE6F4F4F6);
            title.setShadowLayer(dp(6), 0, dp(1), 0x99000000);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setGravity(Gravity.CENTER_VERTICAL);
            title.setPadding(dp(SIDE), 0, dp(SIDE), 0);
            box.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(TITLE_H)));

            scroll = new HorizontalScrollView(host) {
                @Override public boolean executeKeyEvent(KeyEvent event) { return false; }
            };
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.setFocusable(false);
            scroll.setClipChildren(false);
            scroll.setClipToPadding(false);

            row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setClipChildren(false);
            row.setClipToPadding(false);
            row.setPadding(dp(SIDE), dp(ROW_PAD), dp(SIDE), dp(ROW_PAD));
            scroll.addView(row, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
            box.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(itemAreaU)));

            heightPx = dp(TITLE_H + itemAreaU + SECTION_GAP);
        }

        boolean visible() {
            return box.getVisibility() == View.VISIBLE;
        }

        void setItemArea(float u) {
            ViewGroup.LayoutParams lp = scroll.getLayoutParams();
            lp.height = dp(u);
            scroll.setLayoutParams(lp);
            heightPx = dp(TITLE_H + u + SECTION_GAP);
            ViewGroup.LayoutParams bl = box.getLayoutParams();
            if (bl != null && bl.height != heightPx) {
                bl.height = heightPx;
                box.setLayoutParams(bl);
            }
        }

        boolean contains(View v) {
            while (v != null) {
                if (v == row || (gridStack != null && v == gridStack)) return true;
                if (!(v.getParent() instanceof View)) return false;
                v = (View) v.getParent();
            }
            return false;
        }
    }

    private final Section secVideo;
    private final Section secApps;
    private final Section secWidgets;
    private final List<Section> all = new ArrayList<>();
    private Section curSec;
    private int offsetPx = 0;
    private int ytGen = 0;
    private String lastYtSig = null;
    private final android.util.LruCache<String, Bitmap> thumbs = new android.util.LruCache<>(24);

    // Floating widget window
    private FrameLayout panel;
    private View panelReturn;

    GoogleTvHome(MainActivity host, SceneHome sh) {
        this.host = host;
        this.sh = sh;

        root = new FrameLayout(host);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setVisibility(View.GONE);

        // Soft shade towards the bottom so text and icons stay readable on any wallpaper.
        View scrim = new View(host);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0x2E000000, 0xB8000000}));
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        viewport = new FrameLayout(host);
        viewport.setClipChildren(true);
        viewport.setClipToPadding(true);
        FrameLayout.LayoutParams vlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, host.screenH - dp(VIEW_TOP)));
        vlp.topMargin = dp(VIEW_TOP);
        root.addView(viewport, vlp);

        stack = new LinearLayout(host);
        stack.setOrientation(LinearLayout.VERTICAL);
        stack.setClipChildren(false);
        stack.setClipToPadding(false);
        viewport.addView(stack, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        float vidArea = ROW_PAD + VID_H + 6f + VID_TEXT_H + ROW_PAD;
        float iconArea = ROW_PAD + ICON + 4f + ICON_LABEL_H + ROW_PAD;
        secVideo = new Section("video", vidArea);
        secApps = new Section("apps", iconArea);
        secWidgets = new Section("widgets", iconArea);
        secApps.title.setText(I18n.resourceString(host, R.string.gtv_section_apps));
        secWidgets.title.setText(I18n.resourceString(host, R.string.gtv_section_widgets));
        secVideo.box.setVisibility(View.GONE);
        secWidgets.box.setVisibility(View.GONE);
        all.add(secVideo);
        all.add(secApps);
        all.add(secWidgets);
        for (Section s : all) {
            stack.addView(s.box, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, s.heightPx));
        }
        curSec = secApps;

        // Under the top bar buttons, above everything else of the old layout.
        sh.overlay.addView(root, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private int dp(float u) {
        return host.dp(u);
    }

    // ------------------------------------------------------------------ state

    private String lastOrderSig = "";

    /** Puts the sections in the user's order. */
    private void applyOrder() {
        List<String> ord = sectionOrder(host);
        String sig = TextUtils.join(",", ord);
        if (sig.equals(lastOrderSig)) return;
        lastOrderSig = sig;
        final List<String> o = ord;
        java.util.Collections.sort(all, (x, y) -> o.indexOf(x.id) - o.indexOf(y.id));
        stack.removeAllViews();
        for (Section s : all) {
            stack.addView(s.box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, s.heightPx));
        }
    }

    private float scale() {
        return iconPct(host) / 100f;
    }

    private float iconD() {
        return ICON * scale();
    }

    private float iconW() {
        return iconD() + 14f;
    }

    /**
     * Columns that really fit: the chosen count (0 = auto) limited by the screen width at the
     * current icon size. The block is centred, so left and right leftovers are always equal.
     */
    private int effCols() {
        float screenU = host.screenW / Math.max(1f, (float) dp(1f));
        float avail = screenU - 2f * SIDE;
        int fit = Math.max(1, (int) Math.floor((avail + CELL_GAP) / (iconW() + CELL_GAP)));
        int want = cols(host);
        return want <= 0 ? fit : Math.min(want, fit);
    }

    private float iconArea() {
        return ROW_PAD + iconD() + 4f + ICON_LABEL_H + ROW_PAD;
    }

    void setActive(boolean on) {
        active = on;
        root.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) {
            closePanel(false);
            return;
        }
        ExternalWidgets.startListening(host);
        applyOrder();
        refreshApps();
        refreshWidgets();
        refreshYoutube();
    }

    void clearMemory() {
        thumbs.evictAll();
    }

    boolean hasFocusInside() {
        View f = host.getCurrentFocus();
        while (f != null) {
            if (f == root) return true;
            if (!(f.getParent() instanceof View)) return false;
            f = (View) f.getParent();
        }
        return false;
    }

    private List<Section> visible() {
        List<Section> out = new ArrayList<>();
        for (Section s : all) if (s.visible()) out.add(s);
        return out;
    }

    /** Recomputes section offsets and the page height after a section appeared, vanished or changed. */
    private void layout() {
        int top = 0;
        for (Section s : all) {
            if (!s.visible()) continue;
            s.topPx = top;
            top += s.heightPx;
        }
        ViewGroup.LayoutParams lp = stack.getLayoutParams();
        int h = Math.max(1, top);
        if (lp.height != h) {
            lp.height = h;
            stack.setLayoutParams(lp);
        }
        int max = Math.max(0, top - viewportH());
        if (offsetPx > max) {
            offsetPx = max;
        }
        if (curSec != null && curSec.visible()) {
            offsetPx = offsetFor(curSec, offsetPx);
        }
        stack.setTranslationY(-offsetPx);
    }

    private int viewportH() {
        return Math.max(1, host.screenH - dp(VIEW_TOP));
    }

    /**
     * The page offset (always a section's top edge) that keeps {@code s} fully visible, changing the
     * current offset as little as possible.
     */
    private int offsetFor(Section s, int current) {
        int vh = viewportH();
        int top = s.topPx;
        int bottom = s.topPx + s.heightPx;
        if (top < current) return top;
        if (bottom - current <= vh) return current;
        for (Section j : all) {
            if (!j.visible() || j.topPx < current) continue;
            if (j.topPx > top) break;
            if (bottom - j.topPx <= vh) return j.topPx;
        }
        return top;
    }

    private void ensureVisible(Section s, boolean animate) {
        int target = offsetFor(s, offsetPx);
        if (target == offsetPx) return;
        offsetPx = target;
        stack.animate().cancel();
        if (animate) {
            stack.animate().translationY(-offsetPx).setDuration(240).setInterpolator(MainActivity.EASE).start();
        } else {
            stack.setTranslationY(-offsetPx);
        }
    }

    // ------------------------------------------------------------------ focus

    /** Puts focus back on the last item used (the first app on a fresh start). */
    void focusRemembered() {
        if (panel != null) return;
        List<Section> vis = visible();
        Section s = null;
        if (curSec != null && curSec.visible() && !curSec.items.isEmpty()) s = curSec;
        if (s == null && secApps.visible() && !secApps.items.isEmpty()) s = secApps;
        if (s == null) {
            for (Section v : vis) {
                if (!v.items.isEmpty()) {
                    s = v;
                    break;
                }
            }
        }
        if (s == null) {
            if (sh.moonBtn != null) sh.moonBtn.requestFocus();
            return;
        }
        focusItem(s, s.focusIdx);
    }

    private void focusItem(Section s, int idx) {
        if (s.items.isEmpty()) return;
        int i = Math.max(0, Math.min(idx, s.items.size() - 1));
        curSec = s;
        s.focusIdx = i;
        ensureVisible(s, false);
        s.items.get(i).requestFocus();
    }

    private void onItemFocus(Section s, View v) {
        int i = s.items.indexOf(v);
        if (i < 0) return;
        curSec = s;
        s.focusIdx = i;
        ensureVisible(s, true);
        if (s == secApps && gridMode(host) && s.gridStack != null) {
            gridFollow(s, i);
            return;
        }
        int sx = s.scroll.getScrollX();
        int sw = s.scroll.getWidth();
        int pad = dp(SIDE);
        if (v.getLeft() < sx + pad) {
            s.scroll.smoothScrollTo(Math.max(0, v.getLeft() - pad), 0);
        } else if (sw > 0 && v.getRight() > sx + sw - pad) {
            s.scroll.smoothScrollTo(v.getRight() - sw + pad, 0);
        }
    }

    private Section sectionOf(View f) {
        if (f == null) return null;
        for (Section s : all) if (s.visible() && s.contains(f)) return s;
        return null;
    }

    /** The item of {@code target} whose centre is closest (horizontally) to {@code from}. */
    private int nearestIndex(Section target, View from) {
        if (target.items.isEmpty()) return 0;
        int[] loc = new int[2];
        from.getLocationInWindow(loc);
        float cx = loc[0] + from.getWidth() / 2f;
        int best = 0;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < target.items.size(); i++) {
            View v = target.items.get(i);
            v.getLocationInWindow(loc);
            float d = Math.abs(loc[0] + v.getWidth() / 2f - cx);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ keys

    /** Handles keys while focus is inside the page or its floating window. */
    boolean dispatchKey(KeyEvent ev) {
        int k = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;

        if (panel != null) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE || k == KeyEvent.KEYCODE_MENU) {
                if (!down) closePanel(true);
                return true;
            }
            // The window is fixed: arrows must not move focus to the page behind it.
            return k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN
                    || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT;
        }

        if (moving != null) return moveKey(ev);

        View f = host.getCurrentFocus();
        Section s = sectionOf(f);
        if (s == null) return false;
        int i = s.items.indexOf(f);
        if (i < 0) return false;
        if (s == secApps && gridMode(host) && gridKey(s, i, k, down)) return true;

        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (down && i > 0) s.items.get(i - 1).requestFocus();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down && i + 1 < s.items.size()) s.items.get(i + 1).requestFocus();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN: {
                if (!down) return true;
                boolean up = k == KeyEvent.KEYCODE_DPAD_UP;
                List<Section> vis = visible();
                int at = vis.indexOf(s);
                int step = up ? -1 : 1;
                for (int j = at + step; j >= 0 && j < vis.size(); j += step) {
                    Section t = vis.get(j);
                    if (t.items.isEmpty()) continue;
                    focusItem(t, nearestIndex(t, f));
                    return true;
                }
                if (up && sh.moonBtn != null) {
                    // Above the first section: back to the top bar, page back to the top.
                    offsetPx = 0;
                    stack.animate().cancel();
                    stack.animate().translationY(0).setDuration(240).setInterpolator(MainActivity.EASE).start();
                    sh.moonBtn.requestFocus();
                }
                return true;
            }
            case KeyEvent.KEYCODE_MENU:
                if (!down && f.isLongClickable() && f.performLongClick()) return true;
                return false;
            case KeyEvent.KEYCODE_BACK:
                if (!down) {
                    // Back goes to the first app, like Home on Google TV; already there: nothing.
                    if (!(s == secApps && i == 0) && secApps.visible() && !secApps.items.isEmpty()) {
                        focusItem(secApps, 0);
                        secApps.scroll.smoothScrollTo(0, 0);
                    }
                }
                return true;
            default:
                return false;
        }
    }

    // ------------------------------------------------------------------ shared item bits

    private Drawable ring(boolean oval, float radiusU) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(oval ? GradientDrawable.OVAL : GradientDrawable.RECTANGLE);
        if (!oval) g.setCornerRadius(dp(radiusU));
        g.setColor(Color.TRANSPARENT);
        g.setStroke(Math.max(2, dp(2.5f)), Color.WHITE);
        return g;
    }

    private void circleClip(View v) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        v.setClipToOutline(true);
    }

    private void wireFocus(final Section s, final View item, final View ringHost,
                           final Drawable ringDrawable, final float lift, final View label) {
        item.setFocusable(true);
        item.setClickable(true);
        item.setLongClickable(true);
        item.setOnFocusChangeListener((v, has) -> {
            ringHost.setForeground(has ? ringDrawable : null);
            v.animate().cancel();
            v.animate().scaleX(has ? lift : 1f).scaleY(has ? lift : 1f)
                    .setDuration(has ? 180 : 140).setInterpolator(MainActivity.LIFT).start();
            if (label != null) label.animate().alpha(has ? 1f : 0.72f).setDuration(140).start();
            if (has) onItemFocus(s, v);
        });
    }

    /** Re-fills a row; if focus was inside it, it goes back to the same position. */
    private void repopulate(Section s, Runnable fill) {
        boolean had = s.contains(host.getCurrentFocus());
        int idx = s.focusIdx;
        s.row.removeAllViews();
        s.items.clear();
        fill.run();
        layout();
        if (s.items.isEmpty()) return;
        if (had) {
            focusItem(s, Math.min(idx, s.items.size() - 1));
        } else if (s == secApps && host.getCurrentFocus() == null && host.resumed
                && host.menuLayer == null && sh.sheetLayer == null && panel == null) {
            // First build after launch: nothing has focus yet.
            focusRemembered();
        }
    }

    private void addItem(Section s, View item, int widthPx, float gapU) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (!s.items.isEmpty()) lp.leftMargin = dp(gapU);
        s.row.addView(item, lp);
        s.items.add(item);
    }

    // ------------------------------------------------------------------ apps

    private MainActivity.AppEntry googleTvEntry() {
        try {
            PackageManager pm = host.getPackageManager();
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(LAUNCHERX);
            ResolveInfo ri = pm.resolveActivity(home, 0);
            Intent launch = null;
            if (ri != null && ri.activityInfo != null) {
                launch = new Intent(home).setClassName(ri.activityInfo.packageName, ri.activityInfo.name);
            } else {
                launch = pm.getLeanbackLaunchIntentForPackage(LAUNCHERX);
                if (launch == null) launch = pm.getLaunchIntentForPackage(LAUNCHERX);
            }
            if (launch == null) return null;
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            MainActivity.AppEntry e = new MainActivity.AppEntry();
            e.key = "gtv_launcherx";
            e.pkg = LAUNCHERX;
            e.defaultLabel = "Google TV";
            e.label = MainActivity.getCustomAppName(host, e.key, e.pkg, e.defaultLabel);
            e.launch = launch;
            e.system = true;
            try {
                e.icon = pm.getApplicationIcon(LAUNCHERX);
            } catch (Throwable ignored) {
            }
            e.color = 0xFF1F6FEB;
            return e;
        } catch (Throwable t) {
            return null;
        }
    }

    private List<MainActivity.AppEntry> poolApps = new ArrayList<>();
    private String pendingFocusKey;
    private MainActivity.AppEntry moving;

    private List<MainActivity.AppEntry> buildPool() {
        final List<MainActivity.AppEntry> pool = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (MainActivity.AppEntry e : host.apps) {
            if (MainActivity.SETTINGS_KEY.equals(e.key) || MainActivity.TV_SETTINGS.equals(e.pkg)) continue;
            pool.add(e);
            if (e.pkg != null) seen.add(e.pkg);
        }
        for (MainActivity.AppEntry o : host.otherApps) {
            if (MainActivity.SETTINGS_KEY.equals(o.key) || MainActivity.TV_SETTINGS.equals(o.pkg)) continue;
            if (o.pkg == null || seen.add(o.pkg)) pool.add(o);
        }
        if (!seen.contains(LAUNCHERX)) {
            MainActivity.AppEntry g = googleTvEntry();
            java.util.Set<String> hidden = host.prefs.getStringSet(MainActivity.PREF_HIDDEN, java.util.Collections.<String>emptySet());
            if (g != null && !hidden.contains(g.key)) pool.add(g);
        }
        // User order first, anything new after it in the launcher's own order.
        String csv = gp(host).getString("gtv_app_order", "");
        if (!csv.isEmpty()) {
            final List<String> ord = java.util.Arrays.asList(csv.split(","));
            List<MainActivity.AppEntry> known = new ArrayList<>();
            List<MainActivity.AppEntry> rest = new ArrayList<>();
            for (MainActivity.AppEntry e : pool) (ord.contains(e.key) ? known : rest).add(e);
            java.util.Collections.sort(known, (x, y) -> ord.indexOf(x.key) - ord.indexOf(y.key));
            pool.clear();
            pool.addAll(known);
            pool.addAll(rest);
        }
        return pool;
    }

    private void saveAppOrder(List<MainActivity.AppEntry> pool) {
        StringBuilder sb = new StringBuilder();
        for (MainActivity.AppEntry e : pool) {
            if (sb.length() > 0) sb.append(',');
            sb.append(e.key);
        }
        gp(host).edit().putString("gtv_app_order", sb.toString()).apply();
    }

    void refreshApps() {
        if (!active) return;
        applyOrder();
        final boolean grid = gridMode(host);
        final int cols = effCols();
        final int maxRows = rows(host);
        poolApps = buildPool();
        final List<MainActivity.AppEntry> pool = poolApps;
        secApps.box.setVisibility(sectionOn(host, "apps") ? View.VISIBLE : View.GONE);
        ensureGrid();
        secApps.scroll.setVisibility(grid ? View.GONE : View.VISIBLE);
        secApps.gridHost.setVisibility(grid ? View.VISIBLE : View.GONE);
        repopulate(secApps, () -> {
            secApps.gridStack.removeAllViews();
            secApps.gridTopRow = 0;
            secApps.gridStack.setTranslationY(0);
            List<View> views = new ArrayList<>();
            for (MainActivity.AppEntry e : pool) views.add(appItem(e));
            views.add(settingsItem());
            if (!grid) {
                secApps.setItemArea(iconArea());
                for (View v : views) addItem(secApps, v, dp(iconW()), 4f);
            } else {
                int n = views.size();
                int totalRows = (n + cols - 1) / cols;
                int shown = Math.max(1, Math.min(maxRows, totalRows));
                float cellH = iconD() + 4f + ICON_LABEL_H;
                secApps.setItemArea(ROW_PAD * 2 + shown * cellH);
                ViewGroup.LayoutParams gl = secApps.gridHost.getLayoutParams();
                gl.height = secApps.heightPx - dp(TITLE_H) - dp(SECTION_GAP);
                secApps.gridHost.setLayoutParams(gl);
                LinearLayout cur = null;
                for (int i = 0; i < n; i++) {
                    if (i % cols == 0) {
                        cur = new LinearLayout(host);
                        cur.setOrientation(LinearLayout.HORIZONTAL);
                        cur.setClipChildren(false);
                        secApps.gridStack.addView(cur, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, dp(cellH)));
                    }
                    View v = views.get(i);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(iconW()), ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i % cols != 0) lp.leftMargin = dp(CELL_GAP);
                    cur.addView(v, lp);
                    secApps.items.add(v);
                }
            }
        });
        if (pendingFocusKey != null) {
            for (View v : secApps.items) {
                if (pendingFocusKey.equals(v.getTag())) {
                    focusItem(secApps, secApps.items.indexOf(v));
                    break;
                }
            }
            pendingFocusKey = null;
        }
    }

    private void ensureGrid() {
        if (secApps.gridHost != null) return;
        secApps.gridHost = new FrameLayout(host);
        secApps.gridHost.setClipChildren(true);
        secApps.gridHost.setClipToPadding(false);
        secApps.gridHost.setPadding(dp(SIDE), dp(ROW_PAD), dp(SIDE), dp(ROW_PAD));
        secApps.gridStack = new LinearLayout(host);
        secApps.gridStack.setOrientation(LinearLayout.VERTICAL);
        secApps.gridStack.setClipChildren(false);
        secApps.gridHost.addView(secApps.gridStack, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL));
        secApps.box.addView(secApps.gridHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(100)));
    }

    /** Called from the app menu: arrows now move this app; OK or Back finishes. */
    void startMove(MainActivity.AppEntry a) {
        moving = a;
        host.toast(I18n.resourceString(host, R.string.gtv_move_hint));
    }

    private boolean moveKey(KeyEvent ev) {
        int k = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_BACK
                || k == KeyEvent.KEYCODE_ESCAPE) {
            if (!down) moving = null;
            return true;
        }
        int d = 0;
        boolean grid = gridMode(host);
        if (k == KeyEvent.KEYCODE_DPAD_LEFT) d = -1;
        else if (k == KeyEvent.KEYCODE_DPAD_RIGHT) d = 1;
        else if (grid && k == KeyEvent.KEYCODE_DPAD_UP) d = -effCols();
        else if (grid && k == KeyEvent.KEYCODE_DPAD_DOWN) d = effCols();
        if (d != 0 && down) {
            int i = -1;
            for (int n = 0; n < poolApps.size(); n++) if (poolApps.get(n).key.equals(moving.key)) i = n;
            int j = Math.max(0, Math.min(poolApps.size() - 1, i + d));
            if (i >= 0 && j != i) {
                MainActivity.AppEntry e = poolApps.remove(i);
                poolApps.add(j, e);
                saveAppOrder(poolApps);
                pendingFocusKey = e.key;
                refreshApps();
            }
        }
        return true;
    }

    /** Grid navigation inside the apps section; false = let the page handle it (leave the section). */
    private boolean gridKey(Section s, int i, int k, boolean down) {
        int cols = effCols();
        int n = s.items.size();
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (down && i % cols > 0) s.items.get(i - 1).requestFocus();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down && i % cols < cols - 1 && i + 1 < n) s.items.get(i + 1).requestFocus();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (i >= cols) {
                    if (down) s.items.get(i - cols).requestFocus();
                    return true;
                }
                return false;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (i + cols < n) {
                    if (down) s.items.get(i + cols).requestFocus();
                    return true;
                }
                if (i / cols < (n - 1) / cols) {   // a shorter last row below
                    if (down) s.items.get(n - 1).requestFocus();
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    private void gridFollow(Section s, int idx) {
        int cols = effCols();
        int row = idx / cols;
        int vis = Math.max(1, Math.min(rows(host), (s.items.size() + cols - 1) / cols));
        if (row < s.gridTopRow) s.gridTopRow = row;
        else if (row >= s.gridTopRow + vis) s.gridTopRow = row - vis + 1;
        float cellH = iconD() + 4f + ICON_LABEL_H;
        s.gridStack.animate().cancel();
        s.gridStack.animate().translationY(-s.gridTopRow * dp(cellH)).setDuration(200)
                .setInterpolator(MainActivity.EASE).start();
    }

    private View iconTile(Section s, View content, String label, Drawable ringDrawable) {
        LinearLayout item = new LinearLayout(host);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setClipChildren(false);
        FrameLayout frame = new FrameLayout(host);
        circleClip(frame);
        frame.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        item.addView(frame, new LinearLayout.LayoutParams(dp(iconD()), dp(iconD())));
        TextView t = new TextView(host);
        Ui.textSize(t, 9.5f);
        t.setTypeface(Ui.font(host, "medium"));
        t.setTextColor(0xFFF4F4F6);
        t.setShadowLayer(dp(5), 0, dp(1), 0xB3000000);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER);
        t.setAlpha(0.72f);
        t.setText(label == null ? "" : label);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(ICON_LABEL_H));
        tlp.topMargin = dp(4);
        item.addView(t, tlp);
        item.setPivotX(dp(iconW()) / 2f);
        item.setPivotY(dp(iconD()) / 2f);
        wireFocus(s, item, frame, ringDrawable, 1.1f, t);
        return item;
    }

    private View appItem(final MainActivity.AppEntry a) {
        ImageView iv = new ImageView(host);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(a.color != 0 ? a.color : 0xFF1A1C22);
        Bitmap sq = null;
        try {
            sq = sh.getSquareAppIcon(a);
        } catch (Throwable ignored) {
        }
        if (sq != null && !sq.isRecycled()) iv.setImageBitmap(sq);
        else if (a.icon != null) iv.setImageDrawable(a.icon);
        final View item = iconTile(secApps, iv, a.label, ring(true, 0));
        item.setTag(a.key);
        item.setOnClickListener(v -> sh.openDockApp(v, a));
        item.setOnLongClickListener(v -> {
            sh.showOtherAppItemMenu(a, v);
            return true;
        });
        return item;
    }

    private View settingsItem() {
        FrameLayout bg = new FrameLayout(host);
        bg.setBackgroundColor(0xFF3A3D46);
        ImageView g = new ImageView(host);
        g.setScaleType(ImageView.ScaleType.CENTER);
        g.setImageBitmap(Glyphs.get("gear", dp(30 * scale()), 0xFFF4F4F6));
        bg.addView(g, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final View item = iconTile(secApps, bg, I18n.resourceString(host, R.string.text_settings), ring(true, 0));
        item.setOnClickListener(v -> sh.showGearSheet(v));
        item.setLongClickable(false);
        return item;
    }

    // ------------------------------------------------------------------ widgets

    void refreshWidgets() {
        if (!active) return;
        final List<String> ids = new ArrayList<>();
        if (HomeDashboard.isEnabled(host)) ids.addAll(HomeDashboard.getEnabledWidgetOrder(host));
        final List<Integer> ext = ExternalWidgets.ids(host);
        secWidgets.box.setVisibility((ids.isEmpty() && ext.isEmpty()) || !sectionOn(host, "widgets")
                ? View.GONE : View.VISIBLE);
        repopulate(secWidgets, () -> {
            secWidgets.setItemArea(iconArea());
            for (String id : ids) addItem(secWidgets, widgetItem(id), dp(iconW()), 4f);
            for (int wid : ext) {
                View v = extWidgetItem(wid);
                if (v != null) addItem(secWidgets, v, dp(iconW()), 4f);
            }
        });
    }

    private View widgetItem(final String id) {
        FrameLayout bg = new FrameLayout(host);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xCC262A33);
        bg.setBackground(g);
        TextView emoji = new TextView(host);
        emoji.setGravity(Gravity.CENTER);
        Ui.textSize(emoji, 26f * scale());
        emoji.setText(HomeDashboard.getWidgetEmojiById(id).trim());
        bg.addView(emoji, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final View item = iconTile(secWidgets, bg, HomeDashboard.getWidgetTitleById(host, id), ring(true, 0));
        item.setOnClickListener(v -> openPanel(id, v));
        item.setOnLongClickListener(v -> {
            HomeDashboard.showWidgetLongPressMenu(host, v, id);
            return true;
        });
        return item;
    }

    private View extWidgetItem(final int id) {
        android.appwidget.AppWidgetProviderInfo info = ExternalWidgets.info(host, id);
        if (info == null) {
            ExternalWidgets.remove(host, id);
            return null;
        }
        ImageView iv = new ImageView(host);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setBackgroundColor(0xFF262A33);
        iv.setPadding(dp(14), dp(14), dp(14), dp(14));
        try {
            iv.setImageDrawable(info.loadIcon(host, host.getResources().getDisplayMetrics().densityDpi));
        } catch (Throwable ignored) {
        }
        String label = "";
        try {
            label = String.valueOf(info.loadLabel(host.getPackageManager()));
        } catch (Throwable ignored) {
        }
        final View item = iconTile(secWidgets, iv, label, ring(true, 0));
        item.setOnClickListener(v -> openExtPanel(id));
        item.setOnLongClickListener(v -> {
            ExternalWidgets.showRemoveDialog(host, id, this::refreshWidgets);
            return true;
        });
        return item;
    }

    /** An app widget shown live in a fixed window; Back closes it. */
    private void openExtPanel(int id) {
        if (panel != null) return;
        final View hv = ExternalWidgets.createView(host, id);
        android.appwidget.AppWidgetProviderInfo info = ExternalWidgets.info(host, id);
        if (hv == null || info == null) return;
        panelReturn = null;
        panel = new FrameLayout(host);
        panel.setBackgroundColor(0x99000000);
        panel.setClickable(true);
        float dens = host.getResources().getDisplayMetrics().density;
        int w = Math.min((int) (host.screenW * 0.8f), Math.max(dp(220), Math.round(info.minWidth * dens * 1.4f)));
        int h = Math.min((int) (host.screenH * 0.75f), Math.max(dp(120), Math.round(info.minHeight * dens * 1.4f)));
        try {
            ((android.appwidget.AppWidgetHostView) hv).updateAppWidgetSize(null,
                    Math.round(w / dens), Math.round(h / dens), Math.round(w / dens), Math.round(h / dens));
        } catch (Throwable ignored) {
        }
        FrameLayout win = new FrameLayout(host);
        GradientDrawable wbg = new GradientDrawable();
        wbg.setCornerRadius(dp(24));
        wbg.setColor(0xF01B1E26);
        wbg.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
        win.setBackground(wbg);
        win.setPadding(dp(14), dp(14), dp(14), dp(14));
        win.addView(hv, new FrameLayout.LayoutParams(w, h));
        panel.addView(win, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(panel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        panel.setFocusable(true);
        panel.post(panel::requestFocus);
    }

    /** One press opens the widget's own window (prayer times, matches ...) straight away. */
    private void openPanel(String widgetId, View from) {
        View card = HomeDashboard.createWidgetCard(host, widgetId);
        if (card != null) card.performClick();
    }

    void closePanel(boolean restoreFocus) {
        if (panel == null) return;
        final FrameLayout p = panel;
        panel = null;
        p.animate().cancel();
        root.removeView(p);
        View ret = panelReturn;
        panelReturn = null;
        if (restoreFocus) {
            if (ret != null && ret.isAttachedToWindow()) ret.requestFocus();
            else focusRemembered();
        }
    }

    // ------------------------------------------------------------------ YouTube

    private String findYouTubePkg() {
        String best = null;
        for (MainActivity.AppEntry e : host.all.values()) {
            if (e.pkg == null) continue;
            if (YT_PKG.equals(e.pkg)) return e.pkg;
            String p = e.pkg.toLowerCase(java.util.Locale.ROOT);
            if (best == null && MediaWatchService.Store.isYouTubePkg(p)
                    && !p.contains("music") && !p.contains("kids")) {
                best = e.pkg;
            }
        }
        return best;
    }

    void refreshYoutube() {
        if (!active) return;
        if (!host.cwEnabled() || !sectionOn(host, "video")) {
            if (secVideo.visible()) {
                secVideo.box.setVisibility(View.GONE);
                lastYtSig = null;
                layout();
            }
            return;
        }
        final String pkg = findYouTubePkg();
        final int gen = ++ytGen;
        if (pkg == null) {
            if (secVideo.visible()) {
                secVideo.box.setVisibility(View.GONE);
                lastYtSig = null;
                layout();
            }
            return;
        }
        host.io.execute(() -> {
            final List<SceneHome.WatchCardData> list = sh.loadWatchCardsForPackage(pkg, MAX_VIDEOS);
            host.handler.post(() -> {
                if (gen != ytGen || !active) return;
                applyYoutube(pkg, list);
            });
        });
    }

    private void applyYoutube(final String pkg, final List<SceneHome.WatchCardData> list) {
        StringBuilder sig = new StringBuilder(pkg).append('|');
        for (SceneHome.WatchCardData d : list) {
            sig.append(d.key).append(':').append(d.title).append(':').append(d.subtitle)
                    .append(':').append(Math.round(d.progress * 100)).append(';');
        }
        String signature = sig.toString();
        if (signature.equals(lastYtSig) && secVideo.visible()) return;
        lastYtSig = signature;

        String app = host.appLabel(pkg);
        secVideo.title.setText((app == null || app.isEmpty() ? "YouTube" : app)
                + "  ·  " + I18n.resourceString(host, R.string.text_continue_watching_5df929));
        secVideo.box.setVisibility(sectionOn(host, "video") ? View.VISIBLE : View.GONE);
        repopulate(secVideo, () -> {
            if (list.isEmpty()) {
                addItem(secVideo, emptyVideoItem(pkg), dp(VID_W), VID_GAP);
            } else {
                for (SceneHome.WatchCardData d : list) addItem(secVideo, videoItem(d), dp(VID_W), VID_GAP);
            }
        });
    }

    private LinearLayout videoShell(int heightPx) {
        LinearLayout item = new LinearLayout(host);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setClipChildren(false);
        item.setPivotX(dp(VID_W) / 2f);
        item.setPivotY(dp(VID_H) / 2f);
        return item;
    }

    private View videoItem(final SceneHome.WatchCardData d) {
        LinearLayout item = videoShell(dp(VID_H));

        FrameLayout frame = new FrameLayout(host);
        float r = 12f;
        frame.setBackgroundColor(0xFF1A1C22);
        frame.setOutlineProvider(host.roundedOutline(new float[]{dp(r)}));
        frame.setClipToOutline(true);

        final ImageView thumb = new ImageView(host);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(thumb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        loadThumb(thumb, d);

        // Progress along the bottom edge.
        LinearLayout track = new LinearLayout(host);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setWeightSum(1f);
        track.setBackgroundColor(0x66000000);
        View fill = new View(host);
        fill.setBackgroundColor(0xFFFF3B30);
        track.addView(fill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(0.04f, Math.min(1f, d.progress))));
        frame.addView(track, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM));
        item.addView(frame, new LinearLayout.LayoutParams(dp(VID_W), dp(VID_H)));

        TextView title = new TextView(host);
        Ui.textSize(title, 11f);
        title.setTypeface(Ui.font(host, "semibold"));
        title.setTextColor(0xFFF4F4F6);
        title.setShadowLayer(dp(5), 0, dp(1), 0xB3000000);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setText(d.title);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(6);
        item.addView(title, tlp);

        TextView sub = new TextView(host);
        Ui.textSize(sub, 9f);
        sub.setTypeface(Ui.font(host, "regular"));
        sub.setTextColor(0xC2F4F4F6);
        sub.setShadowLayer(dp(5), 0, dp(1), 0xB3000000);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setText(d.subtitle == null ? "" : d.subtitle);
        item.addView(sub, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        wireFocus(secVideo, item, frame, ring(false, r), 1.06f, null);
        item.setOnClickListener(v -> sh.openWatchCard(d));
        item.setOnLongClickListener(v -> {
            sh.showWatchCardMenu(v, d);
            return true;
        });
        return item;
    }

    /** Shown when YouTube is installed but has nothing to continue yet. */
    private View emptyVideoItem(final String pkg) {
        LinearLayout item = videoShell(dp(VID_H));
        FrameLayout frame = new FrameLayout(host);
        float r = 12f;
        frame.setBackgroundColor(0x80262A33);
        frame.setOutlineProvider(host.roundedOutline(new float[]{dp(r)}));
        frame.setClipToOutline(true);
        TextView t = new TextView(host);
        Ui.textSize(t, 11f);
        t.setTypeface(Ui.font(host, "medium"));
        t.setTextColor(0xE6F4F4F6);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        t.setText(I18n.resourceString(host, R.string.gtv_no_continue_watching));
        frame.addView(t, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        item.addView(frame, new LinearLayout.LayoutParams(dp(VID_W), dp(VID_H)));
        wireFocus(secVideo, item, frame, ring(false, r), 1.06f, null);
        item.setLongClickable(false);
        item.setOnClickListener(v -> {
            for (MainActivity.AppEntry e : host.all.values()) {
                if (pkg.equals(e.pkg)) {
                    sh.openDockApp(v, e);
                    return;
                }
            }
        });
        return item;
    }

    private void loadThumb(final ImageView iv, final SceneHome.WatchCardData d) {
        if (d.thumb != null && !d.thumb.isRecycled()) {
            iv.setImageBitmap(d.thumb);
            return;
        }
        final String url = d.backdropUrl;
        if (url == null || url.isEmpty()) return;
        Bitmap cached = thumbs.get(url);
        if (cached != null && !cached.isRecycled()) {
            iv.setImageBitmap(cached);
            return;
        }
        host.io.execute(() -> {
            Bitmap b = Suggestions.image(host, url, "w780", dp(VID_W) * 3 / 2);
            if (b == null) return;
            thumbs.put(url, b);
            d.thumb = b;
            final Bitmap bmp = b;
            host.handler.post(() -> {
                if (iv.isAttachedToWindow()) iv.setImageBitmap(bmp);
            });
        });
    }
}
