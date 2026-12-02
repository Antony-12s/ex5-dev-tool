package com.ex5.devtool;

import android.app.Activity;
import android.widget.ImageView;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.app.ActivityManager;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.text.TextWatcher;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Phase 1 ADB Center, laid out like mockup/dev-tool-mockup.html. Built in code: no resource files. */
public class MainActivity extends Activity {
    private static final int BG = Color.parseColor("#131312");
    private static final int PANEL = Color.parseColor("#1b1b19");
    private static final int LINE = Color.parseColor("#2c2c28");
    private static final int TEXT = Color.parseColor("#ecebe5");
    private static final int MUTED = Color.parseColor("#aeaba1");
    private static final int OK = Color.parseColor("#8fbf8a");
    private static final int BAD = Color.parseColor("#e5484d");
    private static final int WARN = Color.parseColor("#d29922");
    private static final int ACCENT = Color.parseColor("#ff7a1a");
    private static final int INSET = Color.parseColor("#0d0d0c");
    private static final int RAISED = Color.parseColor("#24241f");
    private static final int INK3 = Color.parseColor("#77746b");
    private static final int INK4 = Color.parseColor("#4d4b45");
    private static final String PREFS = "devtool";
    private static final String KEY_HISTORY = "history";

    private float density;
    private TextView adbPill;
    private TextView statAdb;
    private TextView statPort;
    private TextView statGmw;
    private TextView statIp;
    private TextView connectAddress;
    private TextView connectCommand;
    private TextView message;
    private TextView historyText;
    private PowerButton adbSwitch;
    private View bandStripe;
    private TextView bandSub;
    private BarView countdownBar;
    private View pinAdb, pinGmw, pinVhal, pinNet;
    private ImageView qrImage;
    private String qrTarget = "";
    private TextView[] timerSegs;
    private String lastLogKey = "";
    private TextView pinButton;
    private SwitchView pinSwitch, verifierSwitch;
    private TextView pinHint, verifierHint;
    private String verifierValue;
    private PinStore pinStore;
    private volatile boolean busy;
    private boolean logExpanded;
    private String currentTarget = "-";

