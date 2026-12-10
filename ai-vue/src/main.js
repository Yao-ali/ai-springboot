import { createApp } from 'vue'
import './style.css'
import App from './App.vue'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import router from './router'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import { createPinia } from 'pinia'
import { registerAuthRedirect } from '@/utils/authNavigation'

const app = createApp(App)

const pinia = createPinia()

registerAuthRedirect(() => {
  if (router.currentRoute.value.path !== '/auth/login') {
    return router.replace('/auth/login')
  }
  return null
})

for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}

app.use(ElementPlus).use(router).use(pinia).mount('#app')
