# Build script for IntentKey Play Store Release (AAB + APK)
$ErrorActionPreference = "Stop"

# Auto-locate JAVA_HOME if not defined
if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $potentialJavaHomes = @(
        "C:\Program Files\Android\Android Studio\jbr",
        "C:\Program Files\Eclipse Adoptium\jdk-17*",
        "C:\Program Files\Java\jdk*"
    )
    foreach ($path in $potentialJavaHomes) {
        $resolved = Resolve-Path $path -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($resolved -and (Test-Path "$($resolved.Path)\bin\java.exe")) {
            $env:JAVA_HOME = $resolved.Path
            break
        }
    }
}

if (-not $env:JAVA_HOME) {
    Write-Error "JAVA_HOME could not be found. Please ensure Java or Android Studio is installed."
    exit 1
}

Write-Host "Using JAVA_HOME: $env:JAVA_HOME" -ForegroundColor Cyan

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $scriptDir

$keystorePath = Join-Path $scriptDir "intentkey-upload.jks"
# Passwords come from the environment or the git-ignored keystore.properties, never this file.
$props = @{}
$propsFile = Join-Path $scriptDir "keystore.properties"
if (Test-Path $propsFile) {
    Get-Content $propsFile | ForEach-Object { if ($_ -match '^\s*([^#=]+?)\s*=\s*(.*)$') { $props[$matches[1]] = $matches[2] } }
}
$keystorePass = if ($env:INTENTKEY_KEYSTORE_PASSWORD) { $env:INTENTKEY_KEYSTORE_PASSWORD } else { $props["storePassword"] }
$keyAlias = "upload"
$keyPass = if ($env:INTENTKEY_KEY_PASSWORD) { $env:INTENTKEY_KEY_PASSWORD } else { $props["keyPassword"] }
if (-not $keystorePass -or -not $keyPass) { Write-Error "Set INTENTKEY_KEYSTORE_PASSWORD and INTENTKEY_KEY_PASSWORD, or fill android/keystore.properties."; exit 1 }

Write-Host "Building signed Release App Bundle (.aab) and APK (.apk)..." -ForegroundColor Yellow

.\gradlew.bat :app:bundleRelease :app:assembleRelease `
    -PintentkeyKeystore="$keystorePath" `
    -PintentkeyKeystorePassword="$keystorePass" `
    -PintentkeyKeyAlias="$keyAlias" `
    -PintentkeyKeyPassword="$keyPass"

$aabSource = "app\build\outputs\bundle\release\app-release.aab"
$apkSource = "app\build\outputs\apk\release\app-release.apk"
$launchDir = Join-Path (Split-Path -Parent $scriptDir) "launch"

if (Test-Path $aabSource) {
    Copy-Item $aabSource (Join-Path $launchDir "IntentKey-1.2.2-release.aab") -Force
    Copy-Item $aabSource (Join-Path $launchDir "IntentKey-release.aab") -Force
    Write-Host "SUCCESS: Release AAB copied to launch/IntentKey-1.2.2-release.aab" -ForegroundColor Green
}

if (Test-Path $apkSource) {
    Copy-Item $apkSource (Join-Path $launchDir "IntentKey-1.2.2-release.apk") -Force
    Copy-Item $apkSource (Join-Path $launchDir "IntentKey-release.apk") -Force
    Write-Host "SUCCESS: Release APK copied to launch/IntentKey-1.2.2-release.apk" -ForegroundColor Green
}
