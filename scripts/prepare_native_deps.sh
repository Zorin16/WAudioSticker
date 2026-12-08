#!/usr/bin/env bash
set -euo pipefail

# Prepara las dependencias nativas y JS de WAudioSticker de forma reproducible.
# Uso:
#   ./scripts/prepare_native_deps.sh                  # coelho_sound_sticker.mjs opcional (usa fallback nativo si falla)
#   ./scripts/prepare_native_deps.sh --require-coelho # falla si no se puede compilar coelho_sound_sticker.mjs

REQUIRE_COELHO=0
for arg in "$@"; do
  case "$arg" in
    --require-coelho) REQUIRE_COELHO=1 ;;
    *) echo "Opción desconocida: $arg" >&2; exit 2 ;;
  esac
done

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/deps-versions.env
source "$ROOT_DIR/scripts/deps-versions.env"

LIBNODE_DIR="$ROOT_DIR/app/libnode"
LIBWEBP_DIR="$ROOT_DIR/app/src/main/cpp/libwebp"
NODE_SRC="$ROOT_DIR/node_engine"
ASSETS_DIR="$ROOT_DIR/app/src/main/assets"
WORK_TMP="$(mktemp -d)"
trap 'rm -rf "$WORK_TMP"' EXIT

for cmd in curl unzip git node npm npx python3; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "ERROR: Falta la herramienta requerida '$cmd' en PATH." >&2
    exit 1
  fi
done

mkdir -p "$LIBNODE_DIR/bin/arm64-v8a" "$LIBNODE_DIR/include" "$ASSETS_DIR"

echo "==> [1/3] Verificando nodejs-mobile ($NODEJS_MOBILE_TAG, arm64-v8a)..."
if [ ! -f "$LIBNODE_DIR/bin/arm64-v8a/libnode.so" ] || [ ! -f "$LIBNODE_DIR/include/node/node.h" ]; then
  ASSET_URL="$(python3 - "$NODEJS_MOBILE_TAG" << 'PY'
import json, sys, urllib.request
tag = sys.argv[1]
req = urllib.request.Request(
    f"https://api.github.com/repos/nodejs-mobile/nodejs-mobile/releases/tags/{tag}",
    headers={"User-Agent": "WAudioSticker-Setup/17.0.0"}
)
rel = json.loads(urllib.request.urlopen(req).read().decode("utf-8"))
for a in rel.get("assets", []):
    name = a.get("name", "").lower()
    if "android" in name and name.endswith(".zip"):
        print(a["browser_download_url"])
        raise SystemExit(0)
raise SystemExit(f"No se encontró el asset Android ZIP en el release {tag} de nodejs-mobile.")
PY
)"
  echo "    Descargando $ASSET_URL"
  curl -fsSL "$ASSET_URL" -o "$WORK_TMP/nodejs-mobile.zip"
  ACTUAL_SHA="$(python3 - "$WORK_TMP/nodejs-mobile.zip" << 'PY'
import hashlib, sys
from pathlib import Path
print(hashlib.sha256(Path(sys.argv[1]).read_bytes()).hexdigest())
PY
)"
  echo "    SHA-256 descargado: $ACTUAL_SHA"
  if [ -n "${NODEJS_MOBILE_ANDROID_SHA256:-}" ]; then
    if [ "$ACTUAL_SHA" != "$NODEJS_MOBILE_ANDROID_SHA256" ]; then
      echo "ERROR: SHA-256 inválido para nodejs-mobile ($NODEJS_MOBILE_TAG)." >&2
      echo "  Esperado : $NODEJS_MOBILE_ANDROID_SHA256" >&2
      echo "  Obtenido : $ACTUAL_SHA" >&2
      exit 1
    fi
    echo "    SHA-256 verificado OK."
  else
    echo "    AVISO: NODEJS_MOBILE_ANDROID_SHA256 no está fijado en scripts/deps-versions.env; podés copiar el hash de arriba para verificación estricta."
  fi

  unzip -q -o "$WORK_TMP/nodejs-mobile.zip" -d "$WORK_TMP/nodejs-mobile"
  FOUND_SO="$(find "$WORK_TMP/nodejs-mobile" -path '*/arm64-v8a/libnode.so' | head -n 1)"
  FOUND_H="$(find "$WORK_TMP/nodejs-mobile" -path '*/include/node/node.h' | head -n 1)"
  if [ -z "$FOUND_SO" ] || [ -z "$FOUND_H" ]; then
    echo "ERROR: No se encontraron arm64-v8a/libnode.so o include/node/node.h dentro del ZIP." >&2
    exit 1
  fi
  cp "$FOUND_SO" "$LIBNODE_DIR/bin/arm64-v8a/libnode.so"
  INC_ROOT="$(dirname "$(dirname "$FOUND_H")")"
  rm -rf "$LIBNODE_DIR/include"
  cp -R "$INC_ROOT" "$LIBNODE_DIR/include"
  echo "    libnode.so y headers instalados OK."
else
  echo "    libnode.so ($NODEJS_MOBILE_TAG) ya presente."
fi

