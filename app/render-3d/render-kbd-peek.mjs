/**
 * render-kbd-peek.mjs — Perch 3.5: Renders 6 crisp 2x-supersampled 3D frames per character
 * peeking BEHIND the keyboard wall with BOTH full articulated 3D hands raised clearly above
 * the keyboard top border — including alternating LEFT/RIGHT custom typing tap poses!
 *
 * Usage:
 *   node seamless-work/render-3d/render-kbd-peek.mjs shared/companion.vrm companion
 *   node seamless-work/render-3d/render-kbd-peek.mjs shared/candidates/AvatarSample_A.vrm avatar_a
 */
import { GLTFLoader } from '../../shared/viewer/node_modules/three/examples/jsm/loaders/GLTFLoader.js'
import { VRMLoaderPlugin } from '../../shared/viewer/node_modules/@pixiv/three-vrm/lib/three-vrm.module.js'
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { Vector3 } from '../../shared/viewer/node_modules/three/build/three.module.js'
import { PNG } from '../../shared/viewer/node_modules/pngjs/lib/png.js'
import jpeg from '../../shared/viewer/node_modules/jpeg-js/index.js'

globalThis.self = globalThis
globalThis.createImageBitmap = async blob => {
  const b = Buffer.from(await blob.arrayBuffer())
  return b[0] === 137 ? PNG.sync.read(b) : jpeg.decode(b)
}

const VRM_PATH = process.argv[2] || 'shared/companion.vrm'
const PREFIX = process.argv[3] || 'companion'
const OUT_DIR = 'seamless-work/assets'
mkdirSync(OUT_DIR, { recursive: true })

const loader = new GLTFLoader().register(p => new VRMLoaderPlugin(p))
const { userData: { vrm: v } } = await loader.parseAsync(readFileSync(VRM_PATH).buffer, '')
const isVrm0 = String(v.meta?.metaVersion || '') === '0'
if (isVrm0) {
  v.scene.rotation.y = Math.PI
  console.log('VRM 0.x detected — rotated scene 180° around Y to face +Z')
}
const bone = n => v.humanoid.getNormalizedBoneNode(n)

// Slightly taller frame (460x180 RGBA -> 230x90 dp on RMX1941) so full curled hands + smiling face show clearly!
const OW = 460, OH = 180, SS = 2
const W = OW * SS, H = OH * SS

function setFinger(side, f, c1, c2, c3, sp = 0) {
  const sgn = side === 'left' ? 1 : -1
  const p = bone(`${side}${f}Proximal`)
  const m = bone(`${side}${f}Intermediate`)
  const d = bone(`${side}${f}Distal`)
  if (p) p.rotation.set(0, sgn * sp, sgn * c1)
  if (m) m.rotation.set(0, 0, sgn * c2)
  if (d) d.rotation.set(0, 0, sgn * c3)
}

function setHandTyping(side, state) {
  // state: 'rest' | 'tap' | 'lift'
  const sgn = side === 'left' ? 1 : -1
  if (state === 'tap') {
    // Index & Middle reach straight down pressing a key; Ring & Little stay softly curled!
    setFinger(side, 'Index',  0.22, 0.42, 0.35,  0.05)
    setFinger(side, 'Middle', 0.38, 0.58, 0.42,  0.01)
    setFinger(side, 'Ring',   0.78, 0.92, 0.58, -0.04)
    setFinger(side, 'Little', 0.85, 0.95, 0.58, -0.09)
  } else if (state === 'lift') {
    // Slight anticipation poise right before next tap
    setFinger(side, 'Index',  0.42, 0.52, 0.32,  0.08)
    setFinger(side, 'Middle', 0.48, 0.60, 0.36,  0.02)
    setFinger(side, 'Ring',   0.62, 0.72, 0.44, -0.04)
    setFinger(side, 'Little', 0.68, 0.74, 0.42, -0.09)
  } else {
    // Relaxed curved rest gripping keyboard edge
    setFinger(side, 'Index',  0.52, 0.68, 0.44,  0.08)
    setFinger(side, 'Middle', 0.60, 0.76, 0.46,  0.01)
    setFinger(side, 'Ring',   0.66, 0.80, 0.48, -0.05)
    setFinger(side, 'Little', 0.70, 0.78, 0.45, -0.10)
  }
  const t1 = bone(`${side}ThumbMetacarpal`)
  const t2 = bone(`${side}ThumbProximal`)
  const t3 = bone(`${side}ThumbDistal`)
  if (t1) t1.rotation.set(0.20, -sgn * 0.35, sgn * 0.18)
  if (t2) t2.rotation.set(0.22, 0, sgn * 0.12)
  if (t3) t3.rotation.set(0.22, 0, 0)
}

