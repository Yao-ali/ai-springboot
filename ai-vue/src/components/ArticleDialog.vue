<template>
    <el-dialog
        :title="isEdit ? '编辑文章' : '新增文章'"
        v-model="dialogVisible"
        width="50%"
        @close="handleClose"
    >
        <el-form :model="formData" :rules="rules" ref="formRef" label-width="120px">
            <el-form-item label="文章标题" prop="title">
                <el-input v-model="formData.title" placeholder="请输入文章标题" maxlength="200" show-word-limit clearable />
            </el-form-item>
            <el-form-item label="所属分类" prop="categoryId">
                <el-select v-model="formData.categoryId" placeholder="请选择分类">
                    <el-option v-for="item in props.categories" :key="item.value" :label="item.label" :value="item.value" />
                </el-select>
            </el-form-item>
            <el-form-item label="文章摘要" prop="summary">
                <el-input type="textarea" v-model="formData.summary" placeholder="请输入文章摘要(可选)" maxlength="1000" show-word-limit :rows="4" />
            </el-form-item>
            <el-form-item label="标签" prop="tags">
                <el-select v-model="formData.tagArray" placeholder="请输入文章标签(逗号分隔)" multiple filterable allow-create style="width: 100%">
                    <el-option v-for="tag in commonTags" :key="tag" :label="tag" :value="tag" />
                </el-select>
            </el-form-item>
            <el-form-item label="封面图片">
                <div class="cover-upload">
                    <el-upload
                        class="avatar-uploader"
                        action="#"
                        :before-upload="beforeUpload"
                        :http-request="handleUploadRequest"
                        :show-file-list="false"
                        accept=".jpg,.jpeg,.png,.webp,.gif"
                    >
                        <div v-if="!imgUrl" class="cover-placeholder">
                            <p>点击上传封面</p>
                        </div>
                        <img v-else :src="imgUrl" class="cover-image" alt="封面图片" />
                    </el-upload>
                    <div v-if="imgUrl" class="cover-remove">
                        <el-button type="danger" size="small" @click.stop="handleRemove">移除封面</el-button>
                    </div>
                </div>
            </el-form-item>
            <el-form-item label="文章内容" prop="content">
                <RichTextEditor
                    v-model="formData.content"
                    placeholder="请输入文章内容，支持富文本格式\n\n可以使用加粗、斜体、列表、标题等格式来丰富文章内容。"
                    :maxCharCount="5000"
                    @change="handleContentChange"
                    @created="handleEditorCreated"
                    min-height="400px"
                    />
            </el-form-item>
        </el-form>
        <div v-if="btnPreview">
            <h3>内容预览</h3>
            <div v-html="formData.content"></div>
        </div>
        <template #footer>
            <el-button @click="btnPreview = !btnPreview">{{ btnPreview ? '隐藏预览' : '预览效果' }}</el-button>
            <el-button @click="handleClose">取消</el-button>
            <el-button type="primary" @click="handleSubmit" :loading="loading">{{ isEdit ? '更新文章' : '创建文章' }}</el-button>
        </template>
    </el-dialog>
