# コードを変えたのに、品質の記録（docs/quality-review.md）を変えていない PR の作成を止めるフック。
# 見るのは、origin/main から分かれた後のコミット。記録の中身が正しいかまでは分からない。
# 止められない書き方もある: ブラウザーで作る PR、gh api で直接作る PR、変数に入れて渡す命令、
# gh pr -R … create のように create より前に指定を書く PR、
# GitHub で名前を変えた後、手元の origin が古い名前のままで、--repo に新しい名前を書く PR。
# 終了コード 2 で止める。このフック自体が失敗したときも止める。
# このファイルは BOM 付きの UTF-8 で保存する（無いと、Windows PowerShell が日本語を読み違えて動かない）。
$ErrorActionPreference = 'Stop'

$record = 'docs/quality-review.md'
$codePattern = '^(frontend/|backend/|docker-compose\.yml$|\.github/workflows/)'

function Stop-Command([string]$Message) {
    [Console]::Error.WriteLine($Message)
    exit 2
}

function Get-GitLines([string]$Folder, [string[]]$Arguments) {
    $ErrorActionPreference = 'SilentlyContinue'
    return @(& git -C $Folder -c core.quotepath=false @Arguments 2>$null)
}

# URL や「github.com/持ち主/名前」から「持ち主/名前」を取り出す。読み取れなければ空
function Get-RepoName([string]$Text) {
    if ($Text -match '^(?:.*[/:@])?([\w.-]+/[\w.-]+?)(?:\.git)?/?$') { return $Matches[1] }
    return ''
}

try {
    [Console]::InputEncoding = [System.Text.Encoding]::UTF8
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
    . "$PSScriptRoot\split-command.ps1"

    $data = [Console]::In.ReadToEnd() | ConvertFrom-Json
    $command = $data.tool_input.command
    if (-not $command) { exit 0 }
    $dir = $data.cwd
    if (-not $dir) { $dir = (Get-Location).Path }
    $projectRoot = Get-GitLines $dir @('rev-parse', '--show-toplevel') | Select-Object -First 1

    # 空の値（--body "" など）は、分ける時に消えて次の指定とずれる。空白 1 文字に変えて残す
    $command = $command -replace '(?<=[\s=])(""|'''')(?=\s|$)', '" "'

    foreach ($segment in (Split-Command $command)) {
        $w = @(Get-CommandWords $segment.Words)
        if ($w.Count -eq 0) { continue }

        # cd で場所が変わったら覚えておく
        if ($w[0] -match '^(cd|pushd|Set-Location|sl)$') {
            $path = $w | Select-Object -Skip 1 | Where-Object { $_ -notmatch '^-' } | Select-Object -First 1
            if ($path) {
                $t = $path -replace '^/([a-zA-Z])(?=/|$)', '$1:'
                if (-not [System.IO.Path]::IsPathRooted($t)) { $t = Join-Path $dir $t }
                if (Test-Path -LiteralPath $t -PathType Container) { $dir = $t }
            }
            continue
        }

        # gh pr create（new は同じ意味の別名）だけを調べる
        if ($w[0] -notmatch '(^|[\\/])gh(\.exe)?$' -or $w.Count -lt 3) { continue }
        if ($w[1] -ne 'pr' -or $w[2] -notmatch '^(create|new)$') { continue }

        # --head（調べる枝）と --repo（PR を作る先）を読む。題名と本文の中の文字は、指定とみなさない
        $head = 'HEAD'
        $repo = ''
        for ($i = 3; $i -lt $w.Count; $i++) {
            if ($w[$i] -cmatch '^(--title|-t|--body|-b)$') { $i++ }
            elseif ($w[$i] -cmatch '^(--head|-H)$' -and $i + 1 -lt $w.Count) { $i++; $head = $w[$i] }
            elseif ($w[$i] -cmatch '^--head=(.+)$') { $head = $Matches[1] }
            elseif ($w[$i] -cmatch '^(--repo|-R)$' -and $i + 1 -lt $w.Count) { $i++; $repo = $w[$i] }
            elseif ($w[$i] -cmatch '^(?:--repo=|-R=?)(.+)$') { $repo = $Matches[1] }
        }
        $head = $head -replace '^[^:]+:', ''

        # 守る対象は、このプロジェクトのリポジトリだけ
        if ($repo) {
            # 「持ち主/名前」が両方とも読めて、違う時だけ対象外。読めない時は、このプロジェクトとして調べる
            $wanted = Get-RepoName $repo
            $own = Get-RepoName (Get-GitLines $projectRoot @('remote', 'get-url', 'origin') | Select-Object -First 1)
            if ($wanted -and $own -and ($wanted -ine $own)) { continue }
            # 今いる場所が同じリポジトリ（別の作業フォルダーなど）なら、そこの枝を調べる
            $here = Get-RepoName (Get-GitLines $dir @('remote', 'get-url', 'origin') | Select-Object -First 1)
            if (-not $own -or $here -ine $own) { $dir = $projectRoot }
        } else {
            $targetRoot = Get-GitLines $dir @('rev-parse', '--show-toplevel') | Select-Object -First 1
            if ($projectRoot -and $targetRoot -and ($projectRoot -ine $targetRoot)) { continue }
        }

        # 消しただけの記録は「書いた」と数えない。移動は、消した物と足した物に分けて見る
        $range = "origin/main...$head"
        $changed = Get-GitLines $dir @('diff', '--name-only', '--no-renames', $range, '--')
        if ($LASTEXITCODE -ne 0) {
            Stop-Command "変わったファイルを調べられないため、安全のために PR の作成を止めました（$range）。git fetch をして、枝の名前を確かめてください。"
        }
        $written = Get-GitLines $dir @('diff', '--name-only', '--no-renames', '--diff-filter=d', $range, '--', ":(top)$record")
        if ($LASTEXITCODE -ne 0) { Stop-Command '品質の記録を調べられないため、安全のために PR の作成を止めました。' }

        $code = @($changed | Where-Object { $_ -cmatch $codePattern })
        if ($code.Count -gt 0 -and @($written).Count -eq 0) {
            Stop-Command "コードを変えていますが（$($code.Count) 件。例: $($code[0])）、$record に記録がありません。確かめたことと残りを書き、コミットしてから PR を作ってください（CLAUDE.md 参照）。"
        }
    }
    exit 0
} catch {
    Stop-Command "require-quality-record.ps1 が失敗したため、安全のために止めました: $($_.Exception.Message)"
}
