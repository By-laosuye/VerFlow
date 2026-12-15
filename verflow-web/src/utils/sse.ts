/**
 * text/event-stream 响应读取工具。
 *
 * 只能用 fetch 读取：EventSource 无法自定义请求头，而本项目登录态放在 Authorization 里，
 * 必须手动解析响应流。执行日志与消息推送共用本工具，避免各写一套分帧逻辑。
 *
 * @author laosuye
 */

/** 单个事件的回调集合。 */
export interface SseStreamHandlers {
  /** 收到一个完整事件帧；event 为事件名，未声明时按协议默认为 message。 */
  onFrame: (event: string, data: string) => void
  /** 收到注释行（服务端心跳），仅说明连接仍存活，不含业务数据。 */
  onComment?: () => void
}

/**
 * 逐帧读取 SSE 响应，读到流结束才返回。
 * 网络中断会抛出异常，由调用方决定重连策略。
 */
export async function readSseStream(response: Response, handlers: SseStreamHandlers): Promise<void> {
  if (!response.body) throw new Error('当前浏览器不支持流式响应')
  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  for (;;) {
    const { value, done } = await reader.read()
    if (done) break
    // stream: true 保证多字节字符被截断在两块之间时也能正确还原
    buffer += decoder.decode(value, { stream: true })
    let boundary = buffer.indexOf('\n\n')
    while (boundary >= 0) {
      dispatchFrame(buffer.slice(0, boundary), handlers)
      buffer = buffer.slice(boundary + 2)
      boundary = buffer.indexOf('\n\n')
    }
  }
}

/**
 * 解析单个事件帧并分发。
 * 协议允许一个事件带多行 data，按换行拼接；只有注释行的帧不进业务回调。
 */
function dispatchFrame(frame: string, handlers: SseStreamHandlers): void {
  let event = 'message'
  const data: string[] = []
  for (const line of frame.split('\n')) {
    if (line.startsWith(':')) {
      handlers.onComment?.()
      continue
    }
    if (!line) continue
    if (line.startsWith('event:')) {
      event = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      // 协议规定冒号后有一个可选的空格，不属于数据内容
      data.push(line.slice(5).replace(/^ /, ''))
    }
  }
  if (data.length === 0) return
  handlers.onFrame(event, data.join('\n'))
}
