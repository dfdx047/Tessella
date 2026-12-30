// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package android.webkit;

import android.graphics.Bitmap;

/**
 * The container's android.webkit.WebViewClient.
 *
 * The archives subclass it to answer the pages they load; offline there is no
 * page, and the stand-in WebView drives the two notices the archives act on --
 * the page started and the page finished -- from the handler that accepted the
 * load, the way a device whose servers are gone sees them: quickly, and with
 * nothing in between. The base stays empty; the archive's own overrides run on
 * top of them and keep their own bookkeeping.
 *
 * The signatures mirror the platform's exactly -- the archive's dex resolves
 * its calls against these descriptors, so a shape that differs from the
 * platform's is a method the archive never finds.
 */
public class WebViewClient {
    public WebViewClient() {
    }

    public void onPageStarted(WebView view, String url, Bitmap favicon) {
    }

    public void onPageFinished(WebView view, String url) {
    }

    public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
    }

    public boolean shouldOverrideUrlLoading(WebView view, String url) {
        return false;
    }

    public void onReceivedSslError(WebView view, SslErrorHandler handler,
                                   android.net.http.SslError error) {
    }
}