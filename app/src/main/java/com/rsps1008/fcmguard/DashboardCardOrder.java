package com.rsps1008.fcmguard;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipDescription;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.transition.AutoTransition;
import android.transition.TransitionManager;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Persists and applies the user's order for dashboard cards below the status card. */
final class DashboardCardOrder {
    private static final String PREFS = "dashboard_card_order";
    private static final String KEY_ORDER = "order";
    private static final int[] CARD_IDS = {
            R.id.protectionSettingsCard, R.id.aurogonCard, R.id.alarmCard, R.id.nightCard,
            R.id.timelineCard, R.id.permissionCard, R.id.fcmAppsCard, R.id.advancedCard
    };
    private static final int[] CARD_NAMES = {
            R.string.protection_title, R.string.aurogon_title, R.string.alarm_list_title,
            R.string.night_title, R.string.timeline_recovery_title, R.string.actions_title,
            R.string.fcm_apps_title, R.string.advanced_title
    };

    private DashboardCardOrder() {}

    static void apply(Activity activity) {
        LinearLayout root = activity.findViewById(R.id.contentRoot);
        if (root == null) return;
        int[] order = read(activity);
        View[] cards = new View[CARD_IDS.length];
        for (int id : CARD_IDS) {
            View view = root.findViewById(id);
            if (view == null || view.getParent() != root) return;
            for (int i = 0; i < CARD_IDS.length; i++) if (CARD_IDS[i] == id) cards[i] = view;
        }
        int statusIndex = 0;
        for (int i = 0; i < root.getChildCount(); i++) {
            if (root.getChildAt(i).getId() == R.id.statusCard) { statusIndex = i + 1; break; }
        }
        for (View card : cards) root.removeView(card);
        for (int i = 0; i < order.length; i++) root.addView(cards[order[i]], statusIndex + i);
    }

