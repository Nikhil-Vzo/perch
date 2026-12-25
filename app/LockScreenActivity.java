package local.c2.perch;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.graphics.SurfaceTexture;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Interactive, non-trapping keyguard-aware 3D Lockscreen companion for ColorOS 6.
 * ColorOS keeps a separate static lock wallpaper (kwp id=2) so WallpaperService.Engine
 * never receives keyguard drags there. This optional Activity renders PerchGlScene
 * on a dedicated EGL14/Choreographer GLThread with smooth drag-to-rotate inertia,
 * living arm/waist/hair motion, tap reactions, safe non-private greetings, and
 * effortless swipe-up / button unlock (never blocks PIN/pattern/calls).
 *
 * Perch 3.15: separate lockscreen entrance animation (lockEntranceStyle) sharing the
 * 5 random full-body entrances + petal vortex (PerchEntranceFx) with the Perch app.
 */
public class LockScreenActivity extends Activity implements TextureView.SurfaceTextureListener, GlHost.Callbacks {
 static final String EXTRA_PREVIEW = "preview";
 static final long ENTRANCE_FLIGHT_MS = PerchEntranceFx.ENTRANCE_FLIGHT_MS;
 static final long ENTRANCE_TOTAL_MS = PerchEntranceFx.ENTRANCE_TOTAL_MS;
 static final float FINAL_X = 0.50f, FINAL_BY = 0.79f, FINAL_HS = 0.50f;

 private static int lastLockKind = -1;

 static String[] tapLines(String rawName) {
  String name = Rules.displayNameOr(rawName);
  return new String[] {
   "Hi, " + name + "! Ready to unlock?",
   "Ooh, spinning me around?",
   "Warm & cozy in here!",
   "Swipe up whenever you're ready!",
   "Good to see you!"
  };
 }

 private PerchGlScene scene;
 private GlHost gl;
 private TextureView textureView;
 private TextView clockView, badgeView;
 private PerchEntranceFx.VortexView vortexBack, vortexFront;
 private final Rules.InertiaYaw inertia = new Rules.InertiaYaw();
 private final Handler ui = new Handler(Looper.getMainLooper());
 private final java.util.Random entranceRng = new java.util.Random();
 private boolean previewMode = false;
 private boolean dragLockedHorizontal = false;
 private boolean unlockTriggered = false;
 private boolean entranceRunning = false;
 private boolean entranceSwitchedPose = false;
 private int entranceKind = -1;
 private long entranceStartMs = 0L;
 private float prevTouchX = 0f, prevTouchY = 0f;
 private int viewW = 720, viewH = 1560;
 private int tapIndex = 0;
 private long lastInteractMs = 0L;
 private long bubblePopAtMs = 0L;
 private long lastMinute = -1L;
 private String currentMsg = "";
 private boolean receiverRegistered = false;

 private final BroadcastReceiver closeRx = new BroadcastReceiver() {
  @Override public void onReceive(Context c, Intent i) {
   String a = i.getAction();
   if (Intent.ACTION_USER_PRESENT.equals(a) || Intent.ACTION_SCREEN_OFF.equals(a)) {
    if (!previewMode) finishCleanly();
   }
  }
 };

 private final Runnable uiTick = new Runnable() {
  @Override public void run() {
   if (isFinishing() || isDestroyed()) return;
   if (!previewMode) {
    AudioManager am = getSystemService(AudioManager.class);
    KeyguardManager km = getSystemService(KeyguardManager.class);
    if ((am != null && am.getMode() == AudioManager.MODE_RINGTONE)
      || (km != null && !km.isKeyguardLocked())) {
     finishCleanly();
     return;
    }
   }
   long ms = System.currentTimeMillis();
   if (ms / 60000L != lastMinute) {
    lastMinute = ms / 60000L;
    updateEnvAndText(ms);
   }
   // Adaptive ProMotion-like pacing: 60 fps while entrance/dragging/spinning, 30 fps calm idle.
   boolean idle30 = Main.prefs(LockScreenActivity.this).getBoolean("idle30fps", true);
   boolean busy = entranceRunning || inertia.dragging || Math.abs(inertia.yawVel) > 0.08f
     || (SystemClock.elapsedRealtime() - lastInteractMs) < 3500L;
   if (gl != null) gl.setMinFrameIntervalNs((idle30 && !busy) ? 31_000_000L : 0L);
   ui.postDelayed(this, 500L);
  }
 };

