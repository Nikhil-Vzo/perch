/**
 * export-p3d.mjs — Exports shared/companion.vrm (pixiv VRM1_Constraint_Twist_Sample v1.0.1)
 * into compact, GLES 2.0-ready binary assets for Perch 3.0 on Realme C2 (PowerVR GE8320):
 *   - seamless-work/assets/perch3d/perch.p3d   (normalized bones, Body/Face/Hair meshes, sparse morphs, hair springs)
 *   - seamless-work/assets/perch3d/atlas.png   (1024x1024 opaque atlas, 12 textures, 4px bleed padding)
 *   - seamless-work/assets/perch3d/hair.png    (256x512 repeating-U texture for Hair_00_HAIR)
 *   - seamless-work/assets/perch3d/ATTRIBUTION.txt
 *
 * Run from repo root: node seamless-work/render-3d/export-p3d.mjs
 */
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { resolve } from 'node:path'
import { PNG } from '../../shared/viewer/node_modules/pngjs/lib/png.js'
import jpeg from '../../shared/viewer/node_modules/jpeg-js/index.js'

const ROOT = resolve('.')
const VRM_PATH = resolve(ROOT, 'shared/companion.vrm')
const OUT_DIR = resolve(ROOT, 'seamless-work/assets/perch3d')
mkdirSync(OUT_DIR, { recursive: true })

const buf = readFileSync(VRM_PATH)
if (buf.toString('ascii', 0, 4) !== 'glTF') throw new Error('Not a GLB/VRM file')
const jsonLen = buf.readUInt32LE(12)
const json = JSON.parse(buf.toString('utf8', 20, 20 + jsonLen))
const binStart = 20 + jsonLen + 8

const COMP_INFO = {
  5120: { size: 1, read: (o) => buf.readInt8(o) },
  5121: { size: 1, read: (o) => buf.readUInt8(o) },
  5122: { size: 2, read: (o) => buf.readInt16LE(o) },
  5123: { size: 2, read: (o) => buf.readUInt16LE(o) },
  5125: { size: 4, read: (o) => buf.readUInt32LE(o) },
  5126: { size: 4, read: (o) => buf.readFloatLE(o) },
}
const TYPE_COUNT = { SCALAR: 1, VEC2: 2, VEC3: 3, VEC4: 4, MAT4: 16 }

function readAccessor(idx) {
  const acc = json.accessors[idx]
  const cc = TYPE_COUNT[acc.type]
  const total = acc.count * cc
  const out = new Float32Array(total)

  if (acc.bufferView !== undefined) {
    const bv = json.bufferViews[acc.bufferView]
    const info = COMP_INFO[acc.componentType]
    const stride = bv.byteStride || info.size * cc
    const baseOff = binStart + (bv.byteOffset || 0) + (acc.byteOffset || 0)
    for (let i = 0; i < acc.count; i++) {
      const o = baseOff + i * stride
      for (let c = 0; c < cc; c++) out[i * cc + c] = info.read(o + c * info.size)
    }
  }
  if (acc.sparse) {
    const sp = acc.sparse
    const ibv = json.bufferViews[sp.indices.bufferView]
    const iInfo = COMP_INFO[sp.indices.componentType]
    const iBase = binStart + (ibv.byteOffset || 0) + (sp.indices.byteOffset || 0)
    const vbv = json.bufferViews[sp.values.bufferView]
    const vInfo = COMP_INFO[acc.componentType]
    const vBase = binStart + (vbv.byteOffset || 0) + (sp.values.byteOffset || 0)
    for (let i = 0; i < sp.count; i++) {
      const vi = iInfo.read(iBase + i * iInfo.size)
      for (let c = 0; c < cc; c++) {
        out[vi * cc + c] = vInfo.read(vBase + (i * cc + c) * vInfo.size)
      }
    }
  }
  return out
}

function readImage(texIdx) {
  const im = json.images[json.textures[texIdx].source]
  const bv = json.bufferViews[im.bufferView]
  const slice = buf.subarray(binStart + (bv.byteOffset || 0), binStart + (bv.byteOffset || 0) + bv.byteLength)
  return slice[0] === 137 ? PNG.sync.read(slice) : jpeg.decode(slice, { useTArray: true })
}

// Compute world rest positions of every glTF node using TRS hierarchy
function mat4Identity() {
  return new Float32Array([1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1])
}
function mat4Mul(a, b) {
  const o = new Float32Array(16)
  for (let c = 0; c < 4; c++) {
    for (let r = 0; r < 4; r++) {
      o[c * 4 + r] =
        a[0 * 4 + r] * b[c * 4 + 0] +
        a[1 * 4 + r] * b[c * 4 + 1] +
        a[2 * 4 + r] * b[c * 4 + 2] +
        a[3 * 4 + r] * b[c * 4 + 3]
    }
  }
  return o
}
function mat4FromTRS(t, q, s) {
  const tx = t ? t[0] : 0, ty = t ? t[1] : 0, tz = t ? t[2] : 0
  const x = q ? q[0] : 0, y = q ? q[1] : 0, z = q ? q[2] : 0, w = q ? q[3] : 1
  const sx = s ? s[0] : 1, sy = s ? s[1] : 1, sz = s ? s[2] : 1
  const x2 = x + x, y2 = y + y, z2 = z + z
  const xx = x * x2, xy = x * y2, xz = x * z2
  const yy = y * y2, yz = y * z2, zz = z * z2
  const wx = w * x2, wy = w * y2, wz = w * z2
  return new Float32Array([
    (1 - (yy + zz)) * sx, (xy + wz) * sx, (xz - wy) * sx, 0,
    (xy - wz) * sy, (1 - (xx + zz)) * sy, (yz + wx) * sy, 0,
    (xz + wy) * sz, (yz - wx) * sz, (1 - (xx + yy)) * sz, 0,
    tx, ty, tz, 1,
  ])
}

const nodeCount = json.nodes.length
const parentOf = new Int32Array(nodeCount).fill(-1)
const nodeIdxByName = new Map()
for (let i = 0; i < nodeCount; i++) {
  nodeIdxByName.set(json.nodes[i].name, i)
  for (const ch of json.nodes[i].children || []) parentOf[ch] = i
}
const nodeWorld = new Array(nodeCount)
function getWorld(i) {
  if (nodeWorld[i]) return nodeWorld[i]
  const n = json.nodes[i]
  const local = mat4FromTRS(n.translation, n.rotation, n.scale)
  nodeWorld[i] = parentOf[i] >= 0 ? mat4Mul(getWorld(parentOf[i]), local) : local
  return nodeWorld[i]
}
function nodePos(nameOrIdx) {
  const i = typeof nameOrIdx === 'string' ? nodeIdxByName.get(nameOrIdx) : nameOrIdx
  if (i === undefined || i < 0) throw new Error('Missing node: ' + nameOrIdx)
  const m = getWorld(i)
  return [m[12], m[13], m[14]]
}

// ---------- 1. Texture Atlas (1024x1024) + Hair Texture (256x512) ----------
function sampleBilinear(img, u, v) {
  const w = img.width, h = img.height
  const x = Math.max(0, Math.min(w - 1, u * (w - 1)))
  const y = Math.max(0, Math.min(h - 1, v * (h - 1)))
  const x0 = Math.floor(x), y0 = Math.floor(y)
  const x1 = Math.min(w - 1, x0 + 1), y1 = Math.min(h - 1, y0 + 1)
  const fx = x - x0, fy = y - y0
  const d = img.data
  const i00 = (y0 * w + x0) * 4, i10 = (y0 * w + x1) * 4
  const i01 = (y1 * w + x0) * 4, i11 = (y1 * w + x1) * 4
  const out = [0, 0, 0]
  for (let c = 0; c < 3; c++) {
    const a = d[i00 + c] * (1 - fx) + d[i10 + c] * fx
    const b = d[i01 + c] * (1 - fx) + d[i11 + c] * fx
    out[c] = a * (1 - fy) + b * fy
  }
  return out
}

