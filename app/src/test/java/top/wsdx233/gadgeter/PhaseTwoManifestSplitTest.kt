package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.wsdx233.gadgeter.patcher.AxmlIntegrityValidator
import top.wsdx233.gadgeter.patcher.SplitMergeGuard
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PhaseTwoManifestSplitTest {

    @Test
    fun axmlValidator_acceptsValidMinimalManifest() {
        val axml = buildTestAxml(
            strings = listOf("manifest", "application"),
            elements = listOf(
                Triple(0, 0, true),   // <manifest>
                Triple(1, 0, true),   // <application>
                Triple(1, 0, false),  // </application>
                Triple(0, 0, false)   // </manifest>
            )
        )
        val report = AxmlIntegrityValidator.validate(axml)
        assertTrue("Expected valid AXML, errors=${report.errors}", report.isValid)
        assertTrue(report.hasManifestTag)
        assertTrue(report.hasApplicationTag)
        assertEquals(2, report.startElements)
        assertEquals(2, report.endElements)
    }

    @Test
    fun axmlValidator_rejectsUnbalancedAndTruncatedManifest() {
        val unbalanced = buildTestAxml(
            strings = listOf("manifest", "application"),
            elements = listOf(
                Triple(0, 0, true),
                Triple(1, 0, true),
                Triple(1, 0, false)
                // missing </manifest>
            )
        )
        val rep1 = AxmlIntegrityValidator.validate(unbalanced)
        assertFalse(rep1.isValid)
        assertTrue(rep1.errors.any { it.contains("Unbalanced") })

        val truncated = unbalanced.copyOf(unbalanced.size - 5)
        val rep2 = AxmlIntegrityValidator.validate(truncated)
        assertFalse(rep2.isValid)
    }

    @Test
    fun axmlValidator_detectsMissingApplicationTag() {
        val axml = buildTestAxml(
            strings = listOf("manifest"),
            elements = listOf(
                Triple(0, 0, true),
                Triple(0, 0, false)
            )
        )
        val report = AxmlIntegrityValidator.validate(axml)
        assertFalse(report.isValid)
        assertTrue(report.errors.any { it.contains("<application>") })
    }

    @Test
    fun splitMergeGuard_warnsWhenBaseRequiresMissingSplitsAndAbi() {
        val result = SplitMergeGuard.audit(
            requiresSplits = true,
            requiredSplitTypes = "base__abi,base__density",
            mergedSplitCount = 0,
            existingAbis = emptyList(),
            skippedConflicts = listOf("split_config.en.apk:resources.arsc (kept base)")
        )
        assertTrue(result.hasWarnings)
        assertEquals(3, result.warnings.size)
        assertTrue(result.warnings[0].contains("Split APK requirements"))
        assertTrue(result.warnings[1].contains("ABI split"))
        assertTrue(result.warnings[2].contains("resources.arsc"))
    }

    @Test
    fun splitMergeGuard_isCleanForCompleteBundle() {
        val result = SplitMergeGuard.audit(
            requiresSplits = true,
            requiredSplitTypes = "base__abi",
            mergedSplitCount = 2,
            existingAbis = listOf("arm64-v8a"),
            skippedConflicts = emptyList()
        )
        assertFalse(result.hasWarnings)
    }

    private fun buildTestAxml(
        strings: List<String>,
        elements: List<Triple<Int, Int, Boolean>>
    ): ByteArray {
        val poolBytes = buildUtf8StringPool(strings)
        val body = ByteArrayOutputStream()
        body.write(poolBytes)
        for ((nameIdx, _, isStart) in elements) {
            if (isStart) {
                val chunk = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putShort(0x0102.toShort()) // START_ELEMENT
                    putShort(16.toShort())     // headerSize
                    putInt(36)                 // size
                    putInt(1)                  // lineNumber
                    putInt(-1)                 // comment
                    putInt(-1)                 // ns
                    putInt(nameIdx)            // name
                    putShort(20.toShort())     // attributeStart
                    putShort(20.toShort())     // attributeSize
                    putShort(0.toShort())      // attributeCount
                    putShort(0.toShort())      // idIndex
                    putShort(0.toShort())      // classIndex
                    putShort(0.toShort())      // styleIndex
                }.array()
                body.write(chunk)
            } else {
                val chunk = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putShort(0x0103.toShort()) // END_ELEMENT
                    putShort(16.toShort())
                    putInt(24)
                    putInt(1)
                    putInt(-1)
                    putInt(-1)
                    putInt(nameIdx)
                }.array()
                body.write(chunk)
            }
        }
        val bodyBytes = body.toByteArray()
        val totalSize = 8 + bodyBytes.size
        return ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0003.toShort()) // RES_XML_TYPE
            putShort(8.toShort())
            putInt(totalSize)
            put(bodyBytes)
        }.array()
    }

    private fun buildUtf8StringPool(strings: List<String>): ByteArray {
        val offsets = IntArray(strings.size)
        val data = ByteArrayOutputStream()
        for ((i, s) in strings.withIndex()) {
            offsets[i] = data.size()
            val utf8 = s.toByteArray(Charsets.UTF_8)
            data.write(s.length)
            data.write(utf8.size)
            data.write(utf8)
            data.write(0)
        }
        while (data.size() % 4 != 0) data.write(0)
        val strData = data.toByteArray()
        val stringsStart = 28 + strings.size * 4
        val chunkSize = stringsStart + strData.size
        return ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0001.toShort()) // RES_STRING_POOL_TYPE
            putShort(28.toShort())
            putInt(chunkSize)
            putInt(strings.size)
            putInt(0) // styleCount
            putInt(0x0100) // UTF-8
            putInt(stringsStart)
            putInt(0)
            offsets.forEach { putInt(it) }
            put(strData)
        }.array()
    }
}
