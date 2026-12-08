param([string]$Source = 'backend/data/myflow.sqlite3')
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

# 先停后端再运行；先备份原库，目标库必须是空库，重复迁移会被 Java 程序拒绝。
$sourcePath = (Resolve-Path -LiteralPath $Source).Path
$backup = "$sourcePath.before-mysql-$(Get-Date -Format 'yyyyMMdd-HHmmss').sqlite3"
Copy-Item -LiteralPath $sourcePath -Destination $backup
Write-Host "SQLite 备份：$backup"

foreach ($line in Get-Content -LiteralPath (Join-Path $PSScriptRoot '.env') -Encoding UTF8) {
    if ($line -match '^(MYSQL_[A-Z_]+)=(.*)$') {
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
}
if (-not $env:MYSQL_PASSWORD) { throw '请先在项目根目录 .env 填写 MYSQL_PASSWORD。' }
if (-not $env:MYSQL_USER) { $env:MYSQL_USER = 'root' }
if (-not $env:MYSQL_DATABASE) { $env:MYSQL_DATABASE = 'myflow' }
if ($env:MYSQL_DATABASE -notmatch '^[A-Za-z0-9_]+$') { throw 'MYSQL_DATABASE 格式不正确。' }
if (-not $env:MYSQL_HOST) { $env:MYSQL_HOST = '127.0.0.1' }
if (-not $env:MYSQL_PORT) { $env:MYSQL_PORT = '3306' }

$mysqlCommand = Get-Command mysql -ErrorAction SilentlyContinue
$mysql = if ($mysqlCommand) { $mysqlCommand.Source } else { 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe' }
if (-not (Test-Path -LiteralPath $mysql)) { throw '找不到 mysql.exe，请把 MySQL bin 加入 PATH。' }
$env:MYSQL_PWD = $env:MYSQL_PASSWORD
try {
    & $mysql --no-defaults --host=$env:MYSQL_HOST --port=$env:MYSQL_PORT --user=$env:MYSQL_USER --default-character-set=utf8mb4 -e "CREATE DATABASE IF NOT EXISTS $env:MYSQL_DATABASE CHARACTER SET utf8mb4 COLLATE utf8mb4_bin"
    if ($LASTEXITCODE -ne 0) { throw '创建 MySQL 数据库失败。' }
    Get-Content -LiteralPath 'backend/src/main/resources/schema-mysql.sql' -Encoding UTF8 | & $mysql --no-defaults --host=$env:MYSQL_HOST --port=$env:MYSQL_PORT --user=$env:MYSQL_USER --default-character-set=utf8mb4 $env:MYSQL_DATABASE
    if ($LASTEXITCODE -ne 0) { throw '创建 MySQL 表结构失败。' }
    & powershell -NoProfile -ExecutionPolicy Bypass -File .\mvnw.ps1 -q -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw 'Java 项目编译失败。' }
    & java '-Dloader.main=com.myflow.migration.SqliteToMysqlMigrator' -cp 'backend/target/myflow-java-0.1.0.jar' 'org.springframework.boot.loader.launch.PropertiesLauncher' $backup
    if ($LASTEXITCODE -ne 0) { throw '迁移失败；原 SQLite 数据和备份仍在。' }
} finally {
    Remove-Item Env:\MYSQL_PWD, Env:\MYSQL_PASSWORD -ErrorAction SilentlyContinue
}
