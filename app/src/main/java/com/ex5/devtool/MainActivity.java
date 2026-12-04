package com.ex5.devtool;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.app.Activity;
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
import android.view.Gravity;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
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
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** ADB Center, System, Tasks, Signals, Files and Remote pages. Built entirely in code: no resource files. */
public class MainActivity extends Activity {
    private static final int BG = Color.parseColor("#131312");
    private static final int PANEL = Color.parseColor("#1b1b19");
    private static final int LINE = Color.parseColor("#2c2c28");
    private static final int TEXT = Color.parseColor("#ecebe5");
    private static final int MUTED = Color.parseColor("#aeaba1");
    private static final int OK = Color.parseColor("#8fbf8a");
    private static final int BAD = Color.parseColor("#e5484d");
    private static final int WARN = Color.parseColor("#d29922");
    private static final int ACCENT = Color.parseColor("#5aa2ff");
    private static final int RAISED_LINE = Color.parseColor("#3a3a34");
    private static final int ON_ACCENT = Color.parseColor("#131312");   // same dark text as the blue mock
    private static final int KOFI = Color.parseColor("#6fcdf5");   // Ko-fi button text; border is KOFI at ~0.53
    /** Rail pages, top to bottom. */
    private static final int P_ADB = 0, P_SYS = 1, P_TASKS = 2, P_SIGNALS = 3, P_FILES = 4, P_LOG = 5, P_REMOTE = 6, P_APPS = 7, P_RISKY = 8, P_ABOUT = 9;
    private static final int INSET = Color.parseColor("#0d0d0c");
    private static final int RAISED = Color.parseColor("#24241f");
    private static final int INK3 = Color.parseColor("#77746b");
    private static final int INK4 = Color.parseColor("#4d4b45");
    private static final int USB_OK = Color.parseColor("#7fe0a0");   // USB drive: used space, badge, move button
    /** Motion (design/ui/motion/motion-v1.html): ease-out curve shared by every UI animation. */
    private static final TimeInterpolator EASE = new PathInterpolator(0.2f, 0.8f, 0.2f, 1f);
    private static final int FLASH = alpha(ACCENT, 0x73); // value-changed flash, accent at ~0.45

    private float density;
    private TextView statAdb;          // big "On" / "Off"
    private View adbDot;               // filled green dot while on, hollow while off
    private TextView adbHeadStatus;    // the page header sentence
    private TextView connectAddress;
    private TextView connectCommand;
    private View adbConnect;           // QR + address block, dimmed while ADB is off
    private TextView message;          // result line under the big state (say)
    private LinearLayout historyList;  // Recent activity rows
    private int historyFit = 5;        // whole rows that fit the card, 5 at most
    private PowerButton adbSwitch;
    private TextView bandSub;          // PIN state under "Off"
    private TextView timerCap;
    private BarView countdownBar;
    private TextView adbNote;          // amber risk note while on, calm grey note while off
    private View dotGmw, dotVhal, dotRemote;
    private TextView stGmw, stVhal, stRemote;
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
    private String currentTarget = "-";
    // shared date formatters (UI thread only – SimpleDateFormat is not thread-safe)
    private final SimpleDateFormat fmtTime = new SimpleDateFormat("HH:mm:ss", Locale.US);
    private final SimpleDateFormat fmtDate = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);

    // pages and live state
    private final TextView[] navs = new TextView[10];
    private View filesPage;
    private View adbPage, remotePage, logPage;
    private View statusPage, tasksPage;
    private int currentPage;
    private boolean resumed;
    private final Handler ticker = new Handler(Looper.getMainLooper());
    private int tickCount;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateCountdown();
            // every 5 s re-read ADB state: a watchdog revive or a drop elsewhere must show up without a tap
            if (++tickCount % 5 == 0 && !busy) refresh();
            if (tickCount % 10 == 0 && gmwUp) new Thread(() -> MonitorRunner.sample(MainActivity.this)).start();
            if (currentPage == P_SYS) tickSystem();
            if (currentPage == P_TASKS) tickTasks();
            if (currentPage == P_SIGNALS) updateSignalPage();
            if (currentPage == P_LOG) tickLog();
            if (currentPage == P_RISKY) paintRisky();
            if (currentPage == P_APPS) paintAppsHead();   // gear words in the header follow the cached VHAL state
            checkShareIdle();
            if (currentPage == P_REMOTE || remoteHost != null) paintRemote();
            ticker.postDelayed(this, 1000);
        }
    };
    private VhalStream vhal;
    private volatile boolean vhalConnected;
    private String persistValue;
    private boolean gmwUp;
    private long autoOffKickedUntil;
    private TextView statCountdown;
    private SwitchView persistSwitch;
    private SwitchView watchdogSwitch;
    private TextView watchdogHint;
    private TextView persistHint;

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
        resumed = true;
        startGraphFrames();
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;   // graph glide and ring sweep stop drawing frames; short animations jump to their end
        for (View v : pageViews()) { v.animate().cancel(); v.setAlpha(1f); v.setTranslationY(0f); }
        remoteCodeText.animate().cancel();
        remoteCodeText.setText(codeTarget);
        remoteCodeText.setAlpha(1f);
    }

    /** Animators honour the system animator duration scale; "Remove animations" turns them off. */
    private static boolean animsOn() { return ValueAnimator.areAnimatorsEnabled(); }

    /** Dialog content fades in with a slight scale (160 ms). */
    private void showAnimated(Dialog dialog) {
        dialog.show();
        View v = dialog.getWindow().getDecorView();
        v.animate().cancel();
        if (!animsOn()) { v.setAlpha(1f); v.setScaleX(1f); v.setScaleY(1f); return; }
        v.setAlpha(0f);
        v.setScaleX(0.96f);
        v.setScaleY(0.96f);
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(EASE).start();
    }

    /** Closing is faster than opening: fade out in 100 ms, then the real dismiss (listeners run as before). */
    private void dismissAnimated(Dialog dialog) {
        if (dialog == null || !dialog.isShowing()) return;
        View v = dialog.getWindow().getDecorView();
        v.animate().cancel();
        if (!animsOn() || isFinishing() || isDestroyed()) { dialog.dismiss(); return; }
        v.animate().alpha(0f).setDuration(100).setInterpolator(EASE).withEndAction(() -> {
            if (dialog.isShowing() && !isDestroyed()) dialog.dismiss();
        }).start();
    }

    @Override
    protected void onStart() {
        super.onStart();
        vhal = new VhalStream(VhalStream.HOST, VhalStream.PORT, new VhalStream.Listener() {
            @Override public void onValue(VhalCodec.Value value) {
                signals.update(value, System.currentTimeMillis());
                drive.onValue(value);
            }
            @Override public void onConnected(boolean connected) {
                if (connected != vhalConnected) History.add(MainActivity.this, connected ? "VHAL :40004 connected" : "VHAL :40004 lost / not found");
                vhalConnected = connected;
                drive.onConnected(connected);
            }
        });
        vhal.start();
        if (apvpMode && apvpConfig != null) startApvp();
        if (adaptMode && currentPage == P_SIGNALS) startAdapt();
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
        stopAdapt();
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
        LinearLayout statusMain = column();
        pages.addView(statusMain, new FrameLayout.LayoutParams(-1, -1));
        statusMain.setVisibility(View.GONE);
        statusPage = statusMain;
        buildSystemPage(statusMain);
        LinearLayout tasksMain = column();
        pages.addView(tasksMain, new FrameLayout.LayoutParams(-1, -1));
        tasksMain.setVisibility(View.GONE);
        tasksPage = tasksMain;
        buildTasksPage(tasksMain);
        LinearLayout signalMain = column();
        signalMain.setPadding(dp(20), dp(16), dp(20), dp(16));
        pages.addView(signalMain, new FrameLayout.LayoutParams(-1, -1));
        signalMain.setVisibility(View.GONE);
        signalPage = signalMain;
        buildSignalPage(signalMain);
        LinearLayout filesMain = row();
        pages.addView(filesMain, new FrameLayout.LayoutParams(-1, -1));
        filesMain.setVisibility(View.GONE);
        filesPage = filesMain;
        buildFilesPage(filesMain);
        LinearLayout logMain = column();
        pages.addView(logMain, new FrameLayout.LayoutParams(-1, -1));
        logMain.setVisibility(View.GONE);
        logPage = logMain;
        buildLogPage(logMain);
        LinearLayout remoteMain = column();
        remoteMain.setPadding(dp(24), dp(22), dp(24), dp(22));
        pages.addView(remoteMain, new FrameLayout.LayoutParams(-1, -1));
        remoteMain.setVisibility(View.GONE);
        remotePage = remoteMain;
        buildRemotePage(remoteMain);
        LinearLayout appsMain = column();
        pages.addView(appsMain, new FrameLayout.LayoutParams(-1, -1));
        appsMain.setVisibility(View.GONE);
        appsPage = appsMain;
        buildAppsPage(appsMain);
        LinearLayout riskyMain = column();
        pages.addView(riskyMain, new FrameLayout.LayoutParams(-1, -1));
        riskyMain.setVisibility(View.GONE);
        riskyPage = riskyMain;
        buildRiskyPage(riskyMain);
        LinearLayout aboutMain = row();
        pages.addView(aboutMain, new FrameLayout.LayoutParams(-1, -1));
        aboutMain.setVisibility(View.GONE);
        aboutPage = aboutMain;
        buildAboutPage(aboutMain);

        // driver side (right-hand drive): the rail sits on the right, grouped as in design/ui/v4/_rail.html.
        // Height at the car's 668 dp window: 26 padding + 36 brand + 3 captions (~64) + 10 x 48 items + 8 gap + footer.
        LinearLayout rail = column();
        rail.setBackgroundColor(PANEL);
        rail.setPadding(dp(12), dp(14), dp(12), dp(12));
        LinearLayout brandRow = row();
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        brandRow.setPadding(dp(8), 0, 0, dp(8));
        ImageView brand = new ImageView(this);
        brand.setImageResource(R.mipmap.ic_launcher);
        brandRow.addView(brand, new LinearLayout.LayoutParams(dp(28), dp(28)));
        brandRow.addView(label("EX5 Dev Tool", 17, TEXT, true), marginLeft(10));
        rail.addView(brandRow);
        navs[P_ADB] = navItem("ADB", true, null);
        navs[P_SYS] = navItem("System", false, null);
        navs[P_TASKS] = navItem("Tasks", false, null);
        navs[P_SIGNALS] = navItem("Signals", false, null);
        navs[P_FILES] = navItem("Files", false, null);
        navs[P_LOG] = navItem("Log", false, null);
        navs[P_REMOTE] = navItem("Remote", false, null);
        navs[P_APPS] = navItem("Apps", false, null);
        navs[P_RISKY] = navItem("Risky actions", false, null);
        navs[P_ABOUT] = navItem("About", false, null);
        // groups Connect / Look / Manage, then About; the page ids stay as they are, only the order on screen changes
        int[] railOrder = {P_ADB, P_REMOTE, P_SYS, P_TASKS, P_SIGNALS, P_LOG, P_APPS, P_FILES, P_RISKY, P_ABOUT};
        for (int i : railOrder) {
            if (i == P_ADB) rail.addView(railCaption("Connect"), railCaptionLp(2));
            else if (i == P_SYS) rail.addView(railCaption("Look"), railCaptionLp(8));
            else if (i == P_APPS) rail.addView(railCaption("Manage"), railCaptionLp(8));
            else if (i == P_ABOUT) rail.addView(new View(this), new LinearLayout.LayoutParams(1, dp(8)));
            final int page = i;
            navs[i].setOnClickListener(v -> showPage(page));
            rail.addView(navs[i], new LinearLayout.LayoutParams(-1, dp(48)));
        }
        rail.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        railFoot = label(footText(false, false, -1), 12, INK3, false);
        railFoot.setPadding(dp(10), 0, 0, 0);
        railFoot.setLineSpacing(0, 1.25f);
        rail.addView(railFoot);
        screen.addView(vline(), new LinearLayout.LayoutParams(1, -1));
        screen.addView(rail, new LinearLayout.LayoutParams(dp(212), -1));
        return screen;
    }

    // ---- ADB page (design/ui/v4/adb.html): header sentence, main card, Settings, Recent activity ----------

    private View buildConsole() {
        LinearLayout main = column();
        main.setPadding(dp(24), dp(16), dp(24), dp(20));
        adbHeadStatus = label("", 15, MUTED, false);
        main.addView(pageHeader("ADB", adbHeadStatus));
        LinearLayout grid = row();
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, 0, 1f);
        gp.topMargin = dp(12);
        main.addView(grid, gp);
        grid.addView(buildAdbMain(), new LinearLayout.LayoutParams(0, -1, 1.45f));
        LinearLayout side = column();
        grid.addView(side, withMarginLeft(0, -1, 1f, 16));
        side.addView(buildSettings());
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, 0, 1f);
        sp.topMargin = dp(16);
        side.addView(buildActivity(), sp);
        return main;
    }

    /** v4 page header: title plus one plain status sentence on the same line. */
    private LinearLayout pageHeader(String title, TextView status) {
        LinearLayout h = row();
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setMinimumHeight(dp(44));
        h.addView(label(title, 26, TEXT, true));
        status.setSingleLine(true);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        h.addView(status, withMarginLeft(0, -2, 1f, 16));
        return h;
    }

    /** Main card: the switch, the auto-off timer, the connect info and one risk note. */
    private View buildAdbMain() {
        LinearLayout c = column();
        c.setBackground(rounded(PANEL, LINE, 16));
        c.setPadding(dp(22), dp(16), dp(22), dp(18));
        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout state = column();
        state.addView(cap("WIRELESS ADB"));
        LinearLayout big = row();
        big.setGravity(Gravity.CENTER_VERTICAL);
        adbDot = new View(this);
        big.addView(adbDot, new LinearLayout.LayoutParams(dp(18), dp(18)));
        statAdb = label("\u2026", 40, TEXT, true);
        big.addView(statAdb, marginLeft(12));
        state.addView(big, topMargin(2));
        bandSub = label("", 13, MUTED, false);
        state.addView(bandSub);
        message = label("", 13, MUTED, false);
        message.setVisibility(View.GONE);
        state.addView(message);
        top.addView(state, new LinearLayout.LayoutParams(0, -2, 1f));
        adbSwitch = new PowerButton(this);
        adbSwitch.setOnClickListener(v -> toggle());
        top.addView(adbSwitch, new LinearLayout.LayoutParams(dp(228), dp(76)));
        c.addView(top);

        LinearLayout timer = row();
        timer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tl = column();
        timerCap = label("Auto-off", 13, MUTED, false);
        tl.addView(timerCap);
        statCountdown = label("\u2014", 30, TEXT, true);
        statCountdown.setSingleLine(true);
        tl.addView(statCountdown);
        timer.addView(tl, new LinearLayout.LayoutParams(0, -2, 1f));
        timer.addView(timerSeg(), marginLeft(12));
        c.addView(timer, topMargin(16));
        countdownBar = new BarView(this);
        countdownBar.fill = OK;
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, dp(8));
        bl.topMargin = dp(12);
        c.addView(countdownBar, bl);
        c.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));

        LinearLayout conn = row();
        conn.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout qrCol = column();
        qrCol.setGravity(Gravity.CENTER_HORIZONTAL);
        qrImage = new ImageView(this);
        qrImage.setBackground(rounded(Color.WHITE, Color.WHITE, 10));
        qrImage.setPadding(dp(8), dp(8), dp(8), dp(8));
        qrImage.setOnClickListener(v -> showQr());
        qrImage.setContentDescription("QR for adb connect, tap to enlarge");
        qrCol.addView(qrImage, new LinearLayout.LayoutParams(dp(150), dp(150)));
        TextView tap = label("Tap to enlarge", 12, INK3, false);
        tap.setPadding(0, dp(4), 0, 0);
        tap.setGravity(Gravity.CENTER_HORIZONTAL);   // the column stretches it to the QR width
        qrCol.addView(tap);
        conn.addView(qrCol);
        LinearLayout t = column();
        t.setPadding(dp(22), 0, 0, 0);
        t.addView(label("Connect from a PC", 13, MUTED, false));
        connectAddress = label("-", 26, TEXT, true);
        connectAddress.setSingleLine(true);
        t.addView(connectAddress, topMargin(4));
        connectCommand = label("adb connect -", 12, INK3, false);
        connectCommand.setTypeface(Typeface.MONOSPACE);
        connectCommand.setSingleLine(true);
        t.addView(connectCommand, topMargin(2));
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        TextView copy = button("Copy command", false);
        copy.setOnClickListener(v -> copyTarget());
        buttons.addView(copy);
        TextView refresh = ghostButton("\u21bb Refresh");
        refresh.setOnClickListener(v -> refresh());
        buttons.addView(refresh, marginLeft(8));
        t.addView(buttons, topMargin(14));
        conn.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        adbConnect = conn;
        c.addView(conn);
        c.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));

        adbNote = label("", 13, MUTED, false);
        adbNote.setGravity(Gravity.CENTER_VERTICAL);
        adbNote.setMinHeight(dp(48));
        adbNote.setPadding(dp(16), dp(8), dp(16), dp(8));
        c.addView(adbNote, topMargin(12));
        return c;
    }

    private View buildSettings() {
        LinearLayout s = column();
        s.setBackground(rounded(PANEL, LINE, 16));
        s.setPadding(dp(22), dp(6), dp(16), dp(8));
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(cap("SETTINGS"), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView details = ghostButton("\u25b8 Details");
        details.setOnClickListener(v -> showAdbDetails());
        head.addView(details);
        s.addView(head);
        View[] rows = {persistRow(), watchdogRow(), verifierRow(), pinRow()};
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) s.addView(divider());
            s.addView(rows[i], new LinearLayout.LayoutParams(-1, dp(58)));
        }
        return s;
    }

    /** Recent activity: the newest history lines (whole rows only, 5 at most), All = full log, Clear = confirm. */
    private View buildActivity() {
        LinearLayout c = column();
        c.setBackground(rounded(PANEL, LINE, 16));
        c.setPadding(dp(22), dp(8), dp(16), dp(14));
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(cap("RECENT ACTIVITY"), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView all = button("All", false);
        all.setOnClickListener(v -> showLogDialog());
        head.addView(all);
        TextView clear = ghostButton("Clear");
        clear.setOnClickListener(v -> confirmAdb("Clear the activity log?",
                new String[] {"Deletes every event this app has recorded. The full log is cleared too."},
                null, null, null, "Clear", () -> { History.clear(this); lastLogKey = ""; renderHistory(); }));
        head.addView(clear, marginLeft(4));
        c.addView(head);
        historyList = column();
        historyList.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int fit = Math.max(1, Math.min(5, (b - t) / dp(36)));
            if (fit != historyFit) { historyFit = fit; lastLogKey = ""; v.post(this::renderHistory); }
        });
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, 0, 1f);
        hl.topMargin = dp(4);
        c.addView(historyList, hl);
        LinearLayout strip = row();
        strip.setGravity(Gravity.CENTER_VERTICAL);
        View[] dots = new View[3];
        TextView[] names = new TextView[3];
        for (int i = 0; i < 3; i++) {
            dots[i] = new View(this);
            strip.addView(dots[i], withMarginLeft(dp(8), dp(8), 0f, i == 0 ? 0 : 14));
            names[i] = label("", 13, MUTED, false);
            names[i].setSingleLine(true);
            strip.addView(names[i], marginLeft(7));
        }
        dotGmw = dots[0]; dotVhal = dots[1]; dotRemote = dots[2];
        stGmw = names[0]; stVhal = names[1]; stRemote = names[2];
        c.addView(strip, topMargin(8));
        renderHistory();
        return c;
    }

    /** Text-only button for secondary actions (Refresh, Clear, Details): no frame, still 48 dp tall. */
    private TextView ghostButton(String value) {
        TextView t = label(value, 14, MUTED, false);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setPadding(dp(12), 0, dp(12), 0);
        return t;
    }

    /** Small safety tag such as "On: PIN" (BRIEF rule 7), shown instead of a hint sentence. */
    private TextView needTag(String value) {
        TextView t = label(value, 12, INK3, false);
        t.setPadding(dp(6), dp(1), dp(6), dp(2));
        t.setBackground(rounded(INSET, RAISED_LINE, 6));
        return t;
    }

    /** Filled green dot = on / ready, hollow grey ring = off. */
    private void setStateDot(View dot, boolean on) {
        Object tag = dot.getTag();
        if (tag instanceof Boolean && (Boolean) tag == on) return;
        dot.setTag(on);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        if (on) g.setColor(OK); else g.setStroke(dp(2), INK3);
        dot.setBackground(g);
    }

    private LinearLayout timerSeg() {
        LinearLayout seg = row();
        seg.setBackground(rounded(INSET, LINE, 12));
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        timerSegs = new TextView[AutoOff.CHOICES.length];
        for (int i = 0; i < timerSegs.length; i++) {
            final int minutes = AutoOff.CHOICES[i];
            TextView t = label(minutes <= 0 ? "Never" : minutes + " min", 14, MUTED, false);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> {
                AdbSession.setMinutes(this, minutes);
                AdbSession.restartIfRunning(this);
                styleSegs();
                updateCountdown();
            });
            timerSegs[i] = t;
            seg.addView(t, new LinearLayout.LayoutParams(dp(72), dp(48)));
        }
        styleSegs();
        return seg;
    }

    private void styleSegs() {
        int current = AdbSession.minutes(this);
        for (int i = 0; i < timerSegs.length; i++) {
            boolean on = AutoOff.CHOICES[i] == current;
            timerSegs[i].setBackground(on ? rounded(RAISED, RAISED_LINE, 9) : null);
            timerSegs[i].setTextColor(on ? TEXT : MUTED);
        }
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

    // ---- Dialog helpers (D1) ---------------------------------------------------

    /** New dialog with the app theme; no title bar. */
    private Dialog newDialog() {
        return new Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
    }

    /** Dialog content column: 24/20/24/20 dp padding, title at 18 sp TEXT bold. */
    private LinearLayout dialogBox(String title) {
        LinearLayout box = column();
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        box.addView(label(title, 18, TEXT, true));
        return box;
    }

    /** Sets bg to rounded(PANEL,LINE,14), content view to widthDp x wrap_content, then shows. */
    private void showDialog(Dialog d, View box, int widthDp) {
        d.getWindow().setBackgroundDrawable(rounded(PANEL, LINE, 14));
        d.setContentView(box, new ViewGroup.LayoutParams(dp(widthDp), -2));
        showAnimated(d);
    }

    // ---- QR image helper (D2) --------------------------------------------------

    /** White-background QR image with standard 12 dp padding; caller adds layout params. */
    private ImageView qrImage(Bitmap bm) {
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(bm);
        iv.setBackgroundColor(Color.WHITE);
        iv.setPadding(dp(12), dp(12), dp(12), dp(12));
        return iv;
    }

    // ---- ListView helper (D6) --------------------------------------------------

    /** ListView with 1 dp LINE divider (the identical setup in Signals, Files and ADAPT). */
    private ListView lineList() {
        ListView list = new ListView(this);
        list.setDividerHeight(1);
        list.setDivider(new android.graphics.drawable.ColorDrawable(LINE));
        return list;
    }

    private void showLogDialog() {
        Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label("Full log", 20, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(label("Last 200 events \u00b7 newest first", 13, MUTED, false));
        box.addView(head);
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
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, dp(430));   // fits the car's ~668 dp window
        sl.topMargin = dp(12);
        box.addView(scroll, sl);
        TextView close = button("Close", true);
        close.setOnClickListener(v -> dismissAnimated(dialog));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
        cl.topMargin = dp(14);
        cl.gravity = Gravity.END;
        box.addView(close, cl);
        showDialog(dialog, box, 900);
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

    // ---- Log page (design/ui/v4/log.html): logcat viewer, header actions, one Filter dialog, slim recording strip ---------------------------------

    private static final int LOG_KEEP = 5000;        // lines kept in memory for the view
    private static final int LOG_READ = 256 * 1024;  // most bytes read from the log file per tick
    private boolean logVisible, logPaused, logRecOn;
    private long logOpenMs, logRecBytes, logRecSince;
    private final java.util.ArrayDeque<Logcat.Line> logLines = new java.util.ArrayDeque<>();
    private final Logcat.Filter logFilter = new Logcat.Filter();
    private final List<Logcat.Line> logShown = new ArrayList<>();
    private BaseAdapter logAdapter;
    private ListView logList;
    private TextView logStatus, logPauseBtn, logFilterSum, logRecTitle, logRecInfo, logHint, logErrorText;
    private LinearLayout logErrorRow;
    /** Lines the user tapped open (by identity; cleared with the view). */
    private final Set<Logcat.Line> logExpanded = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private SwitchView logRecSwitch;
    private BarView logRecBar;
    private String logError, logNote;
    // worker-thread state (statsExec only)
    private Logcat.Tail logTail;
    private boolean logTailRec;
    private long logStartMs;

    private File logsDir() {
        File d = new File(getExternalFilesDir(null), Logcat.DIR);
        d.mkdirs();
        return d;
    }

    private File savedLogsDir() { return new File(logsDir(), "saved"); }

    /** Root-side path of the app's external files dir (what GMW scripts write into). */
    private String appRootDir() {
        return "/data/media/" + myUser() + "/Android/data/" + getPackageName() + "/files";
    }

    private void buildLogPage(LinearLayout main) {
        main.setPadding(dp(24), dp(16), dp(24), dp(20));
        logStatus = label("", 15, MUTED, false);
        LinearLayout head = pageHeader("Log", logStatus);
        logPauseBtn = button("Pause", false);
        logPauseBtn.setOnClickListener(v -> { logPaused = !logPaused; paintLog(); });
        head.addView(logPauseBtn, marginLeft(12));
        TextView clear = button("Clear view", false);
        // the view only: the car's own log is untouched
        clear.setOnClickListener(v -> { logLines.clear(); logExpanded.clear(); logNote = null; paintLog(); });
        head.addView(clear, marginLeft(12));
        TextView save = button("Save\u2026", true);
        save.setOnClickListener(v -> showLogSave());
        head.addView(save, marginLeft(12));
        main.addView(head);

        LinearLayout c = column();
        c.setBackground(rounded(PANEL, LINE, 16));
        c.setPadding(dp(20), dp(16), dp(20), dp(6));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, 0, 1f);
        cp.topMargin = dp(12);
        main.addView(c, cp);

        LinearLayout tb = row();
        tb.setGravity(Gravity.CENTER_VERTICAL);
        EditText search = searchBox("Search text, tag or PID");
        search.addTextChangedListener(afterChange(() -> { logFilter.query = search.getText().toString(); paintLog(); }));
        tb.addView(search, new LinearLayout.LayoutParams(0, dp(48), 1f));
        // one Filter button (levels + tags in a dialog); its text says what is filtered
        LinearLayout fb = row();
        fb.setGravity(Gravity.CENTER_VERTICAL);
        fb.setMinimumHeight(dp(48));
        fb.setPadding(dp(18), 0, dp(14), 0);
        fb.setBackground(rounded(RAISED, RAISED_LINE, 12));
        fb.addView(label("Filter", 15, TEXT, true));
        logFilterSum = label("", 13, MUTED, false);
        logFilterSum.setSingleLine(true);
        logFilterSum.setEllipsize(android.text.TextUtils.TruncateAt.END);
        logFilterSum.setMaxWidth(dp(300));
        fb.addView(logFilterSum, marginLeft(10));
        fb.addView(label("\u25be", 13, INK3, false), marginLeft(10));
        fb.setClickable(true);
        fb.setOnClickListener(v -> showLogFilter());
        tb.addView(fb, marginLeft(12));
        c.addView(tb);

        // rule 9: "Log not coming: …" + one Retry
        logErrorRow = row();
        logErrorRow.setGravity(Gravity.CENTER_VERTICAL);
        logErrorRow.setMinimumHeight(dp(48));
        logErrorRow.setPadding(dp(16), 0, dp(6), 0);
        logErrorRow.setBackground(rounded(RAISED, RAISED_LINE, 12));
        logErrorText = label("", 14, WARN, false);
        logErrorRow.addView(logErrorText, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView retry = ghostButton("Retry");
        retry.setTextColor(TEXT);
        retry.setOnClickListener(v -> {
            logError = null;
            statsExec.execute(() -> { logTail = null; logStartMs = 0; });
            paintLog();
            tickLog();
        });
        logErrorRow.addView(retry);
        logErrorRow.setVisibility(View.GONE);
        c.addView(logErrorRow, topMargin(10));

        logList = new ListView(this);
        logList.setDivider(null);
        logList.setTranscriptMode(ListView.TRANSCRIPT_MODE_NORMAL);   // follows new lines only while at the bottom
        logList.setStackFromBottom(true);
        logAdapter = new BaseAdapter() {
            @Override public int getCount() { return logShown.size(); }
            @Override public Object getItem(int i) { return logShown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View convert, ViewGroup parent) {
                View v = convert != null && convert.getTag() instanceof LogHolder ? convert : makeLogRow();
                bindLogRow((LogHolder) v.getTag(), i);
                return v;
            }
        };
        logList.setAdapter(logAdapter);
        logList.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= logShown.size()) return;
            Logcat.Line l = logShown.get(position);
            if (!logExpanded.remove(l)) {
                if (logExpanded.size() >= 200) logExpanded.clear();
                logExpanded.add(l);
            }
            logAdapter.notifyDataSetChanged();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1f);
        lp.topMargin = dp(10);
        c.addView(logList, lp);
        logHint = label("", 13, INK3, false);
        logHint.setGravity(Gravity.END);
        logHint.setSingleLine(true);
        logHint.setPadding(0, dp(4), dp(8), dp(4));
        c.addView(logHint, new LinearLayout.LayoutParams(-1, -2));

        // recording strip: one slim card (switch, title, one-line hint, state on the right)
        LinearLayout rec = row();
        rec.setGravity(Gravity.CENTER_VERTICAL);
        rec.setBackground(rounded(PANEL, LINE, 16));
        rec.setPadding(dp(14), dp(6), dp(20), dp(6));
        logRecSwitch = new SwitchView(this);
        logRecSwitch.setOnClickListener(v -> toggleLogRecord());
        rec.addView(switchTarget(logRecSwitch), new LinearLayout.LayoutParams(dp(64), dp(48)));
        LinearLayout txt = column();
        logRecTitle = label("Record in the background", 15, TEXT, true);
        logRecTitle.setSingleLine(true);
        txt.addView(logRecTitle);
        TextView hint = label("Keeps logging after you leave this page, up to 200 MB. Saved logs go to Files \u203a Logs.", 13, MUTED, false);
        hint.setSingleLine(true);
        hint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        txt.addView(hint);
        logRecBar = new BarView(this);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, dp(4));
        bl.topMargin = dp(6);
        txt.addView(logRecBar, bl);
        rec.addView(txt, withMarginLeft(0, -2, 1f, 12));
        logRecInfo = label("", 13, MUTED, false);
        logRecInfo.setSingleLine(true);
        rec.addView(logRecInfo, marginLeft(16));
        main.addView(rec, topMargin(12));
        paintLog();
    }

    private static final class LogHolder {
        View rule;
        LinearLayout line;
        TextView time, badge, tag, msg, meta;
    }

    /** Log line (design/ui/v4/log.html): second gutter, level badge, tag, message; PID + exact time when expanded. */
    private View makeLogRow() {
        LogHolder h = new LogHolder();
        LinearLayout outer = column();
        h.rule = new View(this);
        h.rule.setBackgroundColor(LINE);
        outer.addView(h.rule, new LinearLayout.LayoutParams(-1, 1));
        h.line = row();
        h.line.setPadding(dp(8), dp(5), dp(8), dp(5));
        h.line.setMinimumHeight(dp(34));
        h.time = label("", 13, INK3, false);
        h.time.setSingleLine(true);
        h.time.setPadding(0, dp(2), 0, 0);
        h.line.addView(h.time, new LinearLayout.LayoutParams(dp(78), -2));
        h.badge = label("", 12, MUTED, true);
        h.badge.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(22), dp(22));
        bp.leftMargin = dp(8);
        h.line.addView(h.badge, bp);
        h.tag = label("", 13, MUTED, false);
        h.tag.setSingleLine(true);
        h.tag.setEllipsize(android.text.TextUtils.TruncateAt.END);
        h.tag.setPadding(0, dp(2), 0, 0);
        h.line.addView(h.tag, withMarginLeft(dp(164), -2, 0f, 14));
        LinearLayout body = column();
        h.msg = label("", 15, TEXT, false);
        h.meta = label("", 12, INK3, false);
        h.meta.setTypeface(Typeface.MONOSPACE);
        body.addView(h.msg);
        body.addView(h.meta, topMargin(4));
        h.line.addView(body, withMarginLeft(0, -2, 1f, 14));
        outer.addView(h.line, new LinearLayout.LayoutParams(-1, -2));
        outer.setTag(h);
        return outer;
    }

    private void bindLogRow(LogHolder h, int i) {
        Logcat.Line l = logShown.get(i);
        String sec = Logcat.gutterTime(l);
        boolean showTime = !sec.isEmpty() && (i == 0 || !sec.equals(Logcat.gutterTime(logShown.get(i - 1))));
        h.time.setText(showTime ? sec : "");
        h.rule.setVisibility(showTime && i > 0 ? View.VISIBLE : View.INVISIBLE);
        boolean open = logExpanded.contains(l);
        boolean error = false;
        if (l.level == '?') {
            h.badge.setText("");
            h.badge.setBackground(null);
            h.tag.setText("");
            h.msg.setText(logHighlight(l.raw));
            h.msg.setTextColor(INK3);
        } else {
            char c = l.chip();
            error = c == 'E';
            int color = levelColor(c);
            h.badge.setText(String.valueOf(l.level));
            h.badge.setTextColor(color);
            h.badge.setBackground(c == 'E' || c == 'W' ? rounded(alpha(color, 0x2e), alpha(color, 0x2e), 6) : null);
            h.tag.setText(logHighlight(l.tag));
            h.msg.setText(logHighlight(l.msg));
            h.msg.setTextColor(TEXT);
        }
        h.msg.setSingleLine(!open);
        if (!open) h.msg.setEllipsize(android.text.TextUtils.TruncateAt.END);
        boolean meta = open && l.level != '?';
        h.meta.setVisibility(meta ? View.VISIBLE : View.GONE);
        if (meta) h.meta.setText("PID " + l.pid + " \u00b7 " + l.time);
        h.line.setBackground(open ? rounded(RAISED, RAISED_LINE, 8) : error ? rounded(alpha(BAD, 0x1c), alpha(BAD, 0x1c), 8) : null);
    }

    private static int levelColor(char chip) {
        switch (chip) {
            case 'E': return BAD;
            case 'W': return WARN;
            case 'I': return OK;
            case 'D': return MUTED;
            default:  return INK3;
        }
    }

    /** The search term highlighted in a piece of a line. */
    private CharSequence logHighlight(String s) {
        String q = logFilter.query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty() || s.isEmpty()) return s;
        SpannableStringBuilder b = new SpannableStringBuilder(s);
        String low = s.toLowerCase(Locale.ROOT);
        for (int i = low.indexOf(q); i >= 0; i = low.indexOf(q, i + q.length()))
            b.setSpan(new android.text.style.BackgroundColorSpan(alpha(ACCENT, 90)), i, i + q.length(), 0);
        return b;
    }

    private static void span(SpannableStringBuilder b, String s, int color, boolean bold) {
        int start = b.length();
        b.append(s);
        b.setSpan(new ForegroundColorSpan(color), start, b.length(), 0);
        if (bold) b.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, b.length(), 0);
    }

    private void paintLog() {
        if (logAdapter == null) return;
        logShown.clear();
        logShown.addAll(Logcat.filter(logLines, logFilter));
        logAdapter.notifyDataSetChanged();
        if (logError != null) {
            logStatus.setText("Log not coming: " + logError);
            logStatus.setTextColor(WARN);
            logErrorText.setText("Log not coming: " + logError);
            logErrorRow.setVisibility(View.VISIBLE);
        } else {
            logStatus.setText(Logcat.headline(logPaused, logRecOn, logShown.size(), logLines.size())
                    + (logNote == null ? "" : " \u00b7 " + logNote));
            logStatus.setTextColor(logPaused ? WARN : MUTED);
            logErrorRow.setVisibility(View.GONE);
        }
        logPauseBtn.setText(logPaused ? "Resume" : "Pause");
        logFilterSum.setText(Logcat.filterSummary(logFilter));
        logHint.setText(logPaused ? "Paused \u00b7 new lines wait until you resume \u00b7 tap a line to see it whole"
                : "Following new lines \u00b7 tap a line to see it whole");
        paintLogRec();
    }

    private void paintLogRec() {
        if (logRecSwitch == null) return;
        if (logRecSwitch.isChecked() != logRecOn) logRecSwitch.setChecked(logRecOn);
        logRecTitle.setText(logRecOn ? "\u25cf Recording since " + new SimpleDateFormat("HH:mm", Locale.US).format(new Date(logRecSince))
                : "Record in the background");
        logRecInfo.setText(logRecOn ? String.format(Locale.US, "%.1f MB of %d MB", logRecBytes / 1048576.0, Logcat.REC_CAP_BYTES / 1048576)
                : logRecBytes > 0 ? "Off \u00b7 last recording " + String.format(Locale.US, "%.1f MB", logRecBytes / 1048576.0) : "Off");
        logRecBar.setVisibility(logRecOn ? View.VISIBLE : View.GONE);
        logRecBar.setFraction(Math.min(1f, logRecBytes / (float) Logcat.REC_CAP_BYTES));
    }

    /** Recording state from the files (cheap stat calls); runs on every tick so the rail footer can show it. */
    private void readLogRecState() {
        File d = logsDir();
        boolean was = logRecOn;
        logRecOn = Logcat.recording(d, System.currentTimeMillis());
        if (was != logRecOn) logNote = null;   // "recording starts/stops" is done once the files agree
        logRecBytes = Logcat.recBytes(d);
        File pid = new File(d, Logcat.REC_PID);
        logRecSince = pid.isFile() ? pid.lastModified() : 0;
    }

    private void logOpen() {
        if (logVisible) return;
        logVisible = true;
        logOpenMs = System.currentTimeMillis();
        logLines.clear();
        logError = null;
        logNote = null;
        statsExec.execute(() -> logTail = null);
        paintLog();
        tickLog();
    }

    private void logClose() {
        if (!logVisible) return;
        logVisible = false;
        statsExec.execute(() -> logTail = null);   // the live script stops by itself without the heartbeat
    }

    private void tickLog() {
        if (!logVisible) return;
        final boolean rec = logRecOn, paused = logPaused;
        final String rootDir = appRootDir();
        final File files = getExternalFilesDir(null);
        statsExec.execute(() -> {
            String err = null;
            boolean switched = false;
            List<String> got = new ArrayList<>();
            try {
                File logs = new File(files, Logcat.DIR);
                logs.mkdirs();
                long now = System.currentTimeMillis();
                boolean alive = false;
                if (!rec) {   // live file: heartbeat, and start the script when it is not running
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(new File(files, Logcat.HEARTBEAT))) {
                        out.write(String.valueOf(now / 1000).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    }
                    File mark = new File(logs, Logcat.LIVE_ALIVE);
                    alive = mark.isFile() && now - mark.lastModified() <= 4000;
                    if (!alive && now - logStartMs > 8000) {
                        logStartMs = now;
                        String cmd = Logcat.liveCommand(rootDir);
                        if (cmd == null) err = "unsafe path";
                        else if (!GmwClient.send(cmd)) err = "GMW refused";
                    }
                }
                if (logTail == null || logTailRec != rec) {
                    // the live file may hold lines from an earlier visit: skip them unless the script is still running
                    logTail = new Logcat.Tail(new File(logs, rec ? Logcat.REC : Logcat.LIVE), LOG_READ, !rec && !alive);
                    logTailRec = rec;
                    switched = true;
                }
                if (!paused) got = logTail.poll();
            } catch (java.io.IOException e) {
                err = "cannot read the log file";
            } catch (Exception e) {
                err = "GMW not reachable";
            }
            final List<Logcat.Line> parsed = new ArrayList<>(got.size());
            for (String s : got) if (!s.isEmpty()) parsed.add(Logcat.parse(s));
            final String fe = err;
            final boolean fs = switched;
            runOnUiThread(() -> {
                if (!logVisible) return;
                if (fs) logLines.clear();
                logLines.addAll(parsed);
                while (logLines.size() > LOG_KEEP) logLines.pollFirst();
                // a GMW hiccup while lines still arrive is not worth a warning
                logError = fe != null && parsed.isEmpty() && logLines.isEmpty() ? fe : null;
                paintLog();
            });
        });
    }

    private void toggleLogRecord() {
        if (busy) return;
        if (logRecOn) { sendLogRecord(false); return; }
        confirm("Record the log in the background?",
                "Logcat is written to the car's storage, up to 200 MB (the oldest part is dropped). It keeps running after you "
                        + "leave this page, until you turn it off or the car restarts.", () -> sendLogRecord(true));
    }

    private void sendLogRecord(boolean start) {
        busy = true;
        final String rootDir = appRootDir();
        logsDir();
        new Thread(() -> {
            String err = null;
            String cmd = start ? Logcat.recordCommand(rootDir) : Logcat.stopCommand(rootDir);
            try {
                if (cmd == null) err = "unsafe path";
                else if (!GmwClient.send(cmd)) err = "GMW refused";
            } catch (Exception e) { err = "GMW not reachable"; }
            final String fe = err;
            runOnUiThread(() -> {
                busy = false;
                addHistory((start ? "Log recording on" : "Log recording off") + (fe == null ? "" : " \u00b7 " + fe));
                logNote = fe == null ? (start ? "recording starts" : "recording stops") : fe;
                paintLog();
            });
        }).start();
    }

    /** Filter dialog (design/ui/v4/log-dlg-filter.html): levels as five toggles, then the tags with a find box. */
    private void showLogFilter() {
        final Dialog dialog = newDialog();
        LinearLayout box = dialogBox("Filter log");
        box.addView(label("Changes the view right away. Save \u203a This view keeps the same filter.", 15, MUTED, false), topMargin(6));
        box.addView(cap("LEVELS"), topMargin(16));
        LinearLayout lv = row();
        final TextView[] chips = new TextView[Logcat.LEVELS.length()];
        final Runnable paintChips = () -> {
            for (int k = 0; k < chips.length; k++) {
                boolean on = logFilter.levels[k];
                char lc = Logcat.LEVELS.charAt(k);
                SpannableStringBuilder b = new SpannableStringBuilder();
                span(b, "\u25cf  ", on ? (lc == 'V' ? INK3 : levelColor(lc)) : INK4, false);
                span(b, Logcat.LEVEL_NAMES[k], on ? TEXT : INK3, false);
                chips[k].setText(b);
                chips[k].setBackground(on ? rounded(RAISED, RAISED_LINE, 12) : rounded(PANEL, LINE, 12));
            }
        };
        for (int k = 0; k < chips.length; k++) {
            final int level = k;
            TextView chip = label("", 14, TEXT, false);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setOnClickListener(v -> { logFilter.levels[level] = !logFilter.levels[level]; paintChips.run(); paintLog(); });
            chips[k] = chip;
            lv.addView(chip, withMarginLeft(0, dp(48), 1f, k == 0 ? 0 : 8));
        }
        paintChips.run();
        box.addView(lv, topMargin(8));
        LinearLayout th = row();
        th.setGravity(Gravity.CENTER_VERTICAL);
        final TextView tagsCap = cap("TAGS");
        th.addView(tagsCap, new LinearLayout.LayoutParams(0, -2, 1f));
        th.addView(label("Most lines first", 12, INK3, false));
        box.addView(th, topMargin(16));
        final EditText find = searchBox("Find a tag");
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, dp(48));
        fl.topMargin = dp(8);
        box.addView(find, fl);
        final LinearLayout rows = column();
        ScrollView sv = new ScrollView(this);
        sv.addView(rows);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, dp(216));   // ~4.5 rows: the dialog fits 668 dp
        sp.topMargin = dp(4);
        box.addView(sv, sp);
        final List<Map.Entry<String, Integer>> counts = Logcat.tagCounts(logLines);
        final Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            int n = logFilter.tags.size();
            tagsCap.setText(n == 0 ? "TAGS \u00b7 ALL" : "TAGS \u00b7 " + n + " PICKED");
            rows.removeAllViews();
            String q = find.getText().toString().trim().toLowerCase(Locale.ROOT);
            List<Map.Entry<String, Integer>> list = new ArrayList<>();
            for (String t : logFilter.tags) {   // ticked tags stay on top even with no lines right now
                boolean present = false;
                for (Map.Entry<String, Integer> e : counts) if (e.getKey().equals(t)) { present = true; break; }
                if (!present) list.add(new java.util.AbstractMap.SimpleEntry<>(t, 0));
            }
            list.addAll(counts);
            int shown = 0;
            for (Map.Entry<String, Integer> e : list) {
                if (!q.isEmpty() && !e.getKey().toLowerCase(Locale.ROOT).contains(q)) continue;
                if (++shown > 80) break;
                final String tag = e.getKey();
                LinearLayout r = row();
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(dp(6), 0, dp(6), 0);
                r.addView(checkBox(logFilter.tags.contains(tag)), new LinearLayout.LayoutParams(dp(22), dp(22)));
                TextView name = label(tag, 15, TEXT, false);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                r.addView(name, withMarginLeft(0, -2, 1f, 14));
                int c = e.getValue();
                r.addView(label(String.format(Locale.US, "%,d %s", c, c == 1 ? "line" : "lines"), 13, INK3, false), marginLeft(8));
                r.setOnClickListener(v -> {
                    if (!logFilter.tags.remove(tag)) logFilter.tags.add(tag);
                    fill[0].run();
                    paintLog();
                });
                if (shown > 1) rows.addView(divider());
                rows.addView(r, new LinearLayout.LayoutParams(-1, dp(48)));
            }
            if (shown == 0) {
                TextView none = label(counts.isEmpty() ? "No tags yet" : "No tag matches", 14, INK3, false);
                none.setPadding(dp(6), dp(14), 0, 0);
                rows.addView(none);
            }
        };
        find.addTextChangedListener(afterChange(() -> fill[0].run()));
        fill[0].run();
        LinearLayout foot = row();
        foot.setGravity(Gravity.CENTER_VERTICAL);
        TextView clear = ghostButton("Clear tags");
        clear.setTextColor(TEXT);
        clear.setOnClickListener(v -> { logFilter.tags.clear(); fill[0].run(); paintLog(); });
        foot.addView(clear);
        foot.addView(spacer());
        TextView done = button("Done", true);
        done.setOnClickListener(v -> dismissAnimated(dialog));
        foot.addView(done);
        box.addView(foot, topMargin(14));
        showDialog(dialog, box, 620);
    }

    /** Radio tile for the Save dialog: a ring (filled while picked), the title (+ an optional chip) and a muted line. */
    private LinearLayout radioTile(String title, String sub, View chip) {
        LinearLayout t = row();
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        t.setMinimumHeight(dp(56));
        View ring = new View(this);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(dp(20), dp(20));
        rp.topMargin = dp(1);
        t.addView(ring, rp);
        LinearLayout col = column();
        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(label(title, 15, TEXT, true));
        if (chip != null) top.addView(chip, marginLeft(10));
        col.addView(top);
        TextView s = label(sub, 13, MUTED, false);
        s.setLineSpacing(0, 1.15f);
        col.addView(s, topMargin(2));
        t.addView(col, withMarginLeft(0, -2, 1f, 14));
        t.setClickable(true);
        return t;
    }

    private void paintRadioTile(LinearLayout tile, boolean on) {
        tile.setBackground(on ? rounded(alpha(ACCENT, 0x1f), ACCENT, 12) : rounded(RAISED, RAISED_LINE, 12));
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setStroke(dp(2), on ? ACCENT : INK3);
        g.setColor(0);
        android.graphics.drawable.Drawable ring = g;
        if (on) {
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(ACCENT);
            android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[] {g, dot});
            ld.setLayerInset(1, dp(5), dp(5), dp(5), dp(5));
            ring = ld;
        }
        tile.getChildAt(0).setBackground(ring);
    }

    /** Save (design/ui/v4/log-dlg-save.html): this view or the whole recording, masked (recommended) or raw with a warning. */
    private void showLogSave() {
        final File logs = logsDir();
        final long recBytes = Logcat.recBytes(logs);
        final boolean[] whole = {false}, raw = {false};
        final Dialog dialog = newDialog();
        LinearLayout box = dialogBox("Save log");
        box.addView(label("Goes to Files \u203a Logs on the car. Nothing leaves the car.", 15, MUTED, false), topMargin(6));
        box.addView(cap("WHAT TO SAVE"), topMargin(16));
        LinearLayout seg = row();
        final LinearLayout view = radioTile("This view", String.format(Locale.US, "%,d lines, with the filter", logShown.size()), null);
        final LinearLayout all = radioTile("Whole recording", recBytes > 0
                ? String.format(Locale.US, "%.1f MB, every line", recBytes / 1048576.0) : "No recording yet", null);
        seg.addView(view, new LinearLayout.LayoutParams(0, -1, 1f));
        seg.addView(all, withMarginLeft(0, -1, 1f, 12));
        box.addView(seg, topMargin(8));
        box.addView(cap("PRIVATE DATA"), topMargin(16));
        final LinearLayout masked = radioTile("Masked", "VIN, GPS, Wi-Fi names, IP and MAC become [VIN] [GPS] [WIFI] [IP] [MAC]. "
                + "Only known shapes are caught, so read it before you share.", chip("recommended", OK, alpha(OK, 0x24)));
        final LinearLayout rawRow = radioTile("Raw", "Every line as the car wrote it.", null);
        TextView warn = label("\u26a0 Contains the VIN, places and network names. Keep it to yourself.", 13, WARN, false);
        ((LinearLayout) rawRow.getChildAt(1)).addView(warn, topMargin(4));
        box.addView(masked, topMargin(8));
        box.addView(rawRow, topMargin(10));
        LinearLayout nameRow = row();
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        nameRow.addView(label("File name", 13, MUTED, false));
        final TextView name = label("", 13, TEXT, false);
        name.setTypeface(Typeface.MONOSPACE);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        nameRow.addView(name, withMarginLeft(0, -2, 1f, 8));
        box.addView(nameRow, topMargin(14));
        final String stamp = new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(new Date());
        Runnable paint = () -> {
            paintRadioTile(view, !whole[0]);
            paintRadioTile(all, whole[0]);
            all.setAlpha(recBytes > 0 ? 1f : 0.45f);
            paintRadioTile(masked, !raw[0]);
            paintRadioTile(rawRow, raw[0]);
            name.setText("logcat-" + stamp + "-" + (raw[0] ? "raw" : "masked") + ".txt");
        };
        view.setOnClickListener(v -> { whole[0] = false; paint.run(); });
        all.setOnClickListener(v -> { if (recBytes > 0) { whole[0] = true; paint.run(); } });
        masked.setOnClickListener(v -> { raw[0] = false; paint.run(); });
        rawRow.setOnClickListener(v -> { raw[0] = true; paint.run(); });
        paint.run();
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dismissAnimated(dialog));
        TextView ok = button("Save", true);
        ok.setOnClickListener(v -> {
            dismissAnimated(dialog);
            List<String> lines = new ArrayList<>(logShown.size());
            for (Logcat.Line l : logShown) lines.add(l.raw);
            saveLog(whole[0] ? null : lines, logs, !raw[0], "logcat-" + stamp + "-" + (raw[0] ? "raw" : "masked") + ".txt");
        });
        buttons.addView(cancel);
        buttons.addView(ok, marginLeft(10));
        box.addView(buttons, topMargin(18));
        showDialog(dialog, box, 620);
    }

    /** viewLines null = the whole recording, oldest file first. Masked keeps each header and masks the rest of the line. */
    private void saveLog(List<String> viewLines, File logs, boolean mask, String fileName) {
        logNote = "saving\u2026";
        paintLog();
        statsExec.execute(() -> {
            String err = null;
            File out = new File(savedLogsDir(), fileName);
            out.getParentFile().mkdirs();
            try (java.io.Writer w = new java.io.BufferedWriter(new java.io.OutputStreamWriter(
                    new java.io.FileOutputStream(out), java.nio.charset.StandardCharsets.UTF_8))) {
                if (viewLines != null) {
                    for (String s : viewLines) { w.write(mask ? Logcat.maskLine(s) : s); w.write('\n'); }
                } else {
                    for (File f : Logcat.recFiles(logs)) {
                        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                                new java.io.FileInputStream(f), java.nio.charset.StandardCharsets.UTF_8))) {
                            for (String s; (s = r.readLine()) != null; ) { w.write(mask ? Logcat.maskLine(s) : s); w.write('\n'); }
                        }
                    }
                }
            } catch (Exception e) { err = e.getMessage(); }
            final String fe = err;
            final long size = out.length();
            runOnUiThread(() -> {
                logNote = fe == null ? "saved " + fileName : "save failed: " + fe;
                addHistory(fe == null ? "Log saved: " + fileName + String.format(Locale.US, " \u00b7 %.1f MB", size / 1048576.0)
                        : "Log save failed: " + fe);
                paintLog();
            });
        });
    }

    // ---- pages, timer, persist ---------------------------------------------------------

    /** Page views in rail order (index = P_* constant). */
    private View[] pageViews() { return new View[] {adbPage, statusPage, tasksPage, signalPage, filesPage, logPage, remotePage, appsPage, riskyPage, aboutPage}; }

    private void showPage(int page) {
        int previous = currentPage;
        currentPage = page;
        if (page == P_SYS) startGraphFrames();
        View[] pages = pageViews();
        for (int i = 0; i < pages.length; i++) {
            pages[i].animate().cancel();
            pages[i].setAlpha(1f);
            pages[i].setTranslationY(0f);
            pages[i].setVisibility(i == page ? View.VISIBLE : View.GONE);   // the old page hides at once
        }
        if (page != previous && animsOn()) {   // page fades up 10 dp, 180 ms
            View in = pages[page];
            in.setAlpha(0f);
            in.setTranslationY(dp(10));
            in.animate().alpha(1f).translationY(0f).setDuration(180).setInterpolator(EASE).start();
        }
        if (page != P_REMOTE) { dismissPair(); setCodeText(""); remoteIdText.setText(""); } else paintRemote();
        if (page == P_FILES) openFilesPage();
        for (int i = 0; i < navs.length; i++) styleNav(navs[i], i == page);
        if (page == P_SYS) sysOpen(); else sysClose();
        if (page == P_TASKS) tasksOpen(); else tasksClose();
        if (page == P_LOG) logOpen(); else logClose();
        if (page == P_APPS) appsOpen(); else appsClose();
        if (page == P_RISKY) riskyOpen();
        if (page == P_ABOUT) aboutOpen();
        if (page == P_SIGNALS) updateSignalPage();
        if (page == P_SIGNALS && adaptMode) startAdapt(); else stopAdapt();
    }

    private void styleNav(TextView t, boolean active) {
        t.setTextColor(active ? TEXT : MUTED);
        t.setBackground(active ? selBg(10) : null);
    }

    /** Group caption of the rail (CONNECT, LOOK, MANAGE). */
    private TextView railCaption(String text) {
        TextView t = label(text.toUpperCase(Locale.ROOT), 12, INK3, false);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(12), 0, 0, 0);
        return t;
    }

    private LinearLayout.LayoutParams railCaptionLp(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(2);
        return lp;
    }

    /** Green dot at the end of the ADB rail item while wireless ADB listens (design/ui/v4/_rail.html). */
    private void setRailAdbDot(boolean on) {
        TextView t = navs[P_ADB];
        if (t == null) return;
        Object tag = t.getTag();
        if (tag instanceof Boolean && (Boolean) tag == on) return;
        t.setTag(on);
        if (!on) { t.setCompoundDrawables(null, null, null, null); return; }
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(OK);
        g.setBounds(0, 0, dp(8), dp(8));
        t.setCompoundDrawables(null, null, g, null);
    }

    private void updateCountdown() {
        long deadline = AdbSession.deadline(this);
        long now = System.currentTimeMillis();
        long left = AutoOff.remainingMs(deadline, now);
        int minutes = AdbSession.minutes(this);
        String cap, cntText;
        boolean counting = deadline > 0;
        if (counting) {
            cap = "Turns off in";
            cntText = left > 0 ? AutoOff.formatRemaining(left) : "Turning off\u2026";
            countdownBar.setFraction(minutes > 0 ? left / (minutes * 60_000f) : 0f);
            // Safety net: if the alarm did not fire (device idle), the visible app asks the receiver itself.
            if (left == 0 && now > autoOffKickedUntil) {
                autoOffKickedUntil = now + 10_000;
                sendBroadcast(new Intent(AdbSession.ACTION).setClass(this, AutoOffReceiver.class));
            }
        } else {
            cap = "Auto-off";
            // one short word or phrase: a wrapped second line would be clipped
            cntText = minutes <= 0 ? "Never" : adbListening ? "Not timed" : "Starts with ADB";
            countdownBar.setFraction(0f);
        }
        if (!cap.contentEquals(timerCap.getText())) timerCap.setText(cap);
        if (!cntText.equals(statCountdown.getText().toString())) {
            statCountdown.setText(cntText);
            boolean clock = counting && left > 0;
            statCountdown.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, (clock ? 30 : 22) * density);
            statCountdown.setTextColor(clock ? TEXT : MUTED);
        }
        String head = AdbText.status(adbListening, gmwUp, counting, left);
        if (!head.contentEquals(adbHeadStatus.getText())) adbHeadStatus.setText(head);
        setStateDot(dotGmw, gmwUp);
        String g = gmwUp ? "Root helper ready" : "Root helper missing";
        if (!g.contentEquals(stGmw.getText())) stGmw.setText(g);
        setStateDot(dotVhal, vhalConnected);
        String vh = vhalConnected ? "Car data live" : "Car data off";
        if (!vh.contentEquals(stVhal.getText())) stVhal.setText(vh);
        setStateDot(dotRemote, remoteHost != null);
        String rm = remoteHost != null ? "Remote on" : "Remote off";
        if (!rm.contentEquals(stRemote.getText())) stRemote.setText(rm);
        RemoteGate.Session pc = remoteHost == null ? null : remoteHost.session();
        readLogRecState();
        if (currentPage == P_LOG) paintLogRec();
        String foot = footText(remoteHost != null, pc != null, logRecOn ? logRecBytes : -1);
        if (railFoot != null && !foot.contentEquals(railFoot.getText())) {
            railFoot.setText(foot);
            railFoot.setTextColor(pc != null ? OK : remoteHost != null ? ACCENT : INK3);
        }
        if (historyList != null) renderHistory();
        setRailAdbDot(adbListening);
    }

    private TextView railFoot;

    /** Rail footer: says plainly when the Remote tunnel is sending data out of the car, and when the log records. */
    private static String footText(boolean remoteOn, boolean pcConnected, long recBytes) {
        String state = pcConnected ? "PC connected · Remote on"
                : remoteOn ? "Remote on · tunnel to PC open"
                : "Offline · sends no data out";
        String rec = recBytes < 0 ? "" : String.format(Locale.US, "\u25cf Recording log · %.1f MB\n", recBytes / 1048576.0);
        return rec + state;
    }

    // ---- Switch row helper (D5) ------------------------------------------------

    /** ADB setting row: title + one short state line, the safety tag (e.g. "On: PIN"), then the switch. */
    private LinearLayout switchRow(String title, TextView hint, SwitchView sw, String need) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout text = column();
        TextView name = label(title, 15, TEXT, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(name);
        hint.setSingleLine(true);
        hint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(hint);
        line.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        if (need != null) line.addView(needTag(need), marginLeft(8));
        line.addView(switchTarget(sw), withMarginLeft(dp(64), dp(48), 0f, 6));
        return line;
    }

    /** The drawn switch stays 56 x 30 dp; this frame gives it a 64 x 48 dp touch area. */
    private View switchTarget(SwitchView sw) {
        FrameLayout f = new FrameLayout(this);
        f.addView(sw, new FrameLayout.LayoutParams(dp(56), dp(30), Gravity.CENTER));
        f.setOnClickListener(v -> { if (sw.isEnabled()) sw.performClick(); });
        return f;
    }

    private LinearLayout persistRow() {
        persistHint = label("\u2026", 13, MUTED, false);
        persistSwitch = new SwitchView(this);
        persistSwitch.setOnClickListener(v -> onPersistClick());
        return switchRow("Stay on after reboot", persistHint, persistSwitch, "On: PIN");
    }

    private void updatePersistRow() {
        boolean known = persistValue != null;
        boolean on = known && WirelessAdb.isEnabledFromPortProp(persistValue);
        persistSwitch.setChecked(on);
        persistSwitch.setEnabled(known && gmwUp && !busy);
        persistHint.setText(!known ? "Cannot read this setting" : on ? "On \u00b7 ADB starts with the car" : "Off \u00b7 ADB stays off after a restart");
    }

    private void onPersistClick() {
        if (busy) return;
        final boolean wantOn = !persistSwitch.isChecked();
        String details = "persist.adb.tcp.port: " + (persistValue == null || persistValue.isEmpty() ? "empty" : persistValue)
                + " \u2192 " + (wantOn ? WirelessAdb.PORT : -1);
        if (wantOn) {
            confirmAdb("Keep ADB on after reboot?", new String[] {
                    "Wireless ADB will turn itself on every time the car starts, even if nobody opens this app.",
                    "While it is on, anyone on the same Wi-Fi can control the head unit. The change takes effect at the next restart."},
                    "PIN", pinTagText(), details, "Keep on after reboot", () -> requirePin(() -> applyPersist(true)));
        } else {
            confirmAdb("Stop ADB staying on after reboot?", new String[] {
                    "Wireless ADB will no longer turn itself on when the car starts.",
                    "The change takes effect at the next restart."},
                    null, null, details, "Stop staying on", () -> applyPersist(false));
        }
    }

    /** Same PIN rules as turning ADB on: create one the first time, refuse during a lockout. */
    private void requirePin(Runnable then) { requirePin(then, msg -> say(msg, BAD)); }

    /** {@code sink} shows the wrong-PIN and lockout messages on the page that asked for the PIN. */
    private void requirePin(Runnable then, java.util.function.Consumer<String> sink) {
        switch (pinStore.gate()) {
            case CREATE_PIN: createPin(then); return;
            case WARN_ONLY: confirm("No PIN in use · continue?", noPinWarning(), then); return;
            default:
                if (lockedMessage(sink)) return;
                promptPin("Enter PIN to continue", "", pin -> {
                    if (pinStore.verify(pin)) then.run();
                    else if (!lockedMessage(sink)) sink.accept("Wrong PIN");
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
        Dialog dialog = newDialog();
        LinearLayout box = dialogBox(title);
        TextView text = label(body, 14, MUTED, false);
        text.setPadding(0, dp(10), 0, 0);
        box.addView(text);
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END);
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dismissAnimated(dialog));
        TextView yes = button("Confirm", true);
        yes.setOnClickListener(v -> { dismissAnimated(dialog); onYes.run(); });
        buttons.addView(cancel);
        buttons.addView(yes, marginLeft(10));
        LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(-1, -2);
        buttonsParams.topMargin = dp(16);
        box.addView(buttons, buttonsParams);
        showDialog(dialog, box, 560);
    }

    /** Confirm dialog whose yes button must be held for 3 seconds: the destructive steps. */
    private void confirmHold(String title, String body, Runnable onHeld) {
        Dialog dialog = newDialog();
        LinearLayout box = dialogBox(title);
        TextView text = label(body, 14, MUTED, false);
        text.setPadding(0, dp(10), 0, 0);
        box.addView(text);
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END);
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dismissAnimated(dialog));
        final TextView hold = button("Hold 3 s to continue", false);
        hold.setTextColor(BAD);
        hold.setBackground(rounded(RAISED, BAD, 12));
        final Runnable fire = () -> { dismissAnimated(dialog); onHeld.run(); };
        hold.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    hold.setText("Keep holding…");
                    ticker.postDelayed(fire, REBOOT_HOLD_MS);
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    ticker.removeCallbacks(fire);
                    hold.setText("Hold 3 s to continue");
                    return true;
                default:
                    return false;
            }
        });
        buttons.addView(cancel);
        buttons.addView(hold, marginLeft(10));
        LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(-1, -2);
        buttonsParams.topMargin = dp(16);
        box.addView(buttons, buttonsParams);
        showDialog(dialog, box, 560);
    }

    // ---- ADB dialogs (design/ui/v4/adb-dlg-*.html) ----------------------------------------

    /**
     * ADB confirm in the v4 layout (adb-dlg-persist): title, 1-2 plain paragraphs, an optional rule tag line, a folded
     * Details line for technical strings, Cancel + a named action. The gate that runs after it is the caller's.
     */
    private void confirmAdb(String title, String[] paragraphs, String need, String needText, String details,
                            String action, Runnable onYes) {
        Dialog dialog = newDialog();
        LinearLayout box = dialogBox(title);
        for (String p : paragraphs) {
            TextView text = label(p, 15, MUTED, false);
            text.setLineSpacing(0, 1.25f);
            box.addView(text, topMargin(10));
        }
        if (need != null) {
            LinearLayout tagLine = row();
            tagLine.setGravity(Gravity.CENTER_VERTICAL);
            tagLine.addView(needTag(need));
            tagLine.addView(label(needText, 13, MUTED, false), marginLeft(10));
            box.addView(tagLine, topMargin(14));
        }
        if (details != null) {
            final TextView more = label(details, 12, INK3, false);
            more.setTypeface(Typeface.MONOSPACE);
            more.setVisibility(View.GONE);
            final TextView fold = ghostButton("\u25b8 Details");
            fold.setGravity(Gravity.CENTER_VERTICAL);
            fold.setPadding(0, 0, dp(12), 0);
            fold.setOnClickListener(v -> {
                boolean open = more.getVisibility() != View.VISIBLE;
                more.setVisibility(open ? View.VISIBLE : View.GONE);
                fold.setText(open ? "\u25be Details" : "\u25b8 Details");
            });
            box.addView(fold, new LinearLayout.LayoutParams(-2, dp(48)));
            box.addView(more);
        }
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END);
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dismissAnimated(dialog));
        TextView yes = button(action, true);
        yes.setOnClickListener(v -> { dismissAnimated(dialog); onYes.run(); });
        buttons.addView(cancel);
        buttons.addView(yes, marginLeft(10));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = dp(16);
        box.addView(buttons, bp);
        showDialog(dialog, box, 560);
    }

    /** What the PIN step after a confirm will be, in words that match {@link #requirePin(Runnable)}. */
    private String pinTagText() {
        switch (pinStore.gate()) {
            case CREATE_PIN: return "You set a PIN after you confirm.";
            case WARN_ONLY: return "No PIN is set: a warning shows instead.";
            default: return "You enter your PIN after you confirm.";
        }
    }

    /** Gate for turning ADB on: same rules as {@link #requirePin(Runnable)}, with the ADB wording and dialog. */
    private void requirePinAdbOn(Runnable then) {
        switch (pinStore.gate()) {
            case CREATE_PIN: createPin(then); return;
            case WARN_ONLY: noPinDialog(then); return;
            default:
                if (lockedMessage(msg -> say(msg, BAD))) return;
                promptPin("Enter PIN to turn ADB on", "5 wrong tries lock the keypad for 30 s", pin -> {
                    if (pinStore.verify(pin)) then.run();
                    else if (!lockedMessage(msg -> say(msg, BAD))) say("Wrong PIN", BAD);
                });
        }
    }

    /** No-PIN warning shown on every ADB-on while the PIN is off (adb-dlg-nopin). */
    private void noPinDialog(Runnable then) {
        Dialog dialog = newDialog();
        LinearLayout box = dialogBox("Turn ADB on without a PIN?");
        box.addView(iconLine("\u26a0", WARN, "Anyone who can touch this screen can turn wireless ADB on."), topMargin(12));
        box.addView(iconLine("\u26a0", WARN, "While ADB is on, any device on the same Wi-Fi gets full control of the head unit: "
                + "install apps, read data, run root commands."), topMargin(10));
        box.addView(iconLine("\u24d8", MUTED, "Keep an auto-off timer and use only a Wi-Fi you trust."), topMargin(10));
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        final boolean hasPin = pinStore.isSet();
        TextView usePin = ghostButton(hasPin ? "Use my PIN" : "Set a PIN");
        usePin.setTextColor(TEXT);
        usePin.setPadding(0, 0, dp(12), 0);
        usePin.setOnClickListener(v -> {
            dismissAnimated(dialog);
            Runnable require = () -> {
                pinStore.setRequired(true);
                addHistory("Setting: PIN before turning ADB on");
                updatePinRow();
                refresh();
            };
            if (hasPin) { require.run(); requirePinAdbOn(then); }
            else createPin(() -> { require.run(); then.run(); });
        });
        buttons.addView(usePin);
        buttons.addView(spacer());
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dismissAnimated(dialog));
        buttons.addView(cancel);
        TextView on = button("Turn on", true);
        on.setOnClickListener(v -> { dismissAnimated(dialog); then.run(); });
        buttons.addView(on, marginLeft(10));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = dp(18);
        box.addView(buttons, bp);
        showDialog(dialog, box, 600);
    }

    private LinearLayout iconLine(String icon, int iconColor, String text) {
        LinearLayout l = row();
        TextView i = label(icon, 15, iconColor, false);
        l.addView(i, new LinearLayout.LayoutParams(dp(28), -2));
        TextView t = label(text, 15, TEXT, false);
        t.setLineSpacing(0, 1.2f);
        l.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        return l;
    }

    /** Settings > Details: the technical strings the rows no longer show. Read-only. */
    private void showAdbDetails() {
        Dialog dialog = newDialog();
        LinearLayout box = dialogBox("ADB details");
        String persist = persistValue == null ? "cannot read" : persistValue.isEmpty() ? "(empty)" : persistValue;
        String verify = verifierValue == null ? "(not set = on)" : verifierValue;
        String[][] rows = {
                {"Wireless ADB port", String.valueOf(WirelessAdb.PORT)},
                {"persist.adb.tcp.port", persist + "  (stay on after reboot)"},
                {WirelessAdb.VERIFY_ADB_KEY, verify},
                {"App check keys", WirelessAdb.VERIFY_ADB_KEY + " + " + WirelessAdb.VERIFIER_KEY + " are set together"},
                {"App check note", "while on, adb installs may fail verification when offline"},
                {"Re-enable if it drops", "checked every 15 s \u00b7 only the ADB session this app turned on"},
                {"PIN", "turning ADB off needs no PIN \u00b7 5 wrong tries lock 30 s"},
                {"Root helper", "GMW " + GmwClient.HOST + ":" + GmwClient.PORT + " \u00b7 " + (gmwUp ? "ready" : "not found")},
                {"Car data", "VHAL :40004 \u00b7 " + (vhalConnected ? "live" : "not connected")},
        };
        for (String[] r : rows) {
            LinearLayout line = row();
            line.setPadding(0, dp(5), 0, dp(5));
            TextView k = label(r[0], 13, MUTED, false);
            line.addView(k, new LinearLayout.LayoutParams(dp(230), -2));
            TextView v = label(r[1], 13, TEXT, false);
            v.setTypeface(Typeface.MONOSPACE);
            line.addView(v, new LinearLayout.LayoutParams(0, -2, 1f));
            box.addView(line, r == rows[0] ? topMargin(10) : new LinearLayout.LayoutParams(-1, -2));
        }
        TextView close = button("Close", true);
        close.setOnClickListener(v -> dismissAnimated(dialog));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
        cl.topMargin = dp(14);
        cl.gravity = Gravity.END;
        box.addView(close, cl);
        showDialog(dialog, box, 760);
    }

    /** Full SHA-256 of the signer of an installed package, or null when it is not visible here. */
    private String installedSignerFull(String pkg) {
        try {
            android.content.pm.PackageInfo p = getPackageManager().getPackageInfo(pkg,
                    android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            return ApkInstall.fingerprint(p.signingInfo.getApkContentsSigners()[0].toByteArray(), 32);
        } catch (Exception e) {
            return null;
        }
    }

    /** Full SHA-256 of an APK's signer, or null when the file has no readable signature. */
    private String apkSignerFull(File f) {
        try {
            android.content.pm.PackageInfo p = getPackageManager().getPackageArchiveInfo(f.getPath(),
                    android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            return ApkInstall.fingerprint(p.signingInfo.getApkContentsSigners()[0].toByteArray(), 32);
        } catch (Exception e) {
            return null;
        }
    }

    /** Install of an update signed with another key: offer the clean uninstall first, in one chain. */
    private void offerCleanInstall(File apk, android.content.pm.PackageInfo info, String body, String installedFull, String apkFull) {
        final String pkg = info.packageName;
        AppAdmin.Verdict v = cleanVerdict(pkg);
        if (v != AppAdmin.Verdict.OK) { apkSay(refusalText(v), BAD); return; }
        String text = body + "\n\n⚠ Different signer. Installed: " + installedFull.substring(0, 17) + "…  This file: "
                + apkFull.substring(0, 17) + "…\nAndroid refuses an update signed with another key. Clean uninstall first: "
                + "removes the app from users 0 and 11 with all its data, then installs this file.";
        confirmHold("Clean uninstall, then install?", text,
                () -> requirePin(() -> cleanThenInstall(apk, info), msg -> apkSay(msg, BAD)));
    }

    /** Clean uninstall, confirm it from the list, then install. Stops when the package is still listed. */
    private void cleanThenInstall(final File apk, final android.content.pm.PackageInfo info) {
        final String pkg = info.packageName;
        AppAdmin.Verdict v = cleanVerdict(pkg);
        if (v != AppAdmin.Verdict.OK) { apkSay(refusalText(v), BAD); return; }
        final String cmd = AppAdmin.cleanUninstallCommand(pkg);
        if (cmd == null) { apkSay("Refused: unsafe package name", BAD); return; }
        apkSay("Clean uninstall of " + pkg + " sent…", MUTED);
        History.add(this, "→ clean uninstall " + pkg + " sent (before install)");
        new Thread(() -> {
            boolean sentNow = false;
            String error = null;
            try {
                sentNow = GmwClient.send(cmd);
            } catch (Exception ex) {
                error = ex.getClass().getSimpleName();
            }
            final boolean sent = sentNow;
            final boolean gone = sent && removalVerified(pkg, 0, true);
            final String why = error == null ? "GMW refused" : "GMW " + error;
            runOnUiThread(() -> {
                if (!sent) {
                    apkSay("Clean uninstall not sent: " + why, BAD);
                    History.add(this, "✗ clean uninstall " + pkg + " · " + why);
                } else if (!gone) {
                    apkSay("Still installed after the clean uninstall: install stopped", BAD);
                    History.add(this, "✗ clean uninstall " + pkg + " not confirmed · install stopped");
                } else {
                    History.add(this, "✓ clean uninstall " + pkg + " verified");
                    runInstall(apk, info);
                }
            });
        }).start();
    }

    private AppAdmin.Verdict cleanVerdict(String pkg) {
        TaskStats.AppInfo ai = appInfo(pkg);
        return AppAdmin.check(AppAdmin.Action.CLEAN_UNINSTALL, pkg, ai != null && ai.system,
                pkg.equals(getPackageName()), drive.parked());
    }

    private String refusalText(AppAdmin.Verdict v) {
        switch (v) {
            case DENY_SELF: return "Dev Tool cannot change itself";
            case DENY_SYSTEM_REMOVE: return "System apps cannot be uninstalled from here";
            case DENY_SYSTEM_DISABLE: return "System apps cannot be disabled from here";
            case DENY_NOT_PARKED: return "Gear P needed for this (now: " + drive.describe() + ")";
            default: return "Refused: unsafe package name";
        }
    }

    /** After a removal: true when the car's list no longer has the package (for that user, or for any user). */
    private boolean removalVerified(String pkg, int user, boolean anyUser) {
        String tag = newReportTag();
        try {
            GmwClient.sendRead(AppList.listCommand(rootFilesDir(), tag));
        } catch (Exception ex) {
            return false;
        }
        for (int i = 0; i < APPS_LIST_WAIT_MS / 200; i++) {
            String text = readReport(AppList.listReport(tag));
            if (text != null) {
                for (AppList.Entry x : AppList.parseList(text)) {
                    if (x.pkg.equals(pkg) && (anyUser || x.user == user)) return false;
                }
                return true;
            }
            sleep(200);
        }
        return false;
    }

    /** Runtime permission switch: confirm, PIN, send, then read the details back. */
    private void confirmPermission(final AppList.Entry e, final String perm, final boolean grant) {
        AppAdmin.Action a = grant ? AppAdmin.Action.GRANT : AppAdmin.Action.REVOKE;
        if (!allowed(checkFor(e, a), e)) return;
        final String cmd = PermCommand.build(grant, e.user, e.pkg, perm);
        if (cmd == null) { appsSay("Refused: unsafe permission name", BAD); return; }
        String name = AppDetail.label(perm);
        confirmNeeds((grant ? "Grant " : "Revoke ") + name + "?", perm, null,
                (grant ? "The app gets this permission" : "The app loses this permission until it is granted again")
                        + " for user " + e.user + ". Nothing else changes; the app sees it the next time it asks.",
                null, false, true, grant ? "Grant" : "Revoke", BTN_PRIMARY, false,
                () -> requirePin(() -> sendPermission(e, perm, grant, cmd), msg -> appsSay(msg, BAD)));
    }

    private void sendPermission(final AppList.Entry e, final String perm, final boolean grant, final String cmd) {
        final String what = (grant ? "grant " : "revoke ") + perm.replace("android.permission.", "") + " " + e.pkg + " u" + e.user;
        History.add(this, "→ " + what + " sent");
        appsSay("Sent: " + what + "…", MUTED);
        new Thread(() -> {
            boolean sent = false;
            String error = null;
            try {
                sent = GmwClient.send(cmd);
            } catch (Exception ex) {
                error = ex.getClass().getSimpleName();
            }
            final boolean fSent = sent;
            final String why = error == null ? "GMW refused" : "GMW " + error;
            runOnUiThread(() -> {
                if (!fSent) {
                    appsSay("Could not send " + what + ": " + why, BAD);
                    History.add(this, "✗ " + what + " · " + why);
                    return;
                }
                appsPermCheck = perm;
                appsPermWhat = what;
                appsPermExpect = grant;
                selectApp(e);   // re-reads the details; selectApp checks the switch when they arrive
            });
        }).start();
    }

    /** Copy: the same text as Export, to the clipboard. */
    private void copyAppInfo(AppList.Entry e) {
        AppDetail.Info info = appsDetail;
        if (info == null || info.pkg.isEmpty()) { appsSay("Wait for the details to load first", WARN); return; }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("app info", AppExport.text(info, installedSignerFull(e.pkg))));
        appsSay("Copied: " + e.pkg + " · " + info.permissions.size() + " permissions", OK);
    }

    /** Export: the same text as Copy, written to the export folder (shown on the Files page). */
    private void exportAppInfo(AppList.Entry e) {
        AppDetail.Info info = appsDetail;
        if (info == null || info.pkg.isEmpty()) { appsSay("Wait for the details to load first", WARN); return; }
        File dir = getExternalFilesDir("export");
        if (dir == null) { appsSay("No storage for the export", BAD); return; }
        File f = new File(dir, AppExport.fileName(e.pkg, e.user));
        try {
            Files.write(f.toPath(), AppExport.text(info, installedSignerFull(e.pkg)).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            appsSay("Saved: " + f.getName() + " (Files page, export folder)", OK);
        } catch (java.io.IOException ex) {
            appsSay("Export failed: " + ex.getClass().getSimpleName(), BAD);
        }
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

    // ---- Signals page (design/ui/v4/signals.html): header source switch + Export CSV, one table card ----------

    private View signalPage;
    private final SignalStore signals = new SignalStore();
    private final SignalStore apvpSignals = new SignalStore();
    private volatile ApvpConfig apvpConfig;
    private ApvpStream apvp;
    private volatile boolean apvpConnected;
    private volatile String apvpError;
    private boolean apvpMode, apvpLoading, adaptMode;
    private final TextView[] srcSegs = new TextView[3];   // VHAL, APVP, ADAPT
    private TextView adaptModuleButton, exportButton;
    private final SignalStore adaptSignals = new SignalStore();
    private AdaptSource adapt;
    private volatile String adaptModule = "ICarInfo";
    private volatile Map<Integer, String> adaptNames = new HashMap<>();
    private volatile AdaptSource.Result adaptResult;
    private volatile boolean adaptOpen;
    private volatile int adaptGen;
    private final java.util.concurrent.ExecutorService adaptExec = java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean adaptPermLogged;
    private VhalNames vhalNames = VhalNames.parse(null);
    private final Set<Long> pinnedKeys = new HashSet<>();
    private EditText signalSearch;
    private TextView signalHeadStatus, snapButton, clearSnapButton, signalErrorText, signalErrorAction;
    private LinearLayout signalErrorBox;
    private Runnable signalErrorRetry;
    private final TextView[] sigFilterSegs = new TextView[2];   // All N | Changed N
    private String signalNote;          // last export result, shown at the end of the header sentence
    private int signalNoteColor = MUTED;
    private boolean onlyChanged;
    private List<SignalStore.Row> signalRows = new ArrayList<>();
    private final List<Object> signalItems = new ArrayList<>();   // String = group caption, SignalStore.Row = a signal
    private BaseAdapter signalAdapter;
    /** Optional technical columns (the Columns picker); name, value and updated always show. */
    private static final String[] SIG_EXTRA = {"Prop ID", "Hex", "Type", "Area", "Access", "Mode"};
    private static final int[] SIG_EXTRA_DP = {104, 108, 76, 56, 64, 96};
    private static final int SIG_EXTRA_MAX = 3;   // more would squeeze the name below ~250 dp at 1280 dp
    private final boolean[] sigCols = new boolean[SIG_EXTRA.length];
    private final TextView[] sigHeadExtra = new TextView[SIG_EXTRA.length];

    private static final class SigHolder {
        TextView star, name, sub, value, was, updated;
        final TextView[] extra = new TextView[SIG_EXTRA.length];
        long key = Long.MIN_VALUE;   // row last bound here, with its source and shown value (for the change flash)
        int source = -1;
        String shown;
        Flash flash;
    }

    private TextView smallButton(String text, boolean primary) {
        TextView t = label(text, 13, primary ? ON_ACCENT : TEXT, primary);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(40));
        t.setPadding(dp(12), dp(6), dp(12), dp(6));
        t.setBackground(primary ? rounded(ACCENT, ACCENT, 9) : rounded(RAISED, LINE, 9));
        return t;
    }

    /** v4 search field: 48 dp, inset fill, 15 sp text. The caller adds the TextWatcher. */
    private EditText searchBox(String hint) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setHint(hint);
        e.setHintTextColor(INK3);
        e.setTextColor(TEXT);
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 15 * density);
        e.setBackground(rounded(INSET, LINE, 12));
        e.setPadding(dp(14), 0, dp(14), 0);
        e.setGravity(Gravity.CENTER_VERTICAL);
        return e;
    }

    private static TextWatcher afterChange(Runnable r) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { r.run(); }
        };
    }

    /** One table line: star (48 dp target), name (fills), the picked technical columns, value, updated, chevron. */
    private LinearLayout signalLine(View star, View name, TextView[] extra, View value, View updated, View chevron) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(star, new LinearLayout.LayoutParams(dp(48), dp(48)));
        line.addView(name, withMarginLeft(0, -2, 1f, 4));
        for (int i = 0; i < extra.length; i++) line.addView(extra[i], withMarginLeft(dp(SIG_EXTRA_DP[i]), -2, 0f, 12));
        line.addView(value, withMarginLeft(dp(200), -2, 0f, 12));
        line.addView(updated, withMarginLeft(dp(84), -2, 0f, 12));
        line.addView(chevron, withMarginLeft(dp(20), -2, 0f, 6));
        return line;
    }

    private void buildSignalPage(LinearLayout main) {
        loadNames();
        loadPins();
        loadSignalCols();
        main.setPadding(dp(24), dp(16), dp(24), dp(20));
        signalHeadStatus = label("", 15, MUTED, false);
        LinearLayout head = pageHeader("Signals", signalHeadStatus);
        head.addView(segControl(new String[] {"VHAL", "APVP", "ADAPT"}, srcSegs, this::setSource), marginLeft(12));
        exportButton = button("Export CSV", true);   // the page's one primary button
        exportButton.setSingleLine(true);
        exportButton.setOnClickListener(v -> exportCsv());
        head.addView(exportButton, marginLeft(12));
        main.addView(head);

        LinearLayout card = column();
        card.setBackground(rounded(PANEL, LINE, 16));
        card.setPadding(dp(20), dp(14), dp(20), dp(6));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, 0, 1f);
        cl.topMargin = dp(12);
        main.addView(card, cl);

        LinearLayout tb = row();
        tb.setGravity(Gravity.CENTER_VERTICAL);
        adaptModuleButton = button("Module: " + adaptModule + " \u25be", false);
        adaptModuleButton.setSingleLine(true);
        adaptModuleButton.setOnClickListener(v -> chooseAdaptModule());
        adaptModuleButton.setVisibility(View.GONE);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-2, -2);
        ml.rightMargin = dp(12);
        tb.addView(adaptModuleButton, ml);
        signalSearch = searchBox("Search name, hex or ID");
        signalSearch.addTextChangedListener(afterChange(this::updateSignalPage));
        tb.addView(signalSearch, new LinearLayout.LayoutParams(0, dp(48), 1f));
        tb.addView(segControl(new String[] {"All", "Changed"}, sigFilterSegs, i -> { onlyChanged = i == 1; updateSignalPage(); }), marginLeft(12));
        snapButton = button("Snapshot", false);
        snapButton.setSingleLine(true);
        snapButton.setOnClickListener(v -> { store().takeSnapshot(System.currentTimeMillis()); updateSignalPage(); });
        tb.addView(snapButton, marginLeft(12));
        clearSnapButton = ghostButton("Clear");   // shown only while a snapshot exists
        clearSnapButton.setOnClickListener(v -> { store().clearSnapshot(); updateSignalPage(); });
        tb.addView(clearSnapButton, marginLeft(4));
        TextView cols = ghostButton("Columns");
        cols.setOnClickListener(v -> showSignalColumns());
        tb.addView(cols);
        card.addView(tb);

        // rule 9: one sentence + one action (APVP table missing, ADAPT refused, VHAL not reachable)
        signalErrorBox = row();
        signalErrorBox.setGravity(Gravity.CENTER_VERTICAL);
        signalErrorBox.setMinimumHeight(dp(48));
        signalErrorBox.setPadding(dp(16), 0, dp(6), 0);
        signalErrorBox.setBackground(rounded(RAISED, RAISED_LINE, 12));
        signalErrorText = label("", 14, MUTED, false);
        signalErrorText.setMaxLines(2);
        signalErrorText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        signalErrorBox.addView(signalErrorText, new LinearLayout.LayoutParams(0, -2, 1f));
        signalErrorAction = ghostButton("Retry");
        signalErrorAction.setTextColor(TEXT);
        signalErrorAction.setOnClickListener(v -> { if (signalErrorRetry != null) signalErrorRetry.run(); });
        signalErrorBox.addView(signalErrorAction);
        signalErrorBox.setVisibility(View.GONE);
        card.addView(signalErrorBox, topMargin(10));

        TextView nameCap = cap("NAME");
        TextView valueCap = cap("VALUE");
        valueCap.setGravity(Gravity.END);
        TextView updCap = cap("UPDATED");
        updCap.setGravity(Gravity.END);
        for (int i = 0; i < SIG_EXTRA.length; i++) {
            sigHeadExtra[i] = cap(SIG_EXTRA[i].toUpperCase(Locale.ROOT));
            sigHeadExtra[i].setSingleLine(true);
        }
        // empty labels, not bare Views: a bare View with wrap_content takes all the height and centres the header
        LinearLayout header = signalLine(label("", 12, INK3, false), nameCap, sigHeadExtra, valueCap, updCap, label("", 12, INK3, false));
        header.getChildAt(0).setLayoutParams(new LinearLayout.LayoutParams(dp(48), -2));
        header.setPadding(0, dp(10), dp(8), dp(4));
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));

        ListView list = lineList();
        signalAdapter = new BaseAdapter() {
            @Override public int getCount() { return signalItems.size(); }
            @Override public Object getItem(int position) { return signalItems.get(position); }
            @Override public long getItemId(int position) {
                Object o = signalItems.get(position);
                return o instanceof SignalStore.Row ? ((SignalStore.Row) o).key : Long.MIN_VALUE + position;
            }
            @Override public int getViewTypeCount() { return 2; }
            @Override public int getItemViewType(int position) { return signalItems.get(position) instanceof String ? 1 : 0; }
            @Override public boolean isEnabled(int position) { return signalItems.get(position) instanceof SignalStore.Row; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                Object o = signalItems.get(position);
                if (o instanceof String) {
                    TextView t = convertView instanceof TextView ? (TextView) convertView : cap("");
                    t.setText((String) o);
                    t.setPadding(dp(52), dp(14), 0, dp(6));
                    return t;
                }
                View line = convertView != null && convertView.getTag() instanceof SigHolder ? convertView : makeSignalRow();
                bindSignalRow(line, (SignalStore.Row) o);
                return line;
            }
        };
        list.setAdapter(signalAdapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Object o = signalItems.get(position);
            if (o instanceof SignalStore.Row) showSignalDetail((SignalStore.Row) o);
        });
        card.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        applySignalCols();
        setSource(0);
    }

    private View makeSignalRow() {
        final SigHolder h = new SigHolder();
        h.star = label("\u2606", 18, INK3, false);
        h.star.setGravity(Gravity.CENTER);
        h.star.setOnClickListener(v -> togglePin(h.key));   // its own 48 dp target; the rest of the row opens the detail
        LinearLayout names = column();
        h.name = label("", 15, TEXT, false);
        h.name.setSingleLine(true);
        h.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        h.sub = label("", 13, MUTED, false);
        h.sub.setSingleLine(true);
        h.sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        names.addView(h.name);
        names.addView(h.sub);
        for (int i = 0; i < SIG_EXTRA.length; i++) {
            h.extra[i] = label("", 13, MUTED, false);
            h.extra[i].setTypeface(Typeface.MONOSPACE);
            h.extra[i].setSingleLine(true);
            h.extra[i].setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        LinearLayout val = column();
        val.setGravity(Gravity.END);
        h.value = label("", 17, TEXT, true);
        h.value.setSingleLine(true);
        h.value.setEllipsize(android.text.TextUtils.TruncateAt.END);
        h.value.setGravity(Gravity.END);
        h.flash = new Flash(h.value);
        h.was = label("", 12, MUTED, false);
        h.was.setSingleLine(true);
        h.was.setEllipsize(android.text.TextUtils.TruncateAt.END);
        h.was.setGravity(Gravity.END);
        val.addView(h.value, new LinearLayout.LayoutParams(-1, -2));
        val.addView(h.was, new LinearLayout.LayoutParams(-1, -2));
        h.updated = label("", 13, MUTED, false);
        h.updated.setSingleLine(true);
        h.updated.setGravity(Gravity.END);
        TextView chevron = label("\u203a", 18, INK3, false);
        LinearLayout line = signalLine(h.star, names, h.extra, val, h.updated, chevron);
        line.setMinimumHeight(dp(56));
        line.setPadding(0, dp(4), dp(8), dp(4));
        line.setTag(h);
        return line;
    }

    /** Prop ID, Hex, Type, Area, Access, Mode of a row in the current source ("\u2014" where the source has none). */
    private String[] signalFacts(SignalStore.Row row) {
        String dash = "\u2014";
        String id = Integer.toUnsignedString(row.prop);
        if (adaptMode) return new String[] {id, VhalNames.shortHex(row.prop), dash, dash, dash, dash};
        if (apvpMode) {
            ApvpConfig cfg = apvpConfig;
            ApvpConfig.Signal sig = cfg != null ? cfg.byId(row.prop) : null;
            return new String[] {id, VhalNames.shortHex(row.prop), sig == null ? dash : sig.typeName(), dash,
                    sig == null ? dash : sig.readOnly ? "R" : "RW", dash};
        }
        VhalNames.Info info = vhalNames.info(row.prop);
        return new String[] {id, VhalNames.hex(row.prop), VhalNames.dataTypeName(row.prop), String.valueOf(row.area),
                info == null ? dash : VhalNames.accessShort(info.access), info == null ? dash : VhalNames.modeShort(info.changeMode)};
    }

    /** First line: the property name, or the hex id when the car gives none (hundreds of same titles cannot be scanned). */
    private String signalTitle(SignalStore.Row row) {
        if (!row.name.isEmpty()) return row.name;
        return adaptMode || apvpMode ? VhalNames.shortHex(row.prop) : VhalNames.hex(row.prop);
    }

    /** Muted second line: a plain label from the name (VHAL, ADAPT) or the module (APVP); the hex id where no label exists. */
    private String signalSub(SignalStore.Row row, String[] facts) {
        String s;
        if (row.name.isEmpty()) s = apvpMode ? "Unknown signal" : "Vendor property";
        else if (apvpMode) {
            ApvpConfig cfg = apvpConfig;
            ApvpConfig.Signal sig = cfg != null ? cfg.byId(row.prop) : null;
            s = sig == null || sig.module == null ? "" : sig.module;
        } else s = SignalText.label(row.name, adaptMode ? SignalText.modulePrefix(adaptModule) : null);
        if (s.isEmpty()) s = facts[1];
        if (row.display.startsWith("[hidden]")) s += " \u00b7 private, never read";
        return s;
    }

    private boolean signalNoTime(SignalStore.Row row, String mode) {
        return "static".equals(mode) || row.updatedAtMs <= 0 || row.display.startsWith("[string]") || row.display.startsWith("[hidden]");
    }

    private void bindSignalRow(View view, SignalStore.Row row) {
        SigHolder h = (SigHolder) view.getTag();
        h.star.setText(row.pinned ? "\u2605" : "\u2606");
        h.star.setTextColor(row.pinned ? ACCENT : INK3);
        h.star.setContentDescription(row.pinned ? "Unpin" : "Pin to top");
        boolean changed = row.changedSnapshot;
        // changed since the snapshot: neutral raised row + "was X" under the value (blue stays for selected/primary)
        view.setBackground(changed ? rounded(RAISED, RAISED, 10) : null);
        String[] f = signalFacts(row);
        h.name.setText(signalTitle(row));
        h.name.setTextColor(row.name.isEmpty() ? MUTED : TEXT);
        h.sub.setText(signalSub(row, f));
        for (int i = 0; i < SIG_EXTRA.length; i++) {
            h.extra[i].setText(f[i]);
            h.extra[i].setVisibility(sigCols[i] ? View.VISIBLE : View.GONE);
        }
        h.value.setText(row.display);
        h.was.setText(changed ? SignalText.was(row.snapshot) : "");
        h.was.setVisibility(changed ? View.VISIBLE : View.GONE);
        // flash only when the same row's text changed since its last bind; a recycled row (new key) never flashes
        int source = adaptMode ? 2 : apvpMode ? 1 : 0;
        boolean sameRow = h.key == row.key && h.source == source;
        String before = h.shown;
        h.key = row.key;
        h.source = source;
        h.shown = row.display;
        h.flash.rest(Color.TRANSPARENT);
        if (!sameRow) h.flash.stop();
        else if (Motion.shouldFlash(before, row.display)) h.flash.fire();
        long now = System.currentTimeMillis();
        boolean fresh = row.changedAtMs > 0 && now - row.changedAtMs < 5000;
        h.value.setTextColor(row.status != 0 ? MUTED : fresh ? ACCENT : TEXT);
        h.updated.setText(signalNoTime(row, f[5]) ? "\u2014" : fmtTime.format(new Date(row.updatedAtMs)));
    }

    private void togglePin(long key) {
        if (key == Long.MIN_VALUE) return;
        if (!pinnedKeys.remove(key)) pinnedKeys.add(key);
        savePins();
        updateSignalPage();
    }

    /** Row detail (design/ui/v4/signals-dlg-detail.html): value, "was X", every technical field, Close + Pin. */
    private void showSignalDetail(final SignalStore.Row row) {
        final Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(22), dp(24), dp(20));
        String[] f = signalFacts(row);
        String src = adaptMode ? "ADAPT" : apvpMode ? "APVP" : "VHAL";
        TextView title = label(signalTitle(row), 20, row.name.isEmpty() ? MUTED : TEXT, true);
        title.setMaxLines(2);
        box.addView(title);
        box.addView(label(signalSub(row, f) + " \u00b7 " + src + (row.changedSnapshot ? " \u00b7 changed since the snapshot" : ""),
                14, MUTED, false), topMargin(6));
        LinearLayout big = row();
        big.setGravity(Gravity.CENTER_VERTICAL);
        TextView value = label(row.display, row.display.length() > 18 ? 22 : 34, row.status != 0 ? MUTED : TEXT, true);
        value.setMaxLines(3);
        value.setEllipsize(android.text.TextUtils.TruncateAt.END);
        big.addView(value, new LinearLayout.LayoutParams(0, -2, 1f));
        SignalStore st = store();
        if (row.changedSnapshot) {
            String was = SignalText.was(row.snapshot) + (row.snapshot != null && st.hasSnapshot()
                    ? " at the snapshot " + fmtTime.format(new Date(st.snapshotAtMs())) : "");
            TextView w = label(was, 14, MUTED, false);
            w.setMaxLines(2);
            big.addView(w, withMarginLeft(0, -2, 1f, 14));
        }
        box.addView(big, topMargin(14));
        String area = adaptMode || apvpMode ? f[3] : f[3] + " (" + VhalNames.areaTypeName(row.prop).toLowerCase(Locale.ROOT) + ")";
        String access = f[4].contains("W") ? f[4] + " \u00b7 the app only reads" : f[4];
        ApvpConfig cfg = apvpConfig;
        ApvpConfig.Signal sig = apvpMode && cfg != null ? cfg.byId(row.prop) : null;
        String source = adaptMode ? "ADAPT module " + adaptModule : apvpMode ? "APVP stream" + (sig != null && sig.module != null && !sig.module.isEmpty() ? " \u00b7 " + sig.module : "")
                : "VHAL stream";
        String[][] cells = {{"Prop ID", f[0]}, {"Hex", f[1]}, {"Type", f[2]}, {"Area", area}, {"Access", access}, {"Mode", f[5]},
                {"Updated", signalNoTime(row, f[5]) ? "\u2014" : fmtTime.format(new Date(row.updatedAtMs))}, {"Source", source}};
        LinearLayout grid = column();
        grid.setBackground(rounded(INSET, LINE, 12));
        grid.setPadding(dp(20), dp(10), dp(20), dp(14));
        for (int i = 0; i < cells.length; i += 2) {
            LinearLayout r = row();
            for (int j = i; j < i + 2; j++) {
                LinearLayout cell = column();
                cell.addView(label(cells[j][0], 13, MUTED, false));
                TextView v = label(cells[j][1], 15, TEXT, false);
                v.setTypeface(Typeface.MONOSPACE);
                v.setMaxLines(2);
                cell.addView(v, topMargin(2));
                r.addView(cell, withMarginLeft(0, -2, 1f, j == i ? 0 : 16));
            }
            grid.addView(r, topMargin(i == 0 ? 0 : 12));
        }
        box.addView(grid, topMargin(16));
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView close = button("Close", false);
        close.setOnClickListener(v -> dismissAnimated(dialog));
        buttons.addView(close);
        TextView pin = button(row.pinned ? "\u2605 Unpin" : "\u2606 Pin to top", true);
        pin.setOnClickListener(v -> { dismissAnimated(dialog); togglePin(row.key); });
        buttons.addView(pin, marginLeft(10));
        box.addView(buttons, topMargin(18));
        showDialog(dialog, box, 620);
    }

    /** Columns picker: adds Prop ID / Hex / Type / Area / Access / Mode back to the table, at most three. */
    private void showSignalColumns() {
        final Dialog dialog = newDialog();
        LinearLayout box = dialogBox("Columns");
        TextView sub = label("Name, value and updated always show. Add up to " + SIG_EXTRA_MAX
                + " technical columns; every field is in the row's detail too.", 15, MUTED, false);
        sub.setLineSpacing(0, 1.2f);
        box.addView(sub, topMargin(6));
        final LinearLayout rows = column();
        box.addView(rows, topMargin(10));
        final Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            rows.removeAllViews();
            int picked = 0;
            for (boolean b : sigCols) if (b) picked++;
            for (int i = 0; i < SIG_EXTRA.length; i++) {
                final int k = i;
                boolean on = sigCols[i];
                LinearLayout r = row();
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.addView(checkBox(on), new LinearLayout.LayoutParams(dp(22), dp(22)));
                r.addView(label(SIG_EXTRA[i], 15, TEXT, false), withMarginLeft(0, -2, 1f, 14));
                r.setOnClickListener(v -> { sigCols[k] = !sigCols[k]; saveSignalCols(); applySignalCols(); fill[0].run(); });
                setUsable(r, on || picked < SIG_EXTRA_MAX);
                if (i > 0) rows.addView(divider());
                rows.addView(r, new LinearLayout.LayoutParams(-1, dp(48)));
            }
        };
        fill[0].run();
        TextView done = button("Done", true);
        done.setOnClickListener(v -> dismissAnimated(dialog));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.gravity = Gravity.END;
        dl.topMargin = dp(16);
        box.addView(done, dl);
        showDialog(dialog, box, 520);
    }

    /** Tick box: accent fill with a tick when on (selected), a grey ring when off. */
    private TextView checkBox(boolean on) {
        TextView t = label(on ? "\u2713" : "", 14, ON_ACCENT, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(on ? ACCENT : 0, on ? ACCENT : INK3, 5));
        return t;
    }

    private void loadSignalCols() {
        String s = getSharedPreferences(AdbSession.PREFS, MODE_PRIVATE).getString("signal_cols", "");
        for (int i = 0; i < sigCols.length; i++) sigCols[i] = i < s.length() && s.charAt(i) == '1';
    }

    private void saveSignalCols() {
        StringBuilder b = new StringBuilder();
        for (boolean on : sigCols) b.append(on ? '1' : '0');
        getSharedPreferences(AdbSession.PREFS, MODE_PRIVATE).edit().putString("signal_cols", b.toString()).apply();
    }

    private void applySignalCols() {
        for (int i = 0; i < sigHeadExtra.length; i++) sigHeadExtra[i].setVisibility(sigCols[i] ? View.VISIBLE : View.GONE);
        if (signalAdapter != null) signalAdapter.notifyDataSetChanged();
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
        File saved = savedLogsDir();
        saved.mkdirs();
        fileRoots.put("logs", saved);
        rootLabels.put("logs", "Logs");
    }

    private void buildFilesPage(LinearLayout main) {
        main.setPadding(dp(24), dp(22), dp(24), dp(22));
        LinearLayout left = column();
        main.addView(left, new LinearLayout.LayoutParams(0, -1, 1.25f));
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
        filterAll = button("All", false);
        filterAll.setOnClickListener(v -> setApkOnly(false));
        nav.addView(filterAll, marginLeft(10));
        filterApk = button("APK only", false);
        filterApk.setOnClickListener(v -> setApkOnly(true));
        nav.addView(filterApk, marginLeft(6));
        left.addView(nav);
        fileMessage = label("", 12, MUTED, false);
        fileMessage.setPadding(dp(2), dp(4), 0, 0);
        left.addView(fileMessage);
        paintFilter();

        LinearLayout listCard = column();
        listCard.setBackground(rounded(INSET, LINE, 16));
        listCard.setPadding(dp(6), dp(6), dp(6), dp(6));
        ListView list = lineList();
        fileAdapter = new BaseAdapter() {
            @Override public int getCount() { return fileItems.size(); }
            @Override public Object getItem(int position) { return fileItems.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout line = convertView instanceof LinearLayout ? (LinearLayout) convertView : makeFileRow();
                File f = fileItems.get(position);
                boolean apk = FileOps.isApk(f);
                ((TextView) line.getChildAt(0)).setText(f.isDirectory() ? "📁" : apk ? "📦" : "📄");
                TextView name = (TextView) line.getChildAt(1);
                name.setText(f.getName());
                // keep the APK tag right after the name and visible for long names
                name.setMaxWidth(Math.max(dp(80), parent.getWidth() - dp(40 + 24 + 220 + (apk ? 60 : 0))));
                line.getChildAt(2).setVisibility(apk ? View.VISIBLE : View.GONE);
                String date = fmtDate.format(new Date(f.lastModified()));
                ((TextView) line.getChildAt(4)).setText(f.isDirectory() ? date : FileOps.size(f.length()) + " · " + date);
                boolean sel = f.equals(selectedFile);
                line.setBackground(sel ? new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                        new android.graphics.drawable.ColorDrawable(ACCENT),
                        new android.graphics.drawable.InsetDrawable(new android.graphics.drawable.ColorDrawable(RAISED), dp(3), 0, 0, 0)}) : null);
                return line;
            }
        };
        list.setAdapter(fileAdapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            File f = fileItems.get(position);
            if (f.isDirectory()) openDir(f);
            else if (f.equals(selectedFile)) showFileActions(f); // second tap: the copy/delete menu as before
            else selectFile(f);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> { showFileActions(fileItems.get(position)); return true; });
        listCard.addView(list, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams lcp = new LinearLayout.LayoutParams(-1, 0, 1f);
        lcp.topMargin = dp(6);
        left.addView(listCard, lcp);

        // right: selected file card, then Wi-Fi share
        LinearLayout side = column();
        main.addView(side, withMarginLeft(0, -1, 1f, 16));
        side.addView(buildFileCard(), new LinearLayout.LayoutParams(-1, -2));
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
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(dp(200), dp(200));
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
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, 0, 1f);
        rp.topMargin = dp(14);
        side.addView(right, rp);
        paintShare();
        showSelected();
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
        line.addView(name);
        line.addView(apkTag(), marginLeft(10));
        line.addView(spacer());
        TextView meta = label("", 12, MUTED, false);
        meta.setTypeface(Typeface.MONOSPACE);
        meta.setGravity(Gravity.END);
        line.addView(meta, new LinearLayout.LayoutParams(dp(220), -2));
        return line;
    }

    private TextView apkTag() {
        TextView t = label("APK", 10, BG, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(6), dp(2), dp(6), dp(2));
        t.setBackground(rounded(ACCENT, ACCENT, 5));
        return t;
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
        List<File> all = FileOps.list(dir);
        fileItems = apkOnlyFilter ? FileOps.apkOnly(all) : all;
        if (selectedFile != null && !fileItems.contains(selectedFile)) selectFile(null);
        fileAdapter.notifyDataSetChanged();
        if (fileItems.isEmpty()) fileSay(!dir.canRead() ? "Cannot read this folder (no permission)"
                : apkOnlyFilter && !all.isEmpty() ? "No APK files here" : "Empty folder", MUTED);
        else fileSay(fileItems.size() + " items · " + FileOps.countApks(fileItems) + " APK", INK3);
    }

    // ---- Files: filter and selected-file card (design/ui/files/files-B-file-card.html) ----------

    private boolean apkOnlyFilter;
    private File selectedFile;
    private TextView filterAll, filterApk, cardName, cardTag, cardNote, cardInstall, cardCopy;
    private final TextView[] cardKeys = new TextView[5], cardVals = new TextView[5];
    private final View[] cardRows = new View[5];

    private void setApkOnly(boolean on) {
        apkOnlyFilter = on;
        paintFilter();
        if (fileDir != null) openDir(fileDir);
    }

    private void paintFilter() {
        filterAll.setBackground(apkOnlyFilter ? rounded(RAISED, LINE, 12) : rounded(PANEL, ACCENT, 12));
        filterApk.setBackground(apkOnlyFilter ? rounded(PANEL, ACCENT, 12) : rounded(RAISED, LINE, 12));
    }

    private View buildFileCard() {
        LinearLayout c = column();
        c.setBackground(rounded(PANEL, LINE, 16));
        c.setPadding(dp(20), dp(16), dp(20), dp(18));
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(cap("SELECTED FILE"), new LinearLayout.LayoutParams(0, -2, 1f));
        cardTag = apkTag();
        head.addView(cardTag);
        c.addView(head);
        cardName = label("", 17, TEXT, true);
        cardName.setPadding(0, dp(10), 0, dp(6));
        cardName.setSingleLine(true);
        cardName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        c.addView(cardName);
        String[] keys = {"Size", "Package", "Version", "Signer", "On the car"};
        for (int i = 0; i < keys.length; i++) {
            LinearLayout kv = column();
            LinearLayout r = row();
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, dp(7), 0, dp(7));
            cardKeys[i] = label(keys[i], 13, MUTED, false);
            r.addView(cardKeys[i], new LinearLayout.LayoutParams(dp(96), -2));
            cardVals[i] = label("", 13, TEXT, false);
            cardVals[i].setTypeface(Typeface.MONOSPACE);
            cardVals[i].setGravity(Gravity.END);
            cardVals[i].setSingleLine(true);
            cardVals[i].setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            r.addView(cardVals[i], new LinearLayout.LayoutParams(0, -2, 1f));
            kv.addView(r);
            if (i < keys.length - 1) kv.addView(divider());
            cardRows[i] = kv;
            c.addView(kv);
        }
        LinearLayout buttons = row();
        buttons.setPadding(0, dp(14), 0, 0);
        cardInstall = button("Install", true);
        cardInstall.setOnClickListener(v -> { if (selectedFile != null && FileOps.isApk(selectedFile)) installApk(selectedFile); });
        buttons.addView(cardInstall, new LinearLayout.LayoutParams(0, -2, 1f));
        cardCopy = button("Copy to Received", false);
        cardCopy.setOnClickListener(v -> { if (selectedFile != null) copyFile(selectedFile, inboxDir(), "Received"); });
        buttons.addView(cardCopy, withMarginLeft(0, -2, 1f, 10));
        c.addView(buttons);
        cardNote = label("Install asks to confirm the package and signer, then the PIN.", 12, MUTED, false);
        cardNote.setPadding(0, dp(12), 0, 0);
        c.addView(cardNote);
        return c;
    }

    private void selectFile(File f) {
        selectedFile = f;
        if (fileAdapter != null) fileAdapter.notifyDataSetChanged();
        showSelected();
    }

    /** Fills the card; APK facts are parsed off the UI thread and dropped if the selection changed meanwhile. */
    private void showSelected() {
        File f = selectedFile;
        boolean apk = f != null && FileOps.isApk(f);
        cardName.setText(f == null ? "Select a file" : f.getName());
        cardName.setTextColor(f == null ? MUTED : TEXT);
        cardTag.setVisibility(apk ? View.VISIBLE : View.GONE);
        cardRows[0].setVisibility(f != null && !apk ? View.VISIBLE : View.GONE);
        for (int i = 1; i < cardRows.length; i++) { cardRows[i].setVisibility(apk ? View.VISIBLE : View.GONE); cardVals[i].setText("…"); }
        if (f != null) cardVals[0].setText(FileOps.size(f.length()));
        cardInstall.setVisibility(f == null ? View.GONE : View.VISIBLE);
        cardInstall.setEnabled(apk);
        cardInstall.setAlpha(apk ? 1f : 0.35f);
        File parent = f == null ? null : f.getParentFile();
        cardCopy.setVisibility(f != null && !inboxDir().equals(parent) ? View.VISIBLE : View.GONE);
        cardNote.setVisibility(apk ? View.VISIBLE : View.GONE);
        if (!apk) return;
        new Thread(() -> {
            android.content.pm.PackageManager pm = getPackageManager();
            android.content.pm.PackageInfo info = pm.getPackageArchiveInfo(f.getPath(), 0);
            final String[] v = new String[4];
            if (info == null) { v[0] = "unreadable APK"; v[1] = v[2] = v[3] = "-"; }
            else {
                v[0] = info.packageName;
                v[1] = info.versionName + " (" + info.getLongVersionCode() + ")";
                v[2] = apkSigner(f, 4);
                try {
                    android.content.pm.PackageInfo cur = pm.getPackageInfo(info.packageName, 0);
                    v[3] = cur.versionName + " · " + ApkInstall.compare(info.getLongVersionCode(), cur.getLongVersionCode());
                } catch (android.content.pm.PackageManager.NameNotFoundException e) { v[3] = "not installed"; }
            }
            runOnUiThread(() -> {
                if (f != selectedFile) return;
                for (int i = 0; i < 4; i++) cardVals[i + 1].setText(v[i]);
            });
        }).start();
    }

    /** True while the Files message is a "GMW not ready" error; cleared when GMW comes up. */
    private boolean fileNoGmw;

    private void fileSay(String value, int color) {
        fileNoGmw = false;
        fileMessage.setText(value);
        fileMessage.setTextColor(color);
    }

    private void showFileActions(File f) {
        Dialog dialog = newDialog();
        LinearLayout box = dialogBox(f.getName());
        TextView info = label((f.isDirectory() ? "Folder" : FileOps.size(f.length())) + " · "
                + fmtDate.format(new Date(f.lastModified())) + "\n" + f.getPath(), 13, INK3, false);
        info.setTypeface(Typeface.MONOSPACE);
        box.addView(info);
        LinearLayout actions = column();
        actions.setPadding(0, dp(14), 0, 0);
        if (FileOps.isApk(f)) actions.addView(actionButton("Install this APK", true, () -> { dismissAnimated(dialog); installApk(f); }));
        for (Map.Entry<String, File> e : fileRoots.entrySet()) {
            File dest = e.getKey().equals("internal") ? new File(e.getValue(), "Download") : e.getValue();
            if (dest.equals(f.getParentFile())) continue;
            final String label = rootLabels.get(e.getKey());
            actions.addView(actionButton("Copy to " + label + (e.getKey().equals("internal") ? " /Download" : ""), false,
                    () -> { dismissAnimated(dialog); copyFile(f, dest, label); }));
        }
        actions.addView(actionButton("Delete", false, () -> {
            dismissAnimated(dialog);
            confirm("Delete?", f.getPath() + (f.isDirectory() ? "\n\nDeletes the folder and everything in it. Cannot be undone."
                    : "\n\nCannot be undone."), () -> {
                boolean ok = FileOps.deleteTree(f);
                addHistory((ok ? "✓ " : "✗ ") + "delete " + f.getPath());
                fileSay(ok ? "Deleted" : "Could not delete everything", ok ? OK : BAD);
                openDir(fileDir);
            });
        }));
        actions.addView(actionButton("Close", false, () -> dismissAnimated(dialog)));
        box.addView(actions);
        showDialog(dialog, box, 620);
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
        if (!gmwUp) { fileSay("GMW not ready", BAD); fileNoGmw = true; return; }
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

    private static final long PAIR_MS = 60 * 1000L;
    private RemoteHost remoteHost;
    private RemoteCode remoteCode;
    private long remoteEnd;
    private boolean remoteNoLimit;
    private TextView remoteStatus, remoteIdText, remoteCodeText, remoteLeft, remoteMsg, remoteStart, remoteCap;
    private final View[] pathDot = new View[4], pathLink = new View[3];
    private final TextView[] pathLabel = new TextView[4];
    private boolean adbListening;
    private View remoteDot;
    private RingView remoteRing;
    private final LinearLayout[] levelRows = new LinearLayout[3];
    private final View[] levelRadios = new View[3];
    private TextView levelNote, bannerText, bannerExtend, summaryLevelV, summarySinceV, summaryDataV, summaryReqV;
    private LinearLayout recentBox, bannerBox;
    private long remoteTotalMs;     // session length chosen at Start, ms; 0 = no limit
    private long bannerUntil, sinceShown = -1;
    private String bannerMsg = "";
    private int recentOk, recentDenied;
    private static final long EXTEND_MS = 30 * 60_000L, MAX_SESSION_MS = 4 * 60 * 60_000L;
    private Dialog pairDialog;
    private final Runnable pairClose = this::dismissPair;
    private String codeTarget = "";

    /** New code: digits fade out (100 ms), the text swaps, then fade back in (100 ms). Empty or first code snaps. */
    private void setCodeText(String value) {
        if (value.equals(codeTarget)) return;
        codeTarget = value;
        TextView t = remoteCodeText;
        t.animate().cancel();
        if (!animsOn() || value.isEmpty() || t.getText().length() == 0 || !t.isShown() || !resumed) {
            t.setText(value);
            t.setAlpha(1f);
            return;
        }
        t.animate().alpha(0f).setDuration(100).setInterpolator(EASE).withEndAction(() -> {
            t.setText(codeTarget);
            t.animate().alpha(1f).setDuration(100).setInterpolator(EASE).start();
        }).start();
    }

    private static final String[] LEVEL_HINT = {
            "Checks that the link to the car works. Anything else gets Permission denied; the connection stays up.",
            "Pull files, list folders, screenshot, logcat, system info. Cannot push, delete, install or open a free shell.",
            "Terminal, screen mirror, file push and pull, APK install. The same reach as a shell on the car."};

    private LinearLayout levelRow(RemoteFilter.Level l) {
        LinearLayout line = row();
        line.setGravity(Gravity.TOP);
        line.setPadding(dp(14), dp(12), dp(14), dp(12));
        View radio = new View(this);
        levelRadios[l.ordinal()] = radio;
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(dp(20), dp(20));
        rp.topMargin = dp(3);
        line.addView(radio, rp);
        LinearLayout text = column();
        LinearLayout title = row();
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.addView(label(l.label, 16, TEXT, true));
        boolean def = l == RemoteFilter.Level.TEST;
        TextView tag = label(def ? "Default" : "PIN", 11, def ? MUTED : ACCENT, false);
        tag.setPadding(dp(8), dp(2), dp(8), dp(2));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.leftMargin = dp(10);
        title.addView(tag, tp);
        text.addView(title);
        TextView d = label(LEVEL_HINT[l.ordinal()], 12, MUTED, false);
        d.setPadding(0, dp(4), 0, 0);
        text.addView(d);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
        tl.leftMargin = dp(12);
        line.addView(text, tl);
        line.setOnClickListener(v -> chooseLevel(l));
        return line;
    }

    /** Paints the three level rows and the note under them. Greyed out while Remote is on: a change would cut the live session. */
    private void paintLevels() {
        if (levelRows[0] == null) return;
        RemoteFilter.Level cfg = configuredLevel();
        boolean locked = remoteHost != null;
        for (RemoteFilter.Level l : RemoteFilter.Level.values()) {
            boolean sel = l == cfg;
            levelRows[l.ordinal()].setBackground(rounded(sel ? alpha(ACCENT, 31) : PANEL, sel ? ACCENT : LINE, 14));
            levelRows[l.ordinal()].setAlpha(locked ? 0.4f : 1f);
            levelRadios[l.ordinal()].setBackground(rounded(sel ? ACCENT : 0x00000000, sel ? ACCENT : INK3, 10));
        }
        levelNote.setText(locked ? "Locked while Remote is on. Stop Remote to change it."
                : "Set it before Start. It stays fixed for the whole session.");
    }
    private android.content.SharedPreferences remotePerms() {
        return getSharedPreferences("remote", MODE_PRIVATE);
    }

    private final java.util.function.Consumer<String> remoteSink = msg -> { remoteMsg.setText(msg); remoteMsg.setTextColor(BAD); };

    /** Level chosen in the car screen. A live session is only lowered from it; raising waits for the next connection. */
    private RemoteFilter.Level configuredLevel() { return RemoteFilter.Level.of(remotePerms().getInt("level", 0)); }

    /** Lowering needs no PIN; raising asks for it and applies to the next connection. */
    private void chooseLevel(RemoteFilter.Level l) {
        if (remoteHost != null) { remoteSink.accept("Stop Remote to change permissions"); return; }
        RemoteFilter.Level cfg = configuredLevel();
        if (l == cfg) return;
        if (l.ordinal() < cfg.ordinal()) applyLevel(l);
        else requirePin(() -> applyLevel(l), remoteSink);
    }

    private void applyLevel(RemoteFilter.Level l) {
        remotePerms().edit().putInt("level", l.ordinal()).apply();
        paintLevels();
    }

    private void clearRecent() {
        recentOk = 0;
        recentDenied = 0;
        if (recentBox == null) return;
        recentBox.removeAllViews();
        recentBox.setTag("empty");
        recentBox.addView(label("No requests yet", 13, INK3, false));
    }

    private void addRecent(String name, boolean allowed, String reason) {
        if (recentBox == null) return;
        if ("empty".equals(recentBox.getTag())) { recentBox.removeAllViews(); recentBox.setTag(null); }
        LinearLayout line = row();
        line.setPadding(0, dp(5), 0, dp(5));
        line.addView(label(new SimpleDateFormat("HH:mm", Locale.US).format(new Date()), 12, INK3, false), new LinearLayout.LayoutParams(dp(54), -2));
        line.addView(label(name, 13, TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        line.addView(label(allowed ? "allowed" : "Permission denied", 12, allowed ? OK : ACCENT, false));
        recentBox.addView(line, 0);
        while (recentBox.getChildCount() > 6) recentBox.removeViewAt(recentBox.getChildCount() - 1);
    }

    private void showBanner(String msg, long ms) {
        bannerMsg = msg;
        bannerUntil = System.currentTimeMillis() + ms;
    }

    private boolean canExtend() { return remoteTotalMs > 0 && remoteTotalMs + EXTEND_MS <= MAX_SESSION_MS; }

    /** Adds 30 minutes to the running Remote session, up to 4 hours in total. Allow all asks for the PIN first. */
    private void extendSession() {
        if (!canExtend()) return;
        remoteEnd += EXTEND_MS;
        remoteTotalMs += EXTEND_MS;
        addHistory("Remote +30 min");
        showBanner("+30 min \u00b7 ends at " + new SimpleDateFormat("HH:mm", Locale.US).format(new Date(remoteEnd)), 3500);
        paintRemote();
    }

    private LinearLayout buildBanner() {
        LinearLayout box = row();
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(12), dp(8), dp(12), dp(8));
        box.setBackground(rounded(PANEL, LINE, 12));
        bannerText = label("", 13, TEXT, false);
        box.addView(bannerText, new LinearLayout.LayoutParams(0, -2, 1f));
        bannerExtend = button("+30 min", true);
        bannerExtend.setOnClickListener(v -> {
            RemoteHost h = remoteHost;
            if (h != null && h.sessionLevel() == RemoteFilter.Level.ALL) requirePin(this::extendSession, remoteSink);
            else extendSession();
        });
        box.addView(bannerExtend);
        box.setVisibility(View.GONE);
        return box;
    }

    private TextView summaryCell(LinearLayout into, String key) {
        LinearLayout cell = column();
        cell.addView(label(key, 11, INK3, false));
        TextView v = label("\u2014", 15, TEXT, true);
        v.setPadding(0, dp(3), 0, 0);
        cell.addView(v);
        into.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
        return v;
    }

    private LinearLayout buildSummary() {
        LinearLayout grid = column();
        grid.setPadding(0, dp(14), 0, 0);
        LinearLayout r1 = row(), r2 = row();
        summaryLevelV = summaryCell(r1, "THIS SESSION");
        summarySinceV = summaryCell(r1, "CONNECTED SINCE");
        summaryDataV = summaryCell(r2, "DATA");
        summaryReqV = summaryCell(r2, "REQUESTS");
        grid.addView(r1);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
        gap.topMargin = dp(10);
        grid.addView(r2, gap);
        return grid;
    }

    private static String mb(long bytes) {
        return bytes < 1 << 20 ? (bytes >> 10) + " KB" : String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
    }

    private void paintSummary(RemoteHost h, RemoteGate.Session session) {
        if (summaryReqV == null) return;
        boolean connected = session != null && h != null;
        RemoteFilter.Level live = connected ? h.sessionLevel() : null;
        summaryLevelV.setText(live == null ? "\u2014" : live.label);
        summarySinceV.setText(connected ? new SimpleDateFormat("HH:mm", Locale.US).format(new Date(session.sinceMs)) : "\u2014");
        if (connected) {
            long[] t = h.traffic();
            summaryDataV.setText("\u2193 " + mb(t[0]) + "  \u2191 " + mb(t[1]));
            summaryReqV.setText(recentOk + " ok \u00b7 " + recentDenied + " denied");
        } else {
            summaryDataV.setText("\u2014");
            summaryReqV.setText("\u2014");
        }
    }

    private void paintBanner(boolean late, long leftMs, long now) {
        if (bannerBox == null) return;
        String msg = null;
        if (late) msg = "Ending in " + Math.max(1, (leftMs + 59_999) / 60_000) + " min";
        else if (now < bannerUntil) msg = bannerMsg;
        bannerBox.setVisibility(msg == null ? View.GONE : View.VISIBLE);
        if (msg != null) {
            bannerText.setText(msg);
            bannerText.setTextColor(late ? ACCENT : TEXT);
        }
        bannerExtend.setVisibility(late && canExtend() ? View.VISIBLE : View.GONE);
    }
    private static final String REMOTE_HINT = "A new code appears after expiry or first use";
    private static final String REMOTE_LIVE = "A PC is connected · the code is hidden until it leaves";

    /** Car ADB, Code gate, Tunnel, PC: lit orange when ready, green once a PC is connected. */
    private LinearLayout buildRemotePath() {
        String[] names = {"Car ADB", "Code gate", "Tunnel", "PC"};
        LinearLayout path = row();
        path.setGravity(Gravity.TOP);
        path.setPadding(0, dp(8), 0, dp(18));
        for (int i = 0; i < 4; i++) {
            LinearLayout node = column();
            node.setGravity(Gravity.CENTER_HORIZONTAL);
            pathDot[i] = new View(this);
            node.addView(pathDot[i], new LinearLayout.LayoutParams(dp(12), dp(12)));
            pathLabel[i] = label(names[i], 12, INK3, false);
            pathLabel[i].setGravity(Gravity.CENTER);
            pathLabel[i].setPadding(0, dp(6), 0, 0);
            node.addView(pathLabel[i]);
            path.addView(node, new LinearLayout.LayoutParams(dp(78), -2));
            if (i < 3) {
                pathLink[i] = new View(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(2), 1f);
                lp.topMargin = dp(5);   // centre on the 12 dp dots
                path.addView(pathLink[i], lp);
            }
        }
        return path;
    }

    /** Node colours: connected = all green, else a ready node is orange and the rest stay dim. Skips unchanged states. */
    private void paintRemotePath(boolean connected, boolean h) {
        boolean[] ready = {adbListening, h, h && remoteHost.address() != null, connected};
        for (int i = 0; i < 4; i++) {
            int color = connected ? OK : ready[i] ? ACCENT : INK4;
            Object tag = pathDot[i].getTag();
            if (!(tag instanceof Integer) || (Integer) tag != color) {
                pathDot[i].setTag(color);
                pathDot[i].setBackground(rounded(color, color, 6));
                pathLabel[i].setTextColor(connected ? OK : ready[i] ? TEXT : INK3);
            }
            if (i < 3) {
                int link = connected ? OK : ready[i] && ready[i + 1] ? ACCENT : INK4;
                Object lt = pathLink[i].getTag();
                if (!(lt instanceof Integer) || (Integer) lt != link) {
                    pathLink[i].setTag(link);
                    pathLink[i].setBackgroundColor(link);
                }
            }
        }
    }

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
        remoteCap = cap("CODE · 45 S");
        inner.addView(remoteCap);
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
        bannerBox = buildBanner();
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
        bl.topMargin = dp(10);
        c.addView(bannerBox, bl);
        c.addView(buildSummary());
        c.addView(spacer(), new LinearLayout.LayoutParams(0, 0, 1f));
        c.addView(buildRemotePath());
        LinearLayout buttons = row();
        remoteStart = button("Start", true);
        remoteStart.setOnClickListener(v -> onRemoteButton());
        buttons.addView(remoteStart, new LinearLayout.LayoutParams(-1, -2));
        c.addView(buttons);
        cols.addView(c, new LinearLayout.LayoutParams(0, -1, 1.2f));

        LinearLayout p = card("Session permissions");
        for (RemoteFilter.Level l : RemoteFilter.Level.values()) {
            levelRows[l.ordinal()] = levelRow(l);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(8);
            p.addView(levelRows[l.ordinal()], lp);
        }
        levelNote = label("", 12, MUTED, false);
        levelNote.setPadding(0, dp(4), 0, 0);
        p.addView(levelNote);
        p.addView(divider());
        p.addView(sessionLimitRow());
        LinearLayout rr = column();
        rr.setPadding(0, dp(12), 0, 0);
        rr.addView(cap("RECENT REQUESTS"));
        recentBox = column();
        rr.addView(recentBox);
        p.addView(rr);
        clearRecent();
        cols.addView(p, withMarginLeft(0, -1, 1f, 16));
        main.addView(cols, new LinearLayout.LayoutParams(-1, 0, 1f));
    }

    /**
     * Session length slider, one tick label under every step. The track is inset by half a label cell so each thumb
     * stop sits exactly over its label. Saved at once; applies to the next connection.
     */
    private LinearLayout sessionLimitRow() {
        final int steps = RemoteLimit.MINUTES.length;
        LinearLayout box = column();
        box.setPadding(0, dp(18), 0, dp(6));
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label("Session limit", 16, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView value = label("", 16, ACCENT, true);
        head.addView(value);
        box.addView(head);
        int minutes = remotePerms().getInt("limit", RemoteLimit.DEFAULT_MINUTES);
        final android.widget.SeekBar bar = new android.widget.SeekBar(this);
        bar.setMax(steps - 1);
        GradientDrawable track = rounded(LINE, LINE, 5);
        track.setSize(-1, dp(4));
        GradientDrawable fill = rounded(ACCENT, ACCENT, 5);
        fill.setSize(-1, dp(4));
        android.graphics.drawable.LayerDrawable layers = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                track, new android.graphics.drawable.ClipDrawable(fill, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL)});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        bar.setProgressDrawable(layers);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(ACCENT);
        thumb.setStroke(dp(2), BG);
        thumb.setSize(dp(16), dp(16));
        bar.setThumb(thumb);
        bar.setThumbOffset(0);   // thumb centre on the track end, so the end stops line up with the end labels
        bar.setSplitTrack(false);
        bar.setPadding(0, dp(3), 0, dp(3));
        box.addView(bar, new LinearLayout.LayoutParams(-1, dp(22)));
        final TextView[] ticks = new TextView[steps];
        LinearLayout labels = row();
        for (int k = 0; k < steps; k++) {
            int m = RemoteLimit.MINUTES[k];
            ticks[k] = label(m == 0 ? "Off" : m == 90 ? "1 h 30" : m >= 60 ? m / 60 + " h" : m + " min", 11, INK3, false);
            ticks[k].setGravity(Gravity.CENTER);
            labels.addView(ticks[k], new LinearLayout.LayoutParams(0, -2, 1f));
        }
        box.addView(labels);
        box.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int inset = (r - l) / (2 * steps);   // half a label cell on each side
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) bar.getLayoutParams();
            // margins, not padding: a SeekBar only recomputes its track when its size changes
            if (lp.leftMargin != inset) { lp.leftMargin = inset; lp.rightMargin = inset; bar.setLayoutParams(lp); }
        });
        android.widget.SeekBar.OnSeekBarChangeListener change = new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar b, int progress, boolean fromUser) {
                int m = RemoteLimit.MINUTES[progress];
                value.setText(RemoteLimit.label(m));
                for (int k = 0; k < steps; k++) ticks[k].setTextColor(k == progress ? TEXT : INK3);
                if (fromUser) remotePerms().edit().putInt("limit", m).apply();
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar b) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar b) { }
        };
        bar.setOnSeekBarChangeListener(change);
        bar.setProgress(RemoteLimit.stepOf(minutes));
        change.onProgressChanged(bar, bar.getProgress(), false);
        return box;
    }

    /** What the PC gate reports: requests (allowed or refused) for the car's list, refusals in the log, session changes as a banner. */
    private final RemoteGate.Listener remoteEvents = new RemoteGate.Listener() {
        @Override public void request(String name, boolean allowed, String reason) {
            runOnUiThread(() -> {
                if (allowed) recentOk++; else recentDenied++;
                addRecent(name, allowed, reason);
                if (!allowed) {
                    android.util.Log.w("DevTool", "Remote refused: " + name + " \u00b7 " + reason);
                    addHistory("\u2717 Remote refused: " + name + " \u00b7 " + reason);
                }
                paintRemote();
            });
        }
        @Override public void sessionEnded(String oldName, String newName) {
            String who = oldName == null ? "PC" : oldName;
            runOnUiThread(() -> {
                if (newName != null) showBanner(newName + " took over from " + who, 5000);
                else showBanner(who + " disconnected", 3000);
                paintRemote();
            });
        }
    };

    private void startRemote() {
        if (remoteHost != null || busy) return;
        busy = true;
        remoteMsg.setText("Starting...");
        new Thread(() -> {
            String err = null;
            RemoteHost h = new RemoteHost(getApplicationInfo().nativeLibraryDir + "/libtailcat.so", getFilesDir());
            RemoteCode rc = new RemoteCode();
            if (!RemoteHost.adbUp()) err = "Turn car ADB on first";
            else try { h.start(rc, this::configuredLevel, remoteEvents); } catch (Exception e) { err = "Remote failed: " + e.getMessage(); }
            final String fe = err;
            runOnUiThread(() -> {
                busy = false;
                if (fe != null) { remoteMsg.setText(fe); return; }
                remoteHost = h;
                remoteCode = rc;
                remoteEnd = RemoteLimit.endMs(System.currentTimeMillis(), remotePerms().getInt("limit", RemoteLimit.DEFAULT_MINUTES));
                remoteNoLimit = remotePerms().getInt("limit", RemoteLimit.DEFAULT_MINUTES) <= 0;
                remoteTotalMs = remoteNoLimit ? 0 : remotePerms().getInt("limit", RemoteLimit.DEFAULT_MINUTES) * 60_000L;
                remoteMsg.setText(REMOTE_HINT);
                addHistory("Remote on");
                paintRemote();
            });
        }).start();
    }

    /** One button, three commands: Start turns Remote on, Pair PC shows the address QR until a PC is in, Stop ends the session. */
    private void onRemoteButton() {
        if (remoteHost == null) { requirePin(this::startRemote, remoteSink); return; }
        RemoteGate.Session live = remoteHost.session();
        if (live == null) requirePin(this::showPairQr, remoteSink);
        else confirm("Stop Remote?", (live.name == null ? "The PC" : live.name) + " will be disconnected right away.", () -> stopRemote(true));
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
        long now = System.currentTimeMillis();
        if (h != null && now >= remoteEnd) { stopRemote(true); h = null; }
        if (h == null || h.address() == null || remoteCode == null) {
            remoteStatus.setText("Off");
            remoteStatus.setTextColor(MUTED);
            remoteDot.setVisibility(View.GONE);
            remoteIdText.setText("");
            setCodeText("");
            remoteLeft.setText("");
            remoteRing.setCode(0);
            remoteStart.setText("Start");
            paintRemotePath(false, false);
            paintBanner(false, 0, now);
            paintSummary(null, null);
            paintLevels();
            return;
        }
        RemoteGate.Session session = h.session();
        boolean connected = session != null;
        long lockLeft = connected ? 0 : h.lockedRemainingMs();
        boolean adbOff = !connected && !adbListening;
        long left = remoteEnd - now;   // huge when there is no limit: never shown as minutes
        long min = remoteNoLimit ? 0 : Math.max(1, (left + 59999) / 60000);   // MAX_VALUE + slack would overflow
        String timeText = remoteNoLimit ? "no limit" : min + " min";
        long since = connected ? session.sinceMs : -1;
        if (since != sinceShown) {
            sinceShown = since;
            if (connected) clearRecent();
        }
        if (connected) {
            remoteStatus.setText("Connected \u00b7 " + (session.name == null ? "PC" : session.name));
            remoteStatus.setTextColor(OK);
        } else if (lockLeft > 0) {
            remoteStatus.setText("Locked \u00b7 wrong codes");
            remoteStatus.setTextColor(BAD);
        } else if (adbOff) {
            remoteStatus.setText("Car ADB is off");
            remoteStatus.setTextColor(BAD);
        } else {
            remoteStatus.setText("On \u00b7 " + timeText);
            remoteStatus.setTextColor(MUTED);
        }
        remoteDot.setBackground(rounded(connected ? OK : lockLeft > 0 || adbOff ? BAD : ACCENT, connected ? OK : lockLeft > 0 || adbOff ? BAD : ACCENT, 5));
        remoteDot.setVisibility(View.VISIBLE);
        remoteStart.setText(connected ? "Stop" : "Pair PC");
        paintRemotePath(connected, true);
        paintBanner(connected && !remoteNoLimit && left <= 5 * 60_000L, left, now);
        paintSummary(h, session);
        paintLevels();
        if (currentPage != P_REMOTE) return;
        remoteIdText.setText("ID " + RemoteIdentity.deviceId(h.address()));
        boolean hint = remoteMsg.getText().toString().equals(REMOTE_HINT) || remoteMsg.getText().toString().equals(REMOTE_LIVE);
        if (hint) remoteMsg.setText(connected ? REMOTE_LIVE : REMOTE_HINT);
        if (connected) {   // the code is hidden while a PC is connected; the ring shows the session time left
            remoteCap.setText("SESSION");
            remoteCodeText.setTextSize(28);
            setCodeText("Connected");
            remoteLeft.setText(remoteNoLimit ? "no limit" : min + " min left");
            remoteRing.setArc(remoteNoLimit ? 1 : Math.max(0, left), remoteTotalMs, OK);
            return;
        }
        if (lockLeft > 0) {
            remoteCap.setText("5 WRONG CODES");
            remoteCodeText.setTextSize(28);
            setCodeText("Locked");
            remoteLeft.setText("new code in " + ((lockLeft + 999) / 1000) + " s");
            remoteRing.setArc(lockLeft, RemoteGate.LOCKOUT_MS, BAD);
            return;
        }
        if (adbOff) {
            remoteCap.setText("CAR ADB");
            remoteCodeText.setTextSize(28);
            setCodeText("Off");
            remoteLeft.setText("turn it on in the ADB page");
            remoteRing.setArc(1, 0, BAD);
            return;
        }
        remoteCap.setText("CODE \u00b7 45 S");
        remoteCodeText.setTextSize(38);
        String code = remoteCode.current(now);
        setCodeText(code.substring(0, 3) + " " + code.substring(3));
        long codeLeft = remoteCode.expiresInMs(now);
        remoteLeft.setText(((codeLeft + 999) / 1000) + " s left");
        remoteRing.setCode(codeLeft);
    }
    private void dismissPair() {
        ticker.removeCallbacks(pairClose);
        Dialog d = pairDialog;
        pairDialog = null;
        dismissAnimated(d);
    }

    /** One-time pairing: the tailcat address is shown only as a QR code, for 60 seconds. */
    private void showPairQr() {
        RemoteHost h = remoteHost;
        if (h == null || h.address() == null) return;
        final Bitmap bitmap;
        try { bitmap = qrBitmap(h.address(), 720); } catch (WriterException e) { remoteMsg.setText("QR failed"); return; }
        dismissPair();
        Dialog dialog = newDialog();
        LinearLayout box = dialogBox("Scan with the PC pairing tool");
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(label("Closes by itself after 60 seconds", 12, MUTED, false));
        ImageView image = qrImage(bitmap);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(380), dp(380));
        ip.topMargin = dp(14);
        box.addView(image, ip);
        TextView close = button("Close", true);
        close.setOnClickListener(v -> dismissPair());
        box.addView(close);
        TextView stop = button("Stop Remote", false);
        stop.setOnClickListener(v -> stopRemote(true));
        box.addView(stop);
        dialog.setOnDismissListener(d -> { image.setImageDrawable(null); ticker.removeCallbacks(pairClose); });
        pairDialog = dialog;
        showDialog(dialog, box, 520);
        ticker.postDelayed(pairClose, PAIR_MS);
    }

    // ---- Wi-Fi share ---------------------------------------------------------------------

    private void toggleShare() {
        if (share != null && share.isRunning()) { share.stop("stopped by user"); return; }
        if (!hasAllFiles()) { fileSay("Grant file access first", WARN); return; }
        confirm("Start Wi-Fi file sharing?",
                "Any device on the same Wi-Fi with the link (code in the QR) can download car/USB files and upload into \"Received\".\n"
                        + "It cannot delete or overwrite · new code each time · stops after 15 min idle",
                () -> requirePin(this::startShare, msg -> fileSay(msg, BAD)));
    }

    private void startShare() {
        computeRoots();
        Map<String, File> roots = new java.util.LinkedHashMap<>(fileRoots);
        roots.remove("inbox");
        roots.remove("logs");   // saved logs can be raw (VIN, places): never on the Wi-Fi share
        WebShare s = new WebShare(roots, inboxDir(), WebShare.newToken(), new WebShare.Listener() {
            @Override public void onEvent(String line) {
                runOnUiThread(() -> {
                    addHistory("Wi-Fi " + line);
                    shareLog.setText(line + "\n" + shareLog.getText());
                    if (currentPage == P_FILES && "inbox".equals(fileRootId)) openDir(fileDir);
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
        shareQr.setVisibility(on && link != null ? View.VISIBLE : View.GONE);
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

    /** "label · pkg · v1.2 (12) · new|update from v1.1|older than installed" from the archive itself. */
    private String describeApk(android.content.pm.PackageManager pm, File f) {
        android.content.pm.PackageInfo info = pm.getPackageArchiveInfo(f.getPath(), 0);
        if (info == null) return FileOps.size(f.length()) + " · unreadable APK";
        String state;
        try {
            android.content.pm.PackageInfo cur = pm.getPackageInfo(info.packageName, 0);
            String cmp = ApkInstall.compare(info.getLongVersionCode(), cur.getLongVersionCode());
            state = cmp.equals("update") ? "update from " + cur.versionName : cmp.equals("same") ? "same as installed"
                    : "older than installed (" + cur.versionName + ")";
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            state = "not installed";
        }
        return info.packageName + " · v" + info.versionName + " · " + state;
    }

    /** "SHA-256 AA:BB:..." of the APK's signing certificate, read from the archive itself. */
    private String apkSigner(File f, int bytes) {
        try {
            android.content.pm.PackageInfo p = getPackageManager().getPackageArchiveInfo(f.getPath(),
                    android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            android.content.pm.Signature[] s = p == null || p.signingInfo == null ? null : p.signingInfo.getApkContentsSigners();
            if (s == null || s.length == 0) return "unknown";
            return (s.length > 1 ? s.length + " signers, first " : "") + "SHA-256 " + ApkInstall.fingerprint(s[0].toByteArray(), bytes);
        } catch (RuntimeException e) {
            return "unknown";
        }
    }

    private void installApk(File apk) {
        if (busy) return;
        if (!gmwUp) { apkSay("GMW not ready", BAD); fileNoGmw = true; return; }
        android.content.pm.PackageManager pm = getPackageManager();
        android.content.pm.PackageInfo info = pm.getPackageArchiveInfo(apk.getPath(), 0);
        if (info == null) { apkSay("Not a readable APK: " + apk.getName(), BAD); return; }
        String desc = describeApk(pm, apk);
        boolean self = info.packageName.equals(getPackageName());
        boolean older = desc.contains("older than");
        String body = apk.getName() + " (" + FileOps.size(apk.length()) + ")\n" + desc
                + "\nSigner " + apkSigner(apk, 32) + "\n\n"
                + "Installs for user " + myUser() + " via GMW (root) · verifier off during the install, then restored"
                + "\nThe app gets the permissions it asks for. Install only files you trust."
                + (older ? "\n⚠ Older than installed: Android will refuse (downgrade)" : "")
                + (self ? "\n⚠ This is DEV Tool itself: it will close during the update, reopen it after" : "");
        String installedFull = installedSignerFull(info.packageName);
        String apkFull = apkSignerFull(apk);
        if (installedFull != null && apkFull != null && !installedFull.equals(apkFull)) {
            offerCleanInstall(apk, info, body, installedFull, apkFull);
            return;
        }
        confirm("Install APK?", body, () -> requirePin(() -> runInstall(apk, info), msg -> apkSay(msg, BAD)));
    }

    private void apkSay(String text, int color) {
        if (fileMessage != null) fileSay(text, color);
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
                if (apk.equals(selectedFile)) showSelected(); // re-read "On the car"
                apkSay(text, c);
            });
        }).start();
    }

    private SignalStore store() { return adaptMode ? adaptSignals : apvpMode ? apvpSignals : signals; }

    /** 0 VHAL, 1 APVP, 2 ADAPT. */
    private void setSource(int source) {
        apvpMode = source == 1;
        adaptMode = source == 2;
        styleSeg(srcSegs, source);
        adaptModuleButton.setVisibility(adaptMode ? View.VISIBLE : View.GONE);
        // ADAPT rows have no CSV format: the header button turns into a plain disabled "No CSV"
        exportButton.setText(adaptMode ? "No CSV" : "Export CSV");
        exportButton.setTextColor(adaptMode ? INK3 : ON_ACCENT);
        exportButton.setTypeface(adaptMode ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
        exportButton.setBackground(adaptMode ? rounded(PANEL, LINE, 12) : rounded(ACCENT, ACCENT, 12));
        exportButton.setEnabled(!adaptMode);
        signalNote = null;
        if (apvpMode) ensureApvp();
        if (adaptMode && currentPage == P_SIGNALS) startAdapt(); else stopAdapt();
        updateSignalPage();
    }

    // ---- ADAPT source: ECarX adapt API by reflection, read-only. One read when a module opens, then change events;
    // no polling. Opened only while the Signals page shows ADAPT; closed (unregister + disconnect) otherwise.

    private void startAdapt() {
        if (adaptOpen) return;
        adaptOpen = true;
        final int gen = ++adaptGen;
        if (!AdaptSource.platformOk(android.os.Build.PRODUCT)) {
            AdaptSource.Result r = new AdaptSource.Result();
            r.status = "ADAPT: platform not supported (" + android.os.Build.PRODUCT + ")";
            adaptResult = r;
            return;
        }
        if (adapt == null) adapt = new AdaptSource(getClassLoader(), getApplicationContext(), new Handler(Looper.getMainLooper()));
        final AdaptSource src = adapt;
        final String module = adaptModule;
        adaptExec.execute(() -> {
            AdaptSource.Result r = src.open(module, new AdaptSource.Listener() {
                @Override public void onReading(AdaptSource.Reading x) {
                    if (gen == adaptGen) adaptSignals.update(x.id, x.id, 0, x.status, x.display, System.currentTimeMillis());
                }
                @Override public void onConnection(boolean connected) { if (!connected && gen == adaptGen) adaptSignals.clear(); }
            });
            if (gen != adaptGen) return;
            Map<Integer, String> names = new HashMap<>();
            long now = System.currentTimeMillis();
            for (AdaptSource.Reading x : r.readings) {
                names.put(x.id, x.name);
                adaptSignals.update(x.id, x.id, 0, x.status, x.display, now);
            }
            adaptNames = names;
            adaptResult = r;
            runOnUiThread(() -> {
                if (r.permissionDenied && !adaptPermLogged) { adaptPermLogged = true; History.add(this, "✗ " + AdaptSource.PERMISSION_DENIED); }
                if (currentPage == P_SIGNALS) updateSignalPage();
            });
        });
    }

    private void stopAdapt() {
        if (!adaptOpen) return;
        adaptOpen = false;
        adaptGen++;
        adaptResult = null;
        adaptSignals.clear(); // live-only values
        final AdaptSource src = adapt;
        if (src != null) adaptExec.execute(src::close);
    }

    /** ADAPT module chooser (design/ui/v4/signals-dlg-adapt-module.html): 2-column tiles, the current one marked. */
    private void chooseAdaptModule() {
        if (adapt == null) adapt = new AdaptSource(getClassLoader(), getApplicationContext(), new Handler(Looper.getMainLooper()));
        List<String> modules = adapt.listModules();
        final Dialog dialog = newDialog();
        LinearLayout box = dialogBox("Choose ADAPT module");
        box.addView(label("Each module has its own signals. Values are read once, then on change.", 15, MUTED, false), topMargin(6));
        LinearLayout grid = column();
        for (int i = 0; i < modules.size(); i += 2) {
            LinearLayout r = row();
            for (int j = i; j < i + 2; j++) {
                if (j < modules.size()) {
                    final String m = modules.get(j);
                    View tile = moduleTile(m, m.equals(adaptModule));
                    tile.setOnClickListener(v -> {
                        dismissAnimated(dialog);
                        if (m.equals(adaptModule)) return;
                        stopAdapt();
                        adaptModule = m;
                        adaptResult = null;
                        adaptSignals.clear();
                        adaptModuleButton.setText("Module: " + m + " \u25be");
                        if (adaptMode && currentPage == P_SIGNALS) startAdapt();
                        updateSignalPage();
                    });
                    r.addView(tile, withMarginLeft(0, dp(64), 1f, j == i ? 0 : 12));
                } else {
                    r.addView(label("", 12, INK3, false), withMarginLeft(0, dp(64), 1f, 12));
                }
            }
            grid.addView(r, topMargin(i == 0 ? 0 : 12));
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(grid);
        int rowsN = (modules.size() + 1) / 2;
        // up to 4 rows (8 modules) show without scrolling; more scroll inside 4.5 rows so the dialog fits 668 dp
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, rowsN > 4 ? dp(64 * 4 + 12 * 4 + 32) : -2);
        sl.topMargin = dp(16);
        box.addView(sv, sl);
        TextView note = label("Private names (serial, VIN, GPS, phone) are never read and show as [hidden].", 13, MUTED, false);
        box.addView(note, topMargin(14));
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dismissAnimated(dialog));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
        cl.gravity = Gravity.END;
        cl.topMargin = dp(16);
        box.addView(cancel, cl);
        showDialog(dialog, box, 620);
    }

    /** One module tile: id + plain label; the current module has the accent edge and "✓ Current". */
    private View moduleTile(String module, boolean current) {
        LinearLayout t = column();
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(16), 0, dp(14), 0);
        t.setBackground(current ? rounded(alpha(ACCENT, 0x14), ACCENT, 12) : rounded(RAISED, RAISED_LINE, 12));
        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView id = label(module, 15, TEXT, true);
        id.setSingleLine(true);
        id.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(id, new LinearLayout.LayoutParams(0, -2, 1f));
        if (current) top.addView(label("\u2713 Current", 13, ACCENT, true), marginLeft(8));
        t.addView(top);
        TextView sub = label(SignalText.moduleLabel(module), 13, MUTED, false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(sub);
        t.setClickable(true);
        return t;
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
        if (signalAdapter == null) return;
        SignalStore st = store();
        final ApvpConfig cfg = apvpConfig;
        final Map<Integer, String> an = adaptNames;
        String query = signalSearch.getText().toString();
        java.util.function.IntFunction<String> names = adaptMode ? id -> { String n = an.get(id); return n == null ? "" : n; }
                : apvpMode ? id -> { ApvpConfig.Signal sg = cfg == null ? null : cfg.byId(id); return sg == null ? "" : sg.name; }
                : vhalNames::name;
        signalRows = st.rows(names, query, onlyChanged, pinnedKeys);
        signalItems.clear();
        int pinned = 0;
        for (SignalStore.Row r : signalRows) if (r.pinned) pinned++;
        String all = onlyChanged ? "CHANGED" : "ALL SIGNALS";
        if (adaptMode) all += " \u00b7 " + adaptModule.toUpperCase(Locale.ROOT);
        if (pinned > 0) signalItems.add("PINNED \u00b7 " + pinned);
        for (int i = 0; i < signalRows.size(); i++) {
            SignalStore.Row r = signalRows.get(i);
            if (!r.pinned && (i == 0 || signalRows.get(i - 1).pinned)) signalItems.add(all);
            signalItems.add(r);
        }
        signalAdapter.notifyDataSetChanged();

        boolean snap = st.hasSnapshot();
        AdaptSource.Result ar = adaptResult;
        String source;
        if (adaptMode) source = "ADAPT module " + adaptModule + (ar == null ? " \u00b7 starting\u2026" : "");
        else if (!apvpMode) source = vhalConnected ? "Live from VHAL" : "VHAL not found";
        else if (apvpLoading) source = "Loading the APVP table\u2026";
        else if (cfg == null) source = "APVP table not found";
        else source = (apvpConnected ? "Live from APVP" : "APVP not found") + " (location hidden)";
        String head = SignalText.headline(source, st.size(), signalRows.size(),
                snap ? new SimpleDateFormat("HH:mm", Locale.US).format(new Date(st.snapshotAtMs())) : null, !query.trim().isEmpty());
        SpannableStringBuilder sb = new SpannableStringBuilder(head);
        if (signalNote != null) span(sb, " \u00b7 " + signalNote, signalNoteColor, false);
        if (!sb.toString().contentEquals(signalHeadStatus.getText())) signalHeadStatus.setText(sb);

        // rule 9: one sentence + one action in the card
        String err = null;
        int errColor = MUTED;
        Runnable retry = null;
        if (apvpMode && cfg == null && !apvpLoading && apvpError != null) {
            err = apvpError;
            errColor = BAD;
            retry = () -> { apvpError = null; ensureApvp(); updateSignalPage(); };
        } else if (adaptMode && ar != null && !ar.ok) {
            boolean unsupported = ar.status.equals(AdaptSource.NOT_AVAILABLE) || ar.status.startsWith("ADAPT: platform");
            err = ar.permissionDenied ? AdaptSource.PERMISSION_DENIED : ar.status;
            errColor = unsupported ? MUTED : BAD;
            retry = () -> { stopAdapt(); if (currentPage == P_SIGNALS) startAdapt(); updateSignalPage(); };
        } else if (!adaptMode && !apvpMode && !vhalConnected && st.size() == 0) {
            err = "No VHAL values: the car's VHAL service (:40004) is not reachable here. It reconnects by itself.";
        }
        signalErrorBox.setVisibility(err == null ? View.GONE : View.VISIBLE);
        if (err != null) {
            if (!err.contentEquals(signalErrorText.getText())) signalErrorText.setText(err);
            signalErrorText.setTextColor(errColor);
        }
        signalErrorRetry = retry;
        signalErrorAction.setVisibility(retry == null ? View.GONE : View.VISIBLE);

        int changed = snap ? st.changedSinceSnapshot() : st.rows(names, "", true, null).size();
        String a = String.format(Locale.US, "All  %,d", st.size()), c = String.format(Locale.US, "Changed  %,d", changed);
        if (!a.contentEquals(sigFilterSegs[0].getText())) sigFilterSegs[0].setText(a);
        if (!c.contentEquals(sigFilterSegs[1].getText())) sigFilterSegs[1].setText(c);
        styleSeg(sigFilterSegs, onlyChanged ? 1 : 0);
        String sn = snap ? "New snapshot" : "Snapshot";
        if (!sn.contentEquals(snapButton.getText())) snapButton.setText(sn);
        clearSnapButton.setVisibility(snap ? View.VISIBLE : View.GONE);
    }

    private void exportCsv() {
        if (adaptMode) return; // ADAPT rows have no CSV format; the button reads "No CSV"
        final boolean isApvp = apvpMode;
        final SignalStore st = store();
        final ApvpConfig cfg = apvpConfig;
        int count = st.size();
        if (count == 0 || (isApvp && cfg == null)) {
            signalSay(isApvp ? "no APVP values to export yet" : "no VHAL values to export yet", WARN);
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
                addHistory("Signals CSV saved: " + file.getAbsolutePath());
                signalSay("saved " + count + " rows to " + file.getName(), OK);
            } catch (java.io.IOException e) {
                signalSay("save failed: " + e.getMessage(), BAD);
            }
        });
    }

    /** Export results ride at the end of the header sentence ("· saved 622 rows to DevTool_VHAL_….csv"). */
    private void signalSay(String value, int color) {
        signalNote = value == null || value.isEmpty() ? null : value;
        signalNoteColor = color;
        updateSignalPage();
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

    // ---- System page (design/ui/system/system-G-net.html): head-unit stats, sampled only while the page is visible ----
    // Root-only values (CPU per core, cpufreq, GPU, thermal) come from one self-exiting script (SysStats/StatsRunner);
    // RAM, storage and network come from normal app APIs. Unreadable values show n/a and leave a gap in the graph.

    private final java.util.concurrent.ExecutorService statsExec = java.util.concurrent.Executors.newSingleThreadExecutor();
    private StatsRunner sysRunner;
    private TextView sysHeadStatus, cpuBig, cpuSub, coreCaption, shaderCount;
    private TextView gpuBig, gpuTemp, netKind, netRate, ramDetail, stoDetail, gpuDetail, netDetail;
    private TextView cpuDetailsBtn, memDetailsBtn, gnDetailsBtn;
    private boolean cpuDetailsOn, memDetailsOn, gnDetailsOn;
    private GraphView cpuGraph, gpuGraph, netGraph, ramGraph;
    private LinearLayout coreGrid, coreCells, shaderSquares, cpuPerCore, memBlocks, memDetails, gnDetails;
    private UsageBlock memBlock, stoBlock;
    private BarView storageBar;
    private final Map<Integer, Tile> coreTiles = new java.util.TreeMap<>();      // per-core graphs (Processor > Details)
    private final Map<Integer, CoreCell> coreCellViews = new java.util.TreeMap<>();
    private SysStats.Ring cpuRing, gpuRing, gpuCompRing, ramRing, rxRing, txRing;
    private final Map<Integer, SysStats.Ring> coreRings = new HashMap<>();
    private SysStats.Report sysPrev, sysReport;
    private Map<Integer, Float> corePct = new HashMap<>();
    private float cpuPct = Float.NaN;
    private long sysReportMs, netPrevMs, netPrevRx = -1, netPrevTx = -1;

    /** One small inset tile: title left, value right, optional graph, sub line (per-core graphs in Details). */
    private final class Tile {
        final LinearLayout box = column();
        final TextView title = label("", 12, MUTED, false);
        final TextView value = label("", 12, TEXT, false);
        final TextView sub = label("", 12, MUTED, false);
        GraphView graph;

        Tile(String name, boolean withGraph) {
            box.setBackground(rounded(BG, LINE, 12));
            box.setPadding(dp(11), dp(9), dp(11), dp(9));
            title.setText(name);
            value.setTypeface(Typeface.MONOSPACE);
            sub.setTypeface(Typeface.MONOSPACE);
            LinearLayout head = row();
            head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
            head.addView(value);
            box.addView(head);
            if (withGraph) {
                graph = new GraphView(MainActivity.this);
                graph.setMinimumHeight(dp(24));
                LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, 0, 1f);
                gp.topMargin = dp(6);
                box.addView(graph, gp);
            }
            box.addView(sub, topMargin(6));
        }
    }

    /** One compact core cell: name, %, bar, current GHz (system.html). */
    private final class CoreCell {
        final LinearLayout box = column();
        final TextView pct = label("n/a", 20, TEXT, true);
        final BarView bar = new BarView(MainActivity.this);
        final TextView ghz = label("", 12, INK3, false);

        CoreCell(String name) {
            box.addView(label(name, 13, MUTED, false));
            pct.setSingleLine(true);
            box.addView(pct, topMargin(2));
            bar.fill = MUTED;
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(6));
            bp.topMargin = dp(6);
            box.addView(bar, bp);
            box.addView(ghz, topMargin(6));
        }
    }

    /** Memory / Storage line: name + free on the right, big used value + "of N GB used", one bar. */
    private final class UsageBlock {
        final LinearLayout box = column();
        final TextView free = label("", 13, MUTED, false);
        final TextView value = label("n/a", 26, TEXT, true);
        final TextView unit = label("", 15, MUTED, false);
        final BarView bar = new BarView(MainActivity.this);

        UsageBlock(String name) {
            LinearLayout head = row();
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.addView(label(name, 15, TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
            head.addView(free);
            box.addView(head);
            LinearLayout v = row();
            v.addView(value);
            v.addView(unit, marginLeft(8));
            box.addView(v, topMargin(2));
            bar.fill = MUTED;
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(8));
            bp.topMargin = dp(8);
            box.addView(bar, bp);
        }
    }

    /** "▸ Details" toggle at a card edge, 48 dp tall. */
    private TextView detailsToggle(Runnable onTap) {
        TextView t = ghostButton("\u25b8 Details");
        t.setOnClickListener(v -> onTap.run());
        return t;
    }

    private void buildSystemPage(LinearLayout main) {
        main.setPadding(dp(24), dp(16), dp(24), dp(20));
        sysHeadStatus = label("", 15, MUTED, false);
        main.addView(pageHeader("System", sysHeadStatus));
        LinearLayout grid = row();
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, 0, 1f);
        gl.topMargin = dp(12);
        main.addView(grid, gl);

        // Processor: the main card, one big 60 s graph (per-core graphs behind Details)
        LinearLayout cpu = column();
        cpu.setBackground(rounded(PANEL, LINE, 16));
        cpu.setPadding(dp(22), dp(16), dp(22), dp(4));
        cpu.addView(cap("PROCESSOR"));
        LinearLayout big = row();
        cpuBig = label("n/a", 40, TEXT, true);
        big.addView(cpuBig);
        cpuSub = label("in use", 15, MUTED, false);
        big.addView(cpuSub, marginLeft(14));
        cpu.addView(big, topMargin(4));
        FrameLayout area = new FrameLayout(this);
        cpuGraph = new GraphView(this);
        area.addView(cpuGraph, new FrameLayout.LayoutParams(-1, -1));
        cpuPerCore = column();
        coreGrid = column();
        cpuPerCore.addView(coreGrid, new LinearLayout.LayoutParams(-1, 0, 1f));
        coreCaption = label("", 12, MUTED, false);
        coreCaption.setTypeface(Typeface.MONOSPACE);
        cpuPerCore.addView(coreCaption, topMargin(6));
        cpuPerCore.setVisibility(View.GONE);
        area.addView(cpuPerCore, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, 0, 1f);
        al.topMargin = dp(8);
        cpu.addView(area, al);
        LinearLayout axis = row();
        axis.addView(label("60 s ago", 12, INK3, false), new LinearLayout.LayoutParams(0, -2, 1f));
        axis.addView(label("now", 12, INK3, false));
        cpu.addView(axis, topMargin(4));
        coreCells = row();
        cpu.addView(coreCells, topMargin(12));
        cpuDetailsBtn = detailsToggle(() -> { cpuDetailsOn = !cpuDetailsOn; applySysDetails(); });
        cpuDetailsBtn.setPadding(0, 0, dp(12), 0);
        cpu.addView(cpuDetailsBtn, new LinearLayout.LayoutParams(-2, dp(48)));
        grid.addView(cpu, new LinearLayout.LayoutParams(0, -1, 1.45f));

        LinearLayout right = column();
        grid.addView(right, withMarginLeft(0, -1, 1f, 16));

        // Memory and storage: used / free bars (RAM graph and shared storage behind Details)
        LinearLayout mem = column();
        mem.setBackground(rounded(PANEL, LINE, 16));
        mem.setPadding(dp(22), dp(4), dp(16), dp(16));
        LinearLayout mh = row();
        mh.setGravity(Gravity.CENTER_VERTICAL);
        mh.addView(cap("MEMORY AND STORAGE"), new LinearLayout.LayoutParams(0, -2, 1f));
        memDetailsBtn = detailsToggle(() -> { memDetailsOn = !memDetailsOn; applySysDetails(); });
        mh.addView(memDetailsBtn);
        mem.addView(mh);
        memBlocks = column();
        memBlock = new UsageBlock("Memory");
        memBlocks.addView(memBlock.box);
        stoBlock = new UsageBlock("Storage");
        storageBar = stoBlock.bar;
        memBlocks.addView(stoBlock.box, topMargin(14));
        mem.addView(memBlocks);
        memDetails = column();
        ramDetail = label("", 13, MUTED, false);
        memDetails.addView(ramDetail);
        ramGraph = new GraphView(this);
        LinearLayout.LayoutParams rg = new LinearLayout.LayoutParams(-1, dp(64));
        rg.topMargin = dp(6);
        memDetails.addView(ramGraph, rg);
        stoDetail = label("", 13, MUTED, false);
        memDetails.addView(stoDetail, topMargin(8));
        memDetails.setVisibility(View.GONE);
        mem.addView(memDetails);
        right.addView(mem);

        // Graphics and network: two small graphs (GPU internals, interface and scale behind Details)
        LinearLayout gn = column();
        gn.setBackground(rounded(PANEL, LINE, 16));
        gn.setPadding(dp(22), dp(4), dp(16), dp(16));
        LinearLayout gh = row();
        gh.setGravity(Gravity.CENTER_VERTICAL);
        gh.addView(cap("GRAPHICS AND NETWORK"), new LinearLayout.LayoutParams(0, -2, 1f));
        gnDetailsBtn = detailsToggle(() -> { gnDetailsOn = !gnDetailsOn; applySysDetails(); });
        gh.addView(gnDetailsBtn);
        gn.addView(gh);
        LinearLayout gt = row();
        gt.setGravity(Gravity.CENTER_VERTICAL);
        gt.addView(label("Graphics (GPU)", 15, TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        gpuTemp = label("", 13, MUTED, false);
        gt.addView(gpuTemp);
        gn.addView(gt);
        LinearLayout gv = row();
        gpuBig = label("n/a", 26, TEXT, true);
        gv.addView(gpuBig);
        gv.addView(label("in use", 15, MUTED, false), marginLeft(8));
        gn.addView(gv);
        gpuGraph = new GraphView(this);
        gpuGraph.setMinimumHeight(dp(24));
        LinearLayout.LayoutParams gg = new LinearLayout.LayoutParams(-1, 0, 1f);
        gg.topMargin = dp(6);
        gn.addView(gpuGraph, gg);
        LinearLayout nt = row();
        nt.setGravity(Gravity.CENTER_VERTICAL);
        netKind = label("Network", 15, TEXT, false);
        nt.addView(netKind, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView lg = label("", 13, MUTED, false);
        lg.setText(legend("down", "up"));
        nt.addView(lg);
        gn.addView(nt, topMargin(10));
        netRate = label("n/a", 22, TEXT, true);
        netRate.setSingleLine(true);
        gn.addView(netRate);
        netGraph = new GraphView(this);
        netGraph.setMinimumHeight(dp(24));
        LinearLayout.LayoutParams ng = new LinearLayout.LayoutParams(-1, 0, 1f);
        ng.topMargin = dp(6);
        gn.addView(netGraph, ng);
        gnDetails = column();
        gpuDetail = label("", 12, MUTED, false);
        gpuDetail.setTypeface(Typeface.MONOSPACE);
        gnDetails.addView(gpuDetail, topMargin(6));
        LinearLayout shaders = row();
        shaders.setGravity(Gravity.CENTER_VERTICAL);
        shaders.addView(label("Shader cores", 12, MUTED, false));
        shaderSquares = row();
        shaders.addView(shaderSquares, marginLeft(8));
        shaderCount = label("n/a", 12, MUTED, false);
        shaders.addView(shaderCount, marginLeft(8));
        gnDetails.addView(shaders, topMargin(6));
        netDetail = label("", 12, MUTED, false);
        netDetail.setTypeface(Typeface.MONOSPACE);
        gnDetails.addView(netDetail, topMargin(6));
        gnDetails.setVisibility(View.GONE);
        gn.addView(gnDetails);
        LinearLayout.LayoutParams gnl = new LinearLayout.LayoutParams(-1, 0, 1f);
        gnl.topMargin = dp(16);
        right.addView(gn, gnl);
    }

    /** Shows or hides each card's Details part; the main values stay where they are. */
    private void applySysDetails() {
        cpuGraph.setVisibility(cpuDetailsOn ? View.GONE : View.VISIBLE);
        cpuPerCore.setVisibility(cpuDetailsOn ? View.VISIBLE : View.GONE);
        memBlocks.setVisibility(memDetailsOn ? View.GONE : View.VISIBLE);
        memDetails.setVisibility(memDetailsOn ? View.VISIBLE : View.GONE);
        netGraph.setVisibility(gnDetailsOn ? View.GONE : View.VISIBLE);   // the GPU graph stays and gains the compute line
        gnDetails.setVisibility(gnDetailsOn ? View.VISIBLE : View.GONE);
        cpuDetailsBtn.setText(cpuDetailsOn ? "\u25be Hide details" : "\u25b8 Details");
        memDetailsBtn.setText(memDetailsOn ? "\u25be Hide" : "\u25b8 Details");
        gnDetailsBtn.setText(gnDetailsOn ? "\u25be Hide" : "\u25b8 Details");
        if (cpuRing != null) tickSystemPaintOnly();
    }

    /** Repaint from the samples already in memory (no new sample, no root call). */
    private void tickSystemPaintOnly() {
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(memory);
        paintSystem(memory);
    }

    private LinearLayout.LayoutParams weightTop(float weight, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, weight);
        lp.topMargin = dp(topDp);
        return lp;
    }

    /** Page shown: fresh in-memory history (nothing is kept while the page is hidden). */
    private void sysOpen() {
        if (cpuRing != null) return;
        cpuRing = new SysStats.Ring(); gpuRing = new SysStats.Ring(); gpuCompRing = new SysStats.Ring();
        ramRing = new SysStats.Ring(); rxRing = new SysStats.Ring(); txRing = new SysStats.Ring();
        coreRings.clear();
        sysPrev = null; sysReport = null; sysReportMs = 0;
        netPrevRx = -1; netPrevTx = -1;
        tickSystem();
    }

    /** Page hidden: drop the history and stop touching the heartbeat (the root script exits by itself). */
    private void sysClose() {
        if (cpuRing == null) return;
        cpuRing = gpuRing = gpuCompRing = ramRing = rxRing = txRing = null;
        coreRings.clear();
        sysPrev = sysReport = null;
        if (sysRunner != null) { final StatsRunner r = sysRunner; statsExec.execute(r::reset); }
    }

    private void tickSystem() {
        if (cpuRing == null) return;
        if (sysRunner == null) sysRunner = new StatsRunner(this, SysStats.REPORT, SysStats.HEARTBEAT, SysStats::command);
        final StatsRunner runner = sysRunner;
        statsExec.execute(() -> {
            String text = runner.beat();
            SysStats.Report r = text == null ? null : SysStats.parse(text);
            if (r != null) runOnUiThread(() -> { if (currentPage == P_SYS && cpuRing != null) applySysReport(r); });
        });
        long now = SystemClock.elapsedRealtime();
        if (now - sysReportMs > 3000) {
            // no fresh root report: show gaps and n/a, never the last numbers as if live
            sysReport = null;
            sysPrev = null;
            cpuPct = Float.NaN;
            corePct = new HashMap<>();
            cpuRing.add(Float.NaN);
            gpuRing.add(Float.NaN);
            gpuCompRing.add(Float.NaN);
            for (SysStats.Ring ring : coreRings.values()) ring.add(Float.NaN);
        }
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(memory);
        ramRing.add(memory.totalMem > 0 ? 100f * (memory.totalMem - memory.availMem) / memory.totalMem : Float.NaN);
        long rx = android.net.TrafficStats.getTotalRxBytes(), tx = android.net.TrafficStats.getTotalTxBytes();
        float dt = (now - netPrevMs) / 1000f;
        boolean okNet = rx >= 0 && tx >= 0 && netPrevRx >= 0 && dt > 0.2f && rx >= netPrevRx && tx >= netPrevTx;
        rxRing.add(okNet ? (rx - netPrevRx) / dt : Float.NaN);
        txRing.add(okNet ? (tx - netPrevTx) / dt : Float.NaN);
        netPrevRx = rx; netPrevTx = tx; netPrevMs = now;
        paintSystem(memory);
    }

    private void applySysReport(SysStats.Report r) {
        cpuPct = SysStats.busyPct(sysPrev == null ? null : sysPrev.cpuTotal, r.cpuTotal);
        corePct = SysStats.corePcts(sysPrev, r);
        cpuRing.add(cpuPct);
        for (Map.Entry<Integer, Float> e : corePct.entrySet()) {
            SysStats.Ring ring = coreRings.get(e.getKey());
            if (ring == null) { ring = new SysStats.Ring(); coreRings.put(e.getKey(), ring); }
            ring.add(e.getValue());
        }
        gpuRing.add(r.gpuUtil == null ? Float.NaN : r.gpuUtil);
        gpuCompRing.add(r.gpuCompute == null ? Float.NaN : r.gpuCompute);
        sysPrev = r;
        sysReport = r;
        sysReportMs = SystemClock.elapsedRealtime();
    }

    private void ensureCoreTiles(int[] ids) {
        boolean same = ids.length == coreTiles.size();
        for (int id : ids) same &= coreTiles.containsKey(id);
        if (same) return;
        coreGrid.removeAllViews();
        coreTiles.clear();
        coreCells.removeAllViews();
        coreCellViews.clear();
        LinearLayout line = null;
        for (int i = 0; i < ids.length; i++) {
            if (i % 3 == 0) {
                line = row();
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1f);
                if (i > 0) lp.topMargin = dp(8);
                coreGrid.addView(line, lp);
            }
            Tile t = new Tile("Core " + ids[i], true);
            t.sub.setVisibility(View.GONE);
            line.addView(t.box, withMarginLeft(0, -1, 1f, i % 3 == 0 ? 0 : 8));
            coreTiles.put(ids[i], t);
            CoreCell cell = new CoreCell("Core " + ids[i]);
            coreCells.addView(cell.box, withMarginLeft(0, -2, 1f, i == 0 ? 0 : 12));
            coreCellViews.put(ids[i], cell);
        }
        for (int k = ids.length % 3; line != null && k > 0 && k < 3; k++) line.addView(new View(this), withMarginLeft(0, -1, 1f, 8));
    }

    private static String gb(long bytes) { return String.format(Locale.US, "%.1f", bytes / (double) (1L << 30)); }

    private void paintSystem(ActivityManager.MemoryInfo memory) {
        SysStats.Report r = sysReport;
        String err = sysRunner == null ? null : sysRunner.error;

        long total = 0, free = 0;
        try {
            StatFs data = new StatFs(Environment.getDataDirectory().getPath());
            total = data.getTotalBytes();
            free = data.getAvailableBytes();
        } catch (RuntimeException ignored) { }
        long shTotal = 0, shFree = 0;
        try {
            StatFs shared = new StatFs("/storage/emulated/" + myUser());
            shTotal = shared.getTotalBytes();
            shFree = shared.getAvailableBytes();
        } catch (RuntimeException ignored) { }
        boolean warn = SysStats.lowStorage(free, total) || SysStats.lowStorage(shFree, shTotal);
        long minFree = shTotal > 0 && shTotal != total ? Math.min(free, shFree) : free;

        // header: uptime and live / error state in one sentence; low storage takes the lead
        String head = SysFormat.systemStatus(SystemClock.elapsedRealtime(), r != null, err, warn, minFree);
        if (!head.contentEquals(sysHeadStatus.getText())) sysHeadStatus.setText(head);
        sysHeadStatus.setTextColor(warn ? BAD : MUTED);

        if (r != null) ensureCoreTiles(r.coreIds());
        int cores = coreCellViews.size();
        cpuBig.setText(SysStats.pct(cpuPct));
        Float cpuTemp = r == null ? null : r.tempC("thermal_ap0", "thermal_top");
        cpuSub.setText("in use" + (cpuTemp == null ? "" : String.format(Locale.US, " \u00b7 %.0f \u00b0C", cpuTemp))
                + (cores > 0 ? " \u00b7 " + cores + " cores" : ""));
        cpuGraph.set(cpuRing.snapshot(), null, 100f);
        for (Map.Entry<Integer, CoreCell> e : coreCellViews.entrySet()) {
            Float p = corePct.get(e.getKey());
            float pv = p == null ? Float.NaN : p;
            long[] f = r == null ? null : r.freqKhz.get(e.getKey());
            CoreCell cell = e.getValue();
            cell.pct.setText(SysStats.pct(pv));
            cell.bar.setFraction(Float.isNaN(pv) ? 0f : pv / 100f);
            cell.ghz.setText(f == null ? "n/a" : SysStats.ghz(f[0]));
            Tile t = coreTiles.get(e.getKey());
            if (t != null) {
                t.value.setText(SysStats.pct(pv) + " \u00b7 " + (f == null ? "n/a" : SysStats.ghz(f[0])));
                SysStats.Ring ring = coreRings.get(e.getKey());
                t.graph.set(ring == null ? null : ring.snapshot(), null, 100f);
            }
        }
        coreCaption.setText(r != null ? SysStats.coreCaption(r) : err != null ? "Root stats: " + err : "Starting root stats\u2026");

        boolean gpuOk = r != null && r.gpuUtil != null;
        gpuBig.setText(gpuOk ? r.gpuUtil + " %" : "n/a");
        Float gTemp = r == null ? null : r.tempC("thermal_gpu0");
        gpuTemp.setText(gTemp == null ? "" : String.format(Locale.US, "%.0f \u00b0C", gTemp));
        gpuGraph.set(gpuRing.snapshot(), gnDetailsOn ? gpuCompRing.snapshot() : null, 100f);
        SpannableStringBuilder gd = new SpannableStringBuilder();
        gd.append("GPU ").append(r != null && r.gpuName != null ? r.gpuName : "n/a");
        gd.append(" \u00b7 ").append(gpuOk ? SysStats.mhz(r.gpuFreqHz == null ? 0 : r.gpuFreqHz) : "n/a");
        if (r != null && r.gpuMaxHz != null) gd.append(" of ").append(SysStats.mhz(r.gpuMaxHz)).append(" max");
        gd.append("\n");
        gd.append(legend("graphics", "compute")).append(" ").append(r != null && r.gpuCompute != null ? r.gpuCompute + " %" : "n/a");
        gpuDetail.setText(gd);
        int shaders = r == null || r.gpuCores == null ? 0 : r.gpuCores;
        if (shaderSquares.getChildCount() != shaders && (r != null)) {
            shaderSquares.removeAllViews();
            for (int i = 0; i < shaders; i++) {
                View sq = new View(this);
                sq.setBackground(rounded(MUTED, MUTED, 3));
                shaderSquares.addView(sq, withMarginLeft(dp(12), dp(12), 0f, i == 0 ? 0 : 4));
            }
        }
        shaderCount.setText(shaderSquares.getChildCount() > 0 ? shaderSquares.getChildCount() + " enabled" : "n/a");

        long used = memory.totalMem - memory.availMem;
        boolean memOk = memory.totalMem > 0;
        memBlock.value.setText(memOk ? gb(used) : "n/a");
        memBlock.unit.setText(memOk ? "of " + gb(memory.totalMem) + " GB used" : "");
        memBlock.free.setText(memOk ? gb(memory.availMem) + " GB free" : "");
        memBlock.bar.setFraction(memOk ? used / (float) memory.totalMem : 0f);
        ramDetail.setText(memOk ? "Memory \u00b7 " + Math.round(100.0 * used / memory.totalMem) + " % used \u00b7 last 60 s" : "Memory \u00b7 n/a");
        ramGraph.set(ramRing.snapshot(), null, 100f);

        stoBlock.value.setText(total > 0 ? gb(total - free) : "n/a");
        stoBlock.value.setTextColor(warn ? BAD : TEXT);
        stoBlock.unit.setText(total > 0 ? "of " + gb(total) + " GB used" : "");
        stoBlock.free.setText(total > 0 ? gb(free) + " GB free" : "");
        stoBlock.free.setTextColor(warn ? BAD : MUTED);
        storageBar.fill = warn ? BAD : MUTED;
        storageBar.setFraction(total > 0 ? (total - free) / (float) total : 0f);
        storageBar.invalidate();
        String stoText = "Storage = user data" + (total > 0 ? " \u00b7 " + Math.round(100.0 * (total - free) / total) + " % used" : "");
        stoText += shTotal > 0 && shTotal != total
                ? "\nShared storage \u00b7 " + gb(shFree) + " of " + gb(shTotal) + " GB free"
                : "\nShared storage \u00b7 same space as user data";
        if (warn) stoText += "\nOnly " + gb(minFree) + " GB free \u00b7 large copies may fail";
        stoDetail.setText(stoText);
        stoDetail.setTextColor(warn ? BAD : MUTED);

        String iface = activeInterface();
        netKind.setText("Network \u00b7 " + SysFormat.ifaceKind(iface));
        float down = rxRing.last(), up = txRing.last();
        netRate.setText(Float.isNaN(down) ? "n/a" : "\u2193 " + SysStats.rate(down) + "    \u2191 " + SysStats.rate(up));
        float[] rxs = rxRing.snapshot(), txs = txRing.snapshot();
        double scale = SysStats.rateScale(rxs, txs);
        netGraph.set(rxs, txs, (float) scale);
        netDetail.setText("Interface " + (iface == null ? "not found" : iface) + " \u00b7 graph scale " + SysStats.rate(scale));
    }

    /** "━ first  ┅ second" in the graph's line colours (neutral grey: blue is kept for actions). */
    private SpannableStringBuilder legend(String first, String second) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        sb.append("\u2501");
        sb.setSpan(new ForegroundColorSpan(TEXT), 0, 1, 0);
        sb.append(" ").append(first).append("  ");
        int at = sb.length();
        sb.append("\u2505");
        sb.setSpan(new ForegroundColorSpan(MUTED), at, at + 1, 0);
        sb.append(" ").append(second);
        return sb;
    }

    // ---- Tasks page (design/ui/tasks/tasks-B-win11.html): app processes, root-sampled every 2 s while visible -------
    // One self-exiting root script (TaskStats/StatsRunner) lists processes; PackageManager tells installed from system
    // apps and gives the APK size once per page open; app data sizes come from one du run per page open.

    private static final int TASK_COL = 132;   // CPU, Memory, Storage columns (design/ui/v4/tasks.html: 1fr 132 132 132)
    private StatsRunner taskRunner;
    private TaskStats.Sample taskCur;
    private Map<Integer, Float> taskPcts = new HashMap<>();
    private volatile TaskStats.Names taskNames;
    private Map<String, Long> taskDu;
    private final Map<String, TaskStats.AppInfo> appInfoCache = Collections.synchronizedMap(new HashMap<>());
    private TaskStats.Filter taskFilter = TaskStats.Filter.ALL;
    private final List<PendingStop> pendingStops = new ArrayList<>();
    private boolean tasksVisible;
    private long taskReportMs;
    private TextView[] taskPills;                                  // header selector: All, User 0, User 11, System
    private TextView[] taskHeads;                                  // Name, CPU, Memory, Storage
    private TextView taskHeadStatus;                               // "21 apps running · updates every 2 s"
    private String taskSelected;                                   // package whose row is open (Stop, App info); null = none
    private TaskStats.SortBy taskSort;                             // column the owner last sorted by; null = busiest first at the start
    private Map<String, Integer> taskRank = new HashMap<>();       // package -> position, frozen so a refresh never moves a row
    private TextView taskCpuTotal, taskMemTotal, taskStoreTotal, taskMessage;
    private final List<Object> taskItems = new ArrayList<>();   // String = section title, Row = table row
    private BaseAdapter taskAdapter;
    private boolean taskCpuKnown, taskActionMsg;
    private ListView taskList;
    private final Set<String> stoppingTasks = new HashSet<>();   // "pkg:user" sent a force-stop, waiting for the check
    private int taskCollapsing;                                  // rows fading out; the list rebuild waits for them

    private static final class PendingStop {
        final String pkg;
        final int user;
        final long sentAtMs;
        PendingStop(String pkg, int user, long sentAtMs) { this.pkg = pkg; this.user = user; this.sentAtMs = sentAtMs; }
    }

    /** One user's line inside an opened group row: its own CPU, memory and Stop. */
    private static final class TaskSub {
        TextView cpu, mem;
        LinearLayout stop;
    }

    private static final class TaskHolder {
        LinearLayout main, exp, footStop, footInfo;
        TextView name, detail, cpu, mem, store;
        String rowKey, stopKey, expKey;      // row last bound here; "pkg:user" of a one-user row's Stop; shape of the open part
        TaskStats.Row item;
        float cpuShown = Float.NaN;
        double memShownMb = Double.NaN;
        Flash cpuFlash, memFlash;
        ValueAnimator collapse;
        final List<TaskSub> subs = new ArrayList<>();
    }

    private void buildTasksPage(LinearLayout main) {
        main.setPadding(dp(24), dp(16), dp(24), dp(20));
        taskHeadStatus = label("", 15, MUTED, false);
        LinearLayout head = pageHeader("Tasks", taskHeadStatus);
        taskPills = new TextView[4];
        head.addView(segControl(new String[] {"All", "User 0", "User 11", "System"}, taskPills, i -> {
            taskFilter = TaskStats.Filter.values()[i];
            paintTasks();
        }), marginLeft(16));
        main.addView(head);

        LinearLayout card = column();
        card.setBackground(rounded(PANEL, LINE, 16));
        card.setPadding(dp(22), dp(6), dp(22), dp(8));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, 0, 1f);
        cl.topMargin = dp(12);
        main.addView(card, cl);

        // big totals above the column names; a click on a column sorts once (names A to Z, numbers biggest first)
        LinearLayout th = row();
        th.setGravity(Gravity.BOTTOM);
        th.setPadding(0, dp(8), 0, dp(10));
        taskHeads = new TextView[4];
        TextView nameHead = label("Name", 13, MUTED, false);
        nameHead.setGravity(Gravity.BOTTOM | Gravity.START);
        nameHead.setPadding(dp(12), 0, 0, 0);
        nameHead.setMinHeight(dp(48));
        nameHead.setOnClickListener(v -> sortTasksBy(TaskStats.SortBy.NAME));
        taskHeads[0] = nameHead;
        th.addView(nameHead, new LinearLayout.LayoutParams(0, -2, 1f));
        TaskStats.SortBy[] sortOf = {TaskStats.SortBy.CPU, TaskStats.SortBy.MEMORY, TaskStats.SortBy.STORAGE};
        TextView[] totals = new TextView[3];
        for (int i = 0; i < 3; i++) {
            LinearLayout col = column();
            col.setPadding(0, 0, dp(14), 0);
            col.setMinimumHeight(dp(48));
            totals[i] = label("\u2026", 28, TEXT, true);
            totals[i].setSingleLine(true);
            totals[i].setGravity(Gravity.END);
            col.addView(totals[i], new LinearLayout.LayoutParams(-1, -2));
            taskHeads[i + 1] = label("", 13, MUTED, false);
            taskHeads[i + 1].setGravity(Gravity.END);
            col.addView(taskHeads[i + 1], topMargin(2));
            final TaskStats.SortBy by = sortOf[i];
            col.setOnClickListener(v -> sortTasksBy(by));
            th.addView(col, new LinearLayout.LayoutParams(dp(TASK_COL), -2));
        }
        taskCpuTotal = totals[0];
        taskMemTotal = totals[1];
        taskStoreTotal = totals[2];
        card.addView(th);
        card.addView(divider());
        // one line, only while there is something to say (sampler problem or the result of a stop)
        taskMessage = label("", 13, MUTED, false);
        taskMessage.setPadding(dp(12), dp(8), dp(12), 0);
        taskMessage.setVisibility(View.GONE);
        card.addView(taskMessage);

        ListView list = new ListView(this);
        taskList = list;
        list.setDividerHeight(0);
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        taskAdapter = new BaseAdapter() {
            @Override public int getCount() { return taskItems.size(); }
            @Override public Object getItem(int position) { return taskItems.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public int getViewTypeCount() { return 2; }
            @Override public int getItemViewType(int position) { return taskItems.get(position) instanceof String ? 0 : 1; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                Object item = taskItems.get(position);
                if (item instanceof String) {
                    View sec = convertView != null && convertView.getTag() instanceof TextView[] ? convertView : taskSection();
                    TextView[] parts = (TextView[]) sec.getTag();
                    String title = (String) item;
                    parts[0].setText(title.toUpperCase(Locale.ROOT));
                    parts[1].setVisibility(title.startsWith("System") ? View.VISIBLE : View.GONE);
                    return sec;
                }
                View v = convertView != null && convertView.getTag() instanceof TaskHolder ? convertView : makeTaskRow();
                bindTaskRow(v, (TaskStats.Row) item);
                return v;
            }
        };
        list.setAdapter(taskAdapter);
        card.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        paintTasks();
    }

    /** Section caption: "APPS · USERS 0, 10, 11", or "SYSTEM" with its rule tag (Stop · PIN). */
    private View taskSection() {
        LinearLayout l = row();
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(dp(12), dp(12), dp(12), dp(6));
        TextView t = label("", 12, INK3, false);
        t.setLetterSpacing(0.08f);
        l.addView(t);
        TextView tag = needTag("Stop \u00b7 PIN");
        l.addView(tag, marginLeft(8));
        l.setTag(new TextView[] {t, tag});
        return l;
    }

    /** Value cell: right-aligned number on a soft rounded pill (heat shading), 44 dp inside the 56 dp row. */
    private TextView taskValue() {
        TextView t = label("", 15, TEXT, false);
        t.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        t.setPadding(0, 0, dp(12), 0);
        t.setSingleLine(true);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(8));
        pill.setColor(Color.TRANSPARENT);
        t.setBackground(pill);
        return t;
    }

    private LinearLayout.LayoutParams taskValueLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(TASK_COL - 6), dp(44));
        lp.leftMargin = dp(6);
        return lp;
    }

    /** One table row: name + user line and three values; the open part (per-user Stop, App info) sits under it. */
    private View makeTaskRow() {
        TaskHolder h = new TaskHolder();
        LinearLayout block = column();
        h.main = row();
        h.main.setGravity(Gravity.CENTER_VERTICAL);
        h.main.setMinimumHeight(dp(56));
        LinearLayout names = column();
        names.setPadding(dp(12), dp(6), dp(8), dp(6));
        h.name = label("", 15, TEXT, false);
        h.name.setSingleLine(true);
        h.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        h.detail = label("", 13, MUTED, false);
        h.detail.setSingleLine(true);
        h.detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        names.addView(h.name);
        names.addView(h.detail);
        h.main.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));
        h.cpu = taskValue();
        h.mem = taskValue();
        h.store = taskValue();
        h.main.addView(h.cpu, taskValueLp());
        h.main.addView(h.mem, taskValueLp());
        h.main.addView(h.store, taskValueLp());
        h.cpuFlash = new Flash(h.cpu, true);
        h.memFlash = new Flash(h.mem, true);
        block.addView(h.main, new LinearLayout.LayoutParams(-1, -2));
        h.exp = column();
        h.exp.setPadding(0, 0, 0, dp(10));
        h.exp.setVisibility(View.GONE);
        block.addView(h.exp, new LinearLayout.LayoutParams(-1, -2));
        block.setTag(h);
        return block;
    }

    private static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    /** Soft heat pill (v4): the text colour at about 4, 7 and 12 % over the panel; step 0 = no pill. */
    private static int heatPill(int step) {
        return step <= 0 ? Color.TRANSPARENT : alpha(TEXT, step == 1 ? 0x09 : step == 2 ? 0x13 : 0x20);
    }

    private static String taskPct(float v) { return String.format(Locale.US, "%.1f%%", v); }

    /** Value-changed flash on one table cell: accent ~0.45 fading to the cell's resting colour over 900 ms. */
    private final class Flash {
        final TextView cell;
        final boolean pill;    // the cell's background is a rounded GradientDrawable (Tasks v4): recolour it, keep its shape
        int rest = Color.TRANSPARENT;
        ValueAnimator anim;

        Flash(TextView cell) { this(cell, false); }

        Flash(TextView cell, boolean pill) { this.cell = cell; this.pill = pill; }

        private void paint(int color) {
            android.graphics.drawable.Drawable bg = cell.getBackground();
            if (pill && bg instanceof GradientDrawable) ((GradientDrawable) bg).setColor(color);
            else cell.setBackgroundColor(color);
        }

        /** Resting background (heat shading or none); a running flash fades into the latest one. */
        void rest(int color) {
            rest = color;
            if (anim == null) paint(color);
        }

        void fire() {
            stop();
            if (!animsOn() || !cell.isShown()) return;
            final ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(900);
            a.setInterpolator(new DecelerateInterpolator());
            a.addUpdateListener(x -> {
                if (!cell.isShown()) { stop(); return; }   // page hidden or row gone: end at the resting colour
                paint(Motion.blend(FLASH, rest, (float) x.getAnimatedValue()));
            });
            a.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator x) { if (anim == a) { anim = null; paint(rest); } }
            });
            anim = a;
            a.start();
        }

        void stop() {
            ValueAnimator a = anim;
            anim = null;
            if (a != null) a.cancel();
            paint(rest);
        }
    }

    /** Small indeterminate arc for the Tasks "stopping" label; draws frames only while its row is on screen. */
    private final class SpinDrawable extends android.graphics.drawable.Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        SpinDrawable() {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(2));
            setBounds(0, 0, dp(12), dp(12));
        }

        @Override public void draw(Canvas c) {
            float in = dp(1);
            r.set(getBounds().left + in, getBounds().top + in, getBounds().right - in, getBounds().bottom - in);
            p.setColor(LINE);
            c.drawOval(r, p);
            boolean live = animsOn() && resumed && currentPage == P_TASKS;
            float angle = live ? (SystemClock.uptimeMillis() % 700) * 360f / 700f : 0f;   // one turn per 700 ms
            p.setColor(ACCENT);
            c.drawArc(r, angle - 90, 90, false, p);
            if (live) invalidateSelf();
        }

        @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private void bindTaskRow(View v, TaskStats.Row r) {
        TaskHolder h = (TaskHolder) v.getTag();
        if (h.collapse != null) { ValueAnimator c = h.collapse; h.collapse = null; c.cancel(); }
        v.setAlpha(1f);
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null && lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) { lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; v.setLayoutParams(lp); }
        final boolean open = r.pkg.equals(taskSelected);
        v.setBackground(open ? selBg(12) : null);
        h.name.setText(r.label);
        h.detail.setText(TaskStats.userLine(r));
        h.cpu.setText(taskCpuKnown ? taskPct(r.cpu) : "\u2026");
        h.cpuFlash.rest(heatPill(taskCpuKnown ? TaskStats.heatStep(r.cpu, TaskStats.CPU_FULL) : 0));
        h.mem.setText(TaskStats.size(r.mem));
        h.memFlash.rest(heatPill(TaskStats.heatStep(r.mem, TaskStats.BYTES_FULL)));
        // flash on a visible step of the same row (CPU 0.5 point, memory 1 MB); a recycled row never flashes
        String rowKey = (r.group ? "g:" : "r:") + r.pkg + ":" + r.user;
        float cpuNow = taskCpuKnown ? r.cpu : Float.NaN;
        double memNowMb = r.mem / (1024.0 * 1024);
        if (!rowKey.equals(h.rowKey)) {
            h.cpuFlash.stop();
            h.memFlash.stop();
        } else {
            if (Motion.shouldFlash(h.cpuShown, cpuNow, 0.5)) h.cpuFlash.fire();
            if (Motion.shouldFlash(h.memShownMb, memNowMb, 1.0)) h.memFlash.fire();
        }
        h.rowKey = rowKey;
        h.item = r;
        h.cpuShown = cpuNow;
        h.memShownMb = memNowMb;
        h.stopKey = r.self || r.group ? null : r.pkg + ":" + r.user;
        h.store.setText(r.system ? "\u2014" : r.storage < 0 ? "n/a" : TaskStats.size(r.storage));
        ((GradientDrawable) h.store.getBackground()).setColor(heatPill(r.system ? 0 : TaskStats.heatStep(r.storage, TaskStats.BYTES_FULL)));
        // a tap selects the row (it opens with Stop and App info); a second tap closes it. Stop is never one tap away.
        h.main.setOnClickListener(x -> {
            taskSelected = open ? null : r.pkg;
            taskAdapter.notifyDataSetChanged();
        });
        if (open) {
            bindTaskExpansion(h, r);
            h.exp.setVisibility(View.VISIBLE);
        } else if (h.exp.getVisibility() != View.GONE) {
            h.exp.setVisibility(View.GONE);
        }
    }

    /**
     * The open part of the selected row: one line per user with its own values and Stop (a package running for two
     * users), then the package name, App info and, for a one-user row, its Stop. Built once per shape and updated in
     * place on each refresh, so a press is never cut by a rebuild. Dev Tool's own row never shows Stop.
     */
    private void bindTaskExpansion(TaskHolder h, TaskStats.Row r) {
        StringBuilder shape = new StringBuilder(r.pkg).append(r.group ? ":g" : ":s").append(r.system ? ":sys" : "").append(r.self ? ":self" : "");
        if (r.group) for (TaskStats.Row c : r.children) shape.append(':').append(c.user);
        String key = shape.toString();
        if (!key.equals(h.expKey)) {
            h.expKey = key;
            h.exp.removeAllViews();
            h.subs.clear();
            if (r.group) {
                for (TaskStats.Row c : r.children) {
                    TaskSub sub = new TaskSub();
                    LinearLayout line = row();
                    line.setGravity(Gravity.CENTER_VERTICAL);
                    line.setMinimumHeight(dp(56));
                    LinearLayout nc = row();
                    nc.setGravity(Gravity.CENTER_VERTICAL);
                    nc.setPadding(dp(28), 0, dp(12), 0);
                    nc.addView(label("User " + c.user, 15, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1f));
                    sub.stop = tagButton("Stop", c.system ? "PIN" : null, c.system ? BTN_DANGER : BTN_PLAIN, false);
                    if (!c.self) nc.addView(sub.stop);
                    line.addView(nc, new LinearLayout.LayoutParams(0, -2, 1f));
                    sub.cpu = taskValue();
                    sub.mem = taskValue();
                    line.addView(sub.cpu, taskValueLp());
                    line.addView(sub.mem, taskValueLp());
                    line.addView(new View(this), new LinearLayout.LayoutParams(dp(TASK_COL), 1));
                    h.exp.addView(line, new LinearLayout.LayoutParams(-1, -2));
                    h.subs.add(sub);
                }
            }
            LinearLayout foot = row();
            foot.setGravity(Gravity.CENTER_VERTICAL);
            foot.setPadding(dp(28), dp(6), dp(14), 0);
            TextView pkg = label(r.pkg, 13, MUTED, false);
            pkg.setTypeface(Typeface.MONOSPACE);
            pkg.setSingleLine(true);
            pkg.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            foot.addView(pkg, new LinearLayout.LayoutParams(0, -2, 1f));
            h.footInfo = tagButton("App info \u25b8", null, BTN_PLAIN, false);
            foot.addView(h.footInfo, marginLeft(12));
            h.footStop = null;
            if (!r.group && !r.self) {
                h.footStop = tagButton("Stop", r.system ? "PIN" : null, r.system ? BTN_DANGER : BTN_PLAIN, false);
                foot.addView(h.footStop, marginLeft(10));
            }
            h.exp.addView(foot, new LinearLayout.LayoutParams(-1, -2));
        }
        if (r.group) {
            for (int i = 0; i < h.subs.size() && i < r.children.size(); i++) {
                TaskStats.Row c = r.children.get(i);
                TaskSub sub = h.subs.get(i);
                sub.cpu.setText(taskCpuKnown ? taskPct(c.cpu) : "\u2026");
                sub.mem.setText(TaskStats.size(c.mem));
                if (!c.self) bindTaskStop(sub.stop, c);
            }
        }
        int infoUser = r.user;
        if (r.group) {
            infoUser = r.children.isEmpty() ? 11 : r.children.get(0).user;
            for (TaskStats.Row c : r.children) if (c.user == 11) infoUser = 11;   // the car's driving user first, like the Apps list
        }
        final int user = infoUser;
        h.footInfo.setOnClickListener(x -> openAppInfo(r.pkg, user));   // App info: the Apps page, this package selected
        if (h.footStop != null) bindTaskStop(h.footStop, r);
    }

    /** Stop button state: "Stopping" with a spinner while the force-stop waits for its check, else Stop. */
    private void bindTaskStop(LinearLayout b, TaskStats.Row r) {
        TextView t = (TextView) b.getChildAt(0);
        boolean stopping = stoppingTasks.contains(r.pkg + ":" + r.user);
        String text = stopping ? "Stopping" : "Stop";
        if (!text.contentEquals(t.getText())) t.setText(text);
        if (stopping) {
            SpinDrawable spin = t.getTag() instanceof SpinDrawable ? (SpinDrawable) t.getTag() : new SpinDrawable();
            t.setTag(spin);
            t.setCompoundDrawablePadding(dp(8));
            t.setCompoundDrawables(spin, null, null, null);
            b.setOnClickListener(null);
            b.setClickable(false);
        } else {
            t.setCompoundDrawables(null, null, null, null);
            b.setOnClickListener(x -> forceStop(r));
        }
        b.setAlpha(stopping ? 0.7f : 1f);
    }

    private TaskStats.AppInfo appInfo(String pkg) {
        if (appInfoCache.containsKey(pkg)) return appInfoCache.get(pkg);
        TaskStats.AppInfo info = null;
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES);
            boolean system = (ai.flags & (android.content.pm.ApplicationInfo.FLAG_SYSTEM | android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
            long apk = ai.sourceDir == null ? 0 : new File(ai.sourceDir).length();
            if (ai.splitSourceDirs != null) for (String split : ai.splitSourceDirs) apk += new File(split).length();
            info = new TaskStats.AppInfo(String.valueOf(pm.getApplicationLabel(ai)), system, apk);
        } catch (Exception ignored) {
            // not a package this user can see: treated as system (asks before stop)
        }
        appInfoCache.put(pkg, info);
        return info;
    }

    /** Page shown: APK sizes and data sizes are measured once per visit; CPU needs two samples. */
    private long taskOpenMs;
    private String taskDuTag, taskDuError;   // this visit's du report tag; why it could not be requested

    private void tasksOpen() {
        if (tasksVisible) return;
        tasksVisible = true;
        taskActionMsg = false;
        appInfoCache.clear();
        taskDu = null;
        taskNames = null;
        taskOpenMs = System.currentTimeMillis();
        requestTaskDu();
        taskCur = null;
        taskPcts = new HashMap<>();
        taskReportMs = 0;
        paintTasks();
        tickTasks();
    }

    /** One du per visit, under a new report name (a stats loop left from the last visit does not run du again). */
    private void requestTaskDu() {
        final String tag = newReportTag();
        final String cmd = TaskStats.duCommand(rootFilesDir(), tag);
        taskDuTag = tag;
        taskDuError = cmd == null ? "App data sizes: refused (unsafe path)" : null;
        if (cmd == null) return;
        statsExec.execute(() -> {
            String error = null;
            try {
                if (!GmwClient.send(cmd)) error = "GMW refused";
            } catch (Exception e) {
                error = "GMW " + e.getClass().getSimpleName();
            }
            if (error == null) return;
            final String why = "App data sizes not measured: " + error;
            runOnUiThread(() -> { if (tag.equals(taskDuTag)) { taskDuError = why; if (tasksVisible) paintTasks(); } });
        });
    }

    private void tasksClose() {
        if (!tasksVisible) return;
        tasksVisible = false;
        for (PendingStop p : pendingStops) History.add(this, "? force-stop " + p.pkg + " u" + p.user + " · sent, not verified (page closed)");
        pendingStops.clear();
        stoppingTasks.clear();
        for (int i = 0; i < taskList.getChildCount(); i++) {
            Object tag = taskList.getChildAt(i).getTag();
            if (tag instanceof TaskHolder && ((TaskHolder) tag).collapse != null) ((TaskHolder) tag).collapse.cancel();
        }
        taskCur = null;
        taskDu = null;
        taskItems.clear();
        taskAdapter.notifyDataSetChanged();
        if (taskRunner != null) { final StatsRunner r = taskRunner; statsExec.execute(r::reset); }
    }

    private void tickTasks() {
        if (!tasksVisible) return;
        if (taskRunner == null) taskRunner = new StatsRunner(this, TaskStats.REPORT, TaskStats.HEARTBEAT, TaskStats::command);
        final StatsRunner runner = taskRunner;
        final boolean needDu = taskDu == null && taskDuError == null;
        final String duTag = taskDuTag;
        statsExec.execute(() -> {
            String text = runner.beat();
            TaskStats.Sample s = text == null ? null : TaskStats.parse(text);
            String duText = needDu && duTag != null ? readReport(TaskStats.duReport(duTag)) : null;
            Map<String, Long> du = duText != null ? TaskStats.parseDu(duText) : null;
            String dsText = runner.readSide(TaskStats.DS_REPORT, taskOpenMs);
            final TaskStats.Names ns = dsText != null ? TaskStats.parseDs(dsText) : null;
            // warm the app-info cache on this worker thread so PackageManager lookups don't block the UI
            final TaskStats.Names toWarm = ns != null ? ns : taskNames;
            if (toWarm != null) for (String pkg : new java.util.HashSet<>(toWarm.pidPkg.values())) appInfo(pkg);
            if (s != null || (du != null && !du.isEmpty()) || ns != null) runOnUiThread(() -> {
                if (!tasksVisible) return;
                if (du != null && !du.isEmpty()) taskDu = du;
                if (ns != null) {
                    taskNames = ns;
                    if (taskCur != null) TaskStats.enrich(taskCur, ns);   // re-enrich existing sample with new names
                }
                if (s != null) applyTaskSample(s);
                if (taskCollapsing == 0) paintTasks();   // a stopped row is still fading out: its end rebuilds
            });
        });
        if (taskCur != null && SystemClock.elapsedRealtime() - taskReportMs > 5000) {
            taskCur = null;   // live only: no stale process list
            taskPcts = new HashMap<>();
        }
        if (taskCur == null) paintTasks();
    }

    private void applyTaskSample(TaskStats.Sample s) {
        if (taskNames != null) TaskStats.enrich(s, taskNames);
        taskPcts = TaskStats.cpuPcts(taskCur, s);
        taskCur = s;
        taskReportMs = SystemClock.elapsedRealtime();
        long now = System.currentTimeMillis();
        for (java.util.Iterator<PendingStop> it = pendingStops.iterator(); it.hasNext(); ) {
            PendingStop p = it.next();
            if (now - p.sentAtMs < 2500) continue;   // the report must be newer than the stop
            boolean still = TaskStats.running(s, p.pkg, p.user);
            stoppingTasks.remove(p.pkg + ":" + p.user);
            if (!still) collapseStopped(p.pkg + ":" + p.user);
            History.add(this, still ? "? force-stop " + p.pkg + " u" + p.user + " · still running" : "✓ force-stop " + p.pkg + " u" + p.user);
            taskSay(still ? p.pkg + " u" + p.user + " is still running" : "Stopped " + p.pkg + " u" + p.user, still ? WARN : OK);
            it.remove();
        }
    }

    /** Verified stop: the row bound to pkg:user fades (180 ms) and closes its height (220 ms, from 120 ms), then leaves the list. */
    private void collapseStopped(String key) {
        View row = null;
        for (int i = 0; i < taskList.getChildCount() && row == null; i++) {
            View c = taskList.getChildAt(i);
            if (c.getTag() instanceof TaskHolder && key.equals(((TaskHolder) c.getTag()).stopKey)) row = c;
        }
        if (row == null || !animsOn() || !row.isShown() || !resumed) return;   // the next paint drops it at once
        final View v = row;
        final TaskHolder h = (TaskHolder) v.getTag();
        final TaskStats.Row item = h.item;
        final int startHeight = v.getHeight();
        v.setMinimumHeight(0);
        final ValueAnimator a = ValueAnimator.ofFloat(0f, 340f);   // timeline in ms
        a.setDuration(340);
        a.setInterpolator(new android.view.animation.LinearInterpolator());
        a.addUpdateListener(x -> {
            float t = (float) x.getAnimatedValue();
            v.setAlpha(1f - EASE.getInterpolation(Math.min(1f, t / 180f)));
            float c = Math.max(0f, Math.min(1f, (t - 120f) / 220f));
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            lp.height = Math.round(startHeight * (1f - EASE.getInterpolation(c)));
            v.setLayoutParams(lp);
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator x) {
                if (h.collapse == a) h.collapse = null;
                taskCollapsing = Math.max(0, taskCollapsing - 1);
                taskList.post(() -> {
                    if (!tasksVisible) return;
                    taskItems.remove(item);
                    taskAdapter.notifyDataSetChanged();
                    if (taskCollapsing == 0) paintTasks();
                });
            }
        });
        h.collapse = a;
        taskCollapsing++;
        a.start();
    }

    /** Result of a user action; stays until the page is opened again. */
    private void taskSay(String text, int color) {
        taskActionMsg = true;
        taskMessage.setText(text);
        taskMessage.setTextColor(color);
        taskMessage.setVisibility(View.VISIBLE);
    }

    /** Sampler status; never overwrites an action result. */
    private void statusSay(String text, int color) {
        if (taskActionMsg) return;
        taskMessage.setText(text);
        taskMessage.setTextColor(color);
        taskMessage.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void setTaskHead(String text) {
        if (!text.contentEquals(taskHeadStatus.getText())) taskHeadStatus.setText(text);
    }

    private void paintTasks() {
        styleSeg(taskPills, taskFilter.ordinal());
        taskItems.clear();
        if (taskCur == null) {
            taskCpuTotal.setText("\u2026");
            taskMemTotal.setText("\u2026");
            taskStoreTotal.setText("\u2026");
            paintTaskHeads();
            String err = taskRunner == null ? null : taskRunner.error;
            setTaskHead(err != null ? "No process list" : "Starting root stats\u2026");
            statusSay(err != null ? "Root stats: " + err + " \u00b7 no process list" : "", err != null ? WARN : MUTED);
            taskAdapter.notifyDataSetChanged();
            return;
        }
        // rows keep their place while the numbers update: the first order is frozen and new apps join at the end
        TaskStats.Table t = TaskStats.build(taskCur, taskPcts, taskNames, this::appInfo, taskDu, taskFilter, getPackageName(),
                taskRank.isEmpty() ? TaskStats.DEFAULT_ORDER : TaskStats.byRank(taskRank));
        // freeze only once CPU is known (second sample), so the first frozen order really is busiest first
        if (taskRank.isEmpty()) { if (t.cpuKnown) taskRank = TaskStats.rerank(taskRank, t); }
        else TaskStats.extendRank(taskRank, t);
        paintTaskHeads();
        taskCpuKnown = t.cpuKnown;
        taskCpuTotal.setText(t.cpuKnown ? String.format(Locale.US, "%.0f%%", t.cpu) : "\u2026");
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(memory);
        taskMemTotal.setText(memory.totalMem > 0 ? Math.round(100.0 * t.mem / memory.totalMem) + "%" : "n/a");
        taskStoreTotal.setText(TaskStats.size(t.storage));
        int running = t.apps.size() + t.system.size();
        setTaskHead(running + (running == 1 ? " app" : " apps") + " running \u00b7 updates every 2 s");
        boolean selectedShown = false;
        if (!t.apps.isEmpty()) {
            taskItems.add("Apps \u00b7 users 0, 10, 11");
            taskItems.addAll(t.apps);
        }
        if (!t.system.isEmpty()) {
            taskItems.add("System");
            taskItems.addAll(t.system);
        }
        for (Object o : taskItems) if (o instanceof TaskStats.Row && ((TaskStats.Row) o).pkg.equals(taskSelected)) selectedShown = true;
        if (!selectedShown) taskSelected = null;   // stopped or filtered out: nothing stays open off screen
        if (taskDu != null) statusSay("", MUTED);
        else if (taskDuError != null) statusSay(taskDuError, WARN);
        else if (System.currentTimeMillis() - taskOpenMs > 30000) statusSay("No app data sizes from the car in 30 s", WARN);
        else statusSay("Measuring app data sizes\u2026", MUTED);
        taskAdapter.notifyDataSetChanged();
    }

    /** A click on a header sorts once, now: names A to Z, numbers biggest first. The order then stays until the next click. */
    private void sortTasksBy(TaskStats.SortBy by) {
        if (taskCur == null) return;
        taskSort = by;
        TaskStats.Table t = TaskStats.build(taskCur, taskPcts, taskNames, this::appInfo, taskDu, taskFilter, getPackageName(),
                TaskStats.byColumn(by));
        taskRank = TaskStats.rerank(taskRank, t);
        paintTasks();
    }

    /** Column names under the totals; the sorted one is bold with its arrow. */
    private void paintTaskHeads() {
        if (taskHeads == null) return;
        String[] base = {"Name", "CPU", "Memory", "Storage"};
        TaskStats.SortBy[] sortOf = {TaskStats.SortBy.NAME, TaskStats.SortBy.CPU, TaskStats.SortBy.MEMORY, TaskStats.SortBy.STORAGE};
        for (int i = 0; i < taskHeads.length; i++) {
            boolean on = sortOf[i] == taskSort;
            String arrow = on ? (sortOf[i] == TaskStats.SortBy.NAME ? " \u25b2" : " \u25bc") : "";
            String text = base[i] + arrow;
            if (!text.contentEquals(taskHeads[i].getText())) taskHeads[i].setText(text);
            taskHeads[i].setTextColor(on ? TEXT : MUTED);
            taskHeads[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    /** Installed apps stop right away (owner's choice); system apps ask first, then the PIN. Never this app. */
    private void forceStop(TaskStats.Row r) {
        if (r.self || r.group) return;
        final String cmd = TaskStats.forceStopCommand(r.user, r.pkg);
        if (cmd == null) { taskSay("Refused: unsafe package name " + r.pkg, BAD); return; }
        if (!r.system) { sendForceStop(r.pkg, r.user, cmd); return; }
        // design/ui/v4/tasks-dlg-stop.html: the rule is said once, here
        Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(22), dp(24), dp(22));
        box.addView(label("Stop a system app?", 20, TEXT, true));
        box.addView(label(r.label, 17, TEXT, true), topMargin(12));
        TextView who = label(r.pkg + " \u00b7 user " + r.user, 13, MUTED, false);
        who.setTypeface(Typeface.MONOSPACE);
        box.addView(who, topMargin(2));
        TextView warn = label("This is part of the car system. Stopping it can blank the screen, drop audio or calls, or make car"
                + " features misbehave until it restarts or the car reboots.", 15, BAD, false);
        warn.setLineSpacing(0, 1.25f);
        box.addView(warn, topMargin(14));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, 1);
        dl.topMargin = dp(16);
        box.addView(divider(), dl);
        String pinStep = pinStore.gate() == PinStore.Gate.CREATE_PIN ? "You set a PIN on the next step."
                : pinStore.gate() == PinStore.Gate.WARN_ONLY ? "No PIN is set: a warning shows on the next step."
                : "Your PIN is asked on the next step.";
        TextView rule = label(pinStep + " Apps you installed stop at once, without this dialog.", 13, MUTED, false);
        rule.setLineSpacing(0, 1.2f);
        box.addView(rule, topMargin(12));
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(x -> dismissAnimated(dialog));
        buttons.addView(cancel);
        LinearLayout stop = tagButton("Stop anyway", "PIN next", BTN_DANGER, false);
        stop.setOnClickListener(x -> { dismissAnimated(dialog); requirePin(() -> sendForceStop(r.pkg, r.user, cmd), msg -> taskSay(msg, BAD)); });
        buttons.addView(stop, marginLeft(10));
        box.addView(buttons, topMargin(20));
        dialog.getWindow().setBackgroundDrawable(rounded(PANEL, alpha(BAD, 0x88), 18));
        dialog.setContentView(box, new ViewGroup.LayoutParams(dp(560), -2));
        showAnimated(dialog);
    }

    private void sendForceStop(String pkg, int user, String cmd) {
        taskSay("Stopping " + pkg + " u" + user + "…", MUTED);
        stoppingTasks.add(pkg + ":" + user);
        taskAdapter.notifyDataSetChanged();
        new Thread(() -> {
            String error = null;
            boolean sent = false;
            try { sent = GmwClient.send(cmd); } catch (Exception e) { error = e.getClass().getSimpleName(); }
            final boolean ok = sent;
            final String why = error == null ? "GMW refused" : "GMW " + error;
            runOnUiThread(() -> {
                if (ok) {
                    pendingStops.add(new PendingStop(pkg, user, System.currentTimeMillis()));
                    taskSay("force-stop sent: " + pkg + " u" + user + " · checking on the next refresh", MUTED);
                } else {
                    stoppingTasks.remove(pkg + ":" + user);
                    taskAdapter.notifyDataSetChanged();
                    History.add(this, "✗ force-stop " + pkg + " u" + user + " · " + why);
                    taskSay("Could not send force-stop: " + why, BAD);
                }
            });
        }).start();
    }

    // ---- Apps page (storage, package list, detail) and Risky actions page ------------------

    private static final long APPS_LIST_WAIT_MS = 8000, APPS_DU_WAIT_MS = 18000, APPS_DETAIL_WAIT_MS = 10000;
    private static final long REBOOT_HOLD_MS = 3000;
    private View appsPage, riskyPage;
    private LinearLayout appsRows, appsDetailHead, appsDetailBox, appsActionsBox, riskyRecent;
    private boolean appsMsgFromLoad;      // the message line shows a load problem (cleared by the next good load)
    private String appsLoadError;         // the list could not be read: the empty list says so, with Retry
    private EditText appsSearch;
    private ScrollView appsListScroll, appsDetailScroll;
    private View appsSelectedRow;
    private boolean appsScrollToSelected;
    private String appsPermCheck, appsPermWhat;   // a permission change waiting for its read-back
    private boolean appsPermExpect;
    private TextView appsMsg;   // one line just above the detail's action bar (the page's bottom edge can sit under the car bar)
    private TextView appsHeadStatus, appsFilterButton, appsSortToggle, appsIntPct, appsUsbVal;
    private LinearLayout appsIntMini, appsUsbMini;   // mini bars of the two storage buttons in the header
    private int appsTab;                    // detail tab: 0 Overview, 1 Manage app; another app resets it to Overview
    private boolean appsFixedOpen, appsInfoOpen;   // Overview folds: Fixed at install, Details
    private Dialog storageDlg;              // Internal storage breakdown (header button)
    private LinearLayout storageDlgBody;
    private TextView riskyMsg, riskyGear, riskyRemote;
    private TextView riskyAdbdWireless, riskyAdbdPort, riskyUptime, riskyBootAdb, riskyAdbdButton, riskyRebootButton;
    private static final String[] APPS_FILTER_NAMES = {"All apps", "User 0", "User 11", "System apps", "Disabled"};
    private final List<AppList.Entry> appsAll = new ArrayList<>();
    private AppList.Filter appsFilter = AppList.Filter.ALL;
    private AppList.Sort appsSort = AppList.Sort.NAME;
    private int appsPermFilter;             // Fixed at install list: 0 all, 1 granted, 2 denied
    private AppList.Entry appsSelected;
    private AppDetail.Info appsDetail;      // null until the report for appsSelected arrives
    private String appsDetailError;
    private String appsSigner = "";
    private Map<String, Long> appsDu;       // null until apps_du.txt arrives
    private long[] appsStorage;             // total, free bytes of /data
    private String appsPendingKey;          // "pkg:user" to select after the next list load
    private boolean appsVisible;
    private int appsGen, appsDetailGen;
    private boolean riskyHolding, riskyHoldFired, riskyHoldStarted;
    private String riskyRecentShown;       // null until the first paint, so "Nothing yet" shows too
    private final Map<String, String> signerCache = Collections.synchronizedMap(new HashMap<>());
    private final DriveState drive = new DriveState();
    private static final long USB_STATUS_WAIT_MS = 10000, USB_STABLE_MS = 1500, USB_MOVE_WAIT_MS = 90000, USB_SETUP_WAIT_MS = 120000;
    private UsbStorage.Report usbReport;    // null until the first usb_<tag>.txt arrives
    private int usbGen;
    private boolean usbBusy;                // a move, set-up or undo runs: no status read (the status script deletes usb_move_*.txt)
    private String usbRebootCheck;          // what Check after reboot found; null until pressed
    private String usbGearMsg;              // the gear-P message on screen, cleared once the car is in P
    private boolean usbGearWatching;
    private boolean usbDetailsOpen;         // USB dialog: disk and volume ids shown
    private Dialog usbDialog;
    private LinearLayout usbDialogBody, usbDialogActs;
    private TextView usbDialogMsg;

    /** While a gear-P message or a gear-dimmed button shows: re-reads the cached gear (no car request) and clears them in P. */
    private final Runnable usbGearWatch = new Runnable() {
        @Override public void run() {
            if (!appsVisible) { usbGearWatching = false; return; }
            if (!drive.parked()) { ticker.postDelayed(this, 1000); return; }
            usbGearWatching = false;
            if (usbGearMsg != null) {
                if (usbGearMsg.contentEquals(appsMsg.getText())) appsSay("", MUTED);
                if (usbDialogMsg != null && usbGearMsg.contentEquals(usbDialogMsg.getText())) usbDialogSay("", MUTED);
                usbGearMsg = null;
            }
            paintAppsDetail();
        }
    };
    private final Runnable riskyHold = () -> {
        riskyHoldFired = true;
        riskyHolding = false;
        riskyRebootButton.setText("Hold 3 s to reboot");
        confirmReboot();
    };

    private void buildAppsPage(LinearLayout main) {
        main.setPadding(dp(24), dp(16), dp(24), dp(20));
        appsHeadStatus = label("", 15, MUTED, false);
        LinearLayout head = pageHeader("Apps", appsHeadStatus);
        // storage as two header buttons (design/ui/v4/apps.html): the breakdown and the USB tools open on tap
        appsIntPct = label("\u2026", 17, TEXT, true);
        appsIntMini = miniBar();
        LinearLayout intBtn = storeButton("Internal", appsIntPct, appsIntMini, RAISED_LINE);
        intBtn.setOnClickListener(v -> showStorageDialog());
        head.addView(intBtn, marginLeft(12));
        appsUsbVal = label("\u2026", 17, MUTED, true);
        appsUsbMini = miniBar();
        LinearLayout usbBtn = storeButton("USB drive", appsUsbVal, appsUsbMini, alpha(USB_OK, 0x55));
        usbBtn.setOnClickListener(v -> usbShowDialog());
        head.addView(usbBtn, marginLeft(12));
        main.addView(head);

        LinearLayout body = row();
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, 0, 1f);
        bl.topMargin = dp(12);
        main.addView(body, bl);

        // list card: search, one filter selector + one sort toggle, then one row per app
        LinearLayout list = column();
        list.setBackground(rounded(PANEL, LINE, 16));
        list.setPadding(dp(14), dp(16), dp(14), dp(8));
        appsSearch = new EditText(this);
        appsSearch.setSingleLine(true);
        appsSearch.setHint("Search name or package");
        appsSearch.setHintTextColor(INK3);
        appsSearch.setTextColor(TEXT);
        appsSearch.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 15 * density);
        appsSearch.setBackground(rounded(INSET, LINE, 12));
        appsSearch.setPadding(dp(14), 0, dp(14), 0);
        appsSearch.setGravity(Gravity.CENTER_VERTICAL);
        appsSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { paintApps(); appsListScroll.scrollTo(0, 0); }
            @Override public void afterTextChanged(Editable text) { }
        });
        list.addView(appsSearch, new LinearLayout.LayoutParams(-1, dp(48)));
        LinearLayout tools = row();
        tools.setGravity(Gravity.CENTER_VERTICAL);
        appsFilterButton = button("All apps \u25be", false);
        appsFilterButton.setSingleLine(true);
        appsFilterButton.setOnClickListener(this::showAppsFilterMenu);
        tools.addView(appsFilterButton);
        tools.addView(spacer());
        appsSortToggle = ghostButton("");   // names the current order; a tap switches it
        appsSortToggle.setOnClickListener(v -> setAppsSort(appsSort == AppList.Sort.SIZE ? AppList.Sort.NAME : AppList.Sort.SIZE));
        tools.addView(appsSortToggle);
        list.addView(tools, topMargin(12));
        appsListScroll = new ScrollView(this);
        appsRows = column();
        appsListScroll.addView(appsRows);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, 0, 1f);
        sl.topMargin = dp(8);
        list.addView(appsListScroll, sl);
        body.addView(list, new LinearLayout.LayoutParams(dp(372), -1));

        // detail card: header and tabs stay, the tab body scrolls, the message line and the action bar stay pinned
        LinearLayout detail = column();
        detail.setBackground(rounded(PANEL, LINE, 16));
        detail.setPadding(dp(22), dp(18), dp(22), dp(14));
        appsDetailHead = column();
        detail.addView(appsDetailHead, new LinearLayout.LayoutParams(-1, -2));
        appsDetailScroll = new ScrollView(this);
        appsDetailBox = column();
        appsDetailScroll.addView(appsDetailBox);
        detail.addView(appsDetailScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        appsMsg = label("", 13, MUTED, false);
        appsMsg.setMaxLines(2);
        appsMsg.setEllipsize(android.text.TextUtils.TruncateAt.END);
        appsMsg.setPadding(0, dp(8), 0, 0);
        appsMsg.setVisibility(View.GONE);
        detail.addView(appsMsg);
        appsActionsBox = column();
        detail.addView(appsActionsBox, new LinearLayout.LayoutParams(-1, -2));
        body.addView(detail, withMarginLeft(0, -1, 1f, 16));
    }

    /** Header storage button: name, percent, a 64 dp mini bar and a chevron; 48 dp tall. */
    private LinearLayout storeButton(String name, TextView value, LinearLayout mini, int edge) {
        LinearLayout b = row();
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(16), 0, dp(14), 0);
        b.setMinimumHeight(dp(48));
        b.setBackground(rounded(RAISED, edge, 12));
        b.addView(label(name, 13, MUTED, false));
        value.setSingleLine(true);
        b.addView(value, marginLeft(10));
        b.addView(mini, withMarginLeft(dp(64), dp(8), 0f, 10));
        b.addView(label("\u25b8", 13, INK3, false), marginLeft(10));
        b.setClickable(true);
        return b;
    }

    private LinearLayout miniBar() {
        LinearLayout bar = row();
        bar.setBackground(rounded(RAISED_LINE, RAISED_LINE, 4));
        bar.setClipToOutline(true);
        return bar;
    }

    /** "All apps · 148 ▾": the five filters with their app counts, as a drop-down under the button. */
    private void showAppsFilterMenu(View anchor) {
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(this);
        LinearLayout box = column();
        box.setPadding(dp(6), dp(6), dp(6), dp(6));
        for (int i = 0; i < APPS_FILTER_NAMES.length; i++) {
            final AppList.Filter f = AppList.Filter.values()[i];
            boolean on = f == appsFilter;
            LinearLayout line = row();
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(dp(14), 0, dp(14), 0);
            if (on) line.setBackground(rounded(RAISED, RAISED_LINE, 9));
            line.addView(label(APPS_FILTER_NAMES[i], 15, on ? TEXT : MUTED, false), new LinearLayout.LayoutParams(0, -2, 1f));
            line.addView(label(appsAll.isEmpty() ? "" : String.valueOf(AppList.countPackages(appsAll, f)), 14, MUTED, false));
            line.setOnClickListener(v -> {
                pw.dismiss();
                appsFilter = f;
                paintApps();
                appsListScroll.scrollTo(0, 0);
            });
            box.addView(line, new LinearLayout.LayoutParams(-1, dp(48)));
        }
        pw.setContentView(box);
        pw.setWidth(dp(260));
        pw.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        pw.setBackgroundDrawable(rounded(PANEL, RAISED_LINE, 12));
        pw.setFocusable(true);
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(8));
        pw.showAsDropDown(anchor, 0, dp(6));
    }

    /** Header sentence: how many apps, and whether the car is in P (the risky actions need it). */
    private void paintAppsHead() {
        if (appsHeadStatus == null) return;
        int n = AppList.countPackages(appsAll, AppList.Filter.ALL);
        String apps = !appsAll.isEmpty() ? n + (n == 1 ? " app" : " apps")
                : appsLoadError != null ? "App list not read" : "Reading the app list\u2026";
        String g = drive.describe();
        String gear = drive.parked() ? "car is in P" : "car not in P \u00b7 " + Character.toLowerCase(g.charAt(0)) + g.substring(1);
        String text = apps + " \u00b7 " + gear;
        if (!text.contentEquals(appsHeadStatus.getText())) appsHeadStatus.setText(text);
    }

    private void buildRiskyPage(LinearLayout main) {
        main.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout wt = column();
        wt.setBackground(rounded(PANEL, LINE, 16));
        main.addView(wt, new LinearLayout.LayoutParams(-1, -1));

        LinearLayout tb = row();
        tb.setGravity(Gravity.CENTER_VERTICAL);
        tb.setPadding(dp(18), dp(12), dp(18), dp(12));
        tb.addView(label("Risky actions", 18, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        riskyGear = pill("…");
        tb.addView(riskyGear, marginLeft(6));
        riskyRemote = pill("…");
        tb.addView(riskyRemote, marginLeft(6));
        wt.addView(tb);
        wt.addView(divider());

        LinearLayout cards = row();
        cards.setPadding(dp(18), dp(18), dp(18), dp(8));

        LinearLayout adbd = riskyCard("adbd", "Restart adbd");
        riskyAdbdWireless = kvValue(adbd, "Wireless adb");
        riskyAdbdPort = kvValue(adbd, "Stay-on port");
        adbd.addView(riskyHint("Drops every adb connection: wireless adb, a Remote PC and any Custom Profiles job mid-way. "
                + "adbd is back in a few seconds."));
        riskyAdbdButton = button("Restart adbd", false);
        riskyAdbdButton.setTextColor(BAD);
        riskyAdbdButton.setBackground(rounded(RAISED, alpha(BAD, 0x88), 12));
        riskyAdbdButton.setOnClickListener(v -> restartAdbd());
        adbd.addView(spacer());
        adbd.addView(riskyAdbdButton, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams adbdParams = new LinearLayout.LayoutParams(0, -1, 1f);
        adbdParams.rightMargin = dp(8);
        cards.addView(adbd, adbdParams);

        LinearLayout reboot = riskyCard("Head unit", "Reboot head unit");
        riskyUptime = kvValue(reboot, "Uptime");
        riskyBootAdb = kvValue(reboot, "Wireless adb");
        reboot.addView(riskyHint("Screen, maps and music stop for about 60-90 s. Hold the button for 3 s, then confirm and enter the PIN."));
        riskyRebootButton = button("Hold 3 s to reboot", false);
        riskyRebootButton.setTextColor(BAD);
        riskyRebootButton.setBackground(rounded(RAISED, alpha(BAD, 0x88), 12));
        riskyRebootButton.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    riskyHoldStarted = drive.parked();
                    if (!riskyHoldStarted) {
                        riskySay("Reboot needs gear P (now: " + drive.describe() + ")", BAD);
                        return true;
                    }
                    riskyHoldFired = false;
                    riskyHolding = true;
                    riskyRebootButton.setText("Keep holding…");
                    ticker.postDelayed(riskyHold, REBOOT_HOLD_MS);
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    ticker.removeCallbacks(riskyHold);
                    riskyHolding = false;
                    riskyRebootButton.setText(drive.parked() ? "Hold 3 s to reboot" : "Needs gear P");
                    if (riskyHoldStarted && !riskyHoldFired && ev.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                        riskySay("Hold for 3 s to reboot", MUTED);
                    }
                    return true;
                default:
                    return false;
            }
        });
        reboot.addView(spacer());
        reboot.addView(riskyRebootButton, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams rebootParams = new LinearLayout.LayoutParams(0, -1, 1f);
        rebootParams.leftMargin = dp(8);
        cards.addView(reboot, rebootParams);
        wt.addView(cards, new LinearLayout.LayoutParams(-1, -2));   // both cards as tall as the taller one

        LinearLayout recent = riskyCard("Recent risky actions", null);
        riskyRecent = column();
        recent.addView(riskyRecent);
        LinearLayout.LayoutParams recentParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        recentParams.setMargins(dp(18), 0, dp(18), dp(12));
        wt.addView(recent, recentParams);

        wt.addView(divider());
        riskyMsg = label("", 13, MUTED, false);
        riskyMsg.setPadding(dp(18), dp(8), dp(18), dp(10));
        wt.addView(riskyMsg);
    }

    private LinearLayout riskyCard(String caption, String title) {
        LinearLayout c = column();
        c.setBackground(rounded(INSET, LINE, 16));
        c.setPadding(dp(20), dp(16), dp(20), dp(16));
        c.addView(cap(caption.toUpperCase(Locale.ROOT)));
        if (title != null) {
            TextView t = label(title, 22, TEXT, true);
            t.setPadding(0, dp(4), 0, dp(12));
            c.addView(t);
        }
        return c;
    }

    private TextView kvValue(LinearLayout parent, String key) {
        LinearLayout line = row();
        line.setPadding(0, dp(6), 0, dp(6));
        line.addView(label(key, 13, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView value = label("…", 13, TEXT, false);
        value.setTypeface(Typeface.MONOSPACE);
        line.addView(value);
        parent.addView(line);
        return value;
    }

    /** Sets the list order (Manage and the A-Z | Size pills) and scrolls back to the first row. */
    private void setAppsSort(AppList.Sort sort) {
        appsSort = sort;
        paintApps();
        appsListScroll.scrollTo(0, 0);   // the biggest (or first by name) app is at the top
    }

    private TextView riskyHint(String text) {
        TextView t = label(text, 13, MUTED, false);
        t.setLineSpacing(0, 1.3f);
        t.setPadding(0, dp(10), 0, dp(10));
        return t;
    }

    private TextView pill(String value) {
        TextView t = label(value, 13, MUTED, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(6), dp(12), dp(6));
        t.setMinHeight(dp(40));
        return t;
    }

    private void riskySay(String value, int color) {
        riskyMsg.setText(value);
        riskyMsg.setTextColor(color);
    }

    private void appsSay(String value, int color) {
        appsMsg.setText(value);
        appsMsg.setTextColor(color);
        appsMsg.setVisibility(value == null || value.isEmpty() ? View.GONE : View.VISIBLE);
        appsMsgFromLoad = false;
    }

    /** A load problem: the next good load clears it, but never clears the result of an action. */
    private void appsLoadSay(String value, int color) {
        appsSay(value, color);
        appsMsgFromLoad = true;
    }

    /** The list could not be read: the message line says why and an empty list offers Retry. */
    private void appsListFailed(String why, int color) {
        appsLoadSay(why, color);
        appsLoadError = why;
        paintApps();
    }

    // ---- Apps page: open, reports, storage ---------------------------------------------------

    /** Root-side path of this app's files dir (same as StatsRunner.rootDir). */
    private String rootFilesDir() {
        return "/data/media/" + (android.os.Process.myUid() / 100000) + "/Android/data/" + getPackageName() + "/files";
    }

    /** A per-request report (unique name, so its mere existence means root finished it), or null while missing. */
    private String readReport(String name) {
        File dir = getExternalFilesDir(null);
        if (dir == null) return null;
        File f = new File(dir, name);
        try {
            if (!f.exists()) return null;
            return new String(Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private long reportSeq;

    /** Digits-only tag for one report request: never reused while the app runs. */
    private synchronized String newReportTag() {
        reportSeq = Math.max(reportSeq + 1, System.currentTimeMillis() * 100);
        return String.valueOf(reportSeq);
    }

    private void openAppInfo(String pkg, int user) {
        appsPendingKey = pkg + ":" + user;
        showPage(P_APPS);
    }

    private void appsOpen() {
        if (appsVisible) return;
        appsVisible = true;
        appsSay("", MUTED);   // a message from the last visit is stale now
        paintApps();
        reloadApps();
    }

    private void appsClose() {
        if (!appsVisible) return;
        appsVisible = false;
        appsGen++;
        appsDetailGen++;
    }

    /** Asks root for the package list and the sizes; each report is read once it is newer than the request. The list shows as soon as it arrives. */
    private void reloadApps() {
        final int gen = ++appsGen;
        final String dir = rootFilesDir();
        final String tag = newReportTag();
        new Thread(() -> {
            boolean sentList = false, sentDu = false;
            String error = null;
            try {
                sentList = GmwClient.sendRead(AppList.listCommand(dir, tag));
                sentDu = GmwClient.sendRead(AppList.duCommand(dir, tag));
            } catch (Exception e) {
                error = e.getClass().getSimpleName();
            }
            if (!sentList || !sentDu) {
                final String why = error == null ? "GMW refused" : "GMW " + error;
                runOnUiThread(() -> { if (gen == appsGen) appsListFailed("Could not read the app list: " + why, BAD); });
                return;
            }
            // The USB status goes after list and du: two GMW sends at the same moment timed out on the car.
            runOnUiThread(() -> { if (gen == appsGen) usbRefresh(null); });
            final long[] storage = storageNow();
            List<AppList.Entry> list = null;
            for (int i = 0; i < APPS_LIST_WAIT_MS / 200 && list == null && gen == appsGen; i++) {
                String text = readReport(AppList.listReport(tag));
                if (text != null) list = AppList.parseList(text); else sleep(200);
            }
            final List<AppList.Entry> foundList = list;
            runOnUiThread(() -> applyAppList(gen, foundList, storage));
            Map<String, Long> du = null;
            for (int i = 0; i < APPS_DU_WAIT_MS / 300 && du == null && gen == appsGen; i++) {
                String text = readReport(AppList.duReport(tag));
                if (text != null) du = AppList.parseDu(text); else sleep(300);
            }
            final Map<String, Long> foundDu = du;
            runOnUiThread(() -> applyAppSizes(gen, foundDu));
        }).start();
    }

    private void applyAppList(int gen, List<AppList.Entry> list, long[] storage) {
        if (gen != appsGen || !appsVisible) return;
        if (storage != null) appsStorage = storage;
        if (list == null) {
            appsListFailed("No app list from the car in 8 s. Is GMW running?", WARN);
            paintStorage();
            return;
        }
        appsAll.clear();
        appsAll.addAll(list);
        appsLoadError = null;
        if (appsDu != null) AppList.applySizes(appsAll, appsDu);
        if (appsMsgFromLoad) appsSay("", MUTED);
        if (appsPendingKey != null) {
            String key = appsPendingKey;
            appsPendingKey = null;
            boolean found = false;
            for (AppList.Entry e : appsAll) {
                if (e.key().equals(key)) { found = true; appsScrollToSelected = true; selectApp(e); break; }
            }
            if (!found) appsSay("Not an installed package for user " + key.substring(key.lastIndexOf(':') + 1) + ": "
                    + key.substring(0, key.lastIndexOf(':')) + " (Tasks shows process names too)", WARN);
        } else if (appsSelected != null) {
            for (AppList.Entry e : appsAll) {
                if (e.key().equals(appsSelected.key())) { selectApp(e); break; }
            }
        }
        paintApps();
        paintStorage();
    }

    private void applyAppSizes(int gen, Map<String, Long> du) {
        if (gen != appsGen || !appsVisible) return;
        if (du == null) {
            appsLoadSay("No sizes from the car in 18 s (du is slow on this storage)", WARN);
            return;
        }
        appsDu = du;
        AppList.applySizes(appsAll, appsDu);
        paintApps();
        paintStorage();
    }

    /** Total and free bytes of the shared storage (the /data partition on the car). Call from a worker thread. */
    private long[] storageNow() {
        File dir = getExternalFilesDir(null);
        if (dir == null) return null;
        try {
            StatFs fs = new StatFs(dir.getPath());
            return new long[] {fs.getTotalBytes(), fs.getAvailableBytes()};
        } catch (Exception e) {
            return null;
        }
    }

    /** Internal header button (percent + mini bar of every part), the USB button, and the storage dialog when open. */
    private void paintStorage() {
        if (appsIntPct == null) return;
        usbPaintRow();
        appsIntMini.removeAllViews();
        List<AppAdmin.Seg> segs = storageSegs();
        if (segs == null) {
            appsIntPct.setText("\u2026");
        } else {
            appsIntPct.setText(AppAdmin.usedPercent(appsStorage[0], appsStorage[1]) + "%");
            for (AppAdmin.Seg g : segs) {
                if (g.bytes <= 0) continue;
                View piece = new View(this);
                if (!g.name.equals("Free")) piece.setBackgroundColor(storageColor(g.name));   // free = the bar's own track
                appsIntMini.addView(piece, new LinearLayout.LayoutParams(0, -1, (float) g.bytes));
            }
        }
        paintStorageDialog();
    }

    /** Every part of /data, free last; before du arrives the used space is one part called "Used". Null while unknown. */
    private List<AppAdmin.Seg> storageSegs() {
        long[] s = appsStorage;
        if (s == null || s[0] <= 0) return null;
        List<AppAdmin.Seg> parts = new ArrayList<>();
        if (appsDu != null) {
            for (java.util.Map.Entry<String, Long> en : AppList.storageParts(appsDu).entrySet()) {
                parts.add(new AppAdmin.Seg(en.getKey(), en.getValue()));
            }
        }
        return AppAdmin.storageSegments(s[0], s[1], parts, appsDu == null ? "Used" : "Not identified");
    }

    /** Internal storage breakdown (design/ui/v4/apps-dlg-storage.html): gauge, GB ticks, legend, Biggest first. */
    private void showStorageDialog() {
        if (storageDlg != null && storageDlg.isShowing()) return;
        final Dialog d = newDialog();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(22), dp(24), dp(20));
        box.addView(label("Internal storage", 20, TEXT, true));
        storageDlgBody = column();
        box.addView(storageDlgBody);
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView close = button("Close", false);
        close.setOnClickListener(v -> dismissAnimated(d));
        buttons.addView(close);
        TextView big = button("Show biggest apps first", true);
        big.setOnClickListener(v -> { dismissAnimated(d); setAppsSort(AppList.Sort.SIZE); });
        buttons.addView(big, marginLeft(10));
        box.addView(buttons, topMargin(20));
        d.setOnDismissListener(x -> { if (storageDlg == d) { storageDlg = null; storageDlgBody = null; } });
        storageDlg = d;
        paintStorageDialog();
        showDialog(d, box, 640);
    }

    private void paintStorageDialog() {
        LinearLayout body = storageDlgBody;
        if (body == null) return;
        body.removeAllViews();
        List<AppAdmin.Seg> segs = storageSegs();
        if (segs == null) {
            body.addView(label("Reading storage\u2026", 15, MUTED, false), topMargin(10));
            return;
        }
        long total = appsStorage[0], free = appsStorage[1];
        long used = total - Math.max(0, Math.min(free, total));
        body.addView(label(AppAdmin.usedPercent(total, free) + "% used \u00b7 " + AppList.size(used) + " of " + AppList.size(total),
                15, MUTED, false), topMargin(8));
        LinearLayout bar = row();
        bar.setBackground(rounded(RAISED_LINE, RAISED_LINE, 8));
        bar.setClipToOutline(true);
        for (AppAdmin.Seg g : segs) {
            if (g.bytes <= 0) continue;
            View piece = new View(this);
            piece.setBackgroundColor(storageColor(g.name));
            bar.addView(piece, new LinearLayout.LayoutParams(0, -1, (float) g.bytes));
        }
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(16));
        bp.topMargin = dp(16);
        body.addView(bar, bp);
        // ticks every 5 GB, each tick label sits on its own stretch of the bar
        double gb = total / (double) GB_BYTES;
        LinearLayout ticks = row();
        ticks.setPadding(0, dp(6), 0, 0);
        List<Double> points = new ArrayList<>();
        for (int p = 0; p <= gb - 3; p += 5) points.add((double) p);
        for (int i = 0; i < points.size(); i++) {
            double start = points.get(i);
            double end = i + 1 < points.size() ? points.get(i + 1) : gb;
            ticks.addView(label(i == 0 ? "0" : (int) start + " GB", 12, INK3, false), new LinearLayout.LayoutParams(0, -2, (float) (end - start)));
        }
        body.addView(ticks, new LinearLayout.LayoutParams(-1, -2));
        // legend: first half in the left column, the rest on the right (data colours, not buttons)
        LinearLayout legend = row();
        LinearLayout left = column();
        LinearLayout right = column();
        int half = (segs.size() + 1) / 2;
        for (int i = 0; i < segs.size(); i++) {
            AppAdmin.Seg g = segs.get(i);
            (i < half ? left : right).addView(legendRow(g.name, g.bytes, g.name.equals("Free")));
        }
        legend.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));
        legend.addView(right, withMarginLeft(0, -2, 1f, 36));
        body.addView(legend, topMargin(14));
        if (appsDu == null) body.addView(label("Sizes are still being measured.", 13, MUTED, false), topMargin(6));
    }

    private LinearLayout legendRow(String name, long bytes, boolean isFree) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(38));
        View dot = new View(this);
        dot.setBackground(rounded(storageColor(name), storageColor(name), 2));
        line.addView(dot, new LinearLayout.LayoutParams(dp(12), dp(12)));
        line.addView(label(name, 15, isFree ? MUTED : TEXT, false), marginLeft(10));
        line.addView(spacer());
        TextView size = label(AppList.size(bytes), 15, isFree ? MUTED : TEXT, false);
        size.setGravity(Gravity.END);
        line.addView(size, withMarginLeft(dp(90), -2, 0f, 10));
        return line;
    }

    private static final long GB_BYTES = 1024L * 1024 * 1024;

    private int storageColor(String name) {
        switch (name) {
            case AppList.PART_APPS: return ACCENT;
            case AppList.PART_APP_DATA: return WARN;
            case AppList.PART_MEDIA: return OK;
            case AppList.PART_LOGS: return 0xFF46C2C9;   // teal: blue is now the Apps (accent) colour
            case AppList.PART_TEMP: return 0xFFA05CC0;
            case AppList.PART_OTHER_USERS: return 0xFFC97AD6;
            case AppList.PART_SYSTEM: return 0xFF8A8780;
            case "Used":
            case "Not identified": return 0xFF4A4A44;
            default: return RAISED_LINE;   // Free
        }
    }

    // ---- Apps page: list and detail ----------------------------------------------------------

    private void paintApps() {
        if (appsRows == null) return;
        paintAppsHead();
        appsFilterButton.setText(APPS_FILTER_NAMES[appsFilter.ordinal()]
                + (appsAll.isEmpty() ? "" : " \u00b7 " + AppList.countPackages(appsAll, appsFilter)) + "  \u25be");
        appsSortToggle.setText(appsSort == AppList.Sort.SIZE ? "Biggest first \u2195" : "A\u2013Z \u2195");
        appsRows.removeAllViews();
        appsSelectedRow = null;
        List<AppList.Entry> shown = AppList.view(appsAll, appsFilter, appsSearch.getText().toString(), appsSort, this::appLabel);
        if (shown.isEmpty()) {
            if (appsAll.isEmpty() && appsLoadError != null) {
                appsRows.addView(label("Could not read the app list.", 15, MUTED, false), topMargin(8));
                TextView retry = button("Retry", false);
                retry.setOnClickListener(v -> { appsLoadError = null; appsSay("", MUTED); paintApps(); reloadApps(); });
                appsRows.addView(retry, wrapTop(10));
            } else {
                appsRows.addView(label(appsAll.isEmpty() ? "Reading the app list\u2026" : "No app matches", 15, MUTED, false), topMargin(8));
            }
        }
        for (AppList.Group g : AppList.group(shown, appsSort, this::appTitle)) {
            View r = appRow(g);
            if (appsSelected != null && appsSelected.pkg.equals(g.pkg)) appsSelectedRow = r;
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            rl.bottomMargin = dp(2);
            appsRows.addView(r, rl);
        }
        if (appsScrollToSelected && appsSelectedRow != null) {
            // after the next layout: rows have real positions then, and a repaint in the same frame is already in
            appsScrollToSelected = false;
            appsRows.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                @Override public void onGlobalLayout() {
                    appsRows.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                    View target = appsSelectedRow;
                    if (target != null) appsListScroll.scrollTo(0, Math.max(0, target.getTop() - dp(8)));
                }
            });
        }
        paintAppsDetail();
    }

    /**
     * One row per app (owner's call): name, a plain user line ("User 11", "Users 0 + 11", "System app · user 0"), the
     * size, and chips only for exceptions (USB, Disabled). The package and the users' details live in the detail.
     */
    private View appRow(final AppList.Group g) {
        boolean selected = appsSelected != null && appsSelected.pkg.equals(g.pkg);
        boolean self = g.pkg.equals(getPackageName());
        boolean system = false;
        List<Integer> users = new ArrayList<>();
        for (AppList.Entry e : g.entries) { system |= e.system; if (!users.contains(e.user)) users.add(e.user); }
        Collections.sort(users);
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(56));
        line.setPadding(dp(12), dp(7), dp(12), dp(7));
        if (selected) line.setBackground(selBg(10));
        LinearLayout text = column();
        TextView name = label(appTitle(g.pkg), 15, TEXT, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView sub = label(AppList.userLine(users, system, self), 13, MUTED, false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(name);
        text.addView(sub);
        line.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        if (usbOnDrive(g.pkg)) line.addView(chip("USB", USB_OK, alpha(USB_OK, 0x22)), marginLeft(8));
        if (g.anyDisabled()) line.addView(chip("Disabled", BAD, alpha(BAD, 0x22)), marginLeft(8));
        TextView size = label(AppList.size(g.totalBytes()), 14, MUTED, false);
        size.setSingleLine(true);
        line.addView(size, marginLeft(10));
        line.setOnClickListener(v -> { if (appsSelected == null || !appsSelected.pkg.equals(g.pkg)) selectApp(g.primary()); });
        return line;
    }

    /** Name for a package: the car's label when this user can read it, else the last part of the name. */
    private String appTitle(String pkg) {
        String label = appLabel(pkg);
        if (label != null) return label;
        int dot = pkg.lastIndexOf('.');
        return dot >= 0 ? pkg.substring(dot + 1) : pkg;
    }

    /** The car's label for a package, or null when this user cannot read it (search matches it too). */
    private String appLabel(String pkg) {
        TaskStats.AppInfo info = appInfo(pkg);
        return info != null && info.label != null && !info.label.isEmpty() ? info.label : null;
    }

    private void selectApp(AppList.Entry e) {
        boolean otherApp = appsSelected == null || !appsSelected.pkg.equals(e.pkg);
        appsSelected = e;
        appsDetail = null;
        appsDetailError = null;
        appsSigner = "";
        if (otherApp) {   // another app opens on Overview with its folds closed; the User switch keeps the tab
            appsTab = 0;
            appsPermFilter = 0;
            appsFixedOpen = false;
            appsInfoOpen = false;
            if (appsDetailScroll != null) appsDetailScroll.scrollTo(0, 0);
        }
        final int gen = ++appsDetailGen;
        final String tag = newReportTag();
        final String cmd = AppDetail.command(rootFilesDir(), e.pkg, e.user, tag);
        paintApps();
        if (cmd == null) {
            appsDetailError = "Refused: unsafe package name";
            paintApps();
            return;
        }
        new Thread(() -> {
            String signer = signerFor(e.pkg);
            boolean sent = false;
            String error = null;
            try {
                sent = GmwClient.send(cmd);
            } catch (Exception ex) {
                error = ex.getClass().getSimpleName();
            }
            AppDetail.Info found = null;
            for (int i = 0; sent && i < APPS_DETAIL_WAIT_MS / 200 && found == null && gen == appsDetailGen; i++) {
                String text = readReport(AppDetail.report(tag));
                if (text != null) {
                    AppDetail.Info p = AppDetail.parse(text);
                    if (p.pkg.equals(e.pkg) && p.user == e.user) found = p;
                }
                if (found == null) sleep(200);
            }
            final AppDetail.Info info = found;
            final String sig = signer;
            final String why = !sent ? (error == null ? "GMW refused" : "GMW " + error)
                    : info == null ? "No details from the car in 10 s" : null;
            runOnUiThread(() -> {
                if (gen != appsDetailGen) return;
                appsDetail = info;
                appsSigner = sig;
                appsDetailError = why;
                if (appsPermCheck != null && info != null) {
                    Boolean now = info.runtime.get(appsPermCheck);
                    if (now != null && now == appsPermExpect) {
                        appsSay("Verified: " + appsPermWhat, OK);
                        History.add(this, "✓ " + appsPermWhat + " · verified");
                    } else {
                        appsSay("Sent, but the car still shows the old state: " + appsPermWhat, WARN);
                        History.add(this, "? " + appsPermWhat + " · not verified");
                    }
                    appsPermCheck = null;
                }
                paintApps();
            });
        }).start();
    }

    /** SHA-256 fingerprint of the package's signing certificate; only readable for packages this user can see. */
    private String signerFor(String pkg) {
        String cached = signerCache.get(pkg);
        if (cached != null) return cached;
        String out;
        try {
            android.content.pm.PackageInfo p = getPackageManager().getPackageInfo(pkg,
                    android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            android.content.pm.Signature[] sigs = p.signingInfo.getApkContentsSigners();
            out = ApkInstall.fingerprint(sigs[0].toByteArray(), 8);
        } catch (Exception e) {
            out = "not readable from this user";
        }
        signerCache.put(pkg, out);
        return out;
    }

    /**
     * App detail (design/ui/v4/apps.html + apps-manage.html): header (icon, name, user, kind and version, Copy, Export),
     * tabs Overview | Manage app and, for a package of two users, the User 0 / User 11 switch. Overview = four facts,
     * the permissions you can change, two folds (Fixed at install, Details) and the action bar pinned at the bottom.
     */
    private void paintAppsDetail() {
        if (appsDetailHead == null) return;
        appsDetailHead.removeAllViews();
        appsDetailBox.removeAllViews();
        appsActionsBox.removeAllViews();
        final AppList.Entry e = appsSelected;
        if (e == null) {
            if (!appsAll.isEmpty()) appsDetailBox.addView(label("Pick an app on the left. Its details and actions show here.", 15, MUTED, false));
            return;
        }
        final boolean self = e.pkg.equals(getPackageName());
        final AppDetail.Info info = appsDetail;
        final List<Integer> users = AppList.usersOf(appsAll, e.pkg);
        final boolean oneUser = users.size() <= 1;

        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        String title = appTitle(e.pkg);
        TextView icon = label(title.isEmpty() ? "?" : title.substring(0, 1).toUpperCase(Locale.ROOT), 22, TEXT, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(rounded(RAISED, RAISED_LINE, 14));
        head.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout nameCol = column();
        LinearLayout nameLine = row();
        nameLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = label(title, 22, TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameLine.addView(name, new LinearLayout.LayoutParams(-2, -2, 1f));   // gives way to the chip when long
        if (oneUser) nameLine.addView(chip("User " + e.user, MUTED, RAISED), marginLeft(10));
        nameCol.addView(nameLine, new LinearLayout.LayoutParams(-2, -2));
        String version = info == null || info.versionName.isEmpty() ? "" : " \u00b7 version " + info.versionName;
        TextView kind = label((e.system ? "System app" : "User app") + version, 15, MUTED, false);
        kind.setSingleLine(true);
        kind.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameCol.addView(kind);
        head.addView(nameCol, withMarginLeft(0, -2, 1f, 14));
        TextView copyBtn = button("\u29c9 Copy", false);
        copyBtn.setOnClickListener(v -> copyAppInfo(e));
        head.addView(copyBtn, marginLeft(10));
        TextView exportBtn = button("\u21e9 Export", false);
        exportBtn.setOnClickListener(v -> exportAppInfo(e));
        head.addView(exportBtn, marginLeft(8));
        appsDetailHead.addView(head);

        LinearLayout tabs = row();
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        TextView[] tabItems = new TextView[2];
        tabs.addView(segControl(new String[] {"Overview", "Manage app"}, tabItems, i -> {
            if (appsTab == i) return;
            appsTab = i;
            appsDetailScroll.scrollTo(0, 0);
            paintAppsDetail();
        }));
        styleSeg(tabItems, appsTab);
        tabs.addView(spacer());
        if (!oneUser) {
            String[] names = new String[users.size()];
            for (int i = 0; i < names.length; i++) names[i] = "User " + users.get(i);
            TextView[] userItems = new TextView[names.length];
            tabs.addView(segControl(names, userItems, i -> {
                AppList.Entry x = AppList.entryFor(appsAll, e.pkg, users.get(i));
                if (x != null && x != appsSelected) selectApp(x);
            }));
            styleSeg(userItems, users.indexOf(e.user));
        }
        appsDetailHead.addView(tabs, topMargin(16));

        if (appsTab == 1) { paintAppsManage(e, info, self); return; }

        final boolean onUsb = usbOnDrive(e.pkg);
        final UsbStorage.Verdict usbV = usbVerdict(e.pkg, e.system, onUsb, true);   // what the app allows; the gear comes on top
        LinearLayout facts = row();
        facts.addView(fact("Size", AppList.size(e.bytes), TEXT,
                info == null || info.dataBytes < 0 ? "" : "data " + AppList.size(info.dataBytes)), new LinearLayout.LayoutParams(0, -2, 1f));
        facts.addView(fact("Location", usbReport == null ? "\u2026" : onUsb ? "USB drive" : "Internal", onUsb ? USB_OK : TEXT,
                usbReport == null ? "" : usbReason(usbV == UsbStorage.Verdict.OK && !drive.parked() ? UsbStorage.Verdict.DENY_NOT_PARKED : usbV, onUsb)),
                withMarginLeft(0, -2, 1f, 16));
        facts.addView(fact("Updated", info == null ? "\u2026" : AppList.day(info.lastUpdate), TEXT,
                info == null || info.firstInstall.isEmpty() ? "" : "installed " + AppList.dayShort(info.firstInstall)), withMarginLeft(0, -2, 1f, 16));
        facts.addView(fact("State", info == null ? "\u2026" : info.disabled ? "Disabled" : "Enabled", info == null ? TEXT : info.disabled ? BAD : OK,
                info == null ? "" : info.disabled ? "turned off" : "runs normally"), withMarginLeft(0, -2, 1f, 16));
        appsDetailBox.addView(facts, topMargin(18));
        if (appsDetailError != null) appsDetailBox.addView(label(appsDetailError, 13, WARN, false), topMargin(10));
        if (info != null && !info.found) appsDetailBox.addView(label("Not installed for user " + e.user + ".", 13, WARN, false), topMargin(10));

        if (info != null) {
            // only the permissions you can change show as switches (confirm + PIN, no gear P: owner's rule)
            if (!info.runtime.isEmpty()) {
                LinearLayout sec = row();
                sec.setGravity(Gravity.CENTER_VERTICAL);
                sec.addView(cap("PERMISSIONS YOU CAN CHANGE"));
                sec.addView(needTag("PIN"), marginLeft(10));
                appsDetailBox.addView(sec, topMargin(22));
                for (java.util.Map.Entry<String, Boolean> en : info.runtime.entrySet()) {
                    final String perm = en.getKey();
                    final boolean granted = en.getValue();
                    LinearLayout pr = row();
                    pr.setGravity(Gravity.CENTER_VERTICAL);
                    pr.setMinimumHeight(dp(52));
                    TextView pn = label(AppDetail.label(perm), 15, TEXT, false);
                    pn.setSingleLine(true);
                    pn.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    pr.addView(pn, new LinearLayout.LayoutParams(0, -2, 1f));
                    pr.addView(label(granted ? "granted" : "denied", 13, MUTED, false), marginLeft(10));
                    SwitchView sw = new SwitchView(this);
                    sw.setChecked(granted);
                    sw.setEnabled(!self);
                    sw.setContentDescription(AppDetail.label(perm) + (granted ? ", granted" : ", denied"));
                    sw.setOnClickListener(v -> confirmPermission(e, perm, !granted));
                    pr.addView(switchTarget(sw), withMarginLeft(dp(64), dp(48), 0f, 6));
                    appsDetailBox.addView(pr, new LinearLayout.LayoutParams(-1, -2));
                }
            } else {
                appsDetailBox.addView(label("No permissions to change for this app.", 13, MUTED, false), topMargin(20));
            }
            // fixed permissions fold into one row; the All / Granted / Denied filter sits inside it
            if (!info.fixed.isEmpty()) {
                int fixedGranted = 0;
                for (boolean g : info.fixed.values()) if (g) fixedGranted++;
                appsDetailBox.addView(foldToggle("Fixed at install \u00b7 " + fixedGranted + " granted", appsFixedOpen,
                        () -> { appsFixedOpen = !appsFixedOpen; paintAppsDetail(); }), new LinearLayout.LayoutParams(-2, dp(48)));
                if (appsFixedOpen) {
                    TextView[] pf = new TextView[3];
                    LinearLayout seg = segControl(new String[] {"All " + info.fixed.size(), "Granted " + fixedGranted,
                            "Denied " + (info.fixed.size() - fixedGranted)}, pf, i -> { appsPermFilter = i; paintAppsDetail(); });
                    styleSeg(pf, appsPermFilter);
                    appsDetailBox.addView(seg, wrapTop(2));
                    for (java.util.Map.Entry<String, Boolean> en : info.fixed.entrySet()) {
                        boolean granted = en.getValue();
                        if (appsPermFilter == 1 && !granted || appsPermFilter == 2 && granted) continue;
                        LinearLayout pr = row();
                        pr.setGravity(Gravity.CENTER_VERTICAL);
                        pr.setMinimumHeight(dp(36));
                        TextView pn = label(en.getKey().replace("android.permission.", ""), 13, TEXT, false);
                        pn.setTypeface(Typeface.MONOSPACE);
                        pn.setSingleLine(true);
                        pn.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                        pr.addView(pn, new LinearLayout.LayoutParams(0, -2, 1f));
                        pr.addView(label(granted ? "granted" : "denied", 13, MUTED, false), marginLeft(10));
                        appsDetailBox.addView(pr, new LinearLayout.LayoutParams(-1, -2));
                    }
                }
            }
        }
        appsDetailBox.addView(foldToggle("Details \u00b7 package, signer, paths", appsInfoOpen,
                () -> { appsInfoOpen = !appsInfoOpen; paintAppsDetail(); }), new LinearLayout.LayoutParams(-2, dp(48)));
        if (appsInfoOpen) {
            appsKv("Package", e.pkg);
            appsKv("User", String.valueOf(e.user));
            appsKv("Signer SHA-256", appsSigner.isEmpty() ? "\u2026" : appsSigner);
            if (info != null) {
                appsKv("Version code", info.versionCode >= 0 ? String.valueOf(info.versionCode) : "\u2014");
                appsKv("APK path", info.codePath.isEmpty() ? "unknown" : info.codePath);
                appsKv("Installed", info.firstInstall.isEmpty() ? "\u2014" : info.firstInstall);
                appsKv("Updated", info.lastUpdate.isEmpty() ? "\u2014" : info.lastUpdate);
                appsKv("Cache", info.cacheBytes < 0 ? "\u2014" : AppList.size(info.cacheBytes));
            }
        }

        // action bar: Force stop (Enable when the app is disabled) and Move to USB / internal
        if (self) {
            TextView t = label("Dev Tool cannot stop, clear or disable itself.", 15, MUTED, false);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setMinHeight(dp(48));
            appsActionsBox.addView(t, topMargin(10));
            return;
        }
        LinearLayout acts = row();
        acts.setGravity(Gravity.CENTER_VERTICAL);
        final boolean enable = info != null && info.disabled;
        LinearLayout first = enable ? tagButton("Enable", null, BTN_PLAIN, false)
                : tagButton("Force stop", e.system ? "PIN" : null, BTN_PLAIN, false);
        first.setOnClickListener(v -> appAction(e, enable ? AppAdmin.Action.ENABLE : AppAdmin.Action.FORCE_STOP));
        setUsable(first, info != null);
        acts.addView(first);
        // Move to USB / internal: hidden for Dev Tool, system apps and root services; dimmed while the drive or the gear is not ready
        if (usbReport != null && usbV != UsbStorage.Verdict.DENY_SELF && usbV != UsbStorage.Verdict.DENY_SYSTEM
                && usbV != UsbStorage.Verdict.DENY_ROOT_SERVICE && usbV != UsbStorage.Verdict.DENY_BAD_NAME
                && (onUsb || usbState() != UsbStorage.State.NO_DRIVE)) {
            LinearLayout move = tagButton(onUsb ? "Move to internal\u2026" : "Move to USB\u2026", "P \u00b7 PIN", BTN_USB, false);
            move.setOnClickListener(v -> usbMoveAction(e.pkg, e.system, onUsb));
            if (info == null || usbV == UsbStorage.Verdict.DENY_NOT_READY) {
                setUsable(move, false);
            } else if (!drive.parked()) {
                move.setAlpha(0.4f);   // stays tappable: a tap re-checks the gear and says why
                usbWatchGear();
            }
            acts.addView(move, marginLeft(10));
        }
        appsActionsBox.addView(acts, topMargin(10));
    }

    /** Manage app tab: the four risky actions, one row each with a plain line and a red button carrying its rule tag. */
    private void paintAppsManage(final AppList.Entry e, AppDetail.Info info, boolean self) {
        appsDetailBox.addView(label(self ? "Dev Tool cannot stop, clear or disable itself."
                : "Each one shows what it does and asks you to confirm.", 13, MUTED, false), topMargin(18));
        boolean ready = !self && info != null;   // like before: nothing is sent until the details have loaded
        boolean disabled = info != null && info.disabled;
        String sysRemove = "System apps cannot be uninstalled here.";
        manageRow("Clear data", "Wipes logins, settings and saved files.", "Clear data\u2026", "P \u00b7 PIN", BTN_DANGER, ready,
                () -> appAction(e, AppAdmin.Action.CLEAR_DATA));
        if (disabled) {
            manageRow("Enable", "Turns it back on. No PIN needed.", "Enable", null, BTN_PLAIN, ready,
                    () -> appAction(e, AppAdmin.Action.ENABLE));
        } else {
            manageRow("Disable", e.system ? "System apps cannot be disabled here." : "Turns it off until you enable it again.",
                    "Disable\u2026", "P \u00b7 PIN", BTN_DANGER, ready && !e.system, () -> appAction(e, AppAdmin.Action.DISABLE));
        }
        manageRow("Uninstall, keep data", e.system ? sysRemove : "Removes it for user " + e.user + ". Data stays.",
                "Uninstall\u2026", "P \u00b7 PIN", BTN_DANGER, ready && !e.system, () -> appAction(e, AppAdmin.Action.UNINSTALL_KEEP));
        manageRow("Clean uninstall", e.system ? sysRemove : "Removes it for all users, with data.",
                "Clean uninstall\u2026", "Hold 3 s \u00b7 P \u00b7 PIN", BTN_HARD, ready && !e.system,
                () -> appAction(e, AppAdmin.Action.CLEAN_UNINSTALL));
    }

    private void manageRow(String title, String why, String action, String need, int style, boolean usable, Runnable onTap) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(76));
        LinearLayout text = column();
        text.addView(label(title, 15, TEXT, false));
        TextView w = label(why, 13, MUTED, false);
        w.setMaxLines(2);
        text.addView(w);
        line.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout b = tagButton(action, need, style, true);
        b.setOnClickListener(v -> onTap.run());
        setUsable(b, usable);
        line.addView(b, withMarginLeft(dp(300), dp(48), 0f, 14));
        appsDetailBox.addView(line, new LinearLayout.LayoutParams(-1, -2));
    }

    /** One fact of the Overview: key, a 20 sp value (wraps rather than cuts: a date must read in full), a muted line. */
    private View fact(String key, String value, int valueColor, String sub) {
        LinearLayout t = column();
        t.addView(label(key, 13, MUTED, false));
        TextView v = label(value, 20, valueColor, true);
        v.setMaxLines(2);
        t.addView(v, topMargin(2));
        TextView s = label(sub, 13, MUTED, false);
        s.setMaxLines(2);
        t.addView(s);
        return t;
    }

    /** Details fold line: muted key, value in mono (wraps). */
    private void appsKv(String key, String value) {
        LinearLayout line = row();
        line.setPadding(0, dp(4), 0, dp(4));
        line.addView(label(key, 13, MUTED, false), new LinearLayout.LayoutParams(dp(130), -2));
        TextView v = label(value, 13, TEXT, false);
        v.setTypeface(Typeface.MONOSPACE);
        line.addView(v, new LinearLayout.LayoutParams(0, -2, 1f));
        appsDetailBox.addView(line, new LinearLayout.LayoutParams(-1, -2));
    }

    // ---- Apps page: USB drive as app storage (UsbStorage) -------------------------------------

    private UsbStorage.State usbState() {
        UsbStorage.Report r = usbReport;
        return r == null ? UsbStorage.State.NO_DRIVE : r.state();
    }

    private boolean usbOnDrive(String pkg) {
        UsbStorage.Report r = usbReport;
        return r != null && r.appsOnDrive.containsKey(pkg);
    }

    private UsbStorage.Verdict usbVerdict(String pkg, boolean system, boolean onUsb, boolean parked) {
        return UsbStorage.check(onUsb ? UsbStorage.Action.MOVE_BACK : UsbStorage.Action.MOVE_TO_USB, pkg, system,
                pkg.equals(getPackageName()), parked, usbState());
    }

    /** Set-up rules: a drive with adoptable storage off is a plain drive too (set-up turns adoptable storage on first). */
    private UsbStorage.Verdict usbSetUpVerdict() {
        UsbStorage.State st = usbState();
        return UsbStorage.check(UsbStorage.Action.SET_UP, null, false, false, drive.parked(),
                st == UsbStorage.State.ADOPTABLE_OFF ? UsbStorage.State.PLAIN_DRIVE : st);
    }

    /** Short sub-text for the Location tile. */
    private String usbReason(UsbStorage.Verdict v, boolean onUsb) {
        switch (v) {
            case OK: return onUsb ? "can move back" : "can move to USB";
            case DENY_SELF: return "Dev Tool stays here";
            case DENY_SYSTEM: return "system app stays";
            case DENY_ROOT_SERVICE: return "root service stays";
            case DENY_NOT_PARKED: return "move needs gear P";
            case DENY_NOT_READY: return onUsb ? "drive not mounted" : usbState() == UsbStorage.State.NO_DRIVE ? "no USB drive" : "drive not set up";
            default: return "unsafe name";
        }
    }

    /** USB header button: used percent and a green mini bar when the drive is ready for apps, else one short word. */
    private void usbPaintRow() {
        if (appsUsbVal == null) return;
        UsbStorage.Report r = usbReport;
        UsbStorage.State st = usbState();
        appsUsbMini.removeAllViews();
        boolean bar = false;
        String text;
        if (r == null) {
            text = "\u2026";
        } else if (st == UsbStorage.State.READY && r.totalKb > 0) {
            long total = r.totalKb;
            long used = Math.max(0, Math.min(r.usedKb, total));
            text = Math.round(used * 100.0 / total) + "%";
            View usedPart = new View(this);
            usedPart.setBackgroundColor(USB_OK);
            appsUsbMini.addView(usedPart, new LinearLayout.LayoutParams(0, -1, (float) Math.max(used, total / 20)));   // a sliver stays visible
            appsUsbMini.addView(new View(this), new LinearLayout.LayoutParams(0, -1, (float) Math.max(0, total - used)));
            bar = true;
        } else {
            switch (st) {
                case READY: text = "ready"; break;
                case NO_DRIVE: text = "none"; break;
                case NOT_MOUNTED: text = "not mounted"; break;
                default: text = "not set up"; break;
            }
        }
        if (!text.contentEquals(appsUsbVal.getText())) appsUsbVal.setText(text);
        appsUsbVal.setTextColor(st == UsbStorage.State.READY && r != null ? USB_OK : MUTED);
        appsUsbVal.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, (bar ? 17 : 14) * density);
        appsUsbVal.setTypeface(bar ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        appsUsbMini.setVisibility(bar ? View.VISIBLE : View.GONE);
    }

    /** Asks root for usb_<tag>.txt and repaints the card, list, detail and dialog. Never while a USB job runs. */
    private void usbRefresh(java.util.function.Consumer<UsbStorage.Report> done) {
        if (usbBusy) return;
        final int gen = ++usbGen;
        final String dir = rootFilesDir();
        new Thread(() -> {
            final UsbStorage.Report r = usbFetch(dir);
            runOnUiThread(() -> {
                if (gen != usbGen) return;
                if (r != null) usbReport = r;
                paintStorage();
                paintApps();
                usbPaintDialog();
                if (done != null) done.accept(r);
            });
        }).start();
    }

    /**
     * Worker thread: sends the status script and reads its report. The script writes the file while it runs, so the
     * text counts only once it stops changing for USB_STABLE_MS. Null when GMW refused or nothing came in time.
     */
    private UsbStorage.Report usbFetch(String dir) {
        String tag = newReportTag();
        String cmd = UsbStorage.statusCommand(dir, tag);
        try {
            if (cmd == null || !GmwClient.sendRead(cmd)) return null;
        } catch (Exception e) {
            return null;
        }
        String last = null;
        long since = 0, t0 = SystemClock.elapsedRealtime();
        while (SystemClock.elapsedRealtime() - t0 < USB_STATUS_WAIT_MS) {
            String text = readReport(UsbStorage.reportName(tag));
            long now = SystemClock.elapsedRealtime();
            if (text != null && !text.isEmpty()) {
                if (!text.equals(last)) { last = text; since = now; }
                else if (now - since >= USB_STABLE_MS) return UsbStorage.parse(text);
            }
            sleep(300);
        }
        return last == null ? null : UsbStorage.parse(last);
    }

    private void usbSay(String value, int color) {
        appsSay(value, color);
        usbDialogSay(value, color);
    }

    private void usbDialogSay(String value, int color) {
        if (usbDialogMsg == null) return;
        usbDialogMsg.setText(value);
        usbDialogMsg.setTextColor(color);
        usbDialogMsg.setVisibility(value == null || value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** Gear-P refusal; it clears itself once the car is in P. */
    private void usbGearSay() {
        String m = "Gear P needed for this (now: " + drive.describe() + ")";
        usbSay(m, BAD);
        usbGearMsg = m;
        usbWatchGear();
    }

    private void usbWatchGear() {
        if (usbGearWatching) return;
        usbGearWatching = true;
        ticker.postDelayed(usbGearWatch, 1000);
    }

    private boolean usbAllowed(UsbStorage.Verdict v) {
        switch (v) {
            case OK: return true;
            case DENY_NOT_PARKED: usbGearSay(); break;
            case DENY_SELF: usbSay("Dev Tool cannot move itself", BAD); break;
            case DENY_SYSTEM: usbSay("System apps stay on internal storage", BAD); break;
            case DENY_ROOT_SERVICE: usbSay("Root services stay on internal storage: they repair the car when the drive is missing", BAD); break;
            case DENY_NOT_READY: usbSay(usbNotReadyText(), BAD); break;
            default: usbSay("Refused: unsafe package name", BAD); break;
        }
        return false;
    }

    private String usbNotReadyText() {
        switch (usbState()) {
            case NO_DRIVE: return "No USB drive found";
            case NOT_MOUNTED: return "The USB drive is not mounted";
            case READY: return "The drive is already set up for apps";
            default: return "The USB drive is not set up for apps yet: USB drive… > Use for apps…";
        }
    }

    /** Move one app to the drive or back: rules, confirm, PIN, then the gear is checked again right before sending. */
    private void usbMoveAction(final String pkg, final boolean system, final boolean onUsb) {
        if (usbBusy) { usbSay("A USB job is still running", WARN); return; }
        if (!usbAllowed(usbVerdict(pkg, system, onUsb, drive.parked()))) return;
        String name = appTitle(pkg);
        AppList.Entry known = AppList.onDriveEntry(appsAll, pkg);
        String appSize = known != null && known.bytes >= 0 ? "app and data, " + AppList.size(known.bytes) : "app and data";
        UsbStorage.Report r = usbReport;
        String usbFree = r != null && r.freeKb >= 0 ? AppList.size(r.freeKb * 1024) + " free" : "";
        long[] st = appsStorage;
        String intFree = st != null && st[1] >= 0 ? AppList.size(st[1]) + " free" : "";
        View boxes = onUsb ? moveBoxes("USB drive", true, appSize, "Internal", false, intFree)
                : moveBoxes("Internal", false, appSize, "USB drive", true, usbFree);
        String title = onUsb ? "Move " + name + " to internal storage?" : "Move " + name + " to the USB drive?";
        String body = onUsb ? "The app stops while it moves, about a minute."
                : "The app stops while it moves, about a minute. Afterwards it does not start while the drive is unplugged.";
        confirmNeeds(title, null, boxes, body, null, true, true, onUsb ? "Move to internal" : "Move to USB", BTN_USB, false,
                () -> requirePin(() -> usbSendMove(pkg, system, onUsb), msg -> usbSay(msg, BAD)));
    }

    /** From and To boxes of the move confirm (design/ui/v4/apps-dlg-move-usb.html); the USB side in the USB green. */
    private View moveBoxes(String fromName, boolean fromUsb, String fromSub, String toName, boolean toUsb, String toSub) {
        LinearLayout r = row();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(placeBox("From", fromName, fromUsb, fromSub), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView arrow = label("\u2192", 18, MUTED, false);
        arrow.setPadding(dp(12), 0, dp(12), 0);
        r.addView(arrow);
        r.addView(placeBox("To", toName, toUsb, toSub), new LinearLayout.LayoutParams(0, -2, 1f));
        return r;
    }

    private View placeBox(String caption, String name, boolean usb, String sub) {
        LinearLayout b = column();
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
        b.setBackground(rounded(BG, usb ? alpha(USB_OK, 0x88) : RAISED_LINE, 12));
        b.addView(label(caption, 13, MUTED, false));
        b.addView(label(name, 17, usb ? USB_OK : TEXT, true), topMargin(2));
        if (!sub.isEmpty()) b.addView(label(sub, 13, MUTED, false));
        return b;
    }

    private void usbSendMove(final String pkg, final boolean system, final boolean onUsb) {
        if (usbBusy) { usbSay("A USB job is still running", WARN); return; }
        if (!usbAllowed(usbVerdict(pkg, system, onUsb, drive.parked()))) return;   // the gear may have changed during the PIN
        String target = onUsb ? "internal" : usbReport.privateUuid;
        final String tag = newReportTag();
        final String cmd = UsbStorage.moveCommand(rootFilesDir(), pkg, target, tag);
        if (cmd == null) { usbSay("Refused: unsafe package name or drive id", BAD); return; }
        final String what = (onUsb ? "move to internal " : "move to USB ") + pkg;
        usbBusy = true;
        History.add(this, "→ " + what + " sent");
        usbSay("Moving " + pkg + "… up to 90 s", MUTED);
        new Thread(() -> {
            boolean sent = false;
            String error = null;
            try {
                // the move report is created the moment the script starts, so it tells "ran, ACK lost" from "never ran"
                sent = GmwClient.sendChecked(cmd, () -> readReport(UsbStorage.moveReportName(tag)) != null);
            } catch (Exception ex) {
                error = ex.getClass().getSimpleName();
            }
            String report = null;
            long t0 = SystemClock.elapsedRealtime();
            while (sent && SystemClock.elapsedRealtime() - t0 < USB_MOVE_WAIT_MS) {
                String text = readReport(UsbStorage.moveReportName(tag));
                if (UsbStorage.moveFinished(text)) { report = text; break; }
                sleep(1000);
            }
            final boolean fSent = sent;
            final String fReport = report;
            final String why = error == null ? "GMW refused" : "GMW " + error;
            runOnUiThread(() -> {
                usbBusy = false;
                if (!fSent) {
                    usbSay("Could not send " + what + ": " + why, BAD);
                    History.add(this, "✗ " + what + " · " + why);
                } else if (UsbStorage.moveSucceeded(fReport)) {
                    usbSay("Done: " + what, OK);
                    History.add(this, "✓ " + what + " · pm said Success");
                } else if (fReport == null) {
                    usbSay("No answer from pm in 90 s: " + what + ". Check the list in a moment.", WARN);
                    History.add(this, "? " + what + " · no answer in 90 s");
                } else {
                    String first = fReport.trim().split("\\r?\\n")[0];
                    usbSay("Move failed: " + first, BAD);
                    History.add(this, "✗ " + what + " · " + first);
                }
                reloadApps();   // list and USB status (badges, Location, dialog)
            });
        }).start();
    }

    /**
     * The USB drive dialog (design/ui/v4/apps-dlg-usb.html): one status sentence, the setup checklist (Check after
     * reboot on its row), apps on the drive with Move back, the unplug note, ids in Details; Undo all (or Use for apps
     * on a plain drive) bottom left, Close bottom right. No drive: one sentence.
     */
    private void usbShowDialog() {
        if (usbDialog != null && usbDialog.isShowing()) return;
        final Dialog d = newDialog();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(22), dp(24), dp(20));
        box.addView(label("USB drive", 20, TEXT, true));
        ScrollView scroll = new ScrollView(this);
        usbDialogBody = column();
        scroll.addView(usbDialogBody);
        box.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1f));   // shrinks first when the window is short
        usbDialogMsg = label("", 13, MUTED, false);
        usbDialogMsg.setPadding(0, dp(10), 0, 0);
        usbDialogMsg.setVisibility(View.GONE);
        box.addView(usbDialogMsg);
        LinearLayout acts = row();
        acts.setGravity(Gravity.CENTER_VERTICAL);
        usbDialogActs = row();
        usbDialogActs.setGravity(Gravity.CENTER_VERTICAL);
        acts.addView(usbDialogActs, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = button("Close", false);
        close.setOnClickListener(v -> dismissAnimated(d));
        acts.addView(close, marginLeft(10));
        box.addView(acts, topMargin(16));
        d.setOnDismissListener(x -> {
            if (usbDialog == d) { usbDialog = null; usbDialogBody = null; usbDialogMsg = null; usbDialogActs = null; }
        });
        usbDialog = d;
        usbPaintDialog();
        showDialog(d, box, 700);
        usbRefresh(null);   // a fresh read each time it opens
    }

    private void usbPaintDialog() {
        if (usbDialogBody == null) return;
        LinearLayout body = usbDialogBody;
        body.removeAllViews();
        usbDialogActs.removeAllViews();
        UsbStorage.Report r = usbReport;
        UsbStorage.State st = usbState();
        LinearLayout status = row();
        status.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        GradientDrawable dd = new GradientDrawable();
        dd.setShape(GradientDrawable.OVAL);
        if (r != null && st == UsbStorage.State.READY) dd.setColor(USB_OK);
        else if (r != null && st == UsbStorage.State.NOT_MOUNTED) dd.setColor(WARN);
        else dd.setStroke(dp(2), INK3);
        dot.setBackground(dd);
        status.addView(dot, new LinearLayout.LayoutParams(dp(10), dp(10)));
        String text;
        if (r == null) {
            text = "Reading the drive\u2026";
        } else {
            switch (st) {
                case NO_DRIVE: text = "No USB drive found. Plug one into the car's USB port, then open this again."; break;
                case READY: text = "Ready for apps" + (r.freeKb >= 0 && r.totalKb > 0
                        ? " \u00b7 " + AppList.size(r.freeKb * 1024) + " free of " + AppList.size(r.totalKb * 1024) : ""); break;
                case NOT_MOUNTED: text = "Set up for apps, but not mounted"; break;
                default: text = "Plain drive \u00b7 not set up for apps"; break;
            }
        }
        status.addView(label(text, 15, TEXT, false), withMarginLeft(0, -2, 1f, 10));
        body.addView(status, topMargin(10));
        if (r == null || st == UsbStorage.State.NO_DRIVE) return;
        boolean plain = st == UsbStorage.State.PLAIN_DRIVE || st == UsbStorage.State.ADOPTABLE_OFF;

        body.addView(cap("SETUP"), topMargin(18));
        body.addView(usbCheck("Adoptable storage", r.adoptable, r.adoptable ? "On" : "Off", null));
        String format = r.privateUuid != null ? "App storage, encrypted" : r.publicUuid != null ? "Plain drive" : "Not readable";
        body.addView(usbCheck("Drive format", r.privateUuid != null, format, null));
        String mounted = st == UsbStorage.State.READY ? (r.freeKb >= 0 ? AppList.size(r.freeKb * 1024) + " free" : "Yes")
                : st == UsbStorage.State.NOT_MOUNTED ? "No \u00b7 " + r.privateState : "\u2014";
        body.addView(usbCheck("Mounted", st == UsbStorage.State.READY, mounted, null));
        TextView check = null;
        if (!plain) {
            check = button("Check after reboot", false);
            check.setOnClickListener(v -> usbCheckAfterReboot());
        }
        boolean survived = usbRebootCheck != null && usbRebootCheck.startsWith("yes");
        body.addView(usbCheck("Survives a reboot", survived, usbRebootCheck == null ? "Not checked yet" : usbRebootCheck, check));

        body.addView(cap("APPS ON THE DRIVE \u00b7 " + r.appsOnDrive.size()), topMargin(16));
        if (r.appsOnDrive.isEmpty()) {
            body.addView(label(plain ? "Set the drive up first." : "None yet. Pick an app and tap Move to USB\u2026", 15, MUTED, false), topMargin(8));
        }
        for (final String pkg : r.appsOnDrive.keySet()) {
            LinearLayout line = row();
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setMinimumHeight(dp(56));
            AppList.Entry known = AppList.onDriveEntry(appsAll, pkg);
            TextView name = label(appTitle(pkg), 15, TEXT, false);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            line.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            if (known != null && known.bytes >= 0) line.addView(label(AppList.size(known.bytes), 13, MUTED, false), marginLeft(10));
            final boolean system = known != null && known.system;
            LinearLayout back = tagButton("Move back", "P \u00b7 PIN", BTN_PLAIN, false);
            back.setOnClickListener(v -> usbMoveAction(pkg, system, true));
            line.addView(back, marginLeft(12));
            body.addView(line, new LinearLayout.LayoutParams(-1, -2));
        }
        TextView note = label("Apps on the drive do not start while it is unplugged. Do not pull it while one runs.", 13, MUTED, false);
        body.addView(note, topMargin(8));
        if (plain) {
            TextView warn = label("Use for apps\u2026 erases everything on this drive and locks it to this car (encrypted: a PC cannot read it).",
                    13, BAD, false);
            body.addView(warn, topMargin(10));
        }
        body.addView(foldToggle("Details \u00b7 disk id, volume id", usbDetailsOpen,
                () -> { usbDetailsOpen = !usbDetailsOpen; usbPaintDialog(); }), new LinearLayout.LayoutParams(-2, dp(48)));
        if (usbDetailsOpen) {
            String[][] rows = {
                    {"Disk", r.disks.isEmpty() ? "none" : String.join(", ", r.disks)},
                    {"App volume", r.privateUuid == null ? "none" : r.privateUuid + (r.privateState == null ? "" : " \u00b7 " + r.privateState)},
                    {"Plain volume", r.publicUuid == null ? "none" : r.publicUuid},
                    {"Size", r.totalKb > 0 ? AppList.size(r.totalKb * 1024) : "not read"},
            };
            for (String[] kv : rows) {
                LinearLayout line = row();
                line.setPadding(0, dp(3), 0, dp(3));
                line.addView(label(kv[0], 13, MUTED, false), new LinearLayout.LayoutParams(dp(120), -2));
                TextView v = label(kv[1], 13, TEXT, false);
                v.setTypeface(Typeface.MONOSPACE);
                line.addView(v, new LinearLayout.LayoutParams(0, -2, 1f));
                body.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
        }
        LinearLayout act = plain ? tagButton("Use for apps\u2026", "Hold 3 s \u00b7 P \u00b7 PIN", BTN_DANGER, false)
                : tagButton("Undo all\u2026", "Hold 3 s \u00b7 P \u00b7 PIN", BTN_DANGER, false);
        act.setOnClickListener(v -> { if (plain) usbSetUpAction(); else usbUndoAction(); });
        usbDialogActs.addView(act);
    }

    /** Setup checklist row: tick (USB green) or ring, name, state on the right, an optional button after it. */
    private View usbCheck(String name, boolean ok, String value, View action) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(44));
        line.addView(label(ok ? "\u2713" : "\u25cb", 15, ok ? USB_OK : INK3, true), new LinearLayout.LayoutParams(dp(28), -2));
        line.addView(label(name, 15, TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView v = label(value, 13, ok ? USB_OK : MUTED, false);
        v.setSingleLine(true);
        line.addView(v, marginLeft(10));
        if (action != null) line.addView(action, marginLeft(12));
        return line;
    }

    /** Re-reads the status report and says what it found. Never reboots: the owner reboots, then taps this. */
    private void usbCheckAfterReboot() {
        if (usbBusy) { usbDialogSay("A USB job is still running", WARN); return; }
        usbDialogSay("Reading the drive…", MUTED);
        usbRefresh(r -> {
            if (r == null) { usbDialogSay("No USB report from the car in 10 s. Is GMW running?", WARN); return; }
            UsbStorage.State st = r.state();
            long up = SystemClock.elapsedRealtime() / 60000;
            String uptime = up / 60 + " h " + (up % 60) + " min";
            if (st == UsbStorage.State.READY) {
                usbRebootCheck = "yes · up " + uptime;
                usbDialogSay("Drive mounted with " + r.appsOnDrive.size() + " app(s); head unit up " + uptime + ".", OK);
            } else {
                usbRebootCheck = "no · " + st.name().toLowerCase(Locale.ROOT).replace('_', ' ');
                usbDialogSay("Drive not ready: " + usbNotReadyText() + " (head unit up " + uptime + ")", WARN);
            }
            usbPaintDialog();
        });
    }

    /** Use for apps…: hold 3 s, PIN, gear P; then adoptable on (when off) and partition. */
    private void usbSetUpAction() {
        if (usbBusy) { usbSay("A USB job is still running", WARN); return; }
        if (!usbAllowed(usbSetUpVerdict())) return;
        UsbStorage.Report r = usbReport;
        String disk = r == null || r.disks.isEmpty() ? null : r.disks.get(0);
        confirmNeeds("Use this drive for apps?", disk,  null,
                "Formats the USB drive as encrypted app storage. The drive is then locked to this car: a PC or another car "
                        + "cannot read it. Takes about a minute; do not unplug it.",
                "This ERASES everything on the drive.", true, true, "Erase and use", BTN_DANGER, true,
                () -> requirePin(this::usbSendSetUp, msg -> usbSay(msg, BAD)));
    }

    private void usbSendSetUp() {
        if (usbBusy) { usbSay("A USB job is still running", WARN); return; }
        if (!usbAllowed(usbSetUpVerdict())) return;
        UsbStorage.Report r = usbReport;
        final String disk = r.disks.isEmpty() ? null : r.disks.get(0);
        final String part = UsbStorage.partitionCommand(disk);
        if (part == null) { usbSay("No valid disk id in the report: open USB drive… again", BAD); return; }
        final boolean needAdoptable = !r.adoptable;
        final String dir = rootFilesDir();
        usbBusy = true;
        History.add(this, "→ USB set up (erase) " + disk + " sent");
        usbSay("Formatting the drive… up to 2 min. Do not unplug it.", WARN);
        new Thread(() -> {
            boolean sent = false;
            String error = null;
            try {
                sent = !needAdoptable || GmwClient.send(UsbStorage.forceAdoptableCommand(true));
                if (sent) sent = GmwClient.send(part);
            } catch (Exception ex) {
                error = ex.getClass().getSimpleName();
            }
            UsbStorage.Report last = null;
            long t0 = SystemClock.elapsedRealtime();
            while (sent && SystemClock.elapsedRealtime() - t0 < USB_SETUP_WAIT_MS) {
                sleep(3000);
                UsbStorage.Report x = usbFetch(dir);
                if (x != null) last = x;
                if (x != null && x.ready()) break;
            }
            final boolean fSent = sent;
            final UsbStorage.Report fLast = last;
            final String why = error == null ? "GMW refused" : "GMW " + error;
            runOnUiThread(() -> {
                usbBusy = false;
                if (fLast != null) usbReport = fLast;
                if (!fSent) {
                    usbSay("Could not send the set-up: " + why, BAD);
                    History.add(this, "✗ USB set up · " + why);
                } else if (fLast != null && fLast.ready()) {
                    usbSay("Drive ready for apps" + (fLast.totalKb > 0 ? ": " + AppList.size(fLast.totalKb * 1024) : ""), OK);
                    History.add(this, "✓ USB set up · drive ready");
                } else {
                    usbSay("Drive not ready after 2 min" + (fLast == null ? "" : " (" + fLast.state().name().toLowerCase(Locale.ROOT).replace('_', ' ') + ")")
                            + ". Open USB drive… again in a moment.", WARN);
                    History.add(this, "? USB set up · not ready after 2 min");
                }
                reloadApps();
            });
        }).start();
    }

    /** Undo all…: hold 3 s, PIN, gear P; refused while apps are on the drive; then forget the drive and adoptable off. */
    private void usbUndoAction() {
        if (usbBusy) { usbSay("A USB job is still running", WARN); return; }
        if (!usbAllowed(UsbStorage.check(UsbStorage.Action.UNDO, null, false, false, drive.parked(), usbState()))) return;
        if (usbReport != null && !usbReport.appsOnDrive.isEmpty()) { usbSay("Move every app back first (" + usbReport.appsOnDrive.size() + " on the drive)", BAD); return; }
        confirmNeeds("Undo USB app storage?", usbReport == null || usbReport.privateUuid == null ? null : usbReport.privateUuid, null,
                "Forgets the drive's key and turns adoptable storage off. Anything left on the drive can no longer be read; "
                        + "format it on a PC to use it again.",
                null, true, true, "Undo all", BTN_DANGER, true,
                () -> requirePin(this::usbSendUndo, msg -> usbSay(msg, BAD)));
    }

    private void usbSendUndo() {
        if (usbBusy) { usbSay("A USB job is still running", WARN); return; }
        if (!usbAllowed(UsbStorage.check(UsbStorage.Action.UNDO, null, false, false, drive.parked(), usbState()))) return;
        UsbStorage.Report r = usbReport;
        if (r != null && !r.appsOnDrive.isEmpty()) { usbSay("Move every app back first (" + r.appsOnDrive.size() + " on the drive)", BAD); return; }
        final String forget = r == null || r.privateUuid == null ? null : UsbStorage.forgetCommand(r.privateUuid);
        final String dir = rootFilesDir();
        usbBusy = true;
        History.add(this, "→ USB undo sent");
        usbSay("Undoing USB app storage…", MUTED);
        new Thread(() -> {
            boolean sent = false;
            String error = null;
            try {
                sent = forget == null || GmwClient.send(forget);
                if (sent) sent = GmwClient.send(UsbStorage.forceAdoptableCommand(false));
            } catch (Exception ex) {
                error = ex.getClass().getSimpleName();
            }
            final UsbStorage.Report after = sent ? usbFetch(dir) : null;
            final boolean fSent = sent;
            final String why = error == null ? "GMW refused" : "GMW " + error;
            runOnUiThread(() -> {
                usbBusy = false;
                if (after != null) usbReport = after;
                if (!fSent) {
                    usbSay("Could not send the undo: " + why, BAD);
                    History.add(this, "✗ USB undo · " + why);
                } else if (after != null && after.privateUuid == null && !after.adoptable) {
                    usbSay("Undone: drive forgotten, adoptable storage off", OK);
                    History.add(this, "✓ USB undo · verified");
                } else {
                    usbSay("Undo sent, but the report " + (after == null ? "did not come back" : "still shows the old state"), WARN);
                    History.add(this, "? USB undo · not verified");
                }
                reloadApps();
            });
        }).start();
    }

    /** Applies one app action: rules from AppAdmin, then confirm and PIN where the action needs them. */
    private void appAction(final AppList.Entry e, final AppAdmin.Action a) {
        if (commandFor(e, a) == null) { appsSay("Refused: unsafe package name", BAD); return; }
        if (!allowed(checkFor(e, a), e)) return;
        if (a == AppAdmin.Action.ENABLE || (a == AppAdmin.Action.FORCE_STOP && !e.system)) {
            sendAppCommand(e, a, commandFor(e, a));   // owner's rule: installed apps stop at once; enable needs nothing
            return;
        }
        String name = appTitle(e.pkg);
        String who = e.pkg + " \u00b7 user " + e.user;
        String title, body, action;
        switch (a) {
            case FORCE_STOP:
                title = "Stop " + name + "?";
                body = "Stops the app's processes for user " + e.user + " now. It starts again when something calls it.";
                action = "Stop anyway";
                break;
            case CLEAR_DATA:
                title = "Clear all data of " + name + "?";
                body = "Deletes the app's data and cache for user " + e.user + ": logins, settings and saved files. The app starts like new. This cannot be undone.";
                action = "Clear data";
                break;
            case UNINSTALL_KEEP:
                title = "Uninstall " + name + " for user " + e.user + "?";
                body = "Removes the app from user " + e.user + " only. Its data is kept: installing the same key again brings it back.";
                action = "Uninstall";
                break;
            case CLEAN_UNINSTALL:
                title = "Clean uninstall " + name + "?";
                who = e.pkg + " \u00b7 users 0 and 11";
                body = "Removes the app from users 0 and 11, with its data and its folders on shared storage. Android then forgets the old signer, so an APK with another key can install.";
                action = "Clean uninstall";
                break;
            default:
                title = "Disable " + name + "?";
                body = "Turns the app off for user " + e.user + ". It stops and leaves the launcher until you enable it again. Enable needs no PIN.";
                action = "Disable";
                break;
        }
        String warn = e.system ? "System app: this is part of the car. Changing it can break car features until it recreates its data or the car reboots." : null;
        Runnable go = () -> requirePin(() -> gateAndSend(e, a), msg -> appsSay(msg, BAD));
        confirmNeeds(title, who, null, body, warn, AppAdmin.needsPark(a), AppAdmin.needsPin(a), action,
                a == AppAdmin.Action.CLEAN_UNINSTALL ? BTN_HARD : BTN_DANGER, AppAdmin.needsHold(a), go);
    }

    /** Re-checks the rules after the PIN, since the gear may have changed while the dialog was open. */
    private void gateAndSend(AppList.Entry e, AppAdmin.Action a) {
        String cmd = commandFor(e, a);
        if (cmd != null && allowed(checkFor(e, a), e)) sendAppCommand(e, a, cmd);
    }

    private AppAdmin.Verdict checkFor(AppList.Entry e, AppAdmin.Action a) {
        return AppAdmin.check(a, e.pkg, e.system, e.pkg.equals(getPackageName()), drive.parked());
    }

    private boolean allowed(AppAdmin.Verdict v, AppList.Entry e) {
        switch (v) {
            case OK: return true;
            case DENY_SELF: appsSay("Dev Tool cannot change itself", BAD); break;
            case DENY_SYSTEM_DISABLE: appsSay("System apps cannot be disabled from here", BAD); break;
            case DENY_SYSTEM_REMOVE: appsSay("System apps cannot be uninstalled from here", BAD); break;
            case DENY_NOT_PARKED: appsSay("Gear P needed for this (now: " + drive.describe() + ")", BAD); break;
            default: appsSay("Refused: unsafe package name", BAD); break;
        }
        return false;
    }

    private static String commandFor(AppList.Entry e, AppAdmin.Action a) {
        switch (a) {
            case FORCE_STOP: return TaskStats.forceStopCommand(e.user, e.pkg);
            case CLEAR_DATA: return AppAdmin.clearDataCommand(e.user, e.pkg);
            case DISABLE: return AppAdmin.disableCommand(e.user, e.pkg);
            case UNINSTALL_KEEP: return AppAdmin.uninstallKeepCommand(e.user, e.pkg);
            case CLEAN_UNINSTALL: return AppAdmin.cleanUninstallCommand(e.pkg);
            case GRANT:
            case REVOKE: return null;   // permissions go through confirmPermission
            default: return AppAdmin.enableCommand(e.user, e.pkg);
        }
    }

    private static String actionWord(AppAdmin.Action a) {
        switch (a) {
            case FORCE_STOP: return "force-stop";
            case CLEAR_DATA: return "clear data";
            case DISABLE: return "disable";
            case UNINSTALL_KEEP: return "uninstall (keep data)";
            case CLEAN_UNINSTALL: return "clean uninstall";
            default: return "enable";
        }
    }

    /** Sends one command through GMW. Disable and enable are read back from the list; the rest say so when not verified. */
    private void sendAppCommand(final AppList.Entry e, final AppAdmin.Action a, final String cmd) {
        final String what = actionWord(a) + " " + e.pkg + " u" + e.user;
        final boolean toggle = a == AppAdmin.Action.DISABLE || a == AppAdmin.Action.ENABLE;
        final boolean removal = a == AppAdmin.Action.UNINSTALL_KEEP || a == AppAdmin.Action.CLEAN_UNINSTALL;
        History.add(this, "→ " + what + " sent");
        appsSay("Sent: " + what + "…", MUTED);
        new Thread(() -> {
            boolean sent = false;
            String error = null;
            try {
                sent = GmwClient.send(cmd);
            } catch (Exception ex) {
                error = ex.getClass().getSimpleName();
            }
            boolean verified = false;
            if (sent && toggle) {
                String tag = newReportTag();
                boolean want = a == AppAdmin.Action.DISABLE;
                try { GmwClient.sendRead(AppList.listCommand(rootFilesDir(), tag)); } catch (Exception ignored) { }
                boolean seen = false;
                for (int i = 0; i < APPS_LIST_WAIT_MS / 200 && !seen; i++) {
                    String text = readReport(AppList.listReport(tag));
                    if (text != null) {
                        for (AppList.Entry x : AppList.parseList(text)) {
                            if (x.key().equals(e.key())) { seen = true; verified = x.disabled == want; }
                        }
                        if (!seen) seen = true;   // the list came back without the package: nothing to check
                    } else {
                        sleep(200);
                    }
                }
            }
            if (sent && removal) verified = removalVerified(e.pkg, e.user, a == AppAdmin.Action.CLEAN_UNINSTALL);
            final boolean fSent = sent, fVerified = verified;
            final String why = error == null ? "GMW refused" : "GMW " + error;
            runOnUiThread(() -> {
                if (!fSent) {
                    appsSay("Could not send " + what + ": " + why, BAD);
                    History.add(this, "✗ " + what + " · " + why);
                    return;
                }
                if (toggle) {
                    if (fVerified) {
                        appsSay("Verified: " + what, OK);
                        History.add(this, "✓ " + what + " · verified in the list");
                    } else {
                        appsSay("Sent, but the list did not show the change in 8 s", WARN);
                        History.add(this, "? " + what + " · sent, not verified");
                    }
                } else if (removal) {
                    if (fVerified) {
                        appsSay("Verified: " + what + " is gone from the list", OK);
                        History.add(this, "✓ " + what + " · verified in the list");
                        appsSelected = null;
                        appsDetail = null;
                    } else {
                        appsSay("Sent: " + what + ", but the list still shows it. Check again in a moment.", WARN);
                        History.add(this, "? " + what + " · sent, still listed");
                    }
                } else {
                    appsSay("Sent: " + what + ". Not read back: this page has no check for it.", MUTED);
                    History.add(this, "? " + what + " · sent, no read-back");
                }
                reloadApps();
            });
        }).start();
    }

    // ---- Risky actions page ------------------------------------------------------------------

    private void riskyOpen() {
        paintRisky();
        new Thread(() -> {
            boolean port = GmwClient.isListening(GmwClient.HOST, WirelessAdb.PORT, 600);
            String persist = getProp("persist.adb.tcp.port");
            if (persist == null) persist = "";
            final String stay = persist;
            long minutes = SystemClock.elapsedRealtime() / 60000;
            final long up = minutes;
            runOnUiThread(() -> {
                if (currentPage != P_RISKY) return;
                riskyAdbdWireless.setText(port ? "on · port " + WirelessAdb.PORT : "off");
                riskyAdbdWireless.setTextColor(port ? OK : MUTED);
                riskyAdbdPort.setText(stay.isEmpty() ? "not set" : stay);
                riskyUptime.setText(up / 60 + " h " + (up % 60) + " min");
                riskyBootAdb.setText(WirelessAdb.isEnabledFromPortProp(stay) ? "returns after boot" : "stays off after boot");
            });
        }).start();
    }

    private void paintRisky() {
        if (riskyGear == null) return;
        boolean parked = drive.parked();
        riskyGear.setText(drive.describe());
        riskyGear.setTextColor(parked ? OK : WARN);
        boolean remoteOn = remoteHost != null;
        riskyRemote.setText(remoteOn ? "Remote on" : "Remote off");
        riskyRemote.setTextColor(remoteOn ? ACCENT : MUTED);
        riskyAdbdButton.setText(parked ? "Restart adbd" : "Needs gear P");
        if (!riskyHolding) riskyRebootButton.setText(parked ? "Hold 3 s to reboot" : "Needs gear P");
        String recent = recentRisky();
        if (!recent.equals(riskyRecentShown)) {
            riskyRecentShown = recent;
            riskyRecent.removeAllViews();
            if (recent.isEmpty()) riskyRecent.addView(label("Nothing yet this install.", 13, MUTED, false));
            for (String line : recent.split("\n")) {
                if (!line.isEmpty()) riskyRecent.addView(label(line, 13, TEXT, false));
            }
        }
    }

    /** Last four risky actions from the History log, newest first, without the marker text. */
    private String recentRisky() {
        StringBuilder out = new StringBuilder();
        int n = 0;
        for (String line : History.read(this).split("\n")) {
            if (!line.contains("⚑ risky") || n >= 4) continue;
            out.append(line.replace("⚑ risky: ", "").replace("⚑ risky ", "")).append("\n");
            n++;
        }
        return out.toString().trim();
    }

    private void restartAdbd() {
        if (checkRisky(AppAdmin.Action.RESTART_ADBD) != AppAdmin.Verdict.OK) return;
        String body = "Every adb connection drops: wireless adb and Custom Profiles jobs"
                + (remoteHost != null ? ", and the Remote PC session (the PC will disconnect)" : "")
                + ". adbd is back in a few seconds.";
        confirm("Restart adbd?", body, () -> requirePin(this::sendRestartAdbd, msg -> riskySay(msg, BAD)));
    }

    private AppAdmin.Verdict checkRisky(AppAdmin.Action a) {
        AppAdmin.Verdict v = AppAdmin.check(a, null, false, false, drive.parked());
        if (v != AppAdmin.Verdict.OK) riskySay("Needs gear P (now: " + drive.describe() + ")", BAD);
        return v;
    }

    private void sendRestartAdbd() {
        if (checkRisky(AppAdmin.Action.RESTART_ADBD) != AppAdmin.Verdict.OK) return;
        History.add(this, "⚑ risky: restart adbd sent");
        riskySay("Restarting adbd…", MUTED);
        new Thread(() -> {
            boolean wasOn = GmwClient.isListening(GmwClient.HOST, WirelessAdb.PORT, 600);
            long t0 = SystemClock.elapsedRealtime();
            boolean sent = false;
            String error = null;
            try {
                sent = GmwClient.send(AppAdmin.restartAdbdCommand());
            } catch (Exception e) {
                error = e.getClass().getSimpleName();
            }
            boolean back = false;
            while (sent && wasOn && !back && SystemClock.elapsedRealtime() - t0 < 12000) {
                sleep(500);
                back = GmwClient.isListening(GmwClient.HOST, WirelessAdb.PORT, 600);
            }
            final boolean fSent = sent, fWas = wasOn, fBack = back;
            final long secs = (SystemClock.elapsedRealtime() - t0) / 1000;
            final String why = error == null ? "GMW refused" : "GMW " + error;
            runOnUiThread(() -> {
                if (!fSent) {
                    riskySay("Could not send the restart: " + why, BAD);
                    History.add(this, "⚑ risky: restart adbd · not sent (" + why + ")");
                } else if (!fWas) {
                    riskySay("adbd restarted. Wireless adb was off, so there was nothing to check.", MUTED);
                    History.add(this, "⚑ risky: restart adbd · sent, adb was off");
                } else if (fBack) {
                    riskySay("adbd back on port " + WirelessAdb.PORT + " after " + secs + " s", OK);
                    History.add(this, "⚑ risky: restart adbd · back after " + secs + " s");
                } else {
                    riskySay("adbd did not come back on port " + WirelessAdb.PORT + " within 12 s", BAD);
                    History.add(this, "⚑ risky: restart adbd · not back in 12 s");
                }
                riskyOpen();
            });
        }).start();
    }

    private void confirmReboot() {
        if (checkRisky(AppAdmin.Action.REBOOT) != AppAdmin.Verdict.OK) return;
        String body = "• Screen goes dark for about 60-90 s\n• Every adb client drops (Custom Profiles, PC)\n"
                + "• A Remote session ends\n• Wireless adb comes back after boot only when stay-on is set";
        confirm("Reboot head unit?", body, () -> requirePin(this::sendReboot, msg -> riskySay(msg, BAD)));
    }

    private void sendReboot() {
        if (checkRisky(AppAdmin.Action.REBOOT) != AppAdmin.Verdict.OK) return;
        // written before the command: the car restarts and this process ends with it
        History.add(this, "⚑ risky: reboot sent");
        riskySay("Reboot sent. The screen goes dark for about a minute.", WARN);
        new Thread(() -> {
            boolean sent = false;
            String error = null;
            try {
                sent = GmwClient.send(AppAdmin.rebootCommand());
            } catch (Exception e) {
                error = e.getClass().getSimpleName();
            }
            if (!sent) {
                final String why = error == null ? "GMW refused" : "GMW " + error;
                runOnUiThread(() -> {
                    riskySay("Reboot not sent: " + why, BAD);
                    History.add(this, "⚑ risky: reboot not sent (" + why + ")");
                });
            }
        }).start();
    }

    private LinearLayout pinRow() {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout text = column();
        TextView name = label("PIN to turn ADB on", 15, TEXT, false);
        name.setSingleLine(true);
        text.addView(name);
        pinHint = label("", 13, MUTED, false);
        pinHint.setSingleLine(true);
        pinHint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(pinHint);
        line.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        pinButton = button("Change", false);
        pinButton.setOnClickListener(v -> changePin());
        line.addView(pinButton, marginLeft(8));
        pinSwitch = new SwitchView(this);
        pinSwitch.setOnClickListener(v -> onPinSwitch());
        line.addView(switchTarget(pinSwitch), withMarginLeft(dp(64), dp(48), 0f, 6));
        updatePinRow();
        return line;
    }

    private void updatePinRow() {
        boolean on = pinStore.isRequired();
        pinSwitch.setChecked(on);
        pinButton.setVisibility(on ? View.VISIBLE : View.GONE);
        pinHint.setText(on ? "On \u00b7 5 wrong tries lock 30 s" : "Off \u00b7 anyone at the screen can turn ADB on");
        pinHint.setTextColor(on ? MUTED : WARN);
    }

    private void onPinSwitch() {
        if (pinStore.isRequired()) {
            confirmAdb("Turn the PIN off?", new String[] {
                    "Without a PIN, anyone who can touch the car screen can turn wireless ADB on right away.",
                    "While ADB is on, any device on the same Wi-Fi gets full control of the head unit. "
                            + "Keep an auto-off timer and use only a Wi-Fi you trust."},
                    pinStore.isSet() ? "PIN" : null, "You enter your current PIN after you confirm.", null, "Turn PIN off", () -> {
                Runnable off = () -> {
                    pinStore.setRequired(false);
                    addHistory("Setting: no PIN before turning ADB on");
                    updatePinRow();
                    refresh();
                };
                if (!pinStore.isSet()) { off.run(); return; }
                if (lockedMessage(msg -> say(msg, BAD))) return;
                promptPin("Enter current PIN to turn it off", "", pin -> {
                    if (pinStore.verify(pin)) off.run();
                    else if (!lockedMessage(msg -> say(msg, BAD))) say("Wrong PIN", BAD);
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

    // ---- watchdog and package verifier rows -----------------------------------------------

    private LinearLayout watchdogRow() {
        watchdogHint = label("", 13, MUTED, false);
        watchdogSwitch = new SwitchView(this);
        watchdogSwitch.setOnClickListener(v -> onWatchdogClick());
        return switchRow("Re-enable if it drops", watchdogHint, watchdogSwitch, "On: PIN");
    }

    private void updateWatchdogRow() {
        boolean on = WatchdogReceiver.enabled(this);
        watchdogSwitch.setChecked(on);
        watchdogSwitch.setEnabled(!busy);
        // off is the safer state, so it reads grey, not amber
        watchdogHint.setText(on ? "On \u00b7 checked every 15 s" : "Off \u00b7 a dropped ADB stays off");
        watchdogHint.setTextColor(MUTED);
    }

    private void onWatchdogClick() {
        if (busy) return;
        if (WatchdogReceiver.enabled(this)) {
            WatchdogReceiver.setEnabled(this, false);
            addHistory("Watchdog off");
            refresh();
            return;
        }
        confirmAdb("Re-enable ADB if it drops?", new String[] {
                "If the ADB session this app turned on drops, the app turns it back on through the root helper without asking again.",
                "It stops when you turn ADB off or the auto-off timer runs. If someone or another app turns ADB off in between, "
                        + "the app turns it back on."},
                "PIN", pinTagText(), "Checked every 15 s \u00b7 only the ADB session this app turned on", "Turn on",
                () -> requirePin(() -> {
                    WatchdogReceiver.setEnabled(this, true);
                    addHistory("Watchdog on");
                    refresh();
                }));
    }

    private LinearLayout verifierRow() {
        verifierHint = label("", 13, MUTED, false);
        verifierSwitch = new SwitchView(this);
        verifierSwitch.setOnClickListener(v -> onVerifierClick());
        return switchRow("Check apps installed by ADB", verifierHint, verifierSwitch, "Off: PIN");
    }

    private void updateVerifierRow() {
        boolean on = WirelessAdb.isVerifierOn(verifierValue);
        verifierSwitch.setChecked(on);
        verifierSwitch.setEnabled(gmwUp && !busy);
        verifierHint.setText(on ? "On \u00b7 recommended" : "Off \u00b7 turn it back on when done");
        verifierHint.setTextColor(on ? MUTED : WARN);
    }

    private void onVerifierClick() {
        if (busy) return;
        final boolean wantOn = !verifierSwitch.isChecked();
        if (wantOn) { applyVerifier(true); return; }
        confirmAdb("Turn app checks off?", new String[] {
                "Apps installed over ADB are not checked, so anyone with ADB access can install harmful apps more easily.",
                "Turn it back on when done."},
                "PIN", pinTagText(), "Sets " + WirelessAdb.VERIFY_ADB_KEY + " and " + WirelessAdb.VERIFIER_KEY + " to 0",
                "Turn checks off", () -> requirePin(() -> applyVerifier(false)));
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
        this.adbListening = adbOn;
        if (gmwUp && fileNoGmw) { fileSay("", MUTED); if (fileDir != null) openDir(fileDir); }
        statAdb.setText(adbOn ? "On" : "Off");
        setStateDot(adbDot, adbOn);
        bandSub.setText(pinStore.isRequired() ? "PIN needed to turn on" : "No PIN set \u00b7 anyone at the screen can turn it on");
        bandSub.setVisibility(adbOn ? View.GONE : View.VISIBLE);
        if (adbOn) {
            adbNote.setText("\u26a0  Anyone on the same Wi-Fi can control the head unit while ADB is on. Turn it off when done.");
            adbNote.setTextColor(WARN);
            adbNote.setBackground(rounded(alpha(WARN, 0x1f), alpha(WARN, 0x40), 12));
        } else {
            adbNote.setText(gmwUp ? "\u24d8  Turn ADB on only when you need it."
                    : "\u24d8  Root helper (GMW) not found \u00b7 the app cannot switch ADB \u00b7 tap Refresh to retry");
            adbNote.setTextColor(MUTED);
            adbNote.setBackground(rounded(INSET, LINE, 12));
        }
        adbConnect.setAlpha(adbOn ? 1f : 0.55f);   // dimmed but readable while off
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
        boolean noIp = "-".equals(currentTarget);
        connectAddress.setText(noIp ? "No Wi-Fi address yet" : currentTarget);
        connectAddress.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, (noIp ? 18 : 26) * density);
        connectCommand.setText(noIp ? "Tap Refresh to look again" : "adb connect " + currentTarget);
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
        requirePinAdbOn(() -> runToggle(true));
    }

    private boolean lockedMessage(java.util.function.Consumer<String> sink) {
        long left = pinStore.lockedForMs();
        if (left <= 0) return false;
        sink.accept("Too many wrong PINs, wait " + (left / 1000 + 1) + " s");
        return true;
    }

    private void createPin(Runnable then) {
        promptPin("Set a new PIN (4-8 digits)", "", first -> {
            if (!PinStore.isValidFormat(first)) { say("PIN must be 4-8 digits", BAD); return; }
            promptPin("Confirm PIN again", "", second -> {
                if (first.equals(second) && pinStore.set(first)) {
                    say("PIN set", OK);
                    pinButton.setText("Change");
                    if (then != null) then.run();
                } else {
                    say("PINs did not match, PIN not set", BAD);
                }
            });
        });
    }

    private void changePin() {
        if (!pinStore.isSet()) { createPin(null); return; }
        if (lockedMessage(msg -> say(msg, BAD))) return;
        promptPin("Enter current PIN", "", old -> {
            if (pinStore.verify(old)) createPin(null);
            else if (!lockedMessage(msg -> say(msg, BAD))) say("Current PIN is wrong", BAD);
        });
    }

    private interface PinCallback { void onPin(String pin); }

    /** PIN entry with the app's own keypad (no system keyboard). Digits show as dots; OK needs 4-8 digits. */
    private void promptPin(String title, String hint, PinCallback callback) {
        Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        box.addView(label(title, 19, TEXT, true));
        if (!hint.isEmpty()) {
            TextView h = label(hint, 13, MUTED, false);
            h.setPadding(0, dp(4), 0, 0);
            box.addView(h);
        }
        final StringBuilder digits = new StringBuilder();
        TextView dots = label("", 30, TEXT, true);
        dots.setGravity(Gravity.CENTER);
        dots.setLetterSpacing(0.3f);
        dots.setBackground(rounded(INSET, LINE, 12));
        dots.setContentDescription("PIN");
        LinearLayout.LayoutParams dp0 = new LinearLayout.LayoutParams(-1, dp(64));
        dp0.topMargin = dp(14);
        box.addView(dots, dp0);
        TextView ok = button("OK", true);
        Runnable redraw = () -> {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < digits.length(); i++) sb.append('\u25cf');
            dots.setText(digits.length() == 0 ? "" : sb);
            boolean ready = digits.length() >= PinStore.MIN_DIGITS;
            ok.setEnabled(ready);
            ok.setAlpha(ready ? 1f : 0.4f);
        };
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "C", "0", "\u232b"};
        LinearLayout pad = column();
        for (int r = 0; r < 4; r++) {
            LinearLayout keyRow = row();
            for (int c = 0; c < 3; c++) {
                final String key = keys[r * 3 + c];
                boolean digit = key.matches("[0-9]");
                TextView k = label(key.equals("C") ? "Clear" : key, digit ? 24 : 17, digit ? TEXT : MUTED, digit);
                k.setGravity(Gravity.CENTER);
                k.setBackground(rounded(RAISED, LINE, 12));
                k.setContentDescription(key.equals("C") ? "clear" : key.equals("\u232b") ? "backspace" : key);
                k.setOnClickListener(v -> {
                    if (key.equals("C")) digits.setLength(0);
                    else if (key.equals("\u232b")) { if (digits.length() > 0) digits.setLength(digits.length() - 1); }
                    else if (digits.length() < PinStore.MAX_DIGITS) digits.append(key);
                    redraw.run();
                });
                LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(0, dp(64), 1f);
                if (c > 0) kp.leftMargin = dp(10);
                keyRow.addView(k, kp);
            }
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.topMargin = dp(10);
            pad.addView(keyRow, rp);
        }
        box.addView(pad, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout buttons = row();
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dismissAnimated(dialog));
        ok.setOnClickListener(v -> {
            String pin = digits.toString();
            dismissAnimated(dialog);
            callback.onPin(pin);
        });
        buttons.addView(cancel, new LinearLayout.LayoutParams(0, dp(56), 1f));
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(0, dp(56), 1f);
        op.leftMargin = dp(10);
        buttons.addView(ok, op);
        LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(-1, -2);
        buttonsParams.topMargin = dp(16);
        box.addView(buttons, buttonsParams);
        redraw.run();
        showDialog(dialog, box, 460);
    }

    private void showQr() {
        if ("-".equals(currentTarget)) { say("No Wi-Fi address yet, so there is no QR", WARN); return; }
        String content = "adb connect " + currentTarget;
        final Bitmap bitmap;
        try {
            bitmap = qrBitmap(content, 720);
        } catch (WriterException e) {
            say("QR failed: " + e.getMessage(), BAD);
            return;
        }
        Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        box.addView(label("Scan to copy the command", 19, TEXT, true));
        TextView sub = label("Scan with a phone, then paste the text on your PC", 13, MUTED, false);
        sub.setPadding(0, dp(4), 0, 0);
        box.addView(sub);
        ImageView image = qrImage(bitmap);
        image.setBackground(rounded(Color.WHITE, Color.WHITE, 12));
        LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(dp(330), dp(330));
        imageParams.topMargin = dp(14);
        box.addView(image, imageParams);
        TextView text = label(content, 15, TEXT, false);
        text.setTypeface(Typeface.MONOSPACE);
        text.setPadding(0, dp(12), 0, dp(12));
        box.addView(text);
        TextView close = button("Close", true);
        close.setOnClickListener(v -> dismissAnimated(dialog));
        box.addView(close, new LinearLayout.LayoutParams(dp(160), -2));
        showDialog(dialog, box, 500);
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
                    say("\u2713 Turned " + action + " at " + new SimpleDateFormat("HH:mm", Locale.US).format(new Date()) + " and checked", OK);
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
        message.setVisibility(value == null || value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void addHistory(String line) {
        History.add(this, line);
        renderHistory();
    }

    /** Recent activity: the newest history lines as written (time + text), as many whole rows as fit, 5 at most. */
    private void renderHistory() {
        if (historyList == null) return;
        String value = History.read(this);
        int nl = value.indexOf('\n');
        String key = historyFit + "|" + value.length() + "|" + (nl < 0 ? value : value.substring(0, nl));
        if (key.equals(lastLogKey)) return;
        lastLogKey = key;
        historyList.removeAllViews();
        List<String[]> rows = AdbText.recent(value, historyFit);
        if (rows.isEmpty()) {
            TextView none = label("No activity yet", 15, MUTED, false);
            none.setGravity(Gravity.CENTER_VERTICAL);
            historyList.addView(none, new LinearLayout.LayoutParams(-1, dp(36)));
            return;
        }
        for (String[] r : rows) {
            LinearLayout line = row();
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.addView(label(r[0], 14, INK3, false), new LinearLayout.LayoutParams(dp(54), -2));
            int tone = AdbText.tone(r[1]);
            TextView t = label(r[1], 15, tone == AdbText.TONE_OK ? OK : tone == AdbText.TONE_BAD ? BAD
                    : tone == AdbText.TONE_WARN ? WARN : TEXT, false);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            line.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            historyList.addView(line, new LinearLayout.LayoutParams(-1, dp(36)));
        }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }

    // ---- About page (design/ui/about/about-C-combined.html) ---------------------------

    private static final String ABOUT_GITHUB = "https://github.com/Antony-12s/ex5-dev-tool";
    private static final String ABOUT_KOFI = "https://ko-fi.com/catfishfarm";
    private View aboutPage;
    private TextView aboutVersion, aboutBuilt, aboutDebug, aboutMsg;
    private TextView aboutProduct, aboutModel, aboutHardware, aboutAndroid, aboutSlot, aboutUser, aboutGmw, aboutSelinux, aboutAdb;
    private String aboutDebugText;
    private int aboutGen;

    private void buildAboutPage(LinearLayout main) {
        main.setPadding(dp(18), dp(16), dp(18), dp(16));
        // left: identity column
        LinearLayout id = column();
        id.setGravity(Gravity.CENTER);
        id.setBackground(rounded(PANEL, LINE, 16));
        id.setPadding(dp(18), dp(16), dp(18), dp(16));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        id.addView(logo, new LinearLayout.LayoutParams(dp(96), dp(96)));
        TextView name = label("EX5 Dev Tool", 26, TEXT, true);
        id.addView(name, aboutGap(12));
        aboutVersion = label("…", 14, MUTED, false);
        aboutVersion.setTypeface(Typeface.MONOSPACE);
        id.addView(aboutVersion, aboutGap(10));
        aboutBuilt = label("", 11, MUTED, false);
        id.addView(aboutBuilt, aboutGap(8));
        try {
            ImageView qr = qrImage(qrBitmap(ABOUT_GITHUB, 330));
            qr.setPadding(dp(8), dp(8), dp(8), dp(8));
            qr.setContentDescription("QR for " + ABOUT_GITHUB);
            LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(dp(138), dp(138));
            qp.topMargin = dp(12);
            id.addView(qr, qp);
        } catch (WriterException e) {
            id.addView(label("QR failed", 12, BAD, false), aboutGap(12));
        }
        TextView url = label("github.com/Antony-12s/ex5-dev-tool", 12, MUTED, false);
        url.setTypeface(Typeface.MONOSPACE);
        id.addView(url, aboutGap(6));
        TextView kofi = button("\u2615 Support on Ko-fi", false);
        kofi.setTextColor(KOFI);
        kofi.setBackground(rounded(RAISED, alpha(KOFI, 0x88), 12));
        kofi.setOnClickListener(v -> showKofi());
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-1, -2);
        kp.topMargin = dp(12);
        id.addView(kofi, kp);
        TextView kofiUrl = label("ko-fi.com/catfishfarm", 12, MUTED, false);
        kofiUrl.setTypeface(Typeface.MONOSPACE);
        id.addView(kofiUrl, aboutGap(6));
        TextView lic = button("Licenses", false);
        lic.setOnClickListener(v -> showLicenses());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        id.addView(lic, lp);
        main.addView(id, new LinearLayout.LayoutParams(dp(330), -1));

        // right: car facts over the debug report
        LinearLayout right = column();
        main.addView(right, withMarginLeft(0, -1, 1f, 14));
        LinearLayout car = card("This car \u00b7 read-only");
        aboutProduct = aboutRow(car, "Product");
        aboutModel = aboutRow(car, "Model");
        aboutHardware = aboutRow(car, "Hardware");   // moved here from the System page (v4)
        aboutAndroid = aboutRow(car, "Android");
        aboutSlot = aboutRow(car, "Active slot");
        aboutUser = aboutRow(car, "This app runs as");
        aboutGmw = aboutRow(car, "Root (GMW)");
        aboutSelinux = aboutRow(car, "SELinux");
        aboutAdb = aboutRow(car, "Wireless ADB");
        TextView never = label("Never shown here: VIN, GPS, Wi-Fi names, IP addresses.", 11, MUTED, false);
        never.setPadding(0, dp(10), 0, 0);
        car.addView(never);
        right.addView(car, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout dbg = column();
        dbg.setBackground(rounded(PANEL, LINE, 16));
        dbg.setPadding(dp(20), dp(14), dp(20), dp(14));
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(cap("DEBUG INFO"), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView save = smallButton("Save as .txt", false);
        save.setOnClickListener(v -> saveAboutDebug());
        head.addView(save);
        TextView copy = smallButton("Copy", true);
        copy.setOnClickListener(v -> copyAboutDebug());
        head.addView(copy, marginLeft(8));
        dbg.addView(head);
        ScrollView sc = new ScrollView(this);
        sc.setBackground(rounded(INSET, LINE, 10));
        sc.setPadding(dp(12), dp(10), dp(12), dp(10));
        aboutDebug = label("Reading…", 12, MUTED, false);
        aboutDebug.setTypeface(Typeface.MONOSPACE);
        aboutDebug.setLineSpacing(0, 1.3f);
        aboutDebug.setTextIsSelectable(true);
        sc.addView(aboutDebug, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scp = new LinearLayout.LayoutParams(-1, 0, 1f);
        scp.topMargin = dp(10);
        dbg.addView(sc, scp);
        aboutMsg = label("Masked by pattern; check before you send it to anyone.", 11, MUTED, false);
        aboutMsg.setPadding(0, dp(8), 0, 0);
        dbg.addView(aboutMsg);
        LinearLayout.LayoutParams dp2 = new LinearLayout.LayoutParams(-1, 0, 1f);
        dp2.topMargin = dp(14);
        right.addView(dbg, dp2);
    }

    private LinearLayout.LayoutParams aboutGap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(topDp);
        return lp;
    }

    /** One key/value line of the car card: key 150 dp MUTED, value monospace. */
    private TextView aboutRow(LinearLayout card, String key) {
        LinearLayout r = row();
        r.setPadding(0, dp(4), 0, dp(4));
        r.addView(label(key, 14, MUTED, false), new LinearLayout.LayoutParams(dp(150), -2));
        TextView v = label("\u2026", 14, TEXT, false);
        v.setTypeface(Typeface.MONOSPACE);
        r.addView(v, new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(r);
        return v;
    }

    /** Hidden android.os.SystemProperties.get by reflection; null when empty or not allowed. Never runs su. */
    private static String sysProp(String key) {
        try {
            Object v = Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, key);
            String t = v == null ? "" : v.toString().trim();
            return t.isEmpty() ? null : t;
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    /** Text asset from the APK root (no subfolders: aapt2 on Windows breaks them); null when missing. */
    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /** "debug key" when the APK is signed with the SDK debug keystore (CN=Android Debug) or is debuggable. */
    private String signerKind() {
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) return "debug key";
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(),
                    android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            android.content.pm.Signature[] sigs = pi.signingInfo == null ? null : pi.signingInfo.getApkContentsSigners();
            if (sigs != null && sigs.length > 0) {
                java.security.cert.X509Certificate cert = (java.security.cert.X509Certificate)
                        java.security.cert.CertificateFactory.getInstance("X.509")
                                .generateCertificate(new java.io.ByteArrayInputStream(sigs[0].toByteArray()));
                if (cert.getSubjectX500Principal().getName().contains("CN=Android Debug")) return "debug key";
            }
        } catch (Exception e) {
            return "key unknown";
        }
        return "release key";
    }

    /** Reads every value once when the page opens (no timer); the socket checks run off the UI thread. */
    private void aboutOpen() {
        final int gen = ++aboutGen;
        String vName = "?";
        long vCode = 0;
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            vName = pi.versionName;
            vCode = pi.getLongVersionCode();
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        String info = readAsset("build_info.txt");
        final String commit = AboutInfo.buildValue(info, "commit");
        final String built = AboutInfo.buildValue(info, "built");
        final String versionName = vName;
        final long versionCode = vCode;
        aboutVersion.setText(versionName + " \u00b7 code " + versionCode + " \u00b7 " + commit);
        aboutBuilt.setText("Built " + built + " \u00b7 " + signerKind());
        final String user = "user " + (android.os.Process.myUid() / 100000);   // UserHandle.PER_USER_RANGE
        final long[] storage = appsStorage;
        final String history = History.read(this);
        new Thread(() -> {
            String product = Build.PRODUCT;
            if (product == null || product.isEmpty() || "unknown".equals(product)) product = sysProp("ro.build.product");
            if (product == null) product = "not available";
            String slot = sysProp("ro.boot.slot_suffix");
            String selinux = sysProp("ro.boot.selinux");
            String persist = sysProp("persist.adb.tcp.port");
            boolean gmw = GmwClient.isListening(GmwClient.HOST, GmwClient.PORT, 600);
            boolean adb = GmwClient.isListening(GmwClient.HOST, WirelessAdb.PORT, 600);
            final String fProduct = product;
            final String fSlot = slot == null ? "not available" : slot;
            final String fSelinux = selinux == null ? "not available" : selinux;
            final String android = Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ") \u00b7 " + Build.TYPE;
            final String adbText = (adb ? "on \u00b7 port " + WirelessAdb.PORT : "off")
                    + (persist == null ? "" : " \u00b7 persist " + persist);
            final String text = AboutInfo.debugText("EX5 Dev Tool", versionName, versionCode, commit, built,
                    fProduct, Build.VERSION.RELEASE + " SDK " + Build.VERSION.SDK_INT + " " + Build.TYPE, fSlot, user,
                    gmw ? "ready" : "not found", fSelinux, adbText,
                    storage == null ? null : AboutInfo.storagePercent(storage[0], storage[1]), history);
            runOnUiThread(() -> {
                if (gen != aboutGen || isDestroyed()) return;
                aboutProduct.setText(fProduct);
                aboutModel.setText(Build.MODEL);
                aboutHardware.setText(Build.HARDWARE + (SysFormat.isEx5(Build.PRODUCT) ? " \u00b7 e245" : ""));
                aboutAndroid.setText(android);
                aboutSlot.setText(fSlot);
                aboutUser.setText(user);
                aboutGmw.setText(gmw ? "\u25cf ready \u00b7 localhost:" + GmwClient.PORT : "not found");
                aboutGmw.setTextColor(gmw ? OK : MUTED);
                aboutSelinux.setText(fSelinux);
                aboutAdb.setText(adbText);
                aboutDebugText = text;
                aboutDebug.setText(text);
                aboutDebug.setTextColor(TEXT);
            });
        }).start();
    }

    private void aboutSay(String text, int color) {
        aboutMsg.setText(text);
        aboutMsg.setTextColor(color);
    }

    private void copyAboutDebug() {
        if (aboutDebugText == null) { aboutSay("Still reading, try again in a moment", WARN); return; }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("EX5 Dev Tool debug info", aboutDebugText));
        aboutSay("Copied (masked). Check it before you send it to anyone.", OK);
    }

    private void saveAboutDebug() {
        if (aboutDebugText == null) { aboutSay("Still reading, try again in a moment", WARN); return; }
        File base = getExternalFilesDir(null);
        if (base == null) { aboutSay("No storage to save to", BAD); return; }
        File dir = new File(base, "export");
        File f = new File(dir, "devtool-debug-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt");
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("mkdirs");
            Files.write(f.toPath(), aboutDebugText.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            aboutSay("Saved: " + f.getAbsolutePath(), OK);
        } catch (java.io.IOException e) {
            aboutSay("Save failed: " + e.getClass().getSimpleName(), BAD);
        }
    }

    /** QR of the Ko-fi page and a button that hands the link to the browser; the app itself sends nothing. */
    private void showKofi() {
        final Bitmap bitmap;
        try { bitmap = qrBitmap(ABOUT_KOFI, 720); } catch (WriterException e) { aboutSay("QR failed", BAD); return; }
        Dialog dialog = newDialog();
        LinearLayout box = dialogBox("Support on Ko-fi");
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(320), dp(320));
        ip.topMargin = dp(14);
        box.addView(qrImage(bitmap), ip);
        TextView url = label("ko-fi.com/catfishfarm", 16, MUTED, false);
        url.setTypeface(Typeface.MONOSPACE);
        url.setPadding(0, dp(12), 0, dp(4));
        box.addView(url);
        TextView note = label("Scan with your phone, or open it in the car's browser.", 12, MUTED, false);
        note.setPadding(0, 0, 0, dp(14));
        box.addView(note);
        LinearLayout buttons = row();
        TextView close = button("Close", false);
        close.setOnClickListener(v -> dismissAnimated(dialog));
        buttons.addView(close, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView open = button("Open in browser", true);
        open.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(ABOUT_KOFI)));
                dismissAnimated(dialog);
            } catch (android.content.ActivityNotFoundException e) {
                note.setText("No browser");
                note.setTextColor(WARN);
            }
        });
        buttons.addView(open, withMarginLeft(0, -2, 1f, 10));
        box.addView(buttons, new LinearLayout.LayoutParams(-1, -2));
        showDialog(dialog, box, 460);
    }

    /** Licenses dialog (design/ui/about/about-C-licenses.html): parts on the left, the text from assets on the right. */
    private void showLicenses() {
        final String[] titles = {"tailcat v0.8.0", "ZXing core 3.5.3", "EX5 Dev Tool", "Thanks"};
        final String[] subs = {"BSD-3-Clause \u00b7 Remote tunnel", "Apache-2.0 \u00b7 QR codes", "GPL-3.0 \u00b7 this app",
                "Ideas, no code copied"};
        final String[][] files = {{"license-tailcat-BSD-3-Clause.txt"},
                {"license-zxing-Apache-2.0.txt", "license-zxing-NOTICE.txt"}, {"license-ex5-dev-tool-GPL-3.0.txt"}, {}};
        Dialog dialog = newDialog();
        LinearLayout box = dialogBox("Licenses");
        box.addView(label("Open-source parts inside this app", 12, MUTED, false));
        LinearLayout cols = row();
        LinearLayout list = column();
        cols.addView(list, new LinearLayout.LayoutParams(dp(280), -2));
        ScrollView sc = new ScrollView(this);
        sc.setBackground(rounded(INSET, LINE, 10));
        sc.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView body = label("", 12, TEXT, false);
        body.setTypeface(Typeface.MONOSPACE);
        body.setLineSpacing(0, 1.3f);
        body.setTextIsSelectable(true);
        sc.addView(body, new FrameLayout.LayoutParams(-1, -2));
        cols.addView(sc, withMarginLeft(0, dp(330), 1f, 14));
        final LinearLayout[] items = new LinearLayout[titles.length];
        for (int i = 0; i < titles.length; i++) {
            final int k = i;
            LinearLayout it = column();
            it.setPadding(dp(14), dp(10), dp(14), dp(10));
            it.addView(label(titles[i], 14, TEXT, false));
            TextView sub = label(subs[i], 12, MUTED, false);
            sub.setTypeface(Typeface.MONOSPACE);
            it.addView(sub);
            items[i] = it;
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) ip.topMargin = dp(6);
            list.addView(it, ip);
            it.setOnClickListener(v -> {
                for (int j = 0; j < items.length; j++) {
                    items[j].setBackground(j == k ? rounded(RAISED, alpha(ACCENT, 0x66), 10) : rounded(RAISED, LINE, 10));
                }
                StringBuilder t = new StringBuilder();
                if (files[k].length == 0) t.append("Ideas from Geely Custom Profiles and EVCC; no code was copied.");
                for (String f : files[k]) {
                    String txt = readAsset(f);
                    if (t.length() > 0) t.append("\n\n");
                    t.append(txt == null ? "(" + f + " is missing from this APK)" : txt.trim());
                }
                body.setText(t);
                sc.scrollTo(0, 0);
            });
        }
        items[0].performClick();
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = dp(14);
        box.addView(cols, cp);
        TextView hint = label("The full texts ship inside the APK (assets) and are read from there.", 11, MUTED, false);
        hint.setPadding(0, dp(10), 0, dp(10));
        box.addView(hint);
        TextView close = button("Close", true);
        close.setOnClickListener(v -> dismissAnimated(dialog));
        box.addView(close, new LinearLayout.LayoutParams(-1, -2));
        showDialog(dialog, box, 860);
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

    private TextView button(String value, boolean primary) {
        TextView t = label(value, 14, primary ? ON_ACCENT : TEXT, primary);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setPadding(dp(18), dp(8), dp(18), dp(8));
        t.setBackground(primary ? rounded(ACCENT, ACCENT, 12) : rounded(RAISED, LINE, 12));
        return t;
    }

    private TextView navItem(String value, boolean active, String tag) {
        TextView t = label(value + (tag == null ? "" : "  ·  " + tag), 15, active ? TEXT : tag == null ? MUTED : INK3, false);
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setMinHeight(dp(48));   // 10 items x 48 dp plus 3 group captions fit the car's 668 dp window
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setSingleLine(true);
        if (active) t.setBackground(selBg(10));
        return t;
    }

    // ---- v4 shared controls (Apps, Tasks, rail) -------------------------------------------

    /** Selected row or rail item (v4): raised fill with a 3 dp accent bar on the left edge. */
    private android.graphics.drawable.Drawable selBg(int radiusDp) {
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(RAISED);
        fill.setCornerRadius(dp(radiusDp));
        GradientDrawable bar = new GradientDrawable();
        bar.setColor(ACCENT);
        float r = dp(radiusDp);
        bar.setCornerRadii(new float[] {r, r, 0, 0, 0, 0, r, r});
        android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[] {fill, bar});
        ld.setLayerGravity(1, Gravity.START | Gravity.FILL_VERTICAL);
        ld.setLayerWidth(1, dp(3));
        return ld;
    }

    /** v4 segmented selector (same look as the ADB timer): inset track, the picked item raised, 48 dp items. */
    private LinearLayout segControl(String[] names, TextView[] out, java.util.function.IntConsumer onPick) {
        LinearLayout seg = row();
        seg.setBackground(rounded(INSET, LINE, 12));
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (int i = 0; i < names.length; i++) {
            final int which = i;
            TextView t = label(names[i], 14, MUTED, false);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setPadding(dp(14), 0, dp(14), 0);
            t.setOnClickListener(v -> onPick.accept(which));
            out[i] = t;
            seg.addView(t, new LinearLayout.LayoutParams(-2, dp(48)));
        }
        return seg;
    }

    private void styleSeg(TextView[] items, int on) {
        for (int i = 0; i < items.length; i++) {
            items[i].setBackground(i == on ? rounded(RAISED, RAISED_LINE, 9) : null);
            items[i].setTextColor(i == on ? TEXT : MUTED);
        }
    }

    private static final int BTN_PLAIN = 0, BTN_DANGER = 1, BTN_HARD = 2, BTN_USB = 3, BTN_PRIMARY = 4;

    /**
     * v4 button with an optional safety tag inside it ("P · PIN", BRIEF rule 7). Danger = red text and edge (Clean
     * uninstall: full red edge), USB = the USB green, primary = blue fill. stretch = label left, tag at the right end.
     */
    private LinearLayout tagButton(String text, String need, int style, boolean stretch) {
        LinearLayout b = row();
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setMinimumHeight(dp(48));
        b.setPadding(dp(18), 0, dp(need == null ? 18 : 12), 0);
        boolean danger = style == BTN_DANGER || style == BTN_HARD;
        int fg = danger ? BAD : style == BTN_USB ? USB_OK : style == BTN_PRIMARY ? ON_ACCENT : TEXT;
        int edge = style == BTN_HARD ? BAD : danger ? alpha(BAD, 0x77) : style == BTN_USB ? alpha(USB_OK, 0x77)
                : style == BTN_PRIMARY ? ACCENT : RAISED_LINE;
        b.setBackground(rounded(style == BTN_PRIMARY ? ACCENT : RAISED, edge, 12));
        TextView t = label(text, 15, fg, style == BTN_PRIMARY);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.addView(t, stretch ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-2, -2));
        if (need != null) b.addView(needTag(need), marginLeft(10));
        b.setClickable(true);
        return b;
    }

    /** Small chip for exceptions on a row (USB, Disabled) or the user of a one-user app. */
    private TextView chip(String value, int fg, int bg) {
        TextView t = label(value, 12, fg, false);
        t.setSingleLine(true);
        t.setPadding(dp(7), dp(2), dp(7), dp(3));
        t.setBackground(rounded(bg, bg, 6));
        return t;
    }

    /** Dims a control and turns its taps off (or back on). */
    private void setUsable(View v, boolean on) {
        v.setEnabled(on);
        v.setAlpha(on ? 1f : 0.4f);
    }

    /** "▸ Details · …" fold row: 48 dp tall, the arrow turns while open. */
    private TextView foldToggle(String text, boolean open, Runnable onTap) {
        TextView t = ghostButton((open ? "\u25be " : "\u25b8 ") + text);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(0, 0, dp(12), 0);
        t.setOnClickListener(v -> onTap.run());
        return t;
    }

    /** Wrap-width child with a top margin (segmented controls and fold rows inside a column). */
    private LinearLayout.LayoutParams wrapTop(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(topDp);
        return lp;
    }

    /**
     * v4 confirm for the Apps and Tasks pages (design/ui/v4/apps-dlg-clear.html): the question as title, package and
     * user in mono, an optional block (move From / To), what happens in plain words, an optional red warning, the
     * "needs" lines (Car in P, Your PIN), then Cancel + the named action. hold = the action fires after a 3 s press.
     * The gates that run after it stay the caller's (PIN, then the rules and the gear checked again).
     */
    private void confirmNeeds(String title, String who, View extra, String body, String warn, boolean gear, boolean pin,
                              String action, int style, boolean hold, Runnable onYes) {
        final Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(22), dp(24), dp(22));
        TextView head = label(title, 20, TEXT, true);
        head.setLineSpacing(0, 1.1f);
        box.addView(head);
        if (who != null) {
            TextView w = label(who, 13, MUTED, false);
            w.setTypeface(Typeface.MONOSPACE);
            box.addView(w, topMargin(8));
        }
        if (extra != null) box.addView(extra, topMargin(16));
        if (body != null) {
            TextView b = label(body, 15, TEXT, false);
            b.setLineSpacing(0, 1.25f);
            box.addView(b, topMargin(14));
        }
        if (warn != null) {
            TextView w = label(warn, 15, BAD, false);
            w.setLineSpacing(0, 1.25f);
            box.addView(w, topMargin(10));
        }
        if (gear || pin) {
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, 1);
            dl.topMargin = dp(16);
            box.addView(divider(), dl);
            if (gear) box.addView(needLine("\u2713", OK, "Car in P", "checked again after the PIN"), topMargin(10));
            if (pin) box.addView(needLine("\u2022", INK3, "Your PIN", pinNeedText()), topMargin(gear ? 2 : 10));
        }
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dismissAnimated(dialog));
        buttons.addView(cancel);
        String tag = hold ? (pin ? "Hold 3 s \u00b7 PIN next" : "Hold 3 s") : pin ? "PIN next" : null;
        final LinearLayout yes = tagButton(action, tag, style, false);
        buttons.addView(yes, marginLeft(10));
        if (hold) {
            final TextView lbl = (TextView) yes.getChildAt(0);
            final Runnable fire = () -> { dismissAnimated(dialog); onYes.run(); };
            yes.setOnTouchListener((v, ev) -> {
                switch (ev.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        lbl.setText("Keep holding\u2026");
                        ticker.postDelayed(fire, REBOOT_HOLD_MS);
                        return true;
                    case android.view.MotionEvent.ACTION_UP:
                    case android.view.MotionEvent.ACTION_CANCEL:
                        ticker.removeCallbacks(fire);
                        lbl.setText(action);
                        return true;
                    default:
                        return false;
                }
            });
            dialog.setOnDismissListener(x -> ticker.removeCallbacks(fire));   // Back while holding: nothing fires later
        } else {
            yes.setOnClickListener(v -> { dismissAnimated(dialog); onYes.run(); });
        }
        box.addView(buttons, topMargin(20));
        boolean danger = style == BTN_DANGER || style == BTN_HARD;
        dialog.getWindow().setBackgroundDrawable(rounded(PANEL, danger ? alpha(BAD, 0x88) : RAISED_LINE, 18));
        dialog.setContentView(box, new ViewGroup.LayoutParams(dp(560), -2));
        showAnimated(dialog);
    }

    /** One line of a confirm's "needs" block: mark, what, and a muted note ("✓ Car in P  checked again after the PIN"). */
    private LinearLayout needLine(String mark, int markColor, String what, String note) {
        LinearLayout l = row();
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setMinimumHeight(dp(28));
        l.addView(label(mark, 15, markColor, true), new LinearLayout.LayoutParams(dp(26), -2));
        l.addView(label(what, 15, TEXT, false));
        l.addView(label(note, 13, MUTED, false), withMarginLeft(0, -2, 1f, 10));
        return l;
    }

    /** What the PIN step after a confirm will be, in the words of {@link #requirePin(Runnable)}. */
    private String pinNeedText() {
        switch (pinStore.gate()) {
            case CREATE_PIN: return "you set one on the next step";
            case WARN_ONLY: return "none set: a warning shows instead";
            default: return "asked on the next step";
        }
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
            off = half("Off");
            on = half("On");
            addView(off, new LinearLayout.LayoutParams(0, -1, 1f));
            addView(on, new LinearLayout.LayoutParams(0, -1, 1f));
            restyle();
        }

        private TextView half(String text) {
            TextView t = label(text, 20, MUTED, true);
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
            off.setBackground(checked ? null : rounded(RAISED, RAISED_LINE, 15));
            off.setTextColor(checked ? INK3 : TEXT);
            on.setBackground(checked ? rounded(ACCENT, ACCENT, 15) : null);
            on.setTextColor(checked ? ON_ACCENT : INK3);
            setAlpha(busy || !isEnabled() ? 0.45f : 1f);
            setContentDescription("ADB " + (checked ? "ON" : "OFF") + (busy ? " (working)" : !isEnabled() ? " (GMW not ready)" : ""));
        }
    }

    /** Thin progress track for the auto-off countdown. */
    final class BarView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float fraction;
        int fill = ACCENT;

        BarView(Context context) { super(context); }

        void setFraction(float value) {
            float f = Math.max(0f, Math.min(1f, value));
            if (f != fraction) { fraction = f; invalidate(); }
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            paint.setColor(RAISED);
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, h / 2, h / 2, paint);
            if (fraction > 0) {
                paint.setColor(fill);
                rect.set(0, 0, w * fraction, h);
                canvas.drawRoundRect(rect, h / 2, h / 2, paint);
            }
        }
    }

    /** 60 s area graph like Windows Task Manager: series a = light grey line + fill, b = dashed muted line; NaN = gap. */
    /** Every System graph, redrawn together by one clock (see {@link #drawGraphFrame()}). */
    private final List<GraphView> graphs = new ArrayList<>();
    private final Handler graphClock = new Handler(Looper.getMainLooper());
    private final Runnable graphFrame = this::drawGraphFrame;

    /** Restart the System graph clock; it stops itself when the page is hidden or the activity paused. */
    private void startGraphFrames() {
        graphClock.removeCallbacks(graphFrame);
        graphClock.post(graphFrame);
    }

    /**
     * One clock for all graphs at ~30 fps. Each graph used to post its own 33 ms redraw, so ten timers drifted out of
     * phase and the page ran near 60 fps (522 frames in 5 s on the car, app at ~33 % CPU).
     */
    private void drawGraphFrame() {
        if (!(animsOn() && resumed && currentPage == P_SYS)) return;
        for (GraphView g : graphs) g.invalidate();
        graphClock.postDelayed(graphFrame, 33);
    }

    final class GraphView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final android.graphics.Path linePath = new android.graphics.Path();
        private final android.graphics.Path areaPath = new android.graphics.Path();
        private float[] a, b;
        private float max = 100f;
        private long sampleMs;   // uptime of the last set(): the line glides one step left over the next second
        private float glide = 1f;
        private final android.graphics.DashPathEffect dash = new android.graphics.DashPathEffect(new float[] {dp(4), dp(3)}, 0);

        GraphView(Context context) { super(context); graphs.add(this); }

        void set(float[] a, float[] b, float max) {
            this.a = a;
            this.b = b;
            this.max = max > 0 ? max : 1f;
            sampleMs = SystemClock.uptimeMillis();
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = dp(6);
            boolean live = animsOn() && resumed && currentPage == P_SYS;
            glide = live ? Motion.glideFraction(SystemClock.uptimeMillis(), sampleMs, 1000) : 1f;
            canvas.save();
            canvas.clipRect(0, 0, w, h);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(INSET);
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, r, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1);
            paint.setColor(LINE);
            for (int i = 1; i < 4; i++) canvas.drawLine(w * i / 4f, 0, w * i / 4f, h, paint);
            canvas.drawLine(0, h / 2f, w, h / 2f, paint);
            paint.setPathEffect(dash);
            series(canvas, b, MUTED, false, w, h);
            paint.setPathEffect(null);
            series(canvas, a, TEXT, true, w, h);
            canvas.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1);
            paint.setColor(LINE);
            rect.set(0.5f, 0.5f, w - 0.5f, h - 0.5f);
            canvas.drawRoundRect(rect, r, r, paint);
        }

        private void series(Canvas canvas, float[] s, int color, boolean fill, float w, float h) {
            if (s == null || s.length < 3) return;
            // newest sample enters from one step past the right edge (glide 0) and reaches it at glide 1
            float step = w / (s.length - 2), off = -glide * step;
            int i = 0;
            while (i < s.length) {
                while (i < s.length && Float.isNaN(s[i])) i++;
                if (i >= s.length) break;
                int first = i;
                linePath.rewind();
                linePath.moveTo(off + i * step, yOf(s[i], h));
                for (i++; i < s.length && !Float.isNaN(s[i]); i++) linePath.lineTo(off + i * step, yOf(s[i], h));
                int last = i - 1;
                if (fill && last > first) {
                    areaPath.set(linePath);
                    areaPath.lineTo(off + last * step, h);
                    areaPath.lineTo(off + first * step, h);
                    areaPath.close();
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor((color & 0x00ffffff) | 0x33000000);
                    canvas.drawPath(areaPath, paint);
                }
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.6f * density);
                paint.setColor(color);
                if (last == first) canvas.drawPoint(off + first * step, yOf(s[first], h), paint);
                else canvas.drawPath(linePath, paint);
            }
        }

        private float yOf(float v, float h) { return h - 1 - Math.max(0f, Math.min(1f, v / max)) * (h - 2); }
    }

    /** Ring countdown: dim track plus an accent arc that shrinks with the remaining code life. */
    final class RingView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private long remaining;   // code countdown ms, or the arc's time left / lockout left
        private long total;       // the arc's full length in ms; 0 = full ring
        private int arcColor;     // 0 = the code countdown (orange sweep)
        private long setAtMs;

        RingView(Context context) {
            super(context);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(12));
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        /** Code countdown in orange, sweeping down over the 45 s code. 0 = empty track. */
        void setCode(long ms) {
            setAtMs = SystemClock.uptimeMillis();
            if (arcColor != 0 || ms != remaining) { arcColor = 0; remaining = ms; invalidate(); }
        }

        /** A coloured arc: session time left (green) or lockout left (red). total 0 = full ring. */
        void setArc(long left, long totalMs, int color) {
            if (left == remaining && totalMs == total && color == arcColor) return;
            remaining = left;
            total = totalMs;
            arcColor = color;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float pad = dp(12) / 2f + 1;
            rect.set(pad, pad, getWidth() - pad, getHeight() - pad);
            paint.setColor(LINE);
            canvas.drawOval(rect, paint);
            if (arcColor != 0) {
                float fraction = total <= 0 ? 1f : Math.max(0f, Math.min(1f, (float) remaining / total));
                paint.setColor(arcColor);
                if (fraction >= 1f) canvas.drawOval(rect, paint);
                else if (fraction > 0f) canvas.drawArc(rect, -90, 360f * fraction, false, paint);
                return;
            }
            // continuous sweep: count down between the 1 s ticks, one frame at a time, only while the page is on
            boolean live = animsOn() && resumed && currentPage == P_REMOTE && remoteHost != null && remaining > 0;
            long elapsed = Math.min(1000, Math.max(0, SystemClock.uptimeMillis() - setAtMs));
            long shown = live ? Math.max(0, remaining - elapsed) : remaining;
            if (live && shown > 0 && elapsed < 1000) postInvalidateDelayed(33);
            float sweep = RemoteCode.sweepDegrees(shown);
            if (sweep > 0) {
                paint.setColor(ACCENT);
                canvas.drawArc(rect, -90, sweep, false, paint);
            }
        }
    }

    /** iOS-style switch drawn by hand, same look as the mockup. */
    static final class SwitchView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private boolean checked, bound;
        private float frac;            // 0 = off, 1 = on; animated between the two
        private ValueAnimator anim;
        SwitchView(Context context) { super(context); }

        /** Thumb and track colour move over 150 ms; the first bind, a hidden switch or "Remove animations" snap. */
        void setChecked(boolean value) {
            checked = value;
            float target = value ? 1f : 0f;
            if (anim != null) anim.cancel();
            anim = null;
            if (!bound || frac == target || !isShown() || !ValueAnimator.areAnimatorsEnabled()) {
                bound = true;
                frac = target;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(frac, target);
            anim.setDuration(150);
            anim.setInterpolator(EASE);
            anim.addUpdateListener(a -> { frac = (float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }
        boolean isChecked() { return checked; }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            snap();
        }

        @Override public void onVisibilityAggregated(boolean isVisible) {
            super.onVisibilityAggregated(isVisible);
            if (!isVisible) snap();   // page hidden: nothing keeps running
        }

        private void snap() {
            if (anim != null) { anim.cancel(); anim = null; frac = checked ? 1f : 0f; invalidate(); }
        }

        @Override public void setEnabled(boolean enabled) { super.setEnabled(enabled); setAlpha(enabled ? 1f : 0.45f); }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            paint.setColor(Motion.blend(LINE, ACCENT, frac));
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, h / 2, h / 2, paint);
            paint.setColor(Motion.blend(MUTED, ON_ACCENT, frac));
            float r = h / 2 - h * 0.1f;
            float cx = h / 2 + (w - h) * frac;
            canvas.drawCircle(cx, h / 2, r, paint);
        }
    }
}