    // pages and live state
    private final TextView[] navs = new TextView[7];
    private View permPage, filesPage, apkPage;
    private View adbPage, remotePage;
    private View statusPage;
    private int currentPage;
    private final Handler ticker = new Handler(Looper.getMainLooper());
    private int tickCount;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateCountdown();
            // every 5 s re-read ADB state: a watchdog revive or a drop elsewhere must show up without a tap
            if (++tickCount % 5 == 0 && !busy) refresh();
            if (tickCount % 10 == 0 && gmwUp) new Thread(() -> MonitorRunner.sample(MainActivity.this)).start();
            if (currentPage == 1) updateStatusPage();
            if (currentPage == 2) updateSignalPage();
            checkShareIdle();
            if (currentPage == 6 || remoteHost != null) paintRemote();
            ticker.postDelayed(this, 1000);
        }
    };
    private VhalStream vhal;
    private final Map<Integer, VhalCodec.Value> vhalValues = new ConcurrentHashMap<>();
    private volatile boolean vhalConnected;
    private String persistValue;
    private boolean gmwUp;
    private long autoOffKickedUntil;
    private TextView statCountdown;
    private SwitchView persistSwitch;
    private SwitchView watchdogSwitch;
    private TextView watchdogHint;
    private TextView persistHint;
    private TextView timerButton;
    private View statusStripe;
    private TextView vhalChip, sGear, sSpeed, sIgnition, sBattery, sTemp, sOdo;
    private TextView sDevice, sAndroid, sUptime, sRam, sStorage, sRoute, sIfaces;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Layout is designed at 1280 dp wide (the mockup); the car is 2560 px at density 160, so scale up.
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        density = dm.density * Math.max(1f, dm.widthPixels / dm.density / 1280f);
        SharedPreferences pinPrefs = getSharedPreferences("devtool_pin", MODE_PRIVATE);
        pinStore = new PinStore(new PinStore.Store() {
            @Override public String get(String key) { return pinPrefs.getString(key, null); }
            @Override public void put(String key, String value) { pinPrefs.edit().putString(key, value).apply(); }
        }, System::currentTimeMillis);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        setContentView(buildScreen());
        WatchdogReceiver.ensureArmed(this);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onStart() {
        super.onStart();
        vhal = new VhalStream(VhalStream.HOST, VhalStream.PORT, new VhalStream.Listener() {
            @Override public void onValue(VhalCodec.Value value) {
                vhalValues.put(value.prop, value);
                signals.update(value, System.currentTimeMillis());
            }
            @Override public void onConnected(boolean connected) {
                if (connected != vhalConnected) History.add(MainActivity.this, connected ? "VHAL :40004 connected" : "VHAL :40004 lost / not found");
                vhalConnected = connected;
            }
        });
        vhal.start();
        if (apvpMode && apvpConfig != null) startApvp();
        ticker.post(tick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (share != null) share.stop("app closed");
        stopRemote(false);
    }

    @Override
    protected void onStop() {
        super.onStop();
        ticker.removeCallbacks(tick);
        if (vhal != null) vhal.stop();
        vhalConnected = false;
        if (apvp != null) { apvp.stop(); apvp = null; }
        apvpConnected = false;
    }

    // ---- UI ----------------------------------------------------------------------------

    private View buildScreen() {
        LinearLayout screen = row();
        screen.setBackgroundColor(BG);

        FrameLayout pages = new FrameLayout(this);
        screen.addView(pages, new LinearLayout.LayoutParams(0, -1, 1f));
        View console = buildConsole();
        pages.addView(console, new FrameLayout.LayoutParams(-1, -1));
        adbPage = console;
        ScrollView statusScroll = new ScrollView(this);
        LinearLayout statusMain = column();
        statusMain.setPadding(dp(20), dp(16), dp(20), dp(16));
        statusScroll.addView(statusMain, new ViewGroup.LayoutParams(-1, -2));
        pages.addView(statusScroll, new FrameLayout.LayoutParams(-1, -1));
        statusScroll.setVisibility(View.GONE);
        statusPage = statusScroll;
        buildStatusPage(statusMain);
        LinearLayout signalMain = column();
        signalMain.setPadding(dp(20), dp(16), dp(20), dp(16));
        pages.addView(signalMain, new FrameLayout.LayoutParams(-1, -1));
        signalMain.setVisibility(View.GONE);
        signalPage = signalMain;
        buildSignalPage(signalMain);
        LinearLayout permMain = column();
        pages.addView(permMain, new FrameLayout.LayoutParams(-1, -1));
        permMain.setVisibility(View.GONE);
        permPage = permMain;
        buildPermPage(permMain);
        LinearLayout filesMain = row();
        pages.addView(filesMain, new FrameLayout.LayoutParams(-1, -1));
        filesMain.setVisibility(View.GONE);
        filesPage = filesMain;
        buildFilesPage(filesMain);
        LinearLayout apkMain = column();
        pages.addView(apkMain, new FrameLayout.LayoutParams(-1, -1));
        apkMain.setVisibility(View.GONE);
        apkPage = apkMain;
        buildApkPage(apkMain);
        LinearLayout remoteMain = column();
        remoteMain.setPadding(dp(24), dp(22), dp(24), dp(22));
        pages.addView(remoteMain, new FrameLayout.LayoutParams(-1, -1));
        remoteMain.setVisibility(View.GONE);
        remotePage = remoteMain;
        buildRemotePage(remoteMain);

        // driver side (right-hand drive): the rail sits on the right
        LinearLayout rail = column();
        rail.setPadding(dp(12), dp(18), dp(12), dp(18));
        LinearLayout brandRow = row();
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        brandRow.setPadding(dp(8), 0, 0, dp(18));
        ImageView brand = new ImageView(this);
        brand.setImageResource(R.mipmap.ic_launcher);
        brandRow.addView(brand, new LinearLayout.LayoutParams(dp(34), dp(34)));
        brandRow.addView(label("  EX5 Dev Tool", 15, TEXT, true));
        rail.addView(brandRow);
        navs[0] = navItem("ADB", true, null);
        navs[1] = navItem("Car status", false, null);
        navs[2] = navItem("Signals", false, null);
        navs[3] = navItem("Permissions", false, null);
        navs[4] = navItem("Files", false, null);
        navs[5] = navItem("Install APK", false, null);
        navs[6] = navItem("Remote", false, null);
        for (int i = 0; i < navs.length; i++) {
            final int page = i;
            navs[i].setOnClickListener(v -> showPage(page));
            rail.addView(navs[i]);
        }
        rail.addView(navItem("Risky actions", false, "Locked"));
        rail.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        TextView foot = label("Offline · sends no data out\nv0.1", 12, INK3, false);
        foot.setPadding(dp(8), 0, 0, 0);
        foot.setLineSpacing(0, 1.4f);
        rail.addView(foot);
        screen.addView(vline(), new LinearLayout.LayoutParams(1, -1));
        screen.addView(rail, new LinearLayout.LayoutParams(dp(212), -1));
        return screen;
    }

    // ---- ADB console page (design/ui/v2/v2-2-console.html) ------------------------------

    private View buildConsole() {
        LinearLayout main = column();
        main.setPadding(dp(24), dp(22), dp(24), dp(22));
        main.addView(buildBand());
        LinearLayout grid = row();
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, 0, 1f);
        gp.topMargin = dp(16);
        main.addView(grid, gp);
        grid.addView(buildTerminal(), new LinearLayout.LayoutParams(0, -1, 1.25f));
        LinearLayout side = column();
        grid.addView(side, withMarginLeft(0, -1, 1f, 16));
        side.addView(buildConnect());
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, 0, 1f);
        sp.topMargin = dp(16);
        side.addView(buildSettings(), sp);
        return main;
    }

    private View buildBand() {
        LinearLayout band = row();
        band.setGravity(Gravity.CENTER_VERTICAL);
        band.setBackground(rounded(PANEL, LINE, 16));
        bandStripe = new View(this);
        GradientDrawable stripe = new GradientDrawable();
        stripe.setColor(LINE);
        stripe.setCornerRadii(new float[] {dp(16), dp(16), 0, 0, 0, 0, dp(16), dp(16)});
        bandStripe.setBackground(stripe);
        band.addView(bandStripe, new LinearLayout.LayoutParams(dp(6), -1));

        LinearLayout left = column();
        left.setPadding(dp(28), dp(22), dp(16), dp(22));
        left.addView(cap("Wireless ADB · port " + WirelessAdb.PORT));
        statAdb = label("…", 56, TEXT, true);
        left.addView(statAdb);
        bandSub = label("", 14, MUTED, false);
        bandSub.setPadding(0, dp(4), 0, 0);
        left.addView(bandSub);
        band.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout timer = column();
        timer.setGravity(Gravity.END);
        timer.addView(cap("Auto-off in"));
        statCountdown = label("—", 44, TEXT, true);
        statCountdown.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        timer.addView(statCountdown);
        countdownBar = new BarView(this);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(220), dp(6));
        bl.topMargin = dp(10);
        timer.addView(countdownBar, bl);
        band.addView(timer, new LinearLayout.LayoutParams(-2, -2));

        adbSwitch = new PowerButton(this);
        adbSwitch.setOnClickListener(v -> toggle());
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(230), dp(84));
        pl.leftMargin = dp(28);
        pl.rightMargin = dp(24);
        band.addView(adbSwitch, pl);
        return band;
    }

    private View buildTerminal() {
        LinearLayout term = column();
        term.setBackground(rounded(INSET, LINE, 16));
        term.setPadding(dp(22), dp(16), dp(22), dp(16));
        LinearLayout hd = row();
        hd.setGravity(Gravity.CENTER_VERTICAL);
        hd.addView(cap("LOG · events"));
        TextView all = button("View all", false);
        all.setOnClickListener(v -> showLogDialog());
        hd.addView(all, marginLeft(16));
        TextView clear = button("Clear", false);
        clear.setOnClickListener(v -> confirm("Clear log?", "Deletes every event this app has recorded.",
                () -> { History.clear(this); lastLogKey = ""; renderHistory(); }));
        hd.addView(clear, marginLeft(8));
        hd.addView(spacer());
        pinAdb = pin(hd, "ADB");
        pinGmw = pin(hd, "GMW");
        pinVhal = pin(hd, "VHAL");
        pinNet = pin(hd, "Net out");
        term.addView(hd);
        historyText = label("", 14, MUTED, false);
        historyText.setTypeface(Typeface.MONOSPACE);
        historyText.setLineSpacing(0, 1.5f);
        historyText.setPadding(0, dp(12), 0, 0);
        term.addView(historyText, new LinearLayout.LayoutParams(-1, 0, 1f));
        renderHistory();
        return term;
    }

    private View buildConnect() {
        LinearLayout c = row();
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setBackground(rounded(PANEL, LINE, 16));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        qrImage = new ImageView(this);
        qrImage.setBackground(rounded(Color.WHITE, Color.WHITE, 8));
        qrImage.setPadding(dp(6), dp(6), dp(6), dp(6));
        qrImage.setOnClickListener(v -> showQr());
        qrImage.setContentDescription("QR for adb connect, tap to enlarge");
        c.addView(qrImage, new LinearLayout.LayoutParams(dp(110), dp(110)));
        LinearLayout t = column();
        t.setPadding(dp(18), 0, 0, 0);
        t.addView(cap("CONNECT FROM PC"));
        connectAddress = label("-", 26, TEXT, true);
        connectAddress.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        t.addView(connectAddress);
        connectCommand = label("adb connect -", 13, INK3, false);
        connectCommand.setTypeface(Typeface.MONOSPACE);
        connectCommand.setPadding(0, dp(4), 0, dp(10));
        t.addView(connectCommand);
        LinearLayout buttons = row();
        TextView copy = button("Copy", false);
        copy.setOnClickListener(v -> copyTarget());
        buttons.addView(copy);
        TextView refresh = button("Refresh", false);
        refresh.setOnClickListener(v -> refresh());
        buttons.addView(refresh, marginLeft(10));
        t.addView(buttons);
        c.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        return c;
    }

    private View buildSettings() {
        LinearLayout s = column();
        s.setBackground(rounded(PANEL, LINE, 16));
        s.setPadding(dp(18), dp(2), dp(18), dp(8));
        View[] rows = {timerSegRow(), persistRow(), watchdogRow(), verifierRow(), pinRow()};
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) s.addView(divider());
            s.addView(rows[i], new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        message = label("", 12, MUTED, false);
        s.addView(message);
        return s;
    }

    private LinearLayout timerSegRow() {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout text = column();
        text.addView(label("Auto-off after (min)", 15, TEXT, false));
        text.addView(label("Counted from when this app turned ADB on", 12, MUTED, false));
        line.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout seg = row();
        seg.setBackground(rounded(INSET, LINE, 12));
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        timerSegs = new TextView[AutoOff.CHOICES.length];
        for (int i = 0; i < timerSegs.length; i++) {
            final int minutes = AutoOff.CHOICES[i];
            TextView t = label(minutes <= 0 ? "Never" : String.valueOf(minutes), 14, MUTED, false);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> {
                AdbSession.setMinutes(this, minutes);
                AdbSession.restartIfRunning(this);
                styleSegs();
                updateCountdown();
            });
            timerSegs[i] = t;
            seg.addView(t, new LinearLayout.LayoutParams(dp(62), dp(42)));
        }
        line.addView(seg);
        styleSegs();
        return line;
    }

    private void styleSegs() {
        int current = AdbSession.minutes(this);
        for (int i = 0; i < timerSegs.length; i++) {
            boolean on = AutoOff.CHOICES[i] == current;
            timerSegs[i].setBackground(on ? rounded(RAISED, Color.parseColor("#3a3a34"), 9) : null);
            timerSegs[i].setTextColor(on ? TEXT : MUTED);
        }
    }

    private View pin(LinearLayout parent, String name) {
        LinearLayout box = row();
        box.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        box.addView(dot, new LinearLayout.LayoutParams(dp(10), dp(10)));
        box.addView(label("  " + name, 13, MUTED, false));
        parent.addView(box, marginLeft(16));
        setPin(dot, 0);
        return dot;
    }

    /** 0 = off (hollow), 1 = ok (filled grey), 2 = live (orange). Words beside each dot carry the meaning too. */
    private void setPin(View dot, int state) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        if (state == 0) g.setStroke(dp(2), INK4);
        else g.setColor(state == 2 ? ACCENT : MUTED);
        dot.setBackground(g);
    }

    private TextView cap(String value) {
        TextView t = label(value, 12, INK3, true);
        t.setLetterSpacing(0.06f);
        return t;
    }

    private GradientDrawable rounded(int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setStroke(1, stroke);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private void showLogDialog() {
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout box = column();
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        box.addView(label("Full log", 18, TEXT, true));
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(rounded(INSET, LINE, 10));
        scroll.setPadding(dp(14), dp(10), dp(14), dp(10));
        TextView text = label("", 14, MUTED, false);
        text.setTypeface(Typeface.MONOSPACE);
        text.setLineSpacing(0, 1.5f);
        String value = History.read(this);
        String[] lines = value.isEmpty() ? new String[0] : value.split("\n");
        text.setText(lines.length == 0 ? "No log yet" : styledLog(lines, lines.length));
        scroll.addView(text);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, dp(520));
        sl.topMargin = dp(12);
        box.addView(scroll, sl);
        TextView close = button("Close", true);
        close.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
        cl.topMargin = dp(14);
        cl.gravity = Gravity.END;
        box.addView(close, cl);
        dialog.setContentView(box, new ViewGroup.LayoutParams(dp(900), -2));
        dialog.getWindow().setBackgroundDrawable(rounded(PANEL, LINE, 14));
        dialog.show();
    }

    /** Timestamp dimmed; result lines tinted by their marker so success/failure reads without parsing words. */
    private CharSequence styledLog(String[] lines, int count) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (int i = 0; i < count; i++) {
            String line = lines[i];
            int start = sb.length();
            sb.append(line);
            int sep = line.indexOf(" · ");
            if (sep > 0) sb.setSpan(new ForegroundColorSpan(INK4), start, start + sep, 0);
            int color = line.contains("✓") || line.contains("success") || line.contains("is now") ? OK
                    : line.contains("✗") || line.contains("failed") ? BAD
                    : line.contains("?") || line.contains("unverified") ? WARN : 0;
            if (color != 0 && sep > 0) sb.setSpan(new ForegroundColorSpan(color), start + sep + 3, sb.length(), 0);
            if (i < count - 1) sb.append('\n');
        }
        return sb;
    }

    // ---- pages, timer, persist ---------------------------------------------------------

    private void showPage(int page) {
        currentPage = page;
        adbPage.setVisibility(page == 0 ? View.VISIBLE : View.GONE);
        statusPage.setVisibility(page == 1 ? View.VISIBLE : View.GONE);
        signalPage.setVisibility(page == 2 ? View.VISIBLE : View.GONE);
        permPage.setVisibility(page == 3 ? View.VISIBLE : View.GONE);
        filesPage.setVisibility(page == 4 ? View.VISIBLE : View.GONE);
        apkPage.setVisibility(page == 5 ? View.VISIBLE : View.GONE);
        remotePage.setVisibility(page == 6 ? View.VISIBLE : View.GONE);
        if (page != 6) { dismissPair(); remoteCodeText.setText(""); remoteIdText.setText(""); } else paintRemote();
        if (page == 4) openFilesPage();
        if (page == 5) scanApks();
        for (int i = 0; i < navs.length; i++) styleNav(navs[i], i == page);
        if (page == 3 && permApps == null) loadPerms();
        if (page == 1) updateStatusPage();
        if (page == 2) updateSignalPage();
    }

    private void styleNav(TextView t, boolean active) {
        t.setTextColor(active ? TEXT : MUTED);
        if (active) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(PANEL);
            bg.setStroke(1, LINE);
            bg.setCornerRadius(dp(12));
            t.setBackground(bg);
        } else {
            t.setBackground(null);
        }
    }

    private void updateCountdown() {
        long deadline = AdbSession.deadline(this);
        long now = System.currentTimeMillis();
        long left = AutoOff.remainingMs(deadline, now);
        if (deadline > 0) {
            statCountdown.setText(left > 0 ? AutoOff.formatRemaining(left) : "Turning off…");
            statCountdown.setTextColor(ACCENT);
            int minutes = AdbSession.minutes(this);
            countdownBar.setFraction(minutes > 0 ? left / (minutes * 60_000f) : 0f);
            // Safety net: if the alarm did not fire (device idle), the visible app asks the receiver itself.
            if (left == 0 && now > autoOffKickedUntil) {
                autoOffKickedUntil = now + 10_000;
                sendBroadcast(new Intent(AdbSession.ACTION).setClass(this, AutoOffReceiver.class));
            }
        } else {
            statCountdown.setText(AdbSession.minutes(this) > 0 ? "—" : "No auto-off");
            statCountdown.setTextColor(MUTED);
            countdownBar.setFraction(0f);
        }
        setPin(pinVhal, vhalConnected ? 1 : 0);
        setPin(pinNet, 0); // the app never connects out (Tailcat is not built)
        if (historyText != null) renderHistory();
    }

    private LinearLayout persistRow() {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(10), 0, 0);
        LinearLayout text = column();
        text.addView(label("Stay on after reboot", 15, TEXT, false));
        persistHint = label("persist.adb.tcp.port = …", 12, MUTED, false);
        text.addView(persistHint);
        line.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        persistSwitch = new SwitchView(this);
        persistSwitch.setOnClickListener(v -> onPersistClick());
        line.addView(persistSwitch, new LinearLayout.LayoutParams(dp(58), dp(30)));
        return line;
    }

    private void updatePersistRow() {
        boolean known = persistValue != null;
        persistSwitch.setChecked(known && WirelessAdb.isEnabledFromPortProp(persistValue));
        persistSwitch.setEnabled(known && gmwUp && !busy);
        persistHint.setText("persist.adb.tcp.port = "
                + (!known ? "cannot read" : persistValue.isEmpty() ? "(empty)" : persistValue));
    }

    private void onPersistClick() {
        if (busy) return;
        final boolean wantOn = !persistSwitch.isChecked();
        String body = "Sets persist.adb.tcp.port to " + (wantOn ? WirelessAdb.PORT : -1)
                + " (was: " + (persistValue == null || persistValue.isEmpty() ? "empty" : persistValue) + ")\n"
                + "Takes effect at the next reboot" + (wantOn ? " · wireless ADB will turn on every time the car starts" : "");
        confirm(wantOn ? "Keep ADB on after reboot?" : "Stop ADB staying on after reboot?", body, () -> {
            if (wantOn) requirePin(() -> applyPersist(true)); else applyPersist(false);
        });
    }

    /** Same PIN rules as turning ADB on: create one the first time, refuse during a lockout. */
    private void requirePin(Runnable then) {
        switch (pinStore.gate()) {
            case CREATE_PIN: createPin(then); return;
            case WARN_ONLY: confirm("No PIN in use · continue?", noPinWarning(), then); return;
            default:
                if (lockedMessage()) return;
                promptPin("Enter PIN to continue", "", pin -> {
                    if (pinStore.verify(pin)) then.run();
                    else if (!lockedMessage()) say("Wrong PIN", BAD);
                });
        }
    }

    private void applyPersist(final boolean wantOn) {
        busy = true;
        persistSwitch.setEnabled(false);
        say("Setting stay-on-after-reboot…", MUTED);
        new Thread(() -> {
            boolean accepted = false;
            String error = null;
            try {
                accepted = GmwClient.send(wantOn ? WirelessAdb.persistEnableCommand() : WirelessAdb.persistDisableCommand());
            } catch (Exception e) {
                error = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            String readBack = null;
            boolean verified = false;
            for (int i = 0; accepted && i < 10 && !verified; i++) {
                sleep(300);
                readBack = getProp("persist.adb.tcp.port");
                verified = readBack != null && WirelessAdb.isEnabledFromPortProp(readBack) == wantOn;
            }
            final boolean ok = verified, sent = accepted;
            final String detail = error, value = readBack;
            runOnUiThread(() -> {
                busy = false;
                String action = wantOn ? "on" : "off";
                if (ok) {
                    say(action + " · stay-on-after-reboot updated (verified: " + value + ")", OK);
                    addHistory("Stay on after reboot: " + action + " · persist.adb.tcp.port=" + value);
                } else if (sent) {
                    say("Command sent but could not verify (read: " + value + ")", WARN);
                    addHistory("Stay on after reboot: " + action + " · sent but unverified");
                } else {
                    say("Could not send command: " + detail, BAD);
                    addHistory("Stay on after reboot: " + action + " · failed (" + detail + ")");
                }
                refresh();
            });
        }).start();
    }

    private void confirm(String title, String body, Runnable onYes) {
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout box = column();
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        box.addView(label(title, 18, TEXT, true));
        TextView text = label(body, 14, MUTED, false);
        text.setPadding(0, dp(10), 0, 0);
        box.addView(text);
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END);
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dialog.dismiss());
        TextView yes = button("Confirm", true);
        yes.setOnClickListener(v -> { dialog.dismiss(); onYes.run(); });
        buttons.addView(cancel);
        buttons.addView(yes, marginLeft(10));
        LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(-1, -2);
        buttonsParams.topMargin = dp(16);
        box.addView(buttons, buttonsParams);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PANEL);
        bg.setStroke(1, LINE);
        bg.setCornerRadius(dp(14));
        dialog.setContentView(box, new ViewGroup.LayoutParams(dp(560), -2));
        dialog.getWindow().setBackgroundDrawable(bg);
        dialog.show();
    }

    /** Interface of the active network via ConnectivityManager (apps cannot read /proc/net/route on Android 10+). */
    private String activeInterface() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.LinkProperties props = cm.getLinkProperties(cm.getActiveNetwork());
            return props == null ? null : props.getInterfaceName();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Reads a system property with `getprop`; null when the app is not allowed to run it or it fails. */
    private static String getProp(String key) {
        try {
            Process process = new ProcessBuilder("getprop", key).redirectErrorStream(true).start();
            String line;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                line = reader.readLine();
            }
            process.waitFor();
            return line == null ? "" : line.trim();
        } catch (Exception e) {
            return null;
        }
    }

    // ---- Signal Explorer page ----------------------------------------------------------

    private View signalPage;
    private final SignalStore signals = new SignalStore();
    private final SignalStore apvpSignals = new SignalStore();
    private volatile ApvpConfig apvpConfig;
    private ApvpStream apvp;
    private volatile boolean apvpConnected;
    private volatile String apvpError;
    private boolean apvpMode, apvpLoading;
    private TextView srcVhal, srcApvp;
    private VhalNames vhalNames = VhalNames.parse(null);
    private final Set<Long> pinnedKeys = new HashSet<>();
    private EditText signalSearch;
    private TextView signalInfo, signalMessage, snapButton, clearSnapButton, changedButton;
    private boolean onlyChanged;
    private List<SignalStore.Row> signalRows = new ArrayList<>();
    private BaseAdapter signalAdapter;

    private void buildSignalPage(LinearLayout main) {
        loadNames();
        loadPins();
        main.setPadding(dp(24), dp(22), dp(24), dp(22));
        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER_VERTICAL);
        signalSearch = new EditText(this);
        signalSearch.setHint("Search name / hex / value");
        signalSearch.setHintTextColor(INK3);
        signalSearch.setTextColor(TEXT);
        signalSearch.setSingleLine(true);
        signalSearch.setBackground(rounded(INSET, LINE, 12));
        signalSearch.setPadding(dp(16), dp(10), dp(16), dp(10));
        signalSearch.setMinHeight(dp(48));
        signalSearch.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 16 * density);
        signalSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { updateSignalPage(); }
        });
        LinearLayout src = row();
        src.setBackground(rounded(INSET, LINE, 12));
        src.setPadding(dp(4), dp(4), dp(4), dp(4));
        srcVhal = label("VHAL", 15, TEXT, true);
        srcApvp = label("APVP", 15, MUTED, true);
        for (TextView t : new TextView[] {srcVhal, srcApvp}) {
            t.setGravity(Gravity.CENTER);
            src.addView(t, new LinearLayout.LayoutParams(dp(84), dp(42)));
        }
        srcVhal.setOnClickListener(v -> setSource(false));
        srcApvp.setOnClickListener(v -> setSource(true));
        controls.addView(src);
        controls.addView(signalSearch, withMarginLeft(0, -2, 1f, 12));
        snapButton = button("Take snapshot", false);
        snapButton.setOnClickListener(v -> { store().takeSnapshot(System.currentTimeMillis()); updateSignalPage(); });
        controls.addView(snapButton, marginLeft(10));
        clearSnapButton = button("Clear snapshot", false);
        clearSnapButton.setOnClickListener(v -> { store().clearSnapshot(); updateSignalPage(); });
        controls.addView(clearSnapButton, marginLeft(10));
        changedButton = button("Changed only: off", false);
        changedButton.setOnClickListener(v -> { onlyChanged = !onlyChanged; updateSignalPage(); });
        controls.addView(changedButton, marginLeft(10));
        TextView export = button("Export CSV", true);
        export.setOnClickListener(v -> exportCsv());
        controls.addView(export, marginLeft(10));
        main.addView(controls);

        signalInfo = label("", 13, INK3, false);
        signalInfo.setPadding(dp(2), dp(12), 0, dp(6));
        main.addView(signalInfo);
        signalMessage = label("", 13, MUTED, false);
        main.addView(signalMessage);

        LinearLayout listCard = column();
        listCard.setBackground(rounded(INSET, LINE, 16));
        listCard.setPadding(dp(6), dp(6), dp(6), dp(6));
        ListView list = new ListView(this);
        list.setDividerHeight(1);
        list.setDivider(new android.graphics.drawable.ColorDrawable(LINE));
        signalAdapter = new BaseAdapter() {
            @Override public int getCount() { return signalRows.size(); }
            @Override public Object getItem(int position) { return signalRows.get(position); }
            @Override public long getItemId(int position) { return signalRows.get(position).key; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout line = convertView instanceof LinearLayout ? (LinearLayout) convertView : makeSignalRow();
                bindSignalRow(line, signalRows.get(position));
                return line;
            }
        };
        list.setAdapter(signalAdapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            long key = signalRows.get(position).key;
            if (!pinnedKeys.remove(key)) pinnedKeys.add(key);
            savePins();
            updateSignalPage();
        });
        listCard.addView(list, new LinearLayout.LayoutParams(-1, -1));
        setSourceStyleOnly();
        LinearLayout.LayoutParams lcp = new LinearLayout.LayoutParams(-1, 0, 1f);
        lcp.topMargin = dp(6);
        main.addView(listCard, lcp);
        updateSignalPage();
    }

    private LinearLayout makeSignalRow() {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(12), dp(10), dp(12), dp(10));
        line.setMinimumHeight(dp(64));
        TextView star = label("☆", 24, MUTED, false);
        star.setGravity(Gravity.CENTER);
        line.addView(star, new LinearLayout.LayoutParams(dp(44), -2));
        LinearLayout names = column();
        names.addView(label("", 15, TEXT, true));
        TextView sub = label("", 12, INK3, false);
        sub.setTypeface(Typeface.MONOSPACE);
        names.addView(sub);
        line.addView(names, new LinearLayout.LayoutParams(0, -2, 3f));
        TextView area = label("", 12, INK3, false);
        area.setTypeface(Typeface.MONOSPACE);
        line.addView(area, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView val = label("", 16, TEXT, true);
        val.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        line.addView(val, new LinearLayout.LayoutParams(0, -2, 3f));
        line.addView(label("", 12, INK3, false), new LinearLayout.LayoutParams(0, -2, 2f));
        return line;
    }

    private void bindSignalRow(LinearLayout line, SignalStore.Row row) {
        long now = System.currentTimeMillis();
        TextView star = (TextView) line.getChildAt(0);
        star.setText(row.pinned ? "★" : "☆");
        star.setTextColor(row.pinned ? ACCENT : INK4);
        LinearLayout names = (LinearLayout) line.getChildAt(1);
        ((TextView) names.getChildAt(0)).setText(row.name.isEmpty() ? "(no standard name)" : row.name);
        ApvpConfig.Signal apvpSig = apvpMode && apvpConfig != null ? apvpConfig.byId(row.prop) : null;
        ((TextView) names.getChildAt(1)).setText(apvpSig != null ? row.prop + " · " + apvpSig.module + " · " + apvpSig.typeName()
                : VhalNames.hex(row.prop) + " · " + VhalNames.dataTypeName(row.prop));
        ((TextView) line.getChildAt(2)).setText(row.area == 0 ? "—" : "area 0x" + Integer.toHexString(row.area));
        TextView value = (TextView) line.getChildAt(3);
        value.setText(row.display);
        boolean fresh = row.changedAtMs > 0 && now - row.changedAtMs < 5000;
        value.setTextColor(row.status != 0 ? MUTED : fresh || row.changedSnapshot ? ACCENT : TEXT);
        TextView extra = (TextView) line.getChildAt(4);
        if (row.changedSnapshot) extra.setText("was: " + (row.snapshot == null ? "(none)" : row.snapshot));
        else extra.setText(row.changedAtMs > 0 ? "changed " + SysFormat.ago(now - row.changedAtMs) : "");
    }

    private void setSourceStyleOnly() {
        srcVhal.setBackground(rounded(RAISED, Color.parseColor("#3a3a34"), 9));
    }

    // ---- Files page: car storage browser + Wi-Fi share ----------------------------------------

    private final Map<String, File> fileRoots = new java.util.LinkedHashMap<>();
    private final Map<String, String> rootLabels = new java.util.LinkedHashMap<>();
    private String fileRootId = "internal";
    private File fileDir;
    private List<File> fileItems = new ArrayList<>();
    private BaseAdapter fileAdapter;
    private LinearLayout rootChips, accessCard;
    private TextView filePath, fileMessage, shareStatus, shareUrl, shareButton, shareLog;
    private ImageView shareQr;
    private volatile WebShare share;
    private static final long SHARE_IDLE_MS = 15 * 60_000;

    private int myUser() { return PermCommand.userOf(android.os.Process.myUid()); }

    private boolean hasAllFiles() { return Environment.isExternalStorageManager(); }

    private File inboxDir() { return new File(Environment.getExternalStorageDirectory(), "Download/DevTool"); }

    /** Car storage of this user, every mounted removable volume (USB), and the share inbox. */
    private void computeRoots() {
        fileRoots.clear();
        rootLabels.clear();
        fileRoots.put("internal", Environment.getExternalStorageDirectory());
        rootLabels.put("internal", "Car storage");
        try {
            StorageManager sm = getSystemService(StorageManager.class);
            int n = 1;
            for (StorageVolume v : sm.getStorageVolumes()) {
                File dir = v.getDirectory();
                if (!v.isRemovable() || dir == null || !Environment.MEDIA_MOUNTED.equals(v.getState())) continue;
                String id = "usb" + n++;
                fileRoots.put(id, dir);
                rootLabels.put(id, "USB · " + v.getDescription(this));
            }
        } catch (Exception ignored) { }
        fileRoots.put("inbox", inboxDir());
        rootLabels.put("inbox", "Received");
    }

    private void buildFilesPage(LinearLayout main) {
        main.setPadding(dp(24), dp(22), dp(24), dp(22));
        LinearLayout left = column();
        main.addView(left, new LinearLayout.LayoutParams(0, -1, 1.6f));
        accessCard = column();
        accessCard.setBackground(rounded(PANEL, ACCENT, 14));
        accessCard.setPadding(dp(18), dp(14), dp(18), dp(14));
        accessCard.addView(label("The app cannot access all files yet", 15, TEXT, true));
        accessCard.addView(label("Needed to browse/copy car and USB files and to share them over Wi-Fi", 12, MUTED, false));
        LinearLayout ab = row();
        ab.setPadding(0, dp(10), 0, 0);
        TextView viaGmw = button("Grant via GMW", true);
        viaGmw.setOnClickListener(v -> grantAllFiles());
        ab.addView(viaGmw);
        TextView viaSettings = button("Open settings", false);
        viaSettings.setOnClickListener(v -> {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        android.net.Uri.parse("package:" + getPackageName())));
            } catch (Exception e) { fileSay("This car has no such settings page, use GMW", WARN); }
        });
        ab.addView(viaSettings, marginLeft(10));
        accessCard.addView(ab);
        LinearLayout.LayoutParams acp = new LinearLayout.LayoutParams(-1, -2);
        acp.bottomMargin = dp(12);
        left.addView(accessCard, acp);

        {
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            rootChips = row();
            hs.addView(rootChips);
            left.addView(hs);
        }
        LinearLayout nav = row();
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setPadding(0, dp(10), 0, dp(6));
        TextView upBtn = button("↑ Up", false);
        upBtn.setOnClickListener(v -> {
            File root = fileRoots.get(fileRootId);
            if (fileDir != null && root != null && !fileDir.equals(root) && FileOps.isInside(root, fileDir.getParentFile())) openDir(fileDir.getParentFile());
        });
        nav.addView(upBtn);
        filePath = label("", 13, INK3, false);
        filePath.setTypeface(Typeface.MONOSPACE);
        filePath.setPadding(dp(14), 0, 0, 0);
        filePath.setSingleLine(true);
        filePath.setEllipsize(android.text.TextUtils.TruncateAt.START);
        nav.addView(filePath, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView refreshBtn = button("Refresh", false);
        refreshBtn.setOnClickListener(v -> openFilesPage());
        nav.addView(refreshBtn, marginLeft(10));
        left.addView(nav);
        fileMessage = label("", 13, MUTED, false);
        left.addView(fileMessage);

        LinearLayout listCard = column();
        listCard.setBackground(rounded(INSET, LINE, 16));
        listCard.setPadding(dp(6), dp(6), dp(6), dp(6));
        ListView list = new ListView(this);
        list.setDividerHeight(1);
        list.setDivider(new android.graphics.drawable.ColorDrawable(LINE));
        fileAdapter = new BaseAdapter() {
            @Override public int getCount() { return fileItems.size(); }
            @Override public Object getItem(int position) { return fileItems.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout line = convertView instanceof LinearLayout ? (LinearLayout) convertView : makeFileRow();
                File f = fileItems.get(position);
                ((TextView) line.getChildAt(0)).setText(f.isDirectory() ? "📁" : FileOps.isApk(f) ? "📦" : "📄");
                ((TextView) line.getChildAt(1)).setText(f.getName());
                ((TextView) line.getChildAt(2)).setText(f.isDirectory() ? "" : FileOps.size(f.length()));
                ((TextView) line.getChildAt(3)).setText(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(f.lastModified())));
                return line;
            }
        };
        list.setAdapter(fileAdapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            File f = fileItems.get(position);
            if (f.isDirectory()) openDir(f); else showFileActions(f);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> { showFileActions(fileItems.get(position)); return true; });
        listCard.addView(list, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams lcp = new LinearLayout.LayoutParams(-1, 0, 1f);
        lcp.topMargin = dp(6);
        left.addView(listCard, lcp);

        // right: Wi-Fi share
        LinearLayout right = column();
        right.setBackground(rounded(PANEL, LINE, 16));
        right.setPadding(dp(20), dp(16), dp(20), dp(18));
        right.addView(cap("SHARE OVER WI-FI"));
        shareStatus = label("", 22, TEXT, true);
        shareStatus.setPadding(0, dp(6), 0, 0);
        right.addView(shareStatus);
        TextView hint = label("Then scan the QR from a phone/PC on the same Wi-Fi · uploads go to \"Received\" · stops after 15 min idle", 12, MUTED, false);
        hint.setPadding(0, dp(4), 0, dp(12));
        right.addView(hint);
        shareQr = new ImageView(this);
        shareQr.setBackground(rounded(Color.WHITE, Color.WHITE, 10));
        shareQr.setPadding(dp(8), dp(8), dp(8), dp(8));
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(dp(220), dp(220));
        qp.gravity = Gravity.CENTER_HORIZONTAL;
        right.addView(shareQr, qp);
        shareUrl = label("", 14, TEXT, true);
        shareUrl.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        shareUrl.setGravity(Gravity.CENTER);
        shareUrl.setPadding(0, dp(10), 0, dp(10));
        right.addView(shareUrl);
        shareButton = button("", true);
        shareButton.setOnClickListener(v -> toggleShare());
        right.addView(shareButton, new LinearLayout.LayoutParams(-1, dp(56)));
        shareLog = label("", 12, INK3, false);
        shareLog.setTypeface(Typeface.MONOSPACE);
        shareLog.setPadding(0, dp(12), 0, 0);
        right.addView(shareLog, new LinearLayout.LayoutParams(-1, 0, 1f));
        main.addView(right, withMarginLeft(0, -1, 1f, 16));
        paintShare();
    }

    private LinearLayout makeFileRow() {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(12), dp(8), dp(12), dp(8));
        line.setMinimumHeight(dp(58));
        line.addView(label("", 20, TEXT, false), new LinearLayout.LayoutParams(dp(40), -2));
        TextView name = label("", 15, TEXT, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        line.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView size = label("", 13, MUTED, false);
        size.setTypeface(Typeface.MONOSPACE);
        size.setGravity(Gravity.END);
        line.addView(size, new LinearLayout.LayoutParams(dp(110), -2));
        TextView date = label("", 12, INK3, false);
        date.setTypeface(Typeface.MONOSPACE);
        date.setGravity(Gravity.END);
        line.addView(date, new LinearLayout.LayoutParams(dp(170), -2));
        return line;
    }

    private void openFilesPage() {
        computeRoots();
        accessCard.setVisibility(hasAllFiles() ? View.GONE : View.VISIBLE);
        if (!fileRoots.containsKey(fileRootId)) fileRootId = "internal";
        rootChips.removeAllViews();
        for (Map.Entry<String, String> e : rootLabels.entrySet()) {
            final String id = e.getKey();
            TextView chip = button(e.getValue(), false);
            if (id.equals(fileRootId)) chip.setBackground(rounded(RAISED, ACCENT, 12));
            chip.setOnClickListener(v -> { fileRootId = id; openFilesPage(); });
            rootChips.addView(chip, rootChips.getChildCount() == 0 ? new LinearLayout.LayoutParams(-2, -2) : marginLeft(10));
        }
        File root = fileRoots.get(fileRootId);
        if (fileRootId.equals("inbox") && !root.isDirectory()) root.mkdirs();
        openDir(fileDir != null && FileOps.isInside(root, fileDir) && fileDir.isDirectory() ? fileDir : root);
    }

    private void openDir(File dir) {
        fileDir = dir;
        File root = fileRoots.get(fileRootId);
        String rel;
        try { rel = FileOps.relative(root, dir); } catch (java.io.IOException e) { rel = dir.getPath(); }
        filePath.setText(rootLabels.get(fileRootId) + " /" + rel);
        fileItems = FileOps.list(dir);
        fileAdapter.notifyDataSetChanged();
        if (fileItems.isEmpty()) fileSay(dir.canRead() ? "Empty folder"
                : "Cannot read this folder (no permission)", MUTED);
        else fileSay(fileItems.size() + " items", INK3);
    }

    private void fileSay(String value, int color) {
        fileMessage.setText(value);
        fileMessage.setTextColor(color);
    }

    private void showFileActions(File f) {
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout box = column();
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        box.addView(label(f.getName(), 18, TEXT, true));
        TextView info = label((f.isDirectory() ? "Folder" : FileOps.size(f.length())) + " · "
                + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(f.lastModified())) + "\n" + f.getPath(), 13, INK3, false);
        info.setTypeface(Typeface.MONOSPACE);
        box.addView(info);
        LinearLayout actions = column();
        actions.setPadding(0, dp(14), 0, 0);
        if (FileOps.isApk(f)) actions.addView(actionButton("Install this APK", true, () -> { dialog.dismiss(); installApk(f); }));
        for (Map.Entry<String, File> e : fileRoots.entrySet()) {
            File dest = e.getKey().equals("internal") ? new File(e.getValue(), "Download") : e.getValue();
            if (dest.equals(f.getParentFile())) continue;
            final String label = rootLabels.get(e.getKey());
            actions.addView(actionButton("Copy to " + label + (e.getKey().equals("internal") ? " /Download" : ""), false,
                    () -> { dialog.dismiss(); copyFile(f, dest, label); }));
        }
        actions.addView(actionButton("Delete", false, () -> {
            dialog.dismiss();
            confirm("Delete?", f.getPath() + (f.isDirectory() ? "\n\nDeletes the folder and everything in it. Cannot be undone."
                    : "\n\nCannot be undone."), () -> {
                boolean ok = FileOps.deleteTree(f);
                addHistory((ok ? "✓ " : "✗ ") + "delete " + f.getPath());
                fileSay(ok ? "Deleted" : "Could not delete everything", ok ? OK : BAD);
                openDir(fileDir);
            });
        }));
        actions.addView(actionButton("Close", false, dialog::dismiss));
        box.addView(actions);
        dialog.setContentView(box, new ViewGroup.LayoutParams(dp(620), -2));
        dialog.getWindow().setBackgroundDrawable(rounded(PANEL, LINE, 14));
        dialog.show();
    }

    private View actionButton(String text, boolean primary, Runnable onClick) {
        TextView b = button(text, primary);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setOnClickListener(v -> onClick.run());
        LinearLayout wrap = column();
        wrap.setPadding(0, 0, 0, dp(8));
        wrap.addView(b, new LinearLayout.LayoutParams(-1, dp(54)));
        return wrap;
    }

    private void copyFile(File src, File destDir, String destLabel) {
        fileSay("Copying " + src.getName() + "…", MUTED);
        new Thread(() -> {
            String result;
            boolean ok;
            try {
                if (!destDir.isDirectory() && !destDir.mkdirs()) throw new java.io.IOException("Cannot create folder: " + destDir);
                File dest = FileOps.copyInto(src, destDir);
                result = "Copied → " + destLabel + " · " + dest.getName();
                ok = true;
            } catch (Exception e) {
                result = "Copy failed: " + e.getMessage();
                ok = false;
            }
            final String text = result;
            final boolean success = ok;
            runOnUiThread(() -> { fileSay(text, success ? OK : BAD); addHistory((success ? "✓ " : "✗ ") + text); openDir(fileDir); });
        }).start();
    }

    /** MANAGE_EXTERNAL_STORAGE for this app only, set with appops through GMW and read back. */
    private void grantAllFiles() {
        if (!gmwUp) { fileSay("GMW not ready", BAD); return; }
        final String cmd = "appops set --user " + myUser() + " " + getPackageName() + " MANAGE_EXTERNAL_STORAGE allow";
        confirm("Allow all-files access?",
                "Lets EX5 Dev Tool read/write every file in this user's car storage and USB.\n\n" + cmd, () -> {
            new Thread(() -> {
                boolean sent = false;
                try { sent = GmwClient.send(cmd); } catch (Exception ignored) { }
                boolean ok = false;
                for (int i = 0; sent && i < 12 && !ok; i++) { sleep(250); ok = hasAllFiles(); }
                final boolean granted = ok;
                runOnUiThread(() -> {
                    addHistory((granted ? "✓ " : "✗ ") + "all-files access");
                    fileSay(granted ? "Access granted" : "Not granted, try the settings page", granted ? OK : BAD);
                    openFilesPage();
                });
            }).start();
        });
    }

    // ---- Remote (tailcat tunnel + car-screen code gate) -------------------------------------

    private static final long REMOTE_MS = 30 * 60 * 1000L;
    private static final long PAIR_MS = 60 * 1000L;
    private RemoteHost remoteHost;
    private RemoteCode remoteCode;
    private long remoteEnd;
    private TextView remoteStatus, remoteIdText, remoteCodeText, remoteLeft, remoteMsg, remoteStart, remotePair;
    private View remoteDot;
    private RingView remoteRing;
    private SwitchView permShell, permFiles, permInstall;
    private Dialog pairDialog;
    private final Runnable pairClose = this::dismissPair;

    private LinearLayout permRow(String title, String hint, SwitchView sw, String key, boolean risky) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(18), 0, dp(18));
        LinearLayout text = column();
        text.addView(label(title, 17, TEXT, true));
        TextView d = label(hint, 13, MUTED, false);
        d.setPadding(0, dp(4), 0, 0);
        text.addView(d);
        line.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        sw.accent = true;
        sw.setChecked(remotePerms().getBoolean(key, key.equals("shell")));
        sw.setOnClickListener(v -> {
            final boolean want = !sw.isChecked();
            if (want && risky) {
                confirm("Allow " + title + " for remote sessions?", hint + "\nApplies to the next connection.",
                        () -> requirePin(() -> setRemotePerm(sw, key, true)));
            } else setRemotePerm(sw, key, want);
        });
        line.addView(sw, new LinearLayout.LayoutParams(dp(46), dp(26)));
        return line;
    }

    private android.content.SharedPreferences remotePerms() {
        return getSharedPreferences("remote", MODE_PRIVATE);
    }

    private void setRemotePerm(SwitchView sw, String key, boolean on) {
        remotePerms().edit().putBoolean(key, on).apply();
        sw.setChecked(on);
    }

    private RemoteFilter.Permissions currentPerms() {
        android.content.SharedPreferences sp = remotePerms();
        return new RemoteFilter.Permissions(sp.getBoolean("shell", true), sp.getBoolean("files", false), sp.getBoolean("install", false));
    }

    private static final String REMOTE_HINT = "A new code appears after expiry or first use";

    private void buildRemotePage(LinearLayout main) {
        LinearLayout cols = row();
        LinearLayout c = card("Remote access");
        c.removeViewAt(0);
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(cap("REMOTE ACCESS"), new LinearLayout.LayoutParams(0, -2, 1f));
        remoteDot = new View(this);
        remoteDot.setBackground(rounded(ACCENT, ACCENT, 5));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(9), dp(9));
        dl.rightMargin = dp(8);
        head.addView(remoteDot, dl);
        remoteStatus = label("Off", 13, MUTED, false);
        head.addView(remoteStatus);
        c.addView(head);
        FrameLayout ringBox = new FrameLayout(this);
        remoteRing = new RingView(this);
        ringBox.addView(remoteRing, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout inner = column();
        inner.setGravity(Gravity.CENTER);
        inner.addView(cap("CODE · 45 S"));
        remoteCodeText = label("", 38, TEXT, true);
        remoteCodeText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        remoteCodeText.setLetterSpacing(0.04f);
        remoteCodeText.setPadding(0, dp(6), 0, 0);
        inner.addView(remoteCodeText);
        remoteLeft = label("", 13, MUTED, false);
        remoteLeft.setPadding(0, dp(6), 0, 0);
        inner.addView(remoteLeft);
        for (int i = 0; i < inner.getChildCount(); i++) {
            if (inner.getChildAt(i) instanceof TextView) ((TextView) inner.getChildAt(i)).setGravity(Gravity.CENTER);
        }
        ringBox.addView(inner, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(dp(250), dp(250));
        rl.gravity = Gravity.CENTER_HORIZONTAL;
        rl.topMargin = dp(14);
        c.addView(ringBox, rl);
        remoteIdText = label("", 20, MUTED, false);
        remoteIdText.setTypeface(Typeface.MONOSPACE);
        remoteIdText.setGravity(Gravity.CENTER);
        remoteIdText.setPadding(0, dp(16), 0, 0);
        c.addView(remoteIdText, new LinearLayout.LayoutParams(-1, -2));
        remoteMsg = label(REMOTE_HINT, 12, MUTED, false);
        remoteMsg.setGravity(Gravity.CENTER);
        remoteMsg.setPadding(0, dp(6), 0, 0);
        c.addView(remoteMsg, new LinearLayout.LayoutParams(-1, -2));
        c.addView(spacer(), new LinearLayout.LayoutParams(0, 0, 1f));
        LinearLayout buttons = row();
        remoteStart = button("Start", true);
        remoteStart.setOnClickListener(v -> {
            if (remoteHost != null) stopRemote(true); else requirePin(this::startRemote);
        });
        buttons.addView(remoteStart, new LinearLayout.LayoutParams(0, -2, 1f));
        remotePair = button("Pair PC", false);
        remotePair.setOnClickListener(v -> {
            if (remoteHost == null) { remoteMsg.setText("Start remote access first"); return; }
            requirePin(this::showPairQr);
        });
        buttons.addView(remotePair, withMarginLeft(0, -2, 1f, 12));
        c.addView(buttons);
        cols.addView(c, new LinearLayout.LayoutParams(0, -1, 1.2f));

        LinearLayout p = card("Session permissions");
        permShell = new SwitchView(this);
        permFiles = new SwitchView(this);
        permInstall = new SwitchView(this);
        p.addView(permRow("Shell", "adb shell · root on this car", permShell, "shell", false));
        p.addView(divider());
        p.addView(permRow("Files", "adb push / pull (sync)", permFiles, "files", true));
        p.addView(divider());
        p.addView(permRow("Install APK", "adb install · also needs Files", permInstall, "install", true));
        TextView note = label("Changes apply to the next connection. Turning Files or Install on asks for the PIN.", 12, MUTED, false);
        note.setPadding(0, dp(12), 0, 0);
        p.addView(note);
        cols.addView(p, withMarginLeft(0, -1, 1f, 16));
        main.addView(cols, new LinearLayout.LayoutParams(-1, 0, 1f));
    }

    private void startRemote() {
        if (remoteHost != null || busy) return;
        busy = true;
        remoteMsg.setText("Starting...");
        new Thread(() -> {
            String err = null;
            RemoteHost h = new RemoteHost(getApplicationInfo().nativeLibraryDir + "/libtailcat.so", getFilesDir());
            RemoteCode rc = new RemoteCode();
            if (!RemoteHost.adbUp()) err = "Turn car ADB on first";
            else try { h.start(rc, this::currentPerms); } catch (Exception e) { err = "Remote failed: " + e.getMessage(); }
            final String fe = err;
            runOnUiThread(() -> {
                busy = false;
                if (fe != null) { remoteMsg.setText(fe); return; }
                remoteHost = h;
                remoteCode = rc;
                remoteEnd = System.currentTimeMillis() + REMOTE_MS;
                remoteMsg.setText(REMOTE_HINT);
                addHistory("Remote on");
                paintRemote();
            });
        }).start();
    }

    private void stopRemote(boolean log) {
        RemoteHost h = remoteHost;
        if (h == null) return;
        remoteHost = null;
        remoteCode = null;
        dismissPair();
        new Thread(h::stop).start();
        if (log) { addHistory("Remote off"); remoteMsg.setText(REMOTE_HINT); paintRemote(); }
    }

    private void paintRemote() {
        if (remoteStatus == null) return;
        RemoteHost h = remoteHost;
        if (h != null && System.currentTimeMillis() >= remoteEnd) { stopRemote(true); h = null; }
        if (h == null || h.address() == null || remoteCode == null) {
            remoteStatus.setText("Off");
            remoteDot.setVisibility(View.GONE);
            remoteIdText.setText("");
            remoteCodeText.setText("");
            remoteLeft.setText("");
            remoteRing.setRemaining(0);
            remoteStart.setText("Start");
            return;
        }
        long now = System.currentTimeMillis();
        long min = Math.max(1, (remoteEnd - now + 59999) / 60000);
        remoteStatus.setText("On \u00b7 " + min + " min");
        remoteDot.setVisibility(View.VISIBLE);
        remoteStart.setText("Stop");
        if (currentPage != 6) return;
        remoteIdText.setText("ID " + RemoteIdentity.deviceId(h.address()));
        String code = remoteCode.current(now);
        remoteCodeText.setText(code.substring(0, 3) + " " + code.substring(3));
        long left = remoteCode.expiresInMs(now);
        remoteLeft.setText(((left + 999) / 1000) + " s left");
        remoteRing.setRemaining(left);
    }

    private void dismissPair() {
        ticker.removeCallbacks(pairClose);
        Dialog d = pairDialog;
        pairDialog = null;
        if (d != null) d.dismiss();
    }

    /** One-time pairing: the tailcat address is shown only as a QR code, for 60 seconds. */
    private void showPairQr() {
        RemoteHost h = remoteHost;
        if (h == null || h.address() == null) return;
        final Bitmap bitmap;
        try { bitmap = qrBitmap(h.address(), 720); } catch (WriterException e) { remoteMsg.setText("QR failed"); return; }
        dismissPair();
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        box.addView(label("Scan with the PC pairing tool", 18, TEXT, true));
        box.addView(label("Closes by itself after 60 seconds", 12, MUTED, false));
        ImageView image = new ImageView(this);
        image.setImageBitmap(bitmap);
        image.setBackgroundColor(Color.WHITE);
        image.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(380), dp(380));
        ip.topMargin = dp(14);
        box.addView(image, ip);
        TextView close = button("Close", true);
        close.setOnClickListener(v -> dismissPair());
        box.addView(close);
        dialog.setContentView(box, new ViewGroup.LayoutParams(dp(520), -2));
        dialog.getWindow().setBackgroundDrawable(rounded(PANEL, LINE, 14));
        dialog.setOnDismissListener(d -> { image.setImageDrawable(null); ticker.removeCallbacks(pairClose); });
        pairDialog = dialog;
        dialog.show();
        ticker.postDelayed(pairClose, PAIR_MS);
    }

    // ---- Wi-Fi share ---------------------------------------------------------------------

    private void toggleShare() {
        if (share != null && share.isRunning()) { share.stop("stopped by user"); return; }
        if (!hasAllFiles()) { fileSay("Grant file access first", WARN); return; }
        confirm("Start Wi-Fi file sharing?",
                "Any device on the same Wi-Fi with the link (code in the QR) can download car/USB files and upload into \"Received\".\n"
                        + "It cannot delete or overwrite · new code each time · stops after 15 min idle",
                () -> requirePin(this::startShare));
    }

    private void startShare() {
        computeRoots();
        Map<String, File> roots = new java.util.LinkedHashMap<>(fileRoots);
        roots.remove("inbox");
        WebShare s = new WebShare(roots, inboxDir(), WebShare.newToken(), new WebShare.Listener() {
            @Override public void onEvent(String line) {
                runOnUiThread(() -> {
                    addHistory("Wi-Fi " + line);
                    shareLog.setText(line + "\n" + shareLog.getText());
                    if (currentPage == 4 && "inbox".equals(fileRootId)) openDir(fileDir);
                });
            }
            @Override public void onStopped(String reason) {
                runOnUiThread(() -> { addHistory("Wi-Fi share stopped · " + reason); paintShare(); });
            }
        });
        new Thread(() -> {
            String error = null;
            int port = 0;
            try {
                try { port = s.start(WebShare.DEFAULT_PORT); } catch (java.net.BindException e) { port = s.start(0); }
            } catch (Exception e) { error = e.getMessage(); }
            final String err = error;
            final int bound = port;
            runOnUiThread(() -> {
                if (err != null) { fileSay("Could not start: " + err, BAD); return; }
                share = s;
                shareLog.setText("");
                addHistory("Wi-Fi share started · port " + bound);
                paintShare();
            });
        }).start();
    }

    private String shareLink() {
        List<String> ips = NetInfo.localIpv4();
        if (share == null || ips.isEmpty()) return null;
        try {
            return "http://" + NetInfo.addressOf(ips.get(0)) + ":" + share.port() + "/?t=" + share.token();
        } catch (Exception e) { return null; }
    }

    private void paintShare() {
        boolean on = share != null && share.isRunning();
        shareStatus.setText(on ? "ON" : "OFF");
        shareStatus.setTextColor(on ? ACCENT : TEXT);
        shareButton.setText(on ? "Stop sharing" : "Start sharing");
        String link = on ? shareLink() : null;
        shareUrl.setText(on ? (link == null ? "No car IP found" : link) : "");
        shareQr.setVisibility(on && link != null ? View.VISIBLE : View.INVISIBLE);
        if (on && link != null) {
            try { shareQr.setImageBitmap(qrBitmap(link, 440)); } catch (WriterException e) { shareQr.setImageDrawable(null); }
        }
    }

    private void checkShareIdle() {
        WebShare s = share;
        if (s != null && s.isRunning() && System.currentTimeMillis() - s.lastUseMs() > SHARE_IDLE_MS)
            s.stop("idle for 15 minutes");
    }

    // ---- APK installer -------------------------------------------------------------------

    private List<File> apkFiles = new ArrayList<>();
    private final Map<String, String> apkInfo = new ConcurrentHashMap<>();
    private BaseAdapter apkAdapter;
    private TextView apkMessage;

    private void buildApkPage(LinearLayout main) {
        main.setPadding(dp(24), dp(22), dp(24), dp(22));
        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout text = column();
        text.addView(cap("INSTALL APK VIA GMW"));
        text.addView(label("APKs in car storage, USB and Received · installs for this user · switches the verifier off only during the install", 13, MUTED, false));
        top.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView rescan = button("Rescan", false);
        rescan.setOnClickListener(v -> scanApks());
        top.addView(rescan);
        main.addView(top);
        apkMessage = label("", 13, MUTED, false);
        apkMessage.setPadding(dp(2), dp(12), 0, dp(6));
        main.addView(apkMessage);
        LinearLayout listCard = column();
        listCard.setBackground(rounded(INSET, LINE, 16));
        listCard.setPadding(dp(6), dp(6), dp(6), dp(6));
        ListView list = new ListView(this);
        list.setDividerHeight(1);
        list.setDivider(new android.graphics.drawable.ColorDrawable(LINE));
        apkAdapter = new BaseAdapter() {
            @Override public int getCount() { return apkFiles.size(); }
            @Override public Object getItem(int position) { return apkFiles.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout line = convertView instanceof LinearLayout ? (LinearLayout) convertView : makeApkRow();
                File f = apkFiles.get(position);
                LinearLayout names = (LinearLayout) line.getChildAt(0);
                ((TextView) names.getChildAt(0)).setText(f.getName());
                ((TextView) names.getChildAt(1)).setText(f.getParent());
                String info = apkInfo.get(f.getPath());
                ((TextView) line.getChildAt(1)).setText(info == null ? FileOps.size(f.length()) : info);
                return line;
            }
        };
        list.setAdapter(apkAdapter);
        list.setOnItemClickListener((parent, view, position, id) -> installApk(apkFiles.get(position)));
        listCard.addView(list, new LinearLayout.LayoutParams(-1, -1));
        main.addView(listCard, new LinearLayout.LayoutParams(-1, 0, 1f));
    }

    private LinearLayout makeApkRow() {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(14), dp(10), dp(14), dp(10));
        line.setMinimumHeight(dp(64));
        LinearLayout names = column();
        names.addView(label("", 15, TEXT, true));
        TextView path = label("", 12, INK3, false);
        path.setTypeface(Typeface.MONOSPACE);
        path.setSingleLine(true);
        path.setEllipsize(android.text.TextUtils.TruncateAt.START);
        names.addView(path);
        line.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView info = label("", 13, MUTED, false);
        info.setGravity(Gravity.END);
        line.addView(info, new LinearLayout.LayoutParams(dp(420), -2));
        return line;
    }

    private void scanApks() {
        if (!hasAllFiles()) { apkMessage.setText("Grant file access first (Files page)"); apkMessage.setTextColor(WARN); return; }
        apkMessage.setText("Searching for APKs…");
        apkMessage.setTextColor(MUTED);
        computeRoots();
        final List<File> roots = new ArrayList<>(fileRoots.values());
        new Thread(() -> {
            List<File> found = FileOps.findApks(roots, 4, 60);
            android.content.pm.PackageManager pm = getPackageManager();
            for (File f : found) apkInfo.put(f.getPath(), describeApk(pm, f));
            runOnUiThread(() -> {
                apkFiles = found;
                apkAdapter.notifyDataSetChanged();
                apkMessage.setText(found.isEmpty() ? "No APK files found"
                        : "Found " + found.size() + " files · tap to install");
                apkMessage.setTextColor(INK3);
            });
        }).start();
    }

    /** "label · pkg · v1.2 (12) · new|update from v1.1|older than installed" from the archive itself. */
    private String describeApk(android.content.pm.PackageManager pm, File f) {
        android.content.pm.PackageInfo info = pm.getPackageArchiveInfo(f.getPath(), 0);
        if (info == null) return FileOps.size(f.length()) + " · unreadable APK";
        String state;
        try {
            android.content.pm.PackageInfo cur = pm.getPackageInfo(info.packageName, 0);
            long a = info.getLongVersionCode(), b = cur.getLongVersionCode();
            state = a > b ? "update from " + cur.versionName : a == b ? "same as installed"
                    : "older than installed (" + cur.versionName + ")";
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            state = "not installed";
        }
        return info.packageName + " · v" + info.versionName + " · " + state;
    }

    private void installApk(File apk) {
        if (busy) return;
        if (!gmwUp) { say("GMW not ready, cannot install", BAD); apkSay("GMW not ready", BAD); return; }
        android.content.pm.PackageManager pm = getPackageManager();
        android.content.pm.PackageInfo info = pm.getPackageArchiveInfo(apk.getPath(), 0);
        if (info == null) { apkSay("Not a readable APK: " + apk.getName(), BAD); return; }
        String desc = describeApk(pm, apk);
        boolean self = info.packageName.equals(getPackageName());
        boolean older = desc.contains("older than");
        String body = apk.getName() + " (" + FileOps.size(apk.length()) + ")\n" + desc + "\n\n"
                + "Installs for user " + myUser() + " via GMW (root) · verifier off during the install, then restored"
                + "\nThe app gets the permissions it asks for. Install only files you trust."
                + (older ? "\n⚠ Older than installed: Android will refuse (downgrade)" : "")
                + (self ? "\n⚠ This is DEV Tool itself: it will close during the update, reopen it after" : "");
        confirm("Install APK?", body, () -> requirePin(() -> runInstall(apk, info)));
    }

    private void apkSay(String text, int color) {
        if (apkMessage != null) { apkMessage.setText(text); apkMessage.setTextColor(color); }
        if (fileMessage != null && currentPage == 4) fileSay(text, color);
    }

    private void runInstall(File apk, android.content.pm.PackageInfo info) {
        busy = true;
        apkSay("Staging the file…", MUTED);
        final int user = myUser();
        final long started = System.currentTimeMillis();
        new Thread(() -> {
            String outcome;
            int color;
            File dir = getExternalFilesDir("install");
            File staged = dir == null ? null : new File(dir, "pending.apk");
            File result = dir == null ? null : new File(dir, "result.txt");
            try {
                if (staged == null) throw new java.io.IOException("No app storage");
                if (result.exists()) result.delete();
                try (InputStream in = new java.io.FileInputStream(apk); FileOutputStream out = new FileOutputStream(staged)) {
                    FileOps.pipe(in, out, Long.MAX_VALUE);
                }
                String cmd = ApkInstall.command(user, ApkInstall.stagedPath(user), true);
                if (cmd == null) throw new java.io.IOException("bad staged path");
                runOnUiThread(() -> apkSay("Installing via GMW…", MUTED));
                if (!GmwClient.send(cmd)) throw new java.io.IOException("GMW did not accept the command");
                android.content.pm.PackageManager pm = getPackageManager();
                String failure = null;
                boolean installed = false;
                for (int i = 0; i < 240 && !installed && failure == null; i++) {
                    sleep(500);
                    try {
                        android.content.pm.PackageInfo cur = pm.getPackageInfo(info.packageName, 0);
                        installed = cur.getLongVersionCode() == info.getLongVersionCode() && cur.lastUpdateTime >= started - 2000;
                    } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
                    if (!installed && result.canRead()) {
                        String out = new String(Files.readAllBytes(result.toPath()), java.nio.charset.StandardCharsets.UTF_8);
                        if (out.contains("exit=")) failure = ApkInstall.failure(out);
                    }
                }
                if (installed) { outcome = "✓ " + "installed " + info.packageName + " v" + info.versionName; color = OK; }
                else if (failure != null) { outcome = "✗ " + "install failed: " + failure; color = BAD; }
                else { outcome = "? " + "command sent, but no confirmed result within 2 min"; color = WARN; }
            } catch (Exception e) {
                outcome = "✗ " + "install failed: " + e.getMessage();
                color = BAD;
            } finally {
                if (staged != null) staged.delete();
            }
            final String text = outcome + " · " + apk.getName();
            final int c = color;
            runOnUiThread(() -> {
                busy = false;
                addHistory(text);
                say(text, c);
                apkInfo.put(apk.getPath(), describeApk(getPackageManager(), apk));
                if (apkAdapter != null) apkAdapter.notifyDataSetChanged();
                apkSay(text, c); // after the row refresh so the result stays visible
            });
        }).start();
    }

    // ---- Permissions page (read-only) -------------------------------------------------------

    private volatile List<PermSummary.App> permApps;
    private List<PermSummary.App> permShown = new ArrayList<>();
    private EditText permSearch;
    private TextView permInfo, permSystemButton;
    private boolean permIncludeSystem;
    private BaseAdapter permAdapter;

    private void buildPermPage(LinearLayout main) {
        main.setPadding(dp(24), dp(22), dp(24), dp(22));
        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER_VERTICAL);
        permSearch = new EditText(this);
        permSearch.setHint("Search app / package / permission");
        permSearch.setHintTextColor(INK3);
        permSearch.setTextColor(TEXT);
        permSearch.setSingleLine(true);
        permSearch.setBackground(rounded(INSET, LINE, 12));
        permSearch.setPadding(dp(16), dp(10), dp(16), dp(10));
        permSearch.setMinHeight(dp(48));
        permSearch.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 16 * density);
        permSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence q, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence q, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable q) { updatePermPage(); }
        });
        controls.addView(permSearch, new LinearLayout.LayoutParams(0, -2, 1f));
        permSystemButton = button("", false);
        permSystemButton.setOnClickListener(v -> { permIncludeSystem = !permIncludeSystem; updatePermPage(); });
        controls.addView(permSystemButton, marginLeft(10));
        TextView reload = button("Reload", false);
        reload.setOnClickListener(v -> loadPerms());
        controls.addView(reload, marginLeft(10));
        main.addView(controls);

        permInfo = label("Read-only · this app never changes any app's permissions", 13, INK3, false);
        permInfo.setPadding(dp(2), dp(12), 0, dp(6));
        main.addView(permInfo);

        LinearLayout listCard = column();
        listCard.setBackground(rounded(INSET, LINE, 16));
        listCard.setPadding(dp(6), dp(6), dp(6), dp(6));
        ListView list = new ListView(this);
        list.setDividerHeight(1);
        list.setDivider(new android.graphics.drawable.ColorDrawable(LINE));
        permAdapter = new BaseAdapter() {
            @Override public int getCount() { return permShown.size(); }
            @Override public Object getItem(int position) { return permShown.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout line = convertView instanceof LinearLayout ? (LinearLayout) convertView : makePermRow();
                bindPermRow(line, permShown.get(position));
                return line;
            }
        };
        list.setAdapter(permAdapter);
        list.setOnItemClickListener((parent, view, position, id) -> showPermDialog(permShown.get(position)));
        listCard.addView(list, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams lcp = new LinearLayout.LayoutParams(-1, 0, 1f);
        lcp.topMargin = dp(6);
        main.addView(listCard, lcp);
        updatePermPage();
    }

    private LinearLayout makePermRow() {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(14), dp(10), dp(14), dp(10));
        line.setMinimumHeight(dp(64));
        LinearLayout names = column();
        names.addView(label("", 15, TEXT, true));
        TextView pkg = label("", 12, INK3, false);
        pkg.setTypeface(Typeface.MONOSPACE);
        names.addView(pkg);
        line.addView(names, new LinearLayout.LayoutParams(0, -2, 3f));
        TextView counts = label("", 13, MUTED, false);
        counts.setTypeface(Typeface.MONOSPACE);
        line.addView(counts, new LinearLayout.LayoutParams(0, -2, 2f));
        TextView danger = label("", 13, ACCENT, true);
        danger.setGravity(Gravity.END);
        line.addView(danger, new LinearLayout.LayoutParams(dp(200), -2));
        return line;
    }

    private void bindPermRow(LinearLayout line, PermSummary.App app) {
        LinearLayout names = (LinearLayout) line.getChildAt(0);
        ((TextView) names.getChildAt(0)).setText(app.label + (app.system ? "  · system" : ""));
        ((TextView) names.getChildAt(1)).setText(app.pkg);
        ((TextView) line.getChildAt(1)).setText("granted " + app.granted + " · denied " + app.denied);
        ((TextView) line.getChildAt(2)).setText(app.dangerousGranted > 0 ? "dangerous " + app.dangerousGranted : "");
    }

    private void updatePermPage() {
        List<PermSummary.App> all = permApps;
        permShown = all == null ? new ArrayList<>() : PermSummary.filter(all, permSearch.getText().toString(), permIncludeSystem);
        permAdapter.notifyDataSetChanged();
        permSystemButton.setText("System apps: " + (permIncludeSystem ? "shown" : "hidden"));
        if (all == null) return;
        int system = 0;
        for (PermSummary.App a : all) if (a.system) system++;
        permInfo.setText("Showing " + permShown.size() + " apps · total " + all.size()
                + " (system " + system + ") · read-only · tap an app for details");
    }

    /** Reads every installed package of this user with its requested permissions. Read-only. */
    private void loadPerms() {
        permInfo.setText("Reading installed apps…");
        new Thread(() -> {
            android.content.pm.PackageManager pm = getPackageManager();
            java.util.Map<String, Boolean> dangerCache = new java.util.HashMap<>();
            List<PermSummary.App> apps = new ArrayList<>();
            for (android.content.pm.PackageInfo info : pm.getInstalledPackages(android.content.pm.PackageManager.GET_PERMISSIONS)) {
                List<PermSummary.Perm> perms = new ArrayList<>();
                String[] req = info.requestedPermissions;
                int[] flags = info.requestedPermissionsFlags;
                if (req != null) for (int i = 0; i < req.length; i++) {
                    boolean granted = flags != null && i < flags.length && (flags[i] & android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0;
                    Boolean danger = dangerCache.get(req[i]);
                    if (danger == null) {
                        try {
                            danger = pm.getPermissionInfo(req[i], 0).getProtection() == android.content.pm.PermissionInfo.PROTECTION_DANGEROUS;
                        } catch (Exception e) { danger = false; }
                        dangerCache.put(req[i], danger);
                    }
                    perms.add(new PermSummary.Perm(req[i], granted, danger));
                }
                android.content.pm.ApplicationInfo ai = info.applicationInfo;
                boolean system = ai != null && (ai.flags & (android.content.pm.ApplicationInfo.FLAG_SYSTEM | android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
                String label = ai == null ? info.packageName : String.valueOf(ai.loadLabel(pm));
                apps.add(new PermSummary.App(info.packageName, label, system, perms));
            }
            runOnUiThread(() -> { permApps = apps; updatePermPage(); });
        }).start();
    }

    private void showPermDialog(PermSummary.App app) {
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout box = column();
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        box.addView(label(app.label + (app.system ? "  · system app" : ""), 18, TEXT, true));
        TextView pkg = label(app.pkg, 13, INK3, false);
        pkg.setTypeface(Typeface.MONOSPACE);
        box.addView(pkg);
        LinearLayout list = column();
        if (app.perms.isEmpty()) list.addView(label("This app requests no permissions", 14, MUTED, false));
        for (PermSummary.Perm perm : app.perms) list.addView(permLine(app, perm));
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(rounded(INSET, LINE, 10));
        scroll.setPadding(dp(14), dp(6), dp(14), dp(6));
        scroll.addView(list);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, dp(500));
        sl.topMargin = dp(12);
        box.addView(scroll, sl);
        TextView legend = label("● granted  ○ not granted · only dangerous (runtime) permissions can be changed · needs confirm + PIN", 12, INK3, false);
        legend.setPadding(0, dp(10), 0, 0);
        box.addView(legend);
        TextView close = button("Close", true);
        close.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
        cl.topMargin = dp(14);
        cl.gravity = Gravity.END;
        box.addView(close, cl);
        dialog.setContentView(box, new ViewGroup.LayoutParams(dp(900), -2));
        dialog.getWindow().setBackgroundDrawable(rounded(PANEL, LINE, 14));
        dialog.setOnDismissListener(d -> { if (permDirty) { permDirty = false; loadPerms(); } });
        dialog.show();
    }

    private boolean permDirty;

    /** One permission row; dangerous ones get a grant/revoke button that reflects the live state. */
    private View permLine(PermSummary.App app, PermSummary.Perm perm) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(perm.dangerous ? 60 : 36));
        TextView dot = label("", 16, INK4, true);
        line.addView(dot, new LinearLayout.LayoutParams(dp(28), -2));
        TextView name = label(perm.shortName(), 14, TEXT, false);
        name.setTypeface(Typeface.MONOSPACE);
        line.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        final boolean[] granted = {perm.granted};
        Runnable paint = () -> {
            dot.setText(granted[0] ? "●" : "○");
            dot.setTextColor(granted[0] ? (perm.dangerous ? ACCENT : OK) : INK4);
            name.setTextColor(granted[0] ? TEXT : INK3);
        };
        paint.run();
        if (perm.dangerous) {
            TextView tag = label("dangerous", 12, granted[0] ? ACCENT : INK3, false);
            line.addView(tag, new LinearLayout.LayoutParams(-2, -2));
            TextView action = button("", false);
            Runnable paintButton = () -> {
                action.setText(granted[0] ? "Revoke" : "Grant");
                tag.setTextColor(granted[0] ? ACCENT : INK3);
            };
            paintButton.run();
            action.setOnClickListener(v -> askPermChange(app, perm, !granted[0], ok -> {
                if (ok != null) { granted[0] = ok; paint.run(); paintButton.run(); }
            }));
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(dp(150), dp(48));
            ap.leftMargin = dp(14);
            line.addView(action, ap);
        }
        return line;
    }

    interface PermResult { void done(Boolean nowGranted); }

    private void askPermChange(PermSummary.App app, PermSummary.Perm perm, boolean grant, PermResult result) {
        if (busy) return;
        if (!gmwUp) { say("GMW not ready, cannot change permissions", BAD); return; }
        final int user = PermCommand.userOf(android.os.Process.myUid());
        final String cmd = PermCommand.build(grant, user, app.pkg, perm.name);
        if (cmd == null) { say("Unusual app or permission name, command not sent", BAD); return; }
        String body = (grant
                ? "Grant " + perm.shortName() + " to " + app.label
                : "Revoke " + perm.shortName() + " from " + app.label)
                + "\n\n" + cmd + "\n\n"
                + (grant ? "The app can use this permission right away without asking."
                         : "The app may stop or restart when the permission is revoked.")
                + (app.system ? "\n" + "⚠ This is a car system app. Changing its permissions can break car features." : "");
        confirm(grant ? "Grant permission?" : "Revoke permission?", body,
                () -> requirePin(() -> runPermChange(app, perm, grant, cmd, result)));
    }

    private void runPermChange(PermSummary.App app, PermSummary.Perm perm, boolean grant, String cmd, PermResult result) {
        busy = true;
        new Thread(() -> {
            boolean accepted = false;
            String error = null;
            try { accepted = GmwClient.send(cmd); }
            catch (Exception e) { error = e.getClass().getSimpleName() + ": " + e.getMessage(); }
            boolean verified = false;
            android.content.pm.PackageManager pm = getPackageManager();
            for (int i = 0; accepted && i < 12 && !verified; i++) {
                sleep(250);
                verified = (pm.checkPermission(perm.name, app.pkg) == android.content.pm.PackageManager.PERMISSION_GRANTED) == grant;
            }
            final boolean ok = verified, sent = accepted;
            final String detail = error;
            runOnUiThread(() -> {
                busy = false;
                permDirty = true;
                String what = (grant ? "grant " : "revoke ") + perm.shortName() + " · " + app.pkg;
                if (ok) { addHistory("✓ " + what); say("✓ " + what, OK); result.done(grant); }
                else if (sent) { addHistory("? " + what + " · sent but unverified"); say(what + " · unverified", WARN); result.done(null); }
                else { addHistory("✗ " + what + " · " + detail); say(what + " · failed: " + detail, BAD); result.done(null); }
            });
        }).start();
    }

    private SignalStore store() { return apvpMode ? apvpSignals : signals; }

    private void setSource(boolean apvpSource) {
        apvpMode = apvpSource;
        srcVhal.setBackground(apvpSource ? null : rounded(RAISED, Color.parseColor("#3a3a34"), 9));
        srcApvp.setBackground(apvpSource ? rounded(RAISED, Color.parseColor("#3a3a34"), 9) : null);
        srcVhal.setTextColor(apvpSource ? MUTED : TEXT);
        srcApvp.setTextColor(apvpSource ? TEXT : MUTED);
        signalSay("", MUTED);
        if (apvpSource) ensureApvp();
        updateSignalPage();
    }

    /** Loads the car's APVP table once (world-readable firmware file), then subscribes. */
    private void ensureApvp() {
        if (apvpConfig != null) { startApvp(); return; }
        if (apvpLoading) return;
        apvpLoading = true;
        new Thread(() -> {
            ApvpConfig cfg = null;
            String error = null;
            try {
                File file = apvpConfigFile();
                if (file == null) error = "No signal_config.json under /vendor/etc/transfers/libapvp";
                else if (file.length() > (16L << 20)) error = "File unexpectedly large: " + file;
                else cfg = ApvpConfig.parse(new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8));
            } catch (Exception e) {
                error = "Cannot read the APVP table: " + e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            final ApvpConfig loaded = cfg;
            final String err = error;
            runOnUiThread(() -> {
                apvpLoading = false;
                apvpError = err;
                if (loaded != null) {
                    apvpConfig = loaded;
                    History.add(this, "APVP: " + loaded.signals.size() + " signals in the car's table");
                    if (apvpMode) startApvp();
                } else {
                    History.add(this, "✗ APVP: " + err);
                }
                updateSignalPage();
            });
        }).start();
    }

    private static File apvpConfigFile() {
        File root = new File("/vendor/etc/transfers/libapvp");
        File direct = new File(root, "signal_config.json");
        if (direct.isFile()) return direct;
        File[] dirs = root.listFiles(File::isDirectory);
        if (dirs == null) return null;
        Arrays.sort(dirs);
        for (File dir : dirs) {
            File f = new File(dir, "signal_config.json");
            if (f.isFile()) return f;
        }
        return null;
    }

    private void startApvp() {
        if (apvp != null || apvpConfig == null) return;
        apvp = new ApvpStream(ApvpStream.HOST, ApvpStream.PORT, apvpConfig, new ApvpStream.Listener() {
            @Override public void onReadings(List<ApvpCodec.Reading> readings) {
                long now = System.currentTimeMillis();
                for (ApvpCodec.Reading r : readings) apvpSignals.update(r.id, r.id, 0, 0, r.display, now);
            }
            @Override public void onConnected(boolean connected) {
                if (connected != apvpConnected) History.add(MainActivity.this, connected ? "APVP :40005 connected" : "APVP :40005 lost / not found");
                apvpConnected = connected;
            }
        });
        apvp.start();
    }

    private void updateSignalPage() {
        SignalStore st = store();
        final ApvpConfig cfg = apvpConfig;
        signalRows = apvpMode
                ? st.rows(id -> { ApvpConfig.Signal sg = cfg == null ? null : cfg.byId(id); return sg == null ? "" : sg.name; },
                        signalSearch.getText().toString(), onlyChanged, pinnedKeys)
                : st.rows(vhalNames, signalSearch.getText().toString(), onlyChanged, pinnedKeys);
        signalAdapter.notifyDataSetChanged();
        boolean snap = st.hasSnapshot();
        String snapText = snap
                ? " · Snapshot " + new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(st.snapshotAtMs()))
                  + " · differs from snapshot " + st.changedSinceSnapshot() + " values"
                : " · no snapshot yet";
        String source;
        if (!apvpMode) source = "VHAL " + (vhalConnected ? "connected" : "not found");
        else if (apvpLoading) source = "APVP loading table…";
        else if (cfg == null) source = "APVP " + "not ready";
        else source = "APVP " + (apvpConnected ? "connected" : "not found")
                + " · " + cfg.signals.size() + " in table (location/GNSS hidden)";
        signalInfo.setText("Showing " + signalRows.size() + " / " + st.size() + " values · "
                + source + snapText + " · pinned " + pinnedKeys.size()
                + " · tap a row to pin");
        if (apvpMode && apvpError != null && cfg == null) signalSay(apvpError, BAD);
        snapButton.setText(snap ? "Retake snapshot" : "Take snapshot");
        clearSnapButton.setAlpha(snap ? 1f : 0.45f);
        changedButton.setText("Changed only: " + (onlyChanged ? "on" : "off"));
    }

    private void exportCsv() {
        final boolean isApvp = apvpMode;
        final SignalStore st = store();
        final ApvpConfig cfg = apvpConfig;
        int count = st.size();
        if (count == 0 || (isApvp && cfg == null)) {
            signalSay(isApvp ? "No APVP values to export yet" : "No VHAL values to export yet", WARN);
            return;
        }
        confirm("Export CSV?", "Saves every value seen now (" + count + " rows) to a file on this device.\n"
                + "May contain private car data such as IDs. Text-type values and location signals are not exported.\n"
                + "Do not share the file publicly.", () -> {
            try {
                File dir = getExternalFilesDir("export");
                if (dir == null) dir = new File(getFilesDir(), "export");
                if (!dir.exists() && !dir.mkdirs()) throw new java.io.IOException("Cannot create folder: " + dir);
                String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                File file = new File(dir, (isApvp ? "DevTool_APVP_" : "DevTool_VHAL_") + stamp + ".csv");
                String csv = isApvp
                        ? SignalCsv.buildApvp(st.rows(id -> cfg.byId(id) == null ? "" : cfg.byId(id).name, "", false, null), cfg, st.hasSnapshot())
                        : SignalCsv.build(st.rows(vhalNames, "", false, null), vhalNames, st.hasSnapshot());
                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                signalSay("Saved " + count + " rows: " + file.getAbsolutePath(), OK);
            } catch (java.io.IOException e) {
                signalSay("Save failed: " + e.getMessage(), BAD);
            }
        });
    }

    private void signalSay(String value, int color) {
        signalMessage.setText(value);
        signalMessage.setTextColor(color);
    }

    private void loadNames() {
        try (InputStream in = getAssets().open("vhal_props.tsv")) {
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) buffer.write(chunk, 0, n);
            vhalNames = VhalNames.parse(new String(buffer.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            vhalNames = VhalNames.parse(null);
        }
    }

    private void loadPins() {
        for (String s : getSharedPreferences(AdbSession.PREFS, MODE_PRIVATE).getStringSet("signal_pins", new HashSet<>())) {
            try { pinnedKeys.add(Long.parseLong(s)); } catch (NumberFormatException ignored) { }
        }
    }

    private void savePins() {
        Set<String> out = new HashSet<>();
        for (Long key : pinnedKeys) out.add(String.valueOf(key));
        getSharedPreferences(AdbSession.PREFS, MODE_PRIVATE).edit().putStringSet("signal_pins", out).apply();
    }

    // ---- Live Status page --------------------------------------------------------------

    private void buildStatusPage(LinearLayout main) {
        main.setPadding(dp(24), dp(22), dp(24), dp(22));
        // hero band: the three things you glance at while parked
        LinearLayout band = row();
        band.setGravity(Gravity.TOP);
        band.setBackground(rounded(PANEL, LINE, 16));
        View stripe = new View(this);
        GradientDrawable sg = new GradientDrawable();
        sg.setColor(LINE);
        sg.setCornerRadii(new float[] {dp(16), dp(16), 0, 0, 0, 0, dp(16), dp(16)});
        stripe.setBackground(sg);
        statusStripe = stripe;
        band.addView(stripe, new LinearLayout.LayoutParams(dp(6), -1));
        LinearLayout gear = column();
        gear.setPadding(dp(28), dp(20), dp(28), dp(20));
        gear.addView(cap("GEAR"));
        sGear = label("—", 64, TEXT, true);
        sGear.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        gear.addView(sGear);
        band.addView(gear, new LinearLayout.LayoutParams(dp(220), -2));
        LinearLayout speed = column();
        speed.setPadding(dp(8), dp(20), dp(28), dp(20));
        speed.addView(cap("SPEED"));
        sSpeed = label("—", 44, TEXT, true);
        sSpeed.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        speed.addView(sSpeed);
        band.addView(speed, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout ign = column();
        ign.setPadding(dp(8), dp(20), dp(28), dp(20));
        ign.addView(cap("IGNITION"));
        sIgnition = label("—", 44, TEXT, true);
        sIgnition.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        ign.addView(sIgnition);
        band.addView(ign, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout chipBox = column();
        chipBox.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        chipBox.setPadding(0, 0, dp(24), 0);
        vhalChip = pill("VHAL: …", MUTED);
        chipBox.addView(vhalChip);
        band.addView(chipBox, new LinearLayout.LayoutParams(-2, -1));
        main.addView(band);

        LinearLayout cols = row();
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = dp(16);
        main.addView(cols, cp);

        LinearLayout car = card("CAR · READ-ONLY FROM VHAL");
        sBattery = stat(wrapRow(car), "Battery energy left", "—");
        sTemp = stat(lastRow(car), "Outside temp", "—");
        sOdo = stat(wrapRow(car), "Odometer", "—");
        cols.addView(car, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout sys = card("SYSTEM");
        sDevice = stat(wrapRow(sys), "Model (ro.product.device)", "—");
        sAndroid = stat(lastRow(sys), "Android", "—");
        sDevice.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 16 * density);
        sUptime = stat(wrapRow(sys), "Uptime", "—");
        sRam = stat(lastRow(sys), "RAM used / total", "—");
        sStorage = stat(wrapRow(sys), "Free space /data", "—");
        cols.addView(sys, withMarginLeft(0, -2, 1f, 16));

        LinearLayout net = card("NETWORK");
        sRoute = stat(wrapRow(net), "Internet via (default route)", "—");
        sIfaces = label("", 14, INK3, false);
        sIfaces.setTypeface(Typeface.MONOSPACE);
        sIfaces.setLineSpacing(0, 1.4f);
        sIfaces.setPadding(0, dp(12), 0, 0);
        net.addView(sIfaces);
        TextView note = label("This app sends nothing to the internet and pings nothing. This page only reads local values.", 12, INK3, false);
        note.setPadding(0, dp(10), 0, 0);
        net.addView(note);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
        np.topMargin = dp(16);
        main.addView(net, np);
        updateStatusPage();
    }

    /** A fresh single-stat row inside a card (stat() adds the tile; the gap above comes from here). */
    private LinearLayout wrapRow(LinearLayout card) {
        LinearLayout r = row();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        if (card.getChildCount() > 1) lp.topMargin = dp(12);
        card.addView(r, lp);
        return r;
    }

    /** Puts the next stat beside the previous one in the same row. */
    private LinearLayout lastRow(LinearLayout card) { return (LinearLayout) card.getChildAt(card.getChildCount() - 1); }

    private Float vFloat(int prop) {
        VhalCodec.Value v = vhalValues.get(prop);
        return v != null && v.available() && v.isFloat ? v.floatValue : null;
    }

    private Integer vInt(int prop) {
        VhalCodec.Value v = vhalValues.get(prop);
        return v != null && v.available() && !v.isFloat ? v.intValue : null;
    }

    private void updateStatusPage() {
        boolean live = vhalConnected;
        vhalChip.setText("VHAL: " + (live ? "connected · " + vhalValues.size() + " values" : "not found (not a head unit, or not ready)"));
        styleChip(vhalChip, live ? OK : MUTED);
        ((GradientDrawable) statusStripe.getBackground()).setColor(live ? MUTED : LINE);
        String dash = "—";
        Integer cur = live ? vInt(VhalCodec.CURRENT_GEAR) : null;
        Integer sel = live ? vInt(VhalCodec.GEAR_SELECTION) : null;
        sGear.setText(cur == null && sel == null ? dash
                : cur != null && (sel == null || sel.equals(cur)) ? VhalCodec.gearName(cur)
                : (sel == null ? "?" : VhalCodec.gearName(sel)) + " → " + (cur == null ? "?" : VhalCodec.gearName(cur)));
        Float speed = live ? vFloat(VhalCodec.SPEED) : null;
        sSpeed.setText(speed == null ? dash : SysFormat.kmh(speed));
        Integer ignition = live ? vInt(VhalCodec.IGNITION) : null;
        sIgnition.setText(ignition == null ? dash : VhalCodec.ignitionName(ignition));
        Float level = live ? vFloat(VhalCodec.BATTERY_LEVEL) : null;
        Float capacity = live ? vFloat(VhalCodec.BATTERY_CAPACITY) : null;
        Integer percent = VhalCodec.batteryPercent(level, capacity);
        sBattery.setText(level == null ? dash : String.format(Locale.US, "%.1f kWh", level / 1000f)
                + (percent == null ? "" : " (≈" + percent + "%)"));
        Float temp = live ? vFloat(VhalCodec.OUTSIDE_TEMP) : null;
        sTemp.setText(temp == null ? dash : String.format(Locale.US, "%.0f °C", temp));
        Float odometer = live ? vFloat(VhalCodec.ODOMETER) : null;
        sOdo.setText(odometer == null ? dash : String.format(Locale.US, "%,.0f km", odometer));

        sDevice.setText(Build.DEVICE + (SysFormat.isEx5(Build.DEVICE) ? "  ✓ EX5" : "  (not EX5)"));
        sAndroid.setText("Android " + Build.VERSION.RELEASE + " · SDK " + Build.VERSION.SDK_INT);
        sUptime.setText(SysFormat.uptime(SystemClock.elapsedRealtime()));
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(memory);
        sRam.setText(SysFormat.bytes(memory.totalMem - memory.availMem) + " / " + SysFormat.bytes(memory.totalMem));
        StatFs data = new StatFs(Environment.getDataDirectory().getPath());
        sStorage.setText(SysFormat.bytes(data.getAvailableBytes()) + " / " + SysFormat.bytes(data.getTotalBytes()));

        String route = null;
        try { route = new String(Files.readAllBytes(Paths.get("/proc/net/route"))); } catch (Exception ignored) { }
        String iface = route == null ? activeInterface() : SysFormat.defaultRouteIface(route);
        sRoute.setText(iface == null && route == null ? "unreadable" : SysFormat.ifaceLabel(iface));
        List<String> ips = NetInfo.localIpv4();
        sIfaces.setText(ips.isEmpty() ? "No IP found" : "Device IPs:\n" + String.join("\n", ips));
    }

    private LinearLayout pinRow() {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(10), 0, 0);
        LinearLayout text = column();
        text.addView(label("PIN before turning ADB on", 15, TEXT, false));
        pinHint = label("", 12, MUTED, false);
        text.addView(pinHint);
        line.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        pinButton = button(pinStore.isSet() ? "Change PIN" : "Set PIN", false);
        pinButton.setOnClickListener(v -> changePin());
        line.addView(pinButton);
        pinSwitch = new SwitchView(this);
        pinSwitch.setOnClickListener(v -> onPinSwitch());
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(58), dp(30));
        sp.leftMargin = dp(16);
        line.addView(pinSwitch, sp);
        updatePinRow();
        return line;
    }

    private void updatePinRow() {
        boolean on = pinStore.isRequired();
        pinSwitch.setChecked(on);
        pinButton.setVisibility(on ? View.VISIBLE : View.GONE);
        pinHint.setText(on ? "Turning off needs no PIN · 5 wrong tries lock for 30 s"
                : "No PIN · anyone at the screen can turn ADB on");
        pinHint.setTextColor(on ? MUTED : WARN);
    }

    private void onPinSwitch() {
        if (pinStore.isRequired()) {
            confirm("Turn the PIN off?", noPinWarning(), () -> {
                Runnable off = () -> {
                    pinStore.setRequired(false);
                    addHistory("Setting: no PIN before turning ADB on");
                    updatePinRow();
                    refresh();
                };
                if (!pinStore.isSet()) { off.run(); return; }
                if (lockedMessage()) return;
                promptPin("Enter current PIN to turn it off", "", pin -> {
                    if (pinStore.verify(pin)) off.run();
                    else if (!lockedMessage()) say("Wrong PIN", BAD);
                });
            });
        } else {
            Runnable on = () -> {
                pinStore.setRequired(true);
                addHistory("Setting: PIN before turning ADB on");
                updatePinRow();
                refresh();
            };
            if (pinStore.isSet()) on.run(); else createPin(on);
        }
    }

    private String noPinWarning() {
        return "Without a PIN, anyone who can touch the car screen can turn wireless ADB on right away.\n"
                + "While ADB is on, any device on the same Wi-Fi gets full control of the head unit (install apps, read data, root via GMW).\n"
                + "Recommended: keep an auto-off timer and use only a Wi-Fi you trust.";
    }

    // ---- package verifier row ------------------------------------------------------------

    private LinearLayout watchdogRow() {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(10), 0, 0);
        LinearLayout text = column();
        text.addView(label("Watchdog: re-enable ADB when it drops", 15, TEXT, false));
        watchdogHint = label("", 12, MUTED, false);
        text.addView(watchdogHint);
        line.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        watchdogSwitch = new SwitchView(this);
        watchdogSwitch.setOnClickListener(v -> onWatchdogClick());
        line.addView(watchdogSwitch, new LinearLayout.LayoutParams(dp(58), dp(30)));
        return line;
    }

    private void updateWatchdogRow() {
        boolean on = WatchdogReceiver.enabled(this);
        watchdogSwitch.setChecked(on);
        watchdogSwitch.setEnabled(!busy);
        watchdogHint.setText(on ? "On · checked every 15 s · only ADB this app turned on"
                : "Off · dropped ADB stays off");
        watchdogHint.setTextColor(on ? MUTED : WARN);
    }

    private void onWatchdogClick() {
        if (busy) return;
        if (WatchdogReceiver.enabled(this)) {
            WatchdogReceiver.setEnabled(this, false);
            addHistory("Watchdog off");
            refresh();
            return;
        }
        confirm("Turn on the ADB watchdog?",
                "If the ADB session this app turned on drops, the app re-enables it through GMW without asking again.\n"
                        + "It stops when you turn ADB off or the auto-off timer runs.\n"
                        + "So if someone or another app turns ADB off in between, the app turns it back on.",
                () -> requirePin(() -> {
                    WatchdogReceiver.setEnabled(this, true);
                    addHistory("Watchdog on");
                    refresh();
                }));
    }

    private LinearLayout verifierRow() {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(10), 0, 0);
        LinearLayout text = column();
        text.addView(label("Verify apps installed over ADB", 15, TEXT, false));
        verifierHint = label("", 12, MUTED, false);
        text.addView(verifierHint);
        line.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        verifierSwitch = new SwitchView(this);
        verifierSwitch.setOnClickListener(v -> onVerifierClick());
        line.addView(verifierSwitch, new LinearLayout.LayoutParams(dp(58), dp(30)));
        return line;
    }

    private void updateVerifierRow() {
        boolean on = WirelessAdb.isVerifierOn(verifierValue);
        verifierSwitch.setChecked(on);
        verifierSwitch.setEnabled(gmwUp && !busy);
        verifierHint.setText(on ? "On (default) · adb installs may fail verification when offline"
                : "Off · adb installs skip the check · turn it back on when done");
        verifierHint.setTextColor(on ? MUTED : WARN);
    }

    private void onVerifierClick() {
        if (busy) return;
        final boolean wantOn = !verifierSwitch.isChecked();
        if (wantOn) { applyVerifier(true); return; }
        confirm("Turn app verification off?",
                "Sets " + WirelessAdb.VERIFY_ADB_KEY + " and " + WirelessAdb.VERIFIER_KEY + " to 0.\n"
                        + "Apps installed over adb are not checked, so anyone with ADB access can install harmful apps more easily.\nTurn it back on when done.",
                () -> requirePin(() -> applyVerifier(false)));
    }

    private void applyVerifier(final boolean wantOn) {
        busy = true;
        verifierSwitch.setEnabled(false);
        new Thread(() -> {
            boolean accepted = false;
            String error = null;
            try {
                accepted = GmwClient.send(WirelessAdb.verifierCommand(wantOn));
            } catch (Exception e) {
                error = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            String readBack = null;
            boolean verified = false;
            for (int i = 0; accepted && i < 10 && !verified; i++) {
                sleep(300);
                readBack = globalSetting(WirelessAdb.VERIFY_ADB_KEY);
                verified = WirelessAdb.isVerifierOn(readBack) == wantOn;
            }
            final boolean ok = verified, sent = accepted;
            final String detail = error, value = readBack;
            runOnUiThread(() -> {
                busy = false;
                String what = "App install verification: " + (wantOn ? "on" : "off");
                if (ok) { say(what + " ✓", OK); addHistory("✓ " + what + " · " + WirelessAdb.VERIFY_ADB_KEY + "=" + value); }
                else if (sent) { say(what + " · sent but unverified", WARN); addHistory("? " + what + " · unverified"); }
                else { say(what + " · failed: " + detail, BAD); addHistory("✗ " + what + " · " + detail); }
                refresh();
            });
        }).start();
    }

    private String globalSetting(String key) {
        try { return android.provider.Settings.Global.getString(getContentResolver(), key); }
        catch (Exception e) { return null; }
    }

    // ---- behaviour ---------------------------------------------------------------------

    /** Reads adb, GMW and IP state off the UI thread, then repaints. */
    private void refresh() {
        new Thread(() -> {
            boolean adbOn = GmwClient.isListening(GmwClient.HOST, WirelessAdb.PORT, 600);
            boolean gmwUp = GmwClient.isListening(GmwClient.HOST, GmwClient.PORT, 600);
            List<String> ips = NetInfo.localIpv4();
            String persist = getProp("persist.adb.tcp.port");
            String verifier = globalSetting(WirelessAdb.VERIFY_ADB_KEY);
            runOnUiThread(() -> {
                persistValue = persist;
                verifierValue = verifier;
                paint(adbOn, gmwUp, ips);
            });
        }).start();
    }

    private void paint(boolean adbOn, boolean gmwUp, List<String> ips) {
        this.gmwUp = gmwUp;
        statAdb.setText(adbOn ? "ON" : "OFF");
        statAdb.setTextColor(adbOn ? ACCENT : TEXT);
        bandSub.setText(adbOn ? "Anyone on the same Wi-Fi can reach the head unit · turn off when done"
                : gmwUp ? (pinStore.isRequired() ? "Turn on only when needed · PIN required"
                        : "Turn on only when needed · no PIN set up") : "GMW (:57577) not found, so the app cannot turn ADB on/off");
        ((GradientDrawable) bandStripe.getBackground()).setColor(adbOn ? ACCENT : LINE);
        setPin(pinAdb, adbOn ? 2 : 0);
        setPin(pinGmw, gmwUp ? 1 : 0);
        String ip = ips.isEmpty() ? "not found" : NetInfo.addressOf(ips.get(0));
        currentTarget = ips.isEmpty() ? "-" : WirelessAdb.connectTarget(ip);
        if (!currentTarget.equals(qrTarget)) {
            qrTarget = currentTarget;
            try {
                if ("-".equals(currentTarget)) qrImage.setImageDrawable(null);
                else qrImage.setImageBitmap(qrBitmap("adb connect " + currentTarget, 330));
            } catch (WriterException e) {
                qrImage.setImageDrawable(null);
            }
        }
        connectAddress.setText(currentTarget);
        connectCommand.setText("adb connect " + currentTarget);
        adbSwitch.setChecked(adbOn);
        adbSwitch.setEnabled(gmwUp && !busy);
        // closed elsewhere: forget the timer, unless the watchdog is keeping this session alive (its drop-and-revive must keep the timer)
        if (!adbOn && AdbSession.deadline(this) > 0 && !WatchdogReceiver.wanted(this)) AdbSession.stop(this);
        updatePersistRow();
        updateWatchdogRow();
        updateVerifierRow();
        updateCountdown();
    }

    /** Turning ADB off never asks for a PIN; turning it on does (and asks to create one the first time). */
    private void toggle() {
        if (busy) return;
        final boolean wantOn = !adbSwitch.isChecked();
        if (!wantOn) { runToggle(false); return; }
        requirePin(() -> runToggle(true));
    }

    private boolean lockedMessage() {
        long left = pinStore.lockedForMs();
        if (left <= 0) return false;
        say("Too many wrong PINs, wait " + (left / 1000 + 1) + " s", BAD);
        return true;
    }

    private void createPin(Runnable then) {
        promptPin("Set a new PIN (4-8 digits)", "", first -> {
            if (!PinStore.isValidFormat(first)) { say("PIN must be 4-8 digits", BAD); return; }
            promptPin("Confirm PIN again", "", second -> {
                if (first.equals(second) && pinStore.set(first)) {
                    say("PIN set", OK);
                    pinButton.setText("Change PIN");
                    if (then != null) then.run();
                } else {
                    say("PINs did not match, PIN not set", BAD);
                }
            });
        });
    }

    private void changePin() {
        if (!pinStore.isSet()) { createPin(null); return; }
        if (lockedMessage()) return;
        promptPin("Enter current PIN", "", old -> {
            if (pinStore.verify(old)) createPin(null);
            else if (!lockedMessage()) say("Current PIN is wrong", BAD);
        });
    }

    private interface PinCallback { void onPin(String pin); }

    /** PIN entry with the app's own keypad (no system keyboard). Digits show as dots; OK needs 4-8 digits. */
    private void promptPin(String title, String hint, PinCallback callback) {
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(28), dp(22), dp(28), dp(22));
        box.addView(label(title, 18, TEXT, true));
        if (!hint.isEmpty()) box.addView(label(hint, 13, MUTED, false));
        final StringBuilder digits = new StringBuilder();
        TextView dots = label("", 34, TEXT, true);
        dots.setGravity(Gravity.CENTER);
        dots.setLetterSpacing(0.3f);
        dots.setBackground(rounded(INSET, LINE, 12));
        dots.setContentDescription("PIN");
        LinearLayout.LayoutParams dp0 = new LinearLayout.LayoutParams(-1, dp(72));
        dp0.topMargin = dp(16);
        box.addView(dots, dp0);
        TextView ok = button("OK", true);
        Runnable redraw = () -> {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < digits.length(); i++) sb.append('●');
            dots.setText(digits.length() == 0 ? "" : sb);
            boolean ready = digits.length() >= PinStore.MIN_DIGITS;
            ok.setEnabled(ready);
            ok.setAlpha(ready ? 1f : 0.4f);
        };
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "C", "0", "⌫"};
        LinearLayout pad = column();
        for (int r = 0; r < 4; r++) {
            LinearLayout keyRow = row();
            for (int c = 0; c < 3; c++) {
                final String key = keys[r * 3 + c];
                TextView k = label(key, 26, key.matches("[0-9]") ? TEXT : MUTED, true);
                k.setGravity(Gravity.CENTER);
                k.setBackground(rounded(RAISED, LINE, 14));
                k.setContentDescription(key.equals("C") ? "clear" : key.equals("⌫") ? "backspace" : key);
                k.setOnClickListener(v -> {
                    if (key.equals("C")) digits.setLength(0);
                    else if (key.equals("⌫")) { if (digits.length() > 0) digits.setLength(digits.length() - 1); }
                    else if (digits.length() < PinStore.MAX_DIGITS) digits.append(key);
                    redraw.run();
                });
                LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(0, dp(76), 1f);
                if (c > 0) kp.leftMargin = dp(12);
                keyRow.addView(k, kp);
            }
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.topMargin = dp(12);
            pad.addView(keyRow, rp);
        }
        box.addView(pad, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout buttons = row();
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dialog.dismiss());
        ok.setOnClickListener(v -> {
            String pin = digits.toString();
            dialog.dismiss();
            callback.onPin(pin);
        });
        buttons.addView(cancel, new LinearLayout.LayoutParams(0, dp(60), 1f));
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(0, dp(60), 1f);
        op.leftMargin = dp(12);
        buttons.addView(ok, op);
        LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(-1, -2);
        buttonsParams.topMargin = dp(18);
        box.addView(buttons, buttonsParams);
        redraw.run();
        dialog.setContentView(box, new ViewGroup.LayoutParams(dp(460), -2));
        dialog.getWindow().setBackgroundDrawable(rounded(PANEL, LINE, 14));
        dialog.show();
    }

    private void showQr() {
        if ("-".equals(currentTarget)) { say("No IP to build a QR from", WARN); return; }
        String content = "adb connect " + currentTarget;
        final Bitmap bitmap;
        try {
            bitmap = qrBitmap(content, 720);
        } catch (WriterException e) {
            say("QR failed: " + e.getMessage(), BAD);
            return;
        }
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        box.addView(label("Scan to copy the command", 18, TEXT, true));
        ImageView image = new ImageView(this);
        image.setImageBitmap(bitmap);
        image.setBackgroundColor(Color.WHITE);
        image.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(dp(380), dp(380));
        imageParams.topMargin = dp(14);
        box.addView(image, imageParams);
        TextView text = label(content, 16, MUTED, false);
        text.setPadding(0, dp(12), 0, dp(12));
        box.addView(text);
        TextView close = button("Close", true);
        close.setOnClickListener(v -> dialog.dismiss());
        box.addView(close);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PANEL);
        bg.setStroke(1, LINE);
        bg.setCornerRadius(dp(14));
        dialog.setContentView(box, new ViewGroup.LayoutParams(dp(520), -2));
        dialog.getWindow().setBackgroundDrawable(bg);
        dialog.show();
    }

    private static Bitmap qrBitmap(String text, int size) throws WriterException {
        BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size);
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) pixels[y * size + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
        }
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size);
        return bitmap;
    }

    private void runToggle(final boolean wantOn) {
        if (busy) return;
        busy = true;
        adbSwitch.setEnabled(false);
        say((wantOn ? "Turning on" : "Turning off") + " ADB wireless…", MUTED);
        new Thread(() -> {
            String command = wantOn ? WirelessAdb.enableCommand() : WirelessAdb.disableCommand();
            boolean accepted = false;
            String error = null;
            History.add(MainActivity.this, "→ GMW :57577 sending: turn " + (wantOn ? "on" : "off") + " ADB");
            try {
                accepted = GmwClient.send(command);
            } catch (Exception e) {
                error = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            History.add(MainActivity.this, accepted ? "← GMW replied ACK1 (accepted, not yet a result)" : "✗ GMW did not accept: " + error);
            final long probeStart = System.currentTimeMillis();
            // GMW only says "accepted": confirm by probing the listener, which needs a moment for the adbd restart.
            boolean verified = false;
            if (accepted) {
                for (int i = 0; i < 20 && !verified; i++) {
                    sleep(300);
                    verified = GmwClient.isListening(GmwClient.HOST, WirelessAdb.PORT, 400) == wantOn;
                }
            }
            if (accepted) {
                History.add(MainActivity.this, (verified ? "✓ probed 127.0.0.1:5566 " + (wantOn ? "is now on" : "is now off")
                        + " after " + (System.currentTimeMillis() - probeStart) + " ms" : "? probe of 127.0.0.1:5566 saw no change in 6 s"));
            }
            final boolean ok = verified;
            final String detail = error;
            final boolean sent = accepted;
            runOnUiThread(() -> {
                busy = false;
                String action = wantOn ? "on" : "off";
                if (ok) {
                    say("ADB wireless turned " + action + " (verified)", OK);
                    int minutes = AdbSession.minutes(MainActivity.this);
                    addHistory(action + " · via GMW · " + WirelessAdb.PORT
                            + (wantOn && minutes > 0 ? " · auto-off in " + AutoOff.label(minutes) : ""));
                    if (wantOn) AdbSession.start(MainActivity.this); else AdbSession.stop(MainActivity.this);
                    if (wantOn) WatchdogReceiver.onSessionStart(MainActivity.this); else WatchdogReceiver.onSessionStop(MainActivity.this);
                } else if (sent) {
                    say("Command sent: turn " + action + ", but no effect seen yet. Try Refresh", WARN);
                    addHistory(action + " · sent but unverified");
                } else {
                    say("Could not send command: " + detail, BAD);
                    addHistory(action + " · failed (" + detail + ")");
                }
                refresh();
            });
        }).start();
    }

    private void copyTarget() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("adb", "adb connect " + currentTarget));
        say("Copied: adb connect " + currentTarget, MUTED);
    }

    private void say(String value, int color) {
        message.setText(value);
        message.setTextColor(color);
    }

    private void addHistory(String line) {
        History.add(this, line);
        renderHistory();
    }

    private void renderHistory() {
        String value = History.read(this);
        if (value.isEmpty()) { historyText.setText("No log yet"); lastLogKey = ""; return; }
        String[] lines = value.split("\n");
        int shown = Math.min(lines.length, 16);
        String key = lines.length + "|" + lines[0];
        if (key.equals(lastLogKey)) return;
        lastLogKey = key;
        historyText.setText(styledLog(lines, shown));
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }

    // ---- view helpers ------------------------------------------------------------------

    private int dp(int value) { return Math.round(value * density); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private TextView label(String value, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sp * density);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private View spacer() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        return v;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, 1));
        return v;
    }

    private View vline() {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        return v;
    }

    private LinearLayout card(String title) {
        LinearLayout c = column();
        c.setBackground(rounded(PANEL, LINE, 16));
        c.setPadding(dp(20), dp(16), dp(20), dp(18));
        TextView t = cap(title.toUpperCase(Locale.ROOT));
        t.setPadding(0, 0, 0, dp(12));
        c.addView(t);
        return c;
    }

    private TextView stat(LinearLayout strip, String key, String value) {
        LinearLayout box = column();
        box.setBackground(rounded(INSET, LINE, 12));
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        box.addView(label(key, 12, INK3, false));
        TextView v = label(value, 22, TEXT, true);
        v.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        v.setPadding(0, dp(6), 0, 0);
        box.addView(v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        if (strip.getChildCount() > 0) lp.leftMargin = dp(12);
        strip.addView(box, lp);
        return v;
    }

    private TextView pill(String value, int color) {
        TextView t = label(value, 12, color, false);
        t.setPadding(dp(10), dp(4), dp(10), dp(4));
        styleChip(t, color);
        return t;
    }

    private void styleChip(TextView t, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setStroke(1, color == MUTED ? LINE : color);
        bg.setCornerRadius(dp(20));
        t.setBackground(bg);
        t.setTextColor(color);
    }

    private TextView button(String value, boolean primary) {
        TextView t = label(value, 14, primary ? Color.parseColor("#1d0e03") : TEXT, primary);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setPadding(dp(18), dp(8), dp(18), dp(8));
        t.setBackground(primary ? rounded(ACCENT, ACCENT, 12) : rounded(RAISED, LINE, 12));
        return t;
    }

    private TextView navItem(String value, boolean active, String tag) {
        TextView t = label(value + (tag == null ? "" : "  ·  " + tag), 15, active ? TEXT : tag == null ? MUTED : INK3, false);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setMinHeight(dp(58));
        t.setGravity(Gravity.CENTER_VERTICAL);
        if (active) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(PANEL);
            bg.setStroke(1, LINE);
            bg.setCornerRadius(dp(12));
            t.setBackground(bg);
        }
        return t;
    }

    private LinearLayout.LayoutParams marginLeft(int leftDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(leftDp);
        return lp;
    }

    private LinearLayout.LayoutParams withMarginLeft(int width, int height, float weight, int leftDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height, weight);
        lp.leftMargin = dp(leftDp);
        return lp;
    }

    private LinearLayout.LayoutParams topMargin(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topDp);
        return lp;
    }

    /** Two-state toggle: [ OFF | ON ]. The lit half is the current state; a tap flips it. */
    final class PowerButton extends LinearLayout {
        private final TextView off;
        private final TextView on;
        private boolean checked;

        PowerButton(Context context) {
            super(context);
            setOrientation(HORIZONTAL);
            setPadding(dp(6), dp(6), dp(6), dp(6));
            off = half("OFF");
            on = half("ON");
            addView(off, new LinearLayout.LayoutParams(0, -1, 1f));
            addView(on, new LinearLayout.LayoutParams(0, -1, 1f));
            restyle();
        }

        private TextView half(String text) {
            TextView t = label(text, 22, MUTED, true);
            t.setGravity(Gravity.CENTER);
            return t;
        }

        void setChecked(boolean value) { checked = value; restyle(); }
        boolean isChecked() { return checked; }

        @Override public void setEnabled(boolean enabled) { super.setEnabled(enabled); restyle(); }

        @Override public void setPressed(boolean pressed) {
            super.setPressed(pressed);
            animate().scaleX(pressed ? 0.97f : 1f).scaleY(pressed ? 0.97f : 1f).setDuration(120).start();
        }

        private void restyle() {
            if (off == null) return;
            setBackground(rounded(INSET, LINE, 20));
            off.setBackground(checked ? null : rounded(RAISED, Color.parseColor("#3a3a34"), 15));
            off.setTextColor(checked ? INK3 : TEXT);
            on.setBackground(checked ? rounded(ACCENT, ACCENT, 15) : null);
            on.setTextColor(checked ? Color.parseColor("#1d0e03") : INK3);
            setAlpha(busy || !isEnabled() ? 0.45f : 1f);
            setContentDescription("ADB " + (checked ? "ON" : "OFF") + (busy ? " (working)" : !isEnabled() ? " (GMW not ready)" : ""));
        }
    }

    /** Thin progress track for the auto-off countdown. */
    final class BarView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float fraction;

        BarView(Context context) { super(context); }

        void setFraction(float value) {
            float f = Math.max(0f, Math.min(1f, value));
            if (f != fraction) { fraction = f; invalidate(); }
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            paint.setColor(RAISED);
            canvas.drawRoundRect(new RectF(0, 0, w, h), h / 2, h / 2, paint);
            if (fraction > 0) {
                paint.setColor(ACCENT);
                canvas.drawRoundRect(new RectF(0, 0, w * fraction, h), h / 2, h / 2, paint);
            }
        }
    }

    /** Ring countdown: dim track plus an accent arc that shrinks with the remaining code life. */
    final class RingView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private long remaining;

        RingView(Context context) {
            super(context);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(12));
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        void setRemaining(long ms) {
            if (ms != remaining) { remaining = ms; invalidate(); }
        }

        @Override protected void onDraw(Canvas canvas) {
            float pad = dp(12) / 2f + 1;
            RectF r = new RectF(pad, pad, getWidth() - pad, getHeight() - pad);
            paint.setColor(LINE);
            canvas.drawOval(r, paint);
            float sweep = RemoteCode.sweepDegrees(remaining);
            if (sweep > 0) {
                paint.setColor(ACCENT);
                canvas.drawArc(r, -90, sweep, false, paint);
            }
        }
    }

    /** iOS-style switch drawn by hand, same look as the mockup. */
    static final class SwitchView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean checked;
        boolean accent;

        SwitchView(Context context) { super(context); }

        void setChecked(boolean value) { checked = value; invalidate(); }
        boolean isChecked() { return checked; }

        @Override public void setEnabled(boolean enabled) { super.setEnabled(enabled); setAlpha(enabled ? 1f : 0.45f); }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            paint.setColor(checked ? (accent ? ACCENT : OK) : LINE);
            canvas.drawRoundRect(new RectF(0, 0, w, h), h / 2, h / 2, paint);
            paint.setColor(accent ? (checked ? Color.parseColor("#131312") : MUTED) : TEXT);
            float r = h / 2 - h * 0.1f;
            float cx = checked ? w - h / 2 : h / 2;
            canvas.drawCircle(cx, h / 2, r, paint);
        }
    }
}
