# Quick script to run jCardSim Server
$ErrorActionPreference = "Stop"

$SCRIPT_DIR = Split-Path -Parent $MyInvocation.MyCommand.Path
$JC_HOME = "C:\Users\Admin\Downloads\java_card_devkit_tools-bin-v26.0-b_705-04-MAY-2026"
$M2_REPO = "$env:USERPROFILE\.m2\repository"

Write-Host "Starting jCardSim Socket Server on port 9025..." -ForegroundColor Green

java -cp "$SCRIPT_DIR\target\test-classes;$SCRIPT_DIR\target\classes;$M2_REPO\com\licel\jcardsim\2.2.2\jcardsim-2.2.2.jar;$JC_HOME\lib\api_classic-3.2.0.jar" com.idencard.test.JCardSimServer
