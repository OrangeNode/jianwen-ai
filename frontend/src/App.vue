<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import DocumentBodyEditor from './DocumentBodyEditor.vue'
import PaginatedDocumentPreview from './PaginatedDocumentPreview.vue'

const API_BASE = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api'
const REQUEST_TIMEOUT_MS = 300_000
const documentTypes = [
  '条例', '规定', '办法', '决定', '命令', '指示', '批复', '通知', '通报',
  '公告', '通告', '议案', '请示', '报告', '调查报告', '总结报告', '函', '会议纪要',
]

const document = ref(null)
const previewDocument = ref(null)
const previewStreaming = ref(false)
const previewDirty = ref(false)
const previewMode = ref('preview')
const previewPageCount = ref(0)
const paginationRendering = ref(false)
const selectedDocumentType = ref('')

const messages = ref([
  {
    role: 'assistant',
    content: '你好，我是简文。告诉我需要起草哪类公文，我会自动识别文种，也可以由你手动指定。',
  },
])
const input = ref('')
const sending = ref(false)
const downloading = ref(false)
const messageList = ref(null)
const previewCanvas = ref(null)
const paperScale = ref(1)
const activeModel = ref('正在连接')
const streamReady = ref(false)
let resizeObserver

const hasDocument = computed(() => Boolean(previewDocument.value))
const activeDocumentType = computed(() =>
  previewDocument.value?.documentType || selectedDocumentType.value || '自动识别'
)
const charCount = computed(() =>
  previewDocument.value?.body?.reduce((total, item) => total + item.text.length, 0) || 0
)

function updateDocumentField(field, value) {
  if (!previewDocument.value || previewStreaming.value) return
  previewDocument.value[field] = value
  document.value = previewDocument.value
  previewDirty.value = true
}

function updateDocumentBody(body) {
  if (!previewDocument.value || previewStreaming.value) return
  previewDocument.value.body = body
  document.value = previewDocument.value
  previewDirty.value = true
}

async function sendMessage(text = input.value) {
  const message = text.trim()
  if (!message || sending.value || !streamReady.value) return

  messages.value.push({ role: 'user', content: message })
  input.value = ''
  sending.value = true
  const assistantMessage = { role: 'assistant', thought: '', content: '', streaming: true }
  messages.value.push(assistantMessage)
  await scrollMessages()
  const controller = new AbortController()
  const timeoutId = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS)

  try {
    const response = await fetch(`${API_BASE}/chat/stream`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      signal: controller.signal,
      body: JSON.stringify({
        message,
        currentDocument: document.value,
        requestedDocumentType: selectedDocumentType.value || null,
      }),
    })
    if (!response.ok) throw new Error('服务暂时不可用')
    if (!response.body) throw new Error('浏览器不支持流式响应')

    let completed = false
    let streamError = ''
    await readEventStream(response.body, async (event, data) => {
      if (event === 'reasoning') assistantMessage.thought += data.delta
      if (event === 'content') assistantMessage.content += data.delta
      if (event === 'document') {
        previewDocument.value = data.document
        previewStreaming.value = true
        previewDirty.value = false
        previewPageCount.value = 0
        await nextPaint()
      }
      if (event === 'complete') {
        completed = true
        document.value = data.response.document
        previewDocument.value = data.response.document
        previewStreaming.value = false
        previewDirty.value = false
        previewMode.value = 'preview'
        assistantMessage.content = data.response.reply
      }
      if (event === 'error') streamError = data.message
      scrollMessages()
    })
    if (streamError) throw new Error(streamError)
    if (!completed) throw new Error('流式响应未正常结束')
  } catch (error) {
    previewDocument.value = document.value
    assistantMessage.content = error.name === 'AbortError'
      ? '内容生成超时，请检查模型服务或稍后重试。'
      : `内容生成失败：${error.message}`
    assistantMessage.error = true
  } finally {
    window.clearTimeout(timeoutId)
    assistantMessage.streaming = false
    previewStreaming.value = false
    sending.value = false
    await scrollMessages()
  }
}

async function readEventStream(stream, onEvent) {
  const reader = stream.getReader()
  const decoder = new TextDecoder()
  let buffer = ''

  while (true) {
    const { value, done } = await reader.read()
    buffer += decoder.decode(value || new Uint8Array(), { stream: !done })
    let boundary
    while ((boundary = findEventBoundary(buffer)) !== null) {
      const block = buffer.slice(0, boundary.index)
      buffer = buffer.slice(boundary.index + boundary.length)
      await parseEventBlock(block, onEvent)
    }
    if (done) break
  }
  if (buffer.trim()) await parseEventBlock(buffer, onEvent)
}