 // ---------- Perch 3.15: separate lockscreen entrance animation ----------
 private final Runnable entranceTick = new Runnable() {
  @Override public void run() {
   if (!entranceRunning || scene == null || isFinishing()) return;
   long el = SystemClock.uptimeMillis() - entranceStartMs;
   if (el >= ENTRANCE_TOTAL_MS) {
    finishEntrance();
    return;
   }
   if (el <= ENTRANCE_FLIGHT_MS) {
    float u = Math.min(1f, el / (float) ENTRANCE_FLIGHT_MS);
    float inv = 1f - u;
    float ease = 1f - inv * inv * inv;

    float startX = 0.46f, startBy = 0.58f, startHs = 0.54f;
    float startYaw = (float) (Math.PI * 3.0), bank = 0f;
    if (entranceKind == PerchEntranceFx.KIND_CORKSCREW_STAR) {
     startX = 0.80f; startBy = 0.54f; startHs = 0.48f;
     startYaw = (float) (Math.PI * 2.0);
     bank = -0.18f * inv;
    } else if (entranceKind == PerchEntranceFx.KIND_DOUBLE_PEACE_DROP) {
     startX = 0.44f; startBy = 0.42f; startHs = 0.52f; startYaw = 0f;
     float bounce = (u > 0.65f) ? (float) Math.sin((u - 0.65f) / 0.35f * Math.PI) * 0.06f : 0f;
     startBy -= bounce;
    } else if (entranceKind == PerchEntranceFx.KIND_BALLET_PIROUETTE) {
     startX = 0.44f; startBy = 0.68f; startHs = 0.56f;
     startYaw = (float) (Math.PI * 4.0);
    } else if (entranceKind == PerchEntranceFx.KIND_SIDE_GLIDE) {
     startX = -0.02f; startBy = 0.72f; startHs = 0.56f;
     startYaw = 0.85f; bank = 0.14f * inv;
    }

    float cx = startX + (FINAL_X - startX) * ease;
    float by = startBy + (FINAL_BY - startBy) * ease;
    float hs = startHs + (FINAL_HS - startHs) * ease;
    scene.setTransform(cx, by, hs, bank, 1f);
    float spinLeft = (float) Math.pow(inv, 1.85) * startYaw;
    scene.setRotation(spinLeft, -0.06f * inv);
    if (!entranceSwitchedPose && u >= 0.64f) {
     entranceSwitchedPose = true;
     scene.setPose(Main.livePoseFor(LockScreenActivity.this, Main.livePlugged, false, false));
     scene.triggerTapReaction();
     scene.triggerBlink();
    }
   } else {
    if (!entranceSwitchedPose) {
     entranceSwitchedPose = true;
     scene.setPose(Main.livePoseFor(LockScreenActivity.this, Main.livePlugged, false, false));
    }
    scene.setTransform(FINAL_X, FINAL_BY, FINAL_HS, 0f, 1f);
    scene.setRotation(0f, 0f);
   }
   if (vortexBack != null && vortexBack.isRunning()) vortexBack.invalidate();
   if (vortexFront != null && vortexFront.isRunning()) vortexFront.invalidate();
   if (textureView != null) textureView.postOnAnimation(this);
  }
 };

