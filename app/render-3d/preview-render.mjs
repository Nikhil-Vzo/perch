/**
 * preview-render.mjs — Offline software rasterizer reading the EXACT exported
 * perch.p3d + atlas.png + hair.png to visually verify geometry, UV packing,
 * normalized bone skinning, hand/finger poses, hair springs, face morphs,
 * cel shading, angel-ring hair sheen, and warm-plum inverted-hull outline!
 */
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { resolve } from 'node:path'
import { PNG } from '../../shared/viewer/node_modules/pngjs/lib/png.js'

const ART_DIR = 'C:/Users/msi/.gemini/antigravity/brain/adb9063c-0e7f-4de2-a161-c8f3b57cbb0d'
mkdirSync(ART_DIR, { recursive: true })

const P3D = readFileSync('seamless-work/assets/perch3d/perch.p3d')
const ATLAS = PNG.sync.read(readFileSync('seamless-work/assets/perch3d/atlas.png'))
const HAIR = PNG.sync.read(readFileSync('seamless-work/assets/perch3d/hair.png'))

let off = 0
const u8 = () => P3D.readUInt8(off++)
const u16 = () => { const v = P3D.readUInt16LE(off); off += 2; return v }
const i16 = () => { const v = P3D.readInt16LE(off); off += 2; return v }
const u32 = () => { const v = P3D.readUInt32LE(off); off += 4; return v }
const f32 = () => { const v = P3D.readFloatLE(off); off += 4; return v }
const str = () => { const l = u16(); const s = P3D.toString('utf8', off, off + l); off += l; return s }

const magic = P3D.toString('ascii', 0, 4); off = 4
if (magic !== 'P3D1') throw new Error('Bad magic ' + magic)
const ver = u16(), flags = u16()
const attr = str()
const minY = f32(), maxY = f32()

function readBones(isHair) {
  const n = u16(), out = []
  for (let i = 0; i < n; i++) {
    const b = { parent: i16(), pos: [f32(), f32(), f32()] }
    if (isHair) {
      b.stiff = f32(); b.drag = f32(); b.isTip = u8(); b.strand = u8()
      b.tail = [f32(), f32(), f32()]
    }
    out.push(b)
  }
  return out
}
const bodyBones = readBones(false)
const faceBones = readBones(false)
const hairBones = readBones(true)

function readMesh() {
  const texUnit = u8(), vc = u16(), ic = u32()
  const pos = new Float32Array(vc * 3)
  for (let i = 0; i < pos.length; i++) pos[i] = f32()
  const nrm = new Float32Array(vc * 3), oNrm = new Float32Array(vc * 3), uv = new Float32Array(vc * 2)
  const jnts = new Uint8Array(vc * 4), wgts = new Uint8Array(vc * 4)
  for (let i = 0; i < vc; i++) {
    nrm[i*3] = f32(); nrm[i*3+1] = f32(); nrm[i*3+2] = f32()
    oNrm[i*3] = f32(); oNrm[i*3+1] = f32(); oNrm[i*3+2] = f32()
    uv[i*2] = f32(); uv[i*2+1] = f32()
    for (let k = 0; k < 4; k++) jnts[i*4+k] = u8()
    for (let k = 0; k < 4; k++) wgts[i*4+k] = u8()
  }
  const idx = new Uint16Array(ic)
  for (let i = 0; i < ic; i++) idx[i] = u16()
  const sc = u16(), subs = []
  for (let i = 0; i < sc; i++) {
    const indexOffset = u32(), indexCount = u32(), matKind = u8(), fl = u8()
    subs.push({ indexOffset, indexCount, matKind, hasOutline: (fl & 1) !== 0, doubleSided: (fl & 2) !== 0, shade: [f32(), f32(), f32()], outlineWidth: f32() })
  }
  return { texUnit, vc, ic, pos, nrm, oNrm, uv, jnts, wgts, idx, subs }
}
const bodyMesh = readMesh()
const faceMesh = readMesh()
const hairMesh = readMesh()
const morphCnt = u16(), morphScale = f32()
const morphs = {}
for (let i = 0; i < morphCnt; i++) {
  const name = str(), cnt = u16(), e = []
  for (let k = 0; k < cnt; k++) e.push([u16(), i16(), i16(), i16()])
  morphs[name] = e
}
console.log(`Loaded P3D v${ver}: ${attr} | bones=${bodyBones.length}/${faceBones.length}/${hairBones.length}`)

