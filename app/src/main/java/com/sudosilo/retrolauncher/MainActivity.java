package com.sudosilo.retrolauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

public class MainActivity extends Activity {

    static final int BG = 0xFFC9CCA6;
    static final int PANEL = 0xFFD5D8B6;
    static final int INK = 0xFF2A2D22;
    static final int DARK = 0xFF565A44;
    static final int MID = 0xFF979B7B;
    static final int LIGHT = 0xFFE9EBD3;
    static final int COLS = 4;
    static final int PX = 28;

    static class App {
        String key;
        String label;
        ComponentName comp;
        UserHandle user;
        boolean work;
        Bitmap icon;
    }

    final Map<String, Bitmap> iconCache = new HashMap<>();
    final Handler ui = new Handler(Looper.getMainLooper());
    List<App> apps = new ArrayList<>();

    SharedPreferences prefs;
    LauncherApps launcherApps;
    UserManager userManager;
    Typeface mono;

    FrameLayout root;
    TextView dateBox, timeVal, appsVal, batVal, tabHome, tabAll;
    GridLayout grid;
    ScrollView scroll;
    EditText search;
    View overlay;
    boolean allMode = false;
    boolean loading = false;
    boolean reloadAgain = false;

    final Runnable ticker = new Runnable() {
        public void run() {
            updateClock();
            ui.postDelayed(this, 15000);
        }
    };

    final LauncherApps.Callback appCallback = new LauncherApps.Callback() {
        public void onPackageRemoved(String p, UserHandle u) { reload(); }
        public void onPackageAdded(String p, UserHandle u) { reload(); }
        public void onPackageChanged(String p, UserHandle u) { reload(); }
        public void onPackagesAvailable(String[] p, UserHandle u, boolean r) { reload(); }
        public void onPackagesUnavailable(String[] p, UserHandle u, boolean r) { reload(); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("rl", MODE_PRIVATE);
        launcherApps = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
        userManager = (UserManager) getSystemService(Context.USER_SERVICE);
        mono = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL);

        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        buildUi();
        setContentView(root);
        launcherApps.registerCallback(appCallback);
        reload();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(ticker);
        ticker.run();
        reload();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(ticker);
    }

    @Override
    protected void onDestroy() {
        launcherApps.unregisterCallback(appCallback);
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        closeOverlay();
        search.setText("");
        hideKeyboard();
        allMode = false;
        render();
        scroll.scrollTo(0, 0);
    }

    @Override
    public void onBackPressed() {
        if (overlay != null) { closeOverlay(); return; }
        if (search.getText().length() > 0) { search.setText(""); hideKeyboard(); return; }
        if (allMode) { allMode = false; render(); }
    }

    int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    GradientDrawable box(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        if (stroke != 0) g.setStroke(dp(2), stroke);
        return g;
    }

    TextView text(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(mono);
        t.setIncludeFontPadding(false);
        return t;
    }