 private void startLockEntrance() {
  if (scene == null || entranceRunning) return;
  String style = Main.prefs(this).getString("lockEntranceStyle", "Random");
  int kind = PerchEntranceFx.resolveKind(style, lastLockKind, entranceRng);
  if (previewMode && kind < 0) kind = PerchEntranceFx.resolveKind(PerchEntranceFx.STYLE_RANDOM, lastLockKind, entranceRng);
  if (kind < 0 || (!Main.prefs(this).getBoolean("lockInteractive", true) && !previewMode)) {
   stopLockEntrance(true);
   return;
  }
  lastLockKind = kind;
  entranceKind = kind;
  entranceSwitchedPose = false;
  entranceRunning = true;
  entranceStartMs = SystemClock.uptimeMillis();

  boolean petals = Main.prefs(this).getBoolean("entrancePetals", true) || previewMode;
  int pal = PerchEntranceFx.paletteForKind(kind);
  if (petals) {
   if (vortexBack != null) vortexBack.start(entranceStartMs, ENTRANCE_TOTAL_MS, pal);
   if (vortexFront != null) vortexFront.start(entranceStartMs, ENTRANCE_TOTAL_MS, pal);
  } else {
   if (vortexBack != null) vortexBack.stop();
   if (vortexFront != null) vortexFront.stop();
  }
  scene.setPose(PerchEntranceFx.flyPoseForKind(kind));
  scene.setTransform(0.46f, 0.58f, 0.54f, 0f, 1f);
  scene.setRotation((float) (Math.PI * 3.0), 0f);
  if (gl != null) gl.setMinFrameIntervalNs(0L);
  if (textureView != null) {
   textureView.removeCallbacks(entranceTick);
   textureView.postOnAnimation(entranceTick);
  }
 }

 private void finishEntrance() {
  entranceRunning = false;
  if (textureView != null) textureView.removeCallbacks(entranceTick);
  if (vortexBack != null) vortexBack.stop();
  if (vortexFront != null) vortexFront.stop();
  if (scene != null) {
   scene.setTransform(FINAL_X, FINAL_BY, FINAL_HS, 0f, 1f);
   scene.setRotation(0f, 0f);
   updateEnvAndText(System.currentTimeMillis());
  }
  ui.removeCallbacks(uiTick);
  ui.post(uiTick);
 }

 private void stopLockEntrance(boolean resetPose) {
  entranceRunning = false;
  if (textureView != null) textureView.removeCallbacks(entranceTick);
  if (vortexBack != null) vortexBack.stop();
  if (vortexFront != null) vortexFront.stop();
  if (resetPose && scene != null) {
   scene.setTransform(FINAL_X, FINAL_BY, FINAL_HS, 0f, 1f);
   scene.setRotation(0f, 0f);
   scene.setPose(Main.livePoseFor(this, Main.livePlugged, false, false));
  }
 }

