<template>
    <div class="consultation-container">
        <div class="sidebar">
            <!-- AI助手信息 -->
             <div class="ai-assistant-info">
                <div class="breathing-circle">
                    <el-image :src="iconUrl" style="width: 25px;height:25px" alt="AI助手" />
                </div>
                <h3 class="assistant-name">宁渡AI助手</h3>
                <div class="online-status">
                    <div class="status-dot"></div>
                    在线服务中
                </div>
             </div>
             <!-- 情绪花园 -->
             <div class="emotion-garden">
                <div class="garden-header">
                    <div class="garden-title"> 情绪花园 </div>
                </div>
                <div class="emotion-info">
                    <div class="emotion-name">{{ currentEmotion.label || currentEmotion.primaryEmotion || '中性' }}</div>
                    <div class="emotion-score">{{ currentEmotion.emotionScore }}</div>
                </div>
                <div class="warm-tips">
                    <div class="emotion-status-text">
                        <span class="status-label">今天感觉</span>
                        <span class="status-emotion">{{ currentEmotion.isNegative ? '需要关注' : '很不错' }}</span>
                    </div>
                    <div class="emotion-intensity">
                        <span class="intensity-dots">
                            <span v-for="dot in 3" :key="dot" class="dot" :class="{'active': getIntensityClass(currentEmotion.emotionScore) >= dot}"></span>
                        </span>
                        <span class="intensity-text">
                            {{ getRiskText(currentEmotion.riskLevel) }}
                        </span>
                    </div>
                    <!-- 温暖建议卡片 -->
                     <div class="warm-suggestion" v-if="currentEmotion.suggestion">
                        <div class="suggestion-icon">💝</div>
                        <div class="suggestion-content">
                            <div class="suggestion-title">给你的小建议</div>
                            <div class="suggestion-text">{{ currentEmotion.suggestion }}</div>
                        </div>
                     </div>
                     <!-- 治愈行动 -->
                      <div class="healing-actions" v-if="currentEmotion.improvementSuggestions.length > 0">
                        <div class="actions-title">治愈小行动</div>
                        <div class="actions-list">
                            <div v-for="action in currentEmotion.improvementSuggestions" :key="action" class="action-item">
                                <div class="action-icon">✨</div>
                                <div class="action-text">{{ action }}</div>
                            </div>
                        </div>
                      </div>
                      <!-- 风险提示 -->
                    <div class="risk-notice" v-if="currentEmotion.isNegative && currentEmotion.riskLevel > 1">
                        <div class="notice-icon">🤗</div>
                        <div class="notice-content">
                            <div class="notice-title">温馨提示</div>
                            <div class="notice-text">{{ currentEmotion.riskDescription }}</div>
                        </div>
                    </div>
                </div>
             </div>
             <!-- 会话列表 -->
             <div class="session-history">
                <h4 class="section-title">会话列表</h4>
                <div class="session-list">
                    <div v-for="session in sessionList" :key="session.id" @click="handleSessionClick(session)" class="session-item">
                        <div class="session-info">
                            <div class="session-title">
                                <span>{{ session.sessionTitle }}</span>
                                <div class="session-meta">
                                    <span class="session-time">{{ session.startedAt }}</span>
                                </div>
                                <div class="session-preview">
                                    {{ session.lastMessageContent }}
                                </div>
                                <div class="session-stats">
                                    <span>
                                        <el-icon>
                                            <ChatRound />
                                        </el-icon>
                                        {{ session.messageCount || 0 }}
                                    </span>
                                    <span>
                                        <el-icon>
                                            <Clock />
                                        </el-icon>
                                        {{ session.durationMinutes || 0 }} 分钟
                                    </span>
                                </div>
                            </div>
                            <div class="session-actions">
                                <el-button text type="danger" size="small" @click.stop="handleDeleteSession(session.id)">
                                    <el-icon>
                                        <DeleteFilled />
                                    </el-icon>
                                </el-button>
                            </div>
                        </div>
                    </div>
                </div>
             </div>
        </div>
        <div class="chat-main">
            <div class="chat-header">
                <div class="header-left">
                    <div class="chat-avatar">
                        <el-image :src="iconUrl1" style="width: 30px;height: 30px" />
                    </div>
                    <div class="chat-info">
                        <h2>宁渡AI助手</h2>
                        <p>您的贴心AI心理健康助手</p>
                    </div>
                </div>
                <el-button circle @click="createNewFrontendSession" title="新建会话">
                    <el-icon>
                        <Plus />
                    </el-icon>
                </el-button>
            </div>
            <!-- 聊天消息区域 -->
            <div class="chat-messages">
                <!-- 欢迎用语 -->
                <div class="message-item ai-message" v-if="messages.length === 0">
                    <div class="message-avatar">
                        <el-image :src="iconUrl" style="width: 18px;height: 18px" />
                    </div>
                    <div class="message-content">
                        <div class="message-bubble">
                            <p>您好！我是小暖，您的AI心理健康助手。很高兴陪伴您，为您提供温暖的心理支持。请告诉我，今天您感觉怎么样？有什么想要分享的吗？</p>
                        </div>
                        <div class="message-time">刚刚</div>
                    </div>
                </div>
                <!-- 消息列表 -->
                <div v-for="msg in messages" :key="msg.id" class="message-item" :class="msg.senderType === 1 ?  'user-message' : 'ai-message'">
                    <div class="message-avatar">
                        <el-image v-if="msg.senderType === 1" style="width: 18px; height:18px" :src="iconUrl2"></el-image>
                        <el-image v-if="msg.senderType === 2" style="width: 18px; height:18px" :src="iconUrl"></el-image>
                    </div>
                    <div class="message-content">
                        <div class="message-bubble">
                            <!-- AI正在思考中 -->
                            <div v-if="msg.senderType === 2 && isAiTyping && !msg.content" class="typing-indicator">
                                <div class="typing-dot"></div>
                                <div class="typing-dot"></div>
                                <div class="typing-dot"></div>
                            </div>
                            <!-- AI错误提示 -->
                            <div v-else-if="msg.isError" class="error-message">
                                <p>{{ msg.content }}</p>
                            </div>
                            <!-- AI正常返回消息 -->
                             <MarkdownRenderer v-else-if="msg.senderType === 2 && !msg.isError" :content="msg.content" :is-ai-message="true" />
                             <p v-else-if="msg.content" v-html="formatMessageContent(msg.content)"></p>
                             <div
                                v-if="msg.senderType === 2 && !msg.isError && msg.sources?.length"
                                class="message-sources">
                                <div class="sources-heading">参考知识</div>
                                <div class="sources-list">
                                    <div v-for="source in msg.sources" :key="source.chunkId || source.articleId" class="source-item">
                                        <el-icon class="source-icon"><Reading /></el-icon>
                                        <div class="source-copy">
                                            <router-link v-if="source.articleId" :to="sourceArticlePath(source.articleId)" class="source-title">
                                                {{ source.title }}
                                            </router-link>
                                            <span v-else class="source-title">{{ source.title }}</span>
                                            <div v-if="source.page || source.section" class="source-category">
                                                {{ [source.page ? `第 ${source.page} 页` : '', source.section].filter(Boolean).join(' · ') }}
                                            </div>
                                            <div v-if="source.excerpt" class="source-category">{{ source.excerpt }}</div>
                                            <div v-if="source.categoryName" class="source-category">
                                                {{ source.categoryName }}
                                            </div>
                                        </div>
                                    </div>
                                </div>
                             </div>
                         </div>
                        <div class="message-time">{{ msg.senderType === 2 && isAiTyping ? '正在输入中...' : msg.createdAt }}</div>
                    </div>
                </div>
            </div>
            <!-- 消息输入区域 -->
            <div class="chat-input">
                <div class="input-container">
                    <el-input
                        v-model="userMessage"
                        placeholder="请输入您想要分享的内容..."
                        type="textarea"
                        :rows="3"
                        :disabled="isAiTyping"
                        @keydown="handleKeyDown"
                        class="message-input"
                        clearable />
                        <div class="input-footer">
                            <span>按Enter发送，Shift+Enter换行</span>
                            <span>{{ userMessage.length }}/500</span>
                        </div>
                </div>
                <el-button :disabled="isAiTyping || !userMessage.trim() || userMessage.length > 500" type="primary" class="send-btn" @click="sendMessage">
                    <el-icon>
                        <Promotion />
                    </el-icon>
                </el-button>
            </div>
        </div>
    </div>
