package local.c2.perch;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PixelFormat;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.Process;
import android.util.Log;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Hardware-composited, zero-allocation GLES 2.0 spring flight overlay (Home -> Top Strip).
 * Renders the flowing character quad + glowing lavender/gold ribbon trail + 4-point sparkles
 * on a dedicated EGL14/Choreographer GLThread with premultiplied RGBA (zero border bleed).
 */
final class FlyGlOverlay extends SurfaceView implements SurfaceHolder.Callback, GlHost.Callbacks {
 static final String TAG = "PerchFly";
 static final int TRAIL_POINTS = 18;
 static final int SPARKLE_COUNT = 12;

 interface Listener {
  void onFlyProgress(float stripAlpha, boolean settled);
 }

 private final Context appCtx;
 private final Listener listener;
 private final GlHost gl;
 private final Rules.FlightController flight = new Rules.FlightController();

 private volatile boolean active = false;
 private volatile boolean kbdArcMode = false;
 private volatile boolean kbdArcDown = true;
 private volatile String flyCharId = PerchGlScene.CHAR_COMPANION;
 private volatile float startX = 360f, startY = 936f, startH = 740f;
 private volatile float endX = 119f, endY = 102f, endSize = 196f;
 private volatile float arcDurSec = 0.58f;
 private volatile float lastStripAlpha = 0f;
 private int viewW = 720, viewH = 1560;

 // Pre-allocated GL resources (zero per-frame heap allocs)
 private int quadProg, trailProg;
 private int qPosLoc, qUvLoc, qTexLoc, qAlphaLoc, qModeLoc, qColorLoc;
 private int tPosLoc, tColorLoc, tAlphaLoc, tScreenLoc;
 private int flyTexId;
 private float texAspect = 520f / 900f;

 private final FloatBuffer quadBuf;
 private final FloatBuffer trailVerts;
 private final float[] trailHistX = new float[TRAIL_POINTS];
 private final float[] trailHistY = new float[TRAIL_POINTS];
 private int trailHead = 0, trailCount = 0;
 private boolean trailSeeded = false;
 private float flightTime = 0f;

 // Shaders: premultiplied alpha output for razor-sharp SurfaceFlinger compositing
 private static final String QUAD_VS =
  "attribute vec2 aPos;\n" +
  "attribute vec2 aUv;\n" +
  "uniform vec2 uScreen;\n" +
  "uniform vec2 uCenter;\n" +
  "uniform vec4 uRotScale;\n" + // cos, sin, halfW, halfH
  "varying vec2 vUv;\n" +
  "void main(){\n" +
  "  vec2 s = aPos * uRotScale.zw;\n" +
  "  vec2 r = vec2(s.x * uRotScale.x - s.y * uRotScale.y, s.x * uRotScale.y + s.y * uRotScale.x);\n" +
  "  vec2 p = uCenter + r;\n" +
  "  vec2 ndc = vec2((p.x / uScreen.x) * 2.0 - 1.0, 1.0 - (p.y / uScreen.y) * 2.0);\n" +
  "  gl_Position = vec4(ndc, 0.0, 1.0);\n" +
  "  vUv = aUv;\n" +
  "}\n";

 private static final String QUAD_FS =
  "precision mediump float;\n" +
  "varying vec2 vUv;\n" +
  "uniform sampler2D uTex;\n" +
  "uniform float uAlpha;\n" +
  "uniform int uMode;\n" + // 0 = textured sprite (premultiplied), 1 = 4-point sparkle
  "uniform vec4 uColor;\n" +
  "void main(){\n" +
  "  if(uMode == 0){\n" +
  "    gl_FragColor = texture2D(uTex, vUv) * uAlpha;\n" +
  "  } else {\n" +
  "    vec2 d = abs(vUv * 2.0 - 1.0);\n" +
  "    float star = 1.0 - smoothstep(0.0, 0.24, sqrt(max(0.0, d.x * d.y)) * 1.35 + (d.x + d.y) * 0.16);\n" +
  "    float core = 1.0 - smoothstep(0.0, 0.35, length(d));\n" +
  "    float a = clamp(max(star * (1.0 - max(d.x, d.y)), core * 0.9), 0.0, 1.0) * uAlpha * uColor.a;\n" +
  "    gl_FragColor = vec4(uColor.rgb * a, a);\n" +
  "  }\n" +
  "}\n";

