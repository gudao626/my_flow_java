param()
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot 'frontend')
try {
    if (Get-Command pnpm -ErrorAction SilentlyContinue) {
        if (-not (Test-Path 'node_modules')) { & pnpm install; if ($LASTEXITCODE -ne 0) { throw '前端依赖安装失败' } }
        & pnpm dev
    } else {
        if (-not (Test-Path 'node_modules')) { & corepack pnpm install; if ($LASTEXITCODE -ne 0) { throw '前端依赖安装失败' } }
        & corepack pnpm dev
    }
} finally { Pop-Location }
