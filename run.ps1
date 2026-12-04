<#
.SYNOPSIS
  Windows equivalent of the Makefile. Requires Docker Desktop.
.EXAMPLE
  .\run.ps1                 # build + evaluate sample data, stress test, benchmark -> .\out
  .\run.ps1 run --bonds /data/my.csv   # extra arguments are passed to the evaluator
  .\run.ps1 serve           # REST API + UI on http://localhost:8080
  .\run.ps1 test            # full mvn verify inside Docker
#>
param(
    [ValidateSet('run', 'serve', 'test')]
    [string]$Task = 'run',
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$EngineArgs
)
$ErrorActionPreference = 'Stop'
$Image = 'yubi-bond-engine:1.0.0'
Set-Location $PSScriptRoot

function Invoke-Docker {
    # Docker writes progress to stderr; in Windows PowerShell 5.1 that becomes an error record when output
    # is redirected, so judge success by the exit code only.
    $ErrorActionPreference = 'Continue'
    & docker @args 2>&1 | ForEach-Object { "$_" }
    if ($LASTEXITCODE -ne 0) { throw "docker $($args[0]) failed with exit code $LASTEXITCODE" }
}

switch ($Task) {
    'test' {
        Invoke-Docker build --target test -t "$Image-test" .
    }
    'serve' {
        Invoke-Docker build -t $Image .
        Write-Host 'API: http://localhost:8080   Swagger: http://localhost:8080/swagger-ui.html'
        Invoke-Docker run --rm -p 8080:8080 $Image serve
    }
    'run' {
        $sw = [Diagnostics.Stopwatch]::StartNew()
        Invoke-Docker build -t $Image .
        New-Item -ItemType Directory -Force (Join-Path $PSScriptRoot 'out') | Out-Null
        Invoke-Docker run --rm -v "$(Join-Path $PSScriptRoot 'out'):/app/out" $Image evaluate @EngineArgs
        Write-Host ("Finished in {0:N1} s. Results in .\out" -f $sw.Elapsed.TotalSeconds)
    }
}
