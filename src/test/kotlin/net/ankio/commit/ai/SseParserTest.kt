package net.ankio.commit.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class SseParserTest {
    @Test
    fun accumulatesContentAcrossChunks() {
        val parser = SseParser()
        val out = StringBuilder()
        parser.process("data: {\"choices\":[{\"delta\":{\"content\":\"Hel\"}}]}\n\n") { out.append(it) }
        parser.process("data: {\"choices\":[{\"delta\":{\"content\":\"lo\"}}]}\n\n") { out.append(it) }
        parser.process("data: [DONE]\n\n") { out.append(it) }
        assertEquals("Hello", out.toString())
    }

    @Test
    fun handlesSplitFrames() {
        val parser = SseParser()
        val out = StringBuilder()
        parser.process("data: {\"choices\":[{\"delta\":{\"content\":\"A\"}}]}\n") { out.append(it) }
        parser.process("\ndata: {\"choices\":[{\"delta\":{\"content\":\"B\"}}]}\n\n") { out.append(it) }
        assertEquals("AB", out.toString())
    }
}
