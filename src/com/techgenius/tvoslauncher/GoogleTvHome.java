package com.techgenius.tvoslauncher;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * GOOGLE TV mode.
 *
 * <p>A third, fully independent home screen that follows the default Google TV launcher idea:
 * a fixed transparent top bar (clock + date on the left, profile / weather / search / control
 * panel on the right) and one full-width row at a time, reached with Up/Down "section jumps".
 * Rows are never shrunk: crowded lists scroll horizontally.</p>
 *
 * <p>Night Scenes and Classic never touch this class; {@link MainActivity} creates it only when
 * {@link Scenes#isGoogleTvLook} is true.</p>
 */
public final class GoogleTvHome {

    static final String PREF_ORDER = "gtv_section_order";
    static final String PREF_WALLPAPER = "gtv_wallpaper";
    static final String DEFAULT_ORDER = "cw,apps,widgets,buttons,youtube";

    static final String SEC_CW = "cw";
    static final String SEC_APPS = "apps";
    static final String SEC_WIDGETS = "widgets";
    static final String SEC_BUTTONS = "buttons";
    static final String SEC_YOUTUBE = "youtube";

    private static final int KIND_MEDIA = 1;
    private static final int KIND_APP = 2;
    private static final int KIND_WIDGET = 3;
    private static final int KIND_BUTTON = 4;

    private static final int CARD_W = 300;      // design units (16:9)
    private static final int CARD_H = 169;
    private static final int CIRCLE = 96;
    private static final int ROW_GAP = 22;

    final MainActivity host;
    final FrameLayout root;
    final FrameLayout topBar;
    final FrameLayout contentArea;
    final FrameLayout sectionHost;

    final LinearLayout clockBox;
    final TextView timeText;
    final TextView dateText;

    LinearLayout topRight;
    LinearLayout whoBar;
    LinearLayout weatherBtn;
    LinearLayout searchBtn;
    LinearLayout moonBtn;

    private final List<Section> sections = new ArrayList<>();
    private final Map<String, Integer> sectionFocus = new HashMap<>();
    private final Map<String, Bitmap> thumbCache = new LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
            return size() > 18;
        }
    };

    int sectionIndex = 0;
    String ytPkg = "";
    boolean loaded = false;

    private FrameLayout miniLayer;
    private View miniCard;
    private View miniOrigin;
    private boolean refreshing;

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            host.handler.postDelayed(this, 20_000L);
        }
    };

    GoogleTvHome(MainActivity host) {
        this.host = host;
        root = new FrameLayout(host);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        View scrim = new View(host);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xB3000000, 0x4D000000, 0x00000000}));
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(132)));

        topBar = new FrameLayout(host);
        topBar.setClipChildren(false);
        root.addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(78), Gravity.TOP));

        clockBox = new LinearLayout(host);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clockBox.setGravity(Gravity.CENTER_VERTICAL);

        timeText = new TextView(host);
        Ui.textSize(timeText, 23f);
        timeText.setTypeface(Ui.font(host, "semibold"));
        timeText.setTextColor(Color.WHITE);
        timeText.setShadowLayer(dp(8), 0, dp(1), 0x99000000);
        timeText.setIncludeFontPadding(false);
        clockBox.addView(timeText);

        dateText = new TextView(host);
        Ui.textSize(dateText, 11.5f);
        dateText.setTypeface(Ui.font(host, "medium"));
        dateText.setTextColor(0xC0FFFFFF);
        dateText.setShadowLayer(dp(6), 0, dp(1), 0x99000000);
        dateText.setIncludeFontPadding(false);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(1);
        clockBox.addView(dateText, dlp);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        clp.leftMargin = dp(40);
        topBar.addView(clockBox, clp);

        buildTopRight();

        contentArea = new FrameLayout(host);
        FrameLayout.LayoutParams calp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        calp.topMargin = dp(92);
        calp.bottomMargin = dp(22);
        root.addView(contentArea, calp);

        sectionHost = new FrameLayout(host);
        contentArea.addView(sectionHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        updateClock();
        host.handler.postDelayed(clockTick, 20_000L);
    }

    // ---------------------------------------------------------------- top bar

    private void buildTopRight() {
        topRight = new LinearLayout(host);
        topRight.setOrientation(LinearLayout.HORIZONTAL);
        topRight.setGravity(Gravity.CENTER_VERTICAL);
        topRight.setClipChildren(false);
        topRight.setClipToPadding(false);
        int grow = dp(6);
        topRight.setPadding(grow, grow, grow, grow);

        whoBar = new LinearLayout(host);
        whoBar.setOrientation(LinearLayout.HORIZONTAL);
        whoBar.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(3);
        whoBar.setPadding(pad, pad, pad, pad);
        MainActivity.LiquidGlass whoGlass = new MainActivity.LiquidGlass(
                dp(22), 0x6614161C, host.glassSource, host.screenW, host.screenH, host.unit);
        whoGlass.lens = dp(5);
        whoGlass.rimStrength = 0.45f;
        whoBar.setBackground(whoGlass);
        whoBar.setFocusable(true);
        whoBar.setClickable(true);
        whoBar.setLongClickable(true);
        GradientDrawable whoRing = ring(dp(22), dp(2));
        whoBar.setOnFocusChangeListener((v, has) -> {
            v.setForeground(has ? whoRing : null);
            v.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f)
                    .setDuration(180).setInterpolator(MainActivity.LIFT).start();
        });
        whoBar.setOnClickListener(v -> {
            List<Profiles.Profile> ps = Profiles.list(host);
            if (ps.size() == 2) {
                String cur = Profiles.current(host).id;
                Profiles.Profile next = ps.get(0).id.equals(cur) ? ps.get(1) : ps.get(0);
                PinLock.guardProfileSwitch(host, next, false, () -> {
                    host.switchProfile(next.id);
                    whoBar.requestFocus();
                });
            } else {
                host.showProfilePicker(false);
            }
        });
        whoBar.setOnLongClickListener(v -> {
            host.showProfilePicker(false);
            return true;
        });
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.rightMargin = dp(10);
        topRight.addView(whoBar, wlp);

        weatherBtn = circleButton("cloud", v -> host.showWeather());
        LinearLayout.LayoutParams wxlp = new LinearLayout.LayoutParams(dp(42), dp(42));
        wxlp.rightMargin = dp(10);
        topRight.addView(weatherBtn, wxlp);

        searchBtn = circleButton("search", v -> host.showSearch(null));
        LinearLayout.LayoutParams sxlp = new LinearLayout.LayoutParams(dp(42), dp(42));
        sxlp.rightMargin = dp(10);
        topRight.addView(searchBtn, sxlp);

        moonBtn = circleButton("controls", v -> host.showControlCenter());
        topRight.addView(moonBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));

        FrameLayout.LayoutParams trlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
        trlp.rightMargin = dp(40) - grow;
        topBar.addView(topRight, trlp);

        refreshWhoBar();
        refreshTopBar();
    }

    private LinearLayout circleButton(String glyph, View.OnClickListener click) {
        final LinearLayout btn = new LinearLayout(host);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER);
        MainActivity.LiquidGlass glass = new MainActivity.LiquidGlass(
                dp(21), 0x6614161C, host.glassSource, host.screenW, host.screenH, host.unit);
        glass.lens = dp(5);
        glass.rimStrength = 0.45f;
        btn.setBackground(glass);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setLongClickable(true);

        ImageView icon = new ImageView(host);
        icon.setImageBitmap(Glyphs.get(glyph, dp(19), 0xFFF4F4F6));
        btn.addView(icon, new LinearLayout.LayoutParams(dp(19), dp(19)));

        GradientDrawable focusRing = ring(dp(21), dp(2));
        btn.setOnFocusChangeListener((v, has) -> {
            v.setForeground(has ? focusRing : null);
            v.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f)
                    .setDuration(180).setInterpolator(MainActivity.LIFT).start();
        });
        btn.setOnClickListener(click);
        btn.setOnLongClickListener(v -> {
            click.onClick(v);
            return true;
        });
        return btn;
    }

    void refreshWhoBar() {
        if (whoBar == null) return;
        whoBar.removeAllViews();
        List<Profiles.Profile> ps = Profiles.list(host);
        if (ps.size() <= 1) {
            whoBar.setVisibility(View.GONE);
            return;
        }
        whoBar.setVisibility(View.VISIBLE);
        String curId = Profiles.current(host).id;
        for (Profiles.Profile p : ps) {
            boolean active = p.id.equals(curId);
            TextView pill = new TextView(host);
            Ui.textSize(pill, 11f);
            pill.setTypeface(Ui.font(host, "semibold"));
            pill.setText(I18n.profileName(host, p.name));
            pill.setPadding(dp(13), dp(6), dp(13), dp(6));
            pill.setSingleLine(true);
            if (active) {
                GradientDrawable abg = new GradientDrawable();
                abg.setCornerRadius(dp(18));
                abg.setColor(0xF2FFFFFF);
                pill.setBackground(abg);
                pill.setTextColor(0xFF111114);
            } else {
                pill.setTextColor(0xB8F4F4F6);
            }
            whoBar.addView(pill, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    void refreshTopBar() {
        if (weatherBtn != null) {
            boolean show = SceneHome.isWeatherShortcutEnabled(host) && Weather.enabled(host);
            weatherBtn.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (searchBtn != null) {
            searchBtn.setVisibility(SceneHome.isSearchShortcutEnabled(host) ? View.VISIBLE : View.GONE);
        }
        if (moonBtn != null) moonBtn.setVisibility(View.VISIBLE);
        refreshWhoBar();
    }

    void updateClock() {
        Locale loc = I18n.locale(host);
        boolean h24 = Scenes.isClock24h(host);
        String time = new SimpleDateFormat(h24 ? "HH:mm" : "h:mm", loc).format(new Date());
        String date = new SimpleDateFormat("EEE d MMM", loc).format(new Date());
        if (timeText != null) timeText.setText(time);
        if (dateText != null) dateText.setText(date);
    }

    private List<View> topControls() {
        List<View> out = new ArrayList<>();
        if (whoBar != null && whoBar.getVisibility() == View.VISIBLE) out.add(whoBar);
        if (weatherBtn != null && weatherBtn.getVisibility() == View.VISIBLE) out.add(weatherBtn);
        if (searchBtn != null && searchBtn.getVisibility() == View.VISIBLE) out.add(searchBtn);
        if (moonBtn != null && moonBtn.getVisibility() == View.VISIBLE) out.add(moonBtn);
        return out;
    }

    boolean isTopBarFocused() {
        View f = host.getCurrentFocus();
        return f != null && topControls().contains(f);
    }

    private void moveTop(int dir) {
        List<View> list = topControls();
        if (list.isEmpty()) return;
        int cur = list.indexOf(host.getCurrentFocus());
        int next = cur < 0 ? (dir > 0 ? 0 : list.size() - 1)
                : Math.max(0, Math.min(cur + dir, list.size() - 1));
        list.get(next).requestFocus();
    }

    void focusTopLast() {
        List<View> list = topControls();
        if (list.isEmpty()) return;
        list.get(list.size() - 1).requestFocus();
    }

    // ---------------------------------------------------------------- sections

    static final class Section {
        String key;
        String group;
        String title;
        String emptyText;
        final List<Card> cards = new ArrayList<>();
        View page;
        HorizontalScrollView scroll;
    }

    static final class Card {
        int kind;
        String id;
        String title;
        String subtitle;
        String image;
        String emoji;
        String glyph;
        int accent = 0xFF3A3A3C;
        Drawable icon;
        MainActivity.AppEntry app;
        Suggestions.Item item;
        Runnable action;
        View view;
    }

    List<String> sectionOrder() {
        String raw = host.prefs != null ? host.prefs.getString(PREF_ORDER, DEFAULT_ORDER) : DEFAULT_ORDER;
        List<String> out = new ArrayList<>();
        if (raw != null) {
            for (String part : raw.split(",")) {
                String p = part == null ? "" : part.trim();
                if (p.isEmpty() || out.contains(p)) continue;
                if (SEC_CW.equals(p) || SEC_APPS.equals(p) || SEC_WIDGETS.equals(p)
                        || SEC_BUTTONS.equals(p) || SEC_YOUTUBE.equals(p)) {
                    out.add(p);
                }
            }
        }
        for (String p : DEFAULT_ORDER.split(",")) {
            if (!out.contains(p)) out.add(p);
        }
        return out;
    }

    void refresh() {
        if (refreshing) return;
        refreshing = true;
        final String pkg = MediaWatchService.Store.resolveYouTubePackage(host);
        final MainActivity.AppEntry[] appSnapshot = host.apps.toArray(new MainActivity.AppEntry[0]);
        host.io.execute(() -> {
            List<Suggestions.Item> cw = null;
            List<MediaWatchService.Store.ProviderRow> ytRows = new ArrayList<>();
            if (pkg != null && !pkg.isEmpty()) {
                try {
                    cw = MediaWatchService.Store.listForPackage(host, pkg, 20);
                } catch (Throwable ignored) {
                }
                try {
                    ytRows = MediaWatchService.Store.listProviderRows(host, pkg, 10, 24);
                } catch (Throwable ignored) {
                }
            }
            final List<Suggestions.Item> cwFinal = cw;
            final List<MediaWatchService.Store.ProviderRow> ytFinal = ytRows;
            host.handler.post(() -> {
                refreshing = false;
                applyData(pkg, cwFinal, ytFinal, appSnapshot);
            });
        });
    }

    private void applyData(String pkg, List<Suggestions.Item> cw,
                           List<MediaWatchService.Store.ProviderRow> ytRows,
                           MainActivity.AppEntry[] apps) {
        String keepKey = currentSection() != null ? currentSection().key : null;
        ytPkg = pkg != null ? pkg : "";
        sections.clear();
        for (String group : sectionOrder()) {
            if (SEC_CW.equals(group)) addCwSection(cw);
            else if (SEC_APPS.equals(group)) addAppsSection(apps);
            else if (SEC_WIDGETS.equals(group)) addWidgetsSection();
            else if (SEC_BUTTONS.equals(group)) addButtonsSection();
            else if (SEC_YOUTUBE.equals(group)) addYouTubeSections(ytRows);
        }
        if (sections.isEmpty()) {
            Section s = new Section();
            s.key = SEC_APPS;
            s.group = SEC_APPS;
            s.title = I18n.resourceString(host, R.string.gtv_section_apps);
            s.emptyText = I18n.resourceString(host, R.string.gtv_no_apps);
            sections.add(s);
        }
        loaded = true;
        int idx = 0;
        if (keepKey != null) {
            for (int i = 0; i < sections.size(); i++) {
                if (keepKey.equals(sections.get(i).key)) {
                    idx = i;
                    break;
                }
            }
        }
        sectionIndex = Math.max(0, Math.min(idx, sections.size() - 1));
        showSection(sectionIndex, false);
    }

    private void addCwSection(List<Suggestions.Item> cw) {
        if (ytPkg.isEmpty()) return;
        Section s = new Section();
        s.key = SEC_CW;
        s.group = SEC_CW;
        s.title = I18n.resourceString(host, R.string.gtv_section_continue_watching);
        s.emptyText = I18n.resourceString(host, R.string.gtv_empty_continue);
        if (cw != null) {
            for (Suggestions.Item it : cw) {
                if (it == null) continue;
                Card c = new Card();
                c.kind = KIND_MEDIA;
                c.id = "cw:" + (it.key != null ? it.key : it.title);
                c.title = it.title;
                c.subtitle = it.overview != null ? it.overview : "";
                c.image = it.backdrop;
                c.item = it;
                c.action = () -> openContinue(it);
                s.cards.add(c);
            }
        }
        sections.add(s);
    }

    private void addYouTubeSections(List<MediaWatchService.Store.ProviderRow> rows) {
        if (ytPkg.isEmpty() || rows == null) return;
        int count = 0;
        for (MediaWatchService.Store.ProviderRow row : rows) {
            if (row == null || row.items.isEmpty()) continue;
            Section s = new Section();
            s.key = SEC_YOUTUBE + ":" + row.channelId;
            s.group = SEC_YOUTUBE;
            s.title = !TextUtils.isEmpty(row.title)
                    ? row.title : I18n.resourceString(host, R.string.gtv_section_youtube);
            for (Suggestions.Item it : row.items) {
                if (it == null) continue;
                Card c = new Card();
                c.kind = KIND_MEDIA;
                c.id = "yt:" + it.key;
                c.title = it.title;
                c.subtitle = it.overview != null ? it.overview : "";
                c.image = it.backdrop;
                c.item = it;
                c.action = () -> openContinue(it);
                s.cards.add(c);
            }
            sections.add(s);
            if (++count >= 10) break;
        }
    }

    private void addAppsSection(MainActivity.AppEntry[] apps) {
        Section s = new Section();
        s.key = SEC_APPS;
        s.group = SEC_APPS;
        s.title = I18n.resourceString(host, R.string.gtv_section_apps);
        s.emptyText = I18n.resourceString(host, R.string.gtv_no_apps);
        if (apps != null) {
            for (MainActivity.AppEntry a : apps) {
                if (a == null || a.launch == null) continue;
                if (MainActivity.INPUTS_KEY.equals(a.key)) continue;
                Card c = new Card();
                c.kind = KIND_APP;
                c.id = "app:" + a.key;
                c.title = a.label;
                c.icon = a.icon;
                c.accent = a.color;
                c.app = a;
                s.cards.add(c);
            }
        }
        sections.add(s);
    }

    private void addWidgetsSection() {
        List<String> ids = HomeDashboard.getEnabledWidgetOrder(host);
        if (ids == null || ids.isEmpty()) return;
        Section s = new Section();
        s.key = SEC_WIDGETS;
        s.group = SEC_WIDGETS;
        s.title = I18n.resourceString(host, R.string.gtv_section_widgets);
        s.emptyText = I18n.resourceString(host, R.string.gtv_no_widgets);
        for (String id : ids) {
            Card c = new Card();
            c.kind = KIND_WIDGET;
            c.id = "widget:" + id;
            c.title = HomeDashboard.getWidgetTitleById(host, id);
            String emoji = HomeDashboard.getWidgetEmojiById(id);
            c.emoji = emoji != null ? emoji.trim() : "";
            final String wid = id;
            c.action = () -> openMiniWindow(wid);
            s.cards.add(c);
        }
        sections.add(s);
    }

    private void addButtonsSection() {
        Section s = new Section();
        s.key = SEC_BUTTONS;
        s.group = SEC_BUTTONS;
        s.title = I18n.resourceString(host, R.string.gtv_section_buttons);
        s.emptyText = "";
        s.cards.add(buttonCard("controls", I18n.resourceString(host, R.string.gtv_button_control_panel),
                () -> host.showControlCenter()));
        if (SceneHome.isSearchShortcutEnabled(host)) {
            s.cards.add(buttonCard("search", I18n.resourceString(host, R.string.gtv_button_search),
                    () -> host.showSearch(null)));
        }
        if (Weather.enabled(host) && SceneHome.isWeatherShortcutEnabled(host)) {
            s.cards.add(buttonCard("cloud", I18n.resourceString(host, R.string.text_weather),
                    () -> host.showWeather()));
        }
        boolean hasInputs = (host.inputs != null && !host.inputs.isEmpty())
                || ControlPanelOverlay.hasCustomAction(host, ControlPanelOverlay.ACTION_INPUTS);
        if (hasInputs) {
            s.cards.add(buttonCard("input", I18n.resourceString(host, R.string.gtv_button_inputs),
                    () -> ControlPanelOverlay.showInputsOverlay(host)));
        }
        s.cards.add(buttonCard("apps", I18n.resourceString(host, R.string.gtv_button_all_apps),
                () -> host.openAllAppsFromShortcut()));
        s.cards.add(buttonCard("gear", I18n.resourceString(host, R.string.text_settings),
                () -> {
                    host.returningFromSettings = true;
                    host.startActivity(new Intent(host, SettingsActivity.class));
                }));
        if (Profiles.list(host).size() > 1) {
            s.cards.add(buttonCard("person", I18n.resourceString(host, R.string.gtv_button_profiles),
                    () -> host.showProfilePicker(false)));
        }
        sections.add(s);
    }

    private Card buttonCard(String glyph, String title, Runnable action) {
        Card c = new Card();
        c.kind = KIND_BUTTON;
        c.id = "button:" + glyph;
        c.title = title;
        c.glyph = glyph;
        c.action = action;
        return c;
    }

    Section currentSection() {
        if (sections.isEmpty()) return null;
        if (sectionIndex < 0) sectionIndex = 0;
        if (sectionIndex >= sections.size()) sectionIndex = sections.size() - 1;
        return sections.get(sectionIndex);
    }

    // ---------------------------------------------------------------- rendering

    private void showSection(int idx, boolean animate) {
        if (sections.isEmpty()) return;
        idx = Math.max(0, Math.min(idx, sections.size() - 1));
        Section s = sections.get(idx);
        View page = s.page;
        if (page == null) {
            page = buildPage(s);
            s.page = page;
        }
        View old = sectionHost.getChildAt(0);
        if (old == page) {
            sectionIndex = idx;
            focusSection(idx, true);
            return;
        }
        sectionHost.removeAllViews();
        sectionHost.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sectionIndex = idx;
        if (animate) {
            page.setAlpha(0f);
            page.setTranslationY(dp(16));
            page.animate().alpha(1f).translationY(0).setDuration(220)
                    .setInterpolator(MainActivity.EASE).start();
        } else {
            page.setAlpha(1f);
            page.setTranslationY(0f);
        }
        focusSection(idx, true);
    }

    private void focusSection(int idx, boolean request) {
        Section s = sections.get(idx);
        if (!request || s == null || s.cards.isEmpty()) return;
        Integer mem = sectionFocus.get(s.key);
        int i = mem != null ? mem : 0;
        i = Math.max(0, Math.min(i, s.cards.size() - 1));
        View v = s.cards.get(i).view;
        if (v != null) {
            v.requestFocus();
            ensureVisible(s.scroll, v);
        }
    }

    private View buildPage(final Section s) {
        FrameLayout page = new FrameLayout(host);
        page.setClipChildren(false);
        page.setClipToPadding(false);

        LinearLayout head = new LinearLayout(host);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(host);
        title.setText(s.title);
        title.setTextColor(Color.WHITE);
        title.setTypeface(Ui.font(host, "semibold"));
        Ui.textSize(title, 20f);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setShadowLayer(dp(8), 0, dp(1), 0x99000000);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView counter = new TextView(host);
        counter.setText((sectionIndexOf(s) + 1) + " / " + sections.size());
        counter.setTextColor(0x99FFFFFF);
        counter.setTypeface(Ui.font(host, "medium"));
        Ui.textSize(counter, 11f);
        head.addView(counter);

        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.leftMargin = dp(40);
        hlp.rightMargin = dp(40);
        hlp.topMargin = dp(2);
        page.addView(head, hlp);

        if (s.cards.isEmpty()) {
            TextView empty = new TextView(host);
            empty.setText(s.emptyText != null ? s.emptyText : "");
            empty.setTextColor(0x99FFFFFF);
            empty.setTypeface(Ui.font(host, "regular"));
            Ui.textSize(empty, 15f);
            empty.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams elp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.topMargin = dp(74);
            elp.leftMargin = dp(40);
            elp.rightMargin = dp(40);
            page.addView(empty, elp);
            return page;
        }

        HorizontalScrollView hsv = new HorizontalScrollView(host);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setClipChildren(false);
        hsv.setClipToPadding(false);
        hsv.setFocusable(false);
        hsv.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);

        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(dp(40), dp(10), dp(40), dp(10));

        for (int i = 0; i < s.cards.size(); i++) {
            Card c = s.cards.get(i);
            View v = buildCard(s, c, i, hsv);
            c.view = v;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(ROW_GAP);
            row.addView(v, lp);
        }

        hsv.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(48);
        page.addView(hsv, slp);
        s.scroll = hsv;
        return page;
    }

    private int sectionIndexOf(Section s) {
        int i = sections.indexOf(s);
        return i < 0 ? 0 : i;
    }

    private View buildCard(final Section s, final Card c, final int index, final HorizontalScrollView hsv) {
        if (c.kind == KIND_MEDIA) return buildMediaCard(s, c, index, hsv);
        return buildCircleCard(s, c, index, hsv);
    }

    private View buildMediaCard(final Section s, final Card c, final int index,
                                final HorizontalScrollView hsv) {
        final LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setFocusable(true);
        box.setFocusableInTouchMode(false);
        box.setClickable(true);
        box.setClipChildren(false);
        box.setClipToPadding(false);

        final FrameLayout thumbBox = new FrameLayout(host);
        thumbBox.setClipChildren(false);
        thumbBox.setClipToPadding(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(0x33101620);
        thumbBox.setBackground(bg);
        thumbBox.setClipToOutline(true);
        thumbBox.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(14));
            }
        });

        ImageView img = new ImageView(host);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbBox.addView(img, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        loadThumb(img, c.image);

        GradientDrawable focusRing = new GradientDrawable();
        focusRing.setCornerRadius(dp(14));
        focusRing.setColor(Color.TRANSPARENT);
        focusRing.setStroke(dp(3), Color.WHITE);
        thumbBox.setForeground(focusRing);
        focusRing.setAlpha(0);

        if (c.item != null && c.item.progress > 0f) {
            final FrameLayout track = new FrameLayout(host);
            GradientDrawable trackBg = new GradientDrawable();
            trackBg.setCornerRadius(dp(2));
            trackBg.setColor(0x66FFFFFF);
            track.setBackground(trackBg);
            final View fill = new View(host);
            GradientDrawable fillBg = new GradientDrawable();
            fillBg.setCornerRadius(dp(2));
            fillBg.setColor(0xFFFFFFFF);
            fill.setBackground(fillBg);
            track.addView(fill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
            FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(4), Gravity.BOTTOM);
            tlp.leftMargin = dp(10);
            tlp.rightMargin = dp(10);
            tlp.bottomMargin = dp(8);
            thumbBox.addView(track, tlp);
            final float progress = Math.max(0f, Math.min(1f, c.item.progress));
            track.post(() -> {
                int w = track.getWidth();
                if (w <= 0) return;
                ViewGroup.LayoutParams lp = fill.getLayoutParams();
                lp.width = Math.max(1, Math.round(w * progress));
                fill.setLayoutParams(lp);
            });
        }

        box.addView(thumbBox, new LinearLayout.LayoutParams(dp(CARD_W), dp(CARD_H)));

        TextView title = new TextView(host);
        title.setText(c.title != null ? c.title : "");
        title.setTextColor(0xEBF4F4F6);
        title.setTypeface(Ui.font(host, "semibold"));
        Ui.textSize(title, 13.5f);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(CARD_W), ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(7);
        box.addView(title, tlp);

        TextView sub = new TextView(host);
        sub.setText(c.subtitle != null ? c.subtitle : "");
        sub.setTextColor(0x99FFFFFF);
        sub.setTypeface(Ui.font(host, "regular"));
        Ui.textSize(sub, 11f);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(CARD_W), ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(1);
        box.addView(sub, slp);
        if (TextUtils.isEmpty(c.subtitle)) sub.setVisibility(View.GONE);

        final TextView titleRef = title;
        final TextView subRef = sub;
        box.setOnFocusChangeListener((v, has) -> {
            if (has) {
                sectionFocus.put(s.key, index);
                focusRing.setAlpha(255);
                titleRef.setTextColor(Color.WHITE);
                subRef.setTextColor(0xCCFFFFFF);
            } else {
                focusRing.setAlpha(0);
                titleRef.setTextColor(0xEBF4F4F6);
                subRef.setTextColor(0x99FFFFFF);
            }
            thumbBox.invalidate();
            v.animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f)
                    .setDuration(180).setInterpolator(MainActivity.LIFT).start();
            if (has) ensureVisible(hsv, v);
        });
        box.setOnClickListener(v -> {
            if (c.action != null) c.action.run();
        });
        return box;
    }

    private View buildCircleCard(final Section s, final Card c, final int index,
                                 final HorizontalScrollView hsv) {
        final LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setFocusable(true);
        box.setFocusableInTouchMode(false);
        box.setClickable(true);
        box.setClipChildren(false);
        box.setClipToPadding(false);

        final FrameLayout circle = new FrameLayout(host);
        circle.setClipChildren(false);
        circle.setClipToPadding(false);
        MainActivity.LiquidGlass glass = new MainActivity.LiquidGlass(
                dp(CIRCLE) / 2f, 0x6614161C, host.glassSource, host.screenW, host.screenH, host.unit);
        glass.lens = dp(7);
        glass.rimStrength = 0.45f;
        circle.setBackground(glass);

        if (c.kind == KIND_APP && c.icon != null) {
            ImageView icon = new ImageView(host);
            icon.setImageDrawable(c.icon);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setPadding(dp(16), dp(16), dp(16), dp(16));
            icon.setClipToOutline(true);
            icon.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    o.setOval(0, 0, v.getWidth(), v.getHeight());
                }
            });
            circle.addView(icon, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else if (!TextUtils.isEmpty(c.glyph)) {
            ImageView glyph = new ImageView(host);
            glyph.setImageBitmap(Glyphs.get(c.glyph, dp(34), 0xFFF4F4F6));
            circle.addView(glyph, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));
        } else {
            TextView emoji = new TextView(host);
            emoji.setText(c.emoji != null ? c.emoji : "");
            emoji.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f);
            emoji.setGravity(Gravity.CENTER);
            circle.addView(emoji, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        GradientDrawable focusRing = ring(dp(CIRCLE) / 2f, dp(3));
        circle.setForeground(focusRing);
        focusRing.setAlpha(0);

        box.addView(circle, new LinearLayout.LayoutParams(dp(CIRCLE), dp(CIRCLE)));

        TextView title = new TextView(host);
        title.setText(c.title != null ? c.title : "");
        title.setTextColor(0xEBF4F4F6);
        title.setTypeface(Ui.font(host, "medium"));
        Ui.textSize(title, 12f);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(120), ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(8);
        box.addView(title, tlp);

        final TextView titleRef = title;
        box.setOnFocusChangeListener((v, has) -> {
            if (has) {
                sectionFocus.put(s.key, index);
                focusRing.setAlpha(255);
                titleRef.setTextColor(Color.WHITE);
            } else {
                focusRing.setAlpha(0);
                titleRef.setTextColor(0xEBF4F4F6);
            }
            circle.invalidate();
            v.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f)
                    .setDuration(180).setInterpolator(MainActivity.LIFT).start();
            if (has) ensureVisible(hsv, v);
        });
        box.setOnClickListener(v -> {
            if (c.action != null) c.action.run();
        });
        return box;
    }

    private void ensureVisible(final HorizontalScrollView hsv, final View card) {
        if (hsv == null || card == null) return;
        hsv.post(() -> {
            if (!card.isAttachedToWindow()) return;
            int vw = hsv.getWidth();
            if (vw <= 0) return;
            int target = hsv.getScrollX();
            int margin = dp(48);
            int left = card.getLeft();
            int right = card.getRight();
            if (left - margin < target) target = Math.max(0, left - margin);
            else if (right + margin > target + vw) target = right + margin - vw;
            if (target != hsv.getScrollX()) hsv.smoothScrollTo(target, 0);
        });
    }

    private void loadThumb(final ImageView iv, final String url) {
        if (iv == null || TextUtils.isEmpty(url)) return;
        Bitmap cached;
        synchronized (thumbCache) {
            cached = thumbCache.get(url);
        }
        if (cached != null && !cached.isRecycled()) {
            iv.setImageBitmap(cached);
            return;
        }
        host.io.execute(() -> {
            final Bitmap b = Suggestions.image(host, url, "w300", 480);
            if (b == null) return;
            host.handler.post(() -> {
                if (b.isRecycled()) return;
                synchronized (thumbCache) {
                    thumbCache.put(url, b);
                }
                if (iv.isAttachedToWindow()) iv.setImageBitmap(b);
            });
        });
    }

    // ---------------------------------------------------------------- actions

    private void openContinue(Suggestions.Item it) {
        if (it == null) return;
        MediaWatchService.Store.openContinueItem(host, it, this::launchYouTubeApp);
    }

    private void launchYouTubeApp() {
        if (ytPkg == null || ytPkg.isEmpty()) return;
        Intent i = host.getPackageManager().getLeanbackLaunchIntentForPackage(ytPkg);
        if (i == null) i = host.getPackageManager().getLaunchIntentForPackage(ytPkg);
        if (i == null) return;
        host.prepareForAppLaunch();
        if (Suggestions.start(host, i)) {
            host.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit);
            host.io.execute(() -> host.noteLaunched(ytPkg));
        }
    }

    // ---------------------------------------------------------------- mini floating window

    void openMiniWindow(final String widgetId) {
        closeMiniWindow(false);
        if (widgetId == null) return;
        final View origin = host.getCurrentFocus();

        final FrameLayout layer = new FrameLayout(host);
        layer.setClickable(true);
        layer.setFocusable(false);
        layer.setClipChildren(false);

        View dim = new View(host);
        dim.setBackgroundColor(0x59000000);
        layer.addView(dim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout win = new LinearLayout(host);
        win.setOrientation(LinearLayout.VERTICAL);
        win.setPadding(dp(16), dp(12), dp(16), dp(16));
        win.setClipChildren(false);
        MainActivity.LiquidGlass glass = new MainActivity.LiquidGlass(
                dp(22), 0xE614161C, host.glassSource, host.screenW, host.screenH, host.unit);
        glass.lens = dp(8);
        glass.rimStrength = 0.5f;
        win.setBackground(glass);

        LinearLayout head = new LinearLayout(host);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(host);
        title.setText(HomeDashboard.getWidgetTitleById(host, widgetId));
        title.setTextColor(Color.WHITE);
        title.setTypeface(Ui.font(host, "semibold"));
        Ui.textSize(title, 15f);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView close = new TextView(host);
        close.setText("\u2715");
        close.setTextColor(0xFFF4F4F6);
        close.setGravity(Gravity.CENTER);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        MainActivity.LiquidGlass closeGlass = new MainActivity.LiquidGlass(
                dp(17), 0x33FFFFFF, host.glassSource, host.screenW, host.screenH, host.unit);
        closeGlass.lens = dp(4);
        close.setBackground(closeGlass);
        close.setFocusable(true);
        close.setClickable(true);
        close.setOnClickListener(v -> closeMiniWindow(true));
        GradientDrawable closeRing = ring(dp(17), dp(2));
        close.setOnFocusChangeListener((v, has) -> {
            v.setForeground(has ? closeRing : null);
            v.animate().scaleX(has ? 1.1f : 1f).scaleY(has ? 1.1f : 1f)
                    .setDuration(150).setInterpolator(MainActivity.LIFT).start();
        });
        head.addView(close, new LinearLayout.LayoutParams(dp(34), dp(34)));
        win.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View card = null;
        try {
            card = HomeDashboard.createWidgetCard(host, widgetId);
        } catch (Throwable ignored) {
        }
        FrameLayout body = new FrameLayout(host);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220));
        blp.topMargin = dp(12);
        if (card != null) {
            card.setFocusable(true);
            body.addView(card, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            TextView err = new TextView(host);
            err.setText(HomeDashboard.getWidgetTitleById(host, widgetId));
            err.setTextColor(0x99FFFFFF);
            err.setGravity(Gravity.CENTER);
            body.addView(err, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        win.addView(body, blp);

        int w = Math.min(dp(560), host.screenW - dp(80));
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(
                w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        wlp.rightMargin = dp(40);
        wlp.bottomMargin = dp(40);
        layer.addView(win, wlp);

        root.addView(layer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        miniLayer = layer;
        miniCard = card;
        miniOrigin = origin;

        layer.setAlpha(0f);
        win.setTranslationY(dp(18));
        layer.animate().alpha(1f).setDuration(180).start();
        win.animate().translationY(0).setDuration(220).setInterpolator(MainActivity.EASE).start();
        if (card != null && card.isFocusable()) card.requestFocus();
        else close.requestFocus();
    }

    void closeMiniWindow(boolean restoreFocus) {
        if (miniLayer == null) return;
        FrameLayout layer = miniLayer;
        miniLayer = null;
        miniCard = null;
        layer.animate().alpha(0f).setDuration(150).withEndAction(() -> {
            root.removeView(layer);
            MainActivity.releaseOverlayTreeResources(layer);
        }).start();
        View origin = miniOrigin;
        miniOrigin = null;
        if (restoreFocus && origin != null && origin.isAttachedToWindow()) origin.requestFocus();
    }

    boolean isMiniWindowOpen() {
        return miniLayer != null;
    }

    // ---------------------------------------------------------------- keys / lifecycle

    boolean dispatchKey(KeyEvent ev) {
        if (ev == null) return false;
        int k = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;

        if (miniLayer != null) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (!down) closeMiniWindow(true);
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN
                    || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT
                    || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) {
                View f = host.getCurrentFocus();
                if (f == null || !MainActivity.isDescendantOf(f, miniLayer)) {
                    if (down) {
                        if (miniCard != null && miniCard.isFocusable()) miniCard.requestFocus();
                    }
                    return true;
                }
                return false;
            }
            return false;
        }

        if (isTopBarFocused()) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) moveTop(k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) focusSection(sectionIndex, true);
                return true;
            }
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (!down) focusSection(sectionIndex, true);
                return true;
            }
            return false;
        }

        if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down) moveCard(k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
            return true;
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP) {
            if (down) {
                if (sectionIndex <= 0) focusTopLast();
                else showSection(sectionIndex - 1, true);
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down && sectionIndex + 1 < sections.size()) showSection(sectionIndex + 1, true);
            return true;
        }
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (!down && sectionIndex > 0) {
                showSection(0, true);
                return true;
            }
            return false;
        }
        return false;
    }

    private void moveCard(int dir) {
        Section s = currentSection();
        if (s == null || s.cards.isEmpty()) return;
        View f = host.getCurrentFocus();
        int cur = -1;
        for (int i = 0; i < s.cards.size(); i++) {
            if (s.cards.get(i).view == f) {
                cur = i;
                break;
            }
        }
        int next = cur < 0 ? 0 : Math.max(0, Math.min(cur + dir, s.cards.size() - 1));
        View v = s.cards.get(next).view;
        if (v != null) {
            v.requestFocus();
            ensureVisible(s.scroll, v);
        }
    }

    void focusHome() {
        closeMiniWindow(false);
        if (sections.isEmpty()) return;
        sectionIndex = 0;
        showSection(0, true);
    }

    void onQuickResume() {
        updateClock();
        if (!loaded) {
            refresh();
            return;
        }
        focusSection(sectionIndex, true);
    }

    void onResume(boolean fromSettings) {
        updateClock();
        refreshTopBar();
        if (!loaded || fromSettings) refresh();
        else refreshContinueWatching();
    }

    private void refreshContinueWatching() {
        if (ytPkg == null || ytPkg.isEmpty()) return;
        final String pkg = ytPkg;
        host.io.execute(() -> {
            List<Suggestions.Item> cw = null;
            try {
                cw = MediaWatchService.Store.listForPackage(host, pkg, 20);
            } catch (Throwable ignored) {
            }
            final List<Suggestions.Item> cwFinal = cw;
            host.handler.post(() -> updateCwSection(cwFinal));
        });
    }

    private void updateCwSection(List<Suggestions.Item> cw) {
        Section target = null;
        for (Section s : sections) {
            if (SEC_CW.equals(s.group)) {
                target = s;
                break;
            }
        }
        if (target == null) return;
        boolean wasCurrent = currentSection() == target;
        String key = target.key;
        target.cards.clear();
        if (cw != null) {
            for (Suggestions.Item it : cw) {
                if (it == null) continue;
                Card c = new Card();
                c.kind = KIND_MEDIA;
                c.id = "cw:" + (it.key != null ? it.key : it.title);
                c.title = it.title;
                c.subtitle = it.overview != null ? it.overview : "";
                c.image = it.backdrop;
                c.item = it;
                c.action = () -> openContinue(it);
                target.cards.add(c);
            }
        }
        target.page = null;
        if (wasCurrent) {
            showSection(sectionIndex, false);
        }
    }

    void onPause() {
        closeMiniWindow(false);
    }

    void release() {
        host.handler.removeCallbacks(clockTick);
        closeMiniWindow(false);
        synchronized (thumbCache) {
            thumbCache.clear();
        }
        sections.clear();
    }

    void invalidateGlass() {
        for (View v : topControls()) v.invalidate();
        Section s = currentSection();
        if (s != null && s.page != null) s.page.invalidate();
        if (miniLayer != null) miniLayer.invalidate();
    }

    // ---------------------------------------------------------------- helpers

    private int dp(float v) {
        return host.dp(v);
    }

    private static GradientDrawable ring(float radius, float stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(Color.TRANSPARENT);
        d.setStroke(Math.max(1, Math.round(stroke)), Color.WHITE);
        d.setCornerRadius(radius);
        return d;
    }
}
