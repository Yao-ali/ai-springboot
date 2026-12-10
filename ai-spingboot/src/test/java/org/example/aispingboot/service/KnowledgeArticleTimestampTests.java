package org.example.aispingboot.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.example.aispingboot.entity.KnowledgeArticle;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class KnowledgeArticleTimestampTests {
    @Test
    void loadedEntityUpdateLeavesTimestampToMysqlButStillUpdatesArticleContent() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(
                new MybatisConfiguration(), "knowledge-article-timestamp-test");
        assistant.setCurrentNamespace("knowledge-article-timestamp-test");
        var table = TableInfoHelper.initTableInfo(assistant, KnowledgeArticle.class);
        var timestamp = table.getFieldList().stream()
                .filter(field -> "updatedAt".equals(field.getProperty())).findFirst().orElseThrow();
        // This is the SQL fragment used by MyBatis-Plus updateById, not just annotation inspection.
        assertThat(timestamp.getSqlSet("et.")).isNull();
        for (String property : new String[] {"title", "content", "status"}) {
            var field = table.getFieldList().stream()
                    .filter(candidate -> property.equals(candidate.getProperty())).findFirst().orElseThrow();
            assertThat(field.getSqlSet("et.")).contains("et." + property);
        }
    }
}
