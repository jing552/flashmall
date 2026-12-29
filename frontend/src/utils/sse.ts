export type SseEventHandler = (event: string, payload: unknown) => void

export interface SseStreamOptions {
  signal?: AbortSignal
  onEvent: SseEventHandler
}

function parseBlock(block: string, onEvent: SseEventHandler): void {
  let eventName = 'message'
  const dataLines: string[] = []
  for (const rawLine of block.split('\n')) {
    const line = rawLine.replace(/\r$/, '')
    if (!line || line.startsWith(':')) continue
    if (line.startsWith('event:')) {
      eventName = line.slice(6).trim() || 'message'
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice(5).replace(/^ /, ''))
    }
  }
  if (dataLines.length === 0) return
  const raw = dataLines.join('\n')
  let payload: unknown = raw
  try {
    payload = JSON.parse(raw)
  } catch {
    // 非 JSON 数据按原始文本交给调用方
  }
  onEvent(eventName, payload)
}

export async function readSseStream(
  body: ReadableStream<Uint8Array>,
  options: SseStreamOptions,
): Promise<void> {
  const reader = body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  try {
    while (true) {
      if (options.signal?.aborted) return
      const { value, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      buffer = buffer.replace(/\r\n/g, '\n')
      let boundary = buffer.indexOf('\n\n')
      while (boundary !== -1) {
        const block = buffer.slice(0, boundary)
        buffer = buffer.slice(boundary + 2)
        if (block.trim()) parseBlock(block, options.onEvent)
        boundary = buffer.indexOf('\n\n')
      }
    }
    buffer += decoder.decode()
    if (buffer.trim()) parseBlock(buffer, options.onEvent)
  } finally {
    reader.releaseLock()
  }
}
