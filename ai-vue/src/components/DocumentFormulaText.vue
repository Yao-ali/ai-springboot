<template>
    <span class="formula-text">
        <template v-for="(part, index) in parts" :key="part.formula?.id || index">
            <span v-if="!part.formula">{{ part.text }}</span>
            <span v-else class="formula" :data-formula-status="part.formula.status">
                <span v-if="part.html" v-html="part.html"></span>
                <span v-else-if="part.formula.display">{{ part.formula.display }}</span>
                <span class="status" :class="{ review: part.formula.status !== 'CONVERTED' }">
                    {{ part.formula.status === 'CONVERTED' ? '已转换' : '需人工核验' }}
                </span>
                <img v-if="imageUrls[part.formula.previewId]" :src="imageUrls[part.formula.previewId]" alt="MathType 原始公式预览">
                <button v-else-if="part.formula.previewId" type="button"
                    @click="$emit('load-preview', part.formula.previewId)">查看原始公式</button>
                <span v-else class="status">无预览图</span>
            </span>
        </template>
    </span>
</template>

<script setup>
import { computed } from 'vue'
import katex from 'katex'
import 'katex/dist/katex.min.css'

const props = defineProps({
    text: { type: String, default: '' },
    formulas: { type: Array, default: () => [] },
    imageUrls: { type: Object, default: () => ({}) }
})
defineEmits(['load-preview'])

function render(formula) {
    if (formula.status !== 'CONVERTED' || !formula.latex) return ''
    try {
        return katex.renderToString(formula.latex, { trust: false, maxExpand: 200, maxSize: 12 })
    } catch {
        return ''
    }
}

const parts = computed(() => {
    const result = []
    let offset = 0
    for (const formula of props.formulas) {
        result.push({ text: props.text.slice(offset, formula.offset) })
        result.push({ formula, html: render(formula) })
        offset = formula.offset + (formula.display?.length || 0)
    }
    result.push({ text: props.text.slice(offset) })
    return result
})
</script>

<style scoped>
.formula-text { white-space: pre-wrap; overflow-wrap: anywhere; }
.formula { display: inline-flex; flex-wrap: wrap; gap: .35em; align-items: center; vertical-align: middle; }
.formula img { max-width: min(100%, 240px); max-height: 96px; object-fit: contain; }
.status { font-size: .8em; color: var(--el-text-color-secondary, #555); }
.review { color: var(--el-color-warning-dark-2, #825a00); }
button { border: none; padding: 0; background: none; color: var(--el-color-primary-dark-2, #2459a6); cursor: pointer; font: inherit; text-decoration: underline; }
</style>
