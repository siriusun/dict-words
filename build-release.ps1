[CmdletBinding()]
param(
    [string]$KeystorePath = (Join-Path $PSScriptRoot 'release-key.p12'),
    [string]$KeyAlias = 'lexi'
)

$ErrorActionPreference = 'Stop'

function Read-SecretValue([string]$Prompt) {
    $secureValue = Read-Host $Prompt -AsSecureString
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureValue)
    try {
        [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
    }
    finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
    }
}

function Get-SecretValue([string]$Name, [string]$Prompt) {
    $value = [Environment]::GetEnvironmentVariable($Name, 'Process')
    if ([string]::IsNullOrEmpty($value)) {
        $value = Read-SecretValue $Prompt
    }
    if ($value.Length -lt 6) {
        throw '签名密码至少需要 6 个字符。'
    }
    $value
}

$environmentNames = @(
    'ANDROID_HOME',
    'LEXI_RELEASE_STORE_FILE',
    'LEXI_RELEASE_STORE_PASSWORD',
    'LEXI_RELEASE_KEY_ALIAS',
    'LEXI_RELEASE_KEY_PASSWORD'
)
$previousEnvironment = @{}
foreach ($name in $environmentNames) {
    $previousEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}

try {
    if ([string]::IsNullOrWhiteSpace($KeyAlias)) {
        throw 'KeyAlias 不能为空。'
    }

    if ([IO.Path]::IsPathRooted($KeystorePath)) {
        $fullKeystorePath = [IO.Path]::GetFullPath($KeystorePath)
    }
    else {
        $fullKeystorePath = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot $KeystorePath))
    }

    if (-not $env:ANDROID_HOME) {
        if ($env:ANDROID_SDK_ROOT) {
            $env:ANDROID_HOME = $env:ANDROID_SDK_ROOT
        }
        else {
            $defaultSdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
            if (Test-Path -LiteralPath $defaultSdk -PathType Container) {
                $env:ANDROID_HOME = $defaultSdk
            }
        }
    }
    if (-not $env:ANDROID_HOME -or -not (Test-Path -LiteralPath $env:ANDROID_HOME -PathType Container)) {
        throw '找不到 Android SDK。请设置 ANDROID_HOME 或 ANDROID_SDK_ROOT。'
    }

    $keytool = Get-Command keytool.exe -ErrorAction SilentlyContinue
    if (-not $keytool) {
        throw '找不到 keytool.exe。请安装 JDK 并将其 bin 目录加入 PATH。'
    }

    $storePassword = Get-SecretValue 'LEXI_RELEASE_STORE_PASSWORD' '输入 release 签名密码'
    $env:LEXI_RELEASE_STORE_PASSWORD = $storePassword
    if (Test-Path -LiteralPath $fullKeystorePath -PathType Leaf) {
        $keyPassword = Get-SecretValue 'LEXI_RELEASE_KEY_PASSWORD' '输入签名密钥密码'
    }
    else {
        $keyPassword = $storePassword
        $keystoreDirectory = Split-Path -Parent $fullKeystorePath
        if (-not (Test-Path -LiteralPath $keystoreDirectory -PathType Container)) {
            New-Item -ItemType Directory -Path $keystoreDirectory -Force | Out-Null
        }

        & $keytool.Source -genkeypair -v `
            -keystore $fullKeystorePath `
            -storetype PKCS12 `
            -alias $KeyAlias `
            -keyalg RSA `
            -keysize 3072 `
            -validity 10000 `
            -dname 'CN=Lexi Android Release' `
            '-storepass:env' 'LEXI_RELEASE_STORE_PASSWORD' `
            '-keypass:env' 'LEXI_RELEASE_STORE_PASSWORD'
        if ($LASTEXITCODE -ne 0) {
            throw '生成 release 签名密钥失败。'
        }
    }

    $env:LEXI_RELEASE_STORE_FILE = $fullKeystorePath
    $env:LEXI_RELEASE_KEY_ALIAS = $KeyAlias
    $env:LEXI_RELEASE_KEY_PASSWORD = $keyPassword

    & (Join-Path $PSScriptRoot 'gradlew.bat') :app:assembleRelease --no-daemon
    if ($LASTEXITCODE -ne 0) {
        throw 'Release 构建失败。'
    }

    Write-Host "Release APK: $(Join-Path $PSScriptRoot 'app\build\outputs\apk\release\app-release.apk')"
    Write-Host "签名密钥: $fullKeystorePath"
}
finally {
    foreach ($name in $environmentNames) {
        [Environment]::SetEnvironmentVariable($name, $previousEnvironment[$name], 'Process')
    }
    $storePassword = $null
    $keyPassword = $null
}
