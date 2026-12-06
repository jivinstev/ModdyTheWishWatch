# The playtest-ci workflow's real-wish leg: Muse Code installed the way a player installs it on Windows (its own
# installer), so the watch's "Use API keys" button is offered (MUSE_API_KEY is given only to the playtest step).
# No sign-in: the key is the way of paying here.
$ErrorActionPreference = 'Stop'
$env:MUSE_LOGIN = '0'               # never start a device sign-in on a runner
$env:MUSE_NO_MODIFY_PATH = '1'
Invoke-RestMethod https://dev.meta.ai/install.ps1 | Invoke-Expression
$dir = Join-Path $env:LOCALAPPDATA 'Programs\muse'
Get-ChildItem -Force $dir | Format-Table Name, Length
"recorded version: " + (Get-Content (Join-Path $dir '.muse-version'))