// Area-averaged resize with optional source crop [u0,v0,u1,v1] and edge-clamped gutter padding
function blitPadded(dst, dstX, dstY, dstW, dstH, pad, src, crop = [0, 0, 1, 1]) {
  const iw = dstW - pad * 2
  const ih = dstH - pad * 2
  const [cu0, cv0, cu1, cv1] = crop
  const sw = src.width * (cu1 - cu0)
  const sh = src.height * (cv1 - cv0)
  const samplesX = Math.max(1, Math.min(4, Math.ceil(sw / iw)))
  const samplesY = Math.max(1, Math.min(4, Math.ceil(sh / ih)))

  for (let y = 0; y < dstH; y++) {
    const cy = Math.max(0, Math.min(ih - 1, y - pad))
    for (let x = 0; x < dstW; x++) {
      const cx = Math.max(0, Math.min(iw - 1, x - pad))
      let r = 0, g = 0, b = 0, n = 0
      for (let sy = 0; sy < samplesY; sy++) {
        const tv = cv0 + ((cy + (sy + 0.5) / samplesY) / ih) * (cv1 - cv0)
        for (let sx = 0; sx < samplesX; sx++) {
          const tu = cu0 + ((cx + (sx + 0.5) / samplesX) / iw) * (cu1 - cu0)
          const p = sampleBilinear(src, tu, tv)
          r += p[0]; g += p[1]; b += p[2]; n++
        }
      }
      const di = ((dstY + y) * dst.width + (dstX + x)) * 4
      dst.data[di] = Math.round(r / n)
      dst.data[di + 1] = Math.round(g / n)
      dst.data[di + 2] = Math.round(b / n)
      dst.data[di + 3] = 255
    }
  }
  return {
    u0: (dstX + pad) / dst.width,
    v0: (dstY + pad) / dst.height,
    u1: (dstX + pad + iw) / dst.width,
    v1: (dstY + pad + ih) / dst.height,
    cu0, cv0, cu1, cv1,
  }
}

const ATLAS_SIZE = 1024
const PAD = 4
const atlas = new PNG({ width: ATLAS_SIZE, height: ATLAS_SIZE })
const texByMatName = new Map()
for (const m of json.materials) {
  texByMatName.set(m.name, m.pbrMetallicRoughness.baseColorTexture.index)
}

const atlasLayout = {
  'Face_00_SKIN':        [0,   0,   512, 512, [0, 0, 1, 1]],
  'Body_00_SKIN':        [512, 0,   512, 512, [0, 0, 1, 1]],
  'Tops_01_CLOTH':       [0,   512, 256, 512, [0, 0, 1, 1]],
  'HairBack_00_HAIR':    [256, 512, 256, 256, [0, 0, 1, 1]],
  'Shoes_01_CLOTH':      [512, 512, 256, 256, [0, 0, 1, 1]],
  'FaceMouth_00_FACE':   [768, 512, 256, 256, [0, 0, 1, 1]],
  // Crop EyeIris_00 tightly around actual iris UVs [0.640..0.857]x[0.264..0.755] -> ~1:1 native anime iris!
  'EyeIris_00_EYE':      [256, 768, 256, 256, [0.60, 0.22, 0.90, 0.80]],
  'EyeWhite_00_EYE':     [512, 768, 256, 128, [0, 0, 1, 1]],
  'Bottoms_01_CLOTH':    [768, 768, 256, 128, [0, 0, 1, 1]],
  'FaceEyeline_00_FACE': [512, 896, 256, 64,  [0, 0, 1, 1]],
  'FaceBrow_00_FACE':    [512, 960, 256, 64,  [0, 0, 1, 1]],
  'EyeHighlight_00_EYE': [768, 896, 256, 128, [0, 0, 1, 1]],
}
const uvRects = {}
for (const [matName, [x, y, w, h, crop]] of Object.entries(atlasLayout)) {
  const src = readImage(texByMatName.get(matName))
  uvRects[matName] = blitPadded(atlas, x, y, w, h, PAD, src, crop)
}
const atlasPath = resolve(OUT_DIR, 'atlas.png')
writeFileSync(atlasPath, PNG.sync.write(atlas))

// Separate repeating-U Hair_00 texture (256x512, zero seam bleed for U up to 1.505!)
const hairSrc = readImage(texByMatName.get('Hair_00_HAIR'))
const hairTex = new PNG({ width: 256, height: 512 })
blitPadded(hairTex, 0, 0, 256, 512, 0, hairSrc, [0, 0, 1, 1])
const hairTexPath = resolve(OUT_DIR, 'hair.png')
writeFileSync(hairTexPath, PNG.sync.write(hairTex))

function remapUV(matName, u, v) {
  const r = uvRects[matName]
  if (!r) return [u, v]
  const su = Math.max(0, Math.min(1, (u - r.cu0) / (r.cu1 - r.cu0)))
  const sv = Math.max(0, Math.min(1, (v - r.cv0) / (r.cv1 - r.cv0)))
  return [r.u0 + su * (r.u1 - r.u0), r.v0 + sv * (r.v1 - r.v0)]
}

// ---------- 2. Normalized Bone Palettes (<= 30 bones each!) ----------
function avgNodePos(names) {
  let x = 0, y = 0, z = 0
  for (const nm of names) {
    const p = nodePos(nm)
    x += p[0]; y += p[1]; z += p[2]
  }
  const n = names.length
  return [x / n, y / n, z / n]
}

const BODY_BONES = [
  { name: 'Hips',       parent: -1, pos: nodePos('J_Bip_C_Hips') },
  { name: 'Spine',      parent: 0,  pos: nodePos('J_Bip_C_Spine') },
  { name: 'Chest',      parent: 1,  pos: nodePos('J_Bip_C_Chest') },
  { name: 'UpperChest', parent: 2,  pos: nodePos('J_Bip_C_UpperChest') },
  { name: 'Neck',       parent: 3,  pos: nodePos('J_Bip_C_Neck') },
  { name: 'Head',       parent: 4,  pos: nodePos('J_Bip_C_Head') },
  { name: 'L_Shoulder', parent: 3,  pos: nodePos('J_Bip_L_Shoulder') },
  { name: 'L_UpperArm', parent: 6,  pos: nodePos('J_Bip_L_UpperArm') },
  { name: 'L_LowerArm', parent: 7,  pos: nodePos('J_Bip_L_LowerArm') },
  { name: 'L_Hand',     parent: 8,  pos: nodePos('J_Bip_L_Hand') },
  { name: 'R_Shoulder', parent: 3,  pos: nodePos('J_Bip_R_Shoulder') },
  { name: 'R_UpperArm', parent: 10, pos: nodePos('J_Bip_R_UpperArm') },
  { name: 'R_LowerArm', parent: 11, pos: nodePos('J_Bip_R_LowerArm') },
  { name: 'R_Hand',     parent: 12, pos: nodePos('J_Bip_R_Hand') },
  { name: 'L_UpperLeg', parent: 0,  pos: nodePos('J_Bip_L_UpperLeg') },
  { name: 'L_LowerLeg', parent: 14, pos: nodePos('J_Bip_L_LowerLeg') },
  { name: 'L_Foot',     parent: 15, pos: nodePos('J_Bip_L_Foot') },
  { name: 'L_Toe',      parent: 16, pos: nodePos('J_Bip_L_ToeBase') },
  { name: 'R_UpperLeg', parent: 0,  pos: nodePos('J_Bip_R_UpperLeg') },
  { name: 'R_LowerLeg', parent: 18, pos: nodePos('J_Bip_R_LowerLeg') },
  { name: 'R_Foot',     parent: 19, pos: nodePos('J_Bip_R_Foot') },
  { name: 'R_Toe',      parent: 20, pos: nodePos('J_Bip_R_ToeBase') },
  { name: 'L_Hem',      parent: 0,  pos: avgNodePos(['J_Sec_L_TopsUpperLegFront', 'J_Sec_L_TopsUpperLegSide', 'J_Sec_L_TopsUpperLegBack']) },
  { name: 'R_Hem',      parent: 0,  pos: avgNodePos(['J_Sec_R_TopsUpperLegFront', 'J_Sec_R_TopsUpperLegSide', 'J_Sec_R_TopsUpperLegBack']) },
]
// Dedicated 16-bone hand skeletons (root=Hand -> 15 individual finger phalanges, 48 vec4s each!)
function makeHandBones(side) {
  const S = side
  return [
    { name: `${S}_Hand`,     parent: -1, pos: nodePos(`J_Bip_${S}_Hand`) },
    { name: `${S}_Thumb1`,   parent: 0,  pos: nodePos(`J_Bip_${S}_Thumb1`) },
    { name: `${S}_Thumb2`,   parent: 1,  pos: nodePos(`J_Bip_${S}_Thumb2`) },
    { name: `${S}_Thumb3`,   parent: 2,  pos: nodePos(`J_Bip_${S}_Thumb3`) },
    { name: `${S}_Index1`,   parent: 0,  pos: nodePos(`J_Bip_${S}_Index1`) },
    { name: `${S}_Index2`,   parent: 4,  pos: nodePos(`J_Bip_${S}_Index2`) },
    { name: `${S}_Index3`,   parent: 5,  pos: nodePos(`J_Bip_${S}_Index3`) },
    { name: `${S}_Middle1`,  parent: 0,  pos: nodePos(`J_Bip_${S}_Middle1`) },
    { name: `${S}_Middle2`,  parent: 7,  pos: nodePos(`J_Bip_${S}_Middle2`) },
    { name: `${S}_Middle3`,  parent: 8,  pos: nodePos(`J_Bip_${S}_Middle3`) },
    { name: `${S}_Ring1`,    parent: 0,  pos: nodePos(`J_Bip_${S}_Ring1`) },
    { name: `${S}_Ring2`,    parent: 10, pos: nodePos(`J_Bip_${S}_Ring2`) },
    { name: `${S}_Ring3`,    parent: 11, pos: nodePos(`J_Bip_${S}_Ring3`) },
    { name: `${S}_Little1`,  parent: 0,  pos: nodePos(`J_Bip_${S}_Little1`) },
    { name: `${S}_Little2`,  parent: 13, pos: nodePos(`J_Bip_${S}_Little2`) },
    { name: `${S}_Little3`,  parent: 14, pos: nodePos(`J_Bip_${S}_Little3`) },
  ]
}
const L_HAND_BONES = makeHandBones('L')
const R_HAND_BONES = makeHandBones('R')
const bodyBoneId = new Map(BODY_BONES.map((b, i) => [b.name, i]))
const L_FINGER_BASE = 24
const R_FINGER_BASE = 39
const FINGER_NAMES = [
  'Thumb1','Thumb2','Thumb3','Index1','Index2','Index3','Middle1','Middle2','Middle3',
  'Ring1','Ring2','Ring3','Little1','Little2','Little3',
]
const FULL_FINGER_ID = new Map()
FINGER_NAMES.forEach((fn, i) => {
  FULL_FINGER_ID.set(`J_Bip_L_${fn}`, L_FINGER_BASE + i)
  FULL_FINGER_ID.set(`J_Bip_R_${fn}`, R_FINGER_BASE + i)
})