 private static final String TRAIL_VS =
  "attribute vec3 aPosAlpha;\n" + // x, y, alpha
  "uniform vec2 uScreen;\n" +
  "varying float vAlpha;\n" +
  "void main(){\n" +
  "  vec2 ndc = vec2((aPosAlpha.x / uScreen.x) * 2.0 - 1.0, 1.0 - (aPosAlpha.y / uScreen.y) * 2.0);\n" +
  "  gl_Position = vec4(ndc, 0.0, 1.0);\n" +
  "  vAlpha = aPosAlpha.z;\n" +
  "}\n";

 private static final String TRAIL_FS =
  "precision mediump float;\n" +
  "varying float vAlpha;\n" +
  "uniform vec4 uColor;\n" +
  "uniform float uAlpha;\n" +
  "void main(){\n" +
  "  float a = clamp(vAlpha * uAlpha * uColor.a, 0.0, 1.0);\n" +
  "  gl_FragColor = vec4(uColor.rgb * a, a);\n" +
  "}\n";

 private int qScreenLoc, qCenterLoc, qRotScaleLoc;

 FlyGlOverlay(Context ctx, Listener listener) {
  super(ctx);
  this.appCtx = ctx.getApplicationContext();
  this.listener = listener;
  setZOrderOnTop(true);
  SurfaceHolder sh = getHolder();
  sh.setFormat(PixelFormat.TRANSLUCENT);
  sh.addCallback(this);

  float[] q = new float[] {
   -1f, -1f, 0f, 0f,
    1f, -1f, 1f, 0f,
   -1f,  1f, 0f, 1f,
    1f,  1f, 1f, 1f
  };
  quadBuf = ByteBuffer.allocateDirect(q.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
  quadBuf.put(q).position(0);
  trailVerts = ByteBuffer.allocateDirect(TRAIL_POINTS * 2 * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();

  gl = new GlHost("PerchFlyGL", Process.THREAD_PRIORITY_URGENT_DISPLAY, true, this);
 }

 void setCharacter(String charId) {
  flyCharId = PerchGlScene.CHAR_AVATAR_A.equals(charId) ? PerchGlScene.CHAR_AVATAR_A : PerchGlScene.CHAR_COMPANION;
 }

 void startFlight(float sx, float sy, float sh, float ex, float ey, float es) {
  kbdArcMode = false;
  startX = sx; startY = sy; startH = sh;
  endX = ex; endY = ey; endSize = es;
  active = true;
  flightTime = 0f;
  lastStripAlpha = 0f;
  trailSeeded = false;
  gl.queueEvent(new Runnable() {
   @Override public void run() {
    flight.snapHome(startX, startY, startH);
    flight.startToStrip(startX, startY, startH, endX, endY, endSize);
    trailHead = 0;
    trailCount = 0;
    trailSeeded = false;
   }
  });
  gl.resume();
 }

 /** Dramatic, highly visible sweeping S-arc flight between top bar and keyboard rim. */
 void startKbdArc(float sx, float sy, float sh, float ex, float ey, float eh, boolean goingDown) {
  kbdArcMode = true;
  kbdArcDown = goingDown;
  arcDurSec = goingDown ? 0.64f : 0.50f;
  startX = sx; startY = sy; startH = sh;
  endX = ex; endY = ey; endSize = eh;
  active = true;
  flightTime = 0f;
  lastStripAlpha = 0f;
  trailSeeded = false;
  gl.queueEvent(new Runnable() {
   @Override public void run() {
    trailHead = 0;
    trailCount = 0;
    trailSeeded = false;
   }
  });
  gl.resume();
 }

 float getStripAlpha() { return lastStripAlpha; }
 boolean isActive() { return active; }

 void stopAndPause() {
  active = false;
  gl.pause();
 }

 void release() {
  active = false;
  getHolder().removeCallback(this);
  gl.release();
 }

 @Override public void surfaceCreated(SurfaceHolder holder) {
  int w = Math.max(1, getWidth());
  int h = Math.max(1, getHeight());
  gl.setSurface(holder, w, h);
  if (active) gl.resume();
 }

 @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
  viewW = Math.max(1, width);
  viewH = Math.max(1, height);
  gl.setSurface(holder, viewW, viewH);
 }

 @Override public void surfaceDestroyed(SurfaceHolder holder) {
  gl.surfaceDestroyed();
 }

 @Override public void onGlCreated(int width, int height) {
  viewW = Math.max(1, width);
  viewH = Math.max(1, height);
  quadProg = linkProgram(QUAD_VS, QUAD_FS);
  if (quadProg != 0) {
   qPosLoc = GLES20.glGetAttribLocation(quadProg, "aPos");
   qUvLoc = GLES20.glGetAttribLocation(quadProg, "aUv");
   qScreenLoc = GLES20.glGetUniformLocation(quadProg, "uScreen");
   qCenterLoc = GLES20.glGetUniformLocation(quadProg, "uCenter");
   qRotScaleLoc = GLES20.glGetUniformLocation(quadProg, "uRotScale");
   qTexLoc = GLES20.glGetUniformLocation(quadProg, "uTex");
   qAlphaLoc = GLES20.glGetUniformLocation(quadProg, "uAlpha");
   qModeLoc = GLES20.glGetUniformLocation(quadProg, "uMode");
   qColorLoc = GLES20.glGetUniformLocation(quadProg, "uColor");
  }
  trailProg = linkProgram(TRAIL_VS, TRAIL_FS);
  if (trailProg != 0) {
   tPosLoc = GLES20.glGetAttribLocation(trailProg, "aPosAlpha");
   tScreenLoc = GLES20.glGetUniformLocation(trailProg, "uScreen");
   tColorLoc = GLES20.glGetUniformLocation(trailProg, "uColor");
   tAlphaLoc = GLES20.glGetUniformLocation(trailProg, "uAlpha");
  }
  loadFlyTexture();
  GLES20.glDisable(GLES20.GL_DEPTH_TEST);
  GLES20.glEnable(GLES20.GL_BLEND);
  GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
  GLES20.glClearColor(0f, 0f, 0f, 0f);
 }

 @Override public void onGlResized(int width, int height) {
  viewW = Math.max(1, width);
  viewH = Math.max(1, height);
 }

 @Override public void onGlDestroyed() {
  if (flyTexId != 0) {
   int[] t = new int[] { flyTexId };
   GLES20.glDeleteTextures(1, t, 0);
   flyTexId = 0;
  }
  if (quadProg != 0) { GLES20.glDeleteProgram(quadProg); quadProg = 0; }
  if (trailProg != 0) { GLES20.glDeleteProgram(trailProg); trailProg = 0; }
 }

 @Override public void onGlFrame(float dtSec, float timeSec) {
  GLES20.glClearColor(0f, 0f, 0f, 0f);
  GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
  if (!active || quadProg == 0 || trailProg == 0) return;

  flightTime += dtSec;
  float cx, cy, curH, progress, bankRad, flyAlpha, stripReveal;
  float stretchX = 1f, stretchY = 1f;
  if (kbdArcMode) {
   // Sweeping dramatic Bezier S-arc across open screen + squash-and-stretch + glowing aura!
   float rawT = Rules.clamp(flightTime / Math.max(0.1f, arcDurSec), 0f, 1f);
   float t = rawT < 0.5f ? (4f * rawT * rawT * rawT) : (1f - (float) Math.pow(-2f * rawT + 2f, 3.0) * 0.5f);
   float side = startX < viewW * 0.5f ? 1f : -1f;
   float midX = (startX + endX) * 0.5f + side * (kbdArcDown ? 185f : -160f);
   float midY = (startY + endY) * 0.5f - (kbdArcDown ? 65f : 90f);
   float inv = 1f - t;
   cx = inv * inv * startX + 2f * inv * t * midX + t * t * endX;
   cy = inv * inv * startY + 2f * inv * t * midY + t * t * endY;
   float arcPop = (float) Math.sin(rawT * Math.PI);
   curH = startH + (endSize - startH) * t + arcPop * (kbdArcDown ? 145f : 105f);
   stretchY = 1f + arcPop * 0.10f;
   stretchX = 1f - arcPop * 0.06f;
   float dx = 2f * inv * (midX - startX) + 2f * t * (endX - midX);
   float dy = 2f * inv * (midY - startY) + 2f * t * (endY - midY);
   bankRad = Rules.clamp((dx / Math.max(180f, Math.abs(dy) + 160f)) * 0.62f, -0.46f, 0.46f);
   progress = rawT;
   // Solid handoff (no translucent TextureView fade -> ZERO black flash!)
   stripReveal = rawT >= 0.88f ? 1f : 0f;
   flyAlpha = 1f - Rules.clamp((rawT - 0.82f) / 0.12f, 0f, 1f);
   lastStripAlpha = stripReveal;
  } else {
   flight.step(dtSec);
   cx = flight.x.value;
   cy = flight.y.value;
   curH = Math.max(48f, flight.size.value);
   progress = flight.progressClamp(startY, endY);
   bankRad = Rules.clamp(flight.bank.value, -0.45f, 0.45f);
   stripReveal = Rules.clamp((progress - 0.72f) / 0.28f, 0f, 1f);
   flyAlpha = 1f - stripReveal;
   lastStripAlpha = stripReveal;
  }
  float curW = curH * texAspect;

  if (!trailSeeded) {
   trailSeeded = true;
   for (int i = 0; i < TRAIL_POINTS; i++) {
    trailHistX[i] = cx;
    trailHistY[i] = cy;
   }
   trailCount = 1;
   trailHead = 0;
  } else {
   trailHead = (trailHead + 1) % TRAIL_POINTS;
   trailHistX[trailHead] = cx;
   trailHistY[trailHead] = cy;
   if (trailCount < TRAIL_POINTS) trailCount++;
  }

  // 1) Wide luminous violet-lavender outer ribbon + warm gold core ribbon (vivid even over white apps!)
  float ribbonBoost = kbdArcMode ? 1.65f : 1.0f;
  drawTrail(18f * ribbonBoost * (1f - progress * 0.38f), 0.68f, 0.45f, 0.96f, 0.78f, 1f - progress * 0.48f);
  drawTrail(7.8f * ribbonBoost * (1f - progress * 0.34f), 0.99f, 0.74f, 0.18f, 0.96f, 1f - progress * 0.38f);

  // 1b) Soft glowing aura halo behind flying character so she pops brightly on white & dark apps
  if (kbdArcMode && flyAlpha > 0.05f) {
   GLES20.glUseProgram(quadProg);
   GLES20.glUniform2f(qScreenLoc, viewW, viewH);
   GLES20.glUniform1i(qModeLoc, 1);
   bindQuadAttribs();
   float haloR = curH * 0.62f;
   GLES20.glUniform4f(qColorLoc, 0.78f, 0.60f, 0.98f, 0.52f);
   GLES20.glUniform1f(qAlphaLoc, flyAlpha);
   GLES20.glUniform2f(qCenterLoc, cx, cy);
   GLES20.glUniform4f(qRotScaleLoc, 1f, 0f, haloR, haloR);
   GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
  }

  // 2) Flowing character quad with velocity-driven banking tilt + subtle squash-and-stretch
  if (flyTexId != 0 && flyAlpha > 0.01f) {
   GLES20.glUseProgram(quadProg);
   GLES20.glUniform2f(qScreenLoc, viewW, viewH);
   GLES20.glUniform2f(qCenterLoc, cx, cy);
   GLES20.glUniform4f(qRotScaleLoc, (float) Math.cos(bankRad), (float) Math.sin(bankRad), curW * 0.5f * stretchX, curH * 0.5f * stretchY);
   GLES20.glUniform1i(qModeLoc, 0);
   GLES20.glUniform1f(qAlphaLoc, flyAlpha);
   GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
   GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, flyTexId);
   GLES20.glUniform1i(qTexLoc, 0);
   bindQuadAttribs();
   GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
  }

  // 3) Twinkling 4-point sparkles along trail
  GLES20.glUseProgram(quadProg);
  GLES20.glUniform2f(qScreenLoc, viewW, viewH);
  GLES20.glUniform1i(qModeLoc, 1);
  bindQuadAttribs();
  int showCount = Math.min(SPARKLE_COUNT, trailCount);
  for (int i = 0; i < showCount; i++) {
   int idx = (trailHead - i + TRAIL_POINTS) % TRAIL_POINTS;
   float frac = 1f - (float) i / Math.max(1, SPARKLE_COUNT);
   float ox = (float) Math.sin(i * 2.3f + flightTime * 11f) * (20f + i * 1.4f);
   float oy = (float) Math.cos(i * 1.9f + flightTime * 9f) * 14f;
   float r = (13f - i * 0.7f) * (1f - progress * 0.25f);
   if (r < 2f) continue;
   if ((i & 1) == 0) GLES20.glUniform4f(qColorLoc, 0.961f, 0.796f, 0.416f, 0.95f);
   else GLES20.glUniform4f(qColorLoc, 0.827f, 0.706f, 0.961f, 0.95f);
   GLES20.glUniform1f(qAlphaLoc, frac * (1f - progress * 0.55f));
   GLES20.glUniform2f(qCenterLoc, trailHistX[idx] + ox, trailHistY[idx] + oy);
   GLES20.glUniform4f(qRotScaleLoc, 1f, 0f, r, r);
   GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
  }

  boolean done = kbdArcMode ? (flightTime >= arcDurSec + 0.02f) : (!flight.active || flightTime >= 0.78f);
  if (done) {
   lastStripAlpha = 1f;
   active = false;
   gl.pauseFromGlThread(); // already on GL thread: stop scheduling immediately, no Handler round-trip
  }
  if (listener != null) listener.onFlyProgress(lastStripAlpha, done);
 }

