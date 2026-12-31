// テストの前に 1 回だけ動く。返した関数は、全部のテストの後に動く
import { createInviteCode, stopDb } from './api.ts'

export default async function setup() {
  process.env.E2E_INVITE_CODE = await createInviteCode()
  return stopDb
}