// Exact same math as PerchGlRig.java!
function eulerXYZToQuat(rx, ry, rz) {
  const hx = rx*0.5, hy = ry*0.5, hz = rz*0.5
  const cx=Math.cos(hx), sx=Math.sin(hx), cy=Math.cos(hy), sy=Math.sin(hy), cz=Math.cos(hz), sz=Math.sin(hz)
  return [sx*cy*cz+cx*sy*sz, cx*sy*cz-sx*cy*sz, cx*cy*sz+sx*sy*cz, cx*cy*cz-sx*sy*sz]
}
function mulQ(a, b) {
  return [
    a[3]*b[0]+a[0]*b[3]+a[1]*b[2]-a[2]*b[1],
    a[3]*b[1]-a[0]*b[2]+a[1]*b[3]+a[2]*b[0],
    a[3]*b[2]+a[0]*b[1]-a[1]*b[0]+a[2]*b[3],
    a[3]*b[3]-a[0]*b[0]-a[1]*b[1]-a[2]*b[2],
  ]
}
function rotV(q, v) {
  const tx=2*(q[1]*v[2]-q[2]*v[1]), ty=2*(q[2]*v[0]-q[0]*v[2]), tz=2*(q[0]*v[1]-q[1]*v[0])
  return [v[0]+q[3]*tx+(q[1]*tz-q[2]*ty), v[1]+q[3]*ty+(q[2]*tx-q[0]*tz), v[2]+q[3]*tz+(q[0]*ty-q[1]*tx)]
}
function buildPalette(bones, rots, rootQ, rootW) {
  const qs = [], ws = [], mats = []
  for (let i = 0; i < bones.length; i++) {
    const p = bones[i].parent
    const q = eulerXYZToQuat(...(rots[i] || [0,0,0]))
    if (p < 0) {
      qs[i] = rootQ ? mulQ(rootQ, q) : q
      ws[i] = rootW ? [...rootW] : [...bones[i].pos]
    } else {
      qs[i] = mulQ(qs[p], q)
      const d = [bones[i].pos[0]-bones[p].pos[0], bones[i].pos[1]-bones[p].pos[1], bones[i].pos[2]-bones[p].pos[2]]
      const rd = rotV(qs[p], d)
      ws[i] = [ws[p][0]+rd[0], ws[p][1]+rd[1], ws[p][2]+rd[2]]
    }
    const [x,y,z,w] = qs[i]
    const x2=x+x, y2=y+y, z2=z+z
    const xx=x*x2, xy=x*y2, xz=x*z2, yy=y*y2, yz=y*z2, zz=z*z2, wx=w*x2, wy=w*y2, wz=w*z2
    const m00=1-(yy+zz), m01=xy-wz, m02=xz+wy
    const m10=xy+wz, m11=1-(xx+zz), m12=yz-wx
    const m20=xz-wy, m21=yz+wx, m22=1-(xx+yy)
    const [px,py,pz] = bones[i].pos
    mats[i] = [
      m00, m01, m02, ws[i][0] - (m00*px+m01*py+m02*pz),
      m10, m11, m12, ws[i][1] - (m10*px+m11*py+m12*pz),
      m20, m21, m22, ws[i][2] - (m20*px+m21*py+m22*pz),
    ]
  }
  return { qs, ws, mats }
}

const B = { HIPS:0,SPINE:1,CHEST:2,UCHEST:3,NECK:4,HEAD:5,L_SH:6,L_UA:7,L_LA:8,L_H:9,L_TH:10,L_IX:11,L_FG:12,R_SH:13,R_UA:14,R_LA:15,R_H:16,R_TH:17,R_IX:18,R_FG:19,L_UL:20,L_LL:21,L_FT:22,R_UL:24,R_LL:25,R_FT:26 }

