<template>
    <div class="emotionDiary-container">
        <div class="header-section">
            <div class="header-content">
                <el-image :src="iconUrl" style="width: 60px;height: 60px"></el-image>
                <h1>情绪日志</h1>
            </div>
        </div>
        <div class="content">
            <!-- 情绪评分 -->
            <div class="diary-card">
                <div class="title">今日情绪评分</div>
                <div class="section">
                    <p>您今天的整体情绪状态如何？(1-10分)</p>
                    <div class="rate">
                        <el-rate 
                            v-model="diaryForm.moodScore"
                            :texts="emotionStatus"
                            show-texts
                            :max="10"
                            size="large"
                        />
                    </div>
                </div>
            </div>
            <!-- 主要情绪 -->
            <div class="diary-card">
                <div class="title">主要情绪</div>
                <div class="emotion-grid">
                    <div v-for="emotion in emotionOptions" :key="emotion.name" class="emotion-card" :class="{'selected': emotion.name === diaryForm.dominantEmotion}" @click="selectEmotion(emotion.name)">
                        <el-image :src="emotion.url" style="width: 50px;height: 50px"></el-image>
                        <div class="emotion-name">{{emotion.name}}</div>
                    </div>
                </div>
            </div>
            <!-- 详细记录 -->
            <div class="diary-card">
                <div class="title">详细记录</div>
                <div class="detail-form">
                    <div class="form-group">
                        <div class="form-label">情绪触发因素</div>
                        <el-input v-model="diaryForm.emotionTriggers" placeholder="今天什么事情影响了您的情绪？" type="textarea" :rows="3" maxLength="1000" show-word-limit></el-input>
                    </div>
                     <div class="form-group">
                        <div class="form-label">今日感想</div>
                        <el-input v-model="diaryForm.diaryContent" placeholder="写下您今天的想法、感受或发生的有趣事情..." type="textarea" :rows="5" maxLength="2000" show-word-limit></el-input>
                    </div>
                    <!-- 生活指标 -->
                    <div class="life-indicators">
                        <div class="indicator-group">
                            <div class="form-label">睡眠质量</div>
                           <el-select v-model="diaryForm.sleepQuality" placeholder="请选择">
                                <el-option label="很差" :value="1"></el-option>
                                <el-option label="较差" :value="2"></el-option>
                                <el-option label="一般" :value="3"></el-option>
                                <el-option label="良好" :value="4"></el-option>
                                <el-option label="优秀" :value="5"></el-option>
                            </el-select>
                        </div>
                        <div class="indicator-group">
                            <div class="form-label">压力水平</div>
                            <el-select v-model="diaryForm.stressLevel" placeholder="请选择">
                                <el-option label="很低" :value="1"></el-option>
                                <el-option label="较低" :value="2"></el-option>
                                <el-option label="中等" :value="3"></el-option>
                                <el-option label="较高" :value="4"></el-option>
                                <el-option label="很高" :value="5"></el-option>
                            </el-select>
                        </div>
                    </div>
                    <div class="action-buttons">
                        <el-button  @click="resetForm">重置</el-button>
                        <el-button type="primary" :loading="submitting" @click="submit">提交记录</el-button>
                    </div>
                </div>
            </div>

            <div class="diary-card history-card">
                <div class="title">历史情绪日记</div>
                <div v-loading="historyLoading">
                    <el-empty v-if="!historyLoading && historyList.length === 0" description="暂无情绪日记" />
                    <div v-else class="history-list">
                        <div v-for="item in historyList" :key="item.id" class="history-item">
                            <div class="history-header">
                                <div>
                                    <span class="history-date">{{ item.diaryDate }}</span>
                                    <el-tag class="emotion-tag" type="success">{{ item.dominantEmotion }}</el-tag>
                                </div>
                                <div class="history-actions">
                                    <el-button text type="primary" @click="viewDetail(item.id)">查看详情</el-button>
                                    <el-button text type="danger" @click="removeDiary(item)">删除</el-button>
                                </div>
                            </div>
                            <el-rate :model-value="item.moodScore" :max="10" disabled show-score />
                            <p class="history-content">{{ item.diaryContent }}</p>
                            <div v-if="parseAnalysis(item.aiEmotionAnalysis)" class="analysis-summary">
                                <div class="analysis-title">
                                    <span>{{ parseAnalysis(item.aiEmotionAnalysis).icon || '🙂' }}</span>
                                    <strong>{{ parseAnalysis(item.aiEmotionAnalysis).primaryEmotion }}</strong>
                                    <el-tag :type="riskTagType(parseAnalysis(item.aiEmotionAnalysis).riskLevel)">
                                        {{ riskText(parseAnalysis(item.aiEmotionAnalysis).riskLevel) }}
                                    </el-tag>
                                </div>
                                <p>{{ parseAnalysis(item.aiEmotionAnalysis).suggestion }}</p>
                            </div>
                            <el-alert
                                v-else
                                title="AI分析中或暂无分析结果"
                                type="info"
                                :closable="false"
                                show-icon />
                        </div>
                    </div>
                </div>
                <el-pagination
                    v-if="pagination.total > pagination.pageSize"
                    v-model:current-page="pagination.pageNum"
                    :page-size="pagination.pageSize"
                    :total="pagination.total"
                    layout="prev, pager, next"
                    @current-change="loadHistory" />
            </div>
        </div>

        <el-dialog v-model="detailVisible" title="情绪日记详情" width="720px">
            <div v-loading="detailLoading" class="diary-detail">
                <template v-if="currentDetail">
                    <el-descriptions :column="2" border>
                        <el-descriptions-item label="记录日期">{{ currentDetail.diaryDate }}</el-descriptions-item>
                        <el-descriptions-item label="主要情绪">{{ currentDetail.dominantEmotion }}</el-descriptions-item>
                        <el-descriptions-item label="情绪评分">{{ currentDetail.moodScore }}/10</el-descriptions-item>
                        <el-descriptions-item label="睡眠质量">{{ currentDetail.sleepQuality || '-' }}/5</el-descriptions-item>
                        <el-descriptions-item label="压力水平">{{ currentDetail.stressLevel || '-' }}/5</el-descriptions-item>
                        <el-descriptions-item label="触发因素">{{ currentDetail.emotionTriggers || '无' }}</el-descriptions-item>
                        <el-descriptions-item label="日记内容" :span="2">{{ currentDetail.diaryContent }}</el-descriptions-item>
                    </el-descriptions>

                    <div v-if="detailAnalysis" class="detail-analysis">
                        <h3>AI情绪分析</h3>
                        <el-descriptions :column="2" border>
                            <el-descriptions-item label="主要情绪">{{ detailAnalysis.primaryEmotion }}</el-descriptions-item>
                            <el-descriptions-item label="情绪分数">{{ detailAnalysis.emotionScore }}</el-descriptions-item>
                            <el-descriptions-item label="情绪性质">{{ detailAnalysis.isNegative ? '负面情绪' : '正面情绪' }}</el-descriptions-item>
                            <el-descriptions-item label="风险等级">
                                <el-tag :type="riskTagType(detailAnalysis.riskLevel)">{{ riskText(detailAnalysis.riskLevel) }}</el-tag>
                            </el-descriptions-item>
                            <el-descriptions-item label="建议" :span="2">{{ detailAnalysis.suggestion || '无' }}</el-descriptions-item>
                            <el-descriptions-item label="风险说明" :span="2">{{ detailAnalysis.riskDescription || '无' }}</el-descriptions-item>
                            <el-descriptions-item label="关键词" :span="2">
                                <el-tag v-for="keyword in detailAnalysis.keywords" :key="keyword" class="keyword-tag">{{ keyword }}</el-tag>
                                <span v-if="!detailAnalysis.keywords.length">无</span>
                            </el-descriptions-item>
                            <el-descriptions-item label="改善建议" :span="2">
                                <ul v-if="detailAnalysis.improvementSuggestions.length">
                                    <li v-for="suggestion in detailAnalysis.improvementSuggestions" :key="suggestion">{{ suggestion }}</li>
                                </ul>
                                <span v-else>无</span>
                            </el-descriptions-item>
                        </el-descriptions>
                    </div>
                    <el-alert
                        v-else
                        class="detail-analysis"
                        title="AI分析中或暂无分析结果，请稍后刷新查看"
                        type="info"
                        :closable="false"
                        show-icon />
                </template>
            </div>
        </el-dialog>
    </div>
