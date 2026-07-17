<script setup>
import { nextTick, onBeforeUnmount, watch } from 'vue'
import TextAlign from '@tiptap/extension-text-align'
import Underline from '@tiptap/extension-underline'
import StarterKit from '@tiptap/starter-kit'
import { Editor, EditorContent } from '@tiptap/vue-3'

const props = defineProps({
  body: {
    type: Array,
    default: () => [],
  },
  disabled: Boolean,
})

const emit = defineEmits(['update:body'])
let internalUpdate = false

function escapeHtml(text = '') {
  return text
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;')
}

function bodyToHtml(body) {
  if (!body?.length) return '<p></p>'
  return body.map((block) => {
    if (block.html) return block.html
    const tag = block.type === 'heading_1' ? 'h2' : 'p'
    return `<${tag}>${escapeHtml(block.text)}</${tag}>`
  }).join('')
}

function editorBody(editorInstance) {
  const container = window.document.createElement('div')
  container.innerHTML = editorInstance.getHTML()
  return Array.from(container.children)
    .filter((element) => ['P', 'H2'].includes(element.tagName) && element.textContent.trim())
    .map((element) => ({
      type: element.tagName === 'H2' ? 'heading_1' : 'paragraph',
      text: element.textContent,
      html: element.outerHTML,
    }))
}

const editor = new Editor({
  content: bodyToHtml(props.body),
  editable: !props.disabled,
  extensions: [
    StarterKit.configure({
      heading: { levels: [2] },
      underline: false,
    }),
    Underline,
    TextAlign.configure({
      types: ['heading', 'paragraph'],
    }),
  ],
  onUpdate: ({ editor: editorInstance }) => {
    if (!editorInstance.isFocused) return
    internalUpdate = true
    emit('update:body', editorBody(editorInstance))
    nextTick(() => {
      internalUpdate = false
    })
  },
})

watch(
  () => props.body,
  (body) => {
    if (internalUpdate) return
    const html = bodyToHtml(body)
    if (editor.getHTML() !== html) editor.commands.setContent(html, { emitUpdate: false })
  },
  { deep: true },
)

watch(
  () => props.disabled,
  (disabled) => editor.setEditable(!disabled),
)

onBeforeUnmount(() => editor.destroy())
</script>

<template>
  <div class="rich-document-body">
    <div class="rich-editor-toolbar" :class="{ disabled }" aria-label="正文格式工具栏">
      <button
        type="button"
        title="正文"
        :class="{ active: editor.isActive('paragraph') }"
        :disabled="disabled"
        @click="editor.chain().focus().setParagraph().run()"
      >正文</button>
      <button
        type="button"
        title="一级标题"
        :class="{ active: editor.isActive('heading', { level: 2 }) }"
        :disabled="disabled"
        @click="editor.chain().focus().toggleHeading({ level: 2 }).run()"
      >标题</button>
      <span></span>
      <button
        type="button"
        title="加粗"
        :class="{ active: editor.isActive('bold') }"
        :disabled="disabled"
        @click="editor.chain().focus().toggleBold().run()"
      ><strong>B</strong></button>
      <button
        type="button"
        title="斜体"
        :class="{ active: editor.isActive('italic') }"
        :disabled="disabled"
        @click="editor.chain().focus().toggleItalic().run()"
      ><em>I</em></button>
      <button
        type="button"
        title="下划线"
        :class="{ active: editor.isActive('underline') }"
        :disabled="disabled"
        @click="editor.chain().focus().toggleUnderline().run()"
      ><u>U</u></button>
      <span></span>
      <button
        type="button"
        title="左对齐"
        :class="{ active: editor.isActive({ textAlign: 'left' }) }"
        :disabled="disabled"
        @click="editor.chain().focus().setTextAlign('left').run()"
      >左</button>
      <button
        type="button"
        title="居中"
        :class="{ active: editor.isActive({ textAlign: 'center' }) }"
        :disabled="disabled"
        @click="editor.chain().focus().setTextAlign('center').run()"
      >中</button>
      <button
        type="button"
        title="右对齐"
        :class="{ active: editor.isActive({ textAlign: 'right' }) }"
        :disabled="disabled"
        @click="editor.chain().focus().setTextAlign('right').run()"
      >右</button>
      <span></span>
      <button
        type="button"
        title="撤销"
        :disabled="disabled || !editor.can().undo()"
        @click="editor.chain().focus().undo().run()"
      >↶</button>
      <button
        type="button"
        title="重做"
        :disabled="disabled || !editor.can().redo()"
        @click="editor.chain().focus().redo().run()"
      >↷</button>
    </div>
    <EditorContent :editor="editor" />
  </div>
</template>
