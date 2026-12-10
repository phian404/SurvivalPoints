// Чтение файла региона (.mca) и NBT без внешних зависимостей.
// Формат секций 1.18+: section.block_states.palette + .data (packed longs).
function reader(buf) {
  let p = 0;
  const u1 = () => buf.readUInt8(p++);
  const i2 = () => { const v = buf.readInt16BE(p); p += 2; return v; };
  const i4 = () => { const v = buf.readInt32BE(p); p += 4; return v; };
  const i8 = () => { const v = Number(buf.readBigInt64BE(p)); p += 8; return v; };
  const f4 = () => { const v = buf.readFloatBE(p); p += 4; return v; };
  const f8 = () => { const v = buf.readDoubleBE(p); p += 8; return v; };
  const str = () => { const n = buf.readUInt16BE(p); p += 2; const s = buf.toString("utf8", p, p + n); p += n; return s; };
  function payload(t) {
    switch (t) {
      case 1: return buf.readInt8(p++);
      case 2: return i2();
      case 3: return i4();
      case 4: return i8();
      case 5: return f4();
      case 6: return f8();
      case 7: { const n = i4(); const a = Buffer.from(buf.subarray(p, p + n)); p += n; return a; }
      case 8: return str();
      case 9: { const et = u1(); const n = i4(); const a = []; for (let i = 0; i < n; i++) a.push(payload(et)); return a; }
      case 10: { const o = {}; for (;;) { const tt = u1(); if (tt === 0) break; const name = str(); o[name] = payload(tt); } return o; }
      case 11: { const n = i4(); const a = []; for (let i = 0; i < n; i++) a.push(i4()); return a; }
      case 12: { const n = i4(); const a = []; for (let i = 0; i < n; i++) a.push(i8()); return a; }
      default: throw new Error("tag " + t);
    }
  }
  const t = u1();
  const name = str();
  return payload(t);
}

function readRegion(file) {
  const b = require("fs").readFileSync(file);
  const out = [];
  for (let i = 0; i < 1024; i++) {
    const off = b.readUIntBE(i * 4, 3), cnt = b.readUInt8(i * 4 + 3);
    if (!off || !cnt) continue;
    const start = off * 4096;
    const len = b.readInt32BE(start), comp = b.readUInt8(start + 4);
    const body = b.subarray(start + 5, start + 4 + len);
    let raw;
    if (comp === 1) raw = require("zlib").gunzipSync(body);
    else if (comp === 2) raw = require("zlib").inflateSync(body);
    else if (comp === 3) raw = body;
    else continue;
    try { out.push({ cx: i % 32, cz: Math.floor(i / 32), nbt: reader(raw) }); } catch (e) { }
  }
  return out;
}

module.exports = { readRegion, reader };