function setExpr(name, val) {
  try { v.expressionManager.setValue(name, val) } catch {}
}

function poseBehindWall(mode) {
  v.humanoid.resetNormalizedPose()
  v.expressionManager.resetValues()

  if (mode === 'blink') {
    setExpr('blink', 1.0); setExpr('happy', 0.25)
  } else if (mode === 'happy') {
    setExpr('happy', 0.90)
  } else if (mode === 'curious') {
    setExpr('relaxed', 0.55); setExpr('lookUp', 0.18)
  } else if (mode === 'type_l' || mode === 'type_r') {
    setExpr('happy', 0.38); setExpr('relaxed', 0.22); setExpr('lookDown', 0.22)
  } else {
    setExpr('happy', 0.30); setExpr('relaxed', 0.15)
  }

  const spine = bone('spine'), chest = bone('chest'), neck = bone('neck'), head = bone('head')
  const lUA = bone('leftUpperArm'), lLA = bone('leftLowerArm'), lH = bone('leftHand')
  const rUA = bone('rightUpperArm'), rLA = bone('rightLowerArm'), rH = bone('rightHand')

  const headYaw = mode === 'type_l' ? 0.10 : mode === 'type_r' ? -0.10 : mode === 'curious' ? 0.08 : mode === 'happy' ? -0.05 : 0
  const headRoll = mode === 'type_l' ? -0.05 : mode === 'type_r' ? 0.05 : mode === 'curious' ? 0.09 : mode === 'happy' ? -0.04 : 0
  const headPitch = mode === 'type_l' || mode === 'type_r' ? -0.04 : -0.15
  if (spine) spine.rotation.set(0.14, 0, mode === 'curious' ? 0.03 : 0)
  if (chest) chest.rotation.set(0.10, mode === 'curious' ? -0.05 : 0, 0)
  if (neck) neck.rotation.set(-0.08, headYaw * 0.35, headRoll * 0.3)
  if (head) head.rotation.set(headPitch, headYaw, headRoll)

  // Raised arms & wrists clearly visible right beside her face above Gboard's border!
  const lLift = mode === 'type_l' ? -0.11 : (mode === 'type_r' ? 0.01 : -0.02)
  const rLift = mode === 'type_r' ? -0.11 : (mode === 'type_l' ? 0.01 : -0.02)
  const vrm0ArmOff = isVrm0 ? 0.74 : 0.0
  if (lUA) lUA.rotation.set(0.88 + lLift + vrm0ArmOff, 0.0, -0.18)
  if (lLA) lLA.rotation.set(0.0, 0.0, 2.02)
  if (lH) lH.rotation.set(mode === 'type_l' ? 0.36 : 0.14, -0.38, -1.06)

  if (rUA) rUA.rotation.set(0.88 + rLift + vrm0ArmOff, 0.0, 0.18)
  if (rLA) rLA.rotation.set(0.0, 0.0, -2.02)
  if (rH) rH.rotation.set(mode === 'type_r' ? 0.36 : 0.14, 0.38, 1.06)

  setHandTyping('left', mode === 'type_l' ? 'tap' : (mode === 'type_r' ? 'lift' : 'rest'))
  setHandTyping('right', mode === 'type_r' ? 'tap' : (mode === 'type_l' ? 'lift' : 'rest'))
}

