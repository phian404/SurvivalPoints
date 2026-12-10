// Дамп блоков из сейва по мировым координатам: сам находит самый свежий мир,
// файл региона и чанк, поэтому не нужно каждый раз искать r.<cx>.<cz>.mca руками.
//
// Запуск: node tools/debug/blocks.js <x1> <y1> <z1> <x2> <y2> <z2> [--save "имя мира"] [--all] [--only tacz,plank]
//   --save  имя каталога в run/saves (по умолчанию самый свежий по level.dat)
//   --all   показывать и ванильные блоки (по умолчанию скрыты air, stone, dirt, grass_block и т.п.)
//   --only  фильтр по подстроке в имени блока (можно через запятую)
const fs = require("fs");
const path = require("path");
const { readRegion } = require("./region.js");

const SAVES = path.join(__dirname, "..", "..", "run", "saves");
const HIDE = new Set([
  "minecraft:air", "minecraft:cave_air", "minecraft:void_air",
  "minecraft:stone", "minecraft:dirt", "minecraft:grass_block",
  "minecraft:bedrock", "minecraft:gravel", "minecraft:water",
]);

const argv = process.argv.slice(2);
const opts = { save: null, all: false, only: null };
const nums = [];
for (let i = 0; i < argv.length; i++) {
  const a = argv[i];
  if (a === "--all") opts.all = true;
  else if (a === "--save") opts.save = argv[++i];
  else if (a === "--only") opts.only = argv[++i].split(",").map((s) => s.trim()).filter(Boolean);
  else nums.push(Number(a));
}
if (nums.length !== 6 || nums.some((n) => !Number.isFinite(n))) {
  console.log("нужен бокс: <x1> <y1> <z1> <x2> <y2> <z2>");
  process.exit(1);
}
const [ax, ay, az, bx, by, bz] = nums;
const minX = Math.min(ax, bx), maxX = Math.max(ax, bx);
const minY = Math.min(ay, by), maxY = Math.max(ay, by);
const minZ = Math.min(az, bz), maxZ = Math.max(az, bz);

function latestSave() {
  if (opts.save) return path.join(SAVES, opts.save);
  if (!fs.existsSync(SAVES)) throw new Error("нет каталога " + SAVES);
  let best = null, bestT = -1;
  for (const name of fs.readdirSync(SAVES)) {
    const level = path.join(SAVES, name, "level.dat");
    if (!fs.existsSync(level)) continue;
    const t = fs.statSync(level).mtimeMs;
    if (t > bestT) { bestT = t; best = name; }
  }
  if (!best) throw new Error("в " + SAVES + " нет миров");
  return path.join(SAVES, best);
}

const saveDir = latestSave();
console.log("мир:", path.basename(saveDir));

function shortName(entry) {
  const name = entry.Name
    .replace("minecraft:", "")
    .replace("survivalpoints:", "sp:");
  const props = entry.Properties || {};
  const keys = ["facing", "part", "axis", "half", "hanging", "shape", "open", "lit", "type"];
  const s = keys.filter((k) => props[k] !== undefined).map((k) => k + "=" + props[k]).join(",");
  return s ? name + "[" + s + "]" : name;
}

const BITS = (n) => (n <= 1 ? 0 : 32 - Math.clz32(n - 1));
const out = [];

for (let cx = minX >> 4; cx <= maxX >> 4; cx++) {
  for (let cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
    const regionFile = path.join(saveDir, "region", `r.${cx >> 5}.${cz >> 5}.mca`);
    if (!fs.existsSync(regionFile)) continue;
    for (const chunk of readRegion(regionFile)) {
      if (chunk.cx !== (cx & 31) || chunk.cz !== (cz & 31)) continue;
      for (const sec of chunk.nbt.sections || []) {
        const secY = sec.Y;
        const minSecY = secY * 16;
        if (minSecY + 15 < minY || minSecY > maxY) continue;
        const bs = sec.block_states || {};
        const pal = bs.palette || [];
        const data = bs.data;
        if (!pal.length) continue;
        const bits = Math.max(4, BITS(pal.length));
        const perLong = Math.floor(64 / bits);
        const mask = BigInt((1 << bits) - 1);
        for (let y = 0; y < 16; y++) {
          const wy = minSecY + y;
          if (wy < minY || wy > maxY) continue;
          for (let z = 0; z < 16; z++) {
            const wz = cz * 16 + z;
            if (wz < minZ || wz > maxZ) continue;
            for (let x = 0; x < 16; x++) {
              const wx = cx * 16 + x;
              if (wx < minX || wx > maxX) continue;
              const idx = (y * 16 + z) * 16 + x;
              let state = 0;
              if (data && data.length) {
                const long = BigInt(data[Math.floor(idx / perLong)]);
                state = Number((long >> BigInt((idx % perLong) * bits)) & mask);
              }
              const entry = pal[state];
              if (!entry) continue;
              if (!opts.all && HIDE.has(entry.Name)) continue;
              if (opts.only && !opts.only.some((f) => entry.Name.includes(f))) continue;
              out.push([wx, wy, wz, shortName(entry)]);
            }
          }
        }
      }
    }
  }
}

out.sort((a, b) => a[1] - b[1] || a[2] - b[2] || a[0] - b[0]);
if (!out.length) console.log("в этом боксе ничего не найдено (чанк не сохранён?)");
for (const r of out) console.log(r.join(" "));
