// 通しのテストで使う、使い捨ての DB と API の動かし方
import { execFileSync, spawn } from 'node:child_process'
import { randomBytes } from 'node:crypto'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../../', import.meta.url))
const gradlew = process.platform === 'win32' ? '.\\gradlew.bat' : './gradlew'

/** 手元の .env より、ここの値が優先される。いつもの DB・写真・ログには触らない */
const env = {
  ...process.env,
  SPRING_DATASOURCE_URL: 'jdbc:postgresql://127.0.0.1:5432/hinata_e2e',
  DB_USER: 'e2e',
  DB_PASSWORD: process.env.E2E_DB_PASSWORD,
  APP_DB_PASSWORD: process.env.E2E_APP_DB_PASSWORD,
  TOKEN_KEY: randomBytes(32).toString('base64'),
  PHOTO_DIR: 'build/e2e/uploads',
  LOGGING_FILE_NAME: 'build/e2e/app.log',
}

function compose(...args: string[]) {
  execFileSync('docker', ['compose', '-f', 'docker-compose.e2e.yml', ...args], { cwd: root, stdio: 'inherit' })
}

function bootRun(options = '') {
  return spawn(`${gradlew} -q --console=plain bootRun ${options}`, {
    cwd: `${root}backend`,
    env,
    // Windows の .bat は、shell を通さないと動かない
    shell: true,
    stdio: ['ignore', 'pipe', 'inherit'],
  })
}

export function startDb() {
  stopDb() // 前の回が途中で止まって残った物を消し、いつも空から始める
  try {
    compose('up', '-d', '--wait')
  } catch {
    stopDb()
    throw new Error('テスト用の DB を起動できません。いつもの DB が動いていたら、docker compose stop で止めてください')
  }
}

export function stopDb() {
  compose('down')
}

export function startApi() {
  const api = bootRun()
  api.stdout.pipe(process.stdout)
  // 起動に失敗した時は、テストの後の片付けが動かないので、ここで DB を消す
  api.on('exit', (code) => {
    stopDb()
    process.exit(code ?? 1)
  })
}

/** 本物と同じコマンドで、招待コードを 1 つ作る */
export async function createInviteCode(): Promise<string> {
  let output = ''
  const command = bootRun('--args=--spring.profiles.active=invite-code')
  command.stdout.on('data', (part) => (output += part))
  await new Promise((resolve) => command.on('close', resolve))
  const code = /招待コード: (\S+)/.exec(output)?.[1]
  if (!code) throw new Error('招待コードを作れませんでした')
  return code
}
