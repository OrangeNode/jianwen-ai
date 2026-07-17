<script setup>
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'

const props = defineProps({
  document: {
    type: Object,
    required: true,
  },
})

const emit = defineEmits(['rendered', 'rendering'])
const container = ref(null)
const error = ref('')
let renderTimer
let renderVersion = 0
let previewerModule

const pageStyles = `
  @page {
    size: A4;
    margin: 37mm 26mm 35mm 28mm;

    @bottom-right {
      content: "— " counter(page) " —";
      font-family: "SimSun", serif;
      font-size: 14pt;
    }
  }

  * {
    box-sizing: border-box;
  }

  .official-document {
    color: #111;
  }

  .official-document h1 {
    margin: 0 0 28pt;
    font-family: "方正小标宋简体", "STSong", "SimSun", serif;
    font-size: 22pt;
    font-weight: 400;
    line-height: 33pt;
    text-align: center;
  }

  .official-document .recipient,
  .official-document .body-paragraph,
  .official-document .body-heading,
  .official-document .signature {
    margin: 0;
    font-size: 16pt;
    line-height: 28pt;
  }

  .official-document .recipient,
  .official-document .body-paragraph,
  .official-document .signature {
    font-family: "仿宋_GB2312", "FangSong", serif;
  }

  .official-document .body-paragraph {
    text-align: justify;
    text-indent: 2em;
  }

  .official-document .body-heading {
    font-family: "SimHei", "Heiti SC", sans-serif;
    font-weight: 400;
    break-after: avoid;
  }

  .official-document .signature {
    margin-top: 28pt;
    padding-right: 2em;
    text-align: right;
    break-inside: avoid;
  }

  .official-document .signature p {
    margin: 0;
  }
`

function escapeHtml(text = '') {
  return text
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;')
}

function sanitizeInline(node) {
  if (node.nodeType === Node.TEXT_NODE) return escapeHtml(node.textContent)
  if (node.nodeType !== Node.ELEMENT_NODE) return ''

  const tag = node.tagName.toLowerCase()
  if (tag === 'br') return '<br>'
  const content = Array.from(node.childNodes).map(sanitizeInline).join('')
  return ['strong', 'b', 'em', 'i', 'u'].includes(tag)
    ? `<${tag}>${content}</${tag}>`
    : content
}

function renderBlock(block) {
  const tag = block.type === 'heading_1' ? 'h2' : 'p'
  const className = block.type === 'heading_1' ? 'body-heading' : 'body-paragraph'
  let content = escapeHtml(block.text || '')
  let alignment = ''

  if (block.html) {
    const source = window.document.createElement('div')
    source.innerHTML = block.html
    const sourceBlock = source.querySelector('p, h2')
    if (sourceBlock) {
      content = Array.from(sourceBlock.childNodes).map(sanitizeInline).join('')
      const textAlign = sourceBlock.style.textAlign
      if (['left', 'center', 'right', 'justify'].includes(textAlign)) {
        alignment = ` style="text-align: ${textAlign}"`
      }
    }
  }

  return `<${tag} class="${className}"${alignment}>${content}</${tag}>`
}

function documentHtml(documentValue) {
  const recipient = documentValue.mainRecipient
    ? `<p class="recipient">${escapeHtml(documentValue.mainRecipient)}：</p>`
    : ''
  const body = (documentValue.body || []).map(renderBlock).join('')
  const issuer = documentValue.issuer
    ? `<p>${escapeHtml(documentValue.issuer)}</p>`
    : ''
  const signDate = documentValue.signDate
    ? `<p>${escapeHtml(documentValue.signDate)}</p>`
    : ''

  return `
    <div class="official-document">
      <h1>${escapeHtml(documentValue.title || '')}</h1>
      ${recipient}
      ${body}
      <div class="signature">${issuer}${signDate}</div>
    </div>
  `
}

async function renderPages() {
  const version = ++renderVersion
  emit('rendering', true)
  error.value = ''
  await nextTick()
  if (!container.value) return

  container.value.innerHTML = ''
  const styleUrl = URL.createObjectURL(new Blob([pageStyles], { type: 'text/css' }))
  try {
    previewerModule ||= import('pagedjs')
    const { Previewer } = await previewerModule
    await window.document.fonts?.ready
    const flow = await new Previewer().preview(
      documentHtml(props.document),
      [styleUrl],
      container.value,
    )
    if (version === renderVersion) emit('rendered', flow.total)
  } catch {
    if (version === renderVersion) {
      error.value = '分页预览生成失败，请切换到编辑视图后重试。'
      emit('rendered', 0)
    }
  } finally {
    URL.revokeObjectURL(styleUrl)
    if (version === renderVersion) emit('rendering', false)
  }
}

watch(
  () => props.document,
  () => {
    window.clearTimeout(renderTimer)
    renderTimer = window.setTimeout(renderPages, 60)
  },
  { deep: true, immediate: true },
)

onBeforeUnmount(() => {
  window.clearTimeout(renderTimer)
  renderVersion++
})
</script>

<template>
  <div class="paginated-document-preview">
    <div ref="container" class="paged-render-target"></div>
    <p v-if="error" class="pagination-error">{{ error }}</p>
  </div>
</template>
