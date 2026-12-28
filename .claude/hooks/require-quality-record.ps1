# コードを変えたのに、品質の記録（docs/quality-review.md）を変えていない PR の作成を止めるフック。
# 見るのは、origin/main から分かれた後のコミット。記録の中身が正しいかまでは分からない。
# 止められない書き方もある: ブラウザーで作る PR、gh api で直接作る PR、変数に入れて渡す命令。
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

        # 守る対象は、このプロジェクトのリポジトリだけ
        $targetRoot = Get-GitLines $dir @('rev-parse', '--show-toplevel') | Select-Object -First 1
        if ($projectRoot -and $targetRoot -and ($projectRoot -ine $targetRoot)) { continue }

        # --head で別の枝を指定した時は、その枝を調べる
        $head = 'HEAD'
        for ($i = 3; $i -lt $w.Count; $i++) {
            if ($w[$i] -cmatch '^(--head|-H)$' -and $i + 1 -lt $w.Count) { $head = $w[$i + 1] }
            elseif ($w[$i] -cmatch '^--head=(.+)$') { $head = $Matches[1] }
        }
        $head = $head -replace '^[^:]+:', ''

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