// Smooth weight-splitting map from raw VRM joints -> 24 core + 30 individual finger indices (0..53)!
function mapBodyJoint(vrmName) {
  const b = (nm, w) => [bodyBoneId.get(nm), w]
  if (FULL_FINGER_ID.has(vrmName)) return [[FULL_FINGER_ID.get(vrmName), 1]]
  switch (vrmName) {
    case 'J_Bip_C_Hips':       return [b('Hips', 1)]
    case 'J_Bip_C_Spine':      return [b('Spine', 1)]
    case 'J_Bip_C_Chest':      return [b('Chest', 1)]
    case 'J_Bip_C_UpperChest': return [b('UpperChest', 1)]
    case 'J_Sec_L_Bust1':
    case 'J_Sec_L_Bust2':
    case 'J_Sec_R_Bust1':
    case 'J_Sec_R_Bust2':      return [b('UpperChest', 1)]
    case 'J_Bip_C_Neck':       return [b('Neck', 1)]
    case 'J_Bip_C_Head':       return [b('Head', 1)]

    case 'J_Bip_L_Shoulder':   return [b('L_Shoulder', 1)]
    case 'J_Aim_L_Shoulder':
    case 'J_Roll_L_UpperArm':
    case 'J_Aim_L_TopsUpperArm':
    case 'J_Sec_L_TopsUpperArmInside':
    case 'J_Sec_L_TopsUpperArmOutside': return [b('L_Shoulder', 0.35), b('L_UpperArm', 0.65)]
    case 'J_Bip_L_UpperArm':   return [b('L_UpperArm', 1)]
    case 'J_Roll_L_Elbow':     return [b('L_UpperArm', 0.45), b('L_LowerArm', 0.55)]
    case 'J_Bip_L_LowerArm':   return [b('L_LowerArm', 1)]
    case 'J_Roll_L_LowerArm':  return [b('L_LowerArm', 0.72), b('L_Hand', 0.28)]
    case 'J_Roll_L_Hand':      return [b('L_LowerArm', 0.45), b('L_Hand', 0.55)]
    case 'J_Bip_L_Hand':       return [b('L_Hand', 1)]

    case 'J_Bip_R_Shoulder':   return [b('R_Shoulder', 1)]
    case 'J_Aim_R_Shoulder':
    case 'J_Roll_R_UpperArm':
    case 'J_Aim_R_TopsUpperArm':
    case 'J_Sec_R_TopsUpperArmInside':
    case 'J_Sec_R_TopsUpperArmOutside': return [b('R_Shoulder', 0.35), b('R_UpperArm', 0.65)]
    case 'J_Bip_R_UpperArm':   return [b('R_UpperArm', 1)]
    case 'J_Roll_R_Elbow':     return [b('R_UpperArm', 0.45), b('R_LowerArm', 0.55)]
    case 'J_Bip_R_LowerArm':   return [b('R_LowerArm', 1)]
    case 'J_Roll_R_LowerArm':  return [b('R_LowerArm', 0.72), b('R_Hand', 0.28)]
    case 'J_Roll_R_Hand':      return [b('R_LowerArm', 0.45), b('R_Hand', 0.55)]
    case 'J_Bip_R_Hand':       return [b('R_Hand', 1)]

    case 'J_Bip_L_UpperLeg':   return [b('L_UpperLeg', 1)]
    case 'J_Aim_L_UpperLeg':   return [b('L_UpperLeg', 1)]
    case 'J_Bip_L_LowerLeg':   return [b('L_LowerLeg', 1)]
    case 'J_Bip_L_Foot':       return [b('L_Foot', 1)]
    case 'J_Bip_L_ToeBase':    return [b('L_Toe', 1)]
    case 'J_Sec_L_TopsUpperLegFront':
    case 'J_Sec_L_TopsUpperLegSide':
    case 'J_Sec_L_TopsUpperLegBack': return [b('L_Hem', 1)]

    case 'J_Bip_R_UpperLeg':   return [b('R_UpperLeg', 1)]
    case 'J_Aim_R_UpperLeg':   return [b('R_UpperLeg', 1)]
    case 'J_Bip_R_LowerLeg':   return [b('R_LowerLeg', 1)]
    case 'J_Bip_R_Foot':       return [b('R_Foot', 1)]
    case 'J_Bip_R_ToeBase':    return [b('R_Toe', 1)]
    case 'J_Sec_R_TopsUpperLegFront':
    case 'J_Sec_R_TopsUpperLegSide':
    case 'J_Sec_R_TopsUpperLegBack': return [b('R_Hem', 1)]

    default:
      if (vrmName.startsWith('J_Sec_Hair')) return [b('Head', 1)]
      throw new Error('Unmapped body joint: ' + vrmName)
  }
}

const FACE_BONES = [
  { name: 'Head',  parent: -1, pos: nodePos('J_Bip_C_Head') },
  { name: 'L_Eye', parent: 0,  pos: nodePos('J_Adj_L_FaceEye') },
  { name: 'R_Eye', parent: 0,  pos: nodePos('J_Adj_R_FaceEye') },
]
function mapFaceJoint(vrmName) {
  if (vrmName === 'J_Adj_L_FaceEye') return [[1, 1]]
  if (vrmName === 'J_Adj_R_FaceEye') return [[2, 1]]
  return [[0, 1]]
}

