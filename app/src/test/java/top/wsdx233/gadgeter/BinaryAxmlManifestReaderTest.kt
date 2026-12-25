package top.wsdx233.gadgeter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.wsdx233.gadgeter.patcher.BinaryAxmlManifestReader
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BinaryAxmlManifestReaderTest {

    @Test
    fun parseBytes_utf8ManifestWithLauncherAndProvider() {
        val axml = buildSyntheticAxml(
            useUtf8 = true,
            includeAttrNames = true,
            applicationName = "android.app.Application",
            activityName = ".MainActivity",
            providerName = "com.example.game.InitProvider"
        )
        val config = BinaryAxmlManifestReader.parseBytes(axml)
        assertNotNull(config)
        config!!
        assertEquals("com.example.game", config.packageName)
        assertEquals("android.app.Application", config.applicationName)
        assertEquals(listOf("com.example.game.MainActivity"), config.launcherActivities)
        // Custom launcher & ContentProvider should be prioritized ahead of framework android.app.Application
        assertEquals("com.example.game.MainActivity", config.candidateClasses.first())
        assertTrue(config.candidateClasses.contains("com.example.game.InitProvider"))
        assertEquals("android.app.Application", config.candidateClasses.last())
    }

    @Test
    fun parseBytes_utf16ManifestWithObfuscatedAttrNamesResolvedByResId() {
        val axml = buildSyntheticAxml(
            useUtf8 = false,
            includeAttrNames = false,
            applicationName = "com.example.game.GameApp",
            activityName = ".SplashActivity",
            providerName = "com.example.game.BootProvider"
        )
        val config = BinaryAxmlManifestReader.parseBytes(axml)
        assertNotNull(config)
        config!!
        assertEquals("com.example.game", config.packageName)
        assertEquals("com.example.game.GameApp", config.applicationName)
        assertEquals(listOf("com.example.game.SplashActivity"), config.launcherActivities)
        assertEquals("com.example.game.GameApp", config.candidateClasses.first())
        assertTrue(config.candidateClasses.contains("com.example.game.BootProvider"))
    }

    private fun buildSyntheticAxml(
        useUtf8: Boolean,
        includeAttrNames: Boolean,
        applicationName: String,
        activityName: String,
        providerName: String
    ): ByteArray {
        val ns = "http://schemas.android.com/apk/res/android"
        // Indices 0..1 map to resource map entries (name=0x01010003)
        val nameAttrStr = if (includeAttrNames) "name" else ""
        val strings = listOf(
            nameAttrStr, // 0 -> resId 0x01010003
            "package",   // 1
            ns,          // 2
            "manifest",  // 3
            "com.example.game", // 4
            "application", // 5
            applicationName, // 6
            "activity",  // 7
            activityName, // 8
            "intent-filter", // 9
            "action",    // 10
            "android.intent.action.MAIN", // 11
            "category",  // 12
            "android.intent.category.LAUNCHER", // 13
            "provider",  // 14
            providerName // 15
        )
        val stringPool = encodeStringPool(strings, useUtf8)
        val resMap = encodeResMap(intArrayOf(0x01010003))

        val body = ByteArrayOutputStream()
        body.write(stringPool)
        body.write(resMap)

        // <manifest package="com.example.game">
        body.write(encodeStartElement(3, listOf(Attr(-1, 1, 4, 0x03, 4))))
        // <application android:name="...">
        body.write(encodeStartElement(5, listOf(Attr(2, 0, 6, 0x03, 6))))
        // <activity android:name="...">
        body.write(encodeStartElement(7, listOf(Attr(2, 0, 8, 0x03, 8))))
        // <intent-filter><action name="MAIN"/><category name="LAUNCHER"/></intent-filter>
        body.write(encodeStartElement(9, emptyList()))
        body.write(encodeStartElement(10, listOf(Attr(2, 0, 11, 0x03, 11))))
        body.write(encodeEndElement(10))
        body.write(encodeStartElement(12, listOf(Attr(2, 0, 13, 0x03, 13))))
        body.write(encodeEndElement(12))
        body.write(encodeEndElement(9))
        body.write(encodeEndElement(7))
        // <provider android:name="...">
        body.write(encodeStartElement(14, listOf(Attr(2, 0, 15, 0x03, 15))))
        body.write(encodeEndElement(14))
        body.write(encodeEndElement(5))
        body.write(encodeEndElement(3))

        val bodyBytes = body.toByteArray()
        val total = 8 + bodyBytes.size
        val out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(0x0003)
        out.putShort(8)
        out.putInt(total)
        out.put(bodyBytes)
        return out.array()
    }

    private data class Attr(val ns: Int, val name: Int, val raw: Int, val type: Int, val data: Int)

    private fun encodeStringPool(strings: List<String>, useUtf8: Boolean): ByteArray {
        val offsets = IntArray(strings.size)
        val dataOut = ByteArrayOutputStream()
        for ((i, s) in strings.withIndex()) {
            offsets[i] = dataOut.size()
            if (useUtf8) {
                val utf8 = s.toByteArray(Charsets.UTF_8)
                dataOut.write(s.length)
                dataOut.write(utf8.size)
                dataOut.write(utf8)
                dataOut.write(0)
            } else {
                val utf16 = s.toByteArray(Charsets.UTF_16LE)
                val lenBuf = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(s.length.toShort())
                dataOut.write(lenBuf.array())
                dataOut.write(utf16)
                dataOut.write(0)
                dataOut.write(0)
            }
        }
        while (dataOut.size() % 4 != 0) dataOut.write(0)
        val strData = dataOut.toByteArray()
        val stringsStart = 28 + offsets.size * 4
        val chunkSize = stringsStart + strData.size
        val buf = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(0x0001)
        buf.putShort(28)
        buf.putInt(chunkSize)
        buf.putInt(strings.size)
        buf.putInt(0) // styleCount
        buf.putInt(if (useUtf8) 0x0100 else 0)
        buf.putInt(stringsStart)
        buf.putInt(0) // stylesStart
        for (o in offsets) buf.putInt(o)
        buf.put(strData)
        return buf.array()
    }

    private fun encodeResMap(ids: IntArray): ByteArray {
        val size = 8 + ids.size * 4
        val buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(0x0180)
        buf.putShort(8)
        buf.putInt(size)
        for (id in ids) buf.putInt(id)
        return buf.array()
    }

    private fun encodeStartElement(nameIdx: Int, attrs: List<Attr>): ByteArray {
        val size = 36 + attrs.size * 20
        val buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(0x0102)
        buf.putShort(16)
        buf.putInt(size)
        buf.putInt(1) // line
        buf.putInt(-1) // comment
        buf.putInt(-1) // ns
        buf.putInt(nameIdx)
        buf.putShort(20) // attrStart
        buf.putShort(20) // attrSize
        buf.putShort(attrs.size.toShort())
        buf.putShort(0) // idIndex
        buf.putShort(0) // classIndex
        buf.putShort(0) // styleIndex
        for (a in attrs) {
            buf.putInt(a.ns)
            buf.putInt(a.name)
            buf.putInt(a.raw)
            buf.putShort(8)
            buf.put(0)
            buf.put(a.type.toByte())
            buf.putInt(a.data)
        }
        return buf.array()
    }

    private fun encodeEndElement(nameIdx: Int): ByteArray {
        val buf = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(0x0103)
        buf.putShort(16)
        buf.putInt(24)
        buf.putInt(1)
        buf.putInt(-1)
        buf.putInt(-1)
        buf.putInt(nameIdx)
        return buf.array()
    }
}
