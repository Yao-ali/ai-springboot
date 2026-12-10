import { createRouter, createWebHistory } from 'vue-router'
import BackendLayout from '@/components/BackendLayout.vue'
import AuthLayout from '@/components/AuthLayout.vue'
import FrontendLayout from '@/components/FrontendLayout.vue'
import { getCurrentUser } from '@/api/admin'
import { clearAuthSession, getToken, saveAuthSession } from '@/utils/auth'


// 路由配置
const backendRoutes = [
    {
        path: '/back',
        redirect: '/back/dashboard',
        component: BackendLayout,
        meta: {
            requiresAuth: true,
            requiresAdmin: true
        },
        children: [
            {
                path: 'dashboard',
                component: () => import('@/views/dashboard.vue'),
                meta: {
                    title: '数据分析',
                    icon: 'PieChart'
                }
            },
            {
                path: 'knowledge',
                component: () => import('@/views/knowledge.vue'),
                meta: {
                    title: '知识文章',
                    icon: 'ChatLineSquare'
                }
            },
            {
                path: 'consultations',
                component: () => import('@/views/consultations.vue'),
                meta: {
                    title: '咨询记录',
                    icon: 'Message'
                }
            },
            {
                path: 'emotional',
                component: () => import('@/views/emotional.vue'),
                meta: {
                    title: '情绪日志',
                    icon: 'User'
                }
            }
        ]
    },
    {
        path: '/auth',
        component: AuthLayout,
        children: [
            {
                path: 'login',
                component: () => import('@/views/login.vue'),
                meta: {
                    title: '登录'
                }
            },
            {
                path: 'register',
                component: () => import('@/views/register.vue'),
                meta: {
                    title: '注册'
                }
            }
        ]
    }
]

const frontendRoutes = [
    {
        path: '/',
        component: FrontendLayout,
        children: [
            {
                path: '',
                component: () => import('@/views/home.vue')
            },
            {
                path: 'consultation',
                component: () => import('@/views/consultation.vue')
            },
            {
                path: 'emotion-diary',
                component: () => import('@/views/emotionDiary.vue'),
                meta: {
                    requiresAuth: true
                }
            },
            {
                path: 'knowledge',
                component: () => import('@/views/frontendKnowledge.vue')
            },
            {
                path: 'knowledge/article/:id',
                component: () => import('@/views/articleDetail.vue'),
                props: true
            }
        ]
    }
]

const router = createRouter({
    history: createWebHistory(),
    routes: [ ...backendRoutes, ...frontendRoutes]
})

let validatedToken = null
let validatedUserInfo = null
let pendingValidation = null

const validateSession = async (token) => {
    if (validatedToken === token && validatedUserInfo) {
        return validatedUserInfo
    }
    if (pendingValidation?.token === token) {
        return pendingValidation.promise
    }

    const promise = getCurrentUser()
        .then((userInfo) => {
            const userType = Number(userInfo?.userType)
            if (!userInfo || ![1, 2].includes(userType) || getToken() !== token) {
                throw new Error('登录状态无效')
            }

            saveAuthSession(token, userInfo)
            validatedToken = token
            validatedUserInfo = userInfo
            return userInfo
        })
        .catch(() => {
            if (getToken() === token) {
                clearAuthSession()
            }
            validatedToken = null
            validatedUserInfo = null
            return null
        })
        .finally(() => {
            if (pendingValidation?.token === token) {
                pendingValidation = null
            }
        })

    pendingValidation = { token, promise }
    return promise
}

// 首次进入应用时向后端恢复登录态；后续导航复用本次验证结果。
router.beforeEach(async (to) => {
    const token = getToken()
    const requiresAuth = to.matched.some((record) => record.meta.requiresAuth)
    const requiresAdmin = to.matched.some((record) => record.meta.requiresAdmin)

    if (!token) {
        clearAuthSession()
        if (requiresAuth) {
            return { path: '/auth/login', replace: true }
        }
        return true
    }

    const userInfo = await validateSession(token)
    if (!userInfo) {
        if (to.path === '/auth/login') return true
        return { path: '/auth/login', replace: true }
    }

    const userType = Number(userInfo.userType)
    if (requiresAdmin && userType !== 2) {
        return { path: '/', replace: true }
    }
    if (to.path.startsWith('/auth')) {
        return { path: userType === 2 ? '/back/dashboard' : '/', replace: true }
    }
    if (userType === 2 && !to.path.startsWith('/back')) {
        return { path: '/back/dashboard', replace: true }
    }
    return true
})

export default router
