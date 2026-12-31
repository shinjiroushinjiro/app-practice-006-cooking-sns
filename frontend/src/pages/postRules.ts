import type { PostInput } from '../api/posts.ts'

export const DISH_MAX = 50
export const BODY_MAX = 500

export type PostErrors = Partial<Record<keyof PostInput, string>>

/** 送る形にする。前後の空白を除く */
export function trimPost(input: PostInput): PostInput {
  return { dishName: input.dishName.trim(), body: input.body.trim() }
}

/** 文字数は、API と同じく code point で数える（絵文字 1 つは 1 文字） */
export function remaining(value: string, max: number) {
  const left = max - [...value.trim()].length
  return left >= 0
    ? { hint: `あと ${left} 文字`, over: false }
    : { hint: `${-left} 文字多いです。短くしてください`, over: true }
}

/** 前後の空白を除いた物を渡す */
export function checkPost(input: PostInput): PostErrors {
  const errors: PostErrors = {}
  if (input.dishName === '') errors.dishName = '料理名を入れてください'
  else if ([...input.dishName].length > DISH_MAX) errors.dishName = `料理名は ${DISH_MAX} 文字までです`
  else if (/\p{Cc}/u.test(input.dishName)) errors.dishName = '料理名に、使えない文字が入っています'
  if (input.body === '') errors.body = '感想を入れてください'
  else if ([...input.body].length > BODY_MAX) errors.body = `感想は ${BODY_MAX} 文字までです`
  return errors
}
