package com.techgenius.tvoslauncher;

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

    static final int MAX_VIDEOS = 12;
    static final String YT_PKG = "com.google.android.youtube.tv";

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

        boolean contains(View v) {
            while (v != null) {
                if (v == row) return true;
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

    void setActive(boolean on) {
        active = on;
        root.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) {
            closePanel(false);
            return;
        }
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

        View f = host.getCurrentFocus();
        Section s = sectionOf(f);
        if (s == null) return false;
        int i = s.items.indexOf(f);
        if (i < 0) return false;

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

    void refreshApps() {
        if (!active) return;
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
        secApps.box.setVisibility(View.VISIBLE);
        repopulate(secApps, () -> {
            for (MainActivity.AppEntry e : pool) addItem(secApps, appItem(e), dp(ICON_W), ICON_GAP - (ICON_W - ICON));
            addItem(secApps, settingsItem(), dp(ICON_W), ICON_GAP - (ICON_W - ICON));
        });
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
        item.addView(frame, new LinearLayout.LayoutParams(dp(ICON), dp(ICON)));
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
        item.setPivotX(dp(ICON_W) / 2f);
        item.setPivotY(dp(ICON) / 2f);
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
        g.setImageBitmap(Glyphs.get("gear", dp(30), 0xFFF4F4F6));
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
        secWidgets.box.setVisibility(ids.isEmpty() ? View.GONE : View.VISIBLE);
        repopulate(secWidgets, () -> {
            for (String id : ids) addItem(secWidgets, widgetItem(id), dp(ICON_W), ICON_GAP - (ICON_W - ICON));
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
        Ui.textSize(emoji, 26f);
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

    /** The widget in a fixed window in the middle of the screen; Back closes it, OK opens its details. */
    private void openPanel(String widgetId, View from) {
        if (panel != null) return;
        final View card = HomeDashboard.createWidgetCard(host, widgetId);
        if (card == null) return;
        panelReturn = from;

        panel = new FrameLayout(host);
        panel.setBackgroundColor(0x99000000);
        panel.setClickable(true);

        LinearLayout win = new LinearLayout(host);
        win.setOrientation(LinearLayout.VERTICAL);
        win.setPadding(dp(18), dp(14), dp(18), dp(18));
        GradientDrawable wbg = new GradientDrawable();
        wbg.setCornerRadius(dp(24));
        wbg.setColor(0xF01B1E26);
        wbg.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
        win.setBackground(wbg);

        TextView title = new TextView(host);
        Ui.textSize(title, 13f);
        title.setTypeface(Ui.font(host, "semibold"));
        title.setTextColor(0xFFF4F4F6);
        title.setText(HomeDashboard.getWidgetEmojiById(widgetId) + HomeDashboard.getWidgetTitleById(host, widgetId));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.bottomMargin = dp(10);
        win.addView(title, tlp);

        int cw = dp(CARD_W), ch = dp(CARD_H);
        FrameLayout holder = new FrameLayout(host);
        holder.setClipChildren(false);
        card.setPivotX(0f);
        card.setPivotY(0f);
        card.setScaleX(PANEL_SCALE);
        card.setScaleY(PANEL_SCALE);
        holder.addView(card, new FrameLayout.LayoutParams(cw, ch, Gravity.TOP | Gravity.START));
        win.addView(holder, new LinearLayout.LayoutParams(Math.round(cw * PANEL_SCALE), Math.round(ch * PANEL_SCALE)));

        panel.addView(win, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(panel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        panel.setAlpha(0f);
        panel.animate().alpha(1f).setDuration(160).start();

        card.setFocusable(true);
        card.post(card::requestFocus);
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
        if (!host.cwEnabled()) {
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
        secVideo.box.setVisibility(View.VISIBLE);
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
