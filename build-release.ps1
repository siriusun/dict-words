[CmdletBinding()]
param(
    [string]$KeystorePath = (Join-Path $PSScriptRoot 'release-key.p12'),
    [string]$KeyAlias = 'lexi',
    [switch]$RefreshSigningCredentials,
    [ValidateNotNullOrWhiteSpace()]
    [string]$VersionName,
    [ValidateRange(1, [int]::MaxValue)]
    [int]$VersionCode
)

$ErrorActionPreference = 'Stop'
if (-not [OperatingSystem]::IsWindows()) { throw '正式版打包脚本需要 Windows。' }

function Get-SigningSecret([string]$Name, [string]$Prompt, [securestring]$Cached) {
    $value = [Environment]::GetEnvironmentVariable($Name, 'Process')
    $secret = if ($value) { ConvertTo-SecureString -String $value -AsPlainText -Force }
        elseif ($Cached) { $Cached }
        else { Read-Host $Prompt -AsSecureString }
    if ($secret.Length -lt 6) { throw '签名密码至少需要 6 个字符。' }
    $secret
}

$environmentNames = @(
    'ANDROID_HOME',
    'LEXI_RELEASE_STORE_FILE',
    'LEXI_RELEASE_STORE_PASSWORD',
    'LEXI_RELEASE_KEY_ALIAS',
    'LEXI_RELEASE_KEY_PASSWORD',
    'LEXI_RELEASE_VERSION_NAME',
    'LEXI_RELEASE_VERSION_CODE'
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

    $keystoreExists = Test-Path -LiteralPath $fullKeystorePath -PathType Leaf
    $cacheDirectory = Join-Path $env:LOCALAPPDATA 'Lexi/release-signing'
    $identity = $fullKeystorePath.ToUpperInvariant() + '|' + $KeyAlias
    $cacheId = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($identity)))
    $cachePath = Join-Path $cacheDirectory "$cacheId.clixml"
    $useCache = -not ($previousEnvironment['LEXI_RELEASE_STORE_PASSWORD'] -or $previousEnvironment['LEXI_RELEASE_KEY_PASSWORD'])
    $cached = $null
    if ($useCache -and $keystoreExists -and -not $RefreshSigningCredentials -and (Test-Path -LiteralPath $cachePath -PathType Leaf)) {
        try {
            $cached = Import-Clixml -LiteralPath $cachePath
        }
        catch {
            Write-Warning '无法读取已保存的签名凭据，请重新输入。'
        }
    }

    $storePassword = Get-SigningSecret 'LEXI_RELEASE_STORE_PASSWORD' '输入 release 签名密码' $cached.Store
    $env:LEXI_RELEASE_STORE_PASSWORD = ConvertFrom-SecureString -SecureString $storePassword -AsPlainText
    if ($keystoreExists) {
        $keyPassword = Get-SigningSecret 'LEXI_RELEASE_KEY_PASSWORD' '输入签名密钥密码' $cached.Key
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
    $env:LEXI_RELEASE_KEY_PASSWORD = ConvertFrom-SecureString -SecureString $keyPassword -AsPlainText
    $env:LEXI_RELEASE_VERSION_NAME = if ($PSBoundParameters.ContainsKey('VersionName')) { $VersionName } else { $null }
    $env:LEXI_RELEASE_VERSION_CODE = if ($PSBoundParameters.ContainsKey('VersionCode')) { $VersionCode.ToString() } else { $null }

    & (Join-Path $PSScriptRoot 'gradlew.bat') -p $PSScriptRoot :app:assembleRelease --no-daemon
    if ($LASTEXITCODE -ne 0) {
        if ($cached) { Write-Warning '如果签名密码已更改，请加 -RefreshSigningCredentials 重新输入。' }
        throw 'Release 构建失败。'
    }

    if ($useCache -and -not $cached) {
        $temporaryCache = Join-Path $cacheDirectory "$([guid]::NewGuid()).tmp"
        try {
            [IO.Directory]::CreateDirectory($cacheDirectory) | Out-Null
            @{ Store = $storePassword; Key = $keyPassword } | Export-Clixml -LiteralPath $temporaryCache
            [IO.File]::Move($temporaryCache, $cachePath, $true)
        }
        catch {
            Write-Warning 'APK 已构建，但无法保存签名凭据，下次打包需要重新输入。'
        }
        finally {
            Remove-Item -LiteralPath $temporaryCache -Force -ErrorAction SilentlyContinue
        }
    }

    Write-Host "Release APK: $(Join-Path $PSScriptRoot 'app\build\outputs\apk\release\app-release.apk')"
    Write-Host "签名密钥: $fullKeystorePath"
}
finally {
    foreach ($name in $environmentNames) {
        [Environment]::SetEnvironmentVariable($name, ($previousEnvironment[$name] ?? [NullString]::Value), 'Process')
    }
    $storePassword = $null
    $keyPassword = $null
}
