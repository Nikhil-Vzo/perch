/**
 * export-avatar-a.mjs — Exports shared/candidates/AvatarSample_A.vrm (VRM 0.x, VRoid)
 * into Perch 3.5's exact GLES 2.0-ready P3D2 binary format so Perch can hot-swap
 * seamlessly between companion.vrm and AvatarSample_A.vrm!
 *   - seamless-work/assets/perch3d/avatar_a.p3d
 *   - seamless-work/assets/perch3d/avatar_a_atlas.png (1024x1024 RGBA, preserves cutout alpha)
 *   - seamless-work/assets/perch3d/avatar_a_hair.png  (256x1024 vertical 4-band repeating-U RGBA)
 *
 * VRM 0.x faces -Z; we rotate positions/normals/morph deltas by 180° around Y (x=-x, z=-z)
 * so AvatarSample_A matches VRM 1.0 (+Z forward) identically in PerchGlRig.java!
 *
 * Run from repo root: node seamless-work/render-3d/export-avatar-a.mjs
 */
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { resolve } from 'node:path'
import { PNG } from '../../shared/viewer/node_modules/pngjs/lib/png.js'
import jpeg from '../../shared/viewer/node_modules/jpeg-js/index.js'

const ROOT = resolve('.')
const VRM_PATH = resolve(ROOT, 'shared/candidates/AvatarSample_A.vrm')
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
  const out = new Float32Array(acc.count * cc)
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
      for (let c = 0; c < cc; c++) out[vi * cc + c] = vInfo.read(vBase + (i * cc + c) * vInfo.size)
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

// ---------- Node world transforms (rotated 180° around Y: x=-x, z=-z for VRM 0 -> VRM 1!) ----------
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
function rotY180(p) { return [-p[0], p[1], -p[2]] }
function nodePos(nameOrIdx) {
  const i = typeof nameOrIdx === 'string' ? nodeIdxByName.get(nameOrIdx) : nameOrIdx
  if (i === undefined || i < 0) throw new Error('Missing node: ' + nameOrIdx)
  const m = getWorld(i)
  return rotY180([m[12], m[13], m[14]])
}

// Verify handedness matches companion.vrm (+X = left arm after rotY180!)
console.log('AvatarSample_A L_UpperArm:', nodePos('J_Bip_L_UpperArm').map(v => v.toFixed(3)))
console.log('AvatarSample_A R_UpperArm:', nodePos('J_Bip_R_UpperArm').map(v => v.toFixed(3)))

// ---------- 1. RGBA Atlas (1024x1024) + 4-band Repeating-U Hair Texture (256x1024) ----------
function sampleBilinearRGBA(img, u, v, wrapU = false) {
  const w = img.width, h = img.height
  let uu = wrapU ? (u - Math.floor(u)) : Math.max(0, Math.min(1, u))
  const vv = Math.max(0, Math.min(1, v))
  const x = uu * (w - 1), y = vv * (h - 1)
  const x0 = Math.floor(x), y0 = Math.floor(y)
  const x1 = wrapU ? ((x0 + 1) % w) : Math.min(w - 1, x0 + 1)
  const y1 = Math.min(h - 1, y0 + 1)
  const fx = x - x0, fy = y - y0
  const d = img.data
  const i00 = (y0 * w + x0) * 4, i10 = (y0 * w + x1) * 4
  const i01 = (y1 * w + x0) * 4, i11 = (y1 * w + x1) * 4
  const out = [0, 0, 0, 255]
  for (let c = 0; c < 4; c++) {
    const a = d[i00 + c] * (1 - fx) + d[i10 + c] * fx
    const b = d[i01 + c] * (1 - fx) + d[i11 + c] * fx
    out[c] = a * (1 - fy) + b * fy
  }
  return out
}