 @Override protected void onCreate(Bundle savedInstanceState) {
  super.onCreate(savedInstanceState);
  previewMode = getIntent() != null && getIntent().getBooleanExtra(EXTRA_PREVIEW, false);

  Window win = getWindow();
  win.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
  win.setStatusBarColor(Color.TRANSPARENT);
  win.setBackgroundDrawableResource(android.R.color.transparent);
  WindowManager.LayoutParams lp = win.getAttributes();
  if (Build.VERSION.SDK_INT >= 28) {
   lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
  }
  win.setAttributes(lp);
  win.getDecorView().setSystemUiVisibility(
   View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
  );
  if (Build.VERSION.SDK_INT >= 27) {
   setShowWhenLocked(true);
  }

  FrameLayout root = new FrameLayout(this);
  root.setBackgroundColor(0xfffff6e3);

  // 3D-layered entrance petals/wind: back layer sits behind Perch, front layer swirls over everything
  // (100% touch-transparent, auto View.GONE at rest -> 0% CPU).
  vortexBack = new PerchEntranceFx.VortexView(this, false);
  root.addView(vortexBack, new FrameLayout.LayoutParams(-1, -1));

  textureView = new TextureView(this);
  textureView.setOpaque(false);
  textureView.setSurfaceTextureListener(this);
  root.addView(textureView, new FrameLayout.LayoutParams(-1, -1));

  // Status-bar clearance: under wm overscan 0,200,0,0, Activity y=0 is physical y=200.
  // Status bar occupies Activity y=0..56 (physical 200..256), so dp(40) (~80px) lands at physical y=280.
  int topSafe = dp(40);
  badgeView = new TextView(this);
  badgeView.setText(previewMode ? "Interactive Preview · Drag to spin" : "Locked");
  badgeView.setTextColor(0xff735e86);
  badgeView.setTextSize(13f);
  badgeView.setTypeface(Typeface.DEFAULT_BOLD);
  badgeView.setShadowLayer(4f, 0f, 1f, 0x66ffffff);
  FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
  blp.setMargins(dp(20), topSafe, 0, 0);
  root.addView(badgeView, blp);

  clockView = new TextView(this);
  clockView.setText(Rules.clock(System.currentTimeMillis()));
  clockView.setTextColor(0xff3b2c44);
  clockView.setTextSize(18f);
  clockView.setTypeface(Typeface.DEFAULT_BOLD);
  clockView.setShadowLayer(4f, 0f, 1f, 0x66ffffff);
  FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
  clp.setMargins(0, topSafe - dp(2), dp(20), 0);
  root.addView(clockView, clp);

  // Sleek non-intrusive bottom unlock pill (zero obstruction, never traps user)
  TextView unlockPill = new TextView(this);
  unlockPill.setText(previewMode ? "Tap or swipe up to close preview" : "Swipe up or tap to unlock");
  unlockPill.setTextColor(0xff3b2c44);
  unlockPill.setTextSize(14f);
  unlockPill.setTypeface(Typeface.DEFAULT_BOLD);
  unlockPill.setGravity(Gravity.CENTER);
  unlockPill.setPadding(dp(22), dp(11), dp(22), dp(11));
  GradientDrawable pillBg = new GradientDrawable();
  pillBg.setColor(0xdcfffdf8);
  pillBg.setCornerRadius(dp(24));
  pillBg.setStroke(dp(2), 0xffb59ace);
  unlockPill.setBackground(pillBg);
  unlockPill.setElevation(dp(4));
  unlockPill.setOnClickListener(new View.OnClickListener() {
   @Override public void onClick(View v) { unlockAndFinish(); }
  });
  unlockPill.setOnTouchListener(new View.OnTouchListener() {
   float downY = 0f;
   @Override public boolean onTouch(View v, MotionEvent ev) {
    if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) downY = ev.getRawY();
    else if (ev.getActionMasked() == MotionEvent.ACTION_MOVE && ev.getRawY() - downY < -dp(28)) {
     unlockAndFinish();
     return true;
    }
    return false;
   }
  });
  FrameLayout.LayoutParams ulp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
  ulp.setMargins(dp(16), 0, dp(16), dp(24));
  root.addView(unlockPill, ulp);

  vortexFront = new PerchEntranceFx.VortexView(this, true);
  root.addView(vortexFront, new FrameLayout.LayoutParams(-1, -1));

  setContentView(root);

  scene = new PerchGlScene(this);
  scene.setDrawBackdrop(true);
  // Framed for overscanned 720x1360 Activity viewport: clears bubble above & unlock pill below!
  scene.setTransform(FINAL_X, FINAL_BY, FINAL_HS, 0f, 1f);
  scene.setRotation(0f, 0f);
  gl = new GlHost("PerchLockGL", Process.THREAD_PRIORITY_DISPLAY, false, this);

  currentMsg = Rules.safeLockGreeting(System.currentTimeMillis(), Main.prefs(this).getString("lockName", "Friend"));
  bubblePopAtMs = SystemClock.elapsedRealtime();
  updateEnvAndText(System.currentTimeMillis());

