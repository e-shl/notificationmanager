# Unload outdated PSReadLine 2.0.0 to prevent multiline paste crashes in Android Studio terminal
Remove-Module PSReadLine -Force -ErrorAction SilentlyContinue

# Force UTF-8 without BOM for all file read/write operations (required by Gradle & Android AAPT2)
$u = New-Object System.Text.UTF8Encoding($false)

# Global operation counters for batch summary and build gating
$script:OkCount = 0
$script:ErrCount = 0
$script:TotalOps = 0

# Disable interactive pager ('less') so git diff prints directly to console
$env:GIT_PAGER = "cat"

# Initialize a local-only Git repository if not present (no remote auth needed)
function Test-GitReady {
    if (-not (Get-Command git -ErrorAction SilentlyContinue)) { return $false }
    if (-not (Test-Path ".git")) {
        git init -q
        git config user.name "Local Dev"
        git config user.email "local@dev.local"
        if (-not (Test-Path ".gitignore")) {
            Set-Content -Path ".gitignore" -Value ".gradle/`nbuild/`napp/build/`n.idea/`nlocal.properties`npatch.ps1" -Encoding UTF8
        }
        git add -A
        git commit -q -m "Initial checkpoint" --allow-empty
    }
    return $true
}

# Create a temporary [WIP] commit before applying risky changes
function Save-GitCheckpoint([string]$Msg = "Auto checkpoint") {
    if (Test-GitReady) {
        if (git status --porcelain) {
            $wipMsg = if ($Msg.StartsWith("[WIP]")) { $Msg } else { "[WIP] $Msg" }
            git add -A
            git commit -q -m $wipMsg
            Write-Host "GIT CHECKPOINT SAVED: $wipMsg" -ForegroundColor Cyan
        }
    }
}

# Discard all uncommitted edits and untracked files back to the last checkpoint
function Undo-GitStep {
    if (Test-GitReady) {
        git reset --hard HEAD -q
        git clean -fd -q
        Write-Host "GIT ROLLBACK COMPLETE." -ForegroundColor Yellow
    }
}

# Show modified files and line insertion/deletion stats
function Show-GitDiff {
    if (Test-GitReady) {
        git --no-pager status -s
        git --no-pager diff --stat
    }
}

# Reset counters before a new patch batch and optionally save a Git checkpoint
function Reset-PatchStats([string]$CheckpointMsg = "") {
    $script:OkCount = 0; $script:ErrCount = 0; $script:TotalOps = 0
    if ($CheckpointMsg -ne "") { Save-GitCheckpoint $CheckpointMsg }
}

