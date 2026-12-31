# マージが済んでいない手元の枝を、git branch で消すのを止めるフック。
# 枝の最後のコミットが、手元に取り込んだ GitHub の main（origin/main）に入っていなければ止める。
# 命令を動かす前に調べるので、main を最新にする命令（git fetch など）とは分けて動かす。
# 止めない物: GitHub 側の枝の削除、別のリポジトリの枝、xargs など git から始まらない書き方。
# 「Squash and merge」でマージした枝は、マージ済みでも止まる（コミットが main に入らないため）。
# 終了コード 2 で止める。このフック自体が失敗したときも止める。
# このファイルは BOM 付きの UTF-8 で保存する（無いと、Windows PowerShell が日本語を読み違えて動かない）。
$ErrorActionPreference = 'Stop'

function Stop-Command([string]$Message) {
    [Console]::Error.WriteLine($Message)
    exit 2
}

function Get-GitLines([string]$Folder, [string[]]$Arguments) {
    $ErrorActionPreference = 'SilentlyContinue'
    return @(& git -C $Folder @Arguments 2>$null)
}

# 移った先のフォルダー。読み取れない時は、元の場所のまま
function Resolve-Folder([string]$Current, [string]$Path) {
    $t = $Path -replace '^(~|\$HOME|\$env:USERPROFILE)(?=[\\/]|$)', $HOME.Replace('$', '$$')
    $t = $t -replace '^/([a-zA-Z])(?=/|$)', '$1:'
    if (-not [System.IO.Path]::IsPathRooted($t)) { $t = Join-Path $Current $t }
    if (Test-Path -LiteralPath $t -PathType Container) { return $t }
    return $Current
}

# リポジトリの本体の場所。同じリポジトリの別の作業フォルダーでは、同じ値になる
function Get-RepoFolder([string]$Folder) {
    return Get-GitLines $Folder @('rev-parse', '--path-format=absolute', '--git-common-dir') | Select-Object -First 1
}

try {
    [Console]::InputEncoding = [System.Text.Encoding]::UTF8
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
    . "$PSScriptRoot\split-command.ps1"

    $data = [Console]::In.ReadToEnd() | ConvertFrom-Json
    $command = $data.tool_input.command
    if (-not $command -or $command -notmatch 'branch') { exit 0 }
    $dir = $data.cwd
    if (-not $dir) { $dir = (Get-Location).Path }
    # 守る対象は、このフックを置いたリポジトリ。今いる場所で決めると、別の場所から消す時に守れない
    $projectRepo = Get-RepoFolder $PSScriptRoot

    foreach ($segment in (Split-Command $command)) {
        $w = @(Get-CommandWords $segment.Words)
        if ($w.Count -lt 2) { continue }

        # cd で場所が変わったら覚えておく
        if ($w[0] -match '^(cd|pushd|Set-Location|sl)$') {
            $path = $w | Select-Object -Skip 1 | Where-Object { $_ -notmatch '^-' } | Select-Object -First 1
            if ($path) { $dir = Resolve-Folder $dir $path }
            continue
        }
        if ($w[0] -notmatch '(^|[\\/])git(\.exe)?$') { continue }

        # git と branch の間の指定を飛ばす。-C は、調べる場所を変える
        $folder = $dir
        $i = 1
        while ($i -lt $w.Count -and $w[$i] -match '^-') {
            if ($w[$i] -ceq '-C' -and $i + 1 -lt $w.Count) { $folder = Resolve-Folder $folder $w[$i + 1] }
            if ($w[$i] -cmatch '^(-C|-c|--git-dir|--work-tree|--namespace)$') { $i++ }
            $i++
        }
        if ($i -ge $w.Count -or $w[$i] -ne 'branch') { continue }

        # 消す指定（-d・-D・--delete と、-qD のようにまとめた形、--del のように縮めた形）と、枝の名前を読む
        $delete = $false
        $remote = $false
        $names = @()
        for ($i++; $i -lt $w.Count; $i++) {
            # 後ろのコメントと、出力の行き先（2>/dev/null や *>$null）は、枝の名前ではない
            if ($w[$i] -match '^#') { break }
            elseif ($w[$i] -match '^[\d*]?>+$') { $i++ }
            elseif ($w[$i] -match '^[\d*]?>') { continue }
            elseif ($w[$i] -match '^--d(e(l(e(te?)?)?)?)?$') { $delete = $true }
            elseif ($w[$i] -match '^--rem') { $remote = $true }
            elseif ($w[$i] -match '^-[a-z]+$') {
                if ($w[$i] -match 'd') { $delete = $true }
                if ($w[$i] -cmatch 'r') { $remote = $true }
            }
            elseif ($w[$i] -notmatch '^--') { $names += $w[$i] }
        }
        # -r は、GitHub の枝の写しを手元から消すだけなので対象外
        if (-not $delete -or $remote) { continue }

        # 守る対象は、このプロジェクトのリポジトリだけ
        $repo = Get-RepoFolder $folder
        if ($projectRepo -and $repo -and $repo -ine $projectRepo) { continue }

        foreach ($name in $names) {
            if ($name -match '[$`]' -or $name -match '^(-|@.*)$') {
                Stop-Command "消す枝の名前を読み取れないため、止めました（$name）。変数や省略を使わず、枝の名前をそのまま書いてください。"
            }
            [void](Get-GitLines $folder @('rev-parse', '--verify', '--quiet', "refs/heads/$name"))
            # 無い枝は、git が自分で断る
            if ($LASTEXITCODE -ne 0) { continue }
            [void](Get-GitLines $folder @('merge-base', '--is-ancestor', "refs/heads/$name", 'refs/remotes/origin/main'))
            if ($LASTEXITCODE -eq 1) {
                Stop-Command "枝「$name」には、GitHub の main に入っていないコミットがあるため、削除を止めました。PR が MERGED かを確かめてください。マージ済みなら、先に git fetch --prune を別の命令で動かし、その後に枝を消してください（CLAUDE.md の「片付け」参照）。"
            }
            if ($LASTEXITCODE -ne 0) {
                Stop-Command "枝「$name」がマージ済みかを調べられないため、削除を止めました（origin/main が無いなど）。git fetch をしてから、もう一度試してください。"
            }
        }
    }
    exit 0
} catch {
    Stop-Command "block-unmerged-branch-delete.ps1 が失敗したため、安全のために止めました: $($_.Exception.Message)"
}
