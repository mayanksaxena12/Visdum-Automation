param (
    [Parameter(Mandatory = $false, Position = 0)]
    [string]$Module = "all",

    [Parameter(Mandatory = $false, Position = 1)]
    [string]$Arg1 = "",

    [Parameter(Mandatory = $false, Position = 2)]
    [string]$Arg2 = "",

    [Parameter(Mandatory = $false)]
    [switch]$Headless,

    [Parameter(Mandatory = $false)]
    [switch]$Force,

    # Also run the rows that create/edit/deactivate data (-Drun.destructive.tests=true). They only
    # touch throw-away "Auto ..." records, which are deleted afterwards.
    [Parameter(Mandatory = $false)]
    [switch]$Destructive,

    [Parameter(Mandatory = $false)]
    [string]$File = "src/test/resources/manual-testcases.xlsx"
)

$isHeadless = $Headless.IsPresent -or ($Arg1 -match "(?i)^-?-?headless$") -or ($Arg2 -match "(?i)^-?-?headless$")
$isForce = $Force.IsPresent -or ($Arg1 -match "(?i)^-?-?force$") -or ($Arg2 -match "(?i)^-?-?force$")
$isDestructive = $Destructive.IsPresent -or ($Arg1 -match "(?i)^-?-?destructive$") -or ($Arg2 -match "(?i)^-?-?destructive$")

if ($isDestructive) {
    Write-Host " Data-changing rows are ON (-Drun.destructive.tests=true): they create, edit and deactivate" -ForegroundColor Yellow
    Write-Host " throw-away 'Auto ...' records in UAT and delete them afterwards." -ForegroundColor Yellow
} else {
    Write-Host " Data-changing rows will be skipped. Add -Destructive to run them too." -ForegroundColor Gray
}

$sheetMap = @{
    "login"          = "Login"
    "employees"      = "Users"
    "users"          = "Users"
    "user"           = "Users"
    "teams"          = "Team"
    "team"           = "Team"
    "departments"    = "Departments"
    "department"     = "Departments"
    "resources"      = "Resources"
    "resource"       = "Resources"
    "refreshcolumns" = "Refresh Columns"
    "rawdata"        = "Refresh Columns"
    "datastreams"    = "Data Streams"
    "datastream"     = "Data Streams"
    "data"           = "Data Streams"
    "plans"          = "Plans"
    "plan"           = "Plans"
    "createplan"     = "Plans"
    "ratetable"      = "Rate Table"
    "ratetables"     = "Rate Table"
    "rate"           = "Rate Table"
    "assignplans"    = "Assign Plans"
    "assignplan"     = "Assign Plans"
    "esign"          = "E-Sign"
}

$moduleKey = $Module.ToLower()

if ($moduleKey -eq "org" -or $moduleKey -eq "organization" -or $moduleKey -eq "organizations") {
    Write-Host "======================================================================" -ForegroundColor Cyan
    Write-Host " Running Organization Management & Creation Suite" -ForegroundColor Green
    Write-Host " Suite: testng-organization.xml | Class: tests.organization.CreateOrganizationTest" -ForegroundColor Cyan
    Write-Host "======================================================================" -ForegroundColor Cyan

    $mvnArgs = @("test", "-DsuiteXmlFile=testng-organization.xml")
    if ($Force) { $mvnArgs += "-Dexcel.force=true" }
    if ($Headless) { $mvnArgs += "-Dheadless=true" }
    if ($isDestructive) { $mvnArgs += "-Drun.destructive.tests=true" }

    & mvn @mvnArgs
    exit $LASTEXITCODE
}

if ($moduleKey -eq "fep" -or $moduleKey -eq "force-end" -or $moduleKey -eq "forceend") {
    Write-Host "======================================================================" -ForegroundColor Cyan
    Write-Host " Running Force End Plan 120 Test Cases Suite (V20-1717)" -ForegroundColor Green
    Write-Host " Suite: testng-force-end.xml | File: src/test/resources/Force_End_Plan_120_Test_Cases.xlsx" -ForegroundColor Cyan
    Write-Host " Total Test Cases: 120 across all 15 specification categories" -ForegroundColor Yellow
    Write-Host "======================================================================" -ForegroundColor Cyan

    $mvnArgs = @("test", "-DsuiteXmlFile=testng-force-end.xml")
    if ($isHeadless) { $mvnArgs += "-Dheadless=true" }
    if ($isDestructive) { $mvnArgs += "-Drun.destructive.tests=true" }
    mvn @mvnArgs
    exit $LASTEXITCODE
}

if ($moduleKey -eq "export") {
    Write-Host "======================================================================" -ForegroundColor Cyan
    Write-Host " Running AG-Grid Right-Click Excel Export Suite Across All Modules" -ForegroundColor Green
    Write-Host " Suite: testng-export.xml | Class: tests.export.AgGridExportAllModulesTest" -ForegroundColor Cyan
    Write-Host " Modules: Users, Teams, Departments, Raw Data, Deal Credits, Rate Tables, Plans, Assign Plans" -ForegroundColor Yellow
    Write-Host "======================================================================" -ForegroundColor Cyan

    $mvnArgs = @("test", "-DsuiteXmlFile=testng-export.xml")
    if ($isHeadless) { $mvnArgs += "-Dheadless=true" }
    if ($isDestructive) { $mvnArgs += "-Drun.destructive.tests=true" }
    mvn @mvnArgs
    exit $LASTEXITCODE
}

if ($moduleKey -eq "all") {
    Write-Host "======================================================================" -ForegroundColor Cyan
    Write-Host " Running ALL Test Cases across the Excel Workbook" -ForegroundColor Green
    Write-Host " Suite: testng-excel.xml | File: $File" -ForegroundColor Cyan
    Write-Host "======================================================================" -ForegroundColor Cyan

    $mvnArgs = @("test", "-DsuiteXmlFile=testng-excel.xml", "-Dexcel.file=$File")
    if ($isHeadless) { $mvnArgs += "-Dheadless=true" }
    if ($isForce) { $mvnArgs += "-Dexcel.force=true" }
    if ($isDestructive) { $mvnArgs += "-Drun.destructive.tests=true" }
    mvn @mvnArgs
    exit $LASTEXITCODE
}

if (-not $sheetMap.ContainsKey($moduleKey)) {
    Write-Host "Unknown module: '$Module'" -ForegroundColor Red
    Write-Host "Available Excel modules:" -ForegroundColor Yellow
    $sheetMap.Keys | Sort-Object | ForEach-Object { Write-Host "  - $_" }
    Write-Host "  - all"
    exit 1
}

$targetSheet = $sheetMap[$moduleKey]
Write-Host "======================================================================" -ForegroundColor Cyan
Write-Host " Running Module: $Module from Excel Sheet: '$targetSheet'" -ForegroundColor Green
Write-Host " Suite: testng-excel.xml | File: $File" -ForegroundColor Cyan
Write-Host " (Every row runs; the Run column is not used)" -ForegroundColor Gray
Write-Host "======================================================================" -ForegroundColor Cyan

$mvnArgs = @("test", "-DsuiteXmlFile=testng-excel.xml", "-Dexcel.file=$File", "-Dexcel.sheet=$targetSheet")
if ($isHeadless) { $mvnArgs += "-Dheadless=true" }
if ($isForce) { $mvnArgs += "-Dexcel.force=true" }
if ($isDestructive) { $mvnArgs += "-Drun.destructive.tests=true" }

mvn @mvnArgs
