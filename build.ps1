param([switch]$Offline,[string]$ToolchainRoot='D:\CodexProjects\个人工作台\.toolchain')
$ErrorActionPreference='Stop'
$project=$PSScriptRoot
$shared=$ToolchainRoot
$env:JAVA_HOME=Join-Path $shared 'jdk\jdk-17.0.20.1+1'
$env:ANDROID_HOME=Join-Path $shared 'sdk'
$env:ANDROID_USER_HOME=Join-Path $project '.toolchain\android-user'
$env:GRADLE_USER_HOME=Join-Path $project '.toolchain\gradle-home'
$env:PATH="$(Join-Path $env:JAVA_HOME 'bin');$env:PATH"
New-Item -ItemType Directory -Force $env:ANDROID_USER_HOME | Out-Null
New-Item -ItemType Directory -Force (Join-Path $project 'outputs') | Out-Null
$debugKey=Join-Path $project '.toolchain\keys\debug.keystore'
if(-not(Test-Path -LiteralPath $debugKey)){
    New-Item -ItemType Directory -Force (Split-Path -Parent $debugKey) | Out-Null
    & (Join-Path $env:JAVA_HOME 'bin\keytool.exe') -genkeypair -keystore $debugKey -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Android Debug,O=Android,C=US'
    if($LASTEXITCODE -ne 0){throw '无法创建项目调试签名'}
}
$gradle=Join-Path $shared 'gradle\gradle-8.13\bin\gradle.bat'
$argsList=@('--no-daemon','--console=plain',':app:assembleDebug',':fixture:assembleDebug',':app:lintDebug')
if($Offline){$argsList+= '--offline'}
& $gradle -p $project @argsList
if($LASTEXITCODE -ne 0){throw "构建失败 $LASTEXITCODE"}
$apkDir=Join-Path $project 'app\build\outputs\apk\debug'
$metadata=Get-Content -Raw -LiteralPath (Join-Path $apkDir 'output-metadata.json') | ConvertFrom-Json
$apk=$metadata.elements[0]
Copy-Item -LiteralPath (Join-Path $apkDir $apk.outputFile) -Destination (Join-Path $project "outputs\止滑-$($apk.versionName)-debug.apk") -Force
