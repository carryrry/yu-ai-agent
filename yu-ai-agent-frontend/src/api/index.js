import axios from 'axios'

// 根据环境变量设置 API 基础 URL
const API_BASE_URL = process.env.NODE_ENV === 'production' 
 ? '/api' // 生产环境使用相对路径，适用于前后端部署在同一域名下
 : 'http://localhost:8123/api' // 开发环境指向本地后端服务

// 创建axios实例
const request = axios.create({
  baseURL: API_BASE_URL,
  timeout: 60000
})

// 封装SSE连接
export const connectSSE = (url, params, onMessage, onError) => {
  // 构建带参数的URL
  const queryString = Object.keys(params)
    .map(key => `${encodeURIComponent(key)}=${encodeURIComponent(params[key])}`)
    .join('&')
  
  const fullUrl = `${API_BASE_URL}${url}?${queryString}`
  
  // 创建EventSource
  const eventSource = new EventSource(fullUrl)
  
  eventSource.onmessage = event => {
    let data = event.data
    
    // 检查是否是特殊标记
    if (data === '[DONE]') {
      if (onMessage) onMessage('[DONE]')
    } else {
      // 处理普通消息
      if (onMessage) onMessage(data)
    }
  }
  
  eventSource.onerror = error => {
    if (onError) onError(error)
    eventSource.close()
  }
  
  // 返回eventSource实例，以便后续可以关闭连接
  return eventSource
}

// AI恋爱大师聊天（本地向量库 RAG，SSE）
export const chatWithLoveApp = (message, chatId) => {
  return connectSSE('/ai/love_app/chat/rag/sse', { message, chatId })
}

// 客服问答（RAG / 约会 Skill + 地图 MCP + 是否需要转工单）
export const chatWithCustomerService = (message, chatId) => {
  return request.post('/ai/cs/chat', { message, chatId }, { timeout: 180000 })
}

const userHeaders = () => ({
  'X-User-Token': sessionStorage.getItem('loveUserToken') || ''
})

export const loginCsUser = (username, password) => {
  return request.post('/ai/cs/user/login', { username, password })
}

export const getCsUserMe = () => {
  return request.get('/ai/cs/user/me', { headers: userHeaders() })
}

// 提交工单：智能体创建工单并发送受理回执
export const createSupportTicket = (payload) => {
  return request.post('/ai/cs/ticket', payload, { headers: userHeaders() })
}

// 查询工单
export const getSupportTicket = (ticketId, chatId) => {
  return request.get(`/ai/cs/ticket/${ticketId}`, { params: { chatId }, headers: userHeaders() })
}

export const listUserTicketMessages = (ticketId, chatId) => {
  return request.get(`/ai/cs/ticket/${ticketId}/messages`, { params: { chatId }, headers: userHeaders() })
}

export const sendUserTicketMessage = (ticketId, payload) => {
  return request.post(`/ai/cs/ticket/${ticketId}/messages`, payload, { headers: userHeaders() })
}

export const connectUserSessionSSE = (sessionId, ticketId, chatId, onMessage, onClosed, onError) => {
  const userToken = sessionStorage.getItem('loveUserToken') || ''
  const url = `${API_BASE_URL}/ai/cs/session/${encodeURIComponent(sessionId)}/events?ticketId=${encodeURIComponent(ticketId)}&chatId=${encodeURIComponent(chatId)}&userToken=${encodeURIComponent(userToken)}`
  const eventSource = new EventSource(url)
  eventSource.addEventListener('message', event => {
    if (onMessage) onMessage(event.data)
  })
  eventSource.addEventListener('closed', () => {
    if (onClosed) onClosed()
    eventSource.close()
  })
  eventSource.onerror = error => {
    if (onError) onError(error)
  }
  return eventSource
}

const deskHeaders = () => ({
  'X-Cs-Token': sessionStorage.getItem('csDeskToken') || ''
})

export const loginCsDesk = (username, password) => {
  return request.post('/ai/cs/desk/login', { username, password })
}

export const listDeskTickets = () => {
  return request.get('/ai/cs/desk/tickets', { headers: deskHeaders() })
}

export const claimDeskTicket = (ticketId) => {
  return request.post(`/ai/cs/desk/ticket/${ticketId}/claim`, {}, { headers: deskHeaders() })
}

export const listDeskTicketMessages = (ticketId) => {
  return request.get(`/ai/cs/desk/ticket/${ticketId}/messages`, { headers: deskHeaders() })
}

export const sendDeskTicketMessage = (ticketId, content) => {
  return request.post(`/ai/cs/desk/ticket/${ticketId}/messages`, { content }, { headers: deskHeaders() })
}

export const completeDeskTicket = (ticketId) => {
  return request.post(`/ai/cs/desk/ticket/${ticketId}/complete`, {}, { headers: deskHeaders() })
}

export const replyTimeoutTicket = (ticketId, content) => {
  return request.post(`/ai/cs/desk/ticket/${ticketId}/timeout-reply`, { content }, { headers: deskHeaders() })
}

export const connectDeskSessionSSE = (sessionId, onMessage, onClosed, onError) => {
  const token = sessionStorage.getItem('csDeskToken') || ''
  const url = `${API_BASE_URL}/ai/cs/desk/session/${encodeURIComponent(sessionId)}/events?token=${encodeURIComponent(token)}`
  const eventSource = new EventSource(url)
  eventSource.addEventListener('message', event => {
    if (onMessage) onMessage(event.data)
  })
  eventSource.addEventListener('closed', () => {
    if (onClosed) onClosed()
    eventSource.close()
  })
  eventSource.onerror = error => {
    if (onError) onError(error)
  }
  return eventSource
}

// AI超级智能体聊天
export const chatWithManus = (message) => {
  return connectSSE('/ai/manus/chat', { message })
}

export default {
  chatWithLoveApp,
  chatWithCustomerService,
  loginCsUser,
  getCsUserMe,
  createSupportTicket,
  getSupportTicket,
  listUserTicketMessages,
  sendUserTicketMessage,
  connectUserSessionSSE,
  loginCsDesk,
  listDeskTickets,
  claimDeskTicket,
  listDeskTicketMessages,
  sendDeskTicketMessage,
  completeDeskTicket,
  replyTimeoutTicket,
  connectDeskSessionSSE,
  chatWithManus
} 