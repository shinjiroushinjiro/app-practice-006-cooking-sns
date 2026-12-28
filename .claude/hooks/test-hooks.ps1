# フックを試すスクリプト。コマンドは文字として渡すだけで、実行はしない。
# 使い方: powershell -NoProfile -ExecutionPolicy Bypass -File .claude/hooks/test-hooks.ps1
# フックを直したら、必ず動かす。一時フォルダに試し用のリポジトリを作り、最後に消す。
$ErrorActionPreference = 'Stop'
$base = Join-Path ([System.IO.Path]::GetTempPath()) ("hooktest-" + [guid]::NewGuid().ToString('N'))
$onMain = Join-Path $base 'on-main'
$onBranch = Join-Path $base 'on-branch'
git init -q -b main $onMain
git init -q -b feature/1-x $onBranch
$script:failed = 0

function Test-Hook($Hook, $Dir, $Want, $Command, $RawInput) {
    $json = if ($RawInput) { $RawInput } else { @{ tool_input = @{ command = $Command }; cwd = $Dir } | ConvertTo-Json -Compress }
    $ErrorActionPreference = 'SilentlyContinue'
    $json | powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot $Hook) 2>$null | Out-Null
    $got = switch ($LASTEXITCODE) { 0 { 'pass' } 2 { 'block' } default { "error($LASTEXITCODE)" } }
    $mark = 'OK'
    if ($got -ne $Want) { $mark = 'NG'; $script:failed++ }
    $shown = if ($RawInput) { "(壊れた入力) $RawInput" } else { $Command -replace "`r?`n", ' <改行> ' }
    "$mark  $Hook  want=$Want got=$got  $shown"
}

$m = 'block-main.ps1'
# main の上
Test-Hook $m $onMain block 'git commit -m a'
Test-Hook $m $onMain block 'git push'
Test-Hook $m $onMain block "git add .`ngit commit -m a"
Test-Hook $m $onMain block 'git -c core.quotepath=false commit -m a'
Test-Hook $m $onMain block 'git add . && git commit -m "a; b"'
Test-Hook $m $onMain pass 'git status'
Test-Hook $m $onMain pass 'git switch -c docs/1-x'
Test-Hook $m $onMain pass 'gh pr create --base main --body "git commit と main の話"'
# 作業ブランチの上
Test-Hook $m $onBranch pass 'git commit -m "main へ git push しない"'
Test-Hook $m $onBranch pass "git commit -m `"1 行目`ngit push origin main`""
Test-Hook $m $onBranch pass 'git push -u origin feature/1-x'
Test-Hook $m $onBranch pass 'git push -u origin docs/2-main'
Test-Hook $m $onBranch block 'git push origin main'
Test-Hook $m $onBranch block 'git push origin "main"'
Test-Hook $m $onBranch block 'git push origin HEAD:refs/heads/main'
Test-Hook $m $onBranch block 'git push origin +main'
Test-Hook $m $onBranch block 'git push --all origin'
# 場所を移るコマンド（別のリポジトリは対象外）
Test-Hook $m $onMain pass "cd '$onBranch' && git commit -m a"
Test-Hook $m $onBranch pass "git -C '$onMain' commit -m a"
# フックが失敗したら止める
Test-Hook $m $onMain block '' 'not json'

$p = 'block-port-change.ps1'
Test-Hook $p $onBranch pass 'npm run dev'
Test-Hook $p $onBranch pass 'git commit -m "npm run dev --port 3000 は禁止"'
Test-Hook $p $onBranch block 'npm run dev -- --port 3000'
Test-Hook $p $onBranch block 'git status; npm run dev -- --port 3000'
Test-Hook $p $onBranch block '$env:PORT=3000; npm run dev'
Test-Hook $p $onBranch block 'PORT=3000 npm start'
Test-Hook $p $onBranch block '' 'not json'

