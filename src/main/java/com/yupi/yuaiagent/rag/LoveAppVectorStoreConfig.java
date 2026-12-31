package com.yupi.yuaiagent.rag;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.util.List;

/**
 * 内存向量库（开发兜底）。
 * 启用 pgvector profile 时不会加载本配置，改走 {@link PgVectorVectorStoreConfig}。
 */
@Configuration
@Profile("!pgvector")
@Slf4j
public class LoveAppVectorStoreConfig {

    @Resource
    private LoveAppDocumentLoader loveAppDocumentLoader;

    @Resource
    private MyTokenTextSplitter myTokenTextSplitter;

    @Resource
    private MyKeywordEnricher myKeywordEnricher;

    @Bean
    VectorStore loveAppVectorStore(@Qualifier("ollamaEmbeddingModel") EmbeddingModel ollamaEmbeddingModel) {
        log.warn("当前使用内存 SimpleVectorStore：重启会重建知识库。生产请启用 spring.profiles.active 中的 pgvector");
        SimpleVectorStore simpleVectorStore = SimpleVectorStore.builder(ollamaEmbeddingModel).build();
        List<Document> documentList = loveAppDocumentLoader.loadMarkdowns();
        List<Document> enrichedDocuments = myKeywordEnricher.enrichDocuments(documentList);
        try {
            simpleVectorStore.add(enrichedDocuments);
        } catch (Exception e) {
            log.warn("写入向量库失败，尝试写入原始文档：{}", e.getMessage());
            simpleVectorStore.add(documentList);
        }
        return simpleVectorStore;
    }
}
