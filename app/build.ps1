$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
# Builds Perch 3.12.0 (glassmorphic Studio UI renovation + hero poses + Material drawables) into seamless-work/out/Perch-3.12.0.apk.
# Signing keystore + password file are referenced in place from ../companion (never copied or printed).
$b='../companion/tools/android-16'
$j='C:/Program Files/Java/jdk-25.0.5.1/bin'
$a='../companion/tools/android-9/android.jar'
$ks='../companion/release.p12'
$passfile='../companion/local.pass'
$out='out/Perch-3.17.0.apk'
New-Item -ItemType Directory -Force out | Out-Null
if(Test-Path build){Remove-Item -Recurse -Force build}
New-Item -Type Directory -Force build/gen,build/classes,build/dex | Out-Null
function Invoke-Native([string]$Exe,[string[]]$Arguments){
 $old=$ErrorActionPreference
 $ErrorActionPreference='Continue'
 $lines=@(& $Exe @Arguments 2>&1 | ForEach-Object { "$_" })
 $code=$LASTEXITCODE
 $ErrorActionPreference=$old
 if($code -ne 0){$lines | ForEach-Object { [Console]::Error.WriteLine($_) }; throw "$Exe failed (exit $code)"}
 return $lines
}
$null=Invoke-Native "$b/aapt.exe" @('package','-f','-m','-J','build/gen','-M','AndroidManifest.xml','-I',$a,'-S','res')
$srcs=@(
 'Main.java',
 'PerchStudioUi.java',
 'PerchEntranceFx.java',
 'Rules.java',
 'GlHost.java',
 'FlyGlOverlay.java',
 'LockScreenActivity.java',
 'NotifyListener.java',
 'PerchA11y.java',
 'PeekHandsView.java',
 'render-3d/PerchGlShaders.java',
 'render-3d/PerchGlRig.java',
 'render-3d/PerchAssetCache.java',
 'render-3d/PerchGlScene.java'
)
$javacArgs=@('--release','8','-Xlint:-options','-encoding','UTF-8','-classpath',$a,'-d','build/classes')+$srcs+@('build/gen/local/c2/perch/R.java')
$null=Invoke-Native "$j/javac.exe" $javacArgs
$null=Invoke-Native "$j/jar.exe" @('cf','build/classes.jar','-C','build/classes','.')
$null=Invoke-Native "$j/java.exe" @('-cp',"$b/lib/d8.jar",'com.android.tools.r8.D8','--min-api','28','--lib',$a,'--output','build/dex','build/classes.jar')
$null=Invoke-Native "$b/aapt.exe" @('package','-f','-M','AndroidManifest.xml','-I',$a,'-S','res','-A','assets','-F','build/raw.apk','build/dex')
$null=Invoke-Native "$b/zipalign.exe" @('-f','4','build/raw.apk','build/aligned.apk')
$null=Invoke-Native "$j/java.exe" @('-jar',"$b/lib/apksigner.jar",'sign','--ks',$ks,'--ks-pass',"file:$passfile",'--out',$out,'build/aligned.apk')
$null=Invoke-Native "$j/java.exe" @('-jar',"$b/lib/apksigner.jar",'verify','--verbose',$out)
$certs=Invoke-Native "$j/keytool.exe" @('-printcert','-jarfile',$out)
$line=($certs | Select-String -Pattern 'SHA256:' | Select-Object -First 1).ToString()
$after=$line.Substring($line.IndexOf('SHA256:')+7)
$sha=($after -replace '[^0-9a-fA-F]','').ToLower()
$want='36c944c0f301592050915a69245446783700e8a666d21b07c6379de28a8ab7e1'
if($sha -ne $want){throw "Signing certificate SHA-256 mismatch: $sha"}
$hash=(Get-FileHash $out -Algorithm SHA256).Hash.ToLower()
$size=(Get-Item $out).Length
Write-Output "BUILT $out ($size bytes) sha256=$hash"
Write-Output "CERT SHA-256 matches release certificate: $sha"
