param()
$MavenArgs = $args
$ErrorActionPreference = 'Stop'
# Maven 放在项目内，不改系统 Maven；首次使用需要联网。
$version = '3.9.9'
$tools = Join-Path $PSScriptRoot '.tools'
$maven = Join-Path $tools "apache-maven-$version/bin/mvn.cmd"
if (-not (Test-Path -LiteralPath $maven)) {
    New-Item -ItemType Directory -Force -Path $tools | Out-Null
    $archive = Join-Path $tools "apache-maven-$version-bin.zip"
    $url = "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/$version/apache-maven-$version-bin.zip"
    Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile $archive
    $expected = (Invoke-WebRequest -UseBasicParsing -Uri "$url.sha512").Content.Trim().Split(' ')[0]
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA512).Hash -ne $expected) { throw 'Maven checksum mismatch' }
    Expand-Archive -LiteralPath $archive -DestinationPath $tools -Force
}
if (-not $env:JAVA_HOME -and (Test-Path 'D:/install/jdk-17/bin/java.exe')) { $env:JAVA_HOME = 'D:/install/jdk-17' }
$env:MAVEN_OPTS = "$env:MAVEN_OPTS -Dfile.encoding=UTF-8"
$repoArgument = "-Dmaven.repo.local=$(Join-Path $PSScriptRoot '.m2')"
& $maven $repoArgument '-s' (Join-Path $PSScriptRoot '.mvn/settings.xml') '-f' (Join-Path $PSScriptRoot 'backend/pom.xml') @MavenArgs
exit $LASTEXITCODE
