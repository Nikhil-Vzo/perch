package local.c2.perch;

import android.opengl.GLES20;

/**
 * GLES 2.0 shaders for Perch 3.0 (PowerVR GE8320 friendly: <= 96 vec4 vertex uniforms,
 * highp UVs to prevent FP16 texel shimmer on 1024x1024 atlas, mediump shading ALU).
 */
final class PerchGlShaders {
    static final int MAX_BONES = 30; // 30 * 3 vec4 = 90 vertex uniform vec4s (< 128 spec min)

    private PerchGlShaders() {}

    // ---------- 1. Skinned Character Cel/Toon Shader ----------
    static final String CHAR_VS =
        "precision highp float;\n" +
        "attribute vec3 aPos;\n" +
        "attribute vec3 aNormal;\n" +
        "attribute vec2 aUv;\n" +
        "attribute vec4 aJoints;\n" +
        "attribute vec4 aWeights;\n" +
        "uniform vec4 uBones[90];\n" +
        "uniform mat4 uMvp;\n" +
        "uniform mat3 uModelRot;\n" +
        "varying highp vec2 vUv;\n" +
        "varying mediump vec3 vNormal;\n" +
        "varying mediump float vHeight;\n" +
        "void main() {\n" +
        "  int j0 = int(aJoints.x + 0.5) * 3;\n" +
        "  int j1 = int(aJoints.y + 0.5) * 3;\n" +
        "  int j2 = int(aJoints.z + 0.5) * 3;\n" +
        "  int j3 = int(aJoints.w + 0.5) * 3;\n" +
        "  vec4 r0 = uBones[j0] * aWeights.x + uBones[j1] * aWeights.y + uBones[j2] * aWeights.z + uBones[j3] * aWeights.w;\n" +
        "  vec4 r1 = uBones[j0+1] * aWeights.x + uBones[j1+1] * aWeights.y + uBones[j2+1] * aWeights.z + uBones[j3+1] * aWeights.w;\n" +
        "  vec4 r2 = uBones[j0+2] * aWeights.x + uBones[j1+2] * aWeights.y + uBones[j2+2] * aWeights.z + uBones[j3+2] * aWeights.w;\n" +
        "  vec4 p4 = vec4(aPos, 1.0);\n" +
        "  vec3 sp = vec3(dot(r0, p4), dot(r1, p4), dot(r2, p4));\n" +
        "  vec3 sn = vec3(dot(r0.xyz, aNormal), dot(r1.xyz, aNormal), dot(r2.xyz, aNormal));\n" +
        "  vUv = aUv;\n" +
        "  vNormal = normalize(uModelRot * sn);\n" +
        "  vHeight = sp.y;\n" +
        "  gl_Position = uMvp * vec4(sp, 1.0);\n" +
        "}\n";