</template>
<script setup>
import { ref, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { startSession, getSessionList, deleteSession, getSessionDetail, getSessionEmotion } from '@/api/frontend'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ChatRound, DeleteFilled, Plus, Promotion, Reading } from '@element-plus/icons-vue'
import { fetchEventSource } from '@microsoft/fetch-event-source'
import MarkdownRenderer from '@/components/MarkdownRenderer.vue'

const iconUrl = new URL('@/assets/images/robot-fill.png', import.meta.url).href
const iconUrl1 = new URL('@/assets/images/like.png', import.meta.url).href
const iconUrl2 = new URL('@/assets/images/users.png', import.meta.url).href

const createDefaultEmotion = () => ({
    primaryEmotion: '中性',
    emotionScore: 50,
    isNegative: false,
    riskLevel: 0,
    suggestion: '情绪状态平稳',
    improvementSuggestions: [],
    riskDescription: '当前暂无需要特别关注的情绪风险',
    label: '中性',
    icon: '😐',
    keywords: []
})

const activeStreamController = ref(null)

const stopActiveStream = () => {
    if (activeStreamController.value) {
        activeStreamController.value.abort()
        activeStreamController.value = null
    }
    isAiTyping.value = false
}

// 新建会话
const createNewFrontendSession = () => {
    stopActiveStream()
    currentSession.value = {
        sessionId: null,
        status: 'TEMP',
        sessionTitle: '新对话'
    }
    messages.value = []
    currentEmotion.value = createDefaultEmotion()
}