</template>
<script setup>
    import { dayjs, ElMessage, ElMessageBox } from 'element-plus'
    import { computed, onMounted, reactive, ref } from 'vue'
    import {
        addEmotionDiary,
        deleteEmotionDiary,
        getEmotionDiaryDetail,
        getEmotionDiaryPage
    } from '@/api/frontend'

    // 情绪评分
    const emotionStatus = ['绝望崩溃', '消沉抑郁', '焦虑烦躁', '低落不悦', '平静淡然', '轻松惬意', '愉悦舒心', '欢欣满足', '兴奋欣喜', '极致幸福']

    // 情绪选项
    const emotionOptions = [
        { name: '开心', url: new URL('@/assets/images/开心.png', import.meta.url).href },
        { name: '平静', url: new URL('@/assets/images/平静.png', import.meta.url).href },
        { name: '焦虑', url: new URL('@/assets/images/焦虑.png', import.meta.url).href },
        { name: '悲伤', url: new URL('@/assets/images/悲伤.png', import.meta.url).href },
        { name: '兴奋', url: new URL('@/assets/images/兴奋.png', import.meta.url).href },
        { name: '疲惫', url: new URL('@/assets/images/疲惫.png', import.meta.url).href },
        { name: '惊讶', url: new URL('@/assets/images/惊讶.png', import.meta.url).href },
        { name: '困惑', url: new URL('@/assets/images/困惑.png', import.meta.url).href },
    ]

    const selectEmotion = (emotion) => {
        diaryForm.dominantEmotion = emotion
    }

    const diaryForm = reactive({    
        diaryDate: dayjs().format('YYYY-MM-DD'),
        moodScore: null,
        dominantEmotion: '',
        emotionTriggers: '',
        diaryContent: '',
        sleepQuality: null,
        stressLevel: null
    })

    const submitting = ref(false)
    const historyLoading = ref(false)
    const historyList = ref([])
    const pagination = reactive({
        pageNum: 1,
        pageSize: 5,
        total: 0
    })
    const detailVisible = ref(false)
    const detailLoading = ref(false)
    const currentDetail = ref(null)
    const detailAnalysis = computed(() => parseAnalysis(currentDetail.value?.aiEmotionAnalysis))

    const resetForm = () => {
        Object.assign(diaryForm, {
            diaryDate: dayjs().format('YYYY-MM-DD'),
            moodScore: null,
            dominantEmotion: '',
            emotionTriggers: '',
            diaryContent: '',
            sleepQuality: null,
            stressLevel: null
        })
    }

    const submit = async () => {
        if (submitting.value) return
        if (!diaryForm.moodScore) {
            ElMessage.error('请选择情绪评分')
            return
        }
        if (!diaryForm.dominantEmotion) {
            ElMessage.error('请选择主要情绪')
            return
        }
        if (!diaryForm.diaryContent.trim()) {
            ElMessage.error('请填写今日感想')
            return
        }

        submitting.value = true
        try {
            await addEmotionDiary({ ...diaryForm })
            ElMessage.success('提交成功，AI正在分析中')
            resetForm()
            pagination.pageNum = 1
            await loadHistory()
        } catch (error) {
            ElMessage.error(error?.message || '提交失败，请稍后重试')
        } finally {
            submitting.value = false
        }
    }

    const parseAnalysis = (value) => {
        if (!value) return null
        try {
            const parsed = typeof value === 'string' ? JSON.parse(value) : value
            if (!parsed || typeof parsed !== 'object') return null
            return {
                ...parsed,
                keywords: Array.isArray(parsed.keywords) ? parsed.keywords : [],
                improvementSuggestions: Array.isArray(parsed.improvementSuggestions)
                    ? parsed.improvementSuggestions
                    : []
            }
        } catch {
            return null
        }
    }

    const riskTagType = (level) => ({
        0: 'success',
        1: 'info',
        2: 'warning',
        3: 'danger'
    }[Number(level)] || 'info')

    const riskText = (level) => ({
        0: '正常',
        1: '关注',
        2: '预警',
        3: '危机'
    }[Number(level)] || '未知')

    const loadHistory = async () => {
        historyLoading.value = true
        try {
            const result = await getEmotionDiaryPage({
                pageNum: pagination.pageNum,
                pageSize: pagination.pageSize
            })
            historyList.value = result?.records || []
            pagination.total = Number(result?.total || 0)
        } catch (error) {
            historyList.value = []
            ElMessage.error(error?.message || '加载情绪日记失败')
        } finally {
            historyLoading.value = false
        }
    }

    const viewDetail = async (id) => {
        detailVisible.value = true
        detailLoading.value = true
        currentDetail.value = null
        try {
            currentDetail.value = await getEmotionDiaryDetail(id)
        } catch (error) {
            detailVisible.value = false
            ElMessage.error(error?.message || '加载情绪日记详情失败')
        } finally {
            detailLoading.value = false
        }
    }

    const removeDiary = async (item) => {
        try {
            await ElMessageBox.confirm(
                `确定删除 ${item.diaryDate} 的情绪日记吗？`,
                '删除确认',
                {
                    confirmButtonText: '确定',
                    cancelButtonText: '取消',
                    type: 'warning'
                }
            )
            await deleteEmotionDiary(item.id)
            ElMessage.success('删除成功')
            if (currentDetail.value?.id === item.id) {
                currentDetail.value = null
                detailVisible.value = false
            }
            if (historyList.value.length === 1 && pagination.pageNum > 1) {
                pagination.pageNum -= 1
            }
            await loadHistory()
        } catch (error) {
            if (error !== 'cancel' && error !== 'close') {
                ElMessage.error(error?.message || '删除失败，请稍后重试')
            }
        }
    }

    const iconUrl = new URL('@/assets/images/like.png', import.meta.url).href

    onMounted(loadHistory)
