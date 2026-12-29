// 只有本模块处理网络。浏览器永远只连接同源服务，不跟随重定向携带凭据。
export class RequestError extends Error {
  constructor(code, message, status = 0) {
    super(message)
    this.code = code
    this.status = status
  }

  get uncertain() {
    return this.status === 0 || this.status >= 500
  }
}

export async function request(path, { text, key, token, signal } = {}) {
  const headers = { Accept: 'application/json' }
  if (text !== undefined) headers['Content-Type'] = 'application/json'
  if (key) headers['Idempotency-Key'] = key
  if (token) headers.Authorization = 'Bearer ' + token
  let response, data
  try {
    response = await fetch(path, {
      method: text === undefined ? 'GET' : 'POST', headers,
      body: text === undefined ? undefined : JSON.stringify({ command: text }),
      mode: 'same-origin', redirect: 'error', cache: 'no-store',
      signal: signal ?? AbortSignal.timeout(15000)
    })
    data = await response.json()
  } catch {
    throw new RequestError('NETWORK', '连接中断或响应无法读取，请检查工厂服务。')
  }
  if (!response.ok) {
    if (!data?.code) throw new RequestError('PROTOCOL', '服务未返回可识别的业务结果。')
    throw new RequestError(data.code, data.message, response.status)
  }
  return data
}

export async function command(text, options = {}) {
  const data = await request('/commands', { ...options, text })
  if (typeof data?.result !== 'string' || data.code !== null || data.message !== null) {
    throw new RequestError('PROTOCOL', '服务未返回可识别的业务结果。')
  }
  return data.result
}
