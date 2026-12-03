# Compila el módulo Java de Gimbal Control y lo convierte a smali.
#
#   .\tools\build-module.ps1 -Jdk <carpeta del JDK> -BuildTools <carpeta de build-tools> `
#                            -AndroidJar <android.jar de la API 33> -Apktool <apktool.jar>
#
# El resultado queda en out\smali\com\baseus\gimbalcontrol: cópialo en
# smali_classes2\com\baseus\gimbalcontrol de la app descompilada con Apktool.
param(
    [Parameter(Mandatory = $true)][string]$Jdk,
    [Parameter(Mandatory = $true)][string]$BuildTools,
    [Parameter(Mandatory = $true)][string]$AndroidJar,
    [Parameter(Mandatory = $true)][string]$Apktool
)
$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = $Jdk
$env:Path = "$Jdk\bin;$env:Path"
$root = Split-Path -Parent $PSScriptRoot
$out = Join-Path $root 'out'
if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory "$out\classes", "$out\dex" | Out-Null

$srcs = Get-ChildItem (Join-Path $root 'src') -Recurse -Filter *.java | ForEach-Object FullName
& "$Jdk\bin\javac.exe" -nowarn -source 8 -target 8 -encoding UTF-8 -cp $AndroidJar -d "$out\classes" $srcs
if ($LASTEXITCODE) { throw 'javac falló' }

$classes = Get-ChildItem "$out\classes" -Recurse -Filter *.class | ForEach-Object FullName
& "$BuildTools\d8.bat" --release --min-api 31 --lib $AndroidJar --output "$out\dex" $classes
if ($LASTEXITCODE) { throw 'd8 falló' }

Compress-Archive "$out\dex\classes.dex" "$out\module.zip" -Force
Move-Item "$out\module.zip" "$out\module.apk" -Force
& "$Jdk\bin\java.exe" -jar $Apktool d -r -f "$out\module.apk" -o "$out\decoded" | Out-Null
Move-Item "$out\decoded\smali" "$out\smali"
Remove-Item -Recurse -Force "$out\decoded", "$out\module.apk"
Write-Host "Listo: $out\smali\com\baseus\gimbalcontrol"
