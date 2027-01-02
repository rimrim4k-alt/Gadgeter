package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.wsdx233.gadgeter.patcher.R8DexStudioEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder

class R8DexStudioTest {

    @Test
    fun parseDexHeader_extractsVersionAndCounts() {
        val bytes = ByteArray(112)
        // magic: "dex\n039\0"
        val magic = "dex\n039\u0000".toByteArray(Charsets.US_ASCII)
        System.arraycopy(magic, 0, bytes, 0, magic.size)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(32, 4096)   // file_size
        buf.putInt(56, 120)    // string_ids_size
        buf.putInt(64, 48)     // type_ids_size
        buf.putInt(80, 32)     // field_ids_size
        buf.putInt(88, 32_768) // method_ids_size (50% capacity)
        buf.putInt(96, 18)     // class_defs_size

        val metrics = R8DexStudioEngine.parseDexHeader(bytes, "classes.dex")
        assertNotNull(metrics)
        metrics!!
        assertEquals("039", metrics.magicVersion)
        assertEquals(4096, metrics.sizeBytes)
        assertEquals(120, metrics.stringCount)
        assertEquals(48, metrics.typeCount)
        assertEquals(32, metrics.fieldCount)
        assertEquals(32_768, metrics.methodCount)
        assertEquals(18, metrics.classCount)
        assertTrue(metrics.methodUsageFraction in 0.49f..0.51f)
    }

    @Test
    fun formatSignedDelta_formatsPositiveAndNegative() {
        val saved = R8DexStudioEngine.ReDexBenchmarkResult(
            entryName = "classes.dex",
            success = true,
            originalBytes = 1000L,
            compiledBytes = 900L,
            outputDexCount = 1,
            durationMs = 240L
        )
        assertEquals("-10.0% · 240 ms", R8DexStudioEngine.formatSignedDelta(saved))

        val grew = saved.copy(compiledBytes = 1050L, durationMs = 180L)
        assertEquals("+5.0% · 180 ms", R8DexStudioEngine.formatSignedDelta(grew))
    }
}
