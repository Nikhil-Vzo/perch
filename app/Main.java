package local.c2.perch;

import android.app.*;
import android.app.usage.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.*;
import android.hardware.camera2.CameraManager;
import android.location.*;
import android.media.AudioManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.*;
import android.os.storage.StorageManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.service.wallpaper.WallpaperService;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.*;
import org.json.*;

public class Main extends Activity {
 static final String PLAN = "1234567 21:00 23:00 Java + DSA";
 static final String PK = "local.c2.perch";
 static long lastOpenCmd = 0;
 static SharedPreferences prefs(Context c) { return c.getSharedPreferences("perch", 0); }
 static String serviceState = "Stopped";

 // Thread-safe in-process bridge between Stage, HomeWall, PerchWatch, and FlyGlOverlay.
 static final Object SM_LOCK = new Object();
 static final Rules.TransitionMachine stateMachine = new Rules.TransitionMachine();
 static final Rules.StripSlot sharedStripSlot = new Rules.StripSlot();

 static volatile String livePose = "idle", liveText = "", liveSubject = "";
 static volatile long liveStarted = 0, liveJumpAt = 0, liveEnterAt = 0;
 static volatile boolean livePlugged = false, liveWallVisible = false, liveKeyguard = false, livePaused = false;
 static volatile boolean liveLockActivityVisible = false;
 static volatile boolean livePerchAppVisible = false;
 static volatile boolean liveDrawerOpen = false;
 static volatile boolean liveFlyOverlayActive = false;
 static volatile float liveFlyStripAlpha = 1f;
 static volatile int liveBattery = -1;
 static volatile int liveScreenW = 720, liveScreenH = 1560;
 static volatile HomeWall.HomeEngine wallEngine;
 static volatile Stage stageInstance;
 static volatile String pendingThreatKind = "", pendingThreatApp = "";
 static volatile String liveEventPose = "";
 static volatile long liveEventPoseUntilMs = 0L;

 static final String[] CHARACTERS = { "Default (Cream Tee)", "AvatarSample A (Cardigan)" };
 static String characterId(String label) {
  return "AvatarSample A (Cardigan)".equals(label) ? PerchGlScene.CHAR_AVATAR_A : PerchGlScene.CHAR_COMPANION;
 }
 static String activeCharacterId(Context c) {
  return characterId(prefs(c).getString("character", CHARACTERS[0]));
 }

 static final String[] HOME_POSES = {
  "Auto", "Double Peace", "Wink + Waist", "Hands on Waist", "Peace", "Standing", "A-Shape", "T-Shape", "Walk", "Typing", "Rumba", "Hip-Hop", "Wave", "Happy", "Think", "Clap", "Relax", "Nap"
 };
 static final String[] EVENT_POSES = { "Auto", "Double Peace", "Wink + Waist", "Peace", "Wave", "Happy", "Typing", "Rumba", "Hip-Hop", "Walk", "Clap", "Wink" };
 static final String[] ENERGY_MODES = { "Calm", "Lively", "Party" };

 static String poseId(String label) {
  if (label == null) return "";
  switch (label) {
   case "Double Peace": return "doublepeace";
   case "Wink + Waist": return "wink_waist";
   case "Hands on Waist": return "waist";
   case "Standing": return "standing";
   case "Peace": return "peace";
   case "A-Shape": return "ashape";
   case "T-Shape": return "tshape";
   case "Walk": return "walk";
   case "Typing": return "typing";
   case "Rumba": return "rumba";
   case "Hip-Hop": return "hiphop";
   case "Wave": return "wave";
   case "Happy": return "happy";
   case "Think": return "think";
   case "Clap": return "clap";
   case "Relax": return "relax";
   case "Wink": return "wink";
   case "Nap": return "nap";
   default: return "";
  }
 }

 static float energyMult(String mode) {
  if ("Calm".equals(mode)) return 0.62f;
  if ("Party".equals(mode)) return 1.38f;
  return 1.0f;
 }

 static String livePoseFor(Context c, boolean plugged, boolean msgEvent, boolean callEvent) {
  SharedPreferences sp = prefs(c);
  if (callEvent) {
   String id = poseId(sp.getString("animCall", "Wave"));
   if (!id.isEmpty()) return id;
   return "wink";
  }
  if (msgEvent) {
   String id = poseId(sp.getString("animMessage", "Peace"));
   if (!id.isEmpty()) return id;
   return "wave";
  }
  long t = SystemClock.elapsedRealtime();
  if (t < liveEventPoseUntilMs && !liveEventPose.isEmpty()) return liveEventPose;
  String homeId = poseId(sp.getString("homePose", "Auto"));
  if (!homeId.isEmpty()) return homeId;
  if (plugged) {
   String chId = poseId(sp.getString("animCharging", "Happy"));
   if (!chId.isEmpty()) return chId;
   return "happy";
  }
  return Rules.homePose(livePose);
 }

 static void triggerEventPose(Context c, String prefKey, String fallback, long durMs) {
  String id = poseId(prefs(c).getString(prefKey, fallback));
  if (id.isEmpty()) id = poseId(fallback);
  if (id.isEmpty()) id = "wave";
  liveEventPose = id;
  liveEventPoseUntilMs = SystemClock.elapsedRealtime() + durMs;
 }
 static volatile long liveBubbleAt = 0;
 static volatile String liveLastBubbleMsg = "";

 static boolean isOnHomeState() {
  synchronized (SM_LOCK) {
   Rules.PerchState s = stateMachine.state;
   return s == Rules.PerchState.HOME || s == Rules.PerchState.DRAWER || s == Rules.PerchState.FLY_TO_HOME;
  }
 }

 static void updateStripSlotFromPrefs(Context c) {
  SharedPreferences sp = prefs(c);
  synchronized (SM_LOCK) {
   sharedStripSlot.compute(liveScreenW, 200, sp.getInt("size", 98), sp.getInt("x", 4), sp.getInt("y", 100));
  }
 }

 static void drawSparkleReusable(Canvas c, Paint p, Path path, float x, float y, float r, int color) {
  p.setStyle(Paint.Style.FILL);
  p.setShader(null);
  p.setColor(color);
  float k = r * 0.26f;
  path.rewind();
  path.moveTo(x, y - r);
  path.quadTo(x + k, y - k, x + r, y);
  path.quadTo(x + k, y + k, x, y + r);
  path.quadTo(x - k, y + k, x - r, y);
  path.quadTo(x - k, y - k, x, y - r);
  path.close();
  c.drawPath(path, p);
 }

 static boolean isWallActive(Context c) {
  try {
   WallpaperInfo wi = WallpaperManager.getInstance(c).getWallpaperInfo();
   return wi != null && PK.equals(wi.getPackageName());
  } catch (RuntimeException e) { return false; }
 }

 static void notifyWall() {
  HomeWall.HomeEngine e = wallEngine;
  if (e != null) e.syncStateFromBridge();
 }

 static void triggerJumpDown() {
  liveJumpAt = SystemClock.elapsedRealtime();
  HomeWall.HomeEngine e = wallEngine;
  if (e != null) e.triggerReturnFlight();
 }

 static void dispatch(Context c, Intent intent) {
  if (!prefs(c).getBoolean("enabled", false) || !Settings.canDrawOverlays(c)) return;
  try { c.startForegroundService(intent); }
  catch (SecurityException | IllegalStateException e) {
   serviceState = "Start blocked · tap Start";
   android.util.Log.w("Perch", "Service start blocked", e);
  }
 }

 static void launch(Context c, String pose) {
  dispatch(c, new Intent(c, Stage.class).putExtra("pose", pose));
 }

 static void hint(Context c, String cmd) {
  if (!prefs(c).getBoolean("enabled", false) || !Settings.canDrawOverlays(c)) return;
  try { c.startForegroundService(new Intent(c, Stage.class).putExtra("cmd", cmd)); }
  catch (SecurityException | IllegalStateException e) { android.util.Log.w("Perch", "Hint blocked", e); }
 }

 static void pause(Context c) {
  livePaused = true;
  prefs(c).edit().putBoolean("enabled", false).apply();
  c.stopService(new Intent(c, Stage.class));
  notifyWall();
 }

 public static class Pause extends BroadcastReceiver {
  public void onReceive(Context c, Intent i) { pause(c); }
 }

