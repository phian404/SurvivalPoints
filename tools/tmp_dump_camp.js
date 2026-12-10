// Временный дампер блоков из регионов сейва (1.18+ формат секций).
// Запуск: node tools/tmp_dump_camp.js <каталог region> [x1 z1 x2 z2]
const fs = require('fs'), zlib = require('zlib');

function nbt(b) {
  let p = 0;
  const u1 = () => b.readUInt8(p++);
  const i2 = () => { const v = b.readInt16BE(p); p += 2; return v; };
  const i4 = () => { const v = b.readInt32BE(p); p += 4; return v; };
  function name() { const l = i2(); let s = ''; for (let i = 0; i < l; i++) s += String.fromCharCode(b[p++]); return s; }
  function payload(t) {
    switch (t) {
      case 1: return u1();
      case 2: return i2();
      case 3: return i4();
      case 4: { const v = b.readBigInt64BE(p); p += 8; return v; }
      case 5: { const v = b.readFloatBE(p); p += 4; return v; }
      case 6: { const v = b.readDoubleBE(p); p += 8; return v; }
      case 7: { const l = i4(); const a = b.slice(p, p + l); p += l; return a; }
      case 8: { const l = i2(); const s = b.toString('utf8', p, p + l); p += l; return s; }
      case 9: { const it = u1(), l = i4(); const a = []; for (let i = 0; i < l; i++) a.push(payload(it)); return a; }
      case 10: { const o = {}; while (true) { const t2 = u1(); if (!t2) return o; const n = name(); o[n] = payload(t2); } }
      case 11: { const l = i4(); const a = []; for (let i = 0; i < l; i++) a.push(i4()); return a; }
      case 12: { const l = i4(); const a = []; for (let i = 0; i < l; i++) { a.push(b.readBigInt64BE(p)); p += 8; } return a; }
      default: throw new Error('tag ' + t + ' at ' + p);
    }
  }
  const t = u1(); if (t !== 10) throw new Error('root ' + t); name(); return payload(10);
}

function parseRegion(file, cb) {
  const b = fs.readFileSync(file);
  for (let i = 0; i < 1024; i++) {
    const raw = b.readUInt32BE(i * 4), off = raw >> 8;
    if (!off) continue;
    const o = off * 4096;
    const len = b.readUInt32BE(o), ct = b.readUInt8(o + 4);
    let d = b.slice(o + 5, o + 4 + len);
    try {
      if (ct === 2) d = zlib.inflateSync(d);
      else if (ct === 1) d = zlib.gunzipSync(d);
    } catch (e) { continue; }
    let root; try { root = nbt(d); } catch (e) { continue; }
    cb(root);
  }
}

const dir = process.argv[2] || 'run/saves/Новый мир (30)/region/';
const [x1, z1, x2, z2] = process.argv.slice(3, 7).map(Number);
const hasBox = !Number.isNaN(x1);

const FILTER = (process.env.FILTER || 'tacz,survivalpoints:post,minecraft:dirt,minecraft:grass_block')
  .split(',').map(s => s.trim()).filter(Boolean);
const ALL = process.env.ALL === '1';

const recs = [];
for (const f of fs.readdirSync(dir)) {
  if (!f.endsWith('.mca')) continue;
  parseRegion(dir + f, (root) => {
    const ox = root.xPos * 32, oz = root.zPos * 32;
    for (const sec of root.sections) {
      const bs = sec.block_states;
      if (!bs || !bs.palette) continue;
      const pal = bs.palette, data = bs.data;
      const sy = sec.Y > 127 ? sec.Y - 256 : sec.Y, y0 = sy * 16;
      const want = [];
      pal.forEach((e, i) => {
        const n = e.Name;
        if (n !== 'minecraft:air' && (ALL || FILTER.some(f => n.includes(f)))) {
          want.push([i, n, e.Properties && Object.keys(e.Properties).length ? e.Properties : null]);
        }
      });
      if (!want.length) continue;
      const single = !data || !data.length;
      const bits = Math.max(4, Math.ceil(Math.log2(pal.length)));
      const per = Math.floor(64 / bits);
      const mask = (1n << BigInt(bits)) - 1n;
      for (let i = 0; i < 4096; i++) {
        let v;
        if (single) v = 0;
        else {
          const w = data[Math.floor(i / per)];
          v = Number((w >> BigInt((i % per) * bits)) & mask);
        }
        const hit = want.find(e => e[0] === v);
        if (!hit) continue;
        recs.push({ wx: ox + (i & 15), wy: y0 + (i >> 8), wz: oz + ((i >> 4) & 15), n: hit[1], props: hit[2] });
      }
    }
  });
}

const F = r => `${r.wx},${r.wy},${r.wz} ${r.n}${r.props ? ' ' + JSON.stringify(r.props) : ''}`;
const inBox = r => !hasBox || (r.wx >= x1 && r.wx <= x2 && r.wz >= z1 && r.wz <= z2);
console.log('== tacz/post:');
recs.filter(r => inBox(r) && (ALL || FILTER.some(f => r.n.includes(f))))
  .sort((a, b) => a.wz - b.wz || a.wx - b.wx || a.wy - b.wy).forEach(r => console.log(F(r)));
console.log('== под вертикальными опорами:');
for (const r of recs.filter(r => inBox(r) && r.n === 'survivalpoints:post' && r.props && r.props.axis === 'y')) {
  const below = recs.find(q => q.wx === r.wx && q.wz === r.wz && q.wy === r.wy - 1);
  console.log(F(r), '->', below ? F(below) : '(не dirt/grass: другой блок)');
}