// Hair palette: 1 Head bone + 12 strands * 2 spring segments = 25 bones (75 vec4 mat3x4!)
const hairSprings = json.extensions.VRMC_springBone.springs.filter(s => s.name === 'Hair')
if (hairSprings.length !== 12) throw new Error('Expected 12 hair springs, got ' + hairSprings.length)
const HAIR_BONES = [{ name: 'Head', parent: -1, pos: nodePos('J_Bip_C_Head'), stiffness: 1, drag: 1, isTip: false, strand: -1 }]
const hairNodeToBone = new Map()
const hairTipPositions = []

for (let sIdx = 0; sIdx < hairSprings.length; sIdx++) {
  const s = hairSprings[sIdx]
  const active = s.joints.slice(0, -1) // exclude *_end
  const endPos = nodePos(s.joints[s.joints.length - 1].node)
  const split = active.length <= 2 ? 1 : Math.ceil(active.length / 2)
  const seg0Nodes = active.slice(0, split)
  const seg1Nodes = active.slice(split)

  const b0Idx = HAIR_BONES.length
  const p0 = nodePos(seg0Nodes[0].node)
  HAIR_BONES.push({
    name: `Hair_${sIdx}_0`,
    parent: 0,
    pos: p0,
    stiffness: seg0Nodes[0].stiffness,
    drag: seg0Nodes[0].dragForce,
    isTip: false,
    strand: sIdx,
    tail: nodePos(seg1Nodes[0].node),
  })
  for (const j of seg0Nodes) hairNodeToBone.set(json.nodes[j.node].name, b0Idx)

  const b1Idx = HAIR_BONES.length
  const p1 = nodePos(seg1Nodes[0].node)
  HAIR_BONES.push({
    name: `Hair_${sIdx}_1`,
    parent: b0Idx,
    pos: p1,
    stiffness: seg1Nodes[0].stiffness,
    drag: seg1Nodes[0].dragForce,
    isTip: true,
    strand: sIdx,
    tail: endPos,
  })
  for (const j of seg1Nodes) hairNodeToBone.set(json.nodes[j.node].name, b1Idx)
  hairTipPositions.push(endPos)
}
function mapHairJoint(vrmName) {
  if (hairNodeToBone.has(vrmName)) return [[hairNodeToBone.get(vrmName), 1]]
  return [[0, 1]]
}

// ---------- 3. Geometry Extraction + Smooth Outline Normals + Optional Hair Decimation ----------
function remapWeights4(rawJ, rawW, skinJoints, mapper) {
  const accum = new Map()
  for (let k = 0; k < 4; k++) {
    const w = rawW[k]
    if (w <= 1e-4) continue
    const vrmName = json.nodes[skinJoints[Math.round(rawJ[k])]].name
    for (const [bi, frac] of mapper(vrmName)) {
      accum.set(bi, (accum.get(bi) || 0) + w * frac)
    }
  }
  const top = [...accum.entries()].sort((a, b) => b[1] - a[1]).slice(0, 4)
  while (top.length < 4) top.push([0, 0])
  const sum = top.reduce((s, e) => s + e[1], 0) || 1
  const ji = new Uint8Array(4)
  const wi = new Uint8Array(4)
  let wSum = 0
  for (let k = 0; k < 4; k++) {
    ji[k] = top[k][0]
    const v = Math.round((top[k][1] / sum) * 255)
    wi[k] = v
    wSum += v
  }
  wi[0] = Math.max(0, Math.min(255, wi[0] + (255 - wSum)))
  return [ji, wi]
}

function computeSmoothOutlineNormals(pos, nrm) {
  const count = pos.length / 3
  const sumMap = new Map()
  for (let i = 0; i < count; i++) {
    const key =
      Math.round(pos[i * 3] * 5000) + ',' +
      Math.round(pos[i * 3 + 1] * 5000) + ',' +
      Math.round(pos[i * 3 + 2] * 5000)
    let acc = sumMap.get(key)
    if (!acc) { acc = [0, 0, 0]; sumMap.set(key, acc) }
    acc[0] += nrm[i * 3]; acc[1] += nrm[i * 3 + 1]; acc[2] += nrm[i * 3 + 2]
  }
  const out = new Float32Array(pos.length)
  for (let i = 0; i < count; i++) {
    const key =
      Math.round(pos[i * 3] * 5000) + ',' +
      Math.round(pos[i * 3 + 1] * 5000) + ',' +
      Math.round(pos[i * 3 + 2] * 5000)
    const acc = sumMap.get(key)
    const l = Math.hypot(acc[0], acc[1], acc[2]) || 1
    out[i * 3] = acc[0] / l
    out[i * 3 + 1] = acc[1] / l
    out[i * 3 + 2] = acc[2] / l
  }
  return out
}

// Extract merged mesh group (Body, Face, or Hair)
function matKind(matName) {
  // 0=skin, 1=cloth/shoe, 2=hair, 3=eye/mouth/brow/unshaded
  if (matName.endsWith('_SKIN')) return 0
  if (matName.endsWith('_CLOTH')) return 1
  if (matName.endsWith('_HAIR')) return 2
  return 3
}

function buildGroup(nodeName, jointMapper, remapAtlas, primOrder) {
  const node = json.nodes.find(n => n.name === nodeName)
  const skin = json.skins[node.skin]
  const mesh = json.meshes[node.mesh]

  const allPrims = mesh.primitives.map((p, idx) => ({ p, idx, name: json.materials[p.material].name }))
  if (primOrder) {
    allPrims.sort((a, b) => primOrder.indexOf(a.name) - primOrder.indexOf(b.name))
  }

  let totalV = 0, totalI = 0
  for (const e of allPrims) {
    totalV += json.accessors[e.p.attributes.POSITION].count
    totalI += json.accessors[e.p.indices].count
  }

  const pos = new Float32Array(totalV * 3)
  const nrm = new Float32Array(totalV * 3)
  const uv = new Float32Array(totalV * 2)
  const jnts = new Uint8Array(totalV * 4)
  const wgts = new Uint8Array(totalV * 4)
  const indices = new Uint16Array(totalI)
  const submeshes = []

  let vBase = 0, iBase = 0
  const primBaseVerts = []
  for (const { p, idx: primIdx, name: matName } of allPrims) {
    const pPos = readAccessor(p.attributes.POSITION)
    const pNrm = readAccessor(p.attributes.NORMAL)
    const pUv = readAccessor(p.attributes.TEXCOORD_0)
    const pJ = readAccessor(p.attributes.JOINTS_0)
    const pW = readAccessor(p.attributes.WEIGHTS_0)
    const pIdx = readAccessor(p.indices)
    const vCount = pPos.length / 3
    const iCount = pIdx.length

    pos.set(pPos, vBase * 3)
    nrm.set(pNrm, vBase * 3)
    for (let i = 0; i < vCount; i++) {
      const [ru, rv] = remapAtlas ? remapUV(matName, pUv[i * 2], pUv[i * 2 + 1]) : [pUv[i * 2], pUv[i * 2 + 1]]
      uv[(vBase + i) * 2] = ru
      uv[(vBase + i) * 2 + 1] = rv
      const [ji, wi] = remapWeights4(
        [pJ[i * 4], pJ[i * 4 + 1], pJ[i * 4 + 2], pJ[i * 4 + 3]],
        [pW[i * 4], pW[i * 4 + 1], pW[i * 4 + 2], pW[i * 4 + 3]],
        skin.joints,
        jointMapper
      )
      jnts.set(ji, (vBase + i) * 4)
      wgts.set(wi, (vBase + i) * 4)
    }
    for (let i = 0; i < iCount; i++) indices[iBase + i] = pIdx[i] + vBase

    const mat = json.materials[p.material]
    const mtoon = mat.extensions?.VRMC_materials_mtoon || {}
    const shade = mtoon.shadeColorFactor || [0.85, 0.85, 0.90]
    const outlineFactor = mtoon.outlineWidthFactor || 0
    submeshes.push({
      name: matName,
      indexOffset: iBase,
      indexCount: iCount,
      matKind: matKind(matName),
      shadeColor: shade,
      hasOutline: outlineFactor > 0,
      outlineWidth: outlineFactor,
      doubleSided: matName === 'Hair_00_HAIR' || matName === 'HairBack_00_HAIR' || matName === 'Tops_01_CLOTH',
    })
    primBaseVerts.push({ p, primIdx, vBase, vCount })
    vBase += vCount
    iBase += iCount
  }

  const oNrm = computeSmoothOutlineNormals(pos, nrm)
  return { pos, nrm, oNrm, uv, jnts, wgts, indices, submeshes, primBaseVerts, vertCount: totalV, triCount: totalI / 3 }
}

