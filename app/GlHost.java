package local.c2.perch;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.util.Log;
import android.view.Choreographer;
import android.view.Surface;
import android.view.SurfaceHolder;

/**
 * Dedicated EGL14 / OpenGL ES 2.0 render host synced to Choreographer vsync.
 * - Zero main-looper stalls (no sh.lockCanvas() on Looper.getMainLooper()).
 * - Zero per-frame Java object allocations.
 * - 0% CPU when paused or detached (Choreographer callback completely removed).
 * - Safe EGL context-loss recovery and adaptive frame-interval pacing.
 */
final class GlHost {
 static final String TAG = "PerchGL";

 interface Callbacks {
  void onGlCreated(int width, int height);
  void onGlResized(int width, int height);
  void onGlFrame(float dtSec, float timeSec);
  void onGlDestroyed();
 }

 private final String threadName;
 private final int threadPriority;
 private final boolean translucent;
 private final Callbacks cb;

 private HandlerThread thread;
 private Handler handler;
 private Choreographer choreographer;

 private EGLDisplay eglDisplay = EGL14.EGL_NO_DISPLAY;
 private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
 private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
 private EGLConfig eglConfig;

 private SurfaceHolder holder;
 private SurfaceTexture texHolder;
 private Surface rawSurface;
 private int width, height;
 private boolean paused = true;
 private boolean surfaceReady = false;
 private boolean createdCalled = false;
 private boolean released = false;
 private boolean frameScheduled = false;

 private long startNanos = 0L;
 private long lastFrameNanos = 0L;
 private volatile long minFrameIntervalNs = 0L; // 0 = full 60Hz vsync

 private final Choreographer.FrameCallback frameCb = new Choreographer.FrameCallback() {
  @Override public void doFrame(long frameTimeNanos) {
   frameScheduled = false;
   if (released || paused || !surfaceReady || eglSurface == EGL14.EGL_NO_SURFACE) return;

   long minInterval = minFrameIntervalNs;
   if (minInterval > 0L && lastFrameNanos > 0L && (frameTimeNanos - lastFrameNanos) < minInterval) {
    scheduleNextFrame();
    return;
   }

   if (startNanos == 0L) startNanos = frameTimeNanos;
   float dt = lastFrameNanos == 0L ? (1f / 60f) : ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f);
   if (dt < 0f) dt = 0f;
   else if (dt > 0.05f) dt = 0.05f;
   float timeSec = (frameTimeNanos - startNanos) / 1_000_000_000f;
   lastFrameNanos = frameTimeNanos;

   if (!makeCurrent()) {
    handleContextLost();
    return;
   }

   cb.onGlFrame(dt, timeSec);

   if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
    int err = EGL14.eglGetError();
    if (err == EGL14.EGL_CONTEXT_LOST) {
     Log.w(TAG, threadName + ": EGL context lost, recreating");
     handleContextLost();
     return;
    } else if (err != EGL14.EGL_SUCCESS) {
     Log.w(TAG, threadName + ": eglSwapBuffers error 0x" + Integer.toHexString(err));
    }
   }

