param(
  [string]$ToolchainBase = "C:\Users\User\.gemini\antigravity\brain\28fac7f0-d251-441c-908e-78ef28e240c1\scratch\toolchain",
  [string]$OutputApk = "D:\quotex-pro-signal-browser\Quotex-Pro-Signal-Mobile.apk"
)

$ErrorActionPreference = "Stop"

$projectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$mainDir = Join-Path $projectDir "app\src\main"
$buildDir = Join-Path $projectDir "build"

$jdkDir = (Get-ChildItem $ToolchainBase -Directory | Where-Object { $_.Name -like "jdk-17*" } | Select-Object -First 1).FullName
$sdkDir = Join-Path $ToolchainBase "sdk"
$androidJar = Join-Path $sdkDir "platforms\android-34\android.jar"
$buildTools = Join-Path $sdkDir "build-tools\34.0.0"

$aapt2 = Join-Path $buildTools "aapt2.exe"
$d8 = Join-Path $buildTools "d8.bat"
$zipalign = Join-Path $buildTools "zipalign.exe"
$apksigner = Join-Path $buildTools "apksigner.bat"
$javac = Join-Path $jdkDir "bin\javac.exe"
$keytool = Join-Path $jdkDir "bin\keytool.exe"

$env:JAVA_HOME = $jdkDir
$env:PATH = "$jdkDir\bin;$buildTools;$env:PATH"

if (Test-Path $buildDir) { Remove-Item -Recurse -Force $buildDir }
New-Item -ItemType Directory -Force -Path "$buildDir\gen", "$buildDir\classes", "$buildDir\dex" | Out-Null

Write-Output "[1/6] Compiling Android resources with aapt2..."
& $aapt2 compile --dir "$mainDir\res" -o "$buildDir\compiled_res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed ($LASTEXITCODE)" }

Write-Output "[2/6] Linking resources, manifest, and assets..."
& $aapt2 link `
  -I $androidJar `
  --manifest "$mainDir\AndroidManifest.xml" `
  -A "$mainDir\assets" `
  -R "$buildDir\compiled_res.zip" `
  --java "$buildDir\gen" `
  --min-sdk-version 24 `
  --target-sdk-version 34 `
  --version-code 2 `
  --version-name "1.0.1" `
  --auto-add-overlay `
  -o "$buildDir\unsigned.apk"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed ($LASTEXITCODE)" }

Write-Output "[3/6] Compiling Java sources..."
$javaFiles = @(Get-ChildItem "$buildDir\gen" -Recurse -Filter "*.java" | Select-Object -ExpandProperty FullName) +
             @(Get-ChildItem "$mainDir\java" -Recurse -Filter "*.java" | Select-Object -ExpandProperty FullName)
& $javac --release 11 -encoding UTF-8 -classpath $androidJar -d "$buildDir\classes" @javaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed ($LASTEXITCODE)" }

Write-Output "[4/6] Converting bytecode to DEX with d8..."
$classFiles = Get-ChildItem "$buildDir\classes" -Recurse -Filter "*.class" | Select-Object -ExpandProperty FullName
& $d8 --release --min-api 24 --lib $androidJar --output "$buildDir\dex" @classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed ($LASTEXITCODE)" }

Write-Output "[5/6] Packaging classes.dex (STORED resources.arsc + normalized / paths) and running zipalign..."
$fixedApk = "$buildDir\unsigned_fixed.apk"
if (Test-Path $fixedApk) { Remove-Item -Force $fixedApk }
New-Item -ItemType Directory -Force -Path "$buildDir\tools" | Out-Null
& $javac --release 11 -d "$buildDir\tools" (Join-Path $projectDir "ApkPacker.java")
if ($LASTEXITCODE -ne 0) { throw "ApkPacker compile failed" }
& (Join-Path $jdkDir "bin\java.exe") -cp "$buildDir\tools" ApkPacker "$buildDir\unsigned.apk" "$buildDir\dex\classes.dex" $fixedApk
if ($LASTEXITCODE -ne 0) { throw "ApkPacker run failed" }

& $zipalign -p -f 4 $fixedApk "$buildDir\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed ($LASTEXITCODE)" }
& $zipalign -c -v 4 "$buildDir\aligned.apk" | Select-Object -Last 5
if ($LASTEXITCODE -ne 0) { throw "zipalign verify failed ($LASTEXITCODE)" }

Write-Output "[6/6] Signing APK (v1 + v2 + v3)..."
$keystore = Join-Path $projectDir "quotex-pro-release.jks"
if (-not (Test-Path $keystore)) {
  & $keytool -genkeypair -v `
    -keystore $keystore `
    -storepass "quotexpro2026" `
    -keypass "quotexpro2026" `
    -alias "quotexpro" `
    -keyalg RSA -keysize 2048 -validity 10000 `
    -dname "CN=Quotex Pro Signal, OU=Mobile, O=Quotex Pro, L=Global, S=Global, C=US"
  if ($LASTEXITCODE -ne 0) { throw "keytool failed ($LASTEXITCODE)" }
}

& $apksigner sign `
  --ks $keystore `
  --ks-key-alias "quotexpro" `
  --ks-pass "pass:quotexpro2026" `
  --key-pass "pass:quotexpro2026" `
  --v1-signing-enabled true `
  --v2-signing-enabled true `
  --v3-signing-enabled true `
  --out $OutputApk `
  "$buildDir\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed ($LASTEXITCODE)" }

Write-Output "=== VERIFYING APK ==="
& $apksigner verify --verbose $OutputApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed ($LASTEXITCODE)" }

Write-Output "=== APK BADGING ==="
& $aapt2 dump badging $OutputApk | Select-Object -First 20

$info = Get-Item $OutputApk
Write-Output "SUCCESS! APK built: $($info.FullName) ($([math]::Round($info.Length / 1MB, 2)) MB)"
