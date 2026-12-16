package com.techgenius.tvoslauncher;

import android.app.Dialog;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Widgets published by other apps (the Android "app widgets" you add from a phone launcher's
 * widget picker). The Google TV look shows them in its Widgets row.
 */
final class ExternalWidgets {
    static final int HOST_ID = 4242;
    static final int REQ_BIND = 7311;
    static final int REQ_CONFIG = 7312;
    private static final String KEY = "gtv_ext_widgets";

    private static AppWidgetHost sHost;
    private static int pendingId = -1;
    private static AppWidgetProviderInfo pendingInfo;

    private ExternalWidgets() {
    }

    static AppWidgetHost host(Context c) {
        if (sHost == null) sHost = new AppWidgetHost(c.getApplicationContext(), HOST_ID);
        return sHost;
    }

    static void startListening(Context c) {
        try {
            host(c).startListening();
        } catch (Throwable ignored) {
        }
    }

    static List<Integer> ids(Context c) {
        List<Integer> out = new ArrayList<>();
        String csv = Profiles.homePrefs(c).getString(KEY, "");
        for (String p : csv.split(",")) {
            try {
                if (!p.trim().isEmpty()) out.add(Integer.parseInt(p.trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    private static void save(Context c, List<Integer> ids) {
        StringBuilder sb = new StringBuilder();
        for (int i : ids) {
            if (sb.length() > 0) sb.append(',');
            sb.append(i);
        }
        Profiles.homePrefs(c).edit().putString(KEY, sb.toString()).apply();
    }

    static void remove(Context c, int id) {
        List<Integer> ids = ids(c);
        ids.remove(Integer.valueOf(id));
        save(c, ids);
        try {
            host(c).deleteAppWidgetId(id);
        } catch (Throwable ignored) {
        }
    }

    static AppWidgetProviderInfo info(Context c, int id) {
        try {
            return AppWidgetManager.getInstance(c).getAppWidgetInfo(id);
        } catch (Throwable t) {
            return null;
        }
    }

    static AppWidgetHostView createView(Context c, int id) {
        AppWidgetProviderInfo info = info(c, id);
        if (info == null) return null;
        try {
            AppWidgetHostView hv = host(c).createView(c, id, info);
            hv.setAppWidget(id, info);
            return hv;
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------ picker

    /** Lists every widget the installed apps offer, like the widget picker of a phone launcher. */
    static void showPicker(final MainActivity a) {
        final PackageManager pm = a.getPackageManager();
        List<AppWidgetProviderInfo> list = new ArrayList<>();
        try {
            list.addAll(AppWidgetManager.getInstance(a).getInstalledProviders());
        } catch (Throwable ignored) {
        }
        final java.util.Map<AppWidgetProviderInfo, String> names = new java.util.HashMap<>();
        for (AppWidgetProviderInfo p : list) {
            String app = p.provider.getPackageName();
            try {
                app = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(p.provider.getPackageName(), 0)));
            } catch (Throwable ignored) {
            }
            String w = "";
            try {
                w = String.valueOf(p.loadLabel(pm));
            } catch (Throwable ignored) {
            }
            names.put(p, app + "  ·  " + w);
        }
        Collections.sort(list, (x, y) -> names.get(x).toLowerCase(Locale.ROOT).compareTo(names.get(y).toLowerCase(Locale.ROOT)));

        final Dialog d = HomeDashboard.createNativeGlassDialog(a);
        LinearLayout panel = HomeDashboard.createModalContainer(a, a.dp(640));
        TextView title = new TextView(a);
        title.setText(I18n.resourceString(a, R.string.gtv_pick_widget));
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
        panel.addView(title);

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        View first = null;
        if (list.isEmpty()) {
            TextView none = HomeDashboard.createActionPill(a, I18n.resourceString(a, R.string.gtv_no_widgets));
            col.addView(none, rowLp(a));
            first = none;
        }
        for (final AppWidgetProviderInfo p : list) {
            TextView row = HomeDashboard.createActionPill(a, names.get(p));
            row.setOnClickListener(v -> {
                d.dismiss();
                pick(a, p);
            });
            col.addView(row, rowLp(a));
            if (first == null) first = row;
        }
        HomeDashboard.addModalScrollList(a, panel, col, 300, 10);
        HomeDashboard.presentNativeGlassDialog(a, d, panel);
        final View fv = first;
        if (fv != null) fv.post(fv::requestFocus);
    }

    private static LinearLayout.LayoutParams rowLp(MainActivity a) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = a.dp(6);
        return lp;
    }

    private static void pick(MainActivity a, AppWidgetProviderInfo info) {
        AppWidgetHost h = host(a);
        int id;
        try {
            id = h.allocateAppWidgetId();
        } catch (Throwable t) {
            a.toast(I18n.resourceString(a, R.string.gtv_widget_failed));
            return;
        }
        pendingId = id;
        pendingInfo = info;
        boolean ok = false;
        try {
            ok = AppWidgetManager.getInstance(a).bindAppWidgetIdIfAllowed(id, info.provider);
        } catch (Throwable ignored) {
        }
        if (ok) {
            configureOrFinish(a, id, info);
            return;
        }
        // The system asks the user to allow this launcher to show the widget.
        Intent i = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider);
        try {
            a.startActivityForResult(i, REQ_BIND);
        } catch (Throwable t) {
            try {
                h.deleteAppWidgetId(id);
            } catch (Throwable ignored) {
            }
            pendingId = -1;
            a.toast(I18n.resourceString(a, R.string.gtv_widget_failed));
        }
    }

    private static void configureOrFinish(MainActivity a, int id, AppWidgetProviderInfo info) {
        if (info != null && info.configure != null) {
            try {
                host(a).startAppWidgetConfigureActivityForResult(a, id, 0, REQ_CONFIG, null);
                return;
            } catch (Throwable ignored) {
            }
        }
        finish(a, id);
    }

    private static void finish(MainActivity a, int id) {
        List<Integer> ids = ids(a);
        if (!ids.contains(id)) ids.add(id);
        save(a, ids);
        pendingId = -1;
        pendingInfo = null;
        a.toast(I18n.resourceString(a, R.string.gtv_widget_added));
        if (a.sceneHome != null) a.sceneHome.refreshDashboard();
    }

    /** Result of the system bind dialog or of the widget's own setup screen. */
    static boolean onResult(MainActivity a, int req, int res, Intent data) {
        if (req != REQ_BIND && req != REQ_CONFIG) return false;
        int id = data != null ? data.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId) : pendingId;
        if (id < 0) id = pendingId;
        if (id < 0) return true;
        if (res != android.app.Activity.RESULT_OK) {
            try {
                host(a).deleteAppWidgetId(id);
            } catch (Throwable ignored) {
            }
            pendingId = -1;
            return true;
        }
        if (req == REQ_BIND) {
            AppWidgetProviderInfo info = pendingInfo != null ? pendingInfo : info(a, id);
            configureOrFinish(a, id, info);
        } else {
            finish(a, id);
        }
        return true;
    }

    static void showRemoveDialog(final MainActivity a, final int id, final Runnable onRemoved) {
        final Dialog d = HomeDashboard.createNativeGlassDialog(a);
        LinearLayout panel = HomeDashboard.createModalContainer(a, a.dp(420));
        AppWidgetProviderInfo info = info(a, id);
        TextView title = new TextView(a);
        title.setText(info == null ? "" : String.valueOf(info.loadLabel(a.getPackageManager())));
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
        panel.addView(title);
        TextView rm = HomeDashboard.createActionPill(a, I18n.resourceString(a, R.string.gtv_remove_widget));
        rm.setOnClickListener(v -> {
            remove(a, id);
            d.dismiss();
            if (onRemoved != null) onRemoved.run();
        });
        panel.addView(rm, rowLp(a));
        HomeDashboard.presentNativeGlassDialog(a, d, panel);
        rm.post(rm::requestFocus);
    }
}