// 定义一个当前会话对象
const currentSession = ref(null)
const sessionList = ref([])

// 定义对话消息
const messages = ref([])
// 定义用户输入消息
const userMessage = ref('')
// 定义AI助手是否正在输入
const isAiTyping = ref(false)

// 情绪花园
const currentEmotion = ref(createDefaultEmotion())

const loadSessionEmotion = async (sessionId) => {
    const numericSessionId = Number(sessionId)
    if (!Number.isInteger(numericSessionId) || numericSessionId <= 0) return

    try {
        const emotion = await getSessionEmotion(numericSessionId)
        if (emotion && currentSession.value?.sessionId === numericSessionId) {
            currentEmotion.value = {
                ...createDefaultEmotion(),
                ...emotion,
                improvementSuggestions: Array.isArray(emotion.improvementSuggestions)
                    ? emotion.improvementSuggestions
                    : [],
                keywords: Array.isArray(emotion.keywords) ? emotion.keywords : []
            }
        }
    } catch (error) {
        console.warn('暂时无法加载情绪分析：', error)
    }
}

const getIntensityClass = (score) => {
    if (score >= 61) {
        return 3
    }
    if (score >= 31) {
        return 2
    }
    return 1
}

const getRiskText = (level) => {
    switch (level) {
        case 0:
            return '正常'
        case 1:
            return '关注'
        case 2:
            return '预警'
        case 3:
            return '危机'
        default:
            return '正常'
    }
}

// 定义处理键盘事件
const handleKeyDown = (e) => {
    if (e.key === 'Enter' && !e.shiftKey) {
        e.preventDefault()
        sendMessage()
    }
}

// 用户发送消息
const sendMessage = () => {
    if (!userMessage.value.trim()) return

    if (isAiTyping.value) {
        ElMessage.error('AI助手正在输入中，请稍后')
        return
    }

    const message = userMessage.value.trim()
    userMessage.value = ''

    // 如果没有会话或者是临时会话，就需要创建一个新的会话
    if (!currentSession.value) {
        currentSession.value = {
            sessionId: null,
            status: 'TEMP',
            sessionTitle: '新对话'
        }
    }

    if (currentSession.value.status === 'TEMP') {
       startNewSession(message)
    } else {
        // 继续现有会话
        messages.value.push({
            id: Date.now(),
            senderType: 1,
            content: message,
            createdAt: new Date().toISOString()
        })
        startAIResponse(currentSession.value.sessionId, message)
    }
}

const startNewSession = async (message) => {
    const sessionParams = {
        initialMessage: message,
        sessionTitle: currentSession.value?.sessionTitle === '新对话'
            ? `宁渡AI助手 - ${new Date().toLocaleString()}`
            : currentSession.value?.sessionTitle
    }

    try {
        const result = await startSession(sessionParams)
        const numericSessionId = Number(result?.sessionId)
        if (!Number.isInteger(numericSessionId) || numericSessionId <= 0) {
            throw new Error('后端返回的会话ID无效')
        }

        currentSession.value = {
            sessionId: numericSessionId,
            status: result.status,
            sessionTitle: sessionParams.sessionTitle
        }
        messages.value.push({
            id: Date.now(),
            senderType: 1,
            content: message,
            createdAt: new Date().toISOString()
        })
        getSessionPage()
        startAIResponse(numericSessionId, message)
    } catch (error) {
        userMessage.value = message
        ElMessage.error(error?.message || '创建咨询会话失败，请重试')
    }
}

