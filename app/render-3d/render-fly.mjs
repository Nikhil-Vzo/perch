/**
 * render-fly.mjs — Renders tightly cropped 2x-supersampled cel-shaded flying pose sprites
 * for both characters (Default + AvatarSample A) with zero wasted whitespace.
 *
 * Usage:
 *   node seamless-work/render-3d/render-fly.mjs shared/companion.vrm fly_companion
 *   node seamless-work/render-3d/render-fly.mjs shared/candidates/AvatarSample_A.vrm fly_avatar_a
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
const OUT_NAME = process.argv[3] || 'fly_companion'
const OUT_DIR = 'seamless-work/assets'
mkdirSync(OUT_DIR, { recursive: true })

const loader = new GLTFLoader().register(p => new VRMLoaderPlugin(p))
const { userData: { vrm: v } } = await loader.parseAsync(readFileSync(VRM_PATH).buffer, '')
const isVrm0 = String(v.meta?.metaVersion || '') === '0'
if (isVrm0) v.scene.rotation.y = Math.PI
const bone = n => v.humanoid.getNormalizedBoneNode(n)

function setExpr(name, val) { try { v.expressionManager.setValue(name, val) } catch {} }
function setFinger(side, f, c1, c2, c3) {
  const sgn = side === 'left' ? 1 : -1
  const p = bone(`${side}${f}Proximal`), m = bone(`${side}${f}Intermediate`), d = bone(`${side}${f}Distal`)
  if (p) p.rotation.set(0, 0, sgn * c1)
  if (m) m.rotation.set(0, 0, sgn * c2)
  if (d) d.rotation.set(0, 0, sgn * c3)
}

v.humanoid.resetNormalizedPose()
v.expressionManager.resetValues()
setExpr('happy', 1.0)
setExpr('oh', 0.25)

const vrm0ArmOff = isVrm0 ? 0.65 : 0.0
const sgn = isVrm0 ? -1 : 1
// Graceful soaring pose (VRM 1.0 vs VRM 0.x normalized axis sign)
bone('spine')?.rotation.set(0.14 * sgn, -0.06, 0.05 * sgn)
bone('chest')?.rotation.set(0.10 * sgn, -0.04, 0.04 * sgn)
bone('head')?.rotation.set(-0.18 * sgn, 0.08, -0.06 * sgn)
bone('leftUpperArm')?.rotation.set(0.10 * sgn, -0.16 * sgn, -0.68 * sgn)
bone('leftLowerArm')?.rotation.set(0, 0.14 * sgn, 0.18 * sgn)
bone('rightUpperArm')?.rotation.set(0.10 * sgn, 0.16 * sgn, 0.68 * sgn)
bone('rightLowerArm')?.rotation.set(0, -0.14 * sgn, -0.18 * sgn)
bone('leftUpperLeg')?.rotation.set(-0.16 * sgn, 0.04, 0.10 * sgn)
bone('leftLowerLeg')?.rotation.set(0.55 * sgn, 0, 0)
bone('rightUpperLeg')?.rotation.set(0.10 * sgn, -0.04, -0.08 * sgn)
bone('rightLowerLeg')?.rotation.set(0.28 * sgn, 0, 0)
for (const side of ['left', 'right']) {
  for (const f of ['Index', 'Middle', 'Ring', 'Little']) setFinger(side, f, 0.08 * sgn, 0.10 * sgn, 0.08 * sgn)
}

v.update(0)
v.scene.updateMatrixWorld(true)

const meshes = []
let minX = 1e9, maxX = -1e9, minY = 1e9, maxY = -1e9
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
    if (p.x < minX) minX = p.x; if (p.x > maxX) maxX = p.x
    if (p.y < minY) minY = p.y; if (p.y > maxY) maxY = p.y
  }
  for (const grp of primGroups) {
    const mat = mats[grp.materialIndex || 0] || mats[0]
    if (!mat || mat.isOutline || /outline/i.test(mat.name || '')) continue
    const tex = mat.map?.image
    if (!tex || !tex.data) continue
    const isHair = /hair/i.test(o.name) || /hair/i.test(mat.name || '')
    const isSkin = /face|body|skin/i.test(mat.name || '')
    const isMask = mat.alphaTest > 0 || mat.transparent || /eye|hair|eyelash|brow|eyeline/i.test(mat.name || '')
    meshes.push({ raw, idx: g.index.array, start: grp.start, count: grp.count, tex, isHair, isSkin, isMask })
  }
})

const OW = 260, OH = 340, SS = 2
const W = OW * SS, H = OH * SS
const pad = 0.06
const spanX = (maxX - minX) * (1 + pad * 2)
const spanY = (maxY - minY) * (1 + pad * 2)
const scale = Math.min(W / spanX, H / spanY)
const midX = (minX + maxX) * 0.5
const midY = (minY + maxY) * 0.5

const img = new PNG({ width: W, height: H })
const zbuf = new Float32Array(W * H).fill(-1e6)
const lx = 0.35, ly = 0.55, lz = 0.76

for (const m of meshes) {
  const pts = m.raw.map(r => ({
    x: W * 0.5 + (r.x - midX) * scale,
    y: H * 0.5 - (r.y - midY) * scale,
    z: r.z, u: r.u, v: r.v
  }))
  const { idx, start, count, tex, isHair, isSkin, isMask } = m
  for (let i = start; i < start + count; i += 3) {
    const a = pts[idx[i]], b = pts[idx[i + 1]], c = pts[idx[i + 2]]
    const ra = m.raw[idx[i]], rb = m.raw[idx[i + 1]], rc = m.raw[idx[i + 2]]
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
    const cel = (isSkin ? 0.94 : 0.90) + 0.12 * s
    const rim = Math.pow(Math.max(0, 1 - nz), 3.0) * 0.12
    const sr = cel + rim * 0.92, sg = cel * (isSkin ? 0.99 : 0.98) + rim * 0.86, sb = cel * 1.01 + rim * 1.15

    const x0 = Math.max(0, Math.floor(Math.min(a.x, b.x, c.x)))
    const x1 = Math.min(W, Math.ceil(Math.max(a.x, b.x, c.x)))
    const y0 = Math.max(0, Math.floor(Math.min(a.y, b.y, c.y)))
    const y1 = Math.min(H, Math.ceil(Math.max(a.y, b.y, c.y)))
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
        if (isMask && tex.data[off + 3] < 90) continue
        const h = l * a.z + j * b.z + k * c.z + (isHair ? 0.002 : 0)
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

// Warm plum silhouette outline (#563B52)
const ink = new Uint8Array(W * H)
const rad = 2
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
  if (ink[i]) { img.data[i * 4] = 0x56; img.data[i * 4 + 1] = 0x3b; img.data[i * 4 + 2] = 0x52; img.data[i * 4 + 3] = 230 }
}

// 2x downsample + tight alpha crop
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
const dest = `${OUT_DIR}/${OUT_NAME}.png`
writeFileSync(dest, PNG.sync.write(out))
console.log('WROTE', dest, `${readFileSync(dest).length} B`)
