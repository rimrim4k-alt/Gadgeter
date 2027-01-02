package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.wsdx233.gadgeter.patcher.JelfNativeAnalyzer
import java.nio.ByteBuffer
import java.nio.ByteOrder

class JelfNativeAnalyzerTest {

    @Test
    fun alignmentCheck_detects16KbVs4Kb() {
        assertTrue(JelfNativeAnalyzer.isAlignment16KbReady(16_384L))
        assertTrue(JelfNativeAnalyzer.isAlignment16KbReady(65_536L))
        assertFalse(JelfNativeAnalyzer.isAlignment16KbReady(4_096L))
        assertFalse(JelfNativeAnalyzer.isAlignment16KbReady(0L))
        assertEquals("16 KB", JelfNativeAnalyzer.formatAlignLabel(16_384L))
        assertEquals("4 KB", JelfNativeAnalyzer.formatAlignLabel(4_096L))
    }

    @Test
    fun parseElfBytes_parsesSyntheticArm64SharedObjectWith16KbLoadSegment() {
        val elfBytes = buildMinimalArm64Elf(loadAlign = 16_384L)
        val report = JelfNativeAnalyzer.parseElfBytes(elfBytes, "lib/arm64-v8a/libdemo.so")
        assertNotNull(report)
        report!!
        assertEquals("arm64-v8a", report.abi)
        assertEquals("AArch64", report.archLabel)
        assertEquals("64-bit", report.classLabel)
        assertEquals("LE", report.endianLabel)
        assertEquals("ET_DYN (.so)", report.typeLabel)
        assertTrue(report.isPie)
        assertTrue(report.is16KbAligned)
        assertEquals(16_384L, report.minLoadAlignBytes)
        assertEquals(1, report.loadSegments.size)
        assertEquals("R-X", report.loadSegments[0].flags)
    }

    @Test
    fun parseElfBytes_flags4KbAlignedArm64Library() {
        val elfBytes = buildMinimalArm64Elf(loadAlign = 4_096L)
        val report = JelfNativeAnalyzer.parseElfBytes(elfBytes, "lib/arm64-v8a/liblegacy.so")
        assertNotNull(report)
        assertFalse(report!!.is16KbAligned)
        assertEquals(4_096L, report.minLoadAlignBytes)
    }

    private fun buildMinimalArm64Elf(loadAlign: Long): ByteArray {
        val buf = ByteBuffer.allocate(120).order(ByteOrder.LITTLE_ENDIAN)
        // ELF64 header (64 bytes)
        buf.put(0x7F); buf.put('E'.code.toByte()); buf.put('L'.code.toByte()); buf.put('F'.code.toByte())
        buf.put(2) // EI_CLASS = ELFCLASS64
        buf.put(1) // EI_DATA = ELFDATA2LSB
        buf.put(1) // EI_VERSION = EV_CURRENT
        buf.position(16)
        buf.putShort(3)   // e_type = ET_DYN
        buf.putShort(183) // e_machine = EM_AARCH64
        buf.putInt(1)     // e_version
        buf.putLong(0x1000L) // e_entry
        buf.putLong(64L)     // e_phoff
        buf.putLong(0L)      // e_shoff
        buf.putInt(0)        // e_flags
        buf.putShort(64)     // e_ehsize
        buf.putShort(56)     // e_phentsize
        buf.putShort(1)      // e_phnum
        buf.putShort(64)     // e_shentsize
        buf.putShort(0)      // e_shnum
        buf.putShort(0)      // e_shstrndx

        // Elf64_Phdr (56 bytes) at offset 64: PT_LOAD, R-X
        buf.position(64)
        buf.putInt(1)          // p_type = PT_LOAD
        buf.putInt(5)          // p_flags = PF_R (4) | PF_X (1)
        buf.putLong(0L)        // p_offset
        buf.putLong(0x1000L)   // p_vaddr
        buf.putLong(0x1000L)   // p_paddr
        buf.putLong(120L)      // p_filesz
        buf.putLong(120L)      // p_memsz
        buf.putLong(loadAlign) // p_align
        return buf.array()
    }
}