    void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(10), dp(14), dp(8));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        dateBox = text("", 14, LIGHT);
        dateBox.setBackground(box(INK, 0));
        dateBox.setPadding(dp(8), dp(5), dp(8), dp(5));
        top.addView(dateBox);
        View spacer = new View(this);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        TextView menuBtn = text("MENU", 12, INK);
        menuBtn.setPadding(dp(8), dp(5), dp(8), dp(5));
        menuBtn.setBackground(box(BG, INK));
        menuBtn.setOnClickListener(v -> showSettings());
        top.addView(menuBtn);
        col.addView(top);

        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.setBackground(box(PANEL, INK));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = dp(8);
        timeVal = text("", 15, INK);
        appsVal = text("", 15, INK);
        batVal = text("", 15, INK);
        stats.addView(statCell("LOCAL TIME", timeVal), new LinearLayout.LayoutParams(0, -2, 1f));
        stats.addView(divider(), new LinearLayout.LayoutParams(dp(2), -1));
        stats.addView(statCell("APPS", appsVal), new LinearLayout.LayoutParams(0, -2, 1f));
        stats.addView(divider(), new LinearLayout.LayoutParams(dp(2), -1));
        stats.addView(statCell("BATTERY", batVal), new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(stats, slp);

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        grid = new GridLayout(this);
        grid.setColumnCount(COLS);
        grid.setPadding(0, dp(12), 0, dp(12));
        scroll.addView(grid, new FrameLayout.LayoutParams(-1, -2));
        col.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("> search apps");
        search.setHintTextColor(DARK);
        search.setTextColor(INK);
        search.setTextSize(14);
        search.setTypeface(mono);
        search.setBackground(box(PANEL, INK));
        search.setPadding(dp(10), dp(9), dp(10), dp(9));
        search.setImeOptions(EditorInfo.IME_ACTION_GO);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { render(); }
        });
        search.setOnEditorActionListener((v, id, ev) -> {
            List<App> m = matches();
            if (!m.isEmpty()) { launch(m.get(0)); search.setText(""); hideKeyboard(); }
            return true;
        });
        col.addView(search, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(0, dp(10), 0, dp(4));
        tabHome = tab("HOME");
        tabAll = tab("APPS");
        tabHome.setOnClickListener(v -> { allMode = false; render(); scroll.scrollTo(0, 0); });
        tabAll.setOnClickListener(v -> { allMode = true; render(); scroll.scrollTo(0, 0); });
        bar.addView(tabHome);
        View sp2 = new View(this);
        bar.addView(sp2, new LinearLayout.LayoutParams(0, 1, 1f));
        bar.addView(tabAll);
        col.addView(bar);
    }

    TextView tab(String s) {
        TextView t = text(s, 12, INK);
        t.setPadding(dp(6), dp(4), dp(6), dp(6));
        return t;
    }

    void styleTabs() {
        tabHome.setBackground(allMode ? null : underline());
        tabAll.setBackground(allMode ? underline() : null);
    }

    Drawable underline() {
        GradientDrawable line = new GradientDrawable();
        line.setColor(INK);
        android.graphics.drawable.LayerDrawable ld =
                new android.graphics.drawable.LayerDrawable(new Drawable[]{line});
        ld.setLayerHeight(0, dp(3));
        ld.setLayerGravity(0, Gravity.BOTTOM);
        return ld;
    }

    View divider() {
        View v = new View(this);
        v.setBackgroundColor(INK);
        return v;
    }

    LinearLayout statCell(String label, TextView val) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(4), dp(7), dp(4), dp(7));
        TextView l = text(label, 9, DARK);
        l.setLetterSpacing(0.12f);
        c.addView(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(4);
        c.addView(val, lp);
        return c;
    }

    void updateClock() {
        Date now = new Date();
        dateBox.setText(new SimpleDateFormat("EEE MMM d", Locale.US).format(now));
        String t = new SimpleDateFormat("h:mm", Locale.US).format(now)
                + new SimpleDateFormat("a", Locale.US).format(now).substring(0, 1).toLowerCase(Locale.US);
        timeVal.setText(t);
        Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bat != null) {
            int lvl = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int st = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean chg = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
            if (lvl >= 0) batVal.setText((lvl * 100 / scale) + "%" + (chg ? "+" : ""));
        }
    }

    void reload() {
        if (loading) { reloadAgain = true; return; }
        loading = true;
        new Thread(() -> {
            List<App> out = loadApps();
            ui.post(() -> {
                apps = out;
                loading = false;
                render();
                if (reloadAgain) { reloadAgain = false; reload(); }
            });
        }).start();
    }

    List<App> loadApps() {
        List<App> out = new ArrayList<>();
        UserHandle me = Process.myUserHandle();
        for (UserHandle u : userManager.getUserProfiles()) {
            List<LauncherActivityInfo> list;
            try {
                list = launcherApps.getActivityList(null, u);
            } catch (Exception e) {
                continue;
            }
            for (LauncherActivityInfo i : list) {
                if (i.getComponentName().getPackageName().equals(getPackageName())) continue;
                App a = new App();
                a.comp = i.getComponentName();
                a.user = u;
                a.work = !u.equals(me);
                a.label = i.getLabel() == null ? a.comp.getPackageName() : i.getLabel().toString();
                a.key = a.comp.flattenToString() + "#" + userManager.getSerialNumberForUser(u);
                Bitmap bm;
                synchronized (iconCache) { bm = iconCache.get(a.key); }
                if (bm == null) {
                    try {
                        bm = retroIcon(i.getIcon(0), a.work);
                    } catch (Exception e) {
                        bm = blankIcon();
                    }
                    synchronized (iconCache) { iconCache.put(a.key, bm); }
                }
                a.icon = bm;
                out.add(a);
            }
        }
        Collections.sort(out, (x, y) -> x.label.compareToIgnoreCase(y.label));
        return out;
    }

    Bitmap blankIcon() {
        Bitmap b = Bitmap.createBitmap(PX, PX, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint();
        p.setColor(DARK);
        c.drawRect(3, 3, PX - 3, PX - 3, p);
        return b;
    }

    Bitmap retroIcon(Drawable d, boolean work) {
        int s = PX - 4;
        Bitmap small = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(small);
        d.setBounds(0, 0, s, s);
        d.draw(c);
        int[] px = new int[s * s];
        small.getPixels(px, 0, s, 0, 0, s, s);
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int a = Color.alpha(p);
            if (a < 128) { px[i] = 0; continue; }
            float l = (0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)) / 255f;
            if (l < 0.30f) px[i] = INK;
            else if (l < 0.55f) px[i] = DARK;
            else if (l < 0.80f) px[i] = MID;
            else px[i] = LIGHT;
        }
        small.setPixels(px, 0, s, 0, 0, s, s);
        Bitmap out = Bitmap.createBitmap(PX, PX, Bitmap.Config.ARGB_8888);
        Canvas oc = new Canvas(out);
        oc.drawBitmap(small, 2, 2, null);
        if (work) {
            Paint p = new Paint();
            p.setColor(INK);
            oc.drawRect(PX - 9, PX - 9, PX, PX, p);
            p.setColor(LIGHT);
            oc.drawRect(PX - 6, PX - 6, PX - 3, PX - 3, p);
        }
        return out;
    }

    Bitmap folderIcon(List<App> list) {
        int size = PX * 2;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint();
        p.setColor(INK);
        c.drawRect(0, 0, size, size, p);
        p.setColor(PANEL);
        c.drawRect(2, 2, size - 2, size - 2, p);
        int[][] pos = {{0, 0}, {PX, 0}, {0, PX}, {PX, PX}};
        for (int i = 0; i < Math.min(4, list.size()); i++) {
            c.drawBitmap(list.get(i).icon, pos[i][0], pos[i][1], null);
        }
        return b;
    }

    String folderOf(App a) {
        return prefs.getString("f:" + a.key, null);
    }

    boolean hidden(App a) {
        return prefs.getBoolean("h:" + a.key, false);
    }

    List<App> matches() {
        String q = search.getText().toString().trim().toLowerCase(Locale.US);
        List<App> m = new ArrayList<>();
        if (q.isEmpty()) return m;
        List<App> starts = new ArrayList<>();
        for (App a : apps) {
            String l = a.label.toLowerCase(Locale.US);
            if (l.startsWith(q)) starts.add(a);
            else if (l.contains(q)) m.add(a);
        }
        starts.addAll(m);
        return starts;
    }

    void render() {
        styleTabs();
        grid.removeAllViews();
        int visible = 0;
        for (App a : apps) if (!hidden(a)) visible++;
        appsVal.setText(String.valueOf(visible));

        String q = search.getText().toString().trim();
        if (!q.isEmpty()) {
            for (App a : matches()) grid.addView(appCell(a));
            return;
        }
        if (allMode) {
            for (App a : apps) if (!hidden(a)) grid.addView(appCell(a));
            return;
        }
        TreeMap<String, List<App>> folders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<App> loose = new ArrayList<>();
        for (App a : apps) {
            if (hidden(a)) continue;
            String f = folderOf(a);
            if (f == null) loose.add(a);
            else {
                List<App> l = folders.get(f);
                if (l == null) { l = new ArrayList<>(); folders.put(f, l); }
                l.add(a);
            }
        }
        for (Map.Entry<String, List<App>> e : folders.entrySet()) grid.addView(folderCell(e.getKey(), e.getValue()));
        for (App a : loose) grid.addView(appCell(a));
    }

    LinearLayout cellBase(Bitmap icon, String label) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(2), dp(8), dp(2), dp(10));
        ImageView iv = new ImageView(this);
        BitmapDrawable bd = new BitmapDrawable(getResources(), icon);
        bd.setFilterBitmap(false);
        bd.setAntiAlias(false);
        iv.setImageDrawable(bd);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        c.addView(iv, new LinearLayout.LayoutParams(dp(50), dp(50)));
        TextView t = text(label, 10.5f, INK);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = dp(6);
        c.addView(t, tl);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        c.setLayoutParams(lp);
        return c;
    }

    View appCell(App a) {
        LinearLayout c = cellBase(a.icon, a.label);
        c.setOnClickListener(v -> { launch(a); if (search.getText().length() > 0) { search.setText(""); hideKeyboard(); } });
        c.setOnLongClickListener(v -> { appMenu(a); return true; });
        return c;
    }

    View folderCell(String name, List<App> list) {
        LinearLayout c = cellBase(folderIcon(list), name);
        c.setOnClickListener(v -> openFolder(name));
        c.setOnLongClickListener(v -> { folderMenu(name); return true; });
        return c;
    }

    void launch(App a) {
        try {
            launcherApps.startMainActivity(a.comp, a.user, null, null);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open " + a.label, Toast.LENGTH_SHORT).show();
        }
    }

    AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
    }

    void appMenu(App a) {
        List<String> items = new ArrayList<>();
        items.add("Move to folder");
        if (folderOf(a) != null) items.add("Remove from folder");
        items.add(hidden(a) ? "Unhide" : "Hide");
        items.add("App info");
        items.add("Uninstall");
        dialog().setTitle(a.label).setItems(items.toArray(new String[0]), (d, w) -> {
            String s = items.get(w);
            if (s.equals("Move to folder")) pickFolder(a);
            else if (s.equals("Remove from folder")) { prefs.edit().remove("f:" + a.key).apply(); refreshAll(); }
            else if (s.equals("Hide")) { prefs.edit().putBoolean("h:" + a.key, true).apply(); refreshAll(); }
            else if (s.equals("Unhide")) { prefs.edit().remove("h:" + a.key).apply(); refreshAll(); }
            else if (s.equals("App info")) {
                try { launcherApps.startAppDetailsActivity(a.comp, a.user, null, null); } catch (Exception ignored) {}
            } else if (s.equals("Uninstall")) {
                Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.comp.getPackageName()));
                i.putExtra(Intent.EXTRA_USER, a.user);
                try { startActivity(i); } catch (Exception ignored) {}
            }
        }).show();
    }

    List<String> folderNames() {
        TreeMap<String, Boolean> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            if (e.getKey().startsWith("f:") && e.getValue() instanceof String) names.put((String) e.getValue(), true);
        }
        return new ArrayList<>(names.keySet());
    }

    void pickFolder(App a) {
        List<String> names = folderNames();
        List<String> items = new ArrayList<>(names);
        items.add("+ New folder");
        dialog().setTitle("Move " + a.label).setItems(items.toArray(new String[0]), (d, w) -> {
            if (w == names.size()) {
                askText("New folder", "", n -> { prefs.edit().putString("f:" + a.key, n).apply(); refreshAll(); });
            } else {
                prefs.edit().putString("f:" + a.key, names.get(w)).apply();
                refreshAll();
            }
        }).show();
    }

    interface TextResult { void done(String s); }

    void askText(String title, String start, TextResult r) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setText(start);
        e.setTypeface(mono);
        e.setSelection(start.length());
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(e);
        dialog().setTitle(title).setView(wrap)
                .setPositiveButton("OK", (d, w) -> {
                    String n = e.getText().toString().trim();
                    if (!n.isEmpty()) r.done(n);
                })
                .setNegativeButton("Cancel", null).show();
    }

    void folderMenu(String name) {
        dialog().setTitle(name).setItems(new String[]{"Rename", "Delete folder"}, (d, w) -> {
            if (w == 0) {
                askText("Rename folder", name, n -> {
                    SharedPreferences.Editor ed = prefs.edit();
                    for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
                        if (e.getKey().startsWith("f:") && name.equals(e.getValue())) ed.putString(e.getKey(), n);
                    }
                    ed.apply();
                    refreshAll();
                });
            } else {
                SharedPreferences.Editor ed = prefs.edit();
                for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
                    if (e.getKey().startsWith("f:") && name.equals(e.getValue())) ed.remove(e.getKey());
                }
                ed.apply();
                refreshAll();
            }
        }).show();
    }

    String openFolderName = null;

    void refreshAll() {
        render();
        if (openFolderName != null) {
            String n = openFolderName;
            closeOverlay();
            boolean exists = false;
            for (App a : apps) if (n.equals(folderOf(a)) && !hidden(a)) exists = true;
            if (exists) openFolder(n);
        }
    }

    void openFolder(String name) {
        closeOverlay();
        List<App> list = new ArrayList<>();
        for (App a : apps) if (name.equals(folderOf(a)) && !hidden(a)) list.add(a);

        FrameLayout shade = new FrameLayout(this);
        shade.setBackgroundColor(0x99C9CCA6);
        shade.setOnClickListener(v -> closeOverlay());

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(box(BG, INK));
        panel.setPadding(dp(12), dp(10), dp(12), dp(10));
        panel.setClickable(true);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(name.toUpperCase(Locale.US), 13, LIGHT);
        title.setBackground(box(INK, 0));
        title.setPadding(dp(8), dp(4), dp(8), dp(4));
        head.addView(title);
        View sp = new View(this);
        head.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
        TextView count = text(list.size() + " apps", 11, DARK);
        head.addView(count);
        panel.addView(head);

        ScrollView sv = new ScrollView(this);
        GridLayout g = new GridLayout(this);
        g.setColumnCount(COLS);
        g.setPadding(0, dp(8), 0, 0);
        for (App a : list) g.addView(appCell(a));
        sv.addView(g, new FrameLayout.LayoutParams(-1, -2));
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.55f);
        int rows = (list.size() + COLS - 1) / COLS;
        int h = Math.min(maxH, rows * dp(100) + dp(12));
        panel.addView(sv, new LinearLayout.LayoutParams(-1, h));

        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        plp.leftMargin = dp(16);
        plp.rightMargin = dp(16);
        shade.addView(panel, plp);

        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        overlay = shade;
        openFolderName = name;
    }

    void closeOverlay() {
        if (overlay != null) {
            root.removeView(overlay);
            overlay = null;
        }
        openFolderName = null;
    }

    void showSettings() {
        dialog().setTitle("Retro").setItems(
                new String[]{"Hidden apps", "Set default home app", "Android settings"}, (d, w) -> {
                    if (w == 0) showHidden();
                    else if (w == 1) {
                        try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
                        catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                    } else startActivity(new Intent(Settings.ACTION_SETTINGS));
                }).show();
    }

    void showHidden() {
        List<App> h = new ArrayList<>();
        for (App a : apps) if (hidden(a)) h.add(a);
        if (h.isEmpty()) {
            Toast.makeText(this, "No hidden apps", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[h.size()];
        for (int i = 0; i < h.size(); i++) names[i] = h.get(i).label;
        dialog().setTitle("Tap to unhide").setItems(names, (d, w) -> {
            prefs.edit().remove("h:" + h.get(w).key).apply();
            refreshAll();
        }).show();
    }

    void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
    }
}
