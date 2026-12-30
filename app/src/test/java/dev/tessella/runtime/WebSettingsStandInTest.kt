// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLClassLoader

/**
 * Contract tests for the container's `android.webkit.WebSettings` and `WebView`
 * stand-ins compiled into `guestplatform.dex`.
 */
class WebSettingsStandInTest {

    private fun resolveBuildPath(relative: String): File {
        val candidates = listOf(File("build/$relative"), File("app/build/$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not find build/$relative from ${File("").absolutePath}")
    }

    @Test
    fun `guestplatform dex exports static getDefaultUserAgent and AdMob WebSettings methods`() {
        val dex = DexFileFactory.loadDexFile(
            resolveBuildPath("platform/guestplatform.dex"),
            Opcodes.forApi(31),
        )
        val classesByType = dex.classes.associateBy { it.type }

        val webSettings = classesByType["Landroid/webkit/WebSettings;"]
        assertNotNull("WebSettings missing from guestplatform.dex", webSettings)
        val methods = webSettings!!.methods.associateBy {
            buildString {
                append(it.name)
                append('(')
                it.parameterTypes.forEach(::append)
                append(')')
                append(it.returnType)
            }
        }

        val getUa = methods["getDefaultUserAgent(Landroid/content/Context;)Ljava/lang/String;"]
        assertNotNull("Missing static getDefaultUserAgent(Context)", getUa)
        assertTrue(AccessFlags.PUBLIC.isSet(getUa!!.accessFlags))
        assertTrue(AccessFlags.STATIC.isSet(getUa.accessFlags))

        val requiredWebSettingsMethods = listOf(
            "setAllowContentAccess(Z)V",
            "setAllowFileAccess(Z)V",
            "setAllowFileAccessFromFileURLs(Z)V",
            "setAllowUniversalAccessFromFileURLs(Z)V",
            "setBlockNetworkImage(Z)V",
            "setBlockNetworkLoads(Z)V",
            "setDatabasePath(Ljava/lang/String;)V",
            "setDefaultFontSize(I)V",
            "setDefaultZoom(Landroid/webkit/WebSettings\$ZoomDensity;)V",
            "setEnableSmoothTransition(Z)V",
            "setGeolocationDatabasePath(Ljava/lang/String;)V",
            "setGeolocationEnabled(Z)V",
            "setLayoutAlgorithm(Landroid/webkit/WebSettings\$LayoutAlgorithm;)V",
            "setMediaPlaybackRequiresUserGesture(Z)V",
            "setMixedContentMode(I)V",
            "setNeedInitialFocus(Z)V",
            "setOffscreenPreRaster(Z)V",
            "setPluginState(Landroid/webkit/WebSettings\$PluginState;)V",
            "setRenderPriority(Landroid/webkit/WebSettings\$RenderPriority;)V",
            "setSaveFormData(Z)V",
            "setTextZoom(I)V",
        )
        for (sig in requiredWebSettingsMethods) {
            assertTrue("Missing WebSettings.$sig", methods.containsKey(sig))
        }

        for (enumType in listOf(
            "Landroid/webkit/WebSettings\$LayoutAlgorithm;",
            "Landroid/webkit/WebSettings\$PluginState;",
            "Landroid/webkit/WebSettings\$RenderPriority;",
            "Landroid/webkit/WebSettings\$ZoomDensity;",
        )) {
            assertTrue("Missing nested enum $enumType", classesByType.containsKey(enumType))
        }

        val webView = classesByType["Landroid/webkit/WebView;"]
        assertNotNull("WebView missing from guestplatform.dex", webView)
        val wvMethods = webView!!.methods.associateBy {
            buildString {
                append(it.name)
                append('(')
                it.parameterTypes.forEach(::append)
                append(')')
                append(it.returnType)
            }
        }
        assertTrue(
            "Missing static WebView.setDataDirectorySuffix",
            wvMethods.containsKey("setDataDirectorySuffix(Ljava/lang/String;)V"),
        )
        assertTrue(
            "Missing static WebView.setWebContentsDebuggingEnabled",
            wvMethods.containsKey("setWebContentsDebuggingEnabled(Z)V"),
        )
        assertTrue(
            "Missing WebView.evaluateJavascript",
            wvMethods.containsKey("evaluateJavascript(Ljava/lang/String;Landroid/webkit/ValueCallback;)V"),
        )
        assertTrue(
            "Missing WebView.setDownloadListener",
            wvMethods.containsKey("setDownloadListener(Landroid/webkit/DownloadListener;)V"),
        )
        val wvcDex = dex.classes.first { it.type == "Landroid/webkit/WebViewClient;" }
        val wvcMethods = wvcDex.methods.associateBy {
            "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}"
        }
        assertTrue(
            "Missing WebViewClient.onReceivedError",
            wvcMethods.containsKey("onReceivedError(Landroid/webkit/WebView;ILjava/lang/String;Ljava/lang/String;)V"),
        )
        assertTrue(
            "Missing WebViewClient.shouldOverrideUrlLoading",
            wvcMethods.containsKey("shouldOverrideUrlLoading(Landroid/webkit/WebView;Ljava/lang/String;)Z"),
        )
    }

    @Test
    fun `stand-in WebSettings getDefaultUserAgent returns non-empty UA for null Context`() {
        val classesDir = resolveBuildPath("platform-classes")
        val loader = object : URLClassLoader(arrayOf(classesDir.toURI().toURL()), javaClass.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (name.startsWith("android.webkit.WebSettings")) {
                    findLoadedClass(name)?.let { return it }
                    val cls = findClass(name)
                    if (resolve) resolveClass(cls)
                    return cls
                }
                return super.loadClass(name, resolve)
            }
        }
        val cls = loader.loadClass("android.webkit.WebSettings")
        val contextCls = Class.forName("android.content.Context")
        val ua = cls.getMethod("getDefaultUserAgent", contextCls).invoke(null, null) as String
        assertFalse(ua.isBlank())
        assertTrue("Expected Mozilla UA string, got $ua", ua.contains("Mozilla/5.0"))
    }
}
