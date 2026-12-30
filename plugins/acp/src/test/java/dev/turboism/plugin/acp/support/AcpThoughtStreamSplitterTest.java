package dev.turboism.plugin.acp.support;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Verifies streaming extraction of inline reasoning tags across chunk boundaries and code fences. */
class AcpThoughtStreamSplitterTest {

    @Test
    void splitsChunkedThinkTagsAndPreservesCodeFences() {
        final AcpThoughtStreamSplitter splitter = new AcpThoughtStreamSplitter();
        final StringBuilder text = new StringBuilder();
        final StringBuilder thought = new StringBuilder();

        splitter.accept("<thi", text::append, thought::append);
        splitter.accept("nk>step 1\nstep 2</thi", text::append, thought::append);
        splitter.accept("nk>\n\nFinal answer.\n```xml\n<think>literal</think>\n```", text::append, thought::append);
        splitter.flush(text::append, thought::append);

        assertEquals("step 1\nstep 2", thought.toString());
        assertEquals("Final answer.\n```xml\n<think>literal</think>\n```", text.toString());
    }
}