function poseRots(name) {
  const r = {}
  r[B.SPINE]=[0.02,0.03,0.015]; r[B.CHEST]=[0.02,0.04,-0.01]; r[B.UCHEST]=[0.01,0.02,0]
  r[B.NECK]=[0.015,0,0]; r[B.HEAD]=[-0.02,0.02,-0.03]
  r[B.L_SH]=[0,0,-0.06]; r[B.L_UA]=[0.05,0.08,-1.29]; r[B.L_LA]=[-0.24,0.12,-0.06]; r[B.L_H]=[0.05,0.08,-0.06]
  r[B.L_TH]=[0.08,0.16,-0.10]; r[B.L_IX]=[0.10,0,-0.22]; r[B.L_FG]=[0.12,0,-0.32]
  r[B.R_SH]=[0,0,0.06]; r[B.R_UA]=[0.05,-0.08,1.29]; r[B.R_LA]=[-0.24,-0.12,0.06]; r[B.R_H]=[0.05,-0.08,0.06]
  r[B.R_TH]=[0.08,-0.16,0.10]; r[B.R_IX]=[0.10,0,0.22]; r[B.R_FG]=[0.12,0,0.32]
  r[B.L_UL]=[-0.03,0.04,0.045]; r[B.L_LL]=[0.05,0,0]; r[B.L_FT]=[-0.02,0,-0.03]
  r[B.R_UL]=[0.03,-0.05,-0.03]; r[B.R_LL]=[0.09,0,0]; r[B.R_FT]=[-0.07,0,0.02]
  if (name === 'wave') {
    r[B.SPINE]=[0,-0.04,-0.025]; r[B.CHEST]=[-0.02,-0.03,0.025]; r[B.HEAD]=[-0.04,-0.06,-0.08]
    r[B.L_SH]=[0,0,0.08]; r[B.L_UA]=[-0.16,0.14,-0.58]; r[B.L_LA]=[-0.18,0.22,1.88]; r[B.L_H]=[0.04,-0.55,0.12]
    r[B.L_TH]=[0,0.10,0.14]; r[B.L_IX]=[0,0,0.06]; r[B.L_FG]=[0,0,0.04]
  } else if (name === 'think') {
    r[B.CHEST]=[0.02,-0.05,-0.02]; r[B.HEAD]=[-0.04,-0.08,0.10]
    r[B.R_SH]=[0,0,-0.06]; r[B.R_UA]=[-0.34,-0.22,0.96]; r[B.R_LA]=[-0.42,-0.25,-2.02]; r[B.R_H]=[0.08,0.45,-0.14]
    r[B.R_IX]=[0.04,0,0.05]; r[B.R_FG]=[0.35,0,0.65]
  } else if (name === 'fly') {
    r[B.SPINE]=[0.14,-0.06,0.05]; r[B.CHEST]=[0.08,-0.04,0.04]; r[B.HEAD]=[-0.22,0.08,-0.08]
    r[B.L_UA]=[-0.18,-0.10,-0.16]; r[B.L_LA]=[-0.06,0,0.24]; r[B.R_UA]=[-0.18,0.10,0.32]; r[B.R_LA]=[-0.06,0,-0.20]
    r[B.L_FG]=[0,0,0.04]; r[B.R_FG]=[0,0,-0.04]
    r[B.L_UL]=[-0.26,0.05,0.08]; r[B.L_LL]=[0.62,0,0]; r[B.R_UL]=[0.14,-0.04,-0.05]; r[B.R_LL]=[0.22,0,0]
  }
  return r
}

function clamp(v, lo, hi) { return v < lo ? lo : v > hi ? hi : v }
function smoothstep(e0, e1, x) { const t = clamp((x - e0) / (e1 - e0), 0, 1); return t * t * (3 - 2 * t) }

function sampleTex(tex, u, v, repeatU) {
  const w = tex.width, h = tex.height
  const tu = repeatU ? ((u % 1) + 1) % 1 : clamp(u, 0, 1)
  const tv = clamp(v, 0, 1)
  const x = Math.min(w - 1, Math.floor(tu * w))
  const y = Math.min(h - 1, Math.floor(tv * h))
  const i = (y * w + x) * 4
  return [tex.data[i]/255, tex.data[i+1]/255, tex.data[i+2]/255]
}