function findEventBoundary(buffer) {
  const lfIndex = buffer.indexOf('\n\n')
  const crlfIndex = buffer.indexOf('\r\n\r\n')
  if (lfIndex < 0 && crlfIndex < 0) return null
  if (crlfIndex >= 0 && (lfIndex < 0 || crlfIndex < lfIndex)) {
    return { index: crlfIndex, length: 4 }
  }
  return { index: lfIndex, length: 2 }
}

async function parseEventBlock(block, onEvent) {
  let event = 'message'
  const data = []
  for (const line of block.split(/\r?\n/)) {
    if (line.startsWith(':')) continue
    if (line.startsWith('event:')) event = line.slice(6).trim()
    if (line.startsWith('data:')) data.push(line.slice(5).trimStart())
  }
  if (data.length) await onEvent(event, JSON.parse(data.join('\n')))
}

async function downloadDocx() {
  if (downloading.value || !document.value) return
  downloading.value = true
  try {
    const response = await fetch(`${API_BASE}/documents/download`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(document.value),
    })
    if (!response.ok) throw new Error('下载失败')

    const blob = await response.blob()
    const url = URL.createObjectURL(blob)
    const anchor = window.document.createElement('a')
    anchor.href = url
    anchor.download = `${document.value.title || document.value.documentType || '公文'}.docx`
    anchor.click()
    URL.revokeObjectURL(url)
  } catch (error) {
    messages.value.push({
      role: 'assistant',
      content: 'DOCX 生成失败，请确认后端服务正常运行。',
      error: true,
    })
  } finally {
    downloading.value = false
  }
}

function handleKeydown(event) {
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()
    sendMessage()
  }
}

async function scrollMessages() {
  await nextTick()
  if (messageList.value) {
    messageList.value.scrollTop = messageList.value.scrollHeight
  }
}

async function loadStatus() {
  try {
    const response = await fetch(`${API_BASE}/status`)
    if (!response.ok) throw new Error()
    const result = await response.json()
    const protocolReady = result.streamProtocol === 'sse-v1'
    const modelReady = result.assistantMode === 'model'
    streamReady.value = protocolReady
    activeModel.value = !protocolReady
      ? '后端需重启'
      : modelReady ? result.model : result.model || '本地演示助手'
  } catch {
    streamReady.value = false
    activeModel.value = '服务未连接'
  }
}

function updatePaperScale(width) {
  const availableWidth = Math.max(320, width - 60)
  paperScale.value = Math.min(1, Math.max(0.52, availableWidth / 794))
}

function nextPaint() {
  return new Promise((resolve) => window.requestAnimationFrame(resolve))
}

onMounted(() => {
  loadStatus()
  resizeObserver = new ResizeObserver(([entry]) => {
    updatePaperScale(entry.contentRect.width)
  })
  resizeObserver.observe(previewCanvas.value)
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
})
</script>

