[CmdletBinding()]
param(
    [Parameter(Position = 0, Mandatory = $true)]
    [ValidateSet("status", "backup", "restack", "push-fork", "preview")]
    [string]$Command,

    [string]$Branch = "",
    [string]$Remote = "fork",
    [string]$NewBaseSha = "",
    [string]$ManifestPath = "",
    [switch]$DryRun
)

Set-StrictMode -Version 2.0
$ErrorActionPreference = "Stop"

$WorkspaceRoot = Split-Path -Parent $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($ManifestPath)) {
    $ManifestPath = Join-Path $WorkspaceRoot "komi-state\stack-manifest.json"
}

if (-not (Test-Path -LiteralPath $ManifestPath)) {
    Write-Error "Manifest not found: $ManifestPath"
    exit 1
}

function Read-Manifest {
    param([string]$Path)
    $raw = [System.IO.File]::ReadAllText($Path, [System.Text.Encoding]::UTF8)
    return ($raw | ConvertFrom-Json)
}

function Write-Manifest {
    param(
        [string]$Path,
        [object]$ManifestObj
    )
    $json = $ManifestObj | ConvertTo-Json -Depth 10
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($Path, ($json + "`n"), $utf8NoBom)
}

function Invoke-Git {
    param(
        [string]$RepoPath,
        [string[]]$GitArgs,
        [switch]$AllowFailure
    )
    $prevPref = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $output = & git -C $RepoPath @GitArgs 2>&1
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPref
    }
    $lines = @()
    if ($null -ne $output) {
        foreach ($item in $output) {
            $lines += $item.ToString()
        }
    }
    if (($code -ne 0) -and (-not $AllowFailure)) {
        $joined = $lines -join "`n"
        throw "git failed (exit=$code): git -C `"$RepoPath`" $($GitArgs -join ' ')`n$joined"
    }
    return [PSCustomObject]@{
        ExitCode = $code
        Lines    = $lines
        Text     = ($lines -join "`n").Trim()
    }
}

