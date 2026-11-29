<#
.SYNOPSIS
Prepara las dependencias nativas y JS de WAudioSticker en Windows de forma reproducible.
.PARAMETER RequireCoelho
Si se especifica, falla el script si no se puede descargar o compilar el módulo opcional coelho_sound_sticker.mjs.
#>
param(
    [switch]$RequireCoelho
)

$ErrorActionPreference = "Stop"
$RootDir = Split-Path -Parent $PSScriptRoot
$EnvFile = Join-Path $PSScriptRoot "deps-versions.env"

if (-not (Test-Path $EnvFile)) {
    throw "No se encontró $EnvFile."
}

# Cargar versiones fijadas desde scripts/deps-versions.env
$Versions = @{}
Get-Content $EnvFile | ForEach-Object {
    $line = $_.Trim()
    if ($line -and -not $line.StartsWith("#") -and $line.Contains("=")) {
        $parts = $line.Split("=", 2)
        $Versions[$parts[0].Trim()] = $parts[1].Trim().Trim('"')
    }
}

$NodeJsMobileTag = $Versions["NODEJS_MOBILE_TAG"]
$NodeJsMobileSha256 = $Versions["NODEJS_MOBILE_ANDROID_SHA256"]
$LibWebpTag = $Versions["LIBWEBP_TAG"]
$EsbuildVersion = $Versions["ESBUILD_VERSION"]
$CoelhoRepoUrl = $Versions["COELHO_REPO_URL"]
$CoelhoRef = $Versions["COELHO_REF"]

foreach ($tool in @("git", "node", "npm", "npx")) {
    if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) {
        throw "Falta la herramienta requerida '$tool' en PATH."
    }
}

$LibNodeDir = Join-Path $RootDir "app\libnode"
$LibWebpDir = Join-Path $RootDir "app\src\main\cpp\libwebp"
$NodeSrc = Join-Path $RootDir "node_engine"
$AssetsDir = Join-Path $RootDir "app\src\main\assets"
$WorkTmp = Join-Path ([System.IO.Path]::GetTempPath()) ("waudiosticker_deps_" + [guid]::NewGuid().ToString("N"))

New-Item -ItemType Directory -Force -Path (Join-Path $LibNodeDir "bin\arm64-v8a"), (Join-Path $LibNodeDir "include"), $AssetsDir, $WorkTmp | Out-Null