$h = 'block-personal-path.ps1'
# 試す文字は、つなげて作る（このファイル自身が、止める対象にならないように）
$homePath = 'C:\Us' + 'ers\kakuu\memo.txt'
function New-PushRepo($Name, $Line) {
    $repo = Join-Path $base $Name
    git init -q -b feature/1-x $repo
    $git = @('-C', $repo, '-c', 'user.name=kakuu', '-c', 'user.email=kakuu@example.invalid')
    [IO.File]::WriteAllText((Join-Path $repo 'a.md'), "first`n")
    git @git add a.md
    git @git commit -q -m first
    git @git update-ref refs/remotes/origin/main HEAD
    [IO.File]::WriteAllText((Join-Path $repo 'b.md'), "$Line`n")
    git @git add b.md
    git @git commit -q -m second
    return $repo
}
$dirty = New-PushRepo 'push-dirty' "場所: $homePath"
$clean = New-PushRepo 'push-clean' '場所: C:\Users\… は伏せ字'
Test-Hook $h $dirty block 'git push -u origin feature/1-x'
Test-Hook $h $clean pass 'git push -u origin feature/1-x'
Test-Hook $h $clean block "gh pr create --title a --body `"場所は $homePath`""
Test-Hook $h $clean pass 'gh pr create --title a --body "ふつうの本文"'
$body = Join-Path $base 'body.md'
[IO.File]::WriteAllText($body, "場所は $homePath")
Test-Hook $h $clean block "gh issue create --title a --body-file '$body'"
Test-Hook $h $clean block "gh issue create --title a --body=`"場所は $homePath`""
Test-Hook $h $clean block "gh issue create --title a --body-file='$body'"
Test-Hook $h $onBranch block "git -C '$dirty' push origin feature/1-x"
# 今いない枝にあるコミットも調べる
git -C $dirty switch -q -c other origin/main
Test-Hook $h $dirty block 'git push origin feature/1-x'
# このフックのファイル自身を送っても、止まらない
$self = New-PushRepo 'push-self' 'x'
Copy-Item -LiteralPath (Join-Path $PSScriptRoot $h) -Destination (Join-Path $self 'hook.ps1')
git -C $self add hook.ps1
git -C $self -c user.name=kakuu -c user.email=kakuu@example.invalid commit -q -m hook
Test-Hook $h $self pass 'git push -u origin feature/1-x'
Test-Hook $h $clean block '' 'not json'

$c = 'block-chained-publish.ps1'
Test-Hook $c $onBranch block 'git push -u origin feature/1-x && gh pr create --base main'
Test-Hook $c $onBranch block 'git commit -m a; git push'
Test-Hook $c $onBranch block "git commit -m a`ngh pr create --fill"
Test-Hook $c $onBranch block "git -C '$onBranch' commit -m a && git -c a.b=c push"
Test-Hook $c $onBranch block 'git push; gh pr new --fill'
Test-Hook $c $onBranch pass 'git add . && git commit -m a'
Test-Hook $c $onBranch pass 'git push -u origin feature/1-x'
Test-Hook $c $onBranch pass 'gh pr create --base main --body "git commit; git push の話"'
Test-Hook $c $onBranch pass "git commit -m `"1 行目`ngit push の話`""
Test-Hook $c $onBranch pass 'git push; gh pr view 1'
Test-Hook $c $onBranch block '' 'not json'

