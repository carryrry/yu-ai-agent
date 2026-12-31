<template>
  <div class="love-master-container">
    <div class="header">
      <div class="back-button" @click="goBack">返回</div>
      <h1 class="title">AI恋爱大师</h1>
      <div class="chat-id">
        <span v-if="currentUser">{{ currentUser.username }}{{ currentUser.vip ? ' · VIP' : '' }}</span>
        <span v-else>未登录</span>
        ｜ 会话ID: {{ chatId }}
      </div>
    </div>
    
    <div class="content-wrapper">
      <div class="chat-area">
        <ChatRoom 
          :messages="messages" 
          :connection-status="connectionStatus"
          ai-type="love"
          @send-message="sendMessage"
        />
      </div>

      <!-- 知识库无法解答时：提交工单 -->
      <div v-if="showTicketPanel" class="ticket-panel">
        <div class="ticket-title">提交工单（转人工客服）</div>
        <p class="ticket-desc">使用人工客服前请先登录。系统会按账号识别是否 VIP，并发送「已受理」回执。</p>
        <div v-if="!currentUser" class="login-box">
          <label class="ticket-label">用户账号</label>
          <input v-model="loginForm.username" class="ticket-input" placeholder="普通用户 user1 / 会员 vip1" />
          <label class="ticket-label">密码</label>
          <input v-model="loginForm.password" class="ticket-input" type="password" placeholder="user123 或 vip123" />
          <div class="ticket-actions">
            <button class="ticket-btn primary" @click="loginUser" :disabled="loginSubmitting">
              {{ loginSubmitting ? '登录中...' : '登录后提交工单' }}
            </button>
          </div>
          <p v-if="loginError" class="login-error">{{ loginError }}</p>
        </div>
        <template v-else>
          <p class="ticket-desc">当前用户：{{ currentUser.username }}，{{ currentUser.vip ? 'VIP 会员，排队优先' : '普通用户' }}</p>
          <label class="ticket-label">绑定邮箱</label>
          <input v-model="ticketForm.email" class="ticket-input" type="email" placeholder="用于接收受理回执" />
          <label class="ticket-label">问题补充（可选）</label>
          <textarea v-model="ticketForm.description" class="ticket-textarea" rows="3" placeholder="可补充产品问题细节" />
          <div class="ticket-actions">
            <button class="ticket-btn secondary" @click="showTicketPanel = false" :disabled="ticketSubmitting">取消</button>
            <button class="ticket-btn primary" @click="submitTicket" :disabled="ticketSubmitting">
              {{ ticketSubmitting ? '提交中...' : '提交工单并等待人工接入' }}
            </button>
          </div>
        </template>
        <div v-if="ticketResult" class="ticket-result">{{ ticketResult }}</div>
      </div>

      <div v-if="humanTicketId" class="ticket-panel human-panel">
        <div class="ticket-title">人工客服会话</div>
        <p class="ticket-desc">
          工单号：{{ humanTicketId }} ｜ 状态：{{ humanStatusText }}
          <span v-if="humanVip"> ｜ VIP 优先</span>
        </p>
      </div>
    </div>
    
    <div class="footer-container">
      <AppFooter />
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { useHead } from '@vueuse/head'
import ChatRoom from '../components/ChatRoom.vue'
import AppFooter from '../components/AppFooter.vue'
import {
  chatWithCustomerService,
  createSupportTicket,
  getSupportTicket,
  listUserTicketMessages,
  sendUserTicketMessage,
  connectUserSessionSSE,
  loginCsUser,
  getCsUserMe
} from '../api'

useHead({
  title: 'AI恋爱大师 - 鱼皮AI超级智能体应用平台',
  meta: [
    {
      name: 'description',
      content: 'AI恋爱大师是鱼皮AI超级智能体应用平台的专业情感顾问，帮你解答各种恋爱问题，提供情感建议'
    },
    {
      name: 'keywords',
      content: 'AI恋爱大师,情感顾问,恋爱咨询,AI聊天,情感问题,鱼皮,AI智能体'
    }
  ]
})

