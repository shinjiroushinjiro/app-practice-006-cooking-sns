// 使い捨ての DB を起動してから、API を起動する（playwright.config.ts から呼ばれる）
import { startApi, startDb } from './api.ts'

startDb()
startApi()
