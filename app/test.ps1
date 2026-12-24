$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
Set-Location $PSScriptRoot
$j='C:/Program Files/Java/jdk-25.0.5.1/bin'
New-Item -ItemType Directory -Force checks | Out-Null
& "$j/javac.exe" --release 8 -Xlint:-options -encoding UTF-8 -d checks Rules.java Check.java
& "$j/java.exe" -cp checks local.c2.perch.Check
