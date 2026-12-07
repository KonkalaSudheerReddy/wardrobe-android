[CmdletBinding()]
param(
    [string]$SdkRoot = $env:ANDROID_HOME,
    [string]$SigningDirectory = (Join-Path $env:LOCALAPPDATA 'PersonalWardrobe\signing'),
    [switch]$InitializeSigning
)

$ErrorActionPreference = 'Stop'
function Invoke-Checked([string]$Tool, [string[]]$Arguments) {
    & $Tool @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Tool exited with code $LASTEXITCODE" }
}

$keyFile = Join-Path $SigningDirectory 'Wardrobe.p12'
$passwordFile = Join-Path $SigningDirectory 'Wardrobe.pass'
if ($InitializeSigning) {
    [IO.Directory]::CreateDirectory($SigningDirectory) | Out-Null
    if ((Test-Path -LiteralPath $keyFile) -or (Test-Path -LiteralPath $passwordFile)) {
        throw 'Signing files already exist. Reuse the original files to update the installed app.'
    }
    $bytes = New-Object byte[] 48
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    [IO.File]::WriteAllText($passwordFile, [Convert]::ToBase64String($bytes), [Text.Encoding]::ASCII)
    Invoke-Checked 'keytool' @('-genkeypair','-alias','wardrobe','-keyalg','RSA','-keysize','3072',
        '-validity','10000','-keystore',$keyFile,'-storetype','PKCS12','-storepass:file',$passwordFile,
        '-dname','CN=Personal Wardrobe')
    Write-Output "Private signing files saved in $SigningDirectory. Back up this folder privately."
    return
}

if (-not $SdkRoot) { throw 'Set ANDROID_HOME or pass -SdkRoot with the SDK platform and Build Tools 35.0.0 installed.' }
if (-not (Test-Path -LiteralPath $keyFile) -or -not (Test-Path -LiteralPath $passwordFile)) {
    throw 'Restore the original signing files or use -InitializeSigning for a new installation.'
}
$platform = Join-Path $SdkRoot 'platforms\android-35\android.jar'
$tools = Join-Path $SdkRoot 'build-tools\35.0.0'
$source = Join-Path $PSScriptRoot 'app\src\main'
$config = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'app\build.gradle'))
$package = [regex]::Match($config, "applicationId\s+'([^']+)'").Groups[1].Value
$version = [regex]::Match($config, "versionName\s+'([^']+)'").Groups[1].Value
$code = [regex]::Match($config, 'versionCode\s+(\d+)').Groups[1].Value
$min = [regex]::Match($config, 'minSdk\s+(\d+)').Groups[1].Value
$target = [regex]::Match($config, 'targetSdk\s+(\d+)').Groups[1].Value
if (-not ($package -and $version -and $code -and $min -and $target)) { throw 'Check Android app build configuration.' }

# Isolating each build prevents classes removed in a later revision from entering the APK.
$buildRoot = [IO.Directory]::CreateDirectory((Join-Path $PSScriptRoot 'app\build\manual')).FullName
$work = Join-Path $buildRoot ([Guid]::NewGuid().ToString('N'))
$gen = [IO.Directory]::CreateDirectory((Join-Path $work 'gen')).FullName
$classes = [IO.Directory]::CreateDirectory((Join-Path $work 'classes')).FullName
$dex = [IO.Directory]::CreateDirectory((Join-Path $work 'dex')).FullName
$manifest = Join-Path $work 'AndroidManifest.xml'
[xml]$xml = [IO.File]::ReadAllText((Join-Path $source 'AndroidManifest.xml'))
$xml.DocumentElement.SetAttribute('package', $package)
$xml.Save($manifest)
$resources = Join-Path $work 'resources.zip'
$unsigned = Join-Path $work 'app-unsigned.apk'
$aligned = Join-Path $work 'app-aligned.apk'
$signed = Join-Path $work 'app-signed.apk'
$aapt = Join-Path $tools 'aapt2.exe'
Invoke-Checked $aapt @('compile','--dir',(Join-Path $source 'res'),'-o',$resources)
$linkArguments = @('link','-I',$platform,'--manifest',$manifest,'-o',$unsigned,'--java',$gen,
    '--min-sdk-version',$min,'--target-sdk-version',$target,'--version-code',$code,'--version-name',$version)
$assets = Join-Path $source 'assets'
if (Test-Path -LiteralPath $assets -PathType Container) { $linkArguments += @('-A',$assets) }
Invoke-Checked $aapt ($linkArguments + $resources)
[string[]]$sources = (Get-ChildItem -Recurse -Path @((Join-Path $source 'java'),$gen) -Filter '*.java').FullName
Invoke-Checked 'javac' (@('-encoding','UTF-8','--release','17','-classpath',$platform,'-d',$classes) + $sources)
$javaJar = Join-Path $work 'compiled.jar'
Invoke-Checked 'jar' @('--create','--file',$javaJar,'-C',$classes,'.')
Invoke-Checked 'java' @('-cp',(Join-Path $tools 'lib\d8.jar'),'com.android.tools.r8.D8','--release',
    '--min-api',$min,'--lib',$platform,'--output',$dex,$javaJar)
foreach ($dexFile in (Get-ChildItem -LiteralPath $dex -Filter '*.dex')) {
    Invoke-Checked 'jar' @('--update','--file',$unsigned,'-C',$dex,$dexFile.Name)
}
$align = Join-Path $tools 'zipalign.exe'
Invoke-Checked $align @('-p','4',$unsigned,$aligned)
$signer = Join-Path $tools 'lib\apksigner.jar'
Invoke-Checked 'java' @('-jar',$signer,'sign','--ks',$keyFile,'--ks-key-alias','wardrobe',
    '--ks-pass',("file:" + $passwordFile),'--v4-signing-enabled','false','--out',$signed,$aligned)
Invoke-Checked 'java' @('-jar',$signer,'verify','--verbose','--print-certs',$signed)
Invoke-Checked $align @('-c','-p','4',$signed)
$destination = Join-Path $PSScriptRoot 'Wardrobe.apk'
[IO.File]::Copy($signed,$destination,$true)
Write-Output "Verified and saved $destination"