echo "==> [2/3] Verificando libwebp ($LIBWEBP_TAG) para Motor v2 JNI C++..."
if [ ! -f "$LIBWEBP_DIR/CMakeLists.txt" ]; then
  git clone --depth 1 --branch "$LIBWEBP_TAG" https://github.com/webmproject/libwebp.git "$LIBWEBP_DIR"
else
  echo "    libwebp ya presente."
fi
if [ ! -f "$LIBWEBP_DIR/CMakeLists.txt" ]; then
  echo "ERROR: libwebp no contiene CMakeLists.txt en $LIBWEBP_DIR." >&2
  exit 1
fi

echo "==> [3/3] Empaquetando motor Node.js (Baileys + módulo opcional coelho_sound_sticker.mjs)..."
STAGE="$WORK_TMP/node_stage"
mkdir -p "$STAGE"
cp "$NODE_SRC/main.js" "$NODE_SRC/package.json" "$STAGE/"
if [ -f "$NODE_SRC/coelho_sound_sticker.mjs" ]; then
  cp "$NODE_SRC/coelho_sound_sticker.mjs" "$STAGE/"
  echo "    Using bundled coelho_sound_sticker.mjs from node_engine/."
fi
if [ -f "$NODE_SRC/package-lock.json" ]; then
  cp "$NODE_SRC/package-lock.json" "$STAGE/"
  echo "    Usando npm ci con node_engine/package-lock.json..."
  (cd "$STAGE" && npm ci --omit=dev --no-audit --no-fund --ignore-scripts)
else
  echo "    AVISO: No existe node_engine/package-lock.json; usando npm install con versiones exactas de package.json."
  echo "           Para bloquear el árbol completo, ejecutá: (cd node_engine && npm install --package-lock-only)"
  (cd "$STAGE" && npm install --omit=dev --no-audit --no-fund --ignore-scripts)
fi

# Optional coelho_sound_sticker.mjs module (main.js includes a full native wire_v3_1_sound fallback).
# Prefer the bundled fixed module; only fetch/build upstream when it is missing.
if [ -f "$STAGE/coelho_sound_sticker.mjs" ]; then
  echo "    Bundled coelho_sound_sticker.mjs ready."
elif git clone --depth 1 --branch "$COELHO_REF" "$COELHO_REPO_URL" "$WORK_TMP/coelho_som"; then
  if [ -f "$WORK_TMP/coelho_som/src/sound-sticker.ts" ]; then
    if npx --yes "esbuild@${ESBUILD_VERSION}" "$WORK_TMP/coelho_som/src/sound-sticker.ts" \
      --bundle --platform=node --format=esm --external:@whiskeysockets/baileys \
      --outfile="$STAGE/coelho_sound_sticker.mjs"; then
      echo "    coelho_sound_sticker.mjs compilado OK con esbuild@${ESBUILD_VERSION}."
    else
      echo "AVISO: Falló la compilación de coelho_sound_sticker.mjs con esbuild@${ESBUILD_VERSION}." >&2
      if [ "$REQUIRE_COELHO" -eq 1 ]; then exit 1; fi
      echo "       Continuando con el fallback nativo wire_v3_1_sound integrado en node_engine/main.js." >&2
    fi
  else
    echo "AVISO: No se encontró src/sound-sticker.ts en $COELHO_REPO_URL ($COELHO_REF)." >&2
    if [ "$REQUIRE_COELHO" -eq 1 ]; then exit 1; fi
    echo "       Continuando con el fallback nativo wire_v3_1_sound integrado en node_engine/main.js." >&2
  fi
else
  echo "AVISO: No se pudo clonar $COELHO_REPO_URL." >&2
  if [ "$REQUIRE_COELHO" -eq 1 ]; then exit 1; fi
  echo "       Continuando con el fallback nativo wire_v3_1_sound integrado en node_engine/main.js." >&2
fi

python3 - "$STAGE" "$ASSETS_DIR/nodejs-project.zip" << 'PY'
import sys, zipfile
from pathlib import Path
stage, out_zip = Path(sys.argv[1]), Path(sys.argv[2])
with zipfile.ZipFile(out_zip, "w", zipfile.ZIP_DEFLATED) as zf:
    for p in stage.rglob("*"):
        if p.is_file():
            if p.suffix in {".ts", ".map"} or p.name.endswith(".d.ts"):
                continue
            zf.write(p, p.relative_to(stage))
print(f"    Empaquetado {out_zip} ({out_zip.stat().st_size / (1024*1024):.2f} MB)")
PY

# Verificación final estricta de artefactos obligatorios
for req in "$LIBNODE_DIR/bin/arm64-v8a/libnode.so" "$LIBNODE_DIR/include/node/node.h" "$LIBWEBP_DIR/CMakeLists.txt" "$ASSETS_DIR/nodejs-project.zip"; do
  if [ ! -s "$req" ]; then
    echo "ERROR: Falta el artefacto obligatorio o está vacío: $req" >&2
    exit 1
  fi
done

echo "✅ Todas las dependencias nativas y JS fueron preparadas y verificadas."