 private void bindQuadAttribs() {
  quadBuf.position(0);
  GLES20.glEnableVertexAttribArray(qPosLoc);
  GLES20.glVertexAttribPointer(qPosLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuf);
  quadBuf.position(2);
  GLES20.glEnableVertexAttribArray(qUvLoc);
  GLES20.glVertexAttribPointer(qUvLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuf);
 }

 private void drawTrail(float halfWidth, float r, float g, float b, float a, float globalAlpha) {
  if (trailCount < 2 || globalAlpha <= 0.01f) return;
  trailVerts.clear();
  for (int i = 0; i < trailCount; i++) {
   int idx = (trailHead - i + TRAIL_POINTS) % TRAIL_POINTS;
   int prevIdx = (trailHead - Math.max(0, i - 1) + TRAIL_POINTS) % TRAIL_POINTS;
   int nextIdx = (trailHead - Math.min(trailCount - 1, i + 1) + TRAIL_POINTS) % TRAIL_POINTS;
   float tx = trailHistX[prevIdx] - trailHistX[nextIdx];
   float ty = trailHistY[prevIdx] - trailHistY[nextIdx];
   float len = (float) Math.hypot(tx, ty);
   float nx = len > 0.001f ? (-ty / len) : 1f;
   float ny = len > 0.001f ? (tx / len) : 0f;
   float taper = 1f - (float) i / (float) (trailCount - 1);
   float w = halfWidth * taper;
   float alpha = taper * taper;
   float px = trailHistX[idx];
   float py = trailHistY[idx];
   trailVerts.put(px + nx * w).put(py + ny * w).put(alpha);
   trailVerts.put(px - nx * w).put(py - ny * w).put(alpha);
  }
  trailVerts.flip();
  GLES20.glUseProgram(trailProg);
  GLES20.glUniform2f(tScreenLoc, viewW, viewH);
  GLES20.glUniform4f(tColorLoc, r, g, b, a);
  GLES20.glUniform1f(tAlphaLoc, globalAlpha);
  GLES20.glEnableVertexAttribArray(tPosLoc);
  GLES20.glVertexAttribPointer(tPosLoc, 3, GLES20.GL_FLOAT, false, 12, trailVerts);
  GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, trailCount * 2);
 }

 private void loadFlyTexture() {
  String path = PerchGlScene.CHAR_AVATAR_A.equals(flyCharId) ? "fly_avatar_a.png" : "fly_companion.png";
  Bitmap bmp = null;
  try {
   bmp = PerchAssetCache.getTexture(appCtx, path);
  } catch (IOException e) {
   Log.w(TAG, path + " unavailable", e);
  }
  if (bmp == null || bmp.isRecycled()) return;
  texAspect = (float) bmp.getWidth() / Math.max(1f, bmp.getHeight());
  int[] ids = new int[1];
  GLES20.glGenTextures(1, ids, 0);
  flyTexId = ids[0];
  GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, flyTexId);
  GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
  GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
  GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
  GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
  GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
  // Never recycle bmp: owned & reused by PerchAssetCache!
 }

 private static int compileShader(int type, String src) {
  int sh = GLES20.glCreateShader(type);
  if (sh == 0) return 0;
  GLES20.glShaderSource(sh, src);
  GLES20.glCompileShader(sh);
  int[] ok = new int[1];
  GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, ok, 0);
  if (ok[0] == 0) {
   Log.e(TAG, "Shader compile error: " + GLES20.glGetShaderInfoLog(sh));
   GLES20.glDeleteShader(sh);
   return 0;
  }
  return sh;
 }

 private static int linkProgram(String vs, String fs) {
  int v = compileShader(GLES20.GL_VERTEX_SHADER, vs);
  int f = compileShader(GLES20.GL_FRAGMENT_SHADER, fs);
  if (v == 0 || f == 0) {
   if (v != 0) GLES20.glDeleteShader(v);
   if (f != 0) GLES20.glDeleteShader(f);
   return 0;
  }
  int p = GLES20.glCreateProgram();
  GLES20.glAttachShader(p, v);
  GLES20.glAttachShader(p, f);
  GLES20.glLinkProgram(p);
  GLES20.glDeleteShader(v);
  GLES20.glDeleteShader(f);
  int[] ok = new int[1];
  GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
  if (ok[0] == 0) {
   Log.e(TAG, "Program link error: " + GLES20.glGetProgramInfoLog(p));
   GLES20.glDeleteProgram(p);
   return 0;
  }
  return p;
 }
}
