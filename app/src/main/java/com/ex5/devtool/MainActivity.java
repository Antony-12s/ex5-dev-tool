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
    private static final int BG = Color.parseColor("#0B121C");
    private static final int PANEL = Color.parseColor("#15202F");
    private static final int LINE = Color.parseColor("#29394B");
    private static final int TEXT = Color.parseColor("#F1F6FD");
    private static final int MUTED = Color.parseColor("#B6C6D8");
    private static final int OK = Color.parseColor("#65D9B1");
    private static final int BAD = Color.parseColor("#FF8589");
    private static final int WARN = Color.parseColor("#FFC673");
    private static final int ACCENT = Color.parseColor("#83C7FF");
    private static final int RAISED_LINE = Color.parseColor("#40556C");
    private static final int ON_ACCENT = Color.parseColor("#0B121C");   // dark ink for bright controls
    /** Rail pages, top to bottom. */
    private static final int P_ADB = 0, P_SYS = 1, P_TASKS = 2, P_SIGNALS = 3, P_FILES = 4, P_LOG = 5, P_REMOTE = 6, P_APPS = 7, P_RISKY = 8, P_ABOUT = 9;
    private static final int INSET = Color.parseColor("#0D1724");
    private static final int RAISED = Color.parseColor("#223449");
    private static final int INK3 = Color.parseColor("#94A9C0");
    private static final int INK4 = Color.parseColor("#647B95");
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
            keepAwakeTick();
            // every 5 s re-read ADB state: a watchdog revive or a drop elsewhere must show up without a tap
            if (++tickCount % 5 == 0 && !busy) refresh(false);   // background re-read: no loader
            if (tickCount % 10 == 0 && gmwUp) new Thread(() -> MonitorRunner.sample(MainActivity.this)).start();
            if (currentPage == P_SYS) tickSystem();
            if (currentPage == P_TASKS) tickTasks();
            if (currentPage == P_SIGNALS) updateSignalPage();
            if (currentPage == P_LOG) tickLog();
            if (currentPage == P_RISKY) paintRisky();
            if (currentPage == P_APPS) paintAppsHead();   // gear words in the header follow the cached VHAL state
            checkShareIdle();
            if (currentPage == P_FILES && fileNote != null) paintFilesHead();   // a result note runs out
            if (currentPage == P_REMOTE || remoteHost != null) paintRemote();
            ticker.postDelayed(this, 1000);
        }
    };
    private volatile VhalStream vhal;
    private volatile boolean vhalConnected;
    private volatile boolean vhalOpen, vhalSubscribed;   // stream progress points (Signals cursor)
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
        KeepAwakeRunner.ensureArmed(this);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        startGraphFrames();
        resumePageLoaders();
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;   // graph glide and ring sweep stop drawing frames; short animations jump to their end
        pausePageLoaders();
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
        startVhal();
        if (apvpMode && apvpConfig != null) startApvp();
        if (adaptMode && currentPage == P_SIGNALS) startAdapt();
        ticker.post(tick);
    }

    /**
     * Opens the VHAL :40004 stream (onStart, or Retry on the Signals page). Events from a stream that was replaced are
     * ignored, so an old thread's late "lost" cannot overwrite the new stream's state.
     */
    private void startVhal() {
        final VhalStream[] self = new VhalStream[1];
        self[0] = new VhalStream(VhalStream.HOST, VhalStream.PORT, new VhalStream.Listener() {
            @Override public void onValue(VhalCodec.Value value) {
                if (self[0] != vhal) return;
                signals.update(value, System.currentTimeMillis());
                drive.onValue(value);
            }
            @Override public void onConnected(boolean connected) {
                if (self[0] != vhal) return;
                if (connected != vhalConnected) History.add(MainActivity.this, connected ? "VHAL :40004 connected" : "VHAL :40004 lost / not found");
                vhalConnected = connected;
                drive.onConnected(connected);
                if (!connected) { vhalOpen = false; vhalSubscribed = false; }
                signalProgressChanged();
            }
        });
        self[0].setProgress(new VhalStream.Progress() {
            @Override public void onOpen() { if (self[0] == vhal) { vhalOpen = true; signalProgressChanged(); } }
            @Override public void onSubscribed() { if (self[0] == vhal) { vhalSubscribed = true; signalProgressChanged(); } }
        });
        vhal = self[0];
        vhal.start();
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
        drive.onConnected(false);   // the stopped stream's own "lost" may come after a new stream replaced it
        vhalOpen = vhalSubscribed = false;
        if (apvp != null) { apvp.stop(); apvp = null; }
        apvpConnected = false;
        apvpOpen = apvpSubscribed = false;
        stopAdapt();
    }

    // ---- UI ----------------------------------------------------------------------------

    private View buildScreen() {
        LinearLayout screen = row();
        screen.setBackground(wash(0xff13263a, BG, 0));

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
        LinearLayout filesMain = column();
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
        LinearLayout aboutMain = column();
        pages.addView(aboutMain, new FrameLayout.LayoutParams(-1, -1));
        aboutMain.setVisibility(View.GONE);
        aboutPage = aboutMain;
        buildAboutPage(aboutMain);

        // driver side (right-hand drive): the rail sits on the right, grouped as in design/ui/v4/_rail.html.
        // Height at the car's 668 dp window: 26 padding + 36 brand + 3 captions (~64) + 10 x 48 items + 8 gap + footer.
        LinearLayout rail = column();
        rail.setBackground(wash(0xff1a2c40, 0xff101b29, 0));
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
        int[] icons = {R.drawable.nav_adb, R.drawable.nav_sys, R.drawable.nav_tasks,
                R.drawable.nav_signals, R.drawable.nav_files, R.drawable.nav_log, R.drawable.nav_remote,
                R.drawable.nav_apps, R.drawable.nav_risky, R.drawable.nav_about};
        int[] railOrder = {P_ADB, P_REMOTE, P_SYS, P_TASKS, P_SIGNALS, P_LOG, P_APPS, P_FILES, P_RISKY, P_ABOUT};
        for (int i : railOrder) {
            if (i == P_ADB) rail.addView(railCaption("Connect"), railCaptionLp(2));
            else if (i == P_SYS) rail.addView(railCaption("Look"), railCaptionLp(8));
            else if (i == P_APPS) rail.addView(railCaption("Manage"), railCaptionLp(8));
            else if (i == P_ABOUT) rail.addView(new View(this), new LinearLayout.LayoutParams(1, dp(8)));
            final int page = i;
            android.graphics.drawable.Drawable icon = getDrawable(icons[i]).mutate();
            icon.setBounds(0, 0, dp(21), dp(21));
            navs[i].setCompoundDrawablePadding(dp(12));
            navs[i].setCompoundDrawables(icon, null, null, null);
            styleNav(navs[i], i == P_ADB);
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
        TextView heading = label(title, 27, TEXT, true);
        heading.setLetterSpacing(-0.018f);
        h.addView(heading);
        View separator = new View(this);
        separator.setBackground(rounded(RAISED_LINE, RAISED_LINE, 1));
        h.addView(separator, withMarginLeft(dp(2), dp(18), 0f, 16));
        status.setSingleLine(true);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        h.addView(status, withMarginLeft(0, -2, 1f, 16));
        return h;
    }

    /** Main card: the switch, the auto-off timer, the connect info and one risk note. */
    private View buildAdbMain() {
        LinearLayout c = column();
        c.setBackground(surface());
        c.setPadding(dp(22), dp(16), dp(22), dp(18));
        adbLine = new LoadLine(this, LINE, ACCENT, dp(3));
        adbLine.setVisibility(View.GONE);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, dp(3));
        al.topMargin = -dp(10);   // sits in the card's top padding: nothing below moves when it shows
        al.bottomMargin = dp(7);
        c.addView(adbLine, al);
        adbSlow = slowNote("Refresh is taking long \u00b7 values may be old", false, this::refresh);
        adbSlow.setVisibility(View.GONE);
        LinearLayout.LayoutParams asl = new LinearLayout.LayoutParams(-1, -2);
        asl.bottomMargin = dp(8);
        c.addView(adbSlow, asl);
        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout state = column();
        state.addView(cap("WIRELESS ADB"));
        LinearLayout big = row();
        big.setGravity(Gravity.CENTER_VERTICAL);
        big.setMinimumHeight(dp(54));   // the 40 sp state word: the placeholder chip keeps the same row height
        adbDot = new View(this);
        big.addView(adbDot, new LinearLayout.LayoutParams(dp(18), dp(18)));
        statAdb = label("\u2026", 40, TEXT, true);
        big.addView(statAdb, marginLeft(12));
        adbStateChip = valueChip(96, 40);   // until the first status read
        adbStateChip.setVisibility(View.GONE);
        big.addView(adbStateChip, withMarginLeft(dp(96), dp(40), 0f, 12));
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
        c.addView(timer, topMargin(10));   // 16 -> 10 dp with the keep-awake block: the card still fits 668 dp
        countdownBar = new BarView(this);
        countdownBar.fill = OK;
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, dp(8));
        bl.topMargin = dp(10);
        c.addView(countdownBar, bl);
        c.addView(keepAwakeBlock(), topMargin(10));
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
        adbAddrChip = valueChip(240, 30);   // until the first status read
        adbAddrChip.setVisibility(View.GONE);
        LinearLayout.LayoutParams acl = new LinearLayout.LayoutParams(dp(240), dp(30));
        acl.topMargin = dp(6);
        t.addView(adbAddrChip, acl);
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
        c.addView(adbNote, topMargin(8));
        return c;
    }

    // ---- Keep car awake (design/ui/v4/adb-keepawake.html): switch, 7 durations, one status line ----------------

    private SwitchView keepSwitch;
    private TextView keepStatus;
    private TextView[] keepSegs;

    /** Block inside the Wireless ADB card: title + status, tag "On: P", switch; the duration choice under it. */
    private View keepAwakeBlock() {
        LinearLayout b = column();
        b.setBackground(rounded(BG, LINE, 12));
        b.setPadding(dp(16), dp(6), dp(8), dp(6));
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setMinimumHeight(dp(48));
        LinearLayout text = column();
        TextView name = label("Keep car awake", 16, TEXT, true);
        name.setSingleLine(true);
        text.addView(name);
        keepStatus = label("Off", 13, MUTED, false);
        keepStatus.setSingleLine(true);
        keepStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(keepStatus);
        head.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(needTag("On: P"), marginLeft(8));
        keepSwitch = new SwitchView(this);
        keepSwitch.setContentDescription("Keep car awake");
        keepSwitch.setOnClickListener(v -> onKeepAwakeClick());
        head.addView(switchTarget(keepSwitch), withMarginLeft(dp(64), dp(48), 0f, 6));
        b.addView(head);
        LinearLayout seg = row();
        seg.setBackground(rounded(INSET, LINE, 10));
        seg.setPadding(dp(3), 0, dp(3), 0);
        KeepAwake.Duration[] all = KeepAwake.Duration.values();
        keepSegs = new TextView[all.length];
        for (int i = 0; i < all.length; i++) {
            final KeepAwake.Duration d = all[i];
            TextView t = label(d.label, 14, MUTED, false);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setOnClickListener(v -> onKeepDuration(d));
            keepSegs[i] = t;
            seg.addView(t, new LinearLayout.LayoutParams(0, dp(48), 1f));
        }
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, dp(48));
        sl.topMargin = dp(2);
        sl.rightMargin = dp(8);
        b.addView(seg, sl);
        updateKeepAwake();
        return b;
    }

    /** Switch, durations and the status line from the saved state (cheap: prefs only, runs every tick). */
    private void updateKeepAwake() {
        if (keepSwitch == null) return;
        boolean enabled = KeepAwakeRunner.enabled(this), active = KeepAwakeRunner.active(this);
        boolean working = KeepAwakeRunner.working();
        keepSwitch.setChecked(enabled);
        keepSwitch.setEnabled(!working);
        KeepAwake.Duration d = KeepAwakeRunner.duration(this);
        for (int i = 0; i < keepSegs.length; i++) {
            boolean on = KeepAwake.Duration.values()[i] == d;
            Object tag = keepSegs[i].getTag();
            if (tag instanceof Boolean && (Boolean) tag == on) continue;
            keepSegs[i].setTag(on);
            keepSegs[i].setBackground(on ? new android.graphics.drawable.InsetDrawable(rounded(0xff254869, 0xff396286, 12), 0, dp(4), 0, dp(4)) : null);
            keepSegs[i].setTextColor(on ? TEXT : MUTED);
        }
        long at = d.topsUp() ? KeepAwakeRunner.nextTopUp(this)
                : KeepAwake.endsAt(KeepAwakeRunner.writtenAt(this), KeepAwakeRunner.lastWritten(this));
        String hhmm = at > 0 ? new SimpleDateFormat("HH:mm", Locale.US).format(new Date(at)) : "\u2014";
        String text = working ? "Talking to the car\u2026"
                : KeepAwake.status(enabled, active, adbListening, d, hhmm, KeepAwakeRunner.stopped(this));
        if (!text.contentEquals(keepStatus.getText())) keepStatus.setText(text);
        keepStatus.setTextColor(active && !working ? OK : MUTED);
    }

    /** Turning on needs gear P (no PIN) and shows the explainer once; turning off never needs P. */
    private void onKeepAwakeClick() {
        if (KeepAwakeRunner.working()) return;
        if (KeepAwakeRunner.enabled(this)) {
            KeepAwakeRunner.setEnabled(this, false);
            addHistory("Keep car awake turned off");
            runKeepAwake(() -> KeepAwakeRunner.stop(this, KeepAwake.Stop.SWITCH_OFF));
            return;
        }
        if (!drive.parked()) { say("Keep car awake needs gear P to turn on", MUTED); return; }
        if (KeepAwakeRunner.introSeen(this)) turnOnKeepAwake();
        else keepAwakeDialog();
    }

    private void turnOnKeepAwake() {
        if (!drive.parked()) { say("Keep car awake needs gear P to turn on", MUTED); return; }
        KeepAwakeRunner.setIntroSeen(this);
        KeepAwakeRunner.setEnabled(this, true);
        addHistory("Keep car awake turned on \u00b7 " + KeepAwakeRunner.duration(this).label);
        if (adbListening) startKeepAwake();
        else updateKeepAwake();   // starts with the next ADB on
    }

    private void startKeepAwake() {
        final Float battery = drive.batteryPercent();
        runKeepAwake(() -> KeepAwakeRunner.start(this, battery));
    }

    /** A new duration is saved at once; while running it is written now, which needs gear P like turning on. */
    private void onKeepDuration(KeepAwake.Duration d) {
        if (KeepAwakeRunner.working() || d == KeepAwakeRunner.duration(this)) return;
        if (KeepAwakeRunner.active(this) && !drive.parked()) { say("Changing the time needs gear P", MUTED); return; }
        runKeepAwake(() -> KeepAwakeRunner.changeDuration(this, d));
    }

    /** One car step on the keep-awake worker; the card and Recent activity repaint before and after. */
    private void runKeepAwake(Runnable work) {
        KeepAwakeRunner.async(work, () -> runOnUiThread(() -> { renderHistory(); updateKeepAwake(); updateCountdown(); }));
        updateKeepAwake();
    }

    /** Every tick: leaving P or a known low battery ends a running keep-awake (Parking Comfort goes back). */
    private void keepAwakeTick() {
        if (!KeepAwakeRunner.stopDue(this)) return;
        KeepAwake.Stop why = drive.leftPark() ? KeepAwake.Stop.LEFT_P
                : KeepAwake.batteryLow(drive.batteryPercent()) ? KeepAwake.Stop.LOW_BATTERY : KeepAwake.Stop.NONE;
        if (why != KeepAwake.Stop.NONE) runKeepAwake(() -> KeepAwakeRunner.stop(this, why));
    }

    /** adb-dlg-keepawake: the rules once, before the first turn-on. "back to 2 h" is read from the car when it opens. */
    private void keepAwakeDialog() {
        Dialog dialog = newDialog();
        LinearLayout box = dialogBox("Keep the car awake?");
        TextView intro = label("While Wireless ADB is on, the car stays on with its own Parking Comfort. "
                + "The app tops the time up before it runs out.", 15, MUTED, false);
        intro.setLineSpacing(0, 1.25f);
        box.addView(intro, topMargin(10));
        final TextView backTo = label("", 15, MUTED, false);
        String[][] rules = {
                {"\u25ae", "Uses the battery while parked. Stops by itself below 25 %."},
                {"\u25f7", "Ends when ADB turns off. Parking Comfort then goes back to what it is now."},
                {"P", "Needs gear P. Leaving P stops it."}};
        for (String[] r : rules) {
            LinearLayout line = row();
            line.setGravity(Gravity.CENTER_VERTICAL);
            TextView icon = label(r[0], 14, MUTED, true);
            icon.setGravity(Gravity.CENTER);
            line.addView(icon, new LinearLayout.LayoutParams(dp(22), -2));
            TextView t = r[1].startsWith("Ends") ? backTo : label("", 15, MUTED, false);
            t.setText(r[1]);
            line.addView(t, withMarginLeft(0, -2, 1f, 10));
            box.addView(line, topMargin(12));
        }
        LinearLayout tagLine = row();
        tagLine.setGravity(Gravity.CENTER_VERTICAL);
        tagLine.addView(needTag("On: P"));
        tagLine.addView(label("Turning it off never needs P.", 13, MUTED, false), marginLeft(10));
        box.addView(tagLine, topMargin(14));
        final TextView more = label("Parking Comfort timer: VHAL 0x2140705c, area 0\n"
                + "No limit writes 5 h (12), then 4 h (10) and 5 h in turn, 10 min before the end\n"
                + "Never writes 17 (always on) \u00b7 root helper: app_process via GMW", 12, INK3, false);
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
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END);
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dismissAnimated(dialog));
        TextView yes = button("Keep awake", true);
        yes.setOnClickListener(v -> { dismissAnimated(dialog); turnOnKeepAwake(); });
        buttons.addView(cancel);
        buttons.addView(yes, marginLeft(10));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = dp(16);
        box.addView(buttons, bp);
        showDialog(dialog, box, 600);
        if (!gmwUp || KeepAwakeRunner.working()) return;
        // one read-only look at the current value, so the rule names it ("goes back to 2 h")
        KeepAwakeRunner.async(() -> {
            Integer now = KeepAwakeRunner.readValue(this);
            if (now == null) return;
            runOnUiThread(() -> {
                if (dialog.isShowing()) backTo.setText("Ends when ADB turns off. Parking Comfort then goes back to "
                        + KeepAwake.valueLabel(now) + ".");
            });
        }, () -> runOnUiThread(this::updateKeepAwake));
    }

    private View buildSettings() {
        LinearLayout s = column();
        s.setBackground(surface());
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
        c.setBackground(surface());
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
        seg.setBackground(rounded(INSET, LINE, 16));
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
            timerSegs[i].setBackground(on ? rounded(0xff254869, 0xff396286, 12) : null);
            timerSegs[i].setTextColor(on ? TEXT : MUTED);
        }
    }

    private TextView cap(String value) {
        TextView t = label(value, 12, INK3, true);
        t.setLetterSpacing(0.09f);
        return t;
    }

    private GradientDrawable wash(int start, int end, int radius) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {start, end});
        g.setCornerRadius(dp(radius));
        return g;
    }

    private GradientDrawable surface() {
        GradientDrawable g = wash(0xff1b2a3d, PANEL, 22);
        g.setStroke(1, alpha(MUTED, 0x24));
        return g;
    }

    private android.graphics.drawable.RippleDrawable feedback(int radius) {
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x32ffffff), null,
                rounded(Color.WHITE, Color.WHITE, radius));
    }

    private GradientDrawable primaryFill(int radius) {
        return wash(0xff9fdbff, 0xff74b9ff, radius);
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
        d.getWindow().setBackgroundDrawable(surface());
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
        c.setBackground(surface());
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
        retry.setOnClickListener(v -> logRetry());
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
        FrameLayout logFrame = new FrameLayout(this);
        logFrame.addView(logList, new FrameLayout.LayoutParams(-1, -1));
        // first open, before the first line: terminal cursor (design/ui/v4/loading, mock 10) and the 8 s note
        logWaitBox = column();
        logWaitBox.setPadding(dp(8), dp(12), dp(8), 0);
        logCursor = new LoadCursor(this);
        logCursor.setColors(MUTED, OK, ACCENT);
        logCursor.setLiveText(LoadPlan.LOG_LIVE);
        logCursor.setVisibility(View.GONE);
        logWaitBox.addView(logCursor, new LinearLayout.LayoutParams(-1, -2));
        logSlow = slowNote("No log lines yet \u00b7 still trying", false, this::logRetry);
        logSlow.setVisibility(View.GONE);
        logWaitBox.addView(logSlow, topMargin(12));
        logWaitBox.setVisibility(View.GONE);
        logFrame.addView(logWaitBox, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        c.addView(logFrame, lp);
        logHint = label("", 13, INK3, false);
        logHint.setGravity(Gravity.END);
        logHint.setSingleLine(true);
        logHint.setPadding(0, dp(4), dp(8), dp(4));
        c.addView(logHint, new LinearLayout.LayoutParams(-1, -2));

        // recording strip: one slim card (switch, title, one-line hint, state on the right)
        LinearLayout rec = row();
        rec.setGravity(Gravity.CENTER_VERTICAL);
        rec.setBackground(surface());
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
        paintLogCursor();
    }

    // Log loader: cursor lines from the real progress points of this visit (LoadPlan.logLines)
    private LoadCursor logCursor;
    private LinearLayout logWaitBox, logSlow;
    private final List<String> logCursorShown = new ArrayList<>();
    private boolean logGotFirst, logLoadLook, logLoadAlive, logLoadStarted, logLoadRec, logWaiting;
    private final SlowWatch logWatch = new SlowWatch(() -> paintLogCursor());

    /** Cursor until the first line of this visit; removed on the first line, an error, Pause, or page leave. */
    private void paintLogCursor() {
        if (logCursor == null) return;
        boolean wait = logVisible && !logGotFirst && logError == null && !logPaused;
        if (wait) {
            List<String> want = LoadPlan.logLines(logLoadRec, logLoadAlive, logLoadStarted);
            int from = LoadPlan.cursorAddFrom(logCursorShown, want);
            if (from < 0) { logCursor.clear(); logCursorShown.clear(); from = 0; }
            for (int i = from; i < want.size(); i++) { logCursor.addOk(want.get(i)); logCursorShown.add(want.get(i)); }
            if (!logWaiting) { logWaiting = true; logWatch.start(); }
        } else if (logWaiting || logCursor.getLineCount() > 0) {
            logWaiting = false;
            logWatch.stop();
            logCursor.clear();
            logCursorShown.clear();
        }
        logWaitBox.setVisibility(wait ? View.VISIBLE : View.GONE);
        logSlow.setVisibility(wait && logWatch.slow() ? View.VISIBLE : View.GONE);
        showLoader(logCursor, wait);
    }

    /** Retry (error row, or the 8 s note): a fresh tail and an immediate start check, as before. */
    private void logRetry() {
        logError = null;
        statsExec.execute(() -> { logTail = null; logStartMs = 0; });
        if (logWaiting) logWatch.start();
        paintLog();
        tickLog();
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
        logGotFirst = logLoadLook = logLoadAlive = logLoadStarted = false;
        logLoadRec = logRecOn;
        statsExec.execute(() -> logTail = null);
        paintLog();
        tickLog();
    }

    private void logClose() {
        if (!logVisible) return;
        logVisible = false;
        paintLogCursor();   // the cursor and its timer stop
        statsExec.execute(() -> logTail = null);   // the live script stops by itself without the heartbeat
    }

    private void tickLog() {
        if (!logVisible) return;
        final boolean rec = logRecOn, paused = logPaused;
        final String rootDir = appRootDir();
        final File files = getExternalFilesDir(null);
        statsExec.execute(() -> {
            String err = null;
            boolean switched = false, aliveSeen = false, startedNow = false;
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
                    aliveSeen = alive;
                    if (!alive && now - logStartMs > 8000) {
                        logStartMs = now;
                        String cmd = Logcat.liveCommand(rootDir);
                        if (cmd == null) err = "unsafe path";
                        else if (!GmwClient.send(cmd)) err = "GMW refused";
                        else startedNow = true;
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
            final boolean fs = switched, fAlive = aliveSeen, fStarted = startedNow;
            runOnUiThread(() -> {
                if (!logVisible) return;
                // progress points for the cursor: what the first look found, and whether this visit started logcat
                logLoadRec = rec;
                if (!logLoadLook) { logLoadLook = true; logLoadAlive = fAlive; }
                if (fStarted) logLoadStarted = true;
                if (fs) logLines.clear();
                logLines.addAll(parsed);
                if (!logLines.isEmpty()) logGotFirst = true;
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
        if (page != P_REMOTE) { dismissPair(); setCodeText(""); remoteLeave(); }
        else { if (remoteStartAt >= 0) remoteStartWatch.startAt(remoteStartAt); paintRemote(); }   // back: same start clock
        if (page != P_ADB && adbReadShown >= 0) { adbReadShown = -1; adbWatch.stop(); paintAdbLoad(); }   // left: line and timer stop
        if (page == P_FILES) { if (shareStarting) shareStartWatch.startAt(shareStartAt); openFilesPage(); }
        else filesLeave();
        for (int i = 0; i < navs.length; i++) styleNav(navs[i], i == page);
        if (page == P_SYS) sysOpen(); else sysClose();
        if (page == P_TASKS) tasksOpen(); else tasksClose();
        if (page == P_LOG) logOpen(); else logClose();
        if (page == P_APPS) appsOpen(); else appsClose();
        if (page == P_RISKY) riskyOpen(); else riskyLeave();
        if (page == P_ABOUT) aboutOpen(); else aboutLeave();
        if (page == P_SIGNALS) updateSignalPage(); else paintSignalCursor();   // left: the cursor and its timer stop
        if (page == P_SIGNALS && adaptMode) startAdapt(); else stopAdapt();
    }

    private void styleNav(TextView t, boolean active) {
        t.setSelected(active);
        t.setTextColor(active ? TEXT : MUTED);
        t.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.getCompoundDrawables()[0].setTint(t == navs[P_RISKY] ? BAD : active ? ACCENT : MUTED);
        t.setBackground(active ? wash(0xff28527a, 0xff203b57, 16) : null);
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
        if (!on) { t.setCompoundDrawables(t.getCompoundDrawables()[0], null, null, null); return; }
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(OK);
        g.setBounds(0, 0, dp(8), dp(8));
        t.setCompoundDrawables(t.getCompoundDrawables()[0], null, g, null);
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
        String head = AdbText.status(adbListening, gmwUp, counting, left, KeepAwakeRunner.active(this));
        updateKeepAwake();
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
        requirePinFor(then, sink, "Enter PIN to continue", null, null, null);
    }

    /**
     * Same gate as {@link #requirePin(Runnable, java.util.function.Consumer)}; when the caller names its action the
     * keypad says it (risky-dlg-pin: "Enter PIN to reboot", a red "Reboot now", the step strip at its last step).
     * okText null = the plain keypad. First-time PIN creation and no-PIN mode are unchanged.
     */
    private void requirePinFor(Runnable then, java.util.function.Consumer<String> sink, String title, String okText,
                               String[] steps, String[] done) {
        switch (pinStore.gate()) {
            case CREATE_PIN: createPin(then); return;
            case WARN_ONLY: confirm("No PIN in use · continue?", noPinWarning(), then); return;
            default:
                if (lockedMessage(sink)) return;
                PinCallback check = pin -> {
                    if (pinStore.verify(pin)) then.run();
                    else if (!lockedMessage(sink)) sink.accept("Wrong PIN");
                };
                if (okText == null) promptPin(title, "", check);
                else promptPin(title, "Last step. " + PinStore.MAX_FAILURES + " wrong tries lock the PIN for "
                        + PinStore.LOCKOUT_MS / 1000 + " s.", okText, true,
                        steps == null ? null : stepStrip(steps, done, steps.length - 1), check);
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
    private volatile ApvpStream apvp;
    private volatile boolean apvpOpen, apvpSubscribed;   // stream progress points (Signals cursor)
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
        t.setBackground(primary ? primaryFill(13) : rounded(RAISED, RAISED_LINE, 13));
        t.setForeground(feedback(13));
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
        e.setBackground(rounded(INSET, LINE, 16));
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
        card.setBackground(surface());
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
        FrameLayout listFrame = new FrameLayout(this);
        listFrame.addView(list, new FrameLayout.LayoutParams(-1, -1));
        // empty list while the stream is open: terminal cursor (design/ui/v4/loading, mock 10) and the 8 s note
        sigWaitBox = column();
        sigWaitBox.setPadding(dp(52), dp(16), dp(16), 0);
        sigCursor = new LoadCursor(this);
        sigCursor.setColors(MUTED, OK, ACCENT);
        sigCursor.setLiveText(LoadPlan.SIGNALS_LIVE);
        sigCursor.setVisibility(View.GONE);
        sigWaitBox.addView(sigCursor, new LinearLayout.LayoutParams(-1, -2));
        sigSlow = slowNote("No signal yet \u00b7 the stream is open but quiet", false, this::signalRetry);
        sigSlow.setVisibility(View.GONE);
        sigWaitBox.addView(sigSlow, topMargin(12));
        sigWaitBox.setVisibility(View.GONE);
        listFrame.addView(sigWaitBox, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        card.addView(listFrame, new LinearLayout.LayoutParams(-1, 0, 1f));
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
        grid.setBackground(rounded(INSET, LINE, 16));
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
    private final Map<String, String> rootHints = new java.util.LinkedHashMap<>();
    private volatile WebShare share;
    private static final long SHARE_IDLE_MS = 15 * 60_000;

    private int myUser() { return PermCommand.userOf(android.os.Process.myUid()); }

    private boolean hasAllFiles() { return Environment.isExternalStorageManager(); }

    private File inboxDir() { return new File(Environment.getExternalStorageDirectory(), "Download/DevTool"); }

    /** Car storage of this user, every mounted removable volume (USB), and the share inbox. */
    private void computeRoots() {
        fileRoots.clear();
        rootLabels.clear();
        rootHints.clear();
        fileRoots.put("internal", Environment.getExternalStorageDirectory());
        rootLabels.put("internal", "Car storage");
        rootHints.put("internal", "Internal");
        try {
            StorageManager sm = getSystemService(StorageManager.class);
            int n = 1;
            for (StorageVolume v : sm.getStorageVolumes()) {
                File dir = v.getDirectory();
                if (!v.isRemovable() || dir == null || !Environment.MEDIA_MOUNTED.equals(v.getState())) continue;
                String id = "usb" + n++;
                fileRoots.put(id, dir);
                rootLabels.put(id, n == 2 ? "USB drive" : "USB drive " + (n - 1));
                rootHints.put(id, v.getDescription(this));
            }
        } catch (Exception ignored) { }
        fileRoots.put("inbox", inboxDir());
        rootLabels.put("inbox", "Received");
        rootHints.put("inbox", "Wi-Fi uploads");
        File saved = savedLogsDir();
        saved.mkdirs();
        fileRoots.put("logs", saved);
        rootLabels.put("logs", "Logs");
        rootHints.put("logs", "Saved logs");
    }

    // ---- Files page (design/ui/v4/files.html): header sentence, one browser card (Places, toolbar, list, selected-file
    // bar), one compact Wi-Fi sharing card. Dialogs: files-dlg-actions, -delete, -install, -share-start, -share-qr.

    private void buildFilesPage(LinearLayout main) {
        main.setPadding(dp(24), dp(16), dp(24), dp(20));
        filesHeadStatus = label("", 15, MUTED, false);
        main.addView(pageHeader("Files", filesHeadStatus));

        LinearLayout browser = column();
        browser.setBackground(surface());
        browser.setPadding(dp(18), dp(14), dp(18), dp(8));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, 0, 1f);
        bp.topMargin = dp(12);
        main.addView(browser, bp);
        LinearLayout top = row();
        browser.addView(top, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Places: one 56 dp row per root, the current one marked; scrolls only when several USB drives are in
        LinearLayout places = column();
        TextView pc = cap("PLACES");
        pc.setPadding(dp(4), dp(4), 0, dp(8));
        places.addView(pc);
        android.widget.ScrollView ps = new android.widget.ScrollView(this);
        placesBox = column();
        ps.addView(placesBox);
        places.addView(ps, new LinearLayout.LayoutParams(-1, 0, 1f));
        top.addView(places, new LinearLayout.LayoutParams(dp(196), -1));

        LinearLayout right = column();
        top.addView(right, withMarginLeft(0, -1, 1f, 20));
        LinearLayout tools = row();
        tools.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout up = tagButton("\u2191  Up", null, BTN_PLAIN, false);
        up.setOnClickListener(v -> goUp());
        fileUp = up;
        tools.addView(up);
        fileCrumb = label("", 17, TEXT, false);
        fileCrumb.setSingleLine(true);
        fileCrumb.setEllipsize(android.text.TextUtils.TruncateAt.START);
        tools.addView(fileCrumb, withMarginLeft(0, -2, 1f, 14));
        tools.addView(segControl(new String[] {"All", "APK only"}, fileFilterSegs, i -> setApkOnly(i == 1)), marginLeft(10));
        TextView refresh = button("\u21bb", false);
        refresh.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 18 * density);
        refresh.setPadding(0, 0, 0, 0);
        refresh.setContentDescription("Refresh");
        refresh.setOnClickListener(v -> openFilesPage());
        tools.addView(refresh, withMarginLeft(dp(48), dp(48), 0f, 10));
        right.addView(tools);
        paintFilter();

        FrameLayout listFrame = new FrameLayout(this);
        fileList = lineList();
        fileAdapter = new BaseAdapter() {
            @Override public int getCount() { return fileItems.size(); }
            @Override public Object getItem(int position) { return fileItems.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout line = convertView instanceof LinearLayout ? (LinearLayout) convertView : makeFileRow();
                File f = fileItems.get(position);
                boolean apk = FileOps.isApk(f), dir = f.isDirectory();
                ((IconView) ((FrameLayout) line.getChildAt(0)).getChildAt(0)).set(dir ? IC_FOLDER : apk ? IC_APK : IC_FILE, MUTED);
                LinearLayout text = (LinearLayout) line.getChildAt(1);
                ((TextView) text.getChildAt(0)).setText(f.getName());
                ((TextView) text.getChildAt(1)).setText(fileMeta(f));
                line.getChildAt(2).setVisibility(apk ? View.VISIBLE : View.GONE);
                line.getChildAt(3).setVisibility(dir ? View.VISIBLE : View.GONE);
                line.setBackground(f.equals(selectedFile) ? selBg(10) : null);   // blue edge = selected
                return line;
            }
        };
        fileList.setAdapter(fileAdapter);
        fileList.setOnItemClickListener((parent, view, position, id) -> {
            File f = fileItems.get(position);
            if (f.isDirectory()) openDir(f);
            else if (f.equals(selectedFile)) showFileActions(f); // second tap: the actions dialog as before
            else selectFile(f);
        });
        fileList.setOnItemLongClickListener((parent, view, position, id) -> { showFileActions(fileItems.get(position)); return true; });
        listFrame.addView(fileList, new FrameLayout.LayoutParams(-1, -1));
        fileEmptyText = label("", 15, MUTED, false);
        fileEmptyText.setGravity(Gravity.CENTER);
        fileEmptyText.setPadding(dp(24), 0, dp(24), 0);
        listFrame.addView(fileEmptyText, new FrameLayout.LayoutParams(-1, -1));
        noAccessBox = buildNoAccess();
        listFrame.addView(noAccessBox, new FrameLayout.LayoutParams(-1, -1));
        // loaders: skeleton rows while a folder (or the APK list) is read the first time, the top line on a refresh
        fileSkeleton = listSkeleton(6);
        FrameLayout.LayoutParams fsk = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        fsk.leftMargin = dp(10);
        fsk.rightMargin = dp(12);
        fsk.topMargin = dp(10);
        listFrame.addView(fileSkeleton, fsk);
        fileLine = new LoadLine(this, LINE, ACCENT, dp(3));
        fileLine.setVisibility(View.GONE);
        listFrame.addView(fileLine, new FrameLayout.LayoutParams(-1, dp(3), Gravity.TOP));   // over the rows' top padding
        fileSlow = slowNote("Still reading the folder \u00b7 the drive is slow", false, () -> { if (fileDir != null) openDir(fileDir); });
        fileSlow.setBackgroundColor(PANEL);
        fileSlow.setPadding(dp(10), dp(6), dp(10), dp(6));
        fileSlow.setVisibility(View.GONE);
        listFrame.addView(fileSlow, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1f);
        lp.topMargin = dp(8);
        right.addView(listFrame, lp);

        // selected-file bar, pinned at the card bottom
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, 1);
        dl.topMargin = dp(8);
        browser.addView(divider(), dl);
        LinearLayout bar = row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setMinimumHeight(dp(66));
        barIcon = new IconView(this, IC_FILE, INK4);
        bar.addView(iconTile(barIcon, 40));
        LinearLayout bt = column();
        barName = label("", 15, TEXT, true);
        barName.setSingleLine(true);
        barName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        bt.addView(barName);
        barLine = label("", 13, MUTED, false);
        barLine.setSingleLine(true);
        barLine.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bt.addView(barLine, topMargin(2));
        bar.addView(bt, withMarginLeft(0, -2, 1f, 14));
        barCopy = button("Copy to Received", false);
        barCopy.setOnClickListener(v -> { if (selectedFile != null) copyFile(selectedFile, inboxDir(), "Received"); });
        bar.addView(barCopy, marginLeft(10));
        barMore = button("\u22ef  More", false);
        barMore.setOnClickListener(v -> { if (selectedFile != null) showFileActions(selectedFile); });
        bar.addView(barMore, marginLeft(10));
        barInstall = tagButton("Install", "PIN", BTN_PRIMARY, false);
        barInstall.setOnClickListener(v -> { if (selectedFile != null && FileOps.isApk(selectedFile)) installApk(selectedFile); });
        bar.addView(barInstall, marginLeft(10));
        browser.addView(bar);

        // Wi-Fi sharing: one strip; the QR opens in a dialog
        LinearLayout sc = row();
        sc.setGravity(Gravity.CENTER_VERTICAL);
        sc.setBackground(surface());
        sc.setPadding(dp(18), dp(10), dp(14), dp(10));
        sc.setMinimumHeight(dp(72));
        sc.addView(iconTile(new IconView(this, IC_WIFI, MUTED), 40));
        LinearLayout st = column();
        LinearLayout title = row();
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.addView(label("Wi-Fi sharing", 15, TEXT, true));
        shareDot = new View(this);
        title.addView(shareDot, withMarginLeft(dp(8), dp(8), 0f, 10));
        shareState = label("", 13, MUTED, false);
        title.addView(shareState, marginLeft(6));
        st.addView(title);
        shareLine = label("", 13, MUTED, false);
        shareLine.setSingleLine(true);
        shareLine.setEllipsize(android.text.TextUtils.TruncateAt.END);
        st.addView(shareLine, topMargin(2));
        sc.addView(st, withMarginLeft(0, -2, 1f, 14));
        shareStartBtn = tagButton("Start sharing", "PIN", BTN_PLAIN, false);
        shareStartBtn.setOnClickListener(v -> toggleShare());
        shareDots = LoadSpinner.dots(this);   // in the pressed button while the share server starts
        shareDots.setDotSize(dp(6), dp(4), dp(5));
        shareDots.setColors(TEXT, 0);
        shareDots.setContentDescription("Starting Wi-Fi sharing");
        shareDots.setVisibility(View.GONE);
        shareStartBtn.addView(shareDots, 1, marginLeft(10));
        sc.addView(shareStartBtn, marginLeft(10));
        shareQrBtn = button("Show QR", false);
        shareQrBtn.setOnClickListener(v -> showShareQr());
        sc.addView(shareQrBtn, marginLeft(10));
        shareStopBtn = button("Stop sharing", false);
        shareStopBtn.setOnClickListener(v -> { WebShare s = share; if (s != null) s.stop("stopped by user"); });
        sc.addView(shareStopBtn, marginLeft(10));
        main.addView(sc, topMargin(12));
        paintShare();
        showSelected();
    }

    /** files-no-access: the list area becomes one sentence, Grant access (blue) and the Android settings page (ghost). */
    private LinearLayout buildNoAccess() {
        LinearLayout b = column();
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(24), 0, dp(24), 0);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(dp(52), dp(52));
        tl.gravity = Gravity.CENTER_HORIZONTAL;
        b.addView(iconTile(new IconView(this, IC_LOCK, MUTED), 52), tl);
        TextView t = label("Allow access to car and USB files", 18, TEXT, true);
        t.setGravity(Gravity.CENTER);
        b.addView(t, topMargin(14));
        TextView s = label("Needed to browse and copy files here and to share them over Wi-Fi. Received and Logs work without it.",
                14, MUTED, false);
        s.setGravity(Gravity.CENTER);
        s.setLineSpacing(0, 1.2f);
        b.addView(s, topMargin(6));
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.CENTER);
        TextView grant = button("Grant access", true);
        grant.setOnClickListener(v -> grantAllFiles());
        buttons.addView(grant);
        TextView settings = ghostButton("Open Android settings");
        settings.setOnClickListener(v -> {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        android.net.Uri.parse("package:" + getPackageName())));
            } catch (Exception e) { fileSay("This car has no such settings page: use Grant access", WARN); }
        });
        buttons.addView(settings, marginLeft(10));
        b.addView(buttons, topMargin(16));
        b.setVisibility(View.GONE);
        return b;
    }

    private LinearLayout makeFileRow() {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(10), dp(6), dp(12), dp(6));
        line.setMinimumHeight(dp(56));
        line.addView(iconTile(new IconView(this, IC_FILE, MUTED), 36));
        LinearLayout text = column();
        TextView name = label("", 15, TEXT, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        text.addView(name);
        TextView meta = label("", 13, MUTED, false);
        meta.setSingleLine(true);
        text.addView(meta);
        line.addView(text, withMarginLeft(0, -2, 1f, 14));
        line.addView(chip("APK", MUTED, INSET), marginLeft(10));
        line.addView(label("\u203a", 22, INK3, false), marginLeft(10));
        return line;
    }

    private final SimpleDateFormat fileDay = new SimpleDateFormat("MMM d", Locale.US);
    private final SimpleDateFormat fileTime = new SimpleDateFormat("MMM d, HH:mm", Locale.US);

    /** "18.2 MB · Nov 30, 14:02", folders "Folder · Nov 21". */
    private String fileMeta(File f) {
        Date d = new Date(f.lastModified());
        return f.isDirectory() ? "Folder \u00b7 " + fileDay.format(d) : FileOps.size(f.length()) + " \u00b7 " + fileTime.format(d);
    }

    /** Car storage and USB need all-files access; Received and Logs are this app's own folders. */
    private static boolean needsAccess(String rootId) { return rootId.equals("internal") || rootId.startsWith("usb"); }

    private void openFilesPage() {
        computeRoots();
        if (!fileRoots.containsKey(fileRootId)) fileRootId = "internal";
        paintPlaces();
        File root = fileRoots.get(fileRootId);
        if (fileRootId.equals("inbox") && !root.isDirectory()) root.mkdirs();
        openDir(fileDir != null && FileOps.isInside(root, fileDir) && fileDir.isDirectory() ? fileDir : root);
        paintShare();
    }

    private void paintPlaces() {
        placesBox.removeAllViews();
        for (Map.Entry<String, String> e : rootLabels.entrySet()) {
            final String id = e.getKey();
            boolean usb = id.startsWith("usb");
            int kind = id.equals("internal") ? IC_DRIVE : usb ? IC_USB : id.equals("inbox") ? IC_INBOX : IC_LOG;
            LinearLayout r = row();
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(10), 0, dp(8), 0);
            r.addView(iconTile(new IconView(this, kind, usb ? USB_OK : MUTED), 36));
            LinearLayout t = column();
            TextView n = label(e.getValue(), 15, TEXT, false);
            n.setSingleLine(true);
            n.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.addView(n);
            TextView h = label(rootHints.get(id), 12, MUTED, false);
            h.setSingleLine(true);
            h.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.addView(h);
            r.addView(t, withMarginLeft(0, -2, 1f, 12));
            if (id.equals(fileRootId)) r.setBackground(selBg(12));
            r.setOnClickListener(v -> { fileRootId = id; openFilesPage(); });
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, dp(56));
            rp.bottomMargin = dp(4);
            placesBox.addView(r, rp);
        }
    }

    private void goUp() {
        File root = fileRoots.get(fileRootId);
        if (fileDir != null && root != null && !fileDir.equals(root) && FileOps.isInside(root, fileDir.getParentFile())) openDir(fileDir.getParentFile());
    }

    private String fileFolder = "";
    private boolean fileReadable = true;

    /**
     * Opens (or refreshes) a folder. The listing runs off the UI thread (a USB drive can be slow): a new folder or
     * filter shows skeleton rows until the rows arrive; a refresh of the folder on screen keeps its rows under the top line.
     */
    private void openDir(File dir) {
        fileDir = dir;
        File root = fileRoots.get(fileRootId);
        String rel;
        try { rel = FileOps.relative(root, dir); } catch (java.io.IOException e) { rel = ""; }
        String rootLabel = rootLabels.get(fileRootId);
        paintCrumb(FilesText.crumb(rootLabel, rel));
        fileFolder = FilesText.folderName(rootLabel, rel);
        setUsable(fileUp, root != null && !dir.equals(root));
        final int gen = ++fileListGen;
        boolean locked = needsAccess(fileRootId) && !hasAllFiles();
        if (locked) {
            applyFileList(dir, new ArrayList<>(), true, false);
            return;
        }
        final boolean apk = apkOnlyFilter;
        boolean hasOld = dir.equals(fileShownDir) && apk == fileShownApkOnly;   // this folder's rows are on screen
        fileListing = true;
        fileListRefresh = hasOld;
        if (currentPage == P_FILES) fileListWatch.start(); else fileListWatch.stop();
        if (LoadPlan.usePlaceholders(hasOld, true)) {   // rows of another folder or filter must not stay up
            fileItems = new ArrayList<>();
            fileAdapter.notifyDataSetChanged();
            fileEmptyText.setVisibility(View.GONE);
            noAccessBox.setVisibility(View.GONE);
            fileList.setVisibility(View.VISIBLE);
            fileShownDir = null;
        }
        paintFilesLoad();
        paintFilesHead();
        new Thread(() -> {
            List<File> all;
            boolean readable;
            try {
                all = FileOps.list(dir);
                readable = dir.canRead();
            } catch (RuntimeException e) {
                all = new ArrayList<>();
                readable = false;
            }
            final List<File> fAll = all;
            final boolean fReadable = readable;
            runOnUiThread(() -> {
                if (gen != fileListGen || isDestroyed()) return;   // another folder, a newer refresh, or the page was left
                applyFileList(dir, fAll, false, fReadable);
            });
        }).start();
    }

    /** Rows of a finished listing (or the locked state): the loaders stop and the list shows as before. */
    private void applyFileList(File dir, List<File> all, boolean locked, boolean readable) {
        fileListing = false;
        fileListWatch.stop();
        fileItems = apkOnlyFilter ? FileOps.apkOnly(all) : all;
        fileShownDir = locked ? null : dir;
        fileShownApkOnly = apkOnlyFilter;
        if (selectedFile != null && !fileItems.contains(selectedFile)) selectFile(null);
        fileAdapter.notifyDataSetChanged();
        fileReadable = !locked && readable;
        noAccessBox.setVisibility(locked ? View.VISIBLE : View.GONE);
        fileList.setVisibility(locked ? View.GONE : View.VISIBLE);
        fileEmptyText.setVisibility(!locked && fileItems.isEmpty() ? View.VISIBLE : View.GONE);
        fileEmptyText.setText(!readable ? "Android does not let this app read " + fileFolder
                : apkOnlyFilter && !all.isEmpty() ? "No APK files here. Pick All to see every file." : "This folder is empty");
        paintFilesLoad();
        paintFilesHead();
    }

    // Files loaders
    private LoadSkeleton fileSkeleton;
    private LoadLine fileLine;
    private LinearLayout fileSlow;
    private LoadSpinner shareDots;
    private int fileListGen;                         // a listing result is used only while its number is the newest
    private boolean fileListing, fileListRefresh;    // a listing runs; it refreshes the rows already on screen
    private File fileShownDir;                       // folder whose rows are on screen (null while none are)
    private boolean fileShownApkOnly;
    private boolean shareStarting;                   // startShare's thread runs
    private long shareStartAt;                       // elapsedRealtime of the start (same clock when the page comes back)
    private final SlowWatch fileListWatch = new SlowWatch(this::paintFilesLoad);
    private final SlowWatch shareStartWatch = new SlowWatch(this::paintShare);

    /** Skeleton rows (first read of a folder) or the top line (refresh); after 8 s one sentence with Retry. */
    private void paintFilesLoad() {
        if (fileSkeleton == null) return;
        boolean here = currentPage == P_FILES && fileListing;
        boolean cold = here && LoadPlan.usePlaceholders(fileListRefresh, true);
        showLoader(fileSkeleton, cold);
        showLoader(fileLine, here && !cold);
        boolean slow = here && fileListWatch.slow();
        if (slow) ((TextView) fileSlow.getChildAt(0)).setText(cold ? "Still reading the folder \u00b7 the drive is slow"
                : "Refresh is taking long \u00b7 the list may be old");
        fileSlow.setVisibility(slow ? View.VISIBLE : View.GONE);
    }

    /** Page left: a running listing is dropped (the page lists again when it opens) and the loaders stop. */
    private void filesLeave() {
        if (fileSkeleton == null) return;
        if (fileListing) { fileListGen++; fileListing = false; }   // rows of a refresh stay: they are this folder's
        fileListWatch.stop();
        shareStartWatch.pause();
        paintFilesLoad();
        showLoader(shareDots, false);
    }

    /** Breadcrumb: the parents muted, the open folder in full white. */
    private void paintCrumb(String crumb) {
        int cut = crumb.lastIndexOf(" \u203a ");
        SpannableStringBuilder b = new SpannableStringBuilder();
        if (cut >= 0) span(b, crumb.substring(0, cut + 3), MUTED, false);
        span(b, cut >= 0 ? crumb.substring(cut + 3) : crumb, TEXT, false);
        fileCrumb.setText(b);
    }

    // ---- Files: header sentence, filter, selected-file bar -----------------------------------

    private boolean apkOnlyFilter;
    private File selectedFile;
    private final TextView[] fileFilterSegs = new TextView[2];
    private TextView filesHeadStatus, fileCrumb, fileEmptyText, barName, barLine, barCopy, barMore, shareState, shareLine, shareQrBtn, shareStopBtn;
    private LinearLayout placesBox, noAccessBox, barInstall, shareStartBtn;
    private View fileUp, shareDot;
    private ListView fileList;
    private IconView barIcon;
    private String fileNote;          // last result (Copied, Deleted, an error): replaces the sentence for a few seconds
    private int fileNoteColor = MUTED;
    private long fileNoteUntil;

    /** Header: the latest result while it is fresh, else "7 items in Download · Wi-Fi sharing is off". */
    private void paintFilesHead() {
        if (filesHeadStatus == null) return;
        if (fileNote != null && System.currentTimeMillis() < fileNoteUntil) {
            filesHeadStatus.setText(fileNote);
            filesHeadStatus.setTextColor(fileNoteColor);
            return;
        }
        fileNote = null;
        if (fileListing && !fileListRefresh) {   // no rows yet: the count would say 0
            filesHeadStatus.setText("Reading " + fileFolder + "\u2026");
            filesHeadStatus.setTextColor(MUTED);
            return;
        }
        filesHeadStatus.setText(FilesText.status(fileItems.size(), fileFolder, apkOnlyFilter, fileReadable, share != null && share.isRunning()));
        filesHeadStatus.setTextColor(MUTED);
    }

    private void setApkOnly(boolean on) {
        apkOnlyFilter = on;
        paintFilter();
        if (fileDir != null) openDir(fileDir);
    }

    private void paintFilter() { styleSeg(fileFilterSegs, apkOnlyFilter ? 1 : 0); }

    private void selectFile(File f) {
        selectedFile = f;
        if (fileAdapter != null) fileAdapter.notifyDataSetChanged();
        showSelected();
    }

    /** Fills the bar; the APK line is read off the UI thread and dropped if the selection changed meanwhile. */
    private void showSelected() {
        if (barName == null) return;
        File f = selectedFile;
        boolean apk = f != null && FileOps.isApk(f);
        barIcon.set(apk ? IC_APK : IC_FILE, f == null ? INK4 : MUTED);
        barName.setText(f == null ? "No file selected" : f.getName());
        barName.setTextColor(f == null ? MUTED : TEXT);
        barLine.setText(f == null ? "Tap a file to select it. Tap it again or hold it for every action."
                : apk ? "Reading the APK\u2026" : fileMeta(f));
        File parent = f == null ? null : f.getParentFile();
        barCopy.setVisibility(f != null && !inboxDir().equals(parent) ? View.VISIBLE : View.GONE);
        barMore.setVisibility(f != null ? View.VISIBLE : View.GONE);
        barInstall.setVisibility(apk ? View.VISIBLE : View.GONE);
        if (!apk) return;
        final String size = FileOps.size(f.length());
        new Thread(() -> {
            ApkFacts a = apkFacts(f);
            final String line = a == null ? FilesText.apkLine(null, null, null, null, size)
                    : FilesText.apkLine(a.name, a.info.versionName, a.carVersion, a.cmp, size);
            runOnUiThread(() -> { if (f == selectedFile) barLine.setText(line); });
        }).start();
    }

    /** What the Files page says about an APK, read from the archive and the copy on the car. */
    private static final class ApkFacts {
        android.content.pm.PackageInfo info;
        String name, carVersion, cmp;   // cmp: ApkInstall.compare, null = the app is not on the car
    }

    /** Null = not a readable APK. The app name comes from the archive's label; the package name when it has none. */
    private ApkFacts apkFacts(File f) {
        android.content.pm.PackageManager pm = getPackageManager();
        android.content.pm.PackageInfo info = pm.getPackageArchiveInfo(f.getPath(), 0);
        if (info == null) return null;
        ApkFacts a = new ApkFacts();
        a.info = info;
        String label = null;
        android.content.pm.ApplicationInfo ai = info.applicationInfo;
        if (ai != null) {
            ai.sourceDir = f.getPath();          // loadLabel reads the archive's own resources
            ai.publicSourceDir = f.getPath();
            try { label = String.valueOf(ai.loadLabel(pm)); } catch (RuntimeException ignored) { }
        }
        a.name = FilesText.appName(label, info.packageName);
        try {
            android.content.pm.PackageInfo cur = pm.getPackageInfo(info.packageName, 0);
            a.carVersion = cur.versionName;
            a.cmp = ApkInstall.compare(info.getLongVersionCode(), cur.getLongVersionCode());
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        return a;
    }

    /** True while the Files message is a "GMW not ready" error; cleared when GMW comes up. */
    private boolean fileNoGmw;

    private void fileSay(String value, int color) {
        fileNoGmw = false;
        fileNote = value == null || value.isEmpty() ? null : value;
        fileNoteColor = color;
        fileNoteUntil = System.currentTimeMillis() + (color == BAD || color == WARN ? 8000 : 5000);
        paintFilesHead();
    }

    /** files-dlg-actions: Install (blue), Copy to the other places, Delete (red, confirm), folded Details, Close. */
    private void showFileActions(File f) {
        Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(22), dp(24), dp(18));
        TextView title = label(f.getName(), 20, TEXT, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        box.addView(title);
        boolean apk = FileOps.isApk(f);
        String kind = f.isDirectory() ? "Folder" : (apk ? "Android app \u00b7 " : "File \u00b7 ") + FileOps.size(f.length());
        box.addView(label(kind + " \u00b7 " + fileTime.format(new Date(f.lastModified())), 14, MUTED, false), topMargin(6));
        if (apk) {
            LinearLayout install = tagButton("Install this app", "PIN", BTN_PRIMARY, true);
            install.setMinimumHeight(dp(54));
            install.setOnClickListener(v -> { dismissAnimated(dialog); installApk(f); });
            box.addView(install, topMargin(16));
        }
        LinearLayout copyRow = row();
        copyRow.setGravity(Gravity.CENTER_VERTICAL);
        copyRow.addView(label("Copy to", 14, MUTED, false), new LinearLayout.LayoutParams(dp(72), -2));
        for (Map.Entry<String, File> e : fileRoots.entrySet()) {
            File dest = e.getKey().equals("internal") ? new File(e.getValue(), "Download") : e.getValue();
            if (dest.equals(f.getParentFile())) continue;
            final String label = rootLabels.get(e.getKey());
            LinearLayout b = tagButton(label, null, e.getKey().startsWith("usb") ? BTN_USB : BTN_PLAIN, false);
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(8), 0, dp(8), 0);
            b.setOnClickListener(v -> { dismissAnimated(dialog); copyFile(f, dest, label); });
            copyRow.addView(b, withMarginLeft(0, dp(52), 1f, 8));
        }
        if (copyRow.getChildCount() > 1) box.addView(copyRow, topMargin(10));
        LinearLayout delete = tagButton("Delete", "confirm", BTN_DANGER, true);
        delete.setMinimumHeight(dp(54));
        delete.setOnClickListener(v -> { dismissAnimated(dialog); confirmDelete(f); });
        box.addView(delete, topMargin(10));
        final TextView more = label("", 13, INK3, false);
        more.setTypeface(Typeface.MONOSPACE);
        more.setVisibility(View.GONE);
        final TextView[] fold = new TextView[1];
        String foldText = "Details \u00b7 full path" + (apk ? ", package, signer" : "");
        fold[0] = foldToggle(foldText, false, () -> {
            boolean open = more.getVisibility() != View.VISIBLE;
            if (open && more.length() == 0) {
                String text = f.getPath();
                if (apk) {
                    android.content.pm.PackageInfo info = getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
                    text += "\n" + (info == null ? "unreadable APK" : info.packageName + " \u00b7 " + info.versionName + " (" + info.getLongVersionCode() + ")")
                            + "\nSigner " + apkSigner(f, 32);
                }
                more.setText(text);
            }
            more.setVisibility(open ? View.VISIBLE : View.GONE);
            fold[0].setText((open ? "\u25be " : "\u25b8 ") + foldText);
        });
        box.addView(fold[0], wrapTop(6));
        box.addView(more);
        TextView close = button("Close", false);
        close.setOnClickListener(v -> dismissAnimated(dialog));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
        cl.topMargin = dp(10);
        cl.gravity = Gravity.END;
        box.addView(close, cl);
        showDialog(dialog, box, 600);
    }

    /** files-dlg-delete: the name as the question, size and place, one "cannot be undone" box, red Delete. */
    private void confirmDelete(File f) {
        File root = fileRoots.get(fileRootId);
        File parent = f.getParentFile();
        String where;
        try { where = FilesText.crumb(rootLabels.get(fileRootId), FileOps.relative(root, parent)); }
        catch (Exception e) { where = parent == null ? "" : parent.getPath(); }
        String sub = (f.isDirectory() ? "Folder" : FileOps.size(f.length())) + " \u00b7 " + where;
        View note = noteBox("This cannot be undone.", f.isDirectory() ? "Deletes the folder and everything in it, for good."
                : "The file is removed from the car for good.");
        confirmV4("Delete " + f.getName() + "?", sub, MUTED, new View[] {note}, "Delete", null, BTN_DANGER, false, () -> {
            boolean ok = FileOps.deleteTree(f);
            addHistory((ok ? "\u2713 " : "\u2717 ") + "delete " + f.getPath());
            fileSay(ok ? "Deleted " + f.getName() : "Could not delete everything in " + f.getName(), ok ? OK : BAD);
            openDir(fileDir);
        }, 560);
    }

    private void copyFile(File src, File destDir, String destLabel) {
        fileSay("Copying " + src.getName() + "\u2026", MUTED);
        new Thread(() -> {
            String result;
            boolean ok;
            try {
                if (!destDir.isDirectory() && !destDir.mkdirs()) throw new java.io.IOException("Cannot create folder: " + destDir);
                File dest = FileOps.copyInto(src, destDir);
                result = "Copied to " + destLabel + " \u00b7 " + dest.getName();
                ok = true;
            } catch (Exception e) {
                result = "Copy failed: " + e.getMessage();
                ok = false;
            }
            final String text = result;
            final boolean success = ok;
            runOnUiThread(() -> { addHistory((success ? "\u2713 " : "\u2717 ") + text); openDir(fileDir); fileSay(text, success ? OK : BAD); });
        }).start();
    }

    /** MANAGE_EXTERNAL_STORAGE for this app only, set with appops through GMW and read back. */
    private void grantAllFiles() {
        if (!gmwUp) { fileSay("GMW not ready: try Open Android settings", BAD); fileNoGmw = true; return; }
        final String cmd = "appops set --user " + myUser() + " " + getPackageName() + " MANAGE_EXTERNAL_STORAGE allow";
        confirmAdb("Allow all-files access?",
                new String[] {"Lets EX5 Dev Tool read and write every file in this user's car storage and on USB drives."},
                null, null, cmd, "Allow", () -> {
            new Thread(() -> {
                boolean sent = false;
                try { sent = GmwClient.send(cmd); } catch (Exception ignored) { }
                boolean ok = false;
                for (int i = 0; sent && i < 12 && !ok; i++) { sleep(250); ok = hasAllFiles(); }
                final boolean granted = ok;
                runOnUiThread(() -> {
                    addHistory((granted ? "\u2713 " : "\u2717 ") + "all-files access");
                    openFilesPage();
                    fileSay(granted ? "Access granted" : "Not granted: try Open Android settings", granted ? OK : BAD);
                });
            }).start();
        });
    }

    // ---- Remote page (design/ui/v4/remote.html): header sentence, one big status card (state line, ring, one button per
    // state, Details), right column "Next session" (level + limit stepper) and "Recent requests". Tailcat tunnel + code gate.

    private static final long PAIR_MS = 60 * 1000L;
    private RemoteHost remoteHost;
    private RemoteCode remoteCode;
    private long remoteEnd;
    private boolean remoteNoLimit;
    private TextView remoteHeadStatus, remoteStateLine, remoteSub, remoteCodeText, remoteLeft, remoteCap, remoteDataV, remoteReqV,
            remoteCarId, remoteSteps, remoteLevelHint, limitValue, limitMinus, limitPlus;
    private View remoteLock, remoteStateDot, remoteStats, remoteDetails, remoteDetailsFold, remoteNextBox;
    private LinearLayout remoteStartBtn, remotePairBtn, remoteStopBtn;
    private TextView remoteOffBtn, remoteAdbBtn;
    private boolean adbListening, remoteDetailsOpen;
    private RingView remoteRing;
    private final TextView[] levelSegs = new TextView[3];
    private TextView bannerText, bannerExtend;
    private LinearLayout recentBox, bannerBox;
    private long remoteTotalMs;     // session length chosen at Start, ms; 0 = no limit
    private long bannerUntil, sinceShown = -1;
    private String bannerMsg = "";
    private String remoteNote;      // Starting..., errors, PIN refusals: shown under the state line for a few seconds
    private int remoteNoteColor = MUTED;
    private long remoteNoteUntil;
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

    private void remoteSay(String msg, int color) {
        remoteNote = msg;
        remoteNoteColor = color;
        remoteNoteUntil = System.currentTimeMillis() + 6000;
        paintRemote();
    }

    private void buildRemotePage(LinearLayout main) {
        main.setPadding(dp(24), dp(16), dp(24), dp(20));
        remoteHeadStatus = label("", 15, MUTED, false);
        main.addView(pageHeader("Remote", remoteHeadStatus));
        LinearLayout cols = row();
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, 0, 1f);
        gp.topMargin = dp(12);
        main.addView(cols, gp);

        // main status card
        LinearLayout c = column();
        c.setBackground(surface());
        c.setPadding(dp(22), dp(18), dp(22), dp(4));
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout state = row();
        state.setGravity(Gravity.CENTER_VERTICAL);
        remoteStateDot = new View(this);
        state.addView(remoteStateDot, new LinearLayout.LayoutParams(dp(12), dp(12)));
        remoteRadar = new LoadRadar(this, dp(56));   // in place of the dot while waiting for a PC (mock 7, PC icon)
        remoteRadar.setIcon(LoadRadarMath.Kind.PC);
        remoteRadar.setContentDescription("Waiting for a PC to pair");
        remoteRadar.setVisibility(View.GONE);
        state.addView(remoteRadar, new LinearLayout.LayoutParams(dp(56), dp(56)));
        remoteStateLine = label("", 26, TEXT, true);
        remoteStateLine.setSingleLine(true);
        remoteStateLine.setEllipsize(android.text.TextUtils.TruncateAt.END);
        state.addView(remoteStateLine, marginLeft(12));
        c.addView(state, new LinearLayout.LayoutParams(-2, -2));
        remoteSub = label("", 15, MUTED, false);
        remoteSub.setGravity(Gravity.CENTER);
        c.addView(remoteSub, topMargin(4));

        FrameLayout ringBox = new FrameLayout(this);
        remoteRing = new RingView(this);
        ringBox.addView(remoteRing, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout inner = column();
        inner.setGravity(Gravity.CENTER);
        remoteCap = cap("CODE");
        inner.addView(remoteCap);
        remoteCodeText = label("", 44, TEXT, true);
        remoteCodeText.setSingleLine(true);
        inner.addView(remoteCodeText);
        remoteLeft = label("", 14, MUTED, false);
        inner.addView(remoteLeft);
        for (int i = 0; i < inner.getChildCount(); i++) ((TextView) inner.getChildAt(i)).setGravity(Gravity.CENTER);
        ringBox.addView(inner, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, 0, 1f);
        rl.topMargin = dp(12);
        c.addView(ringBox, rl);
        // the code shrinks with the ring on a short window (the ring is square inside whatever height is left)
        ringBox.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            float side = Math.min(Math.min(r - l, b - t), dp(RING_MAX_DP));
            float px = Math.max(20 * density, side * 0.19f);
            if (Math.abs(ringCodePx - px) > 1) { ringCodePx = px; v.post(() -> fitCode(codeTarget)); }
        });

        LinearLayout stats = row();
        stats.addView(statCell("Data", true), new LinearLayout.LayoutParams(0, -2, 1f));
        stats.addView(statCell("Requests", false), new LinearLayout.LayoutParams(0, -2, 1f));
        remoteStats = stats;
        c.addView(stats, topMargin(10));
        bannerBox = buildBanner();
        c.addView(bannerBox, topMargin(10));
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.CENTER);
        remoteStartBtn = tagButton("Start Remote", "PIN", BTN_PRIMARY, false);
        remoteStartBtn.setOnClickListener(v -> requirePin(this::startRemote, remoteSink));
        remoteDots = LoadSpinner.dots(this);   // in the pressed button while Remote starts (mock 4)
        remoteDots.setDotSize(dp(6), dp(4), dp(5));
        remoteDots.setColors(ON_ACCENT, 0);
        remoteDots.setContentDescription("Starting Remote");
        remoteDots.setVisibility(View.GONE);
        remoteStartBtn.addView(remoteDots, 1, marginLeft(10));
        buttons.addView(remoteStartBtn);
        remotePairBtn = tagButton("Pair a new PC", "PIN", BTN_PRIMARY, false);
        remotePairBtn.setOnClickListener(v -> requirePin(this::showPairQr, remoteSink));
        buttons.addView(remotePairBtn);
        remoteAdbBtn = button("Open ADB page", false);
        remoteAdbBtn.setOnClickListener(v -> showPage(P_ADB));
        buttons.addView(remoteAdbBtn);   // never shown together with Pair
        remoteOffBtn = button("Turn off", false);
        remoteOffBtn.setOnClickListener(v -> confirmTurnOff());
        buttons.addView(remoteOffBtn, marginLeft(12));
        remoteStopBtn = tagButton("Stop Remote", "confirm", BTN_DANGER, false);
        remoteStopBtn.setOnClickListener(v -> confirmStop());
        buttons.addView(remoteStopBtn);
        c.addView(buttons, topMargin(12));
        LinearLayout.LayoutParams dv = new LinearLayout.LayoutParams(-1, 1);
        dv.topMargin = dp(14);
        c.addView(divider(), dv);
        TextView fold = foldToggle("Details \u00b7 Car ID, connection steps", false, () -> {
            remoteDetailsOpen = !remoteDetailsOpen;
            paintRemoteDetails();
        });
        remoteDetailsFold = fold;
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, dp(48));
        c.addView(fold, fl);
        LinearLayout det = row();
        det.setPadding(0, 0, 0, dp(12));
        LinearLayout idCol = column();
        idCol.addView(label("Car ID", 12, MUTED, false));
        remoteCarId = label("\u2014", 17, TEXT, true);
        remoteCarId.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        idCol.addView(remoteCarId, topMargin(2));
        det.addView(idCol);
        LinearLayout stepCol = column();
        stepCol.addView(label("Connection steps", 12, MUTED, false));
        remoteSteps = label("", 13, MUTED, false);
        stepCol.addView(remoteSteps, topMargin(4));
        det.addView(stepCol, withMarginLeft(0, -2, 1f, 28));
        remoteDetails = det;
        c.addView(det, new LinearLayout.LayoutParams(-1, -2));
        cols.addView(c, new LinearLayout.LayoutParams(0, -1, 1.4f));

        // right column: Next session, then Recent requests
        LinearLayout side = column();
        cols.addView(side, withMarginLeft(0, -1, 1f, 16));
        LinearLayout n = column();
        n.setBackground(surface());
        n.setPadding(dp(20), dp(14), dp(20), dp(12));
        n.addView(cap("NEXT SESSION"));
        LinearLayout seg = row();
        seg.setBackground(rounded(INSET, LINE, 16));
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (RemoteFilter.Level l : RemoteFilter.Level.values()) {
            TextView t = label(l.label, 14, MUTED, false);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setPadding(dp(4), 0, dp(4), 0);
            t.setOnClickListener(v -> chooseLevel(l));
            levelSegs[l.ordinal()] = t;
            seg.addView(t, new LinearLayout.LayoutParams(0, dp(48), l == RemoteFilter.Level.TEST ? 1.3f : 1f));
        }
        n.addView(seg, topMargin(10));
        LinearLayout lock = row();
        lock.setGravity(Gravity.CENTER_VERTICAL);
        lock.addView(new IconView(this, IC_LOCK, MUTED), new LinearLayout.LayoutParams(dp(14), dp(14)));
        lock.addView(label("Locked while Remote is on. Stop Remote to change it.", 13, MUTED, false), marginLeft(8));
        remoteLock = lock;
        n.addView(lock, topMargin(8));
        remoteLevelHint = label("", 15, TEXT, false);
        remoteLevelHint.setLineSpacing(0, 1.2f);
        n.addView(remoteLevelHint, topMargin(8));
        n.addView(label("Read only and Allow all ask for the PIN.", 13, MUTED, false), topMargin(4));
        LinearLayout.LayoutParams nd = new LinearLayout.LayoutParams(-1, 1);
        nd.topMargin = dp(12);
        n.addView(divider(), nd);
        LinearLayout lim = row();
        lim.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout lt = column();
        lt.addView(label("Session limit", 15, TEXT, false));
        lt.addView(label("Up to 2 h or none", 12, MUTED, false));
        lim.addView(lt, new LinearLayout.LayoutParams(0, -2, 1f));
        limitMinus = button("\u2212", false);
        limitMinus.setPadding(0, 0, 0, 0);
        limitMinus.setContentDescription("Shorter session limit");
        limitMinus.setOnClickListener(v -> stepLimit(-1));
        lim.addView(limitMinus, new LinearLayout.LayoutParams(dp(48), dp(48)));
        limitValue = label("", 17, TEXT, true);
        limitValue.setGravity(Gravity.CENTER);
        lim.addView(limitValue, new LinearLayout.LayoutParams(dp(96), -2));
        limitPlus = button("+", false);
        limitPlus.setPadding(0, 0, 0, 0);
        limitPlus.setContentDescription("Longer session limit");
        limitPlus.setOnClickListener(v -> stepLimit(1));
        lim.addView(limitPlus, new LinearLayout.LayoutParams(dp(48), dp(48)));
        n.addView(lim, topMargin(10));
        remoteNextBox = n;
        side.addView(n);

        LinearLayout rr = column();
        rr.setBackground(surface());
        rr.setPadding(dp(20), dp(14), dp(20), dp(8));
        rr.addView(cap("RECENT REQUESTS"));
        recentBox = column();
        rr.addView(recentBox, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, 0, 1f);
        rp.topMargin = dp(16);
        side.addView(rr, rp);
        clearRecent();
        paintLevels();
        paintLimit();
        paintRemoteDetails();
    }

    private static final int RING_MAX_DP = 250;
    private float ringCodePx;

    /** Big text in the ring: sized from the ring, smaller for words longer than a 6-digit code ("No limit"). */
    private void fitCode(String value) {
        float px = ringCodePx > 0 ? ringCodePx : 44 * density;
        if (value.length() > 7) px = px * 7f / value.length();
        if (Math.abs(remoteCodeText.getTextSize() - px) > 0.5f) remoteCodeText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
    }

    /** "Data" / "Requests" under the ring, connected only. */
    private LinearLayout statCell(String key, boolean data) {
        LinearLayout cell = column();
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.addView(label(key, 13, MUTED, false));
        TextView v = label("\u2014", 17, TEXT, true);
        cell.addView(v, wrapTop(2));
        if (data) remoteDataV = v; else remoteReqV = v;
        return cell;
    }

    private void paintRemoteDetails() {
        remoteDetails.setVisibility(remoteDetailsOpen ? View.VISIBLE : View.GONE);
        ((TextView) remoteDetailsFold).setText(remoteDetailsOpen ? "\u25be Details" : "\u25b8 Details \u00b7 Car ID, connection steps");
    }

    /** Level selector and limit stepper; dimmed with a lock line while Remote is on (a change would cut the session). */
    private void paintLevels() {
        if (levelSegs[0] == null) return;
        RemoteFilter.Level cfg = configuredLevel();
        boolean locked = remoteHost != null;
        for (RemoteFilter.Level l : RemoteFilter.Level.values()) {
            boolean sel = l == cfg;
            TextView t = levelSegs[l.ordinal()];
            t.setBackground(sel ? rounded(RAISED, ACCENT, 9) : null);   // blue = selected
            t.setTextColor(sel ? TEXT : MUTED);
            setUsable(t, !locked);
        }
        remoteLock.setVisibility(locked ? View.VISIBLE : View.GONE);
        remoteLevelHint.setText(RemoteText.levelHint(cfg));
        paintLimit();
    }

    private void stepLimit(int dir) {
        int m = remotePerms().getInt("limit", RemoteLimit.DEFAULT_MINUTES);
        if (remoteHost != null || !RemoteLimit.canStep(m, dir)) return;
        remotePerms().edit().putInt("limit", RemoteLimit.step(m, dir)).apply();   // saved at once, applies at the next Start
        paintLimit();
    }

    private void paintLimit() {
        if (limitValue == null) return;
        int m = remotePerms().getInt("limit", RemoteLimit.DEFAULT_MINUTES);
        boolean locked = remoteHost != null;
        limitValue.setText(RemoteLimit.label(m));
        limitValue.setTextColor(locked ? MUTED : TEXT);
        setUsable(limitMinus, !locked && RemoteLimit.canStep(m, -1));
        setUsable(limitPlus, !locked && RemoteLimit.canStep(m, 1));
    }

    private android.content.SharedPreferences remotePerms() {
        return getSharedPreferences("remote", MODE_PRIVATE);
    }

    private final java.util.function.Consumer<String> remoteSink = msg -> remoteSay(msg, BAD);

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
        LinearLayout empty = column();
        empty.setGravity(Gravity.CENTER);
        TextView t = label("No requests yet", 17, TEXT, false);
        t.setGravity(Gravity.CENTER);
        empty.addView(t);
        TextView s = label("What the PC asks for shows here, allowed or denied.", 13, MUTED, false);
        s.setGravity(Gravity.CENTER);
        empty.addView(s, topMargin(4));
        recentBox.addView(empty, new LinearLayout.LayoutParams(-1, -1));
    }

    /** One line per request, newest on top: time, request, Allowed (green) or Permission denied (amber). */
    private void addRecent(String name, boolean allowed, String reason) {
        if (recentBox == null) return;
        if ("empty".equals(recentBox.getTag())) { recentBox.removeAllViews(); recentBox.setTag(null); }
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(42));
        line.addView(label(new SimpleDateFormat("HH:mm", Locale.US).format(new Date()), 13, INK3, false), new LinearLayout.LayoutParams(dp(56), -2));
        TextView n = label(name, 15, TEXT, false);
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        line.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        line.addView(label(allowed ? "Allowed" : "Permission denied", 13, allowed ? OK : WARN, false), marginLeft(8));
        if (recentBox.getChildCount() > 0) recentBox.addView(divider(), 0);
        recentBox.addView(line, 0);
        while (recentBox.getChildCount() > 11) recentBox.removeViewAt(recentBox.getChildCount() - 1);   // 6 lines + 5 rules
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

    /** One line above the buttons: "+30 min" in the last 5 minutes, takeover / disconnected notes for a few seconds. */
    private LinearLayout buildBanner() {
        LinearLayout box = row();
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(14), dp(4), dp(6), dp(4));
        box.setBackground(rounded(INSET, LINE, 16));
        bannerText = label("", 14, TEXT, false);
        box.addView(bannerText, new LinearLayout.LayoutParams(0, -2, 1f));
        bannerExtend = button("+30 min", false);
        bannerExtend.setOnClickListener(v -> {
            RemoteHost h = remoteHost;
            if (h != null && h.sessionLevel() == RemoteFilter.Level.ALL) requirePin(this::extendSession, remoteSink);
            else extendSession();
        });
        box.addView(bannerExtend);
        box.setVisibility(View.GONE);
        return box;
    }

    private static String mb(long bytes) {
        return bytes < 1 << 20 ? (bytes >> 10) + " KB" : String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
    }

    private void paintBanner(boolean late, long leftMs, long now) {
        if (bannerBox == null) return;
        String msg = null;
        if (late) msg = "Ending in " + Math.max(1, (leftMs + 59_999) / 60_000) + " min";
        else if (now < bannerUntil) msg = bannerMsg;
        bannerBox.setVisibility(msg == null ? View.GONE : View.VISIBLE);
        if (msg != null) {
            bannerText.setText(msg);
            bannerText.setTextColor(late ? WARN : TEXT);
        }
        bannerExtend.setVisibility(late && canExtend() ? View.VISIBLE : View.GONE);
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

    // Remote loaders: dots in Start while the service and tunnel come up; radar while waiting for a PC
    private LoadSpinner remoteDots;
    private LoadRadar remoteRadar;
    private boolean remoteStarting;            // startRemote's thread runs
    private long remoteStartAt = -1;           // elapsedRealtime of the Start press; -1 = not starting
    private final SlowWatch remoteStartWatch = new SlowWatch(this::paintRemote);

    /** Page left: loaders stop; a start in progress keeps its clock for the slow sentence when the page comes back. */
    private void remoteLeave() {
        if (remoteDots == null) return;
        showLoader(remoteDots, false);
        showLoader(remoteRadar, false);
        remoteStartWatch.pause();
    }

    private void startRemote() {
        if (remoteHost != null || busy) return;
        busy = true;
        remoteStarting = true;
        remoteStartAt = SystemClock.elapsedRealtime();
        remoteStartWatch.startAt(remoteStartAt);   // 8 s: "No answer yet" (a start is never sent again)
        remoteSay("Starting\u2026", MUTED);
        new Thread(() -> {
            String err = null;
            RemoteHost h = new RemoteHost(getApplicationInfo().nativeLibraryDir + "/libtailcat.so", getFilesDir());
            RemoteCode rc = new RemoteCode();
            if (!RemoteHost.adbUp()) err = "Turn car ADB on first (ADB page)";
            else try { h.start(rc, this::configuredLevel, remoteEvents); } catch (Exception e) { err = "Remote failed: " + e.getMessage(); }
            final String fe = err;
            runOnUiThread(() -> {
                busy = false;
                remoteStarting = false;
                if (fe != null) { remoteSay(fe, BAD); return; }
                remoteHost = h;
                remoteCode = rc;
                int limit = remotePerms().getInt("limit", RemoteLimit.DEFAULT_MINUTES);
                remoteEnd = RemoteLimit.endMs(System.currentTimeMillis(), limit);
                remoteNoLimit = limit <= 0;
                remoteTotalMs = remoteNoLimit ? 0 : limit * 60_000L;
                remoteNote = null;
                addHistory("Remote on");
                paintRemote();
            });
        }).start();
    }

    /** remote-dlg-stop: the connected PC is dropped right away; red Stop Remote. */
    private void confirmStop() {
        RemoteHost h = remoteHost;
        if (h == null) return;
        RemoteGate.Session live = h.session();
        if (live == null) { confirmTurnOff(); return; }
        View note = noteBox("", "Anything it is running on the car stops. To come back, start Remote again; the PC then needs a new code.");
        confirmV4("Stop Remote?", (live.name == null ? "The PC" : live.name) + " will be disconnected right away.", TEXT,
                new View[] {note}, "Stop Remote", null, BTN_DANGER, false, () -> stopRemote(true), 560);
    }

    /** While waiting for a PC: a plain Turn off (no PIN: no PC to drop), with one confirm. */
    private void confirmTurnOff() {
        if (remoteHost == null) return;
        if (remoteHost.session() != null) { confirmStop(); return; }
        View note = noteBox("", "The code stops working and the tunnel closes. Start Remote again (PIN) to let a PC in.");
        confirmV4("Turn Remote off?", "No PC is connected.", TEXT, new View[] {note}, "Turn off", null, BTN_DANGER, false,
                () -> stopRemote(true), 560);
    }

    private void stopRemote(boolean log) {
        RemoteHost h = remoteHost;
        if (h == null) return;
        remoteHost = null;
        remoteCode = null;
        dismissPair();
        new Thread(h::stop).start();
        if (log) { addHistory("Remote off"); remoteNote = null; paintRemote(); }
    }

    private void paintRemote() {
        if (remoteHeadStatus == null) return;
        RemoteHost h = remoteHost;
        long now = System.currentTimeMillis();
        if (h != null && now >= remoteEnd) { stopRemote(true); h = null; }
        boolean on = h != null && h.address() != null && remoteCode != null;
        RemoteGate.Session session = on ? h.session() : null;
        boolean connected = session != null;
        long lockLeft = on && !connected ? h.lockedRemainingMs() : 0;
        RemoteText.State st = !on ? RemoteText.State.OFF : connected ? RemoteText.State.CONNECTED
                : lockLeft > 0 ? RemoteText.State.LOCKED : !adbListening ? RemoteText.State.ADB_OFF : RemoteText.State.WAITING;
        long left = remoteEnd - now;   // huge when there is no limit: never shown as minutes
        long min = remoteNoLimit ? 0 : Math.max(1, (left + 59999) / 60000);   // MAX_VALUE + slack would overflow
        long since = connected ? session.sinceMs : -1;
        if (since != sinceShown) {
            sinceShown = since;
            if (connected) clearRecent();
        }
        String name = connected ? session.name : null;
        String stopsAt = on && !remoteNoLimit ? new SimpleDateFormat("HH:mm", Locale.US).format(new Date(remoteEnd)) : "";
        remoteHeadStatus.setText(RemoteText.status(st, name, remoteNoLimit, stopsAt, min));
        remoteStateLine.setText(RemoteText.stateLine(st, name));
        int dot = st == RemoteText.State.CONNECTED ? OK : st == RemoteText.State.WAITING ? TEXT : st == RemoteText.State.OFF ? INK3 : BAD;
        remoteStateDot.setBackground(rounded(dot, dot, 6));
        boolean noteOn = remoteNote != null && (now < remoteNoteUntil || busy);
        if (!noteOn) remoteNote = null;
        String level = connected ? h.sessionLevel().label : "";
        String sinceText = connected ? new SimpleDateFormat("HH:mm", Locale.US).format(new Date(session.sinceMs)) : "";
        // starting: the start thread waits for the service and the tunnel address (RemoteHost.start blocks until then)
        boolean starting = remoteStarting;
        if (!starting && remoteStartAt >= 0) { remoteStartAt = -1; remoteStartWatch.stop(); }
        boolean here = currentPage == P_REMOTE;
        boolean slowStart = starting && remoteStartAt >= 0
                && LoadTiming.isSlow(LoadTiming.elapsed(remoteStartAt, SystemClock.elapsedRealtime()));
        String sub = noteOn ? remoteNote : RemoteText.subLine(st, level, sinceText, (lockLeft + 999) / 1000);
        int subColor = noteOn ? remoteNoteColor : MUTED;
        if (slowStart) { sub = LoadPlan.SLOW_SEND; subColor = WARN; }   // a start is never sent again
        remoteSub.setText(sub);
        remoteSub.setTextColor(subColor);
        boolean waiting = on && !connected;
        remoteStartBtn.setVisibility(on ? View.GONE : View.VISIBLE);
        if (starting) { remoteStartBtn.setEnabled(false); remoteStartBtn.setAlpha(1f); }   // dots show it is working
        else setUsable(remoteStartBtn, !busy);
        showLoader(remoteDots, starting && here);
        boolean pcWait = st == RemoteText.State.WAITING && here;
        remoteStateDot.setVisibility(pcWait ? View.GONE : View.VISIBLE);
        showLoader(remoteRadar, pcWait);
        remotePairBtn.setVisibility(waiting && st != RemoteText.State.ADB_OFF ? View.VISIBLE : View.GONE);
        remoteAdbBtn.setVisibility(st == RemoteText.State.ADB_OFF ? View.VISIBLE : View.GONE);
        remoteOffBtn.setVisibility(waiting ? View.VISIBLE : View.GONE);
        remoteStopBtn.setVisibility(connected ? View.VISIBLE : View.GONE);
        remoteStats.setVisibility(connected ? View.VISIBLE : View.GONE);
        if (connected) {
            long[] t = h.traffic();
            remoteDataV.setText("\u2193 " + mb(t[0]) + "  \u2191 " + mb(t[1]));
            remoteReqV.setText(RemoteText.requests(recentOk, recentDenied));
        }
        paintBanner(connected && !remoteNoLimit && left <= 5 * 60_000L, left, now);
        paintLevels();
        remoteCarId.setText(on ? RemoteIdentity.deviceId(h.address()) : "\u2014");
        paintSteps(adbListening, on, on && h.address() != null, connected);
        if (currentPage != P_REMOTE) return;
        String shown;
        switch (st) {
            case OFF:
                remoteCap.setVisibility(View.GONE);
                remoteCodeText.setTextColor(INK3);
                shown = "Off";
                fitCode(shown);
                setCodeText(shown);
                remoteLeft.setText("");
                remoteRing.setCode(0);
                return;
            case CONNECTED:
                remoteCap.setVisibility(View.VISIBLE);
                remoteCap.setText("TIME LEFT");
                remoteCodeText.setTextColor(OK);
                shown = remoteNoLimit ? "No limit" : min + " min";
                fitCode(shown);
                setCodeText(shown);
                remoteLeft.setText(remoteNoLimit ? "until you stop it" : "of " + RemoteLimit.label((int) (remoteTotalMs / 60_000L)));
                remoteRing.setArc(remoteNoLimit ? 1 : Math.max(0, left), remoteTotalMs, OK);
                return;
            case LOCKED:
                remoteCap.setVisibility(View.VISIBLE);
                remoteCap.setText("5 WRONG CODES");
                remoteCodeText.setTextColor(BAD);
                shown = "Locked";
                fitCode(shown);
                setCodeText(shown);
                remoteLeft.setText("new code in " + ((lockLeft + 999) / 1000) + " s");
                remoteRing.setArc(lockLeft, RemoteGate.LOCKOUT_MS, BAD);
                return;
            case ADB_OFF:
                remoteCap.setVisibility(View.VISIBLE);
                remoteCap.setText("CAR ADB");
                remoteCodeText.setTextColor(BAD);
                shown = "Off";
                fitCode(shown);
                setCodeText(shown);
                remoteLeft.setText("turn it on in the ADB page");
                remoteRing.setArc(1, 0, BAD);
                return;
            default:
                remoteCap.setVisibility(View.VISIBLE);
                remoteCap.setText("CODE");
                remoteCodeText.setTextColor(TEXT);
                String code = remoteCode.current(now);
                shown = code.substring(0, 3) + " " + code.substring(3);
                fitCode(shown);
                setCodeText(shown);
                long codeLeft = remoteCode.expiresInMs(now);
                remoteLeft.setText(((codeLeft + 999) / 1000) + " s left");
                remoteRing.setCode(codeLeft);
        }
    }

    /** Details: "✓ Car ADB  ✓ Code gate  ✓ Tunnel  ○ PC not connected", the ticks in green. */
    private void paintSteps(boolean adb, boolean gate, boolean tunnel, boolean pc) {
        String s = RemoteText.steps(adb, gate, tunnel, pc);
        SpannableStringBuilder b = new SpannableStringBuilder(s);
        for (int i = s.indexOf('\u2713'); i >= 0; i = s.indexOf('\u2713', i + 1))
            b.setSpan(new ForegroundColorSpan(OK), i, i + 1, 0);
        remoteSteps.setText(b);
    }

    private void dismissPair() {
        ticker.removeCallbacks(pairClose);
        Dialog d = pairDialog;
        pairDialog = null;
        dismissAnimated(d);
    }

    /** remote-dlg-pair: one-time pairing, the tailcat address only as a QR code (never as text), for 60 seconds. */
    private void showPairQr() {
        RemoteHost h = remoteHost;
        if (h == null || h.address() == null) return;
        final Bitmap bitmap;
        try { bitmap = qrBitmap(h.address(), 720); } catch (WriterException e) { remoteSay("Could not draw the QR: try again", BAD); return; }
        dismissPair();
        Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(22), dp(24), dp(20));
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(label("Scan with the PC pairing tool", 20, TEXT, true));
        box.addView(label("Pair once per PC. After that the PC only needs the code.", 15, MUTED, false), wrapTop(6));
        ImageView image = qrImage(bitmap);
        image.setBackground(rounded(Color.WHITE, Color.WHITE, 14));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(320), dp(320));
        ip.topMargin = dp(16);
        box.addView(image, ip);
        box.addView(label("Closes by itself in 60 s", 13, TEXT, false), wrapTop(10));
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        TextView stop = button("Stop Remote", false);
        stop.setOnClickListener(v -> stopRemote(true));
        buttons.addView(stop);
        buttons.addView(spacer());
        TextView close = button("Close", true);
        close.setOnClickListener(v -> dismissPair());
        buttons.addView(close);
        box.addView(buttons, topMargin(16));
        dialog.setOnDismissListener(d -> { image.setImageDrawable(null); ticker.removeCallbacks(pairClose); });
        pairDialog = dialog;
        showDialog(dialog, box, 560);
        ticker.postDelayed(pairClose, PAIR_MS);
    }

    // ---- Wi-Fi share ---------------------------------------------------------------------

    private final List<String> shareEvents = new ArrayList<>();
    private Dialog shareQrDialog;

    /** files-dlg-share-start: three plain bullets, one "Why the PIN?" box, then the PIN. A tap while on stops it. */
    private void toggleShare() {
        if (share != null && share.isRunning()) { share.stop("stopped by user"); return; }
        if (!hasAllFiles()) { fileSay("Allow file access first: Grant access in Car storage", WARN); return; }
        LinearLayout bullets = column();
        bullets.addView(iconLine("\u2022", INK3, "Anyone on the same Wi-Fi who has the link in the QR can download car and USB files."));
        bullets.addView(iconLine("\u2022", INK3, "Uploads go only into Received. Nothing can be deleted or overwritten."), topMargin(8));
        bullets.addView(iconLine("\u2022", INK3, "Saved logs are never shared."), topMargin(8));
        View why = noteBox("Why the PIN?", "Sharing opens the car's files to the local network. Each start makes a new link, "
                + "it stops after 15 min with no use, and 20 wrong links stop it at once.");
        confirmV4("Start Wi-Fi file sharing?", null, MUTED, new View[] {bullets, why}, "Start sharing", "PIN next", BTN_PRIMARY, false,
                () -> requirePin(this::startShare, msg -> fileSay(msg, BAD)), 600);
    }

    private void startShare() {
        computeRoots();
        Map<String, File> roots = new java.util.LinkedHashMap<>(fileRoots);
        roots.remove("inbox");
        roots.remove("logs");   // saved logs can be raw (VIN, places): never on the Wi-Fi share
        WebShare s = new WebShare(roots, inboxDir(), WebShare.newToken(), new WebShare.Listener() {
            @Override public void onEvent(String line) {
                runOnUiThread(() -> {
                    addHistory("Wi-Fi " + line);   // the event lines live in the history; the card shows the counts
                    shareEvents.add(line);
                    paintShare();
                    if (currentPage == P_FILES && "inbox".equals(fileRootId)) openDir(fileDir);
                });
            }
            @Override public void onStopped(String reason) {
                runOnUiThread(() -> { addHistory("Wi-Fi share stopped \u00b7 " + reason); paintShare(); });
            }
        });
        shareStarting = true;
        shareStartAt = SystemClock.elapsedRealtime();
        shareStartWatch.startAt(shareStartAt);   // 8 s: "No answer yet" (a start is never sent again)
        paintShare();
        new Thread(() -> {
            String error = null;
            int port = 0;
            try {
                try { port = s.start(WebShare.DEFAULT_PORT); } catch (java.net.BindException e) { port = s.start(0); }
            } catch (Exception e) { error = e.getMessage(); }
            final String err = error;
            final int bound = port;
            runOnUiThread(() -> {
                shareStarting = false;
                shareStartWatch.stop();
                if (err != null) { paintShare(); fileSay("Could not start sharing: " + err, BAD); return; }
                share = s;
                shareEvents.clear();
                addHistory("Wi-Fi share started \u00b7 port " + bound);
                paintShare();
                showShareQr();
            });
        }).start();
    }

    /** "192.0.2.20:8686" of the running share, or null when the car has no IPv4 address. */
    private String shareHost() {
        List<String> ips = NetInfo.localIpv4();
        if (share == null || ips.isEmpty()) return null;
        try {
            return NetInfo.addressOf(ips.get(0)) + ":" + share.port();
        } catch (Exception e) { return null; }
    }

    private String shareLink() {
        String host = shareHost();
        return host == null ? null : "http://" + host + "/?t=" + share.token();
    }

    /** Off: one line + Start sharing. On: address, counts, Show QR, Stop sharing. Dimmed without file access. */
    private void paintShare() {
        if (shareLine == null) return;
        boolean on = share != null && share.isRunning();
        shareState.setText(on ? "On" : "Off");
        shareState.setTextColor(on ? OK : MUTED);
        shareDot.setBackground(rounded(on ? OK : INK3, on ? OK : INK3, 4));
        if (on) {
            String host = shareHost();
            int[] c = FilesText.shareCounts(shareEvents);
            shareLine.setText((host == null ? "No car IP found" : host) + " \u00b7 " + FilesText.shareSummary(c[0], c[1])
                    + " \u00b7 stops after 15 min idle");
        } else if (shareStarting && shareStartWatch.slow()) {
            shareLine.setText(LoadPlan.SLOW_SEND);   // never started twice: the button stays off until the answer
        } else {
            shareLine.setText("Phones and PCs on the same Wi-Fi can download files and upload into Received");
        }
        shareLine.setTextColor(!on && shareStarting && shareStartWatch.slow() ? WARN : MUTED);
        shareStartBtn.setVisibility(on ? View.GONE : View.VISIBLE);
        if (shareStarting) { shareStartBtn.setEnabled(false); shareStartBtn.setAlpha(1f); }   // dots show it is working
        else setUsable(shareStartBtn, hasAllFiles());
        showLoader(shareDots, shareStarting && !on && currentPage == P_FILES);
        shareQrBtn.setVisibility(on ? View.VISIBLE : View.GONE);
        shareStopBtn.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on && shareQrDialog != null) { Dialog d = shareQrDialog; shareQrDialog = null; dismissAnimated(d); }
        paintFilesHead();
    }

    /** files-dlg-share-qr: QR on the left; link, what phones can do and when it stops on the right; Stop sharing + Close. */
    private void showShareQr() {
        if (share == null || !share.isRunning()) return;
        String link = shareLink();
        Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(22), dp(24), dp(20));
        box.addView(label("Wi-Fi sharing is on", 20, TEXT, true));
        box.addView(label("Scan with a phone on the same Wi-Fi, or type the link on a PC.", 15, MUTED, false), topMargin(6));
        LinearLayout body = row();
        if (link != null) {
            ImageView qr = new ImageView(this);
            qr.setBackground(rounded(Color.WHITE, Color.WHITE, 12));
            qr.setPadding(dp(12), dp(12), dp(12), dp(12));
            try { qr.setImageBitmap(qrBitmap(link, 480)); } catch (WriterException e) { qr.setImageDrawable(null); }
            body.addView(qr, new LinearLayout.LayoutParams(dp(232), dp(232)));
        }
        LinearLayout facts = column();
        String[][] rows = {
                {"Link", link == null ? "No car IP found: join a Wi-Fi first" : link},
                {"Phones can", "Download from car storage and USB \u00b7 upload into Received"},
                {"Stops", "After 15 min with no use, or when you press Stop"}};
        for (String[] r : rows) {
            facts.addView(label(r[0], 13, MUTED, false), r == rows[0] ? new LinearLayout.LayoutParams(-1, -2) : topMargin(14));
            TextView v = label(r[1], r == rows[0] ? 18 : 15, TEXT, r == rows[0]);
            facts.addView(v, topMargin(3));
        }
        body.addView(facts, withMarginLeft(0, -2, 1f, link == null ? 0 : 24));
        box.addView(body, topMargin(16));
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END);
        TextView stop = button("Stop sharing", false);
        stop.setOnClickListener(v -> { WebShare s = share; if (s != null) s.stop("stopped by user"); dismissAnimated(dialog); });
        buttons.addView(stop);
        TextView close = button("Close", true);
        close.setOnClickListener(v -> dismissAnimated(dialog));
        buttons.addView(close, marginLeft(10));
        box.addView(buttons, topMargin(18));
        shareQrDialog = dialog;
        dialog.setOnDismissListener(d -> { if (shareQrDialog == dialog) shareQrDialog = null; });
        showDialog(dialog, box, 720);
    }

    private void checkShareIdle() {
        WebShare s = share;
        if (s != null && s.isRunning() && System.currentTimeMillis() - s.lastUseMs() > SHARE_IDLE_MS)
            s.stop("idle for 15 minutes");
    }

    // ---- APK installer -------------------------------------------------------------------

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

    /**
     * files-dlg-install: the outcome first ("Update · Catfish Battery 1.6.3 → 1.6.4"), then an always-open "Check before
     * you install" block with the package and the full SHA-256 signer, one "How it installs" box, Install + PIN. A
     * different signer turns it into the clean uninstall + install (red, 3 s hold, then the PIN), as before.
     */
    private void installApk(File apk) {
        if (busy) return;
        if (!gmwUp) { apkSay("GMW not ready: wait for the root helper, then try again", BAD); fileNoGmw = true; return; }
        ApkFacts a = apkFacts(apk);
        if (a == null) { apkSay("Not a readable APK: " + apk.getName(), BAD); return; }
        final android.content.pm.PackageInfo info = a.info;
        boolean self = info.packageName.equals(getPackageName());
        boolean older = "downgrade".equals(a.cmp);
        String installedFull = installedSignerFull(info.packageName);
        String apkFull = apkSignerFull(apk);
        boolean differ = installedFull != null && apkFull != null && !installedFull.equals(apkFull);
        if (differ) {
            AppAdmin.Verdict v = cleanVerdict(info.packageName);
            if (v != AppAdmin.Verdict.OK) { apkSay(refusalText(v), BAD); return; }
        }
        LinearLayout outcome = row();
        outcome.setGravity(Gravity.CENTER_VERTICAL);
        int chipFg = older || differ ? BAD : a.cmp == null ? TEXT : OK;
        outcome.addView(chip(FilesText.outcome(a.cmp), chipFg, alpha(chipFg, 0x24)));
        outcome.addView(label(FilesText.versionStep(a.name, info.versionName, a.carVersion), 17, TEXT, false), marginLeft(12));
        outcome.addView(label("\u00b7 " + FileOps.size(apk.length()), 15, MUTED, false), marginLeft(8));

        LinearLayout check = column();
        check.addView(cap("CHECK BEFORE YOU INSTALL"));
        check.addView(kvLine("Package", info.packageName, TEXT, true), topMargin(10));
        String signer = apkFull == null ? "unknown (no readable signature)" : FilesText.splitFingerprint(apkFull, 16);
        String many = apkSigner(apk, 2);
        if (many.matches("\\d+ signers.*")) signer += "\n(first of " + many.substring(0, many.indexOf(' ')) + " signers)";
        check.addView(kvLine("Signer SHA-256", signer, TEXT, true), topMargin(6));
        String signerCheck;
        int signerColor;
        if (differ) { signerCheck = "Different signer: Android refuses this update"; signerColor = BAD; }
        else if (installedFull != null && apkFull != null) { signerCheck = "Same signer as the installed app"; signerColor = OK; }
        else if (a.carVersion == null) { signerCheck = "New app: nothing on the car to compare"; signerColor = MUTED; }
        else { signerCheck = "Cannot compare: a signer is not readable"; signerColor = WARN; }
        check.addView(kvLine("Signer check", signerCheck, signerColor, false), topMargin(6));
        if (older) check.addView(label("Older than the installed version: Android will refuse it (downgrade).", 14, WARN, false), topMargin(8));
        if (self) check.addView(label("This is Dev Tool itself: it closes during the update. Open it again after.", 14, WARN, false), topMargin(8));
        if (differ) {
            TextView d = label("Clean uninstall first: removes the app from users 0 and 11 with all its data, then installs this file.",
                    14, BAD, false);
            d.setLineSpacing(0, 1.2f);
            check.addView(d, topMargin(8));
        }
        View how = noteBox("How it installs:", "for user " + myUser() + " through the root helper; the install verifier is off "
                + "for the moment of the install, then restored. The app gets every permission it asks for, so install only files you trust.");
        if (differ) {
            confirmV4("Clean uninstall, then install " + apk.getName() + "?", null, MUTED, new View[] {outcome, check, how},
                    "Uninstall and install", "Hold 3 s \u00b7 PIN next", BTN_HARD, true,
                    () -> requirePin(() -> cleanThenInstall(apk, info), msg -> apkSay(msg, BAD)), 660);
        } else {
            confirmV4("Install " + apk.getName() + "?", null, MUTED, new View[] {outcome, check, how}, "Install", "PIN next",
                    BTN_PRIMARY, false, () -> requirePin(() -> runInstall(apk, info), msg -> apkSay(msg, BAD)), 660);
        }
    }

    /** Key on the left (fixed column), value on the right; mono for package names and hashes. */
    private LinearLayout kvLine(String key, String value, int color, boolean mono) {
        LinearLayout l = row();
        l.addView(label(key, 14, MUTED, false), new LinearLayout.LayoutParams(dp(136), -2));
        TextView v = label(value, mono ? 13 : 14, color, false);
        if (mono) v.setTypeface(Typeface.MONOSPACE);
        v.setLineSpacing(0, 1.15f);
        l.addView(v, new LinearLayout.LayoutParams(0, -2, 1f));
        return l;
    }

    private void apkSay(String text, int color) {
        if (filesHeadStatus != null) fileSay(text, color);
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
        final ApvpStream[] self = new ApvpStream[1];
        self[0] = new ApvpStream(ApvpStream.HOST, ApvpStream.PORT, apvpConfig, new ApvpStream.Listener() {
            @Override public void onReadings(List<ApvpCodec.Reading> readings) {
                if (self[0] != apvp) return;
                long now = System.currentTimeMillis();
                for (ApvpCodec.Reading r : readings) apvpSignals.update(r.id, r.id, 0, 0, r.display, now);
            }
            @Override public void onConnected(boolean connected) {
                if (self[0] != apvp) return;
                if (connected != apvpConnected) History.add(MainActivity.this, connected ? "APVP :40005 connected" : "APVP :40005 lost / not found");
                apvpConnected = connected;
                if (!connected) { apvpOpen = false; apvpSubscribed = false; }
                signalProgressChanged();
            }
        });
        self[0].setProgress(new ApvpStream.Progress() {
            @Override public void onOpen() { if (self[0] == apvp) { apvpOpen = true; signalProgressChanged(); } }
            @Override public void onSubscribed() { if (self[0] == apvp) { apvpSubscribed = true; signalProgressChanged(); } }
        });
        apvp = self[0];
        apvp.start();
    }

    // ---- Signals loader: terminal cursor while the stream is open and no signal has arrived yet --------------------

    private LoadCursor sigCursor;
    private LinearLayout sigWaitBox, sigSlow;
    private final List<String> sigCursorShown = new ArrayList<>();
    private boolean sigWaiting, sigErrShown;
    private final SlowWatch sigWatch = new SlowWatch(() -> paintSignalCursor());

    /** Stream thread: a progress point changed; the cursor follows on the UI thread (the 1 s tick would too). */
    private void signalProgressChanged() {
        ticker.post(() -> { if (currentPage == P_SIGNALS) paintSignalCursor(); });
    }

    /**
     * Cursor lines from the real progress points (LoadPlan.signalLines), appended without rebuilding; removed on the
     * first row, an error sentence, ADAPT, or page leave. One 8 s timer; Retry re-opens the same stream (read-only).
     */
    private void paintSignalCursor() {
        if (sigCursor == null) return;
        boolean open = apvpMode ? apvpOpen : vhalOpen;
        boolean subscribed = apvpMode ? apvpSubscribed : vhalSubscribed;
        ApvpConfig cfg = apvpConfig;
        boolean wait = currentPage == P_SIGNALS && !adaptMode && open && store().size() == 0 && !sigErrShown;
        if (wait) {
            List<String> want = LoadPlan.signalLines(apvpMode, apvpMode && cfg != null ? cfg.signals.size() : 0, open, subscribed);
            int from = LoadPlan.cursorAddFrom(sigCursorShown, want);
            if (from < 0) { sigCursor.clear(); sigCursorShown.clear(); from = 0; }
            for (int i = from; i < want.size(); i++) { sigCursor.addOk(want.get(i)); sigCursorShown.add(want.get(i)); }
            if (!sigWaiting) { sigWaiting = true; sigWatch.start(); }
        } else if (sigWaiting || sigCursor.getLineCount() > 0) {
            sigWaiting = false;
            sigWatch.stop();
            sigCursor.clear();
            sigCursorShown.clear();
        }
        sigWaitBox.setVisibility(wait ? View.VISIBLE : View.GONE);
        sigSlow.setVisibility(wait && sigWatch.slow() ? View.VISIBLE : View.GONE);
        showLoader(sigCursor, wait);
    }

    /** Retry after 8 s with no signal: re-opens the stream of the current source (the same read-only load). */
    private void signalRetry() {
        if (apvpMode) {
            ApvpStream old = apvp;
            apvp = null;
            if (old != null) old.stop();
            apvpConnected = false;
            apvpOpen = apvpSubscribed = false;
            startApvp();
        } else {
            VhalStream old = vhal;
            vhal = null;
            if (old != null) old.stop();
            vhalConnected = false;
            drive.onConnected(false);   // the replaced stream's own "lost" is ignored
            vhalOpen = vhalSubscribed = false;
            startVhal();
        }
        sigWaiting = false;
        sigWatch.stop();
        updateSignalPage();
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
        } else if (!adaptMode && !apvpMode && !vhalConnected && !vhalOpen && st.size() == 0) {   // open: the cursor shows it
            err = "No VHAL values: the car's VHAL service (:40004) is not reachable here. It reconnects by itself.";
        }
        signalErrorBox.setVisibility(err == null ? View.GONE : View.VISIBLE);
        if (err != null) {
            if (!err.contentEquals(signalErrorText.getText())) signalErrorText.setText(err);
            signalErrorText.setTextColor(errColor);
        }
        signalErrorRetry = retry;
        signalErrorAction.setVisibility(retry == null ? View.GONE : View.VISIBLE);
        sigErrShown = err != null;
        paintSignalCursor();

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
        final LoadSkeleton chip = valueChip(56, 20);   // until the first root stats of a visit

        CoreCell(String name) {
            box.addView(label(name, 13, MUTED, false));
            pct.setSingleLine(true);
            box.addView(pct, topMargin(2));
            chip.setVisibility(View.GONE);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(56), dp(20));
            cl.topMargin = dp(5);
            cl.bottomMargin = dp(2);
            box.addView(chip, cl);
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
        cpu.setBackground(surface());
        cpu.setPadding(dp(22), dp(16), dp(22), dp(4));
        cpu.addView(cap("PROCESSOR"));
        LinearLayout big = row();
        cpuBig = label("n/a", 40, TEXT, true);
        big.addView(cpuBig);
        cpuBigChip = valueChip(96, 36);   // until the first root stats
        cpuBigChip.setVisibility(View.GONE);
        LinearLayout.LayoutParams cbl = new LinearLayout.LayoutParams(dp(96), dp(36));
        cbl.topMargin = dp(10);
        big.addView(cpuBigChip, cbl);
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
        sysTrace = new LoadTrace(this, ACCENT, LINE);   // draws itself in the graph area until the first root stats
        sysTrace.setContentDescription("Waiting for the first processor sample");
        sysTrace.setVisibility(View.GONE);
        area.addView(sysTrace, new FrameLayout.LayoutParams(-1, -1));
        sysSlow = slowNote(SysFormat.SYS_SLOW, false, this::sysRetry);
        sysSlow.setBackgroundColor(PANEL);
        sysSlow.setVisibility(View.GONE);
        area.addView(sysSlow, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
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
        mem.setBackground(surface());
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
        gn.setBackground(surface());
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
        gpuBigChip = valueChip(64, 24);
        gpuBigChip.setVisibility(View.GONE);
        LinearLayout.LayoutParams gbl = new LinearLayout.LayoutParams(dp(64), dp(24));
        gbl.topMargin = dp(6);
        gv.addView(gpuBigChip, gbl);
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

    private LoadTrace sysTrace;
    private LoadSkeleton cpuBigChip, gpuBigChip;
    private LinearLayout sysSlow;
    private boolean sysGotFirst, corePlaceholders;   // first root report of this visit; placeholder core cells shown
    private final SlowWatch sysWatch = new SlowWatch(this::paintSysLoad);

    /** Until the first root stats: trace in the CPU graph, chips in the root-fed numbers and core cells; 8 s note. */
    private void paintSysLoad() {
        if (sysTrace == null) return;
        String err = sysRunner == null ? null : sysRunner.error;
        boolean wait = cpuRing != null && !sysGotFirst && err == null;
        showLoader(sysTrace, wait && !cpuDetailsOn);
        if (!cpuDetailsOn) cpuGraph.setVisibility(wait ? View.INVISIBLE : View.VISIBLE);
        // the 8 s note while the first read runs, and the same note with Retry once a read failed (header: "retrying")
        String note = cpuRing == null ? null : SysFormat.systemNote(wait && sysWatch.slow(), err);
        if (note != null) {
            TextView noteText = (TextView) sysSlow.getChildAt(0);
            if (!note.contentEquals(noteText.getText())) noteText.setText(note);
        }
        sysSlow.setVisibility(note != null ? View.VISIBLE : View.GONE);
        cpuBig.setVisibility(wait ? View.GONE : View.VISIBLE);
        showLoader(cpuBigChip, wait);
        gpuBig.setVisibility(wait ? View.GONE : View.VISIBLE);
        showLoader(gpuBigChip, wait);
        if (wait && coreCellViews.isEmpty() && !corePlaceholders) {
            // first visit: the cells are built from the report; until then one chip cell per core the system reports
            int n = Math.max(1, Math.min(12, Runtime.getRuntime().availableProcessors()));
            coreCells.removeAllViews();
            for (int i = 0; i < n; i++) {
                LinearLayout b = column();
                b.addView(valueChip(44, 12), new LinearLayout.LayoutParams(dp(44), dp(12)));
                LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(dp(56), dp(20));
                vl.topMargin = dp(8);
                b.addView(valueChip(56, 20), vl);
                coreCells.addView(b, withMarginLeft(0, -2, 1f, i == 0 ? 0 : 12));
            }
            corePlaceholders = true;
        } else if (!wait && corePlaceholders) {
            if (coreCellViews.isEmpty()) coreCells.removeAllViews();   // real cells replaced them already otherwise
            corePlaceholders = false;
        }
        for (CoreCell c : coreCellViews.values()) {
            c.pct.setVisibility(wait ? View.GONE : View.VISIBLE);
            showLoader(c.chip, wait);
        }
    }

    /** Retry: a fresh runner sends the root stats script on the next 1 s beat (the old one waits 8 s between starts). */
    private void sysRetry() {
        sysRunner = null;
        sysWatch.start();
        paintSysLoad();
    }

    /** Page shown: fresh in-memory history (nothing is kept while the page is hidden). */
    private void sysOpen() {
        if (cpuRing != null) return;
        sysGotFirst = false;
        sysWatch.start();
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
        sysWatch.stop();
        sysSlow.setVisibility(View.GONE);
        showLoader(sysTrace, false);
        showLoader(cpuBigChip, false);
        showLoader(gpuBigChip, false);
        cpuBig.setVisibility(View.VISIBLE);
        gpuBig.setVisibility(View.VISIBLE);
        for (CoreCell c : coreCellViews.values()) { c.pct.setVisibility(View.VISIBLE); showLoader(c.chip, false); }
        if (corePlaceholders) { if (coreCellViews.isEmpty()) coreCells.removeAllViews(); corePlaceholders = false; }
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
        if (!sysGotFirst) { sysGotFirst = true; sysWatch.stop(); }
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
        paintSysLoad();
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
        card.setBackground(surface());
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
        // before the first root stats: skeleton rows over the (empty) list; the 8 s note pins to the bottom
        FrameLayout listFrame = new FrameLayout(this);
        listFrame.addView(list, new FrameLayout.LayoutParams(-1, -1));
        taskSkeleton = listSkeleton(6);
        FrameLayout.LayoutParams skl = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        skl.leftMargin = dp(12);
        skl.rightMargin = dp(12);
        skl.topMargin = dp(14);
        listFrame.addView(taskSkeleton, skl);
        taskSlow = slowNote("Root stats are slow \u00b7 still trying", false, this::tasksRetry);
        taskSlow.setBackgroundColor(PANEL);
        taskSlow.setPadding(dp(12), dp(6), dp(12), dp(6));
        taskSlow.setVisibility(View.GONE);
        listFrame.addView(taskSlow, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        card.addView(listFrame, new LinearLayout.LayoutParams(-1, 0, 1f));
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

    private LoadSkeleton taskSkeleton;
    private LinearLayout taskSlow;
    private boolean taskGotFirst;                  // a root sample arrived since the page opened
    private final SlowWatch taskWatch = new SlowWatch(this::paintTasksLoad);

    /** Skeleton rows until the first root stats of this visit; the 8 s note with one Retry (read-only). */
    private void paintTasksLoad() {
        if (taskSkeleton == null) return;
        String err = taskRunner == null ? null : taskRunner.error;
        boolean wait = tasksVisible && taskCur == null && !taskGotFirst && err == null;
        showLoader(taskSkeleton, wait);
        taskSlow.setVisibility(wait && taskWatch.slow() ? View.VISIBLE : View.GONE);
    }

    /** Retry: a fresh runner sends the root stats script on the next 1 s beat (the old one waits 8 s between starts). */
    private void tasksRetry() {
        taskRunner = null;
        taskWatch.start();
        paintTasksLoad();
    }

    private void tasksOpen() {
        if (tasksVisible) return;
        tasksVisible = true;
        taskGotFirst = false;
        taskWatch.start();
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
        taskWatch.stop();
        showLoader(taskSkeleton, false);
        if (taskSlow != null) taskSlow.setVisibility(View.GONE);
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
        if (!taskGotFirst) { taskGotFirst = true; taskWatch.stop(); }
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
            paintTasksLoad();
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
        paintTasksLoad();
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
    private TextView riskyHead, riskyRebootLine, riskyAdbdMsg, riskyRebootMsg, riskyDetailsToggle;
    private TextView riskyAdbdWireless, riskyAdbdPort, riskyUptime;
    private LinearLayout riskyAdbdButton, riskyRebootButton, riskyDetails;
    private android.graphics.drawable.ClipDrawable riskyFill;
    private ValueAnimator riskyFillAnim;
    private Boolean riskyStayOn;          // persist.adb.tcp.port set; null until read
    private int riskyMsgRow;              // which row the result line goes under: 0 adbd, 1 reboot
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
        riskyFillRun(false);
        riskyLabel(riskyRebootButton).setText("Hold to reboot");
        confirmReboot();
    };

    // ---- Loaders (design/ui/v4/loading): shared helpers -------------------------------------
    // Loader views drive one animator each and stop by themselves when detached or hidden; the page also stops them
    // when the data arrives, when it is left, and in onPause. The 8 s rule is one postDelayed per load (SlowWatch).

    /** One 8 s timer per load (LoadTiming): a single postDelayed, cancelled when the data arrives or the page leaves. */
    private final class SlowWatch {
        private final Runnable onSlow;
        private final long slowAfter;   // LoadTiming.slowAfterMs: 8 s, or the limit of a visible countdown
        private long startedAt = -1;   // SystemClock.elapsedRealtime() when the load began; -1 = no load
        private final Runnable fire = new Runnable() {
            @Override public void run() { if (startedAt >= 0) onSlow.run(); }
        };

        SlowWatch(Runnable onSlow) { this(onSlow, 0L); }

        /** For a job with a visible countdown that runs to {@code visibleLimitMs}: slow only after that limit. */
        SlowWatch(Runnable onSlow, long visibleLimitMs) {
            this.onSlow = onSlow;
            this.slowAfter = LoadTiming.slowAfterMs(visibleLimitMs);
        }

        void start() { startAt(SystemClock.elapsedRealtime()); }

        /** Arms the timer for a load that began at {@code t}; a load already past 8 s turns slow at once. */
        void startAt(long t) {
            ticker.removeCallbacks(fire);
            startedAt = t;
            ticker.postDelayed(fire, LoadTiming.msUntilSlow(elapsed(), slowAfter));
        }

        void stop() { ticker.removeCallbacks(fire); startedAt = -1; }

        /** Page left while the job goes on (a USB move): no callback, the start time stays for {@link #startAt}. */
        void pause() { ticker.removeCallbacks(fire); }

        long elapsed() { return startedAt < 0 ? 0 : LoadTiming.elapsed(startedAt, SystemClock.elapsedRealtime()); }

        boolean slow() { return startedAt >= 0 && LoadTiming.isSlow(elapsed(), slowAfter); }
    }

    /** Shows or hides a loader view and starts or stops its animation (only while the activity is resumed). */
    private void showLoader(View v, boolean on) {
        if (v == null) return;
        int vis = on ? View.VISIBLE : View.GONE;
        if (v.getVisibility() != vis) v.setVisibility(vis);
        runLoader(v, on && resumed);
    }

    private static void runLoader(View v, boolean run) {
        if (v instanceof LoadSpinner) { if (run) ((LoadSpinner) v).start(); else ((LoadSpinner) v).stop(); }
        else if (v instanceof LoadSkeleton) { if (run) ((LoadSkeleton) v).start(); else ((LoadSkeleton) v).stop(); }
        else if (v instanceof LoadLine) { if (run) ((LoadLine) v).start(); else ((LoadLine) v).stop(); }
        else if (v instanceof LoadTrace) { if (run) ((LoadTrace) v).start(); else ((LoadTrace) v).stop(); }
        else if (v instanceof LoadRadar) { if (run) ((LoadRadar) v).start(); else ((LoadRadar) v).stop(); }
        else if (v instanceof LoadCountdown) { if (run) ((LoadCountdown) v).start(); else ((LoadCountdown) v).stop(); }
        else if (v instanceof LoadSteps) { if (run) ((LoadSteps) v).start(); else ((LoadSteps) v).stop(); }
        else if (v instanceof LoadCursor) { if (run) ((LoadCursor) v).start(); else ((LoadCursor) v).stop(); }
    }

    /** The long-lived loaders of every page (value chips inside tiles are rebuilt per paint). */
    private List<View> pageLoaders() {
        List<View> l = new ArrayList<>();
        View[] base = {appsSteps, appsSkeleton, appsLine, appsIntSpin, appsUsbSpin, appsMove == null ? null : appsMove.ring,
                usbDialogMove == null ? null : usbDialogMove.ring, usbRadar, taskSkeleton, sysTrace, cpuBigChip, gpuBigChip,
                sigCursor, logCursor, adbLine, adbStateChip, adbAddrChip, remoteDots, remoteRadar,
                fileSkeleton, fileLine, shareDots, riskyAdbdDots, riskyRebootDots};
        for (View v : base) if (v != null) l.add(v);
        l.addAll(aboutChips.values());
        for (CoreCell c : coreCellViews.values()) l.add(c.chip);
        return l;
    }

    private void pausePageLoaders() { for (View v : pageLoaders()) runLoader(v, false); }

    private void resumePageLoaders() { for (View v : pageLoaders()) runLoader(v, v.getVisibility() == View.VISIBLE); }

    private static void detach(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    /** Value placeholder (LoadSkeleton chip) in the app's dp. */
    private LoadSkeleton valueChip(int wDp, int hDp) {
        LoadSkeleton c = LoadSkeleton.chip(this, dp(wDp), dp(hDp), RAISED);
        c.setCornerRadius(dp(6));
        return c;
    }

    /** Small ring spinner in place of a header number. */
    private LoadSpinner smallSpinner(int color) {
        LoadSpinner sp = LoadSpinner.ring(this);
        sp.setRingSize(dp(18), dp(3));
        sp.setColors(color, RAISED_LINE);
        sp.setContentDescription("Reading");
        sp.setVisibility(View.GONE);
        return sp;
    }

    private LoadSkeleton listSkeleton(int rows) {
        LoadSkeleton sk = new LoadSkeleton(this, RAISED);
        sk.setRows(rows);
        sk.setRowSizes(dp(36), dp(12), dp(11), dp(7), dp(9), dp(46), dp(11), dp(14));
        sk.setCornerRadius(dp(8));
        sk.setVisibility(View.GONE);
        return sk;
    }

    /**
     * The 8 s note: a sentence in the warning colour and, only for a read-only load, one Retry that re-runs the load.
     * A state-changing send never gets one (LoadTiming.mayRetry).
     */
    private LinearLayout slowNote(String text, boolean changesState, Runnable retry) {
        LinearLayout r = row();
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = label(text, 13, WARN, false);
        t.setMaxLines(2);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        if (retry != null && LoadTiming.mayRetry(changesState)) {
            TextView b = button("Retry", false);
            b.setOnClickListener(v -> retry.run());
            r.addView(b, marginLeft(10));
        }
        return r;
    }

    /** USB move in progress: countdown ring (90 s limit, USB green) and the sentence, where the result line appears. */
    private final class MoveRow {
        final LinearLayout box = row();
        final LoadCountdown ring = new LoadCountdown(MainActivity.this, dp(56));
        final TextView text = label("", 15, TEXT, false);
        final TextView sub = label("", 13, MUTED, false);

        MoveRow() {
            box.setGravity(Gravity.CENTER_VERTICAL);
            box.setPadding(0, dp(8), 0, 0);
            ring.setLimitMs(USB_MOVE_WAIT_MS);
            ring.setColors(RAISED_LINE, USB_OK, TEXT);
            ring.setVisibility(View.GONE);
            box.addView(ring, new LinearLayout.LayoutParams(dp(56), dp(56)));
            LinearLayout col = column();
            text.setMaxLines(2);
            text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sub.setMaxLines(2);
            col.addView(text);
            col.addView(sub);
            box.addView(col, withMarginLeft(0, -2, 1f, 14));
            box.setVisibility(View.GONE);
        }
    }

    // Apps page loaders
    private boolean appsLoading;                     // reloadApps runs until the list arrives or fails
    private boolean appsLoadHelper, appsLoadUsbStarted, appsLoadUsbDone;   // real progress points of that load
    private LoadSteps appsSteps;
    private LoadSkeleton appsSkeleton;
    private LoadLine appsLine;                       // refresh with old rows on screen
    private LinearLayout appsRefreshSlow;
    private LoadSpinner appsIntSpin, appsUsbSpin;
    private boolean usbReading;                      // a USB status read runs
    private MoveRow appsMove, usbDialogMove;
    private long usbMoveStartedAt = -1;              // elapsedRealtime of the running move; -1 = none
    private String usbMoveText = "";
    private LoadRadar usbRadar;
    private final SlowWatch appsListWatch = new SlowWatch(() -> { if (appsAll.isEmpty()) paintApps(); else paintAppsLoad(); });
    private final SlowWatch appsDetailWatch = new SlowWatch(this::paintAppsDetail, APPS_DETAIL_WAIT_MS);   // not before its 10 s wait
    private final SlowWatch usbStatusWatch = new SlowWatch(() -> { paintAppsDetail(); usbPaintDialog(); });
    private final SlowWatch usbMoveWatch = new SlowWatch(this::paintMoveRows, USB_MOVE_WAIT_MS);

    private void buildAppsPage(LinearLayout main) {
        main.setPadding(dp(24), dp(16), dp(24), dp(20));
        appsHeadStatus = label("", 15, MUTED, false);
        LinearLayout head = pageHeader("Apps", appsHeadStatus);
        // storage as two header buttons (design/ui/v4/apps.html): the breakdown and the USB tools open on tap
        appsIntPct = label("\u2026", 17, TEXT, true);
        appsIntMini = miniBar();
        appsIntSpin = smallSpinner(ACCENT);
        LinearLayout intBtn = storeButton("Internal", appsIntPct, appsIntSpin, appsIntMini, RAISED_LINE);
        intBtn.setOnClickListener(v -> showStorageDialog());
        head.addView(intBtn, marginLeft(12));
        appsUsbVal = label("\u2026", 17, MUTED, true);
        appsUsbMini = miniBar();
        appsUsbSpin = smallSpinner(USB_OK);
        LinearLayout usbBtn = storeButton("USB drive", appsUsbVal, appsUsbSpin, appsUsbMini, alpha(USB_OK, 0x55));
        usbBtn.setOnClickListener(v -> usbShowDialog());
        head.addView(usbBtn, marginLeft(12));
        main.addView(head);

        LinearLayout body = row();
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, 0, 1f);
        bl.topMargin = dp(12);
        main.addView(body, bl);

        // list card: search, one filter selector + one sort toggle, then one row per app
        LinearLayout list = column();
        list.setBackground(surface());
        list.setPadding(dp(14), dp(16), dp(14), dp(8));
        appsLine = new LoadLine(this, LINE, ACCENT, dp(3));
        appsLine.setVisibility(View.GONE);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, dp(3));
        ll.topMargin = -dp(10);   // sits in the card's top padding: nothing below moves when it shows
        ll.bottomMargin = dp(7);
        list.addView(appsLine, ll);
        appsRefreshSlow = slowNote("Refresh is taking long \u00b7 values may be old", false, this::appsRetryLoad);
        appsRefreshSlow.setVisibility(View.GONE);
        LinearLayout.LayoutParams rsl = new LinearLayout.LayoutParams(-1, -2);
        rsl.bottomMargin = dp(8);
        list.addView(appsRefreshSlow, rsl);
        appsSteps = new LoadSteps(this);
        appsSteps.setSteps(LoadPlan.APPS_STEPS);
        appsSteps.setSizes(dp(22), dp(2), dp(12), dp(12));
        appsSteps.setTextSizePx(15 * density);
        appsSteps.setVisibility(View.GONE);
        appsSkeleton = listSkeleton(5);
        appsSearch = new EditText(this);
        appsSearch.setSingleLine(true);
        appsSearch.setHint("Search name or package");
        appsSearch.setHintTextColor(INK3);
        appsSearch.setTextColor(TEXT);
        appsSearch.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 15 * density);
        appsSearch.setBackground(rounded(INSET, LINE, 16));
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
        detail.setBackground(surface());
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
        appsMove = new MoveRow();
        detail.addView(appsMove.box, new LinearLayout.LayoutParams(-1, -2));
        detail.addView(appsMsg);
        appsActionsBox = column();
        detail.addView(appsActionsBox, new LinearLayout.LayoutParams(-1, -2));
        body.addView(detail, withMarginLeft(0, -1, 1f, 16));
    }

    /** Header storage button: name, percent, a 64 dp mini bar and a chevron; 48 dp tall. */
    private LinearLayout storeButton(String name, TextView value, LoadSpinner spin, LinearLayout mini, int edge) {
        LinearLayout b = row();
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(16), 0, dp(14), 0);
        b.setMinimumHeight(dp(48));
        b.setBackground(rounded(RAISED, edge, 12));
        b.addView(label(name, 13, MUTED, false));
        value.setSingleLine(true);
        b.addView(value, marginLeft(10));
        b.addView(spin, marginLeft(10));   // while the number is still being read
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
            if (on) line.setBackground(rounded(0xff254869, 0xff396286, 12));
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
        main.setPadding(dp(24), dp(16), dp(24), dp(16));
        riskyHead = label("", 15, MUTED, false);
        main.addView(pageHeader("Risky actions", riskyHead));

        // main card (design/ui/v4/risky.html): two action rows, the Details fold and one line naming the other pages
        LinearLayout card = column();
        card.setBackground(surface());
        card.setPadding(dp(22), dp(4), dp(22), dp(4));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, 0, 1f);
        cl.topMargin = dp(12);
        main.addView(card, cl);

        riskyAdbdMsg = label("", 13, MUTED, false);
        riskyAdbdButton = tagButton("Restart", "P \u00b7 PIN", BTN_DANGER, false);
        riskyAdbdButton.setGravity(Gravity.CENTER);
        riskyAdbdButton.setOnClickListener(v -> restartAdbd());
        riskyAdbdDots = riskyDots(riskyAdbdButton, "Restarting adbd");
        card.addView(riskyRow(IC_RESTART, "Restart adbd",
                label("Every adb link drops for a few seconds, then wireless ADB comes back by itself.", 14, MUTED, false),
                riskyAdbdMsg, riskyAdbdButton), new LinearLayout.LayoutParams(-1, 0, 1f));
        card.addView(divider(), new LinearLayout.LayoutParams(-1, 1));

        riskyRebootLine = label(RiskyText.rebootLine(null), 14, MUTED, false);
        riskyRebootMsg = label("", 13, MUTED, false);
        riskyRebootButton = tagButton("Hold to reboot", "3 s \u00b7 P \u00b7 PIN", BTN_DANGER, false);
        riskyRebootButton.setGravity(Gravity.CENTER);
        // the button fills left to right while held (risky.md proposal); the fill is only a cue, the timer decides
        riskyFill = new android.graphics.drawable.ClipDrawable(rounded(alpha(BAD, 0x40), alpha(BAD, 0x40), 12),
                Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        riskyRebootButton.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[] {
                rounded(RAISED, alpha(BAD, 0x77), 12), riskyFill}));
        riskyRebootButton.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    // a touch listener runs on a disabled view too: no hold while a risky send is out or after a reboot went
                    if (!riskySend.mayStart(RiskySend.REBOOT)) { riskyHoldStarted = false; return true; }
                    riskyMsgRow = 1;
                    riskyHoldStarted = drive.parked();
                    if (!riskyHoldStarted) {
                        riskySay("Reboot needs gear P (now: " + drive.describe() + ")", BAD);
                        return true;
                    }
                    riskyHoldFired = false;
                    riskyHolding = true;
                    riskyLabel(riskyRebootButton).setText("Keep holding\u2026");
                    riskyFillRun(true);
                    ticker.postDelayed(riskyHold, REBOOT_HOLD_MS);
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    ticker.removeCallbacks(riskyHold);
                    riskyHolding = false;
                    riskyFillRun(false);
                    riskyLabel(riskyRebootButton).setText(drive.parked() ? "Hold to reboot" : "Needs gear P");
                    if (riskyHoldStarted && !riskyHoldFired && ev.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                        riskySay("Hold for 3 s to reboot", MUTED);
                    }
                    return true;
                default:
                    return false;
            }
        });
        riskyRebootDots = riskyDots(riskyRebootButton, "Sending the reboot");
        card.addView(riskyRow(IC_POWER, "Reboot head unit", riskyRebootLine, riskyRebootMsg, riskyRebootButton),
                new LinearLayout.LayoutParams(-1, 0, 1f));
        card.addView(divider(), new LinearLayout.LayoutParams(-1, 1));

        LinearLayout foot = row();
        foot.setGravity(Gravity.CENTER_VERTICAL);
        riskyDetailsToggle = foldToggle("Details", false, this::toggleRiskyDetails);
        foot.addView(riskyDetailsToggle, new LinearLayout.LayoutParams(-2, dp(48)));
        SpannableStringBuilder where = new SpannableStringBuilder();
        span(where, "Install APK, Clean uninstall and Install verification keep their guards on ", MUTED, false);
        span(where, "Files", TEXT, false);
        span(where, ", ", MUTED, false);
        span(where, "Apps", TEXT, false);
        span(where, " and ", MUTED, false);
        span(where, "ADB", TEXT, false);
        span(where, ".", MUTED, false);
        TextView whereText = label("", 13, MUTED, false);
        whereText.setText(where);
        foot.addView(whereText, withMarginLeft(0, -2, 1f, 12));
        card.addView(foot);
        riskyDetails = column();
        riskyDetails.setPadding(dp(18), 0, 0, dp(10));
        riskyDetails.setVisibility(View.GONE);
        riskyAdbdWireless = riskyKv(riskyDetails, "Wireless ADB");
        riskyAdbdPort = riskyKv(riskyDetails, "Stay-on port");
        riskyUptime = riskyKv(riskyDetails, "Uptime");
        card.addView(riskyDetails);

        // Recent: the last 4 risky actions, one row each with its outcome
        LinearLayout recent = column();
        recent.setBackground(surface());
        recent.setPadding(dp(22), dp(14), dp(22), dp(6));
        recent.addView(cap("RECENT"));
        riskyRecent = column();
        recent.addView(riskyRecent, topMargin(2));
        main.addView(recent, topMargin(16));
    }

    /** One action row: red icon tile, title, one sentence, a result line (hidden while empty), the danger button. */
    private LinearLayout riskyRow(int icon, String title, TextView sentence, TextView msg, LinearLayout button) {
        LinearLayout r = row();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(76));
        FrameLayout tile = iconTile(new IconView(this, icon, BAD), 56);
        tile.setBackground(rounded(alpha(BAD, 0x26), alpha(BAD, 0x26), 14));
        r.addView(tile);
        LinearLayout text = column();
        text.addView(label(title, 20, TEXT, true));
        sentence.setLineSpacing(0, 1.15f);
        text.addView(sentence, topMargin(4));
        msg.setVisibility(View.GONE);
        msg.setMaxLines(2);
        msg.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(msg, topMargin(4));
        r.addView(text, withMarginLeft(0, -2, 1f, 18));
        r.addView(button, withMarginLeft(dp(250), dp(56), 0f, 16));
        return r;
    }

    /** Details line: key and a monospace value (ports and uptime). */
    private TextView riskyKv(LinearLayout parent, String key) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(label(key, 13, MUTED, false), new LinearLayout.LayoutParams(dp(150), -2));
        TextView value = label("\u2026", 13, TEXT, false);
        value.setTypeface(Typeface.MONOSPACE);
        line.addView(value);
        parent.addView(line, new LinearLayout.LayoutParams(-1, dp(28)));
        return value;
    }

    private static TextView riskyLabel(LinearLayout tagButton) { return (TextView) tagButton.getChildAt(0); }

    // Risky loaders: dots in the pressed button from the send until its result; it changed the car, so after 8 s the
    // result line says it is checking and nothing offers to send it again (LoadTiming.mayRetry(true) is false).
    // One risky command at a time (RiskySend): while one is out both buttons are off; an accepted reboot stays off.
    private LoadSpinner riskyAdbdDots, riskyRebootDots;
    private final RiskySend riskySend = new RiskySend();
    private long riskySendAt;
    private final SlowWatch riskySendWatch = new SlowWatch(this::paintRiskySend);

    /** Dots after the label of a risky button (in the danger red of its text). */
    private LoadSpinner riskyDots(LinearLayout button, String description) {
        LoadSpinner d = LoadSpinner.dots(this);
        d.setDotSize(dp(6), dp(4), dp(5));
        d.setColors(BAD, 0);
        d.setContentDescription(description);
        d.setVisibility(View.GONE);
        button.addView(d, 1, marginLeft(10));
        return d;
    }

    /**
     * A risky command goes out: dots in its button, both risky buttons off (one send at a time, never twice), the 8 s
     * timer. False when another send is still out (or the reboot was already accepted): nothing is sent.
     */
    private boolean riskySendStarted(int row) {
        if (!riskySend.start(row)) return false;
        riskySendAt = SystemClock.elapsedRealtime();
        riskySendWatch.startAt(riskySendAt);
        paintRiskySend();
        return true;
    }

    /** GMW accepted the command of {@code row}; adbd's wait for its port goes on (an accepted reboot is never re-armed). */
    private void riskySendAccepted(int row) {
        riskySend.accepted(row);
        paintRiskySend();
    }

    /** The command's result is in: its dots stop and the buttons come back (Reboot not after an accepted reboot). */
    private void riskySendDone(int row) {
        riskySend.done(row);
        riskySendWatch.stop();
        paintRiskySend();
    }

    private void paintRiskySend() {
        if (riskyAdbdDots == null) return;
        boolean here = currentPage == P_RISKY;
        LinearLayout[] buttons = {riskyAdbdButton, riskyRebootButton};
        LoadSpinner[] dots = {riskyAdbdDots, riskyRebootDots};
        for (int i = 0; i < 2; i++) {
            buttons[i].setEnabled(riskySend.mayStart(i));
            showLoader(dots[i], riskySend.inFlight(i) && here);
        }
        int row = riskySend.activeRow();
        String line = row < 0 ? null : riskySend.line(row, riskySendWatch.slow());
        if (line != null) {
            riskyMsgRow = row;
            // SLOW_SEND only while GMW has not answered; after it took a restart of adbd: waiting for ADB (no Retry)
            riskySay(line, RiskySend.WAITING_ADB.equals(line) ? MUTED : WARN);
        }
    }

    /** Page left: the dots stop, the send goes on; the same clock carries on when the page comes back. */
    private void riskyLeave() {
        if (riskyAdbdDots == null) return;
        riskySendWatch.pause();
        showLoader(riskyAdbdDots, false);
        showLoader(riskyRebootDots, false);
    }

    private void toggleRiskyDetails() {
        boolean open = riskyDetails.getVisibility() != View.VISIBLE;
        riskyDetails.setVisibility(open ? View.VISIBLE : View.GONE);
        riskyDetailsToggle.setText((open ? "\u25be " : "\u25b8 ") + "Details");
    }

    /** Hold fill of the reboot button: 0 to full over the 3 s hold, back to empty on release. */
    private void riskyFillRun(boolean start) {
        if (riskyFillAnim != null) { riskyFillAnim.cancel(); riskyFillAnim = null; }
        riskyFill.setLevel(0);
        if (!start) return;
        ValueAnimator a = ValueAnimator.ofInt(0, 10000);
        a.setDuration(REBOOT_HOLD_MS);
        a.setInterpolator(new android.view.animation.LinearInterpolator());
        a.addUpdateListener(x -> riskyFill.setLevel((Integer) x.getAnimatedValue()));
        riskyFillAnim = a;
        a.start();
    }

    /** Sets the list order (Manage and the A-Z | Size pills) and scrolls back to the first row. */
    private void setAppsSort(AppList.Sort sort) {
        appsSort = sort;
        paintApps();
        appsListScroll.scrollTo(0, 0);   // the biggest (or first by name) app is at the top
    }

    /** Result line under the row that was pressed last (0 = Restart adbd, 1 = Reboot); the other row's line clears. */
    private void riskySay(String value, int color) {
        TextView t = riskyMsgRow == 1 ? riskyRebootMsg : riskyAdbdMsg;
        TextView other = riskyMsgRow == 1 ? riskyAdbdMsg : riskyRebootMsg;
        other.setText("");
        other.setVisibility(View.GONE);
        t.setText(value);
        t.setTextColor(color);
        t.setVisibility(value == null || value.isEmpty() ? View.GONE : View.VISIBLE);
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
        appsLoading = false;
        appsListWatch.stop();
        appsLoadSay(why, color);
        appsLoadError = why;
        paintApps();
        paintStorage();
    }

    /** Retry of a slow or failed list read (read-only): the same load again. */
    private void appsRetryLoad() {
        appsLoadError = null;
        appsSay("", MUTED);
        reloadApps();
    }

    /** Apps cold-open checklist from the real progress points of the running load. */
    private void paintAppsSteps() {
        if (appsSteps == null) return;
        int[] st = LoadPlan.appsSteps(appsLoadHelper, false, false, appsLoadUsbStarted, appsLoadUsbDone);
        for (int i = 0; i < st.length; i++) appsSteps.setState(i, st[i]);
    }

    /** Refresh with rows on screen: the top line (and the 8 s note); without rows the list shows steps + skeleton. */
    private void paintAppsLoad() {
        if (appsLine == null) return;
        boolean refresh = appsLoading && !appsAll.isEmpty();
        showLoader(appsLine, refresh);
        appsRefreshSlow.setVisibility(refresh && appsListWatch.slow() ? View.VISIBLE : View.GONE);
        if (!LoadPlan.usePlaceholders(!appsAll.isEmpty(), appsLoading)) {
            showLoader(appsSteps, false);
            showLoader(appsSkeleton, false);
        }
    }

    /** Cold open (no rows yet): the 8 s note, the four steps and skeleton rows in the list area. */
    private View appsColdLoad() {
        LinearLayout box = column();
        box.setPadding(dp(6), dp(10), dp(6), 0);
        boolean slow = appsListWatch.slow();
        if (slow) box.addView(slowNote("Still reading \u00b7 the car is slow", false, this::appsRetryLoad), topMargin(0));
        paintAppsSteps();
        detach(appsSteps);
        box.addView(appsSteps, topMargin(slow ? 8 : 0));
        detach(appsSkeleton);
        box.addView(appsSkeleton, topMargin(22));
        showLoader(appsSteps, true);
        showLoader(appsSkeleton, true);
        return box;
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
        if (usbMoveStartedAt >= 0) usbMoveWatch.startAt(usbMoveStartedAt);   // a move still runs: same clock as before
        paintMoveRows();
    }

    private void appsClose() {
        if (!appsVisible) return;
        appsVisible = false;
        appsGen++;
        appsDetailGen++;
        appsLoading = false;
        appsListWatch.stop();
        appsDetailWatch.stop();
        usbStatusWatch.stop();
        usbMoveWatch.pause();   // the move goes on; its result still lands in the message line
        for (View v : new View[] {appsLine, appsSteps, appsSkeleton, appsIntSpin, appsUsbSpin, appsMove == null ? null : appsMove.ring})
            if (v != null) runLoader(v, false);
    }

    /** Asks root for the package list and the sizes; each report is read once it is newer than the request. The list shows as soon as it arrives. */
    private void reloadApps() {
        final int gen = ++appsGen;
        final String dir = rootFilesDir();
        final String tag = newReportTag();
        appsLoading = appsVisible;   // a reload while the page is hidden is thrown away on arrival: no loader for it
        appsLoadHelper = appsLoadUsbStarted = appsLoadUsbDone = false;
        appsListWatch.stop();   // armed when the wait for the list report starts (after the two GMW sends)
        paintApps();
        paintStorage();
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
            final long waitFrom = SystemClock.elapsedRealtime();   // the 8 s list wait starts here, so does the slow note
            runOnUiThread(() -> {
                if (gen != appsGen) return;
                appsLoadHelper = true;   // GMW took both root reads
                if (appsVisible) appsListWatch.startAt(waitFrom);
                usbRefresh(null);
                paintAppsSteps();
            });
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
        appsLoading = false;   // rows (or the failure) replace the steps, skeleton and top line
        appsListWatch.stop();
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
        // /data is measured by the running list load: ring while it runs, a dash once it ended without a value
        int intSlot = LoadPlan.valueSlot(segs != null, appsLoading);
        boolean intWait = intSlot == LoadPlan.SHOW_CHIP;
        appsIntPct.setVisibility(intWait ? View.GONE : View.VISIBLE);
        showLoader(appsIntSpin, intWait);
        if (segs == null) {
            appsIntPct.setText(intWait ? "\u2026" : "\u2014");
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
        paintAppsLoad();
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
            } else if (LoadPlan.usePlaceholders(!appsAll.isEmpty(), appsLoading)) {
                appsRows.addView(appsColdLoad(), new LinearLayout.LayoutParams(-1, -2));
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
        appsDetailWatch.stop();   // armed when the wait for the detail report starts (after the GMW send)
        new Thread(() -> {
            String signer = signerFor(e.pkg);
            boolean sent = false;
            String error = null;
            try {
                sent = GmwClient.send(cmd);
            } catch (Exception ex) {
                error = ex.getClass().getSimpleName();
            }
            if (sent) {
                final long waitFrom = SystemClock.elapsedRealtime();
                runOnUiThread(() -> { if (gen == appsDetailGen) appsDetailWatch.startAt(waitFrom); });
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
                appsDetailWatch.stop();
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
        final boolean detailWaiting = info == null && appsDetailError == null;   // the detail report is still on its way
        final boolean usbWaiting = usbReport == null && usbReading;
        if (detailWaiting) {   // the version comes with the report
            LinearLayout kindLine = row();
            kindLine.setGravity(Gravity.CENTER_VERTICAL);
            kindLine.addView(kind);
            kindLine.addView(valueChip(84, 14), marginLeft(10));
            nameCol.addView(kindLine);
        } else {
            nameCol.addView(kind);
        }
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
        // a value still on its way is a shimmering chip (null); one that will not come is a dash
        facts.addView(fact("Size", AppList.size(e.bytes), TEXT,
                info == null ? (detailWaiting ? null : "") : info.dataBytes < 0 ? "" : "data " + AppList.size(info.dataBytes)),
                new LinearLayout.LayoutParams(0, -2, 1f));
        facts.addView(fact("Location", usbReport == null ? (usbWaiting ? null : "\u2014") : onUsb ? "USB drive" : "Internal", onUsb ? USB_OK : TEXT,
                usbReport == null ? "" : usbReason(usbV == UsbStorage.Verdict.OK && !drive.parked() ? UsbStorage.Verdict.DENY_NOT_PARKED : usbV, onUsb)),
                withMarginLeft(0, -2, 1f, 16));
        facts.addView(fact("Updated", info == null ? (detailWaiting ? null : "\u2014") : AppList.day(info.lastUpdate), TEXT,
                info == null || info.firstInstall.isEmpty() ? "" : "installed " + AppList.dayShort(info.firstInstall)), withMarginLeft(0, -2, 1f, 16));
        facts.addView(fact("State", info == null ? (detailWaiting ? null : "\u2014") : info.disabled ? "Disabled" : "Enabled", info == null ? TEXT : info.disabled ? BAD : OK,
                info == null ? "" : info.disabled ? "turned off" : "runs normally"), withMarginLeft(0, -2, 1f, 16));
        final boolean detailSlow = detailWaiting && appsDetailWatch.slow();
        final boolean usbSlow = usbWaiting && usbStatusWatch.slow();
        if (detailSlow || usbSlow) {   // 8 s rule: both reads are read-only, Retry runs them again
            appsDetailBox.addView(slowNote("Some values are not available yet", false, () -> {
                if (detailSlow && appsSelected != null) selectApp(appsSelected);
                if (usbSlow) usbRefresh(null);
            }), topMargin(14));
        }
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
            appsKv("Signer SHA-256", appsSigner.isEmpty() ? null : appsSigner);   // null: chip until the report is back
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
        if (value == null) {   // still being read: a value placeholder chip, swapped for the text on the next paint
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(84), dp(22));
            cl.topMargin = dp(5);
            cl.bottomMargin = dp(1);
            t.addView(valueChip(84, 22), cl);
        } else {
            TextView v = label(value, 20, valueColor, true);
            v.setMaxLines(2);
            t.addView(v, topMargin(2));
        }
        if (sub == null) {
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(dp(64), dp(12));
            sl.topMargin = dp(4);
            t.addView(valueChip(64, 12), sl);
        } else {
            TextView s = label(sub, 13, MUTED, false);
            s.setMaxLines(2);
            t.addView(s);
        }
        return t;
    }

    /** Details fold line: muted key, value in mono (wraps). */
    private void appsKv(String key, String value) {
        LinearLayout line = row();
        line.setPadding(0, dp(4), 0, dp(4));
        line.addView(label(key, 13, MUTED, false), new LinearLayout.LayoutParams(dp(130), -2));
        if (value == null) {   // still being read
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.addView(valueChip(180, 12), new LinearLayout.LayoutParams(dp(180), dp(12)));
        } else {
            TextView v = label(value, 13, TEXT, false);
            v.setTypeface(Typeface.MONOSPACE);
            line.addView(v, new LinearLayout.LayoutParams(0, -2, 1f));
        }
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
        // the USB read runs, or the running list load still starts it (after GMW took list and sizes; not while a job runs)
        boolean usbPending = usbReading || (appsLoading && !appsLoadUsbStarted && !usbBusy);
        int usbSlot = LoadPlan.valueSlot(r != null, usbPending);
        if (r == null) {
            text = usbSlot == LoadPlan.SHOW_CHIP ? "\u2026" : "\u2014";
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
        boolean usbWait = usbSlot == LoadPlan.SHOW_CHIP;   // first read still running: spinner instead of the number
        appsUsbVal.setVisibility(usbWait ? View.GONE : View.VISIBLE);
        showLoader(appsUsbSpin, usbWait);
    }

    /** Asks root for usb_<tag>.txt and repaints the card, list, detail and dialog. Never while a USB job runs. */
    private void usbRefresh(java.util.function.Consumer<UsbStorage.Report> done) {
        if (usbBusy) return;
        final int gen = ++usbGen;
        final String dir = rootFilesDir();
        usbReading = true;
        if (appsLoading) appsLoadUsbStarted = true;
        if (appsVisible) usbStatusWatch.start();
        paintStorage();
        usbPaintDialog();
        if (appsSelected != null && usbReport == null) paintAppsDetail();
        new Thread(() -> {
            final UsbStorage.Report r = usbFetch(dir);
            runOnUiThread(() -> {
                if (gen != usbGen) return;
                usbReading = false;
                usbStatusWatch.stop();
                if (appsLoading && appsLoadUsbStarted) appsLoadUsbDone = true;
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
        usbSay("", MUTED);   // the countdown row says it while the move runs; the result goes back on this line
        usbMoveText = "Moving " + pkg + "\u2026 up to 90 s";
        usbMoveStartedAt = SystemClock.elapsedRealtime();
        usbMoveWatch.startAt(usbMoveStartedAt);   // slow text after the countdown limit; a sent move is never offered again
        paintMoveRows();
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
                usbMoveStartedAt = -1;
                usbMoveWatch.stop();
                paintMoveRows();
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
     * Countdown rows (detail card and USB dialog) while a move runs. The moving ring already shows the move is alive,
     * so the "checking the result" sentence waits for the countdown limit (USB_MOVE_WAIT_MS), not for 8 s.
     */
    private void paintMoveRows() {
        boolean on = usbMoveStartedAt >= 0;
        long el = on ? LoadTiming.elapsed(usbMoveStartedAt, SystemClock.elapsedRealtime()) : 0;
        boolean slow = on && LoadTiming.isSlow(el, LoadTiming.slowAfterMs(USB_MOVE_WAIT_MS));
        String text = LoadPlan.sentence(el, true, usbMoveText, null, USB_MOVE_WAIT_MS);
        String sub = slow ? LoadPlan.SLOW_SEND_SUB + " \u00b7 do not unplug the drive" : "Do not unplug the drive";
        for (MoveRow m : new MoveRow[] {appsMove, usbDialogMove}) {
            if (m == null) continue;
            boolean show = on && (m != appsMove || appsVisible);
            m.box.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) {
                m.ring.setStartedAt(usbMoveStartedAt);
                if (!text.contentEquals(m.text.getText())) m.text.setText(text);
                if (!sub.contentEquals(m.sub.getText())) m.sub.setText(sub);
            }
            showLoader(m.ring, show);
        }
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
        usbDialogMove = new MoveRow();
        box.addView(usbDialogMove.box, new LinearLayout.LayoutParams(-1, -2));
        box.addView(usbDialogMsg);
        usbRadar = new LoadRadar(this, dp(112));
        usbRadar.setIcon(LoadRadarMath.Kind.USB);
        usbRadar.setContentDescription("Looking for a USB drive");
        usbRadar.setVisibility(View.GONE);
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
            if (usbDialog == d) {
                usbDialog = null; usbDialogBody = null; usbDialogMsg = null; usbDialogActs = null;
                if (usbRadar != null) usbRadar.stop();
                if (usbDialogMove != null) usbDialogMove.ring.stop();
                usbRadar = null; usbDialogMove = null;
            }
        });
        usbDialog = d;
        usbPaintDialog();
        paintMoveRows();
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
        // scanning: nothing found yet and a read runs; the radar sits above the dialog's own sentence
        boolean scanning = usbReading && (r == null || st == UsbStorage.State.NO_DRIVE);
        if (scanning && usbRadar != null) {
            detach(usbRadar);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(dp(112), dp(112));
            rl.gravity = Gravity.CENTER_HORIZONTAL;
            rl.topMargin = dp(12);
            body.addView(usbRadar, rl);
        }
        showLoader(usbRadar, scanning);
        if (r == null) {
            text = usbReading ? "Reading the drive\u2026" : "Could not read the drive.";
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
        if (scanning && usbStatusWatch.slow()) {   // 8 s rule: a status read is read-only, Retry reads again
            body.addView(slowNote("Still reading the drive \u00b7 the car is slow", false, () -> usbRefresh(null)), topMargin(10));
        } else if (r == null && !usbReading) {
            TextView retry = button("Retry", false);
            retry.setOnClickListener(v -> usbRefresh(null));
            body.addView(retry, wrapTop(10));
        }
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
        if (riskySend.busy()) riskySendWatch.startAt(riskySendAt);
        paintRiskySend();
        new Thread(() -> {
            boolean port = GmwClient.isListening(GmwClient.HOST, WirelessAdb.PORT, 600);
            String persist = getProp("persist.adb.tcp.port");
            if (persist == null) persist = "";
            final String stay = persist;
            final long up = SystemClock.elapsedRealtime() / 60000;
            runOnUiThread(() -> {
                if (currentPage != P_RISKY) return;
                riskyAdbdWireless.setText(port ? "On \u00b7 port " + WirelessAdb.PORT : "Off");
                riskyAdbdWireless.setTextColor(port ? OK : MUTED);
                riskyAdbdPort.setText(stay.isEmpty() ? "Not set" : stay);
                riskyUptime.setText(RiskyText.uptime(up));
                riskyStayOn = WirelessAdb.isEnabledFromPortProp(stay);
                riskyRebootLine.setText(RiskyText.rebootLine(riskyStayOn));
            });
        }).start();
    }

    /** Header sentence, button labels and the Recent rows; runs every second from the cached gear (no car request). */
    private void paintRisky() {
        if (riskyHead == null) return;
        boolean parked = drive.parked();
        String head = "\u25cf  " + RiskyText.status(parked, drive.describe(), remoteHost != null);
        if (!head.contentEquals(riskyHead.getText())) {
            SpannableStringBuilder b = new SpannableStringBuilder(head);
            b.setSpan(new ForegroundColorSpan(parked ? OK : WARN), 0, 1, 0);
            riskyHead.setText(b);
        }
        riskyLabel(riskyAdbdButton).setText(parked ? "Restart" : "Needs gear P");
        riskyAdbdButton.setAlpha(parked ? 1f : 0.5f);   // still tappable: the tap says why it is locked
        if (!riskyHolding) riskyLabel(riskyRebootButton).setText(parked ? "Hold to reboot" : "Needs gear P");
        riskyRebootButton.setAlpha(parked ? 1f : 0.5f);
        List<RiskyText.Row> rows = RiskyText.recent(History.read(this), 4);
        String key = rows.toString();
        if (key.equals(riskyRecentShown)) return;
        riskyRecentShown = key;
        riskyRecent.removeAllViews();
        if (rows.isEmpty()) {
            TextView none = label("Nothing yet on this install", 15, MUTED, false);
            none.setGravity(Gravity.CENTER_VERTICAL);
            riskyRecent.addView(none, new LinearLayout.LayoutParams(-1, dp(44)));
            return;
        }
        for (int i = 0; i < rows.size(); i++) {
            RiskyText.Row r = rows.get(i);
            if (i > 0) riskyRecent.addView(divider(), new LinearLayout.LayoutParams(-1, 1));
            LinearLayout line = row();
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.addView(label(r.time, 13, INK3, false), new LinearLayout.LayoutParams(dp(110), -2));
            line.addView(label(r.action, 15, TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
            int c = r.tone == RiskyText.TONE_OK ? OK : r.tone == RiskyText.TONE_BAD ? BAD : MUTED;
            View dot = new View(this);
            dot.setBackground(rounded(c, c, 4));
            line.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
            TextView out = label(r.outcome, 13, c, false);
            out.setSingleLine(true);
            out.setEllipsize(android.text.TextUtils.TruncateAt.END);
            line.addView(out, marginLeft(8));
            riskyRecent.addView(line, new LinearLayout.LayoutParams(-1, dp(44)));
        }
    }

    private static final String[] ADBD_STEPS = {"Gear P", "Confirm", "PIN"}, ADBD_DONE = {"Gear P", "Confirmed", "PIN"};
    private static final String[] REBOOT_STEPS = {"Gear P", "Hold 3 s", "Confirm", "PIN"},
            REBOOT_DONE = {"Gear P", "Held 3 s", "Confirmed", "PIN"};
    private static final String RISKY_WHY = "Risky actions run only while the car is in P and always ask for your PIN.";

    private void restartAdbd() {
        if (!riskySend.mayStart(RiskySend.ADBD)) return;   // another risky send is out
        riskyMsgRow = 0;
        if (checkRisky(AppAdmin.Action.RESTART_ADBD) != AppAdmin.Verdict.OK) return;
        riskySay("", MUTED);
        List<String> bullets = new ArrayList<>();
        bullets.add("Every adb link drops for a few seconds: wireless ADB and any Custom Profiles job mid-way");
        if (remoteHost != null) bullets.add("The Remote PC session ends: the PC disconnects");
        bullets.add("adbd comes back by itself in a few seconds");
        riskyConfirm("Restart adbd?", ADBD_STEPS, ADBD_DONE, 1, bullets.toArray(new String[0]), RISKY_WHY,
                () -> requirePinFor(this::sendRestartAdbd, msg -> riskySay(msg, BAD), "Enter PIN to restart adbd", "Restart now",
                        ADBD_STEPS, ADBD_DONE));
    }

    private AppAdmin.Verdict checkRisky(AppAdmin.Action a) {
        AppAdmin.Verdict v = AppAdmin.check(a, null, false, false, drive.parked());
        if (v != AppAdmin.Verdict.OK) riskySay("Needs gear P (now: " + drive.describe() + ")", BAD);
        return v;
    }

    private void sendRestartAdbd() {
        if (checkRisky(AppAdmin.Action.RESTART_ADBD) != AppAdmin.Verdict.OK) return;
        if (!riskySend.mayStart(RiskySend.ADBD)) return;   // another risky send is out: nothing is sent
        History.add(this, "⚑ risky: restart adbd sent");
        riskySay("Restarting adbd…", MUTED);
        riskySendStarted(RiskySend.ADBD);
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
            if (sent && wasOn) runOnUiThread(() -> riskySendAccepted(RiskySend.ADBD));   // only adbd's port is awaited now
            boolean back = false;
            while (sent && wasOn && !back && SystemClock.elapsedRealtime() - t0 < 12000) {
                sleep(500);
                back = GmwClient.isListening(GmwClient.HOST, WirelessAdb.PORT, 600);
            }
            final boolean fSent = sent, fWas = wasOn, fBack = back;
            final long secs = (SystemClock.elapsedRealtime() - t0) / 1000;
            final String why = error == null ? "GMW refused" : "GMW " + error;
            runOnUiThread(() -> {
                riskySendDone(RiskySend.ADBD);
                riskyMsgRow = 0;   // the result goes under its own row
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
        if (!riskySend.mayStart(RiskySend.REBOOT)) return;   // another send is out, or the reboot already went
        riskyMsgRow = 1;
        if (checkRisky(AppAdmin.Action.REBOOT) != AppAdmin.Verdict.OK) return;
        riskySay("", MUTED);
        String[] bullets = {"Screen, maps and music stop for about 60-90 s",
                "Every adb client drops: Custom Profiles jobs and any PC",
                remoteHost != null ? "The Remote session ends: the PC disconnects" : "A Remote session would end (none is running now)",
                RiskyText.rebootAdbBullet(riskyStayOn)};
        riskyConfirm("Reboot head unit?", REBOOT_STEPS, REBOOT_DONE, 2, bullets,
                RISKY_WHY + " A reboot also needs a 3 s hold, so a brush of the screen cannot start it.",
                () -> requirePinFor(this::sendReboot, msg -> riskySay(msg, BAD), "Enter PIN to reboot", "Reboot now",
                        REBOOT_STEPS, REBOOT_DONE));
    }

    /**
     * v4 risky confirm (risky-dlg-reboot): the step strip, the question, plain bullets with live state, the rules
     * explained once ("Why the extra steps?"), then Cancel + a red Continue. The PIN and the gear re-check run after it.
     */
    private void riskyConfirm(String title, String[] steps, String[] done, int current, String[] bullets, String why,
                              Runnable onYes) {
        final Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(22), dp(24), dp(22));
        box.addView(stepStrip(steps, done, current));
        box.addView(label(title, 20, TEXT, true), topMargin(18));
        for (String b : bullets) {
            LinearLayout line = row();
            line.setGravity(Gravity.CENTER_VERTICAL);
            View dot = new View(this);
            dot.setBackground(rounded(MUTED, MUTED, 4));
            line.addView(dot, new LinearLayout.LayoutParams(dp(7), dp(7)));
            TextView t = label(b, 15, TEXT, false);
            line.addView(t, withMarginLeft(0, -2, 1f, 13));
            box.addView(line, topMargin(10));
        }
        String pinNote = pinStore.gate() == PinStore.Gate.WARN_ONLY ? " No PIN is set now: a warning shows instead."
                : pinStore.gate() == PinStore.Gate.CREATE_PIN ? " You set one on the next step." : "";
        box.addView(noteBox("Why the extra steps?", why + pinNote), topMargin(18));
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dismissAnimated(dialog));
        buttons.addView(cancel);
        String tag = pinStore.gate() == PinStore.Gate.WARN_ONLY ? null
                : pinStore.gate() == PinStore.Gate.CREATE_PIN ? "New PIN next" : "PIN next";
        LinearLayout yes = tagButton("Continue", tag, BTN_HARD, false);
        buttons.addView(yes, marginLeft(10));
        wireYes(dialog, yes, "Continue", false, onYes);
        box.addView(buttons, topMargin(20));
        dialog.getWindow().setBackgroundDrawable(rounded(PANEL, alpha(BAD, 0x88), 18));
        dialog.setContentView(box, new ViewGroup.LayoutParams(dp(600), -2));
        showAnimated(dialog);
    }

    /** "✓ Gear P — ✓ Held 3 s — 3 Confirm — 4 PIN": done steps green with a tick, the current one blue-edged. */
    private LinearLayout stepStrip(String[] steps, String[] done, int current) {
        LinearLayout s = row();
        s.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < steps.length; i++) {
            if (i > 0) {
                View line = new View(this);
                line.setBackgroundColor(RAISED_LINE);
                s.addView(line, withMarginLeft(0, dp(1), 1f, 8));
                ((LinearLayout.LayoutParams) line.getLayoutParams()).rightMargin = dp(8);
            }
            boolean isDone = i < current, now = i == current;
            TextView c = label(isDone ? "\u2713 " + done[i] : (i + 1) + " " + steps[i], 13, isDone ? OK : now ? TEXT : INK3, false);
            c.setSingleLine(true);
            c.setPadding(dp(12), dp(5), dp(12), dp(6));
            c.setBackground(rounded(now ? alpha(ACCENT, 0x26) : RAISED, isDone ? alpha(OK, 0x66) : now ? ACCENT : RAISED_LINE, 16));
            s.addView(c);
        }
        return s;
    }

    private void sendReboot() {
        if (checkRisky(AppAdmin.Action.REBOOT) != AppAdmin.Verdict.OK) return;
        if (!riskySend.mayStart(RiskySend.REBOOT)) return;   // another send is out, or a reboot already went: never twice
        // written before the command: the car restarts and this process ends with it
        History.add(this, "⚑ risky: reboot sent");
        riskySay("Reboot sent. The screen goes dark for about a minute.", WARN);
        riskySendStarted(RiskySend.REBOOT);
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
                    riskySendDone(RiskySend.REBOOT);   // refused or failed: the button works again
                    riskyMsgRow = 1;
                    riskySay("Reboot not sent: " + why, BAD);
                    History.add(this, "⚑ risky: reboot not sent (" + why + ")");
                });
            } else {
                // GMW took it: dots stop, the sent line stays, and Reboot stays off for the rest of this process
                runOnUiThread(() -> {
                    riskySendAccepted(RiskySend.REBOOT);
                    riskySendDone(RiskySend.REBOOT);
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

    /** Reads adb, GMW and IP state off the UI thread, then repaints (with the ADB page loader). */
    private void refresh() { refresh(true); }

    // ADB page loader: top line while old values stay, chips before the first read, one 8 s timer per shown read
    private LoadLine adbLine;
    private LoadSkeleton adbStateChip, adbAddrChip;
    private LinearLayout adbSlow;
    private boolean adbGotFirst;
    private int adbReadSeq, adbReadShown = -1;   // seq of the shown read in flight; -1 = none
    private final SlowWatch adbWatch = new SlowWatch(() -> paintAdbLoad());

    private void paintAdbLoad() {
        if (adbLine == null) return;
        boolean reading = adbReadShown >= 0 && currentPage == P_ADB;
        boolean chips = !adbGotFirst;   // nothing read yet: placeholders instead of the values
        showLoader(adbLine, reading && adbGotFirst);
        statAdb.setVisibility(chips ? View.GONE : View.VISIBLE);
        showLoader(adbStateChip, chips);
        connectAddress.setVisibility(chips ? View.GONE : View.VISIBLE);
        showLoader(adbAddrChip, chips);
        boolean slow = reading && adbWatch.slow();
        if (slow) {
            String text = adbGotFirst ? "Refresh is taking long \u00b7 values may be old" : "Still reading \u00b7 the car is slow";
            TextView t = (TextView) adbSlow.getChildAt(0);
            if (!text.contentEquals(t.getText())) t.setText(text);
        }
        adbSlow.setVisibility(slow ? View.VISIBLE : View.GONE);
    }

    /** @param shown false for the quiet 5 s re-read of the tick: no line, no timer. */
    private void refresh(boolean shown) {
        final int seq = ++adbReadSeq;
        if (shown && currentPage == P_ADB) { adbReadShown = seq; adbWatch.start(); paintAdbLoad(); }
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
                adbGotFirst = true;
                if (adbReadShown >= 0 && seq >= adbReadShown) { adbReadShown = -1; adbWatch.stop(); }   // fresh values
                paintAdbLoad();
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
            adbNote.setBackground(rounded(INSET, LINE, 16));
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
        // ADB found off (closed elsewhere, or the app died while keeping awake): put Parking Comfort back
        if (KeepAwake.needsRecovery(KeepAwakeRunner.active(this), adbOn) && !busy && !WatchdogReceiver.wanted(this)
                && KeepAwakeRunner.stopDue(this)) runKeepAwake(() -> KeepAwakeRunner.stop(this, KeepAwake.Stop.ADB_OFF));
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
        promptPin(title, hint, "OK", false, null, callback);
    }

    /** danger = the OK button is red and named for the action ("Reboot now"); top = a step strip over the title. */
    private void promptPin(String title, String hint, String okText, boolean danger, View top, PinCallback callback) {
        Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setGravity(top == null ? Gravity.CENTER_HORIZONTAL : Gravity.START);
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        if (top != null) box.addView(top, new LinearLayout.LayoutParams(-1, -2));
        box.addView(label(title, 19, TEXT, true), top == null ? new LinearLayout.LayoutParams(-2, -2) : wrapTop(16));
        if (!hint.isEmpty()) {
            TextView h = label(hint, 13, MUTED, false);
            h.setPadding(0, dp(4), 0, 0);
            box.addView(h);
        }
        final StringBuilder digits = new StringBuilder();
        TextView dots = label("", 30, TEXT, true);
        dots.setGravity(Gravity.CENTER);
        dots.setLetterSpacing(0.3f);
        dots.setBackground(rounded(INSET, LINE, 16));
        dots.setContentDescription("PIN");
        LinearLayout.LayoutParams dp0 = new LinearLayout.LayoutParams(-1, dp(64));
        dp0.topMargin = dp(14);
        box.addView(dots, dp0);
        TextView ok = button(okText, !danger);
        if (danger) {
            ok.setTextColor(BAD);
            ok.setTypeface(Typeface.DEFAULT_BOLD);
            ok.setBackground(rounded(alpha(BAD, 0x26), BAD, 12));
        }
        final int keyH = top == null ? 64 : 60;   // the strip costs height: keep the dialog inside the car's 668 dp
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
                LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(0, dp(keyH), 1f);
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
                    // keep awake starts with ADB (switch on, gear P) and always ends with it
                    if (wantOn && KeepAwakeRunner.enabled(MainActivity.this)) startKeepAwake();
                    if (!wantOn) runKeepAwake(() -> KeepAwakeRunner.stop(MainActivity.this, KeepAwake.Stop.ADB_OFF));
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
    private TextView aboutVersion, aboutBuilt, aboutSigner, aboutDebug, aboutMsg, aboutShow, aboutCarLine;
    private TextView aboutProduct, aboutModel, aboutHardware, aboutAndroid, aboutSlot, aboutUser, aboutGmw, aboutSelinux, aboutAdb;
    private LinearLayout aboutCar, aboutCarRows, aboutDbg;
    private ScrollView aboutDebugScroll;
    private boolean aboutDebugOpen;
    private String aboutDebugText;
    private int aboutGen;
    private static final String ABOUT_DEBUG_LINE = "Masked text to paste into a bug report";

    /** design/ui/v4/about.html: identity column on the page background, This car card, folded Debug info card. */
    private void buildAboutPage(LinearLayout main) {
        main.setPadding(dp(24), dp(16), dp(24), dp(16));
        main.addView(pageHeader("About", label("Read-only: nothing on this page changes the car", 15, MUTED, false)));
        LinearLayout body = row();
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, 0, 1f);
        bl.topMargin = dp(12);
        main.addView(body, bl);

        // left: identity, no box
        LinearLayout id = column();
        id.setGravity(Gravity.CENTER_HORIZONTAL);
        id.setPadding(dp(4), 0, dp(4), 0);
        id.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        id.addView(logo, new LinearLayout.LayoutParams(dp(88), dp(88)));
        id.addView(label("EX5 Dev Tool", 26, TEXT, true), aboutGap(12));
        aboutVersion = label("\u2026", 17, TEXT, false);
        id.addView(aboutVersion, aboutGap(6));
        aboutBuilt = label("", 13, MUTED, false);
        aboutBuilt.setGravity(Gravity.CENTER_HORIZONTAL);
        id.addView(aboutBuilt, aboutGap(6));
        aboutSigner = label("", 13, MUTED, false);
        id.addView(aboutSigner, aboutGap(4));
        try {
            ImageView qr = qrImage(qrBitmap(ABOUT_GITHUB, 330));
            qr.setBackground(rounded(Color.WHITE, Color.WHITE, 12));
            qr.setPadding(dp(6), dp(6), dp(6), dp(6));
            qr.setContentDescription("QR for " + ABOUT_GITHUB);
            LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(dp(124), dp(124));
            qp.topMargin = dp(16);
            id.addView(qr, qp);
        } catch (WriterException e) {
            id.addView(label("QR failed", 13, BAD, false), aboutGap(16));
        }
        id.addView(label("github.com/Antony-12s/ex5-dev-tool", 13, MUTED, false), aboutGap(6));
        LinearLayout kofi = row();
        kofi.setGravity(Gravity.CENTER);
        kofi.setBackground(rounded(RAISED, RAISED_LINE, 12));
        kofi.addView(new IconView(this, IC_CUP, TEXT), new LinearLayout.LayoutParams(dp(18), dp(18)));
        kofi.addView(label("Support on Ko-fi", 15, TEXT, false), marginLeft(10));
        kofi.setClickable(true);
        kofi.setOnClickListener(v -> showKofi());
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-1, dp(48));
        kp.topMargin = dp(16);
        id.addView(kofi, kp);
        TextView lic = button("Licenses", false);
        lic.setOnClickListener(v -> showLicenses());
        id.addView(lic, topMargin(12));
        id.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        body.addView(id, new LinearLayout.LayoutParams(dp(314), -1));

        // right: This car over Debug info
        LinearLayout right = column();
        body.addView(right, withMarginLeft(0, -1, 1f, 24));
        aboutCar = column();
        aboutCar.setBackground(surface());
        aboutCar.setPadding(dp(22), dp(14), dp(22), dp(12));
        // folded form while the debug text is open: one tappable line that hides it again
        aboutCarLine = label("", 15, TEXT, false);
        aboutCarLine.setGravity(Gravity.CENTER_VERTICAL);
        aboutCarLine.setMinHeight(dp(48));
        aboutCarLine.setSingleLine(true);
        aboutCarLine.setEllipsize(android.text.TextUtils.TruncateAt.END);
        aboutCarLine.setVisibility(View.GONE);
        aboutCarLine.setOnClickListener(v -> setAboutDebugOpen(false));
        aboutCar.addView(aboutCarLine);
        aboutCarRows = column();
        aboutCarRows.addView(cap("THIS CAR"));
        aboutModel = aboutRow(aboutCarRows, "Model");
        aboutAndroid = aboutRow(aboutCarRows, "Android");
        aboutProduct = aboutRow(aboutCarRows, "Product");
        aboutHardware = aboutRow(aboutCarRows, "Hardware");   // moved here from the System page (v4)
        aboutSlot = aboutRow(aboutCarRows, "Active slot");
        aboutUser = aboutRow(aboutCarRows, "This app runs as");
        aboutGmw = aboutRow(aboutCarRows, "Root helper (GMW)");
        aboutSelinux = aboutRow(aboutCarRows, "SELinux");
        aboutAdb = aboutRow(aboutCarRows, "Wireless ADB");
        aboutSlow = slowNote("Still reading the car \u00b7 it is slow", false, this::aboutOpen);
        aboutSlow.setVisibility(View.GONE);
        aboutCarRows.addView(aboutSlow, topMargin(4));
        TextView never = label("Never shown here: VIN, GPS, Wi-Fi names, IP addresses.", 12, INK3, false);
        aboutCarRows.addView(never, topMargin(6));
        aboutCar.addView(aboutCarRows, new LinearLayout.LayoutParams(-1, 0, 1f));
        right.addView(aboutCar, new LinearLayout.LayoutParams(-1, 0, 1f));

        aboutDbg = column();
        aboutDbg.setBackground(surface());
        aboutDbg.setPadding(dp(22), dp(12), dp(14), dp(12));
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout ht = column();
        ht.addView(label("Debug info", 16, TEXT, true));
        aboutMsg = label(ABOUT_DEBUG_LINE, 13, MUTED, false);
        aboutMsg.setMaxLines(2);
        aboutMsg.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        ht.addView(aboutMsg, topMargin(2));
        head.addView(ht, new LinearLayout.LayoutParams(0, -2, 1f));
        aboutShow = foldToggle("Show", false, () -> setAboutDebugOpen(!aboutDebugOpen));
        head.addView(aboutShow, new LinearLayout.LayoutParams(-2, dp(48)));
        TextView save = button("Save .txt", false);
        save.setOnClickListener(v -> saveAboutDebug());
        head.addView(save, marginLeft(8));
        TextView copy = button("Copy", true);   // the page's one blue button
        copy.setOnClickListener(v -> copyAboutDebug());
        head.addView(copy, marginLeft(10));
        aboutDbg.addView(head);
        aboutDebugScroll = new ScrollView(this);
        aboutDebugScroll.setBackground(rounded(INSET, LINE, 10));
        aboutDebugScroll.setPadding(dp(12), dp(10), dp(12), dp(10));
        aboutDebug = label("Reading\u2026", 12, MUTED, false);
        aboutDebug.setTypeface(Typeface.MONOSPACE);
        aboutDebug.setLineSpacing(0, 1.3f);
        aboutDebug.setTextIsSelectable(true);
        aboutDebugScroll.addView(aboutDebug, new FrameLayout.LayoutParams(-1, -2));
        aboutDebugScroll.setVisibility(View.GONE);
        LinearLayout.LayoutParams scp = new LinearLayout.LayoutParams(-1, 0, 1f);
        scp.topMargin = dp(10);
        aboutDbg.addView(aboutDebugScroll, scp);
        right.addView(aboutDbg, topMargin(16));
    }

    /** Show opens the masked text in place: the debug card fills the column and This car folds to one line. */
    private void setAboutDebugOpen(boolean open) {
        aboutDebugOpen = open;
        aboutShow.setText((open ? "\u25be " : "\u25b8 ") + (open ? "Hide" : "Show"));
        aboutDebugScroll.setVisibility(open ? View.VISIBLE : View.GONE);
        aboutCarRows.setVisibility(open ? View.GONE : View.VISIBLE);
        aboutCarLine.setVisibility(open ? View.VISIBLE : View.GONE);
        aboutCar.setPadding(dp(22), dp(open ? 4 : 14), dp(22), dp(open ? 4 : 12));
        aboutCar.setLayoutParams(new LinearLayout.LayoutParams(-1, open ? -2 : 0, open ? 0f : 1f));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, open ? 0 : -2, open ? 1f : 0f);
        dl.topMargin = dp(16);
        aboutDbg.setLayoutParams(dl);
    }

    private LinearLayout.LayoutParams aboutGap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(topDp);
        return lp;
    }

    /** One fact of the car card: key 170 dp muted, value in plain words; the rows share the card's height. */
    private TextView aboutRow(LinearLayout card, String key) {
        LinearLayout r = row();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(34));
        r.addView(label(key, 15, MUTED, false), new LinearLayout.LayoutParams(dp(170), -2));
        TextView v = label("\u2026", 15, TEXT, false);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(v, new LinearLayout.LayoutParams(0, -2, 1f));
        LoadSkeleton chip = valueChip(150, 16);   // in place of the value until the read is back
        chip.setVisibility(View.GONE);
        r.addView(chip, new LinearLayout.LayoutParams(dp(150), dp(16)));
        aboutChips.put(v, chip);
        card.addView(r, new LinearLayout.LayoutParams(-1, 0, 1f));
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

    // About loaders: a chip in place of each car fact until the read is back; a failed read shows a dash
    private final Map<TextView, LoadSkeleton> aboutChips = new java.util.LinkedHashMap<>();
    private LinearLayout aboutSlow;
    private boolean aboutReading, aboutHaveCar;   // a read runs; the car facts of a read are on screen
    private final SlowWatch aboutWatch = new SlowWatch(this::paintAboutLoad);

    private void paintAboutLoad() {
        if (aboutSlow == null) return;
        int slot = LoadPlan.valueSlot(aboutHaveCar, aboutReading);
        for (Map.Entry<TextView, LoadSkeleton> e : aboutChips.entrySet()) {
            TextView v = e.getKey();
            if (slot == LoadPlan.SHOW_DASH) { v.setText("\u2014"); v.setTextColor(MUTED); }
            v.setVisibility(slot == LoadPlan.SHOW_CHIP ? View.GONE : View.VISIBLE);
            showLoader(e.getValue(), slot == LoadPlan.SHOW_CHIP);
        }
        boolean slow = aboutReading && aboutWatch.slow();
        if (slow) ((TextView) aboutSlow.getChildAt(0)).setText(aboutHaveCar ? "Still reading the car \u00b7 values may be old"
                : "Still reading the car \u00b7 it is slow");
        aboutSlow.setVisibility(slow ? View.VISIBLE : View.GONE);
    }

    /** Page left: the read's answer is dropped (the page reads again when it opens); chips and the timer stop. */
    private void aboutLeave() {
        if (!aboutReading) return;
        aboutGen++;
        aboutReading = false;
        aboutWatch.stop();
        aboutSlow.setVisibility(View.GONE);
        for (Map.Entry<TextView, LoadSkeleton> e : aboutChips.entrySet()) {
            e.getKey().setVisibility(View.VISIBLE);   // "…" until the next visit reads again
            showLoader(e.getValue(), false);
        }
    }

    /** The read failed: values never read show a dash (values of an earlier read stay). */
    private void aboutReadFailed() {
        aboutReading = false;
        aboutWatch.stop();
        paintAboutLoad();
        if (aboutDebugText == null) { aboutDebug.setText("\u2014"); aboutDebug.setTextColor(MUTED); }
    }

    /** Reads every value once when the page opens (no timer); the socket checks run off the UI thread. */
    private void aboutOpen() {
        final int gen = ++aboutGen;
        aboutReading = true;
        aboutWatch.start();
        paintAboutLoad();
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
        SpannableStringBuilder vb = new SpannableStringBuilder();
        span(vb, "Version " + versionName + " ", TEXT, false);
        span(vb, "(code " + versionCode + ")", MUTED, false);
        aboutVersion.setText(vb);
        aboutBuilt.setText("Commit " + commit + " \u00b7 built " + built);
        String kind = signerKind();
        aboutSigner.setText(Character.toUpperCase(kind.charAt(0)) + kind.substring(1) + " \u00b7 GPL-3.0");
        final String user = "user " + (android.os.Process.myUid() / 100000);   // UserHandle.PER_USER_RANGE
        final long[] storage = appsStorage;
        final String history = History.read(this);
        new Thread(() -> { try {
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
                aboutReading = false;
                aboutHaveCar = true;
                aboutWatch.stop();
                for (TextView v : aboutChips.keySet()) v.setTextColor(TEXT);   // a dash of a failed read was muted
                paintAboutLoad();
                // words for people; the raw values (slot suffix, ports, persist prop) stay in the debug text
                aboutProduct.setText(fProduct);
                aboutModel.setText(Build.MODEL);
                aboutHardware.setText(Build.HARDWARE + (SysFormat.isEx5(Build.PRODUCT) ? " \u00b7 e245" : ""));
                aboutAndroid.setText(android);
                aboutSlot.setText(AboutInfo.slotWords(slot));
                aboutUser.setText("U" + user.substring(1));   // "user 11" -> "User 11"
                aboutGmw.setText(gmw ? "\u25cf  Ready" : "Not found");
                aboutGmw.setTextColor(gmw ? OK : MUTED);
                aboutSelinux.setText(AboutInfo.word(selinux));
                aboutAdb.setText(AboutInfo.adbWords(adb, WirelessAdb.PORT, WirelessAdb.isEnabledFromPortProp(persist)));
                aboutCarLine.setText("This car \u00b7 " + Build.MODEL + " \u00b7 Android " + Build.VERSION.RELEASE + "  \u25b8");
                aboutDebugText = text;
                aboutDebug.setText(text);
                aboutDebug.setTextColor(TEXT);
            });
        } catch (RuntimeException | LinkageError e) {
            runOnUiThread(() -> { if (gen == aboutGen && !isDestroyed()) aboutReadFailed(); });
        } }).start();
    }

    /** Copy / Save result in the debug card's line; the plain line comes back after 8 s. */
    private final Runnable aboutMsgReset = () -> { if (aboutMsg != null) aboutSay(ABOUT_DEBUG_LINE, MUTED); };

    private void aboutSay(String text, int color) {
        aboutMsg.setText(text);
        aboutMsg.setTextColor(color);
        ticker.removeCallbacks(aboutMsgReset);
        if (!ABOUT_DEBUG_LINE.equals(text)) ticker.postDelayed(aboutMsgReset, 8000);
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
            aboutSay("Saved: export/" + f.getName() + ". Check it before you send it to anyone.", OK);
            addHistory("About debug info saved: " + f.getAbsolutePath());
        } catch (java.io.IOException e) {
            aboutSay("Save failed: " + e.getClass().getSimpleName(), BAD);
        }
    }

    /** about-dlg-kofi: QR of the Ko-fi page, the link as the big line; Open in browser hands it to the system browser. */
    private void showKofi() {
        final Bitmap bitmap;
        try { bitmap = qrBitmap(ABOUT_KOFI, 720); } catch (WriterException e) { aboutSay("QR failed", BAD); return; }
        Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(24), dp(22), dp(24), dp(22));
        box.addView(label("Support on Ko-fi", 20, TEXT, true));
        TextView note = label("Scan with your phone. The app itself sends nothing.", 13, MUTED, false);
        box.addView(note, aboutGap(6));
        ImageView image = qrImage(bitmap);
        image.setBackground(rounded(Color.WHITE, Color.WHITE, 14));
        image.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(280), dp(280));
        ip.topMargin = dp(16);
        box.addView(image, ip);
        box.addView(label("ko-fi.com/catfishfarm", 20, TEXT, true), aboutGap(14));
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
                note.setText("No browser on this head unit: scan the QR instead");
                note.setTextColor(WARN);
            }
        });
        buttons.addView(open, withMarginLeft(0, -2, 1f, 10));
        box.addView(buttons, topMargin(18));
        showDialog(dialog, box, 470);
    }

    /** about-dlg-licenses: the parts as plain rows (selected = raised + blue edge), the text from assets on the right. */
    private void showLicenses() {
        final String[] titles = {"tailcat 0.8.0", "ZXing core 3.5.3", "EX5 Dev Tool", "Thanks"};
        final String[] subs = {"BSD-3-Clause \u00b7 Remote tunnel", "Apache-2.0 \u00b7 QR codes", "GPL-3.0 \u00b7 this app",
                "Custom Profiles, EVCC \u00b7 ideas only"};
        final String[][] files = {{"license-tailcat-BSD-3-Clause.txt"},
                {"license-zxing-Apache-2.0.txt", "license-zxing-NOTICE.txt"}, {"license-ex5-dev-tool-GPL-3.0.txt"}, {}};
        Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(22), dp(24), dp(18));
        box.addView(label("Licenses", 20, TEXT, true));
        box.addView(label("Open-source parts inside this app. Tap one to read its license.", 13, MUTED, false), topMargin(6));
        LinearLayout cols = row();
        LinearLayout list = column();
        cols.addView(list, new LinearLayout.LayoutParams(dp(270), -2));
        ScrollView sc = new ScrollView(this);
        sc.setBackground(rounded(INSET, LINE, 10));
        sc.setPadding(dp(16), dp(12), dp(16), dp(12));
        sc.setVerticalFadingEdgeEnabled(true);   // the fade at the bottom says there is more
        sc.setFadingEdgeLength(dp(40));
        TextView body = label("", 12, TEXT, false);
        body.setTypeface(Typeface.MONOSPACE);
        body.setLineSpacing(0, 1.3f);
        body.setTextIsSelectable(true);
        sc.addView(body, new FrameLayout.LayoutParams(-1, -2));
        cols.addView(sc, withMarginLeft(0, dp(370), 1f, 20));
        final LinearLayout[] items = new LinearLayout[titles.length];
        final TextView[] names = new TextView[titles.length];
        for (int i = 0; i < titles.length; i++) {
            final int k = i;
            LinearLayout it = column();
            it.setGravity(Gravity.CENTER_VERTICAL);
            it.setMinimumHeight(dp(64));
            it.setPadding(dp(14), dp(8), dp(14), dp(8));
            names[i] = label(titles[i], 15, TEXT, false);
            it.addView(names[i]);
            it.addView(label(subs[i], 13, MUTED, false), topMargin(2));
            items[i] = it;
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) ip.topMargin = dp(6);
            list.addView(it, ip);
            it.setOnClickListener(v -> {
                for (int j = 0; j < items.length; j++) items[j].setBackground(j == k ? selBg(10) : null);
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
        box.addView(cols, topMargin(16));
        LinearLayout foot = row();
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.addView(label("Texts ship inside the APK and are read from there.", 13, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = button("Close", false);   // nothing to confirm, so not blue
        close.setOnClickListener(v -> dismissAnimated(dialog));
        foot.addView(close);
        box.addView(foot, topMargin(14));
        showDialog(dialog, box, 900);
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
        c.setBackground(surface());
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
        t.setBackground(primary ? primaryFill(16) : rounded(RAISED, RAISED_LINE, 16));
        t.setForeground(feedback(16));
        return t;
    }

    private TextView navItem(String value, boolean active, String tag) {
        TextView t = label(value + (tag == null ? "" : "  ·  " + tag), 15, active ? TEXT : tag == null ? MUTED : INK3, false);
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setMinHeight(dp(48));   // 10 items x 48 dp plus 3 group captions fit the car's 668 dp window
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setSingleLine(true);
        t.setForeground(feedback(16));
        return t;
    }

    // ---- v4 shared controls (Apps, Tasks, rail) -------------------------------------------

    /** Selected row or rail item (v4): raised fill with a 3 dp accent bar on the left edge. */
    private android.graphics.drawable.Drawable selBg(int radiusDp) {
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(0xff203d59);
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
        seg.setBackground(rounded(INSET, LINE, 16));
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
            items[i].setBackground(i == on ? rounded(0xff254869, 0xff396286, 12) : null);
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
        b.setBackground(style == BTN_PRIMARY ? primaryFill(16)
                : rounded(danger ? alpha(BAD, 0x16) : RAISED, edge, 16));
        b.setForeground(feedback(16));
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
        wireYes(dialog, yes, action, hold, onYes);
        box.addView(buttons, topMargin(20));
        boolean danger = style == BTN_DANGER || style == BTN_HARD;
        dialog.getWindow().setBackgroundDrawable(rounded(PANEL, danger ? alpha(BAD, 0x88) : RAISED_LINE, 18));
        dialog.setContentView(box, new ViewGroup.LayoutParams(dp(560), -2));
        showAnimated(dialog);
    }

    /**
     * v4 confirm of the Files and Remote pages (files-dlg-delete, -install, -share-start, remote-dlg-stop): the question as
     * title, an optional line under it, the caller's blocks, then Cancel + the named action (red for delete and stop).
     * hold = the action fires after a 3 s press. The gates that run after it stay the caller's (PIN).
     */
    private void confirmV4(String title, String sub, int subColor, View[] blocks, String action, String tag, int style,
                           boolean hold, Runnable onYes, int widthDp) {
        final Dialog dialog = newDialog();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(22), dp(24), dp(22));
        TextView head = label(title, 20, TEXT, true);
        head.setLineSpacing(0, 1.1f);
        box.addView(head);
        if (sub != null) box.addView(label(sub, subColor == MUTED ? 15 : 17, subColor, false), topMargin(8));
        for (View b : blocks) box.addView(b, topMargin(16));
        LinearLayout buttons = row();
        buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView cancel = button("Cancel", false);
        cancel.setOnClickListener(v -> dismissAnimated(dialog));
        buttons.addView(cancel);
        LinearLayout yes = tagButton(action, tag, style, false);
        buttons.addView(yes, marginLeft(10));
        wireYes(dialog, yes, action, hold, onYes);
        box.addView(buttons, topMargin(20));
        boolean danger = style == BTN_DANGER || style == BTN_HARD;
        dialog.getWindow().setBackgroundDrawable(rounded(PANEL, danger ? alpha(BAD, 0x88) : RAISED_LINE, 18));
        dialog.setContentView(box, new ViewGroup.LayoutParams(dp(widthDp), -2));
        showAnimated(dialog);
    }

    /** The confirm's action button: a plain tap, or a 3 s hold ("Keep holding…") that Back or a lift cancels. */
    private void wireYes(Dialog dialog, LinearLayout yes, String action, boolean hold, Runnable onYes) {
        if (!hold) {
            yes.setOnClickListener(v -> { dismissAnimated(dialog); onYes.run(); });
            return;
        }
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
    }

    /** Inset note box with a bold lead ("This cannot be undone. The file is removed..."). */
    private TextView noteBox(String lead, String text) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        if (!lead.isEmpty()) span(b, lead + " ", TEXT, true);
        span(b, text, MUTED, false);
        TextView t = label("", 14, MUTED, false);
        t.setText(b);
        t.setLineSpacing(0, 1.25f);
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        t.setBackground(rounded(INSET, INSET, 10));
        return t;
    }

    /** Square raised tile with a line icon in the middle (Files places, rows, bar; empty states). */
    private FrameLayout iconTile(IconView icon, int sizeDp) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(rounded(RAISED, RAISED, 10));
        int s = Math.round(sizeDp * 0.5f);
        f.addView(icon, new FrameLayout.LayoutParams(dp(s), dp(s), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return f;
    }

    private static final int IC_FILE = 0, IC_FOLDER = 1, IC_APK = 2, IC_DRIVE = 3, IC_USB = 4, IC_INBOX = 5, IC_LOG = 6,
            IC_WIFI = 7, IC_LOCK = 8, IC_RESTART = 9, IC_POWER = 10, IC_CUP = 11;

    /** Small line icons drawn in code (the mocks' outline set), so no image assets are needed. */
    final class IconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        private final RectF r = new RectF();
        private int kind, color;

        IconView(Context context, int kind, int color) {
            super(context);
            this.kind = kind;
            this.color = color;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void set(int kind, int color) {
            if (kind == this.kind && color == this.color) return;
            this.kind = kind;
            this.color = color;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight()), u = s / 20f;   // drawn on a 20 x 20 grid
            c.save();
            c.translate((getWidth() - s) / 2f, (getHeight() - s) / 2f);
            paint.setColor(color);
            paint.setStrokeWidth(1.6f * u);
            paint.setStyle(Paint.Style.STROKE);
            path.rewind();
            switch (kind) {
                case IC_FOLDER:
                    path.moveTo(2 * u, 5 * u); path.lineTo(8 * u, 5 * u); path.lineTo(10 * u, 7 * u); path.lineTo(18 * u, 7 * u);
                    path.lineTo(18 * u, 16 * u); path.lineTo(2 * u, 16 * u); path.close();
                    c.drawPath(path, paint);
                    break;
                case IC_APK:   // a box seen from the corner
                    path.moveTo(10 * u, 2 * u); path.lineTo(17 * u, 6 * u); path.lineTo(17 * u, 14 * u); path.lineTo(10 * u, 18 * u);
                    path.lineTo(3 * u, 14 * u); path.lineTo(3 * u, 6 * u); path.close();
                    path.moveTo(3 * u, 6 * u); path.lineTo(10 * u, 10 * u); path.lineTo(17 * u, 6 * u);
                    path.moveTo(10 * u, 10 * u); path.lineTo(10 * u, 18 * u);
                    c.drawPath(path, paint);
                    break;
                case IC_DRIVE:
                    r.set(3 * u, 4 * u, 17 * u, 16 * u);
                    c.drawRoundRect(r, 2 * u, 2 * u, paint);
                    c.drawLine(6 * u, 12.5f * u, 9 * u, 12.5f * u, paint);
                    break;
                case IC_USB:
                    c.drawLine(10 * u, 2 * u, 10 * u, 15 * u, paint);
                    c.drawCircle(10 * u, 16.5f * u, 1.6f * u, paint);
                    path.moveTo(10 * u, 12 * u); path.lineTo(6 * u, 9 * u); path.lineTo(6 * u, 7 * u);
                    path.moveTo(10 * u, 10 * u); path.lineTo(14 * u, 7.5f * u); path.lineTo(14 * u, 5.5f * u);
                    c.drawPath(path, paint);
                    path.rewind();
                    path.moveTo(8 * u, 4.5f * u); path.lineTo(10 * u, 2 * u); path.lineTo(12 * u, 4.5f * u);
                    c.drawPath(path, paint);
                    break;
                case IC_INBOX:
                    r.set(3 * u, 4 * u, 17 * u, 16 * u);
                    c.drawRoundRect(r, 2 * u, 2 * u, paint);
                    path.moveTo(3 * u, 11 * u); path.lineTo(7 * u, 11 * u); path.lineTo(8 * u, 13 * u); path.lineTo(12 * u, 13 * u);
                    path.lineTo(13 * u, 11 * u); path.lineTo(17 * u, 11 * u);
                    c.drawPath(path, paint);
                    break;
                case IC_LOG:
                    r.set(4 * u, 2 * u, 16 * u, 18 * u);
                    c.drawRoundRect(r, 2 * u, 2 * u, paint);
                    for (int i = 0; i < 3; i++) c.drawLine(7 * u, (7 + 3 * i) * u, 13 * u, (7 + 3 * i) * u, paint);
                    break;
                case IC_WIFI:
                    for (int i = 0; i < 3; i++) {
                        float k = (3 + 3.5f * i) * u;
                        r.set(10 * u - k, 15 * u - k, 10 * u + k, 15 * u + k);
                        c.drawArc(r, 225, 90, false, paint);
                    }
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(10 * u, 15 * u, 1.3f * u, paint);
                    break;
                case IC_LOCK:
                    r.set(4 * u, 9 * u, 16 * u, 18 * u);
                    c.drawRoundRect(r, 2 * u, 2 * u, paint);
                    r.set(6.5f * u, 3 * u, 13.5f * u, 12 * u);
                    c.drawArc(r, 180, 180, false, paint);
                    c.drawLine(6.5f * u, 7.5f * u, 6.5f * u, 9 * u, paint);
                    c.drawLine(13.5f * u, 7.5f * u, 13.5f * u, 9 * u, paint);
                    break;
                case IC_RESTART:   // circular arrow
                    r.set(4 * u, 4 * u, 16 * u, 16 * u);
                    c.drawArc(r, -60, 300, false, paint);
                    path.moveTo(7.05f * u, 7.3f * u); path.lineTo(8.2f * u, 4.1f * u); path.lineTo(4.85f * u, 3.5f * u);   // head at the arc end
                    c.drawPath(path, paint);
                    break;
                case IC_POWER:
                    r.set(4 * u, 4.5f * u, 16 * u, 16.5f * u);
                    c.drawArc(r, -50, 280, false, paint);
                    c.drawLine(10 * u, 2.5f * u, 10 * u, 9.5f * u, paint);
                    break;
                case IC_CUP:   // cup with a handle and steam
                    path.moveTo(4 * u, 8 * u); path.lineTo(14 * u, 8 * u); path.lineTo(14 * u, 13 * u);
                    path.quadTo(14 * u, 17 * u, 9 * u, 17 * u); path.quadTo(4 * u, 17 * u, 4 * u, 13 * u); path.close();
                    c.drawPath(path, paint);
                    r.set(12.5f * u, 9 * u, 17.5f * u, 13.5f * u);
                    c.drawArc(r, -90, 180, false, paint);
                    c.drawLine(7 * u, 3 * u, 7 * u, 5.5f * u, paint);
                    c.drawLine(10.5f * u, 3 * u, 10.5f * u, 5.5f * u, paint);
                    break;
                default:   // file with a folded corner
                    path.moveTo(5 * u, 2 * u); path.lineTo(12 * u, 2 * u); path.lineTo(16 * u, 6 * u); path.lineTo(16 * u, 18 * u);
                    path.lineTo(5 * u, 18 * u); path.close();
                    path.moveTo(12 * u, 2 * u); path.lineTo(12 * u, 6 * u); path.lineTo(16 * u, 6 * u);
                    c.drawPath(path, paint);
            }
            c.restore();
        }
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
            setBackground(rounded(INSET, LINE, 32));
            off.setBackground(checked ? null : rounded(RAISED, RAISED_LINE, 26));
            off.setTextColor(checked ? INK3 : TEXT);
            on.setBackground(checked ? primaryFill(26) : null);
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

    /** Ring countdown: dim track plus a neutral arc that shrinks with the remaining code life. Square, centred, 250 dp at most. */
    final class RingView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private long remaining;   // code countdown ms, or the arc's time left / lockout left
        private long total;       // the arc's full length in ms; 0 = full ring
        private int arcColor;     // 0 = the code countdown (neutral white sweep)
        private long setAtMs;

        RingView(Context context) {
            super(context);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(12));
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        /** Code countdown in neutral white, sweeping down over the 45 s code. 0 = empty track. */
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
            float pad = dp(12) / 2f + 1, side = Math.min(Math.min(getWidth(), getHeight()), dp(RING_MAX_DP));
            float x = (getWidth() - side) / 2f, y = (getHeight() - side) / 2f;
            rect.set(x + pad, y + pad, x + side - pad, y + side - pad);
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
                paint.setColor(TEXT);   // neutral while waiting: blue is for actions, orange is gone (v4)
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
            paint.setColor(Motion.blend(RAISED_LINE, ACCENT, frac));
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, h / 2, h / 2, paint);
            paint.setColor(Motion.blend(TEXT, ON_ACCENT, frac));
            float r = h / 2 - h * 0.1f;
            float cx = h / 2 + (w - h) * frac;
            canvas.drawCircle(cx, h / 2, r, paint);
        }
    }
}
