package com.landrop.app.core

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Path

class MotionPhotosTest {

    @TempDir
    lateinit var dir: Path

    @Test
    fun `jpeg with appended mp4 is complete`() {
        assertTrue(MotionPhotos.isComplete(write("ok.jpg", jpeg() + mp4())))
    }

    @Test
    fun `jpeg without video is not complete`() {
        assertFalse(MotionPhotos.isComplete(write("still.jpg", jpeg())))
    }

    @Test
    fun `truncated video trailer is rejected`() {
        assertFalse(MotionPhotos.isComplete(write("short.jpg", jpeg() + mp4(truncate = 200))))
    }

    @Test
    fun `samsung style trailer marker after video is accepted`() {
        val trailer = "MotionPhoto_Data".toByteArray()
        assertTrue(MotionPhotos.isComplete(write("samsung.jpg", jpeg() + mp4() + trailer)))
    }

    @Test
    fun `heif with a video track is complete`() {
        val heif = bmffWithMeta("handler\"vide\"")
        assertTrue(MotionPhotos.isComplete(write("live.heic", heif)))
    }

    @Test
    fun `heif with only a picture handler is rejected`() {
        val heif = bmffWithMeta("handler\"pict\"")
        assertFalse(MotionPhotos.isComplete(write("still.heic", heif)))
    }

    @Test
    fun `video found across a large scan chunk is complete`() {
        val bigStill = jpeg() + ByteArray(2 * 1024 * 1024) { 0x42 }
        assertTrue(MotionPhotos.isComplete(write("big.jpg", bigStill + mp4(videoBytes = 2 * 1024 * 1024))))
    }

    @Test
    fun `zero padding after the video is accepted`() {
        val padded = jpeg() + mp4() + ByteArray(64 * 1024)
        assertTrue(MotionPhotos.isComplete(write("padded.jpg", padded)))
    }

    @Test
    fun `complete still jpeg is a complete image`() {
        assertTrue(MotionPhotos.isCompleteImage(write("still.jpg", jpeg())))
    }

    @Test
    fun `truncated still jpeg is not a complete image`() {
        val cut = jpeg().let { it.copyOf(it.size - 8) }
        assertFalse(MotionPhotos.isCompleteImage(write("cut.jpg", cut)))
    }

    @Test
    fun `complete heif still is a complete image`() {
        assertTrue(MotionPhotos.isCompleteImage(write("still.heic", bmffWithMeta("pict"))))
    }

    @Test
    fun `truncated heif still is not a complete image`() {
        val full = bmffWithMeta("pict")
        assertFalse(MotionPhotos.isCompleteImage(write("cut.heic", full.copyOf(full.size - 20))))
    }

    @Test
    fun `jpeg with vendor data after eoi is a complete image`() {
        val vendor = jpeg() + "DfxData".toByteArray() + ByteArray(256) { 0x7f }
        assertTrue(MotionPhotos.isCompleteImage(write("huawei.jpg", vendor)))
    }

    @Test
    fun `jpeg with a large trailer after eoi is a complete image`() {
        val vendor = jpeg() + ByteArray(200 * 1024) { 0x5a }
        assertTrue(MotionPhotos.isCompleteImage(write("trailer.jpg", vendor)))
    }

    @Test
    fun `image header is sniffed from bytes not the file name`() {
        assertTrue(MotionPhotos.hasImageHeader(write("renamed.bin", jpeg())))
        assertTrue(MotionPhotos.hasImageHeader(write("shot", bmffWithMeta("pict"))))
        assertTrue(MotionPhotos.hasImageHeader(write("a.png", byteArrayOf(0x89.toByte()) + "PNG\r\n\u001a\n".toByteArray() + ByteArray(8))))
        assertFalse(MotionPhotos.hasImageHeader(write("notes.jpg", "not an image".toByteArray())))
    }

    @Test
    fun `plain jpeg that happens to contain ftyp is rejected`() {
        val fake = jpeg() + "ftyp".toByteArray() + ByteArray(64)
        assertFalse(MotionPhotos.isComplete(write("fake.jpg", fake)))
    }

    private fun write(name: String, bytes: ByteArray): File =
        File(dir.toFile(), name).apply { writeBytes(bytes) }

    private fun jpeg(): ByteArray =
        byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) +
            "JFIF".toByteArray() +
            ByteArray(256) { 0x42 } +
            byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    private fun mp4(videoBytes: Int = 4096, truncate: Int = 0): ByteArray {
        val ftyp = box(
            "ftyp",
            "isom".toByteArray() + ByteArray(4) + "isommp41".toByteArray()
        )
        val moov = box("moov", ByteArray(32) { 0x11 })
        val mdat = box("mdat", ByteArray(videoBytes) { 0x22 })
        val all = ftyp + moov + mdat
        return if (truncate > 0) all.copyOf(all.size - truncate) else all
    }

    private fun bmffWithMeta(metaText: String): ByteArray {
        val ftyp = box(
            "ftyp",
            "heic".toByteArray() + ByteArray(4) + "mif1heic".toByteArray()
        )
        val meta = box("meta", metaText.toByteArray())
        val mdat = box("mdat", ByteArray(128) { 0x33 })
        return ftyp + meta + mdat
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { data ->
            data.writeInt(8 + payload.size)
            data.write(type.toByteArray(Charsets.US_ASCII))
            data.write(payload)
        }
        return out.toByteArray()
    }
}