const router = useRouter()
const messages = ref([])
const chatId = ref('')
const connectionStatus = ref('disconnected')
const showTicketPanel = ref(false)
const ticketSubmitting = ref(false)
const ticketResult = ref('')
const lastUserQuestion = ref('')
const ticketForm = ref({
  email: '',
  description: ''
})
const loginForm = ref({ username: '', password: '' })
const loginSubmitting = ref(false)
const loginError = ref('')
const currentUser = ref(null)
const humanTicketId = ref('')
const humanSessionId = ref('')
const humanStatus = ref('')
const humanStatusText = ref('')
const humanVip = ref(false)
const timeoutNotified = ref(false)
let ticketPollTimer = null
let humanEventSource = null
const seenHumanMessageIds = new Set()

const generateChatId = () => {
  return 'love_' + Math.random().toString(36).substring(2, 10)
}

const addMessage = (content, isUser) => {
  messages.value.push({
    content,
    isUser,
    time: new Date().getTime()
  })
}

const sendMessage = async (message) => {
  if (humanStatus.value === 'WAITING') {
    addMessage('工单已提交，正在等待人工客服接入，请稍候。', false)
    return
  }
  if (humanStatus.value === 'EMERGENCY') {
    addMessage('当前客服繁忙，工单正在紧急转接，请稍候。', false)
    return
  }
  if (humanStatus.value === 'WAIT_TIMEOUT' || humanStatus.value === 'CLOSED') {
    addMessage('本次人工服务已结束。如需继续咨询，请重新提问。', false)
    return
  }
  if (humanStatus.value === 'SERVING') {
    addMessage(message, true)
    try {
      await sendUserTicketMessage(humanTicketId.value, {
        chatId: chatId.value,
        content: message
      })
    } catch (error) {
      console.error('human chat send error:', error)
      addMessage('消息发送失败，请稍后重试。', false)
    }
    return
  }
  if (humanStatus.value === 'DONE') {
    addMessage('本次人工服务已结束。如需继续咨询，请重新提问。', false)
    humanStatus.value = ''
    humanTicketId.value = ''
    humanSessionId.value = ''
  }

  addMessage(message, true)
  lastUserQuestion.value = message
  ticketResult.value = ''
  showTicketPanel.value = false

  const aiMessageIndex = messages.value.length
  addMessage('正在为你查询，请稍候...', false)
  connectionStatus.value = 'connecting'

  try {
    const { data } = await chatWithCustomerService(message, chatId.value)
    if (data?.chatId) {
      chatId.value = data.chatId
    }
    messages.value[aiMessageIndex].content = data?.content || '暂无回复'
    if (data?.skillName === 'date-plan' && data?.usedMapMcp) {
      addMessage('本次已按《约会服务手册》调用地图服务，补充了地点和通勤信息。', false)
    }
    if (data?.needTicket) {
      showTicketPanel.value = true
      ticketForm.value.description = message
      addMessage('系统检测到知识库可能无法有效解答。如需人工跟进，请在下方提交工单并填写邮箱。', false)
    }
  } catch (error) {
    console.error('CS chat error:', error)
    messages.value[aiMessageIndex].content = '客服暂时不可用，请稍后重试。'
  } finally {
    connectionStatus.value = 'disconnected'
  }
}

const loginUser = async () => {
  loginError.value = ''
  if (!loginForm.value.username.trim() || !loginForm.value.password.trim()) {
    loginError.value = '请输入账号和密码'
    return
  }
  loginSubmitting.value = true
  try {
    const { data } = await loginCsUser(loginForm.value.username.trim(), loginForm.value.password)
    if (!data?.success) {
      loginError.value = data?.message || '登录失败'
      return
    }
    currentUser.value = data
    sessionStorage.setItem('loveUserToken', data.token)
    ticketForm.value.email = data.email || ticketForm.value.email
    addMessage(data.vip ? `已登录 VIP 用户 ${data.username}，提交工单后将优先排队。` : `已登录用户 ${data.username}。`, false)
  } catch (error) {
    loginError.value = '登录失败，请检查后端是否启动'
  } finally {
    loginSubmitting.value = false
  }
}

const restoreUser = async () => {
  if (!sessionStorage.getItem('loveUserToken')) {
    return
  }
  try {
    const { data } = await getCsUserMe()
    currentUser.value = data
    if (data?.email) {
      ticketForm.value.email = data.email
    }
  } catch (error) {
    sessionStorage.removeItem('loveUserToken')
    currentUser.value = null
  }
}

