package app.focusguard;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/**
 * Event-driven guard for Instagram/YouTube. No background polling when idle: it reacts to accessibility events
 * of the two apps and uses one-shot timers for deadlines and periodic foreground screen-time flushes.
 *
 * Per app, in priority order:
 *   1. free mode  – "give me N minutes": everything in that app is allowed until it ends
 *   2. break      – app is sent to the home screen
 *   3. daily goal – once exceeded the app opens only through GateActivity (typed phrase, max 10 min grants);
 *                   feed rules still apply, periodic breaks do not
 *   4. normal     – feed rules + optional periodic breaks
 */
public final class GuardService extends AccessibilityService {

    private static final int IG = 0, YT = 1;
    private static final int ALLOW = 1, ALLOW_ALL = 2, BLOCK = 0;
    private static final long ACT_GAP_MS = 800;    // min gap between redirects
    private static final long KICK_GAP_MS = 500;
    private static final long GATE_GAP_MS = 1500;
    private static final long FLUSH_MS = 15000;    // persist foreground screen time periodically
    /**
     * A shared link (WhatsApp etc.) opens YouTube/Instagram straight into Shorts/Reels within this window
     * after the app came to the front without having browsed a normal tab first.
     */
    private static final long LINK_WINDOW_MS = 3500;
    /** After spending at least this long on a non-Shorts/Reels tab, tapping the tab is never a shared link. */
    private static final long WARM_NORMAL_MS = 1000;
    /**
     * After the app comes to the front (or a link opens a video) the player may first show the video that was
     * there before and only then the new one. During this time the "first video" is not fixed yet,
     * so that switch is not mistaken for a swipe.
     */
    private static final long SETTLE_MS = 2000;
    private static final int SHELF_IDLE = 0, SHELF_WAIT_MENU = 1;
    private static final long SHELF_MENU_TIMEOUT_MS = 1800;
    private static final long SHELF_AFTER_OK_MS = 3500;
    private static final long SHELF_AFTER_SCROLL_MS = 350;
    private static final int SHELF_MAX_PER_SESSION = 3;

    // live in-process status & non-personal diagnostics (read by MainActivity)
    static volatile boolean running;
    static volatile long connectedAt;
    static volatile long lastEventAt;
    static volatile String lastEventPkg = "-";
    static volatile String lastRootMode = "-";
    static volatile int liveFg = -1;
    static volatile long liveFgSince;
    static volatile String lastYtTab = "-";
    static volatile String lastYtPager = "-";
    static volatile String lastYtShelf = "-";
    static volatile int lastYtPageKey;
    static volatile boolean lastYtLinkOpen, lastYtSawNormal;
    static volatile String lastAction = "-";
    static volatile int errorCount;
    static volatile String lastError = "-";

    static long liveDelta(int a) {
        return running && liveFg == a && liveFgSince > 0
                ? Math.max(0, System.currentTimeMillis() - liveFgSince) : 0;
    }

    static String diagnostics() {
        long now = System.currentTimeMillis();
        String evAge = lastEventAt > 0 ? ((now - lastEventAt) / 1000) + " sn önce" : "hiç";
        String connAge = connectedAt > 0 ? ((now - connectedAt) / 1000) + " sn önce" : "yok";
        String fgName = liveFg == IG ? "ig" : liveFg == YT ? "yt" : "yok";
        return "Servis bağlı: " + (running ? "EVET" : "HAYIR") + " (" + connAge + ")\n"
                + "Aktif takip: " + fgName + " · pencere: " + lastRootMode + "\n"
                + "Son olay: " + lastEventPkg + " (" + evAge + ")\n"
                + "YouTube sekme: " + lastYtTab + " · pager: " + lastYtPager + "\n"
                + "YouTube raf: " + lastYtShelf + "\n"
                + "YouTube key: " + lastYtPageKey
                + " · linkOpen=" + lastYtLinkOpen + " · sawNormal=" + lastYtSawNormal + "\n"
                + "Son işlem: " + lastAction + "\n"
                + "Hata: " + errorCount + (errorCount > 0 ? " (" + lastError + ")" : "");
    }

    // settings
    private final boolean[] master = new boolean[2], brk = new boolean[2], goalOn = new boolean[2];
    private final long[] periodMs = new long[2], breakMs = new long[2], goalMs = new long[2];
    private boolean igReels, igSwipe, ytShorts, ytSwipe, ytHomeShorts, ytInAppShorts;

