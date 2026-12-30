// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package android.webkit;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;

import java.util.Map;

/**
 * The container's android.webkit.WebView.
 *
 * The console-era archives build their shop, news and live screens out of a
 * WebView, and the installer reads the user agent off one before the game
 * starts. On a device of that era the framework's WebView could be created
 * from any thread of the process; the one this container runs answers the
 * question "which thread am I on" against the WebView toolkit's own bookkeeping,
 * and a WebView built off the UI thread takes the whole process down with an
 * IllegalStateException the archive's own catch never sees.
 *
 * Offline every URL those screens load is a dead server's, so a WebView that
 * exists, accepts its configuration and stays blank is the honest answer: the
 * archive keeps its object, reads its settings, and the screens simply show
 * nothing -- exactly what a device without the servers would show. The load
 * notifies the client on the main thread with {@code onPageStarted} followed
 * immediately by {@code onPageFinished} so progress screens open and close
 * instead of hanging.
 *
 * Limitations:
 * - Extends {@link View} directly rather than {@code AbsoluteLayout}/{@code ViewGroup}.
 * - XML {@code <WebView>} inflation via the framework {@code LayoutInflater}
 *   still resolves the boot {@code WebView} class.
 * - Classes in {@code android.webkit.*} outside the 5 container stand-ins
 *   ({@code WebView}, {@code WebSettings}, {@code WebViewClient},
 *   {@code WebChromeClient}, {@code SslErrorHandler}) resolve from the boot
 *   class loader.
 */
public class WebView extends View {
    private final WebSettings settings = new WebSettings();
    private String url = "";
    private WebViewClient client;
    private WebChromeClient chromeClient;

    public WebView(Context context) {
        super(context);
        Log.i("TessellaWebkit", "stand-in WebView created on " + Thread.currentThread().getName());
    }

    public WebView(Context context, AttributeSet attrs) {
        super(context, attrs);
        Log.i("TessellaWebkit", "stand-in WebView created on " + Thread.currentThread().getName());
    }

    public WebView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        Log.i("TessellaWebkit", "stand-in WebView created on " + Thread.currentThread().getName());
    }

    public WebView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        Log.i("TessellaWebkit", "stand-in WebView created on " + Thread.currentThread().getName());
    }

    public static void setDataDirectorySuffix(String suffix) {
    }

    public static void setWebContentsDebuggingEnabled(boolean enabled) {
    }

    public WebSettings getSettings() {
        return settings;
    }

    public void loadUrl(String url) {
        this.url = url == null ? "" : url;
        Log.i("TessellaWebkit", "stand-in WebView loadUrl: " + this.url);
        notifyPage(this.url);
    }

    public void loadUrl(String url, Map<String, String> additionalHttpHeaders) {
        loadUrl(url);
    }

    public void loadData(String data, String mimeType, String encoding) {
        Log.i("TessellaWebkit", "stand-in WebView loadData: " + mimeType);
        notifyPage("");
    }

    // The ad SDKs feed their banner from an inline document rather than a
    // server; offline the document is as dead as the server would be, so it
    // answers the same way a load does: the page notices go out and the
    // archive's own progress screens open and close.
    public void loadDataWithBaseURL(String baseUrl, String data, String mimeType,
                                    String encoding, String historyUrl) {
        Log.i("TessellaWebkit", "stand-in WebView loadDataWithBaseURL: " + mimeType);
        notifyPage("");
    }

    private static boolean isRemoteUrl(String candidate) {
        if (candidate == null) {
            return false;
        }
        String lower = candidate.trim().toLowerCase(java.util.Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    private void notifyPage(final String shown) {
        final WebViewClient target = client;
        if (target == null) {
            return;
        }
        final boolean remote = isRemoteUrl(shown);
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    target.onPageStarted(WebView.this, shown, null);
                } catch (Throwable t) {
                    Log.w("TessellaWebkit", "onPageStarted threw", t);
                }
                if (remote) {
                    try {
                        target.onReceivedError(WebView.this, -2 /* ERROR_HOST_LOOKUP */,
                                "offline", shown);
                    } catch (Throwable t) {
                        Log.w("TessellaWebkit", "onReceivedError threw", t);
                    }
                }
                try {
                    target.onPageFinished(WebView.this, shown);
                } catch (Throwable t) {
                    Log.w("TessellaWebkit", "onPageFinished threw", t);
                }
            }
        });
    }

    public String getUrl() {
        return url;
    }

    public String getTitle() {
        return "";
    }

    public int getProgress() {
        return 100;
    }

    public boolean canGoBack() {
        return false;
    }

    public boolean canGoForward() {
        return false;
    }

    public void goBack() {
    }

    public void goForward() {
    }

    public void reload() {
        notifyPage(url);
    }

    public void clearHistory() {
    }

    public void clearCache(boolean includeDiskFiles) {
    }

    public void clearView() {
    }

    public void setInitialScale(int scaleInPercent) {
    }

    public void stopLoading() {
    }

    public void addJavascriptInterface(Object object, String name) {
    }

    public void removeJavascriptInterface(String name) {
    }

    public void setScrollBarStyle(int style) {
    }

    public void setVerticalScrollBarEnabled(boolean enabled) {
    }

    public void setWebViewClient(WebViewClient client) {
        this.client = client;
    }

    public WebViewClient getWebViewClient() {
        return client;
    }

    public void setWebChromeClient(WebChromeClient client) {
        this.chromeClient = client;
    }

    public WebChromeClient getWebChromeClient() {
        return chromeClient;
    }

    public void onPause() {
    }

    public void onResume() {
    }

    public void pause() {
    }

    public void resume() {
    }

    public void pauseTimers() {
    }

    public void resumeTimers() {
    }

    public void evaluateJavascript(String script, ValueCallback<String> resultCallback) {
        if (resultCallback != null) {
            resultCallback.onReceiveValue("null");
        }
    }

    public void setNetworkAvailable(boolean networkUp) {
    }

    public void setDownloadListener(DownloadListener listener) {
    }

    public WebBackForwardList saveState(Bundle outState) {
        return null;
    }

    public WebBackForwardList restoreState(Bundle inState) {
        return null;
    }

    public void destroy() {
    }
}