    static void show(Activity activity) {
        int[] order = read(activity);
        Dialog dialog = new Dialog(activity);
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(activity, 20), dp(activity, 20), dp(activity, 20), dp(activity, 16));
        page.setBackgroundColor(activity.getResources().getColor(R.color.bg));
        TextView title = new TextView(activity);
        title.setText(R.string.sort_cards_title);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setTextColor(activity.getResources().getColor(R.color.text_primary));
        page.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView hint = new TextView(activity);
        hint.setText(R.string.sort_cards_hint);
        hint.setTextSize(13);
        hint.setTextColor(activity.getResources().getColor(R.color.text_secondary));
        hint.setPadding(0, dp(activity, 8), 0, dp(activity, 12));
        page.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        final int[] dragging = {-1};
        final int[] lastTarget = {-1};
        View[] rows = new View[order.length];
        ScrollView scroller = new ScrollView(activity);
        scroller.setFillViewport(false);
        scroller.setClipToPadding(false);
        scroller.addView(list, new ScrollView.LayoutParams(-1, -2));
        for (int i = 0; i < order.length; i++) {
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(activity, 14), 0, dp(activity, 14), 0);
            row.setBackgroundResource(R.drawable.card_bg);
            row.setTag(i);
            TextView label = new TextView(activity);
            label.setText(CARD_NAMES[order[i]]);
            label.setTextColor(activity.getResources().getColor(R.color.text_primary));
            label.setTextSize(15);
            row.addView(label, new LinearLayout.LayoutParams(0, dp(activity, 58), 1));
            TextView handle = new TextView(activity);
            handle.setText("☰");
            handle.setTextSize(22);
            handle.setTextColor(activity.getResources().getColor(R.color.text_secondary));
            handle.setGravity(Gravity.CENTER);
            row.addView(handle, new LinearLayout.LayoutParams(dp(activity, 44), dp(activity, 58)));
            handle.setOnLongClickListener(v -> {
                dragging[0] = (Integer) row.getTag();
                row.animate().scaleX(1.025f).scaleY(1.025f).alpha(0.82f).setDuration(120).start();
                lastTarget[0] = dragging[0];
                ClipData data = ClipData.newPlainText("dashboard-card", String.valueOf(dragging[0]));
                boolean started = Build.VERSION.SDK_INT >= 24
                        ? v.startDragAndDrop(data, new View.DragShadowBuilder(row), v, 0)
                        : v.startDrag(data, new View.DragShadowBuilder(row), v, 0);
                if (!started) {
                    dragging[0] = -1;
                    lastTarget[0] = -1;
                    row.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(160).start();
                }
                return true;
            });
            row.setOnDragListener((v, event) -> {
                int currentIndex = (Integer) row.getTag();
                if (event.getAction() == android.view.DragEvent.ACTION_DRAG_ENTERED && dragging[0] >= 0
                        && dragging[0] != currentIndex && lastTarget[0] != currentIndex) {
                    int from = dragging[0];
                    lastTarget[0] = currentIndex;
                    int moved = order[from];
                    View movedRow = rows[from];
                    TransitionManager.beginDelayedTransition(list, new AutoTransition().setDuration(180));
                    if (from < currentIndex) System.arraycopy(order, from + 1, order, from, currentIndex - from);
                    else System.arraycopy(order, currentIndex, order, currentIndex + 1, from - currentIndex);
                    if (from < currentIndex) System.arraycopy(rows, from + 1, rows, from, currentIndex - from);
                    else System.arraycopy(rows, currentIndex, rows, currentIndex + 1, from - currentIndex);
                    order[currentIndex] = moved;
                    rows[currentIndex] = movedRow;
                    dragging[0] = currentIndex;
                    list.removeView(movedRow);
                    list.addView(movedRow, currentIndex);
                    for (int j = 0; j < rows.length; j++) {
                        LinearLayout item = (LinearLayout) rows[j];
                        item.setTag(j);
                        ((TextView)item.getChildAt(0)).setText(CARD_NAMES[order[j]]);
                    }
                } else if (event.getAction() == android.view.DragEvent.ACTION_DROP) {
                    row.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(160).start();
                    return true;
                } else if (event.getAction() == android.view.DragEvent.ACTION_DRAG_ENDED) {
                    if (event.getLocalState() == handle && dragging[0] >= 0) {
                        activity.getSharedPreferences(PREFS, 0).edit().putString(KEY_ORDER, encode(order)).apply();
                        apply(activity);
                        dragging[0] = -1;
                        lastTarget[0] = -1;
                    }
                    row.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(160).start();
                }
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(activity, 8);
            list.addView(row, lp);
            rows[i] = row;
        }
        page.addView(scroller, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView done = new TextView(activity);
        done.setText(android.R.string.ok);
        done.setGravity(Gravity.CENTER);
        done.setTextColor(activity.getResources().getColor(R.color.blue));
        done.setTextSize(16);
        done.setOnClickListener(v -> dialog.dismiss());
        page.addView(done, new LinearLayout.LayoutParams(-1, dp(activity, 52)));
        dialog.setContentView(page);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setLayout(-1, -1);
    }

    private static int[] read(Activity activity) {
        int[] defaults = new int[CARD_IDS.length];
        for (int i = 0; i < defaults.length; i++) defaults[i] = i;
        String encoded = activity.getSharedPreferences(PREFS, 0).getString(KEY_ORDER, "");
        try {
            JSONArray array = new JSONArray(encoded);
            if (array.length() != CARD_IDS.length) return defaults;
            boolean[] seen = new boolean[CARD_IDS.length];
            for (int i = 0; i < defaults.length; i++) {
                int value = array.getInt(i);
                if (value < 0 || value >= seen.length || seen[value]) return defaults;
                seen[value] = true;
                defaults[i] = value;
            }
            return defaults;
        } catch (Exception ignored) { return defaults; }
    }

    private static String encode(int[] order) {
        JSONArray array = new JSONArray();
        for (int value : order) array.put(value);
        return array.toString();
    }

    private static int dp(Activity activity, int value) {
        return (int)(value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }
}