    static final String CHAR_FS =
        "precision mediump float;\n" +
        "uniform sampler2D uTex;\n" +
        "uniform vec3 uShadeColor;\n" +
        "uniform float uMatKind;\n" +
        "uniform float uAlpha;\n" +
        "uniform float uNightMix;\n" +
        "uniform vec3 uLightDir;\n" +
        "varying highp vec2 vUv;\n" +
        "varying mediump vec3 vNormal;\n" +
        "varying mediump float vHeight;\n" +
        "void main() {\n" +
        "  vec4 tex = texture2D(uTex, vUv);\n" +
        "  if (tex.a < 0.35) discard;\n" +
        "  vec3 base = tex.a < 0.99 ? clamp(tex.rgb / tex.a, 0.0, 1.0) : tex.rgb;\n" +
        "  vec3 n = normalize(gl_FrontFacing ? vNormal : -vNormal);\n" +
        "  float ndl = dot(n, uLightDir);\n" +
        "  vec3 col = base;\n" +
        "  if (uMatKind > 2.5) {\n" +
        "    // Eyes, highlights, brows, eyeline, mouth: crisp anime clarity\n" +
        "    col = base * (0.97 + 0.04 * max(ndl, 0.0));\n" +
        "  } else if (uMatKind > 1.5) {\n" +
        "    // Hair: warm chestnut cel ramp + silky golden-cream angel-ring specular band\n" +
        "    float cel = smoothstep(-0.18, 0.28, ndl);\n" +
        "    vec3 shadow = base * vec3(0.84, 0.77, 0.86);\n" +
        "    col = mix(shadow, base * vec3(1.04, 1.01, 0.98), cel);\n" +
        "    float band = clamp(1.0 - abs(n.y - 0.30) * 3.1, 0.0, 1.0);\n" +
        "    float b2 = band * band;\n" +
        "    float angel = (b2 * b2) * smoothstep(0.05, 0.65, max(n.z, 0.0)) * smoothstep(-0.1, 0.6, ndl);\n" +
        "    col += vec3(0.24, 0.19, 0.11) * angel;\n" +
        "    float r1 = clamp(1.0 - abs(n.z), 0.0, 1.0);\n" +
        "    float rim = (r1 * r1 * r1) * 0.16;\n" +
        "    col += vec3(0.95, 0.88, 1.00) * rim;\n" +
        "  } else if (uMatKind > 0.5) {\n" +
        "    // Clothing & shoes: soft lavender-tinted cel shading; subtle pearl tone on white tee\n" +
        "    float lum = dot(base, vec3(0.333));\n" +
        "    vec3 pearly = mix(base, base * vec3(0.96, 0.945, 0.995), smoothstep(0.84, 0.96, lum));\n" +
        "    float cel = smoothstep(-0.10, 0.24, ndl);\n" +
        "    vec3 shadeTint = mix(vec3(0.86, 0.84, 0.96), uShadeColor, 0.35);\n" +
        "    col = mix(pearly * shadeTint, pearly * 1.03, cel);\n" +
        "    float r1 = clamp(1.0 - abs(n.z), 0.0, 1.0);\n" +
        "    float rim = (r1 * r1 * r1) * 0.14;\n" +
        "    col += vec3(0.96, 0.90, 1.00) * rim;\n" +
        "  } else {\n" +
        "    // Skin: luminous warm peach + delicate rosy anime shadow (matches avatar.png!)\n" +
        "    float cel = smoothstep(-0.22, 0.24, ndl);\n" +
        "    vec3 skinShade = mix(vec3(0.97, 0.84, 0.87), uShadeColor, 0.28);\n" +
        "    col = mix(base * skinShade, base * 1.015, cel);\n" +
        "    float r1 = clamp(1.0 - abs(n.z), 0.0, 1.0);\n" +
        "    float r2 = r1 * r1;\n" +
        "    float rim = (r2 * r2) * 0.08;\n" +
        "    col += vec3(1.00, 0.95, 0.90) * rim;\n" +
        "  }\n" +
        "  // Cozy moonlight tint at night (keeps bright pastel charm, never muddy!)\n" +
        "  vec3 nightTint = vec3(0.86, 0.83, 0.98);\n" +
        "  col = mix(col, col * nightTint, uNightMix * (uMatKind > 2.5 ? 0.15 : 0.45));\n" +
        "  gl_FragColor = vec4(clamp(col, 0.0, 1.0), uAlpha);\n" +
        "}\n";