# Create or overwrite a file; auto-recovers Cyrillic text from clipboard if terminal dropped characters
function Set-CodeFile([string]$RelPath, [string]$Content) {
    $script:TotalOps++
    if ($Content -match '[\u0400-\u04FF]') {
        $clip = Get-Clipboard -Raw
        $m = [Regex]::Match($clip, "(?s)Set-CodeFile\s+`"?$([Regex]::Escape($RelPath))`"?\s+@'`r?`n(.*?)`r?`n'@")
        if ($m.Success) { $Content = $m.Groups[1].Value }
    }
    try {
        $dir = Split-Path -Parent $RelPath
        if ($dir -and !(Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
        [System.IO.File]::WriteAllText($RelPath, $Content.Replace("`r`n", "`n"), $u)
        $script:OkCount++
        Write-Host "[$($script:TotalOps)] SAVED: $RelPath" -ForegroundColor Green
    } catch {
        $script:ErrCount++
        Write-Host "[$($script:TotalOps)] ERROR saving $RelPath : $_" -ForegroundColor Red
    }
}

# Append a block to the end of an existing file (idempotent: skips if already present)
function Append-CodeFile([string]$RelPath, [string]$Content) {
    $script:TotalOps++
    if (!(Test-Path $RelPath)) { $script:ErrCount++; Write-Host "[$($script:TotalOps)] ERROR: File not found -> $RelPath" -ForegroundColor Red; return }
    if ($Content -match '[\u0400-\u04FF]') {
        $clip = Get-Clipboard -Raw
        $m = [Regex]::Match($clip, "(?s)Append-CodeFile\s+`"?$([Regex]::Escape($RelPath))`"?\s+@'`r?`n(.*?)`r?`n'@")
        if ($m.Success) { $Content = $m.Groups[1].Value }
    }
    $txt = [System.IO.File]::ReadAllText($RelPath, $u).Replace("`r`n", "`n")
    $addNorm = $Content.Replace("`r`n", "`n").TrimStart("`n")
    if ($txt.Contains($addNorm)) { $script:OkCount++; Write-Host "[$($script:TotalOps)] ALREADY APPENDED: $RelPath" -ForegroundColor Yellow; return }
    $sep = if ($txt.EndsWith("`n")) { "" } else { "`n" }
    [System.IO.File]::WriteAllText($RelPath, $txt + $sep + $addNorm, $u)
    $script:OkCount++
    Write-Host "[$($script:TotalOps)] APPENDED: $RelPath" -ForegroundColor Green
}
# Replace an exact single occurrence of OldBlock with NewBlock; prints line-level diagnostics on mismatch
function Patch-CodeFile([string]$RelPath, [string]$OldBlock, [string]$NewBlock) {
    $script:TotalOps++
    if (!(Test-Path $RelPath)) { $script:ErrCount++; Write-Host "[$($script:TotalOps)] ERROR: File not found -> $RelPath" -ForegroundColor Red; return }
    if ($OldBlock -match '[\u0400-\u04FF]' -or $NewBlock -match '[\u0400-\u04FF]') {
        $clip = Get-Clipboard -Raw
        $m = [Regex]::Match($clip, "(?s)Patch-CodeFile\s+`"?$([Regex]::Escape($RelPath))`"?\s+@'`r?`n(.*?)`r?`n'@\s+@'`r?`n(.*?)`r?`n'@")
        if ($m.Success) {
            $OldBlock = $m.Groups[1].Value
            $NewBlock = $m.Groups[2].Value
        }
    }
    $txt = [System.IO.File]::ReadAllText($RelPath, $u).Replace("`r`n", "`n")
    $oldNorm = $OldBlock.Replace("`r`n", "`n")
    $newNorm = $NewBlock.Replace("`r`n", "`n")
    if ($txt.Contains($newNorm) -and !$txt.Contains($oldNorm)) { $script:OkCount++; Write-Host "[$($script:TotalOps)] ALREADY PATCHED: $RelPath" -ForegroundColor Yellow; return }
    $firstIdx = $txt.IndexOf($oldNorm)
    if ($firstIdx -lt 0) {
        $script:ErrCount++
        Write-Host "[$($script:TotalOps)] ERROR in $RelPath : target block not found!" -ForegroundColor Red
        $oldLines = $oldNorm -split "`n"
        $fileLines = $txt -split "`n"
        foreach ($ol in $oldLines) {
            $trimmed = $ol.Trim()
            if ($trimmed.Length -ge 6 -and -not $txt.Contains($trimmed)) {
                Write-Host "    First missing line: $trimmed" -ForegroundColor Yellow
                $token = ($trimmed -split '[\s\(\)\{\}":=]+' | Where-Object { $_.Length -ge 5 } | Select-Object -First 1)
                if ($token) {
                    for ($i = 0; $i -lt $fileLines.Count; $i++) {
                        if ($fileLines[$i].Contains($token)) {
                            Write-Host "    Nearest match -> Line $($i + 1): $($fileLines[$i].Trim())" -ForegroundColor Cyan
                            break
                        }
                    }
                }
                break
            }
        }
        return
    }
    if ($txt.IndexOf($oldNorm, $firstIdx + $oldNorm.Length) -ge 0) { $script:ErrCount++; Write-Host "[$($script:TotalOps)] ERROR in $RelPath : multiple matches!" -ForegroundColor Red; return }
    [System.IO.File]::WriteAllText($RelPath, $txt.Replace($oldNorm, $newNorm), $u)
    $script:OkCount++
    Write-Host "[$($script:TotalOps)] PATCHED: $RelPath" -ForegroundColor Green
}

# Update a specific <string name="Key"> value in Android strings.xml by unique key name
function Set-XmlString([string]$RelPath, [string]$Key, [string]$NewValue) {
    $script:TotalOps++
    if ([string]::IsNullOrEmpty($NewValue) -or $NewValue -match '[\u0400-\u04FF]') {
        $clip = Get-Clipboard -Raw
        $m = [Regex]::Match($clip, "(?s)Set-XmlString\s+`"?$([Regex]::Escape($RelPath))`"?\s+`"?$([Regex]::Escape($Key))`"?\s+(?:@'`r?`n(.*?)`r?`n'@|`"(.*?)`")")
        if ($m.Success) {
            $NewValue = if ($m.Groups[1].Success) { $m.Groups[1].Value } else { $m.Groups[2].Value }
        }
    }
    $txt = [System.IO.File]::ReadAllText($RelPath, $u)
    $pattern = "(?s)(<string\s+name=`"$([Regex]::Escape($Key))`">).*?(</string>)"
    if ($txt -notmatch $pattern) { $script:ErrCount++; Write-Host "[$($script:TotalOps)] ERROR: key '$Key' not found in $RelPath" -ForegroundColor Red; return }
    $updated = [Regex]::Replace($txt, $pattern, { param($m) $m.Groups[1].Value + $NewValue + $m.Groups[2].Value }, 1)
    [System.IO.File]::WriteAllText($RelPath, $updated, $u)
    $script:OkCount++
    Write-Host "[$($script:TotalOps)] UPDATED KEY '$Key' in $RelPath" -ForegroundColor Green
}

# Run Kotlin compilation only when zero patch errors occurred
function Build-IfClean {
    if ($script:ErrCount -gt 0) {
        Write-Host "BUILD SKIPPED: $($script:ErrCount) patch error(s). Run Undo-GitStep or fix errors." -ForegroundColor Red
        return
    }
    .\gradlew compileDebugKotlin --console=plain
}

# Print batch statistics, git diff summary, and optionally trigger compilation
function Show-PatchSummary([switch]$Compile) {
    $hasErr = ($script:ErrCount -gt 0 -or $script:TotalOps -eq 0)
    Write-Host "=== SUMMARY: $($script:OkCount)/$($script:TotalOps) OK | $($script:ErrCount) ERRORS ===" -ForegroundColor $(if (-not $hasErr) { "Green" } else { "Red" })
    Show-GitDiff
    if ($Compile -and -not $hasErr) { .\gradlew compileDebugKotlin --console=plain }
}

# Squash all temporary [WIP] commits into a single clean release commit via an orphan branch
function New-ReleaseCommit([string]$ReleaseMsg = "Release version", [switch]$All) {
    if (-not (Test-GitReady)) { return }
    $ans = Read-Host "Squash commits into '$ReleaseMsg'? (y/N)"
    if ($ans -notin @("y", "Y", "yes", "YES")) { Write-Host "Cancelled." -ForegroundColor Yellow; return }
    $branch = (git rev-parse --abbrev-ref HEAD).Trim()
    git checkout --orphan temp_release_branch -q
    git add -A
    git commit -q -m $ReleaseMsg
    git branch -D $branch -q
    git branch -m $branch -q
    Write-Host "RELEASE COMMIT READY: $ReleaseMsg" -ForegroundColor Green
}

# Print quick reference table of available helper commands
function Show-PatchHelp {
    Write-Host "`n=== PATCH.PS1 COMMANDS ===" -ForegroundColor Cyan
    Write-Host "  Reset-PatchStats `"msg`"        - Reset counters & save Git checkpoint" -ForegroundColor Gray
    Write-Host "  Set-CodeFile `"path`" @'...'@   - Create or overwrite file" -ForegroundColor Gray
    Write-Host "  Append-CodeFile `"path`" @'...'@- Append block to end of file" -ForegroundColor Gray
    Write-Host "  Patch-CodeFile `"path`" @'old'@ @'new'@ - Safe single-match replace" -ForegroundColor Gray
    Write-Host "  Set-XmlString `"path`" `"key`" `"val`" - Update XML <string> by key" -ForegroundColor Gray
    Write-Host "  Build-IfClean                 - Compile Kotlin if 0 patch errors" -ForegroundColor Gray
    Write-Host "  Show-PatchSummary [-Compile]  - Print stats, git diff & optional build" -ForegroundColor Gray
    Write-Host "  Undo-GitStep / New-ReleaseCommit `"msg`" - Git rollback / release squash`n" -ForegroundColor Gray
}
Show-PatchHelp