param(
    [ValidateSet('Menu','Apply','Restore','Verify','ValidatePayload')][string]$Action = 'Menu',
    [string]$Hint = '',
    [ValidateSet('vi','en','zhcn')][string]$Language = 'zhcn'
)
$ErrorActionPreference = 'Stop'
$script:HintExplicit = $PSBoundParameters.ContainsKey('Hint')
try { [Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false) } catch {}

$commonPath = Join-Path $PSScriptRoot 'Localization-Common.ps1'
if (-not [IO.File]::Exists($commonPath)) {
    $p1 = Split-Path $PSScriptRoot -Parent
    $p2 = if ($p1) { Split-Path $p1 -Parent } else { $null }
    if ($p2) {
        $fallbackCommon = Join-Path $p2 'tools\Localization-Common.ps1'
        if ([IO.File]::Exists($fallbackCommon)) { $commonPath = $fallbackCommon }
    }
}
. $commonPath

$PackRoot = Split-Path $PSScriptRoot -Parent
$planFile = if ($Language -eq 'zhcn') { 'tw-deployment.json' } else { "tw-deployment-$Language.json" }
$planCheck = Get-Content -LiteralPath (Join-Path $PSScriptRoot $planFile) -Raw -Encoding UTF8 | ConvertFrom-Json
if ($planCheck.PSObject.Properties.Name -contains 'status' -and $planCheck.status -eq 'placeholder-no-payload') {
    throw "Payload $Language chưa được build cho 台服 ($Action). Chỉ JP đã hỗ trợ $Language."
}

$backupName = if ($Language -eq 'zhcn') { '.zhcn-crc-readonly-3221745-backup' } else { ".$Language-crc-readonly-3221745-backup" }
$payloadSubdir = if ($Language -eq 'zhcn') { 'payload/tw_game' } else { "payload-$Language/tw_game" }

$config = @{
    Region                 = 'tw'
    RegionLabel            = '台服'
    DeploymentFile         = $planFile
    FallbackDeploymentFile = if ($Language -eq 'zhcn') { 'crc-deployment.json' } else { '' }
    ExeName                = 'AzurPromilia.exe'
    DataDirName            = 'AzurPromilia_Data'
    DataDirNames           = @('AzurPromilia_Data', 'AzurPromiliaTW_Data')
    GameProcName           = 'AzurPromilia'
    BackupDirName          = $backupName
    PayloadSubdir          = $payloadSubdir
    SearchRelatives        = @('AzurPromilia_TC\AzurPromilia_TC_game', 'Games\AzurPromilia_TC\AzurPromilia_TC_game', 'Game\AzurPromilia_TC\AzurPromilia_TC_game', 'AzurPromilia_TC_game')
    HintRelatives          = @('AzurPromilia_TC_game', 'AzurPromilia_TC\AzurPromilia_TC_game')
    MenuTitle              = "台服本地化 ($Language)（清单只读、等长、原 CRC）"
    NotFoundMsg            = '没有找到台服游戏。请把游戏文件夹拖到 BAT 上，或使用 -Hint 指定安装目录。'
}

try {
    $code = Invoke-GameCRCZH -Config $config -Action $Action -Hint $Hint -HintExplicit $script:HintExplicit -ToolsDir $PSScriptRoot -PackRoot $PackRoot
    exit $code
} catch {
    Write-Host $_.Exception.Message -ForegroundColor Red
    exit 1
}