    // persisted state (wall-clock ms)
    private final long[] freeUntil = new long[2], freeTotal = new long[2], freeNoted = new long[2];
    private final long[] grantUntil = new long[2], grantTotal = new long[2], usage = new long[2];
    private int day;

    // runtime
    private int fg = -1;                 // tracked app currently in the foreground
    private long fgSince, periodSince;
    private final long[] used = new long[2], leftAt = new long[2], breakUntil = new long[2];
    private long nextAt, popupEnd, lastKick, lastGate, lastAct, enteredAt;
    private long settleUntil;
    private boolean linkOpen;   // feed tab reached from an external shared link: one video may be watched
    private boolean tabTapped;  // the user tapped the Reels/Shorts tab: leave it
    private boolean sawNormal;  // user was browsing a normal tab (Home/etc.) before Shorts/Reels became selected
    private boolean inAppTap;   // user clicked content inside YouTube (outside bottom bar)
    private int shelfState, shelfDoneCount;
    private long shelfMenuOpenedAt, shelfNextTryAt, shelfLastClickAt, lastYtScrollAt;
    private boolean shelfSessionFailed;
    private int lastApp = -1, pageBase, scrollBase, pendingEnter = -1;
    private boolean receiver;

    private SharedPreferences prefs, st;
    private Overlay overlay;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = () -> { try { onTick(); } catch (Throwable t) { recordError(t); } };
    private final Runnable recheck = () -> { try { checkLeft(System.currentTimeMillis(), false); } catch (Throwable t) { recordError(t); } };
    private final Runnable flusher = () -> { try { onFlush(); } catch (Throwable t) { recordError(t); } };
    private final Runnable reenter = () -> { try { onReenter(); } catch (Throwable t) { recordError(t); } };
    private final Runnable shelfTimeout = () -> { try { onShelfTimeout(); } catch (Throwable t) { recordError(t); } };
    private final Runnable shelfCheck = () -> { try { onShelfCheck(); } catch (Throwable t) { recordError(t); } };
    private final SharedPreferences.OnSharedPreferenceChangeListener onSettings = (p, k) -> {
        try {
            loadSettings();
            reevaluate();
        } catch (Throwable t) {
            recordError(t);
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener onState = (p, k) -> {
        try {
            if (k == null || !(k.startsWith("free_until") || k.startsWith("grant_"))) return;
            loadState();
            reevaluate();
        } catch (Throwable t) {
            recordError(t);
        }
    };
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try { if (fg >= 0) leave(System.currentTimeMillis()); } catch (Throwable t) { recordError(t); }
        }
    };

    @Override
    protected void onServiceConnected() {
        try {
            running = true;
            connectedAt = System.currentTimeMillis();
            prefs = getSharedPreferences(Store.SETTINGS, MODE_PRIVATE);
            st = getSharedPreferences(Store.STATE, MODE_PRIVATE);
            overlay = new Overlay(this, st);
            overlay.onTap = () -> { try { offerEndFree(); } catch (Throwable t) { recordError(t); } };
            loadSettings();
            rollDay();
            loadState();
            prefs.registerOnSharedPreferenceChangeListener(onSettings);
            st.registerOnSharedPreferenceChangeListener(onState);
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, f, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(screenOff, f);
            receiver = true;
            lastAction = "connected";
        } catch (Throwable t) {
            recordError(t);
        }
    }

    private boolean b(String key) {
        return prefs.getBoolean(key, Store.def(key));
    }

    private void loadSettings() {
        for (int a = 0; a < 2; a++) {
            String p = Store.PFX[a];
            master[a] = b(p);
            brk[a] = b(p + "_break");
            goalOn[a] = b(p + "_goal");
            periodMs[a] = Store.periodMs(prefs, p);
            breakMs[a] = Store.breakMs(prefs, p);
            goalMs[a] = Store.goalMs(prefs, p);
        }
        if (overlay != null) overlay.notifyHidden = prefs.getBoolean("notify_hidden", false);
        igReels = b("ig_reels");
        igSwipe = b("ig_swipe");
        ytShorts = b("yt_shorts");
        ytSwipe = b("yt_swipe");
        ytHomeShorts = b("yt_home_shorts");
        ytInAppShorts = b("yt_inapp_shorts");
    }

    private void loadState() {
        for (int a = 0; a < 2; a++) {
            freeUntil[a] = st.getLong("free_until_" + Store.PFX[a], 0);
            freeTotal[a] = st.getLong("free_total_" + Store.PFX[a], 0);
            grantUntil[a] = st.getLong("grant_" + Store.PFX[a], 0);
            grantTotal[a] = st.getLong("grant_total_" + Store.PFX[a], 0);
        }
    }