function blitPaddedRGBA(dst, dstX, dstY, dstW, dstH, padX, padY, src, forceOpaque = false, wrapU = false) {
  const iw = dstW - padX * 2
  const ih = dstH - padY * 2
  const sxCount = Math.max(1, Math.min(4, Math.ceil(src.width / iw)))
  const syCount = Math.max(1, Math.min(4, Math.ceil(src.height / ih)))

  for (let y = 0; y < dstH; y++) {
    const cy = Math.max(0, Math.min(ih - 1, y - padY))
    for (let x = 0; x < dstW; x++) {
      const cx = wrapU ? ((x - padX + iw * 4) % iw) : Math.max(0, Math.min(iw - 1, x - padX))
      let r = 0, g = 0, b = 0, a = 0, n = 0
      let opaqueR = 0, opaqueG = 0, opaqueB = 0, opaqueN = 0
      for (let sy = 0; sy < syCount; sy++) {
        const tv = (cy + (sy + 0.5) / syCount) / ih
        for (let sx = 0; sx < sxCount; sx++) {
          const tu = (cx + (sx + 0.5) / sxCount) / iw
          const p = sampleBilinearRGBA(src, tu, tv, wrapU)
          r += p[0]; g += p[1]; b += p[2]; a += p[3]; n++
          if (p[3] > 24) { opaqueR += p[0]; opaqueG += p[1]; opaqueB += p[2]; opaqueN++ }
        }
      }
      const di = ((dstY + y) * dst.width + (dstX + x)) * 4
      // Use alpha-weighted RGB on cutout edges to eliminate black fringes!
      if (opaqueN > 0) {
        dst.data[di] = Math.round(opaqueR / opaqueN)
        dst.data[di + 1] = Math.round(opaqueG / opaqueN)
        dst.data[di + 2] = Math.round(opaqueB / opaqueN)
      } else {
        dst.data[di] = Math.round(r / n)
        dst.data[di + 1] = Math.round(g / n)
        dst.data[di + 2] = Math.round(b / n)
      }
      dst.data[di + 3] = forceOpaque ? 255 : Math.round(a / n)
    }
  }
  return {
    u0: (dstX + padX) / dst.width,
    v0: (dstY + padY) / dst.height,
    u1: (dstX + padX + iw) / dst.width,
    v1: (dstY + padY + ih) / dst.height,
  }
}

const texByMatName = new Map()
for (const m of json.materials) {
  texByMatName.set(m.name, m.pbrMetallicRoughness.baseColorTexture.index)
}

const ATLAS_SIZE = 1024
const PAD = 4
const atlas = new PNG({ width: ATLAS_SIZE, height: ATLAS_SIZE })
const atlasLayout = {
  'F00_000_00_Face_00_SKIN':       [0,   0,   512, 512, true],
  'F00_000_00_Body_00_SKIN':       [512, 0,   512, 512, false],
  'F00_006_01_Tops_01_CLOTH':      [0,   512, 512, 256, false],
  'F00_008_01_Bottoms_01_CLOTH':   [512, 512, 256, 256, false],
  'F00_001_01_Shoes_01_CLOTH':     [768, 512, 256, 256, true],
  'F00_000_00_FaceMouth_00_FACE':  [0,   768, 256, 128, true],
  'F00_000_00_EyeWhite_00_EYE':    [256, 768, 256, 128, true],
  'F00_000_00_EyeIris_00_EYE':     [512, 768, 256, 128, false],
  'F00_000_00_EyeHighlight_00_EYE':[768, 768, 256, 128, false],
  'F00_000_00_FaceEyeline_00_FACE':[0,   896, 256, 128, false],
  'F00_000_00_FaceEyelash_00_FACE':[256, 896, 256, 128, false],
  'F00_000_00_FaceBrow_00_FACE':   [512, 896, 256, 128, false],
  'F00_000_00_EyeExtra_01_EYE':    [768, 896, 256, 128, false],
}
const uvRects = {}
for (const [matName, [x, y, w, h, opaque]] of Object.entries(atlasLayout)) {
  const src = readImage(texByMatName.get(matName))
  uvRects[matName] = blitPaddedRGBA(atlas, x, y, w, h, PAD, PAD, src, opaque, false)
}
const atlasPath = resolve(OUT_DIR, 'avatar_a_atlas.png')
writeFileSync(atlasPath, PNG.sync.write(atlas))

// Vertical 4-band repeating-U hair texture (256x1024, zero horizontal seam bleed!)
const hairTex = new PNG({ width: 256, height: 1024 })
const hairMats = ['F00_000_Hair_00_HAIR_01', 'F00_000_Hair_00_HAIR_02', 'F00_000_Hair_00_HAIR_03', 'F00_000_Hair_00_HAIR_04']
const hairUvRects = {}
hairMats.forEach((mn, idx) => {
  const src = readImage(texByMatName.get(mn))
  hairUvRects[mn] = blitPaddedRGBA(hairTex, 0, idx * 256, 256, 256, 0, 4, src, false, true)
})
const hairTexPath = resolve(OUT_DIR, 'avatar_a_hair.png')
writeFileSync(hairTexPath, PNG.sync.write(hairTex))

function remapUV(matName, u, v, isHair = false) {
  if (isHair) {
    const r = hairUvRects[matName]
    if (!r) return [u, v]
    const sv = Math.max(0, Math.min(1, v))
    return [u, r.v0 + sv * (r.v1 - r.v0)]
  }
  const r = uvRects[matName]
  if (!r) return [u, v]
  const su = Math.max(0, Math.min(1, u))
  const sv = Math.max(0, Math.min(1, v))
  return [r.u0 + su * (r.u1 - r.u0), r.v0 + sv * (r.v1 - r.v0)]
}

