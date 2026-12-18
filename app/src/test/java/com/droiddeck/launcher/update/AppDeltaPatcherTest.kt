package com.droiddeck.launcher.update

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.GZIPOutputStream

class AppDeltaPatcherTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun buildPatch(
        base: ByteArray,
        target: ByteArray,
        ops: (DataOutputStream) -> Unit,
        overrideBaseSha: ByteArray? = null,
        overrideTargetSha: ByteArray? = null,
        overrideTargetSize: Long? = null,
        magic: String = "DDDP",
        version: Int = 1,
    ): File {
        val baseFile = tmp.newFile("base-${System.nanoTime()}.apk").apply { writeBytes(base) }
        val targetFile = tmp.newFile("target-${System.nanoTime()}.apk").apply { writeBytes(target) }
        val baseSha = overrideBaseSha ?: AppDeltaPatcher.sha256(baseFile)
        val targetSha = overrideTargetSha ?: AppDeltaPatcher.sha256(targetFile)

        val patch = tmp.newFile("patch-${System.nanoTime()}.dddp")
        val body = ByteArrayOutputStream().also { baos ->
            GZIPOutputStream(baos).use { gz ->
                DataOutputStream(gz).use { dos ->
                    ops(dos)
                    dos.writeByte(0) // OP_EOF
                }
            }
        }.toByteArray()

        DataOutputStream(patch.outputStream()).use { out ->
            out.write(magic.toByteArray(Charsets.US_ASCII))
            out.writeByte(version)
            out.write(baseSha)
            out.write(targetSha)
            out.writeLong(overrideTargetSize ?: target.size.toLong())
            out.write(body)
        }
        return patch
    }

    @Test
    fun appliesCopyAndLiteralOpsBitExactly() {
        val base = ByteArray(4096) { (it * 31).toByte() }
        val extra = "NEW-DROIDDECK-PAYLOAD".toByteArray()
        val target = base.copyOfRange(512, 2048) + extra + base.copyOfRange(0, 512)
        val baseFile = tmp.newFile("base.apk").apply { writeBytes(base) }
        val outFile = File(tmp.root, "out.apk")

        val patch = buildPatch(base, target, { dos ->
            dos.writeByte(1); dos.writeLong(512L); dos.writeLong(1536L)
            dos.writeByte(2); dos.writeLong(extra.size.toLong()); dos.write(extra)
            dos.writeByte(1); dos.writeLong(0L); dos.writeLong(512L)
        })

        var lastProgress = 0f
        AppDeltaPatcher.apply(baseFile, patch, outFile) { p -> lastProgress = p }
        assertArrayEquals(target, outFile.readBytes())
        assertTrue(lastProgress >= 0.99f)
    }

    @Test
    fun rejectsBaseHashMismatch() {
        val base = ByteArray(1024) { 1 }
        val target = ByteArray(1024) { 2 }
        val baseFile = tmp.newFile("base2.apk").apply { writeBytes(base) }
        val outFile = File(tmp.root, "out2.apk")
        val patch = buildPatch(base, target, { dos ->
            dos.writeByte(2); dos.writeLong(target.size.toLong()); dos.write(target)
        }, overrideBaseSha = ByteArray(32) { 0x55 })

        try {
            AppDeltaPatcher.apply(baseFile, patch, outFile)
            fail("Expected IOException for base SHA mismatch")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("Base APK SHA-256 mismatch"))
        }
    }

    @Test
    fun rejectsTargetHashMismatch() {
        val base = ByteArray(1024) { 1 }
        val target = ByteArray(1024) { 2 }
        val baseFile = tmp.newFile("base3.apk").apply { writeBytes(base) }
        val outFile = File(tmp.root, "out3.apk")
        val patch = buildPatch(base, target, { dos ->
            dos.writeByte(2); dos.writeLong(target.size.toLong()); dos.write(target)
        }, overrideTargetSha = ByteArray(32) { 0x77 })

        try {
            AppDeltaPatcher.apply(baseFile, patch, outFile)
            fail("Expected IOException for target SHA mismatch")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("Reconstructed APK SHA-256 mismatch"))
        }
    }

    @Test
    fun rejectsInvalidMagic() {
        val base = ByteArray(256) { 3 }
        val baseFile = tmp.newFile("base4.apk").apply { writeBytes(base) }
        val outFile = File(tmp.root, "out4.apk")
        val patch = buildPatch(base, base, { dos ->
            dos.writeByte(1); dos.writeLong(0L); dos.writeLong(base.size.toLong())
        }, magic = "NOPE")

        try {
            AppDeltaPatcher.apply(baseFile, patch, outFile)
            fail("Expected IOException for invalid magic")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("Invalid DDDP magic"))
        }
    }
}