const startAIResponse = (sessionId, message) => {
    if (isAiTyping.value) {
        ElMessage.error('AI助手正在输入中，请稍后')
        return
    }

    const numericSessionId = Number(sessionId)
    if (!Number.isInteger(numericSessionId) || numericSessionId <= 0) {
        ElMessage.error('会话状态异常，请重新选择会话')
        return
    }

    isAiTyping.value = true
    const aiMessage = {
        id: `ai_${Date.now()}_${Math.random().toString(36).slice(2, 11)}`,
        senderType: 2,
        content: '',
        createdAt: new Date().toISOString(),
        isError: false,
        sources: []
    }
    messages.value.push(aiMessage)

    const ctrl = new AbortController()
    activeStreamController.value = ctrl
    let completed = false

    // 恢复原项目已经验证可实时工作的 SSE 客户端。
    fetchEventSource('/api/psychological-chat/stream', {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
            'Token': localStorage.getItem('token') || '',
            'Accept': 'text/event-stream'
        },
        body: JSON.stringify({
            sessionId: numericSessionId,
            userMessage: message
        }),
        signal: ctrl.signal,
        onopen: async (response) => {
            if (response.status === 429) {
                let payload = null
                try {
                    payload = await response.json()
                } catch {
                    // 429响应体异常时仍使用稳定的本地提示。
                }
                const rateLimitError = new Error(payload?.msg || '发送过于频繁，请稍后再试')
                rateLimitError.isRateLimited = true
                throw rateLimitError
            }
            const contentType = response.headers.get('Content-Type') || ''
            if (!response.ok || !contentType.includes('text/event-stream')) {
                throw new Error(`流式服务连接失败（${response.status}）`)
            }
        },
        onmessage: (event) => {
            const raw = event.data.trim()
            // 必须从响应式数组重新取得 Proxy；不能修改 push 前保留的原始对象引用，
            // 否则内容虽已累计，Vue 只会在 done 引发其他状态更新时一次性重绘。
            const currentAiMessage = messages.value.find(item => item.id === aiMessage.id)
            if (event.event === 'done') {
                completed = true
                isAiTyping.value = false
                ctrl.abort()
                getSessionPage()
                if (currentSession.value?.sessionId === numericSessionId) {
                    loadSessionEmotion(numericSessionId)
                }
                return
            }
            if (!raw) return

            let payload
            try {
                payload = JSON.parse(raw)
            } catch {
                throw new Error('AI返回的数据格式异常，请重试')
            }

            if (event.event === 'error' || String(payload.code) !== '200') {
                throw new Error(payload.msg || 'AI回复失败，请重试')
            }
            if (event.event === 'message' && payload.data?.content && currentAiMessage) {
                currentAiMessage.content += payload.data.content
                nextTick()
            }
            if (event.event === 'sources' && currentAiMessage) {
                const sources = Array.isArray(payload.data?.sources) ? payload.data.sources : []
                currentAiMessage.sources = sources
                    .filter(source => source?.title && (source.articleId
                        || (source.sourceType === 'knowledge_document' && source.documentId && source.chunkId)))
                nextTick()
            }
        },
        onclose: () => {
            if (!completed) {
                throw new Error('AI连接意外中断，请重试')
            }
        },
        onerror: (error) => {
            if (!completed && !ctrl.signal.aborted && !error?.isRateLimited) {
                const currentAiMessage = messages.value.find(item => item.id === aiMessage.id)
                handleError(error, currentAiMessage)
            }
            throw error
        }
    }).catch(error => {
        const currentAiMessage = messages.value.find(item => item.id === aiMessage.id)
        if (error?.isRateLimited) {
            messages.value = messages.value.filter(item => item.id !== aiMessage.id)
            isAiTyping.value = false
            ElMessage.warning(error.message || '发送过于频繁，请稍后再试')
            return
        }
        if (!completed && !ctrl.signal.aborted && !currentAiMessage?.isError) {
            handleError(error, currentAiMessage)
        }
    }).finally(() => {
        if (activeStreamController.value === ctrl) {
            activeStreamController.value = null
        }
        if (!completed) {
            isAiTyping.value = false
        }
    })
}

const handleError = (error, targetMessage) => {
    const message = typeof error === 'string'
        ? error
        : error?.message || 'AI回复失败，请重试'
    if (targetMessage) {
        targetMessage.content = message
        targetMessage.isError = true
    }
    isAiTyping.value = false
    ElMessage.error(message)
}

const getSessionPage = async () => {
    try {
        const result = await getSessionList({
            pageNum: 1,
            pageSize: 10
        })
        sessionList.value = Array.isArray(result?.records) ? result.records : []
    } catch (error) {
        console.error('加载咨询会话列表失败：', error)
    }
}