try {
    Write-Host "==> [1/3] Verificando nodejs-mobile ($NodeJsMobileTag, arm64-v8a)..."
    $LibNodeSo = Join-Path $LibNodeDir "bin\arm64-v8a\libnode.so"
    $NodeH = Join-Path $LibNodeDir "include\node\node.h"
    if (-not (Test-Path $LibNodeSo) -or -not (Test-Path $NodeH)) {
        $Rel = Invoke-RestMethod -Uri "https://api.github.com/repos/nodejs-mobile/nodejs-mobile/releases/tags/$NodeJsMobileTag" -Headers @{ "User-Agent" = "WAudioSticker-Setup/16.0.0" }
        $AssetUrl = $null
        foreach ($a in $Rel.assets) {
            if ($a.name.ToLower().Contains("android") -and $a.name.ToLower().EndsWith(".zip")) {
                $AssetUrl = $a.browser_download_url
                break
            }
        }
        if (-not $AssetUrl) { throw "No se encontró el asset Android ZIP en el release $NodeJsMobileTag de nodejs-mobile." }

        Write-Host "    Descargando $AssetUrl"
        $ZipFile = Join-Path $WorkTmp "nodejs-mobile.zip"
        $ExtractDir = Join-Path $WorkTmp "nodejs-mobile"
        Invoke-WebRequest -Uri $AssetUrl -OutFile $ZipFile

        $ActualSha = (Get-FileHash -Path $ZipFile -Algorithm SHA256).Hash.ToLower()
        Write-Host "    SHA-256 descargado: $ActualSha"
        if ($NodeJsMobileSha256) {
            if ($ActualSha -ne $NodeJsMobileSha256.ToLower()) {
                throw "SHA-256 inválido para nodejs-mobile ($NodeJsMobileTag). Esperado: $NodeJsMobileSha256, Obtenido: $ActualSha"
            }
            Write-Host "    SHA-256 verificado OK."
        } else {
            Write-Warning "NODEJS_MOBILE_ANDROID_SHA256 no está fijado en scripts/deps-versions.env; podés copiar el hash de arriba para verificación estricta."
        }

        Expand-Archive -Path $ZipFile -DestinationPath $ExtractDir -Force
        $FoundSo = Get-ChildItem -Path $ExtractDir -Recurse -Filter "libnode.so" | Where-Object { $_.FullName -match "arm64-v8a" } | Select-Object -First 1
        $FoundH = Get-ChildItem -Path $ExtractDir -Recurse -Filter "node.h" | Where-Object { $_.Directory.Name -eq "node" } | Select-Object -First 1
        if (-not $FoundSo -or -not $FoundH) { throw "Faltan libnode.so o node.h dentro del ZIP de nodejs-mobile." }
        Copy-Item $FoundSo.FullName $LibNodeSo -Force
        $IncRoot = Split-Path -Parent $FoundH.Directory.FullName
        Remove-Item -Recurse -Force (Join-Path $LibNodeDir "include") -ErrorAction SilentlyContinue
        Copy-Item -Recurse -Force $IncRoot (Join-Path $LibNodeDir "include")
        Write-Host "    libnode.so y headers instalados OK."
    } else {
        Write-Host "    libnode.so ($NodeJsMobileTag) ya presente."
    }

    Write-Host "==> [2/3] Verificando libwebp ($LibWebpTag) para Motor v2 JNI C++..."
    if (-not (Test-Path (Join-Path $LibWebpDir "CMakeLists.txt"))) {
        & git clone --depth 1 --branch $LibWebpTag https://github.com/webmproject/libwebp.git $LibWebpDir
        if ($LASTEXITCODE -ne 0) { throw "git clone de libwebp ($LibWebpTag) falló con código $LASTEXITCODE." }
    } else {
        Write-Host "    libwebp ya presente."
    }

    Write-Host "==> [3/3] Empaquetando motor Node.js (Baileys + módulo opcional coelho_sound_sticker.mjs)..."
    $Stage = Join-Path $WorkTmp "node_stage"
    New-Item -ItemType Directory -Force -Path $Stage | Out-Null
    Copy-Item (Join-Path $NodeSrc "main.js"), (Join-Path $NodeSrc "package.json") $Stage -Force
    $LockSrc = Join-Path $NodeSrc "package-lock.json"

    Push-Location $Stage
    try {
        if (Test-Path $LockSrc) {
            Copy-Item $LockSrc $Stage -Force
            Write-Host "    Usando npm ci con node_engine/package-lock.json..."
            & npm ci --omit=dev --no-audit --no-fund --ignore-scripts
        } else {
            Write-Warning "No existe node_engine/package-lock.json; usando npm install con versiones exactas de package.json. Ejecutá 'cd node_engine; npm install --package-lock-only' para generar el lockfile."
            & npm install --omit=dev --no-audit --no-fund --ignore-scripts
        }
        if ($LASTEXITCODE -ne 0) { throw "La instalación de dependencias npm falló con código $LASTEXITCODE." }
    } finally {
        Pop-Location
    }

    # Módulo opcional coelho_sound_sticker.mjs (main.js incluye fallback nativo completo wire_v3_1_sound)
    $CoelhoDir = Join-Path $WorkTmp "coelho_som"
    try {
        & git clone --depth 1 --branch $CoelhoRef $CoelhoRepoUrl $CoelhoDir
        if ($LASTEXITCODE -ne 0) { throw "git clone devolvió código $LASTEXITCODE" }
        $CoelhoTs = Join-Path $CoelhoDir "src\sound-sticker.ts"
        if (-not (Test-Path $CoelhoTs)) { throw "No se encontró src/sound-sticker.ts en el repositorio clonado" }
        & npx --yes "esbuild@$EsbuildVersion" $CoelhoTs --bundle --platform=node --format=esm --external:@whiskeysockets/baileys --outfile=(Join-Path $Stage "coelho_sound_sticker.mjs")
        if ($LASTEXITCODE -ne 0) { throw "esbuild@$EsbuildVersion devolvió código $LASTEXITCODE" }
        Write-Host "    coelho_sound_sticker.mjs compilado OK con esbuild@$EsbuildVersion."
    } catch {
        Write-Warning "No se pudo preparar el módulo opcional coelho_sound_sticker.mjs: $($_.Exception.Message)"
        if ($RequireCoelho) {
            throw "Se especificó -RequireCoelho y falló la preparación de coelho_sound_sticker.mjs."
        }
        Write-Warning "Continuando con el fallback nativo wire_v3_1_sound integrado en node_engine/main.js."
    }

    $OutZip = Join-Path $AssetsDir "nodejs-project.zip"
    if (Test-Path $OutZip) { Remove-Item $OutZip -Force }
    Compress-Archive -Path (Join-Path $Stage "*") -DestinationPath $OutZip -Force

    foreach ($req in @($LibNodeSo, $NodeH, (Join-Path $LibWebpDir "CMakeLists.txt"), $OutZip)) {
        if (-not (Test-Path $req) -or (Get-Item $req).Length -le 0) {
            throw "Falta el artefacto obligatorio o está vacío: $req"
        }
    }
    Write-Host "✅ Todas las dependencias nativas y JS fueron preparadas y verificadas."
} finally {
    Remove-Item -Recurse -Force $WorkTmp -ErrorAction SilentlyContinue
}