function renderPanel(W, H, opts) {
  const { pose='idle', yaw=0, morph={}, closeup=false, hairSway=0 } = opts
  const img = new PNG({ width: W, height: H })
  const zbuf = new Float32Array(W * H).fill(-1e9)

  // Warm cream -> lavender gradient backdrop (matches PerchGlShaders SKY_FS)
  for (let y = 0; y < H; y++) {
    const t = y / H
    const r = t < 0.55 ? 1 - 0.07*(t/0.55) : 0.93 - 0.055*((t-0.55)/0.45)
    const g = t < 0.55 ? 0.965 - 0.08*(t/0.55) : 0.885 - 0.055*((t-0.55)/0.45)
    const b = t < 0.55 ? 0.89 + 0.08*(t/0.55) : 0.97 - 0.03*((t-0.55)/0.45)
    for (let x = 0; x < W; x++) {
      const i = (y * W + x) * 4
      img.data[i] = Math.round(r * 255)
      img.data[i+1] = Math.round(g * 255)
      img.data[i+2] = Math.round(b * 255)
      img.data[i+3] = 255
    }
  }

  const bp = buildPalette(bodyBones, poseRots(pose))
  const fp = buildPalette(faceBones, {}, bp.qs[B.HEAD], bp.ws[B.HEAD])
  const hRots = {}
  for (let i = 1; i < hairBones.length; i++) {
    hRots[i] = [hairSway * (hairBones[i].isTip ? 0.08 : 0.03), 0, hairSway * (hairBones[i].isTip ? 0.22 : 0.12)]
  }
  const hp = buildPalette(hairBones, hRots, bp.qs[B.HEAD], bp.ws[B.HEAD])

  // Apply face morphs
  const fPos = new Float32Array(faceMesh.pos)
  for (const [mName, w] of Object.entries(morph)) {
    const entries = morphs[mName] || []
    for (const [vi, dx, dy, dz] of entries) {
      fPos[vi*3] += dx * morphScale * w
      fPos[vi*3+1] += dy * morphScale * w
      fPos[vi*3+2] += dz * morphScale * w
    }
  }

  const cy = Math.cos(yaw), sy = Math.sin(yaw)
  const scale = closeup ? H * 2.45 : H * 0.56
  const focusY = closeup ? 1.455 : 0.805
  const lx = 0.34, ly = 0.48, lz = 0.81
  const llen = Math.hypot(lx, ly, lz); const L = [lx/llen, ly/llen, lz/llen]

  function drawGroup(mesh, posArr, pal, outlineW) {
    const tex = mesh.texUnit === 1 ? HAIR : ATLAS
    const repeatU = mesh.texUnit === 1
    const V = mesh.vc
    const sp = new Float32Array(V * 3), sn = new Float32Array(V * 3), so = new Float32Array(V * 3)
    const sx = new Float32Array(V), sy2 = new Float32Array(V), sz = new Float32Array(V)
    for (let i = 0; i < V; i++) {
      let r00=0,r01=0,r02=0,r03=0,r10=0,r11=0,r12=0,r13=0,r20=0,r21=0,r22=0,r23=0
      for (let k = 0; k < 4; k++) {
        const w = mesh.wgts[i*4+k] / 255; if (w === 0) continue
        const m = pal[mesh.jnts[i*4+k]]
        r00+=m[0]*w; r01+=m[1]*w; r02+=m[2]*w; r03+=m[3]*w
        r10+=m[4]*w; r11+=m[5]*w; r12+=m[6]*w; r13+=m[7]*w
        r20+=m[8]*w; r21+=m[9]*w; r22+=m[10]*w; r23+=m[11]*w
      }
      const px=posArr[i*3], py=posArr[i*3+1], pz=posArr[i*3+2]
      const x = r00*px+r01*py+r02*pz+r03, y = r10*px+r11*py+r12*pz+r13, z = r20*px+r21*py+r22*pz+r23
      const rx = cy*x + sy*z, ry = y, rz = -sy*x + cy*z
      sp[i*3]=rx; sp[i*3+1]=ry; sp[i*3+2]=rz
      sx[i] = W*0.5 + rx * scale
      sy2[i] = H*0.5 - (ry - focusY) * scale
      sz[i] = rz

      const nx=mesh.nrm[i*3], ny=mesh.nrm[i*3+1], nz=mesh.nrm[i*3+2]
      const wnx=r00*nx+r01*ny+r02*nz, wny=r10*nx+r11*ny+r12*nz, wnz=r20*nx+r21*ny+r22*nz
      const rnx=cy*wnx+sy*wnz, rnz=-sy*wnx+cy*wnz
      const nl=Math.hypot(rnx,wny,rnz)||1
      sn[i*3]=rnx/nl; sn[i*3+1]=wny/nl; sn[i*3+2]=rnz/nl

      const ox=mesh.oNrm[i*3], oy=mesh.oNrm[i*3+1], oz=mesh.oNrm[i*3+2]
      const wox=r00*ox+r01*oy+r02*oz, woy=r10*ox+r11*oy+r12*oz, woz=r20*ox+r21*oy+r22*oz
      const rox=cy*wox+sy*woz, roz=-sy*wox+cy*woz
      const ol=Math.hypot(rox,woy,roz)||1
      so[i*3]=rox/ol; so[i*3+1]=woy/ol; so[i*3+2]=roz/ol
    }

    function rast(sub, isOutline) {
      for (let t = sub.indexOffset; t < sub.indexOffset + sub.indexCount; t += 3) {
        const i0=mesh.idx[t], i1=mesh.idx[t+1], i2=mesh.idx[t+2]
        let x0,y0,z0,x1,y1,z1,x2,y2,z2
        if (isOutline) {
          x0=W*0.5+(sp[i0*3]+so[i0*3]*outlineW)*scale; y0=H*0.5-(sp[i0*3+1]+so[i0*3+1]*outlineW-focusY)*scale; z0=sp[i0*3+2]+so[i0*3+2]*outlineW
          x1=W*0.5+(sp[i1*3]+so[i1*3]*outlineW)*scale; y1=H*0.5-(sp[i1*3+1]+so[i1*3+1]*outlineW-focusY)*scale; z1=sp[i1*3+2]+so[i1*3+2]*outlineW
          x2=W*0.5+(sp[i2*3]+so[i2*3]*outlineW)*scale; y2=H*0.5-(sp[i2*3+1]+so[i2*3+1]*outlineW-focusY)*scale; z2=sp[i2*3+2]+so[i2*3+2]*outlineW
        } else {
          x0=sx[i0]; y0=sy2[i0]; z0=sz[i0]; x1=sx[i1]; y1=sy2[i1]; z1=sz[i1]; x2=sx[i2]; y2=sy2[i2]; z2=sz[i2]
        }
        const area = (x1-x0)*(y2-y0) - (y1-y0)*(x2-x0) // screen Y down: CCW front face has area < 0!
        if (Math.abs(area) < 1e-5) continue
        if (isOutline && area < 0) continue // cull front faces -> inverted hull!
        if (!isOutline && !sub.doubleSided && area > 0) continue

        const bx0=Math.max(0,Math.floor(Math.min(x0,x1,x2))), bx1=Math.min(W-1,Math.ceil(Math.max(x0,x1,x2)))
        const by0=Math.max(0,Math.floor(Math.min(y0,y1,y2))), by1=Math.min(H-1,Math.ceil(Math.max(y0,y1,y2)))
        const invA = 1 / area
        const front = area < 0
        for (let py = by0; py <= by1; py++) {
          for (let px = bx0; px <= bx1; px++) {
            const w1 = ((px - x0)*(y2 - y0) - (py - y0)*(x2 - x0)) * invA
            const w2 = ((x1 - x0)*(py - y0) - (y1 - y0)*(px - x0)) * invA
            const w0 = 1 - w1 - w2
            if (w0 < 0 || w1 < 0 || w2 < 0) continue
            const z = w0*z0 + w1*z1 + w2*z2
            const zi = py * W + px
            if (z <= zbuf[zi]) continue
            zbuf[zi] = z
            const oi = zi * 4
            if (isOutline) {
              img.data[oi]=0x56; img.data[oi+1]=0x3B; img.data[oi+2]=0x52; img.data[oi+3]=255
              continue
            }
            const u = w0*mesh.uv[i0*2]+w1*mesh.uv[i1*2]+w2*mesh.uv[i2*2]
            const v = w0*mesh.uv[i0*2+1]+w1*mesh.uv[i1*2+1]+w2*mesh.uv[i2*2+1]
            const base = sampleTex(tex, u, v, repeatU)
            let nx=w0*sn[i0*3]+w1*sn[i1*3]+w2*sn[i2*3]
            let ny=w0*sn[i0*3+1]+w1*sn[i1*3+1]+w2*sn[i2*3+1]
            let nz=w0*sn[i0*3+2]+w1*sn[i1*3+2]+w2*sn[i2*3+2]
            if (!front) { nx=-nx; ny=-ny; nz=-nz }
            const nl = Math.hypot(nx,ny,nz)||1; nx/=nl; ny/=nl; nz/=nl
            const ndl = nx*L[0]+ny*L[1]+nz*L[2]
            let cr,cg,cb
            const k = sub.matKind
            if (k === 3) {
              const s = 0.97 + 0.04 * Math.max(ndl, 0)
              cr=base[0]*s; cg=base[1]*s; cb=base[2]*s
            } else if (k === 2) {
              const cel = smoothstep(-0.18, 0.28, ndl)
              cr = base[0]*(0.84*(1-cel)+1.04*cel)
              cg = base[1]*(0.77*(1-cel)+1.01*cel)
              cb = base[2]*(0.86*(1-cel)+0.98*cel)
              const band = clamp(1 - Math.abs(ny - 0.30)*3.1, 0, 1)
              const angel = Math.pow(band, 4) * smoothstep(0.05, 0.65, Math.max(nz,0)) * smoothstep(-0.1, 0.6, ndl)
              cr += 0.24*angel; cg += 0.19*angel; cb += 0.11*angel
              const rim = Math.pow(clamp(1 - Math.abs(nz), 0, 1), 3.0) * 0.16
              cr += 0.95*rim; cg += 0.88*rim; cb += 1.00*rim
            } else if (k === 1) {
              const lum = (base[0]+base[1]+base[2])/3
              const pf = smoothstep(0.84, 0.96, lum)
              const pr=base[0]*(1-pf*0.04), pg=base[1]*(1-pf*0.055), pb=base[2]*(1-pf*0.005)
              const cel = smoothstep(-0.10, 0.24, ndl)
              const sr=0.86*0.65+sub.shade[0]*0.35, sg=0.84*0.65+sub.shade[1]*0.35, sb=0.96*0.65+sub.shade[2]*0.35
              cr=pr*(sr*(1-cel)+1.03*cel); cg=pg*(sg*(1-cel)+1.03*cel); cb=pb*(sb*(1-cel)+1.03*cel)
              const rim = Math.pow(clamp(1 - Math.abs(nz), 0, 1), 2.8) * 0.14
              cr += 0.96*rim; cg += 0.90*rim; cb += 1.00*rim
            } else {
              const cel = smoothstep(-0.22, 0.24, ndl)
              const sr=0.97*0.72+sub.shade[0]*0.28, sg=0.84*0.72+sub.shade[1]*0.28, sb=0.87*0.72+sub.shade[2]*0.28
              cr=base[0]*(sr*(1-cel)+1.015*cel); cg=base[1]*(sg*(1-cel)+1.015*cel); cb=base[2]*(sb*(1-cel)+1.015*cel)
              const rim = Math.pow(clamp(1 - Math.abs(nz), 0, 1), 3.4) * 0.08
              cr += 1.00*rim; cg += 0.95*rim; cb += 0.90*rim
            }
            img.data[oi]=Math.min(255,Math.round(cr*255))
            img.data[oi+1]=Math.min(255,Math.round(cg*255))
            img.data[oi+2]=Math.min(255,Math.round(cb*255))
            img.data[oi+3]=255
          }
        }
      }
    }
    for (const sub of mesh.subs) rast(sub, false)
    for (const sub of mesh.subs) if (sub.hasOutline) rast(sub, true)
  }

  drawGroup(bodyMesh, bodyMesh.pos, bp.mats, 0.0027)
  drawGroup(faceMesh, fPos, fp.mats, 0.0018)
  drawGroup(hairMesh, hairMesh.pos, hp.mats, 0.0018)
  return img
}

