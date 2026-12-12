param([string]$ToolchainRoot='D:\CodexProjects\个人工作台\.toolchain')
$ErrorActionPreference='Stop'
$jdk=Join-Path $ToolchainRoot 'jdk\jdk-17.0.20.1+1\bin'
New-Item -ItemType Directory -Force outputs\core-tests | Out-Null
& "$jdk\javac.exe" -encoding UTF-8 -d outputs\core-tests app\src\main\java\cn\local\scrollguard\core\Core.java tests\CoreTest.java
if($LASTEXITCODE -ne 0){throw '测试编译失败'}
& "$jdk\java.exe" -cp outputs\core-tests CoreTest
if($LASTEXITCODE -ne 0){throw '核心安全测试失败'}
