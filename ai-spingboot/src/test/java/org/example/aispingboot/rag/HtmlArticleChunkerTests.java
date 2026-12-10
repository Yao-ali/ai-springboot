package org.example.aispingboot.rag;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HtmlArticleChunkerTests {
    private RagProperties properties;
    private HtmlArticleChunker chunker;

    @BeforeEach
    void setUp() {
        properties = new RagProperties();
        properties.setEmbeddingModel("BAAI/bge-m3");
        properties.validate();
        chunker = new HtmlArticleChunker(properties);
    }

    @Test
    void shortArticleProducesOnePlainTextChunkWithHeading() {
        String html = "<h2>考试焦虑</h2><p>先识别紧张感。</p>"
                + "<ul><li>缓慢呼吸</li><li>拆分复习任务</li></ul>";

        List<RagChunk> chunks = chunker.chunk(html);

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).sectionTitle()).isEqualTo("考试焦虑");
        assertThat(chunks.get(0).content())
                .contains("先识别紧张感", "缓慢呼吸", "拆分复习任务")
                .doesNotContain("<h2>", "<li>");
    }

    @Test
    void oversizedParagraphUsesBoundariesAndNeverExceedsMaximum() {
        String sentence = "临近考试时可以先觉察身体反应，再通过缓慢呼吸和现实的复习计划降低紧张。";
        String html = "<h2>应对方法</h2><p>" + sentence.repeat(35) + "</p>";

        List<RagChunk> chunks = chunker.chunk(html);

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allSatisfy(chunk -> {
            assertThat(chunk.content()).isNotBlank();
            assertThat(chunk.content().length()).isLessThanOrEqualTo(properties.getChunkMaxSize());
        });
    }
}