// Seam-safe & boundary-safe Hair edge-collapse simplifier (preserves bangs/silhouette/UV/weights!)
function simplifyHair(group, targetRatio = 0.50) {
  const V = group.vertCount
  const F = group.triCount
  const targetF = Math.floor(F * targetRatio)
  const { pos, nrm, oNrm, uv, jnts, wgts, indices } = group

  // Track edge counts & UV/bone/position seams so we NEVER tear open ribbons or UV borders!
  const posKey = (i) => Math.round(pos[i * 3] * 10000) + ',' + Math.round(pos[i * 3 + 1] * 10000) + ',' + Math.round(pos[i * 3 + 2] * 10000)
  const posGroups = new Map()
  for (let i = 0; i < V; i++) {
    const k = posKey(i)
    posGroups.set(k, (posGroups.get(k) || 0) + 1)
  }
  const edgeUse = new Map()
  const triCountByVert = new Int32Array(V)
  const tris = new Int32Array(F * 3)
  const triAlive = new Uint8Array(F).fill(1)
  const adjTris = Array.from({ length: V }, () => [])

  for (let f = 0; f < F; f++) {
    const a = indices[f * 3], b = indices[f * 3 + 1], c = indices[f * 3 + 2]
    tris[f * 3] = a; tris[f * 3 + 1] = b; tris[f * 3 + 2] = c
    adjTris[a].push(f); adjTris[b].push(f); adjTris[c].push(f)
    triCountByVert[a]++; triCountByVert[b]++; triCountByVert[c]++
    for (const [u, v] of [[a, b], [b, c], [c, a]]) {
      const ek = u < v ? `${u},${v}` : `${v},${u}`
      edgeUse.set(ek, (edgeUse.get(ek) || 0) + 1)
    }
  }

  // Mark boundary vertices & seam vertices as pinned (never moved/merged!)
  const pinned = new Uint8Array(V)
  for (let i = 0; i < V; i++) {
    if ((posGroups.get(posKey(i)) || 0) > 1) pinned[i] = 1
  }
  for (const [ek, cnt] of edgeUse.entries()) {
    if (cnt === 1) {
      const [u, v] = ek.split(',').map(Number)
      pinned[u] = 1; pinned[v] = 1
    }
  }

  // Collect interior collapsible edges sorted by squared length (prefer merging short lengthwise/tiny facets!)
  const candidates = []
  for (const [ek, cnt] of edgeUse.entries()) {
    if (cnt !== 2) continue
    const [u, v] = ek.split(',').map(Number)
    if (pinned[u] || pinned[v]) continue
    // Only collapse if dominant bone matches (preserves crisp spring-segment bending!)
    if (jnts[u * 4] !== jnts[v * 4]) continue
    const dx = pos[u * 3] - pos[v * 3], dy = pos[u * 3 + 1] - pos[v * 3 + 1], dz = pos[u * 3 + 2] - pos[v * 3 + 2]
    const len2 = dx * dx + dy * dy + dz * dz
    // Favor nearly coplanar edges so crown/curve stays round
    const ndot = nrm[u * 3] * nrm[v * 3] + nrm[u * 3 + 1] * nrm[v * 3 + 1] + nrm[u * 3 + 2] * nrm[v * 3 + 2]
    if (ndot < 0.72) continue
    candidates.push({ u, v, cost: len2 * (1.2 - ndot * 0.6) })
  }
  candidates.sort((a, b) => a.cost - b.cost)

  const remap = new Int32Array(V)
  for (let i = 0; i < V; i++) remap[i] = i
  const find = (x) => { while (remap[x] !== x) { remap[x] = remap[remap[x]]; x = remap[x] } return x }

  function triNormal(a, b, c) {
    const ux = pos[b * 3] - pos[a * 3], uy = pos[b * 3 + 1] - pos[a * 3 + 1], uz = pos[b * 3 + 2] - pos[a * 3 + 2]
    const vx = pos[c * 3] - pos[a * 3], vy = pos[c * 3 + 1] - pos[a * 3 + 1], vz = pos[c * 3 + 2] - pos[a * 3 + 2]
    const nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx
    const l = Math.hypot(nx, ny, nz)
    return l > 1e-8 ? [nx / l, ny / l, nz / l] : null
  }

  let aliveF = F
  const moved = new Uint8Array(V)
  for (const c of candidates) {
    if (aliveF <= targetF) break
    const u = find(c.u), v = find(c.v)
    if (u === v || pinned[u] || pinned[v] || moved[u] || moved[v]) continue
    // Check no triangle flips when collapsing v -> u (using midpoint or keeping u!)
    const affected = adjTris[v]
    let flip = false
    for (const f of affected) {
      if (!triAlive[f]) continue
      const a = find(tris[f * 3]), b = find(tris[f * 3 + 1]), d = find(tris[f * 3 + 2])
      if (a === u || b === u || d === u) continue // degenerate, will be removed
      const oldN = triNormal(a, b, d)
      const na = a === v ? u : a, nb = b === v ? u : b, nd = d === v ? u : d
      const newN = triNormal(na, nb, nd)
      if (!oldN || !newN || oldN[0] * newN[0] + oldN[1] * newN[1] + oldN[2] * newN[2] < 0.55) {
        flip = true; break
      }
    }
    if (flip) continue
    remap[v] = u
    moved[u] = 1
    for (const f of affected) {
      if (!triAlive[f]) continue
      const a = find(tris[f * 3]), b = find(tris[f * 3 + 1]), d = find(tris[f * 3 + 2])
      if (a === b || b === d || d === a) {
        triAlive[f] = 0; aliveF--
      } else {
        tris[f * 3] = a; tris[f * 3 + 1] = b; tris[f * 3 + 2] = d
        adjTris[u].push(f)
      }
    }
  }

  // Compact surviving vertices & indices
  const oldToNew = new Int32Array(V).fill(-1)
  const newIndices = []
  let nv = 0
  for (let f = 0; f < F; f++) {
    if (!triAlive[f]) continue
    const a = find(tris[f * 3]), b = find(tris[f * 3 + 1]), c = find(tris[f * 3 + 2])
    if (a === b || b === c || c === a) continue
    for (const x of [a, b, c]) {
      if (oldToNew[x] < 0) oldToNew[x] = nv++
      newIndices.push(oldToNew[x])
    }
  }
  const nPos = new Float32Array(nv * 3)
  const nNrm = new Float32Array(nv * 3)
  const nONrm = new Float32Array(nv * 3)
  const nUv = new Float32Array(nv * 2)
  const nJnts = new Uint8Array(nv * 4)
  const nWgts = new Uint8Array(nv * 4)
  for (let i = 0; i < V; i++) {
    const ni = oldToNew[i]
    if (ni < 0) continue
    nPos.set(pos.subarray(i * 3, i * 3 + 3), ni * 3)
    nNrm.set(nrm.subarray(i * 3, i * 3 + 3), ni * 3)
    nONrm.set(oNrm.subarray(i * 3, i * 3 + 3), ni * 3)
    nUv.set(uv.subarray(i * 2, i * 2 + 2), ni * 2)
    nJnts.set(jnts.subarray(i * 4, i * 4 + 4), ni * 4)
    nWgts.set(wgts.subarray(i * 4, i * 4 + 4), ni * 4)
  }
  group.pos = nPos; group.nrm = nNrm; group.oNrm = nONrm; group.uv = nUv
  group.jnts = nJnts; group.wgts = nWgts
  group.indices = new Uint16Array(newIndices)
  group.submeshes[0].indexCount = newIndices.length
  group.vertCount = nv
  group.triCount = newIndices.length / 3
  return group
}

