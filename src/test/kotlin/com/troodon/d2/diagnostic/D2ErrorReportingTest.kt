package com.troodon.d2.diagnostic

import com.intellij.openapi.diagnostic.ErrorReportSubmitter
import com.intellij.openapi.extensions.ExtensionPointName
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class D2ErrorReportingTest : BasePlatformTestCase() {

    fun testMarketplaceErrorHandlerIsRegistered() {
        val handlers = ExtensionPointName<ErrorReportSubmitter>("com.intellij.errorHandler").extensionList
            .filter { it.pluginDescriptor?.pluginId?.idString == "com.troodon.d2" }
            .map { it.javaClass.name }

        assertEquals(listOf("com.intellij.diagnostic.JetBrainsMarketplaceErrorReportSubmitter"), handlers)
    }
}
