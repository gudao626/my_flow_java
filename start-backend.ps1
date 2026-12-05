param()
$ErrorActionPreference = 'Stop'
# 固定工作目录，确保 .env 与 MySQL 连接配置按预期加载。
Push-Location (Join-Path $PSScriptRoot 'backend')
try { & (Join-Path $PSScriptRoot 'mvnw.ps1') 'spring-boot:run' }
finally { Pop-Location }