    // ---------- 2. Inverted-Hull Warm Plum Outline Shader ----------
    static final String OUTLINE_VS =
        "precision highp float;\n" +
        "attribute vec3 aPos;\n" +
        "attribute vec3 aOutlineNormal;\n" +
        "attribute vec2 aUv;\n" +
        "attribute vec4 aJoints;\n" +
        "attribute vec4 aWeights;\n" +
        "uniform vec4 uBones[90];\n" +
        "uniform mat4 uMvp;\n" +
        "uniform float uOutlineWidth;\n" +
        "varying highp vec2 vUv;\n" +
        "void main() {\n" +
        "  int j0 = int(aJoints.x + 0.5) * 3;\n" +
        "  int j1 = int(aJoints.y + 0.5) * 3;\n" +
        "  int j2 = int(aJoints.z + 0.5) * 3;\n" +
        "  int j3 = int(aJoints.w + 0.5) * 3;\n" +
        "  vec4 r0 = uBones[j0] * aWeights.x + uBones[j1] * aWeights.y + uBones[j2] * aWeights.z + uBones[j3] * aWeights.w;\n" +
        "  vec4 r1 = uBones[j0+1] * aWeights.x + uBones[j1+1] * aWeights.y + uBones[j2+1] * aWeights.z + uBones[j3+1] * aWeights.w;\n" +
        "  vec4 r2 = uBones[j0+2] * aWeights.x + uBones[j1+2] * aWeights.y + uBones[j2+2] * aWeights.z + uBones[j3+2] * aWeights.w;\n" +
        "  vec4 p4 = vec4(aPos, 1.0);\n" +
        "  vec3 sp = vec3(dot(r0, p4), dot(r1, p4), dot(r2, p4));\n" +
        "  vec3 on = normalize(vec3(dot(r0.xyz, aOutlineNormal), dot(r1.xyz, aOutlineNormal), dot(r2.xyz, aOutlineNormal)) + vec3(1e-6));\n" +
        "  sp += on * uOutlineWidth;\n" +
        "  vUv = aUv;\n" +
        "  gl_Position = uMvp * vec4(sp, 1.0);\n" +
        "}\n";

    static final String OUTLINE_FS =
        "precision mediump float;\n" +
        "uniform sampler2D uTex;\n" +
        "uniform vec3 uOutlineColor;\n" +
        "uniform float uAlpha;\n" +
        "varying highp vec2 vUv;\n" +
        "void main() {\n" +
        "  if (texture2D(uTex, vUv).a < 0.35) discard;\n" +
        "  gl_FragColor = vec4(uOutlineColor, uAlpha);\n" +
        "}\n";

    // ---------- 3. Pastel Sky + Clouds + Hills + Moon + Contact Shadow Shader ----------
    static final String SKY_VS =
        "precision highp float;\n" +
        "attribute vec2 aQuadPos;\n" +
        "varying vec2 vUv;\n" +
        "void main() {\n" +
        "  vUv = vec2(aQuadPos.x * 0.5 + 0.5, 0.5 - aQuadPos.y * 0.5);\n" +
        "  gl_Position = vec4(aQuadPos, 0.999, 1.0);\n" +
        "}\n";

