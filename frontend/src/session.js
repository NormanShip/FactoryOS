import { command } from './http.js'

// 一次意图绑定一个不可变请求。调用方只有在结果未知且服务器支持持久幂等时才保留重试入口。
export function prepareRequest(mode, text) {
  const reliable = ['reliable-mysql', 'governed-mysql'].includes(mode)
  return Object.freeze({ text, key: reliable ? crypto.randomUUID() : undefined })
}

export async function sendRequest(request, token) {
  return command(request.text, { key: request.key, token })
}
