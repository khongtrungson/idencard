# ==============================================================================
# SmartCard Applet Build Script for Windows (PowerShell)
# ==============================================================================

param(
    [string]$Action = "build"
)

$ErrorActionPreference = "Stop"

$SCRIPT_DIR = Split-Path -Parent $MyInvocation.MyCommand.Path
$JC_HOME_TOOLS = "C:\Users\Admin\Downloads\java_card_devkit_tools-bin-v26.0-b_705-04-MAY-2026"

function Write-ColorOutput($ForegroundColor) {
    $fc = $host.UI.RawUI.ForegroundColor
    $host.UI.RawUI.ForegroundColor = $ForegroundColor
    if ($args) {
        Write-Output $args
    }
    $host.UI.RawUI.ForegroundColor = $fc
}

function Clean {
    Write-ColorOutput Yellow "==> Dọn dẹp thư mục bin, deliverables..."
    if (Test-Path "$SCRIPT_DIR\bin") { Remove-Item -Recurse -Force "$SCRIPT_DIR\bin" }
    if (Test-Path "$SCRIPT_DIR\deliverables") { Remove-Item -Recurse -Force "$SCRIPT_DIR\deliverables" }
    Write-ColorOutput Green "==> Đã dọn dẹp xong."
}

function Build-Applet {
    Write-ColorOutput Blue "==> [1/2] Biên dịch JavaCard Applet (javac)..."
    
    # Tạo thư mục bin
    New-Item -ItemType Directory -Force -Path "$SCRIPT_DIR\bin" | Out-Null
    
    # Tìm tất cả file .java
    $javaFiles = Get-ChildItem -Path "$SCRIPT_DIR\src" -Filter "*.java" -Recurse | ForEach-Object { $_.FullName }
    
    # Biên dịch
    $classpath = ".;$JC_HOME_TOOLS\lib\api_classic-3.2.0.jar;$JC_HOME_TOOLS\lib\tools.jar;$JC_HOME_TOOLS\lib\api_classic_annotations-3.2.0.jar"
    
    & javac -d "$SCRIPT_DIR\bin" -g -source 1.8 -target 1.8 -proc:none `
        -classpath $classpath `
        $javaFiles
    
    if ($LASTEXITCODE -ne 0) {
        Write-ColorOutput Red "==> Lỗi biên dịch!"
        exit 1
    }
    
    Write-ColorOutput Blue "==> [2/2] Chuyển đổi thành file .cap (converter)..."
    
    # Chạy converter
    Push-Location "$SCRIPT_DIR\src"
    try {
        $converterCmd = "$JC_HOME_TOOLS\bin\converter.bat"
        $configFile = "$SCRIPT_DIR\configurations\IdenCardApplet.conf"
        
        & cmd /c $converterCmd -config $configFile
        
        if ($LASTEXITCODE -ne 0) {
            Write-ColorOutput Red "==> Lỗi chuyển đổi!"
            exit 1
        }
    }
    finally {
        Pop-Location
    }
    
    Write-ColorOutput Green "==> Build thành công! File .cap đã được tạo tại:"
    Get-ChildItem "$SCRIPT_DIR\deliverables" -Filter "*.cap" -Recurse | ForEach-Object {
        Write-ColorOutput Green "    $($_.FullName)"
    }
}

# Main
switch ($Action.ToLower()) {
    "clean" {
        Clean
    }
    "build" {
        Build-Applet
    }
    "rebuild" {
        Clean
        Build-Applet
    }
    default {
        Write-Host "Cách dùng: .\build.ps1 [build|clean|rebuild]"
        Write-Host "  build   - Build applet thành file .cap"
        Write-Host "  clean   - Dọn dẹp thư mục build"
        Write-Host "  rebuild - Clean + Build"
        exit 1
    }
}
