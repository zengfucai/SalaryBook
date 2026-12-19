param(
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

function Get-VersionInfo {
    $gradleText = Get-Content (Join-Path $root "app\build.gradle.kts") -Raw -Encoding UTF8
    $infoText = Get-Content (Join-Path $root "app\src\main\java\com\salarybook\data\AppInfo.kt") -Raw -Encoding UTF8

    $gradleCode = [int]([regex]::Match($gradleText, "versionCode\s*=\s*(\d+)").Groups[1].Value)
    $gradleName = [regex]::Match($gradleText, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
    $infoCode = [int]([regex]::Match($infoText, "VERSION_CODE\s*=\s*(\d+)").Groups[1].Value)
    $infoName = [regex]::Match($infoText, 'VERSION_NAME\s*=\s*"([^"]+)"').Groups[1].Value

    if ($gradleCode -ne $infoCode -or $gradleName -ne $infoName) {
        throw "Version mismatch: build.gradle.kts=$gradleCode/$gradleName, AppInfo.kt=$infoCode/$infoName"
    }

    $block = [regex]::Match($infoText, "CHANGELOG:\s*List<String>\s*=\s*listOf\((.*?)\)", [Text.RegularExpressions.RegexOptions]::Singleline).Groups[1].Value
    $changelog = @()
    foreach ($m in [regex]::Matches($block, '"([^"]+)"')) {
        $changelog += $m.Groups[1].Value
    }
    if ($changelog.Count -eq 0) {
        throw "CHANGELOG is empty in AppInfo.kt"
    }

    return [pscustomobject]@{
        VersionCode = $gradleCode
        VersionName = $gradleName
        Changelog = $changelog
    }
}

function Get-GitHubToken {
    $tmp = [IO.Path]::GetTempFileName()
try {
        [IO.File]::WriteAllText($tmp, "protocol=https`nhost=github.com`n`n", (New-Object Text.UTF8Encoding($false)))
        $lines = & cmd.exe /c "git credential fill < `"$tmp`"" 2>$null
    } finally {
        Remove-Item $tmp -Force -ErrorAction SilentlyContinue
    }
    $token = ($lines | Where-Object { $_ -like "password=*" } | Select-Object -First 1) -replace "^password=", ""
    if ([string]::IsNullOrWhiteSpace($token)) {
        throw "No stored GitHub credential found. Please login with git credential manager first."
    }
    return $token
}

function Invoke-GitHubApi {
    param(
        [string]$Method,
        [string]$Url,
        $Body,
        [string]$ContentType = "application/json; charset=utf-8"
    )
    $headers = @{
        Authorization          = "Bearer $script:githubToken"
        Accept                 = "application/vnd.github+json"
        "X-GitHub-Api-Version" = "2022-11-28"
        "User-Agent"           = "SalaryBook-release"
    }
    if ($null -ne $Body) {
        $json = ($Body | ConvertTo-Json -Depth 10)
        $bytes = [Text.Encoding]::UTF8.GetBytes($json)
        return Invoke-RestMethod -Method $Method -Uri $Url -Headers $headers -ContentType $ContentType -Body $bytes -TimeoutSec 120
    }
    return Invoke-RestMethod -Method $Method -Uri $Url -Headers $headers -TimeoutSec 120
}

function Push-ManifestCommit {
    $gitProxy = "socks5h://127.0.0.1:10808"
    $portOpen = $false
    try {
        $client = New-Object Net.Sockets.TcpClient
        $iar = $client.BeginConnect("127.0.0.1", 10808, $null, $null)
        $portOpen = $iar.AsyncWaitHandle.WaitOne(300) -and $client.Connected
        $client.Close()
    } catch {
        $portOpen = $false
    }

    if ($portOpen) {
        git -c http.proxy=$gitProxy -c http.version=HTTP/1.1 -c http.postBuffer=52428800 push origin main
    } else {
        git -c http.version=HTTP/1.1 -c http.postBuffer=52428800 push origin main
    }
    if ($LASTEXITCODE -ne 0) {
        throw "git push failed"
    }
}

$version = Get-VersionInfo
$tag = "v$($version.VersionName)"
$assetName = "SalaryBook-$tag.apk"

Write-Host "Preparing release $tag (versionCode $($version.VersionCode))"

if (-not $SkipBuild) {
    & .\gradlew.bat testDebugUnitTest assembleRelease --console=plain
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle build failed"
    }
}

$apkPath = Join-Path $root "app\build\outputs\apk\release\app-release.apk"
if (-not (Test-Path $apkPath)) {
    throw "APK not found: $apkPath"
}
$sha256 = (Get-FileHash $apkPath -Algorithm SHA256).Hash.ToLower()
Write-Host "APK SHA-256: $sha256"

$script:githubToken = Get-GitHubToken
$apiBase = "https://api.github.com/repos/zengfucai/SalaryBook"
$bodyText = ($version.Changelog | ForEach-Object { "- $_" }) -join "`n"

$release = $null
try {
    $release = Invoke-GitHubApi -Method "Get" -Url "$apiBase/releases/tags/$tag"
    Write-Host "Release $tag already exists, updating it."
    $release = Invoke-GitHubApi -Method "Patch" -Url "$apiBase/releases/$($release.id)" -Body @{
        name = "SalaryBook $tag"
        body = $bodyText
        draft = $false
        prerelease = $false
    }
} catch {
    $status = $null
    if ($_.Exception.Response) { $status = [int]$_.Exception.Response.StatusCode }
    if ($status -ne 404) { throw }
    Write-Host "Creating GitHub release $tag"
    $release = Invoke-GitHubApi -Method "Post" -Url "$apiBase/releases" -Body @{
        tag_name = $tag
        target_commitish = "main"
        name = "SalaryBook $tag"
        body = $bodyText
        draft = $false
        prerelease = $false
    }
}

try {
    $assets = Invoke-GitHubApi -Method "Get" -Url "$apiBase/releases/$($release.id)/assets"
    foreach ($asset in $assets) {
        if ($asset.name -eq $assetName) {
            Write-Host "Removing old asset $assetName"
            Invoke-GitHubApi -Method "Delete" -Url "$apiBase/releases/assets/$($asset.id)" | Out-Null
        }
    }
} catch {
    Write-Host "Asset list check failed, continuing: $($_.Exception.Message)"
}

Write-Host "Uploading $assetName"
$uploadHeaders = @{
    Authorization          = "Bearer $script:githubToken"
    Accept                 = "application/vnd.github+json"
    "X-GitHub-Api-Version" = "2022-11-28"
    "User-Agent"           = "SalaryBook-release"
}
$uploaded = Invoke-RestMethod -Method "Post" -Uri "https://uploads.github.com/repos/zengfucai/SalaryBook/releases/$($release.id)/assets?name=$assetName" -Headers $uploadHeaders -ContentType "application/vnd.android.package-archive" -InFile $apkPath -TimeoutSec 300

$apkUrl = "https://github.com/zengfucai/SalaryBook/releases/download/$tag/$assetName"
$manifest = [ordered]@{
    versionCode            = $version.VersionCode
    versionName            = $version.VersionName
    forceUpdate            = $false
    minSupportedVersionCode = 0
    changelog              = $version.Changelog
    apkUrl                 = $apkUrl
    sha256                 = $sha256
}
$manifestJson = ($manifest | ConvertTo-Json -Depth 6) + "`n"
[IO.File]::WriteAllText((Join-Path $root "docs\version.json"), $manifestJson, (New-Object Text.UTF8Encoding($false)))

$statusAfter = git status --porcelain -- docs/version.json
if ($statusAfter) {
    git add docs/version.json
    git commit -m "chore: publish $tag manifest"
}
Push-ManifestCommit

Write-Host "Release complete: $apkUrl"
Write-Host "Asset uploaded: $($uploaded.browser_download_url)"