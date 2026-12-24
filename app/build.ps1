$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
# Open-source builder for Perch v3.7.1 (pure Java + GLES 2.0, zero native .so).
# Set ANDROID_HOME, JAVA_HOME, and optionally KEYSTORE_PATH / KEYSTORE_PASS_FILE.
# If KEYSTORE_PATH is unset, a local debug.keystore is auto-created (ignored by git).

$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { throw 'Set ANDROID_HOME to your Android SDK path.' }
$btDir = Get-ChildItem "$sdk\build-tools" -Directory | Sort-Object Name -Descending | Select-Object -First 1
if (-not $btDir) { throw "No build-tools found under $sdk\build-tools" }
$b = $btDir.FullName
$a = "$sdk\platforms\android-28\android.jar"
if (-not (Test-Path $a)) {
  $plat = Get-ChildItem "$sdk\platforms" -Directory | Sort-Object Name -Descending | Select-Object -First 1
  $a = "$($plat.FullName)\android.jar"
}
$j = if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin" } else { 'java' }
$javac = if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin\javac.exe" } else { 'javac' }
$jar   = if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin\jar.exe" }   else { 'jar' }
$kt    = if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin\keytool.exe" } else { 'keytool' }
$javaE = if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin\java.exe" } else { 'java' }

$ks = $env:KEYSTORE_PATH
$passArg = $null
if (-not $ks) {
  $ks = "$PSScriptRoot\debug.keystore"
  if (-not (Test-Path $ks)) {
    & $kt -genkeypair -v -keystore $ks -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Perch Debug,O=OpenSource,C=US"
  }
  $passArg = 'pass:android'
} elseif ($env:KEYSTORE_PASS_FILE) {
  $passArg = "file:$($env:KEYSTORE_PASS_FILE)"
} else {
  throw 'Set KEYSTORE_PASS_FILE when using a custom KEYSTORE_PATH.'
}

$out = 'out/Perch-3.7.1.apk'
New-Item -ItemType Directory -Force out | Out-Null
if (Test-Path build) { Remove-Item -Recurse -Force build }
New-Item -Type Directory -Force build/classes, build/dex | Out-Null

$srcs = @(
  'Main.java', 'Rules.java', 'GlHost.java', 'FlyGlOverlay.java', 'LockScreenActivity.java',
  'NotifyListener.java', 'PerchA11y.java', 'PeekHandsView.java',
  'render-3d/PerchGlShaders.java', 'render-3d/PerchGlRig.java', 'render-3d/PerchGlScene.java'
)
& $javac --release 8 -Xlint:-options -encoding UTF-8 -classpath $a -d build/classes @srcs
& $jar cf build/classes.jar -C build/classes .
& $javaE -cp "$b\lib\d8.jar" com.android.tools.r8.D8 --min-api 28 --lib $a --output build/dex build/classes.jar
& "$b\aapt.exe" package -f -M AndroidManifest.xml -I $a -S res -A assets -F build/raw.apk build/dex
& "$b\zipalign.exe" -f 4 build/raw.apk build/aligned.apk
& $javaE -jar "$b\lib\apksigner.jar" sign --ks $ks --ks-pass $passArg --out $out build/aligned.apk
& $javaE -jar "$b\lib\apksigner.jar" verify --verbose $out
Write-Output "BUILT $out ($((Get-Item $out).Length) bytes)"
