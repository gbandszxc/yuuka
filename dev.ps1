[CmdletBinding(PositionalBinding = $false)]
param(
    [Parameter(Position = 0)]
    [ValidateSet('help', '--help', 'devices', 'start', 'logs', 'build', 'lint', 'test')]
    [string]$Command = 'help',

    [Parameter(Position = 1)]
    [string]$Subcommand,

    [Alias('h')]
    [switch]$Help,

    [string]$Serial,
    [switch]$MuMu,
    [switch]$Follow,

    [ValidatePattern('^[0-9]+\.[0-9]+\.[0-9]+$')]
    [string]$VersionName,

    [ValidateRange(1, 2100000000)]
    [int]$VersionCode
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

if ($Command -eq 'build' -and ($Help -or -not $Subcommand -or $Subcommand -eq '--help')) {
    Write-Output @'
Yuuka APK 打包

用法：.\dev.ps1 build <debug|release> [选项]

  debug    构建 arm64-v8a 与 universal Debug APK
  release  使用 key.properties 构建签名的 arm64-v8a 与 universal Release APK

  -VersionName x.y.z  覆盖 Gradle 的 appVersionName
  -VersionCode <整数> 覆盖 Gradle 的 appVersionCode

APK 输出在 app/build/outputs/apk/ 对应的 debug 或 release 目录。
'@
    return
}

if ($Help -or $Command -in 'help', '--help') {
    Write-Output @'
Yuuka 开发脚本

用法：.\dev.ps1 <命令> [选项]

  devices        列出已连接的 ADB 设备和模拟器
  start          构建 Debug APK，按设备 ABI 覆盖安装并启动应用
  logs           查看当前 Debug 应用进程的最近 100 条日志
  build <子命令> 构建 Debug 或 Release APK，运行 build -h 查看帮助
  lint           运行动效与导航规范静态检查
  test           运行动效规范静态检查与 Debug JVM 单元测试

  -Serial <序列号>   指定目标 ADB 设备序列号
  -MuMu              自动连接并使用 MuMu 模拟器（127.0.0.1:16448）
  -Follow            用于 logs；持续输出
  -VersionName x.y.z 覆盖 Gradle 的 appVersionName
  -VersionCode <整数> 覆盖 Gradle 的 appVersionCode
'@
    return
}

if ($Command -ne 'build' -and $PSBoundParameters.ContainsKey('Subcommand')) {
    throw "命令 '$Command' 不接受子命令。"
}
if (($Serial -or $MuMu) -and $Command -notin 'start', 'logs') {
    throw '-Serial 和 -MuMu 仅用于 start 和 logs。'
}

function Invoke-Native {
    param([string]$Executable)

    & $Executable @args
    if ($LASTEXITCODE -ne 0) {
        $name = [IO.Path]::GetFileName($Executable)
        throw "$name 执行失败（退出码 $LASTEXITCODE）。"
    }
}

function Invoke-Gradle {
    $options = @('--console=plain')
    if ($VersionName) { $options += "-PappVersionName=$VersionName" }
    if ($VersionCode) { $options += "-PappVersionCode=$VersionCode" }

    Push-Location -LiteralPath $PSScriptRoot
    try {
        Invoke-Native (Join-Path $PSScriptRoot 'gradlew.bat') @args @options
    } finally {
        Pop-Location
    }
}

$apkDirectory = Join-Path $PSScriptRoot 'app/build/outputs/apk'
$debugDirectory = Join-Path $apkDirectory 'debug'
$namespace = 'com.github.gbandszxc.yuuka'
$debugPackage = "$namespace.debug"

if ($Command -in 'devices', 'start', 'logs') {
    $adbCmd = Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue
    if ($adbCmd) {
        $adb = $adbCmd.Source
    } elseif ($env:ANDROID_HOME -and (Test-Path "$env:ANDROID_HOME\platform-tools\adb.exe")) {
        $adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
    } else {
        throw '找不到 adb.exe，请配置 ANDROID_HOME 或将 platform-tools 加入 PATH。'
    }
}

if ($Command -in 'start', 'logs') {
    if ($MuMu -and -not $Serial) {
        $Serial = '127.0.0.1:16448'
        & $adb connect $Serial | Out-Null
    }
    $selector = if ($Serial) { @('-s', $Serial) } else { @() }
    $targetSerial = (Invoke-Native $adb @selector get-serialno).Trim()
    $deviceArgs = @('-s', $targetSerial)
}

function Install-DebugApplication {
    $abi = (Invoke-Native $adb @deviceArgs shell getprop ro.product.cpu.abi).Trim()
    $metadata = Get-Content -LiteralPath (Join-Path $debugDirectory 'output-metadata.json') -Raw -Encoding UTF8 |
        ConvertFrom-Json
    $apk = $metadata.elements | Where-Object { $_.filters.value -contains $abi } | Select-Object -First 1
    if (-not $apk) {
        $apk = $metadata.elements | Where-Object type -eq 'UNIVERSAL' | Select-Object -First 1
    }
    if (-not $apk) { throw "找不到适用于 $abi 的 Debug APK。" }

    Invoke-Native $adb @deviceArgs install -r (Join-Path $debugDirectory $apk.outputFile)
}

function Start-DebugApplication {
    Invoke-Native $adb @deviceArgs shell am start -W -n "$debugPackage/$namespace.MainActivity"
}

switch ($Command) {
    'devices' {
        Invoke-Native $adb devices -l
    }
    'start' {
        Invoke-Gradle ':app:assembleDebug'
        Install-DebugApplication
        Start-DebugApplication
    }
    'logs' {
        $processIds = & $adb @deviceArgs shell pidof $debugPackage
        if ($LASTEXITCODE -ne 0 -or -not $processIds) {
            throw '未能获取 Debug 应用进程 ID，请先启动应用。'
        }
        $appProcessId = ($processIds -split '\s+')[0]
        $tail = if ($Follow) { '-T' } else { '-t' }
        Invoke-Native $adb @deviceArgs logcat "--pid=$appProcessId" $tail 100
    }
    'build' {
        switch ($Subcommand) {
            'debug' {
                Invoke-Gradle ':app:assembleDebug'
                Write-Host "Debug APK 输出目录：$debugDirectory"
            }
            'release' {
                if (-not (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'key.properties') -PathType Leaf)) {
                    throw '缺少 key.properties，请先配置 Release 签名。'
                }
                Invoke-Gradle ':app:validateSigningRelease' ':app:assembleRelease'
                Write-Host "Release APK 输出目录：$(Join-Path $apkDirectory 'release')"
            }
            default {
                throw "未知打包子命令 '$Subcommand'。"
            }
        }
    }
    'lint' {
        Invoke-Gradle ':app:lintMotionDesign'
    }
    'test' {
        Invoke-Gradle ':app:testDebugUnitTest'
    }
}