const submitTicket = async () => {
  if (!currentUser.value) {
    ticketResult.value = '请先登录后再提交工单'
    return
  }
  if (!ticketForm.value.email.trim()) {
    ticketResult.value = '请填写绑定邮箱'
    return
  }
  ticketSubmitting.value = true
  ticketResult.value = ''
  try {
    const { data } = await createSupportTicket({
      chatId: chatId.value,
      question: lastUserQuestion.value,
      description: ticketForm.value.description || lastUserQuestion.value,
      email: ticketForm.value.email.trim()
    })
    if (!data?.ticketId) {
      ticketResult.value = data?.message || '提交失败'
      return
    }
    ticketResult.value = `${data.message}\n工单号：${data.ticketId}\n状态：${data.status}\nVIP：${data.vip ? '是' : '否'}\n回执：${data.receiptInfo || '已合并到原工单'}`
    addMessage(data.merged
      ? `已合并到工单 ${data.ticketId}。${data.message}`
      : `工单 ${data.ticketId} 已提交。已发送受理回执，正在等待人工客服接入。`, false)
    showTicketPanel.value = false
    humanVip.value = !!data.vip
    timeoutNotified.value = false
    startHumanWaiting(data.ticketId, data.status)
  } catch (error) {
    console.error('ticket error:', error)
    ticketResult.value = '提交工单失败，请稍后重试'
  } finally {
    ticketSubmitting.value = false
  }
}

const statusTextMap = {
  WAITING: '等待人工客服接入',
  SERVING: '人工客服处理中',
  DONE: '人工服务已结束',
  CLOSED: '工单已关闭',
  WAIT_TIMEOUT: '等待超时，客服将邮件回复',
  EMERGENCY: '紧急转接中'
}

const appendHumanMessage = (payload) => {
  if (!payload?.id || seenHumanMessageIds.has(payload.id)) {
    return
  }
  seenHumanMessageIds.add(payload.id)
  if (payload.senderRole === 'USER') {
    return
  }
  addMessage(payload.content, false)
}

const connectHumanStream = () => {
  if (!humanSessionId.value) {
    return
  }
  if (humanEventSource) {
    humanEventSource.close()
  }
  humanEventSource = connectUserSessionSSE(
    humanSessionId.value,
    humanTicketId.value,
    chatId.value,
    raw => {
      try {
        appendHumanMessage(JSON.parse(raw))
      } catch (error) {
        console.error('parse human message error', error)
      }
    },
    () => {
      humanStatus.value = 'DONE'
      humanStatusText.value = statusTextMap.DONE
    }
  )
}

const syncHumanTicket = async () => {
  if (!humanTicketId.value) {
    return
  }
  try {
    const { data } = await getSupportTicket(humanTicketId.value, chatId.value)
    humanStatus.value = data.status
    humanStatusText.value = statusTextMap[data.status] || data.status
    humanVip.value = !!data.vip
    if ((data.status === 'SERVING' || data.status === 'EMERGENCY') && data.sessionId) {
      if (humanSessionId.value !== data.sessionId) {
        humanSessionId.value = data.sessionId
        const history = await listUserTicketMessages(humanTicketId.value, chatId.value)
        ;(history.data || []).forEach(appendHumanMessage)
        connectHumanStream()
      }
    }
    if (data.status === 'WAIT_TIMEOUT' && !timeoutNotified.value) {
      timeoutNotified.value = true
      addMessage('等待超时，工单已关闭。客服将通过邮件回复您。', false)
      stopHumanWaiting()
    }
    if (data.status === 'CLOSED' || data.status === 'DONE') {
      stopHumanWaiting()
      humanStatus.value = data.status
      humanStatusText.value = statusTextMap[data.status]
    }
  } catch (error) {
    console.error('poll ticket error', error)
  }
}

const startHumanWaiting = (ticketId, status) => {
  humanTicketId.value = ticketId
  humanStatus.value = status || 'WAITING'
  humanStatusText.value = statusTextMap[humanStatus.value] || '等待人工客服接入'
  stopHumanWaiting(false)
  ticketPollTimer = setInterval(syncHumanTicket, 2000)
  syncHumanTicket()
}

