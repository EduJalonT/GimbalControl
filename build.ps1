# Construye Gimbal Control a partir del APK original de BaseusControl 1.3.1.
#
#   .\build.ps1 -Apk <BaseusControl 1.3.1.apk> -Jdk <JDK 17+> -BuildTools <build-tools> `
#               -AndroidJar <android.jar API 33> -Apktool <apktool.jar 3.x> -Git <git.exe>
#
# Pasos: verifica el APK original -> lo descompila con Apktool -> aplica patches\gimbalcontrol.patch
# -> compila el módulo Java (tools\build-module.ps1) -> recompila -> zipalign -> firma.
# El resultado queda en build\GimbalControl.apk.
#
# La firma usa keystore\gimbalcontrol.keystore. Si no existe, se crea con una contraseña aleatoria
# guardada en keystore\password.txt. Esa carpeta nunca se sube al repositorio.
# Un APK firmado con otra clave no se instala encima de la versión publicada en las releases.
param(
    [Parameter(Mandatory = $true)][string]$Apk,
    [Parameter(Mandatory = $true)][string]$Jdk,
    [Parameter(Mandatory = $true)][string]$BuildTools,
    [Parameter(Mandatory = $true)][string]$AndroidJar,
    [Parameter(Mandatory = $true)][string]$Apktool,
    [string]$Git = 'git'
)
$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = $Jdk
$env:Path = "$Jdk\bin;$env:Path"
$root = $PSScriptRoot
$work = Join-Path $root 'build'

# Huellas del APK original (BaseusControl 1.3.1, com.dy.baseus, versionCode 20211015).
$expect = @{
    'classes.dex'    = '1a89645a1af1aff41cecf1ec4516cd1282d79a9e91c76c5df19fb053633038b5'
    'classes2.dex'   = '72af86556537b24215baea44908b08ea1fa87020c074b638637b5217936570ca'
    'resources.arsc' = '1f059e7a9861a7e92bd7f67b48a4c24516f7600e0c7ea19487e0e5efa3ab400e'
}
$expectCert = 'a5d5b2d6d471df6a0c5675b505d888dd7dbfcce3'

function Step($m) { Write-Host "==> $m" -ForegroundColor Yellow }

# 1. Verificar el APK original
Step 'Verificando el APK original'
$Apk = (Resolve-Path $Apk).Path
$certs = & "$BuildTools\apksigner.bat" verify --print-certs $Apk
if ($LASTEXITCODE) { throw 'El APK no tiene una firma válida.' }
if (-not ($certs -match "certificate SHA-1 digest: $expectCert")) {
    throw 'El APK no está firmado por Baseus (certificado distinto). Usa BaseusControl 1.3.1 original.'
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead($Apk)
$sha = [Security.Cryptography.SHA256]::Create()
try {
    foreach ($name in $expect.Keys) {
        $e = $zip.GetEntry($name)
        if (-not $e) { throw "Falta $name en el APK." }
        $s = $e.Open()
        $h = ($sha.ComputeHash($s) | ForEach-Object { $_.ToString('x2') }) -join ''
        $s.Close()
        if ($h -ne $expect[$name]) { throw "$name no coincide con BaseusControl 1.3.1 (¿otra versión?)." }
    }
} finally { $zip.Dispose() }
Write-Host '    BaseusControl 1.3.1 original: correcto.'

# 2. Descompilar
Step 'Descompilando'
if (Test-Path $work) { Remove-Item -Recurse -Force $work }
New-Item -ItemType Directory $work | Out-Null
$decoded = Join-Path $work 'decoded'
& "$Jdk\bin\java.exe" -jar $Apktool d -f $Apk -o $decoded | Out-Null
if ($LASTEXITCODE) { throw 'Apktool no pudo descompilar el APK.' }

# 3. Aplicar los cambios de Gimbal Control
Step 'Aplicando patches\gimbalcontrol.patch'
# Dentro de un clon, git apply tomaría las rutas desde la raíz del repositorio y omitiría los
# cambios sin avisar. GIT_CEILING_DIRECTORIES evita que encuentre ese repositorio.
$oldCeiling = $env:GIT_CEILING_DIRECTORIES
$env:GIT_CEILING_DIRECTORIES = $work -replace '\\', '/'
Push-Location $decoded
try {
    & $Git -c core.autocrlf=false apply -p2 --binary --whitespace=nowarn (Join-Path $root 'patches\gimbalcontrol.patch')
    if ($LASTEXITCODE) { throw 'El parche no se pudo aplicar.' }
} finally { Pop-Location; $env:GIT_CEILING_DIRECTORIES = $oldCeiling }
if (-not (Select-String -Quiet -SimpleMatch -Path (Join-Path $decoded 'AndroidManifest.xml') -Pattern 'package="com.baseus.gimbalcontrol"')) {
    throw 'El parche no tuvo efecto sobre la app descompilada.'
}

# 4. Módulo Java propio
Step 'Compilando el módulo Java'
& (Join-Path $root 'tools\build-module.ps1') -Jdk $Jdk -BuildTools $BuildTools -AndroidJar $AndroidJar -Apktool $Apktool
$dst = Join-Path $decoded 'smali_classes2\com\baseus\gimbalcontrol'
if (Test-Path $dst) { Remove-Item -Recurse -Force $dst }
Copy-Item -Recurse (Join-Path $root 'out\smali\com\baseus\gimbalcontrol') $dst

# 5. Recompilar, alinear y firmar
Step 'Recompilando'
$unsigned = Join-Path $work 'unsigned.apk'
& "$Jdk\bin\java.exe" -jar $Apktool b $decoded -o $unsigned | Out-Null
if (-not (Test-Path $unsigned)) { throw 'Apktool no pudo recompilar.' }
$aligned = Join-Path $work 'aligned.apk'
& "$BuildTools\zipalign.exe" -f -p 4 $unsigned $aligned
if ($LASTEXITCODE) { throw 'zipalign falló.' }

Step 'Firmando'
$ksDir = Join-Path $root 'keystore'
$ks = Join-Path $ksDir 'gimbalcontrol.keystore'
$pwFile = Join-Path $ksDir 'password.txt'
if (-not (Test-Path $ks)) {
    New-Item -ItemType Directory -Force $ksDir | Out-Null
    $bytes = New-Object byte[] 24
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    $pw = [Convert]::ToBase64String($bytes) -replace '[+/=]', 'x'
    Set-Content $pwFile $pw -Encoding ascii
    & "$Jdk\bin\keytool.exe" -genkeypair -keystore $ks -alias gimbalcontrol -keyalg RSA -keysize 3072 `
        -validity 10000 -dname 'CN=Gimbal Control' -storepass $pw -keypass $pw | Out-Null
    Write-Host '    Clave nueva creada en keystore\ (no la subas al repositorio).'
}
$pw = (Get-Content $pwFile -TotalCount 1).Trim()
$out = Join-Path $work 'GimbalControl.apk'
& "$BuildTools\apksigner.bat" sign --ks $ks --ks-key-alias gimbalcontrol --ks-pass "pass:$pw" --key-pass "pass:$pw" `
    --v4-signing-enabled false --out $out $aligned
if ($LASTEXITCODE) { throw 'apksigner falló.' }
Remove-Item -Recurse -Force (Join-Path $root 'out')
Write-Host "Listo: $out" -ForegroundColor Green