// 获取会话数据
const handleSessionClick = async (session) => {
    const numericSessionId = Number(session.id)
    if (!Number.isInteger(numericSessionId) || numericSessionId <= 0) return

    stopActiveStream()
    currentSession.value = {
        sessionId: numericSessionId,
        status: 'ACTIVE',
        sessionTitle: session.sessionTitle
    }
    messages.value = []
    currentEmotion.value = createDefaultEmotion()

    try {
        const history = await getSessionDetail(numericSessionId)
        if (currentSession.value?.sessionId === numericSessionId) {
            messages.value = Array.isArray(history) ? history : []
        }
    } catch (error) {
        ElMessage.error(error?.message || '加载聊天记录失败')
    }
    loadSessionEmotion(numericSessionId)
}

const handleDeleteSession = async (sessionId) => {

    try {

        // 1. 二次确认，防止误删
        await ElMessageBox.confirm(
            '删除后，该会话的聊天记录也会一起删除，确定继续吗？',
            '删除咨询记录',
            {
                confirmButtonText: '确定删除',
                cancelButtonText: '取消',
                type: 'warning'
            }
        )

        const numericSessionId = Number(sessionId)
        const deletingCurrent = currentSession.value?.sessionId === numericSessionId
        if (deletingCurrent) {
            stopActiveStream()
        }

        // 2. 调用后端删除接口
        await deleteSession(numericSessionId)

        ElMessage.success('删除成功')

        // 3. 如果删除的是当前正在查看的会话
        if (deletingCurrent) {
            messages.value = []
            currentSession.value = null
            currentEmotion.value = createDefaultEmotion()
        }

        // 4. 重新加载历史会话列表
        await getSessionPage()

    } catch (error) {

        /*
         * 用户点击“取消”时，
         * Element Plus 也会进入 catch，
         * 所以不需要提示删除失败。
         */
        if (error !== 'cancel' &&
                error !== 'close') {

            console.error(
                '删除咨询会话失败：',
                error
            )
            ElMessage.error(error?.message || '删除咨询会话失败')
        }
    }
}