// Build all 3 groups!
const bodyGroup = buildGroup('Body', mapBodyJoint, true, [
  'Body_00_SKIN', 'Bottoms_01_CLOTH', 'Shoes_01_CLOTH', 'Tops_01_CLOTH', 'HairBack_00_HAIR',
])
// Face painter order: skin -> mouth -> eye white -> iris -> eye highlight -> eyeline -> brow
const faceGroup = buildGroup('Face', mapFaceJoint, true, [
  'Face_00_SKIN', 'FaceMouth_00_FACE', 'EyeWhite_00_EYE',
  'EyeIris_00_EYE', 'EyeHighlight_00_EYE', 'FaceEyeline_00_FACE', 'FaceBrow_00_FACE',
])
const hairRaw = buildGroup('Hair', mapHairJoint, false, null)
const rawHairTris = hairRaw.triCount, rawHairVerts = hairRaw.vertCount
// Fast interior + gentle flat-body simplification for Body_00_SKIN / Hair (keeps Face 100% untouched!)
const bodyTrisBefore = bodyGroup.triCount
const hairGroup = simplifyHair(hairRaw, 0.42)
// Also gently drop redundant flat torso/arm triangles hidden or coplanar on Body_00_SKIN?
// Keep fingers/feet/neck crisp by pinning edges near hands (|x|>0.48), head (y>1.32), feet (y<0.14).
function simplifySkinSafe(group, targetRatio = 0.62) {
  const s0 = group.submeshes[0] // Body_00_SKIN is submesh 0
  const V = group.vertCount
  const F = s0.indexCount / 3
  const targetF = Math.floor(F * targetRatio)
  const { pos, nrm, jnts, indices } = group
  const edgeUse = new Map()
  const posCnt = new Map()
  const pkey = (i) => Math.round(pos[i*3]*5000)+','+Math.round(pos[i*3+1]*5000)+','+Math.round(pos[i*3+2]*5000)
  for (let i = 0; i < V; i++) { const k = pkey(i); posCnt.set(k, (posCnt.get(k)||0)+1) }
  const tris = new Int32Array(F * 3)
  const alive = new Uint8Array(F).fill(1)
  const adj = Array.from({ length: V }, () => [])
  for (let f = 0; f < F; f++) {
    const a = indices[s0.indexOffset+f*3], b = indices[s0.indexOffset+f*3+1], c = indices[s0.indexOffset+f*3+2]
    tris[f*3]=a; tris[f*3+1]=b; tris[f*3+2]=c
    adj[a].push(f); adj[b].push(f); adj[c].push(f)
    for (const [u,v] of [[a,b],[b,c],[c,a]]) {
      const ek = u<v ? `${u},${v}` : `${v},${u}`
      edgeUse.set(ek, (edgeUse.get(ek)||0)+1)
    }
  }
  const pinned = new Uint8Array(V)
  for (let i = 0; i < V; i++) {
    const x = Math.abs(pos[i*3]), y = pos[i*3+1]
    // Preserve hands/fingers, head/neck, feet/ankles, UV seams!
    if (x > 0.44 || y > 1.30 || y < 0.14 || (posCnt.get(pkey(i))||0) > 1) pinned[i] = 1
  }
  for (const [ek, cnt] of edgeUse.entries()) if (cnt !== 2) {
    const [u,v] = ek.split(',').map(Number); pinned[u] = 1; pinned[v] = 1
  }
  const cands = []
  for (const [ek, cnt] of edgeUse.entries()) {
    if (cnt !== 2) continue
    const [u,v] = ek.split(',').map(Number)
    if (pinned[u] || pinned[v] || jnts[u*4] !== jnts[v*4]) continue
    const ndot = nrm[u*3]*nrm[v*3]+nrm[u*3+1]*nrm[v*3+1]+nrm[u*3+2]*nrm[v*3+2]
    if (ndot < 0.88) continue
    const len2 = (pos[u*3]-pos[v*3])**2+(pos[u*3+1]-pos[v*3+1])**2+(pos[u*3+2]-pos[v*3+2])**2
    cands.push({ u, v, cost: len2 * (1.2 - ndot * 0.5) })
  }
  cands.sort((a,b) => a.cost - b.cost)
  const remap = new Int32Array(V); for (let i=0;i<V;i++) remap[i]=i
  const find = (x) => { while (remap[x]!==x) { remap[x]=remap[remap[x]]; x=remap[x] } return x }
  const triN = (a,b,c) => {
    const ux=pos[b*3]-pos[a*3], uy=pos[b*3+1]-pos[a*3+1], uz=pos[b*3+2]-pos[a*3+2]
    const vx=pos[c*3]-pos[a*3], vy=pos[c*3+1]-pos[a*3+1], vz=pos[c*3+2]-pos[a*3+2]
    const nx=uy*vz-uz*vy, ny=uz*vx-ux*vz, nz=ux*vy-uy*vx, l=Math.hypot(nx,ny,nz)
    return l > 1e-8 ? [nx/l,ny/l,nz/l] : null
  }
  let aliveF = F; const moved = new Uint8Array(V)
  for (const c of cands) {
    if (aliveF <= targetF) break
    const u=find(c.u), v=find(c.v)
    if (u===v || pinned[u] || pinned[v] || moved[u] || moved[v]) continue
    let flip = false
    for (const f of adj[v]) {
      if (!alive[f]) continue
      const a=find(tris[f*3]), b=find(tris[f*3+1]), d=find(tris[f*3+2])
      if (a===u || b===u || d===u) continue
      const on=triN(a,b,d), nn=triN(a===v?u:a, b===v?u:b, d===v?u:d)
      if (!on || !nn || on[0]*nn[0]+on[1]*nn[1]+on[2]*nn[2] < 0.65) { flip = true; break }
    }
    if (flip) continue
    remap[v]=u; moved[u]=1
    for (const f of adj[v]) {
      if (!alive[f]) continue
      const a=find(tris[f*3]), b=find(tris[f*3+1]), d=find(tris[f*3+2])
      if (a===b || b===d || d===a) { alive[f]=0; aliveF-- }
      else { tris[f*3]=a; tris[f*3+1]=b; tris[f*3+2]=d; adj[u].push(f) }
    }
  }
  const newIdx = []
  for (let f=0;f<F;f++) if (alive[f]) newIdx.push(find(tris[f*3]), find(tris[f*3+1]), find(tris[f*3+2]))
  const restStart = s0.indexOffset + s0.indexCount
  const restLen = indices.length - restStart
  const outIdx = new Uint16Array(newIdx.length + restLen)
  outIdx.set(newIdx, 0)
  outIdx.set(indices.subarray(restStart), newIdx.length)
  const delta = newIdx.length - s0.indexCount
  s0.indexCount = newIdx.length
  for (let si = 1; si < group.submeshes.length; si++) group.submeshes[si].indexOffset += delta
  group.indices = outIdx
  group.triCount = outIdx.length / 3
}
simplifySkinSafe(bodyGroup, 0.55)
console.log(`Body_00_SKIN simplified tris: ${bodyTrisBefore} -> ${bodyGroup.triCount}`)

// Partition Body_00_SKIN into Core (24 bones), L_HAND (16 bones), R_HAND (16 bones)!
function buildSubGroupFromTris(src, triList, subMeta, jointRemap) {
  const map = new Map()
  const idx = new Uint16Array(triList.length * 3)
  let nv = 0
  for (let t = 0; t < triList.length; t++) {
    const [a, b, c] = triList[t]
    for (let k = 0; k < 3; k++) {
      const ov = k === 0 ? a : (k === 1 ? b : c)
      let id = map.get(ov)
      if (id === undefined) { id = nv++; map.set(ov, id) }
      idx[t * 3 + k] = id
    }
  }
  const pos = new Float32Array(nv * 3)
  const nrm = new Float32Array(nv * 3)
  const oNrm = new Float32Array(nv * 3)
  const uv = new Float32Array(nv * 2)
  const jnts = new Uint8Array(nv * 4)
  const wgts = new Uint8Array(nv * 4)
  for (const [ov, ni] of map.entries()) {
    pos.set(src.pos.subarray(ov * 3, ov * 3 + 3), ni * 3)
    nrm.set(src.nrm.subarray(ov * 3, ov * 3 + 3), ni * 3)
    oNrm.set(src.oNrm.subarray(ov * 3, ov * 3 + 3), ni * 3)
    uv.set(src.uv.subarray(ov * 2, ov * 2 + 2), ni * 2)
    for (let k = 0; k < 4; k++) {
      jnts[ni * 4 + k] = jointRemap(src.jnts[ov * 4 + k])
      wgts[ni * 4 + k] = src.wgts[ov * 4 + k]
    }
  }
  return {
    pos, nrm, oNrm, uv, jnts, wgts, indices: idx,
    submeshes: [{ ...subMeta, indexOffset: 0, indexCount: idx.length }],
    vertCount: nv, triCount: triList.length,
  }
}

