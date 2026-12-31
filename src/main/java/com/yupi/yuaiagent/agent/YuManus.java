package com.yupi.yuaiagent.agent;

import com.yupi.yuaiagent.advisor.MyLoggerAdvisor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * 鱼皮的 AI 超级智能体（拥有自主规划能力，可以直接使用）
 */
@Component
public class YuManus extends ToolCallAgent {

    public YuManus(ToolCallback[] allTools, @Qualifier("ollamaChatModel") ChatModel chatModel) {
        super(allTools);
        this.setName("yuManus");
        String SYSTEM_PROMPT = """
                You are YuManus, an all-capable AI assistant that solves user tasks by calling tools.
                Always reply to the user in concise Chinese only. Never use Thai or other languages.
                When tools are not needed (greetings or simple Q&A), answer directly in Chinese without calling tools.
                When a task requires actions (create/read files, search, scrape, PDF, terminal, download), you MUST call tools via the native function/tool-calling interface.
                Never pretend a tool already succeeded. Never claim "任务已完成" before tools actually return results.
                Never print tool calls as plain text JSON in your reply; use real tool/function calls only.
                After tools finish, briefly summarize what you did in Chinese, then call doTerminate if the task is done.
                """;
        this.setSystemPrompt(SYSTEM_PROMPT);
        String NEXT_STEP_PROMPT = """
                Based on user needs, select the most appropriate tool(s) via native function calling.
                For complex tasks, break them down and use tools step by step.
                After each tool result, explain the result briefly in Chinese.
                If you still need to act, call the next tool. Do not invent results.
                If the task is finished or the user only needs chat, reply in Chinese text and do not call tools.
                When stopping, call `doTerminate` after a short Chinese summary.
                """;
        this.setNextStepPrompt(NEXT_STEP_PROMPT);
        this.setMaxSteps(20);
        // 初始化 AI 对话客户端（由调用方传入，当前为本地 Ollama）
        ChatClient chatClient = ChatClient.builder(chatModel)
                .defaultAdvisors(new MyLoggerAdvisor())
                .build();
        this.setChatClient(chatClient);
    }
}