<template>
  <main class="app-shell">
    <header class="topbar">
      <div class="brand">
        <div class="brand-mark">文</div>
        <div>
          <strong>简文</strong>
          <span>智能公文助手</span>
        </div>
      </div>

      <div class="template-pill">
        <span class="pulse-dot"></span>
        {{ activeDocumentType }} · 标准版
      </div>

      <button class="download-button" :disabled="downloading || sending || !document" @click="downloadDocx">
        <span>↓</span>
        {{ downloading ? '正在生成' : '下载 DOCX' }}
      </button>
    </header>

    <section class="workspace">
      <aside class="chat-panel">
        <div class="panel-heading">
          <div>
            <p class="eyebrow">AI 协作</p>
            <h1>描述你的发文需求</h1>
          </div>
          <span class="status-badge">{{ activeModel }}</span>
        </div>

        <div ref="messageList" class="messages">
          <div
            v-for="(message, index) in messages"
            :key="index"
            class="message-row"
            :class="message.role"
          >
            <div v-if="message.role === 'assistant'" class="avatar">文</div>
            <div class="bubble" :class="{ error: message.error }">
              <details v-if="message.thought" class="thought" :open="message.streaming">
                <summary>{{ message.streaming ? '正在思考' : '思考过程' }}</summary>
                <div>{{ message.thought }}</div>
              </details>
              <div v-if="message.content" class="message-content">{{ message.content }}</div>
              <div v-else-if="message.streaming" class="typing"><i></i><i></i><i></i></div>
            </div>
          </div>
        </div>

        <div class="suggestions">
          <button :disabled="!streamReady || sending" @click="sendMessage('起草一份年度工作总结报告，发文单位是某某集团有限公司')">
            年度总结报告
          </button>
          <button :disabled="!streamReady || sending" @click="sendMessage('整理一份专题工作会议纪要')">
            会议纪要
          </button>
        </div>

        <div class="composer">
          <label class="type-selector">
            <span>文种</span>
            <select v-model="selectedDocumentType" :disabled="!streamReady || sending">
              <option value="">自动识别</option>
              <option v-for="type in documentTypes" :key="type" :value="type">{{ type }}</option>
            </select>
          </label>
          <textarea
            v-model="input"
            rows="3"
            :disabled="!streamReady"
            placeholder="例如：起草安全检查通知，或整理年度总结报告……"
            @keydown="handleKeydown"
          ></textarea>
          <div class="composer-footer">
            <span>{{ streamReady ? 'Enter 发送 · Shift + Enter 换行' : '请启动后端服务' }}</span>
            <button :disabled="!input.trim() || sending || !streamReady" @click="sendMessage()">
              发送
            </button>
          </div>
        </div>
      </aside>

      <section class="preview-panel">
        <div class="preview-toolbar">
          <div>
            <p class="eyebrow">实时预览</p>
            <h2>{{ hasDocument ? (previewDocument.title || '正在生成公文…') : '暂无文件' }}</h2>
          </div>
          <div v-if="hasDocument" class="document-meta">
            <div class="preview-mode-switch" aria-label="预览模式">
              <button
                :class="{ active: previewMode === 'preview' }"
                :disabled="previewStreaming"
                @click="previewMode = 'preview'"
              >分页预览</button>
              <button
                :class="{ active: previewMode === 'edit' }"
                @click="previewMode = 'edit'"
              >编辑</button>
            </div>
            <span>{{ previewPageCount ? `${previewPageCount} 页` : 'A4' }}</span>
            <span>{{ charCount }} 字</span>
            <span
              class="saved"
              :class="{ generating: previewStreaming || paginationRendering, edited: previewDirty }"
            >
              <i></i>
              {{
                previewStreaming
                  ? '正在生成'
                  : paginationRendering
                    ? '正在分页'
                    : previewDirty
                      ? '已编辑'
                      : '已同步'
              }}
            </span>
          </div>
        </div>

        <div ref="previewCanvas" class="canvas">
          <div v-if="!hasDocument" class="empty-preview">
            <div class="empty-file-icon">＋</div>
            <h3>还没有生成文件</h3>
            <p>在左侧描述发文需求，完成后会在这里生成可预览、可下载的公文。</p>
          </div>
          <PaginatedDocumentPreview
            v-else-if="previewMode === 'preview' && !previewStreaming"
            :document="previewDocument"
            :style="{ zoom: paperScale }"
            @rendered="previewPageCount = $event"
            @rendering="paginationRendering = $event"
          />
          <article
            v-else
            class="paper editable-paper"
            :class="{ streaming: previewStreaming }"
            :style="{ zoom: paperScale }"
          >
            <input
              class="document-title-input"
              :value="previewDocument.title"
              :disabled="previewStreaming"
              placeholder="请输入标题"
              spellcheck="false"
              @input="updateDocumentField('title', $event.target.value)"
            />
            <p class="recipient">
              <input
                :value="previewDocument.mainRecipient"
                :disabled="previewStreaming"
                placeholder="请输入主送机关"
                spellcheck="false"
                @input="updateDocumentField('mainRecipient', $event.target.value)"
              /><span v-if="previewDocument.mainRecipient">：</span>
            </p>

            <DocumentBodyEditor
              :body="previewDocument.body"
              :disabled="previewStreaming"
              @update:body="updateDocumentBody"
            />

            <div class="signature">
              <input
                :value="previewDocument.issuer"
                :disabled="previewStreaming"
                placeholder="请输入发文单位"
                spellcheck="false"
                @input="updateDocumentField('issuer', $event.target.value)"
              />
              <input
                :value="previewDocument.signDate"
                :disabled="previewStreaming"
                placeholder="请输入日期"
                spellcheck="false"
                @input="updateDocumentField('signDate', $event.target.value)"
              />
            </div>
            <div class="page-number">— 1 —</div>
          </article>
        </div>
      </section>
    </section>
  </main>
</template>
