package com.troodon.d2.markdown

import com.intellij.codeInsight.daemon.GutterIconNavigationHandler
import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.daemon.LineMarkerProvider
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.psi.PsiElement
import com.troodon.d2.icons.D2Icons
import org.intellij.plugins.markdown.lang.MarkdownTokenTypes
import org.intellij.plugins.markdown.lang.psi.impl.MarkdownCodeFence

/**
 * Adds a gutter icon next to every ```d2 fenced code block in a Markdown file.
 *
 * Clicking the icon extracts the D2 source from the fence and opens it in the
 * regular D2 split preview (see [D2SnippetPreview]). This relies only on stable
 * Markdown PSI (`MarkdownCodeFence`) — it does not use the experimental Markdown
 * browser-preview-extension API, so it stays clear of plugin-verifier warnings.
 *
 * The marker is anchored on the leaf `CODE_FENCE_START` token, as required for
 * line-marker providers (they must return markers for leaf elements only).
 */
class D2FenceLineMarkerProvider : LineMarkerProvider {

    override fun getLineMarkerInfo(element: PsiElement): LineMarkerInfo<*>? {
        if (element.node?.elementType != MarkdownTokenTypes.CODE_FENCE_START) return null

        val fence = element.parent as? MarkdownCodeFence ?: return null
        if (!fence.fenceLanguage.equals("d2", ignoreCase = true)) return null

        val navHandler = GutterIconNavigationHandler<PsiElement> { _, _ ->
            D2SnippetPreview.open(fence)
        }

        return LineMarkerInfo(
            element,
            element.textRange,
            D2Icons.FILE,
            { "Open in D2 preview" },
            navHandler,
            GutterIconRenderer.Alignment.LEFT,
            { "Open D2 diagram preview" }
        )
    }
}
