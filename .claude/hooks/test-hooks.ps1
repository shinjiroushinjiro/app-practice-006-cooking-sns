# フックを試すスクリプト。コマンドは文字として渡すだけで、実行はしない。
# 使い方: powershell -NoProfile -ExecutionPolicy Bypass -File .claude/hooks/test-hooks.ps1
# フックを直したら、必ず動かす。一時フォルダに試し用のリポジトリを作り、最後に消す。
# 全アプリ共通のフックの試験は、~/.claude/hooks/test-hooks.ps1 にある。
$ErrorActionPreference = 'Stop'
$base = Join-Path ([System.IO.Path]::GetTempPath()) ("hooktest-" + [guid]::NewGuid().ToString('N'))
$onBranch = Join-Path $base 'on-branch'
git init -q -b feature/1-x $onBranch
$script:failed = 0

function Test-Hook($Hook, $Dir, $Want, $Command, $RawInput) {
    $json = if ($RawInput) { $RawInput } else { @{ tool_input = @{ command = $Command }; cwd = $Dir } | ConvertTo-Json -Compress }
    $ErrorActionPreference = 'SilentlyContinue'
    $file = if ([System.IO.Path]::IsPathRooted($Hook)) { $Hook } else { Join-Path $PSScriptRoot $Hook }
    $json | powershell -NoProfile -ExecutionPolicy Bypass -File $file 2>$null | Out-Null
    $got = switch ($LASTEXITCODE) { 0 { 'pass' } 2 { 'block' } default { "error($LASTEXITCODE)" } }
    $mark = 'OK'
    if ($got -ne $Want) { $mark = 'NG'; $script:failed++ }
    $shown = if ($RawInput) { "(壊れた入力) $RawInput" } else { $Command -replace "`r?`n", ' <改行> ' }
    "$mark  $(Split-Path $Hook -Leaf)  want=$Want got=$got  $shown"
}

$p = 'block-port-change.ps1'
Test-Hook $p $onBranch pass 'npm run dev'
Test-Hook $p $onBranch pass 'git commit -m "npm run dev --port 3000 は禁止"'
Test-Hook $p $onBranch block 'npm run dev -- --port 3000'
Test-Hook $p $onBranch block 'git status; npm run dev -- --port 3000'
Test-Hook $p $onBranch block '$env:PORT=3000; npm run dev'
Test-Hook $p $onBranch block 'PORT=3000 npm start'
# npm と run の間に、場所などの指定が入る書き方
Test-Hook $p $onBranch block 'npm --prefix frontend run dev -- --port 3000'
Test-Hook $p $onBranch block 'npm --prefix=frontend run dev -- --port=3000'
Test-Hook $p $onBranch block 'npm -C frontend run dev -- --port 3000'
Test-Hook $p $onBranch block 'npm run --prefix frontend dev -- --port 3000'
Test-Hook $p $onBranch block 'npm.cmd run dev -- --port 3000'
Test-Hook $p $onBranch block 'PORT=3000 npm --prefix frontend start'
Test-Hook $p $onBranch pass 'npm --prefix frontend run dev'
Test-Hook $p $onBranch pass 'npm --prefix frontend run build'
Test-Hook $p $onBranch pass 'npm run lint; echo "--port 3000"'
Test-Hook $p $onBranch block '' 'not json'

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

