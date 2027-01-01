// 大事な流れだけの、通しのテスト（要件定義書の 9 章）。人の名前は、全部架空
import { randomBytes } from 'node:crypto'
import { expect, test, type Page } from '@playwright/test'

/** 架空の人のパスワード。ファイルに書かず、動かすたびに作る */
const password = randomBytes(12).toString('hex')

async function register(page: Page, name: string, loginId: string) {
  await page.goto('/login')
  await page.getByRole('button', { name: 'はじめての人は登録へ' }).click()
  await page.getByLabel('招待コード').fill(process.env.E2E_INVITE_CODE ?? '')
  await page.getByLabel('名前').fill(name)
  await page.getByLabel('ログイン ID').fill(loginId)
  await page.getByLabel('パスワード', { exact: true }).fill(password)
  await page.getByRole('button', { name: '登録する' }).click()
  await expect(page.getByRole('heading', { name: 'みんな' })).toBeVisible()
}

async function post(page: Page, dishName: string) {
  await page.getByRole('button', { name: '写真を載せる' }).click()
  // 写真のファイルを置かずに済むように、今の画面を写した画像を使う
  const photo = { name: 'photo.png', mimeType: 'image/png', buffer: await page.screenshot() }
  await page.locator('input[type=file]').setInputFiles(photo)
  await expect(page.getByAltText('選んだ写真 1')).toBeVisible()
  await page.getByLabel('料理名').fill(dishName)
  await page.getByLabel('感想').fill('通しのテストの投稿です')
  await page.getByRole('button', { name: '掲載する' }).click()
  await expect(page.getByText('掲載しました')).toBeVisible()
}

/** 上の自分のアイコンを押す。投稿にある「直す・消すは自分のページで」と混ざらないように、名前の終わりまで見る */
async function openMyPage(page: Page) {
  await page.getByRole('button', { name: /自分のページ$/ }).click()
}

function card(page: Page, dishName: string) {
  return page.getByRole('article').filter({ has: page.getByRole('heading', { name: dishName, exact: true }) })
}

test('招待コードで登録して、ログアウトし、ログインし直せる', async ({ page }) => {
  await register(page, 'はる（架空）', 'e2eharu')

  await openMyPage(page)
  await page.getByRole('button', { name: 'ログアウト' }).click()
  await page.getByRole('dialog').getByRole('button', { name: 'ログアウトする' }).click()

  await page.getByLabel('ログイン ID').fill('e2eharu')
  await page.getByLabel('パスワード', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'ログインする' }).click()
  await openMyPage(page)
  await expect(page.getByText('はる（架空）', { exact: true })).toBeVisible()
})

test('写真を投稿し、別の人が見て「応援」を押すと、投稿した人にだけ人数が、両方に応援の数が見える', async ({
  page,
  browser,
}) => {
  await register(page, 'なつ（架空）', 'e2enatsu')
  await post(page, '通しのカレー')
  await expect(card(page, '通しのカレー')).toBeVisible()
  await expect(page.getByText('人が見ました')).toHaveCount(0)

  // 別の人は、ログインが混ざらないように、別のブラウザーの入れ物で開く
  const other = await browser.newContext()
  const otherPage = await other.newPage()
  const viewed = otherPage.waitForResponse((response) => response.url().endsWith('/view') && response.ok())
  await register(otherPage, 'あき（架空）', 'e2eaki')
  await viewed
  const seen = card(otherPage, '通しのカレー')
  // 写真は、枠だけでなく、中身が読めたことまで見る
  await expect
    .poll(() => seen.getByAltText('通しのカレーの写真 1').evaluate((image: HTMLImageElement) => image.naturalWidth))
    .toBeGreaterThan(0)
  const saved = otherPage.waitForResponse((response) => response.url().includes('/stamps') && response.ok())
  await seen.getByRole('button', { name: '応援 0' }).click()
  await saved
  await otherPage.reload()
  await expect(seen).toBeVisible()
  await expect(otherPage.getByText('人が見ました')).toHaveCount(0)
  await other.close()

  await page.reload()
  const cheer = card(page, '通しのカレー').getByRole('button', { name: '応援 1' })
  await expect(cheer).toHaveAttribute('aria-pressed', 'false')
  await expect(card(page, '通しのカレー').getByText('1人が見ました')).toBeVisible()
})

test('自分の投稿を消すと、読み直しても出ない',async ({ page }) => {
  await register(page, 'ふゆ（架空）', 'e2efuyu')
  await post(page, '残すスープ')
  await post(page, '失敗したサラダ')

  await openMyPage(page)
  await card(page, '失敗したサラダ').getByRole('button', { name: '消す' }).click()
  await page.getByRole('dialog').getByRole('button', { name: '消す', exact: true }).click()
  await expect(page.getByText('「失敗したサラダ」を消しました')).toBeVisible()

  await page.goto('/')
  // 残した方が出てから見る（読み込む前の、何も無い画面で成功しないように）
  await expect(card(page, '残すスープ')).toBeVisible()
  await expect(card(page, '失敗したサラダ')).toHaveCount(0)
})