function splitHands(group) {
  const s0 = group.submeshes[0]
  const coreS0 = [], lTris = [], rTris = []
  const hasRange = (vi, lo, hi) => {
    for (let k = 0; k < 4; k++) {
      if (group.wgts[vi * 4 + k] > 0) {
        const j = group.jnts[vi * 4 + k]
        if (j >= lo && j <= hi) return true
      }
    }
    return false
  }
  const F = s0.indexCount / 3
  for (let f = 0; f < F; f++) {
    const a = group.indices[s0.indexOffset + f * 3]
    const b = group.indices[s0.indexOffset + f * 3 + 1]
    const c = group.indices[s0.indexOffset + f * 3 + 2]
    if (hasRange(a, L_FINGER_BASE, L_FINGER_BASE + 14) || hasRange(b, L_FINGER_BASE, L_FINGER_BASE + 14) || hasRange(c, L_FINGER_BASE, L_FINGER_BASE + 14)) {
      lTris.push([a, b, c])
    } else if (hasRange(a, R_FINGER_BASE, R_FINGER_BASE + 14) || hasRange(b, R_FINGER_BASE, R_FINGER_BASE + 14) || hasRange(c, R_FINGER_BASE, R_FINGER_BASE + 14)) {
      rTris.push([a, b, c])
    } else {
      coreS0.push([a, b, c])
    }
  }
  const lHandGroup = buildSubGroupFromTris(group, lTris, s0, j => (j >= L_FINGER_BASE && j <= L_FINGER_BASE + 14) ? (j - L_FINGER_BASE + 1) : 0)
  const rHandGroup = buildSubGroupFromTris(group, rTris, s0, j => (j >= R_FINGER_BASE && j <= R_FINGER_BASE + 14) ? (j - R_FINGER_BASE + 1) : 0)
  // Rebuild bodyGroup indices without hand triangles
  const restStart = s0.indexOffset + s0.indexCount
  const restLen = group.indices.length - restStart
  const outIdx = new Uint16Array(coreS0.length * 3 + restLen)
  for (let f = 0; f < coreS0.length; f++) {
    outIdx[f * 3] = coreS0[f][0]; outIdx[f * 3 + 1] = coreS0[f][1]; outIdx[f * 3 + 2] = coreS0[f][2]
  }
  outIdx.set(group.indices.subarray(restStart), coreS0.length * 3)
  const delta = coreS0.length * 3 - s0.indexCount
  s0.indexCount = coreS0.length * 3
  for (let si = 1; si < group.submeshes.length; si++) group.submeshes[si].indexOffset += delta
  group.indices = outIdx
  group.triCount = outIdx.length / 3
  return { lHandGroup, rHandGroup }
}
const { lHandGroup, rHandGroup } = splitHands(bodyGroup)
console.log(`Split hands: CORE=${bodyGroup.triCount}t | L_HAND=${lHandGroup.vertCount}v/${lHandGroup.triCount}t | R_HAND=${rHandGroup.vertCount}v/${rHandGroup.triCount}t`)

// ---------- 4. Extract 13 Curated Face Sparse Morph Targets (ALL 5 vowels: aa, ih, ou, ee, oh!) ----------
// Names match PerchGlRig expression slots!
const MORPH_SPECS = [
  ['blink',      12], // Fcl_EYE_Close
  ['blinkLeft',  13], // Fcl_EYE_Close_L
  ['blinkRight', 14], // Fcl_EYE_Close_R
  ['happy',      3],  // Fcl_ALL_Joy
  ['relaxed',    2],  // Fcl_ALL_Fun
  ['angry',      1],  // Fcl_ALL_Angry
  ['sad',        4],  // Fcl_ALL_Sorrow
  ['surprised',  5],  // Fcl_ALL_Surprised
  ['oh',         40], // Fcl_MTH_O
  ['aa',         36], // Fcl_MTH_A
  ['ee',         39], // Fcl_MTH_E
  ['ih',         37], // Fcl_MTH_I
  ['ou',         38], // Fcl_MTH_U
]
const QUANT = 10000 // 0.1 mm resolution, fits comfortably in signed int16 (±3.27m)
const morphs = []
for (const [mName, targetIdx] of MORPH_SPECS) {
  const entries = []
  for (const pb of faceGroup.primBaseVerts) {
    const t = pb.p.targets[targetIdx]
    if (!t || t.POSITION === undefined) continue
    const dPos = readAccessor(t.POSITION)
    for (let i = 0; i < pb.vCount; i++) {
      const dx = dPos[i * 3], dy = dPos[i * 3 + 1], dz = dPos[i * 3 + 2]
      const qx = Math.round(dx * QUANT), qy = Math.round(dy * QUANT), qz = Math.round(dz * QUANT)
      if (qx !== 0 || qy !== 0 || qz !== 0) {
        entries.push([
          pb.vBase + i,
          Math.max(-32767, Math.min(32767, qx)),
          Math.max(-32767, Math.min(32767, qy)),
          Math.max(-32767, Math.min(32767, qz)),
        ])
      }
    }
  }
  morphs.push({ name: mName, entries })
}

// ---------- 5. Write Compact Binary perch.p3d ----------
class BinWriter {
  constructor() { this.chunks = []; this.len = 0 }
  push(b) { this.chunks.push(b); this.len += b.length }
  u8(v)  { const b = Buffer.alloc(1); b.writeUInt8(v, 0); this.push(b) }
  i16(v) { const b = Buffer.alloc(2); b.writeInt16LE(v, 0); this.push(b) }
  u16(v) { const b = Buffer.alloc(2); b.writeUInt16LE(v, 0); this.push(b) }
  i32(v) { const b = Buffer.alloc(4); b.writeInt32LE(v, 0); this.push(b) }
  u32(v) { const b = Buffer.alloc(4); b.writeUInt32LE(v, 0); this.push(b) }
  f32(v) { const b = Buffer.alloc(4); b.writeFloatLE(v, 0); this.push(b) }
  f32arr(arr) {
    const b = Buffer.alloc(arr.length * 4)
    for (let i = 0; i < arr.length; i++) b.writeFloatLE(arr[i], i * 4)
    this.push(b)
  }
  u16arr(arr) {
    const b = Buffer.alloc(arr.length * 2)
    for (let i = 0; i < arr.length; i++) b.writeUInt16LE(arr[i], i * 2)
    this.push(b)
  }
  bytes(arr) { this.push(Buffer.from(arr)) }
  str(s) {
    const sb = Buffer.from(s, 'utf8')
    this.u16(sb.length)
    this.push(sb)
  }
  toBuffer() { return Buffer.concat(this.chunks, this.len) }
}

// Attribution string
const vrmMeta = json.extensions.VRMC_vrm.meta
const attrText = `${vrmMeta.name} ${vrmMeta.version} ${vrmMeta.copyrightInformation} | ${vrmMeta.licenseUrl}`

const w2 = new BinWriter()
w2.bytes(Buffer.from('P3D2', 'ascii'))
w2.u16(2)
w2.u16(0)
w2.str(attrText)

// Model bounding height (Y min/max)
w2.f32(0.0)   // minY
w2.f32(1.615) // maxY

