# コミット・プッシュ・PR の作成のうち、2 種類以上を 1 回の命令につないだら止めるフック。
# 1 つずつ結果を確かめてから、次へ進むため。同じ種類が 2 回並ぶだけなら通す。
# 止められない書き方もある: 別のスクリプトの中や、bash -c "…" の中に書いた命令。
# 終了コード 2 で止める。このフック自体が失敗したときも止める。
# このファイルは BOM 付きの UTF-8 で保存する（無いと、Windows PowerShell が日本語を読み違えて動かない）。
$ErrorActionPreference = 'Stop'

function Stop-Command([string]$Message) {
    [Console]::Error.WriteLine($Message)
    exit 2
}

try {
    [Console]::InputEncoding = [System.Text.Encoding]::UTF8
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
    . "$PSScriptRoot\split-command.ps1"

    $data = [Console]::In.ReadToEnd() | ConvertFrom-Json
    $command = $data.tool_input.command
    if (-not $command) { exit 0 }

    $found = New-Object System.Collections.ArrayList
    foreach ($segment in (Split-Command $command)) {
        $w = @(Get-CommandWords $segment.Words)
        if ($w.Count -lt 2) { continue }
        $kind = $null

        if ($w[0] -match '(^|[\\/])git(\.exe)?$') {
            # git の直後のオプション（-C 場所、-c 設定 など）を読み飛ばして、サブコマンドを探す
            $i = 1
            while ($i -lt $w.Count -and $w[$i].StartsWith('-')) {
                if ($w[$i] -cmatch '^(-C|-c|--git-dir|--work-tree|--namespace)$') { $i += 2 } else { $i += 1 }
            }
            if ($i -lt $w.Count) {
                if ($w[$i] -eq 'commit') { $kind = 'コミット' }
                elseif ($w[$i] -eq 'push') { $kind = 'プッシュ' }
            }
        } elseif ($w[0] -match '(^|[\\/])gh(\.exe)?$' -and $w.Count -ge 3 -and $w[1] -eq 'pr' -and $w[2] -match '^(create|new)$') {
            $kind = 'PR の作成'
        }

        if ($kind -and -not $found.Contains($kind)) { [void]$found.Add($kind) }
    }

    if ($found.Count -ge 2) {
        Stop-Command "$($found -join '・') が 1 回の命令につながっています。1 つずつ実行し、結果を確かめてから次へ進んでください。"
    }
    exit 0
} catch {
    Stop-Command "block-chained-publish.ps1 が失敗したため、安全のために止めました: $($_.Exception.Message)"
}
