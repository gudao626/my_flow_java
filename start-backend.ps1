param()
$ErrorActionPreference = 'Stop'
# 固定工作目录，确保 .env、SQLite 与 Maven 启动行为一致。
Push-Location (Join-Path $PSScriptRoot 'backend')
try { & (Join-Path $PSScriptRoot 'mvnw.ps1') 'spring-boot:run' }
finally { Pop-Location }