const stopHumanWaiting = (closeStream = true) => {
  if (ticketPollTimer) {
    clearInterval(ticketPollTimer)
    ticketPollTimer = null
  }
  if (closeStream && humanEventSource) {
    humanEventSource.close()
    humanEventSource = null
  }
}

const goBack = () => {
  router.push('/')
}

onMounted(() => {
  chatId.value = generateChatId()
  restoreUser()
  addMessage('欢迎来到AI恋爱大师（客服模式）。恋爱问题我会结合知识库回答；问约会去哪时，会按约会手册查询地图，给出地点和通勤方式。若仍无法解决，可登录后提交工单等待人工接入。', false)
})

onBeforeUnmount(() => {
  stopHumanWaiting()
})
</script>

<style scoped>
.love-master-container {
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  background-color: #fff9f9;
}

.header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 16px 24px;
  background-color: #ff6b8b;
  color: white;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.1);
  position: sticky;
  top: 0;
  z-index: 10;
}

.back-button {
  font-size: 16px;
  cursor: pointer;
  display: flex;
  align-items: center;
  transition: opacity 0.2s;
}

.back-button:hover {
  opacity: 0.8;
}

.back-button:before {
  content: '←';
  margin-right: 8px;
}

.title {
  font-size: 20px;
  font-weight: bold;
  margin: 0;
}

.chat-id {
  font-size: 14px;
  opacity: 0.8;
}

.content-wrapper {
  display: flex;
  flex-direction: column;
  flex: 1;
}

.chat-area {
  flex: 1;
  padding: 16px;
  overflow: hidden;
  position: relative;
  min-height: calc(100vh - 56px - 180px);
  margin-bottom: 16px;
}

.ticket-panel {
  margin: 0 16px 20px;
  padding: 16px;
  background: #fff;
  border: 1px solid #ffd0da;
  border-radius: 12px;
  box-shadow: 0 4px 16px rgba(255, 107, 139, 0.12);
}

.ticket-title {
  font-size: 16px;
  font-weight: 700;
  color: #d9486f;
  margin-bottom: 8px;
}

.ticket-desc {
  font-size: 13px;
  color: #666;
  margin: 0 0 12px;
  line-height: 1.5;
}

.ticket-label {
  display: block;
  font-size: 13px;
  color: #444;
  margin: 8px 0 4px;
}

.ticket-input,
.ticket-textarea {
  width: 100%;
  box-sizing: border-box;
  border: 1px solid #f0b6c4;
  border-radius: 8px;
  padding: 10px 12px;
  font-size: 14px;
  outline: none;
}

.ticket-input:focus,
.ticket-textarea:focus {
  border-color: #ff6b8b;
}

.ticket-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 12px;
}

.ticket-btn {
  border: none;
  border-radius: 20px;
  padding: 8px 16px;
  cursor: pointer;
  font-size: 14px;
}

.ticket-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.ticket-btn.primary {
  background: #ff6b8b;
  color: #fff;
}

.ticket-btn.secondary {
  background: #f3f3f3;
  color: #555;
}

.ticket-result {
  margin-top: 12px;
  padding: 10px 12px;
  background: #f8fff5;
  border: 1px solid #c6e6b8;
  border-radius: 8px;
  white-space: pre-wrap;
  font-size: 13px;
  color: #2f6b2f;
}

.human-panel {
  background: #f4fbff;
  border-color: #b9def5;
}

.login-error {
  color: #b91c1c;
  font-size: 13px;
  margin: 8px 0 0;
}

.footer-container {
  margin-top: auto;
}

@media (max-width: 768px) {
  .header {
    padding: 12px 16px;
  }
  
  .title {
    font-size: 18px;
  }
  
  .chat-id {
    font-size: 12px;
  }
  
  .chat-area {
    padding: 12px;
    min-height: calc(100vh - 48px - 160px);
    margin-bottom: 12px;
  }

  .ticket-panel {
    margin: 0 12px 16px;
  }
}

@media (max-width: 480px) {
  .header {
    padding: 10px 12px;
  }
  
  .back-button {
    font-size: 14px;
  }
  
  .title {
    font-size: 16px;
  }
  
  .chat-id {
    display: none;
  }
  
  .chat-area {
    padding: 8px;
    min-height: calc(100vh - 42px - 150px);
    margin-bottom: 8px;
  }
}
</style>
