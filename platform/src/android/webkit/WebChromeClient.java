// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package android.webkit;

/**
 * The container's android.webkit.WebChromeClient.
 *
 * The archives' ad SDKs subclass it -- Neon Shadow's AppLovin ad view overrides
 * the confirm callback -- and an override links against the superclass's own
 * descriptors. Without this stand-in the guest's loader resolves the superclass
 * from the boot classpath, whose callback signatures carry the framework's
 * WebView, while the subclass's override carries the container's stand-in
 * WebView: two classes for one name and the verifier rejects the subclass with
 * a LinkageError before a single ad is shown.
 *
 * The stand-in answers nothing: offline there is no page to prompt from, so
 * the callbacks simply report "no". JsResult, JsPromptResult and the Message
 * of the window callback stay the platform's own -- they are not stand-ins
 * here, and the guest's dex resolves them from the boot classpath on both
 * sides of an override, which is what keeps the descriptors in agreement.
 *
 * The signatures mirror the platform's exactly -- the archive's dex resolves
 * its calls against these descriptors, so a shape that differs from the
 * platform's is a method the archive never finds.
 */
public class WebChromeClient {

    // The fullscreen callback the platform nests here. The stand-in declares
    // it so the guest's implements clause and its invokes resolve to the same
    // interface as the callbacks above.
    public interface CustomViewCallback {
        void onCustomViewHidden();
    }

    public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
        return false;
    }

    public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
        return false;
    }

    public boolean onJsPrompt(WebView view, String url, String message,
                              String defaultValue, JsPromptResult result) {
        return false;
    }

    public void onProgressChanged(WebView view, int progress) {
    }

    public void onReceivedTitle(WebView view, String title) {
    }

    public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture,
                                  android.os.Message resultMsg) {
        return false;
    }

    public void onCloseWindow(WebView window) {
    }

    // The ad SDKs override and invoke the fullscreen pair; a stand-in that
    // lacks either is a method the archive never finds mid-initialization.
    public void onHideCustomView() {
    }

    public void onShowCustomView(android.view.View view, CustomViewCallback callback) {
    }
}