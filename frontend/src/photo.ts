/** 送る前の写真の、長い方の長さの上限（px）。アイコンは、一覧に何人分も並ぶので軽くする */
export const PHOTO_SIDE = 1600
export const ICON_SIDE = 800
const MAX_BYTES = 5 * 1024 * 1024
const QUALITY = 0.85

export type ShrinkResult = { ok: true; blob: Blob } | { ok: false; message: string }

/** 選んだ写真を、長い方が maxSide までの JPEG にする。向きは正しくなり、撮った場所の情報は消える。 */
export async function shrink(file: File, maxSide: number): Promise<ShrinkResult> {
  if (file.type !== 'image/jpeg' && file.type !== 'image/png') {
    return { ok: false, message: 'JPEG か PNG の写真を選んでください' }
  }
  const failed = { ok: false, message: 'この写真は使えませんでした。別の写真を選んでください' } as const
  try {
    const image = await createImageBitmap(file, { imageOrientation: 'from-image' })
    // 小さい写真は、引き伸ばさない
    const scale = Math.min(1, maxSide / Math.max(image.width, image.height))
    const canvas = document.createElement('canvas')
    canvas.width = Math.round(image.width * scale)
    canvas.height = Math.round(image.height * scale)
    const context = canvas.getContext('2d')
    if (!context) {
      return failed
    }
    // PNG の透明な所は白
    context.fillStyle = '#fff'
    context.fillRect(0, 0, canvas.width, canvas.height)
    context.drawImage(image, 0, 0, canvas.width, canvas.height)
    image.close()
    const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, 'image/jpeg', QUALITY))
    if (!blob) {
      return failed
    }
    return blob.size > MAX_BYTES
      ? { ok: false, message: 'この写真は大きすぎます。別の写真を選んでください' }
      : { ok: true, blob }
  } catch {
    return failed
  }
}