function Resolve-RepoRoot {
    param([object]$ManifestObj)
    $rel = "komi-store"
    if ($null -ne $ManifestObj.sharedRepoRelativePath -and -not [string]::IsNullOrWhiteSpace($ManifestObj.sharedRepoRelativePath)) {
        $rel = $ManifestObj.sharedRepoRelativePath
    }
    $candidate = Join-Path $WorkspaceRoot $rel
    if (Test-Path -LiteralPath $candidate) {
        return $candidate
    }
    foreach ($entry in $ManifestObj.stacks) {
        if ($null -ne $entry.worktreeSlot -and -not [string]::IsNullOrWhiteSpace($entry.worktreeSlot)) {
            $wt = Join-Path $WorkspaceRoot ($entry.worktreeSlot -replace '/', '\')
            if (Test-Path -LiteralPath $wt) {
                return $wt
            }
        }
    }
    throw "Cannot locate shared git repository under $WorkspaceRoot"
}

function Resolve-CommitSha {
    param(
        [string]$RepoPath,
        [string]$RefSpec
    )
    if ([string]::IsNullOrWhiteSpace($RefSpec)) {
        return $null
    }
    $res = Invoke-Git -RepoPath $RepoPath -GitArgs @("rev-parse", "--verify", "--quiet", "$RefSpec^{commit}") -AllowFailure
    if ($res.ExitCode -eq 0 -and -not [string]::IsNullOrWhiteSpace($res.Text)) {
        return $res.Text.Trim()
    }
    return $null
}

function Find-StackEntry {
    param(
        [object]$ManifestObj,
        [string]$TargetBranch
    )
    foreach ($entry in $ManifestObj.stacks) {
        if ($entry.branch -eq $TargetBranch -or $entry.id -eq $TargetBranch) {
            return $entry
        }
    }
    return $null
}

function Assert-SafeForkRemote {
    param(
        [string]$RepoPath,
        [object]$ManifestObj,
        [string]$TargetRemote
    )
    $allowedRemote = "fork"
    if ($null -ne $ManifestObj.forkRemote -and -not [string]::IsNullOrWhiteSpace($ManifestObj.forkRemote)) {
        $allowedRemote = $ManifestObj.forkRemote
    }
    if ($TargetRemote -ne $allowedRemote) {
        Write-Host "[BLOCKED] Refusing to push to remote '$TargetRemote'. Only '$allowedRemote' (illumiat/komi-store) is permitted."
        exit 2
    }
    if ($null -ne $ManifestObj.forbiddenRemotes) {
        foreach ($bad in $ManifestObj.forbiddenRemotes) {
            if ($TargetRemote -eq $bad) {
                Write-Host "[BLOCKED] Remote '$TargetRemote' is explicitly forbidden by stack-manifest.json."
                exit 2
            }
        }
    }
    $urlRes = Invoke-Git -RepoPath $RepoPath -GitArgs @("remote", "get-url", $allowedRemote) -AllowFailure
    if ($urlRes.ExitCode -ne 0) {
        Write-Host "[BLOCKED] Remote '$allowedRemote' is not configured in git repository."
        exit 2
    }
    $actualUrl = $urlRes.Text.Trim()
    $isExpectedHttps = ($actualUrl -match "^https://github\.com/illumiat/komi-store(\.git)?$")
    $isExpectedSsh = ($actualUrl -match "^git@github\.com:illumiat/komi-store(\.git)?$")
    if ((-not $isExpectedHttps) -and (-not $isExpectedSsh)) {
        Write-Host "[BLOCKED] Remote '$allowedRemote' URL '$actualUrl' does not match illumiat/komi-store."
        exit 2
    }
    return $actualUrl
}

function New-StackBackupRef {
    param(
        [string]$RepoPath,
        [string]$TargetBranch,
        [string]$WorktreeDisplayPath,
        [switch]$IsDryRun
    )
    $sha = Resolve-CommitSha -RepoPath $RepoPath -RefSpec "refs/heads/$TargetBranch"
    if ($null -eq $sha) {
        throw "Local branch not found for backup: refs/heads/$TargetBranch"
    }
    $stamp = Get-Date -Format "yyyyMMdd-HHmmss"
    $backupRef = "refs/backup/stack/$stamp/$TargetBranch"
    if ($IsDryRun) {
        Write-Host "[DRY-RUN] backup: $backupRef -> $sha"
    } else {
        $null = Invoke-Git -RepoPath $RepoPath -GitArgs @("update-ref", $backupRef, $sha)
        Write-Host "[BACKUP] Created $backupRef -> $sha"
    }
    Write-Host "  Restore command: git -C `"$WorktreeDisplayPath`" update-ref refs/heads/$TargetBranch $backupRef"
    return [PSCustomObject]@{
        BackupRef = $backupRef
        Sha       = $sha
    }
}

function Resolve-BaseBranchSha {
    param(
        [string]$RepoPath,
        [string]$BaseBranch
    )
    if ([string]::IsNullOrWhiteSpace($BaseBranch)) {
        return $null
    }
    $sha = Resolve-CommitSha -RepoPath $RepoPath -RefSpec "refs/heads/$BaseBranch"
    if ($null -ne $sha) {
        return $sha
    }
    if (-not $BaseBranch.StartsWith("fork/")) {
        $sha = Resolve-CommitSha -RepoPath $RepoPath -RefSpec "refs/remotes/$BaseBranch"
        if ($null -ne $sha) {
            return $sha
        }
    }
    $sha = Resolve-CommitSha -RepoPath $RepoPath -RefSpec "refs/remotes/origin/$BaseBranch"
    return $sha
}

function Get-ForkHeadsMap {
    param([string]$RepoPath)
    $heads = @{}
    $liveRes = Invoke-Git -RepoPath $RepoPath -GitArgs @("ls-remote", "--heads", "fork") -AllowFailure
    if ($liveRes.ExitCode -eq 0) {
        foreach ($line in $liveRes.Lines) {
            if ($line -match '^([0-9a-fA-F]{40})\s+refs/heads/(.+)$') {
                $heads[$Matches[2].Trim()] = $Matches[1].ToLowerInvariant()
            }
        }
        return [PSCustomObject]@{
            Mode  = "LIVE_LS_REMOTE"
            Heads = $heads
        }
    }
    $cacheRes = Invoke-Git -RepoPath $RepoPath -GitArgs @("for-each-ref", "--format=%(objectname)`t%(refname)", "refs/remotes/fork/") -AllowFailure
    if ($cacheRes.ExitCode -eq 0) {
        foreach ($line in $cacheRes.Lines) {
            if ($line -match '^([0-9a-fA-F]{40})\trefs/remotes/fork/(.+)$') {
                $heads[$Matches[2].Trim()] = $Matches[1].ToLowerInvariant()
            }
        }
    }
    return [PSCustomObject]@{
        Mode  = "OFFLINE_CACHE"
        Heads = $heads
    }
}

$manifest = Read-Manifest -Path $ManifestPath
$repoRoot = Resolve-RepoRoot -ManifestObj $manifest

switch ($Command) {
    "status" {
        Write-Host "=== Komi Stack Status ==="
        Write-Host "Manifest  : $ManifestPath"
        Write-Host "RepoRoot  : $repoRoot"
        $uRefs = (Invoke-Git -RepoPath $repoRoot -GitArgs @("config", "--local", "--get", "rebase.updateRefs") -AllowFailure).Text
        $rrEn = (Invoke-Git -RepoPath $repoRoot -GitArgs @("config", "--local", "--get", "rerere.enabled") -AllowFailure).Text
        $rrAuto = (Invoke-Git -RepoPath $repoRoot -GitArgs @("config", "--local", "--get", "rerere.autoupdate") -AllowFailure).Text
        $forkUrl = (Invoke-Git -RepoPath $repoRoot -GitArgs @("remote", "get-url", "fork") -AllowFailure).Text
        $forkProbe = Get-ForkHeadsMap -RepoPath $repoRoot
        $forkHeads = $forkProbe.Heads
        Write-Host "GitStack  : rebase.updateRefs=$uRefs | rerere.enabled=$rrEn | rerere.autoupdate=$rrAuto"
        Write-Host "ForkUrl   : $forkUrl"
        Write-Host "ForkProbe : $($forkProbe.Mode)"
        Write-Host ""
        $needsRestack = @()
        $needsPush = @()
        foreach ($entry in $manifest.stacks) {
            $actualHead = Resolve-CommitSha -RepoPath $repoRoot -RefSpec "refs/heads/$($entry.branch)"
            if ($null -eq $actualHead) {
                $actualHead = Resolve-CommitSha -RepoPath $repoRoot -RefSpec "refs/remotes/$($entry.branch)"
            }
            $state = "PLANNED"
            if ($null -eq $entry.headSha) {
                if ($null -ne $actualHead) {
                    $state = "LOCAL_EXISTS_UNTRACKED"
                } else {
                    $state = "PLANNED"
                }
            } elseif ($null -eq $actualHead) {
                $state = "MISSING_LOCAL"
            } elseif ($actualHead -eq $entry.headSha) {
                $state = "MATCH"
            } else {
                $state = "DRIFT"
            }

            $baseState = "BASE_OK"
            if (-not [string]::IsNullOrWhiteSpace($entry.baseBranch)) {
                $actualBaseSha = Resolve-BaseBranchSha -RepoPath $repoRoot -BaseBranch $entry.baseBranch
                if ($null -eq $actualBaseSha) {
                    $baseState = "BASE_PLANNED"
                } elseif ($actualBaseSha -eq $entry.baseSha) {
                    $baseState = "BASE_OK"
                } else {
                    $baseState = "BASE_DRIFT(NEEDS_RESTACK)"
                    $needsRestack += ("{0} ({1}): baseSha={2} vs {3}={4}" -f $entry.id, $entry.branch, $entry.baseSha.Substring(0, 9), $entry.baseBranch, $actualBaseSha.Substring(0, 9))
                }
            }

            $forkState = "FORK_N/A"
            $shortFork = "n/a"
            if (($entry.status -ne "upstream-base") -and ($state -ne "PLANNED") -and ($null -ne $actualHead)) {
                if ($forkHeads.ContainsKey($entry.branch)) {
                    $remoteSha = $forkHeads[$entry.branch]
                    $shortFork = $remoteSha.Substring(0, 9)
                    if ($remoteSha -eq $actualHead) {
                        $forkState = "FORK_SYNCED"
                    } else {
                        $forkState = "FORK_DRIFT"
                        if ($entry.pushAllowed -eq $true) {
                            $needsPush += ("{0} ({1}): local={2} vs fork={3}" -f $entry.id, $entry.branch, $actualHead.Substring(0, 9), $shortFork)
                        }
                    }
                } elseif ($entry.pushAllowed -eq $true) {
                    $forkState = "FORK_UNPUSHED"
                    $shortFork = "none"
                    $needsPush += ("{0} ({1}): local={2} not yet pushed to fork" -f $entry.id, $entry.branch, $actualHead.Substring(0, 9))
                }
            }

            $wtState = "N/A"
            if ($null -ne $entry.worktreeSlot -and -not [string]::IsNullOrWhiteSpace($entry.worktreeSlot)) {
                $wtAbs = Join-Path $WorkspaceRoot ($entry.worktreeSlot -replace '/', '\')
                if (Test-Path -LiteralPath $wtAbs) {
                    $stRes = Invoke-Git -RepoPath $wtAbs -GitArgs @("status", "--porcelain") -AllowFailure
                    if ($stRes.ExitCode -ne 0) {
                        $wtState = "ERR"
                    } elseif ([string]::IsNullOrWhiteSpace($stRes.Text)) {
                        $wtState = "CLEAN"
                    } else {
                        $wtState = "DIRTY"
                    }
                } else {
                    $wtState = "NOT_CREATED"
                }
            }
            $shortExpected = "null"
            if ($null -ne $entry.headSha) { $shortExpected = $entry.headSha.Substring(0, 9) }
            $shortActual = "none"
            if ($null -ne $actualHead) { $shortActual = $actualHead.Substring(0, 9) }
            $shortBase = "none"
            if ($null -ne $entry.baseSha) { $shortBase = $entry.baseSha.Substring(0, 9) }
            Write-Host ("[{0}] id={1} branch={2} status={3} base={4} baseState={5} manifestHead={6} localHead={7} forkHead={8} forkState={9} wt={10}" -f $state, $entry.id, $entry.branch, $entry.status, $shortBase, $baseState, $shortExpected, $shortActual, $shortFork, $forkState, $wtState)
        }
        Write-Host ""
        Write-Host "=== Action Summary ==="
        if ($needsRestack.Count -eq 0) {
            Write-Host "Needs restack : none"
        } else {
            Write-Host ("Needs restack : {0}" -f $needsRestack.Count)
            foreach ($item in $needsRestack) {
                Write-Host ("  - {0}" -f $item)
            }
        }
        if ($needsPush.Count -eq 0) {
            Write-Host "Needs push    : none"
        } else {
            Write-Host ("Needs push    : {0}" -f $needsPush.Count)
            foreach ($item in $needsPush) {
                Write-Host ("  - {0}" -f $item)
            }
        }
        exit 0
    }

    "backup" {
        $targets = @()
        if (-not [string]::IsNullOrWhiteSpace($Branch)) {
            $entry = Find-StackEntry -ManifestObj $manifest -TargetBranch $Branch
            $branchName = $Branch
            $wtPath = $repoRoot
            if ($null -ne $entry) {
                $branchName = $entry.branch
                if ($null -ne $entry.worktreeSlot -and -not [string]::IsNullOrWhiteSpace($entry.worktreeSlot)) {
                    $candidateWt = Join-Path $WorkspaceRoot ($entry.worktreeSlot -replace '/', '\')
                    if (Test-Path -LiteralPath $candidateWt) { $wtPath = $candidateWt }
                }
            }
            $targets += [PSCustomObject]@{ Branch = $branchName; Worktree = $wtPath }
        } else {
            foreach ($entry in $manifest.stacks) {
                if ($entry.pushAllowed -eq $true -and $null -ne $entry.headSha) {
                    $sha = Resolve-CommitSha -RepoPath $repoRoot -RefSpec "refs/heads/$($entry.branch)"
                    if ($null -ne $sha) {
                        $wtPath = $repoRoot
                        if ($null -ne $entry.worktreeSlot -and -not [string]::IsNullOrWhiteSpace($entry.worktreeSlot)) {
                            $candidateWt = Join-Path $WorkspaceRoot ($entry.worktreeSlot -replace '/', '\')
                            if (Test-Path -LiteralPath $candidateWt) { $wtPath = $candidateWt }
                        }
                        $targets += [PSCustomObject]@{ Branch = $entry.branch; Worktree = $wtPath }
                    }
                }
            }
        }
        if ($targets.Count -eq 0) {
            Write-Error "No local branches found to back up."
            exit 1
        }
        foreach ($t in $targets) {
            $null = New-StackBackupRef -RepoPath $repoRoot -TargetBranch $t.Branch -WorktreeDisplayPath $t.Worktree -IsDryRun:$DryRun
        }
        exit 0
    }

    "restack" {
        if ([string]::IsNullOrWhiteSpace($Branch)) {
            Write-Error "restack requires -Branch <branch-or-id>."
            exit 1
        }
        $entry = Find-StackEntry -ManifestObj $manifest -TargetBranch $Branch
        if ($null -eq $entry) {
            Write-Error "Branch '$Branch' not found in stack-manifest.json."
            exit 1
        }
        if ([string]::IsNullOrWhiteSpace($entry.worktreeSlot)) {
            Write-Error "Stack '$($entry.id)' has no worktreeSlot configured for restack."
            exit 1
        }
        $wtPath = Join-Path $WorkspaceRoot ($entry.worktreeSlot -replace '/', '\')
        if (-not (Test-Path -LiteralPath $wtPath)) {
            Write-Error "Worktree path does not exist: $wtPath"
            exit 1
        }
        $porcelain = Invoke-Git -RepoPath $wtPath -GitArgs @("status", "--porcelain")
        if (-not [string]::IsNullOrWhiteSpace($porcelain.Text)) {
            Write-Error "Worktree is dirty; commit or stash before restack: $wtPath"
            exit 1
        }
        $oldBaseSha = $entry.baseSha
        if ([string]::IsNullOrWhiteSpace($oldBaseSha)) {
            Write-Error "Manifest entry '$($entry.id)' has no baseSha."
            exit 1
        }
        $targetBaseSha = $null
        if (-not [string]::IsNullOrWhiteSpace($NewBaseSha)) {
            $targetBaseSha = Resolve-CommitSha -RepoPath $wtPath -RefSpec $NewBaseSha
            if ($null -eq $targetBaseSha) {
                Write-Error "Cannot resolve -NewBaseSha '$NewBaseSha' to a commit."
                exit 1
            }
        } else {
            $parentEntry = Find-StackEntry -ManifestObj $manifest -TargetBranch $entry.baseBranch
            if ($null -ne $parentEntry) {
                $targetBaseSha = Resolve-CommitSha -RepoPath $wtPath -RefSpec "refs/heads/$($parentEntry.branch)"
                if ($null -eq $targetBaseSha) {
                    $targetBaseSha = Resolve-CommitSha -RepoPath $wtPath -RefSpec "refs/remotes/$($parentEntry.branch)"
                }
                if ($null -eq $targetBaseSha -and $null -ne $parentEntry.headSha) {
                    $targetBaseSha = $parentEntry.headSha
                }
            } else {
                $targetBaseSha = Resolve-CommitSha -RepoPath $wtPath -RefSpec $entry.baseBranch
            }
            if ($null -eq $targetBaseSha) {
                Write-Error "Cannot resolve baseBranch '$($entry.baseBranch)' to a commit SHA."
                exit 1
            }
        }

        Write-Host "=== Restack Plan ==="
        Write-Host "Stack     : $($entry.id) ($($entry.branch))"
        Write-Host "Worktree  : $wtPath (CLEAN)"
        Write-Host "OldBaseSha: $oldBaseSha"
        Write-Host "NewBaseSha: $targetBaseSha"
        if ($targetBaseSha -eq $oldBaseSha) {
            Write-Host "BaseCheck : Already up to date (NewBaseSha equals OldBaseSha)."
        }

        $backupInfo = New-StackBackupRef -RepoPath $wtPath -TargetBranch $entry.branch -WorktreeDisplayPath $wtPath -IsDryRun:$DryRun
        $rebaseCmd = "git -C `"$wtPath`" rebase --onto $targetBaseSha $oldBaseSha $($entry.branch) --update-refs"
        if ($DryRun) {
            Write-Host "[DRY-RUN] Would run: $rebaseCmd"
            Write-Host "[DRY-RUN] Would refresh baseSha/headSha/commits in $ManifestPath"
            exit 0
        }

        $rbRes = Invoke-Git -RepoPath $wtPath -GitArgs @("rebase", "--onto", $targetBaseSha, $oldBaseSha, $entry.branch, "--update-refs") -AllowFailure
        if ($rbRes.ExitCode -ne 0) {
            Write-Host "[CONFLICT] Rebase paused or failed (exit=$($rbRes.ExitCode))."
            $rbHead = (Invoke-Git -RepoPath $wtPath -GitArgs @("rev-parse", "--short", "REBASE_HEAD") -AllowFailure).Text
            if (-not [string]::IsNullOrWhiteSpace($rbHead)) {
                Write-Host "  Stopped commit : $rbHead"
            }
            $stNow = (Invoke-Git -RepoPath $wtPath -GitArgs @("status", "--short") -AllowFailure).Text
            if (-not [string]::IsNullOrWhiteSpace($stNow)) {
                Write-Host "  Conflict files :`n$stNow"
            }
            Write-Host "  Abort & Restore:"
            Write-Host "    git -C `"$wtPath`" rebase --abort"
            Write-Host "    git -C `"$wtPath`" update-ref refs/heads/$($entry.branch) $($backupInfo.BackupRef)"
            Write-Host "    git -C `"$wtPath`" reset --hard refs/heads/$($entry.branch)"
            exit $rbRes.ExitCode
        }

        $newHeadSha = Resolve-CommitSha -RepoPath $wtPath -RefSpec "refs/heads/$($entry.branch)"
        $logRes = Invoke-Git -RepoPath $wtPath -GitArgs @("log", "--reverse", "--format=%H`t%s", "$targetBaseSha..$newHeadSha")
        $newCommits = @()
        foreach ($line in $logRes.Lines) {
            if (-not [string]::IsNullOrWhiteSpace($line)) {
                $parts = $line -split "`t", 2
                $subj = ""
                if ($parts.Length -ge 2) { $subj = $parts[1] }
                $newCommits += [PSCustomObject]@{
                    sha     = $parts[0]
                    subject = $subj
                }
            }
        }
        $entry.baseSha = $targetBaseSha
        $entry.headSha = $newHeadSha
        $entry.commits = $newCommits
        $manifest.updatedAt = Get-Date -Format "yyyy-MM-dd"
        Write-Manifest -Path $ManifestPath -ManifestObj $manifest
        Write-Host "[RESTACK OK] $($entry.branch) now at $newHeadSha (base $targetBaseSha); manifest refreshed."
        exit 0
    }

    "push-fork" {
        $verifiedUrl = Assert-SafeForkRemote -RepoPath $repoRoot -ManifestObj $manifest -TargetRemote $Remote
        if ([string]::IsNullOrWhiteSpace($Branch)) {
            Write-Error "push-fork requires -Branch <branch-name>."
            exit 1
        }
        $entry = Find-StackEntry -ManifestObj $manifest -TargetBranch $Branch
        $branchName = $Branch
        if ($null -ne $entry) {
            $branchName = $entry.branch
            if ($entry.pushAllowed -eq $false) {
                Write-Host "[BLOCKED] Stack '$($entry.id)' ($branchName) is marked pushAllowed=false in stack-manifest.json."
                exit 2
            }
        }
        $localSha = Resolve-CommitSha -RepoPath $repoRoot -RefSpec "refs/heads/$branchName"
        if ($null -eq $localSha) {
            Write-Error "Local branch refs/heads/$branchName does not exist."
            exit 1
        }
        Write-Host "=== Push Fork Guard Passed ==="
        Write-Host "Remote   : $Remote ($verifiedUrl)"
        Write-Host "Branch   : $branchName ($localSha)"
        if ($DryRun) {
            Write-Host "[DRY-RUN] Executing: git -C `"$repoRoot`" push --dry-run --force-with-lease $Remote $branchName"
            $dryRes = Invoke-Git -RepoPath $repoRoot -GitArgs @("push", "--dry-run", "--force-with-lease", $Remote, $branchName)
            if (-not [string]::IsNullOrWhiteSpace($dryRes.Text)) {
                Write-Host $dryRes.Text
            }
            Write-Host "[DRY-RUN OK] No remote refs were modified."
            exit 0
        }
        $pushRes = Invoke-Git -RepoPath $repoRoot -GitArgs @("push", "--force-with-lease", "-u", $Remote, $branchName)
        if (-not [string]::IsNullOrWhiteSpace($pushRes.Text)) {
            Write-Host $pushRes.Text
        }
        Write-Host "[PUSH OK] Pushed $branchName ($localSha) to $Remote ($verifiedUrl)."
        exit 0
    }

    "preview" {
        $previewEntry = $null
        foreach ($entry in $manifest.stacks) {
            if ($entry.status -eq "preview-integration" -or $entry.branch -eq $manifest.previewBranch) {
                $previewEntry = $entry
                break
            }
        }
        if ($null -eq $previewEntry) {
            Write-Error "No preview-integration entry found in stack-manifest.json."
            exit 1
        }
        $previewBranch = $previewEntry.branch
        $baseSha = Resolve-CommitSha -RepoPath $repoRoot -RefSpec $previewEntry.baseSha
        if ($null -eq $baseSha) {
            Write-Error "Cannot resolve preview baseSha: $($previewEntry.baseSha)"
            exit 1
        }
        $branchesToMerge = @()
        if ($null -ne $previewEntry.includeBranches) {
            foreach ($b in $previewEntry.includeBranches) {
                $bSha = Resolve-CommitSha -RepoPath $repoRoot -RefSpec "refs/heads/$b"
                if ($null -eq $bSha) {
                    Write-Error "Included preview branch not found locally: refs/heads/$b"
                    exit 1
                }
                $branchesToMerge += [PSCustomObject]@{ Branch = $b; Sha = $bSha }
            }
        }
        Write-Host "=== Preview Integration Plan ==="
        Write-Host "PreviewBranch : $previewBranch (disposable; never merge back into PR branches)"
        Write-Host "BaseSha       : $baseSha"
        foreach ($item in $branchesToMerge) {
            Write-Host "  + Merge     : $($item.Branch) ($($item.Sha))"
        }
        if ($DryRun) {
            Write-Host "[DRY-RUN] Would build '$previewBranch' from $baseSha in an isolated temporary worktree and remove the temp worktree afterward."
            exit 0
        }

        $tempDir = Join-Path ([System.IO.Path]::GetTempPath()) ("komi-preview-" + (Get-Date -Format "yyyyMMddHHmmss"))
        try {
            $null = Invoke-Git -RepoPath $repoRoot -GitArgs @("worktree", "add", "--detach", $tempDir, $baseSha)
            $null = Invoke-Git -RepoPath $tempDir -GitArgs @("checkout", "-B", $previewBranch, $baseSha)
            foreach ($item in $branchesToMerge) {
                $mRes = Invoke-Git -RepoPath $tempDir -GitArgs @("merge", "--no-ff", "-m", "chore(preview): merge $($item.Branch) into $previewBranch", $item.Sha) -AllowFailure
                if ($mRes.ExitCode -ne 0) {
                    $null = Invoke-Git -RepoPath $tempDir -GitArgs @("merge", "--abort") -AllowFailure
                    throw "Merge conflict while merging $($item.Branch) into $previewBranch.`n$($mRes.Text)"
                }
            }
            $previewHead = Resolve-CommitSha -RepoPath $tempDir -RefSpec "HEAD"
            Write-Host "[PREVIEW OK] Built local $previewBranch at $previewHead."
        } finally {
            if (Test-Path -LiteralPath $tempDir) {
                $null = Invoke-Git -RepoPath $repoRoot -GitArgs @("worktree", "remove", "--force", $tempDir) -AllowFailure
                if (Test-Path -LiteralPath $tempDir) {
                    Remove-Item -LiteralPath $tempDir -Recurse -Force -ErrorAction SilentlyContinue
                }
            }
        }
        exit 0
    }
}
