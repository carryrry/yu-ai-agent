package com.yupi.yuaiagent.agent;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yupi.yuaiagent.agent.model.AgentState;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 处理工具调用的基础代理类，具体实现了 think 和 act 方法，可以用作创建实例的父类
 * <p>
 * 兼容本地 Ollama（如 qwen2.5）：模型常把工具调用写成正文 JSON，而不是原生 tool_calls。
 * 本类会尝试从文本中挽回并真正执行工具。
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Slf4j
public class ToolCallAgent extends ReActAgent {

    // 可用的工具
    private final ToolCallback[] availableTools;

    // 保存工具调用信息的响应结果（要调用那些工具）
    private ChatResponse toolCallChatResponse;

    // 工具调用管理者
    private final ToolCallingManager toolCallingManager;

    // 禁用 Spring AI 内置的工具调用机制，自己维护选项和消息上下文
    private final ChatOptions chatOptions;

    /**
     * 最近一次思考阶段的模型回复，推给前端展示（原先只写了日志）
     */
    private String lastThinkOutput = "";

    /**
     * 从模型正文里挽回的工具调用（Ollama/Qwen 常见“假 tool call”）
     */
    private List<RecoveredToolCall> recoveredToolCalls = new ArrayList<>();

    public ToolCallAgent(ToolCallback[] availableTools) {
        super();
        this.availableTools = availableTools;
        this.toolCallingManager = ToolCallingManager.builder().build();
        // 通用选项：兼容 Ollama / DashScope，关闭内置自动执行，由本类自管 ReAct
        this.chatOptions = ToolCallingChatOptions.builder()
                .internalToolExecutionEnabled(false)
                .build();
    }

    /**
     * 处理当前状态并决定下一步行动
     *
     * @return 是否需要执行行动
     */
    @Override
    public boolean think() {
        this.lastThinkOutput = "";
        this.recoveredToolCalls = new ArrayList<>();
        // 1、校验提示词，拼接用户提示词
        if (StrUtil.isNotBlank(getNextStepPrompt())) {
            UserMessage userMessage = new UserMessage(getNextStepPrompt());
            getMessageList().add(userMessage);
        }
        // 2、调用 AI 大模型，获取工具调用结果
        List<Message> messageList = getMessageList();
        Prompt prompt = new Prompt(messageList, this.chatOptions);
        try {
            ChatResponse chatResponse = getChatClient().prompt(prompt)
                    .system(getSystemPrompt())
                    // availableTools 已是 ToolCallback[]，必须用 toolCallbacks，不能用 tools
                    .toolCallbacks(availableTools)
                    .call()
                    .chatResponse();
            // 记录响应，用于等下 Act
            this.toolCallChatResponse = chatResponse;
            // 3、解析工具调用结果，获取要调用的工具
            // 助手消息
            AssistantMessage assistantMessage = chatResponse.getResult().getOutput();
            // 获取要调用的工具列表
            List<AssistantMessage.ToolCall> toolCallList = assistantMessage.getToolCalls();
            // 输出提示信息
            String result = assistantMessage.getText();
            this.lastThinkOutput = StrUtil.blankToDefault(result, "");
            log.info(getName() + "的思考：" + result);
            log.info(getName() + "选择了 " + toolCallList.size() + " 个工具来使用");
            String toolCallInfo = toolCallList.stream()
                    .map(toolCall -> String.format("工具名称：%s，参数：%s", toolCall.name(), toolCall.arguments()))
                    .collect(Collectors.joining("\n"));
            log.info(toolCallInfo);

            // 本地模型常把真实工具写成正文 JSON，却用原生 tool_calls 提前 doTerminate
            List<RecoveredToolCall> recoveredFromText = recoverToolCallsFromText(result);
            List<RecoveredToolCall> recoveredActions = recoveredFromText.stream()
                    .filter(call -> !"doTerminate".equals(call.name()))
                    .collect(Collectors.toList());
            boolean nativeOnlyTerminate = CollUtil.isNotEmpty(toolCallList)
                    && toolCallList.stream().allMatch(call -> "doTerminate".equals(call.name()));
            boolean nativeHasAction = CollUtil.isNotEmpty(toolCallList)
                    && toolCallList.stream().anyMatch(call -> !"doTerminate".equals(call.name()));

            // 正文里有真正要执行的工具，且原生侧没有对应动作（常见：只调了 doTerminate）
            // → 优先走挽回执行，避免“嘴上 writeFile、手里只 terminate”
            if (CollUtil.isNotEmpty(recoveredActions) && !nativeHasAction) {
                this.recoveredToolCalls = new ArrayList<>(recoveredActions);
                boolean wantTerminate = nativeOnlyTerminate
                        || recoveredFromText.stream().anyMatch(call -> "doTerminate".equals(call.name()));
                if (wantTerminate) {
                    this.recoveredToolCalls.add(new RecoveredToolCall("doTerminate", "{}"));
                }
                String names = this.recoveredToolCalls.stream()
                        .map(RecoveredToolCall::name)
                        .collect(Collectors.joining(", "));
                log.info(getName() + "从正文挽回了 {} 个工具调用（覆盖过早终止）：{}", this.recoveredToolCalls.size(), names);
                this.lastThinkOutput = "准备调用工具：" + names;
                return true;
            }

            // 原生 tool_calls 有实际动作 → 走正式 Act
            if (CollUtil.isNotEmpty(toolCallList)) {
                return true;
            }

            // 无原生调用，仅正文 JSON
            if (CollUtil.isNotEmpty(recoveredFromText)) {
                this.recoveredToolCalls = recoveredFromText;
                String names = this.recoveredToolCalls.stream()
                        .map(RecoveredToolCall::name)
                        .collect(Collectors.joining(", "));
                log.info(getName() + "从正文挽回了 {} 个工具调用：{}", this.recoveredToolCalls.size(), names);
                this.lastThinkOutput = "准备调用工具：" + names;
                return true;
            }

            // 真正无需工具
            getMessageList().add(assistantMessage);
            return false;
        } catch (Exception e) {
            log.error(getName() + "的思考过程遇到了问题：" + e.getMessage());
            String errorMsg = "处理时遇到了错误：" + e.getMessage();
            this.lastThinkOutput = errorMsg;
            getMessageList().add(new AssistantMessage(errorMsg));
            return false;
        }
    }