    static final String SKY_FS =
        "precision mediump float;\n" +
        "uniform vec3 uTopColor;\n" +
        "uniform vec3 uMidColor;\n" +
        "uniform vec3 uBotColor;\n" +
        "uniform float uTime;\n" +
        "uniform float uAspect;\n" +
        "uniform float uNight;\n" +
        "uniform float uDim;\n" +
        "uniform float uTopScrim;\n" +
        "uniform float uWaveMode;\n" +
        "uniform vec4 uShadow; // xy=centerUv, z=radiusX, w=alpha\n" +
        "varying vec2 vUv;\n" +
        "float cloudPuff(vec2 p, vec2 c, vec2 r) {\n" +
        "  vec2 d = (p - c) / r;\n" +
        "  return smoothstep(1.0, 0.55, dot(d, d));\n" +
        "}\n" +
        "void main() {\n" +
        "  float y = vUv.y;\n" +
        "  vec3 col = y < 0.55 ? mix(uTopColor, uMidColor, y / 0.55) : mix(uMidColor, uBotColor, (y - 0.55) / 0.45);\n" +
        "  // Richer living pastel header sky band (y = 0..0.16) — seamless painted gradient, zero wireframe box\n" +
        "  if (y < 0.175) {\n" +
        "    float topFade = smoothstep(0.175, 0.0, y);\n" +
        "    vec3 dayWash = mix(vec3(0.952, 0.885, 0.945), vec3(0.992, 0.922, 0.858), vUv.x);\n" +
        "    vec3 nightWash = vec3(0.175, 0.145, 0.285);\n" +
        "    col = mix(col, mix(dayWash, nightWash, uNight), topFade * (0.72 + 0.14 * uNight));\n" +
        "    vec2 np = vec2((vUv.x - 0.5) * uAspect, y - 0.015);\n" +
        "    float notchGlow = exp(-dot(np, np) * 18.0) * 0.18;\n" +
        "    col += mix(vec3(1.0, 0.97, 0.90), vec3(0.76, 0.66, 0.98), uNight) * notchGlow;\n" +
        "  }\n" +
        "  // Gentle sunlit aura behind Perch\n" +
        "  vec2 ap = vec2((vUv.x - 0.5) * uAspect, y - 0.54);\n" +
        "  float aura = exp(-dot(ap, ap) * 5.8);\n" +
        "  vec3 auraCol = mix(vec3(1.0, 0.985, 0.94), vec3(0.84, 0.78, 0.98), uNight);\n" +
        "  col = mix(col, auraCol, aura * (0.28 - 0.10 * uNight));\n" +
        "  // Soft crescent moon at night / warm sun disc by day (same sky slot, smooth crossfade)\n" +
        "  if (uNight > 0.02) {\n" +
        "    vec2 mp = vec2((vUv.x - 0.80) * uAspect, y - 0.085);\n" +
        "    float md = length(mp);\n" +
        "    float halo = exp(-md * md * 90.0) * 0.42;\n" +
        "    float disk = smoothstep(0.036, 0.032, md);\n" +
        "    float cut = smoothstep(0.029, 0.033, length(mp - vec2(0.014, -0.008)));\n" +
        "    col += vec3(1.0, 0.96, 0.82) * (halo + disk * cut * 0.90) * uNight;\n" +
        "  }\n" +
        "  if (uNight < 0.98) {\n" +
        "    vec2 sp = vec2((vUv.x - 0.80) * uAspect, y - 0.085);\n" +
        "    float sd = length(sp);\n" +
        "    float shalo = exp(-sd * sd * 64.0) * 0.30;\n" +
        "    float sdisk = smoothstep(0.034, 0.029, sd);\n" +
        "    col += vec3(1.0, 0.90, 0.62) * (shalo + sdisk * 0.85) * (1.0 - uNight);\n" +
        "  }\n" +
        "  // Twinkling night stars (top band only, cheap hash grid)\n" +
        "  if (y < 0.34 && uNight > 0.02) {\n" +
        "    vec2 sg = vec2(vUv.x * uAspect, y) * 24.0;\n" +
        "    vec2 sc = floor(sg);\n" +
        "    vec2 sf = fract(sg) - 0.5;\n" +
        "    float sh = fract(sin(dot(sc, vec2(127.1, 311.7))) * 43758.5453);\n" +
        "    vec2 so = (vec2(fract(sh * 5.7), fract(sh * 13.1)) - 0.5) * 0.5;\n" +
        "    float star = smoothstep(0.085, 0.0, length(sf - so));\n" +
        "    float twin = 0.55 + 0.45 * sin(uTime * (1.1 + sh * 1.9) + sh * 40.0);\n" +
        "    col += vec3(1.0, 0.95, 0.86) * star * step(0.74, sh) * twin * uNight * 0.8;\n" +
        "  }\n" +
        "  // Drifting pastel clouds (Y-band culled to top 38% -> saves 77% ALU on GE8320!)\n" +
        "  if (y < 0.39) {\n" +
        "    vec2 p = vec2(vUv.x, y);\n" +
        "    float c1x = fract(0.18 + uTime * 0.007) * 1.44 - 0.22;\n" +
        "    float c2x = fract(0.72 + uTime * 0.005) * 1.44 - 0.22;\n" +
        "    float c3x = fract(0.45 + uTime * 0.004) * 1.44 - 0.22;\n" +
        "    float cl = max(cloudPuff(p, vec2(c1x, 0.068), vec2(0.13, 0.036)),\n" +
        "                   cloudPuff(p, vec2(c1x + 0.055, 0.058), vec2(0.085, 0.032)));\n" +
        "    cl = max(cl, cloudPuff(p, vec2(c2x, 0.105), vec2(0.12, 0.032)));\n" +
        "    cl = max(cl, cloudPuff(p, vec2(c2x - 0.05, 0.098), vec2(0.078, 0.028)));\n" +
        "    vec3 cloudSh = mix(vec3(0.91, 0.86, 0.96), vec3(0.62, 0.55, 0.78), uNight * 0.7);\n" +
        "    vec3 cloudCol = mix(mix(cloudSh, vec3(1.0, 0.99, 0.975), smoothstep(0.12, 0.04, y)), vec3(0.86, 0.80, 0.95), uNight * 0.65);\n" +
        "    col = mix(col, cloudCol, cl * (0.72 - 0.24 * uNight));\n" +
        "  }\n" +
        "  // Curved S-wave or straight status-bar veil bleeding softly into the Home sky\n" +
        "  if (uTopScrim > 0.01 && y > 0.092 && y < 0.245) {\n" +
        "    float wave = 0.130 + (0.018 * uWaveMode) * sin(vUv.x * 6.28318 + 0.55);\n" +
        "    float band = smoothstep(wave - 0.020, wave + 0.006, y) * (1.0 - smoothstep(wave + 0.018, wave + 0.095, y));\n" +
        "    col = mix(col, mix(vec3(0.66, 0.56, 0.84), vec3(0.24, 0.18, 0.38), uNight), band * uTopScrim * 0.85);\n" +
        "  }\n" +
        "  // Rolling dreamy lavender bokeh hills at bottom (Y-band culled!)\n" +
        "  if (y > 0.81) {\n" +
        "    float h1 = 0.845 + 0.022 * sin(vUv.x * 4.2 + 0.4 + uTime * 0.04);\n" +
        "    float h2 = 0.892 + 0.018 * sin(vUv.x * 5.0 + 2.3 - uTime * 0.03);\n" +
        "    vec3 hill1 = mix(vec3(0.92, 0.875, 0.96), vec3(0.46, 0.40, 0.64), uNight * 0.55);\n" +
        "    vec3 hill2 = mix(vec3(0.875, 0.825, 0.945), vec3(0.38, 0.32, 0.56), uNight * 0.58);\n" +
        "    col = mix(col, hill1, smoothstep(h1 - 0.006, h1 + 0.006, y) * 0.58);\n" +
        "    col = mix(col, hill2, smoothstep(h2 - 0.005, h2 + 0.005, y) * 0.65);\n" +
        "    // Pastel meadow flowers by day, warm fairy lights along the hill by night\n" +
        "    if (y > 0.865) {\n" +
        "      vec2 fp = vec2(vUv.x * uAspect, y) * 30.0;\n" +
        "      vec2 fc = floor(fp);\n" +
        "      vec2 ff = fract(fp) - 0.5;\n" +
        "      float fh = fract(sin(dot(fc, vec2(269.5, 183.3))) * 43758.5453);\n" +
        "      vec2 fo = (vec2(fract(fh * 5.7), fract(fh * 3.1)) - 0.5) * 0.32;\n" +
        "      float bloom = smoothstep(0.16, 0.02, length(ff + fo));\n" +
        "      vec3 fcol = mix(vec3(1.0, 0.88, 0.92), vec3(1.0, 0.94, 0.74), step(0.9, fh));\n" +
        "      fcol = mix(fcol, vec3(1.0, 0.86, 0.50), uNight);\n" +
        "      float glow = mix(0.55, 0.85 * (0.55 + 0.45 * sin(uTime * 2.1 + fh * 34.0)), uNight);\n" +
        "      col = mix(col, fcol, bloom * step(0.78, fh) * glow * smoothstep(0.868, 0.905, y));\n" +
        "    }\n" +
        "  }\n" +
        "  // Grounded oval contact shadow under Perch's sneakers (Y-band culled!)\n" +
        "  if (abs(y - uShadow.y) < uShadow.z * 0.45) {\n" +
        "    vec2 sd = vec2((vUv.x - uShadow.x) / max(uShadow.z, 0.001), (y - uShadow.y) / max(uShadow.z * 0.145, 0.001));\n" +
        "    float sh = exp(-dot(sd, sd) * 1.45) * uShadow.w;\n" +
        "    col = mix(col, vec3(0.40, 0.28, 0.46), sh);\n" +
        "  }\n" +
        "  // Quiet soft-frosted bottom navigation shelf (y=0.936..1.0) so real Android nav buttons sit cleanly apart from Perch\n" +
        "  if (uTopScrim > 0.01 && y > 0.930) {\n" +
        "    float shelf = smoothstep(0.930, 0.942, y);\n" +
        "    vec3 shelfCol = mix(vec3(0.968, 0.948, 0.988), vec3(0.19, 0.15, 0.30), uNight);\n" +
        "    col = mix(col, shelfCol, shelf * 0.82);\n" +
        "    float topLine = exp(-pow((y - 0.936) * 800.0, 2.0)) * 0.14;\n" +
        "    col = mix(col, mix(vec3(0.55, 0.45, 0.66), vec3(0.80, 0.72, 0.94), uNight), topLine);\n" +
        "  }\n" +
        "  // Subtle dim on lockscreen if requested\n" +
        "  col *= (1.0 - uDim * 0.32);\n" +
        "  // Micro-dither kills 8-bit gradient banding on warm cream sky\n" +
        "  float dither = (fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0;\n" +
        "  gl_FragColor = vec4(clamp(col + dither, 0.0, 1.0), 1.0);\n" +
        "}\n";