  IntentFilter f = new IntentFilter();
  f.addAction(Intent.ACTION_USER_PRESENT);
  f.addAction(Intent.ACTION_SCREEN_OFF);
  registerReceiver(closeRx, f);
  receiverRegistered = true;
 }

 private int dp(int n) {
  return (int) (n * getResources().getDisplayMetrics().density + 0.5f);
 }

 private void updateEnvAndText(long ms) {
  boolean classicCream = Main.prefs(this).getBoolean("classicCream", true);
  String env = Rules.envKey(ms, !Main.liveSubject.isEmpty());
  if ("study".equals(env) && !classicCream && Rules.seamlessDark(ms, true)) env = "study_night";
  else if ("night".equals(env) && classicCream) env = "evening";
  int[] pal = Rules.envPalette(env);
  boolean isNight = "night".equals(env) || "study_night".equals(env);
  if (clockView != null) {
   clockView.setText(Rules.clock(ms));
   clockView.setTextColor(pal[3]);
  }
  if (badgeView != null) {
   badgeView.setTextColor(pal[4]);
  }
  if (scene != null) {
   scene.setCharacter(Main.activeCharacterId(this));
   scene.setEnvironment(pal[0], pal[1], pal[2], isNight, Main.livePlugged, true, 0f);
   scene.setLipSyncEnabled(Main.prefs(this).getBoolean("lipSync", true));
   scene.setEnergy(Main.energyMult(Main.prefs(this).getString("animEnergy", "Lively")));
   if (!entranceRunning) scene.setPose(Main.livePoseFor(this, Main.livePlugged, false, false));
   boolean bubble = Main.prefs(this).getBoolean("lockBubble", true);
   scene.setBubbleText(bubble ? currentMsg : "", 1f, 1f);
  }
 }

 @Override public boolean onTouchEvent(MotionEvent ev) {
  if (ev == null || unlockTriggered) return true;
  int action = ev.getActionMasked();
  float x = ev.getX();
  float y = ev.getY();
  long t = SystemClock.elapsedRealtime();
  float w = Math.max(1f, textureView != null ? textureView.getWidth() : viewW);
  float h = Math.max(1f, textureView != null ? textureView.getHeight() : viewH);

  switch (action) {
   case MotionEvent.ACTION_DOWN:
    lastInteractMs = t;
    dragLockedHorizontal = false;
    prevTouchX = x;
    prevTouchY = y;
    inertia.beginDrag(x, y, t);
    if (gl != null) gl.setMinFrameIntervalNs(0L);
    if (scene != null) scene.setGazeTarget(Rules.clamp(x / w, 0f, 1f), Rules.clamp(y / h, 0f, 1f), 0.7f);
    return true;

   case MotionEvent.ACTION_MOVE: {
    lastInteractMs = t;
    float totalDx = x - inertia.downX;
    float totalDy = y - inertia.downY;
    // Allow natural slightly-curved upward swipes to unlock effortlessly without getting locked into spin!
    if (totalDy < -dp(42) && Math.abs(totalDy) > Math.abs(totalDx) * 1.05f) {
     inertia.cancelDrag();
     unlockAndFinish();
     return true;
    }
    if (!dragLockedHorizontal && Math.abs(totalDx) > dp(28) && Math.abs(totalDx) > Math.abs(totalDy) * 1.8f) {
     dragLockedHorizontal = true;
    }
    if (!dragLockedHorizontal) return true;
    float dx = x - prevTouchX;
    float dy = y - prevTouchY;
    prevTouchX = x;
    prevTouchY = y;
    inertia.moveDrag(x, y, w, h, t);
    if (scene != null) {
     float dYaw = dx * (float) (Math.PI * 2.4) / w;
     float dPitch = dy * (0.65f / h);
     scene.addDragDelta(dYaw, dPitch);
     scene.setGazeTarget(Rules.clamp(x / w, 0f, 1f), Rules.clamp(y / h, 0f, 1f), 0.85f);
    }
    return true;
   }

   case MotionEvent.ACTION_UP:
   case MotionEvent.ACTION_CANCEL: {
    lastInteractMs = t;
    boolean tapped = (action == MotionEvent.ACTION_UP) && inertia.endDrag(x, y, t);
    if (tapped) {
     String[] lines = tapLines(Main.prefs(this).getString("lockName", "Friend"));
     currentMsg = lines[tapIndex % lines.length];
     tapIndex++;
     bubblePopAtMs = t;
     if (scene != null) {
      scene.triggerTapReaction();
      if (Main.prefs(this).getBoolean("lockBubble", true)) scene.setBubbleText(currentMsg, 1f, 0.35f);
     }
    } else if (scene != null) {
     scene.fling(inertia.yawVel, 0f);
     scene.setGazeTarget(0.5f, 0.4f, 0f);
    }
    return true;
   }
  }
  return super.onTouchEvent(ev);
 }

 private void unlockAndFinish() {
  if (unlockTriggered) return;
  unlockTriggered = true;
  if (!previewMode) {
   KeyguardManager km = getSystemService(KeyguardManager.class);
   if (km != null && km.isKeyguardLocked()) {
    try {
     km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
      @Override public void onDismissSucceeded() { finishCleanly(); }
      @Override public void onDismissCancelled() { unlockTriggered = false; }
      @Override public void onDismissError() { finishCleanly(); }
     });
     return;
    } catch (RuntimeException ignored) {}
   }
  }
  finishCleanly();
 }

 private void finishCleanly() {
  stopLockEntrance(false);
  finish();
  overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
 }

 @Override public void onBackPressed() {
  finishCleanly();
 }

 @Override protected void onResume() {
  super.onResume();
  if (!previewMode) {
   KeyguardManager km = getSystemService(KeyguardManager.class);
   if (km != null && !km.isKeyguardLocked()) {
    finishCleanly();
    return;
   }
  }
  Main.liveLockActivityVisible = true;
  Main.Stage st = Main.stageInstance;
  if (st != null) st.onLockOverlayVisibilityChanged(true);
  if (gl != null) gl.resume();
  if (!entranceRunning) startLockEntrance();
  ui.removeCallbacks(uiTick);
  ui.post(uiTick);
 }

 @Override protected void onPause() {
  ui.removeCallbacks(uiTick);
  stopLockEntrance(true);
  Main.liveLockActivityVisible = false;
  Main.Stage st = Main.stageInstance;
  if (st != null) st.onLockOverlayVisibilityChanged(false);
  if (gl != null) gl.pause();
  super.onPause();
 }

 @Override protected void onDestroy() {
  ui.removeCallbacksAndMessages(null);
  stopLockEntrance(false);
  Main.liveLockActivityVisible = false;
  Main.Stage st = Main.stageInstance;
  if (st != null) st.onLockOverlayVisibilityChanged(false);
  if (receiverRegistered) {
   try { unregisterReceiver(closeRx); } catch (IllegalArgumentException ignored) {}
   receiverRegistered = false;
  }
  if (gl != null) { gl.release(); gl = null; }
  super.onDestroy();
 }

 @Override public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
  viewW = Math.max(1, width);
  viewH = Math.max(1, height);
  if (gl != null) { gl.setSurfaceTexture(surface, viewW, viewH); gl.resume(); }
 }

 @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
  viewW = Math.max(1, width);
  viewH = Math.max(1, height);
  if (gl != null) gl.setSurfaceTexture(surface, viewW, viewH);
 }

 @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
  if (gl != null) gl.surfaceDestroyed();
  return true;
 }

 @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) {}

 @Override public void onGlCreated(int width, int height) {
  if (scene != null) scene.onSurfaceCreated(width, height);
  ui.post(new Runnable() {
   @Override public void run() {
    if (!isFinishing() && !isDestroyed() && !entranceRunning) startLockEntrance();
   }
  });
 }

 @Override public void onGlResized(int width, int height) {
  if (scene != null) scene.onSurfaceChanged(width, height);
 }

 @Override public void onGlFrame(float dtSec, float timeSec) {
  inertia.step(dtSec);
  if (scene != null) {
   long bubbleAge = SystemClock.elapsedRealtime() - bubblePopAtMs;
   float pop = bubbleAge >= 0L && bubbleAge < 340L ? Rules.easeOutBack(bubbleAge / 340f) : 1f;
   boolean bubble = Main.prefs(this).getBoolean("lockBubble", true);
   scene.setCharacter(Main.activeCharacterId(this));
   scene.setBubbleText(bubble ? currentMsg : "", 1f, pop);
   scene.onFrame(dtSec, timeSec);
  }
 }

 @Override public void onGlDestroyed() {
  if (scene != null) scene.onDestroy();
 }
}