# merged はマージ済み、same はコミットを足していない、open はマージ前、extra はマージの後にコミットを足した枝
$del = Join-Path $base 'delete'
git init -q -b main $del
$git = @('-C', $del, '-c', 'user.name=kakuu', '-c', 'user.email=kakuu@example.invalid')
git @git commit -q --allow-empty -m first
git @git branch same
git @git switch -q -c merged
git @git commit -q --allow-empty -m merged
git @git branch extra
git @git switch -q main
git @git merge -q --no-ff -m merge merged
git @git update-ref refs/remotes/origin/main HEAD
git @git switch -q extra
git @git commit -q --allow-empty -m extra
git @git switch -q -c feature/open main
git @git commit -q --allow-empty -m open
git @git switch -q main
[void](New-Item -ItemType Directory -Force (Join-Path $del 'sub'))
# 守る対象はフックの置き場所で決まるので、試し用のリポジトリに写して動かす
$delHooks = Join-Path $del '.claude\hooks'
[void](New-Item -ItemType Directory -Force $delHooks)
Copy-Item (Join-Path $PSScriptRoot 'block-unmerged-branch-delete.ps1'), (Join-Path $PSScriptRoot 'split-command.ps1') $delHooks
$d = Join-Path $delHooks 'block-unmerged-branch-delete.ps1'
Test-Hook $d $del pass 'git branch -d merged'
Test-Hook $d $del pass 'git branch -d same'
Test-Hook $d $del block 'git branch -d feature/open'
Test-Hook $d $del block 'git branch -d extra'
# 消す指定の、いろいろな書き方
Test-Hook $d $del block 'git branch -D feature/open'
Test-Hook $d $del block 'git branch --delete --force feature/open'
Test-Hook $d $del block 'git branch --del feature/open'
Test-Hook $d $del block 'git branch -qD feature/open'
Test-Hook $d $del block 'git branch feature/open -D'
Test-Hook $d $del block 'git branch -D -- feature/open'
Test-Hook $d $del block 'git.exe branch -D "feature/open"'
Test-Hook $d $del block 'git -c color.ui=false branch -D feature/open'
Test-Hook $d $del block 'git branch -D feature/open 2>&1'
Test-Hook $d $del block 'git branch -D --recurse-submodules feature/open'
Test-Hook $d $del pass 'git branch -d merged > out.txt'
Test-Hook $d $del pass 'git branch -d merged *>$null'
Test-Hook $d $del pass 'git branch -d merged # feature/open は残す'
# 複数の枝は、1 つでもマージ前なら止める
Test-Hook $d $del block 'git branch -d merged feature/open'
Test-Hook $d $del pass 'git branch -d merged same'
# ほかの命令とつないだ時
Test-Hook $d $del block 'gh pr view 1 --json state && git branch -d feature/open'
Test-Hook $d $del block 'if ($?) { git branch -d feature/open }'
Test-Hook $d $del block "git switch main`ngit branch -d feature/open"
# 名前を読み取れない時は止める
Test-Hook $d $del block 'git branch -D $b'
Test-Hook $d $del block 'git branch -D $(git branch --show-current)'
Test-Hook $d $del block 'git branch -D @{-1}'
Test-Hook $d $del block 'git branch -D -'
# 消さない命令、無い枝、GitHub 側の枝、文章の中の命令は対象外
Test-Hook $d $del pass 'git branch -a'
Test-Hook $d $del pass 'git branch feature/new-d'
Test-Hook $d $del pass 'git branch -d no-such-branch'
Test-Hook $d $del pass 'git branch -dr origin/feature/open'
Test-Hook $d $del pass 'git push origin --delete feature/open'
Test-Hook $d $del pass 'git commit -m "git branch -D feature/open を止める"'
Test-Hook $d $del pass 'npm run lint'
# 場所を移った時・指定した時は、その場所の枝を調べる。別のリポジトリは対象外
Test-Hook $d (Join-Path $del 'sub') block 'git branch -D feature/open'
Test-Hook $d $del block 'cd sub && git branch -D feature/open'
Test-Hook $d $del block 'git -C sub branch -D feature/open'
$delTree = Join-Path $base 'delete-tree'
git -C $del worktree add -q --detach $delTree main
Test-Hook $d $del block "git -C '$delTree' branch -D feature/open"
# 今いる場所が別のリポジトリでも、このアプリの枝なら止める
$other = Join-Path $base 'delete-other'
git clone -q $del $other
git -C $other branch -q feature/open origin/feature/open
Test-Hook $d $other block "cd '$del' && git branch -D feature/open"
Test-Hook $d $other block "git -C '$del' branch -D feature/open"
Test-Hook $d $other pass 'git branch -D feature/open'
Test-Hook $d $del pass "cd '$other' && git branch -D feature/open"
# origin/main が無くて調べられない時は止める
git @git update-ref -d refs/remotes/origin/main
Test-Hook $d $del block 'git branch -d merged'
Test-Hook $d $del block '' 'not json'

Remove-Item -LiteralPath $base -Recurse -Force
"失敗: $script:failed 件"
if ($script:failed -gt 0) { exit 1 }