    /**
     * 单步：把模型思考内容一并返回给前端；不调工具时直接结束，避免空转刷屏
     */
    @Override
    public String step() {
        try {
            boolean shouldAct = think();
            if (!shouldAct) {
                // 模型给出纯文本回复、未选择工具 → 本轮对话结束
                setState(AgentState.FINISHED);
                return StrUtil.blankToDefault(lastThinkOutput, "思考完成 - 无需行动");
            }
            String actResult = act();
            if (StrUtil.isNotBlank(lastThinkOutput)) {
                return lastThinkOutput + "\n" + actResult;
            }
            return actResult;
        } catch (Exception e) {
            e.printStackTrace();
            return "步骤执行失败：" + e.getMessage();
        }
    }

    /**
     * 执行工具调用并处理结果
     *
     * @return 执行结果
     */
    @Override
    public String act() {
        // 挽回路径：手动执行正文里解析出的工具
        if (CollUtil.isNotEmpty(recoveredToolCalls)) {
            return actRecoveredToolCalls();
        }

        if (toolCallChatResponse == null || !toolCallChatResponse.hasToolCalls()) {
            return "没有工具需要调用";
        }
        // 调用工具
        Prompt prompt = new Prompt(getMessageList(), this.chatOptions);
        ToolExecutionResult toolExecutionResult = toolCallingManager.executeToolCalls(prompt, toolCallChatResponse);
        // 记录消息上下文，conversationHistory 已经包含了助手消息和工具调用返回的结果
        setMessageList(toolExecutionResult.conversationHistory());
        ToolResponseMessage toolResponseMessage = (ToolResponseMessage) CollUtil.getLast(toolExecutionResult.conversationHistory());
        // 判断是否调用了终止工具
        boolean terminateToolCalled = toolResponseMessage.getResponses().stream()
                .anyMatch(response -> response.name().equals("doTerminate"));
        if (terminateToolCalled) {
            // 任务结束，更改状态
            setState(AgentState.FINISHED);
        }
        // 过滤终止工具本身；其余工具结果才展示给用户
        String results = toolResponseMessage.getResponses().stream()
                .filter(response -> !response.name().equals("doTerminate"))
                .map(response -> "工具 " + response.name() + " 返回的结果：" + response.responseData())
                .collect(Collectors.joining("\n"));
        log.info(results);
        if (terminateToolCalled && StrUtil.isBlank(results)) {
            // 正文已由 step() 用 lastThinkOutput 推送，这里只给兜底文案
            return "任务已完成";
        }
        return results;
    }

    /**
     * 手动执行从正文挽回的工具调用，并写回对话历史
     */
    private String actRecoveredToolCalls() {
        List<AssistantMessage.ToolCall> toolCalls = new ArrayList<>();
        List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>();
        List<String> resultLines = new ArrayList<>();
        boolean terminateToolCalled = false;

        for (RecoveredToolCall recovered : recoveredToolCalls) {
            String id = UUID.randomUUID().toString();
            toolCalls.add(new AssistantMessage.ToolCall(id, "function", recovered.name(), recovered.argumentsJson()));

            ToolCallback callback = findToolCallback(recovered.name());
            String responseData;
            if (callback == null) {
                responseData = "Error: tool not found: " + recovered.name();
            } else {
                try {
                    responseData = callback.call(recovered.argumentsJson());
                } catch (Exception e) {
                    log.error("执行挽回工具失败: {}", recovered.name(), e);
                    responseData = "Error executing tool: " + e.getMessage();
                }
            }
            responses.add(new ToolResponseMessage.ToolResponse(id, recovered.name(), responseData));
            if ("doTerminate".equals(recovered.name())) {
                terminateToolCalled = true;
            } else {
                resultLines.add("工具 " + recovered.name() + " 返回的结果：" + responseData);
            }
        }

        getMessageList().add(new AssistantMessage(
                StrUtil.blankToDefault(lastThinkOutput, ""),
                Map.of(),
                toolCalls
        ));
        getMessageList().add(new ToolResponseMessage(responses));
        recoveredToolCalls = new ArrayList<>();

        if (terminateToolCalled) {
            setState(AgentState.FINISHED);
        }

        String results = String.join("\n", resultLines);
        log.info(results);
        if (terminateToolCalled && StrUtil.isBlank(results)) {
            return "任务已完成";
        }
        return results;
    }