    /** New calendar day: today's screen time starts from zero. */
    private void rollDay() {
        int t = Store.roll(st);
        if (t == day) return;
        day = t;
        for (int a = 0; a < 2; a++) usage[a] = st.getLong("use_" + Store.PFX[a], 0);
    }

    private void reevaluate() {
        long now = System.currentTimeMillis();
        if (fg >= 0 && !master[fg]) leave(now);
        else if (fg >= 0) gate(fg, now);
        else idle(now);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null) return;
        try {
            handle(e);
        } catch (Throwable t) {
            recordError(t);
        }
    }

    @Override
    public void onInterrupt() {}

    @Override
    public boolean onUnbind(Intent intent) {
        try { if (fg >= 0) leave(System.currentTimeMillis()); } catch (Throwable ignored) {}
        running = false;
        liveFg = -1;
        cleanup();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        try { if (fg >= 0) leave(System.currentTimeMillis()); } catch (Throwable ignored) {}
        running = false;
        liveFg = -1;
        cleanup();
        super.onDestroy();
    }

    /** Record runtime exceptions for diagnostics without silently disabling the service. */
    private void recordError(Throwable t) {
        errorCount++;
        String msg = t == null ? "null" : t.getClass().getSimpleName()
                + (t.getMessage() != null ? ": " + t.getMessage() : "");
        if (msg.length() > 100) msg = msg.substring(0, 100);
        lastError = msg;
    }

    private void cleanup() {
        try { handler.removeCallbacksAndMessages(null); } catch (Throwable ignored) {}
        try { if (overlay != null) overlay.destroy(); } catch (Throwable ignored) {}
        try { if (receiver) { receiver = false; unregisterReceiver(screenOff); } } catch (Throwable ignored) {}
        try {
            if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(onSettings);
            if (st != null) st.unregisterOnSharedPreferenceChangeListener(onState);
        } catch (Throwable ignored) {}
    }

    private void handle(AccessibilityEvent e) {
        if (prefs == null || st == null || overlay == null) return;
        CharSequence p = e.getPackageName();
        if (p == null) return;
        int a = Rules.IG.contentEquals(p) ? IG : Rules.YT.contentEquals(p) ? YT : -1;
        long now = System.currentTimeMillis();
        lastEventAt = now;
        lastEventPkg = a == IG ? "ig" : a == YT ? "yt" : "diğer";

        if (a < 0) {
            if (fg >= 0 && e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                checkLeft(now, true);
            }
            return;
        }
        if (!master[a]) return;

        boolean feeds = a == IG ? (igReels || igSwipe) : (ytShorts || ytSwipe || ytHomeShorts || ytInAppShorts);
        AccessibilityNodeInfo root = foreground(a, e);
        if (root == null) {
            // Slow HyperOS app-launch animation: retry once shortly if we haven't entered yet.
            if (fg != a && e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                pendingEnter = a;
                handler.removeCallbacks(reenter);
                handler.postDelayed(reenter, 400);
            }
            return;
        }
        pendingEnter = -1;
        handler.removeCallbacks(reenter);

        if (fg != a) {
            if (fg >= 0) leave(now);
            enter(a, now);
        }
        if (a != lastApp) {
            lastApp = a;
            pageBase = 0;
            scrollBase = 0;
        }
        int type = e.getEventType();
        if (feeds && (type == AccessibilityEvent.TYPE_VIEW_CLICKED || type == AccessibilityEvent.TYPE_VIEW_SELECTED)) {
            onClick(a, root, e.getSource(), type == AccessibilityEvent.TYPE_VIEW_CLICKED);
        }
        if (gate(a, now) != ALLOW || !feeds) {
            shelfState = SHELF_IDLE;
            handler.removeCallbacks(shelfTimeout);
            handler.removeCallbacks(shelfCheck);
            return;
        }
        if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            if (onScroll(a, e, now)) return;
            if (a == YT) {
                lastYtScrollAt = now;
                if (ytHomeShorts && shelfState == SHELF_IDLE && !shelfSessionFailed
                        && shelfDoneCount < SHELF_MAX_PER_SESSION) {
                    handler.removeCallbacks(shelfCheck);
                    handler.postDelayed(shelfCheck, SHELF_AFTER_SCROLL_MS + 50);
                }
            }
        }
        if (a == IG) instagram(root, now); else youtube(root, now);
    }

    private void onReenter() {
        int a = pendingEnter;
        pendingEnter = -1;
        if (a < 0 || !master[a] || fg == a) return;
        AccessibilityNodeInfo root = foreground(a, null);
        if (root == null) return;
        long now = System.currentTimeMillis();
        if (fg >= 0) leave(now);
        enter(a, now);
        boolean feeds = a == IG ? (igReels || igSwipe) : (ytShorts || ytSwipe || ytHomeShorts || ytInAppShorts);
        if (gate(a, now) == ALLOW && feeds) {
            if (a == IG) instagram(root, now); else youtube(root, now);
        }
    }

    /**
     * Root window of the tracked app if it is currently visible in the foreground, else null.
     * Falls back to getWindows() so HyperOS system overlays / HyperIsland / IME / FocusGuard's own dial
     * do not hide YouTube/Instagram from the service, while still ignoring small PiP windows.
     */
    private AccessibilityNodeInfo foreground(int a, AccessibilityEvent e) {
        String target = Store.PKG[a];
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null && target.contentEquals(root.getPackageName())) {
                lastRootMode = "active";
                return root;
            }
        } catch (Throwable ignored) {}

        try {
            List<AccessibilityWindowInfo> wins = getWindows();
            if (wins != null && !wins.isEmpty()) {
                DisplayMetrics dm = getResources().getDisplayMetrics();
                long screenArea = Math.max(1L, (long) dm.widthPixels * dm.heightPixels);
                Rect wb = new Rect();
                AccessibilityNodeInfo targetLarge = null;
                boolean otherFullActive = false;

                for (AccessibilityWindowInfo w : wins) {
                    if (w == null || w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    AccessibilityNodeInfo r = w.getRoot();
                    if (r == null || r.getPackageName() == null) continue;
                    w.getBoundsInScreen(wb);
                    long area = (long) Math.max(0, wb.width()) * Math.max(0, wb.height());
                    if (target.contentEquals(r.getPackageName())) {
                        if (w.isActive() || w.isFocused()) {
                            lastRootMode = "win-active";
                            return r;
                        }
                        if (area * 100L >= screenArea * 35L) {
                            targetLarge = r;
                        }
                    } else if ((w.isActive() || w.isFocused()) && area * 100L >= screenArea * 60L) {
                        otherFullActive = true;
                    }
                }
                if (targetLarge != null && !otherFullActive) {
                    lastRootMode = "windows";
                    return targetLarge;
                }
            }
        } catch (Throwable ignored) {}

        if (e != null && target.contentEquals(e.getPackageName())) {
            try {
                AccessibilityNodeInfo n = e.getSource();
                int guard = 0;
                while (n != null && n.getParent() != null && guard++ < 40) n = n.getParent();
                if (n != null && target.contentEquals(n.getPackageName())) {
                    lastRootMode = "source";
                    return n;
                }
            } catch (Throwable ignored) {}
        }

        lastRootMode = "none";
        return null;
    }

    // ---- foreground tracking (screen time) ----

    private void enter(int a, long now) {
        rollDay();
        // Staying away for at least one break length starts a fresh period.
        if (leftAt[a] != 0 && now - leftAt[a] >= breakMs[a]) used[a] = 0;
        fg = a;
        liveFg = a;
        fgSince = periodSince = enteredAt = liveFgSince = now;
        linkOpen = tabTapped = sawNormal = false;
        inAppTap = false;
        shelfState = SHELF_IDLE;
        shelfDoneCount = 0;
        shelfSessionFailed = false;
        lastYtScrollAt = 0;
        shelfNextTryAt = now + 450;
        pageBase = 0;
        scrollBase = 0;
        settleUntil = now + SETTLE_MS;
        lastAction = Store.PFX[a] + ":enter";
        overlay.restore();
        handler.removeCallbacks(shelfTimeout);
        handler.removeCallbacks(shelfCheck);
        if (a == YT && ytHomeShorts) handler.postDelayed(shelfCheck, 550);
        handler.removeCallbacks(flusher);
        handler.postDelayed(flusher, FLUSH_MS);
    }

    private void flushUsage(long now) {
        int a = fg;
        if (a < 0) return;
        rollDay();
        long delta = Math.max(0, now - fgSince);
        if (delta > 0) {
            usage[a] += delta;
            fgSince = now;
            liveFgSince = now;
            st.edit().putLong("use_" + Store.PFX[a], usage[a]).apply();
        }
    }

    private void onFlush() {
        if (fg < 0) return;
        long now = System.currentTimeMillis();
        if (foreground(fg, null) == null) {
            leave(now);
            return;
        }
        flushUsage(now);
        handler.removeCallbacks(flusher);
        handler.postDelayed(flusher, FLUSH_MS);
    }

    private void leave(long now) {
        int a = fg;
        if (a < 0) return;
        flushUsage(now);
        fg = -1;
        liveFg = -1;
        liveFgSince = 0;
        pageBase = 0;
        scrollBase = 0;
        shelfState = SHELF_IDLE;
        inAppTap = false;
        used[a] += Math.max(0, now - periodSince);
        leftAt[a] = now;
        lastAction = Store.PFX[a] + ":leave";
        handler.removeCallbacks(shelfTimeout);
        handler.removeCallbacks(shelfCheck);
        handler.removeCallbacks(recheck);
        handler.removeCallbacks(flusher);
        idle(now);
    }

    /** Another window appeared: did the user leave the tracked app? */
    private void checkLeft(long now, boolean retry) {
        if (fg < 0) return;
        if (foreground(fg, null) == null) {
            leave(now);
        } else if (retry) { // window transition may not be finished yet
            handler.removeCallbacks(recheck);
            handler.postDelayed(recheck, 700);
        }
    }

    // ---- modes ----

    /** Decides what the foreground app may do right now, updates the counter and the next deadline. */
    private int gate(int a, long now) {
        if (now < freeUntil[a]) {
            used[a] = 0;
            periodSince = now;
            overlay.show(Ui.BLUE, freeUntil[a], freeTotal[a]);
            schedule(freeUntil[a], now);
            return ALLOW_ALL;
        }
        if (freeUntil[a] != 0 && freeNoted[a] != freeUntil[a]) { // free mode just ran out: say so, keep the app open
            freeNoted[a] = freeUntil[a];
            if (now - freeUntil[a] < 5000) {
                overlay.info("Serbest mod bitti", Store.NAME[a] + " için normal kurallar geri geldi.");
            }
        }
        long end = breakUntil[a];
        if (now < end) {
            kick(a, now, end);
            return BLOCK;
        }
        long today = usage[a] + Math.max(0, now - fgSince);
        if (goalOn[a] && today >= goalMs[a]) {
            if (now < grantUntil[a]) {
                overlay.show(Ui.RED, grantUntil[a], grantTotal[a]);
                schedule(grantUntil[a], now);
                return ALLOW;
            }
            openGate(a, now);
            return BLOCK;
        }
        long next = goalOn[a] ? now + goalMs[a] - today : 0;
        if (brk[a]) {
            long rem = periodMs[a] - used[a] - (now - periodSince);
            if (rem <= 0) {
                breakUntil[a] = now + breakMs[a];
                used[a] = 0;
                periodSince = now;
                kick(a, now, breakUntil[a]);
                return BLOCK;
            }
            overlay.show(Ui.GREEN, now + rem, periodMs[a]);
            if (next == 0 || now + rem < next) next = now + rem;
        } else {
            overlay.hide();
        }
        schedule(next, now);
        return ALLOW;
    }

    /** Counter tapped during free mode: offer to end it early (unused time goes back to today's budget). */
    private void offerEndFree() {
        final int a = fg;
        if (a < 0 || System.currentTimeMillis() >= freeUntil[a]) return;
        overlay.ask("Serbest mod açık", Store.NAME[a] + " için engeller kalktı.", "Serbest modu kapat", () -> {
            try {
                Store.endFree(st, Store.PFX[a]);
            } catch (Throwable t) {
                recordError(t);
            }
        });
    }

    /** Break: send the app to the home screen; the first time also explain with a popup. */
    private void kick(int a, long now, long end) {
        if (now - lastKick < KICK_GAP_MS) return;
        lastKick = now;
        lastAction = Store.PFX[a] + ":break->home";
        performGlobalAction(GLOBAL_ACTION_HOME);
        if (popupEnd != end) {
            popupEnd = end;
            overlay.popup(Store.NAME[a], end - now);
        } else {
            overlay.pulse();
        }
    }

    /** Daily goal exceeded: the app opens only through the gate screen. */
    private void openGate(int a, long now) {
        if (now - lastGate < GATE_GAP_MS) return;
        lastGate = now;
        lastAction = Store.PFX[a] + ":goal->gate";
        overlay.hide();
        startActivity(new Intent(this, GateActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("a", a));
    }

    /** No tracked app in front: show the running break (if any) until it ends. */
    private void idle(long now) {
        long end = 0, total = 0;
        for (int a = 0; a < 2; a++) {
            long e = master[a] ? breakUntil[a] : 0;
            if (e > now && e > end) {
                end = e;
                total = breakMs[a];
            }
        }
        if (end > 0) {
            overlay.show(Ui.AMBER, end, total);
        } else {
            overlay.hide();
            overlay.dismissPopup();
        }
        schedule(end, now);
    }

    /** Single one-shot timer for the next deadline (0 = none). */
    private void schedule(long at, long now) {
        if (at == nextAt) return;
        nextAt = at;
        handler.removeCallbacks(tick);
        if (at > 0) handler.postDelayed(tick, Math.max(0, at - now) + 30);
    }

    private void onTick() {
        nextAt = 0;
        long now = System.currentTimeMillis();
        if (fg < 0) idle(now);
        else if (foreground(fg, null) == null) leave(now);
        else gate(fg, now);
    }

    // ---- feeds ----

    /** A tap/selection in the app: remember taps on the Reels/Shorts bottom tab and in-app YouTube content clicks. */
    private void onClick(int a, AccessibilityNodeInfo root, AccessibilityNodeInfo src, boolean userClick) {
        if (root == null || src == null) return;
        if (Rules.inBottomBar(root, src)) {
            AccessibilityNodeInfo tab = a == IG
                    ? Rules.tab(root, Rules.IG, Rules.IG_REELS_TAB_ID, Rules.IG_REELS_TAB_LABEL)
                    : Rules.tab(root, Rules.YT, null, Rules.YT_SHORTS_TAB_LABEL);
            if (tab != null && Rules.same(src, tab)) {
                tabTapped = true;
                linkOpen = false;
            }
            return;
        }
        // Only count real user clicks (never TYPE_VIEW_SELECTED) outside our own shelf menu clicks.
        if (userClick && a == YT && shelfState == SHELF_IDLE
                && System.currentTimeMillis() - shelfLastClickAt > 1200) {
            AccessibilityNodeInfo pager = Rules.byId(root, Rules.YT, Rules.YT_SHORTS_PAGER_ID);
            if (pager == null || !Rules.isFullScreen(root, pager)) {
                inAppTap = true;
                linkOpen = false;
            }
        }
    }

    /** Catches vertical pager swipes directly from RecyclerView/ViewPager scroll events. */
    private boolean onScroll(int a, AccessibilityEvent e, long now) {
        boolean guard = a == IG ? (igSwipe || (linkOpen && igReels)) : (ytSwipe || (linkOpen && ytShorts));
        if (!guard) {
            scrollBase = 0;
            return false;
        }
        int from = e.getFromIndex();
        if (from < 0) return false;
        String pkg = Store.PKG[a];
        String[] ids = a == IG ? Rules.IG_REEL_PAGER_ID : Rules.YT_SHORTS_PAGER_ID;
        if (!Rules.isPager(e.getSource(), pkg, ids)) return false;
        int idx = from + 1;
        if (scrollBase == 0 || now < settleUntil) {
            scrollBase = idx;
            return false;
        }
        if (idx != scrollBase && ready(now)) {
            pageBase = 0;
            scrollBase = 0;
            lastAction = Store.PFX[a] + ":scroll->back";
            performGlobalAction(GLOBAL_ACTION_BACK);
            return true;
        }
        return false;
    }

    /**
     * True if the Reels/Shorts tab is selected and must be left.
     * - If the user was already browsing a normal tab (sawNormal) or tapped the tab (tabTapped), always block.
     * - Only if the app arrived directly on the Reels/Shorts tab within LINK_WINDOW_MS (shared link from
     *   WhatsApp etc.), let that one video play (linkOpen = true); swiping on is still blocked.
     */
    private boolean onFeedTab(int state, long now) {
        if (state == Rules.VISIBLE) {
            linkOpen = tabTapped = false;
            if (now - enteredAt >= WARM_NORMAL_MS) sawNormal = true;
            return false;
        }
        if (state != Rules.SELECTED) return false;
        if (tabTapped || sawNormal) return true;
        if (!linkOpen && now - enteredAt < LINK_WINDOW_MS) {
            linkOpen = true;
            pageBase = 0;
            scrollBase = 0;
            settleUntil = now + SETTLE_MS;
        }
        return !linkOpen;
    }

    private void instagram(AccessibilityNodeInfo root, long now) {
        int tab = Rules.tabState(root, Rules.IG, Rules.IG_REELS_TAB_ID, Rules.IG_REELS_TAB_LABEL);
        if (onFeedTab(tab, now)) {
            pageBase = 0;
            scrollBase = 0;
            if (igReels && ready(now)) {
                AccessibilityNodeInfo home = Rules.byId(root, Rules.IG, Rules.IG_HOME_TAB_ID);
                if (home == null) home = Rules.byLabel(root, Rules.IG_HOME_TAB_LABEL, true);
                lastAction = "ig:tab->home";
                if (home == null || !Rules.click(home)) performGlobalAction(GLOBAL_ACTION_BACK);
            }
            return;
        }
        // A reel opened from a link may be watched, but never turns into a feed while Reels blocking is on.
        if (igSwipe || (linkOpen && igReels)) guardPager(IG, root, Rules.IG, Rules.IG_REEL_PAGER_ID, now);
        else { pageBase = 0; scrollBase = 0; }
    }

    private void youtube(AccessibilityNodeInfo root, long now) {
        if (shelfState == SHELF_WAIT_MENU) {
            if (handleShelfMenu(root, now)) return;
            if (now - shelfMenuOpenedAt < SHELF_MENU_TIMEOUT_MS) return;
            onShelfTimeout();
            return;
        }
        int tab = Rules.tabState(root, Rules.YT, null, Rules.YT_SHORTS_TAB_LABEL);
        lastYtTab = tab == Rules.SELECTED ? "SELECTED" : tab == Rules.VISIBLE ? "VISIBLE" : "ABSENT";
        boolean blockTab = onFeedTab(tab, now);
        lastYtLinkOpen = linkOpen;
        lastYtSawNormal = sawNormal;
        if (blockTab) {
            pageBase = 0;
            scrollBase = 0;
            if (ytShorts && ready(now)) {
                AccessibilityNodeInfo home = Rules.byLabel(root, Rules.YT_HOME_TAB_LABEL, true);
                lastAction = "yt:tab->home";
                if (home == null || !Rules.click(home)) performGlobalAction(GLOBAL_ACTION_BACK);
            }
            return;
        }

        int homeTab = (tab == Rules.VISIBLE)
                ? Rules.tabState(root, Rules.YT, null, Rules.YT_HOME_TAB_LABEL)
                : Rules.ABSENT;
        String matched = Rules.matchedId(root, Rules.YT, Rules.YT_SHORTS_PAGER_ID);
        AccessibilityNodeInfo pager = matched == null ? null : Rules.byId(root, Rules.YT, new String[]{matched});
        boolean inPlayer = pager != null && homeTab != Rules.SELECTED && Rules.isFullScreen(root, pager);
        if (inPlayer) {
            lastYtPager = matched;
            boolean fromInside = sawNormal || inAppTap || tabTapped
                    || (!linkOpen && now - enteredAt >= LINK_WINDOW_MS);
            if (!fromInside && !linkOpen) {
                linkOpen = true;
                lastYtLinkOpen = true;
                pageBase = 0;
                scrollBase = 0;
                settleUntil = now + SETTLE_MS;
            }
            if (ytInAppShorts && fromInside && tab != Rules.SELECTED) {
                pageBase = 0;
                scrollBase = 0;
                if (ready(now)) {
                    lastAction = "yt:inapp->back";
                    performGlobalAction(GLOBAL_ACTION_BACK);
                }
                return;
            }
            if (ytSwipe || (linkOpen && ytShorts)) {
                guardPagerNode(YT, pager, Rules.YT, now);
            } else {
                pageBase = 0;
                scrollBase = 0;
            }
            return;
        }

        pageBase = 0;
        scrollBase = 0;
        lastYtPager = (ytSwipe || (linkOpen && ytShorts)) ? (matched != null ? matched : "yok") : "off";
        if (!ytHomeShorts) {
            lastYtShelf = "kapalı";
            return;
        }
        if (homeTab == Rules.SELECTED) maybeHideShortsShelf(root, now);
    }

    private void onShelfCheck() {
        if (fg != YT || !master[YT] || !ytHomeShorts) return;
        long now = System.currentTimeMillis();
        AccessibilityNodeInfo root = foreground(YT, null);
        if (root == null) return;
        if (gate(YT, now) != ALLOW) return;
        youtube(root, now);
    }

    private void maybeHideShortsShelf(AccessibilityNodeInfo root, long now) {
        if (shelfSessionFailed || shelfDoneCount >= SHELF_MAX_PER_SESSION) return;
        if (now < shelfNextTryAt || now - lastYtScrollAt < SHELF_AFTER_SCROLL_MS) return;
        String[] stArr = new String[1];
        Rules.ShelfAction action = Rules.findShortsShelfAction(root, stArr);
        if (action == null) {
            if (shelfDoneCount == 0 && stArr[0] != null) lastYtShelf = stArr[0];
            return;
        }
        if (!ready(now)) return;
        if (!Rules.click(action.node)) return;
        shelfLastClickAt = now;
        if (action.directHide) {
            shelfDoneCount++;
            shelfNextTryAt = now + SHELF_AFTER_OK_MS;
            lastYtShelf = "gizlendi (#" + shelfDoneCount + ")";
            lastAction = "yt:shelf->hide";
        } else {
            shelfState = SHELF_WAIT_MENU;
            shelfMenuOpenedAt = now;
            lastYtShelf = "menü açıldı (" + stArr[0] + ")";
            lastAction = "yt:shelf->menu";
            handler.removeCallbacks(shelfTimeout);
            handler.postDelayed(shelfTimeout, SHELF_MENU_TIMEOUT_MS);
        }
    }

    private boolean handleShelfMenu(AccessibilityNodeInfo root, long now) {
        AccessibilityNodeInfo item = Rules.findFewerShortsItem(ytWindows(root));
        if (item == null || !Rules.click(item)) return false;
        handler.removeCallbacks(shelfTimeout);
        shelfState = SHELF_IDLE;
        shelfLastClickAt = now;
        shelfDoneCount++;
        shelfNextTryAt = now + SHELF_AFTER_OK_MS;
        lastYtShelf = "gizlendi (#" + shelfDoneCount + ")";
        lastAction = "yt:shelf->fewer";
        return true;
    }

    private void onShelfTimeout() {
        if (shelfState != SHELF_WAIT_MENU) return;
        shelfState = SHELF_IDLE;
        shelfSessionFailed = true;
        lastYtShelf = "menüde bulunamadı";
        lastAction = "yt:shelf->timeout";
        if (fg != YT) return;
        // Close a lingering bottom-sheet menu if it still appears open.
        List<AccessibilityNodeInfo> wins = ytWindows(null);
        boolean menuOpen = wins.size() > 1;
        if (!menuOpen && !wins.isEmpty()) {
            menuOpen = Rules.tabState(wins.get(0), Rules.YT, null, Rules.YT_SHORTS_TAB_LABEL) == Rules.ABSENT;
        }
        if (menuOpen) {
            lastAct = System.currentTimeMillis();
            performGlobalAction(GLOBAL_ACTION_BACK);
        }
    }

    /** Collects deduplicated YouTube application window roots (so bottom-sheet dialogs are searched too). */
    private List<AccessibilityNodeInfo> ytWindows(AccessibilityNodeInfo primary) {
        java.util.ArrayList<AccessibilityNodeInfo> out = new java.util.ArrayList<>();
        if (primary != null && Rules.YT.contentEquals(primary.getPackageName())) out.add(primary);
        try {
            AccessibilityNodeInfo active = getRootInActiveWindow();
            if (active != null && Rules.YT.contentEquals(active.getPackageName()) && !out.contains(active)) {
                out.add(active);
            }
        } catch (Throwable ignored) {}
        try {
            List<AccessibilityWindowInfo> wins = getWindows();
            if (wins != null) {
                for (AccessibilityWindowInfo w : wins) {
                    if (w == null || w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    AccessibilityNodeInfo r = w.getRoot();
                    if (r != null && Rules.YT.contentEquals(r.getPackageName()) && !out.contains(r)) {
                        out.add(r);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private boolean ready(long now) {
        if (now - lastAct < ACT_GAP_MS) return false;
        lastAct = now;
        return true;
    }

    /** First item may be watched; moving to another item closes the viewer. */
    private void guardPager(int a, AccessibilityNodeInfo root, String pkg, String[] ids, long now) {
        String matched = Rules.matchedId(root, pkg, ids);
        AccessibilityNodeInfo pager = matched == null ? null : Rules.byId(root, pkg, new String[]{matched});
        if (a == YT) lastYtPager = matched != null ? matched : "yok";
        if (pager == null) {
            pageBase = 0;
            scrollBase = 0;
            return;
        }
        guardPagerNode(a, pager, pkg, now);
    }

    private void guardPagerNode(int a, AccessibilityNodeInfo pager, String pkg, long now) {
        int key = Rules.pageKey(pager, pkg);
        if (a == YT) lastYtPageKey = key;
        if (key == 0) return;
        if (pageBase == 0 || now < settleUntil) {
            pageBase = key;
            return;
        }
        if (key != pageBase && ready(now)) {
            pageBase = 0;
            scrollBase = 0;
            lastAction = Store.PFX[a] + ":swipe->back";
            performGlobalAction(GLOBAL_ACTION_BACK);
        }
    }
}