 public static class Boot extends BroadcastReceiver {
  public void onReceive(Context c, Intent i) {
   String a = i == null ? null : i.getAction();
   if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(a) || "android.intent.action.QUICKBOOT_POWERON".equals(a)) launch(c, "boot");
   else if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) launch(c, "");
   else if (Intent.ACTION_USER_PRESENT.equals(a)) launch(c, "");
  }
 }

 // Root watchdog (98-perch-guard.sh) broadcasts kill attempts; other apps could spoof only a cosmetic reaction.
 public static class Threat extends BroadcastReceiver {
  public void onReceive(Context c, Intent i) {
   if (i == null) return;
   if ("local.c2.perch.THREAT".equals(i.getAction())) onThreatEvent(i.getStringExtra("kind"), i.getStringExtra("app"));
  }
 }

 // Thread-safe bridge from NotifyListener / PerchA11y / guard broadcast to Stage (same process, RAM only).
 static void onNotificationEvent(final String kind, final String app, final String contact) {
  final Stage st = stageInstance;
  if (st == null || st.handler == null) return;
  st.handler.post(() -> st.handleSocial(kind, app, contact));
 }
 static void onTypingEvent(final String key) {
  final Stage st = stageInstance;
  if (st == null || st.handler == null) return;
  st.handler.post(() -> st.handleTyping(key));
 }
 static void onKeystrokePulse() {
  final Stage st = stageInstance;
  if (st == null || st.handler == null) return;
  st.handler.post(() -> { if (st.peekHands != null) st.peekHands.onKeystroke(); });
 }
 static void onThreatEvent(final String kind, final String app) {
  final Stage st = stageInstance;
  if (st == null || st.handler == null) {
   if (kind != null && !kind.isEmpty()) { pendingThreatKind = kind; pendingThreatApp = app == null ? "" : app; }
   return;
  }
  st.handler.post(() -> st.handleThreat(kind, app, ""));
 }
 static boolean notificationAccessEnabled(Context c) {
  try {
   String s = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
   return s != null && (s.contains(PK + "/" + NotifyListener.class.getName()) || s.contains(PK + "/.NotifyListener"));
  } catch (RuntimeException e) { return false; }
 }
 static boolean typingAccessEnabled(Context c) {
  try {
   String s = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
   return s != null && (s.contains(PK + "/" + PerchA11y.class.getName()) || s.contains(PK + "/.PerchA11y"));
  } catch (RuntimeException e) { return false; }
 }

 SharedPreferences p; LinearLayout box; TextView status, locStatus, wallStatus, privStatus;
 PerchStudioUi studioUi;
 LocationManager locMgr; LocationListener locListener; Handler uiHandler = new Handler();
 Runnable locTimeout = () -> stopLocation("Location timed out");
 static final int REQ_LOC = 42;
 static final int REQ_PHOTOS = 43;

 int dp(int n) { return (int) (n * getResources().getDisplayMetrics().density); }

 TextView label(String t, int size) {
  TextView l = new TextView(this); l.setText(t); l.setTextColor(0xff33294c); l.setTextSize(size); l.setPadding(0, dp(9), 0, dp(6)); box.addView(l); return l;
 }

 void button(LinearLayout row, String t, View.OnClickListener f) {
  Button b = new Button(this); b.setText(t); b.setAllCaps(false); b.setOnClickListener(f); b.setTextColor(0xff432c74);
  row.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
 }

 LinearLayout row() { LinearLayout r = new LinearLayout(this); box.addView(r); return r; }

 void toggle(final String key, String title, boolean def) {
  Switch s = new Switch(this); s.setText(title); s.setTextColor(0xff33294c); s.setTextSize(16); s.setMinHeight(dp(49)); s.setChecked(p.getBoolean(key, def)); box.addView(s);
  s.setOnCheckedChangeListener((b, v) -> {
   p.edit().putBoolean(key, v).apply();
   updateStripSlotFromPrefs(this);
   launch(this, "");
   notifyWall();
   if (key.equals("chatter") && !v) hint(this, "chatterOff");
  });
 }

 void picker(final String key, String title, final String[] options, final String def) {
  label(title, 15);
  Spinner sp = new Spinner(this);
  ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, options);
  sp.setAdapter(ad);
  String cur = p.getString(key, def);
  int sel = 0;
  for (int i = 0; i < options.length; i++) if (options[i].equals(cur)) { sel = i; break; }
  sp.setSelection(sel);
  sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
   boolean init = true;
   @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
    if (init) { init = false; return; }
    String choice = options[pos];
    p.edit().putString(key, choice).apply();
    if ("homePose".equals(key)) { liveEventPose = ""; liveEventPoseUntilMs = 0L; }
    if ("character".equals(key)) {
     final Stage st = stageInstance;
     final String cid = characterId(choice);
     if (st != null && st.handler != null) st.handler.post(() -> { if (st.peekHands != null) st.peekHands.setCharacter(cid); });
    }
    Toast.makeText(Main.this, title + ": " + choice, Toast.LENGTH_SHORT).show();
   }
   @Override public void onNothingSelected(AdapterView<?> parent) {}
  });
  box.addView(sp);
 }

 void slider(final String key, String title, int initial, int max, int min, String unit) {
  TextView l = label(title + "   " + p.getInt(key, initial) + unit, 15);
  SeekBar s = new SeekBar(this); s.setMax(max - min); s.setProgress(p.getInt(key, initial) - min); box.addView(s);
  final int[] dragStart = { p.getInt(key, initial) };
  s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
   public void onProgressChanged(SeekBar b, int v, boolean u) {
    l.setText(title + "   " + (v + min) + unit);
    p.edit().putInt(key, v + min).apply();
    updateStripSlotFromPrefs(Main.this);
   }
   public void onStartTrackingTouch(SeekBar b) { dragStart[0] = p.getInt(key, initial); }
   public void onStopTrackingTouch(SeekBar b) {
    int nowVal = p.getInt(key, initial);
    updateStripSlotFromPrefs(Main.this);
    launch(Main.this, "");
    if (nowVal != dragStart[0]) {
     if (key.equals("size")) hint(Main.this, nowVal > dragStart[0] ? "sizeUp" : "sizeDown");
     else if (key.equals("y")) hint(Main.this, nowVal > dragStart[0] ? "moveDown" : "moveUp");
     else if (key.equals("x")) hint(Main.this, nowVal > dragStart[0] ? "moveRight" : "moveLeft");
    }
   }
  });
 }

 void start(String pose) {
  if (!Settings.canDrawOverlays(this)) {
   try { startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + PK)), 17); }
   catch (ActivityNotFoundException e) { Toast.makeText(this, "Allow Perch to display over other apps in Settings", Toast.LENGTH_LONG).show(); }
   return;
  }
  p.edit().putBoolean("enabled", true).apply();
  livePaused = false;
  updateStripSlotFromPrefs(this);
  launch(this, pose);
  refresh();
  notifyWall();
 }

 protected void onActivityResult(int request, int result, Intent data) {
  super.onActivityResult(request, result, data);
  if (request == 17 && Settings.canDrawOverlays(this)) start("happy");
 }

 void refresh() {
  if (studioUi != null) { studioUi.refresh(); return; }
  boolean usage = getSystemService(AppOpsManager.class).checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), PK) == 0;
  status.setText((!Settings.canDrawOverlays(this) ? "Overlay permission needed" : p.getBoolean("enabled", false) ? serviceState : "Paused") + "   ·   App access " + (usage ? "available" : "off"));
  if (wallStatus != null) wallStatus.setText("Live wallpaper: " + (isWallActive(this) ? "Active (Living 3D Home ON)" : "Not set — tap below to enable"));
  if (privStatus != null) privStatus.setText("Message/call access: " + (notificationAccessEnabled(this) ? "granted" : "not granted") + "   ·   Typing access: " + (typingAccessEnabled(this) ? "granted" : "not granted"));
 }

 void stopLocation(String msg) {
  uiHandler.removeCallbacks(locTimeout);
  if (locMgr != null && locListener != null) { try { locMgr.removeUpdates(locListener); } catch (SecurityException ignored) {} }
  locListener = null;
  if (locStatus != null) locStatus.setText("Location: " + msg);
  if (studioUi != null) studioUi.updateLocationText(msg);
 }

 void checkLocation() {
  if (checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
   requestPermissions(new String[] { android.Manifest.permission.ACCESS_COARSE_LOCATION }, REQ_LOC); return;
  }
  locMgr = getSystemService(LocationManager.class);
  if (locMgr == null || !locMgr.isLocationEnabled()) { stopLocation("Off (enable GPS/Location in Settings)"); return; }
  Location last = null;
  try { last = locMgr.getLastKnownLocation(LocationManager.NETWORK_PROVIDER); } catch (SecurityException | IllegalArgumentException ignored) {}
  long now = System.currentTimeMillis();
  if (last != null && Rules.locationFresh(last.getTime(), now)) {
   stopLocation("Coarse fix ready (not stored or shown on strip)"); return;
  }
  stopLocation("Checking once (coarse, max 8 s)...");
  locListener = new LocationListener() {
   public void onLocationChanged(Location l) { if (locListener != this) return; stopLocation("Coarse fix ready (not stored or shown on strip)"); }
   public void onStatusChanged(String pr, int st, Bundle ex) {}
   public void onProviderEnabled(String pr) {}
   public void onProviderDisabled(String pr) { if (locListener != this) return; stopLocation("Provider disabled"); }
  };
  try {
   if (!locMgr.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) { stopLocation("No coarse provider available"); return; }
   locMgr.requestSingleUpdate(LocationManager.NETWORK_PROVIDER, locListener, Looper.getMainLooper());
   uiHandler.postDelayed(locTimeout, 8000);
  } catch (SecurityException e) { stopLocation("Permission denied"); }
  catch (IllegalArgumentException e) { stopLocation("No provider available"); }
 }

 public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
  super.onRequestPermissionsResult(code, perms, res);
  if (code == REQ_LOC) {
   if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) checkLocation();
   else stopLocation("Permission denied (normal Perch works fine)");
  } else if (code == REQ_PHOTOS && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {
   launch(this, "");
  }
 }

 final Runnable statusCheck = new Runnable() {
  public void run() { refresh(); uiHandler.postDelayed(this, 2000); }
 };

 protected void onPause() {
  livePerchAppVisible = false;
  Stage stClose = stageInstance;
  if (stClose != null) stClose.onPerchAppVisibilityChanged(false);
  uiHandler.removeCallbacks(statusCheck);
  if (studioUi != null) studioUi.onPause();
  super.onPause();
  if (locListener != null) stopLocation("Cancelled (app left foreground)");
 }

 protected void onResume() {
  super.onResume();
  livePerchAppVisible = true;
  Stage stOpen = stageInstance;
  if (stOpen != null) stOpen.onPerchAppVisibilityChanged(true);
  if (serviceState.equals("Stopped")) launch(this, "");
  long t = SystemClock.elapsedRealtime();
  if (serviceState.equals("Running") && t - lastOpenCmd > 90000) { lastOpenCmd = t; hint(this, "open"); }
  if (studioUi != null) studioUi.onResume();
  statusCheck.run();
 }

 protected void onDestroy() {
  uiHandler.removeCallbacks(statusCheck);
  if (studioUi != null) { studioUi.onDestroy(); studioUi = null; }
  super.onDestroy();
 }

 protected void onCreate(Bundle state) {
  super.onCreate(state);
  p = prefs(this);
  updateStripSlotFromPrefs(this);
  getWindow().setStatusBarColor(0xFF1F1733);
  getWindow().setNavigationBarColor(0xFF1C142E);
  studioUi = new PerchStudioUi(this, p);
  setContentView(studioUi.build());
  if (!p.contains("enabled") && Settings.canDrawOverlays(this)) { p.edit().putBoolean("enabled", true).apply(); launch(this, "wave"); }
 }

 @SuppressWarnings("unused")
 private void buildLegacyScrollUiUnused() {
  ScrollView sc = new ScrollView(this); sc.setBackgroundColor(0xfffff8e9);
  box = new LinearLayout(this); box.setOrientation(1); box.setPadding(dp(20), dp(16), dp(20), dp(32)); sc.addView(box); setContentView(sc);
  if (!p.contains("enabled") && Settings.canDrawOverlays(this)) { p.edit().putBoolean("enabled", true).apply(); launch(this, "wave"); }
  label("Friend’s Perch", 30).setTypeface(Typeface.DEFAULT_BOLD);
  status = label("", 14);
  LinearLayout r = row();
  button(r, "Start", v -> start("happy"));
  button(r, "Pause", v -> { pause(this); refresh(); Toast.makeText(this, "See you later, Friend.", Toast.LENGTH_SHORT).show(); });
  label("Location (optional · foreground only)", 20);
  locStatus = label("Location: Off", 14);
  r = row();
  button(r, "Check location", v -> checkLocation());
  button(r, "Clear / Off", v -> stopLocation("Off"));
  label("Coarse location checked once on tap while Perch is open. No background tracking, history, uploads, or coordinates on the strip.", 13);
  label("Try a pose", 20);
  r = row(); button(r, "Face", v -> start("idle")); button(r, "Wave", v -> start("wave")); button(r, "Nap", v -> start("nap"));
  r = row(); button(r, "Stretch", v -> start("stand")); button(r, "Break", v -> start("rest")); button(r, "Surprise", v -> start("wow"));
  r = row(); button(r, "Call", v -> start("Ring")); button(r, "Alarm", v -> start("Alarm")); button(r, "Peek", v -> start("Peek"));
  r = row(); button(r, "Side-eye", v -> start("sideeye")); button(r, "Angry", v -> start("angry"));
  label("Night study  ·  IST", 20);
  label("3rd year B.Tech CSE   /   Semester 6 from Jan 4\nJava & DSA   ·   Monday = 1, Sunday = 7", 14);
  toggle("college", "Weekdays from 7:30 AM · College", true);
  toggle("study", "Study nudges", true);
  label("Days   Start   End   Subject  ·  One session per line", 13);
  box.setFocusableInTouchMode(true); box.requestFocus();
  EditText plan = new EditText(this); plan.setText(p.getString("plan", PLAN)); plan.setTextSize(15); plan.setMinLines(2); plan.setTextColor(0xff33294c); plan.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff84644f)); box.addView(plan);
  button(row(), "Save schedule", v -> {
   String value = plan.getText().toString().trim();
   try { Rules.study(value, 0); } catch (IllegalArgumentException e) { plan.setError("Example: 12345 21:00 23:00 DSA"); return; }
   p.edit().putString("plan", value).apply(); launch(this, ""); Toast.makeText(this, "Schedule saved", Toast.LENGTH_SHORT).show();
  });
  label("Top strip", 20);
  slider("x", "Left to right", 4, 100, 0, "%");
  slider("size", "Character size", 98, 100, 55, "%");
  slider("y", "Top to bottom", 100, 100, 0, "%");
  label("Shrink her to give her more room to move vertically.", 13);
  label("Living Mode (3.0)", 20);
  wallStatus = label("", 14);
  r = row();
  button(r, "Set Home Wallpaper", v -> {
   try {
    Intent wi = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
    wi.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, new ComponentName(Main.this, HomeWall.class));
    startActivity(wi);
   } catch (ActivityNotFoundException e) {
    try { startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)); }
    catch (ActivityNotFoundException ex) { Toast.makeText(Main.this, "Open Wallpaper settings and pick Perch Seamless Home", Toast.LENGTH_LONG).show(); }
   }
  });
  button(r, "Preview Fly!", v -> {
   if (!p.getBoolean("enabled", false) || !Settings.canDrawOverlays(Main.this)) { Toast.makeText(Main.this, "Tap Start first", Toast.LENGTH_SHORT).show(); return; }
   startForegroundService(new Intent(Main.this, Stage.class).putExtra("cmd", "flyPreview"));
  });
  r = row();
  button(r, "Test Return Home", v -> {
   if (!isWallActive(Main.this)) { Toast.makeText(Main.this, "Set Home Wallpaper first to preview", Toast.LENGTH_SHORT).show(); return; }
   triggerJumpDown();
   Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
   try { startActivity(home); } catch (ActivityNotFoundException ignored) {}
  });
  button(r, "Preview Lockscreen", v -> {
   Intent li = new Intent(Main.this, LockScreenActivity.class).putExtra(LockScreenActivity.EXTRA_PREVIEW, true);
   try { startActivity(li); } catch (ActivityNotFoundException ignored) {}
  });
  button(row(), "Sync Lock Wallpaper to Live Home", v -> {
   try {
    WallpaperManager.getInstance(Main.this).clear(WallpaperManager.FLAG_LOCK);
    Toast.makeText(Main.this, "Cleared separate lock image so ColorOS uses Live Home when supported.", Toast.LENGTH_LONG).show();
   } catch (IOException | RuntimeException e) {
    Toast.makeText(Main.this, "ColorOS kept separate lock wallpaper — Interactive Lockscreen covers it!", Toast.LENGTH_LONG).show();
   }
  });
  toggle("classicCream", "Keep warm cream bg inside apps", true);
  toggle("seamless", "Clean shadow rail inside apps", true);
  toggle("lounge", "Full-width lounge when idle", true);
  toggle("homeRotate", "Drag to rotate on Home (horizontal lock)", true);
  toggle("lockInteractive", "Interactive 3D lockscreen (drag to spin)", true);
  toggle("lockBubble", "Greeting bubble on lockscreen", true);
  toggle("homeTopBand", "Ambient top band on Home (fills notch area)", true);
  picker("borderStyle", "Border shape (top bar & Home veil)", new String[] { "Curved S-Wave", "Straight" }, "Curved S-Wave");
  label("Pose & Animation Studio (3.11.0)", 20);
  picker("character", "3D Character", CHARACTERS, CHARACTERS[0]);
  picker("homePose", "Home & Lock position / dance", HOME_POSES, "Auto");
  picker("animCharging", "Animation while charging", EVENT_POSES, "Happy");
  picker("animMessage", "Animation on message / notification", EVENT_POSES, "Double Peace");
  picker("animCall", "Animation on incoming call", EVENT_POSES, "Wave");
  picker("animEnergy", "Animation energy", ENERGY_MODES, "Lively");
  toggle("lipSync", "Speak with mouth animation (aa/ih/ou/ee/oh)", true);
  label("Lockscreen customization (no PIN/password is ever set by Perch)", 16);
  EditText lockName = new EditText(this);
  lockName.setHint("Name shown on lock screen");
  lockName.setSingleLine(true);
  lockName.setText(p.getString("lockName", "Friend"));
  lockName.setTextSize(15f);
  lockName.setPadding(dp(12), dp(8), dp(12), dp(8));
  box.addView(lockName);
  button(row(), "Save lockscreen name", v -> {
   String n = Rules.safeDisplayName(lockName.getText().toString());
   if (n.isEmpty()) n = "Friend";
   p.edit().putString("lockName", n).apply();
   Toast.makeText(Main.this, "Lockscreen will greet " + n, Toast.LENGTH_SHORT).show();
  });
  label("Perch overlays ColorOS's lock screen and requests keyguard dismissal on swipe/tap — it never sets a PIN, pattern, or password. Vendor face unlock and swipe-only unlock keep working; hardware face-unlock itself is proprietary to ColorOS.", 13);
  toggle("idle30fps", "Adaptive 60/30 fps battery pacing", true);
  label("Real-time 3D OpenGL ES 2.0 companion with inertial drag-to-rotate, natural hair/body motion, spring flights, and 0% CPU when hidden or screen off.", 13);
  label("Personality", 20);
  toggle("cornerClock", "Small corner clock · IST", true);
  toggle("chatter", "Occasional idle comments", true);
  button(row(), "How many frames do you have?", v -> start("Collection"));
  toggle("body", "Occasional full-body poses", true);
  toggle("naps", "Random catnaps", true);
  toggle("breaks", "Long-session reactions", true);
  slider("minutes", "Break interval", 30, 90, 5, " min");
  toggle("calls", "Ringing alerts", true);
  toggle("alarms", "Scheduled alarm reactions", true);
  toggle("peek", "Peek when keyboard opens", true);
  toggle("messages", "WhatsApp / Telegram / call name awareness", true);
  privStatus = label("Message/call access: checking...", 13);
  r = row();
  button(r, "Allow message access", v -> {
   p.edit().putBoolean("messages", true).apply();
   try { startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); }
   catch (ActivityNotFoundException e) { try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (ActivityNotFoundException ignored) {} }
  });
  toggle("typing", "Typing awareness (opt-in, on-device RAM only)", false);
  button(row(), "Enable typing access", v -> {
   p.edit().putBoolean("typing", true).apply();
   try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (ActivityNotFoundException ignored) {}
  });
  toggle("threats", "Threat alerts (kill / storage hogs)", true);
  label("Message access reads only app + contact/caller name from notifications (never message bodies). Typing awareness reads the text of the field you are typing in, skips password fields and banking apps, never saves or logs it. Threat alerts watch OOM/force-stop attempts and the largest storage apps. No network.", 13);
  toggle("apps", "React to app switches", true);
  label("Usage Access lets Perch recognize the foreground app while unlocked. No usage log or network access. Pause to stop, including after reboot.", 14);
  label("Hermes 2.6 reactions", 20);
  toggle("sysEvents", "System event reactions", true);
  toggle("hinglish", "Hinglish captions (optional)", false);
  label("Includes 1-step volume, Bluetooth, permission-free flashlight, local app label/description awareness, and optional count-only Photos check. No new network or image-content access.", 13);
  if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
   button(row(), "Allow photo count", v -> requestPermissions(new String[] { android.Manifest.permission.READ_EXTERNAL_STORAGE }, REQ_PHOTOS));
  }
  button(row(), "Manage Usage Access", v -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
 }

 public static class Stage extends Service implements Runnable {
  static final long EVENT_TTL = 8000L;
  SharedPreferences p; WindowManager wm; FrameLayout stripRoot; StripBgView stripBg; StripGlView stripGl; Panel panel; Handler handler = new Handler(); Random random = new Random();
  final Rules.Picker picker = new Rules.Picker(random);
  final Rules.ContextMemory ctx = new Rules.ContextMemory();
  final Rules.EventQueue eventQ = new Rules.EventQueue(EVENT_TTL);
  JSONObject lines; AudioManager audio; PowerManager powerMgr; KeyguardManager keyguardMgr; UsageStatsManager usageMgr;
  HandlerThread watchThread; Handler watchHandler;
  final UsageEvents.Event reuseEvent = new UsageEvents.Event();
  long lastEventTs = 0L;
  String lastEventPkg = "", lastEventCls = "";

  // 3.2 social / typing / threat / keyboard-paws state (RAM only, never persisted)
  long startedAt = 0L;
  String callerName = "", lastContact = "", lastAppLabel = "", lastThreatSize = "";
  long callerAt = 0L, lastThreatAt = -100000L, lastKillThreatAt = -100000L, lastStorageScanAt = 0L, lastGuardCheckAt = 0L;
  final Map<String, Long> socialAt = new HashMap<>();
  final Map<String, Long> typingAt = new HashMap<>();

  volatile boolean destroyed = false;
  HandlerThread threatThread; Handler threatHandler;
  ContentObserver sysObserver;
  PeekHandsView peekHands; boolean handsShown = false;
  boolean kbdFlyDown = false, kbdFlyUp = false;
  int lastKbTop = -1, lastKbLpY = -1;
  boolean drawerClosePending = false;

  long last, until, nextFun, nextBlink, session, nextBreak;
  boolean visible, boot, wasOn, panelHiddenForHome = false, panelHiddenForApp = false;
  long lastMinute = -1, started;
  String current = "", pose = "idle", text = "";
  long nextAlarm, alarmUntil, priorityUntil, peekAfter, nextStudy, lastActiveAt = 0, enterAnimAt = 0;
  boolean ringing, keyboard, lounging = false;
  int lastWinH = 0;
  String subject = "";
  final Rect bounds = new Rect();
  final Point resolution = new Point();

  // 2.5 Hermes state (RAM only)
  boolean plugged = false, plugPending = false, headphones = false, headsetInit = false;
  boolean wifiOn = false, wifiInit = false, airplaneOn = false, dnd = false, silentLast = false;
  boolean ringWowUsed = false, rotationPending = false;
  int battery = -1, lastOrientation = 1;
  long chargeStart = 0, airplaneAt = -100000L, rapidUntil = 0, softQuietUntil = 0;
  long lastBrightFire = -100000L, lastVolFire = -100000L, lastBtFire = -100000L;
  long brightCandAt = 0, volCandAt = 0, btCandAt = 0, lastSysFire = -100000L;
  int brightBase = -1, brightCand = -1, volBase = -1, volCand = -1, btBase = -1, btCand = -1;
  String pendingHint = "", lastSysEvent = "", chainNext = "";
  long pendingHintAt = 0, chainAt = 0, rotationAt = 0;
  long lastLockLaunchAt = -100000L;
  // Hermes 2.6 RAM-only state
  CameraManager.TorchCallback torchCb;
  final Rules.TorchState torchState = new Rules.TorchState();
  long torchReadyAt = 0L;
  final Map<String, String> appCats = new HashMap<>();
  int photoCount = -1;
  long photoAt = 0L;
  String pendingAppPkg = "", pendingAppKey = "";
  long pendingAppAt = 0L;
  // ColorOS 6 zero-permission app-drawer observer (1 = Home, 0 = Drawer/App)
  static final String DRAWER_STATE_KEY = "launcher_slid_slip_enable_state";
  ContentObserver drawerObserver;

  boolean readLauncherDrawerOpen() {
   try { return Settings.Secure.getInt(getContentResolver(), DRAWER_STATE_KEY, 1) == 0; }
   catch (RuntimeException e) { return false; }
  }

  void clearPendingApp() { pendingAppPkg = ""; pendingAppKey = ""; pendingAppAt = 0L; }
  void queuePendingApp(String pkg, String key, long tick) { pendingAppPkg = pkg; pendingAppKey = key; pendingAppAt = tick; }

  String appCategory(String pkg) {
   String cached = appCats.get(pkg);
   if (cached != null) return cached;
   String label = "", desc = "";
   try {
    PackageManager pm = getPackageManager();
    ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
    CharSequence l = pm.getApplicationLabel(ai); if (l != null) label = l.toString();
    CharSequence d = ai.loadDescription(pm); if (d != null) desc = d.toString();
   } catch (PackageManager.NameNotFoundException e) {
   } catch (RuntimeException ignored) {}
   String key = Rules.categoryFor(pkg, label, desc);
   appCats.put(pkg, key);
   return key;
  }

  // Counts MediaStore image rows only (zero paths, names, bytes, or album contents).
  int photoCount(long realNow) {
   if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) { photoCount = -1; return -1; }
   if (photoCount >= 0 && realNow - photoAt < 15000L) return photoCount;
   int n = -1;
   Cursor c = null;
   try {
    c = getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, new String[] { MediaStore.Images.Media._ID }, null, null, null);
    if (c != null) n = c.getCount();
   } catch (RuntimeException ignored) { n = -1; }
   finally { if (c != null) try { c.close(); } catch (RuntimeException ignored) {} }
   if (n >= 0) { photoCount = n; photoAt = realNow; }
   return n;
  }

  void reactToApp(String rawKey, long tick, long end) {
   String key = rawKey;
   if (rawKey.equals("Photos")) {
    int n = photoCount(end);
    if (n >= 0) key = Rules.photoKey(n);
   }
   if (!subject.isEmpty() && (key.equals("Notes") || key.equals("Study")) && subject.equals("Java + DSA")) key = "Night";
   chainNext = ""; chainAt = 0;
   String cb = ctx.detect(end);
   if (!cb.isEmpty() && Rules.hasPool("cb:" + cb)) {
    show(pickFor("cb:" + cb, tick), caption("cb:" + cb), 4600);
    return;
   }
   show(pickFor(key, tick), caption(key), 4300);
  }

  void processPendingApp(long t) {
   if (pendingAppKey.isEmpty()) return;
   if (!p.getBoolean("apps", true)) { clearPendingApp(); return; }
   if (!pendingAppPkg.equals(current) || t - pendingAppAt > Rules.PENDING_APP_TTL) { clearPendingApp(); return; }
   if (ringing || alarmUntil > t || (audio != null && audio.getMode() == AudioManager.MODE_RINGTONE)) return;
   if (t < priorityUntil || t < until || t < nextApp) return;
   String key = pendingAppKey;
   long realNow = System.currentTimeMillis();
   clearPendingApp();
   nextApp = t + Rules.APP_COOLDOWN_MS;
   reactToApp(key, t, realNow);
  }

  void onDrawerStateChanged(boolean drawerOpen) {
   if (!p.getBoolean("enabled", false)) return;
   boolean prev = liveDrawerOpen;
   liveDrawerOpen = drawerOpen;
   boolean interactive = powerMgr != null && powerMgr.isInteractive();
   boolean locked = keyguardMgr != null && keyguardMgr.isKeyguardLocked();
   boolean portrait = getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
   if (!interactive || locked || !portrait || liveLockActivityVisible) {
    handler.removeCallbacks(drawerCloseVerify);
    drawerClosePending = false;
    HomeWall.HomeEngine we = wallEngine;
    if (we != null) we.setDrawerPaused(drawerOpen);
    return;
   }
   HomeWall.HomeEngine we = wallEngine;
   if (drawerOpen) {
    handler.removeCallbacks(drawerCloseVerify);
    drawerClosePending = false;
    Rules.PerchState before, after;
    synchronized (SM_LOCK) {
     before = stateMachine.state;
     after = stateMachine.onDrawerVisibilityChanged(true);
    }
    if (we != null) we.setDrawerPaused(true);
    if (liveWallVisible && (before == Rules.PerchState.HOME || before == Rules.PerchState.FLY_TO_HOME || (!prev && before == Rules.PerchState.DRAWER))) {
     beginFlyToStrip(now());
    } else {
     applyPanelVisibilityForState(after);
    }
   } else {
    clearPendingApp();
    if (we != null) we.setDrawerPaused(false);
    if (liveWallVisible) {
     Rules.PerchState before;
     synchronized (SM_LOCK) { before = stateMachine.state; }
     current = "";
     if (before == Rules.PerchState.STRIP || before == Rules.PerchState.FLY_TO_STRIP || before == Rules.PerchState.DRAWER) {
      // Drawer close and app launch both fire this. Defer briefly so an app taking
      // foreground cancels the return-home flight instead of flying home then out again.
      handler.removeCallbacks(drawerCloseVerify);
      drawerClosePending = true;
      handler.postDelayed(drawerCloseVerify, 420L);
     } else {
      Rules.PerchState after;
      synchronized (SM_LOCK) { after = stateMachine.onDrawerVisibilityChanged(false); }
      applyPanelVisibilityForState(after);
     }
    } else {
     handler.removeCallbacks(drawerCloseVerify);
     drawerClosePending = false;
     synchronized (SM_LOCK) { stateMachine.drawerOpen = false; }
    }
   }
   wake();
  }

  final Runnable drawerCloseVerify = new Runnable() {
   public void run() {
    drawerClosePending = false;
    if (!p.getBoolean("enabled", false)) return;
    if (liveDrawerOpen) return;
    boolean interactive = powerMgr != null && powerMgr.isInteractive();
    boolean locked = keyguardMgr != null && keyguardMgr.isKeyguardLocked();
    boolean portrait = getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
    if (!interactive || locked || !portrait || liveLockActivityVisible) return;
    if (!liveWallVisible) {
     synchronized (SM_LOCK) { stateMachine.drawerOpen = false; }
     return;
    }
    try { if (readLauncherDrawerOpen()) { liveDrawerOpen = true; return; } } catch (RuntimeException ignored) {}
    if (!current.isEmpty()) {
     Rules.PerchState st;
     synchronized (SM_LOCK) {
      stateMachine.drawerOpen = false;
      if (stateMachine.state == Rules.PerchState.HOME || stateMachine.state == Rules.PerchState.FLY_TO_HOME || stateMachine.state == Rules.PerchState.DRAWER) stateMachine.state = Rules.PerchState.FLY_TO_STRIP;
      st = stateMachine.state;
     }
     applyPanelVisibilityForState(st);
     wake();
     return;
    }
    Rules.PerchState before, after;
    synchronized (SM_LOCK) {
     before = stateMachine.state;
     after = stateMachine.onDrawerVisibilityChanged(false);
    }
    if (before == Rules.PerchState.STRIP || before == Rules.PerchState.FLY_TO_STRIP || before == Rules.PerchState.DRAWER) {
     beginFlyToHome();
    } else {
     applyPanelVisibilityForState(after);
    }
    wake();
   }
  };

  // Fast event-driven foreground watcher (NI=0, completely stopped when locked/screen-off).
  final Runnable watchTick = new Runnable() {
   public void run() {
    if (!p.getBoolean("enabled", false)) return;
    boolean interactive = powerMgr != null && powerMgr.isInteractive();
    boolean locked = keyguardMgr != null && keyguardMgr.isKeyguardLocked();
    boolean portrait = getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
    Rules.PerchState st;
    synchronized (SM_LOCK) {
     st = stateMachine.syncPowerAndLock(interactive, locked, portrait);
    }
    if (!Rules.TransitionMachine.shouldPollFast(st)) return;
    try { pollUsageEventsFast(); } catch (SecurityException ignored) {}
    long interval = Rules.TransitionMachine.pollIntervalMs(st);
    if (interval > 0L && watchHandler != null) watchHandler.postDelayed(this, interval);
   }
  };

  void startFastWatcher() {
   if (watchHandler == null) return;
   watchHandler.removeCallbacks(watchTick);
   watchHandler.post(watchTick);
  }

  void stopFastWatcher() {
   if (watchHandler != null) watchHandler.removeCallbacks(watchTick);
  }

  void pollUsageEventsFast() {
   if (usageMgr == null || !p.getBoolean("apps", true)) return;
   long end = System.currentTimeMillis();
   long begin = lastEventTs > 0L ? Math.max(end - 4000L, lastEventTs - 500L) : (end - 4000L);
   if (begin >= end) return;
   UsageEvents list = usageMgr.queryEvents(begin, end);
   if (list == null) return;
   String bestPkg = null, bestCls = "";
   long bestTs = lastEventTs;
   while (list.hasNextEvent()) {
    list.getNextEvent(reuseEvent);
    int type = reuseEvent.getEventType();
    if (type != UsageEvents.Event.MOVE_TO_FOREGROUND) continue;
    long ts = reuseEvent.getTimeStamp();
    String pkg = reuseEvent.getPackageName();
    String cls = reuseEvent.getClassName();
    if (cls == null) cls = "";
    if (pkg == null || Rules.isTransientOverlayPkg(pkg)) continue;
    if (ts < lastEventTs || (ts == lastEventTs && pkg.equals(lastEventPkg) && cls.equals(lastEventCls))) continue;
    if (ts >= bestTs) {
     bestTs = ts;
     bestPkg = pkg;
     bestCls = cls;
    }
   }
   if (bestPkg == null) return;
   lastEventTs = bestTs;
   lastEventPkg = bestPkg;
   lastEventCls = bestCls;

   final String fPkg = bestPkg;
   final String fCls = bestCls;
   final long fTs = bestTs;
   handler.post(() -> handleForegroundApp(fPkg, fCls, fTs));
  }

  void handleForegroundApp(String pkg, String cls, long eventTimeMs) {
   boolean interactive = powerMgr != null && powerMgr.isInteractive();
   boolean locked = keyguardMgr != null && keyguardMgr.isKeyguardLocked();
   boolean portrait = getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
   if (!interactive || locked || !portrait) return;
   String rawKey = appCategory(pkg);
   boolean isHome = rawKey.equals("Home");
   // ColorOS sometimes reports launcher Home for a moment while an app is launching.
   // Never treat that as a real Home return unless the live wallpaper is actually visible.
   if (isHome && (!liveWallVisible || liveDrawerOpen || drawerClosePending)) return;
   if (!isHome) {
    handler.removeCallbacks(drawerCloseVerify);
    drawerClosePending = false;
   }

   Rules.PerchState before, after;
   boolean changed;
   synchronized (SM_LOCK) {
    before = stateMachine.state;
    stateMachine.syncPowerAndLock(true, false, true);
    changed = stateMachine.onForegroundEvent(pkg, cls);
    after = stateMachine.state;
   }
   if (!changed && pkg.equals(current)) return;

   long tick = now();
   current = isHome ? "" : pkg;
   lastActiveAt = tick;
   lounging = false;
   nextFun = tick + 18000 + random.nextInt(14000);

   if (after == Rules.PerchState.FLY_TO_STRIP && before != Rules.PerchState.FLY_TO_STRIP && before != Rules.PerchState.STRIP) {
    beginFlyToStrip(tick);
   } else if (after == Rules.PerchState.FLY_TO_HOME && before != Rules.PerchState.FLY_TO_HOME && before != Rules.PerchState.HOME) {
    beginFlyToHome();
   } else if (after == Rules.PerchState.DRAWER) {
    HomeWall.HomeEngine we = wallEngine;
    if (we != null) we.triggerDrawerHover();
   } else if (after == Rules.PerchState.STRIP) {
    applyPanelVisibilityForState(after);
   }

   syncBridge();
   notifyWall();

   boolean quiet = !wasOn || tick < priorityUntil || ringing || (alarmUntil > tick) || (started == tick && !text.isEmpty());
   if (pkg.equals(PK)) { clearPendingApp(); return; }

   if (isHome) {
    clearPendingApp();
    if (quiet) return;
    Calendar day = Calendar.getInstance(Rules.IST);
    if (day.get(Calendar.YEAR) == 2027 && day.get(Calendar.DAY_OF_YEAR) == 4 && !p.getBoolean("sem6", false)) {
     p.edit().putBoolean("sem6", true).apply();
     chainNext = ""; chainAt = 0;
     show("happy", "Happy semester 6, Friend!", 6000);
     return;
    }
    boolean throttled = tick < nextHome || tick < nextApp;
    if (!throttled) nextHome = tick + 180000;
    if (throttled) {
     chainNext = ""; chainAt = 0;
     show(pickFor("Quiet", tick), "", 950);
     return;
    }
    chainNext = ""; chainAt = 0;
    show(pickFor("Home", tick), caption("Home"), 4300);
    return;
   }

   if (!quiet) {
    if (rawKey.equals("Video") && Rules.isNight(eventTimeMs)) ctx.record("Night", eventTimeMs);
    if (rawKey.equals("Video") && !subject.isEmpty()) ctx.record("Study", eventTimeMs);
    ctx.recordSwitch(rawKey, eventTimeMs);
    if (ctx.rapid(eventTimeMs) && ctx.rapidCooled(eventTimeMs)) {
     rapidUntil = tick + 45000;
     ctx.noteRapid(eventTimeMs);
    }
   }
   // Hermes 2.6: queue non-Home app reactions (e.g. Sound Recorder) instead of dropping during quiet/cooldown.
   if (quiet || tick < nextApp) {
    queuePendingApp(pkg, rawKey, tick);
    chainNext = ""; chainAt = 0;
    return;
   }
   clearPendingApp();
   nextApp = tick + Rules.APP_COOLDOWN_MS;
   reactToApp(rawKey, tick, eventTimeMs);
  }

  // Instant 0ms callback from HomeWall.onVisibilityChanged()!
  void onWallVisibilityEdge(final boolean wallVis) {
   handler.post(() -> {
    if (!p.getBoolean("enabled", false)) return;
    boolean interactive = powerMgr != null && powerMgr.isInteractive();
    boolean locked = keyguardMgr != null && keyguardMgr.isKeyguardLocked();
    boolean portrait = getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;

    if (!interactive || !portrait) {
     synchronized (SM_LOCK) {
      stateMachine.wallVisible = wallVis;
      stateMachine.syncPowerAndLock(interactive, locked, portrait);
     }
     suspendPanel();
     return;
    }
    if (locked) {
     synchronized (SM_LOCK) {
      stateMachine.wallVisible = wallVis;
      stateMachine.syncPowerAndLock(true, true, true);
     }
     suspendPanel();
     return;
    }

    Rules.PerchState before, after;
    synchronized (SM_LOCK) {
     before = stateMachine.state;
     stateMachine.syncPowerAndLock(true, false, true);
     after = stateMachine.onWallVisibilityChanged(wallVis);
     if (wallVis) stateMachine.onHomeReturnedFromWall();
    }
    if (wallVis) {
     clearPendingApp();
     handler.removeCallbacks(drawerCloseVerify);
     drawerClosePending = false;
     boolean drawerNow = readLauncherDrawerOpen();
     liveDrawerOpen = drawerNow;
     HomeWall.HomeEngine we = wallEngine;
     if (we != null) we.setDrawerPaused(drawerNow);
     if (drawerNow) {
      synchronized (SM_LOCK) {
       stateMachine.drawerOpen = true;
       stateMachine.state = Rules.PerchState.STRIP;
      }
      applyPanelVisibilityForState(Rules.PerchState.STRIP);
     } else {
      current = "";
      if (before == Rules.PerchState.STRIP || before == Rules.PerchState.FLY_TO_STRIP) {
       beginFlyToHome();
      } else {
       stopFly();
       liveFlyStripAlpha = 0f;
       applyPanelVisibilityForState(after);
      }
     }
    } else {
     if (after == Rules.PerchState.FLY_TO_STRIP && before != Rules.PerchState.FLY_TO_STRIP && before != Rules.PerchState.STRIP) {
      beginFlyToStrip(now());
     }
    }
    startFastWatcher();
    wake();
   });
  }

  void beginFlyToStrip(long tick) {
   android.util.Log.i("Perch", "flyStrip");
   enterAnimAt = tick;
   liveEnterAt = tick;
   liveFlyStripAlpha = 0f;
   updateStripSlotFromPrefs(this);
   applyPanelVisibilityForState(Rules.PerchState.FLY_TO_STRIP);
   startFlyToTop();
  }

  void beginFlyToHome() {
   android.util.Log.i("Perch", "flyHome");
   clearPendingApp();
   stopFly();
   liveFlyStripAlpha = 0f;
   lounging = false;
   applyPanelVisibilityForState(Rules.PerchState.FLY_TO_HOME);
   triggerJumpDown();
  }

  void onLockOverlayVisibilityChanged(final boolean lockVis) {
   handler.post(() -> {
    if (lockVis) {
     stopFly();
     lounging = false;
    }
    Rules.PerchState st;
    synchronized (SM_LOCK) { st = stateMachine.state; }
    applyPanelVisibilityForState(st);
   });
  }

  void onPerchAppVisibilityChanged(final boolean appVis) {
   handler.post(() -> {
    if (!visible || stripRoot == null) return;
    panelHiddenForApp = appVis;
    if (appVis) {
     stopFly();
     lounging = false;
     // Empty the top bar (no duplicate character & no dialogue bubble!) while keeping the soft lavender sky mask.
     if (stripGl != null) { stripGl.setActive(false); stripGl.setVisibility(View.INVISIBLE); }
     if (panel != null) panel.setVisibility(View.INVISIBLE);
     if (stripBg != null && !panelHiddenForHome) { stripBg.setVisibility(View.VISIBLE); stripBg.invalidate(); }
    } else {
     // App closed: fly her back up to her top bar perch if not locked or on Home wallpaper!
     if (!liveLockActivityVisible && !(liveWallVisible && !liveDrawerOpen) && !panelHiddenForHome) {
      if (panel != null) panel.setVisibility(View.VISIBLE);
      if (stripGl != null) { stripGl.setVisibility(View.VISIBLE); stripGl.setActive(false); }
      startFlyToTop();
      handler.postDelayed(() -> {
       if (!panelHiddenForApp && !panelHiddenForHome && stripGl != null) {
        stripGl.setVisibility(View.VISIBLE);
        stripGl.setActive(!keyboard && !kbdFlyDown && !kbdFlyUp);
       }
      }, 820L);
     } else {
      if (panel != null) panel.setVisibility(View.VISIBLE);
      if (stripGl != null) { stripGl.setVisibility(View.VISIBLE); stripGl.setActive(!panelHiddenForHome && !keyboard && !kbdFlyDown && !kbdFlyUp); }
     }
    }
   });
  }

  void applyPanelVisibilityForState(Rules.PerchState s) {
   if (!visible || stripRoot == null) return;
   boolean hideForLock = liveLockActivityVisible;
   boolean hideForHome = liveWallVisible && !liveDrawerOpen && (s == Rules.PerchState.HOME || s == Rules.PerchState.FLY_TO_HOME);
   boolean shouldHide = hideForLock || hideForHome;
   if (shouldHide != panelHiddenForHome) {
    panelHiddenForHome = shouldHide;
    stripRoot.setVisibility(shouldHide ? View.INVISIBLE : View.VISIBLE);
    boolean showCompanion = !shouldHide && !panelHiddenForApp;
    if (panel != null) panel.setVisibility(showCompanion ? View.VISIBLE : View.INVISIBLE);
    if (stripGl != null) {
     stripGl.setVisibility(showCompanion ? View.VISIBLE : View.INVISIBLE);
     stripGl.setActive(showCompanion && !keyboard && !kbdFlyDown && !kbdFlyUp);
    }
    if (!shouldHide) {
     if (stripBg != null) stripBg.invalidate();
     if (panel != null && showCompanion) panel.invalidate();
    }
   }
  }

  void maybeLaunchInteractiveLockscreen() {
   if (!p.getBoolean("enabled", false) || !p.getBoolean("lockInteractive", true)) return;
   boolean locked = keyguardMgr != null && keyguardMgr.isKeyguardLocked();
   boolean interactive = powerMgr != null && powerMgr.isInteractive();
   boolean ring = audio != null && audio.getMode() == AudioManager.MODE_RINGTONE;
   long t = now();
   if (!locked || !interactive || ring || t - lastLockLaunchAt < 1200L) return;
   lastLockLaunchAt = t;
   Intent li = new Intent(this, LockScreenActivity.class);
   li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NO_ANIMATION);
   try { startActivity(li); } catch (RuntimeException ignored) {}
  }

  boolean isAirplaneNow() {
   try { return Settings.Global.getInt(getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0; } catch (RuntimeException e) { return airplaneOn; }
  }
  int ringerMode() {
   try { return audio == null ? AudioManager.RINGER_MODE_NORMAL : audio.getRingerMode(); } catch (RuntimeException e) { return AudioManager.RINGER_MODE_NORMAL; }
  }
  boolean dndNow() {
   try { return getSystemService(NotificationManager.class).getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL; } catch (RuntimeException e) { return false; }
  }
  void updateAlarm() {
   AlarmManager.AlarmClockInfo info = getSystemService(AlarmManager.class).getNextAlarmClock();
   long time = System.currentTimeMillis();
   if (Rules.alarmDue(nextAlarm, time)) alarmUntil = now() + 12000;
   nextAlarm = info == null ? 0 : info.getTriggerTime();
   if (nextAlarm <= time) nextAlarm = 0;
  }
  void special(String key) {
   String face;
   String capKey = key;
   if (key.equals("Ring")) {
    if (!callerName.isEmpty() && now() - callerAt < 30000L) { capKey = "Call"; lastContact = callerName; }
    if (!ringWowUsed && Rules.ringSurprise(random.nextInt(100))) { face = "wow"; ringWowUsed = true; }
    else face = pickFor(capKey, now());
   } else face = pickFor(key, now());
   chainNext = ""; chainAt = 0;
   show(face, caption(capKey), 4300); priorityUntil = until;
  }

  // -------- 3.2: Social (WhatsApp / Telegram / calls), typing, threats (RAM only) --------
  boolean liveNow() {
   return visible && p != null && p.getBoolean("enabled", false)
    && powerMgr != null && powerMgr.isInteractive()
    && (keyguardMgr == null || !keyguardMgr.isKeyguardLocked());
  }

  void handleSocial(String kind, String app, String contact) {
   if (kind == null || kind.isEmpty() || p == null || !p.getBoolean("enabled", false)) return;
   boolean call = kind.equals("Call");
   if (!call && !p.getBoolean("messages", true)) return;
   long t = now();
   String name = safeLabel(contact, 28);
   if (name.isEmpty()) name = "Someone";
   String appName = safeLabel(app, 24);
   if (appName.isEmpty()) appName = call ? "Phone" : "Messages";
   if (call) {
    boolean ringingNow = ringing || (audio != null && audio.getMode() == AudioManager.MODE_RINGTONE);
    boolean changed = !name.equals(callerName);
    callerName = name; callerAt = t; lastContact = name; lastAppLabel = appName;
    if (!liveNow()) return; // remembered caller name; Stage shows it once unlocked
    if (ringingNow) {
     if (changed) special("Ring");
     return;
    }
    Long prev = socialAt.get("Call=" + name);
    if (prev != null && t - prev.longValue() < 15000L) return;
    if (t < priorityUntil) return;
    socialAt.put("Call=" + name, t);
    chainNext = ""; chainAt = 0; lounging = false;
    show(pickFor("Call", t), caption("Call"), 4200);
    priorityUntil = until;
    triggerEventPose(this, "animCall", "Wave", 4800L);
    wake();
    return;
   }
   if (!liveNow()) return;
   String pool = kind.equals("MsgWhatsApp") ? "MsgWhatsApp" : kind.equals("MsgTelegram") ? "MsgTelegram" : "Msg";
   String throttleKey = pool + "=" + (pool.equals("Msg") ? appName + "=" : "") + name;
   Long prev = socialAt.get(throttleKey);
   if (prev != null && t - prev.longValue() < 6000L) return;
   if (t < priorityUntil || ringing) return;
   socialAt.put(throttleKey, t);
   lastContact = name; lastAppLabel = appName;
   chainNext = ""; chainAt = 0; lounging = false;
   show(pickFor(pool, t), caption(pool), 5200);
   priorityUntil = until;
   triggerEventPose(this, "animMessage", "Peace", 4500L);
   android.util.Log.i("Perch", "social event " + pool); // app/kind only: never logs contact or message text
   wake();
  }

  void handleTyping(String key) {
   if (key == null || key.isEmpty() || p == null || !p.getBoolean("typing", false)) return;
   if (!Rules.hasPool(key) || !liveNow()) return;
   long t = now();
   if (ringing || alarmUntil > t || t < priorityUntil - 500L) return;
   if (t < until - 1200L) return; // don't stomp an active caption
   String group = key.startsWith("TypingMath") ? "math" : key;
   Long prev = typingAt.get(group);
   long cool = key.equals("TypingTea") ? 15000L : 9000L;
   if (prev != null && t - prev.longValue() < cool) return;
   typingAt.put(group, t);
   chainNext = ""; chainAt = 0; lounging = false;
   lastContact = ""; lastAppLabel = "";
   show(pickFor(key, t), caption(key), 3600);
   android.util.Log.i("Perch", "typing hint " + key); // pool key only: typed text never leaves RAM
   wake();
  }

  void handleThreat(String kind, String app, String sizeOverride) {
   if (kind == null || kind.isEmpty() || p == null || !p.getBoolean("threats", true)) return;
   String pool = kind.equals("storageLow") ? "ThreatStorageLow" : kind.equals("storage") ? "ThreatStorage" : "ThreatKill";
   if (!Rules.hasPool(pool) || !liveNow()) return;
   long t = now();
   if (t - lastThreatAt < 9000L || t < priorityUntil || ringing) return;
   if (kind.equals("kill") && t - lastKillThreatAt < 20000L) return;
   lastThreatAt = t;
   if (kind.equals("kill")) lastKillThreatAt = t;
   lastContact = "";
   if (kind.equals("storage") || kind.equals("storageLow")) {
    String label = safeLabel(app, 24);
    lastAppLabel = label.isEmpty() ? (kind.equals("storageLow") ? "Free space" : "An app") : label;
    lastThreatSize = sizeOverride == null ? "" : sizeOverride;
   } else {
    lastAppLabel = safeLabel(app, 24);
    lastThreatSize = "";
   }
   chainNext = ""; chainAt = 0; lounging = false;
   show(pickFor(pool, t), caption(pool), 5600);
   priorityUntil = until;
   android.util.Log.i("Perch", "threat event " + pool);
   wake();
  }

  static String safeLabel(String s, int max) {
   if (s == null) return "";
   StringBuilder b = new StringBuilder(Math.min(s.length(), 64));
   for (int i = 0; i < s.length() && b.length() <= max; i++) {
    char ch = s.charAt(i);
    if (ch == '\n' || ch == '\r' || ch == '\t') b.append(' ');
    else if (!Character.isISOControl(ch)) b.append(ch);
   }
   String t = b.toString().trim();
   if (t.length() > max) t = t.substring(0, Math.max(1, max - 1)).trim() + "…";
   return t;
  }

  void checkGuard(long t) {
   if (p == null || !p.getBoolean("threats", true)) return;
   // Root guard (98-perch-guard.sh) watches the Stage service + PID and drops a
   // one-shot marker when the process died / was force-stopped / OOM-killed.
   // Android rewrites oom_score_adj during normal foreground/background changes,
   // so OOM-adj drift is deliberately NOT used as a kill signal.
   File gf = new File(getCacheDir(), "guard_threat");
   if (!gf.exists()) return;
   String k = "kill", a = "";
   try (BufferedReader r = new BufferedReader(new FileReader(gf))) {
    String l = r.readLine();
    if (l != null && !l.trim().isEmpty()) {
     String[] parts = l.trim().split("\\|", 2);
     if (!parts[0].isEmpty()) k = parts[0];
     if (parts.length > 1) a = parts[1];
    }
   } catch (Exception ignored) {}
   gf.delete();
   if (liveNow()) handleThreat(k, a, "");
   else { pendingThreatKind = k; pendingThreatApp = a; } // show once she is unlocked & visible
  }

  void scheduleStorageScan() {
   final Handler h = threatHandler;
   if (h == null) return;
   h.post(new Runnable() {
    public void run() {
     String kind = "", app = "", size = "";
     try {
      StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
      long total = fs.getTotalBytes(), free = fs.getAvailableBytes();
      long topBytes = 0L;
      String topName = "";
      try {
       StorageStatsManager ssm = getSystemService(StorageStatsManager.class);
       StorageManager sm = getSystemService(StorageManager.class);
       if (ssm != null && sm != null) {
        UUID uuid = null;
        try { uuid = sm.getUuidForPath(Environment.getDataDirectory()); } catch (Exception ignored) {}
        if (uuid == null) uuid = StorageManager.UUID_DEFAULT;
        if (uuid != null) {
         PackageManager pm = getPackageManager();
         List<ApplicationInfo> apps = pm.getInstalledApplications(0);
         for (int i = 0; i < apps.size(); i++) {
          ApplicationInfo ai = apps.get(i);
          if (ai == null || ai.packageName == null || PK.equals(ai.packageName) || "android".equals(ai.packageName)) continue;
          try {
           StorageStats st = ssm.queryStatsForPackage(uuid, ai.packageName, android.os.Process.myUserHandle());
           if (st == null) continue;
           long bytes = st.getAppBytes() + st.getDataBytes() + st.getCacheBytes();
           if (bytes > topBytes) {
            topBytes = bytes;
            CharSequence l = pm.getApplicationLabel(ai);
            topName = l == null ? ai.packageName : l.toString();
           }
          } catch (Exception ignored) {}
         }
        }
       }
      } catch (Throwable ignored) {}
      if (Rules.storageThreat(total, free, topBytes)) {
       if (topBytes >= Rules.STORAGE_APP_LIMIT) {
        kind = "storage"; app = topName; size = Rules.formatBytes(topBytes);
       } else {
        kind = "storageLow"; size = Rules.formatBytes(Math.max(0L, free));
       }
      }
     } catch (Throwable ignored) {}
     android.util.Log.i("Perch", "storage scan done");
     final String fk = kind, fa = app, fsz = size;
     if (!fk.isEmpty() && !destroyed) {
      handler.post(() -> { if (!destroyed && p != null && p.getBoolean("enabled", false)) handleThreat(fk, fa, fsz); });
     }
    }
   });
  }

  int dp(int n) { return (int) (n * getResources().getDisplayMetrics().density); }

  // Live 60 fps solid 3D VRM companion peeking behind Gboard with dialogue carried down!
  void showPeekHands(int kbTop, boolean hideBehindFlight) {
   if (!p.getBoolean("peek", true) || !visible || !Settings.canDrawOverlays(this) || kbTop <= 0) { detachPeekHands(); return; }
   lastKbTop = kbTop;
   int wpx = dp(310), hpx = dp(164);
   int x = Math.max(0, (Math.max(liveScreenW, 1) - wpx) / 2);
   // Bottom LIP_OVERLAP_PX (34 px) seats curled 3D fingertips firmly ON Gboard's top bezel!
   int y = Math.max(0, kbTop - hpx + PeekHandsView.LIP_OVERLAP_PX);
   String cid = activeCharacterId(this);
   WindowManager.LayoutParams lp = new WindowManager.LayoutParams(wpx, hpx, 2038,
    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
   lp.gravity = Gravity.TOP | Gravity.LEFT;
   lp.x = x; lp.y = y;
   lp.setTitle("PerchPaws");
   if (peekHands == null) {
    PeekHandsView v = new PeekHandsView(this, cid);
    v.setDialogue(text);
    // Solid opaque visibility toggle (NO View.setAlpha layer fade -> ZERO black flash on PowerVR!)
    v.setVisibility(hideBehindFlight ? View.INVISIBLE : View.VISIBLE);
    try { wm.addView(v, lp); peekHands = v; lastKbLpY = y; } catch (RuntimeException e) { peekHands = null; return; }
   } else {
    peekHands.setCharacter(cid);
    peekHands.setDialogue(text);
    if (!hideBehindFlight && !kbdFlyDown) peekHands.setVisibility(View.VISIBLE);
    if (y != lastKbLpY) {
     lastKbLpY = y;
     try { wm.updateViewLayout(peekHands, lp); } catch (RuntimeException ignored) {}
    }
   }
  }

  void detachPeekHands() {
   lastKbLpY = -1;
   if (peekHands != null) {
    PeekHandsView v = peekHands;
    peekHands = null;
    v.release();
    detach(v);
   }
  }
  String pickFor(String key, long t) {
   long ms = System.currentTimeMillis();
   String mood = Rules.mood(ms, battery, plugged, headphones, t < rapidUntil, !subject.isEmpty());
   boolean body = p.getBoolean("body", true), naps = p.getBoolean("naps", true);
   String chosen = "look";
   for (int tries = 0; tries < 4; tries++) {
    String cand = picker.pick(key, mood, ms);
    chosen = cand;
    if (!body && Rules.isBodyPose(cand)) continue;
    if (!naps && (cand.equals("nap") || cand.equals("doze"))) continue;
    break;
   }
   if (!body && Rules.isBodyPose(chosen)) chosen = picker.last.equals("look") ? "idle" : "look";
   if (!naps && (chosen.equals("nap") || chosen.equals("doze"))) chosen = "think";
   picker.record(chosen, ms);
   return chosen;
  }
  void emit(String key, long t, long dur) { show(pickFor(key, t), caption(key), dur); }
  void offerSystem(String event, long t) {
   if (!p.getBoolean("sysEvents", true)) return;
   boolean blocked = ringing || alarmUntil > t || (audio != null && audio.getMode() == AudioManager.MODE_RINGTONE);
   if (blocked) { eventQ.clear(); return; }
   if (!visible) return;
   if (!Rules.allowWhileAirplane(airplaneOn || isAirplaneNow(), event)) return;
   if (event.equals(lastSysEvent) && t - lastSysFire < 6000) return;
   eventQ.offer(event, t, false);
   wake(); // deliver queued system events immediately instead of waiting for the 1.1s tick
  }
  void fireSystem(String event, long t) {
   lastSysEvent = event; lastSysFire = t;
   if (event.equals("Silent mode") || event.equals("Do not disturb")) softQuietUntil = t + 60000;
   if (event.equals("Do not disturb")) softQuietUntil = t + 120000;
   if (event.equals("Bluetooth on")) ctx.record("Bluetooth", System.currentTimeMillis());
   chainNext = ""; chainAt = 0;
   show(pickFor(event, t), caption(event), 4300);
  }
  void sampleSystem(long t) {
   if (!p.getBoolean("sysEvents", true)) { brightBase = -1; brightCand = -1; volBase = -1; volCand = -1; btBase = -1; btCand = -1; return; }
   if (volBase < 0) sampleVolume(t); // Prime once; later volume steps arrive via Settings.System ContentObserver
   try {
    boolean auto = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
    int cur = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, -1);
    if (auto) { brightBase = -1; brightCand = -1; }
    else if (cur >= 0 && cur <= 255) {
     if (brightBase < 0) { brightBase = cur; brightCand = -1; }
     else if (Math.abs(cur - brightBase) >= 10) {
      if (brightCand >= 0 && Math.abs(cur - brightCand) <= 3 && t - brightCandAt >= 900) {
       String ev = Rules.brightnessEvent(brightBase, cur, false);
       brightBase = cur; brightCand = -1;
       if (!ev.isEmpty() && t - lastBrightFire >= 20000) { lastBrightFire = t; offerSystem(ev, t); }
      } else if (brightCand < 0 || Math.abs(cur - brightCand) > 3) { brightCand = cur; brightCandAt = t; }
     } else brightCand = -1;
    }
   } catch (RuntimeException ignored) {}
   try {
    int bt = Settings.Global.getInt(getContentResolver(), Settings.Global.BLUETOOTH_ON, -1);
    if (bt >= 0) {
     if (btBase < 0) { btBase = bt; btCand = -1; }
     else if (bt == btBase) btCand = -1;
     else if (btCand != bt) { btCand = bt; btCandAt = t; }
     else if (t - btCandAt >= 900) {
      boolean nowOn = bt != 0; btBase = bt; btCand = -1;
      if (t - lastBtFire >= Rules.BT_COOLDOWN_MS && t - airplaneAt > 3000) { lastBtFire = t; offerSystem(Rules.bluetoothEvent(true, !nowOn, nowOn), t); }
     }
    }
   } catch (RuntimeException ignored) {}
  }
  void sampleVolume(long t) {
   if (audio == null) return;
   try {
    if (ringerMode() == AudioManager.RINGER_MODE_SILENT) { volBase = -1; volCand = -1; return; }
    int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
    int cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
    if (cur < 0 || max <= 1) return;
    if (volBase < 0) { volBase = cur; volCand = cur; volCandAt = t; return; }
    String ev = Rules.volumeEvent(volBase, cur, max);
    if (ev.isEmpty()) return;
    volBase = cur; volCand = cur; volCandAt = t;
    // Leading-edge delivery: one volume press reacts immediately (no 900ms stability wait).
    if (t - lastVolFire >= Rules.VOLUME_COOLDOWN_MS) { lastVolFire = t; offerSystem(ev, t); }
   } catch (RuntimeException ignored) {}
  }
  String hintKey(String cmd) {
   if (cmd == null) return "";
   if (cmd.equals("open")) return "Perch";
   if (cmd.equals("chatterOff")) return "Perch chatter off";
   if (cmd.equals("sizeUp")) return "Perch size up";
   if (cmd.equals("sizeDown")) return "Perch size down";
   if (cmd.equals("moveUp") || cmd.equals("moveDown") || cmd.equals("moveLeft") || cmd.equals("moveRight")) return "Perch move";
   return "";
  }
  public IBinder onBind(Intent i) { return null; }

  BroadcastReceiver events = new BroadcastReceiver() {
   public void onReceive(Context c, Intent i) {
    String a = i.getAction();
    if (a == null) return;
    if (AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED.equals(a) || Intent.ACTION_TIME_CHANGED.equals(a)) { updateAlarm(); wake(); return; }
    if (Intent.ACTION_SCREEN_OFF.equals(a)) {
     session = 0; rotationPending = false;
     stopFastWatcher();
     synchronized (SM_LOCK) { stateMachine.syncPowerAndLock(false, keyguardMgr != null && keyguardMgr.isKeyguardLocked(), true); }
     suspendPanel();
     return;
    }
    if (Intent.ACTION_SCREEN_ON.equals(a)) {
     handler.postDelayed(Stage.this::maybeLaunchInteractiveLockscreen, 180L);
     wake();
     return;
    }
    if (Intent.ACTION_USER_PRESENT.equals(a)) {
     synchronized (SM_LOCK) {
      stateMachine.syncPowerAndLock(true, false, getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT);
     }
     if (!livePerchAppVisible && !ringing) {
      String[] wPoses = { "doublepeace", "wave", "happy", "wink_waist", "peace" };
      String[] wCaps = p.getBoolean("hinglish", false)
       ? new String[] { "Waapas aa gaye!", "Chalo kuch mast karte hain!", "Miss kiya mujhe?", "Ready ho?", "Hey! Welcome back!" }
       : new String[] { "Welcome back!", "Ooh, you're back!", "Ready for something fun?", "Missed me?", "Hi! Let's go!" };
      int wi = random.nextInt(wPoses.length);
      show(wPoses[wi], wCaps[wi], 4200);
     }
     startFastWatcher();
     wake();
     return;
    }
    long t = now();
    if (Intent.ACTION_POWER_CONNECTED.equals(a)) {
     boolean was = plugged; plugged = true; chargeStart = t;
     if (!was) { plugPending = true; ctx.record("Charging", System.currentTimeMillis()); }
     syncBridge(); notifyWall(); wake(); return;
    }
    if (Intent.ACTION_POWER_DISCONNECTED.equals(a)) {
     boolean was = plugged; plugged = false; plugPending = false;
     if (was) { boolean early = t - chargeStart < 90000; offerSystem(early ? "Unplugged early" : "Unplugged", t); }
     syncBridge(); notifyWall(); wake(); return;
    }
    if (Intent.ACTION_BATTERY_CHANGED.equals(a)) {
     int lvl = i.getIntExtra("level", -1), sc = i.getIntExtra("scale", 100);
     if (lvl >= 0 && sc > 0) lvl = lvl * 100 / sc;
     boolean nowPlugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
     boolean wasCharging = plugged;
     if (lvl >= 0 && battery >= 0) {
      String ev = Rules.batteryEvent(battery, lvl, nowPlugged || wasCharging);
      battery = lvl;
      if (!ev.isEmpty()) offerSystem(ev, t);
     } else if (lvl >= 0) battery = lvl;
     if (nowPlugged && !wasCharging) { plugged = true; chargeStart = t; plugPending = true; }
     else if (!nowPlugged && wasCharging) { plugged = false; plugPending = false; }
     syncBridge(); notifyWall(); wake(); return;
    }
    if (Intent.ACTION_HEADSET_PLUG.equals(a)) {
     boolean nowH = i.getIntExtra("state", 0) == 1;
     if (!headsetInit) { headsetInit = true; headphones = nowH; }
     else if (nowH != headphones) { headphones = nowH; offerSystem(nowH ? "Headphones connected" : "Headphones removed", t); }
     wake(); return;
    }
    if (WifiManager.WIFI_STATE_CHANGED_ACTION.equals(a)) {
     int st = i.getIntExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_UNKNOWN);
     if (st == WifiManager.WIFI_STATE_ENABLED || st == WifiManager.WIFI_STATE_DISABLED) {
      boolean on = st == WifiManager.WIFI_STATE_ENABLED;
      if (!wifiInit) { wifiInit = true; wifiOn = on; }
      else if (on != wifiOn) { wifiOn = on; if (!isAirplaneNow() && t - airplaneAt > 3000) offerSystem(on ? "Wi-Fi on" : "Wi-Fi off", t); }
     }
     wake(); return;
    }
    if (Intent.ACTION_AIRPLANE_MODE_CHANGED.equals(a)) {
     boolean on = i.getBooleanExtra("state", isAirplaneNow());
     if (on != airplaneOn) { airplaneOn = on; airplaneAt = t; offerSystem(on ? "Airplane mode" : "Airplane off", t); }
     wake(); return;
    }
    if (AudioManager.RINGER_MODE_CHANGED_ACTION.equals(a)) {
     int m = ringerMode();
     if (m == AudioManager.RINGER_MODE_SILENT) { if (!silentLast) { silentLast = true; offerSystem("Silent mode", t); } }
     else silentLast = false;
     wake(); return;
    }
    if (NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED.equals(a)) {
     boolean nowDnd = dndNow();
     if (nowDnd && !dnd) { dnd = true; offerSystem("Do not disturb", t); }
     else if (!nowDnd) dnd = false;
     wake(); return;
    }
   }
  };

  void wake() {
   if (panel != null && !panelHiddenForHome) panel.invalidate();
   handler.removeCallbacks(this);
   handler.post(this);
  }

  public void onConfigurationChanged(Configuration c) {
   super.onConfigurationChanged(c);
   int o = c.orientation;
   if (o != lastOrientation) {
    if (o != Configuration.ORIENTATION_PORTRAIT) { rotationPending = true; rotationAt = now(); }
    lastOrientation = o;
   }
   wake();
  }

  @Override public void onTrimMemory(int level) {
   super.onTrimMemory(level);
   if (level >= TRIM_MEMORY_RUNNING_LOW && panel != null) panel.trimUnused();
   if (level >= TRIM_MEMORY_RUNNING_CRITICAL) PerchAssetCache.trimInactive(activeCharacterId(this));
  }

  void syncBridge() {
   livePose = pose; liveText = text; liveSubject = subject; liveStarted = started;
   livePlugged = plugged; liveBattery = battery;
   livePaused = !p.getBoolean("enabled", false);
  }

  void updateWinLayout() {
   if (!visible || stripRoot == null) return;
   int wantH = (lounging && p.getBoolean("lounge", true)) ? 312 : 256;
   if (wantH == lastWinH) return;
   WindowManager.LayoutParams l = new WindowManager.LayoutParams(-1, wantH, 2038,
    8 | 16 | 256 | 512 | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
   l.y = -200; l.gravity = Gravity.TOP | Gravity.LEFT; l.layoutInDisplayCutoutMode = 1; l.setTitle("PerchStrip");
   try { wm.updateViewLayout(stripRoot, l); lastWinH = wantH; } catch (RuntimeException ignored) {}
  }

  // GLES 2.0 spring flight overlay (Home -> Top Strip AND Top Strip <-> Keyboard!)
  FlyGlOverlay flyOverlay;
  final FlyGlOverlay.Listener flyListener = new FlyGlOverlay.Listener() {
   @Override public void onFlyProgress(float reveal, boolean settled) {
    if (kbdFlyDown) {
     final PeekHandsView pv = peekHands;
     if (pv != null && reveal >= 0.99f) pv.post(() -> { if (peekHands == pv) pv.setVisibility(View.VISIBLE); });
     if (settled) handler.post(Stage.this::finishKbdFlyDown);
     return;
    }
    if (kbdFlyUp) {
     liveFlyStripAlpha = reveal;
     if (stripRoot != null && !panelHiddenForHome) stripRoot.post(() -> {
      if (stripRoot != null) stripRoot.setAlpha(1f);
     });
     if (settled) handler.post(Stage.this::finishKbdFlyUp);
     return;
    }
    liveFlyStripAlpha = reveal;
    if (stripRoot != null && !panelHiddenForHome) stripRoot.post(() -> {
     if (stripRoot != null) stripRoot.setAlpha(Rules.clamp(liveFlyStripAlpha, 0f, 1f));
    });
    if (panel != null && !panelHiddenForHome) panel.postInvalidateOnAnimation();
    if (settled) {
     synchronized (SM_LOCK) { stateMachine.onFlightSettled(); }
     handler.post(Stage.this::finishFlyToStrip);
    }
   }
  };

  void startFlyToTop() {
   if (!visible || !Settings.canDrawOverlays(this)) return;
   stopFly();
   updateStripSlotFromPrefs(this);
   float sw, sh, sx, sy, shFig, ex, ey, es;
   synchronized (SM_LOCK) {
    sw = Math.max(1, liveScreenW);
    sh = Math.max(1, liveScreenH);
    sx = sw * 0.50f;
    shFig = sh * 0.60f;
    sy = sh * 0.89f - shFig * 0.5f;
    ex = sharedStripSlot.cx;
    ey = sharedStripSlot.cy;
    es = sharedStripSlot.size;
   }
   flyOverlay = new FlyGlOverlay(this, flyListener);
   flyOverlay.setCharacter(activeCharacterId(this));
   liveFlyOverlayActive = true;
   liveFlyStripAlpha = 0f;
   WindowManager.LayoutParams fp = new WindowManager.LayoutParams((int) sw, (int) sh, 2038, 8 | 16 | 256 | 512, PixelFormat.TRANSLUCENT);
   fp.x = 0;
   fp.y = -200;
   fp.gravity = Gravity.TOP | Gravity.LEFT;
   fp.layoutInDisplayCutoutMode = 1;
   fp.setTitle("PerchFly");
   try {
    wm.addView(flyOverlay, fp);
    flyOverlay.startFlight(sx, sy, shFig, ex, ey, es);
   } catch (RuntimeException ex2) {
    flyOverlay.release();
    flyOverlay = null;
    liveFlyOverlayActive = false;
    liveFlyStripAlpha = 1f;
   }
  }

  void startKbdFlight(boolean goingDown, int kbTop) {
   if (!visible || !Settings.canDrawOverlays(this) || kbTop <= 0) return;
   stopFly();
   updateStripSlotFromPrefs(this);
   float sw = Math.max(1, liveScreenW);
   float sh = Math.max(1, liveScreenH);
   float stripX = sharedStripSlot.cx <= sw * 0.5f ? 132f : (sw - 132f);
   float stripY = 104f;
   float kbdX = sw * 0.50f;
   float kbdY = Math.max(240f, kbTop - 86f);
   kbdFlyDown = goingDown;
   kbdFlyUp = !goingDown;
   if (stripGl != null) stripGl.setActive(false); // single Perch — never duplicate at top during flight!
   if (stripRoot != null) stripRoot.setAlpha(1f);
   flyOverlay = new FlyGlOverlay(this, flyListener);
   flyOverlay.setCharacter(activeCharacterId(this));
   liveFlyOverlayActive = true;
   WindowManager.LayoutParams fp = new WindowManager.LayoutParams((int) sw, (int) sh, 2038, 8 | 16 | 256 | 512, PixelFormat.TRANSLUCENT);
   fp.x = 0;
   fp.y = -200;
   fp.gravity = Gravity.TOP | Gravity.LEFT;
   fp.layoutInDisplayCutoutMode = 1;
   fp.setTitle("PerchFly");
   try {
    wm.addView(flyOverlay, fp);
    if (goingDown) flyOverlay.startKbdArc(stripX, stripY, 210f, kbdX, kbdY, 224f, true);
    else flyOverlay.startKbdArc(kbdX, kbdY, 224f, stripX, stripY, 198f, false);
   } catch (RuntimeException ex2) {
    flyOverlay.release();
    flyOverlay = null;
    liveFlyOverlayActive = false;
    kbdFlyDown = false;
    kbdFlyUp = false;
    if (goingDown && peekHands != null) peekHands.setVisibility(View.VISIBLE);
    if (!goingDown && stripGl != null) stripGl.setActive(!panelHiddenForHome && !keyboard);
   }
  }

  void finishKbdFlyDown() {
   kbdFlyDown = false;
   stopFly();
   liveFlyStripAlpha = 1f;
   if (stripRoot != null) stripRoot.setAlpha(1f);
   if (peekHands != null) {
    peekHands.setVisibility(View.VISIBLE);
    peekHands.setDialogue(text);
    peekHands.triggerLanding();
   }
  }

  void finishKbdFlyUp() {
   kbdFlyUp = false;
   stopFly();
   liveFlyStripAlpha = 1f;
   if (stripRoot != null) stripRoot.setAlpha(1f);
   if (stripGl != null) stripGl.setActive(!panelHiddenForHome && !keyboard);
   if (stripBg != null && !panelHiddenForHome) stripBg.invalidate();
   if (panel != null && !panelHiddenForHome) panel.invalidate();
  }

  void finishFlyToStrip() {
   stopFly();
   liveFlyStripAlpha = 1f;
   if (stripRoot != null) stripRoot.setAlpha(1f);
   if (stripBg != null && !panelHiddenForHome) stripBg.invalidate();
   boolean showCompanion = !panelHiddenForHome && !panelHiddenForApp;
   if (panel != null) {
    panel.setVisibility(showCompanion ? View.VISIBLE : View.INVISIBLE);
    if (showCompanion) panel.invalidate();
   }
   if (stripGl != null) {
    stripGl.setVisibility(showCompanion ? View.VISIBLE : View.INVISIBLE);
    stripGl.setActive(showCompanion && !keyboard && !kbdFlyDown && !kbdFlyUp);
   }
  }

  void stopFly() {
   liveFlyOverlayActive = false;
   if (flyOverlay != null) {
    FlyGlOverlay fv = flyOverlay;
    flyOverlay = null;
    fv.stopAndPause();
    fv.release(); // queue EGL teardown while surface is still valid
    detach(fv);   // then remove view; surfaceDestroyed() sees released and returns immediately
   }
  }

  public void onCreate() {
   super.onCreate();
   p = prefs(this); stageInstance = this; lastActiveAt = now(); startedAt = now();
   PerchAssetCache.preloadAsync(getApplicationContext());
   audio = getSystemService(AudioManager.class);
   powerMgr = getSystemService(PowerManager.class);
   keyguardMgr = getSystemService(KeyguardManager.class);
   usageMgr = getSystemService(UsageStatsManager.class);
   wm = getSystemService(WindowManager.class);
   wm.getDefaultDisplay().getRealSize(resolution);
   if (resolution.x > 0 && resolution.y > 0) {
    liveScreenW = resolution.x;
    liveScreenH = resolution.y;
   }
   updateStripSlotFromPrefs(this);

   getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("strip", "Perch controls", NotificationManager.IMPORTANCE_LOW));
   serviceState = "Starting";
   PendingIntent pauseIntent = PendingIntent.getBroadcast(this, 1, new Intent(this, Pause.class), PendingIntent.FLAG_IMMUTABLE);
   startForeground(1, new Notification.Builder(this, "strip").setSmallIcon(android.R.drawable.ic_menu_view).addAction(android.R.drawable.ic_media_pause, "Pause", pauseIntent).setContentTitle("Perch").setContentText("Adjust poses or pause").setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE)).build());
   stripRoot = new FrameLayout(this);
   stripBg = new StripBgView();
   stripGl = new StripGlView(this);
   panel = new Panel();
   // Layer order: sky -> speech bubble/HUD -> LIVE 3D bust ON TOP so raised hands float OVER the bubble edge!
   FrameLayout.LayoutParams fullLp = new FrameLayout.LayoutParams(
    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
   FrameLayout.LayoutParams glLp = new FrameLayout.LayoutParams(380, 198, Gravity.TOP | Gravity.LEFT);
   stripRoot.addView(stripBg, fullLp);
   stripRoot.addView(panel, fullLp);
   stripRoot.addView(stripGl, glLp);
   try (InputStream s = getAssets().open("reactions.json")) { lines = new JSONObject(new Scanner(s, "UTF-8").useDelimiter("\\A").next()); }
   catch (Exception e) { android.util.Log.e("Perch", "Caption bank unavailable", e); lines = new JSONObject(); }

   try {
    Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    if (b != null) { int lvl = b.getIntExtra("level", -1), sc = b.getIntExtra("scale", 100); if (lvl >= 0 && sc > 0) battery = lvl * 100 / sc; plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0; }
   } catch (RuntimeException ignored) {}
   try { Intent h = registerReceiver(null, new IntentFilter(Intent.ACTION_HEADSET_PLUG)); if (h != null) { headsetInit = true; headphones = h.getIntExtra("state", 0) == 1; } } catch (RuntimeException ignored) {}
   try { Intent w = registerReceiver(null, new IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION)); if (w != null) { int st = w.getIntExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_UNKNOWN); if (st == WifiManager.WIFI_STATE_ENABLED || st == WifiManager.WIFI_STATE_DISABLED) { wifiInit = true; wifiOn = st == WifiManager.WIFI_STATE_ENABLED; } } } catch (RuntimeException ignored) {}
   airplaneOn = isAirplaneNow();
   silentLast = ringerMode() == AudioManager.RINGER_MODE_SILENT;
   dnd = dndNow();
   // Permission-free torch awareness pinned explicitly to Stage handler.
   try {
    CameraManager cm = getSystemService(CameraManager.class);
    if (cm != null) {
     torchReadyAt = now() + 1000L;
     torchCb = new CameraManager.TorchCallback() {
      public void onTorchModeUnavailable(String id) {
       try { String ev = torchState.update(id, false, now(), torchReadyAt); if (!ev.isEmpty()) offerSystem(ev, now()); } catch (RuntimeException ignored) {}
      }
      public void onTorchModeChanged(String id, boolean enabled) {
       try { String ev = torchState.update(id, enabled, now(), torchReadyAt); if (!ev.isEmpty()) offerSystem(ev, now()); } catch (RuntimeException ignored) {}
      }
     };
     cm.registerTorchCallback(torchCb, handler);
    }
   } catch (RuntimeException ignored) { torchCb = null; }
   // Zero-permission ColorOS 6 app-drawer observer (1=Home, 0=Drawer/App, ~2 ms latency).
   liveDrawerOpen = readLauncherDrawerOpen();
   try {
    Uri drawerUri = Settings.Secure.getUriFor(DRAWER_STATE_KEY);
    if (drawerUri != null) {
     drawerObserver = new ContentObserver(handler) {
      @Override public void onChange(boolean selfChange) {
       onDrawerStateChanged(readLauncherDrawerOpen());
      }
     };
     getContentResolver().registerContentObserver(drawerUri, false, drawerObserver);
    }
   } catch (RuntimeException ignored) { drawerObserver = null; }
   lastOrientation = getResources().getConfiguration().orientation;

   watchThread = new HandlerThread("PerchWatch", android.os.Process.THREAD_PRIORITY_DEFAULT);
   watchThread.start();
   watchHandler = new Handler(watchThread.getLooper());
   threatThread = new HandlerThread("PerchThreat", android.os.Process.THREAD_PRIORITY_BACKGROUND);
   threatThread.start();
   threatHandler = new Handler(threatThread.getLooper());

   IntentFilter f = new IntentFilter();
   for (String a : new String[] { Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_PRESENT, Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED, Intent.ACTION_BATTERY_CHANGED, Intent.ACTION_HEADSET_PLUG, WifiManager.WIFI_STATE_CHANGED_ACTION, Intent.ACTION_AIRPLANE_MODE_CHANGED, AudioManager.RINGER_MODE_CHANGED_ACTION, NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED }) f.addAction(a);
   f.addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED); f.addAction(Intent.ACTION_TIME_CHANGED);
   registerReceiver(events, f);
   try {
    sysObserver = new ContentObserver(handler) {
     @Override public void onChange(boolean selfChange, Uri uri) {
      if (p == null || !p.getBoolean("enabled", false)) return;
      String path = uri == null ? "" : uri.getPath();
      if (path != null && path.contains("volume")) sampleVolume(now());
     }
    };
    getContentResolver().registerContentObserver(Settings.System.CONTENT_URI, true, sysObserver);
   } catch (RuntimeException ignored) {}
   updateAlarm();
  }

  public int onStartCommand(Intent i, int flags, int id) {
   if (!p.getBoolean("enabled", false) || !Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY; }
   livePaused = false; failures = 0;
   updateStripSlotFromPrefs(this);
   String cmd = i == null ? null : i.getStringExtra("cmd");
   if ("flyPreview".equals(cmd)) {
    panelHiddenForHome = false;
    if (stripRoot != null) stripRoot.setVisibility(View.VISIBLE);
    if (stripGl != null) stripGl.setActive(true);
    startFlyToTop();
    wake();
    return START_STICKY;
   }
   if ("loungePreview".equals(cmd)) {
    lastActiveAt = now() - 30000L;
    until = 0L; priorityUntil = 0L; alarmUntil = 0L;
    text = ""; pose = "idle"; lounging = true;
    updateWinLayout();
    if (stripRoot != null) stripRoot.setVisibility(View.VISIBLE);
    if (stripGl != null) { stripGl.setLoungeMode(true); stripGl.setActive(true); }
    if (panel != null) panel.invalidate();
    wake();
    return START_STICKY;
   }
   if (cmd != null && !cmd.isEmpty()) { pendingHint = cmd; pendingHintAt = now(); lastActiveAt = now(); lounging = false; }
   String s = i == null ? "" : i.getStringExtra("pose");
   if ("boot".equals(s)) boot = true;
   else if ("Collection".equals(s)) {
    if (!ringing && now() >= priorityUntil) {
     lastActiveAt = now(); lounging = false; show("wink", panel.frameCount() + " frames and " + lineCount() + " lines!", 5200); priorityUntil = until;
    }
   } else if ("Ring".equals(s) || "Alarm".equals(s) || "Peek".equals(s)) special(s);
   else if (s != null && !s.isEmpty()) {
    String pname = Rules.isKnownPose(s) ? s : "idle";
    String cap = s.equals("nap") ? "Just five more minutes..." : s.equals("rest") ? "Look away for a bit?" : s.equals("angry") ? "Hmm?" : s.equals("sideeye") ? "Wait a second..." : "Hi, it's me!";
    lastActiveAt = now(); lounging = false;
    picker.record(pname, System.currentTimeMillis());
    show(pname, cap, 5000);
   }
   lastMinute = -1; updateWinLayout(); startFastWatcher(); wake(); return START_STICKY;
  }

  View meter;
  void watchKeyboard() {
   if (!p.getBoolean("peek", true)) {
    if (meter != null) { detach(meter); meter = null; }
    return;
   }
   if (meter != null) return;
   WindowManager.LayoutParams lp = new WindowManager.LayoutParams(1, -1, 2038,
    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
    WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM, PixelFormat.TRANSLUCENT);
   lp.gravity = Gravity.LEFT | Gravity.TOP;
   lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
   lp.setTitle("PerchHeight"); lp.alpha = 0;
   View probe = new View(this);
   probe.addOnLayoutChangeListener((v, l, t2, r, b, ol, ot, or2, ob) -> {
    if ((b - t2) != (ob - ot)) wake(); // ~16 ms instant launch when keyboard opens or closes!
   });
   if (now() < probeRetry) return;
   try { wm.addView(probe, lp); meter = probe; } catch (RuntimeException ex) { probeRetry = now() + 30000; }
  }
  int failures; long probeRetry;
  void detach(View view) { try { wm.removeViewImmediate(view); } catch (IllegalArgumentException ignored) {} }

  void suspendPanel() {
   stopFastWatcher();
   hide(); wasOn = false; current = ""; keyboard = ringing = false; lounging = false; lastWinH = 0; panelHiddenForHome = false;
   last = System.currentTimeMillis(); lastEventTs = last; lastEventPkg = ""; lastEventCls = "";
   until = priorityUntil = 0; pose = "idle"; text = "";
   serviceState = "Waiting for unlocked portrait";
   Rules.ExpressionEngine.resetHistory(); picker.reset(); ctx.clear(); eventQ.clear();
   pendingHint = ""; pendingHintAt = 0; chainNext = ""; chainAt = 0; softQuietUntil = 0; rapidUntil = 0; ringWowUsed = false;
   brightBase = -1; brightCand = -1; volBase = -1; volCand = -1; btBase = -1; btCand = -1;
   clearPendingApp();
   handler.removeCallbacks(drawerCloseVerify); drawerClosePending = false;
   callerName = ""; callerAt = 0L; lastContact = ""; lastAppLabel = ""; lastThreatSize = ""; socialAt.clear(); typingAt.clear();
   liveKeyguard = keyguardMgr != null && keyguardMgr.isKeyguardLocked();
   syncBridge(); notifyWall();
  }

  void hide() {
   stopFly();
   kbdFlyDown = false; kbdFlyUp = false;
   handler.removeCallbacks(drawerCloseVerify); drawerClosePending = false;
   detachPeekHands();
   if (meter != null) { detach(meter); meter = null; }
   if (visible) {
    if (stripGl != null) stripGl.setActive(false);
    detach(stripRoot);
    visible = false; lastWinH = 0; panelHiddenForHome = false;
   }
  }

  public void onDestroy() {
   destroyed = true;
   stopFastWatcher();
   if (watchHandler != null) watchHandler.removeCallbacksAndMessages(null);
   if (watchThread != null) { watchThread.quitSafely(); watchThread = null; watchHandler = null; }
   if (threatHandler != null) threatHandler.removeCallbacksAndMessages(null);
   if (threatThread != null) { threatThread.quitSafely(); threatThread = null; threatHandler = null; }
   handler.removeCallbacksAndMessages(null);
   if (sysObserver != null) { try { getContentResolver().unregisterContentObserver(sysObserver); } catch (RuntimeException ignored) {} sysObserver = null; }
   try { unregisterReceiver(events); } catch (IllegalArgumentException ignored) {}
   if (drawerObserver != null) {
    try { getContentResolver().unregisterContentObserver(drawerObserver); } catch (RuntimeException ignored) {}
    drawerObserver = null;
   }
   if (torchCb != null) {
    try {
     CameraManager cm = getSystemService(CameraManager.class);
     if (cm != null) cm.unregisterTorchCallback(torchCb);
    } catch (RuntimeException ignored) {}
    torchCb = null;
   }
   appCats.clear();
   clearPendingApp();
   hide();
   if (stripGl != null) { stripGl.release(); stripGl = null; }
   if (stripBg != null) { stripBg.release(); stripBg = null; }
   if (panel != null) panel.release();
   stageInstance = null; serviceState = "Stopped";
   picker.reset(); ctx.clear(); Rules.ExpressionEngine.resetHistory();
   liveWallVisible = false; syncBridge(); notifyWall(); super.onDestroy();
  }

  long now() { return SystemClock.elapsedRealtime(); }

  void show(String s, String caption, long duration) {
   started = now(); pose = s; text = caption; until = started + duration;
   if (caption != null && !caption.isEmpty()) { lastActiveAt = started; lounging = false; }
   syncBridge();
   if (panel != null && !panelHiddenForHome) panel.invalidate();
   notifyWall();
  }

  long nextComment, nextHome, nextApp;
  final Map<String, ArrayList<Integer>> bags = new HashMap<>();
  final Map<String, Integer> previous = new HashMap<>();
  int lineCount() {
   int total = 0; Iterator<String> keys = lines.keys();
   while (keys.hasNext()) { JSONArray list = lines.optJSONArray(keys.next()); if (list != null) total += list.length(); }
   return total;
  }
  String caption(String key) {
   if (key == null) key = "";
   boolean hi = p.getBoolean("hinglish", false);
   String use = Rules.captionKey(key, hi, lines.optJSONArray(key + "#hi") != null);
   JSONArray list = lines.optJSONArray(use);
   if (list == null || list.length() == 0) { use = Rules.resolveKey(key, false, lines.optJSONArray("Other") != null); list = lines.optJSONArray(use); }
   if (list == null || list.length() == 0) return "";
   ArrayList<Integer> bag = bags.get(use);
   if (bag == null || bag.isEmpty()) {
    bag = new ArrayList<Integer>();
    for (int i = 0; i < list.length(); i++) bag.add(Integer.valueOf(i));
    Collections.shuffle(bag, random);
    Integer prev = previous.get(use);
    if (bag.size() > 1 && prev != null && bag.get(0).equals(prev)) Collections.swap(bag, 0, 1);
    bags.put(use, bag);
   }
   int i = bag.remove(0).intValue(); previous.put(use, Integer.valueOf(i));
   String out = list.optString(i).replace("{frames}", "" + panel.frameCount()).replace("{lines}", "" + lineCount()).replace("{count}", photoCount >= 0 ? "" + photoCount : "some");
   if (out.indexOf('{') >= 0) {
    out = out.replace("{contact}", safeLabel(lastContact, 28).isEmpty() ? "Someone" : safeLabel(lastContact, 28))
     .replace("{app}", safeLabel(lastAppLabel, 24).isEmpty() ? "an app" : safeLabel(lastAppLabel, 24))
     .replace("{size}", lastThreatSize == null || lastThreatSize.isEmpty() ? "a lot of space" : lastThreatSize)
     .replace("{pct}", "");
   }
   return out;
  }
  void quietBeat(long t) {
   chainNext = ""; chainAt = 0;
   long ms = System.currentTimeMillis();
   nextFun = t + 18000 + random.nextInt(19000);
   if (keyboard || ringing || t < priorityUntil) return;
   boolean chat = p.getBoolean("chatter", true) && t >= nextComment && t >= softQuietUntil;
   String kind = current.isEmpty() ? "Home" : appCategory(current);
   String face = pickFor(kind, t);
   int roll = random.nextInt(6);
   String key = Rules.idleKey(kind, face, roll);
   String line = "";
   if (chat) {
    if (random.nextInt(4) == 0) {
     String mood = Rules.mood(ms, battery, plugged, headphones, t < rapidUntil, !subject.isEmpty());
     line = caption("mood:" + mood);
    }
    if (line.isEmpty()) line = caption(key);
    nextComment = t + 112000 + random.nextInt(68000);
   }
   long dur = face.equals("nap") ? 11000 : chat ? 5600 : face.equals("wink") ? 750 : 2300;
   show(face, line, dur);
   String next = "";
   if (face.equals("lookLeft")) next = "look";
   else if (face.equals("blink")) next = "blink";
   else if (face.equals("doze")) next = "blink";
   else if (face.equals("read")) next = "think";
   else if (face.equals("lookDown")) next = "lookLeft";
   else if (face.equals("sit")) next = "idle";
   if (!next.isEmpty() && !chat && random.nextInt(3) == 0) { chainNext = next; chainAt = t + dur; }
  }
  void reactions(long t) {
   long ms = System.currentTimeMillis();
   if (nextAlarm > 0 && ms >= nextAlarm) updateAlarm();
   boolean ring = p.getBoolean("calls", true) && audio != null && audio.getMode() == AudioManager.MODE_RINGTONE;
   boolean alarm = alarmUntil > t && p.getBoolean("alarms", true);
   panel.getWindowVisibleDisplayFrame(bounds); wm.getDefaultDisplay().getRealSize(resolution);
   if (resolution.x > 0 && resolution.y > 0) { liveScreenW = resolution.x; liveScreenH = resolution.y; }
   watchKeyboard();
   boolean imeByBounds = Rules.keyboard(resolution.y, bounds.bottom);
   boolean imeByMeter = meter != null && Rules.keyboard(resolution.y - 200, meter.getHeight());
   boolean ime = p.getBoolean("peek", true) && (imeByBounds || imeByMeter);
   int kbTop = -1;
   if (imeByMeter) {
    int srid = getResources().getIdentifier("status_bar_height", "dimen", "android");
    int statusH = srid > 0 ? getResources().getDimensionPixelSize(srid) : dp(28);
    kbTop = meter.getHeight() + statusH;
   } else if (imeByBounds) {
    kbTop = Math.max(0, bounds.bottom - 200);
   }
   if (ime) {
    if (!keyboard) {
     // Keyboard just opened: launch highly visible flight from top nav bar straight onto Gboard!
     showPeekHands(kbTop, true);
     startKbdFlight(true, kbTop);
    } else {
     showPeekHands(kbTop, kbdFlyDown);
    }
   } else {
    if (keyboard) {
     // Keyboard just closed: detach 3D keyboard companion & fly smoothly back up to top bar!
     int retTop = lastKbTop > 0 ? lastKbTop : Math.max(400, (int) (resolution.y * 0.62f));
     detachPeekHands();
     startKbdFlight(false, retTop);
    } else {
     detachPeekHands();
    }
   }
   boolean peek = ime && !keyboard && t >= peekAfter;
   keyboard = ime;
   if (lastMinute != ms / 60000) {
    subject = p.getBoolean("study", true) ? Rules.safeStudy(p.getString("plan", PLAN), ms) : "";
    if (subject.isEmpty()) nextStudy = 0;
   }
   String event = Rules.priority(ring, alarm, peek, !subject.isEmpty() && t >= nextStudy && t >= priorityUntil && t >= until);
   if (event.equals("Ring")) { if (!ringing || t >= until) special(event); }
   else if (event.equals("Alarm")) { special(event); alarmUntil = 0; }
   else if (event.equals("Peek") && t >= priorityUntil) { special(event); peekAfter = t + 12000; }
   else if (event.equals("Study")) {
    if (nextStudy == 0 || !subject.equals("Java + DSA")) show(pickFor("Study", t), caption("Study"), 6500);
    else show(pickFor("Night", t), caption("Night"), 4300);
    nextStudy = t + 30 * 60000L;
   }
   int morning = Rules.morning(ms);
   if (morning != 0 && t >= until && event.isEmpty() && p.getBoolean("college", true) && p.getInt("greeted", 0) != morning) {
    p.edit().putInt("greeted", morning).apply();
    show(pickFor("Morning", t), caption("Morning"), 6000);
   }
   if (ringing && !ring) {
    boolean hadCaller = !callerName.isEmpty() && now() - callerAt < 120000L;
    if (hadCaller && p.getBoolean("messages", true) && t >= until && now() >= priorityUntil) {
     lastContact = callerName; lastAppLabel = "Phone";
     show(pickFor("CallEnd", t), caption("CallEnd"), 3600); priorityUntil = until;
    }
   }
   if (!ring && callerName.length() > 0 && (ringing || now() - callerAt > 20000L)) { callerName = ""; callerAt = 0L; }
   if (!ring) ringWowUsed = false;
   ringing = ring;
  }

  public void run() {
   if (!p.getBoolean("enabled", false) || !Settings.canDrawOverlays(this)) { stopSelf(); return; }
   boolean interactive = powerMgr != null && powerMgr.isInteractive();
   boolean locked = keyguardMgr != null && keyguardMgr.isKeyguardLocked();
   boolean portrait = getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
   if (!interactive || locked || !portrait) {
    synchronized (SM_LOCK) { stateMachine.syncPowerAndLock(interactive, locked, portrait); }
    suspendPanel();
    return;
   }
   if (visible && !stripRoot.isAttachedToWindow()) hide();
   if (!visible) {
    int wantH = 212;
    WindowManager.LayoutParams l = new WindowManager.LayoutParams(-1, wantH, 2038,
     8 | 16 | 256 | 512 | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
    l.y = -200; l.gravity = Gravity.TOP | Gravity.LEFT; l.layoutInDisplayCutoutMode = 1; l.setTitle("PerchStrip");
    try {
     wm.addView(stripRoot, l); visible = true; lastWinH = wantH; failures = 0; serviceState = "Running";
     if (stripGl != null) stripGl.setActive(!panelHiddenForHome && !keyboard && !kbdFlyDown && !kbdFlyUp);
    }
    catch (RuntimeException ex) {
     android.util.Log.w("Perch", "Window attach failed", ex);
     int delay = Rules.retryDelay(failures++);
     if (delay < 0 || !Settings.canDrawOverlays(this)) { stopSelf(); return; }
     serviceState = "Retrying overlay"; handler.postDelayed(this, delay); return;
    }
   } else updateWinLayout();

   liveKeyguard = false;
   Rules.PerchState st;
   synchronized (SM_LOCK) {
    stateMachine.wallVisible = liveWallVisible;
    st = stateMachine.syncPowerAndLock(true, false, true);
   }
   applyPanelVisibilityForState(st);
   startFastWatcher();

   long t = now(); boolean fresh = !wasOn; wasOn = true;
   if (fresh) {
    session = t; lastActiveAt = t; lounging = false; nextBreak = 0; nextFun = t + 19000;
    nextHome = Math.max(nextHome, t + 45000); nextComment = Math.max(nextComment, t + 33000); nextBlink = t + 3500;
   }
   if (boot) { emit("First unlock", t, 4800); boot = false; plugPending = false; }
   else if (plugPending && !ringing && t >= priorityUntil && !(alarmUntil > t)) { emit("Charging", t, 4300); plugPending = false; }
   else if (fresh && until <= t) show("look", "", 1250);
   reactions(t);
   if (!pendingThreatKind.isEmpty()) {
    String pk = pendingThreatKind, pa = pendingThreatApp;
    pendingThreatKind = ""; pendingThreatApp = "";
    handleThreat(pk, pa, "");
   }
   if (keyboard || ringing || alarmUntil > t || t < priorityUntil) { lastActiveAt = t; lounging = false; }
   if (rotationPending) {
    if (t - rotationAt > 15000) rotationPending = false;
    else if (p.getBoolean("sysEvents", true) && !ringing && !(alarmUntil > t) && t >= until && t >= priorityUntil) { rotationPending = false; offerSystem("Screen rotation", t); }
   }
   if (!p.getBoolean("sysEvents", true)) eventQ.clear();
   if (eventQ.has(t)) {
    boolean blocked = ringing || (alarmUntil > t) || (audio != null && audio.getMode() == AudioManager.MODE_RINGTONE);
    if (blocked) eventQ.clear();
    else if (t >= until && t >= priorityUntil && !keyboard) {
     String ev = eventQ.take(t, false);
     if (!ev.isEmpty()) fireSystem(ev, t);
    }
   } else if (!eventQ.pending.isEmpty() && t - eventQ.at > eventQ.ttl) eventQ.clear();
   if (!pendingHint.isEmpty()) {
    if (t - pendingHintAt > 8000) pendingHint = "";
    else if (t >= until && t >= priorityUntil && !ringing && !(alarmUntil > t) && !keyboard) {
     String hk = hintKey(pendingHint); pendingHint = "";
     if (!hk.isEmpty()) show(pickFor(hk, t), caption(hk), 3600);
    }
   }
   sampleSystem(t);
   if (lastGuardCheckAt == 0L || t - lastGuardCheckAt >= 10000L) { lastGuardCheckAt = t; checkGuard(t); }
   if (t - startedAt >= 20000L && (lastStorageScanAt == 0L || t - lastStorageScanAt >= 300000L)) { lastStorageScanAt = t; scheduleStorageScan(); }
   processPendingApp(t);
   boolean onHomeNow = isOnHomeState() && !liveDrawerOpen;
   long interval = p.getInt("minutes", 30) * 60000L;
   boolean canLounge = p.getBoolean("seamless", true) && p.getBoolean("lounge", true) && p.getBoolean("body", true)
    && !onHomeNow && !liveLockActivityVisible && !liveFlyOverlayActive && !keyboard && !ringing && !(alarmUntil > t) && t >= priorityUntil && t >= until && text.isEmpty() && (t - lastActiveAt >= 26000L);
   if (canLounge != lounging) {
    lounging = canLounge;
    updateWinLayout();
    if (stripGl != null) {
     stripGl.setLoungeMode(lounging);
     stripGl.setActive(!panelHiddenForHome && !keyboard && !kbdFlyDown && !kbdFlyUp);
    }
    if (!panelHiddenForHome) panel.invalidate();
   }
   if (until <= t) {
    if (p.getBoolean("breaks", true) && t - session >= interval && t >= nextBreak) {
     lastActiveAt = t; lounging = false;
     String[] reminders = { "Stretch with me?", "Water break?", "Your eyes deserve a rest.", "Shoulders down. Breathe.", "Let's look out the window.", "Shake out those hands!", "Blink with me?", "Time for a tiny walk?" };
     show(pickFor("Stretch", t), reminders[random.nextInt(reminders.length)], 6500); nextBreak = t + interval;
    } else if (lounging) {
     if (!panelHiddenForHome) panel.invalidate();
    } else if (t >= nextFun) {
     quietBeat(t);
    } else if (!chainNext.isEmpty() && t >= chainAt && !ringing && t >= priorityUntil) {
     String cn = chainNext; chainNext = ""; show(cn, "", 900); picker.record(cn, System.currentTimeMillis());
    } else if (t >= nextBlink) { nextBlink = t + 3500 + random.nextInt(5000); show("blink", "", 135); }
    else if (!pose.equals("idle")) show("idle", "", 0);
   }
   syncBridge();
   long minute = System.currentTimeMillis() / 60000;
   if (lastMinute != minute) {
    lastMinute = minute;
    if (!panelHiddenForHome) panel.invalidate();
    notifyWall();
   }
   handler.removeCallbacks(this);
   handler.postDelayed(this, lounging ? 195 : pose.equals("blink") ? 135 : 1100);
  }

  class Panel extends View {
   final Map<String, Bitmap> pics = new HashMap<String, Bitmap>();
   final Set<String> tried = new HashSet<String>();
   final Set<String> available = new HashSet<String>();
   final Paint ink = new Paint(3);
   final RectF dest = new RectF();
   final Path sparklePath = new Path();
   final Rules.StripSlot slot = new Rules.StripSlot();
   LinearGradient cachedBg, cachedShadow;
   int cachedW = -1, cachedH = -1, cachedBgTop = 0, cachedBgBot = 0, cachedShH = -1;
   boolean cachedDark = false;

   Panel() {
    super(Stage.this);
    try {
     String[] list = getAssets().list("");
     if (list != null) for (String f : list) if (f.endsWith(".png")) available.add(f.substring(0, f.length() - 4));
    } catch (IOException e) { android.util.Log.w("Perch", "Asset list unavailable", e); }
    if (available.isEmpty()) for (String s : Rules.ALL_POSES) available.add(s);
   }
   int frameCount() {
    int n = 0; for (String s : Rules.ALL_POSES) if (available.contains(s)) n++;
    return n > 0 ? n : Rules.ALL_POSES.length;
   }
   Bitmap pic(String name) {
    if (name == null) return null;
    if (pics.containsKey(name)) return pics.get(name);
    if (tried.contains(name)) return null;
    tried.add(name);
    Bitmap b = null;
    if (available.contains(name) || available.isEmpty()) {
     try (InputStream f = getAssets().open(name + ".png")) { b = BitmapFactory.decodeStream(f); }
     catch (IOException e) { android.util.Log.w("Perch", "Pose unavailable: " + name); }
    }
    if (b != null) pics.put(name, b);
    return b;
   }
   void trimUnused() {
    Iterator<Map.Entry<String, Bitmap>> it = pics.entrySet().iterator();
    while (it.hasNext()) {
     Map.Entry<String, Bitmap> e = it.next();
     String k = e.getKey();
     if (k.equals("idle") || k.equals(pose)) continue;
     Bitmap b = e.getValue();
     if (b != null && !b.isRecycled()) b.recycle();
     it.remove();
     tried.remove(k);
    }
   }
   // Perch 3.9: Zero-allocation sky layer underneath the live 3D TextureView bust!
   private final RectF stripBubbleRect = new RectF();
   private final Paint stripStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
   private long stripAnimEpoch = SystemClock.uptimeMillis();
   private String stripLastText = "";
   private String stripLastPose = "";
   private long stripBounceAt = 0L;
   private boolean stripLastOnLeft = true;
   private long cachedClockMin = -1L;
   private String cachedClockStr = "";

   private void drawMiniHeart(Canvas c, float cx, float cy, float s, int color) {
    sparklePath.reset();
    sparklePath.moveTo(cx, cy + s * 0.65f);
    sparklePath.cubicTo(cx - s * 1.15f, cy - s * 0.1f, cx - s * 0.72f, cy - s * 0.95f, cx, cy - s * 0.25f);
    sparklePath.cubicTo(cx + s * 0.72f, cy - s * 0.95f, cx + s * 1.15f, cy - s * 0.1f, cx, cy + s * 0.65f);
    sparklePath.close();
    ink.setColor(color);
    c.drawPath(sparklePath, ink);
   }

   void release() {
    for (Bitmap b : pics.values()) if (b != null && !b.isRecycled()) b.recycle();
    pics.clear(); tried.clear();
   }

   protected void onDraw(Canvas c) {
    if (panelHiddenForHome || panelHiddenForApp) return;
    int w = getWidth(), winH = getHeight();
    int h = Math.min(winH, 200);
    long ms = System.currentTimeMillis();
    long nowMs = now();
    long upMs = SystemClock.uptimeMillis();
    float tSec = (upMs - stripAnimEpoch) * 0.001f;
    boolean classicCream = p.getBoolean("classicCream", true);
    boolean dark = !classicCream && Rules.seamlessDark(ms, true);
    int textMain = dark ? 0xfff6efff : 0xff3b2c44;
    int textClock = dark ? 0xffcbbde4 : 0xff6e5b86;

    // Sync overall overlay alpha during HOME->STRIP handoff only (keep top sky visible during kbd flight!)
    float stripAlpha = (liveFlyOverlayActive && !kbdFlyDown && !kbdFlyUp) ? Rules.clamp(liveFlyStripAlpha, 0f, 1f) : 1f;
    if (stripRoot != null) stripRoot.setAlpha(stripAlpha);
    if (stripAlpha <= 0.005f) return;

    if (lounging && p.getBoolean("lounge", true) && text.isEmpty()) {
     if (p.getBoolean("cornerClock", true)) {
      ink.setTypeface(Typeface.DEFAULT_BOLD); ink.setTextAlign(Paint.Align.RIGHT);
      ink.setTextSize(17); ink.setColor(textClock);
      c.drawText(Rules.clock(ms), w - 18, 28, ink);
     }
     ink.setColor(dark ? 0x26000000 : 0x143e2d52);
     c.drawOval(46, 184, w - 46, 198, ink);
     if (stripGl != null) {
      stripGl.setLoungeMode(true);
      stripGl.syncState(activeCharacterId(Stage.this), "lounge", "", false, false, false, false);
      stripGl.setActive(!panelHiddenForHome && !keyboard && !kbdFlyDown && !kbdFlyUp);
     }
     return;
    }
    if (stripGl != null) stripGl.setLoungeMode(false);

    slot.compute(w, h, p.getInt("size", 98), p.getInt("x", 4), p.getInt("y", 100));
    boolean onLeft = slot.cx <= w * 0.5f;
    boolean nap = pose.equals("nap");
    float anchorX = onLeft ? 132f : (w - 132f);

    // Move live 3D TextureView cleanly if user changed side (left <-> right)
    if (stripGl != null && onLeft != stripLastOnLeft) {
     stripLastOnLeft = onLeft;
     FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) stripGl.getLayoutParams();
     if (lp != null) {
      lp.gravity = Gravity.TOP | (onLeft ? Gravity.LEFT : Gravity.RIGHT);
      stripGl.setLayoutParams(lp);
     }
    }

    // Drive REAL LIVE 3D PerchGlScene (zero snapping, smooth NLERP + 5-vowel lip-sync + 3D spring hair!)
    String curText = text == null ? "" : text;
    boolean textChanged = !curText.equals(stripLastText);
    boolean poseChanged = !pose.equals(stripLastPose);
    if (textChanged) { stripLastText = curText; stripBounceAt = upMs; }
    if (poseChanged) { stripLastPose = pose; stripBounceAt = upMs; }
    if (stripGl != null) {
     stripGl.syncState(activeCharacterId(Stage.this), pose, curText, !onLeft, p.getBoolean("lipSync", true), textChanged, poseChanged);
     stripGl.setActive(!panelHiddenForHome && !keyboard && !kbdFlyDown && !kbdFlyUp);
    }

    // Expressive vector anime emotion doodle beside her live 3D head (hidden while she's on the keyboard)
    if (!keyboard && !kbdFlyDown && !kbdFlyUp) {
     float dX = onLeft ? (anchorX + 94f) : (anchorX - 94f);
     float dBob = (float) Math.sin(tSec * 2.6f) * 3.5f;
     float tw1 = 0.45f + 0.55f * (float) Math.abs(Math.sin(tSec * 1.4f));
     if (nap) {
      ink.setTypeface(Typeface.DEFAULT_BOLD); ink.setTextAlign(Paint.Align.CENTER);
      int zCol = dark ? 0xdfd4f7 : 0x7b63a3;
      for (int zi = 0; zi < 3; zi++) {
       float ph = (tSec * 0.38f + zi * 0.333f) % 1.0f;
       int alpha = (int) (Math.sin(ph * 3.14159265f) * 215f);
       if (alpha < 8) continue;
       float zx = dX - 10f + zi * 12f + (float) Math.sin(tSec * 1.4f + zi * 2.1f) * 5f + ph * 10f;
       float zy = 76f - ph * 56f;
       ink.setColor((alpha << 24) | zCol);
       ink.setTextSize(15f + ph * 12f);
       c.drawText(zi == 1 ? "Z" : "z", zx, zy, ink);
      }
     } else if (pose.equals("think") || pose.equals("confused") || pose.equals("peek") || pose.equals("sideeye") || pose.equals("squint")) {
      c.save();
      c.translate(dX, 50f + dBob);
      c.rotate(onLeft ? 14f : -14f);
      ink.setTypeface(Typeface.DEFAULT_BOLD); ink.setTextAlign(Paint.Align.CENTER);
      ink.setTextSize(31f); ink.setColor(dark ? 0xffe4d8fb : 0xff9d7ec9);
      c.drawText("?", 0f, 10f, ink);
      c.restore();
     } else if (pose.equals("angry") || pose.equals("pout")) {
      stripStroke.setStyle(Paint.Style.STROKE); stripStroke.setStrokeWidth(3.2f);
      stripStroke.setStrokeCap(Paint.Cap.ROUND); stripStroke.setColor(0xffe07b8a);
      float px = dX, py = 46f + dBob;
      c.drawArc(px - 10f, py - 10f, px - 1f, py - 1f, -20f, 110f, false, stripStroke);
      c.drawArc(px + 1f, py + 1f, px + 10f, py + 10f, 160f, 110f, false, stripStroke);
     } else if (pose.equals("happy") || pose.equals("wave") || pose.equals("wave2") || pose.equals("cheer")
       || pose.equals("excited") || pose.equals("dance") || pose.equals("doublepeace") || pose.equals("peace") || pose.equals("laugh")) {
      drawMiniHeart(c, dX, 46f + dBob, 7.5f, dark ? 0xffe5b4f0 : 0xffb985d8);
      drawSparkleReusable(c, ink, sparklePath, dX + (onLeft ? 18f : -18f), 64f - dBob * 0.5f, 5.5f, dark ? 0x99ffe6a6 : 0xbbffffff);
     } else {
      drawSparkleReusable(c, ink, sparklePath, dX, 48f + dBob, 5.5f + tw1 * 2f, dark ? 0x99e0cdf8 : 0xccffffff);
     }
    }

    // Quiet corner clock at top-right (or top-left when mirrored) — cached once per minute!
    if (p.getBoolean("cornerClock", true)) {
     long minKey = ms / 60000L;
     if (minKey != cachedClockMin) { cachedClockMin = minKey; cachedClockStr = Rules.clock(ms); }
     ink.setTypeface(Typeface.DEFAULT_BOLD);
     ink.setTextAlign(onLeft ? Paint.Align.RIGHT : Paint.Align.LEFT);
     ink.setTextSize(17f); ink.setColor(textClock);
     c.drawText(cachedClockStr, onLeft ? (w - 18f) : 18f, 29f, ink);
    }

    // Adaptive HUD cadence: 30 fps during bubble/pose pop-in burst, serene 10 fps at calm idle!
    // Cuts UI + RenderThread CPU ~3x while StripGlView stays full 60/30 fps on its own GLThread.
    if (!panelHiddenForHome && stripAlpha > 0.02f) {
     long hudDelay = (upMs - stripBounceAt < 340L) ? 33L : 100L;
     if (stripBg != null) stripBg.invalidate();
     postInvalidateDelayed(hudDelay);
    }

    // Keep dialogue WITH her: while on keyboard, show bubble on PeekHandsView instead of top bar!
    if (peekHands != null) peekHands.setDialogue(curText);
    if (curText.isEmpty() || keyboard || kbdFlyDown) return;

    // Cute frosted-white speech bubble pill with pointer tail aiming straight at her cheek!
    float areaL = onLeft ? 284f : 18f;
    float areaR = onLeft ? (w - 18f) : (w - 284f);
    float maxBubW = areaR - areaL;
    float padX = 26f;
    ink.setTypeface(Typeface.DEFAULT_BOLD);
    ink.setTextAlign(Paint.Align.CENTER);
    ink.setTextSize(25f);

    String line1 = curText, line2 = null;
    float textW = ink.measureText(curText);
    if (textW > maxBubW - padX * 2f) {
     int split = curText.length() / 2, at = curText.lastIndexOf(' ', split);
     if (at < split / 2) at = curText.indexOf(' ', split);
     if (at <= 0 || at >= curText.length() - 1) at = split;
     line1 = curText.substring(0, at).trim();
     line2 = curText.substring(at).trim();
     float mMax = Math.max(ink.measureText(line1), ink.measureText(line2));
     float fitSz = Math.min(24f, 25f * (maxBubW - padX * 2f) / Math.max(1f, mMax));
     ink.setTextSize(fitSz);
     textW = Math.max(ink.measureText(line1), ink.measureText(line2));
    }
    float bubW = Math.min(maxBubW, Math.max(140f, textW + padX * 2f));
    float bubH = (line2 == null) ? 68f : 98f;
    float bubL = onLeft ? Math.min(areaR - bubW, areaL + Math.max(0f, (maxBubW - bubW) * 0.22f))
                        : Math.max(areaL, areaR - bubW - Math.max(0f, (maxBubW - bubW) * 0.22f));
    float bubT = (h - bubH) * 0.5f + 12f;
    float bubR = bubL + bubW, bubB = bubT + bubH;
    float bounceAge = (upMs - stripBounceAt) * 0.001f;
    float popScale = (bounceAge >= 0f && bounceAge < 0.26f)
     ? (0.90f + 0.10f * Rules.easeOutBack(bounceAge / 0.26f)) : 1f;

    c.save();
    float bCx = (bubL + bubR) * 0.5f, bCy = (bubT + bubB) * 0.5f;
    c.translate(bCx, bCy);
    c.scale(popScale, popScale);
    c.translate(-bCx, -bCy);

    stripBubbleRect.set(bubL, bubT + 4f, bubR, bubB + 4f);
    ink.setColor(dark ? 0x33000000 : 0x163f2d56);
    c.drawRoundRect(stripBubbleRect, 34f, 34f, ink);

    float tailY = bubT + bubH * 0.56f;
    sparklePath.reset();
    if (onLeft) {
     sparklePath.moveTo(bubL + 10f, tailY - 9f);
     sparklePath.lineTo(bubL - 14f, tailY + 6f);
     sparklePath.lineTo(bubL + 14f, tailY + 11f);
    } else {
     sparklePath.moveTo(bubR - 10f, tailY - 9f);
     sparklePath.lineTo(bubR + 14f, tailY + 6f);
     sparklePath.lineTo(bubR - 14f, tailY + 11f);
    }
    sparklePath.close();

    int bubFill = dark ? 0xd63e3158 : 0xecffffff;
    int bubRim = dark ? 0x77b9a2dc : 0x77c8b4e4;
    stripBubbleRect.set(bubL, bubT, bubR, bubB);
    ink.setColor(bubFill);
    c.drawPath(sparklePath, ink);
    c.drawRoundRect(stripBubbleRect, 34f, 34f, ink);
    stripStroke.setStyle(Paint.Style.STROKE);
    stripStroke.setStrokeWidth(1.6f);
    stripStroke.setColor(bubRim);
    c.drawRoundRect(stripBubbleRect, 34f, 34f, stripStroke);

    ink.setColor(textMain);
    if (line2 == null) {
     c.drawText(line1, bCx, bCy + ink.getTextSize() * 0.34f, ink);
    } else {
     float lh = ink.getTextSize() * 1.24f;
     c.drawText(line1, bCx, bCy - lh * 0.18f + 2f, ink);
     c.drawText(line2, bCx, bCy + lh * 0.82f + 2f, ink);
    }
    c.restore();
   }
  }

  // Layer 0: pre-rendered offscreen sky/glow/rail cache + light bokeh/sparkles (zero gradient shaders per frame!)
  class StripBgView extends View {
   final Paint ink = new Paint(3);
   final Path sparklePath = new Path();
   final Rules.StripSlot slot = new Rules.StripSlot();
   Bitmap cachedStaticBmp;
   int cachedW = -1, cachedWinH = -1, cachedH = -1, cachedL = 0, cachedM = 0, cachedR = 0;
   float cachedGlowX = -1f;
   boolean cachedDark = false, cachedCleanRail = false, cachedSWave = true;
   final long epoch = SystemClock.uptimeMillis();

   StripBgView() { super(Stage.this); }

   void release() {
    if (cachedStaticBmp != null && !cachedStaticBmp.isRecycled()) cachedStaticBmp.recycle();
    cachedStaticBmp = null;
    cachedW = -1;
   }

   private void rebuildStaticCache(int w, int winH, int h, int skyLeft, int skyMid, int skyRight,
                                   float anchorX, int railColor, boolean dark, boolean cleanRail, boolean sWave) {
    if (cachedStaticBmp == null || cachedStaticBmp.isRecycled() || cachedW != w || cachedWinH != winH) {
     if (cachedStaticBmp != null && !cachedStaticBmp.isRecycled()) cachedStaticBmp.recycle();
     cachedStaticBmp = Bitmap.createBitmap(w, winH, Bitmap.Config.ARGB_8888);
    } else {
     cachedStaticBmp.eraseColor(0);
    }
    Canvas sc = new Canvas(cachedStaticBmp);
    Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
    // Curved S-wave or clean straight border
    boolean onLeft = anchorX < w * 0.5f;
    float y0 = sWave ? (onLeft ? (h + 2f) : (h - 14f)) : h;
    float y1 = sWave ? (onLeft ? (h + 18f) : (h - 22f)) : h;
    float y2 = sWave ? (onLeft ? (h - 24f) : (h + 18f)) : h;
    float y3 = sWave ? (onLeft ? (h - 10f) : (h + 2f)) : h;
    Path wave = new Path();
    wave.moveTo(0f, y0);
    if (sWave) wave.cubicTo(w * 0.28f, y1, w * 0.62f, y2, w, y3);
    else wave.lineTo(w, y3);
    Path fillPath = new Path(wave);
    fillPath.lineTo(w, 0f);
    fillPath.lineTo(0f, 0f);
    fillPath.close();

    // Rich translucent pastel color bleed flowing directly through the status/nav bar below
    if (cleanRail && winH > h - 12) {
     float bDepth = 50f;
     Path bleed = new Path(wave);
     bleed.lineTo(w, Math.min(winH, y3 + bDepth));
     if (sWave) bleed.cubicTo(w * 0.62f, Math.min(winH, y2 + bDepth), w * 0.28f, Math.min(winH, y1 + bDepth), 0f, Math.min(winH, y0 + bDepth));
     else bleed.lineTo(0f, Math.min(winH, y0 + bDepth));
     bleed.close();
     int bleedTop = dark ? (0x88000000 | (skyMid & 0x00ffffff)) : (0x78000000 | (skyLeft & 0x00ffffff));
     int bleedMid = dark ? (0x38000000 | (skyRight & 0x00ffffff)) : (0x32000000 | (skyMid & 0x00ffffff));
     sp.setShader(new LinearGradient(0, h - 18f, 0, Math.min(winH, h + bDepth),
      new int[] { bleedTop, bleedMid, 0x00000000 }, new float[] { 0f, 0.52f, 1f }, Shader.TileMode.CLAMP));
     sc.drawPath(bleed, sp);
     sp.setShader(null);
    }

    sc.save();
    sc.clipPath(fillPath);
    sp.setShader(new LinearGradient(0, 0, w, h + 18f, new int[] { skyLeft, skyMid, skyRight },
     new float[] { 0f, 0.56f, 1f }, Shader.TileMode.CLAMP));
    sc.drawRect(0, 0, w, h + 22f, sp);
    sp.setShader(new RadialGradient(anchorX, h * 0.56f, 128f,
     dark ? 0x36dfd0fa : 0x70ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
    sc.drawRect(Math.max(0f, anchorX - 135f), 0f, Math.min(w, anchorX + 135f), h + 22f, sp);
    sc.restore();

    sp.setShader(null);
    sp.setStyle(Paint.Style.STROKE);
    sp.setStrokeWidth(2.2f);
    sp.setColor(dark ? 0x998c72b5 : 0x88bca5de);
    sc.drawPath(wave, sp);
    cachedW = w; cachedWinH = winH; cachedH = h;
    cachedL = skyLeft; cachedM = skyMid; cachedR = skyRight;
    cachedGlowX = anchorX; cachedDark = dark; cachedCleanRail = cleanRail; cachedSWave = sWave;
   }

   @Override protected void onDraw(Canvas c) {
    if (panelHiddenForHome) return;
    int w = getWidth(), winH = getHeight();
    int h = Math.min(winH, 200);
    if (w <= 0 || h <= 0) return;
    long ms = System.currentTimeMillis();
    float tSec = (SystemClock.uptimeMillis() - epoch) * 0.001f;
    boolean cleanRail = p.getBoolean("seamless", true);
    boolean classicCream = p.getBoolean("classicCream", true);
    boolean dark = !classicCream && Rules.seamlessDark(ms, true);
    String env = Rules.envKey(ms, !subject.isEmpty());
    if ("study".equals(env) && dark) env = "study_night";
    int[] pal = Rules.envPalette(env);

    int skyLeft  = dark ? 0xff282040 : (classicCream ? 0xffd7c8f1 : pal[0]);
    int skyMid   = dark ? 0xff362b54 : (classicCream ? 0xffece2f8 : pal[1]);
    int skyRight = dark ? 0xff463561 : (classicCream ? 0xfffaf0ea : pal[1]);
    int railColor = dark ? 0x668c72b5 : 0x55bca5de;
    slot.compute(w, h, p.getInt("size", 98), p.getInt("x", 4), p.getInt("y", 100));
    float anchorX = slot.cx <= w * 0.5f ? 132f : (w - 132f);

    boolean sWave = !"Straight".equals(p.getString("borderStyle", "Curved S-Wave"));
    if (cachedStaticBmp == null || cachedStaticBmp.isRecycled() || cachedW != w || cachedWinH != winH || cachedH != h
      || cachedL != skyLeft || cachedM != skyMid || cachedR != skyRight || cachedGlowX != anchorX
      || cachedDark != dark || cachedCleanRail != cleanRail || cachedSWave != sWave) {
     rebuildStaticCache(w, winH, h, skyLeft, skyMid, skyRight, anchorX, railColor, dark, cleanRail, sWave);
    }
    c.drawBitmap(cachedStaticBmp, 0f, 0f, null);

    float drift = (float) Math.sin(tSec * 0.45f) * 8f;
    ink.setColor(dark ? 0x16d7c4f6 : 0x44ffffff);
    c.drawCircle(w * 0.24f + drift, h * 0.30f, 64f, ink);
    ink.setColor(dark ? 0x12ffe0b8 : 0x36fff4eb);
    c.drawCircle(w * 0.72f - drift * 0.7f, h * 0.68f, 78f, ink);
    ink.setColor(dark ? 0x14b89ef0 : 0x30d8c2f4);
    c.drawCircle(w * 0.90f, h * 0.24f, 46f, ink);

    float tw1 = 0.45f + 0.55f * (float) Math.abs(Math.sin(tSec * 1.4f));
    float tw2 = 0.45f + 0.55f * (float) Math.abs(Math.sin(tSec * 1.9f + 1.3f));
    drawSparkleReusable(c, ink, sparklePath, w - 38f, 152f, 5.5f + tw1 * 3.0f, dark ? 0x70ffe8a3 : 0x99ffffff);
    drawSparkleReusable(c, ink, sparklePath, w - 82f, 128f, 3.8f + tw2 * 2.2f, dark ? 0x55d8b8f5 : 0x80c9b0eb);
    drawSparkleReusable(c, ink, sparklePath, w * 0.42f, 32f, 3.2f + tw2 * 2.0f, dark ? 0x50ffe8a3 : 0x88ffffff);
   }
  }

  // Layer 1: REAL LIVE 3D OpenGL ES 2.0 bust (TextureView + GlHost + PerchGlScene stripBustMode)!
  // Zero 2D PNG swaps, smooth NLERP moods, continuous 5-vowel lip-sync, 3D hair springs, 0% CPU when hidden.
  class StripGlView extends TextureView implements TextureView.SurfaceTextureListener, GlHost.Callbacks {
   final GlHost gl;
   final PerchGlScene scene;
   volatile boolean active = false;
   long boostUntilMs = 0L;
   long nextAutoGestureMs = 0L;
   long autoGestureUntilMs = 0L;
   int autoGestureIdx = 0;
   final String[] AUTO_GESTURES = { "wave", "peace", "think", "wink", "doublepeace" };
   String lastChar = "";
   String lastMappedPose = "";

   StripGlView(Context ctx) {
    super(ctx);
    setOpaque(false);
    setSurfaceTextureListener(this);
    scene = new PerchGlScene(ctx);
    scene.setStripBustMode(true);
    scene.setDrawBackdrop(false);
    scene.setEnergy(0.78f);
    lastChar = activeCharacterId(Stage.this);
    scene.setCharacter(lastChar);
    gl = new GlHost("PerchStripGL", android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY, true, this);
    gl.setMinFrameIntervalNs(31_000_000L);
   }

   private boolean lastLoungeMode = false;
   void setLoungeMode(boolean on) {
    if (on == lastLoungeMode) return;
    lastLoungeMode = on;
    scene.setStripLoungeMode(on);
    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
    if (lp != null) {
     lp.width = on ? ViewGroup.LayoutParams.MATCH_PARENT : 380;
     lp.height = on ? ViewGroup.LayoutParams.MATCH_PARENT : 198;
     boolean onLeft = panel == null || panel.stripLastOnLeft;
     lp.gravity = Gravity.TOP | (on ? Gravity.CENTER_HORIZONTAL : (onLeft ? Gravity.LEFT : Gravity.RIGHT));
     setLayoutParams(lp);
    }
   }

   void syncState(String charId, String rawPose, String msg, boolean mirrorX, boolean lipSyncOn,
                  boolean textChanged, boolean poseChanged) {
    long nowUp = SystemClock.uptimeMillis();
    if (!charId.equals(lastChar)) {
     lastChar = charId;
     scene.setCharacter(charId);
     boostUntilMs = nowUp + 1800L;
    }
    scene.setStripMirrorX(mirrorX);
    scene.setLipSyncEnabled(lipSyncOn);
    String mapped = mapStripPose(rawPose);

    // Balanced natural 3D hand gestures: ~1 in 2 new captions or every ~12-16 s of active idle!
    boolean isCalmIdle = "idle".equals(mapped);
    boolean isNap = "nap".equals(mapped);
    if (textChanged && msg != null && !msg.isEmpty() && !isNap && isCalmIdle) {
     if (nextAutoGestureMs == 0L) nextAutoGestureMs = nowUp + 4500L;
     if (nowUp >= nextAutoGestureMs && (Math.abs(msg.hashCode()) % 2) == 0) {
      mapped = AUTO_GESTURES[autoGestureIdx++ % AUTO_GESTURES.length];
      autoGestureUntilMs = nowUp + 2700L;
      nextAutoGestureMs = nowUp + 9500L;
     }
    } else if (isCalmIdle && !isNap) {
     if (nextAutoGestureMs == 0L) nextAutoGestureMs = nowUp + 4500L;
     if (nowUp >= nextAutoGestureMs) {
      mapped = AUTO_GESTURES[autoGestureIdx++ % AUTO_GESTURES.length];
      autoGestureUntilMs = nowUp + 2700L;
      nextAutoGestureMs = nowUp + 12000L + (nowUp % 4000L);
     } else if (nowUp < autoGestureUntilMs && !"idle".equals(lastMappedPose)) {
      mapped = lastMappedPose; // hold active gesture smoothly before returning to idle
     }
    }

    if (mapped != null && !mapped.equals(lastMappedPose)) {
     lastMappedPose = mapped;
     scene.setPose(mapped);
     boostUntilMs = nowUp + 1800L;
    }
    if (textChanged && msg != null && !msg.isEmpty() && lipSyncOn && !isNap) {
     scene.speak(msg);
     boostUntilMs = nowUp + Math.min(4200L, 1200L + msg.length() * 68L);
    }
    // 60 fps during active speech / raised-hand gesture glides, calm 30 fps otherwise!
    boolean boost = nowUp < boostUntilMs || scene.isSpeaking();
    gl.setMinFrameIntervalNs(boost ? 0L : 31_000_000L);
   }

   // Ignore "blink" (let PerchGlRig's organic double-blink run uninterrupted!) and show expressive 3D hand gestures!
   private String mapStripPose(String raw) {
    if (raw == null || raw.isEmpty()) return "idle";
    String r = raw.toLowerCase(Locale.US);
    if (r.equals("blink")) return null;
    if (r.equals("happy") || r.equals("cheer") || r.equals("excited") || r.equals("laugh") || r.equals("proud")) return "wave";
    if (r.equals("wave") || r.equals("wave2") || r.equals("dance") || r.equals("rumba") || r.equals("hiphop")) return "wave";
    if (r.equals("doublepeace") || r.equals("peace")) return r;
    if (r.equals("think") || r.equals("confused") || r.equals("squint") || r.equals("point")
      || r.equals("sideeye") || r.equals("lookleft") || r.equals("lookdown") || r.equals("peek")) return r;
    if (r.equals("nap") || r.equals("doze") || r.equals("yawn")) return "nap";
    if (r.equals("lounge") || r.startsWith("ledge")) return "lounge";
    if (r.equals("angry") || r.equals("pout") || r.equals("wink") || r.equals("wow") || r.equals("surprised")
      || r.equals("letdown") || r.equals("shy") || r.equals("blush") || r.equals("smug")) return r;
    return "idle";
   }

   void setActive(boolean on) {
    if (active == on) return;
    active = on;
    setVisibility(on ? View.VISIBLE : View.INVISIBLE);
    if (on) gl.resume();
    else gl.pause();
   }

   void release() {
    active = false;
    setSurfaceTextureListener(null);
    gl.release();
   }

   @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
    gl.setSurfaceTexture(st, Math.max(1, w), Math.max(1, h));
    if (active) gl.resume();
   }
   @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
    gl.setSurfaceTexture(st, Math.max(1, w), Math.max(1, h));
   }
   @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
    gl.surfaceDestroyed();
    return true;
   }
   @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}

   @Override public void onGlCreated(int width, int height) {
    scene.onSurfaceCreated(width, height);
   }
   @Override public void onGlResized(int width, int height) {
    scene.onSurfaceChanged(width, height);
   }
   @Override public void onGlFrame(float dtSec, float timeSec) {
    scene.onFrame(dtSec, timeSec);
   }
   @Override public void onGlDestroyed() {
    scene.onDestroy();
   }
  }
 }

 // Full-screen GLES 2.0 3D living home wallpaper on dedicated EGL14/Choreographer GLThread.
 // Zero main-looper Canvas stalls, 0% CPU when hidden/screen-off, interactive drag-to-rotate!
 public static class HomeWall extends WallpaperService {
  private static final String[] TAP_HOME_LINES = new String[] {
   "Hey, Friend! Tickles!",
   "Spin me gently!",
   "Pick an app or hang out?",
   "Living in 3D feels great!"
  };

  public Engine onCreateEngine() { return new HomeEngine(); }

  class HomeEngine extends Engine implements GlHost.Callbacks {
   GlHost gl;
   PerchGlScene scene;
   PowerManager powerMgr;
   KeyguardManager keyguardMgr;
   final Rules.FlightController homeFlight = new Rules.FlightController();
   final Rules.InertiaYaw inertia = new Rules.InertiaYaw();
   final Rules.StripSlot tmpSlot = new Rules.StripSlot();

   volatile boolean vis = false;
   volatile boolean drawerPaused = false;
   volatile boolean pendingBlankDrawerFrame = false;
   volatile int surfW = 720, surfH = 1560;
   volatile boolean pendingReturnFlight = false;
   volatile boolean pendingDrawerHover = false;
   volatile long lastInteractMs = 0L;
   volatile long returnLandedAtMs = 0L;
   volatile String tapLineOverride = "";
   volatile long tapLineUntilMs = 0L;
   volatile long bubblePopAtMs = 0L;
   volatile String lastBubbleShown = "";
   volatile int lastHudPal0 = 0xfffff6e3, lastHudPal1 = 0xfff7eefa, lastHudPal2 = 0xffe7dbf6;
   boolean touchDragging = false, lastTouchEnabled = false;
   int tapIdx = 0;
   float prevTouchX = 0f, prevTouchY = 0f;
   float offX = 0f, offY = 0.5f, stepY = 0f;

   // Tiny GL HUD quad (clock + env badge at physical y = 276..332, strictly >= 270!).
   // Re-rendered ONLY once per minute or when state label changes!
   int hudProg, hudTexId, hudPosLoc, hudUvLoc, hudTexLoc, hudAlphaLoc;
   FloatBuffer hudQuad;
   Bitmap hudBmp;
   Canvas hudCanvas;
   final Paint hudPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
   long hudLastMin = -1L;
   String hudLastLabel = "";
   int hudLastClockColor = 0, hudLastLabelColor = 0;
   int hudLastBat = -99;
   boolean hudLastPlug = false, hudLastBand = false;
   final Paint hudFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
   final Paint hudStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
   final RectF hudRect = new RectF();
   static final float HUD_TOP_PX = 276f;
   static final float HUD_H_PX = 56f;
   static final float BAND_TOP_PX = 0f;
   static final float BAND_H_PX = 200f;
   static final String HUD_VS =
    "attribute vec2 aPos; attribute vec2 aUv; varying vec2 vUv; void main(){ gl_Position=vec4(aPos,0.0,1.0); vUv=aUv; }";
   static final String HUD_FS =
    "precision mediump float; varying vec2 vUv; uniform sampler2D uTex; uniform float uAlpha; void main(){ gl_FragColor=texture2D(uTex,vUv)*uAlpha; }";

   @Override public void onCreate(SurfaceHolder holder) {
    super.onCreate(holder);
    wallEngine = this;
    powerMgr = getSystemService(PowerManager.class);
    keyguardMgr = getSystemService(KeyguardManager.class);
    lastTouchEnabled = prefs(HomeWall.this).getBoolean("homeRotate", true);
    setTouchEventsEnabled(lastTouchEnabled); // Horizontal-locked drag-to-rotate; vertical swipes stay clean!
    setOffsetNotificationsEnabled(true);
    PerchAssetCache.preloadAsync(HomeWall.this);
    scene = new PerchGlScene(HomeWall.this);
    scene.setDrawBackdrop(true);
    scene.setTransform(0.5f, 0.86f, 0.57f, 0f, 1f);
    gl = new GlHost("PerchHomeGL", android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY, false, this);
   }

   @Override public void onDestroy() {
    if (wallEngine == this) wallEngine = null;
    liveWallVisible = false;
    if (gl != null) { gl.release(); gl = null; }
    if (hudBmp != null && !hudBmp.isRecycled()) { hudBmp.recycle(); hudBmp = null; }
    super.onDestroy();
   }

   @Override public WallpaperColors onComputeColors() {
    return new WallpaperColors(
     Color.valueOf(lastHudPal0),
     Color.valueOf(lastHudPal1),
     Color.valueOf(lastHudPal2)
    );
   }

   @Override public void onVisibilityChanged(boolean v) {
    vis = v;
    liveWallVisible = v;
    if (v) {
     boolean wantTouch = prefs(HomeWall.this).getBoolean("homeRotate", true);
     if (wantTouch != lastTouchEnabled) { lastTouchEnabled = wantTouch; setTouchEventsEnabled(wantTouch); }
     boolean drawerNow = false;
     try { drawerNow = Settings.Secure.getInt(getContentResolver(), Stage.DRAWER_STATE_KEY, 1) == 0; } catch (RuntimeException ignored) {}
     liveDrawerOpen = drawerNow;
     lastInteractMs = SystemClock.elapsedRealtime();
     inertia.reset();
     if (scene != null) scene.resetRotation();
     if (drawerNow) {
      drawerPaused = true;
      pendingBlankDrawerFrame = true;
     } else {
      drawerPaused = false;
      pendingBlankDrawerFrame = false;
     }
     if (gl != null) { gl.setMinFrameIntervalNs(0L); gl.resume(); }
    } else {
     if (gl != null) gl.pause();
    }
    Stage st = stageInstance;
    if (st != null) st.onWallVisibilityEdge(v);
   }

   @Override public void onSurfaceChanged(SurfaceHolder sh, int fmt, int w, int ht) {
    super.onSurfaceChanged(sh, fmt, w, ht);
    surfW = Math.max(1, w);
    surfH = Math.max(1, ht);
    liveScreenW = surfW;
    liveScreenH = surfH;
    updateStripSlotFromPrefs(HomeWall.this);
    if (gl != null) {
     gl.setSurface(sh, surfW, surfH);
     if (vis) gl.resume();
    }
   }

   @Override public void onSurfaceDestroyed(SurfaceHolder sh) {
    vis = false;
    liveWallVisible = false;
    if (gl != null) { gl.pause(); gl.surfaceDestroyed(); }
    super.onSurfaceDestroyed(sh);
   }

   @Override public void onOffsetsChanged(float xOff, float yOff, float xStep, float yStep, int xPx, int yPx) {
    offX = xOff; offY = yOff; stepY = yStep;
   }

   @Override public void onTouchEvent(MotionEvent ev) {
    if (ev == null || !vis || scene == null) return;
    if (!prefs(HomeWall.this).getBoolean("homeRotate", true)) return;
    int action = ev.getActionMasked();
    float x = ev.getX(), y = ev.getY();
    long t = SystemClock.elapsedRealtime();
    float w = Math.max(1f, surfW), h = Math.max(1f, surfH);
    switch (action) {
     case MotionEvent.ACTION_DOWN:
      // Keep top notification pull-down zone and bottom drawer/dock swipe-up zone completely clean.
      if (y < 360f || y > h - 240f) return;
      lastInteractMs = t;
      touchDragging = false;
      prevTouchX = x; prevTouchY = y;
      inertia.beginDrag(x, y, t);
      break;
     case MotionEvent.ACTION_MOVE: {
      if (!inertia.dragging) return;
      float totalDx = x - inertia.downX, totalDy = y - inertia.downY;
      if (!touchDragging) {
       if (Math.abs(totalDx) < 18f && Math.abs(totalDy) < 18f) break;
       // Strict horizontal axis lock: any vertical swipe (drawer up / shade down) cancels rotation immediately.
       if (Math.abs(totalDy) >= Math.abs(totalDx) * 0.8f) {
        inertia.dragging = false;
        return;
       }
       touchDragging = true;
       if (gl != null) gl.setMinFrameIntervalNs(0L);
      }
      lastInteractMs = t;
      float dx = x - prevTouchX, dy = y - prevTouchY;
      prevTouchX = x; prevTouchY = y;
      inertia.moveDrag(x, y, w, h, t);
      float dYaw = dx * (float) (Math.PI * 2.4) / w;
      scene.addDragDelta(dYaw, 0f);
      scene.setGazeTarget(Rules.clamp(x / w, 0f, 1f), Rules.clamp(y / h, 0f, 1f), 0.75f);
      break;
     }
     case MotionEvent.ACTION_UP:
     case MotionEvent.ACTION_CANCEL: {
      if (!inertia.dragging) return;
      lastInteractMs = t;
      touchDragging = false;
      boolean tapped = (action == MotionEvent.ACTION_UP) && inertia.endDrag(x, y, t);
      if (tapped) {
       // Only react to taps directly on Perch's center silhouette (never icons/options/empty Home).
       if (x >= w * 0.28f && x <= w * 0.72f && y >= h * 0.30f && y <= h * 0.86f) {
        tapLineOverride = TAP_HOME_LINES[tapIdx % TAP_HOME_LINES.length];
        tapIdx++;
        tapLineUntilMs = t + 3200L;
        bubblePopAtMs = t;
        scene.triggerTapReaction();
       }
      } else {
       scene.fling(inertia.yawVel, 0f);
       scene.setGazeTarget(0.5f, 0.4f, 0f);
      }
      break;
     }
    }
   }

   void syncStateFromBridge() {
    if (vis && gl != null) gl.setMinFrameIntervalNs(0L);
   }

   void setDrawerPaused(boolean paused) {
    drawerPaused = paused;
    if (paused) {
     pendingBlankDrawerFrame = true;
     if (vis && gl != null) {
      gl.setMinFrameIntervalNs(0L);
      gl.resume(); // renders 1 serene sky-only frame, then pauseFromGlThread() -> 0% CPU/GPU
     }
    } else {
     pendingBlankDrawerFrame = false;
     lastInteractMs = SystemClock.elapsedRealtime();
     inertia.reset();
     if (scene != null) scene.resetRotation();
     if (vis && gl != null) {
      gl.setMinFrameIntervalNs(0L);
      gl.resume();
     }
    }
   }

   void triggerReturnFlight() {
    drawerPaused = false;
    pendingBlankDrawerFrame = false;
    pendingReturnFlight = true;
    lastInteractMs = SystemClock.elapsedRealtime();
    if (gl != null) { gl.setMinFrameIntervalNs(0L); gl.resume(); }
   }

   void triggerDrawerHover() {
    pendingDrawerHover = true;
    lastInteractMs = SystemClock.elapsedRealtime();
    if (gl != null) gl.setMinFrameIntervalNs(0L);
   }

   @Override public void onGlCreated(int width, int height) {
    surfW = Math.max(1, width); surfH = Math.max(1, height);
    if (scene != null) scene.onSurfaceCreated(surfW, surfH);
    initHud();
    float homeH = surfH * 0.57f;
    homeFlight.snapHome(surfW * 0.5f, surfH * 0.86f - homeH * 0.5f, homeH);
   }

   @Override public void onGlResized(int width, int height) {
    surfW = Math.max(1, width); surfH = Math.max(1, height);
    if (scene != null) scene.onSurfaceChanged(surfW, surfH);
    updateHudQuad(prefs(HomeWall.this).getBoolean("homeTopBand", true));
    hudLastMin = -1L;
   }

   @Override public void onGlDestroyed() {
    if (scene != null) scene.onDestroy();
    if (hudTexId != 0) { GLES20.glDeleteTextures(1, new int[] { hudTexId }, 0); hudTexId = 0; }
    if (hudProg != 0) { GLES20.glDeleteProgram(hudProg); hudProg = 0; }
    hudLastMin = -1L;
   }

   @Override public void onGlFrame(float dtSec, float timeSec) {
    if (!vis) return;
    // Wallpaper-Engine-style pause while ColorOS 6 app drawer is open:
    // draw 1 serene blank cream sky frame (zero frozen ghost character), then stop Choreographer (0% CPU/GPU).
    if (drawerPaused) {
     if (pendingBlankDrawerFrame) {
      pendingBlankDrawerFrame = false;
      int c = lastHudPal0;
      GLES20.glClearColor(((c >> 16) & 0xff) / 255f, ((c >> 8) & 0xff) / 255f, (c & 0xff) / 255f, 1f);
      GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
     }
     if (gl != null) gl.pauseFromGlThread();
     return;
    }
    long t = SystemClock.elapsedRealtime();
    long ms = System.currentTimeMillis();
    boolean locked = liveKeyguard || (keyguardMgr != null && keyguardMgr.isKeyguardLocked());
    boolean classicCream = prefs(HomeWall.this).getBoolean("classicCream", true);
    String env = Rules.envKey(ms, !liveSubject.isEmpty());
    if ("study".equals(env) && !classicCream && Rules.seamlessDark(ms, true)) env = "study_night";
    else if ("night".equals(env) && classicCream) env = "evening";
    int[] pal = Rules.envPalette(env);
    if (pal[0] != lastHudPal0 || pal[1] != lastHudPal1 || pal[2] != lastHudPal2) {
     lastHudPal0 = pal[0]; lastHudPal1 = pal[1]; lastHudPal2 = pal[2];
     notifyColorsChanged();
    }
    boolean isNight = "night".equals(env) || "study_night".equals(env);
    float dim = locked ? 0f : Rules.drawerDim(offX, offY, stepY);

    float w = Math.max(1f, surfW), h = Math.max(1f, surfH);
    float homeCx = w * 0.5f;
    float homeH = h * 0.60f;
    float homeCy = h * 0.89f - homeH * 0.5f;

    if (pendingReturnFlight) {
     pendingReturnFlight = false;
     synchronized (SM_LOCK) {
      tmpSlot.cx = sharedStripSlot.cx;
      tmpSlot.cy = sharedStripSlot.cy;
      tmpSlot.size = sharedStripSlot.size;
     }
     if (tmpSlot.size < 1f) tmpSlot.compute(surfW, 200, 98, 4, 100);
     homeFlight.startToHome(tmpSlot.cx, tmpSlot.cy, tmpSlot.size, homeCx, homeCy, homeH);
     if (scene != null) {
      scene.resetRotation();
      scene.setSpringImpulse(1.2f, -1.6f);
     }
    }
    if (pendingDrawerHover) {
     pendingDrawerHover = false;
     homeFlight.startDrawerHover(homeCx, homeCy, homeH);
    }

    boolean wasFlying = homeFlight.active;
    inertia.step(dtSec);
    homeFlight.step(dtSec);
    if (wasFlying && !homeFlight.active) {
     returnLandedAtMs = t;
     if (scene != null) scene.triggerLanding();
     final Rules.PerchState settledState;
     synchronized (SM_LOCK) { settledState = stateMachine.onFlightSettled(); }
     Stage st = stageInstance;
     if (st != null) st.handler.post(() -> st.applyPanelVisibilityForState(settledState));
    }

    boolean wavingLand = !locked && returnLandedAtMs > 0L && (t - returnLandedAtMs) < 1100L;
    String poseUse;
    if (homeFlight.active && !homeFlight.toStrip) poseUse = "fly";
    else if (wavingLand && !hasPinnedHomePose()) poseUse = "wave";
    else poseUse = livePoseFor(HomeWall.this, livePlugged, false, false);

    String msg;
    if (t < tapLineUntilMs && !tapLineOverride.isEmpty()) msg = tapLineOverride;
    else if (locked) msg = prefs(HomeWall.this).getBoolean("lockBubble", true) ? Rules.safeLockGreeting(ms, prefs(HomeWall.this).getString("lockName", "Friend")) : "";
    else if (livePaused) msg = "Paused — tap Start in Perch";
    else if (!liveText.isEmpty()) msg = liveText;
    else if (!liveSubject.isEmpty()) msg = "Time for " + liveSubject + "!";
    else msg = "Home sweet home, Friend.";

    if (!msg.equals(lastBubbleShown)) {
     lastBubbleShown = msg;
     bubblePopAtMs = t;
    }
    long bubbleAge = t - bubblePopAtMs;
    float bubblePop = bubbleAge >= 0L && bubbleAge < 340L ? Rules.easeOutBack(bubbleAge / 340f) : 1f;
    float bubbleAlpha = (homeFlight.active || dim > 0.35f) ? 0f : 1f;

    if (scene != null && scene.isReady()) {
     boolean topBandOn = prefs(HomeWall.this).getBoolean("homeTopBand", true);
     scene.setCharacter(activeCharacterId(HomeWall.this));
     scene.setEnvironment(pal[0], pal[1], pal[2], isNight, livePlugged, locked, dim);
     scene.setTopScrim(topBandOn ? 0.30f : 0f);
     scene.setBorderWave(!"Straight".equals(prefs(HomeWall.this).getString("borderStyle", "Curved S-Wave")));
     scene.setMinBubbleTopPx(topBandOn ? 276f : 336f);
     scene.setLipSyncEnabled(prefs(HomeWall.this).getBoolean("lipSync", true));
     scene.setEnergy(energyMult(prefs(HomeWall.this).getString("animEnergy", "Lively")));
     scene.setPose(poseUse);
     float curBottomNorm = (homeFlight.y.value + homeFlight.size.value * 0.5f) / h;
     float curHeightScale = homeFlight.size.value / h;
     scene.setTransform(homeFlight.x.value / w, curBottomNorm, curHeightScale, homeFlight.bank.value, 1f - dim * 0.45f);
     scene.setBubbleText(msg, bubbleAlpha, bubblePop);
     scene.onFrame(dtSec, timeSec);
    } else {
     // Graceful non-black cream fallback if GL scene failed to initialize
     GLES20.glClearColor(((pal[0] >> 16) & 0xff) / 255f, ((pal[0] >> 8) & 0xff) / 255f, (pal[0] & 0xff) / 255f, 1f);
     GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
    }

    String envLabel = locked ? "Locked" : livePaused ? "Paused" : livePlugged ? "Recharging"
     : ("study".equals(env) || "study_night".equals(env) ? (liveSubject.isEmpty() ? "Study" : liveSubject)
     : env.substring(0, 1).toUpperCase(Locale.US) + env.substring(1));
    drawHudIfReady(ms, envLabel, pal[3], pal[4], 1f - dim * 0.5f);

    // Adaptive ProMotion-like pacing: 60 fps during flight/drag/wave/tap, 30 fps calm idle.
    boolean idle30 = prefs(HomeWall.this).getBoolean("idle30fps", true);
    boolean dancing = "walk".equals(poseUse) || "typing".equals(poseUse) || "rumba".equals(poseUse) || "hiphop".equals(poseUse) || "dance".equals(poseUse);
    boolean busy = homeFlight.active || wavingLand || dancing || (scene != null && scene.isSpeaking())
     || inertia.dragging || Math.abs(inertia.yawVel) > 0.08f
     || bubbleAge < 400L || (t - lastInteractMs) < 3500L;
    if (gl != null) gl.setMinFrameIntervalNs((idle30 && !busy) ? 31_000_000L : 0L);
   }

   private void initHud() {
    int v = compileHudShader(GLES20.GL_VERTEX_SHADER, HUD_VS);
    int f = compileHudShader(GLES20.GL_FRAGMENT_SHADER, HUD_FS);
    if (v != 0 && f != 0) {
     hudProg = GLES20.glCreateProgram();
     GLES20.glAttachShader(hudProg, v);
     GLES20.glAttachShader(hudProg, f);
     GLES20.glLinkProgram(hudProg);
     GLES20.glDeleteShader(v);
     GLES20.glDeleteShader(f);
     hudPosLoc = GLES20.glGetAttribLocation(hudProg, "aPos");
     hudUvLoc = GLES20.glGetAttribLocation(hudProg, "aUv");
     hudTexLoc = GLES20.glGetUniformLocation(hudProg, "uTex");
     hudAlphaLoc = GLES20.glGetUniformLocation(hudProg, "uAlpha");
    }
    int[] ids = new int[1];
    GLES20.glGenTextures(1, ids, 0);
    hudTexId = ids[0];
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, hudTexId);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    updateHudQuad(prefs(HomeWall.this).getBoolean("homeTopBand", true));
    if (hudBmp == null) {
     hudBmp = Bitmap.createBitmap(720, (int) BAND_H_PX, Bitmap.Config.ARGB_8888);
     hudCanvas = new Canvas(hudBmp);
    }
    hudFillPaint.setStyle(Paint.Style.FILL);
    hudStrokePaint.setStyle(Paint.Style.STROKE);
    hudStrokePaint.setStrokeWidth(2f);
    hudLastMin = -1L;
   }

   private void updateHudQuad(boolean bandMode) {
    float topPx = bandMode ? BAND_TOP_PX : HUD_TOP_PX;
    float hPx = bandMode ? BAND_H_PX : HUD_H_PX;
    float yTopNdc = 1f - (topPx / Math.max(1f, surfH)) * 2f;
    float yBotNdc = 1f - ((topPx + hPx) / Math.max(1f, surfH)) * 2f;
    float[] q = new float[] { -1f, yTopNdc, 0f, 0f, 1f, yTopNdc, 1f, 0f, -1f, yBotNdc, 0f, 1f, 1f, yBotNdc, 1f, 1f };
    if (hudQuad == null) hudQuad = ByteBuffer.allocateDirect(q.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    hudQuad.clear();
    hudQuad.put(q).position(0);
   }

   boolean hasPinnedHomePose() {
   String id = poseId(prefs(HomeWall.this).getString("homePose", "Auto"));
   return !id.isEmpty();
  }
  private void drawHudIfReady(long ms, String label, int clockCol, int labelCol, float alpha) {
    if (hudProg == 0 || hudTexId == 0 || hudQuad == null || hudBmp == null || alpha <= 0.01f) return;
    boolean bandMode = prefs(HomeWall.this).getBoolean("homeTopBand", true);
    int bat = liveBattery;
    boolean plug = livePlugged;
    long min = ms / 60000L;
    if (min != hudLastMin || !label.equals(hudLastLabel) || clockCol != hudLastClockColor
      || labelCol != hudLastLabelColor || bat != hudLastBat || plug != hudLastPlug || bandMode != hudLastBand) {
     hudLastMin = min; hudLastLabel = label; hudLastClockColor = clockCol; hudLastLabelColor = labelCol;
     hudLastBat = bat; hudLastPlug = plug; hudLastBand = bandMode;
     updateHudQuad(bandMode);
     hudBmp.eraseColor(0);
     if (bandMode) {
      // Minimal editorial typography floating directly on the living sky — ZERO boxy card, ZERO emojis, ZERO candy pills!
      boolean nightDark = ((clockCol >> 16) & 0xFF) > 180;
      int inkPrimary = nightDark ? 0xFFF4EFFA : 0xFF362840;
      int inkQuiet = nightDark ? 0xFFC5B6DC : 0xFF75608A;

      // Left wing (x = 42..300, clears waterdrop notch cleanly): refined clock + tracked uppercase date
      hudPaint.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
      hudPaint.setTextAlign(Paint.Align.LEFT);
      hudPaint.setColor(inkPrimary);
      hudPaint.setTextSize(62f);
      hudPaint.setLetterSpacing(-0.02f);
      String tStr = Rules.timeShort(ms);
      hudCanvas.drawText(tStr, 42f, 128f, hudPaint);
      float tW = hudPaint.measureText(tStr);

      hudPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
      hudPaint.setTextSize(17f);
      hudPaint.setLetterSpacing(0.06f);
      hudPaint.setColor(inkQuiet);
      hudCanvas.drawText(Rules.amPm(ms), 42f + tW + 8f, 124f, hudPaint);

      hudPaint.setTextSize(17f);
      hudPaint.setLetterSpacing(0.11f);
      hudCanvas.drawText(Rules.dateShort(ms).toUpperCase(Locale.US), 44f, 162f, hudPaint);

      // Right wing (x = 440..678, clears notch): custom vector battery glyph + clean tracked status dot
      hudPaint.setTextAlign(Paint.Align.RIGHT);
      hudPaint.setLetterSpacing(0.02f);
      hudPaint.setTextSize(26f);
      hudPaint.setColor(inkPrimary);
      int pct = (bat >= 0 && bat <= 100) ? bat : -1;
      String pctText = pct >= 0 ? (pct + "%") : (plug ? "CHG" : "--");
      hudCanvas.drawText(pctText, 676f, 126f, hudPaint);
      float pctW = hudPaint.measureText(pctText);

      // Crisp minimalist vector battery outline + fill bar (zero emoji!)
      float bx1 = 676f - pctW - 14f, bx0 = bx1 - 36f, by0 = 107f, by1 = 127f;
      hudStrokePaint.setStrokeWidth(2.4f);
      hudStrokePaint.setColor(plug ? 0xFF4F8E6B : inkQuiet);
      hudRect.set(bx0, by0, bx1, by1);
      hudCanvas.drawRoundRect(hudRect, 5f, 5f, hudStrokePaint);
      hudFillPaint.setColor(plug ? 0xFF4F8E6B : inkQuiet);
      hudRect.set(bx1 + 2f, by0 + 5.5f, bx1 + 5.5f, by1 - 5.5f);
      hudCanvas.drawRoundRect(hudRect, 1.8f, 1.8f, hudFillPaint);
      float frac = pct >= 0 ? Math.max(0.12f, pct / 100f) : 0.65f;
      int fillCol = plug ? 0xFF5FA37D : (pct >= 0 && pct <= 20 ? 0xFFC96B6B : (nightDark ? 0xFFC5B6DC : 0xFF7B6594));
      hudFillPaint.setColor(fillCol);
      hudRect.set(bx0 + 3.5f, by0 + 3.5f, bx0 + 3.5f + (bx1 - bx0 - 7f) * frac, by1 - 3.5f);
      hudCanvas.drawRoundRect(hudRect, 2.5f, 2.5f, hudFillPaint);

      // Bottom right: subtle 6px colored dot + quiet uppercase status label
      String statusUp = label.toUpperCase(Locale.US);
      hudPaint.setTextSize(16f);
      hudPaint.setLetterSpacing(0.11f);
      hudPaint.setColor(inkQuiet);
      hudCanvas.drawText(statusUp, 676f, 162f, hudPaint);
      float sw = hudPaint.measureText(statusUp);
      hudFillPaint.setColor(plug ? 0xFF5FA37D : (nightDark ? 0xFFB8A2DB : 0xFF9A7EC0));
      hudCanvas.drawCircle(676f - sw - 13f, 156.5f, 4.5f, hudFillPaint);

      hudPaint.setLetterSpacing(0f);
      hudPaint.setTypeface(Typeface.DEFAULT_BOLD);
     } else {
      hudPaint.setTypeface(Typeface.DEFAULT_BOLD);
      hudPaint.setTextSize(30f);
      hudPaint.setTextAlign(Paint.Align.RIGHT);
      hudPaint.setColor(clockCol);
      hudCanvas.drawText(Rules.clock(ms), 684f, 38f, hudPaint);
      hudPaint.setTextSize(20f);
      hudPaint.setTextAlign(Paint.Align.LEFT);
      hudPaint.setColor(labelCol);
      hudCanvas.drawText(label, 36f, 36f, hudPaint);
     }
     GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, hudTexId);
     GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, hudBmp, 0);
    }
    GLES20.glDisable(GLES20.GL_DEPTH_TEST);
    GLES20.glEnable(GLES20.GL_BLEND);
    GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
    GLES20.glUseProgram(hudProg);
    GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, hudTexId);
    GLES20.glUniform1i(hudTexLoc, 0);
    GLES20.glUniform1f(hudAlphaLoc, alpha);
    hudQuad.position(0);
    GLES20.glEnableVertexAttribArray(hudPosLoc);
    GLES20.glVertexAttribPointer(hudPosLoc, 2, GLES20.GL_FLOAT, false, 16, hudQuad);
    hudQuad.position(2);
    GLES20.glEnableVertexAttribArray(hudUvLoc);
    GLES20.glVertexAttribPointer(hudUvLoc, 2, GLES20.GL_FLOAT, false, 16, hudQuad);
    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
   }

   private int compileHudShader(int type, String src) {
    int sh = GLES20.glCreateShader(type);
    if (sh == 0) return 0;
    GLES20.glShaderSource(sh, src);
    GLES20.glCompileShader(sh);
    int[] ok = new int[1];
    GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, ok, 0);
    if (ok[0] == 0) { GLES20.glDeleteShader(sh); return 0; }
    return sh;
   }
  }
 }
}