    private ToolCallback findToolCallback(String name) {
        for (ToolCallback tool : availableTools) {
            if (tool.getToolDefinition().name().equals(name)) {
                return tool;
            }
        }
        return null;
    }

    /**
     * 从模型正文中挽回工具调用，兼容多种本地模型乱写格式：
     * 1) {"name":"writeFile","arguments":{...}}
     * 2) writeFile({...}) / xxx.writeFile({...})
     */
    private List<RecoveredToolCall> recoverToolCallsFromText(String text) {
        List<RecoveredToolCall> recovered = new ArrayList<>();
        if (StrUtil.isBlank(text)) {
            return recovered;
        }
        Set<String> validNames = new HashSet<>();
        for (ToolCallback tool : availableTools) {
            validNames.add(tool.getToolDefinition().name());
        }

        // 格式1：标准 JSON tool call
        for (String json : extractJsonObjects(text)) {
            try {
                if (!JSONUtil.isTypeJSONObject(json)) {
                    continue;
                }
                JSONObject obj = JSONUtil.parseObj(json);
                String name = obj.getStr("name");
                if (StrUtil.isBlank(name) || !validNames.contains(name)) {
                    continue;
                }
                Object arguments = obj.get("arguments");
                if (arguments == null) {
                    arguments = obj.get("parameters");
                }
                if (arguments == null) {
                    continue;
                }
                addRecovered(recovered, name, arguments);
            } catch (Exception ignored) {
                // 不是合法工具 JSON，跳过
            }
        }

        // 格式2：伪函数调用 writeFile({...})
        for (String toolName : validNames) {
            int fromIndex = 0;
            while (fromIndex < text.length()) {
                int nameIndex = text.indexOf(toolName, fromIndex);
                if (nameIndex < 0) {
                    break;
                }
                int afterName = nameIndex + toolName.length();
                // 允许 toolName( 或 toolName (
                while (afterName < text.length() && Character.isWhitespace(text.charAt(afterName))) {
                    afterName++;
                }
                if (afterName >= text.length() || text.charAt(afterName) != '(') {
                    fromIndex = nameIndex + 1;
                    continue;
                }
                // 括号内找第一个 JSON 对象作为参数
                String argsJson = extractFirstJsonObject(text, afterName + 1);
                if (StrUtil.isNotBlank(argsJson) && JSONUtil.isTypeJSONObject(argsJson)) {
                    try {
                        addRecovered(recovered, toolName, JSONUtil.parseObj(argsJson));
                    } catch (Exception ignored) {
                        // ignore
                    }
                }
                fromIndex = afterName + 1;
            }
        }
        return recovered;
    }

    private void addRecovered(List<RecoveredToolCall> recovered, String name, Object arguments) {
        String argumentsJson = arguments instanceof String
                ? (String) arguments
                : JSONUtil.toJsonStr(arguments);
        boolean duplicate = recovered.stream()
                .anyMatch(r -> r.name().equals(name) && r.argumentsJson().equals(argumentsJson));
        if (!duplicate) {
            recovered.add(new RecoveredToolCall(name, argumentsJson));
        }
    }

    /**
     * 从 start 起找第一个完整 JSON 对象
     */
    private String extractFirstJsonObject(String text, int start) {
        for (int i = start; i < text.length(); i++) {
            if (text.charAt(i) != '{') {
                continue;
            }
            List<String> objects = extractJsonObjects(text.substring(i));
            return CollUtil.isEmpty(objects) ? null : objects.get(0);
        }
        return null;
    }

    /**
     * 提取文本中的 JSON 对象（支持嵌套花括号与字符串内转义）
     */
    private List<String> extractJsonObjects(String text) {
        List<String> objects = new ArrayList<>();
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) != '{') {
                continue;
            }
            int depth = 0;
            boolean inString = false;
            boolean escape = false;
            for (int j = i; j < text.length(); j++) {
                char c = text.charAt(j);
                if (inString) {
                    if (escape) {
                        escape = false;
                    } else if (c == '\\') {
                        escape = true;
                    } else if (c == '"') {
                        inString = false;
                    }
                    continue;
                }
                if (c == '"') {
                    inString = true;
                } else if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0) {
                        objects.add(text.substring(i, j + 1));
                        i = j;
                        break;
                    }
                }
            }
        }
        return objects;
    }

    private record RecoveredToolCall(String name, String argumentsJson) {
    }
}
