<template>
    <div>
        <div v-if="table.caption" class="table-caption">{{ table.caption }}</div>
        <el-tag v-if="table.reviewRequired" type="warning">需人工复核</el-tag>
        <p class="table-method">{{ table.method }}</p>
        <div v-if="rows.length" class="table-scroll">
            <table>
                <tbody>
                    <tr v-for="(row, index) in rows" :key="index">
                        <th v-if="hasPage" scope="row">{{ row.page || '—' }}</th>
                        <component
                            :is="index < table.headerRows ? 'th' : 'td'"
                            v-for="cell in row.cells" :key="cell.column"
                            :colspan="cell.columnSpan" :rowspan="cell.rowSpan"
                        >
                            <DocumentFormulaText v-if="cell.formulas?.length" :text="cell.text" :formulas="cell.formulas"
                                :image-urls="imageUrls" @load-preview="$emit('load-preview', $event)" />
                            <template v-else>{{ cell.text }}</template>
                        </component>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>

<script setup>
import { computed } from 'vue'
import DocumentFormulaText from './DocumentFormulaText.vue'

const props = defineProps({
    table: { type: Object, required: true },
    imageUrls: { type: Object, default: () => ({}) }
})
defineEmits(['load-preview'])
const hasPage = computed(() => props.table.rows.some(row => row.page))
const rows = computed(() => {
    const width = props.table.rows.reduce((max, row) => row.cells.reduce(
        (rowMax, cell) => Math.max(rowMax, cell.column + cell.columnSpan), max
    ), 0)
    const occupiedUntil = Array(width).fill(0)
    return props.table.rows.map((row, index) => {
        const anchors = new Map(row.cells.map(cell => [cell.column, cell]))
        const cells = []
        for (let column = 0; column < width;) {
            const cell = anchors.get(column)
            if (cell) {
                cells.push(cell)
                occupiedUntil.fill(index + cell.rowSpan, column, column + cell.columnSpan)
                column += cell.columnSpan
            } else {
                if (occupiedUntil[column] <= index) cells.push({ column, columnSpan: 1, rowSpan: 1, text: '' })
                column++
            }
        }
        return { page: row.page, cells }
    })
})
</script>

<style scoped>
.table-caption { font-weight: 600; margin-bottom: 8px; }
.table-method { color: var(--el-text-color-secondary); margin: 6px 0; }
.table-scroll { max-height: 460px; overflow: auto; }
table { border-collapse: collapse; width: 100%; }
th, td { border: 1px solid var(--el-border-color); padding: 8px; text-align: left; white-space: pre-wrap; vertical-align: top; }
th { background: var(--el-fill-color-light); }
</style>
