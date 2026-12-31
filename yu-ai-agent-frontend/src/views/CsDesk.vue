<template>
  <div class="desk-container">
    <div class="header">
      <div class="back-button" @click="goBack">返回</div>
      <h1 class="title">人工客服工作台</h1>
      <div class="agent-info">{{ agentId ? `当前客服：${agentId}` : '未登录' }}</div>
    </div>

    <div v-if="!token" class="login-panel">
      <h2>客服登录</h2>
      <p class="hint">可用账号：kefu / kefu123，或 kefu2 / kefu123</p>
      <input v-model="loginForm.username" placeholder="客服账号" />
      <input v-model="loginForm.password" type="password" placeholder="密码" />
      <button @click="login">登录</button>
      <p v-if="loginError" class="error">{{ loginError }}</p>
    </div>

    <div v-else class="desk-body">
      <aside class="ticket-list">
        <div class="list-block">
          <div class="list-title">特殊需求</div>
          <div v-if="specialTickets.length === 0" class="empty">暂无特殊需求工单</div>
          <div
            v-for="ticket in specialTickets"
            :key="ticket.id"
            class="ticket-item special"
            :class="{ active: currentTicket?.id === ticket.id }"
            @click="selectTicket(ticket)"
          >
            <div class="ticket-id">{{ ticket.id }} <span v-if="ticket.vip" class="vip-tag">VIP</span></div>
            <div class="ticket-question">{{ ticket.question }}</div>
            <div class="ticket-reason">{{ ticket.categoryReason || '特殊需求' }}</div>
            <button class="claim-btn" @click.stop="claim(ticket)">接入处理</button>
          </div>
        </div>

        <div class="list-block">
          <div class="list-title">普通咨询</div>
          <div v-if="normalTickets.length === 0" class="empty">暂无普通咨询工单</div>
          <div
            v-for="ticket in normalTickets"
            :key="ticket.id"
            class="ticket-item"
            :class="{ active: currentTicket?.id === ticket.id }"
            @click="selectTicket(ticket)"
          >
            <div class="ticket-id">{{ ticket.id }} <span v-if="ticket.vip" class="vip-tag">VIP</span></div>
            <div class="ticket-question">{{ ticket.question }}</div>
            <div class="ticket-reason">{{ ticket.categoryReason || '分类中 / 普通咨询' }}</div>
            <button class="claim-btn" @click.stop="claim(ticket)">接入处理</button>
          </div>
        </div>

        <div class="list-block">
          <div class="list-title">紧急转接</div>
          <div v-if="emergencyTickets.length === 0" class="empty">暂无紧急转接工单</div>
          <div
            v-for="ticket in emergencyTickets"
            :key="ticket.id"
            class="ticket-item emergency"
            :class="{ active: currentTicket?.id === ticket.id }"
            @click="selectTicket(ticket)"
          >
            <div class="ticket-id">{{ ticket.id }}</div>
            <div class="ticket-question">{{ ticket.question }}</div>
            <button class="claim-btn" @click.stop="claim(ticket)">接入转接</button>
          </div>
        </div>

        <div class="list-block">
          <div class="list-title">超时工单</div>
          <div v-if="timeoutTickets.length === 0" class="empty">暂无超时工单</div>
          <div
            v-for="ticket in timeoutTickets"
            :key="ticket.id"
            class="ticket-item timeout"
            :class="{ active: currentTicket?.id === ticket.id }"
            @click="openTimeout(ticket)"
          >
            <div class="ticket-id">{{ ticket.id }}</div>
            <div class="ticket-question">{{ ticket.question }}</div>
          </div>
        </div>

        <div class="list-block">
          <div class="list-title">我正在处理</div>
          <div v-if="servingTickets.length === 0" class="empty">暂无处理中工单</div>
          <div
            v-for="ticket in servingTickets"
            :key="ticket.id"
            class="ticket-item"
            :class="{ active: currentTicket?.id === ticket.id }"
            @click="openServing(ticket)"
          >
            <div class="ticket-id">{{ ticket.id }} <span v-if="ticket.csReminded" class="warn-tag">待回复</span></div>
            <div class="ticket-question">{{ ticket.question }}</div>
          </div>
        </div>
      </aside>

      <section class="chat-panel">
        <div v-if="!currentTicket" class="empty-main">请选择或接入一张工单</div>
        <template v-else>
          <div class="ticket-meta">
            <div><b>工单号：</b>{{ currentTicket.id }}</div>
            <div><b>状态：</b>{{ currentTicket.status }}</div>
            <div><b>分类：</b>{{ currentTicket.category || 'PENDING' }} {{ currentTicket.vip ? '｜ VIP' : '' }}</div>
            <div><b>用户邮箱：</b>{{ currentTicket.email }}</div>
            <div><b>问题：</b>{{ currentTicket.question }}</div>
            <div><b>补充：</b>{{ currentTicket.description }}</div>
            <button
              v-if="currentTicket.status === 'SERVING'"
              class="complete-btn"
              @click="completeCurrent"
            >完成工单</button>
          </div>

          <div v-if="currentTicket.status === 'WAIT_TIMEOUT'" class="composer">
            <textarea v-model="timeoutReply" placeholder="填写邮件回复内容，发送后工单完成"></textarea>
            <button @click="sendTimeoutReply" :disabled="!timeoutReply.trim()">邮件回复并完成</button>
          </div>

          <div class="messages" ref="messagesRef" v-if="currentTicket.status !== 'WAIT_TIMEOUT'">
            <div
              v-for="msg in chatMessages"
              :key="msg.id"
              class="msg"
              :class="msg.senderRole.toLowerCase()"
            >
              <div class="msg-role">{{ roleText(msg.senderRole) }}</div>
              <div class="msg-content">{{ msg.content }}</div>
              <div class="msg-time">{{ msg.createdAt }}</div>
            </div>
          </div>

          <div class="composer" v-if="currentTicket.status === 'SERVING'">
            <textarea v-model="draft" placeholder="输入回复内容..." @keydown.enter.exact.prevent="sendReply"></textarea>
            <button @click="sendReply" :disabled="!draft.trim()">发送</button>
          </div>
        </template>
      </section>
    </div>
  </div>
