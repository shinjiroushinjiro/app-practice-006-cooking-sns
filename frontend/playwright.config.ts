import { randomBytes } from 'node:crypto'
import { defineConfig } from '@playwright/test'

// 使い捨ての DB のパスワード。ファイルに書かず、動かすたびに作る。ここから起動する物は、全部この値を受け取る
process.env.E2E_DB_PASSWORD ??= randomBytes(16).toString('hex')
process.env.E2E_APP_DB_PASSWORD ??= randomBytes(16).toString('hex')

/** 通しのテスト（npm run e2e）。先に Docker を起動し、いつもの DB・API・画面は止めておく */
export default defineConfig({
  testDir: 'e2e',
  globalSetup: './e2e/global-setup.ts',
  // CI で test.only を消し忘れたら失敗にする
  forbidOnly: !!process.env.CI,
  // 不安定なテストを見逃さないように、失敗してもやり直さない
  retries: 0,
  workers: 1,
  reporter: 'list',
  use: {
    baseURL: 'http://127.0.0.1:5173',
    // 新しくブラウザーを取得せず、元から入っている物を使う（CI は Chrome、手元の Windows は Edge）
    channel: process.env.CI ? 'chrome' : 'msedge',
    viewport: { width: 375, height: 812 },
    locale: 'ja-JP',
    timezoneId: 'Asia/Tokyo',
    screenshot: 'only-on-failure',
    // ボタンなどが見つからない時に、長く待たずに失敗させる
    actionTimeout: 10_000,
  },
  // すでに動いている物は使わない（いつもの DB につながった API に、書き込まないため）
  webServer: [
    {
      command: 'node e2e/start-api.ts',
      // ログインしていないので 401 が返る。返れば、起動が終わっている
      url: 'http://127.0.0.1:8080/api/me',
      reuseExistingServer: false,
      timeout: 180_000,
    },
    { command: 'npm run dev', url: 'http://127.0.0.1:5173', reuseExistingServer: false },
  ],
})