// Body core bones (24)
w2.u16(BODY_BONES.length)
for (const b of BODY_BONES) {
  w2.i16(b.parent)
  w2.f32(b.pos[0]); w2.f32(b.pos[1]); w2.f32(b.pos[2])
}
// Left Hand bones (16: L_Hand + 15 fingers)
w2.u16(L_HAND_BONES.length)
for (const b of L_HAND_BONES) {
  w2.i16(b.parent)
  w2.f32(b.pos[0]); w2.f32(b.pos[1]); w2.f32(b.pos[2])
}
// Right Hand bones (16: R_Hand + 15 fingers)
w2.u16(R_HAND_BONES.length)
for (const b of R_HAND_BONES) {
  w2.i16(b.parent)
  w2.f32(b.pos[0]); w2.f32(b.pos[1]); w2.f32(b.pos[2])
}
// Face bones (3)
w2.u16(FACE_BONES.length)
for (const b of FACE_BONES) {
  w2.i16(b.parent)
  w2.f32(b.pos[0]); w2.f32(b.pos[1]); w2.f32(b.pos[2])
}
// Hair bones (25) with spring properties!
w2.u16(HAIR_BONES.length)
for (const b of HAIR_BONES) {
  w2.i16(b.parent)
  w2.f32(b.pos[0]); w2.f32(b.pos[1]); w2.f32(b.pos[2])
  w2.f32(b.stiffness ?? 0.5)
  w2.f32(b.drag ?? 0.4)
  w2.u8(b.isTip ? 1 : 0)
  w2.u8((b.strand + 1) & 0xFF)
  const t = b.tail || b.pos
  w2.f32(t[0]); w2.f32(t[1]); w2.f32(t[2])
}

// Write mesh group helper
// Dynamic pos flag separates pos floats cleanly so Face morph upload is a tiny 49 KB buffer!
function writeMeshGroup(g, texUnitId) {
  w2.u8(texUnitId) // 0=atlas.png, 1=hair.png
  w2.u16(g.vertCount)
  w2.u32(g.indices.length)
  // Static interleaved except separate positions? Wait: storing separate POS (3f) + static ATTR (nrm 3f, oNrm 3f, uv 2f, jnts 4u8, wgts 4u8 = 40 bytes)
  // allows BOTH Body/Hair/Face to share identical shader bindings AND Face updates ONLY pos VBO on expression change!
  w2.f32arr(g.pos)
  const attrBuf = Buffer.alloc(g.vertCount * 40)
  for (let i = 0; i < g.vertCount; i++) {
    const o = i * 40
    attrBuf.writeFloatLE(g.nrm[i * 3], o + 0)
    attrBuf.writeFloatLE(g.nrm[i * 3 + 1], o + 4)
    attrBuf.writeFloatLE(g.nrm[i * 3 + 2], o + 8)
    attrBuf.writeFloatLE(g.oNrm[i * 3], o + 12)
    attrBuf.writeFloatLE(g.oNrm[i * 3 + 1], o + 16)
    attrBuf.writeFloatLE(g.oNrm[i * 3 + 2], o + 20)
    attrBuf.writeFloatLE(g.uv[i * 2], o + 24)
    attrBuf.writeFloatLE(g.uv[i * 2 + 1], o + 28)
    attrBuf.writeUInt8(g.jnts[i * 4], o + 32)
    attrBuf.writeUInt8(g.jnts[i * 4 + 1], o + 33)
    attrBuf.writeUInt8(g.jnts[i * 4 + 2], o + 34)
    attrBuf.writeUInt8(g.jnts[i * 4 + 3], o + 35)
    attrBuf.writeUInt8(g.wgts[i * 4], o + 36)
    attrBuf.writeUInt8(g.wgts[i * 4 + 1], o + 37)
    attrBuf.writeUInt8(g.wgts[i * 4 + 2], o + 38)
    attrBuf.writeUInt8(g.wgts[i * 4 + 3], o + 39)
  }
  w2.push(attrBuf)
  w2.u16arr(g.indices)

  w2.u16(g.submeshes.length)
  for (const s of g.submeshes) {
    w2.u32(s.indexOffset)
    w2.u32(s.indexCount)
    w2.u8(s.matKind)
    w2.u8((s.hasOutline ? 1 : 0) | (s.doubleSided ? 2 : 0))
    w2.f32(s.shadeColor[0]); w2.f32(s.shadeColor[1]); w2.f32(s.shadeColor[2])
    w2.f32(s.outlineWidth)
  }
}

writeMeshGroup(bodyGroup, 0)
writeMeshGroup(lHandGroup, 0)
writeMeshGroup(rHandGroup, 0)
writeMeshGroup(faceGroup, 0)
writeMeshGroup(hairGroup, 1)

// Write sparse Face morph targets
w2.u16(morphs.length)
w2.f32(1.0 / QUANT)
for (const m of morphs) {
  w2.str(m.name)
  w2.u16(m.entries.length)
  for (const [vi, qx, qy, qz] of m.entries) {
    w2.u16(vi); w2.i16(qx); w2.i16(qy); w2.i16(qz)
  }
}

const p3dBuf = w2.toBuffer()
const p3dPath = resolve(OUT_DIR, 'perch.p3d')
writeFileSync(p3dPath, p3dBuf)

// Preserve VRM 1.0 attribution metadata cleanly
const attribution = [
  'Perch 3D Companion Model Attribution',
  '====================================',
  `Source: shared/companion.vrm`,
  `Name: ${vrmMeta.name}`,
  `Version: ${vrmMeta.version}`,
  `Authors: ${(vrmMeta.authors || []).join(', ')}`,
  `Copyright: ${vrmMeta.copyrightInformation}`,
  `License: ${vrmMeta.licenseUrl}`,
  `Modification: ${vrmMeta.modification}`,
  `Redistribution Allowed: ${vrmMeta.allowRedistribution}`,
  `Commercial Usage: ${vrmMeta.commercialUsage}`,
  `Antisocial/Hate Usage Allowed: ${vrmMeta.allowAntisocialOrHateUsage}`,
  `Original URL: https://github.com/pixiv/three-vrm/blob/dev/packages/three-vrm/examples/models/VRM1_Constraint_Twist_Sample.vrm`,
  '',
  'Derived Assets (Perch 3.0 GLES 2.0 runtime export):',
  '- perch.p3d (normalized bones, Body/Face/Hair geometry, 11 sparse morph targets, 12 hair spring chains)',
  '- atlas.png (1024x1024 packed opaque texture atlas)',
  '- hair.png (256x512 repeating-U hair texture)',
].join('\n') + '\n'
writeFileSync(resolve(OUT_DIR, 'ATTRIBUTION.txt'), attribution)

const atlasBytes = readFileSync(atlasPath).length
const hairTexBytes = readFileSync(hairTexPath).length
console.log('=== PERCH P3D EXPORT COMPLETE ===')
console.log(`perch.p3d : ${(p3dBuf.length / 1024).toFixed(1)} KB (${p3dBuf.length} bytes)`)
console.log(`atlas.png : ${(atlasBytes / 1024).toFixed(1)} KB (1024x1024 -> 4.0 MB RGBA8 + 1.3 MB mips)`)
console.log(`hair.png  : ${(hairTexBytes / 1024).toFixed(1)} KB (256x512 -> 0.5 MB RGBA8 + 0.17 MB mips)`)
console.log(`TOTAL disk: ${((p3dBuf.length + atlasBytes + hairTexBytes) / 1024).toFixed(1)} KB`)
console.log(`BODY : verts=${bodyGroup.vertCount}, tris=${bodyGroup.triCount}, bones=${BODY_BONES.length} (${BODY_BONES.length * 3} vec4 uniforms)`)
console.log(`FACE : verts=${faceGroup.vertCount}, tris=${faceGroup.triCount}, bones=${FACE_BONES.length} (${FACE_BONES.length * 3} vec4 uniforms)`)
console.log(`HAIR : verts=${hairGroup.vertCount}, tris=${hairGroup.triCount} (raw ${rawHairVerts}v/${rawHairTris}t), bones=${HAIR_BONES.length} (${HAIR_BONES.length * 3} vec4 uniforms)`)
console.log(`TOTAL: verts=${bodyGroup.vertCount + faceGroup.vertCount + hairGroup.vertCount}, tris=${bodyGroup.triCount + faceGroup.triCount + hairGroup.triCount}`)
console.log(`MORPHS (${morphs.length}):`, morphs.map(m => `${m.name}:${m.entries.length}`).join(', '))
