/**
 * bake-vrma.mjs — Retargets VRMC_vrm_animation (.vrma) and FBX2glTF-embedded Mixamo glTF
 * mocap clips into ultra-compact binary P3A1 clips for Perch 3.10.0 (zero-GC NLERP playback
 * on PowerVR GE8320 / Realme C2).
 *
 * Usage (from repo root):
 *   node seamless-work/render-3d/bake-vrma.mjs [vrmaDir] [outDir]
 *
 * Output format (P3A1, little-endian):
 *   magic       : 4 bytes ("P3A1")
 *   fps         : uint16  (20 Hz; smoothly NLERP'd at 60 fps in PerchGlRig.java)
 *   frameCount  : uint16
 *   durationSec : float32
 *   flags       : uint16  (bit 0 = hasHipsPos)
 *   Per frame (198 bytes):
 *     hipsDx, hipsDy, hipsDz : 3 x int16 (scale 1000.0 -> +/-32.7 m, 1 mm precision)
 *     24 core bones          : 24 x 4 x int16 unit quaternion (x,y,z,w * 32767)
 */
import { readFileSync, writeFileSync, mkdirSync, existsSync } from 'node:fs'
import { resolve } from 'node:path'

const DEFAULT_VRMA_DIR = 'C:/Users/msi/.gemini/antigravity/brain/e93771a7-23d3-4afb-b3e8-752191c596fe/scratch/vrma'
const VRMA_DIR = resolve(process.argv[2] || DEFAULT_VRMA_DIR)
const OUT_DIR = resolve(process.argv[3] || 'seamless-work/assets/anims')
const TARGET_FPS = 20

// Exact PerchGlRig.java / P3D2 core bone order (24 bones)
const P3D_BONES = [
  'hips', 'spine', 'chest', 'upperChest', 'neck', 'head',
  'leftShoulder', 'leftUpperArm', 'leftLowerArm', 'leftHand',
  'rightShoulder', 'rightUpperArm', 'rightLowerArm', 'rightHand',
  'leftUpperLeg', 'leftLowerLeg', 'leftFoot', 'leftToes',
  'rightUpperLeg', 'rightLowerLeg', 'rightFoot', 'rightToes',
  // 22: leftHem, 23: rightHem (always identity in P3A1; driven dynamically by leg springs)
]
const P3D_PARENTS = [
  -1, 0, 1, 2, 3, 4,
   3, 6, 7, 8,
   3, 10, 11, 12,
   0, 14, 15, 16,
   0, 18, 19, 20,
   0, 0,
]

// Clip catalog: output name, source file, options
const CLIPS = [
  { name: 'rumba',      file: 'rumbaDancing.vrma',   inPlaceX: false, inPlaceZ: true,  scaleXZ: 0.72, wristKeep: 0.30, maxWristDeg: 22 },
  { name: 'hiphop',     file: 'hipHopDancing.vrma',  inPlaceX: false, inPlaceZ: true,  scaleXZ: 0.75, wristKeep: 0.30, maxWristDeg: 22, armOutPad: 0.09 },
  { name: 'wave',       file: 'waving.vrma',         inPlaceX: true,  inPlaceZ: true,  scaleXZ: 0.50, wristKeep: 0.35, maxWristDeg: 24 },
  { name: 'happy_idle', file: 'happyIdle.vrma',      inPlaceX: true,  inPlaceZ: true,  scaleXZ: 0.65, wristKeep: 0.35, maxWristDeg: 22 },
  { name: 'thinking',   file: 'mit_Thinking.vrma',   inPlaceX: true,  inPlaceZ: true,  scaleXZ: 0.60, wristKeep: 0.55, maxWristDeg: 28 },
  { name: 'clap',       file: 'mit_Clapping.vrma',   inPlaceX: true,  inPlaceZ: true,  scaleXZ: 0.60, wristKeep: 0.55, maxWristDeg: 28, minHandGap: 0.085 },
  { name: 'relax',      file: 'mit_Relax.vrma',      inPlaceX: true,  inPlaceZ: true,  scaleXZ: 0.60, wristKeep: 0.55, maxWristDeg: 28 },
]

