param(
    [string]$Out = "dist/kyf42-subtest.apk"
)

$ErrorActionPreference = "Continue"
$sdk = if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } elseif ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$bt = Join-Path $sdk "build-tools\36.0.0"
$androidJar = Join-Path $sdk "platforms\android-35\android.jar"
$javac = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin\javac.exe" } else { "javac" }
$keytool = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin\keytool.exe" } else { "keytool" }

$app = Resolve-Path "app"
$work = Join-Path (Get-Location) "work\app"
if (Test-Path $work) { Remove-Item -Recurse -Force $work }
New-Item -ItemType Directory -Force $work, "$work\res", "$work\gen", "$work\classes" | Out-Null

# 1. compile resources
& "$bt\aapt2.exe" compile --dir "$app\res" -o "$work\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

# 2. link resources and generate R.java
& "$bt\aapt2.exe" link -o "$work\base.apk" -I $androidJar `
    --manifest "$app\AndroidManifest.xml" `
    --java "$work\gen" `
    --min-sdk-version 26 --target-sdk-version 28 `
    "$work\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

# 3. compile java
$srcs = Get-ChildItem -Recurse -Filter *.java "$app\src", "$work\gen" | ForEach-Object { $_.FullName }
& $javac -source 8 -target 8 -Xlint:-options -classpath $androidJar -d "$work\classes" $srcs
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

# 4. dex
New-Item -ItemType Directory -Force "$work\dex" | Out-Null
$classes = Get-ChildItem -Recurse -Filter *.class "$work\classes" | ForEach-Object { $_.FullName }
& "$bt\d8.bat" --min-api 26 --lib $androidJar --output "$work\dex" $classes
if (-not (Test-Path "$work\dex\classes.dex")) { throw "d8 produced no classes.dex" }

# 5. put classes.dex into the apk
python -c @"
import zipfile, shutil, sys
src = r'$work\base.apk'
dst = r'$work\unaligned.apk'
with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, 'w', zipfile.ZIP_STORED) as zout:
    for item in zin.infolist():
        zout.writestr(item, zin.read(item.filename))
    zout.write(r'$work\dex\classes.dex', 'classes.dex')
"@
if ($LASTEXITCODE -ne 0) { throw "packaging failed" }

# 6. align
New-Item -ItemType Directory -Force (Split-Path $Out) | Out-Null
& "$bt\zipalign.exe" -f -p 4 "$work\unaligned.apk" $Out
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

# 7. sign (debug key, created on first run)
$ks = "work\debug.keystore"
if (-not (Test-Path $ks)) {
    & $keytool -genkeypair -keystore $ks -alias androiddebugkey `
        -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 10000 `
        -dname "CN=Android Debug,O=Android,C=US" 2>$null
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}
& "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android --out $Out $Out
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

Write-Output "built $Out"

