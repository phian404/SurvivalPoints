#!/usr/bin/env bash
# Собирает dev-копию jar TaCZ для прогона GameTest.
#
# Что делает:
# 1. Обнуляет common-миксины в tacz.mixins.json: их refmap в jar содержит только
#    SRG-цели (`LivingEntity;m_8119_`), а dev-окружение работает с named
#    (`tick`), поэтому mixin не находит цель и валит старт сервера.
# 2. Выбрасывает вложенный (JarJar) simplebedrockmodel: он целиком про рендер
#    и спотыкается о ту же проблему refmap.
#
# Результат: build/tacz-dev/tacz-dev-1.2.0.jar — его подставляет tools/taczdev.gradle.
set -euo pipefail

cd "$(dirname "$0")/.."
SRC="libs/tacz-forge-1.20.1-1.2.0-hotfix.jar"
OUT="build/tacz-dev"
WORK="$OUT/x"

rm -rf "$OUT"
mkdir -p "$WORK"

cd "$WORK"
jar xf "../../../$SRC"

node - <<'EOF'
const fs = require('fs');
const cfg = JSON.parse(fs.readFileSync('tacz.mixins.json', 'utf8'));
cfg.mixins = [];
fs.writeFileSync('tacz.mixins.json', JSON.stringify(cfg, null, 2));

const metaPath = 'META-INF/jarjar/metadata.json';
if (fs.existsSync(metaPath)) {
  const meta = JSON.parse(fs.readFileSync(metaPath, 'utf8'));
  const before = (meta.jars || []).length;
  meta.jars = (meta.jars || []).filter(j => !String(j.path || '').includes('simplebedrockmodel'));
  fs.writeFileSync(metaPath, JSON.stringify(meta, null, 2));
  console.log(`jarjar: ${before} -> ${meta.jars.length}`);
}
EOF

rm -f META-INF/jarjar/simplebedrockmodel-*.jar

cd ..
jar cf tacz-dev-1.2.0.jar -C x .
ls -la tacz-dev-1.2.0.jar
