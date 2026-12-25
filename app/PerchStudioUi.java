package local.c2.perch;

import android.app.AppOpsManager;
import android.app.WallpaperManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.SurfaceTexture;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Perch 3.12.0 Companion Studio UI — faithfully built from the dreamy lavender-plum
 * glassmorphic concept with REAL painterly backdrops (assets/ui/*.jpg), crisp solid
 * Android VectorDrawables (res/drawable/ic_*.xml), studio portrait thumbnails, and
 * charming hero poses (Wink + Waist, Double Peace, Hands on Waist — NEVER Walk on Home!).
 */
final class PerchStudioUi {
    private static final int C_ACCENT      = 0xFF7D59FF;
    private static final int C_ACCENT_DARK = 0xFF5331C6;
    private static final int C_PINK_SOFT   = 0xFFF7E4FF;
    private static final int C_PINK_GLOW   = 0xFFEA9AF3;
    private static final int C_LAV_SOFT    = 0xFFEDE4FF;
    private static final int C_LAV_GLOW    = 0xFFB08EFF;
    private static final int C_SHEET_BG    = 0xF0ECE5FC;
    private static final int C_INK_DARK    = 0xFF281B45;
    private static final int C_MUTED_DARK  = 0xFF67568C;
    private static final int C_INK_LIGHT   = 0xFFFDF9FF;
    private static final int C_MUTED_LIGHT = 0xFFD7C8F5;
    private static final int C_OK          = 0xFF22C55E;
    private static final int C_OK_BG       = 0x2E22C55E;
    private static final int C_WARN        = 0xFFF59E0B;
    private static final int C_WARN_BG     = 0x2EF59E0B;

    private static final int TAB_HOME = 0, TAB_STUDIO = 1, TAB_PERCH = 2, TAB_MORE = 3;
    private static final int STAB_POSES = 0, STAB_DANCES = 1, STAB_TRIGGERS = 2;

    // Charming signature hero poses cycled on Home (NEVER Walk or awkward idle!)
    private static final String[] HERO_POSES = { "Wink + Waist", "Double Peace", "Hands on Waist" };
    private static final String[] POSES_LIST = {
        "Wink + Waist", "Double Peace", "Hands on Waist", "Peace", "Standing", "A-Shape", "T-Shape", "Think"
    };
    private static final String[] DANCES_LIST = {
        "Walk", "Rumba", "Hip-Hop", "Wave", "Clap", "Relax", "Happy", "Typing"
    };
    private static final String[] TRY_POSES = { "Face", "Wave", "Nap", "Stretch", "Break", "Surprise" };
    private static final String[] TRY_IDS   = { "idle", "wave", "nap", "stand", "rest", "wow" };
    private static final int[]    TRY_ICONS = {
        R.drawable.ic_smile, R.drawable.ic_wave, R.drawable.ic_nap,
        R.drawable.ic_person, R.drawable.ic_coffee, R.drawable.ic_sparkle
    };
    private static final String[] MORE_POSES = { "Call", "Alarm", "Peek", "Side-eye", "Angry" };
    private static final String[] MORE_IDS   = { "Ring", "Alarm", "Peek", "sideeye", "angry" };
    private static final int[]    MORE_ICONS = {
        R.drawable.ic_call, R.drawable.ic_alarm, R.drawable.ic_sparkle,
        R.drawable.ic_smile, R.drawable.ic_close
    };
    private static final String[] HOME_GREETS = {
        "Hey %s!\nLet's have fun today!",
        "Look how cute I am,\n%s! Tap to switch pose!",
        "Drag me to spin,\nor open Studio below!",
        "Offline, cozy &\nalways right here!"
    };
    private static final String[] PERCH_GREETS = {
        "Kya plan hai, %s?",
        "Kaise chalana hai mujhe, %s?",
        "All cozy & 100% offline, %s."
    };

    private final Main act;
    private final SharedPreferences p;

    private FrameLayout root;
    private ImageView globalBgView;
    private FrameLayout[] screens = new FrameLayout[4];
    private View[] navPills = new View[4];
    private ImageView[] navIcons = new ImageView[4];
    private TextView[] navLabels = new TextView[4];
    private int curTab = TAB_HOME;
    private int curStudioTab = STAB_POSES;
    private int heroPoseIdx = 0;
    private boolean studioFullBody = true;

    // Single shared live 3D TextureView (zero EGL teardown between Home <-> Studio!)
    private FrameLayout glSlot;
    private TextureView glView;
    private GlHost glHost;
    private PerchGlScene glScene;
    private boolean glActive = false;
    private GestureDetector glGestures;
    private float lastDragX = 0f;
    private boolean isDraggingGl = false;

    private String previewPoseLabel = "Wink + Waist";
    private Bitmap bgHomeBmp, bgStudioBmp, bgPerchBmp, thumbRoomBmp, thumbDefBmp, thumbAvaBmp;

    private View homeStatusDot, perchStatusDot;
    private TextView homeStatusTxt, perchStatusTxt, homeBubbleTxt, homeNameTxt;
    private TextView perchGreetTxt, perchTitleTxt, locStatusTxt;
    private ImageView perchAvatarIv;
    private TextView wallBadgeTxt, notifBadgeTxt, typingBadgeTxt, usageBadgeTxt, overlayBadgeTxt;
    private ScrollView moreScroll;
    private View homeWallBanner, moreWallBanner;
    private final List<TextView> appEntrancePills = new ArrayList<>();
    private final List<TextView> lockEntrancePills = new ArrayList<>();
    private final List<TextView> unlockPosePills = new ArrayList<>();
    private TextView studioCharPillD, studioCharPillA, studioZoomBtn;
    private FrameLayout studioThumbDef, studioThumbA;
    private LinearLayout studioCardArea;
    private TextView[] studioSubTabs = new TextView[3];
    private final List<TileRef> studioTiles = new ArrayList<>();
    private final List<TextView> borderPills = new ArrayList<>();
    private final List<TextView> langPills = new ArrayList<>();
    private final List<TextView> sidePills = new ArrayList<>();
    private final List<View> charCards = new ArrayList<>();
    private Button applyPoseBtn;
    private int greetIdx = 0;

    // Shared entrance FX (PerchEntranceFx): T-Shape spin fly-in + 3D-layered petal/blossom wind vortex
    private PerchEntranceFx.VortexView sakuraBack, sakuraFront;
    private boolean entranceArmed = true;
    private boolean entranceRunning = false;
    private long entranceStartMs = 0L;
    private boolean entranceSwitchedPose = false;
    private int entranceKind = 0;
    private int lastEntranceKind = -1;
    private int entranceAvailH = 0;
    private final java.util.Random entranceRng = new java.util.Random();

    private static final class TileRef {
        final String label;
        final LinearLayout box;
        final ImageView icon;
        final TextView tv;
        TileRef(String label, LinearLayout box, ImageView icon, TextView tv) {
            this.label = label; this.box = box; this.icon = icon; this.tv = tv;
        }
    }

    PerchStudioUi(Main act, SharedPreferences prefs) {
        this.act = act;
        this.p = prefs;
        String saved = p.getString("homePose", "Wink + Waist");
        // Keep Studio initially on a charming pose (never Walk on entry!)
        this.previewPoseLabel = isCharmingPose(saved) ? saved : "Wink + Waist";
    }

    private static boolean isCharmingPose(String s) {
        return "Double Peace".equals(s) || "Wink + Waist".equals(s) || "Hands on Waist".equals(s)
            || "Peace".equals(s) || "Standing".equals(s) || "Wave".equals(s) || "Happy".equals(s);
    }

    private int dp(float n) { return Math.round(n * act.getResources().getDisplayMetrics().density); }

    private String displayName() {
        String n = p.getString("lockName", "Friend");
        return (n == null || n.trim().isEmpty()) ? "Friend" : n.trim();
    }

    private Bitmap loadAssetBmp(String path) {
        try {
            InputStream is = act.getAssets().open(path);
            try { return BitmapFactory.decodeStream(is); } finally { is.close(); }
        } catch (IOException e) { return null; }
    }

    private GradientDrawable roundBg(int color, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0 && strokeColor != 0) d.setStroke(Math.max(1, dp(strokeDp)), strokeColor);
        return d;
    }

    private GradientDrawable gradBg(int c0, int c1, int c2, float radiusDp, GradientDrawable.Orientation ori, int strokeCol, float strokeDp) {
        GradientDrawable d = new GradientDrawable(ori, c1 == 0 ? new int[] { c0, c2 } : new int[] { c0, c1, c2 });
        if (radiusDp > 0) d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0 && strokeCol != 0) d.setStroke(Math.max(1, dp(strokeDp)), strokeCol);
        return d;
    }

    private TextView txt(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(act);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return tv;
    }

    private ImageView vecIcon(int resId, int tint) {
        ImageView iv = new ImageView(act);
        Drawable d = act.getDrawable(resId);
        if (d != null) { d = d.mutate(); d.setTint(tint); iv.setImageDrawable(d); }
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return iv;
    }

    View build() {
        PerchAssetCache.preloadAsync(act);
        bgHomeBmp = loadAssetBmp("ui/bg_home.jpg");
        bgStudioBmp = loadAssetBmp("ui/bg_studio.jpg");
        bgPerchBmp = loadAssetBmp("ui/bg_perch.jpg");
        thumbRoomBmp = loadAssetBmp("ui/thumb_room.jpg");
        thumbDefBmp = loadAssetBmp("ui/thumb_def.jpg");
        thumbAvaBmp = loadAssetBmp("ui/thumb_ava.jpg");

        root = new FrameLayout(act);
        root.setBackgroundColor(0xFF1C1234);

        // Full-bleed painterly backdrop swapped smoothly per tab!
        globalBgView = new ImageView(act);
        globalBgView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (bgHomeBmp != null) globalBgView.setImageBitmap(bgHomeBmp);
        root.addView(globalBgView, new FrameLayout.LayoutParams(-1, -1));

        // Shared persistent live 3D TextureView stage (Home & Studio!) with 3D-layered petal wind vortex!
        sakuraBack = new PerchEntranceFx.VortexView(act, false);
        root.addView(sakuraBack, new FrameLayout.LayoutParams(-1, -1));

        initSharedGlStage();
        root.addView(glSlot, new FrameLayout.LayoutParams(-1, dp(360)));

        // Screen body above bottom nav
        int navH = dp(62);
        FrameLayout bodyLayer = new FrameLayout(act);
        screens[TAB_HOME] = buildHomeScreen();
        screens[TAB_STUDIO] = buildStudioScreen();
        screens[TAB_PERCH] = buildPerchScreen();
        screens[TAB_MORE] = buildMoreScreen();
        for (int i = 0; i < 4; i++) bodyLayer.addView(screens[i], new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(-1, -1);
        bLp.bottomMargin = navH;
        root.addView(bodyLayer, bLp);

        // Foreground sakura petals & wind ribbons swirl across her body (100% touch-transparent!)
        sakuraFront = new PerchEntranceFx.VortexView(act, true);
        root.addView(sakuraFront, new FrameLayout.LayoutParams(-1, -1));

        // Glossy floating bottom navigation bar
        root.addView(buildBottomNav(navH), new FrameLayout.LayoutParams(-1, navH, Gravity.BOTTOM));

        switchTab(TAB_HOME);
        root.post(() -> {
            positionGlSlotForTab(curTab);
            if (entranceArmed && curTab == TAB_HOME) {
                entranceArmed = false;
                startHeroEntrance();
            }
        });
        refresh();
        return root;
    }

    // ---------- Shared Live 3D TextureView ----------
    private void initSharedGlStage() {
        glSlot = new FrameLayout(act);
        glView = new TextureView(act);
        glView.setOpaque(false);
        glSlot.addView(glView, new FrameLayout.LayoutParams(-1, -1));

        glScene = new PerchGlScene(act);
        glScene.setDrawBackdrop(false);
        glScene.setCharacter(Main.activeCharacterId(act));
        glScene.setPose(poseIdForLabel(HERO_POSES[0]));
        glScene.setEnvironment(0xFFEDE2F7, 0xFFE3D4F8, 0xFFD9C7F5, true, false, false, 0f);
        glScene.setLipSyncEnabled(p.getBoolean("lipSync", true));
        glScene.setEnergy(Main.energyMult(p.getString("animEnergy", "Lively")));

        glHost = new GlHost("PerchStudioGL", Process.THREAD_PRIORITY_DEFAULT, true, new GlHost.Callbacks() {
            @Override public void onGlCreated(int width, int height) { if (glScene != null) glScene.onSurfaceCreated(width, height); }
            @Override public void onGlResized(int width, int height) { if (glScene != null) glScene.onSurfaceChanged(width, height); }
            @Override public void onGlFrame(float dtSec, float timeSec) {
                if (glScene != null) {
                    glScene.setCharacter(Main.activeCharacterId(act));
                    glScene.onFrame(dtSec, timeSec);
                }
            }
            @Override public void onGlDestroyed() { if (glScene != null) glScene.onDestroy(); }
        });
        glHost.setMinFrameIntervalNs(p.getBoolean("idle30fps", true) ? 16_000_000L : 0L);

        glView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
                if (glHost == null) return;
                glHost.setSurfaceTexture(st, w, h);
                if (glActive) glHost.resume();
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { if (glHost != null) glHost.setSurfaceTexture(st, w, h); }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { if (glHost != null) glHost.surfaceDestroyed(); return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });

        glGestures = new GestureDetector(act, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (curTab == TAB_HOME) {
                    heroPoseIdx = (heroPoseIdx + 1) % HERO_POSES.length;
                    greetIdx = (greetIdx + 1) % HOME_GREETS.length;
                    if (glScene != null) {
                        glScene.setPose(poseIdForLabel(HERO_POSES[heroPoseIdx]));
                        glScene.triggerTapReaction();
                    }
                    if (homeBubbleTxt != null) homeBubbleTxt.setText(String.format(HOME_GREETS[greetIdx], displayName()));
                } else if (glScene != null) {
                    glScene.triggerTapReaction();
                    glScene.triggerBlink();
                }
                return true;
            }
            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (glScene != null && Math.abs(vx) > 220f) glScene.fling(-vx * 0.0045f, 0f);
                return true;
            }
        });

        glSlot.setOnTouchListener((v, ev) -> {
            glGestures.onTouchEvent(ev);
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: lastDragX = ev.getX(); isDraggingGl = false; return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = ev.getX() - lastDragX;
                    if (Math.abs(dx) > 4f) isDraggingGl = true;
                    if (isDraggingGl && glScene != null) { glScene.addDragDelta(dx * 0.011f, 0f); lastDragX = ev.getX(); }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: isDraggingGl = false; return true;
            }
            return false;
        });
    }

    private void positionGlSlotForTab(int tab) {
        if (glSlot == null || glScene == null) return;
        int sw = act.getResources().getDisplayMetrics().widthPixels;
        int sh = act.getResources().getDisplayMetrics().heightPixels;
        int availH = root.getHeight() > dp(300) ? root.getHeight() - dp(62) : Math.max(dp(440), sh - dp(100) - dp(62));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) glSlot.getLayoutParams();
        if (tab == TAB_HOME) {
            // Full-body hero portrait (head to shoes, ZERO cropped legs!) filling the stage cleanly
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = Math.max(dp(260), availH - dp(204));
            lp.topMargin = dp(38);
            lp.leftMargin = 0; lp.rightMargin = 0;
            glScene.setTransform(0.42f, 0.96f, 0.90f, 0f, 1f);
            glScene.setRotation(0.08f, 0f);
            glScene.setPose(poseIdForLabel(HERO_POSES[heroPoseIdx]));
            glSlot.setVisibility(View.VISIBLE);
            glActive = true;
            if (glHost != null) glHost.resume();
        } else if (tab == TAB_STUDIO) {
            int top = dp(48 + 42);
            int sheetH = dp(300);
            int stageH = Math.max(dp(200), Math.min(dp(300), availH - top - sheetH));
            lp.width = Math.max(dp(180), sw - dp(136));
            lp.height = stageH;
            lp.topMargin = top;
            lp.leftMargin = dp(64); lp.rightMargin = dp(72);
            if (studioFullBody) glScene.setTransform(0.50f, 0.91f, 0.85f, 0f, 1f);
            else glScene.setTransform(0.50f, 1.48f, 1.48f, 0f, 1f);
            glScene.setRotation(0f, 0f);
            glScene.setPose(poseIdForLabel(previewPoseLabel));
            glSlot.setVisibility(View.VISIBLE);
            glActive = true;
            if (glHost != null) glHost.resume();
        } else {
            glSlot.setVisibility(View.GONE);
            glActive = false;
            if (glHost != null) glHost.pause();
        }
        glSlot.setLayoutParams(lp);
    }

    private static String poseIdForLabel(String label) {
        if ("Auto".equals(label)) return "wink_waist";
        String id = Main.poseId(label);
        return id.isEmpty() ? "wink_waist" : id;
    }

    // ---------- Screen 0: HOME ----------
    private FrameLayout buildHomeScreen() {
        FrameLayout wrap = new FrameLayout(act);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(10), dp(16), dp(12));
        wrap.addView(col, new FrameLayout.LayoutParams(-1, -1));

        // Header bar
        LinearLayout hdr = new LinearLayout(act);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tb = new LinearLayout(act);
        tb.setOrientation(LinearLayout.VERTICAL);
        homeNameTxt = txt(displayName().toUpperCase(), 20, C_INK_LIGHT, true);
        homeNameTxt.setLetterSpacing(0.08f);
        homeNameTxt.setOnClickListener(v -> startHeroEntrance());
        tb.addView(homeNameTxt);
        tb.addView(txt("Your 3D Companion", 11f, C_MUTED_LIGHT, false));
        hdr.addView(tb, new LinearLayout.LayoutParams(0, -2, 1f));
        hdr.addView(glassCircleBtn(R.drawable.ic_gear, 0x663B2A63, 0xFFFFFFFF, v -> switchTab(TAB_MORE)),
            new LinearLayout.LayoutParams(dp(38), dp(38)));
        col.addView(hdr, new LinearLayout.LayoutParams(-1, dp(46)));

        // Open Hero Stage (touches fall straight through to live 3D glSlot!)
        FrameLayout hero = new FrameLayout(act);
        homeBubbleTxt = txt(String.format(HOME_GREETS[0], displayName()), 12f, C_INK_DARK, true);
        homeBubbleTxt.setBackground(roundBg(0xF6F8F2FF, 16, 0xFFC5A8FF, 1.5f));
        homeBubbleTxt.setPadding(dp(13), dp(9), dp(13), dp(9));
        homeBubbleTxt.setMaxWidth(dp(156));
        homeBubbleTxt.setElevation(dp(6));
        homeBubbleTxt.setLineSpacing(dp(2), 1f);
        FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL);
        bLp.bottomMargin = dp(24);
        bLp.rightMargin = dp(2);
        hero.addView(homeBubbleTxt, bLp);

        // Glowing Online Status Pill floating right above the 2 shortcut cards
        LinearLayout stPill = new LinearLayout(act);
        stPill.setGravity(Gravity.CENTER_VERTICAL);
        stPill.setBackground(roundBg(0xCC241840, 20, 0x88CDB6FF, 1.2f));
        stPill.setPadding(dp(13), dp(6), dp(13), dp(6));
        stPill.setElevation(dp(5));
        homeStatusDot = new View(act);
        homeStatusDot.setBackground(roundBg(C_OK, 5, 0, 0));
        stPill.addView(homeStatusDot, new LinearLayout.LayoutParams(dp(8), dp(8)));
        homeStatusTxt = txt("Online  ›", 12f, C_INK_LIGHT, true);
        homeStatusTxt.setPadding(dp(7), 0, 0, 0);
        stPill.addView(homeStatusTxt);
        stPill.setOnClickListener(v -> {
            if (p.getBoolean("enabled", false) && Settings.canDrawOverlays(act)) Main.pause(act);
            else act.start("happy");
            refresh();
        });
        FrameLayout.LayoutParams sLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        sLp.bottomMargin = dp(8);
        hero.addView(stPill, sLp);
        col.addView(hero, new LinearLayout.LayoutParams(-1, 0, 1f));

        // 2 Luminous Gradient Shortcut Cards matching exact mockup!
        LinearLayout cards = new LinearLayout(act);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cards.addView(heroGradCard(R.drawable.ic_studio, "Pose &\nAnimation\nStudio",
            0xFFF1EBFF, 0xFFCFB9FF, 0xFFA480FA, 0xFFFFFFFF, v -> switchTab(TAB_STUDIO)),
            new LinearLayout.LayoutParams(0, dp(82), 1f));
        cards.addView(new View(act), new LinearLayout.LayoutParams(dp(10), 1));
        cards.addView(heroGradCard(R.drawable.ic_perch, displayName() + "'s\nPerch",
            0xFFFBEAFF, 0xFFF2C2FA, 0xFFEC9CF2, 0xFFFFFFFF, v -> switchTab(TAB_PERCH)),
            new LinearLayout.LayoutParams(0, dp(82), 1f));
        col.addView(cards, topGap(8));

        // Wallpaper persistence hint (ColorOS resets HomeWall to ImageWallpaper after updates) — one tap to restore
        homeWallBanner = makeWallBanner("Live wallpaper off — tap to set Perch Seamless Home");
        homeWallBanner.setVisibility(Main.isWallActive(act) ? View.GONE : View.VISIBLE);
        col.addView(homeWallBanner, topGap(8));

        // Quick Actions
        LinearLayout qaHdr = new LinearLayout(act);
        qaHdr.setGravity(Gravity.CENTER_VERTICAL);
        qaHdr.addView(vecIcon(R.drawable.ic_sparkle, 0xFFFFE599), new LinearLayout.LayoutParams(dp(15), dp(15)));
        TextView qTitle = txt("Quick Actions", 13.5f, C_INK_LIGHT, true);
        qTitle.setPadding(dp(6), 0, 0, 0);
        qaHdr.addView(qTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView seeAll = txt("See all  ›", 11.5f, C_MUTED_LIGHT, false);
        seeAll.setOnClickListener(v -> switchTab(TAB_PERCH));
        qaHdr.addView(seeAll);
        col.addView(qaHdr, margined(-1, -2, 0, 0, 14, 0, 8));

        LinearLayout qaRow = new LinearLayout(act);
        int[] qIco = { R.drawable.ic_chat, R.drawable.ic_play, R.drawable.ic_shirt, R.drawable.ic_wallpaper };
        String[] qLbl = { "Talk", "Play", "Outfit", "Wallpaper" };
        View.OnClickListener[] qAct = {
            v -> {
                greetIdx = (greetIdx + 1) % HOME_GREETS.length;
                homeBubbleTxt.setText(String.format(HOME_GREETS[greetIdx], displayName()));
                if (glScene != null) glScene.speak("Hey " + displayName() + "!");
            },
            v -> { previewPoseLabel = "Rumba"; switchTab(TAB_STUDIO); selectStudioSubTab(STAB_DANCES); },
            v -> toggleCharacter(),
            v -> openWallpaperChooser()
        };
        for (int i = 0; i < 4; i++) {
            LinearLayout tile = new LinearLayout(act);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setOnClickListener(qAct[i]);
            FrameLayout circle = new FrameLayout(act);
            circle.setBackground(gradBg(0xAA4D3882, 0, 0xCC2C1F52, 24, GradientDrawable.Orientation.TOP_BOTTOM, 0x77D4BFFF, 1f));
            circle.setElevation(dp(4));
            circle.addView(vecIcon(qIco[i], 0xFFFFFFFF), new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
            tile.addView(circle, new LinearLayout.LayoutParams(dp(46), dp(46)));
            TextView tv = txt(qLbl[i], 10.5f, C_INK_LIGHT, true);
            tv.setGravity(Gravity.CENTER_HORIZONTAL);
            tv.setPadding(0, dp(4), 0, 0);
            tile.addView(tv, new LinearLayout.LayoutParams(-1, -2));
            qaRow.addView(tile, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        col.addView(qaRow);
        return wrap;
    }

    private LinearLayout heroGradCard(int iconRes, String title, int c0, int c1, int c2, int stroke, View.OnClickListener onClick) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(gradBg(c0, c1, c2, 20, GradientDrawable.Orientation.TL_BR, 0xCCFFFFFF, 1.3f));
        card.setPadding(dp(12), dp(10), dp(10), dp(10));
        card.setElevation(dp(8));
        card.addView(vecIcon(iconRes, 0xFF332161), new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView tv = txt(title, 12f, 0xFF241646, true);
        tv.setLineSpacing(dp(1), 0.96f);
        tv.setPadding(dp(9), 0, dp(2), 0);
        card.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(txt("›", 19f, 0xFF422C78, true));
        card.setOnClickListener(onClick);
        return card;
    }

    // ---------- Screen 1: STUDIO ----------
    private FrameLayout buildStudioScreen() {
        FrameLayout wrap = new FrameLayout(act);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(col, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout hdr = new LinearLayout(act);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(12), dp(6), dp(12), 0);
        hdr.addView(glassCircleBtn(R.drawable.ic_back, 0x663A2963, 0xFFFFFFFF, v -> switchTab(TAB_HOME)),
            new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout tb = new LinearLayout(act);
        tb.setOrientation(LinearLayout.VERTICAL);
        tb.setGravity(Gravity.CENTER);
        TextView sTitle = txt("Pose & Animation Studio", 15.5f, C_INK_LIGHT, true);
        sTitle.setGravity(Gravity.CENTER_HORIZONTAL);
        tb.addView(sTitle);
        TextView sSub = txt("Bring your character to life", 10.5f, C_MUTED_LIGHT, false);
        sSub.setGravity(Gravity.CENTER_HORIZONTAL);
        tb.addView(sSub);
        hdr.addView(tb, new LinearLayout.LayoutParams(0, -2, 1f));
        studioZoomBtn = txt("Zoom", 10.5f, 0xFFFFFFFF, true);
        studioZoomBtn.setBackground(roundBg(0x663A2963, 14, 0x77CBB3FF, 1f));
        studioZoomBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        studioZoomBtn.setOnClickListener(v -> {
            studioFullBody = !studioFullBody;
            studioZoomBtn.setText(studioFullBody ? "Zoom" : "Full");
            positionGlSlotForTab(TAB_STUDIO);
        });
        hdr.addView(studioZoomBtn);
        col.addView(hdr, new LinearLayout.LayoutParams(-1, dp(48)));

        // Character Pill Bar
        LinearLayout charBar = new LinearLayout(act);
        charBar.setBackground(roundBg(0x88241744, 20, 0x88BCA2FF, 1.2f));
        charBar.setPadding(dp(3), dp(3), dp(3), dp(3));
        studioCharPillD = makeSegPill("Default · Cream Tee", v -> setCharacterChoice(Main.CHARACTERS[0]));
        studioCharPillA = makeSegPill("AvatarSample A", v -> setCharacterChoice(Main.CHARACTERS[1]));
        charBar.addView(studioCharPillD, new LinearLayout.LayoutParams(0, dp(30), 1f));
        charBar.addView(studioCharPillA, new LinearLayout.LayoutParams(0, dp(30), 1f));
        col.addView(charBar, margined(-1, 36, 0, 16, 4, 16, 2));

        // Middle Stage Rail (real portrait thumbs left | live 3D center | hero pills right)
        FrameLayout stageRow = new FrameLayout(act);
        LinearLayout leftRail = new LinearLayout(act);
        leftRail.setOrientation(LinearLayout.VERTICAL);
        leftRail.setGravity(Gravity.CENTER);
        studioThumbDef = makeCharThumb(thumbDefBmp, v -> setCharacterChoice(Main.CHARACTERS[0]));
        studioThumbA = makeCharThumb(thumbAvaBmp, v -> setCharacterChoice(Main.CHARACTERS[1]));
        leftRail.addView(studioThumbA, new LinearLayout.LayoutParams(dp(52), dp(52)));
        leftRail.addView(new View(act), new LinearLayout.LayoutParams(1, dp(10)));
        leftRail.addView(studioThumbDef, new LinearLayout.LayoutParams(dp(52), dp(52)));
        FrameLayout.LayoutParams lrLp = new FrameLayout.LayoutParams(dp(64), -1, Gravity.START);
        lrLp.leftMargin = dp(8);
        stageRow.addView(leftRail, lrLp);

        LinearLayout rightRail = new LinearLayout(act);
        rightRail.setOrientation(LinearLayout.VERTICAL);
        rightRail.setGravity(Gravity.CENTER);
        String[] qrLbl = { "Wink", "2× Peace", "Waist" };
        String[] qrVal = { "Wink + Waist", "Double Peace", "Hands on Waist" };
        int[] qrIco = { R.drawable.ic_smile, R.drawable.ic_peace, R.drawable.ic_person };
        for (int i = 0; i < 3; i++) {
            final String val = qrVal[i];
            LinearLayout qp = new LinearLayout(act);
            qp.setOrientation(LinearLayout.VERTICAL);
            qp.setGravity(Gravity.CENTER);
            qp.setBackground(roundBg(0x99352460, 16, 0x88CEB8FF, 1.1f));
            qp.setElevation(dp(4));
            qp.addView(vecIcon(qrIco[i], 0xFFFFFFFF), new LinearLayout.LayoutParams(dp(18), dp(18)));
            TextView tv = txt(qrLbl[i], 9.2f, 0xFFFFFFFF, true);
            tv.setGravity(Gravity.CENTER_HORIZONTAL);
            tv.setPadding(0, dp(2), 0, 0);
            qp.addView(tv, new LinearLayout.LayoutParams(-1, -2));
            qp.setOnClickListener(v -> { previewPoseLabel = val; applyLivePreview(val); refreshStudioSelection(); });
            LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(dp(56), dp(52));
            if (i < 2) qLp.bottomMargin = dp(8);
            rightRail.addView(qp, qLp);
        }
        FrameLayout.LayoutParams rrLp = new FrameLayout.LayoutParams(dp(68), -1, Gravity.END);
        rrLp.rightMargin = dp(6);
        stageRow.addView(rightRail, rrLp);
        col.addView(stageRow, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Frosted Lavender Bottom Sheet (Poses | Dances | Auto)
        LinearLayout sheet = new LinearLayout(act);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable shBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] { 0xF5EFE8FF, 0xFFE3D7FA });
        shBg.setCornerRadii(new float[] { dp(24), dp(24), dp(24), dp(24), 0, 0, 0, 0 });
        shBg.setStroke(dp(1), 0xFFFFFFFF);
        sheet.setBackground(shBg);
        sheet.setElevation(dp(10));
        sheet.setPadding(dp(14), dp(10), dp(14), dp(10));

        LinearLayout subBar = new LinearLayout(act);
        subBar.setBackground(roundBg(0xFFD9CDF5, 14, 0, 0));
        subBar.setPadding(dp(3), dp(3), dp(3), dp(3));
        String[] stNames = { "Poses", "Dances", "Triggers" };
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView tv = txt(stNames[i], 12.5f, C_MUTED_DARK, true);
            tv.setGravity(Gravity.CENTER);
            tv.setOnClickListener(v -> selectStudioSubTab(idx));
            studioSubTabs[i] = tv;
            subBar.addView(tv, new LinearLayout.LayoutParams(0, dp(30), 1f));
        }
        sheet.addView(subBar, new LinearLayout.LayoutParams(-1, dp(36)));

        studioCardArea = new LinearLayout(act);
        studioCardArea.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams areaLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        areaLp.topMargin = dp(9);
        sheet.addView(studioCardArea, areaLp);

        applyPoseBtn = new Button(act);
        applyPoseBtn.setAllCaps(false);
        applyPoseBtn.setTextColor(0xFFFFFFFF);
        applyPoseBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        applyPoseBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        applyPoseBtn.setBackground(gradBg(0xFF8B68FF, 0, C_ACCENT_DARK, 22, GradientDrawable.Orientation.LEFT_RIGHT, 0x88E5D8FF, 1f));
        applyPoseBtn.setElevation(dp(6));
        applyPoseBtn.setOnClickListener(v -> {
            p.edit().putString("homePose", previewPoseLabel).apply();
            Main.liveEventPose = "";
            Main.liveEventPoseUntilMs = 0L;
            Main.notifyWall();
            applyLivePreview(previewPoseLabel);
            Toast.makeText(act, "Applied \"" + previewPoseLabel + "\" to Home & Lock!", Toast.LENGTH_SHORT).show();
            refreshStudioSelection();
        });
        sheet.addView(applyPoseBtn, margined(-1, 42, 0, 0, 8, 0, 0));

        col.addView(sheet, new LinearLayout.LayoutParams(-1, dp(300)));
        selectStudioSubTab(STAB_POSES);
        refreshStudioSelection();
        return wrap;
    }

    private FrameLayout makeCharThumb(Bitmap bmp, View.OnClickListener onClick) {
        FrameLayout f = new FrameLayout(act);
        f.setPadding(dp(2), dp(2), dp(2), dp(2));
        f.setElevation(dp(4));
        ImageView iv = new ImageView(act);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setClipToOutline(true);
        iv.setBackground(roundBg(0xFFCBB4FA, 12, 0, 0));
        if (bmp != null) iv.setImageBitmap(bmp);
        f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        f.setOnClickListener(onClick);
        return f;
    }

    private TextView makeSegPill(String label, View.OnClickListener onClick) {
        TextView tv = txt(label, 11f, C_INK_LIGHT, true);
        tv.setGravity(Gravity.CENTER);
        tv.setOnClickListener(onClick);
        return tv;
    }

    private void selectStudioSubTab(int idx) {
        curStudioTab = idx;
        for (int i = 0; i < 3; i++) {
            boolean sel = (i == idx);
            studioSubTabs[i].setBackground(sel ? roundBg(0xFFFFFFFF, 11, 0, 0) : null);
            studioSubTabs[i].setTextColor(sel ? C_ACCENT_DARK : C_MUTED_DARK);
        }
        studioCardArea.removeAllViews();
        studioTiles.clear();
        if (idx == STAB_POSES || idx == STAB_DANCES) {
            String[] items = (idx == STAB_POSES) ? POSES_LIST : DANCES_LIST;
            for (int r = 0; r < 2; r++) {
                LinearLayout row = new LinearLayout(act);
                for (int c = 0; c < 4; c++) {
                    final String label = items[r * 4 + c];
                    LinearLayout tile = new LinearLayout(act);
                    tile.setOrientation(LinearLayout.VERTICAL);
                    tile.setGravity(Gravity.CENTER);
                    tile.setPadding(dp(2), dp(7), dp(2), dp(6));
                    tile.setElevation(dp(2));
                    ImageView ic = vecIcon(poseIconRes(label), C_ACCENT_DARK);
                    tile.addView(ic, new LinearLayout.LayoutParams(dp(23), dp(23)));
                    TextView tv = txt(shortPoseLabel(label), 9.4f, C_INK_DARK, true);
                    tv.setGravity(Gravity.CENTER_HORIZONTAL);
                    tv.setSingleLine(true);
                    tv.setEllipsize(TextUtils.TruncateAt.END);
                    tv.setPadding(0, dp(4), 0, 0);
                    tile.addView(tv, new LinearLayout.LayoutParams(-1, -2));
                    tile.setOnClickListener(v -> { previewPoseLabel = label; applyLivePreview(label); refreshStudioSelection(); });
                    studioTiles.add(new TileRef(label, tile, ic, tv));
                    row.addView(tile, margined(0, 66, 1f, 0, 0, c < 3 ? 7 : 0, 0));
                }
                studioCardArea.addView(row, margined(-1, -2, 0, 0, 0, 0, r == 0 ? 8 : 0));
            }
        } else {
            studioCardArea.addView(makeTriggerRow("Charging", "animCharging", Main.EVENT_POSES, "Happy"));
            studioCardArea.addView(makeTriggerRow("Message / Alert", "animMessage", Main.EVENT_POSES, "Double Peace"));
            studioCardArea.addView(makeTriggerRow("Incoming Call", "animCall", Main.EVENT_POSES, "Wave"));
            LinearLayout eRow = new LinearLayout(act);
            eRow.setGravity(Gravity.CENTER_VERTICAL);
            eRow.addView(txt("Energy", 11.5f, C_INK_DARK, true), new LinearLayout.LayoutParams(dp(58), -2));
            String curE = p.getString("animEnergy", "Lively");
            for (int i = 0; i < Main.ENERGY_MODES.length; i++) {
                final String em = Main.ENERGY_MODES[i];
                TextView ep = txt(em, 11f, em.equals(curE) ? 0xFFFFFFFF : C_MUTED_DARK, true);
                ep.setGravity(Gravity.CENTER);
                ep.setBackground(roundBg(em.equals(curE) ? C_ACCENT : 0xFFFFFFFF, 12, 0xFFD0C2F2, 1f));
                ep.setOnClickListener(v -> {
                    p.edit().putString("animEnergy", em).apply();
                    if (glScene != null) glScene.setEnergy(Main.energyMult(em));
                    Main.notifyWall();
                    selectStudioSubTab(STAB_TRIGGERS);
                });
                eRow.addView(ep, margined(0, 28, 1f, 0, 0, i < 2 ? 6 : 0, 0));
            }
            studioCardArea.addView(eRow, margined(-1, 32, 0, 0, 4, 0, 0));
            studioCardArea.addView(makeCompactToggleRow("Lip-sync", "lipSync", true));
        }
        refreshStudioSelection();
    }

    private LinearLayout makeCompactToggleRow(String title, final String key, boolean def) {
        LinearLayout row = new LinearLayout(act);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(roundBg(0xFFFFFFFF, 12, 0xFFD9CCF5, 1f));
        row.setPadding(dp(12), 0, dp(8), 0);
        row.addView(txt(title, 11.5f, C_INK_DARK, true), new LinearLayout.LayoutParams(0, -2, 1f));
        Switch s = new Switch(act);
        styleSwitch(s, C_ACCENT, 0xFFD0C4EC);
        s.setChecked(p.getBoolean(key, def));
        s.setOnCheckedChangeListener((b, v) -> {
            p.edit().putBoolean(key, v).apply();
            if ("lipSync".equals(key) && glScene != null) glScene.setLipSyncEnabled(v);
            Main.updateStripSlotFromPrefs(act); Main.launch(act, ""); Main.notifyWall();
        });
        row.addView(s, new LinearLayout.LayoutParams(-2, dp(30)));
        row.setLayoutParams(margined(-1, 32, 0, 0, 0, 0, 4));
        return row;
    }

    private LinearLayout makeTriggerRow(String title, final String key, final String[] opts, final String def) {
        LinearLayout row = new LinearLayout(act);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(roundBg(0xFFFFFFFF, 12, 0xFFD9CCF5, 1f));
        row.setPadding(dp(12), dp(5), dp(10), dp(5));
        row.addView(txt(title, 11.5f, C_INK_DARK, true), new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView badge = txt(p.getString(key, def) + "  ›", 11f, C_ACCENT_DARK, true);
        badge.setBackground(roundBg(0xFFEBE2FF, 10, 0, 0));
        badge.setPadding(dp(10), dp(4), dp(10), dp(4));
        row.addView(badge);
        row.setOnClickListener(v -> {
            String cur = p.getString(key, def);
            int idx = 0;
            for (int i = 0; i < opts.length; i++) if (opts[i].equals(cur)) { idx = i; break; }
            String next = opts[(idx + 1) % opts.length];
            p.edit().putString(key, next).apply();
            badge.setText(next + "  ›");
            previewPoseLabel = next;
            applyLivePreview(next);
        });
        row.setLayoutParams(margined(-1, 32, 0, 0, 0, 0, 4));
        return row;
    }

    private void refreshStudioSelection() {
        boolean isA = PerchGlScene.CHAR_AVATAR_A.equals(Main.activeCharacterId(act));
        if (studioCharPillD != null) {
            studioCharPillD.setBackground(isA ? null : gradBg(0xFF9370FF, 0, C_ACCENT_DARK, 16, GradientDrawable.Orientation.LEFT_RIGHT, 0, 0));
            studioCharPillD.setTextColor(isA ? C_MUTED_LIGHT : 0xFFFFFFFF);
            studioCharPillA.setBackground(isA ? gradBg(0xFF9370FF, 0, C_ACCENT_DARK, 16, GradientDrawable.Orientation.LEFT_RIGHT, 0, 0) : null);
            studioCharPillA.setTextColor(isA ? 0xFFFFFFFF : C_MUTED_LIGHT);
        }
        if (studioThumbDef != null) {
            studioThumbDef.setBackground(roundBg(0xFF332656, 14, isA ? 0x44C7B6FF : 0xFFFFFFFF, isA ? 1f : 2.5f));
            studioThumbA.setBackground(roundBg(0xFF332656, 14, isA ? 0xFFFFFFFF : 0x44C7B6FF, isA ? 2.5f : 1f));
        }
        for (TileRef t : studioTiles) {
            boolean sel = t.label.equals(previewPoseLabel);
            t.box.setBackground(sel
                ? gradBg(0xFFCBB2FF, 0, 0xFF956BFF, 14, GradientDrawable.Orientation.TOP_BOTTOM, 0xFFFFFFFF, 1.5f)
                : roundBg(0xEFFFFFFF, 14, 0xFFD9CDF7, 1f));
            t.tv.setTextColor(sel ? 0xFFFFFFFF : C_INK_DARK);
            if (t.icon.getDrawable() != null) t.icon.getDrawable().setTint(sel ? 0xFFFFFFFF : C_ACCENT_DARK);
        }
        if (applyPoseBtn != null) {
            String saved = p.getString("homePose", "Wink + Waist");
            applyPoseBtn.setText(previewPoseLabel.equals(saved)
                ? ("Active: " + previewPoseLabel)
                : ("Apply \"" + previewPoseLabel + "\" to Home & Lock"));
        }
    }

    private void setCharacterChoice(String label) {
        p.edit().putString("character", label).apply();
        final String cid = Main.characterId(label);
        final Main.Stage st = Main.stageInstance;
        if (st != null && st.handler != null) st.handler.post(() -> { if (st.peekHands != null) st.peekHands.setCharacter(cid); });
        if (glScene != null) glScene.setCharacter(cid);
        refreshAvatarThumb();
        Main.notifyWall();
        Toast.makeText(act, "Switched to " + (cid.equals(PerchGlScene.CHAR_AVATAR_A) ? "AvatarSample A" : "Default"), Toast.LENGTH_SHORT).show();
        refreshStudioSelection();
        refresh();
    }

    private void toggleCharacter() {
        boolean isA = PerchGlScene.CHAR_AVATAR_A.equals(Main.activeCharacterId(act));
        setCharacterChoice(isA ? Main.CHARACTERS[0] : Main.CHARACTERS[1]);
    }

    private void applyLivePreview(String label) {
        if (glScene != null) { glScene.setPose(poseIdForLabel(label)); glScene.triggerBlink(); }
    }

    private static String shortPoseLabel(String l) {
        if ("Double Peace".equals(l)) return "2× Peace";
        if ("Wink + Waist".equals(l)) return "Wink";
        if ("Hands on Waist".equals(l)) return "Waist";
        if ("Standing".equals(l)) return "Stand";
        return l;
    }

    private static int poseIconRes(String l) {
        switch (l) {
            case "Double Peace": case "Peace": return R.drawable.ic_peace;
            case "Wink + Waist": return R.drawable.ic_smile;
            case "Hands on Waist": case "Standing": case "A-Shape": case "T-Shape": return R.drawable.ic_person;
            case "Walk": return R.drawable.ic_walk;
            case "Rumba": case "Hip-Hop": return R.drawable.ic_music;
            case "Wave": return R.drawable.ic_wave;
            case "Clap": return R.drawable.ic_sparkle;
            case "Relax": return R.drawable.ic_nap;
            case "Happy": return R.drawable.ic_smile;
            case "Typing": return R.drawable.ic_keyboard;
            case "Think": return R.drawable.ic_sparkle;
            default: return R.drawable.ic_play;
        }
    }

    // ---------- Screen 2: PERCH ----------
    private FrameLayout buildPerchScreen() {
        FrameLayout wrap = new FrameLayout(act);
        ScrollView sv = new ScrollView(act);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(12), dp(16), dp(22));
        sv.addView(col);
        wrap.addView(sv, new FrameLayout.LayoutParams(-1, -1));

        // Glowing Greeting Header
        LinearLayout gCard = new LinearLayout(act);
        gCard.setGravity(Gravity.CENTER_VERTICAL);
        gCard.setBackground(gradBg(0xE89D7DF0, 0, 0xE8C8B0FF, 32, GradientDrawable.Orientation.LEFT_RIGHT, 0xCCFFFFFF, 1.2f));
        gCard.setElevation(dp(6));
        gCard.setPadding(dp(7), dp(7), dp(16), dp(7));
        perchAvatarIv = new ImageView(act);
        perchAvatarIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        perchAvatarIv.setClipToOutline(true);
        perchAvatarIv.setBackground(roundBg(0xFFFFFFFF, 28, 0, 0));
        perchAvatarIv.setImageBitmap(PerchGlScene.CHAR_AVATAR_A.equals(Main.activeCharacterId(act)) ? thumbAvaBmp : thumbDefBmp);
        gCard.addView(perchAvatarIv, new LinearLayout.LayoutParams(dp(48), dp(48)));
        perchGreetTxt = txt(String.format(PERCH_GREETS[0], displayName()), 13f, 0xFFFFFFFF, true);
        perchGreetTxt.setPadding(dp(12), 0, 0, 0);
        gCard.addView(perchGreetTxt, new LinearLayout.LayoutParams(0, -2, 1f));
        gCard.setOnClickListener(v -> {
            greetIdx = (greetIdx + 1) % PERCH_GREETS.length;
            perchGreetTxt.setText(String.format(PERCH_GREETS[greetIdx], displayName()));
            refreshAvatarThumb();
        });
        col.addView(gCard);

        // Control Card: title / status + Start / Pause / Fly!
        LinearLayout mainCard = frostedCard();
        LinearLayout titleRow = new LinearLayout(act);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(vecIcon(R.drawable.ic_home, C_ACCENT_DARK), new LinearLayout.LayoutParams(dp(20), dp(20)));
        perchTitleTxt = txt(displayName() + "'s Perch", 17f, C_INK_DARK, true);
        perchTitleTxt.setPadding(dp(8), 0, 0, 0);
        titleRow.addView(perchTitleTxt, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout sp = new LinearLayout(act);
        sp.setGravity(Gravity.CENTER_VERTICAL);
        sp.setBackground(roundBg(C_OK_BG, 14, 0, 0));
        sp.setPadding(dp(9), dp(4), dp(10), dp(4));
        perchStatusDot = new View(act);
        perchStatusDot.setBackground(roundBg(C_OK, 4, 0, 0));
        sp.addView(perchStatusDot, new LinearLayout.LayoutParams(dp(7), dp(7)));
        perchStatusTxt = txt("Online", 11f, C_OK, true);
        perchStatusTxt.setPadding(dp(5), 0, 0, 0);
        sp.addView(perchStatusTxt);
        titleRow.addView(sp);
        mainCard.addView(titleRow);
        TextView mainHint = txt("One living companion · top bar, HomeWall & lockscreen", 10.5f, C_MUTED_DARK, false);
        mainHint.setPadding(0, dp(3), 0, 0);
        mainCard.addView(mainHint);

        LinearLayout ctrlRow = new LinearLayout(act);
        ctrlRow.setPadding(0, dp(10), 0, 0);
        ctrlRow.addView(pillBtn("Start", C_ACCENT, 0xFFFFFFFF, v -> { act.start("happy"); refresh(); }),
            margined(0, 36, 1f, 0, 0, 6, 0));
        ctrlRow.addView(pillBtn("Pause", 0xFFEEE8FC, C_ACCENT_DARK, v -> { Main.pause(act); refresh(); }),
            margined(0, 36, 1f, 0, 0, 6, 0));
        ctrlRow.addView(miniBtn("Fly!", v -> {
            if (!p.getBoolean("enabled", false) || !Settings.canDrawOverlays(act)) { Toast.makeText(act, "Tap Start first", Toast.LENGTH_SHORT).show(); return; }
            act.startForegroundService(new Intent(act, Main.Stage.class).putExtra("cmd", "flyPreview"));
        }), margined(0, 36, 0.75f, 0, 0, 0, 0));
        mainCard.addView(ctrlRow);
        col.addView(mainCard, topGap(12));

        // Location Card: optional coarse foreground check + cozy bedroom preview!
        LinearLayout locCard = frostedCard();
        LinearLayout locTitleRow = new LinearLayout(act);
        locTitleRow.setGravity(Gravity.CENTER_VERTICAL);
        locTitleRow.addView(vecIcon(R.drawable.ic_pin, C_ACCENT_DARK), new LinearLayout.LayoutParams(dp(17), dp(17)));
        TextView locTitle = txt("Location", 13.5f, C_INK_DARK, true);
        locTitle.setPadding(dp(6), 0, 0, 0);
        locTitleRow.addView(locTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView locSub = txt("Optional · Foreground only", 10.5f, C_MUTED_DARK, false);
        locTitleRow.addView(locSub);
        locCard.addView(locTitleRow);

        LinearLayout locRow = new LinearLayout(act);
        locRow.setGravity(Gravity.CENTER_VERTICAL);
        locRow.setPadding(0, dp(6), 0, dp(0));
        LinearLayout locLeft = new LinearLayout(act);
        locLeft.setOrientation(LinearLayout.VERTICAL);
        locStatusTxt = txt("Location: Off", 10.8f, C_ACCENT_DARK, true);
        locStatusTxt.setPadding(0, 0, 0, dp(6));
        locLeft.addView(locStatusTxt);
        LinearLayout lBtns = new LinearLayout(act);
        lBtns.addView(miniBtn("Check", v -> act.checkLocation()), margined(0, 32, 1f, 0, 0, 6, 0));
        lBtns.addView(miniBtn("Off", v -> act.stopLocation("Off")), margined(0, 32, 1f, 0, 0, 0, 0));
        locLeft.addView(lBtns);
        locRow.addView(locLeft, margined(0, -2, 1f, 0, 0, 10, 0));

        ImageView roomIv = new ImageView(act);
        roomIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        roomIv.setClipToOutline(true);
        roomIv.setBackground(roundBg(0xFF422C73, 14, 0xFFFFFFFF, 1.5f));
        roomIv.setElevation(dp(4));
        if (thumbRoomBmp != null) roomIv.setImageBitmap(thumbRoomBmp);
        locRow.addView(roomIv, new LinearLayout.LayoutParams(dp(118), dp(78)));
        locCard.addView(locRow);
        col.addView(locCard, topGap(12));

        // Try a Pose (3x2 frosted lavender cards + compact extra row)
        LinearLayout tryCard = frostedCard();
        LinearLayout th = new LinearLayout(act);
        th.setGravity(Gravity.CENTER_VERTICAL);
        th.addView(vecIcon(R.drawable.ic_sparkle, C_ACCENT_DARK), new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView tt = txt("Try a Pose", 15f, C_INK_DARK, true);
        tt.setPadding(dp(6), 0, 0, 0);
        th.addView(tt, new LinearLayout.LayoutParams(0, -2, 1f));
        tryCard.addView(th);
        TextView ts = txt("Express yourself on the top bar!", 10.5f, C_MUTED_DARK, false);
        ts.setPadding(0, dp(2), 0, dp(8));
        tryCard.addView(ts);
        for (int i = 0; i < 6; i += 3) {
            LinearLayout r = new LinearLayout(act);
            for (int c = 0; c < 3; c++) {
                int k = i + c;
                r.addView(poseGridTile(TRY_POSES[k], TRY_ICONS[k], TRY_IDS[k]),
                    margined(0, 58, 1f, 0, 0, c < 2 ? 7 : 0, 7));
            }
            tryCard.addView(r);
        }
        // Compact extra row (Call, Alarm, Peek, Side-eye, Angry)
        LinearLayout rMore = new LinearLayout(act);
        for (int c = 0; c < 5; c++) {
            final String id = MORE_IDS[c];
            LinearLayout mt = new LinearLayout(act);
            mt.setOrientation(LinearLayout.VERTICAL);
            mt.setGravity(Gravity.CENTER);
            mt.setBackground(roundBg(0xFFE7DEFB, 12, 0xCCFFFFFF, 1f));
            mt.addView(vecIcon(MORE_ICONS[c], C_ACCENT_DARK), new LinearLayout.LayoutParams(dp(16), dp(16)));
            TextView tv = txt(MORE_POSES[c], 8.8f, C_INK_DARK, true);
            tv.setGravity(Gravity.CENTER_HORIZONTAL);
            tv.setPadding(0, dp(2), 0, 0);
            mt.addView(tv, new LinearLayout.LayoutParams(-1, -2));
            mt.setOnClickListener(v -> act.start(id));
            rMore.addView(mt, margined(0, 46, 1f, 0, 0, c < 4 ? 5 : 0, 0));
        }
        tryCard.addView(rMore);
        col.addView(tryCard, topGap(12));

        // Top Bar Layout Card (Bleed + Side Left/Right + Border shape)
        LinearLayout layoutCard = frostedCard();
        LinearLayout lh = new LinearLayout(act);
        lh.setGravity(Gravity.CENTER_VERTICAL);
        lh.addView(vecIcon(R.drawable.ic_gear, C_ACCENT_DARK), new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView lt = txt("Top Bar Layout", 15f, C_INK_DARK, true);
        lt.setPadding(dp(6), 0, 0, 0);
        lh.addView(lt);
        layoutCard.addView(lh);
        TextView lsub = txt("Pick side, pastel bleed & border curve", 10.5f, C_MUTED_DARK, false);
        lsub.setPadding(0, dp(2), 0, dp(6));
        layoutCard.addView(lsub);
        layoutCard.addView(makeLightToggle("seamless", "Translucent pastel bar bleed", true));
        TextView sLbl = txt("Top bar side", 11.2f, C_MUTED_DARK, true);
        sLbl.setPadding(0, dp(6), 0, dp(4));
        layoutCard.addView(sLbl);
        LinearLayout sBar = new LinearLayout(act);
        sBar.setBackground(roundBg(0xFFE9DEFB, 14, 0xFFD5C5FA, 1f));
        sBar.setPadding(dp(3), dp(3), dp(3), dp(3));
        sidePills.clear();
        for (String opt : new String[] { "Left", "Right" }) {
            final boolean isLeft = "Left".equals(opt);
            TextView spv = txt(opt, 12f, C_MUTED_DARK, true);
            spv.setGravity(Gravity.CENTER);
            spv.setOnClickListener(v -> {
                p.edit().putInt("x", isLeft ? 4 : 96).apply();
                refreshSidePills();
                Main.updateStripSlotFromPrefs(act); Main.launch(act, "");
            });
            sidePills.add(spv);
            sBar.addView(spv, new LinearLayout.LayoutParams(0, dp(32), 1f));
        }
        layoutCard.addView(sBar);
        refreshSidePills();
        TextView bLbl = txt("Border shape", 11.2f, C_MUTED_DARK, true);
        bLbl.setPadding(0, dp(8), 0, dp(4));
        layoutCard.addView(bLbl);
        LinearLayout bBar = new LinearLayout(act);
        bBar.setBackground(roundBg(0xFFE9DEFB, 14, 0xFFD5C5FA, 1f));
        bBar.setPadding(dp(3), dp(3), dp(3), dp(3));
        borderPills.clear();
        for (String opt : new String[] { "Curved S-Wave", "Straight" }) {
            final String choice = opt;
            TextView bp = txt(opt, 12f, C_MUTED_DARK, true);
            bp.setGravity(Gravity.CENTER);
            bp.setOnClickListener(v -> {
                p.edit().putString("borderStyle", choice).apply();
                Main.notifyWall();
                refreshBorderPills();
                Main.updateStripSlotFromPrefs(act); Main.launch(act, "");
                Toast.makeText(act, "Border shape: " + choice, Toast.LENGTH_SHORT).show();
            });
            borderPills.add(bp);
            bBar.addView(bp, new LinearLayout.LayoutParams(0, dp(32), 1f));
        }
        layoutCard.addView(bBar);
        col.addView(layoutCard, topGap(10));
        return wrap;
    }
    private LinearLayout poseGridTile(String label, int iconRes, final String poseId) {
        LinearLayout tile = new LinearLayout(act);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(gradBg(0xFFECE4FF, 0, 0xFFD9CBFA, 14, GradientDrawable.Orientation.TOP_BOTTOM, 0xEEFFFFFF, 1.2f));
        tile.setElevation(dp(3));
        tile.addView(vecIcon(iconRes, C_ACCENT_DARK), new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView lbl = txt(label, 10.5f, C_INK_DARK, true);
        lbl.setGravity(Gravity.CENTER_HORIZONTAL);
        lbl.setPadding(0, dp(4), 0, 0);
        tile.addView(lbl, new LinearLayout.LayoutParams(-1, -2));
        tile.setOnClickListener(v -> act.start(poseId));
        return tile;
    }

    // ---------- Screen 3: MORE ----------
    private FrameLayout buildMoreScreen() {
        FrameLayout wrap = new FrameLayout(act);
        moreScroll = new ScrollView(act);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(12), dp(16), dp(26));
        moreScroll.addView(col);
        wrap.addView(moreScroll, new FrameLayout.LayoutParams(-1, -1));

        col.addView(txt("Settings & Customization", 20f, C_INK_LIGHT, true));
        TextView mSub = txt("8 tidy groups · one home for every option · 100% offline", 11.5f, C_MUTED_LIGHT, false);
        mSub.setPadding(0, dp(2), 0, dp(8));
        col.addView(mSub);

        // Wallpaper persistence banner: ColorOS resets HomeWall to ImageWallpaper after APK updates — one tap to restore.
        moreWallBanner = makeWallBanner("Live wallpaper off — tap to set Perch Seamless Home");
        moreWallBanner.setVisibility(Main.isWallActive(act) ? View.GONE : View.VISIBLE);
        col.addView(moreWallBanner, margined(-1, -2, 0, 0, 0, 0, 8));

        // 8 grouped cards referenced by the jump-chip row below
        final LinearLayout[] targets = new LinearLayout[8];

        // Compact jump-chip row — every group one tap away (no endless scrolling!)
        HorizontalScrollView jumpScroll = new HorizontalScrollView(act);
        jumpScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(act);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] chipNames = { "Character", "Home", "Lockscreen", "Strip & Idle", "Events", "Study", "Privacy", "About" };
        for (int i = 0; i < chipNames.length; i++) {
            final int ti = i;
            TextView chip = txt(chipNames[i] + "  ↓", 11.2f, C_INK_LIGHT, true);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(roundBg(0xFF2E2156, 14, 0xFF6A51A8, 1f));
            chip.setPadding(dp(11), dp(6), dp(11), dp(6));
            chip.setOnClickListener(v -> {
                LinearLayout target = targets[ti];
                if (target != null && moreScroll != null) {
                    moreScroll.post(() -> moreScroll.smoothScrollTo(0, Math.max(0, target.getTop() - dp(6))));
                }
            });
            chipRow.addView(chip, margined(0, 30, 0, 0, 0, i < chipNames.length - 1 ? 6 : 0, 0));
        }
        jumpScroll.addView(chipRow);
        col.addView(jumpScroll, margined(-1, 36, 0, 0, 2, 0, 10));

        // 1. Identity & Name
        LinearLayout cc = darkCard();
        cc.addView(cardHeader(R.drawable.ic_person, "Your Name", "Used in greetings & lockscreen (switch outfit in Studio or Home)"));
        LinearLayout nRow = new LinearLayout(act);
        nRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText nameEdit = new EditText(act);
        nameEdit.setText(p.getString("lockName", "Friend"));
        nameEdit.setTextColor(C_INK_LIGHT);
        nameEdit.setTextSize(13.5f);
        nameEdit.setSingleLine(true);
        nameEdit.setBackground(roundBg(0xFF1A1230, 12, 0xFF553F87, 1f));
        nameEdit.setPadding(dp(12), dp(8), dp(12), dp(8));
        nRow.addView(nameEdit, margined(0, 38, 1f, 0, 0, 8, 0));
        nRow.addView(pillBtn("Save", C_ACCENT, 0xFFFFFFFF, v -> {
            String n = Rules.safeDisplayName(nameEdit.getText().toString());
            if (n.isEmpty()) n = "Friend";
            p.edit().putString("lockName", n).apply();
            refresh();
            Toast.makeText(act, "Saved name: " + n, Toast.LENGTH_SHORT).show();
        }), new LinearLayout.LayoutParams(dp(74), dp(38)));
        cc.addView(nRow);
        col.addView(cc, topGap(8));
        targets[0] = cc;

        // 2. Home & Entrances
        LinearLayout hc = darkCard();
        hc.addView(cardHeader(R.drawable.ic_wallpaper, "Home & Entrances", "Home drag rotation, app-open spin & sakura petals"));
        hc.addView(makeDarkToggle("homeRotate", "Drag to rotate on Home", true));
        hc.addView(sectionLabel("APP OPEN ENTRANCE"));
        appEntrancePills.clear();
        addPillGrid(hc, PerchEntranceFx.STYLE_NAMES, appEntrancePills, choice -> {
            p.edit().putString(PerchEntranceFx.PREF_APP_ENTRANCE, choice).apply();
            refreshEntrancePills();
            Toast.makeText(act, "App open entrance: " + choice, Toast.LENGTH_SHORT).show();
        });
        hc.addView(makeDarkToggle("entrancePetals", "Sakura petals (wind vortex)", true));
        col.addView(hc, topGap(10));
        targets[1] = hc;

        // 3. Lockscreen (dedicated card — separate from App Open entrance!)
        LinearLayout lc = darkCard();
        lc.addView(cardHeader(R.drawable.ic_pin, "Lockscreen", "Interactive 3D lockscreen, its own entrance & unlock greeting"));
        lc.addView(makeDarkToggle("lockInteractive", "Interactive 3D lockscreen", true));
        lc.addView(makeDarkToggle("lockBubble", "Greeting bubble on lockscreen", true));
        lc.addView(sectionLabel("LOCKSCREEN ENTRANCE ANIMATION"));
        lockEntrancePills.clear();
        addPillGrid(lc, PerchEntranceFx.STYLE_NAMES, lockEntrancePills, choice -> {
            p.edit().putString(PerchEntranceFx.PREF_LOCK_ENTRANCE, choice).apply();
            refreshEntrancePills();
            Toast.makeText(act, "Lockscreen entrance: " + choice, Toast.LENGTH_SHORT).show();
        });
        lc.addView(sectionLabel("UNLOCK GREETING POSE"));
        unlockPosePills.clear();
        addPillGrid(lc, PerchEntranceFx.UNLOCK_POSE_NAMES, unlockPosePills, choice -> {
            p.edit().putString(PerchEntranceFx.PREF_UNLOCK_POSE, choice).apply();
            refreshUnlockPosePills();
            Toast.makeText(act, "Unlock greeting: " + choice, Toast.LENGTH_SHORT).show();
        });
        lc.addView(pillBtn("Preview Lock Animation", C_ACCENT, 0xFFFFFFFF, v -> {
            try {
                act.startActivity(new Intent(act, LockScreenActivity.class).putExtra(LockScreenActivity.EXTRA_PREVIEW, true));
            } catch (RuntimeException e) {
                Toast.makeText(act, "Could not open preview", Toast.LENGTH_SHORT).show();
            }
        }), margined(-1, 38, 0, 0, 8, 0, 2));
        col.addView(lc, topGap(10));
        targets[2] = lc;

        // 4. Strip & Idle Behavior (streamlined)
        LinearLayout sc = darkCard();
        sc.addView(cardHeader(R.drawable.ic_sparkle, "Idle & Breaks", "Border lounging & break reminders"));
        sc.addView(makeDarkToggle("lounge", "Lying idle along border when idle", true));
        sc.addView(makeDarkToggle("breaks", "Break nudges (30 min)", true));
        col.addView(sc, topGap(10));
        targets[3] = sc;

        // 5. Smart Reactions & Language (3 clean merged switches + language pill)
        LinearLayout ec = darkCard();
        ec.addView(cardHeader(R.drawable.ic_chat, "Reactions & Language", "Apps, system events, keyboard peeking & caption language"));
        ec.addView(makeGroupToggle("React to apps & notifications",
            p.getBoolean("apps", true) || p.getBoolean("messages", true),
            on -> p.edit().putBoolean("apps", on).putBoolean("messages", on).putBoolean("calls", on).putBoolean("alarms", on).apply()));
        ec.addView(makeGroupToggle("System, battery & mute reactions",
            p.getBoolean("sysEvents", true) || p.getBoolean("threats", true),
            on -> p.edit().putBoolean("sysEvents", on).putBoolean("threats", on).apply()));
        ec.addView(makeGroupToggle("Keyboard peeking & typing",
            p.getBoolean("peek", true) || p.getBoolean("typing", false),
            on -> p.edit().putBoolean("peek", on).putBoolean("typing", on).apply()));
        ec.addView(sectionLabel("CAPTION LANGUAGE (same lively chatter in both!)"));
        LinearLayout lBar = new LinearLayout(act);
        lBar.setBackground(roundBg(0xFF1A1230, 14, 0xFF553F87, 1f));
        lBar.setPadding(dp(3), dp(3), dp(3), dp(3));
        langPills.clear();
        for (String opt : new String[] { "Hinglish", "English" }) {
            final boolean isHi = "Hinglish".equals(opt);
            TextView lp = txt(opt, 12f, C_INK_LIGHT, true);
            lp.setGravity(Gravity.CENTER);
            lp.setOnClickListener(v -> {
                p.edit().putBoolean("hinglish", isHi).apply();
                refreshLangPills();
                Toast.makeText(act, "Caption language: " + opt, Toast.LENGTH_SHORT).show();
            });
            langPills.add(lp);
            lBar.addView(lp, new LinearLayout.LayoutParams(0, dp(32), 1f));
        }
        ec.addView(lBar, margined(-1, 38, 0, 0, 2, 0, 2));
        refreshLangPills();
        col.addView(ec, topGap(10));
        targets[4] = ec;

        // 6. Study Schedule (IST)
        LinearLayout stc = darkCard();
        stc.addView(cardHeader(R.drawable.ic_alarm, "Study Schedule (IST)", "Night study nudges"));
        stc.addView(makeDarkToggle("study", "Night study nudges (IST)", true));
        EditText planEdit = new EditText(act);
        planEdit.setText(p.getString("plan", Main.PLAN));
        planEdit.setTextColor(C_INK_LIGHT);
        planEdit.setTextSize(12.5f);
        planEdit.setMinLines(2);
        planEdit.setBackground(roundBg(0xFF1A1230, 12, 0xFF553F87, 1f));
        planEdit.setPadding(dp(12), dp(8), dp(12), dp(8));
        stc.addView(planEdit, margined(-1, -2, 0, 0, 6, 0, 6));
        stc.addView(pillBtn("Save Schedule", C_ACCENT, 0xFFFFFFFF, v -> {
            String val = planEdit.getText().toString().trim();
            try { Rules.study(val, 0); } catch (IllegalArgumentException e) { planEdit.setError("Example: 12345 21:00 23:00 DSA"); return; }
            p.edit().putString("plan", val).apply();
            Main.launch(act, "");
            Toast.makeText(act, "Schedule saved!", Toast.LENGTH_SHORT).show();
        }), new LinearLayout.LayoutParams(-1, dp(36)));
        col.addView(stc, topGap(10));
        targets[5] = stc;

        // 7. Permissions & Privacy (single consolidated checklist with live badges)
        LinearLayout pc = darkCard();
        pc.addView(cardHeader(R.drawable.ic_gear, "Permissions & Privacy", "Consolidated live checklist — nothing ever leaves your phone"));
        overlayBadgeTxt = addPermRow(pc, "Display over other apps", v -> {
            try {
                act.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + Main.PK)));
            } catch (ActivityNotFoundException e) {
                try { act.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)); }
                catch (ActivityNotFoundException ignored) {}
            }
        });
        wallBadgeTxt = addPermRow(pc, "Live Home Wallpaper", v -> openWallpaperChooser());
        usageBadgeTxt = addPermRow(pc, "Usage Access (app switch)", v -> {
            try { act.startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); } catch (ActivityNotFoundException ignored) {}
        });
        notifBadgeTxt = addPermRow(pc, "Message / Call access", v -> {
            p.edit().putBoolean("messages", true).apply();
            try { act.startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); } catch (ActivityNotFoundException ignored) {}
        });
        typingBadgeTxt = addPermRow(pc, "Typing / A11y (RAM only)", v -> {
            p.edit().putBoolean("typing", true).apply();
            try { act.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (ActivityNotFoundException ignored) {}
        });
        col.addView(pc, topGap(10));
        targets[6] = pc;

        // 8. About
        LinearLayout ab = darkCard();
        ab.addView(cardHeader(R.drawable.ic_sparkle, "About Perch", "Your offline 3D Companion Studio"));
        ab.addView(txt("Perch v3.16.0  ·  3D Companion Studio", 13.5f, C_INK_LIGHT, true));
        ab.addView(txt("100% offline · Zero INTERNET permission · MIT License", 11.2f, C_MUTED_LIGHT, false));
        col.addView(ab, topGap(10));
        targets[7] = ab;

        refreshBorderPills();
        refreshEntrancePills();
        refreshUnlockPosePills();
        return wrap;
    }

    private LinearLayout cardHeader(int iconRes, String title, String sub) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, 0, 0, dp(4));
        LinearLayout row = new LinearLayout(act);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(vecIcon(iconRes, 0xFFCBB6FF), new LinearLayout.LayoutParams(dp(17), dp(17)));
        TextView tv = txt(title, 14f, C_INK_LIGHT, true);
        tv.setPadding(dp(7), 0, 0, 0);
        row.addView(tv);
        box.addView(row);
        TextView st = txt(sub, 10.4f, C_MUTED_LIGHT, false);
        st.setPadding(dp(24), dp(2), 0, dp(4));
        box.addView(st);
        return box;
    }

    private TextView sectionLabel(String s) {
        TextView tv = txt(s, 10.5f, C_MUTED_LIGHT, true);
        tv.setPadding(0, dp(10), 0, dp(6));
        return tv;
    }

    private interface PillPick { void onPick(String choice); }

    private void addPillGrid(LinearLayout parent, String[] options, List<TextView> store, final PillPick pick) {
        int cols = options.length <= 2 ? Math.max(1, options.length) : 3;
        for (int start = 0; start < options.length; start += cols) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            int end = Math.min(options.length, start + cols);
            for (int i = start; i < end; i++) {
                final String opt = options[i];
                TextView tv = txt(opt, 10.6f, C_INK_LIGHT, true);
                tv.setGravity(Gravity.CENTER);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setPadding(dp(3), 0, dp(3), 0);
                tv.setBackground(roundBg(0xFF231941, 11, 0xFF5A4494, 1f));
                tv.setOnClickListener(v -> pick.onPick(opt));
                store.add(tv);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1f);
                lp.rightMargin = (i - start < cols - 1) ? dp(5) : 0;
                lp.bottomMargin = dp(5);
                row.addView(tv, lp);
            }
            for (int i = end - start; i < cols; i++) {
                View filler = new View(act);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
                lp.rightMargin = (i < cols - 1) ? dp(5) : 0;
                row.addView(filler, lp);
            }
            parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private void stylePills(List<TextView> pills, String sel) {
        for (TextView tv : pills) {
            boolean on = tv.getText().toString().equals(sel);
            tv.setBackground(on
                ? gradBg(0xFF916DFF, 0, C_ACCENT_DARK, 11, GradientDrawable.Orientation.LEFT_RIGHT, 0, 0)
                : roundBg(0xFF231941, 11, 0xFF5A4494, 1f));
            tv.setTextColor(on ? 0xFFFFFFFF : C_MUTED_LIGHT);
        }
    }

    private void refreshEntrancePills() {
        stylePills(appEntrancePills, p.getString(PerchEntranceFx.PREF_APP_ENTRANCE, PerchEntranceFx.STYLE_RANDOM));
        stylePills(lockEntrancePills, p.getString(PerchEntranceFx.PREF_LOCK_ENTRANCE, PerchEntranceFx.STYLE_RANDOM));
    }

    private void refreshUnlockPosePills() {
        stylePills(unlockPosePills, p.getString(PerchEntranceFx.PREF_UNLOCK_POSE, PerchEntranceFx.STYLE_RANDOM));
    }
    private LinearLayout makeCharCard(Bitmap bmp, String name, String sub, final String prefVal) {
        LinearLayout c = new LinearLayout(act);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(dp(8), dp(8), dp(8), dp(8));
        ImageView iv = new ImageView(act);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setClipToOutline(true);
        iv.setBackground(roundBg(0xFF56408D, 12, 0, 0));
        if (bmp != null) iv.setImageBitmap(bmp);
        c.addView(iv, new LinearLayout.LayoutParams(dp(50), dp(50)));
        LinearLayout tc = new LinearLayout(act);
        tc.setOrientation(LinearLayout.VERTICAL);
        tc.setPadding(dp(9), 0, 0, 0);
        TextView nm = txt(name, 10.8f, C_INK_LIGHT, true);
        nm.setSingleLine(true);
        nm.setEllipsize(TextUtils.TruncateAt.END);
        tc.addView(nm);
        tc.addView(txt(sub, 9.8f, C_MUTED_LIGHT, false));
        c.addView(tc, new LinearLayout.LayoutParams(0, -2, 1f));
        c.setTag(prefVal);
        c.setOnClickListener(v -> { setCharacterChoice(prefVal); refreshCharCards(); });
        charCards.add(c);
        return c;
    }

    private void refreshCharCards() {
        String cur = p.getString("character", Main.CHARACTERS[0]);
        for (View v : charCards) {
            boolean sel = cur.equals(v.getTag());
            v.setBackground(roundBg(sel ? 0xFF422E78 : 0xFF1D1433, 14, sel ? 0xFFB8A0FF : 0xFF4B397A, sel ? 2f : 1f));
        }
    }

    private void refreshBorderPills() {
        String cur = p.getString("borderStyle", "Curved S-Wave");
        for (TextView bp : borderPills) {
            boolean sel = cur.equals(bp.getText().toString());
            bp.setBackground(sel ? gradBg(0xFF916DFF, 0, C_ACCENT_DARK, 11, GradientDrawable.Orientation.LEFT_RIGHT, 0, 0) : null);
            bp.setTextColor(sel ? 0xFFFFFFFF : C_MUTED_DARK);
        }
    }

    private void refreshAvatarThumb() {
        if (perchAvatarIv == null) return;
        perchAvatarIv.setImageBitmap(PerchGlScene.CHAR_AVATAR_A.equals(Main.activeCharacterId(act)) ? thumbAvaBmp : thumbDefBmp);
    }

    private void refreshLangPills() {
        boolean hi = p.getBoolean("hinglish", true);
        for (TextView lp : langPills) {
            boolean sel = (hi && "Hinglish".equals(lp.getText().toString()))
                || (!hi && "English".equals(lp.getText().toString()));
            lp.setBackground(sel ? gradBg(0xFF916DFF, 0, C_ACCENT_DARK, 11, GradientDrawable.Orientation.LEFT_RIGHT, 0, 0) : null);
            lp.setTextColor(sel ? 0xFFFFFFFF : C_MUTED_LIGHT);
        }
    }

    private void refreshSidePills() {
        boolean isLeft = p.getInt("x", 4) <= 50;
        for (TextView sp : sidePills) {
            boolean sel = (isLeft && "Left".equals(sp.getText().toString()))
                || (!isLeft && "Right".equals(sp.getText().toString()));
            sp.setBackground(sel ? gradBg(0xFF916DFF, 0, C_ACCENT_DARK, 11, GradientDrawable.Orientation.LEFT_RIGHT, 0, 0) : null);
            sp.setTextColor(sel ? 0xFFFFFFFF : C_MUTED_LIGHT);
        }
    }

    private Switch makeGroupToggle(String title, boolean initial, final java.util.function.Consumer<Boolean> onToggle) {
        Switch s = new Switch(act);
        s.setText(title); s.setTextColor(C_INK_LIGHT); s.setTextSize(13f); s.setMinHeight(dp(42));
        styleSwitch(s, C_ACCENT, 0xFF4B3D70);
        s.setChecked(initial);
        s.setOnCheckedChangeListener((b, v) -> {
            onToggle.accept(v);
            Main.updateStripSlotFromPrefs(act); Main.launch(act, ""); Main.notifyWall();
        });
        return s;
    }

    private TextView addPermRow(LinearLayout parent, String title, View.OnClickListener onClick) {
        LinearLayout r = new LinearLayout(act);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(7), 0, dp(7));
        r.addView(txt(title, 12.5f, C_INK_LIGHT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView badge = txt("Off", 10.5f, C_WARN, true);
        badge.setBackground(roundBg(C_WARN_BG, 10, 0, 0));
        badge.setPadding(dp(9), dp(3), dp(9), dp(3));
        r.addView(badge);
        r.setOnClickListener(onClick);
        parent.addView(r);
        return badge;
    }

    private void setBadge(TextView tv, boolean ok, String okText, String offText) {
        if (tv == null) return;
        tv.setText(ok ? okText : offText);
        tv.setTextColor(ok ? C_OK : C_WARN);
        tv.setBackground(roundBg(ok ? C_OK_BG : C_WARN_BG, 10, 0, 0));
    }

    // ---------- Glossy Floating Bottom Nav ----------
    private FrameLayout buildBottomNav(int navH) {
        FrameLayout wrap = new FrameLayout(act);
        wrap.setBackground(gradBg(0xEE2B1E4F, 0, 0xF519102E, 0, GradientDrawable.Orientation.TOP_BOTTOM, 0, 0));
        View line = new View(act);
        line.setBackgroundColor(0x66C7AEFF);
        wrap.addView(line, new FrameLayout.LayoutParams(-1, Math.max(1, dp(1)), Gravity.TOP));

        LinearLayout nav = new LinearLayout(act);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        String[] names = { "Home", "Studio", "Perch", "More" };
        int[] icons = { R.drawable.ic_home, R.drawable.ic_studio, R.drawable.ic_perch, R.drawable.ic_more };
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(act);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            FrameLayout pWrap = new FrameLayout(act);
            View pill = new View(act);
            pill.setBackground(gradBg(0xAA9A7AFF, 0, 0xCC5B38CE, 14, GradientDrawable.Orientation.TOP_BOTTOM, 0xAAFFFFFF, 1f));
            pill.setElevation(dp(4));
            navPills[i] = pill;
            pWrap.addView(pill, new FrameLayout.LayoutParams(dp(46), dp(28), Gravity.CENTER));
            ImageView ic = vecIcon(icons[i], C_MUTED_LIGHT);
            navIcons[i] = ic;
            pWrap.addView(ic, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
            item.addView(pWrap, new LinearLayout.LayoutParams(dp(50), dp(30)));
            TextView tv = txt(names[i], 10f, C_MUTED_LIGHT, true);
            tv.setGravity(Gravity.CENTER_HORIZONTAL);
            tv.setPadding(0, dp(2), 0, 0);
            navLabels[i] = tv;
            item.addView(tv, new LinearLayout.LayoutParams(-1, -2));
            item.setOnClickListener(v -> switchTab(idx));
            nav.addView(item, new LinearLayout.LayoutParams(0, navH, 1f));
        }
        wrap.addView(nav, new FrameLayout.LayoutParams(-1, navH));
        return wrap;
    }

    void switchTab(int tab) {
        // Perch 3.15: avoid redundant Home re-layout when leaving Home mid-entrance — stop with the NEW tab active.
        if (tab == curTab && curTab == TAB_HOME && entranceRunning) return;
        if (tab != TAB_HOME) {
            curTab = tab;
            stopHeroEntrance();
        } else {
            curTab = tab;
        }
        for (int i = 0; i < 4; i++) {
            screens[i].setVisibility(i == tab ? View.VISIBLE : View.GONE);
            boolean active = (i == tab);
            navPills[i].setVisibility(active ? View.VISIBLE : View.INVISIBLE);
            if (navIcons[i].getDrawable() != null) navIcons[i].getDrawable().setTint(active ? 0xFFFFFFFF : C_MUTED_LIGHT);
            navLabels[i].setTextColor(active ? 0xFFFFFFFF : C_MUTED_LIGHT);
        }
        if (globalBgView != null) {
            if (tab == TAB_HOME && bgHomeBmp != null) globalBgView.setImageBitmap(bgHomeBmp);
            else if (tab == TAB_PERCH && bgPerchBmp != null) globalBgView.setImageBitmap(bgPerchBmp);
            else if (bgStudioBmp != null) globalBgView.setImageBitmap(bgStudioBmp);
        }
        positionGlSlotForTab(tab);
        refresh();
    }

    // ---------- Widget Helpers ----------
    private View makeWallBanner(String text) {
        LinearLayout b = new LinearLayout(act);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setBackground(roundBg(0xF2FFF3D9, 14, 0xFFF0B95E, 1.2f));
        b.setPadding(dp(10), dp(7), dp(10), dp(7));
        b.setElevation(dp(3));
        b.addView(vecIcon(R.drawable.ic_wallpaper, 0xFF7A4B12), new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView tv = txt(text + "  ›", 11.2f, 0xFF5B3A12, true);
        tv.setPadding(dp(7), 0, 0, 0);
        b.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
        b.setOnClickListener(v -> openWallpaperChooser());
        return b;
    }

    private LinearLayout frostedCard() {
        LinearLayout c = new LinearLayout(act);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(gradBg(0xE8FFFFFF, 0, 0xE2EFE7FF, 20, GradientDrawable.Orientation.TOP_BOTTOM, 0xFFFFFFFF, 1.3f));
        c.setElevation(dp(6));
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        return c;
    }

    private LinearLayout darkCard() {
        LinearLayout c = new LinearLayout(act);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(roundBg(0xD2231840, 18, 0xFF533E85, 1.1f));
        c.setElevation(dp(4));
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        return c;
    }

    private LinearLayout.LayoutParams topGap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout.LayoutParams margined(int wDp, int hDp, float weight, int l, int t, int r, int b) {
        int w = wDp > 0 ? dp(wDp) : wDp;
        int h = hDp > 0 ? dp(hDp) : hDp;
        LinearLayout.LayoutParams lp = weight > 0 ? new LinearLayout.LayoutParams(0, h, weight) : new LinearLayout.LayoutParams(w, h);
        lp.setMargins(dp(l), dp(t), dp(r), dp(b));
        return lp;
    }

    private Button pillBtn(String text, int bg, int fg, View.OnClickListener onClick) {
        Button b = new Button(act);
        b.setText(text); b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(fg);
        b.setBackground(roundBg(bg, 14, 0, 0));
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setOnClickListener(onClick);
        return b;
    }

    private Button miniBtn(String text, View.OnClickListener onClick) {
        Button b = new Button(act);
        b.setText(text); b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(C_ACCENT_DARK);
        b.setBackground(roundBg(0xFFECE4FF, 11, 0xFFD5C5FA, 1f));
        b.setOnClickListener(onClick);
        return b;
    }

    private FrameLayout glassCircleBtn(int iconRes, int bg, int fg, View.OnClickListener onClick) {
        FrameLayout f = new FrameLayout(act);
        f.setBackground(roundBg(bg, 20, 0x88CEB6FF, 1.1f));
        f.setElevation(dp(4));
        f.addView(vecIcon(iconRes, fg), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        f.setOnClickListener(onClick);
        return f;
    }

    private void styleSwitch(Switch s, int onTrack, int offTrack) {
        GradientDrawable trOn = roundBg(onTrack, 13, 0, 0); trOn.setSize(dp(44), dp(24));
        GradientDrawable trOff = roundBg(offTrack, 13, 0, 0); trOff.setSize(dp(44), dp(24));
        StateListDrawable tracks = new StateListDrawable();
        tracks.addState(new int[] { android.R.attr.state_checked }, trOn);
        tracks.addState(new int[] {}, trOff);
        s.setTrackDrawable(tracks);
        GradientDrawable th = new GradientDrawable();
        th.setShape(GradientDrawable.OVAL); th.setColor(0xFFFFFFFF); th.setSize(dp(20), dp(20));
        th.setStroke(dp(2), 0x00000000);
        s.setThumbDrawable(th);
        s.setSwitchMinWidth(dp(44));
        s.setSplitTrack(false);
    }

    private Switch makeLightToggle(final String key, String title, boolean def) {
        Switch s = new Switch(act);
        s.setText(title); s.setTextColor(C_INK_DARK); s.setTextSize(12.5f); s.setMinHeight(dp(40));
        styleSwitch(s, C_ACCENT, 0xFFD0C4EC);
        s.setChecked(p.getBoolean(key, def));
        s.setOnCheckedChangeListener((b, v) -> {
            p.edit().putBoolean(key, v).apply();
            if ("lipSync".equals(key) && glScene != null) glScene.setLipSyncEnabled(v);
            Main.updateStripSlotFromPrefs(act); Main.launch(act, ""); Main.notifyWall();
        });
        return s;
    }

    private Switch makeDarkToggle(final String key, String title, boolean def) {
        Switch s = new Switch(act);
        s.setText(title); s.setTextColor(C_INK_LIGHT); s.setTextSize(13f); s.setMinHeight(dp(42));
        styleSwitch(s, C_ACCENT, 0xFF4B3D70);
        s.setChecked(p.getBoolean(key, def));
        s.setOnCheckedChangeListener((b, v) -> {
            p.edit().putBoolean(key, v).apply();
            if ("idle30fps".equals(key) && glHost != null) glHost.setMinFrameIntervalNs(v ? 16_000_000L : 0L);
            Main.updateStripSlotFromPrefs(act); Main.launch(act, ""); Main.notifyWall();
        });
        return s;
    }

    private LinearLayout makeLightSlider(final String key, String title, int initial, int max, int min, final String unit) {
        LinearLayout w = new LinearLayout(act);
        w.setOrientation(LinearLayout.VERTICAL);
        w.setPadding(0, dp(5), 0, dp(1));
        final TextView l = txt(title + "   " + p.getInt(key, initial) + unit, 11.2f, C_MUTED_DARK, true);
        w.addView(l);
        SeekBar s = new SeekBar(act);
        s.setMax(max - min); s.setProgress(p.getInt(key, initial) - min);
        s.setProgressTintList(ColorStateList.valueOf(C_ACCENT)); s.setThumbTintList(ColorStateList.valueOf(C_ACCENT));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int v, boolean u) { l.setText(title + "   " + (v + min) + unit); p.edit().putInt(key, v + min).apply(); Main.updateStripSlotFromPrefs(act); }
            public void onStartTrackingTouch(SeekBar b) {}
            public void onStopTrackingTouch(SeekBar b) { Main.launch(act, ""); }
        });
        w.addView(s);
        return w;
    }

    private LinearLayout makeDarkSlider(final String key, String title, int initial, int max, int min, final String unit) {
        LinearLayout w = new LinearLayout(act);
        w.setOrientation(LinearLayout.VERTICAL);
        w.setPadding(0, dp(4), 0, dp(4));
        final TextView l = txt(title + "   " + p.getInt(key, initial) + unit, 12f, C_MUTED_LIGHT, true);
        w.addView(l);
        SeekBar s = new SeekBar(act);
        s.setMax(max - min); s.setProgress(p.getInt(key, initial) - min);
        s.setProgressTintList(ColorStateList.valueOf(C_ACCENT)); s.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int v, boolean u) { l.setText(title + "   " + (v + min) + unit); p.edit().putInt(key, v + min).apply(); }
            public void onStartTrackingTouch(SeekBar b) {}
            public void onStopTrackingTouch(SeekBar b) { Main.launch(act, ""); }
        });
        w.addView(s);
        return w;
    }

    private void openWallpaperChooser() {
        try {
            Intent wi = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
            wi.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, new ComponentName(act, Main.HomeWall.class));
            act.startActivity(wi);
        } catch (ActivityNotFoundException e) {
            try { act.startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)); }
            catch (ActivityNotFoundException ex) { Toast.makeText(act, "Open Wallpaper settings and pick Perch Seamless Home", Toast.LENGTH_LONG).show(); }
        }
    }

    void refresh() {
        boolean overlay = Settings.canDrawOverlays(act);
        boolean online = overlay && p.getBoolean("enabled", false) && !Main.livePaused;
        int dotCol = online ? C_OK : C_WARN;
        String lbl = !overlay ? "Grant Overlay" : (online ? "Online" : "Paused");
        if (homeStatusDot != null) homeStatusDot.setBackground(roundBg(dotCol, 5, 0, 0));
        if (homeStatusTxt != null) homeStatusTxt.setText(lbl + "  ›");
        if (perchStatusDot != null) perchStatusDot.setBackground(roundBg(dotCol, 4, 0, 0));
        if (perchStatusTxt != null) { perchStatusTxt.setText(lbl); perchStatusTxt.setTextColor(dotCol); }
        String dn = displayName();
        if (homeNameTxt != null) homeNameTxt.setText(dn.toUpperCase());
        if (perchTitleTxt != null) perchTitleTxt.setText(dn + "'s Perch");
        if (homeBubbleTxt != null) homeBubbleTxt.setText(String.format(HOME_GREETS[greetIdx % HOME_GREETS.length], dn));
        if (perchGreetTxt != null) perchGreetTxt.setText(String.format(PERCH_GREETS[greetIdx % PERCH_GREETS.length], dn));
        boolean usage = act.getSystemService(AppOpsManager.class)
            .checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), Main.PK) == 0;
        boolean wall = Main.isWallActive(act);
        if (homeWallBanner != null) homeWallBanner.setVisibility(wall ? View.GONE : View.VISIBLE);
        if (moreWallBanner != null) moreWallBanner.setVisibility(wall ? View.GONE : View.VISIBLE);
        setBadge(overlayBadgeTxt, overlay, "Granted", "Needed");
        setBadge(wallBadgeTxt, wall, "Active", "Not set");
        setBadge(usageBadgeTxt, usage, "Granted", "Off");
        setBadge(notifBadgeTxt, Main.notificationAccessEnabled(act), "Granted", "Off");
        setBadge(typingBadgeTxt, Main.typingAccessEnabled(act), "Granted", "Off");
        refreshAvatarThumb();
        refreshBorderPills();
        refreshLangPills();
        refreshEntrancePills();
        refreshUnlockPosePills();
        refreshCharCards();
        refreshStudioSelection();
    }

    void updateLocationText(String msg) { if (locStatusTxt != null) locStatusTxt.setText("Location: " + msg); }

    // ---------- Shared Entrance FX (PerchEntranceFx): T-Shape Spin Fly-In + petal wind vortex ----------
    private void startHeroEntrance() {
        if (glSlot == null || glScene == null || curTab != TAB_HOME) return;
        if (entranceRunning) return; // rapid double-taps: never restart or re-layout mid-flight
        int kind = PerchEntranceFx.resolveKind(
            p.getString(PerchEntranceFx.PREF_APP_ENTRANCE, PerchEntranceFx.STYLE_RANDOM),
            lastEntranceKind, entranceRng);
        if (kind < 0) {
            // Off: calm direct settle to the Home hero framing (no flight, no petals).
            positionGlSlotForTab(TAB_HOME);
            return;
        }
        entranceKind = kind;
        lastEntranceKind = kind;

        // Expand glSlot temporarily to full body stage height so flying legs & shoes are NEVER chopped!
        int sh = act.getResources().getDisplayMetrics().heightPixels;
        entranceAvailH = root.getHeight() > dp(300) ? root.getHeight() - dp(62) : Math.max(dp(440), sh - dp(100) - dp(62));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) glSlot.getLayoutParams();
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        lp.height = entranceAvailH;
        lp.topMargin = 0;
        lp.leftMargin = 0; lp.rightMargin = 0;
        glSlot.setLayoutParams(lp);
        glSlot.setTranslationX(0f);
        glSlot.setTranslationY(0f);
        glSlot.setScaleX(1f);
        glSlot.setScaleY(1f);

        entranceRunning = true;
        entranceSwitchedPose = false;
        entranceStartMs = SystemClock.uptimeMillis();
        glScene.setPose(PerchEntranceFx.flyPoseForKind(kind));
        glScene.setTransform(0.45f, 0.56f, 0.52f, 0f, 1f);
        glScene.setRotation(0.08f, 0f);

        boolean petals = p.getBoolean(PerchEntranceFx.PREF_PETALS, true);
        int pal = PerchEntranceFx.paletteForKind(kind);
        if (petals) {
            if (sakuraBack != null) sakuraBack.start(entranceStartMs, PerchEntranceFx.ENTRANCE_TOTAL_MS, pal);
            if (sakuraFront != null) sakuraFront.start(entranceStartMs, PerchEntranceFx.ENTRANCE_TOTAL_MS, pal);
        } else {
            if (sakuraBack != null) sakuraBack.stop();
            if (sakuraFront != null) sakuraFront.stop();
        }
        glSlot.removeCallbacks(entranceTick);
        glSlot.postOnAnimation(entranceTick);
    }

    private void stopHeroEntrance() {
        boolean wasRunning = entranceRunning;
        entranceRunning = false;
        if (glSlot != null) {
            glSlot.removeCallbacks(entranceTick);
            glSlot.setTranslationX(0f);
            glSlot.setTranslationY(0f);
            glSlot.setScaleX(1f);
            glSlot.setScaleY(1f);
        }
        if (sakuraBack != null) sakuraBack.stop();
        if (sakuraFront != null) sakuraFront.stop();
        if (wasRunning && curTab == TAB_HOME) positionGlSlotForTab(TAB_HOME);
    }

    private final Runnable entranceTick = new Runnable() {
        @Override public void run() {
            if (!entranceRunning || glSlot == null || glScene == null || curTab != TAB_HOME) {
                stopHeroEntrance();
                return;
            }
            long el = SystemClock.uptimeMillis() - entranceStartMs;
            if (el >= PerchEntranceFx.ENTRANCE_TOTAL_MS) {
                stopHeroEntrance();
                glScene.setRotation(0.08f, 0f);
                return;
            }
            if (el <= PerchEntranceFx.ENTRANCE_FLIGHT_MS) {
                float u = Math.min(1f, el / (float) PerchEntranceFx.ENTRANCE_FLIGHT_MS);
                float inv = 1f - u;
                float ease = 1f - inv * inv * inv;

                // Smooth blend from full-body flight (u < 0.56) -> full-body Home hero framing (ZERO cropped legs!)
                float settle = u <= 0.56f ? 0f : Math.min(1f, (u - 0.56f) / 0.44f);
                float sSmooth = settle * settle * (3f - 2f * settle);
                float aH = Math.max(dp(440), entranceAvailH);
                float slotH = Math.max(dp(260), aH - dp(204));
                float endBottomY = (dp(38) + 0.96f * slotH) / aH;
                float endHeightScale = (0.90f * slotH) / aH;

                float startX = 0.46f, startBy = 0.58f, startHs = 0.54f, startYaw = (float) (Math.PI * 3.0), bank = 0f;
                if (entranceKind == PerchEntranceFx.KIND_CORKSCREW_STAR) { // Corkscrew Star Dive from upper-right
                    startX = 0.80f; startBy = 0.54f; startHs = 0.48f; startYaw = (float) (Math.PI * 2.0);
                    bank = -0.18f * inv;
                } else if (entranceKind == PerchEntranceFx.KIND_DOUBLE_PEACE_DROP) { // Double-Peace elastic Drop-In straight from top bar
                    startX = 0.44f; startBy = 0.42f; startHs = 0.52f; startYaw = 0f;
                    float bounce = (u > 0.65f) ? (float) Math.sin((u - 0.65f) / 0.35f * Math.PI) * 0.06f : 0f;
                    startBy -= bounce;
                } else if (entranceKind == PerchEntranceFx.KIND_BALLET_PIROUETTE) { // Ballet 720-degree Pirouette
                    startX = 0.44f; startBy = 0.68f; startHs = 0.56f; startYaw = (float) (Math.PI * 4.0);
                } else if (entranceKind == PerchEntranceFx.KIND_SIDE_GLIDE) { // Side-Glide Peek-In from left
                    startX = -0.02f; startBy = 0.72f; startHs = 0.56f; startYaw = 0.85f;
                    bank = 0.14f * inv;
                }

                float cx = (startX + (0.42f - startX) * ease);
                float by = (startBy + (0.74f - startBy) * ease) * (1f - sSmooth) + endBottomY * sSmooth;
                float hs = (startHs + (0.64f - startHs) * ease) * (1f - sSmooth) + endHeightScale * sSmooth;
                glScene.setTransform(cx, by, hs, bank, 1f);

                float spinLeft = (float) Math.pow(inv, 1.85) * startYaw;
                glScene.setRotation(0.08f + spinLeft, -0.06f * inv);
                if (!entranceSwitchedPose && u >= 0.64f) {
                    entranceSwitchedPose = true;
                    glScene.setPose(poseIdForLabel(HERO_POSES[heroPoseIdx]));
                    glScene.triggerTapReaction();
                    glScene.triggerBlink();
                }
            } else {
                if (!entranceSwitchedPose) {
                    entranceSwitchedPose = true;
                    glScene.setPose(poseIdForLabel(HERO_POSES[heroPoseIdx]));
                }
                glScene.setRotation(0.08f, 0f);
            }
            if (sakuraBack != null && sakuraBack.isRunning()) sakuraBack.invalidate();
            if (sakuraFront != null && sakuraFront.isRunning()) sakuraFront.invalidate();
            glSlot.postOnAnimation(this);
        }
    };
    void onResume() {
        if (curTab == TAB_HOME || curTab == TAB_STUDIO) { glActive = true; if (glHost != null) glHost.resume(); }
        if (entranceArmed && curTab == TAB_HOME && root != null) {
            entranceArmed = false;
            root.post(this::startHeroEntrance);
        }
        refresh();
    }

    void onPause() {
        stopHeroEntrance();
        entranceArmed = true;
        glActive = false;
        if (glHost != null) glHost.pause();
    }

    void onDestroy() {
        glActive = false;
        if (glHost != null) { glHost.release(); glHost = null; }
        for (Bitmap b : new Bitmap[] { bgHomeBmp, bgStudioBmp, bgPerchBmp, thumbRoomBmp, thumbDefBmp, thumbAvaBmp }) {
            if (b != null && !b.isRecycled()) b.recycle();
        }
    }
}
