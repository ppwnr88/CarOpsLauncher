package io.github.homelouis.carops;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.util.Log;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.text.Collator;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

public class MainActivity extends Activity {
    private static final long SKIP_MS = 24 * 3_600_000L;
    private static final int PICK_PHOTO = 1, ASK_LOCATION = 2, SLOTS = 6;
    private static final int MAP_SLOT = SLOTS, MUSIC_SLOT = SLOTS + 1; // Chosen on the same page as the app bar.
    private static final int MIN_SHARE = 30; // Percent. Narrower than this, map apps hide their buttons.
    private static final int DRIVE_MS = 45_000;
    private static final long PICK_MS = 10_000;
    private static final int HOME = 0, APPS = 1, SETTINGS = 2, CARE = 3, SPLIT = 4, HELP = 5;
    private static final int FULL = 1;
    private static final int FREEFORM = 5; // Android's windowing mode for apps in a window.
    /** Android 11, as on the Q11, does not shrink a full-screen app that is opened again with a smaller size. */
    private static final boolean OLD_WINDOWS = Build.VERSION.SDK_INT <= 30;
    private static final String OWN_SETTINGS = "@settings", CAR_SETTINGS = "@car", SPLIT_APPS = "@split", AUTO = "";
    private final String[][] sections = {{"theme", Lang.t("ธีม", "Theme")}, {"road", Lang.t("รถและถนน", "Car and road")}, {"bg", Lang.t("พื้นหลัง", "Background")}, {"look", Lang.t("หน้าตา", "Look")},
            {"apps", Lang.t("เลือกแอป", "Choose apps")}, {"care", Lang.t("ขับขี่และดูแลรถ", "Driving and care")}, {"map", Lang.t("แผนที่และอากาศ", "Map and weather")}, {"sys", Lang.t("ระบบ", "System")}};
    private final String[][] scenes = {{"road", Lang.t("ถนน", "Road")}, {"sky", Lang.t("ท้องฟ้า", "Sky")}, {"terrain", Lang.t("ภูมิประเทศ", "Terrain")}, {"bars", Lang.t("คลื่นเสียง", "Sound bars")},
            {"glow", Lang.t("แสงนุ่ม", "Soft glow")}, {"rings", Lang.t("วงแหวน", "Rings")}, {"slit", Lang.t("เส้นแสง", "Light line")}, {"alu", Lang.t("อะลูมิเนียม", "Aluminium")}, {"flute", Lang.t("กระจกลอน", "Fluted glass")}, {"fold", Lang.t("แผ่นโค้ง", "Curved sheets")},
            {"gauge", Lang.t("มาตรวัด", "Gauge")}, {"plain", Lang.t("เรียบ", "Plain")}, {"hills", Lang.t("ภูเขา", "Hills")},
            {"wave", Lang.t("คลื่น", "Waves")}, {"city", Lang.t("เมือง", "City")}, {"photo", Lang.t("รูปของฉัน", "My photo")}};
    /** Words that identify an app: they pick the first dock and give known apps a line icon. */
    private static final Object[][] KNOWN = {
            {R.drawable.ic_radio, "radio", "วิทยุ"}, {R.drawable.ic_youtube, "youtube"},
            {R.drawable.ic_phone, "phone", "dialer", "โทร"}, {R.drawable.ic_bluetooth, "bluetooth", "บลูทูธ"},
            {R.drawable.ic_camera, "camera", "กล้อง", "avin"}, {R.drawable.ic_map, "maps", "แผนที่", "waze"},
            {R.drawable.ic_music, "music", "เพลง", "spotify"}, {R.drawable.ic_video, "video", "วิดีโอ"},
            {R.drawable.ic_web, "chrome", "browser"}, {R.drawable.ic_files, "files", "ไฟล์", "file manager"}};

    private static final class App {
        String label;
        ComponentName component;
        Drawable icon;
        int line; // Line icon resource, or 0.
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<App> apps = new ArrayList<>();
    private SharedPreferences prefs;
    private AudioManager audio;
    private MediaSessionManager sessions;
    private CarData car;
    private Drive drive;
    private Care care;
    private Session session;
    private FrameLayout musicHold; // The reminder to take a break lies in the place of the music, which no map window covers.
    private int restLeft; // Seconds that the reminder still shows on Home. It waits while another page or app is open.

    private Look look;
    private Backdrop backdrop;
    private FrameLayout root, stage; // stage holds the moving background with root on top.
    private LiveView live;
    private final LiveView.State scene = new LiveView.State();
    private final ExecutorService pictures = Executors.newSingleThreadExecutor();
    private final java.util.Map<String, Bitmap> thumbs = new java.util.HashMap<>();
    private Bitmap shot;
    private String shotScene = "";
    private boolean liveFails, enter = true;
    private long demoUntil;
    private int wheelVotes;
    private int page = HOME, slot = 0, selected = 0;
    private boolean quick, wasDark, fetching;
    private String section = "theme", undo;
    private Bitmap photo;

    // Live parts of the current screen; null when that screen is not showing.
    private boolean dateLine, dateShort, monthShort, dateWeather, dateDust;
    private TextView clock, date, song, artist, volume, heading, wxTemp, wxText, wxRange, wxDust;
    private ImageView art, play, mute, arrow, wxIcon;
    private Bar songBar, volumeBar;
    private int playInk = 0xFF07243C;
    private GaugeView gauge;
    private CompassView compass;
    private boolean askSide; // First start: which side is the steering wheel on?
    private LinearLayout strip;
    private Care.Item picked; // Chosen by tapping the strip; null shows the one due soonest.
    private long pickedAt;
    private final Runnable unpick = () -> { if (strip != null) fillStrip(); };
    private int shownOdo;
    private boolean asking; // A dialog is open, so the map window must stay below us.
    private AlertDialog orbitDialog;
    private ScrollView scroller;
    private String scrollKey = "";

    // The real maps app, shown as a window over the map card.
    private View mapWell;
    private final Rect mapAt = new Rect();
    private boolean started, mapShown, mapFails;
    private boolean mapOut; // A map window was opened and not covered since. mapShown can be false while it is still there.
    private boolean top; // Nothing is in front of us, not even the map.
    private long leftAt; // When another app was opened from here; 0 once we are back.
    private Runnable hunt; // Not null while huntMap() is busy.
    private int hunted, lastProbe, hunts;
    private final java.util.Set<Integer> notMaps = new java.util.HashSet<>(); // Task numbers that huntMap() need not try (again).
    private int placing, probes; // Counters: leaving the page raises placing, which stops a map on its way.
    private long mapDockedAt, touchedAt, resizedAt;
    private int mapReturns;
    private String splitShown = "";

    // Two apps side by side, as windows over these views. Index 0 is the main app, which gets the larger part.
    private final View[] wells = new View[2];
    private final Rect[] wellsAt = {new Rect(), new Rect()};
    private int picking = -1; // Which of the two is being chosen.
    private TextView splitSpeed;
    private boolean videoTold, dragging; // dragging: the line between the two apps is being moved.
    private String openedApp; // Opened in full, to learn its task number when we are back.
    private int openedAfter, openedProbe;

    // A newer release covers Home until it is installed or skipped for a day, but only while the car is parked.
    private Update update;
    private boolean behind; // See pageBehind().
    private boolean helpMusic, helpAway; // Which help page, and whether one of its buttons opened Android's settings.
    private boolean updateShown, checking, installing, askedAgain, openUpdate; // openUpdate: the driver opened the update page, so it need not wait until the car is parked.
    private long nextCheck, movedAt;

