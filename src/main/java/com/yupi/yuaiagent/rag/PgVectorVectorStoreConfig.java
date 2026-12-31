package com.yupi.yuaiagent.rag;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.List;

import static org.springframework.ai.vectorstore.pgvector.PgVectorStore.PgDistanceType.COSINE_DISTANCE;
import static org.springframework.ai.vectorstore.pgvector.PgVectorStore.PgIndexType.HNSW;

/**
 * PgVector 持久化向量库：
 * - 知识库落库到 PostgreSQL，重启免重建
 * - 仅在表为空（或 skip-if-not-empty=false）时灌入文档
 */
@Configuration
@Profile("pgvector")
@Slf4j
public class PgVectorVectorStoreConfig {

    @Resource
    private LoveAppDocumentLoader loveAppDocumentLoader;

    @Resource
    private MyKeywordEnricher myKeywordEnricher;

    @Value("${app.rag.pgvector.dimensions:768}")
    private int dimensions;

    @Value("${app.rag.pgvector.schema-name:public}")
    private String schemaName;

    @Value("${app.rag.pgvector.table-name:love_app_vector_store}")
    private String vectorTableName;

    @Value("${app.rag.pgvector.skip-if-not-empty:true}")
    private boolean skipIfNotEmpty;

    @Value("${spring.datasource.url}")
    private String datasourceUrl;

    @Value("${spring.datasource.username}")
    private String datasourceUsername;

    @Value("${spring.datasource.password}")
    private String datasourcePassword;

    @Bean
    @Primary
    public DataSource dataSource() {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(datasourceUrl);
        dataSource.setUsername(datasourceUsername);
        dataSource.setPassword(datasourcePassword);
        dataSource.setDriverClassName("org.postgresql.Driver");
        dataSource.setMaximumPoolSize(10);
        dataSource.setPoolName("YuAiAgentPgVectorPool");
        return dataSource;
    }

    @Bean
    @Primary
    public JdbcTemplate jdbcTemplate(DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    /**
     * 对外统一注入名：loveAppVectorStore（兼容 LoveApp）
     * 同时保留 pgVectorVectorStore 别名（兼容旧测试）
     */
    @Bean({"loveAppVectorStore", "pgVectorVectorStore"})
    public VectorStore loveAppVectorStore(
            JdbcTemplate jdbcTemplate,
            @Qualifier("ollamaEmbeddingModel") EmbeddingModel ollamaEmbeddingModel) {
        ensureVectorExtension(jdbcTemplate);

        PgVectorStore pgVectorStore = PgVectorStore.builder(jdbcTemplate, ollamaEmbeddingModel)
                .dimensions(dimensions)
                .distanceType(COSINE_DISTANCE)
                .indexType(HNSW)
                .initializeSchema(true)
                .schemaName(schemaName)
                .vectorTableName(vectorTableName)
                .maxDocumentBatchSize(10000)
                .build();
        // builder.build() 不会自动建表；必须先初始化 schema，再写入向量
        try {
            pgVectorStore.afterPropertiesSet();
        } catch (Exception e) {
            throw new IllegalStateException("初始化 PgVector 表结构失败", e);
        }
        VectorStore vectorStore = pgVectorStore;

        int existing = countDocuments(jdbcTemplate);
        if (skipIfNotEmpty && existing > 0) {
            log.info("PgVector 表 [{}] 已有 {} 条向量，跳过知识库重建（重启免重建）", vectorTableName, existing);
            return vectorStore;
        }

        log.info("PgVector 表 [{}] 为空或强制重建，开始加载知识库文档...", vectorTableName);
        List<Document> documentList = loveAppDocumentLoader.loadMarkdowns();
        List<Document> enrichedDocuments = myKeywordEnricher.enrichDocuments(documentList);
        try {
            vectorStore.add(enrichedDocuments);
            log.info("PgVector 知识库写入完成，文档数约 {}", enrichedDocuments.size());
        } catch (Exception e) {
            log.warn("写入增强文档失败，回退原始文档：{}", e.getMessage());
            vectorStore.add(documentList);
            log.info("PgVector 知识库写入完成（原始文档），文档数约 {}", documentList.size());
        }
        return vectorStore;
    }

    private void ensureVectorExtension(JdbcTemplate jdbcTemplate) {
        try {
            jdbcTemplate.execute("CREATE EXTENSION IF NOT EXISTS vector");
            log.info("已确保 PostgreSQL 安装 vector 扩展");
        } catch (Exception e) {
            log.warn("创建 vector 扩展失败（可能已存在或权限不足）: {}", e.getMessage());
        }
    }

    private int countDocuments(JdbcTemplate jdbcTemplate) {
        try {
            String sql = "SELECT COUNT(*) FROM " + schemaName + "." + vectorTableName;
            Integer count = jdbcTemplate.queryForObject(sql, Integer.class);
            return count == null ? 0 : count;
        } catch (Exception e) {
            // 表尚未创建时 initializeSchema 会建表，此处按空库处理
            log.info("统计向量表记录失败（可能首次启动）: {}", e.getMessage());
            return 0;
        }
    }
}