// ---------- Quaternion / Vector helpers ----------
function qNorm(q) {
  const l = Math.hypot(q[0], q[1], q[2], q[3])
  if (l < 1e-8) return [0, 0, 0, 1]
  return [q[0] / l, q[1] / l, q[2] / l, q[3] / l]
}
function qConj(q) { return [-q[0], -q[1], -q[2], q[3]] }
function qMul(a, b) {
  return [
    a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
    a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
    a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
    a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2],
  ]
}
function qSlerp(a, b, t) {
  let bx = b[0], by = b[1], bz = b[2], bw = b[3]
  let dot = a[0] * bx + a[1] * by + a[2] * bz + a[3] * bw
  if (dot < 0) { dot = -dot; bx = -bx; by = -by; bz = -bz; bw = -bw }
  if (dot > 0.9995) {
    return qNorm([
      a[0] + (bx - a[0]) * t,
      a[1] + (by - a[1]) * t,
      a[2] + (bz - a[2]) * t,
      a[3] + (bw - a[3]) * t,
    ])
  }
  const theta = Math.acos(Math.min(1, Math.max(-1, dot)))
  const s = Math.sin(theta)
  const w0 = Math.sin((1 - t) * theta) / s
  const w1 = Math.sin(t * theta) / s
  return qNorm([
    a[0] * w0 + bx * w1,
    a[1] * w0 + by * w1,
    a[2] * w0 + bz * w1,
    a[3] * w0 + bw * w1,
  ])
}
function rotVec(q, v) {
  const tx = 2 * (q[1] * v[2] - q[2] * v[1])
  const ty = 2 * (q[2] * v[0] - q[0] * v[2])
  const tz = 2 * (q[0] * v[1] - q[1] * v[0])
  return [
    v[0] + q[3] * tx + (q[1] * tz - q[2] * ty),
    v[1] + q[3] * ty + (q[2] * tx - q[0] * tz),
    v[2] + q[3] * tz + (q[0] * ty - q[1] * tx),
  ]
}
function qDot(a, b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3] }

// ---------- Load perch.p3d rest positions for grounding + FK verification ----------
function loadP3dRestPositions(p3dPath) {
  const b = readFileSync(p3dPath)
  let o = 8
  const attrLen = b.readUInt16LE(o); o += 2 + attrLen + 8
  const bCnt = b.readUInt16LE(o); o += 2
  const pos = []
  for (let i = 0; i < bCnt; i++) {
    o += 2
    pos.push([b.readFloatLE(o), b.readFloatLE(o + 4), b.readFloatLE(o + 8)])
    o += 12
  }
  return pos
}

const PERCH_REST = loadP3dRestPositions(resolve('seamless-work/assets/perch3d/perch.p3d'))
const AVATAR_A_REST = loadP3dRestPositions(resolve('seamless-work/assets/perch3d/avatar_a.p3d'))
const PERCH_HIPS_Y = PERCH_REST[0][1]
const PERCH_FOOT_Y = Math.min(PERCH_REST[16][1], PERCH_REST[20][1])

function evalRigFK(restPos, localQs, hipsD) {
  const wq = new Array(24)
  const wp = new Array(24)
  for (let i = 0; i < 24; i++) {
    const p = P3D_PARENTS[i]
    if (p < 0) {
      wq[i] = localQs[i]
      wp[i] = [restPos[i][0] + hipsD[0], restPos[i][1] + hipsD[1], restPos[i][2] + hipsD[2]]
    } else {
      wq[i] = qMul(wq[p], localQs[i])
      const d = [restPos[i][0] - restPos[p][0], restPos[i][1] - restPos[p][1], restPos[i][2] - restPos[p][2]]
      const r = rotVec(wq[p], d)
      wp[i] = [wp[p][0] + r[0], wp[p][1] + r[1], wp[p][2] + r[2]]
    }
  }
  return { wq, wp }
}
function evalPerchFK(localQs, hipsD) { return evalRigFK(PERCH_REST, localQs, hipsD) }

// ---------- Parse GLB or plain JSON glTF VRMA ----------
function parseVrma(filePath) {
  const raw = readFileSync(filePath)
  let json, bin
  if (raw.toString('ascii', 0, 4) === 'glTF') {
    const jsonLen = raw.readUInt32LE(12)
    json = JSON.parse(raw.toString('utf8', 20, 20 + jsonLen))
    bin = raw.subarray(20 + jsonLen + 8)
  } else {
    json = JSON.parse(raw.toString('utf8'))
    const uri = json.buffers[0].uri
    bin = Buffer.from(uri.slice(uri.indexOf(',') + 1), 'base64')
  }
  return { json, bin }
}