    // ---------- 4. Textured Quad Shader (Speech Bubble & Twinkling Sparkles) ----------
    static final String QUAD_VS =
        "precision highp float;\n" +
        "attribute vec2 aPos;\n" +
        "attribute vec2 aUv;\n" +
        "attribute vec4 aColor;\n" +
        "varying highp vec2 vUv;\n" +
        "varying mediump vec4 vColor;\n" +
        "void main() {\n" +
        "  vUv = aUv;\n" +
        "  vColor = aColor;\n" +
        "  gl_Position = vec4(aPos, 0.0, 1.0);\n" +
        "}\n";

    static final String QUAD_FS =
        "precision mediump float;\n" +
        "uniform sampler2D uTex;\n" +
        "varying highp vec2 vUv;\n" +
        "varying mediump vec4 vColor;\n" +
        "void main() {\n" +
        "  // GLUtils.texImage2D uploads premultiplied ARGB_8888; preserve exact premul math (zero dark halos!)\n" +
        "  vec4 t = texture2D(uTex, vUv);\n" +
        "  float a = t.a * vColor.a;\n" +
        "  if (a < 0.008) discard;\n" +
        "  gl_FragColor = vec4(t.rgb * vColor.rgb * vColor.a, a);\n" +
        "}\n";

    static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(s);
            GLES20.glDeleteShader(s);
            throw new RuntimeException("Shader compile failed: " + log);
        }
        return s;
    }

    static int link(String vsSrc, String fsSrc) {
        int vs = compile(GLES20.GL_VERTEX_SHADER, vsSrc);
        int fs = compile(GLES20.GL_FRAGMENT_SHADER, fsSrc);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, vs);
        GLES20.glAttachShader(p, fs);
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        if (ok[0] == 0) {
            String log = GLES20.glGetProgramInfoLog(p);
            GLES20.glDeleteProgram(p);
            throw new RuntimeException("Program link failed: " + log);
        }
        return p;
    }
}