$q = 'require-quality-record.ps1'
$record = 'docs/quality-review.md'
# origin/main にコードと記録がある状態から、枝でファイルを変えた（または消した）リポジトリを作る
function New-PrRepo($Name, [string[]]$Change, [string[]]$Delete) {
    $repo = Join-Path $base $Name
    git init -q -b feature/1-x $repo
    $git = @('-C', $repo, '-c', 'user.name=kakuu', '-c', 'user.email=kakuu@example.invalid')
    foreach ($f in @('frontend/a.ts', $record)) {
        [void](New-Item -ItemType Directory -Force (Split-Path (Join-Path $repo $f)))
        [IO.File]::WriteAllText((Join-Path $repo $f), "first`n")
    }
    git @git add .
    git @git commit -q -m first
    git @git update-ref refs/remotes/origin/main HEAD
    foreach ($f in $Change) {
        [void](New-Item -ItemType Directory -Force (Split-Path (Join-Path $repo $f)))
        [IO.File]::WriteAllText((Join-Path $repo $f), "second`n")
    }
    git @git add .
    foreach ($f in $Delete) { git @git rm -q $f }
    git @git commit -q -m second
    return $repo
}
$create = 'gh pr create --base main --title a --body b'
$noRecord = New-PrRepo 'pr-no-record' @('frontend/a.ts')
$withRecord = New-PrRepo 'pr-with-record' @('frontend/a.ts', $record)
$docsOnly = New-PrRepo 'pr-docs-only' @('docs/a.md', 'README.md')
Test-Hook $q $noRecord block $create
Test-Hook $q $noRecord block 'gh pr new --fill'
Test-Hook $q (Join-Path $noRecord 'frontend') block $create
Test-Hook $q $withRecord pass $create
Test-Hook $q (Join-Path $withRecord 'frontend') pass $create
Test-Hook $q $docsOnly pass $create
Test-Hook $q $noRecord pass 'gh pr view 1'
Test-Hook $q $noRecord pass 'git push -u origin feature/1-x'
Test-Hook $q (New-PrRepo 'pr-backend' @('backend/a.java')) block $create
Test-Hook $q (New-PrRepo 'pr-compose' @('docker-compose.yml')) block $create
Test-Hook $q (New-PrRepo 'pr-ci' @('.github/workflows/ci.yml')) block $create
# 記録を消しただけ・コードを消しただけの時も止める
Test-Hook $q (New-PrRepo 'pr-record-deleted' @('frontend/a.ts') @($record)) block $create
Test-Hook $q (New-PrRepo 'pr-code-deleted' @() @('frontend/a.ts')) block $create
# --head で指定した枝を調べる
git -C $noRecord switch -q -c other origin/main
Test-Hook $q $noRecord pass $create
Test-Hook $q $noRecord block "$create --head feature/1-x"
Test-Hook $q $noRecord block "$create --head=feature/1-x"
# --repo・-R で別のリポジトリを指す時は対象外。このアプリを指す時と、読み取れない時は調べる
$own = New-PrRepo 'pr-own' @('frontend/a.ts')
git -C $own remote add origin https://github.com/kakuu/app.git
Test-Hook $q $own pass "$create --repo kakuu/other"
Test-Hook $q $own pass "$create --repo=kakuu/other"
Test-Hook $q $own pass "$create -R kakuu/other"
Test-Hook $q $own pass "$create -R=kakuu/other"
Test-Hook $q $own pass "$create -Rkakuu/other"
Test-Hook $q $own pass "$create --repo https://github.com/kakuu/other"
Test-Hook $q $own pass "$create --repo kakuu/other --head feature/no-such-branch"
Test-Hook $q $own block "$create --repo kakuu/app"
Test-Hook $q $own block "$create -R Kakuu/App"
Test-Hook $q $own block "$create --repo github.com/kakuu/app"
Test-Hook $q $own block "$create --repo https://github.com/kakuu/app.git"
Test-Hook $q $own block "$create --repo `$R"
Test-Hook $q $own block 'gh pr create --title a --body "--repo=kakuu/other"'
Test-Hook $q $own block 'gh pr create --title a --body "--repo kakuu/other の話"'
# 値が空でも、次の指定を読み飛ばさない
Test-Hook $q $own pass 'gh pr create --title a --body "" --repo kakuu/other'
Test-Hook $q $noRecord block 'gh pr create --title a --body "" --head feature/1-x'
Test-Hook $q $noRecord block "gh pr create --title '' --head feature/1-x --body b"
Test-Hook $q $noRecord block 'gh pr create --title a --body b --repo "" --head feature/1-x'
# 別の場所へ移っても、このアプリを指していれば調べる
Test-Hook $q $own block "cd '$onBranch' && $create --repo kakuu/app"
# 同じリポジトリの別の作業フォルダーにいる時は、そこの枝を調べる
$tree = Join-Path $base 'pr-own-tree'
git -C $own worktree add -q -b feature/2-y $tree origin/main
Test-Hook $q $own pass "cd '$tree' && $create --repo kakuu/app"
Test-Hook $q $tree block "cd '$own' && $create --repo kakuu/app"
# このアプリの origin が分からない時は、調べる
Test-Hook $q (New-PrRepo 'pr-no-origin' @('frontend/a.ts')) block "$create --repo kakuu/other"
# 調べられない時（origin/main が無い）は止める。別のリポジトリは対象外
Test-Hook $q $onBranch block $create
Test-Hook $q $withRecord pass "cd '$onBranch' && $create"
Test-Hook $q $onBranch block '' 'not json'

Remove-Item -LiteralPath $base -Recurse -Force
"失敗: $script:failed 件"
if ($script:failed -gt 0) { exit 1 }