function readAccessor(json, bin, idx) {
  const acc = json.accessors[idx]
  const bv = json.bufferViews[acc.bufferView]
  const compMap = { 5120: 1, 5121: 1, 5122: 2, 5123: 2, 5125: 4, 5126: 4 }
  const typeCount = { SCALAR: 1, VEC2: 2, VEC3: 3, VEC4: 4 }
  const cc = typeCount[acc.type]
  const csize = compMap[acc.componentType]
  if (acc.componentType !== 5126) throw new Error('Expected float32 accessor, got ' + acc.componentType)
  const stride = bv.byteStride || csize * cc
  const base = (bv.byteOffset || 0) + (acc.byteOffset || 0)
  const out = new Float32Array(acc.count * cc)
  for (let i = 0; i < acc.count; i++) {
    const o = base + i * stride
    for (let c = 0; c < cc; c++) out[i * cc + c] = bin.readFloatLE(o + c * 4)
  }
  return { data: out, count: acc.count, cc }
}

function sampleTrack(track, t, isQuat) {
  const times = track.times
  const vals = track.values
  const n = times.length
  if (n === 0) return isQuat ? [0, 0, 0, 1] : [0, 0, 0]
  if (t <= times[0]) {
    return isQuat ? qNorm([vals[0], vals[1], vals[2], vals[3]]) : [vals[0], vals[1], vals[2]]
  }
  if (t >= times[n - 1]) {
    const o = (n - 1) * (isQuat ? 4 : 3)
    return isQuat ? qNorm([vals[o], vals[o + 1], vals[o + 2], vals[o + 3]]) : [vals[o], vals[o + 1], vals[o + 2]]
  }
  let lo = 0, hi = n - 1
  while (hi - lo > 1) {
    const mid = (lo + hi) >> 1
    if (times[mid] <= t) lo = mid; else hi = mid
  }
  const dt = times[hi] - times[lo]
  const u = dt > 1e-6 ? (t - times[lo]) / dt : 0
  if (isQuat) {
    const o0 = lo * 4, o1 = hi * 4
    const a = [vals[o0], vals[o0 + 1], vals[o0 + 2], vals[o0 + 3]]
    const b = [vals[o1], vals[o1 + 1], vals[o1 + 2], vals[o1 + 3]]
    return qSlerp(a, b, u)
  }
  const o0 = lo * 3, o1 = hi * 3
  return [
    vals[o0] + (vals[o1] - vals[o0]) * u,
    vals[o0 + 1] + (vals[o1 + 1] - vals[o0 + 1]) * u,
    vals[o0 + 2] + (vals[o1 + 2] - vals[o0 + 2]) * u,
  ]
}

