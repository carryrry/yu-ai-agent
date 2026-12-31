package com.yupi.yuaiagent.rag;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.document.Document;
import org.springframework.ai.model.transformer.KeywordMetadataEnricher;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 基于 AI 的文档元信息增强器（为文档补充元信息）
 */
@Component
@Slf4j
public class MyKeywordEnricher {

    @Resource
    @Qualifier("ollamaChatModel")
    private ChatModel ollamaChatModel;

    public List<Document> enrichDocuments(List<Document> documents) {
        try {
            KeywordMetadataEnricher keywordMetadataEnricher = new KeywordMetadataEnricher(ollamaChatModel, 5);
            return keywordMetadataEnricher.apply(documents);
        } catch (Exception e) {
            log.warn("关键词元信息增强失败，回退使用原始文档：{}", e.getMessage());
            return documents;
        }
    }
}