</template>

<script setup>
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  claimDeskTicket,
  completeDeskTicket,
  connectDeskSessionSSE,
  listDeskTicketMessages,
  listDeskTickets,
  loginCsDesk,
  replyTimeoutTicket,
  sendDeskTicketMessage
} from '../api'

const router = useRouter()
const token = ref(sessionStorage.getItem('csDeskToken') || '')
const agentId = ref(sessionStorage.getItem('csDeskAgentId') || '')
const loginForm = ref({ username: 'kefu', password: '' })
const loginError = ref('')
const specialTickets = ref([])
const normalTickets = ref([])
const servingTickets = ref([])
const timeoutTickets = ref([])
const emergencyTickets = ref([])
const currentTicket = ref(null)
const chatMessages = ref([])
const draft = ref('')
const timeoutReply = ref('')
const messagesRef = ref(null)
let pollTimer = null
let eventSource = null
const seenIds = new Set()
const remindedIds = new Set()

const goBack = () => router.push('/')

const roleText = (role) => {
  if (role === 'USER') return '用户'
  if (role === 'AGENT') return '客服'
  return '系统'
}

const scrollBottom = async () => {
  await nextTick()
  if (messagesRef.value) {
    messagesRef.value.scrollTop = messagesRef.value.scrollHeight
  }
}

const login = async () => {
  loginError.value = ''
  try {
    const { data } = await loginCsDesk(loginForm.value.username, loginForm.value.password)
    if (!data?.success) {
      loginError.value = data?.message || '登录失败'
      return
    }
    token.value = data.token
    agentId.value = data.agentId
    sessionStorage.setItem('csDeskToken', data.token)
    sessionStorage.setItem('csDeskAgentId', data.agentId)
    await refreshTickets()
    startPolling()
  } catch (error) {
    loginError.value = '登录失败，请检查后端是否启动'
  }
}

const refreshTickets = async () => {
  const { data } = await listDeskTickets()
  specialTickets.value = data?.special || []
  normalTickets.value = data?.normal || []
  servingTickets.value = data?.serving || []
  timeoutTickets.value = data?.timeout || []
  emergencyTickets.value = data?.emergency || []
  ;(data?.alerts || []).forEach(ticket => {
    if (!remindedIds.has(ticket.id)) {
      remindedIds.add(ticket.id)
      alert(`您的 ${ticket.id} 工单等待您的回复`)
    }
  })
  if (currentTicket.value) {
    const pools = [
      ...specialTickets.value,
      ...normalTickets.value,
      ...servingTickets.value,
      ...timeoutTickets.value,
      ...emergencyTickets.value
    ]
    const latest = pools.find(item => item.id === currentTicket.value.id)
    if (latest) {
      currentTicket.value = latest
    } else if (currentTicket.value.status === 'SERVING') {
      currentTicket.value = { ...currentTicket.value, status: 'EMERGENCY' }
    }
  }
}

const startPolling = () => {
  stopPolling()
  pollTimer = setInterval(refreshTickets, 2000)
}