   if (!released && !paused && surfaceReady) scheduleNextFrame();
  }
 };

 private final Runnable resumeTask = new Runnable() {
  @Override public void run() {
   if (released) return;
   paused = false;
   lastFrameNanos = 0L;
   ensureReady();
   scheduleNextFrame();
  }
 };

 private final Runnable pauseTask = new Runnable() {
  @Override public void run() {
   paused = true;
   unscheduleFrame();
  }
 };

 private final Runnable surfaceDestroyedTask = new Runnable() {
  @Override public void run() {
   unscheduleFrame();
   surfaceReady = false;
   holder = null;
   texHolder = null;
   destroyWindowSurface();
   if (rawSurface != null) { rawSurface.release(); rawSurface = null; }
  }
 };

 private final Runnable releaseTask = new Runnable() {
  @Override public void run() {
   unscheduleFrame();
   surfaceReady = false;
   holder = null;
   texHolder = null;
   destroyAllEgl();
   if (rawSurface != null) { rawSurface.release(); rawSurface = null; }
   if (thread != null) {
    thread.quitSafely();
    thread = null;
   }
  }
 };

 GlHost(String name, int priority, boolean translucent, Callbacks callbacks) {
  this.threadName = name;
  this.threadPriority = priority;
  this.translucent = translucent;
  this.cb = callbacks;
  ensureThread();
 }

 private void ensureThread() {
  if (thread != null || released) return;
  thread = new HandlerThread(threadName, threadPriority);
  thread.start();
  handler = new Handler(thread.getLooper());
  handler.post(new Runnable() {
   @Override public void run() {
    Process.setThreadPriority(threadPriority);
    choreographer = Choreographer.getInstance();
   }
  });
 }

 /** 0 = locked vsync (60fps); e.g. 31_000_000L ~= 30fps idle power-saver. */
 void setMinFrameIntervalNs(long ns) {
  minFrameIntervalNs = ns < 0L ? 0L : ns;
 }

 void setSurface(final SurfaceHolder sh, final int w, final int h) {
  if (released || sh == null) return;
  ensureThread();
  handler.post(new Runnable() {
   @Override public void run() {
    if (released) return;
    boolean sameHolder = (holder == sh && eglSurface != EGL14.EGL_NO_SURFACE);
    boolean sizeChanged = (w != width || h != height);
    holder = sh;
    texHolder = null;
    if (rawSurface != null) { rawSurface.release(); rawSurface = null; }
    width = Math.max(1, w);
    height = Math.max(1, h);
    surfaceReady = true;
    if (!sameHolder) {
     destroyWindowSurface();
     ensureReady();
    } else if (sizeChanged && createdCalled && makeCurrent()) {
     GLES20.glViewport(0, 0, width, height);
     cb.onGlResized(width, height);
    }
    if (!paused && eglSurface != EGL14.EGL_NO_SURFACE) scheduleNextFrame();
   }
  });
 }

 void setSurfaceTexture(final SurfaceTexture st, final int w, final int h) {
  if (released || st == null) return;
  ensureThread();
  handler.post(new Runnable() {
   @Override public void run() {
    if (released) return;
    boolean sameTex = (texHolder == st && eglSurface != EGL14.EGL_NO_SURFACE);
    boolean sizeChanged = (w != width || h != height);
    holder = null;
    width = Math.max(1, w);
    height = Math.max(1, h);
    surfaceReady = true;
    if (!sameTex) {
     destroyWindowSurface();
     if (rawSurface != null) { rawSurface.release(); rawSurface = null; }
     texHolder = st;
     try {
      rawSurface = new Surface(st);
     } catch (RuntimeException ex) {
      Log.w(TAG, threadName + ": failed creating Surface from SurfaceTexture", ex);
      rawSurface = null;
      return;
     }
     ensureReady();
    } else if (sizeChanged && createdCalled && makeCurrent()) {
     GLES20.glViewport(0, 0, width, height);
     cb.onGlResized(width, height);
    }
    if (!paused && eglSurface != EGL14.EGL_NO_SURFACE) scheduleNextFrame();
   }
  });
 }

 void surfaceDestroyed() {
  if (released) return; // releaseTask owns EGL teardown; never block the main thread here
  Handler h = handler;
  if (h == null || !h.getLooper().getThread().isAlive()) return;
  final Object lock = new Object();
  final boolean[] done = new boolean[1];
  h.post(new Runnable() {
   @Override public void run() {
    surfaceDestroyedTask.run();
    synchronized (lock) { done[0] = true; lock.notifyAll(); }
   }
  });
  synchronized (lock) {
   long deadline = System.nanoTime() + 150_000_000L;
   while (!done[0]) {
    if (released) break;
    long remMs = (deadline - System.nanoTime()) / 1_000_000L;
    if (remMs <= 0L) break;
    try { lock.wait(remMs); } catch (InterruptedException e) { break; }
   }
  }
 }

 void resume() {
  if (released) return;
  ensureThread();
  handler.removeCallbacks(pauseTask);
  handler.post(resumeTask);
 }

 void pause() {
  Handler h = handler;
  if (h == null) return;
  h.removeCallbacks(resumeTask);
  h.post(pauseTask);
 }

 /** Synchronous pause from inside onGlFrame() so zero extra frames are scheduled. */
 void pauseFromGlThread() {
  paused = true;
  unscheduleFrame();
 }

 void queueEvent(Runnable r) {
  Handler h = handler;
  if (h == null || released || r == null) return;
  h.post(r);
 }

 void release() {
  if (released) return;
  released = true;
  Handler h = handler;
  if (h == null) return;
  h.removeCallbacksAndMessages(null);
  h.post(releaseTask);
 }

 private void scheduleNextFrame() {
  if (frameScheduled || choreographer == null || released || paused || !surfaceReady) return;
  frameScheduled = true;
  choreographer.postFrameCallback(frameCb);
 }

 private void unscheduleFrame() {
  if (frameScheduled && choreographer != null) {
   choreographer.removeFrameCallback(frameCb);
   frameScheduled = false;
  }
 }

 private void ensureReady() {
  if (!surfaceReady || (holder == null && rawSurface == null)) return;
  if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
   if (!initDisplayAndContext()) return;
  }
  if (eglSurface == EGL14.EGL_NO_SURFACE) {
   if (!createWindowSurface()) return;
  }
  if (!makeCurrent()) return;
  GLES20.glViewport(0, 0, width, height);
  if (!createdCalled) {
   createdCalled = true;
   cb.onGlCreated(width, height);
  } else {
   cb.onGlResized(width, height);
  }
 }

 private boolean initDisplayAndContext() {
  eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
  if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
   Log.e(TAG, threadName + ": eglGetDisplay failed");
   return false;
  }
  int[] ver = new int[2];
  if (!EGL14.eglInitialize(eglDisplay, ver, 0, ver, 1)) {
   Log.e(TAG, threadName + ": eglInitialize failed");
   eglDisplay = EGL14.EGL_NO_DISPLAY;
   return false;
  }
  int alphaBits = translucent ? 8 : 0;
  int[] cfgAttrs = new int[] {
   EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
   EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
   EGL14.EGL_RED_SIZE, 8,
   EGL14.EGL_GREEN_SIZE, 8,
   EGL14.EGL_BLUE_SIZE, 8,
   EGL14.EGL_ALPHA_SIZE, alphaBits,
   EGL14.EGL_DEPTH_SIZE, 16,
   EGL14.EGL_STENCIL_SIZE, 0,
   EGL14.EGL_NONE
  };
  EGLConfig[] configs = new EGLConfig[1];
  int[] num = new int[1];
  if (!EGL14.eglChooseConfig(eglDisplay, cfgAttrs, 0, configs, 0, 1, num, 0) || num[0] <= 0) {
   // Fallback without alpha constraint if device rejects alphaBits=0/8 (EGL_DONT_CARE = -1)
   cfgAttrs[11] = -1;
   if (!EGL14.eglChooseConfig(eglDisplay, cfgAttrs, 0, configs, 0, 1, num, 0) || num[0] <= 0) {
    Log.e(TAG, threadName + ": eglChooseConfig failed");
    return false;
   }
  }
  eglConfig = configs[0];
  int[] ctxAttrs = new int[] { EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE };
  eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttrs, 0);
  if (eglContext == EGL14.EGL_NO_CONTEXT) {
   Log.e(TAG, threadName + ": eglCreateContext failed 0x" + Integer.toHexString(EGL14.eglGetError()));
   return false;
  }
  return true;
 }

 private boolean createWindowSurface() {
  if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglConfig == null) return false;
  try {
   Surface target = rawSurface != null ? rawSurface : (holder != null ? holder.getSurface() : null);
   if (target == null || !target.isValid()) return false;
   int[] surfAttrs = new int[] { EGL14.EGL_NONE };
   eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, target, surfAttrs, 0);
   if (eglSurface == EGL14.EGL_NO_SURFACE) {
    Log.w(TAG, threadName + ": eglCreateWindowSurface failed 0x" + Integer.toHexString(EGL14.eglGetError()));
    return false;
   }
   return true;
  } catch (RuntimeException ex) {
   Log.w(TAG, threadName + ": surface invalid during create", ex);
   eglSurface = EGL14.EGL_NO_SURFACE;
   return false;
  }
 }

 private boolean makeCurrent() {
  if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglContext == EGL14.EGL_NO_CONTEXT || eglSurface == EGL14.EGL_NO_SURFACE) {
   return false;
  }
  if (EGL14.eglGetCurrentContext().equals(eglContext) && EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW).equals(eglSurface)) {
   return true;
  }
  return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext);
 }

 private void handleContextLost() {
  destroyAllEgl();
  if (!released && surfaceReady && holder != null) {
   ensureReady();
   if (!paused && eglSurface != EGL14.EGL_NO_SURFACE) scheduleNextFrame();
  }
 }

 private void destroyWindowSurface() {
  if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
   EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
   if (eglSurface != EGL14.EGL_NO_SURFACE) {
    EGL14.eglDestroySurface(eglDisplay, eglSurface);
    eglSurface = EGL14.EGL_NO_SURFACE;
   }
  }
 }

 private void destroyAllEgl() {
  if (createdCalled) {
   boolean current = (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT && eglSurface != EGL14.EGL_NO_SURFACE && makeCurrent());
   if (current) {
    try { cb.onGlDestroyed(); } catch (Throwable t) { Log.w(TAG, "onGlDestroyed failed", t); }
   } else {
    try { cb.onGlDestroyed(); } catch (Throwable t) { Log.w(TAG, "onGlDestroyed (no surface) failed", t); }
   }
  }
  createdCalled = false;
  destroyWindowSurface();
  if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
   if (eglContext != EGL14.EGL_NO_CONTEXT) {
    EGL14.eglDestroyContext(eglDisplay, eglContext);
    eglContext = EGL14.EGL_NO_CONTEXT;
   }
   EGL14.eglTerminate(eglDisplay);
   eglDisplay = EGL14.EGL_NO_DISPLAY;
  }
  eglConfig = null;
 }
}