// Render 2x3 contact sheet: idle, wave, think | yaw+60, back+180, face-closeup (happy)
const PW = 360, PH = 540
const sheet = new PNG({ width: PW * 3, height: PH * 2 })
const panels = [
  { pose: 'idle',  yaw: 0,           morph: {},          closeup: false, hairSway: 0 },
  { pose: 'wave',  yaw: 0,           morph: { happy:1 }, closeup: false, hairSway: 0.4 },
  { pose: 'think', yaw: 0,           morph: { relaxed:0.35 }, closeup: false, hairSway: -0.3 },
  { pose: 'idle',  yaw: 1.05,        morph: { happy:0.4 }, closeup: false, hairSway: 0.8 },
  { pose: 'idle',  yaw: Math.PI,     morph: {},          closeup: false, hairSway: -0.6 },
  { pose: 'happy', yaw: -0.10,       morph: { happy:1 }, closeup: true,  hairSway: 0.2 },
]
for (let i = 0; i < panels.length; i++) {
  const p = renderPanel(PW, PH, panels[i])
  const ox = (i % 3) * PW, oy = Math.floor(i / 3) * PH
  for (let y = 0; y < PH; y++) {
    for (let x = 0; x < PW; x++) {
      const si = (y * PW + x) * 4, di = ((oy + y) * sheet.width + (ox + x)) * 4
      sheet.data[di]=p.data[si]; sheet.data[di+1]=p.data[si+1]; sheet.data[di+2]=p.data[si+2]; sheet.data[di+3]=255
    }
  }
}
const outSheet = resolve(ART_DIR, 'perch3d_preview_sheet.png')
writeFileSync(outSheet, PNG.sync.write(sheet))
console.log('SAVED', outSheet)