const stopPolling = () => {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

const selectTicket = (ticket) => {
  currentTicket.value = ticket
}

const openTimeout = (ticket) => {
  currentTicket.value = ticket
  timeoutReply.value = ''
  chatMessages.value = []
  closeStream()
}

const appendMessage = (msg) => {
  if (!msg?.id || seenIds.has(msg.id)) {
    return
  }
  seenIds.add(msg.id)
  chatMessages.value.push(msg)
  scrollBottom()
}

const closeStream = () => {
  if (eventSource) {
    eventSource.close()
    eventSource = null
  }
}

const openServing = async (ticket) => {
  currentTicket.value = ticket
  chatMessages.value = []
  seenIds.clear()
  closeStream()
  const { data } = await listDeskTicketMessages(ticket.id)
  ;(data || []).forEach(appendMessage)
  eventSource = connectDeskSessionSSE(
    ticket.sessionId,
    raw => {
      try {
        appendMessage(JSON.parse(raw))
      } catch (error) {
        console.error(error)
      }
    },
    () => {
      refreshTickets()
    }
  )
}

const claim = async (ticket) => {
  const { data } = await claimDeskTicket(ticket.id)
  if (!data?.success) {
    alert(data?.message || '接入失败')
    await refreshTickets()
    return
  }
  await refreshTickets()
  await openServing(data.ticket)
}

const sendReply = async () => {
  if (!draft.value.trim() || !currentTicket.value) {
    return
  }
  const content = draft.value.trim()
  draft.value = ''
  await sendDeskTicketMessage(currentTicket.value.id, content)
}

const sendTimeoutReply = async () => {
  if (!timeoutReply.value.trim() || !currentTicket.value) {
    return
  }
  const { data } = await replyTimeoutTicket(currentTicket.value.id, timeoutReply.value.trim())
  if (!data?.success) {
    alert(data?.message || '回复失败')
    return
  }
  timeoutReply.value = ''
  currentTicket.value = data.ticket
  await refreshTickets()
}

const completeCurrent = async () => {
  if (!currentTicket.value) {
    return
  }
  const { data } = await completeDeskTicket(currentTicket.value.id)
  if (!data?.success) {
    alert(data?.message || '完成失败')
    return
  }
  closeStream()
  currentTicket.value = data.ticket
  await refreshTickets()
}

onMounted(async () => {
  if (token.value) {
    try {
      await refreshTickets()
      startPolling()
    } catch (error) {
      token.value = ''
      sessionStorage.removeItem('csDeskToken')
    }
  }
})

onBeforeUnmount(() => {
  stopPolling()
  closeStream()
})
</script>

<style scoped>
.desk-container {
  min-height: 100vh;
  background: #f4f7fb;
  display: flex;
  flex-direction: column;
}
.header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 16px 24px;
  background: #0f766e;
  color: #fff;
}
.back-button { cursor: pointer; }
.title { margin: 0; font-size: 20px; }
.hint { font-size: 12px; color: #64748b; margin: 0; }
.login-panel {
  width: 360px;
  margin: 80px auto;
  background: #fff;
  padding: 24px;
  border-radius: 12px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.login-panel input, .composer textarea {
  padding: 10px 12px;
  border: 1px solid #d0d7e2;
  border-radius: 8px;
}
.login-panel button, .claim-btn, .complete-btn, .composer button {
  border: none;
  background: #0f766e;
  color: #fff;
  border-radius: 8px;
  padding: 8px 12px;
  cursor: pointer;
}
.error { color: #b91c1c; }
.desk-body {
  display: grid;
  grid-template-columns: 320px 1fr;
  gap: 16px;
  padding: 16px;
  flex: 1;
}
.ticket-list, .chat-panel {
  background: #fff;
  border-radius: 12px;
  padding: 16px;
  min-height: calc(100vh - 110px);
}
.ticket-list { overflow: auto; max-height: calc(100vh - 110px); }
.list-block { margin-bottom: 16px; }
.list-title { font-weight: 700; margin-bottom: 8px; }
.ticket-item {
  border: 1px solid #e5e7eb;
  border-radius: 8px;
  padding: 10px;
  margin-bottom: 8px;
  cursor: pointer;
}
.ticket-item.active { border-color: #0f766e; }
.ticket-item.special { border-color: #fdba74; background: #fff7ed; }
.ticket-item.emergency { border-color: #fca5a5; background: #fef2f2; }
.ticket-item.timeout { border-color: #cbd5e1; background: #f8fafc; }
.ticket-id { font-size: 12px; color: #64748b; }
.ticket-question { margin: 6px 0; }
.ticket-reason { font-size: 12px; color: #9a3412; }
.vip-tag, .warn-tag {
  display: inline-block;
  margin-left: 6px;
  padding: 0 6px;
  border-radius: 999px;
  font-size: 11px;
  color: #fff;
  background: #d97706;
}
.warn-tag { background: #dc2626; }
.empty, .empty-main { color: #94a3b8; }
.ticket-meta {
  border-bottom: 1px solid #e5e7eb;
  padding-bottom: 12px;
  margin-bottom: 12px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.messages {
  height: calc(100vh - 360px);
  overflow: auto;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.msg { max-width: 80%; padding: 8px 10px; border-radius: 8px; }
.msg.user { align-self: flex-start; background: #f1f5f9; }
.msg.agent { align-self: flex-end; background: #ccfbf1; }
.msg.system { align-self: center; background: #f8fafc; color: #64748b; }
.msg-role, .msg-time { font-size: 12px; color: #64748b; }
.composer {
  display: flex;
  gap: 8px;
  margin-top: 12px;
}
.composer textarea { flex: 1; min-height: 64px; }
@media (max-width: 900px) {
  .desk-body { grid-template-columns: 1fr; }
}
</style>