function bakeClip(spec) {
  const srcPath = resolve(VRMA_DIR, spec.file)
  if (!existsSync(srcPath)) {
    console.warn(`SKIP ${spec.name}: missing ${srcPath}`)
    return null
  }
  const { json, bin } = parseVrma(srcPath)
  const anim = json.animations[0]
  const hb = json.extensions.VRMC_vrm_animation.humanoid.humanBones

  // Compute node parents & rest world rotations
  const nCnt = json.nodes.length
  const parentOf = new Int32Array(nCnt).fill(-1)
  for (let i = 0; i < nCnt; i++) {
    for (const ch of json.nodes[i].children || []) parentOf[ch] = i
  }
  const restWorldQ = new Array(nCnt)
  const restWorldP = new Array(nCnt)
  function getRestWorld(i) {
    if (restWorldQ[i]) return
    const n = json.nodes[i]
    const t = n.translation || [0, 0, 0]
    const r = n.rotation ? qNorm(n.rotation) : [0, 0, 0, 1]
    if (parentOf[i] < 0) {
      restWorldQ[i] = r
      restWorldP[i] = t.slice()
    } else {
      getRestWorld(parentOf[i])
      restWorldQ[i] = qMul(restWorldQ[parentOf[i]], r)
      const rt = rotVec(restWorldQ[parentOf[i]], t)
      restWorldP[i] = [restWorldP[parentOf[i]][0] + rt[0], restWorldP[parentOf[i]][1] + rt[1], restWorldP[parentOf[i]][2] + rt[2]]
    }
  }
  for (let i = 0; i < nCnt; i++) getRestWorld(i)

  // Map animation channels by node index + path
  const tracks = new Map()
  let maxTime = 0
  for (const ch of anim.channels) {
    const samp = anim.samplers[ch.sampler]
    const tAcc = readAccessor(json, bin, samp.input)
    const vAcc = readAccessor(json, bin, samp.output)
    const key = `${ch.target.node}:${ch.target.path}`
    tracks.set(key, { times: tAcc.data, values: vAcc.data })
    if (tAcc.count > 0) maxTime = Math.max(maxTime, tAcc.data[tAcc.count - 1])
  }

  // Compute source skeleton hips-to-foot ratio for accurate translation scaling
  const hipsNode = hb.hips.node
  const lFootNode = hb.leftFoot.node
  const rFootNode = hb.rightFoot.node
  const srcFootY = Math.min(restWorldP[lFootNode][1], restWorldP[rFootNode][1])
  const srcHipsHeight = Math.max(0.2, restWorldP[hipsNode][1] - srcFootY)
  const heightScale = Math.min(1.5, Math.max(0.6, (PERCH_HIPS_Y - PERCH_FOOT_Y) / srcHipsHeight))

  const duration = maxTime
  const frameCount = Math.max(2, Math.round(duration * TARGET_FPS) + 1)

  // Sample & retarget every frame using exact VRM 1.0 normalized rest formula:
  //   qVrmLocal = Q_parentRestWorld * qTrack * inv(Q_restWorld)
  const framesQ = []
  const rawHips = []
  let prevQuats = null
  for (let fi = 0; fi < frameCount; fi++) {
    const t = fi === frameCount - 1 ? duration : (fi / TARGET_FPS)
    const localQs = new Array(24)
    for (let bi = 0; bi < 24; bi++) localQs[bi] = [0, 0, 0, 1]

    for (let bi = 0; bi < P3D_BONES.length; bi++) {
      const bName = P3D_BONES[bi]
      const entry = hb[bName]
      if (!entry) continue
      const ni = entry.node
      const tr = tracks.get(`${ni}:rotation`)
      if (!tr) continue
      const qLocal = sampleTrack(tr, t, true)
      const qParentRest = parentOf[ni] >= 0 ? restWorldQ[parentOf[ni]] : [0, 0, 0, 1]
      const qRestInv = qConj(restWorldQ[ni])
      let qVrm = qNorm(qMul(qMul(qParentRest, qLocal), qRestInv))
      // Straighten / cap wrist bend (leftHand=9, rightHand=13) so Mixamo rest offsets NEVER twist wrists!
      if (bi === 9 || bi === 13) {
        const keep = spec.wristKeep !== undefined ? spec.wristKeep : 0.35
        const maxDeg = spec.maxWristDeg !== undefined ? spec.maxWristDeg : 24
        if (keep <= 0 || maxDeg <= 0) {
          qVrm = [0, 0, 0, 1]
        } else {
          // Ensure shortest hemisphere relative to identity
          if (qVrm[3] < 0) qVrm = [-qVrm[0], -qVrm[1], -qVrm[2], -qVrm[3]]
          qVrm = qSlerp([0, 0, 0, 1], qVrm, keep)
          const ang = 2 * Math.acos(Math.min(1, Math.abs(qVrm[3])))
          const maxRad = (maxDeg * Math.PI) / 180
          if (ang > maxRad) {
            qVrm = qSlerp([0, 0, 0, 1], qVrm, maxRad / ang)
          }
        }
      }
      // Subtle outward upper-arm clearance for puffy cardigans (e.g. AvatarSample A in hiphop)
      if (spec.armOutPad && (bi === 7 || bi === 11)) {
        const pad = (bi === 7 ? 1 : -1) * spec.armOutPad
        const hp = pad * 0.5
        const qPad = [0, 0, Math.sin(hp), Math.cos(hp)]
        qVrm = qNorm(qMul(qPad, qVrm))
      }
      // Reduce inward runway leg-crossover on walk so knees track naturally forward under shorts/skirt!
      if (spec.hipCrossLimit && (bi === 14 || bi === 18)) {
        if (qVrm[3] < 0) qVrm = [-qVrm[0], -qVrm[1], -qVrm[2], -qVrm[3]]
        // Check where thigh points in hip-local X (+X = left outward, -X = right outward)
        const dir = rotVec(qVrm, [0, -1, 0])
        const lim = spec.hipCrossLimit
        const inward = bi === 14 ? (dir[0] < -lim ? -lim - dir[0] : 0) : (dir[0] > lim ? dir[0] - lim : 0)
        if (inward > 0) {
          const corr = (bi === 14 ? 1 : -1) * Math.asin(Math.min(0.6, inward * 1.15))
          const hc = corr * 0.5
          qVrm = qNorm(qMul([0, 0, Math.sin(hc), Math.cos(hc)], qVrm))
        }
      }
      // Stabilize catwalk upper-body sway so she walks tall & straight while waist/hips/legs stay fluid!
      if (spec.stabilizeWalk) {
        if (qVrm[3] < 0) qVrm = [-qVrm[0], -qVrm[1], -qVrm[2], -qVrm[3]]
        if (bi === 0) {
          // Hips: keep gentle natural waist sway & step rotation, tame extreme catwalk hip pop
          qVrm = qSlerp([0, 0, 0, 1], qVrm, 0.35)
        } else if (bi >= 1 && bi <= 5) {
          // Spine/chest/upperChest/neck/head: keep upright & poised (no swaying like a tree branch!)
          const keep = bi === 1 ? 0.25 : (bi === 2 || bi === 3 ? 0.12 : 0.06)
          qVrm = qSlerp([0, 0, 0, 1], qVrm, keep)
        }
      }
      // Ensure hemisphere continuity across frames for glitch-free NLERP on device
      if (prevQuats && qDot(prevQuats[bi], qVrm) < 0) {
        qVrm = [-qVrm[0], -qVrm[1], -qVrm[2], -qVrm[3]]
      }
      localQs[bi] = qVrm
    }
    // Prevent clapping hands from ever crossing/passing through on BOTH perch.p3d and wider avatar_a.p3d!
    if (spec.minHandGap) {
      const targetGap = spec.minHandGap
      for (let it = 0; it < 20; it++) {
        const fka = evalRigFK(AVATAR_A_REST, localQs, [0, 0, 0])
        const gap = fka.wp[9][0] - fka.wp[13][0]
        if (gap >= targetGap) break
        const need = Math.min(0.18, (targetGap - gap) * 1.45)
        // Open upper arms horizontally around world Y (+Y rotates +Z -> +X on left arm, -Y rotates +Z -> -X on right arm!)
        const hL = need * 0.5, hR = -need * 0.5
        const qOpenL = [0, Math.sin(hL), 0, Math.cos(hL)]
        const qOpenR = [0, Math.sin(hR), 0, Math.cos(hR)]
        localQs[7] = qNorm(qMul(qOpenL, localQs[7]))
        localQs[11] = qNorm(qMul(qOpenR, localQs[11]))
      }
      // Re-enforce hemisphere continuity after arm correction
      if (prevQuats) {
        for (const bi of [7, 11]) {
          if (qDot(prevQuats[bi], localQs[bi]) < 0) {
            localQs[bi] = [-localQs[bi][0], -localQs[bi][1], -localQs[bi][2], -localQs[bi][3]]
          }
        }
      }
    }
    prevQuats = localQs
    framesQ.push(localQs)

    const hTr = tracks.get(`${hipsNode}:translation`)
    rawHips.push(hTr ? sampleTrack(hTr, t, false) : [0, 0, 0])
  }

  // Strip linear Z drift (for walking) + center X/Z smoothly
  const startH = rawHips[0]
  const endH = rawHips[rawHips.length - 1]
  let meanX = 0, meanZ = 0, meanY = 0
  const relHips = rawHips.map((h, fi) => {
    const u = fi / (frameCount - 1)
    let dx = (h[0] - startH[0]) * heightScale
    let dy = (h[1] - startH[1]) * heightScale
    let dz = (h[2] - startH[2]) * heightScale
    if (spec.stripLinearZ) dz -= u * (endH[2] - startH[2]) * heightScale
    meanX += dx; meanY += dy; meanZ += dz
    return [dx, dy, dz]
  })
  meanX /= frameCount; meanY /= frameCount; meanZ /= frameCount

  // Auto-ground using exact FK on perch.p3d so lowest foot/toe kisses the ground (never floating/sinking!)
  let lowestFootSum = 0, minFootAll = 999
  const hipsFinal = new Array(frameCount)
  for (let fi = 0; fi < frameCount; fi++) {
    const dx = spec.inPlaceX ? 0 : Math.max(-0.22, Math.min(0.22, (relHips[fi][0] - meanX) * spec.scaleXZ))
    const dz = spec.inPlaceZ ? 0 : Math.max(-0.18, Math.min(0.18, (relHips[fi][2] - meanZ) * spec.scaleXZ))
    const dy = (relHips[fi][1] - meanY)
    const fk = evalPerchFK(framesQ[fi], [dx, dy, dz])
    const footY = Math.min(fk.wp[16][1], fk.wp[20][1], fk.wp[17][1], fk.wp[21][1])
    lowestFootSum += footY
    if (footY < minFootAll) minFootAll = footY
    hipsFinal[fi] = [dx, dy, dz]
  }
  // Shift Y so the lowest planted foot sits around PERCH_FOOT_Y - 0.01 (sneaker sole = 0.0!)
  const targetGroundY = 0.025
  const yBias = Math.max(-0.22, Math.min(0.12, targetGroundY - minFootAll))
  for (let fi = 0; fi < frameCount; fi++) hipsFinal[fi][1] += yBias

  // Verify frame 0 & mid-frame world joint positions!
  const fk0 = evalPerchFK(framesQ[0], hipsFinal[0])
  const fkMid = evalPerchFK(framesQ[Math.floor(frameCount / 2)], hipsFinal[Math.floor(frameCount / 2)])
  const fmt = (v) => v.map(x => x.toFixed(2)).join(',')
  console.log(
    `${spec.name.padEnd(11)} ${frameCount}f ${duration.toFixed(2)}s hScale=${heightScale.toFixed(2)} yBias=${yBias.toFixed(3)} | ` +
    `f0: H=[${fmt(fk0.wp[5])}] LH=[${fmt(fk0.wp[9])}] RH=[${fmt(fk0.wp[13])}] LF=[${fmt(fk0.wp[16])}] RF=[${fmt(fk0.wp[20])}] | ` +
    `mid: LH=[${fmt(fkMid.wp[9])}] RH=[${fmt(fkMid.wp[13])}]`
  )

  // Pack ultra-compact P3A1 binary (14-byte header + 198 bytes/frame)
  const frameBytes = 6 + 24 * 4 * 2 // 198 bytes
  const out = Buffer.alloc(14 + frameCount * frameBytes)
  out.write('P3A1', 0, 'ascii')
  out.writeUInt16LE(TARGET_FPS, 4)
  out.writeUInt16LE(frameCount, 6)
  out.writeFloatLE(duration, 8)
  out.writeUInt16LE(1, 12) // bit 0 = hasHipsPos

  let off = 14
  const clampI16 = (v) => Math.max(-32767, Math.min(32767, Math.round(v)))
  for (let fi = 0; fi < frameCount; fi++) {
    const h = hipsFinal[fi]
    out.writeInt16LE(clampI16(h[0] * 1000), off); off += 2
    out.writeInt16LE(clampI16(h[1] * 1000), off); off += 2
    out.writeInt16LE(clampI16(h[2] * 1000), off); off += 2
    const qs = framesQ[fi]
    for (let bi = 0; bi < 24; bi++) {
      const q = qs[bi]
      out.writeInt16LE(clampI16(q[0] * 32767), off); off += 2
      out.writeInt16LE(clampI16(q[1] * 32767), off); off += 2
      out.writeInt16LE(clampI16(q[2] * 32767), off); off += 2
      out.writeInt16LE(clampI16(q[3] * 32767), off); off += 2
    }
  }
  const outPath = resolve(OUT_DIR, `${spec.name}.p3a`)
  writeFileSync(outPath, out)
  return out.length
}