// 简单的换行逻辑
const formatMessageContent = (content) => {
    return String(content)
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;')
        .replace(/'/g, '&#039;')
        .replace(/\n/g, '<br>')
}

const sourceArticlePath = (articleId) => `/knowledge/article/${encodeURIComponent(articleId)}`

onMounted(() => {
    // 初始化时获取会话列表
    getSessionPage()
    // 初始化时创建一个新会话
    createNewFrontendSession()
})

onBeforeUnmount(() => {
    stopActiveStream()
})
</script>
<style scoped lang="scss">
.consultation-container {
    margin: 0 auto;
    width: 1200px;
    display: flex;
    gap: 20px;
    padding: 20px;
    .sidebar {
        width: 320px;
        .ai-assistant-info {
            margin-bottom: 20px;
            background: linear-gradient(135deg, rgba(255, 255, 255, 0.9) 0%, rgba(255, 252, 248, 0.95) 100%);
            border-radius: 16px;
            padding: 16px;
            box-shadow: 0 8px 32px rgba(251, 146, 60, 0.06), 0 2px 8px rgba(0, 0, 0, 0.04);
            border: 1px solid rgba(251, 146, 60, 0.08);
            backdrop-filter: blur(10px);
            transition: all 0.3s ease;
            .breathing-circle {
                width: 60px;
                height: 60px;
                background: linear-gradient(135deg, #fb923c 0%, #f59e0b 100%);
                border-radius: 50%;
                display: flex;
                align-items: center;
                justify-content: center;
                margin: 0 auto 12px;
                animation: breathing 4s ease-in-out infinite;
                box-shadow: 0 6px 24px rgba(251, 146, 60, 0.25);
                position: relative;
            }
            .assistant-name {
                font-size: 16px;
                font-weight: 700;
                background: linear-gradient(135deg, #fb923c, #f59e0b);
                -webkit-background-clip: text;
                -webkit-text-fill-color: transparent;
                text-align: center;
                background-clip: text;
                margin: 0 0 12px;
            }
            .online-status {
                display: flex;
                align-items: center;
                justify-content: center;
                color: #059669;
                font-size: 12px;
                font-weight: 600;
                .status-dot {
                    width: 8px;
                    height: 8px;
                    background: #059669;
                    border-radius: 50%;
                    margin-right: 8px;
                    animation: pulse 2s infinite;
                    box-shadow: 0 0 8px rgba(5, 150, 105, 0.4);
                }
            }
        }
        .session-history {
            background: white;
            border-radius: 16px;
            padding: 16px;
            box-shadow: 0 2px 12px rgba(0, 0, 0, 0.1);
            margin-bottom: 20px;
            min-height: 250px;
            display: flex;
            flex-direction: column;
            .section-title {
                font-size: 16px;
                font-weight: 600;
                color: #333;
                margin: 0 0 16px;
                display: flex;
                align-items: center;
                justify-content: space-between;
                
            }
            .session-list {
                overflow-y: auto;
                max-height: 200px;
                scrollbar-width: thin;
                scrollbar-color: rgba(64, 150, 255, 0.3) transparent;
                .session-item {
                    position: relative;
                    display: flex;
                    align-items: flex-start;
                    gap: 12px;
                    padding: 12px;
                    margin-bottom: 8px;
                    border-radius: 12px;
                    cursor: pointer;
                    transition: all 0.3s ease;
                    border: 2px solid transparent;
                    &:hover {
                        background: #f8f9ff;
                        border-color: #e6f0ff;
                    }
                    &.active {
                        background: #e6f0ff;
                        border-color: #4096ff;
                    }
                    .session-info {
                        flex: 1;
                        .session-title {
                            font-weight: 500;
                            font-size: 14px;
                            color: #333;
                            margin-bottom: 4px;
                            white-space: nowrap;
                            overflow: hidden;
                            text-overflow: ellipsis;
                            .session-meta {
                                display: flex;
                                align-items: center;
                                gap: 8px;
                                margin-bottom: 6px;
                                .session-time {
                                    font-size: 12px;
                                    color: #999;
                                }
                            }
                            .session-preview {
                                width: 200px;
                                font-size: 12px;
                                color: #666;
                                margin-bottom: 6px;
                                white-space: nowrap;
                                overflow: hidden;
                                text-overflow: ellipsis;
                            }
                            .session-stats {
                                display: flex;
                                align-items: center;
                                gap: 12px;
                                span {
                                    font-size: 12px;
                                    color: #999;
                                    display: flex;
                                    align-items: center;
                                    gap: 4px;
                                }
                            }
                        }
                        .session-actions {
                            position: absolute;
                            top: 10px;
                            right: 12px;
                        }
                    }
                }
                .no-sessions-text {
                    text-align: center;
                    font-size: 14px;
                    color: #999;
                }
            }
        }
        .emotion-garden {
            background: linear-gradient(135deg, #fef9e7 0%, #fcf4e6 50%, #f6f0e8 100%);
            border-radius: 20px;
            padding: 16px;
            margin-bottom: 20px;
            box-shadow: 0 8px 32px rgba(252, 244, 230, 0.8);
            border: 1px solid rgba(255, 255, 255, 0.2);
            position: relative;
            overflow: hidden;
            min-height: 300px;
            
            .garden-header {
                display: flex;
                align-items: center;
                justify-content: space-between;
                margin-bottom: 20px;
                position: relative;
                z-index: 2;
                .garden-title {
                    display: flex;
                    align-items: center;
                    gap: 8px;
                    font-size: 16px;
                    font-weight: 600;
                    color: #8b4513;
                }
            }
            .emotion-info {
                margin: 0 auto;
                width: 80px;
                height: 80px;
                border-radius: 50%;
                display: flex;
                flex-direction: column;
                align-items: center;
                justify-content: center;
                z-index: 10;
                box-shadow: 0 4px 16px rgba(0, 0, 0, 0.1);
                border: 2px solid rgba(255, 255, 255, 0.8);
                background: linear-gradient(135deg, #ff9a9e 0%, #fecfef 50%, #fecfef 100%);
                color: #fff;
                .emotion-name {
                    font-size: 15px;
                    font-weight: 600;
                    line-height: 1;
                    margin-bottom: 2px;
                }
                .emotion-score {
                    font-size: 14px;
                    font-weight: 700;
                    opacity: 0.9;
                }
            }
            .warm-tips {
                text-align: center;
                margin-bottom: 16px;
                .emotion-status-text {
                    margin-bottom: 12px;
                    .status-label {
                        font-size: 14px;
                        color: #8b7355;
                        margin-right: 8px;
                    }
                    .status-emotion {
                        font-size: 16px;
                        font-weight: 600;
                        padding: 4px 12px;
                        border-radius: 16px;
                        display: inline-block;
                    }
                }
                .emotion-intensity {
                    margin-bottom: 16px;
                    display: flex;
                    align-items: center;
                    justify-content: center;
                    gap: 8px;
                    .intensity-dots {
                        display: flex;
                        gap: 4px;
                        .dot {
                            width: 8px;
                            height: 8px;
                            border-radius: 50%;
                            background: #e0e0e0;
                            transition: all 0.3s ease;
                            &.active {
                                background: linear-gradient(135deg, #ff9a9e, #fecfef);
                                transform: scale(1.2);
                                box-shadow: 0 2px 8px rgba(255, 154, 158, 0.4);
                            }
                        }
                    }
                    .intensity-text {
                        font-size: 12px;
                        color: #8b7355;
                        font-weight: 500;
                    }
                }
                .warm-suggestion {
                    background: linear-gradient(135deg, rgba(255, 255, 255, 0.95), rgba(255, 255, 255, 0.8));
                    border-radius: 16px;
                    padding: 12px;
                    margin-bottom: 16px;
                    display: flex;
                    align-items: flex-start;
                    gap: 10px;
                    border: 1px solid rgba(255, 255, 255, 0.6);
                    box-shadow: 0 6px 20px rgba(0, 0, 0, 0.08);
                    .suggestion-icon {
                        font-size: 20px;
                        flex-shrink: 0;
                        margin-top: 2px;
                    }
                    .suggestion-content {
                        text-align: left;
                        flex: 1;
                        .suggestion-title {
                            font-size: 14px;
                            font-weight: 600;
                            color: #8b7355;
                            margin-bottom: 6px;
                        }
                        .suggestion-text {
                            font-size: 13px;
                            color: #6b5b47;
                            line-height: 1.5;
                        }
                    }
                }
                .healing-actions {
                    margin-bottom: 16px;
                    .actions-title {
                        display: flex;
                        align-items: center;
                        justify-content: center;
                        gap: 8px;
                        font-size: 14px;
                        font-weight: 600;
                        color: #8b7355;
                        margin-bottom: 16px;
                    }
                    .actions-list {
                        display: flex;
                        flex-direction: column;
                        gap: 10px;
                        .action-item {
                            background: linear-gradient(135deg, rgba(255, 255, 255, 0.9), rgba(255, 255, 255, 0.7));
                            border-radius: 12px;
                            padding: 12px;
                            display: flex;
                            align-items: center;
                            gap: 10px;
                            border: 1px solid rgba(255, 255, 255, 0.5);
                            box-shadow: 0 4px 12px rgba(0, 0, 0, 0.06);
                            text-align: left;
                            .action-icon {
                                font-size: 14px;
                                color: #ffd700;
                                flex-shrink: 0;
                            }
                            .action-text {
                                font-size: 12px;
                                color: #6b5b47;
                                line-height: 1.4;
                                flex: 1;
                            }
                        }
                    }
                }
                .risk-notice {
                    background: linear-gradient(135deg, #fff9e6, #ffeaa7);
                    border-radius: 16px;
                    padding: 16px;
                    display: flex;
                    align-items: flex-start;
                    gap: 12px;
                    border: 1px solid rgba(255, 234, 167, 0.6);
                    box-shadow: 0 6px 20px rgba(255, 234, 167, 0.3);
                    .notice-icon {
                        font-size: 20px;
                        flex-shrink: 0;
                        margin-top: 2px;
                    }
                    .notice-content {
                        flex: 1;
                        .notice-title {
                            font-size: 14px;
                            font-weight: 600;
                            color: #d4840f;
                            margin-bottom: 6px;
                        }
                        .notice-text {
                            font-size: 13px;
                            color: #b8740c;
                            line-height: 1.5;
                        }
                    }
                }
            }
        }
    }
    .chat-main {
        background: linear-gradient(135deg, rgba(255, 255, 255, 0.95) 0%, rgba(255, 252, 250, 0.98) 100%);
        border-radius: 20px;
        box-shadow: 0 12px 40px rgba(251, 146, 60, 0.08), 0 4px 16px rgba(0, 0, 0, 0.04);
        border: 1px solid rgba(251, 146, 60, 0.1);
        backdrop-filter: blur(10px);
        display: flex;
        flex-direction: column;
        overflow: hidden;
        flex: 1;
        .chat-header {
            background: linear-gradient(135deg, #fb923c 0%, #f59e0b 100%);
            color: white;
            padding: 20px 24px;
            display: flex;
            align-items: center;
            justify-content: space-between;
            position: relative;
            flex-shrink: 0;
            .header-left {
                display: flex;
                align-items: center;
                .chat-avatar {
                    width: 48px;
                    height: 48px;
                    background: rgba(255, 255, 255, 0.25);
                    border-radius: 50%;
                    display: flex;
                    align-items: center;
                    justify-content: center;
                    margin-right: 16px;
                    box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1);
                    position: relative;
                    z-index: 1;
                }
                .chat-info {
                    h2 {
                        font-size: 20px;
                        font-weight: 700;
                        margin-bottom: 4px;
                    }
                    p {
                        font-size: 14px;
                    }
                }
            }
        }
        .chat-messages {
            flex: 1;
            overflow-y: auto;
            padding: 24px;
            display: flex;
            flex-direction: column;
            gap: 16px;
            background: linear-gradient(135deg, rgba(255, 255, 255, 0.02) 0%, rgba(255, 252, 248, 0.05) 100%);
            min-height: 0;
            max-height: calc(100vh - 200px);
            scrollbar-width: thin;
            scrollbar-color: rgba(251, 146, 60, 0.3) transparent;
            .message-item {
                display: flex;
                align-items: flex-start;
                gap: 12px;
                .message-avatar {
                    width: 32px;
                    height: 32px;
                    border-radius: 50%;
                    display: flex;
                    align-items: center;
                    justify-content: center;
                    font-size: 14px;
                    color: white;
                    flex-shrink: 0;
                }
                &.ai-message {
                    .message-avatar {
                        background: linear-gradient(135deg, #fb923c, #f59e0b);
                        box-shadow: 0 4px 12px rgba(251, 146, 60, 0.3);
                    }
                }
                &.user-message {
                    .message-avatar {
                        background: linear-gradient(135deg, #6b7280, #4b5563);
                        box-shadow: 0 4px 12px rgba(107, 114, 128, 0.3);
                    }
                }
                .message-content {
                    max-width: 70%;
                    .message-bubble {
                        background: linear-gradient(135deg, rgba(255, 255, 255, 0.9) 0%, rgba(255, 252, 248, 0.95) 100%);
                        border-radius: 16px;
                        padding: 12px 16px;
                        position: relative;
                        animation: fadeInUp 0.4s ease-out;
                        border: 1px solid rgba(251, 146, 60, 0.1);
                        box-shadow: 0 4px 16px rgba(251, 146, 60, 0.05);
                        .typing-indicator {
                            display: flex;
                            gap: 4px;
                            padding: 8px 0;
                            .typing-dot {
                                width: 8px;
                                height: 8px;
                                background: #ccc;
                                border-radius: 50%;
                                animation: typing 1.5s ease-in-out infinite;
                                &:nth-child(2) {
                                    animation-delay: 0.2s;
                                }
                                &:nth-child(3) {
                                    animation-delay: 0.4s;
                                }   
                            }
                        }
                        /* 错误消息样式 */
                        .error-message {
                            background: linear-gradient(135deg, #FEF2F2 0%, #FECACA 100%);
                            border: 1px solid #F87171;
                            border-radius: 12px;
                            padding: 12px 16px;
                            color: #991B1B;
                            font-weight: 500;
                            display: flex;
                            align-items: center;
                            gap: 8px;
                        }
                        .message-sources {
                            margin-top: 14px;
                            padding-top: 12px;
                            border-top: 1px solid rgba(120, 113, 108, 0.16);

                            .sources-heading {
                                margin-bottom: 9px;
                                color: #57534e;
                                font-size: 13px;
                                font-weight: 600;
                            }

                            .sources-list {
                                display: flex;
                                flex-direction: column;
                                gap: 9px;
                            }

                            .source-item {
                                display: flex;
                                align-items: flex-start;
                                gap: 8px;
                            }

                            .source-icon {
                                margin-top: 2px;
                                color: #f59e0b;
                                flex-shrink: 0;
                            }

                            .source-copy {
                                min-width: 0;
                            }

                            .source-title {
                                color: #9a5b13;
                                font-size: 13px;
                                font-weight: 500;
                                line-height: 1.45;
                                text-decoration: none;

                                &:hover {
                                    color: #ea580c;
                                    text-decoration: underline;
                                }
                            }

                            .source-category {
                                margin-top: 2px;
                                color: #a8a29e;
                                font-size: 12px;
                                line-height: 1.4;
                            }
                        }
                    }
                    .message-time {
                        font-size: 12px;
                        color: #999;
                        margin-top: 4px;
                    }
                }
            }
        }
        .chat-input {
            border-top: 1px solid rgba(251, 146, 60, 0.1);
            padding: 20px 24px;
            display: flex;
            gap: 12px;
            align-items: flex-end;
            background: linear-gradient(135deg, rgba(255, 255, 255, 0.5) 0%, rgba(255, 252, 248, 0.7) 100%);
            backdrop-filter: blur(10px);
            flex-shrink: 0;
            .input-container {
                flex: 1;
            }
            .input-footer {
                display: flex;
                justify-content: space-between;
                align-items: center;
                font-size: 12px;
                color: #78716c;
                font-weight: 500;
            }
            .send-btn {
                height: 60px;
                width: 60px;
                border-radius: 16px;
                background: linear-gradient(135deg, #fb923c 0%, #f59e0b 100%) !important;
                border: none !important;
                box-shadow: 0 6px 20px rgba(251, 146, 60, 0.25);
                transition: all 0.3s ease;
            }

        }

    }
}
</style>
