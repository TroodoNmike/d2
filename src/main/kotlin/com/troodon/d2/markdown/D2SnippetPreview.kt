package com.troodon.d2.markdown

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.psi.PsiDocumentManager
import org.intellij.plugins.markdown.injection.MarkdownCodeFenceUtils
import org.intellij.plugins.markdown.lang.MarkdownTokenTypes
import org.intellij.plugins.markdown.lang.psi.impl.MarkdownCodeFence
import java.io.File

/**
 * Opens the D2 source of a Markdown ```d2 fence in the regular D2 split preview.
 *
 * The snippet is written to a deterministic temp `.d2` file (named after the
 * source Markdown file + the fence's line) so that re-opening the same fence
 * reuses (and refocuses) the same editor tab instead of piling up new ones.
 * Because the file's type is D2, [com.troodon.d2.preview.D2SplitEditorProvider]
 * picks it up automatically and provides the full live preview.
 */
object D2SnippetPreview {

    private val LOG = Logger.getInstance(D2SnippetPreview::class.java)
    private const val TEMP_SUBDIR = "d2-markdown-preview"

    fun open(fence: MarkdownCodeFence) {
        val project = fence.project
        val source = extractSource(fence)
        if (source.isBlank()) {
            LOG.debug("D2: empty fence, nothing to preview")
            return
        }

        val fileName = buildFileName(fence)
        val app = ApplicationManager.getApplication()
        app.runWriteAction {
            try {
                val dirPath = FileUtil.toSystemIndependentName(
                    File(FileUtil.getTempDirectory(), TEMP_SUBDIR).path
                )
                val dir = VfsUtil.createDirectoryIfMissing(dirPath)
                if (dir == null) {
                    LOG.warn("D2: could not create temp dir $dirPath")
                    return@runWriteAction
                }
                val vFile = dir.findChild(fileName) ?: dir.createChildData(this, fileName)
                VfsUtil.saveText(vFile, source)
                FileEditorManager.getInstance(project).openFile(vFile, true)
            } catch (e: Exception) {
                LOG.warn("D2: failed to open snippet preview", e)
            }
        }
    }

    /**
     * Reconstructs the D2 text inside the fence. Prefers the Markdown plugin's
     * own content helper; falls back to concatenating the fence's content/EOL
     * tokens if the helper returns nothing.
     */
    private fun extractSource(fence: MarkdownCodeFence): String {
        val content = MarkdownCodeFenceUtils.getContent(fence, true)
        if (!content.isNullOrEmpty()) {
            return content.joinToString("") { it.text }.trim('\n')
        }
        // Fallback: walk leaf tokens.
        val sb = StringBuilder()
        var child = fence.firstChild
        while (child != null) {
            val type = child.node?.elementType
            if (type == MarkdownTokenTypes.CODE_FENCE_CONTENT || type == MarkdownTokenTypes.EOL) {
                sb.append(child.text)
            }
            child = child.nextSibling
        }
        return sb.toString().trim('\n')
    }

    private fun buildFileName(fence: MarkdownCodeFence): String {
        val psiFile = fence.containingFile
        val base = psiFile.name.substringBeforeLast('.').ifBlank { "snippet" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val doc = PsiDocumentManager.getInstance(fence.project).getDocument(psiFile)
        val line = doc?.getLineNumber(fence.textRange.startOffset)?.plus(1) ?: 0
        return "$base-d2-L$line.d2"
    }
}