// ---------- 2. Normalized Bone Palettes (EXACT P3D2 layout matching PerchGlRig.java!) ----------
const hipsP = nodePos('J_Bip_C_Hips')
const BODY_BONES = [
  { name: 'Hips',       parent: -1, pos: hipsP },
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
  { name: 'L_Hem',      parent: 0,  pos: nodePos('J_Bip_L_UpperLeg') },
  { name: 'R_Hem',      parent: 0,  pos: nodePos('J_Bip_R_UpperLeg') },
]
function makeHandBones(S) {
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

function mapBodyJoint(vrmName) {
  const b = (nm, w) => [bodyBoneId.get(nm), w]
  if (FULL_FINGER_ID.has(vrmName)) return [[FULL_FINGER_ID.get(vrmName), 1]]
  switch (vrmName) {
    case 'Root':
    case 'J_Bip_C_Hips':       return [b('Hips', 1)]
    case 'J_Bip_C_Spine':      return [b('Spine', 1)]
    case 'J_Bip_C_Chest':      return [b('Chest', 1)]
    case 'J_Bip_C_UpperChest':
    case 'J_Sec_L_Bust1':
    case 'J_Sec_L_Bust2':
    case 'J_Sec_R_Bust1':
    case 'J_Sec_R_Bust2':
    case 'J_Sec_C_Hood':
    case 'J_Sec_C_Hood_end':
    case 'J_Sec_L_HoodString1':
    case 'J_Sec_L_HoodString2':
    case 'J_Sec_L_HoodString2_end':
    case 'J_Sec_R_HoodString1':
    case 'J_Sec_R_HoodString2':
    case 'J_Sec_R_HoodString2_end': return [b('UpperChest', 1)]
    case 'J_Bip_C_Neck':       return [b('Neck', 1)]
    case 'J_Bip_C_Head':
    case 'J_Adj_L_FaceEye':
    case 'J_Adj_R_FaceEye':    return [b('Head', 1)]
    case 'J_Bip_L_Shoulder':   return [b('L_Shoulder', 1)]
    case 'J_Bip_L_UpperArm':   return [b('L_UpperArm', 1)]
    case 'J_Bip_L_LowerArm':   return [b('L_LowerArm', 1)]
    case 'J_Bip_L_Hand':
    case 'J_Bip_L_Thumb3_end':
    case 'J_Bip_L_Index3_end':
    case 'J_Bip_L_Middle3_end':
    case 'J_Bip_L_Ring3_end':
    case 'J_Bip_L_Little3_end': return [b('L_Hand', 1)]
    case 'J_Bip_R_Shoulder':   return [b('R_Shoulder', 1)]
    case 'J_Bip_R_UpperArm':   return [b('R_UpperArm', 1)]
    case 'J_Bip_R_LowerArm':   return [b('R_LowerArm', 1)]
    case 'J_Bip_R_Hand':
    case 'J_Bip_R_Thumb3_end':
    case 'J_Bip_R_Index3_end':
    case 'J_Bip_R_Middle3_end':
    case 'J_Bip_R_Ring3_end':
    case 'J_Bip_R_Little3_end': return [b('R_Hand', 1)]
    case 'J_Bip_L_UpperLeg':   return [b('L_UpperLeg', 1)]
    case 'J_Bip_L_LowerLeg':   return [b('L_LowerLeg', 1)]
    case 'J_Bip_L_Foot':       return [b('L_Foot', 1)]
    case 'J_Bip_L_ToeBase':
    case 'J_Bip_L_ToeBase_end': return [b('L_Toe', 1)]
    case 'J_Bip_R_UpperLeg':   return [b('R_UpperLeg', 1)]
    case 'J_Bip_R_LowerLeg':   return [b('R_LowerLeg', 1)]
    case 'J_Bip_R_Foot':       return [b('R_Foot', 1)]
    case 'J_Bip_R_ToeBase':
    case 'J_Bip_R_ToeBase_end': return [b('R_Toe', 1)]
    default:
      if (vrmName.startsWith('HairJoint-')) return [b('Head', 1)]
      throw new Error('Unmapped AvatarSample_A body joint: ' + vrmName)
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

// Hair springs (7 VRM 0.x chains -> 1 Head + 7*2 = 15 hair bones!)
const vrmBoneGroups = json.extensions.VRM.secondaryAnimation.boneGroups.filter(g => g.comment === '' && g.bones.length > 0)
const HAIR_BONES = [{ name: 'Head', parent: -1, pos: nodePos('J_Bip_C_Head'), stiffness: 1, drag: 1, isTip: false, strand: -1 }]
const hairNodeToBone = new Map()

function collectChain(rootNodeIdx) {
  const chain = []
  let cur = rootNodeIdx
  while (cur !== undefined && cur >= 0) {
    chain.push(cur)
    const ch = json.nodes[cur].children || []
    cur = ch.length > 0 ? ch[0] : -1
  }
  return chain
}

vrmBoneGroups.forEach((g, sIdx) => {
  const fullChain = collectChain(g.bones[0])
  const endIdx = fullChain[fullChain.length - 1]
  const active = fullChain.length > 1 ? fullChain.slice(0, -1) : fullChain
  const split = Math.max(1, Math.ceil(active.length / 2))
  const seg0 = active.slice(0, split)
  const seg1 = active.slice(split)

  const b0 = HAIR_BONES.length
  const tail0 = seg1.length > 0 ? nodePos(seg1[0]) : nodePos(endIdx)
  HAIR_BONES.push({
    name: `Hair_${sIdx}_0`, parent: 0, pos: nodePos(seg0[0]),
    stiffness: g.stiffiness ?? 0.75, drag: g.dragForce ?? 0.4,
    isTip: false, strand: sIdx, tail: tail0,
  })
  for (const ni of seg0) hairNodeToBone.set(json.nodes[ni].name, b0)

  if (seg1.length > 0) {
    const b1 = HAIR_BONES.length
    HAIR_BONES.push({
      name: `Hair_${sIdx}_1`, parent: b0, pos: nodePos(seg1[0]),
      stiffness: g.stiffiness ?? 0.75, drag: g.dragForce ?? 0.4,
      isTip: true, strand: sIdx, tail: nodePos(endIdx),
    })
    for (const ni of seg1) hairNodeToBone.set(json.nodes[ni].name, b1)
  }
})

function mapHairJoint(vrmName) {
  if (hairNodeToBone.has(vrmName)) return [[hairNodeToBone.get(vrmName), 1]]
  return [[0, 1]]
}

// ---------- 3. Compacted Geometry Extraction (avoids 588k unreferenced Hair slots!) ----------
function remapWeights4(rawJ, rawW, skinJoints, mapper) {
  const accum = new Map()
  for (let k = 0; k < 4; k++) {
    const w = rawW[k]
    if (w <= 1e-4) continue
    const vrmName = json.nodes[skinJoints[Math.round(rawJ[k])]].name
    for (const [bi, frac] of mapper(vrmName)) accum.set(bi, (accum.get(bi) || 0) + w * frac)
  }
  const top = [...accum.entries()].sort((a, b) => b[1] - a[1]).slice(0, 4)
  while (top.length < 4) top.push([0, 0])
  const sum = top.reduce((s, e) => s + e[1], 0) || 1
  const ji = new Uint8Array(4), wi = new Uint8Array(4)
  let wSum = 0
  for (let k = 0; k < 4; k++) {
    ji[k] = top[k][0]
    const v = Math.round((top[k][1] / sum) * 255)
    wi[k] = v; wSum += v
  }
  wi[0] = Math.max(0, Math.min(255, wi[0] + (255 - wSum)))
  return [ji, wi]
}

function computeSmoothOutlineNormals(pos, nrm) {
  const count = pos.length / 3
  const sumMap = new Map()
  for (let i = 0; i < count; i++) {
    const key = Math.round(pos[i*3]*5000)+','+Math.round(pos[i*3+1]*5000)+','+Math.round(pos[i*3+2]*5000)
    let acc = sumMap.get(key)
    if (!acc) { acc = [0,0,0]; sumMap.set(key, acc) }
    acc[0] += nrm[i*3]; acc[1] += nrm[i*3+1]; acc[2] += nrm[i*3+2]
  }
  const out = new Float32Array(pos.length)
  for (let i = 0; i < count; i++) {
    const key = Math.round(pos[i*3]*5000)+','+Math.round(pos[i*3+1]*5000)+','+Math.round(pos[i*3+2]*5000)
    const acc = sumMap.get(key)
    const l = Math.hypot(acc[0], acc[1], acc[2]) || 1
    out[i*3] = acc[0]/l; out[i*3+1] = acc[1]/l; out[i*3+2] = acc[2]/l
  }
  return out
}

function matKindOf(matName) {
  if (matName.includes('_SKIN')) return 0
  if (matName.includes('_CLOTH')) return 1
  if (matName.includes('_HAIR')) return 2
  return 3
}

// Keep reference maps for Face morph extraction!
function buildGroupCompacted(meshName, jointMapper, isHair, painterOrder) {
  const node = json.nodes.find(n => n.mesh !== undefined && json.meshes[n.mesh].name === meshName)
  const skin = json.skins[node.skin]
  const mesh = json.meshes[node.mesh]

  const allPrims = mesh.primitives.map((p, idx) => ({ p, idx, name: json.materials[p.material].name }))
  if (painterOrder) {
    allPrims.sort((a, b) => {
      const ia = painterOrder.indexOf(a.name), ib = painterOrder.indexOf(b.name)
      return (ia < 0 ? 99 : ia) - (ib < 0 ? 99 : ib)
    })
  } else {
    // Group hair primitives by material so we emit only 4 submeshes instead of 73!
    allPrims.sort((a, b) => a.name.localeCompare(b.name))
  }

  // Cache accessor arrays per bufferView/index so shared 73 hair prims only decode once!
  const accCache = new Map()
  const getAcc = (id) => {
    if (!accCache.has(id)) accCache.set(id, readAccessor(id))
    return accCache.get(id)
  }

  const posList = [], nrmList = [], uvList = [], jntList = [], wgtList = [], idxList = []
  const submeshes = []
  const primMaps = [] // for Face morph target index remapping
  let vBase = 0, iBase = 0

  for (const { p, name: matName } of allPrims) {
    const pPos = getAcc(p.attributes.POSITION)
    const pNrm = getAcc(p.attributes.NORMAL)
    const pUv = getAcc(p.attributes.TEXCOORD_0)
    const pJ = getAcc(p.attributes.JOINTS_0)
    const pW = getAcc(p.attributes.WEIGHTS_0)
    const pIdx = getAcc(p.indices)

    // Compact only referenced vertices! Skip triangles fully inside alpha=0 masked cutout areas (e.g. phantom long skirt!)
    const used = new Map()
    const localToGlobal = []
    const isBodyCutout = !isHair && (matName.includes('Bottoms') || matName.includes('Tops'))
    const sampleAtlasAlpha = (au, av) => {
      const px = Math.max(0, Math.min(ATLAS_SIZE - 1, Math.round(au * (ATLAS_SIZE - 1))))
      const py = Math.max(0, Math.min(ATLAS_SIZE - 1, Math.round(av * (ATLAS_SIZE - 1))))
      return atlas.data[(py * ATLAS_SIZE + px) * 4 + 3]
    }
    let keptIdxCount = 0
    for (let i = 0; i < pIdx.length; i += 3) {
      const l0 = Math.round(pIdx[i]), l1 = Math.round(pIdx[i + 1]), l2 = Math.round(pIdx[i + 2])
      if (isBodyCutout) {
        const [u0, v0] = remapUV(matName, pUv[l0 * 2], pUv[l0 * 2 + 1], false)
        const [u1, v1] = remapUV(matName, pUv[l1 * 2], pUv[l1 * 2 + 1], false)
        const [u2, v2] = remapUV(matName, pUv[l2 * 2], pUv[l2 * 2 + 1], false)
        const maxA = Math.max(
          sampleAtlasAlpha(u0, v0),
          sampleAtlasAlpha(u1, v1),
          sampleAtlasAlpha(u2, v2),
          sampleAtlasAlpha((u0 + u1 + u2) / 3, (v0 + v1 + v2) / 3)
        )
        if (maxA < 32) continue
      }
      for (const lv of [l0, l1, l2]) {
        let gv = used.get(lv)
        if (gv === undefined) {
          gv = vBase++
          used.set(lv, gv)
          localToGlobal.push([lv, gv])
          // Rotate 180° around Y: (x, y, z) -> (-x, y, -z)
          posList.push(-pPos[lv * 3], pPos[lv * 3 + 1], -pPos[lv * 3 + 2])
          nrmList.push(-pNrm[lv * 3], pNrm[lv * 3 + 1], -pNrm[lv * 3 + 2])
          const [ru, rv] = remapUV(matName, pUv[lv * 2], pUv[lv * 2 + 1], isHair)
          uvList.push(ru, rv)
          const [ji, wi] = remapWeights4(
            [pJ[lv * 4], pJ[lv * 4 + 1], pJ[lv * 4 + 2], pJ[lv * 4 + 3]],
            [pW[lv * 4], pW[lv * 4 + 1], pW[lv * 4 + 2], pW[lv * 4 + 3]],
            skin.joints,
            jointMapper
          )
          jntList.push(ji[0], ji[1], ji[2], ji[3])
          wgtList.push(wi[0], wi[1], wi[2], wi[3])
        }
        idxList.push(gv)
        keptIdxCount++
      }
    }

    const last = submeshes[submeshes.length - 1]
    if (last && last.name === matName) {
      last.indexCount += keptIdxCount
    } else {
      const mk = matKindOf(matName)
      // Match soft pastel lavender/warm shadow palette!
      const shade = mk === 0 ? [0.97, 0.85, 0.88] : mk === 2 ? [0.82, 0.75, 0.82] : [0.86, 0.84, 0.94]
      submeshes.push({
        name: matName,
        indexOffset: iBase,
        indexCount: keptIdxCount,
        matKind: mk,
        shadeColor: shade,
        hasOutline: mk <= 1 || matName.includes('Face_00_SKIN'),
        outlineWidth: mk === 0 ? 0.0018 : 0.0020,
        doubleSided: isHair || matName.includes('Tops') || matName.includes('Bottoms'),
      })
    }
    primMaps.push({ p, used })
    iBase += keptIdxCount
  }

  const pos = new Float32Array(posList)
  const nrm = new Float32Array(nrmList)
  const uv = new Float32Array(uvList)
  const jnts = new Uint8Array(jntList)
  const wgts = new Uint8Array(wgtList)
  const indices = new Uint16Array(idxList)
  const oNrm = computeSmoothOutlineNormals(pos, nrm)
  return { pos, nrm, oNrm, uv, jnts, wgts, indices, submeshes, primMaps, vertCount: vBase, triCount: idxList.length / 3 }
}

const bodyGroup = buildGroupCompacted('Body.baked', mapBodyJoint, false, [
  'F00_000_00_Body_00_SKIN',
  'F00_008_01_Bottoms_01_CLOTH',
  'F00_001_01_Shoes_01_CLOTH',
  'F00_006_01_Tops_01_CLOTH',
])
const faceGroup = buildGroupCompacted('Face.baked', mapFaceJoint, false, [
  'F00_000_00_Face_00_SKIN',
  'F00_000_00_FaceMouth_00_FACE',
  'F00_000_00_EyeWhite_00_EYE',
  'F00_000_00_EyeIris_00_EYE',
  'F00_000_00_EyeHighlight_00_EYE',
  'F00_000_00_FaceEyeline_00_FACE',
  'F00_000_00_FaceEyelash_00_FACE',
  'F00_000_00_FaceBrow_00_FACE',
  'F00_000_00_EyeExtra_01_EYE',
])
const hairGroup = buildGroupCompacted('Hair001.baked', mapHairJoint, true, null)

// Split Body_00_SKIN submesh into Core (24) + L_HAND (16) + R_HAND (16)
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
  const pos = new Float32Array(nv * 3), nrm = new Float32Array(nv * 3), oNrm = new Float32Array(nv * 3), uv = new Float32Array(nv * 2)
  const jnts = new Uint8Array(nv * 4), wgts = new Uint8Array(nv * 4)
  for (const [ov, ni] of map.entries()) {
    pos.set(src.pos.subarray(ov*3, ov*3+3), ni*3)
    nrm.set(src.nrm.subarray(ov*3, ov*3+3), ni*3)
    oNrm.set(src.oNrm.subarray(ov*3, ov*3+3), ni*3)
    uv.set(src.uv.subarray(ov*2, ov*2+2), ni*2)
    for (let k = 0; k < 4; k++) {
      jnts[ni*4+k] = jointRemap(src.jnts[ov*4+k])
      wgts[ni*4+k] = src.wgts[ov*4+k]
    }
  }
  return { pos, nrm, oNrm, uv, jnts, wgts, indices: idx, submeshes: [{ ...subMeta, indexOffset: 0, indexCount: idx.length }], vertCount: nv, triCount: triList.length }
}

function splitHands(group) {
  const s0 = group.submeshes[0]
  const coreS0 = [], lTris = [], rTris = []
  const hasRange = (vi, lo, hi) => {
    for (let k = 0; k < 4; k++) if (group.wgts[vi*4+k] > 0 && group.jnts[vi*4+k] >= lo && group.jnts[vi*4+k] <= hi) return true
    return false
  }
  const F = s0.indexCount / 3
  for (let f = 0; f < F; f++) {
    const a = group.indices[s0.indexOffset+f*3], b = group.indices[s0.indexOffset+f*3+1], c = group.indices[s0.indexOffset+f*3+2]
    if (hasRange(a, L_FINGER_BASE, L_FINGER_BASE+14) || hasRange(b, L_FINGER_BASE, L_FINGER_BASE+14) || hasRange(c, L_FINGER_BASE, L_FINGER_BASE+14)) lTris.push([a,b,c])
    else if (hasRange(a, R_FINGER_BASE, R_FINGER_BASE+14) || hasRange(b, R_FINGER_BASE, R_FINGER_BASE+14) || hasRange(c, R_FINGER_BASE, R_FINGER_BASE+14)) rTris.push([a,b,c])
    else coreS0.push([a,b,c])
  }
  const lHandGroup = buildSubGroupFromTris(group, lTris, s0, j => (j >= L_FINGER_BASE && j <= L_FINGER_BASE+14) ? (j - L_FINGER_BASE + 1) : 0)
  const rHandGroup = buildSubGroupFromTris(group, rTris, s0, j => (j >= R_FINGER_BASE && j <= R_FINGER_BASE+14) ? (j - R_FINGER_BASE + 1) : 0)
  const restStart = s0.indexOffset + s0.indexCount
  const restLen = group.indices.length - restStart
  const outIdx = new Uint16Array(coreS0.length * 3 + restLen)
  for (let f = 0; f < coreS0.length; f++) {
    outIdx[f*3] = coreS0[f][0]; outIdx[f*3+1] = coreS0[f][1]; outIdx[f*3+2] = coreS0[f][2]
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

// Check exact world Y bounds after rotY180
let minY = 99, maxY = -99
for (const g of [bodyGroup, faceGroup, hairGroup]) {
  for (let i = 1; i < g.pos.length; i += 3) {
    minY = Math.min(minY, g.pos[i]); maxY = Math.max(maxY, g.pos[i])
  }
}

// ---------- 4. Extract 13 Sparse Morphs straight from VRM 0.x blendShapeMaster ----------
const bsGroups = json.extensions.VRM.blendShapeMaster.blendShapeGroups
function findMorphIdx(name) {
  const g = bsGroups.find(x => x.name === name)
  if (!g || !g.binds || !g.binds.length) return -1
  return g.binds[0].index
}
const MORPH_SPECS = [
  ['blink',      findMorphIdx('Blink')],
  ['blinkLeft',  findMorphIdx('Blink_L')],
  ['blinkRight', findMorphIdx('Blink_R')],
  ['happy',      findMorphIdx('Joy')],
  ['relaxed',    findMorphIdx('Fun')],
  ['angry',      findMorphIdx('Angry')],
  ['sad',        findMorphIdx('Sorrow')],
  ['surprised',  findMorphIdx('Surprised')],
  ['oh',         findMorphIdx('O')],
  ['aa',         findMorphIdx('A')],
  ['ee',         findMorphIdx('E')],
  ['ih',         findMorphIdx('I')],
  ['ou',         findMorphIdx('U')],
]
const QUANT = 10000
const morphs = []
for (const [mName, tIdx] of MORPH_SPECS) {
  const entries = []
  if (tIdx >= 0) {
    for (const pm of faceGroup.primMaps) {
      const t = pm.p.targets?.[tIdx]
      if (!t || t.POSITION === undefined) continue
      const dPos = readAccessor(t.POSITION)
      for (const [lv, gv] of pm.used.entries()) {
        // Rotate morph delta by 180° around Y: (dx, dy, dz) -> (-dx, dy, -dz)
        const qx = Math.round(-dPos[lv * 3] * QUANT)
        const qy = Math.round(dPos[lv * 3 + 1] * QUANT)
        const qz = Math.round(-dPos[lv * 3 + 2] * QUANT)
        if (qx !== 0 || qy !== 0 || qz !== 0) {
          entries.push([
            gv,
            Math.max(-32767, Math.min(32767, qx)),
            Math.max(-32767, Math.min(32767, qy)),
            Math.max(-32767, Math.min(32767, qz)),
          ])
        }
      }
    }
  }
  morphs.push({ name: mName, entries })
}

// ---------- 5. Write Compact Binary avatar_a.p3d (exact P3D2 format!) ----------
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
  str(s) { const sb = Buffer.from(s, 'utf8'); this.u16(sb.length); this.push(sb) }
  toBuffer() { return Buffer.concat(this.chunks, this.len) }
}

const meta = json.extensions.VRM.meta
const attrText = `${meta.title || 'AvatarSample_A'} by ${meta.author || 'VRoid'} | commercial:${meta.commercialUssageName || 'Allow'}`

const w2 = new BinWriter()
w2.bytes(Buffer.from('P3D2', 'ascii'))
w2.u16(2); w2.u16(0)
w2.str(attrText)
w2.f32(minY); w2.f32(maxY)

for (const palette of [BODY_BONES, L_HAND_BONES, R_HAND_BONES, FACE_BONES]) {
  w2.u16(palette.length)
  for (const b of palette) {
    w2.i16(b.parent)
    w2.f32(b.pos[0]); w2.f32(b.pos[1]); w2.f32(b.pos[2])
  }
}
w2.u16(HAIR_BONES.length)
for (const b of HAIR_BONES) {
  w2.i16(b.parent)
  w2.f32(b.pos[0]); w2.f32(b.pos[1]); w2.f32(b.pos[2])
  w2.f32(b.stiffness ?? 0.5); w2.f32(b.drag ?? 0.4)
  w2.u8(b.isTip ? 1 : 0); w2.u8((b.strand + 1) & 0xFF)
  const t = b.tail || b.pos
  w2.f32(t[0]); w2.f32(t[1]); w2.f32(t[2])
}

function writeMeshGroup(g, texUnitId) {
  w2.u8(texUnitId)
  w2.u16(g.vertCount)
  w2.u32(g.indices.length)
  w2.f32arr(g.pos)
  const attrBuf = Buffer.alloc(g.vertCount * 40)
  for (let i = 0; i < g.vertCount; i++) {
    const o = i * 40
    attrBuf.writeFloatLE(g.nrm[i*3], o+0)
    attrBuf.writeFloatLE(g.nrm[i*3+1], o+4)
    attrBuf.writeFloatLE(g.nrm[i*3+2], o+8)
    attrBuf.writeFloatLE(g.oNrm[i*3], o+12)
    attrBuf.writeFloatLE(g.oNrm[i*3+1], o+16)
    attrBuf.writeFloatLE(g.oNrm[i*3+2], o+20)
    attrBuf.writeFloatLE(g.uv[i*2], o+24)
    attrBuf.writeFloatLE(g.uv[i*2+1], o+28)
    attrBuf.writeUInt8(g.jnts[i*4], o+32)
    attrBuf.writeUInt8(g.jnts[i*4+1], o+33)
    attrBuf.writeUInt8(g.jnts[i*4+2], o+34)
    attrBuf.writeUInt8(g.jnts[i*4+3], o+35)
    attrBuf.writeUInt8(g.wgts[i*4], o+36)
    attrBuf.writeUInt8(g.wgts[i*4+1], o+37)
    attrBuf.writeUInt8(g.wgts[i*4+2], o+38)
    attrBuf.writeUInt8(g.wgts[i*4+3], o+39)
  }
  w2.push(attrBuf)
  w2.u16arr(g.indices)
  w2.u16(g.submeshes.length)
  for (const s of g.submeshes) {
    w2.u32(s.indexOffset); w2.u32(s.indexCount)
    w2.u8(s.matKind); w2.u8((s.hasOutline ? 1 : 0) | (s.doubleSided ? 2 : 0))
    w2.f32(s.shadeColor[0]); w2.f32(s.shadeColor[1]); w2.f32(s.shadeColor[2])
    w2.f32(s.outlineWidth)
  }
}

writeMeshGroup(bodyGroup, 0)
writeMeshGroup(lHandGroup, 0)
writeMeshGroup(rHandGroup, 0)
writeMeshGroup(faceGroup, 0)
writeMeshGroup(hairGroup, 1)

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
const p3dPath = resolve(OUT_DIR, 'avatar_a.p3d')
writeFileSync(p3dPath, p3dBuf)

const ab = readFileSync(atlasPath).length
const hb = readFileSync(hairTexPath).length
console.log('=== AVATARSAMPLE_A P3D2 EXPORT COMPLETE ===')
console.log(`avatar_a.p3d       : ${(p3dBuf.length/1024).toFixed(1)} KB`)
console.log(`avatar_a_atlas.png : ${(ab/1024).toFixed(1)} KB (1024x1024 RGBA)`)
console.log(`avatar_a_hair.png  : ${(hb/1024).toFixed(1)} KB (256x1024 4-band RGBA)`)
console.log(`TOTAL disk         : ${((p3dBuf.length+ab+hb)/1024).toFixed(1)} KB`)
console.log(`Y range            : ${minY.toFixed(3)} .. ${maxY.toFixed(3)}`)
console.log(`BODY   : ${bodyGroup.vertCount}v / ${bodyGroup.triCount}t (${BODY_BONES.length} bones)`)
console.log(`L_HAND : ${lHandGroup.vertCount}v / ${lHandGroup.triCount}t (${L_HAND_BONES.length} bones)`)
console.log(`R_HAND : ${rHandGroup.vertCount}v / ${rHandGroup.triCount}t (${R_HAND_BONES.length} bones)`)
console.log(`FACE   : ${faceGroup.vertCount}v / ${faceGroup.triCount}t (${FACE_BONES.length} bones)`)
console.log(`HAIR   : ${hairGroup.vertCount}v / ${hairGroup.triCount}t (${HAIR_BONES.length} bones)`)
console.log(`TOTAL  : ${bodyGroup.triCount + lHandGroup.triCount + rHandGroup.triCount + faceGroup.triCount + hairGroup.triCount} tris`)
console.log(`MORPHS : ${morphs.map(m => `${m.name}:${m.entries.length}`).join(', ')}`)