    private final BroadcastReceiver installs = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask == null) return;
                pageBehind();
                startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }
            if (status == PackageInstaller.STATUS_SUCCESS) return; // Android restarts us.
            Log.w("CarOps", "install " + status + " " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            installEnded();
        }
    };

    private MediaController media;
    private boolean listening;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionListener = this::useSession;
    private final MediaController.Callback mediaCallback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState s) { showMedia(); }
        @Override public void onMetadataChanged(MediaMetadata m) { showMedia(); }
        @Override public void onSessionDestroyed() { connectMedia(); }
    };
    private final BroadcastReceiver ticks = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            // Android can drop our GPS request, for example after an app update. Ask again each minute while there is no speed.
            if (Intent.ACTION_TIME_TICK.equals(i.getAction()) && drive.speed < 0) drive.start();
            if ("android.media.VOLUME_CHANGED_ACTION".equals(i.getAction())
                    || "android.media.STREAM_MUTE_CHANGED_ACTION".equals(i.getAction())) { showVolume(); return; }
            if (isDark() != wasDark || mustUpdate() != updateShown || page == HOME && look != null && !wasDark && look.dark != darkPicture(background())) build(); else showTime();
            refreshWeather();
            checkUpdate(false);
        }
    };
    private BroadcastReceiver power;
    private long parkedAt; // The engine went off.
    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    };
    private final Runnable dockMap = this::dockMapNow;
    private final Runnable progress = new Runnable() {
        @Override public void run() { showProgress(); feed(); handler.postDelayed(this, 1000); }
    };

    /** Goes on while another app is in front, unlike progress. */
    private final Runnable driving = new Runnable() {
        @Override public void run() {
            handler.removeCallbacks(this);
            if (session == null) return;
            if (session.tick(started ? drive.speed : -1)) rest();
            else if (session.hours() == 0 && restLeft > 0) endRest(); // A new drive.
            else if (restLeft > 0 && started && musicHold != null && --restLeft == 0) endRest();
            if (started && gauge != null) gauge.setDrive(session.time());
            handler.postDelayed(this, session.next() + (started ? 0 : 4000));
        }
    };

    // ---- Lifecycle ----

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        mapFails = mapGone();
        audio = getSystemService(AudioManager.class);
        sessions = getSystemService(MediaSessionManager.class);
        care = new Care(prefs);
        car = new CarData(this, prefs, this::showCar, () -> { if (started && look != null) feed(); });
        drive = new Drive(this, prefs, car, this::onSpeed);
        if (prefs.getBoolean("driveTime", true)) session = new Session(this, prefs);
        handler.post(driving);
        photo = BitmapFactory.decodeFile(photoFile().getPath());
        stage = new FrameLayout(this);
        root = new FrameLayout(this);
        stage.addView(root, new FrameLayout.LayoutParams(-1, -1));
        // Three starts in a row that ended early: the moving background may be what this unit cannot take.
        liveFails = !LiveView.supported(this) || prefs.getInt("liveTries", 0) >= 3;
        // The unit's own top bar takes part of the screen, so measure what is really ours.
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) { resizedAt = SystemClock.uptimeMillis(); handler.post(this::build); }
        });
        setContentView(stage);

        IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(packages, f, RECEIVER_NOT_EXPORTED); else registerReceiver(packages, f);
        IntentFilter done = new IntentFilter(Update.RESULT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(installs, done, RECEIVER_NOT_EXPORTED); else registerReceiver(installs, done);
        if (Parked.supported(this)) power = Parked.listen(this, this::onPower);
        loadApps();
        askSide = !prefs.contains("side") && freshInstall();
        if (!askSide && !drive.allowed() && state == null) askLocation();
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction("android.media.VOLUME_CHANGED_ACTION");
        f.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(ticks, f, RECEIVER_NOT_EXPORTED); else registerReceiver(ticks, f);
        if (Parked.supported(this)) car.start();
        drive.start();
        connectMedia();
        handler.post(progress);
        if (page == HELP) helpBack();
        if (look != null && (isDark() != wasDark || mustUpdate() != updateShown || lowMemory() && live == null && moving(background()))) build();
        checkUpdate(false);
        showAll();
        refreshWeather();
        started = true;
        if (hunt != null) huntEnds();
        if (prefs.getBoolean("parkedHome", false) || prefs.contains("updating")) prefs.edit().remove("parkedHome").remove("updating").apply(); // Home is back.
        handler.post(driving);
        leftAt = 0;
        if (openedApp != null) {
            String app = openedApp;
            openedApp = null;
            if (openedProbe == probes) probe(after -> { if (after - openedAfter == 2) prefs.edit().putInt("task:" + app, openedAfter + 1).apply(); });
        }
        if (live != null) { live.onResume(); live.show(homeShown()); }
        dockMapSoon();
    }

    /** Android 9 has no onTopResumedActivityChanged(). There only one app is resumed, so this means the same. The touch that caused it comes a moment later. */
    @Override protected void onResume() {
        super.onResume();
        handler.postDelayed(() -> { if (started) helpAway = false; }, 600); // Not at once: onNewIntent() still needs it when Home was pressed.
        if (Build.VERSION.SDK_INT < 29) handler.postDelayed(() -> onTopResumedActivityChanged(true), 100);
    }

    /** We are in front again, for example after Back closed the full map. */
    @Override public void onTopResumedActivityChanged(boolean top) {
        this.top = top;
        if (!top || !started) return;
        long now = SystemClock.uptimeMillis();
        // Android sometimes lifts Home over the map after a touch. Without a touch, the window went away by itself: do not loop.
        if (mapShown) { if (now - mapDockedAt < 5000 && now - touchedAt > 1500) mapWentAway(); else mapReturns = 0; }
        mapShown = false;
        dockMapSoon();
    }

    /** Some units put the map window away as soon as it opens. Trying again and again would only make the card flash. */
    private void mapWentAway() {
        mapReturns++;
        if (page == SPLIT || prefs.getBoolean("mapStays", false)) { if (mapReturns >= 4) stopDocking(); return; }
        if (mapReturns < 4) return;
        prefs.edit().putLong("mapGone", installedAt()).apply();
        stopDocking();
    }

    /** The map never stayed in the card on this unit. An update of CarOps or the switch in Settings tries again. */
    private boolean mapGone() { return prefs.getLong("mapGone", 0) == installedAt(); }

    private long installedAt() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime; } catch (PackageManager.NameNotFoundException e) { return -1; }
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        touchedAt = SystemClock.uptimeMillis();
        return super.dispatchTouchEvent(e);
    }

    @Override protected void onStop() {
        started = mapShown = mapOut = false;
        if (live != null) { live.show(false); live.onPause(); }
        demoUntil = 0;
        // A window leaves us visible. If maps covered us instead, it was already open in full. Android gives apps no way
        // to shrink it, so stop trying, or Home could never be reached.
        if (mapDockedAt != 0 && SystemClock.uptimeMillis() - mapDockedAt < 3000) {
            if (OLD_WINDOWS && page == HOME && lastProbe > 0) huntMap();
            else if (OLD_WINDOWS && page == SPLIT) handler.postDelayed(() -> { if (!started) stopDocking(); }, 1500); // shrinkMap() may still fix it.
            else stopDocking();
        }
        mapDockedAt = 0;
        handler.removeCallbacks(dockMap);
        if (orbitDialog != null) orbitDialog.dismiss();
        unregisterReceiver(ticks);
        handler.removeCallbacks(progress);
        car.stop();
        drive.stop();
        if (listening) sessions.removeOnActiveSessionsChangedListener(sessionListener);
        listening = false;
        setController(null);
        super.onStop();
    }

    /** On units with little memory the moving background makes room for the app in front. onStart() makes it again. */
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (!started && lowMemory() && level >= TRIM_MEMORY_RUNNING_LOW && level != TRIM_MEMORY_UI_HIDDEN) dropLive();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(driving);
        unregisterReceiver(packages);
        unregisterReceiver(installs);
        if (power != null) unregisterReceiver(power);
        worker.shutdownNow();
        pictures.shutdownNow();
        super.onDestroy();
    }

    /** See Parked. Nothing to do when another app covers Home: the unit may bring that one back. */
    private void onPower(boolean on) {
        parkedAt = 0;
        prefs.edit().putBoolean("parkedHome", !on && started).apply();
        if (on) { dockMapSoon(); return; }
        if (!started) return;
        parkedAt = SystemClock.uptimeMillis();
        placing++; // A map on its way would come out on top.
        mapShown = false;
        startActivity(new Intent(this, Parked.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    /** The Home button was pressed while we were already open. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra("stay", false)) return; // Sent by coverMap().
        if (mapShown && !prefs.getBoolean("mapStays", false) && SystemClock.uptimeMillis() - mapDockedAt < 2500) mapWentAway(); // Once may be the driver, but not that fast every time.
        mapShown = false; // Home now lies on top of the map window.
        leftAt = 0;
        if (page == HELP && helpAway) return; // Back from Android's settings, to the next step.
        go(HOME);
        dockMapSoon();
    }

    @Override public void onBackPressed() {
        if (openUpdate) { openUpdate = false; build(); }
        else if (page == SPLIT && picking >= 0 && splitApp(0) != null && splitApp(1) != null) pickFor(-1);
        else if (page == SETTINGS && section.equals("paint")) { section = "road"; build(); }
        else if (page != HOME || quick) go(HOME);
        else if (!isDefaultHome()) finish();
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (code == ASK_LOCATION) { drive.start(); build(); }
    }

    // ---- Screens ----

    private void go(int to) {
        boolean same = page == to && !quick && !openUpdate;
        openUpdate = false;
        if (to != HOME || page == SPLIT) coverMap();
        if (page == SPLIT && to != SPLIT) mapFails = mapGone(); // That was about the two apps, not the map card.
        page = to;
        quick = false;
        if (!same) build();
    }

    private boolean isDark() {
        String m = prefs.getString("mode", "auto");
        int h = java.time.LocalTime.now().getHour();
        return m.equals("dark") || m.equals("auto") && (h >= 18 || h < 6);
    }

    private void set(String key, Object v) {
        SharedPreferences.Editor e = prefs.edit();
        if (v instanceof Boolean) e.putBoolean(key, (Boolean) v);
        else if (v instanceof Integer) e.putInt(key, (Integer) v);
        else e.putString(key, (String) v);
        e.apply();
        if (key.equals("music")) connectMedia();
        if (key.equals("lowMemory")) prefs.edit().remove("lowLevel").remove("lowUses").apply();
        if (key.equals("driveTime")) { // Off and on starts again from zero.
            session = v.equals(true) ? new Session(this, prefs) : null;
            if (session != null) session.restart();
            restLeft = 0;
            handler.post(driving);
        }
        if (key.equals("embed") || key.equals("nav")) { // Try again.
            prefs.edit().remove("mapGone").remove("mapStays").apply();
            mapFails = false;
            mapReturns = 0;
        }
        build();
    }

    private void build() {
        int w = root.getWidth(), h = root.getHeight();
        if (w == 0 || h == 0 || isDestroyed()) return;
        int keep = scroller == null ? 0 : scroller.getScrollY();
        String key = page + section;
        wasDark = isDark();
        updateShown = mustUpdate();
        boolean home = homeShown();
        String bg = background();
        boolean moving = LiveView.SCENES.contains(bg);
        look = new Look(home ? Look.unit(w, h) : Math.min(w / 1250f, h / 696f), wasDark || home && darkPicture(bg), prefs.getInt("glass", 4));
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(look.dark ? 0xFF17191C : 0xFFFBFCFD)); // Shows behind the top bar.
        // Dark icons on a light screen.
        if (Build.VERSION.SDK_INT >= 30) getWindow().getInsetsController().setSystemBarsAppearance(look.dark ? 0 : 8 | 16, 8 | 16);
        else getWindow().getDecorView().setSystemUiVisibility(look.dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        root.removeAllViews();
        clock = date = song = artist = volume = heading = wxTemp = wxText = wxRange = wxDust = null;
        art = play = mute = arrow = wxIcon = null;
        songBar = volumeBar = null;
        gauge = null;
        musicHold = null;
        compass = null;
        strip = null;
        shownOdo = odo();
        mapWell = null;
        wells[0] = wells[1] = null;
        splitSpeed = null;
        scroller = null;

        useLive(moving, bg, home);
        backdrop = new Backdrop(this, look, bg, photo, moving && home, !moving ? null : bg.equals(shotScene) ? shot : thumb(bg));
        root.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        if (updateShown) {
            coverMap();
            root.addView(updatePage(), new FrameLayout.LayoutParams(-1, -1));
        } else if (askSide) {
            coverMap();
            root.addView(sidePage(), new FrameLayout.LayoutParams(-1, -1));
        } else if (page == HOME) {
            Theme theme = Theme.of(prefs.getString("theme", "road"));
            root.addView(theme.id.equals("now") && !Look.tall(w, h) ? home() : home(theme), new FrameLayout.LayoutParams(-1, -1));
            if (quick) root.addView(quickPanel());
            dockMapSoon();
        } else if (page == SPLIT && picking < 0) {
            root.addView(splitPage(), new FrameLayout.LayoutParams(-1, -1));
            dockMapSoon();
        } else {
            LinearLayout sheet = box(true);
            sheet.setClickable(true);
            sheet.setPadding(px(40), px(16), px(40), px(28));
            backdrop.applyGlass(sheet, 0, look.sheet);
            if (page == APPS) appsPage(sheet);
            else if (page == SETTINGS) settingsPage(sheet);
            else if (page == SPLIT) splitPicker(sheet);
            else if (page == HELP) helpPage(sheet);
            else carePage(sheet);
            root.addView(sheet, new FrameLayout.LayoutParams(-1, -1));
        }
        if (scroller != null && key.equals(scrollKey) && keep > 0) {
            ScrollView s = scroller;
            s.post(() -> s.scrollTo(0, keep));
        }
        scrollKey = key;
        showAll();
    }

    // ---- Updates ----

    private void onSpeed() {
        learnWheel();
        if (drive.speed > 5) movedAt = SystemClock.elapsedRealtime();
        if (look != null && mustUpdate() != updateShown) build();
        if (page == SPLIT && drive.speed > 5) stopVideo();
        showSpeed();
    }

    /** Parked: not driven since start-up, or standing for three minutes, which is longer than a red light. Without GPS, as in a garage, ten. */
    private boolean parked() {
        return drive.speed <= 5 && (movedAt == 0 || SystemClock.elapsedRealtime() - movedAt > (drive.speed >= 0 ? 180_000 : 600_000));
    }

    /** By itself the update page only covers the screen of a parked car. Opened by hand it shows at any time. */
    private boolean mustUpdate() { return update != null && (openUpdate || parked() && !skipped()); }

    private void showUpdate() {
        openUpdate = true;
        quick = false;
        build();
    }

    private boolean skipped() {
        long left = prefs.getLong("skipUntil", 0) - System.currentTimeMillis();
        return update.version.equals(prefs.getString("skip", "")) && left > 0 && left <= SKIP_MS; // The clock may have been set back.
    }

    /** Every hour, or in ten minutes when it fails, for example without internet. Goes on after one is found, for a still newer one. */
    private void checkUpdate(boolean asked) {
        if (installing || !asked && SystemClock.elapsedRealtime() < nextCheck) return;
        if (asked && update != null) { showUpdate(); return; }
        if (asked) say(Lang.t("กำลังตรวจและโหลดอัปเดต รอสักครู่", "Checking for updates and downloading. One moment"));
        if (checking) { askedAgain |= asked; return; } // The answer of the check that is running is for this tap too.
        checking = true;
        Update have = update;
        askedAgain = asked;
        worker.execute(() -> {
            Update found = null;
            boolean ok = false;
            try { found = Update.find(this, have); ok = true; } catch (Exception e) { Log.w("CarOps", "update check", e); }
            Update u = found;
            boolean fine = ok;
            runOnUiThread(() -> {
                checking = false;
                nextCheck = SystemClock.elapsedRealtime() + (fine ? 3_600_000L : 600_000L);
                if (u != null && !installing) update = u;
                boolean tell = askedAgain;
                if (tell) prefs.edit().remove("skip").apply();
                if (tell && update != null) {
                    if (page == SETTINGS) openUpdate = true;
                    else if (!parked()) say(Lang.t("อัปเดตพร้อมแล้ว กดได้ที่ ทางลัด", "The update is ready. Open it from Shortcuts")); // Went on to the map meanwhile: do not cover it.
                }
                else if (tell && update == null) say(fine ? Lang.t("ใช้เวอร์ชันล่าสุดอยู่แล้ว", "You have the latest version") : Lang.t("ตรวจอัปเดตไม่ได้ ลองใหม่ตอนมีเน็ต", "Could not check. Try again with internet"));
                if (mustUpdate() != updateShown || updateShown && u != null) build();
            });
        });
    }

    /** An upright screen: see Look.tall(). */
    private boolean upright() { return Look.tall(root.getWidth(), root.getHeight()); }

    private boolean homeShown() { return page == HOME && !updateShown && !askSide; }

    /** False after an update: those drivers already know their screen. */
    private boolean freshInstall() {
        try {
            android.content.pm.PackageInfo p = getPackageManager().getPackageInfo(getPackageName(), 0);
            return p.firstInstallTime == p.lastUpdateTime;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) { return false; }
    }

    private View sidePage() {
        LinearLayout sheet = box(true);
        sheet.setClickable(true);
        sheet.setGravity(Gravity.CENTER);
        backdrop.applyGlass(sheet, 0, look.sheet);
        TextView title = text(Lang.t("พวงมาลัยรถคุณอยู่ฝั่งไหน", "Which side is your steering wheel on?"), 38, look.ink, true);
        title.setGravity(Gravity.CENTER);
        sheet.addView(title, size(1100, -2, 0));
        gap(sheet, 10);
        TextView about = text(Lang.t("ปุ่มที่ใช้บ่อยจะอยู่ใกล้คนขับ เปลี่ยนทีหลังได้ที่ ตั้งค่า > หน้าตา", "The main buttons go near the driver. Change it later in Settings > Look"), 22, look.dim, false);
        about.setGravity(Gravity.CENTER);
        sheet.addView(about, size(1100, -2, 0));
        gap(sheet, 34);
        LinearLayout both = box(false);
        for (String side : new String[]{"left", "right"}) {
            LinearLayout card = box(true);
            card.setGravity(Gravity.CENTER);
            card.setPadding(px(10), px(10), px(10), px(20));
            ImageView car = new ImageView(this);
            car.setScaleType(ImageView.ScaleType.CENTER_CROP);
            car.setImageResource(side.equals("left") ? look.dark ? R.drawable.side_left_dark : R.drawable.side_left_light : look.dark ? R.drawable.side_right_dark : R.drawable.side_right_light);
            car.setClipToOutline(true);
            car.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(22)); }
            });
            card.addView(car, size(-1, 0, 1));
            gap(card, 16);
            String name = side.equals("left") ? Lang.t("พวงมาลัยซ้าย", "Left") : Lang.t("พวงมาลัยขวา", "Right");
            TextView t = text(name, 28, look.ink, true);
            t.setGravity(Gravity.CENTER);
            card.addView(t, size(-1, -2, 0));
            card.setContentDescription(name);
            press(card, look.soft, 30, v -> {
                askSide = false;
                prefs.edit().putString("side", side).apply();
                enter = true;
                build();
                if (!drive.allowed()) askLocation();
            });
            if (both.getChildCount() > 0) gap(both, 28);
            both.addView(card, size(540, 334, 0));
        }
        sheet.addView(both, size(-2, -2, 0));
        return sheet;
    }

    private void installUpdate() {
        if (!getPackageManager().canRequestPackageInstalls()) {
            say(Lang.t("อนุญาตให้ CarOps ติดตั้งแอปก่อน แล้วกลับมากดอีกครั้ง", "Allow CarOps to install apps, then come back and tap again"));
            open(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", getPackageName(), null)));
            return;
        }
        installing = true;
        build();
        Update u = update;
        worker.execute(() -> {
            try { u.install(this); } catch (Exception e) { Log.w("CarOps", "install", e); runOnUiThread(this::installEnded); }
        });
    }

    /**
     * Android 10 and 11 close us to install the update, and with a map window open they show that map and no home screen. Updated.goHome() may
     * come back only with access to notifications and while an app of the system itself can be seen, so put one behind the question.
     */
    private void pageBehind() {
        if (!OLD_WINDOWS || Build.VERSION.SDK_INT < 29 || !listening || !canDock() || mapTask() == 0) return;
        try {
            startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            behind = true;
            prefs.edit().putString("updating", Update.current(this)).apply();
        } catch (RuntimeException e) { Log.w("CarOps", "settings", e); }
    }

    private void installEnded() {
        installing = false;
        if (behind) comeToFront();
        behind = false;
        say(Lang.t("ยังไม่ได้อัปเดต", "Not updated"));
        build();
    }

    private View updatePage() {
        LinearLayout sheet = box(true);
        sheet.setClickable(true);
        sheet.setGravity(Gravity.CENTER);
        backdrop.applyGlass(sheet, 0, look.sheet);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        sheet.addView(logo, size(130, 130, 0));
        TextView title = text(Lang.t("มีเวอร์ชันใหม่", "New version available"), 34, look.ink, true);
        title.setGravity(Gravity.CENTER);
        sheet.addView(title, size(900, -2, 0));
        gap(sheet, 10);
        TextView about = text(Lang.t("เวอร์ชัน ", "Version ") + update.version, 20, look.dim, false);
        about.setGravity(Gravity.CENTER);
        sheet.addView(about, size(900, -2, 0));
        if (!update.notes.isEmpty()) {
            gap(sheet, 20);
            TextView news = text(update.notes, 21, look.ink, false);
            news.setSingleLine(false);
            news.setLineSpacing(px(6), 1);
            news.setPadding(px(30), px(20), px(30), px(20));
            news.setBackground(round(look.soft, 24));
            View box = scroll(news);
            sheet.addView(box, size(820, -2, 0));
            // Long notes scroll, so the buttons always stay on the screen.
            box.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (b - t > px(250)) v.post(() -> { v.getLayoutParams().height = px(250); v.requestLayout(); });
            });
        }
        gap(sheet, 28);
        sheet.addView(pill(installing ? Lang.t("กำลังติดตั้ง...", "Installing...") : Lang.t("อัปเดตเลย", "Update now"), look.accent, look.onAccent, v -> { if (!installing) installUpdate(); }), size(420, 76, 0));
        gap(sheet, 14);
        sheet.addView(pill(Lang.t("ข้ามไปก่อน", "Skip for now"), look.soft, look.ink, v -> {
            installing = openUpdate = false;
            prefs.edit().putString("skip", update.version).putLong("skipUntil", System.currentTimeMillis() + SKIP_MS).apply();
            build();
        }), size(420, 64, 0));
        return sheet;
    }

    private void showAll() {
        if (look == null) return;
        showTime();
        showSpeed();
        showMedia();
        showVolume();
        showWeather();
    }

    private View home() {
        LinearLayout all = box(false);
        all.setPadding(px(28), px(8), px(28), px(24));
        float spare = Math.max(0, root.getWidth() / look.u - 1250); // On a long screen the map gets more than half of it, not all for the music.
        all.addView(mapCard(664), size(Math.round(330 + spare * .6f), -1, 0));
        gap(all, 20);

        LinearLayout right = box(true);
        LinearLayout top = box(false);
        LinearLayout time = box(false);
        time.setGravity(Gravity.CENTER_VERTICAL);
        time.setPadding(px(28), 0, px(28), 0);
        backdrop.applyGlass(time, 30, 0);
        clock = text("", 84, look.ink, false);
        dateLine = dateWeather = monthShort = false;
        dateDust = !prefs.getBoolean("wx", true);
        date = text("", 21, look.ink, false);
        date.setSingleLine(false);
        date.setGravity(Gravity.END);
        date.setOnClickListener(v -> tellDust());
        time.addView(clock);
        time.addView(date, size(0, -2, 1));
        top.addView(time, size(0, -1, 1));
        if (prefs.getBoolean("wx", true)) {
            gap(top, 20);
            top.addView(weatherCard(412), size(0, -1, 1));
        }
        int grow = barGrow(1);
        right.addView(top, size(-1, 0, 128 - grow * .2f));
        gap(right, 20);

        LinearLayout mid = box(false);
        mid.addView(gaugeCard(396, false), size(420, -1, 0));
        gap(mid, 20);
        mid.addView(holdMusic(musicCard(404, 396), 404, 396), size(0, -1, 1));
        right.addView(mid, size(-1, 0, 396 - grow * .8f));
        gap(right, 20);
        right.addView(dock(1, false, 844 + spare * .4f), size(-1, 0, 100 + grow));
        all.addView(right, size(0, -1, 1));
        if (left()) for (LinearLayout l : new LinearLayout[]{all, top, mid}) mirror(l);
        return all;
    }

    /** The steering wheel is on the left. */
    private boolean left() { return prefs.getString("side", "right").equals("left"); }

    private static void mirror(LinearLayout l) {
        for (int i = 1; i < l.getChildCount(); i++) {
            View v = l.getChildAt(i);
            l.removeViewAt(i);
            l.addView(v, 0);
        }
    }

    /** The home screen of every theme but the classic one, which stretches in its own way. */
    private View home(Theme theme) {
        FrameLayout all = new FrameLayout(this);
        boolean tall = upright();
        float high = root.getHeight() / look.u, kx = tall ? 1 : root.getWidth() / look.u / 1250, ky = tall ? 1 : high / 696;
        List<Theme.Box> boxes = tall ? theme.tall(high) : theme.boxes;
        boolean weather = false;
        float barTop = 0, grow = 0;
        for (Theme.Box b : boxes) {
            weather |= b.part.equals("weather");
            if (b.part.equals("dock")) { barTop = b.y; grow = barGrow(b.h > 160 ? 2 : 1); }
        }
        boolean arrive = enter && !prefs.getString("motion", "full").equals("off");
        enter = false;
        int n = 0;
        for (Theme.Box b : boxes) {
            if (b.part.equals("weather") && !prefs.getBoolean("wx", true)) continue;
            // A larger bar grows upwards, and what lies above it gives way. A map beside the bar keeps its height.
            boolean bar = b.part.equals("dock"), above = !bar && b.y + b.h <= barTop;
            float give = above ? (barTop - grow) / barTop : 1, w = b.w * kx, h = (bar ? b.h + grow : b.h * give) * ky;
            boolean stage = above && b.bare && b.part.equals("music") && b.h > 150; // It lies under the sound wave of the background, which stays where it is.
            if (stage) h = (b.h - Math.max(0, grow - 16)) * ky;
            View v = b.part.equals("map") ? mapCard(h) : b.part.equals("gauge") ? gaugeCard(h, b.bare) : b.part.equals("clock") ? clockCard(w, h, b.bare, weather)
                    : b.part.equals("weather") ? weatherCard(w) : b.part.equals("music") ? holdMusic(b.bare ? h > 150 ? musicStage() : musicLine() : musicCard(w, h), w, h) : dock(b.h > 160 ? 2 : 1, b.bare, w);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(w), px(h));
            lp.leftMargin = px(b.x(left(), tall ? 800 : 1250) * kx);
            lp.topMargin = px((bar ? b.y - grow : stage ? b.y : b.y * give) * ky);
            all.addView(v, lp);
            if (!arrive || b.part.equals("map")) continue; // The real map window must not chase a moving card.
            v.setAlpha(0);
            v.setTranslationY(px(26));
            v.animate().alpha(1).translationY(0).setStartDelay(60 * n++).setDuration(480).setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
        }
        return all;
    }

    private View clockCard(float w, float h, boolean bare, boolean weather) {
        boolean tall = !bare && h > 200;
        dateLine = bare || !weather && !tall;
        LinearLayout c = box(bare || tall || dateLine);
        c.setGravity(bare ? Gravity.CENTER_VERTICAL : Gravity.CENTER);
        c.setPadding(px(bare ? 0 : 24), 0, px(bare ? 0 : 24), 0);
        if (!bare) backdrop.applyGlass(c, 30, 0);
        clock = text("", bare ? 140 : tall ? 80 : dateLine ? prefs.getBoolean("pm", true) ? 58 : 72 : Math.min(h * .52f, w * .23f), look.ink, bare);
        // The widest time must fit: beside the date it gets two thirds of the card.
        float room = px(w - 48) * (tall || dateLine ? 1 : .62f), wide = clock.getPaint().measureText("08:08");
        if (!bare && wide > room) clock.setTextSize(0, clock.getTextSize() * room / wide);
        date = text("", bare ? 30 : w < 340 && !tall ? 18 : 21, look.ink, false);
        dateWeather = !weather && prefs.getBoolean("wx", true);
        dateDust = !weather || !prefs.getBoolean("wx", true);
        date.setSingleLine(false);
        date.setOnClickListener(v -> tellDust());
        if (bare) for (TextView t : new TextView[]{clock, date}) t.setShadowLayer(px(16), 0, px(2), look.shade);
        date.setGravity(bare ? Gravity.START : tall || dateLine ? Gravity.CENTER : Gravity.END);
        if (!bare) clock.setGravity(Gravity.CENTER);
        c.addView(clock);
        dateShort = dateLine && !bare;
        monthShort = !tall && w < 340;
        LinearLayout.LayoutParams lp = tall || dateLine ? size(-1, -2, 0) : size(0, -2, 1);
        if (tall || dateLine) lp.topMargin = -Math.round(clock.getTextSize() * .22f); // Large figures leave much air below them.
        c.addView(date, lp);
        return c;
    }

    private View mapCard(float h) {
        boolean docked = canDock() && getPackageManager().getLaunchIntentForPackage(mapPackage()) != null; // The map itself fills the card.
        float room = h - (docked ? 24 : 108);
        boolean flat = room < 190; // Too low for words under the arrow.
        int round = Math.round(Math.max(80, Math.min(200, flat ? room - 24 : room - 100)));
        LinearLayout card = box(true);
        card.setPadding(px(12), px(12), px(12), px(12));
        backdrop.applyGlass(card, 30, 0);
        LinearLayout body = box(!flat);
        body.setGravity(Gravity.CENTER);
        press(body, look.soft, 20, v -> openMaps());
        mapWell = body;
        FrameLayout ring = new FrameLayout(this);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(look.soft);
        ring.setBackground(circle);
        arrow = icon(R.drawable.ic_arrow, look.accent);
        ring.addView(arrow, new FrameLayout.LayoutParams(px(round * .55f), px(round * .55f), Gravity.CENTER));
        body.addView(ring, size(round, round, 0));
        gap(body, round < 200 ? 16 : 28);
        LinearLayout words = flat ? box(true) : body;
        TextView name = text(mapName(), 27, look.ink, true);
        name.setGravity(flat ? Gravity.START : Gravity.CENTER);
        words.addView(name, size(flat ? -2 : -1, -2, 0));
        heading = text("", 19, look.dim, false);
        heading.setGravity(flat ? Gravity.START : Gravity.CENTER);
        words.addView(heading, size(flat ? -2 : -1, -2, 0));
        if (flat) body.addView(words);
        card.addView(body, size(-1, 0, 1));
        if (docked) return card;
        gap(card, 12);
        LinearLayout go = box(false);
        go.setGravity(Gravity.CENTER);
        press(go, look.accent, 22, v -> openMaps());
        go.addView(icon(R.drawable.ic_arrow, look.onAccent), size(28, 28, 0));
        gap(go, 12);
        go.addView(text(Lang.t("เปิดแผนที่", "Open map"), 23, look.onAccent, true));
        card.addView(go, size(-1, 72, 0));
        return card;
    }

    private View weatherCard(float w) {
        boolean narrow = w < 360;
        LinearLayout card = box(false);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(px(narrow ? 20 : 28), 0, px(narrow ? 12 : 24), 0);
        backdrop.applyGlass(card, 30, 0);
        wxIcon = icon(R.drawable.ic_cloud, look.ink);
        card.addView(wxIcon, size(narrow ? 54 : 62, narrow ? 54 : 62, 0));
        gap(card, narrow ? 12 : 20);
        wxTemp = text("", 54, look.ink, false);
        card.addView(wxTemp);
        gap(card, narrow ? 12 : 20);
        LinearLayout words = box(true);
        wxText = text("", 19, look.ink, true);
        wxRange = text("", 19, look.dim, false);
        words.addView(wxText);
        words.addView(wxRange);
        wxDust = text("", 19, look.ink, false);
        words.addView(wxDust);
        card.setOnClickListener(v -> tellDust());
        card.addView(words, size(0, -2, 1));
        return card;
    }

    private View gaugeCard(float height, boolean bare) {
        LinearLayout card = box(true);
        if (!bare) {
            card.setPadding(px(20), px(height > 300 ? 16 : 10), px(20), px(height > 300 ? 16 : 6));
            backdrop.applyGlass(card, 30, 0);
        }
        String dial = prefs.getString("dial", AUTO);
        gauge = new GaugeView(this, look, bare, dial.equals(AUTO) ? Theme.of(prefs.getString("theme", "road")).dial() : dial);
        gauge.setOnClickListener(v -> {
            if (car.trip < 0) return;
            prefs.edit().putInt("meter", (prefs.getInt("meter", 0) + 1) % 3).apply();
            showCar();
        });
        gauge.setOnLongClickListener(v -> car.trip >= 0 && editMeter());
        showCar();
        if (session != null) gauge.setDrive(session.time());
        if (!prefs.getBoolean("compass", true)) card.addView(gauge, size(-1, 0, 1));
        else if (bare || height > 300) {
            compass = new CompassView(this, look, false, bare);
            if (bare) gap(card, 6);
            card.addView(compass, size(-1, 40, 0));
            card.addView(gauge, size(-1, 0, 1));
        } else { // A low card has no height to spare, but its corners are free.
            compass = new CompassView(this, look, true, false);
            FrameLayout both = new FrameLayout(this);
            both.addView(gauge);
            both.addView(compass, new FrameLayout.LayoutParams(px(38), px(58), Gravity.TOP | Gravity.END));
            card.addView(both, size(-1, 0, 1));
        }
        gauge.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.post(() -> {
            int[] a = new int[2], o = new int[2];
            v.getLocationInWindow(a);
            backdrop.getLocationInWindow(o);
            float x = a[0] - o[0] + v.getWidth() / 2f, y = a[1] - o[1] + v.getHeight() * ((GaugeView) v).middle();
            backdrop.setCentre(x, y);
            scene.dialX = 640 - 640 * root.getWidth() / look.u / 1250 + x / look.u;
            scene.dialY = 750 - (root.getHeight() - y) / look.u;
        }));
        if (!bare && height > 300 && prefs.getBoolean("careHome", true)) {
            gap(card, 10);
            strip = box(false);
            strip.setGravity(Gravity.CENTER_VERTICAL);
            strip.setPadding(px(18), 0, px(18), 0);
            press(strip, look.soft, 18, v -> nextCare());
            strip.setOnLongClickListener(v -> { go(CARE); return true; });
            fillStrip();
            card.addView(strip, size(-1, 56, 0));
        }
        return card;
    }

    /** Shows the next care item. With nothing to switch between, opens the page. */
    private void nextCare() {
        List<Care.Item> set = new ArrayList<>();
        for (Care.Item i : care.items) if (i.set) set.add(i);
        if (set.size() < 2) { go(CARE); return; }
        Care.Item now = picked != null ? picked : care.urgent(odo(), warnDays());
        picked = set.get((set.indexOf(now) + 1) % set.size());
        pickedAt = SystemClock.uptimeMillis();
        fillStrip();
        handler.removeCallbacks(unpick);
        handler.postDelayed(unpick, PICK_MS);
    }

    /** The item the driver picked, but one that is nearly due always comes back after a while. */
    private void fillStrip() {
        int odo = odo(), warn = warnDays();
        Care.Item i = care.urgent(odo, warn);
        if (picked != null && (!picked.set || !care.items.contains(picked)
                || i.soon(odo, warn) && SystemClock.uptimeMillis() - pickedAt >= PICK_MS)) picked = null;
        if (picked != null) i = picked;
        strip.removeAllViews();
        strip.addView(text(i == null ? Lang.t("ตั้งค่าดูแลรถ", "Set up car care") : i.name + (i.rest(odo) < 0 ? "" : Lang.t(" เหลืออีก", " in")), 20, look.ink, false), size(0, -2, 1));
        strip.addView(text(i == null ? Lang.t("เริ่ม", "Start") : i.left(odo), 20, i != null && i.soon(odo, warn) ? look.warn : look.ink, true));
    }

    /** The distance grew while a page is open. Never rebuild the care page under someone who is typing. */
    private void odoMoved() {
        if (look == null || odo() == shownOdo) return;
        if (strip != null) { shownOdo = odo(); fillStrip(); }
        else if (page == CARE && !updateShown && !(getCurrentFocus() instanceof EditText)) build();
    }

    // ---- A break after each hour of driving ----

    private void rest() {
        restLeft = 60;
        String s = restTitle() + "\n" + restText();
        if (!started || !homeShown()) { say(s); say(s); } // Twice, for one is gone after 3.5 seconds.
        showRest(); // Behind another app too, so it is there when the driver comes back.
    }

    private String restTitle() { return Lang.t("พักกินกาแฟก่อนไหม", "Time for a coffee break?"); }

    private String restText() {
        int h = session.hours();
        return Lang.t("ขับมา " + h + " ชั่วโมงแล้ว", "You have driven for " + h + (h == 1 ? " hour" : " hours"));
    }

    private void endRest() {
        restLeft = 0;
        showRest();
    }

    private View holdMusic(View music, float w, float h) {
        musicHold = new FrameLayout(this);
        musicHold.setTag(new float[]{w, h});
        musicHold.addView(music, new FrameLayout.LayoutParams(-1, -1));
        showRest();
        return musicHold;
    }

    private void showRest() {
        if (musicHold == null) return;
        boolean on = restLeft > 0 && session != null;
        while (musicHold.getChildCount() > 1) musicHold.removeViewAt(1);
        musicHold.getChildAt(0).setVisibility(on ? View.INVISIBLE : View.VISIBLE);
        if (!on) return;
        float[] at = (float[]) musicHold.getTag();
        boolean line = at[1] < 160, low = at[1] < 280; // One row, or the button below the words.
        LinearLayout card = box(!line);
        card.setGravity(Gravity.CENTER);
        card.setPadding(px(24), px(line ? 0 : 16), px(24), px(line ? 0 : 16));
        card.setClickable(true); // The music below must not get the taps.
        backdrop.applyGlass(card, 30, 0);
        LinearLayout top = box(!line && !low);
        top.setGravity(Gravity.CENTER);
        boolean narrow = low && at[0] < 350;
        int cup = line ? 48 : narrow ? 44 : low ? 54 : 92;
        top.addView(icon(R.drawable.ic_coffee, look.accent), size(cup, cup, 0));
        gap(top, narrow ? 12 : line || low ? 18 : 20);
        LinearLayout words = box(true);
        TextView title = text(restTitle(), narrow ? 23 : 25, look.ink, true), about = text(restText(), 20, look.dim, false);
        title.setSingleLine(false);
        for (TextView t : new TextView[]{title, about}) {
            t.setGravity(line || low ? Gravity.START : Gravity.CENTER);
            words.addView(t, size(-1, -2, 0));
        }
        top.addView(words, line || low ? size(0, -2, 1) : size(-1, -2, 0));
        card.addView(top, line ? size(0, -2, 1) : size(-1, -2, 0));
        gap(card, line ? 18 : low ? 16 : 26);
        card.addView(pill(Lang.t("รับทราบ", "Got it"), look.accent, look.onAccent, v -> endRest()), line ? size(150, 64, 0) : size(-1, 64, 0));
        musicHold.addView(card, new FrameLayout.LayoutParams(-1, -1));
        if (!prefs.getString("motion", "full").equals("off")) { card.setAlpha(0); card.animate().alpha(1).setDuration(400); }
    }

    private View musicCard(float w, float h) {
        boolean big = h > 500, narrow = w < 340, low = h < 280;
        playInk = 0xFF07243C;
        FrameLayout card = new FrameLayout(this);
        card.setBackground(round(0xFF07243C, 30));
        card.setClipToOutline(true);
        art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.addView(art, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, low ? new int[]{0x8007243C, 0xD907243C, 0xF507243C} : new int[]{0x0007243C, 0xD907243C, 0xF507243C}));
        card.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout in = box(true);
        in.setGravity(low ? Gravity.CENTER_VERTICAL : Gravity.BOTTOM);
        in.setPadding(px(narrow ? 22 : 28), 0, px(narrow ? 22 : 28), px(low ? 0 : 20));
        in.setOnClickListener(v -> openPlayer());
        song = text("", big ? 38 : 27, 0xFFFFFFFF, true);
        artist = text("", big ? 24 : 19, 0xFFCFE4F4, false);
        in.addView(song);
        in.addView(artist);
        gap(in, big ? 20 : 12);
        songBar = new Bar(0x47FFFFFF, 0xFFFFFFFF);
        in.addView(songBar, size(-1, 6, 0));
        gap(in, big ? 20 : 12);
        LinearLayout keys = box(false);
        keys.setGravity(Gravity.CENTER_VERTICAL);
        keys.setPadding(px(narrow ? 0 : 16), 0, px(narrow ? 0 : 16), 0);
        int side = big ? 100 : 72, mid = big ? 120 : 80;
        keys.addView(round(R.drawable.ic_prev, Lang.t("เพลงก่อนหน้า", "Previous track"), side, side / 2, 0, 0xFFFFFFFF, v -> control(-1)), size(side, side, 0));
        keys.addView(new Space(this), size(0, 1, 1));
        play = round(R.drawable.ic_play, Lang.t("เล่นหรือหยุด", "Play or pause"), mid, mid / 2, 0xFFFFFFFF, 0xFF07243C, v -> control(0));
        keys.addView(play, size(mid, mid, 0));
        keys.addView(new Space(this), size(0, 1, 1));
        keys.addView(round(R.drawable.ic_next, Lang.t("เพลงถัดไป", "Next track"), side, side / 2, 0, 0xFFFFFFFF, v -> control(1)), size(side, side, 0));
        in.addView(keys, size(-1, -2, 0));
        if (!low) {
            gap(in, big ? 20 : 12);
            in.addView(volumeRow(), size(-1, -2, 0));
        }
        card.addView(in, new FrameLayout.LayoutParams(-1, -1));
        return card;
    }

    private View volumeRow() {
        LinearLayout vol = box(false);
        vol.setGravity(Gravity.CENTER_VERTICAL);
        mute = round(R.drawable.ic_vol, Lang.t("ปิดเสียง", "Mute"), 64, 32, 0x29FFFFFF, 0xFFFFFFFF, v -> changeVolume(AudioManager.ADJUST_TOGGLE_MUTE));
        vol.addView(mute, size(64, 64, 0));
        gap(vol, 8);
        vol.addView(round(R.drawable.ic_minus, Lang.t("ลดเสียง", "Volume down"), 64, 32, 0x29FFFFFF, 0xFFFFFFFF, v -> changeVolume(AudioManager.ADJUST_LOWER)), size(64, 64, 0));
        gap(vol, 8);
        LinearLayout level = box(true);
        volume = text("", 24, 0xFFFFFFFF, true);
        volume.setGravity(Gravity.CENTER);
        volumeBar = new Bar(0x47FFFFFF, 0xFFFFFFFF);
        level.addView(volume, size(-1, -2, 0));
        level.addView(volumeBar, size(-1, 6, 0));
        vol.addView(level, size(0, -2, 1));
        gap(vol, 8);
        vol.addView(round(R.drawable.ic_plus, Lang.t("เพิ่มเสียง", "Volume up"), 64, 32, 0x29FFFFFF, 0xFFFFFFFF, v -> changeVolume(AudioManager.ADJUST_RAISE)), size(64, 64, 0));
        return vol;
    }

    /** Song, progress, buttons and volume in the open, for the theme with the sound wave above them. */
    private View musicStage() {
        playInk = look.onAccent;
        LinearLayout l = box(true);
        l.setGravity(Gravity.BOTTOM);
        LinearLayout words = box(true);
        words.setOnClickListener(v -> openPlayer());
        song = text("", 30, look.ink, true);
        artist = text("", 20, look.ink, false);
        for (TextView t : new TextView[]{song, artist}) { t.setGravity(Gravity.CENTER); t.setShadowLayer(px(14), 0, px(2), look.shade); words.addView(t, size(-1, -2, 0)); }
        l.addView(words, size(-1, -2, 0));
        gap(l, 10);
        songBar = new Bar(look.line, look.accent);
        l.addView(songBar, size(-1, 6, 0));
        gap(l, 12);
        LinearLayout keys = box(false);
        keys.setGravity(Gravity.CENTER_VERTICAL);
        keys.addView(round(R.drawable.ic_minus, Lang.t("ลดเสียง", "Volume down"), 66, 32, look.veil, look.ink, v -> changeVolume(AudioManager.ADJUST_LOWER)), size(66, 66, 0));
        keys.addView(new Space(this), size(0, 1, 1));
        keys.addView(round(R.drawable.ic_prev, Lang.t("เพลงก่อนหน้า", "Previous track"), 74, 38, look.veil, look.ink, v -> control(-1)), size(74, 74, 0));
        gap(keys, 18);
        play = round(R.drawable.ic_play, Lang.t("เล่นหรือหยุด", "Play or pause"), 84, 42, look.accent, look.onAccent, v -> control(0));
        keys.addView(play, size(84, 84, 0));
        gap(keys, 18);
        keys.addView(round(R.drawable.ic_next, Lang.t("เพลงถัดไป", "Next track"), 74, 38, look.veil, look.ink, v -> control(1)), size(74, 74, 0));
        keys.addView(new Space(this), size(0, 1, 1));
        keys.addView(round(R.drawable.ic_plus, Lang.t("เพิ่มเสียง", "Volume up"), 66, 32, look.veil, look.ink, v -> changeVolume(AudioManager.ADJUST_RAISE)), size(66, 66, 0));
        l.addView(keys, size(-1, -2, 0));
        return l;
    }

    /** Song and buttons in one line, straight on the background. */
    private View musicLine() {
        playInk = look.onAccent;
        LinearLayout l = box(false);
        l.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout words = box(true);
        words.setOnClickListener(v -> openPlayer());
        song = text("", 27, look.ink, true);
        artist = text("", 20, look.ink, false);
        for (TextView t : new TextView[]{song, artist}) { t.setShadowLayer(px(14), 0, px(2), look.shade); words.addView(t); }
        l.addView(words, size(0, -2, 1));
        gap(l, 16);
        l.addView(round(R.drawable.ic_prev, Lang.t("เพลงก่อนหน้า", "Previous track"), 72, 36, look.veil, look.ink, v -> control(-1)), size(72, 72, 0));
        gap(l, 14);
        play = round(R.drawable.ic_play, Lang.t("เล่นหรือหยุด", "Play or pause"), 84, 42, look.accent, look.onAccent, v -> control(0));
        l.addView(play, size(84, 84, 0));
        gap(l, 14);
        l.addView(round(R.drawable.ic_next, Lang.t("เพลงถัดไป", "Next track"), 72, 36, look.veil, look.ink, v -> control(1)), size(72, 72, 0));
        return l;
    }

    /** 1 is larger, -1 smaller than usual. */
    private int menuSize() { return prefs.getString("menuSize", "normal").equals("big") ? 1 : prefs.getString("menuSize", "normal").equals("small") ? -1 : 0; }

    /** How much higher the bar is than usual. */
    private int barGrow(int rows) { return menuSize() > 0 ? rows > 1 ? 40 : 30 : menuSize() < 0 ? -16 : 0; }

    private View dock(int rows, boolean bare, float width) {
        LinearLayout bar = box(true);
        bar.setPadding(px(bare ? 0 : 12), px(8), px(bare ? 0 : 12), px(8));
        if (!bare) backdrop.applyGlass(bar, rows > 1 ? 30 : 34, 0);
        int icon = (rows > 1 ? 34 : 40) + (metal() ? 4 : 0) + (menuSize() > 0 ? rows > 1 ? 9 : 12 : menuSize() * 7);
        int words = (rows > 1 || bare ? 16 : 18) + (menuSize() > 0 ? 4 : menuSize() * 2);
        String[] ids = dockIds();
        List<View> cells = new ArrayList<>();
        for (int i = 0; i < SLOTS; i++) {
            final int n = i;
            View v = slotView(ids[i], icon, words, look.ink);
            press(v, 0, 26, x -> openSlot(ids[n], n));
            v.setOnLongClickListener(x -> { slot = n; section = "apps"; go(SETTINGS); return true; });
            cells.add(v);
        }
        View all = cell(symbol(R.drawable.ic_apps, look.ink), true, Lang.t("แอป", "Apps"), icon, words, look.ink);
        press(all, 0, 26, v -> go(APPS));
        cells.add(all);
        View screen = cell(symbol(R.drawable.ic_screen, look.ink), true, Lang.t("ทางลัด", "Shortcuts"), icon, words, look.ink);
        press(screen, 0, 26, v -> { quick = !quick; if (quick && panelOverMap()) coverMap(); build(); });
        cells.add(screen);
        if (left()) { cells.add(0, cells.remove(cells.size() - 2)); cells.add(0, cells.remove(cells.size() - 1)); } // Shortcuts and apps stay next to the driver.
        int each = cells.size() / rows;
        if (menuSize() > 0) fitNames(cells, px((width - (bare ? 0 : 24)) / each - 8), words - 4, words);
        LinearLayout line = null;
        for (int i = 0; i < cells.size(); i++) {
            if (i % each == 0) bar.addView(line = box(false), size(-1, 0, 1));
            line.addView(cells.get(i), size(0, -1, 1));
        }
        return bar;
    }

    /** The largest size at which no name is cut that was whole at the usual size. */
    private void fitNames(List<View> cells, float room, int usual, int most) {
        int size = most;
        for (View v : cells) {
            TextView t = (TextView) ((LinearLayout) v).getChildAt(1);
            String name = t.getText().toString();
            t.setTextSize(0, look.u * usual);
            if (t.getPaint().measureText(name) > room) continue;
            for (; size > usual; size--) {
                t.setTextSize(0, look.u * size);
                if (t.getPaint().measureText(name) <= room) break;
            }
        }
        for (View v : cells) ((TextView) ((LinearLayout) v).getChildAt(1)).setTextSize(0, look.u * size);
    }

    private View quickPanel() {
        FrameLayout cover = new FrameLayout(this);
        cover.setOnClickListener(v -> { quick = false; build(); });
        LinearLayout p = box(true);
        p.setClickable(true);
        p.setPadding(px(28), px(22), px(28), px(24));
        backdrop.applyGlass(p, 30, look.sheet | 0xF0000000);
        LinearLayout head = box(false);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(Lang.t("ทางลัด", "Shortcuts"), 27, look.ink, true), size(0, -2, 1));
        head.addView(pill(Lang.t("ปิด", "Close"), look.soft, look.ink, v -> { quick = false; build(); }), size(-2, 52, 0));
        p.addView(head, size(-1, -2, 0));
        gap(p, 16);
        if (update != null) {
            p.addView(pill(Lang.t("มีเวอร์ชันใหม่ กดเพื่ออัปเดต", "New version. Tap to update"), look.accent, look.onAccent, v -> showUpdate()), size(-1, 60, 0));
            gap(p, 16);
        }
        p.addView(segments("mode", "auto", true, "light", Lang.t("สว่าง", "Light"), "dark", Lang.t("มืด", "Dark"), "auto", Lang.t("อัตโนมัติ", "Auto")), size(-1, 66, 0));
        gap(p, 16);
        p.addView(pill(Lang.t("เปลี่ยนธีม รถ และพื้นหลัง", "Change theme, car and background"), look.soft, look.ink, v -> { section = "theme"; go(SETTINGS); }), size(-1, 60, 0));
        gap(p, 16);
        p.addView(sliderRow(Lang.t("ความสว่างจอ", "Brightness"), brightness()), size(-1, 56, 0));
        gap(p, 8);
        p.addView(sliderRow(Lang.t("ความทึบกระจก", "Glass opacity"), glassSlider()), size(-1, 56, 0));
        gap(p, 16);
        LinearLayout two = box(false);
        two.addView(pill(Lang.t("แบ่งจอ", "Split screen"), look.soft, look.ink, v -> openSplit()), size(0, -1, 1));
        gap(two, 12);
        two.addView(pill(Lang.t("ตั้งค่ากล่อง", "Box settings"), look.soft, look.ink, v -> openBoxSettings()), size(0, -1, 1));
        p.addView(two, size(-1, 60, 0));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(500), -2, (left() ? Gravity.START : Gravity.END) | Gravity.BOTTOM);
        lp.setMargins(px(28), 0, px(28), px(140));
        cover.addView(p, lp);
        cover.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        return cover;
    }

    private void appsPage(LinearLayout sheet) {
        LinearLayout h = header(sheet, Lang.t("แอปทั้งหมด", "All apps"));
        TextView split = text(Lang.t("แบ่งจอ", "Split screen"), 22, look.ink, false);
        split.setGravity(Gravity.CENTER);
        backdrop.applyGlass(split, 34, 0);
        split.setOnClickListener(v -> openSplit());
        LinearLayout.LayoutParams lp = size(180, 68, 0);
        lp.rightMargin = px(12);
        h.addView(split, 1, lp);
        sheet.addView(appGrid(6 - menuSize(), apps, a -> launch(a.component), null), size(-1, 0, 1));
    }

    // ---- Two apps side by side ----

    private void openSplit() {
        if (!windowsAllowed()) { help(false); return; }
        if (page != SPLIT) mapFails = false;
        picking = splitApp(0) == null ? 0 : splitApp(1) == null ? 1 : -1;
        go(SPLIT);
    }

    /** The map and a music player until the driver chooses. Null when there is none. */
    private App splitApp(int n) {
        App a = find(prefs.getString(n == 0 ? "splitA" : "splitB", ""));
        if (a != null) return a;
        if (n == 0) return mapApp();
        App music = find(musicId()), main = splitApp(0);
        if (music != null && music != main) return music;
        for (App x : apps) if (x.line == R.drawable.ic_music && x != main) return x;
        return null;
    }

    /** The main app lies where the map card is, away from the driver, unless swapped. */
    private boolean mainLeft() { return !left() ^ prefs.getBoolean("splitSwap", false); }

    private String pair(App a, App b) { return a.component.flattenToString() + "|" + b.component.flattenToString() + "|" + prefs.getInt("splitShare", 60); }

    private List<String> pairs() {
        List<String> list = new ArrayList<>();
        for (String p : prefs.getString("splitPairs", "").split("\n")) {
            String[] s = p.split("\\|");
            if (s.length == 3 && find(s[0]) != null && find(s[1]) != null) list.add(p);
        }
        return list;
    }

    private void pickFor(int n) {
        picking = n;
        if (n >= 0) coverMap();
        build();
    }

    private View splitPage() {
        LinearLayout all = box(true);
        all.setPadding(px(12), px(8), px(12), px(12));
        boolean stacked = upright(); // Side by side, two apps would be too narrow there.
        LinearLayout both = box(stacked);
        int share = prefs.getInt("splitShare", 60);
        for (int n = 0; n < 2; n++) {
            App a = splitApp(n);
            LinearLayout well = box(true);
            well.setGravity(Gravity.CENTER);
            press(well, look.soft, 20, v -> { mapFails = mapShown = false; build(); });
            ImageView pic = new ImageView(this);
            pic.setImageDrawable(a.icon);
            well.addView(pic, size(96, 96, 0));
            gap(well, 18);
            TextView name = text(a.label, 26, look.ink, true);
            name.setGravity(Gravity.CENTER);
            well.addView(name, size(-1, -2, 0));
            gap(well, 8);
            TextView hint = text(Lang.t("แตะเพื่อเปิด\nถ้าไม่ขึ้น ปิดแอปนี้จากหน้าแอปล่าสุดก่อน", "Tap to open\nIf it stays empty, close this app in recent apps first"), 19, look.dim, false);
            hint.setGravity(Gravity.CENTER);
            hint.setSingleLine(false);
            well.addView(hint, size(-1, -2, 0));
            wells[n] = well;
            int part = n == 0 ? share : 100 - share;
            both.addView(well, stacked ? size(-1, 0, part) : size(0, -1, part));
            if (n == 0) gap(both, 12);
        }
        if (!mainLeft()) mirror(both);
        all.addView(both, size(-1, 0, 1));
        gap(all, 12);
        all.addView(splitBar(share), size(-1, 80, 0));
        return all;
    }

    /**
     * Sizes the two apps. It is in the bar and not between them, because Android keeps the touches around a window for itself.
     * The windows step aside meanwhile, as resizing two live apps along would stutter.
     */
    private View sizer(int share, TextView label) {
        int[] part = {share};
        SeekBar s = slider(100 - 2 * MIN_SHARE, (mainLeft() ? share : 100 - share) - MIN_SHARE, v -> {
            int main = mainLeft() ? v + MIN_SHARE : 100 - MIN_SHARE - v;
            for (int nice : new int[]{40, 50, 60}) if (Math.abs(main - nice) == 1) main = nice; // Easy to hit while seated.
            if (main == part[0]) return;
            part[0] = main;
            label.setText(ratio(main));
            for (int n = 0; n < 2; n++) {
                int own = n == 0 ? main : 100 - main;
                ((LinearLayout.LayoutParams) wells[n].getLayoutParams()).weight = own;
                ((TextView) ((LinearLayout) wells[n]).getChildAt(4)).setText(own + "%");
            }
            wells[0].requestLayout();
        });
        s.setOnTouchListener((v, e) -> {
            int what = e.getActionMasked();
            if (what == android.view.MotionEvent.ACTION_DOWN) {
                dragging = true;
                handler.removeCallbacks(dockMap);
                coverMap();
            } else if (what == android.view.MotionEvent.ACTION_UP || what == android.view.MotionEvent.ACTION_CANCEL) {
                handler.post(() -> { dragging = false; set("splitShare", part[0]); }); // After the slider has handled it.
            }
            return false;
        });
        s.setContentDescription(Lang.t("ขนาดของสองแอป", "Size of the two apps"));
        return s;
    }

    /** As seen on screen, from left to right. */
    private String ratio(int main) { return mainLeft() ? main + ":" + (100 - main) : 100 - main + ":" + main; }

    private View splitBar(int share) {
        LinearLayout bar = box(false);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(px(10), 0, px(10), 0);
        backdrop.applyGlass(bar, 30, 0);
        LinearLayout home = box(false);
        home.setGravity(Gravity.CENTER);
        press(home, look.soft, 30, v -> go(HOME));
        home.addView(icon(R.drawable.ic_home, look.ink), size(30, 30, 0));
        gap(home, 10);
        home.addView(text(Lang.t("หน้าหลัก", "Home"), 21, look.ink, true));
        bar.addView(home, size(170, 60, 0));
        splitSpeed = text("", 30, look.ink, true);
        splitSpeed.setGravity(Gravity.CENTER);
        bar.addView(splitSpeed, size(160, -2, 0));

        LinearLayout saved = box(false);
        saved.setGravity(Gravity.CENTER);
        List<String> list = pairs();
        String now = pair(splitApp(0), splitApp(1));
        for (String p : list) {
            String[] s = p.split("\\|");
            App a = find(s[0]), b = find(s[1]);
            LinearLayout chip = box(false);
            chip.setGravity(Gravity.CENTER);
            press(chip, p.equals(now) ? look.accent : look.soft, 30, v -> {
                prefs.edit().putString("splitA", s[0]).putString("splitB", s[1]).putInt("splitShare", Integer.parseInt(s[2])).apply();
                mapFails = false;
                coverMap(); // Hides the windows of the pair before it.
                build();
            });
            chip.setOnLongClickListener(v -> { list.remove(p); set("splitPairs", TextUtils.join("\n", list)); say(Lang.t("ลบคู่นี้แล้ว", "Pair removed")); return true; });
            chip.setSelected(p.equals(now));
            chip.setContentDescription(a.label + " + " + b.label);
            for (App x : new App[]{a, b}) {
                ImageView pic = new ImageView(this);
                pic.setImageDrawable(x.icon.getConstantState() == null ? x.icon : x.icon.getConstantState().newDrawable(getResources()));
                LinearLayout.LayoutParams lp = size(34, 34, 0);
                lp.setMargins(px(3), 0, px(3), 0);
                chip.addView(pic, lp);
            }
            saved.addView(chip, size(100, 60, 0));
            gap(saved, 8);
        }
        if (list.size() < 3 && !list.contains(now)) saved.addView(pill(Lang.t("จำคู่นี้", "Save pair"), look.soft, look.ink, v -> {
            list.add(now);
            set("splitPairs", TextUtils.join("\n", list));
            say(Lang.t("จำแล้ว กดค้างที่คู่นี้เพื่อลบ", "Saved. Hold the pair to remove it"));
        }), size(-2, 60, 0));
        bar.addView(saved, size(0, -1, 1));

        TextView label = text(ratio(share), 21, look.ink, true);
        label.setGravity(Gravity.CENTER);
        bar.addView(label, size(90, -2, 0));
        bar.addView(sizer(share, label), size(230, 60, 0));
        gap(bar, 18);
        bar.addView(round(R.drawable.ic_swap, Lang.t("สลับฝั่ง", "Swap sides"), 60, 30, look.soft, look.ink, v -> set("splitSwap", !prefs.getBoolean("splitSwap", false))), size(60, 60, 0));
        gap(bar, 10);
        bar.addView(round(R.drawable.ic_apps, Lang.t("เลือกแอป", "Choose apps"), 60, 30, look.soft, look.ink, v -> pickFor(0)), size(60, 60, 0));
        if (!left()) return bar;
        mirror(bar);
        return bar;
    }

    private void splitPicker(LinearLayout sheet) {
        LinearLayout h = header(sheet, Lang.t("เลือกสองแอปที่จะเปิดคู่กัน", "Choose two apps to show together"));
        if (splitApp(0) != null && splitApp(1) != null) {
            TextView open = pill(Lang.t("เปิดแบ่งจอ", "Open"), look.accent, look.onAccent, v -> pickFor(-1));
            LinearLayout.LayoutParams lp = size(-2, 68, 0);
            lp.rightMargin = px(12);
            h.addView(open, 1, lp);
        }
        LinearLayout both = box(false);
        for (int n = 0; n < 2; n++) {
            final int at = n;
            boolean on = n == picking;
            App a = splitApp(n);
            LinearLayout one = box(false);
            one.setGravity(Gravity.CENTER_VERTICAL);
            one.setPadding(px(22), 0, px(22), 0);
            press(one, on ? look.accent : look.soft, 26, v -> pickFor(at));
            one.setSelected(on);
            if (a != null) {
                ImageView pic = new ImageView(this);
                pic.setImageDrawable(a.icon);
                one.addView(pic, size(52, 52, 0));
                gap(one, 16);
            }
            one.addView(text((at == 0 ? Lang.t("แอปหลัก: ", "Main app: ") : Lang.t("แอปรอง: ", "Second app: ")) + (a == null ? Lang.t("ยังไม่ได้เลือก", "not chosen") : a.label), 22, on ? look.onAccent : look.ink, true), size(0, -2, 1));
            both.addView(one, size(0, -1, 1));
            if (n == 0) gap(both, 12);
        }
        sheet.addView(both, size(-1, 84, 0));
        gap(sheet, 14);
        App now = splitApp(picking);
        sheet.addView(appGrid(6, first(picking == 0 ? R.drawable.ic_map : R.drawable.ic_music), null, this::pickSplit, now == null ? null : now.component.flattenToString()), size(-1, 0, 1));
    }

    private void pickSplit(String id) {
        App old = splitApp(picking), other = splitApp(1 - picking), a = find(id);
        SharedPreferences.Editor e = prefs.edit().putString(picking == 0 ? "splitA" : "splitB", id);
        // One app cannot fill both places, so choosing the other one again swaps them.
        boolean same = other != null && a != null && other.component.getPackageName().equals(a.component.getPackageName());
        if (same) e.putString(picking == 0 ? "splitB" : "splitA", old == null || old == other ? "" : old.component.flattenToString());
        else if (other != null) e.putString(picking == 0 ? "splitB" : "splitA", other.component.flattenToString());
        e.apply();
        mapFails = false;
        pickFor(1 - picking);
    }

    /** No films next to the driver: pauses a video app of the pair while the car moves. */
    private void stopVideo() {
        if (!listening || picking >= 0) return;
        try {
            for (MediaController c : sessions.getActiveSessions(new ComponentName(this, MediaAccessService.class))) {
                String from = c.getPackageName();
                for (int n = 0; n < 2; n++) {
                    App a = splitApp(n);
                    if (a == null || !a.component.getPackageName().equals(from) || !playing(c) || !isVideo(a)) continue;
                    c.getTransportControls().pause();
                    if (!videoTold) say(Lang.t("พักวิดีโอไว้ระหว่างขับ", "Video paused while driving"));
                    videoTold = true;
                }
            }
        } catch (SecurityException e) { Log.w("CarOps", "video", e); }
    }

    private static boolean isVideo(App a) {
        String s = (a.label + " " + a.component.getPackageName()).toLowerCase(Locale.ROOT);
        if (s.contains("music")) return false; // YouTube Music.
        for (String w : new String[]{"youtube", "video", "วิดีโอ", "netflix", "vlc", "tiktok", "disney", "twitch", "viu", "iqiyi", "trueid"}) if (s.contains(w)) return true;
        return false;
    }

    private interface AppAction { void run(App a); }
    private interface IdAction { void run(String id); }

    private View appGrid(int columns, List<App> list, AppAction action, IdAction pick) { return appGrid(columns, list, action, pick, null); }

    /** A scrolling grid of apps. pick makes it a chooser: those ids (our own shortcuts) come first and now is marked. */
    private View appGrid(int columns, List<App> list, AppAction action, IdAction pick, String now, String... own) {
        boolean choose = pick != null;
        GridLayout g = new GridLayout(this);
        g.setColumnCount(columns);
        for (String id : own) {
            View v = id.equals(AUTO) ? cell(symbol(R.drawable.ic_music, look.ink), true, Lang.t("อัตโนมัติ", "Auto"), 56, 19, look.ink) : slotView(id, 56, 19, look.ink);
            press(v, id.equals(now) ? look.soft : 0, 24, x -> pick.run(id));
            v.setSelected(id.equals(now));
            g.addView(v, gridCell(140));
        }
        for (App a : list) {
            View v = cell(a.icon, false, a.label, choose ? 56 : 84 + menuSize() * 16, choose ? 19 : 20 + menuSize() * 3, look.ink);
            String id = a.component.flattenToString();
            press(v, id.equals(now) ? look.soft : 0, 28, x -> { if (choose) pick.run(id); else action.run(a); });
            v.setSelected(id.equals(now));
            if (!choose) v.setOnLongClickListener(x -> { useApp(a); return true; });
            g.addView(v, gridCell(choose ? 140 : 180));
        }
        return scroll(g);
    }

    private GridLayout.LayoutParams gridCell(int height) {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        lp.height = px(height);
        return lp;
    }

    // ---- Help with Android's own switches ----

    private void help(boolean music) {
        helpMusic = music;
        helpAway = false;
        go(HELP);
    }

    /** From Android 13 on, an app installed from an APK file must be unlocked before its switch works. */
    private void askMusic() {
        if (listening || Build.VERSION.SDK_INT < 33) open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        else help(true);
    }

    /** The driver comes back from Android's settings: show what is done now. */
    private void helpBack() {
        if (!helpMusic || !listening) { build(); return; }
        say(Lang.t("เปิดสิทธิ์แล้ว คุมเพลงได้เลย", "Allowed. Music control is on"));
        go(HOME);
    }

    private void helpPage(LinearLayout sheet) {
        header(sheet, helpMusic ? Lang.t("เปิดสิทธิ์ควบคุมเพลง", "Turn on music control") : Lang.t("เปิดโหมดหน้าต่าง", "Turn on window mode"));
        LinearLayout card = box(true);
        card.setPadding(px(32), px(14), px(32), px(14));
        backdrop.applyGlass(card, 30, look.sheet); // Readable with the glass set to clear, too.
        LinearLayout list = box(true);
        card.addView(scroll(list), size(-1, 0, 1));
        sheet.addView(card, size(-1, 0, 1));
        if (helpMusic) {
            Intent access = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, new ComponentName(this, MediaAccessService.class).flattenToString());
            words(list, Lang.t("CarOps ต้องเข้าถึงการแจ้งเตือนเพื่อเห็นเพลงที่เล่นอยู่ แต่ไม่อ่านข้อความแจ้งเตือน", "CarOps needs access to notifications to see what is playing. It never reads them"));
            step(list, 1, false, Lang.t("เปิดสวิตช์ให้ CarOps", "Turn on the switch for CarOps"), Lang.t("แตะสวิตช์แม้เป็นสีเทา ถ้าเปิดได้ก็เสร็จแล้ว ถ้าขึ้นว่า \"การตั้งค่าที่จำกัด\" ให้กดตกลงแล้วทำข้อ 2", "Tap it even if it is grey. If it turns on, you are done. If it says \"Restricted setting\", tap OK and go to step 2"), access);
            step(list, 2, false, Lang.t("ปลดล็อก CarOps", "Unlock CarOps"), Lang.t("กดจุดสามจุดมุมขวาบน แล้วเลือก \"อนุญาตการตั้งค่าที่จำกัด\" เมนูนี้จะมีหลังทำข้อ 1 แล้วเท่านั้น", "Tap the three dots at the top right, then \"Allow restricted settings\". It is there only after step 1"), appDetails());
            step(list, 3, false, Lang.t("เปิดสวิตช์อีกครั้ง", "Turn on the switch again"), Lang.t("รอบนี้จะเปิดได้", "This time it works"), access);
            return;
        }
        boolean windows = windowsOn(), maker = windows || Settings.Global.getInt(getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1;
        if (!windows) prefs.edit().putInt("windowsOffIn", boot()).apply(); // Until the restart in step 3 Android puts windows in the wrong place.
        words(list, Lang.t("ใช้แสดงแผนที่ในการ์ดและแบ่งจอ ทำครั้งเดียว", "For the map in its card and for split screen. You do this once"));
        step(list, 1, maker, Lang.t("เปิดตัวเลือกสำหรับนักพัฒนา", "Turn on Developer options"), Lang.t("เลื่อนลงไปแตะ \"หมายเลขบิลด์\" ติดกัน 7 ครั้ง ถ้าเครื่องถามรหัส ให้ถามร้านที่ติดตั้ง", "Scroll down and tap \"Build number\" 7 times. If the unit asks for a password, ask the shop that installed it"), new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS));
        step(list, 2, windows, Lang.t("เปิดหน้าต่างรูปแบบอิสระ", "Turn on freeform windows"), Lang.t("เปิดสวิตช์ \"เปิดใช้หน้าต่างรูปแบบอิสระ\" ใกล้ล่างสุดของหน้า", "Turn on \"Enable freeform windows\", near the bottom of the page"), maker ? new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) : null);
        step(list, 3, false, Lang.t("รีสตาร์ทจอ", "Restart the unit"), Lang.t("กดรีสตาร์ทที่ตัวเครื่อง แค่ดับรถอาจไม่พอ", "Use the unit's own restart. Turning the car off may not be enough"), null);
        words(list, Lang.t("ถ้าทำไม่ได้ CarOps ยังใช้ได้ แผนที่และแอปอื่นจะเปิดเต็มจอ", "If this does not work, you can still use CarOps. The map and other apps open full screen"));
    }

    private TextView words(LinearLayout list, String s) {
        TextView t = text(s, 20, look.dim, false);
        t.setSingleLine(false);
        t.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams lp = size(-1, -2, 0);
        lp.topMargin = lp.bottomMargin = px(14);
        list.addView(t, lp);
        return t;
    }

    private void step(LinearLayout list, int n, boolean done, String name, String how, Intent go) {
        LinearLayout r = box(false);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, px(18), 0, px(18));
        TextView mark = text(done ? "✓" : String.valueOf(n), 24, done ? look.onAccent : look.ink, true);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(round(done ? look.accent : look.soft, 28));
        r.addView(mark, size(56, 56, 0));
        gap(r, 24);
        LinearLayout words = box(true);
        words.addView(text(name, 25, look.ink, true));
        TextView t = text(how, 20, look.dim, false);
        t.setSingleLine(false);
        t.setLineSpacing(0, 1.15f);
        words.addView(t);
        r.addView(words, size(0, -2, 1));
        if (done || go != null) {
            gap(r, 24);
            TextView b = done ? text(Lang.t("เสร็จแล้ว", "Done"), 21, look.dim, false) : pill(Lang.t("เปิด", "Open"), look.accent, look.onAccent, v -> helpAway = open(go.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))); // Or it shows the page of the last step again.
            if (!done) b.setContentDescription(name);
            r.addView(b, size(-2, done ? -2 : 68, 0));
        }
        list.addView(r, size(-1, -2, 0));
        View line = new View(this);
        line.setBackgroundColor(look.soft);
        list.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, px(1))));
    }

    // ---- Settings ----

    private void settingsPage(LinearLayout sheet) {
        header(sheet, Lang.t("ตั้งค่า", "Settings"));
        LinearLayout body = box(false);
        LinearLayout nav = box(true);
        for (String[] s : sections) {
            boolean on = s[0].equals(section) || s[0].equals("road") && section.equals("paint");
            TextView t = pill(s[1], on ? look.accent : 0, on ? look.onAccent : look.ink, v -> { section = s[0]; build(); });
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setSelected(on);
            LinearLayout.LayoutParams lp = upright() ? size(-1, 84, 0) : size(-1, 0, 1);
            lp.bottomMargin = px(8);
            nav.addView(t, lp);
        }
        body.addView(nav, size(270, -1, 0));
        gap(body, 24);
        LinearLayout card = box(true);
        card.setPadding(px(32), px(14), px(32), px(14));
        backdrop.applyGlass(card, 30, 0);
        fillSection(card);
        body.addView(card, size(0, -1, 1));
        sheet.addView(body, size(-1, 0, 1));
    }

    private void fillSection(LinearLayout c) {
        switch (section) {
            case "look":
                LinearLayout looks = box(true);
                c.addView(scroll(looks), size(-1, 0, 1));
                c = looks;
                row(c, Lang.t("พวงมาลัยอยู่ฝั่ง", "Steering wheel"), Lang.t("ปุ่มที่ใช้บ่อยจะอยู่ใกล้คนขับ", "Keeps the main buttons near the driver"), segments("side", "right", false, "left", Lang.t("ซ้าย", "Left"), "right", Lang.t("ขวา", "Right")), -2, 66);
                row(c, Lang.t("ขนาดเมนู", "Menu size"), Lang.t("แถบแอปบนหน้าหลัก และหน้าแอปทั้งหมด", "The app bar on the home screen, and All apps"), segments("menuSize", "normal", false, "small", Lang.t("เล็ก", "Small"), "normal", Lang.t("ปกติ", "Normal"), "big", Lang.t("ใหญ่", "Large")), -2, 66);
                row(c, Lang.t("ไอคอน", "Icons"), Lang.t("โลหะเรียบ หรือลายเส้น", "Smooth metal, or lines"), iconChoice(), -2, 66);
                row(c, Lang.t("หน้าปัดความเร็ว", "Speedometer"), Lang.t("ธีมถนนกับโล่งใช้ตัวเลขล้วน", "Not in My road or Minimal"), segments("dial", AUTO, false, AUTO, Lang.t("ตามธีม", "By theme"), "ticks", Lang.t("ขีด", "Marks"), "metal", Lang.t("โลหะ", "Metal"), "glow", Lang.t("วงแสง", "Ring"), "line", Lang.t("เส้นแสง", "Line")), -2, 66);
                row(c, Lang.t("เข็มทิศ", "Compass"), Lang.t("ใช้ทิศจาก GPS ตอนรถวิ่ง", "Uses the GPS heading while you drive"), toggle("compass"), 104, 60);
                row(c, Lang.t("โหมดสี", "Colour mode"), Lang.t("อัตโนมัติ: มืดช่วง 18:00 ถึง 06:00", "Auto: dark from 18:00 to 06:00"), segments("mode", "auto", false, "light", Lang.t("สว่าง", "Light"), "dark", Lang.t("มืด", "Dark"), "auto", Lang.t("อัตโนมัติ", "Auto")), -2, 66);
                row(c, Lang.t("ความสว่างหน้าจอ", "Screen brightness"), canBright() ? Lang.t("ปรับความสว่างที่ Android อนุญาต", "Adjusts brightness where Android allows it") : Lang.t("ต้องเปิดสิทธิ์ก่อน แตะแถบเพื่อเปิด", "Needs permission. Tap the slider to allow"), brightness(), 440, 56);
                row(c, Lang.t("ความทึบของกระจก", "Glass opacity"), Lang.t("ทึบขึ้นจะอ่านง่ายตอนแดดแรง", "Higher is easier to read in bright sun"), glassSlider(), 440, 56);
                row(c, Lang.t("แสงพื้นหลังตามความเร็ว", "Background glow follows speed"), Lang.t("ใช้กับพื้นหลังมาตรวัดและวงแหวน", "For the gauge and rings backgrounds"), toggle("glow"), 104, 60);
                row(c, Lang.t("พื้นหลังเคลื่อนไหว", "Moving background"), Lang.t("เบาๆ จะขยับช้าลงและไม่มีฟ้าแลบ", "Gentle is slower and has no lightning"), motion(), -2, 66);
                row(c, Lang.t("โหมดไลท์", "Lite mode"), Lang.t("เปิดเมื่อจอหน่วง ใช้แรมน้อยลง แต่ภาพรถคมน้อยลงและขยับถี่น้อยลง", "Turn on if the screen lags. Less memory, less sharp car, fewer frames"), toggle("lowMemory", false), 104, 60);
                break;
            case "theme": themes(c); break;
            case "road": roadSettings(c); break;
            case "paint": paintSettings(c); break;
            case "bg": backgrounds(c); break;
            case "apps": appEditor(c); break;
            case "care":
                LinearLayout drives = box(true);
                c.addView(scroll(drives), size(-1, 0, 1));
                c = drives;
                row(c, Lang.t("จับเวลาขับรถ", "Driving time"), Lang.t("นับตั้งแต่สตาร์ทรถ และชวนพักทุก 1 ชั่วโมง", "Counts from when the car starts. Suggests a break every hour"), toggle("driveTime"), 104, 60);
                row(c, Lang.t("เตือนเมื่อขับเร็วเกิน", "Speeding alert"), Lang.t("ตัวเลขความเร็วเปลี่ยนเป็นสีแดง", "The speed turns red"), toggle("alert"), 104, 60);
                int limit = prefs.getInt("limit", 90);
                row(c, Lang.t("เตือนที่ความเร็ว", "Alert at"), Lang.t("วัดจาก GPS อาจต่างจากหน้าปัดรถ", "From GPS, may differ from the car's dial"), stepper(limit + Lang.t(" กม./ชม.", " km/h"), 170, null,
                        d -> set("limit", Math.max(30, Math.min(GaugeView.MAX, limit + d * 5)))), -2, 64);
                row(c, Lang.t("แสดงบนหน้าหลัก", "Show on home screen"), Lang.t("โชว์รายการที่ใกล้ครบกำหนดที่สุด", "Shows the item due soonest"), toggle("careHome"), 104, 60);
                row(c, Lang.t("เตือนล่วงหน้า", "Remind me early"), Lang.t("สำหรับรายการที่นับตามวันที่", "For items due on a date"), segments("warnDays", "30", false, "7", Lang.t("7 วัน", "7 days"), "15", Lang.t("15 วัน", "15 days"), "30", Lang.t("30 วัน", "30 days")), -2, 66);
                row(c, Lang.t("รายการดูแลรถ", "Car care items"), Lang.t("ทั้งหมด ", "Total: ") + care.items.size() + Lang.t(" รายการ", ""), pill(Lang.t("จัดการ", "Manage"), look.soft, look.ink, v -> go(CARE)), -2, 64);
                break;
            case "map":
                row(c, Lang.t("แอปแผนที่", "Map app"), mapName(), pill(Lang.t("เลือกแอป", "Choose app"), look.soft, look.ink, v -> { slot = MAP_SLOT; section = "apps"; build(); }), -2, 64);
                row(c, Lang.t("แสดงแผนที่ในการ์ด", "Show map in the card"), mapGone() ? Lang.t("เครื่องนี้ปิดหน้าต่างแผนที่เอง ปิดแล้วเปิดสวิตช์เพื่อลองใหม่", "This unit closes the map window. Turn off and on to try again") : windowsAllowed() ? Lang.t("ถ้าปิด แผนที่จะเปิดเต็มจอเมื่อแตะการ์ด", "If off, tapping the card opens the map full screen") : Lang.t("เครื่องนี้ยังไม่ได้เปิดโหมดหน้าต่าง", "Window mode is off on this unit"),
                        windowsAllowed() ? toggle("embed", false) : pill(Lang.t("วิธีเปิด", "How to"), look.soft, look.ink, v -> help(false)), windowsAllowed() ? 104 : -2, windowsAllowed() ? 60 : 64);
                row(c, Lang.t("แสดงอากาศ", "Show weather"), Lang.t("ส่งตำแหน่งโดยประมาณไปที่ Open-Meteo", "Sends your approximate location to Open-Meteo"), toggle("wx"), 104, 60);
                row(c, Lang.t("แสดงค่าฝุ่น PM2.5", "Show PM2.5 dust"), Dust.known(prefs) ? Dust.value(prefs) + " " + Dust.text(prefs) + ", " + Dust.source(prefs) : Lang.t("เฉลี่ย 24 ชม. จากสถานีวัดของ Air4Thai ที่ใกล้รถที่สุด", "24-hour average from the nearest Air4Thai station"), toggle("pm"), 104, 60);
                break;
            default:
                LinearLayout list = box(true);
                c.addView(scroll(list), size(-1, 0, 1));
                c = list;
                row(c, Lang.t("เวอร์ชัน", "Version"), Update.current(this) + (update == null ? "" : Lang.t(" มีเวอร์ชันใหม่ ", ", new: ") + update.version), pill(update == null ? Lang.t("ตรวจอัปเดต", "Check for updates") : Lang.t("อัปเดต", "Update"), update == null ? look.soft : look.accent, update == null ? look.ink : look.onAccent, v -> checkUpdate(true)), -2, 64);
                row(c, Lang.t("ตำแหน่ง", "Location"), drive.allowed() ? Lang.t("เปิดสิทธิ์แล้ว", "Allowed") : Lang.t("ใช้กับความเร็วและอากาศ", "Used for speed and weather"), pill(drive.allowed() ? Lang.t("ดูสิทธิ์", "View") : Lang.t("เปิดสิทธิ์", "Allow"), look.soft, look.ink, v -> {
                    if (drive.allowed()) open(appDetails()); else askLocation();
                }), -2, 64);
                row(c, Lang.t("ควบคุมเพลง", "Music control"), listening ? Lang.t("เปิดสิทธิ์แล้ว", "Allowed") : Lang.t("ให้เห็นชื่อเพลงและกดเปลี่ยนเพลงได้", "Shows the song and lets you change it"), pill(listening ? Lang.t("ดูสิทธิ์", "View") : Lang.t("เปิดสิทธิ์", "Allow"), look.soft, look.ink,
                        v -> askMusic()), -2, 64);
                row(c, Lang.t("ตั้งค่ากล่อง Android", "Android box settings"), Lang.t("เสียง หน้าจอ Wi-Fi และบลูทูธ", "Sound, display, Wi-Fi and Bluetooth"), pill(Lang.t("เปิด", "Open"), look.soft, look.ink, v -> openBoxSettings()), -2, 64);
                row(c, Lang.t("ที่มาของรถและภาพ", "Cars and pictures by"), Lang.t("ผู้สร้างโมเดลรถและสัญญาอนุญาต", "The makers of the car models, and licences"), pill(Lang.t("ดู", "View"), look.soft, look.ink, v -> credits()), -2, 64);
                row(c, Lang.t("แอปหน้าหลักของกล่อง", "Box home app"),
                        isDefaultHome() ? Lang.t("CarOps เป็นหน้าหลักอยู่ เลือกเดิมของกล่องเพื่อสลับกลับ", "CarOps is active. Select the original home app to switch back")
                                : Lang.t("เลือก CarOps ในการตั้งค่า Android ของกล่อง", "Choose CarOps in the box’s Android settings"),
                        pill(Lang.t("เปลี่ยน", "Change"), look.soft, look.ink,
                        v -> open(new Intent(Settings.ACTION_HOME_SETTINGS))), -2, 64);
        }
    }

    private void row(LinearLayout card, String name, String sub, View control, int w, int h) {
        LinearLayout r = box(false);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout words = box(true);
        words.addView(text(name, 23, look.ink, false));
        words.addView(text(sub, 18, look.dim, false));
        r.addView(words, size(0, -2, 1));
        gap(r, 24);
        control.setContentDescription(name);
        r.addView(control, size(w, h, 0));
        card.addView(r, size(-1, 100, 0));
        View line = new View(this);
        line.setBackgroundColor(look.soft);
        card.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, px(1))));
    }

    private void backgrounds(LinearLayout c) {
        c.addView(text(Lang.t("หกแบบแรกขยับได้ ใช้กับธีมไหนก็ได้", "The first six move. Use any of them with any theme"), 21, look.ink, false));
        String now = background();
        for (int r = 0; r * 4 < scenes.length; r++) {
            gap(c, 8);
            LinearLayout line = box(false);
            for (int i = 0; i < 4; i++) {
                String[] s = scenes[r * 4 + i];
                boolean on = s[0].equals(now), mine = s[0].equals("photo"), moves = LiveView.SCENES.contains(s[0]);
                LinearLayout item = box(true);
                FrameLayout frame = new FrameLayout(this);
                GradientDrawable ring = round(look.soft, 22);
                if (on) ring.setStroke(px(4), look.accent);
                frame.setBackground(ring);
                frame.setPadding(px(6), px(6), px(6), px(6));
                ImageView pic = new ImageView(this);
                pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
                pic.setBackground(round(look.soft, 18));
                pic.setClipToOutline(true);
                if (moves) pic.setImageBitmap(thumb(s[0]));
                else if (!mine) pic.setImageResource(getResources().getIdentifier("scene_" + s[0] + (look.dark ? "_dark" : "_light"), "drawable", getPackageName()));
                else if (photo != null) pic.setImageBitmap(photo);
                else {
                    pic.setImageDrawable(tinted(R.drawable.ic_image, look.ink));
                    pic.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                }
                frame.addView(pic, new FrameLayout.LayoutParams(-1, -1));
                item.addView(frame, size(-1, 0, 1));
                TextView t = text(s[1], 20, look.ink, false);
                t.setGravity(Gravity.CENTER);
                item.addView(t, size(-1, -2, 0));
                item.setSelected(on);
                item.setContentDescription(Lang.t("พื้นหลัง ", "Background: ") + s[1]);
                item.setOnClickListener(v -> {
                    if (moves && liveFails) retryLive();
                    if (!mine) set("bg", s[0]);
                    else if (photo != null && !on) set("bg", "photo");
                    else pickPhoto();
                });
                if (i > 0) gap(line, 16);
                line.addView(item, size(0, -1, 1));
            }
            c.addView(line, upright() ? size(-1, 200, 0) : size(-1, 0, 1));
        }
    }

    /** One page chooses every app: the slots of the app bar, the map card and the music card. */
    private void appEditor(LinearLayout c) {
        c.addView(text(Lang.t("แตะช่องที่จะเปลี่ยน แล้วแตะแอปที่ต้องการ", "Tap a slot, then tap the app you want"), 21, look.ink, false));
        gap(c, 12);
        LinearLayout line = box(false);
        String[] ids = dockIds();
        for (int i = 0; i <= MUSIC_SLOT; i++) {
            final int n = i;
            boolean on = i == slot;
            int color = on ? look.onAccent : look.ink;
            App a = i == MAP_SLOT ? mapApp() : i == MUSIC_SLOT ? find(musicId()) : null;
            View v = i < SLOTS ? slotView(ids[i], 42, 17, color)
                    : cell(a != null ? a.icon : symbol(i == MAP_SLOT ? R.drawable.ic_map : R.drawable.ic_music, color), a == null, i == MAP_SLOT ? Lang.t("แผนที่", "Map") : Lang.t("เพลง", "Music"), 42, 17, color);
            press(v, on ? look.accent : look.soft, 24, x -> { slot = n; build(); });
            v.setSelected(on);
            if (i > 0) gap(line, i == SLOTS ? 26 : 8);
            line.addView(v, size(0, -1, 1));
        }
        c.addView(line, size(-1, 112, 0));
        gap(c, 14);
        String about = slot == MAP_SLOT ? Lang.t("แอปในการ์ดแผนที่บนหน้าหลัก", "The app in the map card on the home screen")
                : slot == MUSIC_SLOT ? Lang.t("แอปของการ์ดเพลง อัตโนมัติคือแอปที่กำลังเล่น", "The music card. Auto means whichever app is playing")
                : Lang.t("ช่องที่ ", "Slot ") + (slot + 1) + Lang.t(" บนแถบแอป", " of the app bar");
        c.addView(text(about, 21, look.ink, true));
        View grid;
        if (slot == MAP_SLOT) {
            App a = mapApp();
            grid = appGrid(6, first(R.drawable.ic_map), null, id -> set("nav", id.substring(0, id.indexOf('/'))), a == null ? null : a.component.flattenToString());
        } else if (slot == MUSIC_SLOT) grid = appGrid(6, first(R.drawable.ic_music), null, id -> set("music", id), musicId(), AUTO);
        else grid = appGrid(6, apps, null, this::assign, ids[slot], OWN_SETTINGS, CAR_SETTINGS, SPLIT_APPS);
        c.addView(grid, size(-1, 0, 1));
    }

    /** All apps, the likely ones first. */
    private List<App> first(int line) {
        List<App> list = new ArrayList<>();
        for (App a : apps) if (a.line == line) list.add(a);
        for (App a : apps) if (a.line != line) list.add(a);
        return list;
    }

    /** Held down in the list of all apps: where should it go? */
    private void useApp(App a) {
        String id = a.component.flattenToString();
        String[] ids = dockIds(), choices = new String[SLOTS + 3];
        for (int i = 0; i < SLOTS; i++) {
            App old = find(ids[i]);
            String now = old != null ? old.label : OWN_SETTINGS.equals(ids[i]) ? Lang.t("ตั้งค่า", "Settings") : CAR_SETTINGS.equals(ids[i]) ? Lang.t("ตั้งค่ากล่อง", "Box settings") : SPLIT_APPS.equals(ids[i]) ? Lang.t("แบ่งจอ", "Split screen") : Lang.t("ว่าง", "empty");
            choices[i] = Lang.t("แถบแอป ช่อง ", "App bar, slot ") + (i + 1) + Lang.t("  (ตอนนี้: ", "  (now: ") + now + ")";
        }
        choices[MAP_SLOT] = Lang.t("ใช้ในการ์ดแผนที่", "Use in the map card");
        choices[MUSIC_SLOT] = Lang.t("ใช้กับการ์ดเพลง", "Use for the music card");
        choices[SLOTS + 2] = Lang.t("ข้อมูลแอป หรือถอนการติดตั้ง", "App info, or uninstall");
        new AlertDialog.Builder(this, dialogTheme()).setTitle(a.label).setItems(choices, (d, n) -> {
            if (n < SLOTS) { slot = n; assign(id); }
            else if (n == MAP_SLOT) set("nav", a.component.getPackageName());
            else if (n == MUSIC_SLOT) set("music", id);
            else { open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.component.getPackageName(), null))); return; }
            say(Lang.t("บันทึกแล้ว", "Saved"));
        }).show();
    }

    private int dialogTheme() { return look.dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert; }

    // ---- Themes and the moving background ----

    private String background() {
        String bg = prefs.getString("bg", "road");
        return !liveFails || !LiveView.SCENES.contains(bg) ? bg : bg.equals("rings") ? "gauge" : "plain";
    }

    /** Text lies straight on these pictures, so it must suit them and not the colour mode. */
    private boolean darkPicture(String bg) {
        if (moving(bg)) feed();
        return bg.equals("road") || bg.equals("sky") && (scene.hour < 7 || scene.hour >= 17.2f || scene.code > 48);
    }

    private static boolean moving(String bg) { return LiveView.SCENES.contains(bg); }

    private void retryLive() {
        prefs.edit().remove("liveTries").apply();
        liveFails = !LiveView.supported(this);
        if (liveFails) say(Lang.t("เครื่องนี้แสดงพื้นหลังแบบขยับไม่ได้", "This unit cannot show moving backgrounds"));
    }

    /** Keeps one moving background through every rebuild of the screen, so it never blinks. */
    private void useLive(boolean on, String bg, boolean home) {
        if (!on) { dropLive(); return; }
        boolean low = lowMemory();
        if (live != null && (low != live.low || low && !bg.equals(scene.scene))) dropLive(); // A new one holds no pictures of the last scene.
        scene.scene = bg;
        scene.dark = look.dark;
        scene.left = left();
        scene.motion = prefs.getString("motion", "full");
        scene.car = prefs.getString("car", Xpander.DEFAULT);
        scene.colour = prefs.getString("carColour", "grey");
        scene.night = prefs.getString("nightSky", "city");
        feed();
        if (live == null) {
            prefs.edit().putInt("liveTries", prefs.getInt("liveTries", 0) + 1).commit(); // Must be on disk before anything can go wrong.
            live = new LiveView(this, scene, pictures, b -> {
                shot = b;
                shotScene = scene.scene;
                prefs.edit().remove("liveTries").apply(); // A picture came out, so it works here.
                if (backdrop != null) backdrop.setShot(b);
            }, () -> { liveFails = true; build(); }, low, low ? lowLevel() : LiveView.START, n -> prefs.edit().putInt("lowLevel", n).apply());
            stage.addView(live, 0, new FrameLayout.LayoutParams(-1, -1));
        }
        live.changed();
        live.show(home && started);
    }

    private void dropLive() {
        if (live == null) return;
        live.show(false);
        stage.removeView(live);
        live = null;
    }

    /** Only by the driver's choice, so that no unit that runs well looks any different. */
    private boolean lowMemory() { return prefs.getBoolean("lowMemory", false); }

    /** The width this unit could keep up with last time. Tried anew after ten times, in case it was only busy. */
    private int lowLevel() {
        int uses = prefs.getInt("lowUses", 0) + 1;
        if (uses > 10) prefs.edit().remove("lowLevel").putInt("lowUses", 1).apply(); else prefs.edit().putInt("lowUses", uses).apply();
        return prefs.getInt("lowLevel", LiveView.START);
    }

    /** Tells the moving background what the car, the clock and the weather are doing. */
    private void feed() {
        String air = prefs.getString("roadAir", AUTO), time = prefs.getString("roadTime", AUTO);
        boolean known = System.currentTimeMillis() - prefs.getLong("wxTime", 0) < Weather.KEEP_MS;
        int code = known ? prefs.getInt("wxCode", 1) : 1;
        if (!air.equals(AUTO)) code = air.equals("dry") ? 0 : air.equals("wet") ? 53 : air.equals("rain") ? 63 : air.equals("storm") ? 95 : 45;
        scene.code = code;
        scene.air = Road.airFor(code);
        java.time.LocalTime t = java.time.LocalTime.now();
        scene.hour = time.equals(AUTO) ? t.toSecondOfDay() / 3600f : Float.parseFloat(time);
        scene.share = prefs.getBoolean("glow", true) ? Math.min(1, Math.max(0, drive.speed) / (float) GaugeView.MAX) : 0;
        long left = demoUntil - SystemClock.uptimeMillis();
        if (left > 0 && drive.speed <= 5) {
            float s = (DRIVE_MS - left) / 1000f;
            scene.speed = s < 38 ? Math.min(90, s * 9) : 0;
            scene.steer = s < 6 || s > 36 ? 0 : (float) Math.sin((s - 6) * .42f) * 110;
            handler.removeCallbacks(demo);
            handler.postDelayed(demo, 60);
            return;
        }
        demoUntil = 0;
        scene.speed = drive.speed;
        scene.steer = steer();
    }

    private final Runnable demo = this::feed;

    /** The real wheel when the car sends it, else the bend that GPS sees. */
    private float steer() {
        float wheel = car.wheel, bend = Math.max(-.95f, Math.min(.95f, drive.bend / .012f));
        float seen = (float) (35 * Math.log((1 + bend) / (1 - bend))); // Undoes the tanh in Road.step().
        if (Float.isNaN(wheel)) return seen;
        return Math.abs(wheel) < 8 ? 0 : wheel * prefs.getInt("wheelSign", 1);
    }

    /** Cars differ in which way counts up, so compare with GPS in real corners and remember the answer. */
    private void learnWheel() {
        float wheel = car.wheel;
        if (drive.speed > 12 && Math.abs(drive.bend) > .006f && Math.abs(wheel) > 25) wheelVotes += drive.bend * wheel > 0 ? 1 : -1;
        if (Math.abs(wheelVotes) >= 8) {
            int sign = wheelVotes > 0 ? 1 : -1;
            if (sign != prefs.getInt("wheelSign", 1)) prefs.edit().putInt("wheelSign", sign).apply();
            wheelVotes = 0;
        }
    }

    /** A small picture from the app itself: backgrounds, cars and the album cover. */
    private Bitmap thumb(String name) {
        return thumbs.computeIfAbsent(name, n -> {
            try (java.io.InputStream in = getAssets().open("thumb/" + n + ".webp")) { return BitmapFactory.decodeStream(in); } catch (java.io.IOException e) { return null; }
        });
    }

    private View motion() {
        return segments("motion", "full", false, "full", Lang.t("เต็มที่", "Full"), "gentle", Lang.t("เบาๆ", "Gentle"), "off", Lang.t("ปิด", "Off"));
    }

    private void themes(LinearLayout c) {
        c.addView(text(Lang.t("แตะเพื่อใช้ เปลี่ยนทั้งการวางและพื้นหลัง", "Tap to use. Changes the layout and the background"), 21, look.ink, false));
        String now = Theme.of(prefs.getString("theme", "road")).id;
        for (int r = 0; r < 2; r++) {
            gap(c, 10);
            LinearLayout line = box(false);
            for (int i = 0; i < 4; i++) {
                if (i > 0) gap(line, 16);
                if (r * 4 + i >= Theme.ALL.length) { line.addView(new Space(this), size(0, -1, 1)); continue; }
                Theme t = Theme.ALL[r * 4 + i];
                boolean on = t.id.equals(now);
                LinearLayout item = box(true);
                FrameLayout frame = new FrameLayout(this);
                GradientDrawable ring = round(look.soft, 22);
                if (on) ring.setStroke(px(4), look.accent);
                frame.setBackground(ring);
                frame.setPadding(px(6), px(6), px(6), px(6));
                Theme.Thumb pic = new Theme.Thumb(this, t, thumb(t.background), look, left());
                pic.setBackground(round(look.soft, 18));
                pic.setClipToOutline(true);
                frame.addView(pic, new FrameLayout.LayoutParams(-1, -1));
                item.addView(frame, size(-1, 0, 1));
                TextView name = text(t.name, 20, look.ink, on);
                name.setGravity(Gravity.CENTER);
                item.addView(name, size(-1, -2, 0));
                item.setSelected(on);
                item.setContentDescription(Lang.t("ธีม ", "Theme: ") + t.name);
                item.setOnClickListener(v -> {
                    if (liveFails) retryLive();
                    prefs.edit().putString("theme", t.id).putString("bg", t.background).apply();
                    enter = true;
                    go(HOME);
                });
                line.addView(item, size(0, -1, 1));
            }
            c.addView(line, upright() ? size(-1, 370, 0) : size(-1, 0, 1));
        }
        row(c, Lang.t("พื้นหลังเคลื่อนไหว", "Moving background"), Lang.t("เบาๆ จะขยับช้าลงและไม่มีฟ้าแลบ", "Gentle is slower and has no lightning"), motion(), -2, 66);
    }

    private void roadSettings(LinearLayout c) {
        LinearLayout list = box(true);
        c.addView(scroll(list), size(-1, 0, 1));
        String[] names = {"Civic", "City", "Jazz", "HR-V", "CR-V", "Yaris Ativ", "Corolla Cross", "Yaris Cross", "Fortuner", "Estima 2012", "Estima 2018",
                "Pajero Sport", "Triton", "Tiida", "Swift", "ORA Good Cat", "SUV", Lang.t("กระบะ", "Pickup"), Lang.t("รถไฟฟ้า", "Electric"), Lang.t("สปอร์ต", "Sports")};
        String[] colours = {"grey", "white", "black", "red", "blue"}, said = {Lang.t("เทา", "Grey"), Lang.t("ขาว", "White"), Lang.t("ดำ", "Black"), Lang.t("แดง", "Red"), Lang.t("น้ำเงิน", "Blue")};
        int[] paint = {0xFF7D848B, 0xFFEEF0F1, 0xFF15181B, 0xFFA3141C, 0xFF1D4F9E};
        String car = prefs.getString("car", Xpander.DEFAULT), colour = prefs.getString("carColour", "grey");
        LinearLayout paints = box(false);
        paints.setGravity(Gravity.CENTER_VERTICAL);
        if (Xpander.find(car) == null) {
            for (int i = 0; i < colours.length; i++) {
                String id = colours[i];
                boolean on = id.equals(colour);
                View dot = new View(this);
                GradientDrawable o = new GradientDrawable();
                o.setShape(GradientDrawable.OVAL);
                o.setColor(paint[i]);
                o.setStroke(px(on ? 5 : 2), on ? look.accent : look.line);
                dot.setBackground(o);
                dot.setSelected(on);
                dot.setContentDescription(Lang.t("สี", "Colour: ") + said[i]);
                dot.setOnClickListener(v -> set("carColour", id));
                paints.addView(dot, size(60, 60, 0));
                gap(paints, 16);
            }
            View own = new OwnDot(CarPaint.rgb(prefs.getString("carPaint", "#000000")), CarPaint.own(colour), prefs.contains("carPaint"));
            own.setSelected(CarPaint.own(colour));
            own.setContentDescription(Lang.t("เลือกสีเอง", "Colour: your own"));
            int now = java.util.Arrays.asList(colours).indexOf(colour);
            own.setOnClickListener(v -> {
                String start = prefs.getString("carPaint", CarPaint.name(now < 0 ? paint[4] : paint[now])); // The first time, go on from the colour the car has.
                prefs.edit().putString("carPaint", start).putString("carColour", start).apply();
                section = "paint";
                build();
            });
            paints.addView(own, size(60, 60, 0));
        }
        paints.addView(new Space(this), size(0, 1, 1));
        boolean road = background().equals("road");
        paints.addView(pill(road ? Lang.t("ลองขับ 45 วินาที", "Test drive, 45 seconds") : Lang.t("ใช้พื้นหลังถนน", "Use the road background"), look.accent, look.onAccent, v -> {
            if (!road) { if (liveFails) retryLive(); set("bg", "road"); return; }
            if (drive.speed > 5) { say(Lang.t("รถวิ่งอยู่ ถนนขยับตามรถจริงแล้ว", "You are driving, so the road already moves with the car")); return; }
            demoUntil = SystemClock.uptimeMillis() + DRIVE_MS;
            go(HOME);
            feed();
        }), size(-2, 64, 0));
        list.addView(paints, size(-1, 72, 0));
        Xpander chosen = Xpander.find(car);
        if (chosen != null) {
            row(list, chosen.label, chosen.year,
                    pill(Lang.t("ดูรถ 3D 360°", "View car in 3D"), look.soft, look.ink, v -> openOrbit(chosen)), -2, 64);
        }
        gap(list, 10);
        Xpander[] models = Xpander.values();
        for (int first = 0; first < models.length; first += 3) {
            LinearLayout line = box(false);
            for (int i = first; i < first + 3; i++) {
                if (i > first) gap(line, 12);
                if (i < models.length) {
                    Xpander model = models[i];
                    line.addView(carChoice(model.id, model.label + "\n" + model.year, model.art, car), size(0, -1, 1));
                } else line.addView(new Space(this), size(0, 1, 1));
            }
            list.addView(line, size(-1, 145, 0));
            gap(list, 12);
        }
        list.addView(text(Lang.t("รถรุ่นอื่น", "Other cars"), 23, look.ink, true));
        gap(list, 10);
        for (int first = 0; first < names.length; first += 5) {
            LinearLayout line = box(false);
            for (int i = first; i < first + 5; i++) {
                if (i > first) gap(line, 12);
                if (i < names.length) {
                    String id = LiveView.CARS.get(i);
                    line.addView(carChoice(id, names[i], "car-" + id, car), size(0, -1, 1));
                } else line.addView(new Space(this), size(0, 1, 1));
            }
            list.addView(line, size(-1, 132, 0));
            gap(list, 12);
        }
        gap(list, 12);
        row(list, Lang.t("อากาศบนถนน", "Weather on the road"), Lang.t("ตามจริง: ใช้อากาศตรงที่รถอยู่", "Real: the weather where the car is"), segments("roadAir", AUTO, false, AUTO, Lang.t("ตามจริง", "Real"), "dry", Lang.t("แห้ง", "Dry"), "wet", Lang.t("เปียก", "Wet"), "rain", Lang.t("ฝน", "Rain"), "storm", Lang.t("พายุ", "Storm"), "fog", Lang.t("หมอก", "Fog")), -2, 66);
        row(list, Lang.t("เวลาบนถนน", "Time on the road"), Lang.t("ตามจริง: แสงเปลี่ยนตามนาฬิกา", "Real: the light follows the clock"), segments("roadTime", AUTO, false, AUTO, Lang.t("ตามจริง", "Real"), "6.4", Lang.t("เช้า", "Dawn"), "12", Lang.t("เที่ยง", "Noon"), "17.6", Lang.t("เย็น", "Evening"), "21", Lang.t("กลางคืน", "Night")), -2, 66);
        row(list, Lang.t("ฟ้ากลางคืน", "Night sky"), Lang.t("ฉากหลังตอนกลางคืนที่ฝนไม่ตก", "What you see on a clear night"), segments("nightSky", "city", false, "city", Lang.t("เมือง", "City"), "stars", Lang.t("ดาว", "Stars"), "moon", Lang.t("พระจันทร์", "Moon")), -2, 66);
        row(list, Lang.t("พื้นหลังเคลื่อนไหว", "Moving background"), Lang.t("รถจอด ถนนจะหยุดเองเสมอ", "The road always stops when the car stops"), motion(), -2, 66);
    }

    private void openOrbit(Xpander model) {
        ActivityManager manager = getSystemService(ActivityManager.class);
        if (manager.getDeviceConfigurationInfo().reqGlEsVersion < 0x20000) {
            say(Lang.t("เครื่องนี้เปิดมุมมอง 3D ไม่ได้", "3D view is unavailable on this device"));
            return;
        }
        asking = true;
        coverMap();
        LinearLayout panel = box(true);
        panel.setPadding(px(20), px(10), px(20), px(16));
        XpanderOrbit orbit = new XpanderOrbit(this, model, 0xFF20262E,
                () -> say(Lang.t("เปิดโมเดล 3D ไม่ได้", "Could not open the 3D model")));
        panel.addView(orbit, size(-1, 0, 1));
        TextView help = text(Lang.t("ลากเพื่อหมุน ใช้สองนิ้วเพื่อซูม", "Drag to orbit, pinch to zoom"), 19, look.dim, false);
        help.setGravity(Gravity.CENTER);
        panel.addView(help, size(-1, 34, 0));
        HorizontalScrollView actions = new HorizontalScrollView(this);
        actions.setFillViewport(true);
        LinearLayout angles = box(false);
        String[] labels = {Lang.t("หน้า", "Front"), Lang.t("ซ้าย", "Left"), Lang.t("ท้าย", "Rear"),
                Lang.t("ขวา", "Right"), Lang.t("บน", "Top"), Lang.t("ใต้ท้อง", "Underside")};
        int[] yaw = {180, 90, 0, 270, 0, 0}, pitch = {17, 17, 17, 17, 87, -84};
        for (int i = 0; i < labels.length; i++) {
            int angle = yaw[i], height = pitch[i];
            if (i > 0) gap(angles, 8);
            angles.addView(pill(labels[i], look.soft, look.ink, v -> orbit.angle(angle, height)), size(-2, -1, 1));
        }
        actions.addView(angles, new FrameLayout.LayoutParams(-2, -1));
        panel.addView(actions, size(-1, 56, 0));
        orbitDialog = new AlertDialog.Builder(this, dialogTheme())
                .setTitle(model.label + " " + model.year + " · 360°")
                .setView(panel)
                .setNegativeButton(Lang.t("ปิด", "Close"), null)
                .create();
        orbitDialog.setOnDismissListener(d -> {
            orbit.onPause();
            orbitDialog = null;
            asking = false;
        });
        orbitDialog.show();
        Window window = orbitDialog.getWindow();
        if (window != null) window.setLayout(Math.round(root.getWidth() * .89f), Math.round(root.getHeight() * .93f));
    }

    private View carChoice(String id, String name, String art, String chosen) {
        boolean on = id.equals(chosen);
        LinearLayout chip = box(true);
        chip.setGravity(Gravity.CENTER);
        ImageView pic = new ImageView(this);
        pic.setImageBitmap(thumb(art));
        chip.addView(pic, size(-1, 0, 1));
        TextView title = text(name, 19, on ? look.onAccent : look.ink, on);
        title.setGravity(Gravity.CENTER);
        chip.addView(title, size(-1, -2, 0));
        chip.setPadding(px(8), px(8), px(8), px(10));
        press(chip, on ? look.accent : look.soft, 24, v -> set("car", id));
        chip.setSelected(on);
        chip.setContentDescription(name);
        return chip;
    }

    /** The driver's own colour: the car as it will look, and three sliders. */
    private void paintSettings(LinearLayout c) {
        float[] hsv = new float[3];
        Color.colorToHSV(0xFF000000 | CarPaint.rgb(prefs.getString("carPaint", "#1D4F9E")), hsv);
        LinearLayout top = box(false);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text(Lang.t("สีรถของคุณ", "Your own colour"), 26, look.ink, true), size(0, -2, 1));
        top.addView(pill(Lang.t("เสร็จ", "Done"), look.accent, look.onAccent, v -> { section = "road"; build(); }), size(-2, 64, 0));
        c.addView(top, size(-1, 76, 0));
        PaintView pic = new PaintView();
        c.addView(pic, size(-1, 0, 1));
        Tint[] tints = {new Tint(), new Tint(), new Tint()};
        String[] names = {Lang.t("สี", "Colour"), Lang.t("ความสด", "Strength"), Lang.t("ความสว่าง", "Brightness")};
        int[] most = {360, 100, 100}, at = {Math.round(hsv[0]), Math.round(hsv[1] * 100), Math.round(hsv[2] * 100)};
        SeekBar[] bars = new SeekBar[3];
        Runnable show = () -> {
            int rgb = Color.HSVToColor(hsv);
            pic.paint(rgb);
            tints[0].set(0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000);
            tints[1].set(Color.HSVToColor(new float[]{hsv[0], 0, hsv[2]}), Color.HSVToColor(new float[]{hsv[0], 1, hsv[2]}));
            tints[2].set(0xFF000000, Color.HSVToColor(new float[]{hsv[0], hsv[1], 1}));
            int[] knobs = {Color.HSVToColor(new float[]{hsv[0], 1, 1}), rgb, rgb};
            for (int i = 0; i < 3; i++) if (bars[i] != null) ((GradientDrawable) bars[i].getThumb()).setColor(knobs[i]);
        };
        for (int i = 0; i < 3; i++) {
            int n = i;
            SeekBar s = bars[i] = slider(most[i], at[i], v -> {
                hsv[n] = n == 0 ? v % 360 : v / 100f;
                if (n == 0 && hsv[1] < .15f) { // On white, grey or black this slider would do nothing.
                    hsv[1] = .8f;
                    hsv[2] = Math.max(.6f, hsv[2]);
                    for (int k = 1; k < 3; k++) bars[k].setProgress(Math.round(hsv[k] * 100));
                }
                show.run();
                String rgb = CarPaint.name(Color.HSVToColor(hsv));
                prefs.edit().putString("carPaint", rgb).putString("carColour", rgb).apply();
            });
            s.setProgressDrawable(tints[i]);
            c.addView(sliderRow(names[i], s), size(-1, 72, 0));
        }
        show.run();
    }

    /** A slider's track that shows what it changes. */
    private final class Tint extends Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private int[] colours = {0, 0};
        void set(int... c) { colours = c; shade(); invalidateSelf(); }
        private void shade() {
            Rect b = getBounds();
            p.setShader(new android.graphics.LinearGradient(b.left + px(22), 0, Math.max(b.left + px(22) + 1, b.right - px(22)), 0, colours, null, android.graphics.Shader.TileMode.CLAMP));
        }
        @Override protected void onBoundsChange(Rect b) { shade(); }
        @Override public void draw(android.graphics.Canvas c) {
            Rect b = getBounds();
            float r = px(10), y = b.exactCenterY();
            c.drawRoundRect(b.left, y - r, b.right, y + r, r, r, p);
        }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter f) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** All colours in a ring, and the chosen one in it. */
    private final class OwnDot extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int rgb;
        private final boolean on, chosen;
        OwnDot(int rgb, boolean on, boolean chosen) { super(MainActivity.this); this.rgb = 0xFF000000 | rgb; this.on = on; this.chosen = chosen; }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float m = getWidth() / 2f, edge = on ? px(8) : 0;
            if (on) {
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(px(5));
                p.setColor(look.accent);
                c.drawCircle(m, m, m - px(2.5f), p);
                p.setStyle(android.graphics.Paint.Style.FILL);
            }
            p.setShader(new android.graphics.SweepGradient(m, m, new int[]{0xFFF0483E, 0xFFF5B83D, 0xFF5CC46A, 0xFF35B8D6, 0xFF4A6CF0, 0xFFB954E0, 0xFFF0483E}, null));
            c.drawCircle(m, m, m - edge, p);
            p.setShader(null);
            if (!chosen) return;
            p.setColor(rgb);
            c.drawCircle(m, m, m - edge - px(on ? 6 : 9), p);
        }
    }

    /** The chosen car in any colour, at once. */
    private final class PaintView extends View {
        private final String car = prefs.getString("car", Xpander.DEFAULT);
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        private int[] white, black, mixed;
        private Bitmap pic;
        private int rgb;

        PaintView() {
            super(MainActivity.this);
            setContentDescription(Lang.t("ตัวอย่างสีรถ", "Your car in this colour"));
            pictures.execute(() -> {
                try {
                    int[] w = part("white"), b = part("black");
                    handler.post(() -> { white = w; black = b; paint(rgb); });
                } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) { Log.w("CarOps", "colour preview", e); }
            });
        }

        /** The car straight from behind: the seventh of the pictures on its sheet. */
        private int[] part(String colour) throws java.io.IOException {
            try (java.io.InputStream in = getAssets().open("scene/" + car + "-" + colour + ".webp")) {
                android.graphics.BitmapRegionDecoder d = android.graphics.BitmapRegionDecoder.newInstance(in, false);
                Bitmap b = d.decodeRegion(new Rect(2 * 780 + LEFT, 600 + TOP, 2 * 780 + LEFT + WIDE, 600 + TOP + HIGH), null);
                d.recycle();
                int[] out = new int[WIDE * HIGH];
                b.getPixels(out, 0, WIDE, 0, 0, WIDE, HIGH);
                b.recycle();
                for (int i = 0; i < out.length; i++) { // The shadow is wider than this part, so let it fade out towards the edges.
                    int x = i % WIDE, edge = Math.min(Math.min(x, WIDE - 1 - x), HIGH - 1 - i / WIDE);
                    if (edge < 60) out[i] = out[i] & 0xFFFFFF | (out[i] >>> 24) * edge / 60 << 24;
                }
                return out;
            }
        }

        void paint(int rgb) {
            this.rgb = rgb;
            if (white == null) return;
            if (pic == null) { pic = Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888); mixed = new int[WIDE * HIGH]; }
            CarPaint.mix(white, black, mixed, mixed.length, rgb, 1.5f - .3f * CarPaint.pale(CarPaint.name(rgb))); // As bright as on the road by day.
            pic.setPixels(mixed, 0, WIDE, 0, 0, WIDE, HIGH);
            invalidate();
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            if (pic == null) return;
            float k = Math.min(getWidth() / (float) WIDE, getHeight() / (float) HIGH), x = (getWidth() - WIDE * k) / 2, y = (getHeight() - HIGH * k) / 2;
            c.drawBitmap(pic, null, new android.graphics.RectF(x, y, x + WIDE * k, y + HIGH * k), p);
        }
    }
    private static final int LEFT = 60, TOP = 55, WIDE = 660, HIGH = 490;

    private void credits() {
        String text;
        try (java.io.InputStream in = getAssets().open("credits.txt")) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            text = out.toString("UTF-8");
        } catch (java.io.IOException e) { return; }
        new AlertDialog.Builder(this, dialogTheme()).setTitle(Lang.t("ที่มาของรถและภาพ", "Cars and pictures")).setMessage(text).setPositiveButton(Lang.t("ปิด", "Close"), null).show();
    }

    private void assign(String id) {
        String[] ids = dockIds();
        for (int i = 0; i < SLOTS; i++) if (id.equals(ids[i])) ids[i] = ids[slot]; // Swap instead of showing it twice.
        ids[slot] = id;
        set("dock", TextUtils.join("\n", ids));
    }

    // ---- Car care ----

    private void setOdo(int km) {
        prefs.edit().putFloat("metres", 0).apply(); // Count the next kilometre from here.
        set("odo", km);
    }

    private int odo() { return prefs.getInt("odo", 0); }
    private int warnDays() { return Integer.parseInt(prefs.getString("warnDays", "30")); }

    private void carePage(LinearLayout sheet) {
        LinearLayout head = header(sheet, Lang.t("ดูแลรถ", "Car care"));
        LinearLayout miles = box(false);
        miles.setGravity(Gravity.CENTER_VERTICAL);
        miles.addView(text(car.counts() ? Lang.t("เลขไมล์ (นับจากรถ)", "Odometer (from the car)") : Lang.t("เลขไมล์", "Odometer"), 20, look.dim, false));
        gap(miles, 14);
        miles.addView(pill(odo() == 0 ? Lang.t("แตะเพื่อกรอก", "Tap to enter") : Care.num(odo()) + Lang.t(" กม.", " km"), look.soft, look.ink,
                v -> askNumber(Lang.t("เลขไมล์ตอนนี้ (กม.)", "Current odometer (km)"), odo(), this::setOdo)), size(-2, 60, 0));
        gap(miles, 20);
        head.addView(miles, 1, size(-2, -2, 0));

        selected = Math.max(0, Math.min(selected, care.items.size() - 1));
        LinearLayout body = box(false);
        LinearLayout left = box(true), list = box(true);
        TextView[] names = new TextView[care.items.size()];
        for (int i = 0; i < care.items.size(); i++) {
            final int n = i;
            Care.Item it = care.items.get(i);
            boolean soon = it.soon(odo(), warnDays());
            LinearLayout r = box(true);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(px(24), 0, px(24), 0);
            GradientDrawable bg = round(look.glass(), 24);
            if (n == selected) bg.setStroke(px(3), look.accent);
            r.setBackground(new RippleDrawable(ColorStateList.valueOf(look.soft), bg, null));
            r.setSelected(n == selected);
            r.setOnClickListener(v -> { selected = n; build(); });
            LinearLayout line = box(false);
            line.setGravity(Gravity.CENTER_VERTICAL);
            names[i] = text(it.name, 23, look.ink, true);
            line.addView(names[i]);
            gap(line, 14);
            line.addView(text(it.dueText(), 18, look.dim, false), size(0, -2, 1));
            line.addView(text(it.left(odo()), 23, soon ? look.warn : it.set ? look.ink : look.dim, true));
            r.addView(line, size(-1, -2, 0));
            gap(r, 8);
            Bar bar = new Bar(look.soft, soon ? look.warn : look.accent);
            bar.set(it.set ? it.used(odo()) : 0);
            r.addView(bar, size(-1, 7, 0));
            LinearLayout.LayoutParams lp = size(-1, 86, 0);
            lp.bottomMargin = px(10);
            list.addView(r, lp);
        }
        left.addView(scroll(list), size(-1, 0, 1));
        gap(left, 12);
        left.addView(pill(Lang.t("+ เพิ่มรายการ", "+ Add item"), look.soft, look.ink, v -> edit(() -> {
            Care.Item it = care.add(Lang.t("รายการใหม่", "New item"), false, 10000);
            it.last = odo();
            selected = care.items.size() - 1;
        })), size(-1, 66, 0));
        body.addView(left, size(0, -1, 1));
        gap(body, 24);
        LinearLayout card = box(true);
        card.setPadding(px(26), px(22), px(26), px(22));
        backdrop.applyGlass(card, 30, 0);
        if (!care.items.isEmpty()) editor(card, care.items.get(selected), names[selected]);
        body.addView(card, size(460, -1, 0));
        sheet.addView(body, size(-1, 0, 1));
    }

    private void editor(LinearLayout c, Care.Item it, TextView label) {
        EditText name = new EditText(this);
        name.setText(it.name);
        name.setSingleLine();
        name.setContentDescription(Lang.t("ชื่อรายการ", "Item name"));
        name.setTextColor(look.ink);
        name.setTypeface(Look.face(this, false));
        name.setTextSize(0, px(23));
        name.setBackground(round(look.soft, 20));
        name.setPadding(px(20), 0, px(20), 0);
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable s) { it.name = s.toString(); label.setText(it.name); care.save(); }
        });
        c.addView(name, size(-1, 58, 0));
        gap(c, 14);
        LinearLayout type = segmentBox();
        segment(type, Lang.t("วันที่", "Date"), it.byDate, true, v -> edit(() -> it.byDate = true));
        segment(type, Lang.t("ระยะทาง", "Distance"), !it.byDate, true, v -> edit(() -> it.byDate = false));
        c.addView(type, size(-1, 60, 0));
        gap(c, 14);
        if (it.byDate) {
            LocalDate d = it.due;
            step(c, Lang.t("วัน", "Day"), "" + d.getDayOfMonth(), null, n -> due(it, d.plusDays(n)));
            step(c, Lang.t("เดือน", "Month"), Care.month(d), null, n -> due(it, d.plusMonths(n)));
            step(c, Lang.t("ปี", "Year"), "" + Care.year(d), null, n -> due(it, d.plusYears(n)));
        } else {
            step(c, Lang.t("ทำล่าสุดที่", "Last done at"), Care.num(it.last), v -> askNumber(Lang.t("ทำล่าสุดที่เลขไมล์ (กม.)", "Last done at odometer (km)"), it.last, n -> edit(() -> { it.last = n; it.set = true; })),
                    n -> edit(() -> { it.last = Math.max(0, it.last + n * 500); it.set = true; }));
            step(c, Lang.t("ทำทุกๆ (กม.)", "Every (km)"), Care.num(it.every), v -> askNumber(Lang.t("ทำทุกๆ กี่กิโลเมตร", "Repeat every how many km"), it.every, n -> edit(() -> it.every = Math.max(1000, n))),
                    n -> edit(() -> it.every = Math.max(1000, it.every + n * 1000)));
        }
        c.addView(new Space(this), size(-1, 0, 1));
        c.addView(pill(!it.byDate ? Lang.t("ทำแล้ววันนี้ เริ่มนับใหม่", "Done today, start again") : it.set ? Lang.t("ต่ออายุแล้ว เลื่อนไปอีก 1 ปี", "Renewed, move on 1 year") : Lang.t("ใช้วันที่นี้", "Use this date"), look.accent, look.onAccent, v -> {
            if (!it.byDate && odo() == 0) { say(Lang.t("กรอกเลขไมล์ด้านบนก่อน", "Enter the odometer above first")); return; }
            edit(() -> {
                if (!it.byDate) it.last = odo();
                else if (it.set) it.due = it.due.plusYears(1);
                it.set = true;
            });
        }), size(-1, 70, 0));
        gap(c, 12);
        LinearLayout last = box(false);
        TextView back = pill(Lang.t("เลิกทำ", "Undo"), look.soft, look.ink, v -> { if (undo != null) { care.load(undo); undo = null; care.save(); build(); } });
        back.setEnabled(undo != null);
        back.setAlpha(undo != null ? 1 : .45f);
        last.addView(back, size(0, 56, 1));
        gap(last, 10);
        last.addView(pill(Lang.t("ลบรายการ", "Delete item"), look.soft, look.warn, v -> edit(() -> care.items.remove(it))), size(0, 56, 1));
        c.addView(last, size(-1, -2, 0));
    }

    private void due(Care.Item it, LocalDate d) { edit(() -> { it.due = d; it.set = true; }); }

    /** Applies a change to the list, keeping the previous state for one undo. */
    private void edit(Runnable change) {
        undo = care.toJson();
        change.run();
        care.save();
        build();
    }

    private void step(LinearLayout c, String name, String value, View.OnClickListener type, IntConsumer by) {
        LinearLayout r = box(false);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(text(name, 20, look.ink, false), size(0, -2, 1));
        r.addView(stepper(value, 124, type, by));
        c.addView(r, size(-1, 66, 0));
    }

    private void askNumber(String title, int now, IntConsumer done) {
        asking = true;
        coverMap();
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(7)});
        if (now > 0) e.setText(String.valueOf(now));
        e.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle(title).setView(e).setNegativeButton(Lang.t("ยกเลิก", "Cancel"), null)
                .setPositiveButton(Lang.t("บันทึก", "Save"), (d, w) -> { if (e.length() > 0) done.accept(Integer.parseInt(e.getText().toString())); })
                .setOnDismissListener(d -> { asking = false; if (page == HOME) dockMapSoon(); }).show();
        e.requestFocus();
    }

    // ---- Apps ----

    private void loadApps() {
        worker.execute(() -> {
            PackageManager pm = getPackageManager();
            List<App> found = new ArrayList<>();
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                if (r.activityInfo.packageName.equals(getPackageName())) continue;
                App a = new App();
                a.label = r.loadLabel(pm).toString();
                a.component = new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
                a.icon = r.loadIcon(pm);
                a.line = lineIcon(a);
                found.add(a);
            }
            Collator order = Collator.getInstance(Lang.locale());
            Collections.sort(found, (x, y) -> order.compare(x.label, y.label));
            runOnUiThread(() -> { apps.clear(); apps.addAll(found); if (listening) connectMedia(); build(); });
        });
    }

    private static int lineIcon(App a) {
        String s = (a.label + " " + a.component.getPackageName()).toLowerCase(Locale.ROOT);
        for (Object[] k : KNOWN) for (int i = 1; i < k.length; i++) if (s.contains((String) k[i])) return (int) k[0];
        return 0;
    }

    private String[] dockIds() {
        String saved = prefs.getString("dock", null);
        String[] ids = new String[SLOTS];
        if (saved != null) {
            String[] s = saved.split("\n", -1);
            for (int i = 0; i < SLOTS; i++) ids[i] = i < s.length ? s[i] : "";
            return ids;
        }
        for (int i = 0; i < SLOTS - 1; i++) {
            ids[i] = "";
            for (App a : apps) if (a.line == (int) KNOWN[i][0]) { ids[i] = a.component.flattenToString(); break; }
        }
        ids[SLOTS - 1] = OWN_SETTINGS;
        for (int i = 0; i < SLOTS; i++) if (ids[i].isEmpty()) { ids[i] = CAR_SETTINGS; break; } // Use a slot without a matching app.
        return ids;
    }

    private App find(String id) {
        for (App a : apps) if (a.component.flattenToString().equals(id)) return a;
        return null;
    }

    /** The chosen music app, or AUTO. A removed app counts as AUTO. */
    private String musicId() {
        String id = prefs.getString("music", AUTO);
        return find(id) == null ? AUTO : id;
    }

    private View slotView(String id, int iconSize, int textSize, int color) {
        if (CAR_SETTINGS.equals(id)) return cell(symbol(R.drawable.ic_car, color), true, Lang.t("ตั้งค่ากล่อง", "Box settings"), iconSize, textSize, color);
        if (OWN_SETTINGS.equals(id)) return cell(symbol(R.drawable.ic_settings, color), true, Lang.t("ตั้งค่า", "Settings"), iconSize, textSize, color);
        if (SPLIT_APPS.equals(id)) return cell(symbol(R.drawable.ic_split, color), true, Lang.t("แบ่งจอ", "Split screen"), iconSize, textSize, color);
        App a = find(id);
        if (a == null) return cell(symbol(R.drawable.ic_plus, color), true, Lang.t("เลือกแอป", "Choose app"), iconSize, textSize, color);
        return a.line != 0 ? cell(symbol(a.line, color), true, a.label, iconSize, textSize, color) : cell(a.icon, false, a.label, iconSize, textSize, color);
    }

    private void openSlot(String id, int n) {
        App a = find(id);
        if (OWN_SETTINGS.equals(id)) go(SETTINGS);
        else if (CAR_SETTINGS.equals(id)) openBoxSettings();
        else if (SPLIT_APPS.equals(id)) openSplit();
        else if (a != null) launch(a.component);
        else { slot = n; section = "apps"; go(SETTINGS); }
    }

    private void launch(ComponentName c) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(c);
        if (c.getPackageName().equals(mapPackage())) { openFull(i); return; } // The card has the small map already. Home puts it back there.
        String app = c.getPackageName();
        if (!windowsAllowed()) { open(i); return; }
        int task = prefs.getInt("task:" + app, 0);
        java.util.Set<String> halves = windowed();
        if (halves.contains(app) && task > 0) { // It was half of a pair, and Android keeps it a window. Make that as large as our screen, then no window at all.
            if (!open(i)) return;
            Rect all = onScreen(stage);
            moveTask(task, all);
            handler.postDelayed(() -> moveTask(task, all, FULL), 250);
            halves.remove(app);
            prefs.edit().putStringSet("windowed", halves).apply();
            return;
        }
        openNoted(i, app, null);
    }

    /** Apps that are half of a pair. Kept over a restart, because Android keeps their windows too. */
    private java.util.Set<String> windowed() { return new java.util.HashSet<>(prefs.getStringSet("windowed", java.util.Collections.emptySet())); }

    /** Notes the task number before it, so that this app can become a window later. Opens it anyway if the probe is slow. Then gets the number of its task if that is a new one, or 0. */
    private void openNoted(Intent i, String app, IntConsumer then) {
        leave();
        boolean[] done = {false};
        Runnable late = () -> { if (!done[0]) { done[0] = true; if (open(i) && then != null) then.accept(0); } };
        handler.postDelayed(late, 400);
        probe(before -> {
            if (done[0]) return;
            done[0] = true;
            handler.removeCallbacks(late);
            openedApp = app;
            openedAfter = before;
            openedProbe = probes;
            if (!open(i)) openedApp = null;
            else if (then != null) then.accept(before + 1);
        });
    }

    /** Another app is about to open: a map that is on its way would land on top of it. */
    private void leave() {
        handler.removeCallbacks(dockMap);
        placing++;
        leftAt = SystemClock.uptimeMillis();
    }

    private boolean open(Intent i) {
        leave();
        mapDockedAt = 0;
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            return true;
        } catch (RuntimeException e) { // Not installed, or not exported by the vendor.
            leftAt = 0;
            say(Lang.t("เปิดไม่ได้บนเครื่องนี้", "Can't open this on this unit"));
            return false;
        }
    }

    /** Any app can lie in the map card. The first versions saved only "google" or "waze". */
    private String mapPackage() {
        String s = prefs.getString("nav", "google");
        return s.equals("google") ? "com.google.android.apps.maps" : s.equals("waze") ? "com.waze" : s;
    }

    private App mapApp() {
        for (App a : apps) if (a.component.getPackageName().equals(mapPackage())) return a;
        return null;
    }

    private String mapName() {
        App a = mapApp();
        return a != null ? a.label : mapPackage().equals("com.waze") ? "Waze" : mapPackage().startsWith("com.google") ? "Google Maps" : Lang.t("แผนที่", "Map");
    }

    private void openMaps() {
        Intent i = getPackageManager().getLaunchIntentForPackage(mapPackage());
        if (i == null) { say(Lang.t("ไม่เจอในเครื่อง: ", "Not found: ") + mapName()); return; }
        mapFails = mapGone(); // Try again: maps may have been closed since.
        if (!canDock()) { openFull(i); return; }
        go(HOME);
        mapShown = false;
        leftAt = 0;
        dockMapSoon();
    }

    /** Android reopens a map that was a window as that same window, so ask for the whole screen. It listens only when a size comes with it. */
    private void openFull(Intent i) {
        if (!windowsAllowed()) { open(i); return; }
        int task = mapTask();
        Rect all = onScreen(stage);
        openNoted(i, mapPackage(), fresh -> {
            if (task > 0) moveTask(task, all, FULL);
            if (fresh > 0 && fresh != task) moveTask(fresh, all, FULL); // Even a new task gets the old small size back.
        });
    }

    /** 3-install.cmd turns on Android's window support; some units have it built in. */
    private boolean windowsAllowed() { return windowsOn() && prefs.getInt("windowsOffIn", -1) != boot(); }

    private int boot() { return Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, 0); }

    private boolean windowsOn() {
        return Settings.Global.getInt(getContentResolver(), "enable_freeform_support", 0) == 1
                || getPackageManager().hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT);
    }

    private boolean canDock() { return windowsAllowed() && !mapFails && prefs.getBoolean("embed", false); }

    private void stopDocking() {
        mapFails = true;
        handler.post(this::build); // Brings back the button that opens maps in full.
    }

    private boolean startMap(Intent i, Rect at) {
        Bundle b = ActivityOptions.makeCustomAnimation(this, 0, 0).setLaunchBounds(at).toBundle();
        b.putInt("android.activity.windowingMode", FREEFORM);
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), b);
            mapOut = true;
            return true;
        } catch (RuntimeException e) {
            Log.e("CarOps", "map window", e);
            stopDocking();
            return false;
        }
    }

    private static Rect onScreen(View v) {
        int[] p = new int[2];
        v.getLocationOnScreen(p);
        return new Rect(p[0], p[1], p[0] + v.getWidth(), p[1] + v.getHeight());
    }

    private void dockMapSoon() {
        handler.removeCallbacks(dockMap);
        // Once for several causes at the same time. The window keeps its first size, so wait until the unit's own bars
        // have settled; right after start-up they come late.
        long settle = SystemClock.elapsedRealtime() < 90000 ? 6000 : 600;
        // Android shifts a new window that would exactly cover one that is still closing.
        handler.postDelayed(dockMap, Math.max(mapReturns > 0 ? 1200 : 120, resizedAt + settle - SystemClock.uptimeMillis()));
    }

    /** In some themes the shortcuts open where the map lies. */
    private boolean panelOverMap() {
        return mapWell != null && onScreen(mapWell).right > root.getWidth() - px(540);
    }

    private void dockMapNow() {
        if (hunt != null) return;
        if (parkedAt != 0) {
            long wait = parkedAt + Parked.HOLD_MS + 500 - SystemClock.uptimeMillis();
            if (wait > 0) { handler.postDelayed(dockMap, wait); return; }
            parkedAt = 0;
        }
        if (leftAt != 0) { // Another app is opening. Wait for it, and stay away while it is in front.
            long wait = leftAt + 3000 - SystemClock.uptimeMillis();
            if (wait > 0) { handler.postDelayed(dockMap, wait); return; }
            if (!top) return;
            leftAt = 0;
        }
        if (page == SPLIT) { dockSplit(); return; }
        if (!started || asking || quick && panelOverMap() || page != HOME || mapWell == null || mapWell.getWidth() == 0 || !canDock()) return;
        Rect at = onScreen(mapWell);
        if (mapShown && at.equals(mapAt)) return;
        Intent i = getPackageManager().getLaunchIntentForPackage(mapPackage());
        if (i == null) return;
        place(mapPackage(), i, at, null);
        mapAt.set(at);
        mapShown = true;
        long docked = mapDockedAt = SystemClock.uptimeMillis();
        handler.postDelayed(() -> { if (mapShown && !top && mapDockedAt == docked) { mapReturns = hunts = 0; prefs.edit().putBoolean("mapStays", true).apply(); } }, 5000);
    }

    private void dockSplit() {
        if (!started || asking || dragging || mapFails || wells[0] == null || wells[0].getWidth() == 0) return;
        Rect a = onScreen(wells[0]), b = onScreen(wells[1]);
        String one = splitApp(0).component.getPackageName(), two = splitApp(1).component.getPackageName();
        if (mapShown && a.equals(wellsAt[0]) && b.equals(wellsAt[1]) && (one + two).equals(splitShown)) return;
        Intent i = getPackageManager().getLaunchIntentForPackage(one), j = getPackageManager().getLaunchIntentForPackage(two);
        if (i == null || j == null) return;
        wellsAt[0].set(a);
        wellsAt[1].set(b);
        splitShown = one + two;
        mapShown = true;
        mapDockedAt = SystemClock.uptimeMillis();
        java.util.Set<String> halves = windowed();
        if (halves.add(one) | halves.add(two)) prefs.edit().putStringSet("windowed", halves).apply();
        place(two, j, b, () -> {
            if (page != SPLIT || picking >= 0 || dragging || !mapShown) return;
            mapDockedAt = SystemClock.uptimeMillis();
            place(one, i, a, null);
        });
    }

    /** One step at a time: Android does not run a probe that already has another app above it. */
    private void place(String app, Intent i, Rect at, Runnable then) {
        int mine = placing;
        int[] first = new int[1];
        first[0] = probe(before -> {
            if (mine != placing || !startMap(i, at)) return; // The driver went to another page or app meanwhile.
            boolean sure = probes == first[0]; // No other probe in between, so the numbers are about this app.
            probe(after -> {
                lastProbe = before;
                notMaps.add(before);
                notMaps.add(after);
                if (sure) foundTask(app, before, after, at, mine);
                if (then != null && mine == placing) handler.postDelayed(then, 300); // After shrinkMap(), which brings this app to the front.
            });
        });
    }

    private int probe(IntConsumer found) {
        TaskProbe.FOUND.put(++probes, found);
        startActivity(new Intent(this, TaskProbe.class).putExtra("n", probes).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        return probes;
    }

    /** A gap of two means that maps got a new task between the probes. */
    private void foundTask(String app, int before, int after, Rect at, int mine) {
        int task = prefs.getInt("task:" + app, 0);
        if (after - before == 2) {
            prefs.edit().putInt("task:" + app, before + 1).apply();
            shrinkMap(before + 1, at, page, mine); // Android shifts a new window that would exactly cover an older one, even one that Back is just closing.
        } else if (after - before == 1 && task > 0) {
            // It was open already, perhaps in full or in the place of another theme. The first call makes it a window, the second sets its size.
            int on = page;
            shrinkMap(task, at, on, mine);
            handler.postDelayed(() -> shrinkMap(task, at, on, mine), 250);
        }
    }

    /**
     * Something else opened maps, for example the unit itself when the car started, so its task has a number we do not know and it covers us.
     * Android tells nobody that number. But it can only be one of the latest, a wrong one does nothing, and with the right one maps becomes
     * a window, which lets us see the light again: onStart().
     */
    private void huntMap() {
        if (++hunts > 2) { stopDocking(); return; }
        java.util.Set<Integer> known = new java.util.HashSet<>(notMaps);
        known.add(getTaskId());
        known.add(getTaskId() - 1); // Android 11 has a number for the group around a task too, and Home would come up.
        for (java.util.Map.Entry<String, ?> e : prefs.getAll().entrySet())
            if (e.getKey().startsWith("task:") && !e.getKey().equals("task:" + mapPackage()) && e.getValue() instanceof Integer) known.add((Integer) e.getValue());
        java.util.ArrayDeque<Integer> left = new java.util.ArrayDeque<>();
        for (int n = lastProbe - 1; n > 0 && left.size() < 40; n--) if (!known.contains(n)) left.add(n);
        Rect at = new Rect(mapAt);
        int mine = placing;
        hunt = new Runnable() {
            @Override public void run() {
                if (mine != placing) { hunt = null; return; } // The driver opened something.
                if (left.isEmpty()) { hunt = null; stopDocking(); return; }
                notMaps.add(hunted = left.poll());
                moveTask(hunted, at);
                handler.postDelayed(this, 150); // A hit shows after about 50 ms.
            }
        };
        hunt.run();
    }

    /** We can be seen again: the last number was right, unless the driver pressed Home. */
    private void huntEnds() {
        handler.removeCallbacks(hunt);
        int task = hunted;
        handler.postDelayed(() -> {
            hunt = null;
            if (started && !top) notMaps.remove(task);
            if (started && !top) prefs.edit().putInt("task:" + mapPackage(), task).apply();
            dockMapSoon();
        }, 300);
    }

    private int mapTask() { return prefs.getInt("task:" + mapPackage(), 0); }

    private void shrinkMap(int task, Rect at, int on, int mine) {
        if (mine != placing || page != on || on != HOME && on != SPLIT || on == SPLIT && (picking >= 0 || dragging || !at.equals(wellsAt[0]) && !at.equals(wellsAt[1]))) return;
        moveTask(task, at);
    }

    private void moveTask(int task, Rect at) { moveTask(task, at, FREEFORM); }

    private void moveTask(int task, Rect at, int mode) {
        Bundle b = ActivityOptions.makeBasic().setLaunchBounds(at).toBundle();
        b.putInt("android.activity.windowingMode", mode);
        try { getSystemService(ActivityManager.class).moveTaskToFront(task, 0, b); } catch (RuntimeException e) { Log.e("CarOps", "map size", e); }
    }

    /** Other pages use the whole screen, so bring our own window above the map. */
    private void coverMap() {
        placing++;
        if (!mapShown && !mapOut) return;
        mapShown = mapOut = false;
        mapDockedAt = 0;
        comeToFront();
        handler.postDelayed(() -> { if (started && !top && leftAt == 0 && page != HOME && page != SPLIT) comeToFront(); }, 700); // The map came up all the same.
    }

    private void comeToFront() {
        startActivity(new Intent(this, MainActivity.class).putExtra("stay", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private boolean isDefaultHome() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo result = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return result != null && getPackageName().equals(result.activityInfo.packageName);
    }

    private void openBoxSettings() { open(new Intent(Settings.ACTION_SETTINGS)); }

    private Intent appDetails() { return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)); }

    private void askLocation() {
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, ASK_LOCATION);
    }

    private void say(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // ---- Wallpaper photo ----

    private File photoFile() { return new File(getFilesDir(), "wallpaper.jpg"); }

    private void pickPhoto() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_PHOTO);
        } catch (RuntimeException e) { say(Lang.t("เครื่องนี้ไม่มีแอปเลือกรูป", "This unit has no app for choosing photos")); }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code != PICK_PHOTO || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        worker.execute(() -> {
            try {
                Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri), (d, info, s) -> {
                    d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    float k = Math.max(2000f / info.getSize().getWidth(), 1200f / info.getSize().getHeight());
                    if (k < 1) d.setTargetSize(Math.max(1, Math.round(info.getSize().getWidth() * k)), Math.max(1, Math.round(info.getSize().getHeight() * k)));
                });
                try (FileOutputStream out = new FileOutputStream(photoFile())) { b.compress(Bitmap.CompressFormat.JPEG, 92, out); }
                runOnUiThread(() -> { photo = b; set("bg", "photo"); });
            } catch (Exception e) { runOnUiThread(() -> say(Lang.t("เปิดรูปนี้ไม่ได้", "Can't open this photo"))); }
        });
    }

    // ---- Live values ----

    private void showTime() {
        if (clock == null) return;
        Date now = new Date();
        clock.setText(new SimpleDateFormat("HH:mm", Locale.US).format(now));
        String day = new SimpleDateFormat("EEEE", Lang.locale()).format(now), number = new SimpleDateFormat(monthShort ? "d MMM" : "d MMMM", Lang.locale()).format(now);
        boolean known = dateWeather && System.currentTimeMillis() - prefs.getLong("wxTime", 0) < Weather.KEEP_MS;
        String air = known ? prefs.getInt("wxTemp", 0) + "° " + Weather.text(prefs.getInt("wxCode", 3)) : "";
        String line = dateLine && dateShort ? day + " " + number + (known ? ", " + prefs.getInt("wxTemp", 0) + "°" : "") : dateLine ? day + Lang.t("ที่ ", ", ") + number + (known ? "\n" + air : "") : day + "\n" + number + (known ? "\n" + air : "");
        date.setText(dateDust && Dust.known(prefs) ? TextUtils.concat(line, dateLine && !dateShort && known ? "     " : "\n", dust()) : line);
    }

    private void showCar() {
        odoMoved();
        if (gauge == null) return;
        int meter = prefs.getInt("meter", 0);
        String km = Lang.t(" กม.", " km");
        if (car.trip < 0) gauge.setCar(car.average, null, null);
        else if (meter == 1) gauge.setCar(car.average, distance(prefs.getFloat("tripB", 0) / 1000), Lang.t("ทริป B", "Trip B") + km);
        else if (meter == 2) gauge.setCar(car.average, odo() == 0 ? "--" : String.valueOf(odo()), "ODO" + km);
        else gauge.setCar(car.average, distance(car.trip), Lang.t("ทริป A", "Trip A") + km);
    }

    private static String distance(float km) { return String.format(Locale.US, km < 1000 ? "%.1f" : "%.0f", km); }

    /** The car does not send trip B or the odometer, so CarOps keeps both and the driver can correct them. */
    private boolean editMeter() {
        int meter = prefs.getInt("meter", 0);
        if (meter == 1) askNumber(Lang.t("ทริป B (กม.) ใส่ 0 เพื่อเริ่มใหม่", "Trip B (km), 0 to start again"), Math.round(prefs.getFloat("tripB", 0) / 1000),
                n -> { prefs.edit().putFloat("tripB", n * 1000f).apply(); showCar(); });
        else if (meter == 2) askNumber(Lang.t("เลขไมล์ตอนนี้ (กม.)", "Current odometer (km)"), odo(), this::setOdo);
        else say(Lang.t("ทริป A มาจากรถ รีเซ็ตได้ที่หน้าปัดรถ", "Trip A comes from the car. Reset it on the dashboard."));
        return true;
    }

    private void showSpeed() {
        odoMoved();
        feed();
        int v = drive.speed;
        if (splitSpeed != null) {
            splitSpeed.setText((v < 0 ? "--" : String.valueOf(v)) + Lang.t(" กม./ชม.", " km/h"));
            splitSpeed.setTextColor(prefs.getBoolean("alert", true) && v > prefs.getInt("limit", 90) ? 0xFFE5484D : look.ink);
        }
        if (gauge == null) return;
        gauge.setSpeed(v, prefs.getBoolean("alert", true) && v > prefs.getInt("limit", 90));
        backdrop.setSpeed(prefs.getBoolean("glow", true) ? Math.min(1, Math.max(0, v) / (float) GaugeView.MAX) : 0);
        boolean moving = !Float.isNaN(drive.bearing);
        if (compass != null) compass.set(drive.facing, moving);
        arrow.setRotation(moving ? drive.bearing : 0);
        heading.setText(moving ? Lang.t("มุ่งหน้าทิศ", "Heading ") + CompassView.name(drive.bearing) : Lang.t("แตะเพื่อเปิด", "Tap to open"));
        if (drive.where() != null && (needWeather() || needDust())) refreshWeather();
    }

    private void showWeather() {
        if (wxTemp == null) return;
        wxDust.setVisibility(Dust.known(prefs) ? View.VISIBLE : View.GONE);
        if (Dust.known(prefs)) wxDust.setText(dust());
        boolean ok = System.currentTimeMillis() - prefs.getLong("wxTime", 0) < Weather.KEEP_MS;
        int code = prefs.getInt("wxCode", 3);
        wxIcon.setImageDrawable(tinted(ok ? Weather.icon(code) : R.drawable.ic_cloud, look.ink));
        wxTemp.setText(ok ? prefs.getInt("wxTemp", 0) + "°" : "--");
        wxText.setText(ok ? Weather.text(code) : drive.allowed() ? Lang.t("รอข้อมูลอากาศ", "Waiting for weather") : Lang.t("ยังไม่ได้เปิดตำแหน่ง", "Location is off"));
        wxRange.setText(ok ? prefs.getInt("wxMin", 0) + Lang.t("° ถึง ", "° to ") + prefs.getInt("wxMax", 0) + "°" : Lang.t("ต้องมีเน็ตและ GPS", "Needs internet and GPS"));
    }

    /** The dot has the colour of the level, the words stay readable on every background. */
    private CharSequence dust() {
        android.text.SpannableString s = new android.text.SpannableString("● PM2.5 " + Dust.value(prefs));
        s.setSpan(new android.text.style.ForegroundColorSpan(Dust.colour(prefs)), 0, 1, 0);
        return s;
    }

    private void tellDust() {
        if (Dust.known(prefs)) say("PM2.5 " + Dust.value(prefs) + Lang.t(" มคก./ลบ.ม. เฉลี่ย 24 ชม. ", " µg/m³, 24-hour average. ") + Dust.text(prefs) + "\n" + Dust.source(prefs));
    }

    private long lastTry = -60_000;

    private boolean needWeather() { return prefs.getBoolean("wx", true) && !Weather.fresh(prefs, drive.where()); }

    private boolean needDust() { return prefs.getBoolean("pm", true) && !Dust.fresh(prefs, drive.where()); }

    private void refreshWeather() {
        if (fetching || drive.where() == null || !needWeather() && !needDust()
                || SystemClock.elapsedRealtime() - lastTry < 60_000) { showWeather(); return; }
        fetching = true;
        lastTry = SystemClock.elapsedRealtime();
        android.location.Location at = drive.where();
        boolean weather = needWeather(), dust = needDust();
        worker.execute(() -> {
            if (weather) try { Weather.fetch(prefs, at); } catch (Exception e) { android.util.Log.w("CarOps", "weather", e); }
            if (dust) try { Dust.fetch(prefs, at); } catch (Exception e) { android.util.Log.w("CarOps", "dust", e); }
            runOnUiThread(() -> { fetching = false; showWeather(); if (look != null) { showTime(); feed(); } });
        });
    }

    private void changeVolume(int how) {
        if (how != AudioManager.ADJUST_TOGGLE_MUTE && audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
        }
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, how, 0);
        showVolume();
    }

    private void showVolume() {
        if (volume == null) return;
        boolean off = audio.isStreamMute(AudioManager.STREAM_MUSIC);
        int v = audio.getStreamVolume(AudioManager.STREAM_MUSIC), max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        volume.setText(off ? Lang.t("ปิด", "Off") : String.valueOf(v));
        volume.setContentDescription(off ? Lang.t("ปิดเสียงอยู่", "Muted") : Lang.t("ระดับเสียง ", "Volume ") + v + Lang.t(" จาก ", " of ") + max);
        volumeBar.set(off ? 0 : v / (float) max);
        mute.setImageDrawable(tinted(off ? R.drawable.ic_mute : R.drawable.ic_vol, off ? 0xFF07243C : 0xFFFFFFFF));
        mute.setBackground(ripple(off ? 0xFFFFFFFF : 0x29FFFFFF, 32));
        mute.setContentDescription(off ? Lang.t("เปิดเสียง", "Unmute") : Lang.t("ปิดเสียง", "Mute"));
    }

    // ---- Music ----

    private void connectMedia() {
        ComponentName me = new ComponentName(this, MediaAccessService.class);
        try {
            if (!listening) {
                sessions.addOnActiveSessionsChangedListener(sessionListener, me);
                listening = true;
            }
            useSession(sessions.getActiveSessions(me));
        } catch (SecurityException e) { listening = false; setController(null); }
    }

    private void useSession(List<MediaController> list) {
        MediaController best = null;
        if (list != null) for (MediaController c : list) if (fromPlayer(c) && (best == null || playing(c) && !playing(best))) best = c;
        setController(best);
    }

    /** On the Q11 the music, Bluetooth and radio screens play through a separate package. */
    private boolean fromPlayer(MediaController c) {
        String id = musicId(), from = c.getPackageName();
        if (id.equals(AUTO)) return true;
        String app = id.substring(0, id.indexOf('/'));
        return from.equals(app) || app.equals("com.spd.spdmedia") && from.equals("com.spd.media")
                || app.equals("com.spd.bt") && from.equals("com.android.bluetooth")
                || app.equals("com.spd.spdradio") && from.equals("com.spd.radio");
    }

    private void setController(MediaController c) {
        if (media != null) media.unregisterCallback(mediaCallback);
        media = c;
        if (media != null) media.registerCallback(mediaCallback);
        showMedia();
    }

    private static boolean playing(MediaController c) {
        PlaybackState s = c == null ? null : c.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    private void control(int what) {
        if (media == null) { openPlayer(); return; }
        MediaController.TransportControls t = media.getTransportControls();
        if (what < 0) t.skipToPrevious();
        else if (what > 0) t.skipToNext();
        else if (playing(media)) t.pause();
        else t.play();
    }

    private void openPlayer() {
        if (!listening) { askMusic(); return; }
        App chosen = find(musicId());
        if (chosen != null) { launch(chosen.component); return; }
        Intent i = media == null ? null : getPackageManager().getLaunchIntentForPackage(media.getPackageName());
        if (i != null) { open(i); return; }
        for (App a : apps) if (a.line == R.drawable.ic_music) { launch(a.component); return; }
        go(APPS);
    }

    private void showMedia() {
        if (song == null) return;
        MediaMetadata m = media == null ? null : media.getMetadata();
        String name = m == null ? null : m.getString(MediaMetadata.METADATA_KEY_TITLE);
        String by = m == null ? null : m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        App chosen = find(musicId());
        song.setText(!listening ? Lang.t("เปิดปุ่มควบคุมเพลง", "Turn on music control") : !TextUtils.isEmpty(name) ? name : chosen != null ? chosen.label : Lang.t("ยังไม่ได้เล่นเพลง", "Nothing playing"));
        artist.setText(!listening ? Lang.t("แตะเพื่อให้สิทธิ์", "Tap to allow") : TextUtils.isEmpty(by) ? Lang.t("แตะเพื่อเปิดแอปเพลง", "Tap to open music") : by);
        Bitmap b = m == null ? null : m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null && m != null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (art != null) { if (b != null) art.setImageBitmap(b); else if (thumb("album") != null) art.setImageBitmap(thumb("album")); else art.setImageResource(R.drawable.scene_wave_dark); }
        scene.playing = playing(media);
        play.setImageDrawable(tinted(playing(media) ? R.drawable.ic_pause : R.drawable.ic_play, playInk));
        showProgress();
    }

    private void showProgress() {
        if (songBar == null) return;
        MediaMetadata m = media == null ? null : media.getMetadata();
        PlaybackState s = media == null ? null : media.getPlaybackState();
        long total = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (s == null || total <= 0) { songBar.set(0); return; }
        float at = s.getPosition();
        if (playing(media)) at += (SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed();
        songBar.set(at / total);
    }

    // ---- Building blocks ----

    private int px(float v) { return look.px(v); }

    private LinearLayout box(boolean vertical) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        l.setBaselineAligned(false);
        return l;
    }

    /** Sizes in design units; -1 fills, -2 wraps, 0 with a weight shares what is left. */
    private LinearLayout.LayoutParams size(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w > 0 ? px(w) : w, h > 0 ? px(h) : h, weight);
    }

    private void gap(LinearLayout l, int units) { l.addView(new Space(this), new LinearLayout.LayoutParams(px(units), px(units))); }

    private TextView text(String s, float size, int color, boolean strong) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(0, look.u * size);
        t.setTextColor(color);
        t.setTypeface(Look.face(this, strong));
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        return t;
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(radius));
        return g;
    }

    private Drawable ripple(int color, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(look.dark ? 0x40FFFFFF : 0x30000000), color == 0 ? null : round(color, radius), round(0xFFFFFFFF, radius));
    }

    private void press(View v, int color, float radius, View.OnClickListener l) {
        v.setBackground(ripple(color, radius));
        v.setOnClickListener(l);
    }

    private boolean metal() { return prefs.getString("icons", "metal").equals("metal"); }

    /** An app or menu symbol in the chosen set. On the accent colour the line version is used, as the lit part would vanish. */
    private Drawable symbol(int line, int color) {
        return color == look.onAccent || !metal() ? getDrawable(line) : metalIcon(line);
    }

    private Drawable metalIcon(int line) {
        int id = getResources().getIdentifier("metal_" + getResources().getResourceEntryName(line).substring(3) + (look.dark ? "_dark" : "_light"), "drawable", getPackageName());
        return getDrawable(id == 0 ? line : id);
    }

    /** Chooses between the metal and the line symbols by showing both. */
    private View iconChoice() {
        LinearLayout l = box(false);
        String now = prefs.getString("icons", "metal");
        for (String set : new String[]{"metal", "line"}) {
            boolean on = set.equals(now);
            LinearLayout b = box(false);
            b.setGravity(Gravity.CENTER);
            for (int res : new int[]{R.drawable.ic_car, R.drawable.ic_music, R.drawable.ic_settings}) {
                ImageView v = new ImageView(this);
                v.setImageDrawable(set.equals("metal") ? metalIcon(res) : tinted(res, look.ink));
                LinearLayout.LayoutParams lp = size(36, 36, 0);
                lp.setMargins(px(7), 0, px(7), 0);
                b.addView(v, lp);
            }
            GradientDrawable back = round(look.soft, 24);
            if (on) back.setStroke(px(3), look.accent);
            b.setBackground(back);
            b.setSelected(on);
            b.setContentDescription(set.equals("metal") ? Lang.t("ไอคอนโลหะ", "Metal icons") : Lang.t("ไอคอนลายเส้น", "Line icons"));
            b.setOnClickListener(v -> set("icons", set));
            if (l.getChildCount() > 0) gap(l, 12);
            l.addView(b, size(186, 66, 0));
        }
        return l;
    }

    private Drawable tinted(int res, int color) {
        Drawable d = getDrawable(res).mutate();
        d.setTint(color);
        return d;
    }

    private ImageView icon(int res, int color) {
        ImageView v = new ImageView(this);
        v.setImageDrawable(tinted(res, color));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }

    private ImageView round(int res, String label, int size, int iconSize, int bg, int color, View.OnClickListener l) {
        ImageView v = icon(res, color);
        int pad = px((size - iconSize) / 2f);
        v.setPadding(pad, pad, pad, pad);
        v.setContentDescription(label);
        press(v, bg, size / 2f, l);
        return v;
    }

    private TextView pill(String s, int bg, int color, View.OnClickListener l) {
        TextView t = text(s, 21, color, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(28), 0, px(28), 0);
        press(t, bg, bg == look.accent || bg == 0 ? 24 : 34, l);
        return t;
    }

    private View cell(Drawable d, boolean tint, String name, int iconSize, int textSize, int color) {
        LinearLayout l = box(true);
        l.setGravity(Gravity.CENTER);
        l.setPadding(px(4), 0, px(4), 0);
        ImageView v = new ImageView(this);
        if (tint && !(d instanceof BitmapDrawable)) { d = d.mutate(); d.setTint(color); }
        v.setImageDrawable(d);
        l.addView(v, size(iconSize, iconSize, 0));
        TextView t = text(name, textSize, color, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, px(iconSize > 50 ? 10 : 5), 0, 0);
        l.addView(t, size(-1, -2, 0));
        l.setContentDescription(name);
        return l;
    }

    private LinearLayout header(LinearLayout sheet, String title) {
        LinearLayout h = box(false);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.addView(text(title, 34, look.ink, true), size(0, -2, 1));
        TextView close = text(Lang.t("ปิด", "Close"), 22, look.ink, false);
        close.setGravity(Gravity.CENTER);
        backdrop.applyGlass(close, 34, 0);
        close.setOnClickListener(v -> go(HOME));
        h.addView(close, size(120, 68, 0));
        sheet.addView(h, size(-1, 68, 0));
        gap(sheet, 20);
        return h;
    }

    private View scroll(View v) {
        ScrollView s = new ScrollView(this);
        s.setVerticalFadingEdgeEnabled(true);
        s.addView(v, new FrameLayout.LayoutParams(-1, -2));
        scroller = s;
        return s;
    }

    private LinearLayout segmentBox() {
        LinearLayout l = box(false);
        l.setPadding(px(5), px(5), px(5), px(5));
        l.setBackground(round(look.soft, 33));
        return l;
    }

    private void segment(LinearLayout l, String name, boolean on, boolean stretch, View.OnClickListener act) {
        TextView t = text(name, 20, on ? look.onAccent : look.ink, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(stretch ? 4 : 26), 0, px(stretch ? 4 : 26), 0);
        t.setSelected(on);
        press(t, on ? look.accent : 0, 28, act);
        l.addView(t, stretch ? size(0, -1, 1) : size(-2, -1, 0));
    }

    /** options: value, label, value, label... saved under key. */
    private LinearLayout segments(String key, String fallback, boolean stretch, String... options) {
        LinearLayout l = segmentBox();
        String now = prefs.getString(key, fallback);
        for (int i = 0; i < options.length; i += 2) {
            String value = options[i];
            segment(l, options[i + 1], value.equals(now), stretch, v -> set(key, value));
        }
        return l;
    }

    private View toggle(String key) { return toggle(key, true); }

    private View toggle(String key, boolean normal) {
        boolean on = prefs.getBoolean(key, normal);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(px(6), px(6), px(6), px(6));
        press(f, on ? look.accent : look.soft, 30, v -> set(key, !on));
        View knob = new View(this);
        knob.setBackground(round(0xFFFFFFFF, 24));
        f.addView(knob, new FrameLayout.LayoutParams(px(48), px(48), (on ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL));
        if (Build.VERSION.SDK_INT >= 30) f.setStateDescription(on ? Lang.t("เปิด", "On") : Lang.t("ปิด", "Off"));
        return f;
    }

    private View stepper(String value, int width, View.OnClickListener type, IntConsumer by) {
        LinearLayout l = box(false);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.addView(round(R.drawable.ic_minus, Lang.t("ลด", "Decrease"), 58, 28, look.soft, look.ink, v -> by.accept(-1)), size(58, 58, 0));
        gap(l, 8);
        TextView t = text(value, 22, look.ink, true);
        t.setGravity(Gravity.CENTER);
        if (type != null) press(t, 0, 20, type);
        l.addView(t, size(width, 58, 0));
        gap(l, 8);
        l.addView(round(R.drawable.ic_plus, Lang.t("เพิ่ม", "Increase"), 58, 28, look.soft, look.ink, v -> by.accept(1)), size(58, 58, 0));
        return l;
    }

    private View sliderRow(String name, View slider) {
        LinearLayout r = box(false);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(text(name, 20, look.ink, false), size(150, -2, 0));
        slider.setContentDescription(name);
        r.addView(slider, size(0, -1, 1));
        return r;
    }

    private SeekBar slider(int max, int value, IntConsumer moved) {
        SeekBar s = new SeekBar(this);
        GradientDrawable track = round(look.soft, 4), done = round(look.accent, 4);
        LayerDrawable bar = new LayerDrawable(new Drawable[]{track, new ClipDrawable(done, Gravity.START, ClipDrawable.HORIZONTAL)});
        bar.setId(0, android.R.id.background);
        bar.setId(1, android.R.id.progress);
        for (int i = 0; i < 2; i++) { bar.setLayerHeight(i, px(8)); bar.setLayerGravity(i, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL); }
        s.setProgressDrawable(bar);
        GradientDrawable thumb = round(look.accent, 22);
        thumb.setStroke(px(4), 0xFFFFFFFF);
        thumb.setSize(px(44), px(44));
        s.setThumb(thumb);
        s.setThumbOffset(0);
        s.setSplitTrack(false);
        s.setPadding(0, 0, 0, 0);
        s.setBackground(null);
        s.setMax(max);
        s.setProgress(value);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) { if (user) moved.accept(v); }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        return s;
    }

    private View glassSlider() {
        return slider(10, look.glassLevel, v -> {
            look.glassLevel = v;
            prefs.edit().putInt("glass", v).apply();
            backdrop.refresh();
        });
    }

    private boolean canBright() { return Settings.System.canWrite(this); }

    private View brightness() {
        int now = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 200);
        SeekBar s = slider(245, Math.max(0, Math.min(245, now - 10)), v -> { // Never below 10, so the screen cannot go black.
            if (!canBright()) return;
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, v + 10);
        });
        if (!canBright()) s.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP) open(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
            return true;
        });
        return s;
    }

    /** A thin rounded progress line. */
    private final class Bar extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int track, color;
        private float share;

        Bar(int track, int color) { super(MainActivity.this); this.track = track; this.color = color; }

        void set(float v) {
            v = Math.max(0, Math.min(1, v));
            if (v != share) { share = v; invalidate(); }
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float h = getHeight(), r = h / 2;
            p.setColor(track);
            c.drawRoundRect(0, 0, getWidth(), h, r, r, p);
            if (share <= 0) return;
            p.setColor(color);
            c.drawRoundRect(0, 0, Math.max(h, getWidth() * share), h, r, r, p);
        }
    }
}
