package com.sudosilo.retrolauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Point;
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
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

public class MainActivity extends Activity {

    static final int BG = 0xFFC9CCA6;
    static final int PANEL = 0xFFD5D8B6;
    static final int INK = 0xFF2A2D22;
    static final int DARK = 0xFF565A44;
    static final int MID = 0xFF979B7B;
    static final int LIGHT = 0xFFE9EBD3;
    static final int COLS = 4;
    static final int ROWS = 5;
    static final int DOCK = 4;
    static final int PX = 28;

    static final String[] ACCENT_NAMES = {"Orange", "Blue", "Green", "Red", "Purple", "Yellow", "Pink", "Ink"};
    static final int[] ACCENT_COLORS = {0xFFE07B1A, 0xFF2F6FD6, 0xFF2E9A4B, 0xFFD23B32, 0xFF7B4FC9, 0xFFD9A400, 0xFFD9558F, INK};

    static class App {
        String key, label, pkg;
        int category;
        ComponentName comp;
        UserHandle user;
        boolean work;
        Bitmap icon;
    }

    static class Item {
        boolean folder;
        String key;
        String name;
        List<String> apps = new ArrayList<>();
        int page, cell;
        boolean dock;
    }

    static class Drag {
        Item item;
        String newKey;
        boolean fromDrawer;
        float sx = Float.NaN, sy;
        boolean dropped;
    }

    final Map<String, Bitmap> iconCache = new HashMap<>();
    final Map<String, App> appMap = new HashMap<>();
    final Handler ui = new Handler(Looper.getMainLooper());
    List<App> apps = new ArrayList<>();
    List<Item> items = new ArrayList<>();

    SharedPreferences prefs;
    LauncherApps launcherApps;
    UserManager userManager;
    Typeface mono;
    int ACC;

    FrameLayout root;
    TextView dateBox, timeVal, appsVal, batVal;
    View removeZone, edgeL, edgeR;
    Pager pager;
    LinearLayout dots, dockRow;
    DrawerView drawer;
    EditText search;
    GridLayout drawerGrid;
    ScrollView drawerScroll;
    View folderOverlay;
    Item openHomeFolder;
    String openDrawerFolder;

    int page = 0, pageCount = 1;
    boolean extraPage = false;
    Drag drag;
    boolean loading = false, reloadAgain = false;

    final Runnable ticker = new Runnable() {
        public void run() { updateClock(); ui.postDelayed(this, 15000); }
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
        if (!prefs.getBoolean("v2", false)) {
            SharedPreferences.Editor ed = prefs.edit();
            for (String k : prefs.getAll().keySet()) if (k.startsWith("h:") || k.startsWith("f:")) ed.remove(k);
            ed.putBoolean("v2", true).apply();
        }
        ACC = prefs.getInt("accent", ACCENT_COLORS[0]);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        loadLayout();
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
        boolean wasOpen = folderOverlay != null || drawer.getVisibility() == View.VISIBLE;
        closeFolder();
        closeDrawer();
        if (!wasOpen) goPage(0, true);
    }

    @Override
    public void onBackPressed() {
        if (folderOverlay != null) { closeFolder(); return; }
        if (drawer.getVisibility() == View.VISIBLE) { closeDrawer(); return; }
        goPage(0, true);
    }

    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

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

    AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
    }

    // ---------- home layout storage ----------

    void loadLayout() {
        items.clear();
        try {
            JSONArray arr = new JSONArray(prefs.getString("layout", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Item it = new Item();
                it.folder = o.optBoolean("f");
                it.key = o.has("k") ? o.getString("k") : null;
                it.name = o.optString("n", "Folder");
                it.page = o.optInt("p");
                it.cell = o.optInt("c");
                it.dock = o.optBoolean("d");
                JSONArray a = o.optJSONArray("a");
                if (a != null) for (int j = 0; j < a.length(); j++) it.apps.add(a.getString(j));
                items.add(it);
            }
        } catch (Exception ignored) { }
    }

    void saveLayout() {
        compactPages();
        JSONArray arr = new JSONArray();
        try {
            for (Item it : items) {
                JSONObject o = new JSONObject();
                o.put("f", it.folder);
                if (it.key != null) o.put("k", it.key);
                o.put("n", it.name);
                o.put("p", it.page);
                o.put("c", it.cell);
                o.put("d", it.dock);
                JSONArray a = new JSONArray();
                for (String s : it.apps) a.put(s);
                o.put("a", a);
                arr.put(o);
            }
        } catch (Exception ignored) { }
        prefs.edit().putString("layout", arr.toString()).apply();
    }

    void compactPages() {
        TreeSet<Integer> used = new TreeSet<>();
        for (Item it : items) if (!it.dock) used.add(it.page);
        Map<Integer, Integer> map = new HashMap<>();
        int n = 0;
        for (int p : used) map.put(p, n++);
        for (Item it : items) if (!it.dock) it.page = map.get(it.page);
    }

    Item itemAt(boolean dock, int pg, int cell) {
        for (Item it : items) {
            if (it.dock != dock || it.cell != cell) continue;
            if (dock || it.page == pg) return it;
        }
        return null;
    }

    boolean live(Item it) {
        if (!it.folder) return appMap.containsKey(it.key);
        for (String k : it.apps) if (appMap.containsKey(k)) return true;
        return false;
    }

    List<App> folderApps(Item it) {
        List<App> l = new ArrayList<>();
        for (String k : it.apps) { App a = appMap.get(k); if (a != null) l.add(a); }
        return l;
    }

    void placeFirstEmpty(Item it) {
        for (int p = 0; p < 50; p++) {
            for (int c = 0; c < COLS * ROWS; c++) {
                Item o = itemAt(false, p, c);
                if (o == null || !live(o)) {
                    if (o != null) items.remove(o);
                    it.dock = false; it.page = p; it.cell = c;
                    if (!items.contains(it)) items.add(it);
                    return;
                }
            }
        }
    }

    void seedDock() {
        if (prefs.contains("layout") || apps.isEmpty()) return;
        Intent[] intents = {
                new Intent(Intent.ACTION_DIAL),
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING),
                new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
        };
        int slot = 0;
        for (Intent in : intents) {
            try {
                ResolveInfo ri = getPackageManager().resolveActivity(in, PackageManager.MATCH_DEFAULT_ONLY);
                if (ri == null || ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                for (App a : apps) {
                    if (!a.work && a.pkg.equals(pkg)) {
                        Item it = new Item();
                        it.key = a.key; it.dock = true; it.cell = slot++;
                        items.add(it);
                        break;
                    }
                }
            } catch (Exception ignored) { }
        }
        saveLayout();
    }

    // ---------- automatic drawer folders ----------

    static boolean has(String s, String... keys) {
        for (String k : keys) if (s.contains(k)) return true;
        return false;
    }

    static String autoFolder(App a) {
        String p = a.pkg.toLowerCase(Locale.US);
        String l = a.label.toLowerCase(Locale.US);
        String s = p + " " + l;
        if (has(s, "anthropic", "claude", "openai", "chatgpt", "ai.x.grok", "grok", "perplexity", "suno", "deepseek",
                "character.ai", "gemini", "apps.bard", "copilot", "elevenlabs", "notebooklm", "mistral", "poe"))
            return "Ai";
        if (a.category == ApplicationInfo.CATEGORY_GAME || has(s, "game", "steam", "epicgames", "roblox", "supercell",
                "king.", "nintendo", "xbox", "playstation", "minecraft", "chess"))
            return "Glames";
        if (has(s, "paypal", "venmo", "squareup.cash", "cash app", "coinbase", "metamask", "robinhood", "ibkr",
                "interactivebrokers", "polymarket", "chase", "wellsfargo", "bankofamerica", "capitalone", "citi",
                "usbank", "discover", "americanexpress", "amex", "crypto", "kraken", "binance", "zelle", "creditkarma",
                "bank", "wallet", "finance", "stock", "trading", "cardata"))
            return "Money";
        if (has(s, "safeway", "albertsons", "vons", "starbucks", "mcdonald", "7eleven", "seveneleven", "7-eleven",
                "hilton", "marriott", "kroger", "smiths", "circlek", "chickfila", "tacobell", "dominos", "wendys",
                "burgerking", "subway", "dennys", "ihop", "panera", "chipotle", "raisingcane", "walgreens", "cvs",
                "target", "walmart", "costco", "ampm", "maverik", "shell", "arco", "loves", "pilot", "delta",
                "southwest", "united", "dunkin", "sonic", "jackinthebox", "innout", "pizzahut", "papajohns"))
            return "Loyalty";
        if (has(s, "fetchrewards", "fetch", "ibotta", "shopkick", "swagbucks", "receipt", "rewards", "upside", "getupside"))
            return "Rewards";
        if (has(s, "blink", "ring.", "com.ringapp", "wyze", "arlo", "tinycam", "eufy", "reolink", "alfred", "cctv",
                "dvr", "nvr", "surveillance", "security cam", "ipcam"))
            return "Surveillance";
        if (has(s, "etsy", "ebay", "amazon.mshop", "shopping", "pexels", "mercari", "offerup", "poshmark", "temu", "shein"))
            return "Shop";
        if (a.category == ApplicationInfo.CATEGORY_SOCIAL || has(s, "discord", "instagram", "snapchat", "whatsapp",
                "facebook", "twitter", "reddit", "telegram", "thoughtcrime.securesms", "signal", "tiktok", "musically",
                "threads", "bluesky", "mastodon", "messenger", "bereal", "pinterest"))
            return "Social";
        if (has(s, "termux", "terminal", "ssh", "vnc", "tailscale", "wireguard", "vpn", "github", "vercel",
                "cloudflare", "network", "wifi", "hetzner", "files", "filemanager", "calculator", "converter",
                "scanner", "flashlight", "nfc", "bluetooth", "adb", "shizuku"))
            return "Tools";
        if (has(p, "com.microsoft", "com.linkedin", "com.skype")) return "Fucrosoft";
        if (has(p, "com.samsung", "com.sec.", "com.osp.")) return "Camsong";
        if (has(p, "com.google", "com.android.chrome", "com.android.vending")) return "Foogle";
        if (a.category == ApplicationInfo.CATEGORY_AUDIO || a.category == ApplicationInfo.CATEGORY_VIDEO
                || a.category == ApplicationInfo.CATEGORY_IMAGE || has(s, "spotify", "pipepipe", "newpipe",
                "soundcloud", "music", "podcast", "netflix", "hulu", "twitch", "plex", "vlc"))
            return "Media";
        if (a.category == ApplicationInfo.CATEGORY_MAPS || has(s, "uber", "lyft", "waze", "airbnb", "maps", "gps", "transit"))
            return "Travel";
        if (a.category == ApplicationInfo.CATEGORY_NEWS) return "News";
        if (a.category == ApplicationInfo.CATEGORY_PRODUCTIVITY) return "Work";
        return null;
    }

    String drawerFolderOf(App a) {
        String o = prefs.getString("cat:" + a.key, null);
        if (o != null) return o.isEmpty() ? null : o;
        return autoFolder(a);
    }

    // ---------- UI ----------

    void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);
        root.setOnDragListener((v, e) -> {
            if (e.getAction() == DragEvent.ACTION_DRAG_STARTED) return true;
            if (e.getAction() == DragEvent.ACTION_DRAG_ENDED) endDrag();
            return true;
        });

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(12), dp(14), dp(6));
        GradientDrawable frame = box(BG, 0);
        frame.setStroke(dp(3), (ACC & 0x00FFFFFF) | 0x99000000);
        frame.setCornerRadius(dp(18));
        col.setBackground(frame);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-1, -1);
        clp.setMargins(dp(4), dp(2), dp(4), dp(4));
        root.addView(col, clp);

        FrameLayout headWrap = new FrameLayout(this);
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        dateBox = text("", 14, LIGHT);
        dateBox.setBackground(box(INK, 0));
        dateBox.setPadding(dp(8), dp(5), dp(8), dp(5));
        LinearLayout dateRow = new LinearLayout(this);
        dateRow.setGravity(Gravity.CENTER_VERTICAL);
        dateRow.addView(dateBox);
        dateRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        View chip = new View(this);
        chip.setBackground(box(ACC, INK));
        dateRow.addView(chip, new LinearLayout.LayoutParams(dp(14), dp(14)));
        header.addView(dateRow);
        LinearLayout stats = new LinearLayout(this);
        stats.setBackground(box(PANEL, ACC));
        timeVal = text("", 15, INK);
        appsVal = text("", 15, INK);
        batVal = text("", 15, INK);
        stats.addView(statCell("LOCAL TIME", timeVal), new LinearLayout.LayoutParams(0, -2, 1f));
        stats.addView(divider(), new LinearLayout.LayoutParams(dp(2), -1));
        stats.addView(statCell("APPS", appsVal), new LinearLayout.LayoutParams(0, -2, 1f));
        stats.addView(divider(), new LinearLayout.LayoutParams(dp(2), -1));
        stats.addView(statCell("BATTERY", batVal), new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = dp(8);
        header.addView(stats, slp);
        headWrap.addView(header, new FrameLayout.LayoutParams(-1, -2));

        TextView rz = text("DROP HERE TO REMOVE FROM HOME", 12, LIGHT);
        rz.setGravity(Gravity.CENTER);
        rz.setBackground(box(INK, ACC));
        rz.setVisibility(View.GONE);
        rz.setOnDragListener((v, e) -> {
            switch (e.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED: return true;
                case DragEvent.ACTION_DRAG_ENTERED: v.setBackground(box(DARK, ACC)); return true;
                case DragEvent.ACTION_DRAG_EXITED: v.setBackground(box(INK, ACC)); return true;
                case DragEvent.ACTION_DROP:
                    if (drag != null) {
                        drag.dropped = true;
                        if (drag.item != null) items.remove(drag.item);
                    }
                    return true;
            }
            return true;
        });
        removeZone = rz;
        headWrap.addView(rz, new FrameLayout.LayoutParams(-1, -1));
        col.addView(headWrap, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout pagerWrap = new FrameLayout(this);
        pager = new Pager(this);
        pagerWrap.addView(pager, new FrameLayout.LayoutParams(-1, -1));
        edgeL = edgeView(-1);
        edgeR = edgeView(1);
        pagerWrap.addView(edgeL, new FrameLayout.LayoutParams(dp(22), -1, Gravity.START));
        pagerWrap.addView(edgeR, new FrameLayout.LayoutParams(dp(22), -1, Gravity.END));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, 0, 1f);
        plp.topMargin = dp(8);
        col.addView(pagerWrap, plp);

        dots = new LinearLayout(this);
        dots.setGravity(Gravity.CENTER);
        col.addView(dots, new LinearLayout.LayoutParams(-1, dp(18)));

        TextView hint = text("swipe up for apps", 9, DARK);
        hint.setGravity(Gravity.CENTER);
        hint.setLetterSpacing(0.12f);
        col.addView(hint, new LinearLayout.LayoutParams(-1, -2));

        View line = new View(this);
        line.setBackgroundColor(ACC);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, dp(2));
        llp.topMargin = dp(6);
        col.addView(line, llp);

        dockRow = new LinearLayout(this);
        dockRow.setPadding(0, dp(6), 0, dp(2));
        col.addView(dockRow, new LinearLayout.LayoutParams(-1, dp(72)));

        buildDrawer();
    }

    View edgeView(int dir) {
        View v = new View(this);
        v.setVisibility(View.GONE);
        final Runnable[] flip = new Runnable[1];
        flip[0] = () -> {
            int target = page + dir;
            if (target >= 0 && target < pageCount) goPage(target, true);
            ui.postDelayed(flip[0], 800);
        };
        v.setOnDragListener((view, e) -> {
            switch (e.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED: return true;
                case DragEvent.ACTION_DRAG_ENTERED:
                    view.setBackgroundColor((ACC & 0x00FFFFFF) | 0x44000000);
                    ui.postDelayed(flip[0], 450);
                    return true;
                case DragEvent.ACTION_DRAG_EXITED:
                case DragEvent.ACTION_DROP:
                case DragEvent.ACTION_DRAG_ENDED:
                    view.setBackgroundColor(Color.TRANSPARENT);
                    ui.removeCallbacks(flip[0]);
                    return true;
            }
            return true;
        });
        return v;
    }

    View divider() {
        View v = new View(this);
        v.setBackgroundColor(ACC);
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
        timeVal.setText(new SimpleDateFormat("h:mm", Locale.US).format(now)
                + new SimpleDateFormat("a", Locale.US).format(now).substring(0, 1).toLowerCase(Locale.US));
        Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bat != null) {
            int lvl = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int st = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean chg = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
            if (lvl >= 0) batVal.setText((lvl * 100 / scale) + "%" + (chg ? "+" : ""));
        }
    }

    // ---------- apps ----------

    void reload() {
        if (loading) { reloadAgain = true; return; }
        loading = true;
        new Thread(() -> {
            List<App> out = loadApps();
            ui.post(() -> {
                apps = out;
                appMap.clear();
                for (App a : apps) appMap.put(a.key, a);
                loading = false;
                seedDock();
                if (drag == null) render();
                if (reloadAgain) { reloadAgain = false; reload(); }
            });
        }).start();
    }

    List<App> loadApps() {
        List<App> out = new ArrayList<>();
        UserHandle me = Process.myUserHandle();
        for (UserHandle u : userManager.getUserProfiles()) {
            List<LauncherActivityInfo> list;
            try { list = launcherApps.getActivityList(null, u); } catch (Exception e) { continue; }
            for (LauncherActivityInfo i : list) {
                if (i.getComponentName().getPackageName().equals(getPackageName())) continue;
                App a = new App();
                a.comp = i.getComponentName();
                a.pkg = a.comp.getPackageName();
                a.user = u;
                a.work = !u.equals(me);
                a.label = i.getLabel() == null ? a.pkg : i.getLabel().toString();
                try { a.category = i.getApplicationInfo().category; } catch (Exception e) { a.category = -1; }
                a.key = a.comp.flattenToString() + "#" + userManager.getSerialNumberForUser(u);
                Bitmap bm;
                synchronized (iconCache) { bm = iconCache.get(a.key); }
                if (bm == null) {
                    try { bm = retroIcon(i.getIcon(0), a.work); } catch (Exception e) { bm = blankIcon(); }
                    synchronized (iconCache) { iconCache.put(a.key, bm); }
                }
                a.icon = bm;
                out.add(a);
            }
        }
        Collections.sort(out, (x, y) -> x.label.compareToIgnoreCase(y.label));
        return out;
    }

    boolean hidden(String key) { return prefs.getBoolean("h:" + key, false); }

    Bitmap blankIcon() {
        Bitmap b = Bitmap.createBitmap(PX, PX, Bitmap.Config.ARGB_8888);
        Paint p = new Paint();
        p.setColor(DARK);
        new Canvas(b).drawRect(3, 3, PX - 3, PX - 3, p);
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
            if (Color.alpha(p) < 128) { px[i] = 0; continue; }
            float l = (0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)) / 255f;
            px[i] = l < 0.30f ? INK : l < 0.55f ? DARK : l < 0.80f ? MID : LIGHT;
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
        for (int i = 0; i < Math.min(4, list.size()); i++) c.drawBitmap(list.get(i).icon, pos[i][0], pos[i][1], null);
        return b;
    }

    Bitmap iconFor(Item it) {
        if (it.folder) return folderIcon(folderApps(it));
        App a = appMap.get(it.key);
        return a == null ? blankIcon() : a.icon;
    }

    String labelFor(Item it) {
        if (it.folder) return it.name;
        App a = appMap.get(it.key);
        return a == null ? "" : a.label;
    }

    ImageView iconView(Bitmap icon) {
        ImageView iv = new ImageView(this);
        BitmapDrawable bd = new BitmapDrawable(getResources(), icon);
        bd.setFilterBitmap(false);
        bd.setAntiAlias(false);
        iv.setImageDrawable(bd);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return iv;
    }

    LinearLayout cell(Bitmap icon, String label, boolean showLabel) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.addView(iconView(icon), new LinearLayout.LayoutParams(dp(50), dp(50)));
        if (showLabel) {
            TextView t = text(label, 10.5f, INK);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
            tl.topMargin = dp(5);
            c.addView(t, tl);
        }
        return c;
    }

    LinearLayout gridCell(Bitmap icon, String label) {
        LinearLayout c = cell(icon, label, true);
        c.setPadding(dp(2), dp(8), dp(2), dp(10));
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        c.setLayoutParams(lp);
        return c;
    }

    // ---------- home rendering ----------

    void render() {
        int visible = 0;
        for (App a : apps) if (!hidden(a.key)) visible++;
        appsVal.setText(String.valueOf(visible));

        int maxPage = 0;
        for (Item it : items) if (!it.dock && live(it)) maxPage = Math.max(maxPage, it.page);
        pageCount = maxPage + 1 + (extraPage ? 1 : 0);
        if (page >= pageCount) page = pageCount - 1;

        int w = pager.getWidth();
        if (w == 0) { pager.post(this::render); return; }
        pager.strip.removeAllViews();
        for (int p = 0; p < pageCount; p++) {
            LinearLayout pg = new LinearLayout(this);
            pg.setOrientation(LinearLayout.VERTICAL);
            for (int r = 0; r < ROWS; r++) {
                LinearLayout row = new LinearLayout(this);
                for (int c = 0; c < COLS; c++) {
                    row.addView(slot(false, p, r * COLS + c), new LinearLayout.LayoutParams(0, -1, 1f));
                }
                pg.addView(row, new LinearLayout.LayoutParams(-1, 0, 1f));
            }
            pager.strip.addView(pg, new LinearLayout.LayoutParams(w, -1));
        }
        pager.strip.setTranslationX(-page * w);

        dockRow.removeAllViews();
        for (int c = 0; c < DOCK; c++) dockRow.addView(slot(true, 0, c), new LinearLayout.LayoutParams(0, -1, 1f));
        updateDots();
        if (folderOverlay != null) refreshFolder();
        if (drawer.getVisibility() == View.VISIBLE) renderDrawer();
    }

    void updateDots() {
        dots.removeAllViews();
        if (pageCount <= 1) return;
        for (int i = 0; i < pageCount; i++) {
            View d = new View(this);
            d.setBackground(i == page ? box(ACC, INK) : box(BG, INK));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(8), dp(8));
            lp.leftMargin = dp(4);
            lp.rightMargin = dp(4);
            dots.addView(d, lp);
        }
    }

    void goPage(int target, boolean anim) {
        page = Math.max(0, Math.min(pageCount - 1, target));
        float tx = -page * pager.getWidth();
        if (anim) pager.strip.animate().translationX(tx).setDuration(180).start();
        else pager.strip.setTranslationX(tx);
        updateDots();
    }

    FrameLayout slot(boolean dock, int pg, int cellIdx) {
        FrameLayout s = new FrameLayout(this);
        Item it = itemAt(dock, pg, cellIdx);
        if (it != null && !live(it)) it = null;
        final Item item = it;
        if (item != null) {
            LinearLayout c = cell(iconFor(item), labelFor(item), !dock);
            s.addView(c, new FrameLayout.LayoutParams(-1, -1));
            c.setOnClickListener(v -> {
                if (item.folder) openHomeFolder(item);
                else launch(appMap.get(item.key));
            });
            c.setOnLongClickListener(v -> { beginDrag(item, null, false, v); return true; });
        } else {
            s.setOnLongClickListener(v -> { showSettings(); return true; });
        }
        s.setOnDragListener((v, e) -> {
            switch (e.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED: return true;
                case DragEvent.ACTION_DRAG_ENTERED: v.setBackground(box(0x22000000, ACC)); return true;
                case DragEvent.ACTION_DRAG_EXITED: v.setBackground(null); return true;
                case DragEvent.ACTION_DROP:
                    v.setBackground(null);
                    drop(dock, pg, cellIdx);
                    return true;
                case DragEvent.ACTION_DRAG_ENDED: v.setBackground(null); return true;
            }
            return true;
        });
        return s;
    }

    // ---------- drag and drop ----------

    void beginDrag(Item item, String newKey, boolean fromDrawer, View source) {
        Bitmap shot = Bitmap.createBitmap(Math.max(1, source.getWidth()), Math.max(1, source.getHeight()), Bitmap.Config.ARGB_8888);
        source.draw(new Canvas(shot));
        drag = new Drag();
        drag.item = item;
        drag.newKey = newKey;
        drag.fromDrawer = fromDrawer;
        extraPage = true;
        render();
        removeZone.setVisibility(View.VISIBLE);
        edgeL.setVisibility(View.VISIBLE);
        edgeR.setVisibility(View.VISIBLE);
        View.DragShadowBuilder shadow = new View.DragShadowBuilder() {
            public void onProvideShadowMetrics(Point size, Point touch) {
                size.set(shot.getWidth(), shot.getHeight());
                touch.set(shot.getWidth() / 2, shot.getHeight() / 2);
            }
            public void onDrawShadow(Canvas canvas) { canvas.drawBitmap(shot, 0, 0, null); }
        };
        root.startDragAndDrop(ClipData.newPlainText("", ""), shadow, drag, 0);
    }

    void drop(boolean dock, int pg, int cellIdx) {
        if (drag == null) return;
        drag.dropped = true;
        Item src = drag.item;
        if (src == null) {
            src = new Item();
            src.key = drag.newKey;
        }
        Item dst = itemAt(dock, pg, cellIdx);
        if (dst != null && !live(dst)) { items.remove(dst); dst = null; }
        if (dst == src) {
            final Item s = src;
            ui.post(() -> itemMenu(s));
            return;
        }
        if (dst == null) {
            src.dock = dock; src.page = pg; src.cell = cellIdx;
            if (!items.contains(src)) items.add(src);
        } else if (!dst.folder && !src.folder) {
            if (dst.key.equals(src.key)) { items.remove(drag.item); return; }
            Item f = new Item();
            f.folder = true;
            App da = appMap.get(dst.key);
            String auto = da == null ? null : drawerFolderOf(da);
            f.name = auto == null ? "Folder" : auto;
            f.apps.add(dst.key);
            f.apps.add(src.key);
            f.dock = dst.dock; f.page = dst.page; f.cell = dst.cell;
            items.remove(dst);
            items.remove(src);
            items.add(f);
        } else if (dst.folder && !src.folder) {
            if (!dst.apps.contains(src.key)) dst.apps.add(src.key);
            items.remove(src);
        } else if (items.contains(src)) {
            boolean d = src.dock; int p = src.page, c = src.cell;
            src.dock = dst.dock; src.page = dst.page; src.cell = dst.cell;
            dst.dock = d; dst.page = p; dst.cell = c;
        }
    }

    void endDrag() {
        if (drag == null) return;
        Drag d = drag;
        drag = null;
        extraPage = false;
        removeZone.setVisibility(View.GONE);
        edgeL.setVisibility(View.GONE);
        edgeR.setVisibility(View.GONE);
        if (d.fromDrawer && !d.dropped && drawer.getVisibility() == View.VISIBLE) {
            App a = appMap.get(d.newKey);
            if (a != null) ui.post(() -> drawerMenu(a));
        }
        if (d.fromDrawer && d.dropped) closeDrawer();
        saveLayout();
        ui.post(this::render);
    }

    // ---------- pager with gestures ----------

    class Pager extends FrameLayout {
        LinearLayout strip;
        int slop;
        float x0, y0;
        boolean horiz, decided;

        Pager(Context c) {
            super(c);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
            strip = new LinearLayout(c);
            addView(strip, new FrameLayout.LayoutParams(-2, -1));
        }

        boolean track(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                x0 = e.getX(); y0 = e.getY(); horiz = false; decided = false;
                return false;
            }
            if (e.getActionMasked() != MotionEvent.ACTION_MOVE || decided) return horiz;
            float dx = e.getX() - x0, dy = e.getY() - y0;
            if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) { horiz = true; decided = true; return true; }
            if (Math.abs(dy) > slop * 3 && Math.abs(dy) > Math.abs(dx)) {
                decided = true;
                if (dy < 0) openDrawer(); else expandNotifications();
                return true;
            }
            return false;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) { return track(e); }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { track(e); return true; }
            if (!decided) track(e);
            if (!horiz) return true;
            float dx = e.getX() - x0;
            int w = getWidth();
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                strip.setTranslationX(-page * w + dx);
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                int t = page;
                if (dx < -w / 5f) t++;
                else if (dx > w / 5f) t--;
                goPage(t, true);
            }
            return true;
        }
    }

    void expandNotifications() {
        try {
            Object sb = getSystemService("statusbar");
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb);
        } catch (Exception ignored) { }
    }

    // ---------- app drawer ----------

    class DrawerView extends FrameLayout {
        int slop;
        float y0, x0;
        boolean closing;

        DrawerView(Context c) {
            super(c);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { y0 = e.getY(); x0 = e.getX(); closing = false; return false; }
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !closing) {
                float dy = e.getY() - y0;
                if (dy > slop * 3 && dy > Math.abs(e.getX() - x0) && drawerScroll.getScrollY() == 0) {
                    closing = true;
                    closeDrawer();
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) { return true; }
    }

    void buildDrawer() {
        drawer = new DrawerView(this);
        drawer.setBackgroundColor(BG);
        drawer.setVisibility(View.GONE);
        drawer.setOnDragListener((v, e) -> {
            switch (e.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED:
                    return drag != null && drag.fromDrawer;
                case DragEvent.ACTION_DRAG_LOCATION:
                    if (drag == null) return true;
                    if (Float.isNaN(drag.sx)) { drag.sx = e.getX(); drag.sy = e.getY(); }
                    else if (Math.hypot(e.getX() - drag.sx, e.getY() - drag.sy) > dp(30)) {
                        closeFolder();
                        drawer.setVisibility(View.GONE);
                        hideKeyboard();
                    }
                    return true;
            }
            return true;
        });

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(12), dp(14), dp(8));
        GradientDrawable frame = box(BG, 0);
        frame.setStroke(dp(3), (ACC & 0x00FFFFFF) | 0x99000000);
        frame.setCornerRadius(dp(18));
        col.setBackground(frame);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-1, -1);
        clp.setMargins(dp(4), dp(2), dp(4), dp(4));
        drawer.addView(col, clp);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("ALL APPS", 13, LIGHT);
        title.setBackground(box(INK, 0));
        title.setPadding(dp(8), dp(5), dp(8), dp(5));
        head.addView(title);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView close = text("CLOSE", 12, INK);
        close.setPadding(dp(8), dp(5), dp(8), dp(5));
        close.setBackground(box(BG, ACC));
        close.setOnClickListener(v -> closeDrawer());
        head.addView(close);
        col.addView(head);

        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("> search apps");
        search.setHintTextColor(DARK);
        search.setTextColor(INK);
        search.setTextSize(14);
        search.setTypeface(mono);
        search.setBackground(box(PANEL, ACC));
        search.setPadding(dp(10), dp(9), dp(10), dp(9));
        search.setImeOptions(EditorInfo.IME_ACTION_GO);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) { renderDrawer(); }
        });
        search.setOnEditorActionListener((v, id, ev) -> {
            List<App> m = searchList();
            if (!m.isEmpty()) { launch(m.get(0)); closeDrawer(); }
            return true;
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = dp(10);
        col.addView(search, sl);

        drawerScroll = new ScrollView(this);
        drawerScroll.setVerticalScrollBarEnabled(false);
        drawerScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        drawerGrid = new GridLayout(this);
        drawerGrid.setColumnCount(COLS);
        drawerGrid.setPadding(0, dp(10), 0, dp(10));
        drawerScroll.addView(drawerGrid, new FrameLayout.LayoutParams(-1, -2));
        col.addView(drawerScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        root.addView(drawer, new FrameLayout.LayoutParams(-1, -1));
    }

    List<App> searchList() {
        String q = search.getText().toString().trim().toLowerCase(Locale.US);
        List<App> starts = new ArrayList<>(), rest = new ArrayList<>();
        for (App a : apps) {
            if (hidden(a.key)) continue;
            String l = a.label.toLowerCase(Locale.US);
            if (l.startsWith(q)) starts.add(a);
            else if (l.contains(q)) rest.add(a);
        }
        starts.addAll(rest);
        return starts;
    }

    TreeMap<String, List<App>> drawerFolders(List<App> loose) {
        TreeMap<String, List<App>> groups = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (App a : apps) {
            if (hidden(a.key)) continue;
            String f = drawerFolderOf(a);
            if (f == null) { loose.add(a); continue; }
            List<App> l = groups.get(f);
            if (l == null) { l = new ArrayList<>(); groups.put(f, l); }
            l.add(a);
        }
        List<String> singles = new ArrayList<>();
        for (Map.Entry<String, List<App>> e : groups.entrySet()) {
            if (e.getValue().size() < 2 && prefs.getString("cat:" + e.getValue().get(0).key, null) == null) {
                singles.add(e.getKey());
            }
        }
        for (String s : singles) loose.addAll(groups.remove(s));
        Collections.sort(loose, (x, y) -> x.label.compareToIgnoreCase(y.label));
        return groups;
    }

    void renderDrawer() {
        drawerGrid.removeAllViews();
        String q = search.getText().toString().trim();
        if (!q.isEmpty()) {
            for (App a : searchList()) drawerGrid.addView(drawerAppCell(a));
            return;
        }
        List<App> loose = new ArrayList<>();
        TreeMap<String, List<App>> groups = drawerFolders(loose);
        for (Map.Entry<String, List<App>> e : groups.entrySet()) {
            String name = e.getKey();
            LinearLayout c = gridCell(folderIcon(e.getValue()), name);
            c.setOnClickListener(v -> openDrawerFolder(name));
            drawerGrid.addView(c);
        }
        for (App a : loose) drawerGrid.addView(drawerAppCell(a));
    }

    View drawerAppCell(App a) {
        LinearLayout c = gridCell(a.icon, a.label);
        c.setOnClickListener(v -> { launch(a); closeFolder(); closeDrawer(); });
        c.setOnLongClickListener(v -> { hideKeyboard(); beginDrag(null, a.key, true, v); return true; });
        return c;
    }

    void openDrawer() {
        closeFolder();
        search.setText("");
        renderDrawer();
        drawerScroll.scrollTo(0, 0);
        drawer.setVisibility(View.VISIBLE);
        drawer.setTranslationY(dp(60));
        drawer.setAlpha(0f);
        drawer.animate().translationY(0).alpha(1f).setDuration(160).start();
    }

    void closeDrawer() {
        hideKeyboard();
        drawer.setVisibility(View.GONE);
    }

    // ---------- folder panels ----------

    void openHomeFolder(Item f) {
        closeFolder();
        openHomeFolder = f;
        showFolderShade();
        refreshFolder();
    }

    void openDrawerFolder(String name) {
        closeFolder();
        openDrawerFolder = name;
        showFolderShade();
        refreshFolder();
    }

    void showFolderShade() {
        FrameLayout shade = new FrameLayout(this);
        shade.setBackgroundColor(0x99C9CCA6);
        shade.setOnClickListener(v -> closeFolder());
        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        folderOverlay = shade;
    }

    void refreshFolder() {
        if (folderOverlay == null) return;
        FrameLayout shade = (FrameLayout) folderOverlay;
        String title;
        List<App> list;
        boolean home = openHomeFolder != null;
        if (home) {
            Item f = openHomeFolder;
            if (!items.contains(f)) { closeFolder(); return; }
            list = folderApps(f);
            if (list.size() <= 1) {
                closeFolder();
                if (list.size() == 1) { f.folder = false; f.key = list.get(0).key; f.apps.clear(); }
                else items.remove(f);
                saveLayout();
                ui.post(this::render);
                return;
            }
            title = f.name;
        } else {
            List<App> loose = new ArrayList<>();
            list = drawerFolders(loose).get(openDrawerFolder);
            if (list == null) { closeFolder(); return; }
            title = openDrawerFolder;
        }

        shade.removeAllViews();
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(box(BG, ACC));
        panel.setPadding(dp(12), dp(10), dp(12), dp(10));
        panel.setClickable(true);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView tv = text(title.toUpperCase(Locale.US), 13, LIGHT);
        tv.setBackground(box(INK, 0));
        tv.setPadding(dp(8), dp(4), dp(8), dp(4));
        if (home) {
            Item f = openHomeFolder;
            tv.setOnClickListener(v -> askText("Rename folder", f.name, n -> { f.name = n; saveLayout(); render(); }));
        }
        head.addView(tv);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        head.addView(text(list.size() + " apps", 11, DARK));
        panel.addView(head);

        ScrollView sv = new ScrollView(this);
        GridLayout g = new GridLayout(this);
        g.setColumnCount(COLS);
        g.setPadding(0, dp(8), 0, 0);
        for (App a : list) {
            if (home) {
                LinearLayout c = gridCell(a.icon, a.label);
                Item f = openHomeFolder;
                c.setOnClickListener(v -> { launch(a); closeFolder(); });
                c.setOnLongClickListener(v -> { homeFolderAppMenu(f, a); return true; });
                g.addView(c);
            } else {
                g.addView(drawerAppCell(a));
            }
        }
        sv.addView(g, new FrameLayout.LayoutParams(-1, -2));
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.55f);
        int rows = (list.size() + COLS - 1) / COLS;
        panel.addView(sv, new LinearLayout.LayoutParams(-1, Math.min(maxH, rows * dp(100) + dp(12))));

        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        plp.leftMargin = dp(16);
        plp.rightMargin = dp(16);
        shade.addView(panel, plp);
    }

    void closeFolder() {
        if (folderOverlay != null) root.removeView(folderOverlay);
        folderOverlay = null;
        openHomeFolder = null;
        openDrawerFolder = null;
    }

    // ---------- menus ----------

    void launch(App a) {
        if (a == null) return;
        try {
            launcherApps.startMainActivity(a.comp, a.user, null, null);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open " + a.label, Toast.LENGTH_SHORT).show();
        }
    }

    void appInfo(App a) {
        try { launcherApps.startAppDetailsActivity(a.comp, a.user, null, null); } catch (Exception ignored) { }
    }

    void uninstall(App a) {
        Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg));
        i.putExtra(Intent.EXTRA_USER, a.user);
        try { startActivity(i); } catch (Exception ignored) { }
    }

    void itemMenu(Item it) {
        if (it.folder) {
            dialog().setTitle(it.name).setItems(new String[]{"Rename", "Remove folder from home"}, (d, w) -> {
                if (w == 0) askText("Rename folder", it.name, n -> { it.name = n; saveLayout(); render(); });
                else { items.remove(it); saveLayout(); render(); }
            }).show();
            return;
        }
        App a = appMap.get(it.key);
        if (a == null) return;
        dialog().setTitle(a.label).setItems(new String[]{"Remove from home", "App info", "Uninstall"}, (d, w) -> {
            if (w == 0) { items.remove(it); saveLayout(); render(); }
            else if (w == 1) appInfo(a);
            else uninstall(a);
        }).show();
    }

    void drawerMenu(App a) {
        dialog().setTitle(a.label).setItems(
                new String[]{"Add to home", "Move to app folder", "Hide from apps", "App info", "Uninstall"}, (d, w) -> {
                    if (w == 0) {
                        Item it = new Item();
                        it.key = a.key;
                        placeFirstEmpty(it);
                        saveLayout();
                        render();
                        Toast.makeText(this, "Added to home", Toast.LENGTH_SHORT).show();
                    } else if (w == 1) pickDrawerFolder(a);
                    else if (w == 2) { prefs.edit().putBoolean("h:" + a.key, true).apply(); render(); }
                    else if (w == 3) appInfo(a);
                    else uninstall(a);
                }).show();
    }

    void pickDrawerFolder(App a) {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (App x : apps) { String f = drawerFolderOf(x); if (f != null) names.add(f); }
        List<String> list = new ArrayList<>(names);
        List<String> labels = new ArrayList<>(list);
        labels.add("+ New folder");
        labels.add("No folder");
        dialog().setTitle("Move " + a.label).setItems(labels.toArray(new String[0]), (d, w) -> {
            if (w < list.size()) { prefs.edit().putString("cat:" + a.key, list.get(w)).apply(); render(); }
            else if (w == list.size()) askText("New folder", "", n -> { prefs.edit().putString("cat:" + a.key, n).apply(); render(); });
            else { prefs.edit().putString("cat:" + a.key, "").apply(); render(); }
        }).show();
    }

    void homeFolderAppMenu(Item f, App a) {
        dialog().setTitle(a.label).setItems(new String[]{"Move out of folder", "App info", "Uninstall"}, (d, w) -> {
            if (w == 0) {
                f.apps.remove(a.key);
                Item it = new Item();
                it.key = a.key;
                placeFirstEmpty(it);
                saveLayout();
                render();
            } else if (w == 1) appInfo(a);
            else uninstall(a);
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

    void showSettings() {
        dialog().setTitle("Retro").setItems(
                new String[]{"Phone color", "Hidden apps", "Set default home app", "Android settings"}, (d, w) -> {
                    if (w == 0) pickAccent();
                    else if (w == 1) showHidden();
                    else if (w == 2) {
                        try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
                        catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                    } else startActivity(new Intent(Settings.ACTION_SETTINGS));
                }).show();
    }

    void pickAccent() {
        dialog().setTitle("Phone color").setItems(ACCENT_NAMES, (d, w) -> {
            prefs.edit().putInt("accent", ACCENT_COLORS[w]).apply();
            recreate();
        }).show();
    }

    void showHidden() {
        List<App> h = new ArrayList<>();
        for (App a : apps) if (hidden(a.key)) h.add(a);
        if (h.isEmpty()) { Toast.makeText(this, "No hidden apps", Toast.LENGTH_SHORT).show(); return; }
        String[] names = new String[h.size()];
        for (int i = 0; i < h.size(); i++) names[i] = h.get(i).label;
        dialog().setTitle("Tap to unhide").setItems(names, (d, w) -> {
            prefs.edit().remove("h:" + h.get(w).key).apply();
            render();
        }).show();
    }

    void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && search != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        if (search != null) search.clearFocus();
    }
}
