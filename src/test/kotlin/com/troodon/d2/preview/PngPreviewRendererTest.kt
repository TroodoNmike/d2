package com.troodon.d2.preview

import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.ui.EmptyIcon
import com.intellij.util.ui.UIUtil
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import javax.swing.JLabel
import javax.swing.SwingUtilities

class PngPreviewRendererTest : BasePlatformTestCase() {

    private lateinit var renderer: PngPreviewRenderer

    override fun setUp() {
        super.setUp()
        renderer = PngPreviewRenderer()
    }

    override fun tearDown() {
        try {
            renderer.dispose()
        } finally {
            super.tearDown()
        }
    }

    @Test
    fun `test getComponent returns non-null component`() {
        val component = renderer.getComponent()
        assertNotNull(component)
    }

    @Test
    fun `test getFileExtension returns png`() {
        assertEquals(".png", renderer.getFileExtension())
    }

    @Test
    fun `test render with valid PNG file`() {
        // Create a temporary PNG file
        val tempFile = createTempFile("test", ".png")
        try {
            val image = BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB)
            ImageIO.write(image, "png", tempFile)

            // Create a temporary source file
            val sourceFile = createTempFile("source", ".d2")
            try {
                sourceFile.writeText("test: diagram")

                // Test rendering
                renderer.render(sourceFile, tempFile)

                // Verify component is still valid
                assertNotNull(renderer.getComponent())
            } finally {
                sourceFile.delete()
            }
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `test zoomIn does not throw exception`() {
        // Should not throw
        renderer.zoomIn()
    }

    @Test
    fun `test zoomOut does not throw exception`() {
        // Should not throw
        renderer.zoomOut()
    }

    @Test
    fun `test multiple zoom operations`() {
        // Should not throw
        renderer.zoomIn()
        renderer.zoomIn()
        renderer.zoomOut()
        renderer.zoomIn()
        renderer.zoomOut()
        renderer.zoomOut()
    }

    @Test
    fun `test dispose does not throw exception`() {
        // Should not throw
        renderer.dispose()
    }

    private fun renderBlankPng(renderer: PngPreviewRenderer, size: Int = 100) {
        val png = File.createTempFile("test", ".png")
        try {
            ImageIO.write(BufferedImage(size, size, BufferedImage.TYPE_INT_RGB), "png", png)
            renderer.render(png, png)
        } finally {
            png.delete()
        }
    }

    private fun imageLabel(renderer: PngPreviewRenderer): JLabel =
        UIUtil.findComponentOfType(renderer.getComponent(), JLabel::class.java)!!

    private fun waitUntil(message: String, condition: () -> Boolean) =
        PlatformTestUtil.waitWithEventsDispatching(message, condition, 10)

    @Test
    fun `test image is shown even if the output file is deleted right after render`() {
        renderBlankPng(renderer)

        waitUntil("Image should be shown") { imageLabel(renderer).icon?.iconWidth == 100 }
    }

    @Test
    fun `test scaling runs off the UI thread and skips outdated zoom steps`() {
        val scaleCalls = AtomicInteger()
        val calledOnUiThread = AtomicInteger()
        val firstCallStarted = CountDownLatch(1)
        val releaseFirstCall = CountDownLatch(1)
        val renderer = PngPreviewRenderer { _, width, height ->
            if (SwingUtilities.isEventDispatchThread()) calledOnUiThread.incrementAndGet()
            if (scaleCalls.incrementAndGet() == 1) {
                firstCallStarted.countDown()
                releaseFirstCall.await(10, TimeUnit.SECONDS)
            }
            EmptyIcon.create(width, height)
        }
        try {
            renderBlankPng(renderer, size = 1000)
            waitUntil("Scaling should start") { firstCallStarted.count == 0L }

            // Would block here if scaling ran on the UI thread
            repeat(10) { renderer.zoomIn() }
            releaseFirstCall.countDown()

            waitUntil("Final zoom level should be shown") {
                (imageLabel(renderer).icon?.iconWidth ?: 0) in 1999..2000
            }
            assertEquals("Only the first and last zoom level should be scaled", 2, scaleCalls.get())
            assertEquals(0, calledOnUiThread.get())
        } finally {
            releaseFirstCall.countDown()
            renderer.dispose()
        }
    }

    @Test
    fun `test error replaces the image`() {
        renderBlankPng(renderer)
        waitUntil("Image should be shown") { imageLabel(renderer).icon != null }

        renderer.render(File("source.d2"), File("does-not-exist.png"))

        waitUntil("Error should be shown") { imageLabel(renderer).text?.contains("Output file not found") == true }
        assertNull(imageLabel(renderer).icon)
    }
}