</template>
<script setup>
import { ref, reactive, computed, nextTick, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { uploadFile, createArticle, updateArticle } from '@/api/admin'
import { fileBaseUrl } from '@/config/index.js'
import RichTextEditor from '@/components/RichTextEditor.vue'

const props = defineProps({
    modelValue: { type: Boolean, default: false },
    categories: { type: Array, default: () => [] },
    article: { type: Object, default: null }
})

const emit = defineEmits(['update:modelValue', 'success'])
const dialogVisible = computed({
    get: () => props.modelValue,
    set: (value) => emit('update:modelValue', value)
})
const isEdit = computed(() => !!props.article?.id)

const createEmptyForm = () => ({
    title: '',
    content: '',
    coverImage: '',
    categoryId: '',
    summary: '',
    tags: '',
    tagArray: []
})

const formData = reactive(createEmptyForm())
const formRef = ref()
const loading = ref(false)
const imgUrl = ref('')
const businessId = ref(null)
const editorInstance = ref(null)
const btnPreview = ref(false)

const rules = reactive({
    title: [
        { required: true, message: '请输入文章标题', trigger: 'blur' },
        { max: 200, message: '文章标题最多200个字符', trigger: 'blur' }
    ],
    categoryId: [{ required: true, message: '请选择分类', trigger: 'change' }],
    content: [
        { required: true, message: '请输入文章内容', trigger: 'blur' },
        { max: 5000, message: '文章内容最多5000个字符', trigger: 'blur' }
    ]
})

const commonTags = [
    '情绪管理', '焦虑', '抑郁', '压力', '睡眠',
    '冥想', '正念', '放松', '心理健康', '自我成长',
    '人际关系', '工作压力', '学习方法', '生活技巧'
]

const prepareForm = () => {
    const article = props.article
    Object.assign(formData, createEmptyForm())
    if (article?.id) {
        Object.assign(formData, article, {
            tagArray: Array.isArray(article.tagArray)
                ? [...article.tagArray]
                : (article.tags || '').split(',').map(tag => tag.trim()).filter(Boolean)
        })
        businessId.value = article.id
        imgUrl.value = article.coverImage ? fileBaseUrl + article.coverImage : ''
    } else {
        businessId.value = crypto.randomUUID()
        imgUrl.value = ''
    }
    btnPreview.value = false
    nextTick(() => {
        formRef.value?.clearValidate()
        if (editorInstance.value) {
            editorInstance.value.setHtml(formData.content || '')
        }
    })
}

watch(() => props.modelValue, (visible) => {
    if (visible) prepareForm()
})

const handleClose = () => {
    Object.assign(formData, createEmptyForm())
    businessId.value = null
    imgUrl.value = ''
    btnPreview.value = false
    formRef.value?.clearValidate()
    emit('update:modelValue', false)
}

const beforeUpload = (file) => {
    const extension = file.name.split('.').pop()?.toLowerCase()
    const allowedExtensions = ['jpg', 'jpeg', 'png', 'webp', 'gif']
    const allowedMimeTypes = ['image/jpeg', 'image/jpg', 'image/png', 'image/webp', 'image/gif']
    if (!allowedExtensions.includes(extension) || !allowedMimeTypes.includes(file.type)) {
        ElMessage.error('封面仅支持JPG、JPEG、PNG、WebP和GIF图片')
        return false
    }
    if (file.size > 5 * 1024 * 1024) {
        ElMessage.error('上传封面图片大小不能超过5MB')
        return false
    }
    return true
}

const handleUploadRequest = async ({ file }) => {
    try {
        const fileRes = await uploadFile(file, { businessId: businessId.value })
        imgUrl.value = fileBaseUrl + fileRes.filePath
        formData.coverImage = fileRes.filePath
        ElMessage.success('封面上传成功')
    } catch (error) {
        ElMessage.error(error.message || '封面上传失败')
    }
}

const handleRemove = () => {
    imgUrl.value = ''
    formData.coverImage = ''
}

const handleContentChange = ({ html }) => {
    formData.content = html
}

const handleEditorCreated = (editor) => {
    editorInstance.value = editor
    if (formData.content) {
        nextTick(() => editor.setHtml(formData.content))
    }
}

const handleSubmit = async () => {
    const valid = await formRef.value?.validate().catch(() => false)
    if (!valid) return

    loading.value = true
    try {
        const submitData = {
            title: formData.title,
            categoryId: formData.categoryId,
            summary: formData.summary,
            content: formData.content,
            coverImage: formData.coverImage,
            tags: (formData.tagArray || []).join(',')
        }
        if (isEdit.value) {
            await updateArticle(props.article.id, submitData)
            ElMessage.success('文章更新成功')
        } else {
            await createArticle({ ...submitData, id: businessId.value })
            ElMessage.success('文章创建成功，当前为草稿状态')
        }
        emit('success')
    } catch (error) {
        ElMessage.error(error.message || '保存文章失败')
    } finally {
        loading.value = false
    }
}
</script>
<style lang="scss" scoped>
.cover-placeholder {
    width: 200px;
    height: 120px;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    color: #8b949e;
    background: #f6f8fa;
}
.cover-image {
    width: 200px;
    height: 120px;
    display: block;
}
</style>