// ---------- Clean, Symmetrical, Wide-Shoulder Everyday Walk (zero Mixamo shoulder pinch!) ----------
// Matches OWNverse's squared, open-shoulder silhouette & natural opposite arm/leg swing on VRM 1.0 (+Z fwd, +X left, -X right).
function eulerXYZQ(rx, ry, rz) {
  const hx = rx * 0.5, hy = ry * 0.5, hz = rz * 0.5
  const cx = Math.cos(hx), sx = Math.sin(hx)
  const cy = Math.cos(hy), sy = Math.sin(hy)
  const cz = Math.cos(hz), sz = Math.sin(hz)
  return qNorm([
    sx * cy * cz + cx * sy * sz,
    cx * sy * cz - sx * cy * sz,
    cx * cy * sz + sx * sy * cz,
    cx * cy * cz - sx * sy * sz,
  ])
}

function bakeCleanWalk() {
  const duration = 1.05
  const frameCount = Math.round(duration * TARGET_FPS) + 1 // 22 frames (20 fps), seamless loop!
  const framesQ = []
  const hipsFinal = []
  let minFootAll = 999
  let prevQuats = null

  for (let fi = 0; fi < frameCount; fi++) {
    const t = fi === frameCount - 1 ? 0 : (fi / (frameCount - 1)) * Math.PI * 2
    const s = Math.sin(t)
    const c = Math.cos(t)
    const s2 = Math.sin(t * 2)
    const c2 = Math.cos(t * 2)
    const lq = new Array(24)
    for (let bi = 0; bi < 24; bi++) lq[bi] = [0, 0, 0, 1]

    // Hips: subtle rhythmic bounce, gentle natural waist shift & pelvic twist (zero branch sway!)
    const hDx = s * 0.012
    const hDy = -Math.abs(c) * 0.022 + 0.012 // lowest on mid-stance contact, lifted on passing
    const hDz = 0
    lq[0] = eulerXYZQ(0.025 + c2 * 0.012, s * 0.075, s * 0.032) // Hips

    // Spine/Chest/UpperChest: subtle counter-twist keeps shoulders squared & facing straight ahead!
    lq[1] = eulerXYZQ(0.018, -s * 0.048, -s * 0.018) // Spine
    lq[2] = eulerXYZQ(0.008, -s * 0.032, -s * 0.010) // Chest
    lq[3] = eulerXYZQ(0.000, -s * 0.015, 0)          // UpperChest
    lq[4] = eulerXYZQ(-0.015, s * 0.018, 0)          // Neck
    lq[5] = eulerXYZQ(-0.020 + s2 * 0.010, s * 0.012, 0) // Head: calm, level, eyes forward!

    // Clavicles (bi=6, 10): WIDE, SQUARED, ZERO inward pinch!
    lq[6]  = [0, 0, 0, 1] // L_Shoulder
    lq[10] = [0, 0, 0, 1] // R_Shoulder

    // Upper arms: held naturally ~24° OUT from ribcage (rz = -1.16 L / +1.16 R; clears cardigan cleanly!)
    // Pre-multiply sagittal swing around parent/world X (+X swings arm BACK, -X swings arm FORWARD for hanging arm!)
    // When s > 0 -> Left leg swings FORWARD (-X), so Left arm swings BACK (+X) and Right arm swings FORWARD (-X)!
    const lSwing = s * 0.30
    const rSwing = -s * 0.30
    lq[7]  = qNorm(qMul(eulerXYZQ(lSwing, 0, 0), eulerXYZQ(0, 0, -1.16)))  // L_UpperArm (down & wide, +0.41 rad out!)
    lq[11] = qNorm(qMul(eulerXYZQ(rSwing, 0, 0), eulerXYZQ(0, 0,  1.16)))  // R_UpperArm (down & wide, -0.41 rad out!)

    // Elbows: natural forward flexion peaking on the forward swing (around parent/world Y hinge)
    const lBend = 0.24 + Math.max(0, -s) * 0.36
    const rBend = 0.24 + Math.max(0,  s) * 0.36
    lq[8]  = qNorm(qMul(eulerXYZQ(0, -lBend, 0), [0, 0, 0, 1])) // L_LowerArm
    lq[12] = qNorm(qMul(eulerXYZQ(0,  rBend, 0), [0, 0, 0, 1])) // R_LowerArm

    // Wrists: STRAIGHT & RELAXED (0° pinch, 0° twist!)
    lq[9]  = [0, 0, 0, 1] // L_Hand
    lq[13] = [0, 0, 0, 1] // R_Hand

    // Legs: clean straight-ahead stride (ZERO inward thigh crossover!)
    // Left leg (s > 0 => forward swing: negative X thigh pitch)
    const lLift = Math.max(0, c)
    const rLift = Math.max(0, -c)
    lq[14] = eulerXYZQ(-s * 0.34, 0,  0.032)                   // L_UpperLeg (slightly outward hip track!)
    lq[15] = eulerXYZQ(lLift * 0.56 + 0.06, 0, 0)              // L_LowerLeg (backward knee bend only!)
    lq[16] = eulerXYZQ(-lLift * 0.22 + s * 0.12, 0, -0.020)    // L_Foot (heel strike -> toe push!)
    lq[17] = eulerXYZQ(Math.max(0, -s) * 0.18, 0, 0)           // L_Toe

    lq[18] = eulerXYZQ( s * 0.34, 0, -0.032)                   // R_UpperLeg
    lq[19] = eulerXYZQ(rLift * 0.56 + 0.06, 0, 0)              // R_LowerLeg
    lq[20] = eulerXYZQ(-rLift * 0.22 - s * 0.12, 0,  0.020)    // R_Foot
    lq[21] = eulerXYZQ(Math.max(0,  s) * 0.18, 0, 0)           // R_Toe

    if (prevQuats) {
      for (let bi = 0; bi < 24; bi++) {
        if (qDot(prevQuats[bi], lq[bi]) < 0) lq[bi] = [-lq[bi][0], -lq[bi][1], -lq[bi][2], -lq[bi][3]]
      }
    }
    prevQuats = lq
    framesQ.push(lq)

    const fk = evalPerchFK(lq, [hDx, hDy, hDz])
    const footY = Math.min(fk.wp[16][1], fk.wp[20][1], fk.wp[17][1], fk.wp[21][1])
    if (footY < minFootAll) minFootAll = footY
    hipsFinal.push([hDx, hDy, hDz])
  }

  const targetGroundY = 0.025
  const yBias = Math.max(-0.18, Math.min(0.12, targetGroundY - minFootAll))
  for (let fi = 0; fi < frameCount; fi++) hipsFinal[fi][1] += yBias

  // Verify on avatar_a (wider arms) & perch
  const fka0 = evalRigFK(AVATAR_A_REST, framesQ[0], hipsFinal[0])
  const fkaMid = evalRigFK(AVATAR_A_REST, framesQ[Math.floor(frameCount / 4)], hipsFinal[Math.floor(frameCount / 4)])
  const fmt = (v) => v.map(x => x.toFixed(2)).join(',')
  console.log(
    `walk(clean) ${frameCount}f ${duration.toFixed(2)}s yBias=${yBias.toFixed(3)} | ` +
    `q0: LSh=[${fmt(fka0.wp[7])}] RSh=[${fmt(fka0.wp[11])}] LH=[${fmt(fka0.wp[9])}] RH=[${fmt(fka0.wp[13])}] | ` +
    `q25: LH=[${fmt(fkaMid.wp[9])}] RH=[${fmt(fkaMid.wp[13])}] LF=[${fmt(fkaMid.wp[16])}] RF=[${fmt(fkaMid.wp[20])}]`
  )

  const frameBytes = 6 + 24 * 4 * 2
  const out = Buffer.alloc(14 + frameCount * frameBytes)
  out.write('P3A1', 0, 'ascii')
  out.writeUInt16LE(TARGET_FPS, 4)
  out.writeUInt16LE(frameCount, 6)
  out.writeFloatLE(duration, 8)
  out.writeUInt16LE(1, 12)
  let off = 14
  const clampI16 = (v) => Math.max(-32767, Math.min(32767, Math.round(v)))
  for (let fi = 0; fi < frameCount; fi++) {
    const h = hipsFinal[fi]
    out.writeInt16LE(clampI16(h[0] * 1000), off); off += 2
    out.writeInt16LE(clampI16(h[1] * 1000), off); off += 2
    out.writeInt16LE(clampI16(h[2] * 1000), off); off += 2
    for (let bi = 0; bi < 24; bi++) {
      const q = framesQ[fi][bi]
      out.writeInt16LE(clampI16(q[0] * 32767), off); off += 2
      out.writeInt16LE(clampI16(q[1] * 32767), off); off += 2
      out.writeInt16LE(clampI16(q[2] * 32767), off); off += 2
      out.writeInt16LE(clampI16(q[3] * 32767), off); off += 2
    }
  }
  writeFileSync(resolve(OUT_DIR, 'walk.p3a'), out)
  return out.length
}

mkdirSync(OUT_DIR, { recursive: true })
let totalBytes = 0
let count = 0
for (const c of CLIPS) {
  const sz = bakeClip(c)
  if (sz !== null) { totalBytes += sz; count++ }
}
totalBytes += bakeCleanWalk(); count++
console.log(`\nBaked ${count} P3A1 clips into ${OUT_DIR} — total ${(totalBytes / 1024).toFixed(1)} KB (${totalBytes} B)`)
