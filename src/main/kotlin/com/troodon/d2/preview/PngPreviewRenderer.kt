package com.troodon.d2.preview

import com.intellij.openapi.application.ApplicationManager
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.concurrency.AppExecutorUtil
import java.awt.BorderLayout
import java.awt.Cursor
import java.awt.Image
import java.awt.Point
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import javax.swing.*

class PngPreviewRenderer(
    private val scaleImage: (Image, Int, Int) -> Icon = ::scaleSmoothly
) : PreviewRenderer {

    private val imageLabel = JLabel()
    private val scrollPane = JBScrollPane(imageLabel)
    private val panel = JPanel(BorderLayout())

    private var originalImage: Image? = null
    private var zoomLevel = 1.0
    private val zoomStep = 0.1
    private val minZoom = 0.1
    private val maxZoom = 5.0

    private val scaleExecutor = AppExecutorUtil.createBoundedApplicationPoolExecutor("D2 PNG Scaling", 1)
    private val latestScaleRequest = AtomicInteger()
    private var disposed = false

    private var dragStart: Point? = null

    init {
        panel.add(scrollPane, BorderLayout.CENTER)
        imageLabel.horizontalAlignment = JLabel.CENTER
        imageLabel.verticalAlignment = JLabel.CENTER

        setupZoomAndDrag()
    }

    override fun getComponent(): JComponent = panel

    /** Decodes the image on the calling thread, so call this from a background thread. */
    override fun render(sourceFile: File, outputFile: File) {
        if (!outputFile.exists()) {
            showError("Output file not found")
            return
        }
        val image = ImageIO.read(outputFile)
        if (image == null) {
            showError("Failed to load image")
            return
        }

        ApplicationManager.getApplication().invokeLater {
            if (disposed) return@invokeLater
            imageLabel.text = null
            originalImage = image

            // Only calculate fit to screen zoom if this is the first render (zoomLevel == 1.0)
            if (zoomLevel == 1.0) {
                zoomLevel = calculateFitToScreenZoom(image)
            }

            updateZoom(restoreScrollPosition = true)
        }
    }

    override fun zoomIn() {
        if (zoomLevel < maxZoom) {
            zoomLevel = (zoomLevel + zoomStep).coerceAtMost(maxZoom)
            updateZoom()
        }
    }

    override fun zoomOut() {
        if (zoomLevel > minZoom) {
            zoomLevel = (zoomLevel - zoomStep).coerceAtLeast(minZoom)
            updateZoom()
        }
    }

    override fun getFileExtension(): String = ".png"

    override fun dispose() {
        disposed = true
        originalImage = null
        latestScaleRequest.incrementAndGet() // Skip a pending scale request
    }

    private fun setupZoomAndDrag() {
        // Mouse wheel zoom
        scrollPane.addMouseWheelListener { e: MouseWheelEvent ->
            if (e.isControlDown || e.isMetaDown) {
                e.consume()
                if (e.wheelRotation < 0) {
                    zoomIn()
                } else {
                    zoomOut()
                }
            }
        }

        // Drag to pan
        val mouseAdapter = object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                if (SwingUtilities.isLeftMouseButton(e)) {
                    dragStart = Point(e.x, e.y)
                    scrollPane.cursor = Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR)
                }
            }

            override fun mouseReleased(e: MouseEvent) {
                dragStart = null
                scrollPane.cursor = Cursor.getDefaultCursor()
            }

            override fun mouseDragged(e: MouseEvent) {
                dragStart?.let { start ->
                    val viewport = scrollPane.viewport
                    val viewPosition = viewport.viewPosition

                    val deltaX = start.x - e.x
                    val deltaY = start.y - e.y

                    viewPosition.translate(deltaX, deltaY)

                    imageLabel.scrollRectToVisible(
                        java.awt.Rectangle(viewPosition, viewport.size)
                    )

                    dragStart = Point(e.x, e.y)
                }
            }
        }

        scrollPane.addMouseListener(mouseAdapter)
        scrollPane.addMouseMotionListener(mouseAdapter)
        imageLabel.addMouseListener(mouseAdapter)
        imageLabel.addMouseMotionListener(mouseAdapter)
    }

    /**
     * Scales the image to the current zoom level in the background, since that can
     * take a second for a large diagram. Requests that are outdated by the time the
     * worker reaches them are skipped, so a burst of zoom steps does not queue up.
     */
    private fun updateZoom(restoreScrollPosition: Boolean = false) {
        val image = originalImage ?: return
        val width = (image.getWidth(null) * zoomLevel).toInt().coerceAtLeast(1)
        val height = (image.getHeight(null) * zoomLevel).toInt().coerceAtLeast(1)

        val request = latestScaleRequest.incrementAndGet()
        scaleExecutor.execute {
            if (request != latestScaleRequest.get()) return@execute
            val icon = scaleImage(image, width, height)

            ApplicationManager.getApplication().invokeLater {
                // The image was replaced, failed to load, or the preview was closed meanwhile
                if (originalImage !== image) return@invokeLater

                val viewport = scrollPane.viewport
                val savedPosition = viewport.viewPosition
                imageLabel.icon = icon
                if (restoreScrollPosition) {
                    // Restore scroll position after the new icon has been laid out
                    SwingUtilities.invokeLater { viewport.viewPosition = savedPosition }
                }
            }
        }
    }

    private fun calculateFitToScreenZoom(image: Image): Double {
        val imageWidth = image.getWidth(null)
        val imageHeight = image.getHeight(null)

        val viewportWidth = scrollPane.viewport.width
        val viewportHeight = scrollPane.viewport.height

        // Add some padding (90% of viewport)
        val maxWidth = viewportWidth * 0.9
        val maxHeight = viewportHeight * 0.9

        if (imageWidth <= 0 || imageHeight <= 0 || viewportWidth <= 0 || viewportHeight <= 0) {
            return 1.0
        }

        val widthScale = maxWidth / imageWidth
        val heightScale = maxHeight / imageHeight

        // Use the smaller scale to ensure the entire image fits
        return minOf(widthScale, heightScale, 1.0).coerceAtLeast(minZoom)
    }

    private fun showError(message: String) {
        ApplicationManager.getApplication().invokeLater {
            originalImage = null
            imageLabel.icon = null
            imageLabel.text = "<html><body style='color: red;'>$message</body></html>"
        }
    }
}

private fun scaleSmoothly(image: Image, width: Int, height: Int): Icon =
    ImageIcon(image.getScaledInstance(width, height, Image.SCALE_SMOOTH)) // ImageIcon waits for the scaling