</script>
<style lang="scss" scoped>
    .emotionDiary-container {
    background: linear-gradient(135deg, #fafbfc 0%, #f7f9fc 50%, #f2f6fa 100%);
    .header-section {
        background: linear-gradient(135deg, #7ED321 0%, #F5A623 100%);
        color: white;
        padding: 48px;
        .header-content {
            display: flex;
            align-items: center;
            gap: 12px;
        }
    }
    .content {
        margin: 0 auto;
        width: 980px;
        padding: 20px;
        .diary-card {
            margin-bottom: 20px;
            background: white;
            border-radius: 10px;
            padding: 20px;
            box-shadow: 0 4px 6px rgba(0, 0, 0, 0.05);
            .title {
                margin-bottom: 20px;
                font-size: 25px;
                font-weight: 600;
                color: #374151;
            }
            .section {
                margin-bottom: 20px;
                p {
                    font-size: 15px;
                    color: #6B7280;
                    margin-bottom: 15px;
                }
            }
            .emotion-grid {
                display: flex;
                flex-wrap: wrap;
                gap: 10px;
                .emotion-card {
                    padding: 15px;
                    border: 2px solid #E5E7EB;
                    border-radius: 15px;
                    text-align: center;
                    cursor: pointer;
                    background: #F9FAFB;
                    .emotion-name {
                        margin-top: 10px;
                        padding: 0 75px;
                        color: #374151;
                    }
                    &.selected {
                        border-color: #7ED321;
                        background: #F0FDF4;
                        transform: translateY(-3px);
                    }
                }
            }
            .detail-form {
                .form-label {
                    margin: 10px 0;
                    color: #374151;
                }
                .life-indicators {
                    display: flex;
                    gap: 20px;
                    .indicator-group {
                        flex: 1;
                    }
                }
                .action-buttons {
                    margin-top: 40px
                }
            }
        }
    }
}

.history-card {
    .history-list {
        display: flex;
        flex-direction: column;
        gap: 16px;
    }

    .history-item {
        padding: 18px;
        border: 1px solid #e5e7eb;
        border-radius: 10px;
        background: #fafbfc;
    }

    .history-header {
        display: flex;
        align-items: center;
        justify-content: space-between;
        margin-bottom: 12px;
    }

    .history-date {
        margin-right: 10px;
        color: #374151;
        font-weight: 600;
    }

    .history-content {
        margin: 12px 0;
        color: #4b5563;
        line-height: 1.7;
        white-space: pre-wrap;
    }

    .analysis-summary {
        margin-top: 12px;
        padding: 12px;
        border-radius: 8px;
        background: #f0fdf4;
        color: #4b5563;

        .analysis-title {
            display: flex;
            align-items: center;
            gap: 8px;
            margin-bottom: 6px;
        }

        p {
            margin: 0;
        }
    }

    .el-pagination {
        margin-top: 20px;
        justify-content: center;
    }
}

.detail-analysis {
    margin-top: 20px;

    h3 {
        color: #374151;
    }

    ul {
        margin: 0;
        padding-left: 20px;
    }

    .keyword-tag {
        margin-right: 6px;
        margin-bottom: 4px;
    }
}

@media (max-width: 1024px) {
    .emotionDiary-container .content {
        box-sizing: border-box;
        width: 100%;
    }
}
</style>
