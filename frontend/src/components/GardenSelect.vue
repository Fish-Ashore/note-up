<script setup>
/**
 * 主题化下拉选择组件：替代浏览器原生 <select>，让弹出菜单与数字花园主题保持一致。
 * 交互：点击触发器展开 / 收起；支持 ↑ ↓ 切换高亮、Enter / Space 选中、
 *       Esc 关闭、Home / End 跳转首尾，点击组件外部自动收起。
 * 受控用法：props.modelValue + @change(value) / @update:modelValue(value)。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, useId } from 'vue'

const props = defineProps({
  modelValue: { type: String, default: '' },
  // 选项格式：[{ value, label }]
  options: { type: Array, default: () => [] },
  disabled: { type: Boolean, default: false },
  placeholder: { type: String, default: '请选择' },
  label: { type: String, default: '选择选项' }
})

const emit = defineEmits(['update:modelValue', 'change'])

const uid = useId()
const root = ref(null)
const trigger = ref(null)
const open = ref(false)
// 键盘高亮项的下标，与当前已选项独立，便于预览其他选项
const activeIndex = ref(-1)

const selected = computed(
  () => props.options.find((item) => item.value === props.modelValue) || null
)

function optionId(index) {
  return `${uid}-opt-${index}`
}

function show() {
  if (props.disabled || open.value) {
    return
  }
  open.value = true
  // 显式聚焦触发器：Safari 点击按钮不会自动聚焦，补齐后键盘操作在展开后立即可用
  trigger.value?.focus()
  const index = props.options.findIndex((item) => item.value === props.modelValue)
  activeIndex.value = index >= 0 ? index : 0
  // 展开后把当前项滚动到可视区域内
  nextTick(() => {
    const item = root.value?.querySelector('.garden-select-option.active')
    item?.scrollIntoView({ block: 'nearest' })
  })
}

function close(focusTrigger = true) {
  if (!open.value) {
    return
  }
  open.value = false
  if (focusTrigger) {
    trigger.value?.focus()
  }
}

function toggle() {
  if (open.value) {
    close()
  } else {
    show()
  }
}

function choose(option) {
  if (!option) {
    return
  }
  if (option.value !== props.modelValue) {
    emit('update:modelValue', option.value)
    emit('change', option.value)
  }
  close()
}

function move(step) {
  const total = props.options.length
  if (!total) {
    return
  }
  activeIndex.value = (activeIndex.value + step + total) % total
  nextTick(() => {
    const item = root.value?.querySelector('.garden-select-option.active')
    item?.scrollIntoView({ block: 'nearest' })
  })
}

function onKeydown(event) {
  if (props.disabled) {
    return
  }
  switch (event.key) {
    case 'ArrowDown':
      event.preventDefault()
      if (!open.value) {
        show()
      } else {
        move(1)
      }
      break
    case 'ArrowUp':
      event.preventDefault()
      if (!open.value) {
        show()
      } else {
        move(-1)
      }
      break
    case 'Enter':
    case ' ':
      event.preventDefault()
      if (!open.value) {
        show()
      } else {
        choose(props.options[activeIndex.value])
      }
      break
    case 'Home':
      if (open.value) {
        event.preventDefault()
        activeIndex.value = 0
      }
      break
    case 'End':
      if (open.value) {
        event.preventDefault()
        activeIndex.value = props.options.length - 1
      }
      break
    case 'Escape':
      if (open.value) {
        event.preventDefault()
        close()
      }
      break
    case 'Tab':
      close(false)
      break
  }
}

// 点击组件外部时收起，不抢回焦点
function onDocumentMousedown(event) {
  if (open.value && root.value && !root.value.contains(event.target)) {
    close(false)
  }
}

onMounted(() => document.addEventListener('mousedown', onDocumentMousedown))
onBeforeUnmount(() => document.removeEventListener('mousedown', onDocumentMousedown))
</script>

<template>
  <div
    ref="root"
    class="garden-select"
    :class="{ 'is-open': open, 'is-disabled': disabled }"
    @keydown="onKeydown"
  >
    <button
      ref="trigger"
      type="button"
      class="garden-select-trigger"
      :disabled="disabled"
      :aria-label="label"
      aria-haspopup="listbox"
      :aria-expanded="open"
      :aria-activedescendant="open && activeIndex >= 0 ? optionId(activeIndex) : undefined"
      @click="toggle"
    >
      <span class="garden-select-value">{{ selected ? selected.label : placeholder }}</span>
      <svg
        class="garden-select-chevron"
        width="14"
        height="14"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="2"
        stroke-linecap="round"
        stroke-linejoin="round"
        aria-hidden="true"
      >
        <path d="m6 9 6 6 6-6" />
      </svg>
    </button>

    <Transition name="garden-pop">
      <ul v-if="open" class="garden-select-menu" role="listbox">
        <li
          v-for="(option, index) in options"
          :id="optionId(index)"
          :key="option.value"
          role="option"
          class="garden-select-option"
          :class="{ active: index === activeIndex, selected: option.value === modelValue }"
          :aria-selected="option.value === modelValue"
          @mouseenter="activeIndex = index"
          @click="choose(option)"
        >
          <span>{{ option.label }}</span>
          <svg
            v-if="option.value === modelValue"
            width="13"
            height="13"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="2.2"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path d="m5 12 5 5 9-10" />
          </svg>
        </li>
      </ul>
    </Transition>
  </div>
</template>