function renderFrame(outName, mode) {
  poseBehindWall(mode)
  v.update(0)
  v.scene.updateMatrixWorld(true)

  const headPos = new Vector3()
  bone('head').getWorldPosition(headPos)
  const lHandPos = new Vector3(), rHandPos = new Vector3()
  bone('leftHand').getWorldPosition(lHandPos)
  bone('rightHand').getWorldPosition(rHandPos)

  // Lower wall line slightly so smiling mouth, chin, AND full articulated hands/fingers sit ABOVE the keyboard!
  const wallY = headPos.y - 0.036
  const topY = headPos.y + 0.250
  const botCutY = wallY - 0.015

  const spanX = Math.max(0.64, Math.abs(lHandPos.x - rHandPos.x) + 0.28)
  const midX = headPos.x
  const scale = Math.min((H * 0.90) / (topY - botCutY), (W * 0.90) / spanX)
  const ledgeScreenY = H - 6

  const img = new PNG({ width: W, height: H })
  const zbuf = new Float32Array(W * H).fill(-1e6)
  const lx = 0.35, ly = 0.55, lz = 0.76
  const meshes = []

  v.scene.traverse(o => {
    if (!o.isSkinnedMesh) return
    const mats = Array.isArray(o.material) ? o.material : [o.material]
    const primGroups = o.geometry.groups && o.geometry.groups.length > 0 ? o.geometry.groups : [{ start: 0, count: o.geometry.index.count, materialIndex: 0 }]
    o.skeleton.update()
    const g = o.geometry, uv = g.attributes.uv
    const raw = []
    for (let i = 0; i < uv.count; i++) {
      const p = o.getVertexPosition(i, new Vector3()).applyMatrix4(o.matrixWorld)
      raw.push({ x: p.x, y: p.y, z: p.z, u: uv.getX(i), v: uv.getY(i) })
    }
    for (const grp of primGroups) {
      const mat = mats[grp.materialIndex || 0] || mats[0]
      if (!mat || mat.isOutline || /outline/i.test(mat.name || '')) continue
      const tex = mat.map?.image
      if (!tex || !tex.data) continue
      const isHair = /hair/i.test(o.name) || /hair/i.test(mat.name || '')
      const isSkin = /face|body|skin/i.test(mat.name || '')
      const isBody = /body/i.test(o.name) || /body/i.test(mat.name || '')
      const isMask = mat.alphaTest > 0 || mat.transparent || /eye|hair|eyelash|brow|eyeline/i.test(mat.name || '')
      meshes.push({ raw, idx: g.index.array, start: grp.start, count: grp.count, tex, isHair, isSkin, isBody, isMask })
    }
  })

  for (const m of meshes) {
    const pts = m.raw.map(r => ({
      x: W / 2 + (r.x - midX) * scale,
      y: ledgeScreenY - (r.y - wallY) * scale,
      z: r.z, u: r.u, v: r.v,
    }))
    const { idx, start, count, tex, isHair, isSkin, isBody, isMask } = m
    for (let i = start; i < start + count; i += 3) {
      const a = pts[idx[i]], b = pts[idx[i + 1]], c = pts[idx[i + 2]]
      const ra = m.raw[idx[i]], rb = m.raw[idx[i + 1]], rc = m.raw[idx[i + 2]]
      if (Math.max(ra.y, rb.y, rc.y) < botCutY - 0.06) continue
      const avgZ = (ra.z + rb.z + rc.z) / 3
      const avgX = (ra.x + rb.x + rc.x) / 3
      const isForearmHand = isBody && avgZ > headPos.z + 0.04 && Math.abs(avgX - midX) > 0.05

      const dx = b.x - a.x, dy = b.y - a.y, ex = c.x - a.x, ey = c.y - a.y, d = dx * ey - dy * ex
      if (Math.abs(d) < 1e-7) continue
      const ux = rb.x - ra.x, uy = rb.y - ra.y, uz = rb.z - ra.z
      const vx = rc.x - ra.x, vy = rc.y - ra.y, vz = rc.z - ra.z
      let nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx
      if (nz < 0) { nx = -nx; ny = -ny; nz = -nz }
      const nlen = Math.hypot(nx, ny, nz) || 1
      nx /= nlen; ny /= nlen; nz /= nlen

      const ndotl = Math.max(0, nx * lx + ny * ly + nz * lz)
      const s = ndotl * ndotl * (3 - 2 * ndotl)
      const cel = (isSkin ? 0.94 : 0.89) + 0.13 * s
      const rim = Math.pow(Math.max(0, 1 - nz), 3.0) * 0.10
      const sr = cel + rim * 0.92, sg = cel * (isSkin ? 0.99 : 0.98) + rim * 0.86, sb = cel * 1.01 + rim * 1.15

      const x0 = Math.max(0, Math.floor(Math.min(a.x, b.x, c.x)))
      const x1 = Math.min(W, Math.ceil(Math.max(a.x, b.x, c.x)))
      const y0 = Math.max(0, Math.floor(Math.min(a.y, b.y, c.y)))
      const y1 = Math.min(H, Math.ceil(Math.min(ledgeScreenY, Math.max(a.y, b.y, c.y))))
      for (let y = y0; y < y1; y++) {
        for (let x = x0; x < x1; x++) {
          const j = ((x - a.x) * ey - (y - a.y) * ex) / d
          const k = ((y - a.y) * dx - (x - a.x) * dy) / d
          const l = 1 - j - k
          if (j < 0 || k < 0 || l < 0) continue
          const u = l * a.u + j * b.u + k * c.u
          const wv = l * a.v + j * b.v + k * c.v
          const tx = Math.floor(u * tex.width + tex.width * 8) % tex.width
          const ty = Math.floor(wv * tex.height + tex.height * 8) % tex.height
          const off = 4 * (tx + tex.width * ty)
          const ta = tex.data[off + 3]
          if (isMask && ta < 90) continue
          const h = l * a.z + j * b.z + k * c.z + (isHair ? 0.002 : 0) + (isForearmHand ? 0.014 : 0)
          const t = y * W + x
          if (h <= zbuf[t]) continue
          let r = tex.data[off], g = tex.data[off + 1], bl = tex.data[off + 2]
          if (!isSkin && r > 225 && g > 225 && bl > 225) { r *= 0.96; g *= 0.95; bl *= 0.99 }
          zbuf[t] = h
          img.data[t * 4] = Math.min(255, r * sr)
          img.data[t * 4 + 1] = Math.min(255, g * sg)
          img.data[t * 4 + 2] = Math.min(255, bl * sb)
          img.data[t * 4 + 3] = 255
        }
      }
    }
  }

  // Crisp subtle warm-plum silhouette outline (#563B52)
  const ink = new Uint8Array(W * H)
  const rad = 3
  for (let y = rad; y < H - rad; y++) {
    for (let x = rad; x < W - rad; x++) {
      const t = y * W + x
      if (img.data[t * 4 + 3] > 0) continue
      let hit = 0
      for (let dy = -rad; dy <= rad && !hit; dy++) {
        for (let dx = -rad; dx <= rad; dx++) {
          if (dx * dx + dy * dy <= rad * rad && img.data[((y + dy) * W + (x + dx)) * 4 + 3] > 0) { hit = 1; break }
        }
      }
      if (hit) ink[t] = 1
    }
  }
  for (let i = 0; i < W * H; i++) {
    if (ink[i]) {
      img.data[i * 4] = 0x56; img.data[i * 4 + 1] = 0x3b; img.data[i * 4 + 2] = 0x52; img.data[i * 4 + 3] = 230
    }
  }

  // 2x box downsample -> 460x180 RGBA
  const out = new PNG({ width: OW, height: OH })
  for (let y = 0; y < OH; y++) {
    for (let x = 0; x < OW; x++) {
      let n = 0, r = 0, g = 0, b = 0, aSum = 0
      for (let dy = 0; dy < SS; dy++) {
        for (let dx = 0; dx < SS; dx++) {
          const j = ((y * SS + dy) * W + (x * SS + dx)) * 4
          const al = img.data[j + 3]
          if (al) { n++; aSum += al; r += img.data[j]; g += img.data[j + 1]; b += img.data[j + 2] }
        }
      }
      const oi = (y * OW + x) * 4
      if (n > 0) out.data.set([r / n, g / n, b / n, aSum / (SS * SS)], oi)
    }
  }
  const dest = `${OUT_DIR}/kbd_${PREFIX}_${outName}.png`
  writeFileSync(dest, PNG.sync.write(out))
  console.log('WROTE', dest, `${readFileSync(dest).length} B`)
}

renderFrame('idle', 'idle')
renderFrame('blink', 'blink')
renderFrame('type_l', 'type_l')
renderFrame('type_r', 'type_r')
renderFrame('happy', 'happy')
renderFrame('curious', 'curious')
