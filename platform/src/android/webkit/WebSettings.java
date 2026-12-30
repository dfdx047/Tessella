// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package android.webkit;

import android.content.Context;

/**
 * The container's android.webkit.WebSettings.
 *
 * The half of the settings the console-era archives touch: the user agent the
 * installer stores on its device values and the switches the shop screens
 * flip before loading a page that no longer exists. Every setter drops what
 * it is given and the user agent answers a plausible handheld string, the one
 * a device of this shape would carry.
 *
 * The signatures mirror the platform's exactly -- the archive's dex resolves
 * its calls against these descriptors, so a shape that differs from the
 * platform's is a method the archive never finds.
 */
public class WebSettings {
    public static final int LOAD_DEFAULT = -1;
    @Deprecated
    public static final int LOAD_NORMAL = 0;
    public static final int LOAD_CACHE_ELSE_NETWORK = 1;
    public static final int LOAD_NO_CACHE = 2;
    public static final int LOAD_CACHE_ONLY = 3;

    public static final int MIXED_CONTENT_ALWAYS_ALLOW = 0;
    public static final int MIXED_CONTENT_NEVER_ALLOW = 1;
    public static final int MIXED_CONTENT_COMPATIBILITY_MODE = 2;

    public enum LayoutAlgorithm {
        NORMAL,
        @Deprecated
        SINGLE_COLUMN,
        @Deprecated
        NARROW_COLUMNS,
        TEXT_AUTOSIZING
    }

    @Deprecated
    public enum PluginState {
        ON,
        ON_DEMAND,
        OFF
    }

    @Deprecated
    public enum RenderPriority {
        NORMAL,
        HIGH,
        LOW
    }

    @Deprecated
    public enum ZoomDensity {
        FAR(150),
        MEDIUM(100),
        CLOSE(75);

        final int value;

        ZoomDensity(int size) {
            this.value = size;
        }
    }

    private static final String DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; SM-F946U) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Version/4.0 Chrome/120.0.0.0 Mobile Safari/537.36";

    /**
     * Returns the container's default user-agent string without invoking Chromium
     * initialization so ad and store SDKs can query it safely from any thread.
     */
    public static String getDefaultUserAgent(Context context) {
        return DEFAULT_USER_AGENT;
    }

    private String userAgent = DEFAULT_USER_AGENT;
    private boolean javaScriptEnabled;
    private boolean javaScriptCanOpenWindowsAutomatically;
    private boolean domStorageEnabled;
    private boolean databaseEnabled;
    private boolean allowContentAccess = true;
    private boolean allowFileAccess = true;
    private boolean allowFileAccessFromFileURLs;
    private boolean allowUniversalAccessFromFileURLs;
    private boolean blockNetworkImage;
    private boolean blockNetworkLoads;
    private boolean mediaPlaybackRequiresUserGesture = true;
    private boolean saveFormData = true;
    private int mixedContentMode = MIXED_CONTENT_NEVER_ALLOW;
    private int defaultFontSize = 16;
    private int textZoom = 100;
    private LayoutAlgorithm layoutAlgorithm = LayoutAlgorithm.NARROW_COLUMNS;
    private PluginState pluginState = PluginState.OFF;
    private boolean loadsImagesAutomatically = true;
    private String defaultTextEncodingName = "UTF-8";
    private int cacheMode = LOAD_DEFAULT;
    private boolean supportMultipleWindows;
    private boolean loadWithOverviewMode;
    private boolean useWideViewPort;
    private boolean builtInZoomControls;

    public void setUserAgentString(String ua) {
        if (ua != null && !ua.isEmpty()) {
            userAgent = ua;
        }
    }

    public String getUserAgentString() {
        return userAgent;
    }

    public void setJavaScriptEnabled(boolean flag) {
        javaScriptEnabled = flag;
    }

    public boolean getJavaScriptEnabled() {
        return javaScriptEnabled;
    }

    public void setSupportZoom(boolean flag) {
    }

    public void setLoadsImagesAutomatically(boolean flag) {
        loadsImagesAutomatically = flag;
    }

    public void setLightTouchEnabled(boolean flag) {
    }

    public void setAppCacheEnabled(boolean flag) {
    }

    @Deprecated
    public void setAppCachePath(String appCachePath) {
    }

    @Deprecated
    public void setAppCacheMaxSize(long appCacheMaxSize) {
    }

    public void setSavePassword(boolean flag) {
    }

    public void setDefaultTextEncodingName(String encoding) {
        if (encoding != null) {
            defaultTextEncodingName = encoding;
        }
    }

    // The switches an ad SDK's ad view turns on before loading its page. The
    // names follow the platform exactly -- including the getter of the first
    // pair, which the platform spells without the "get" prefix -- because the
    // archive's dex resolves its calls against these descriptors and a shape
    // that differs is a method the archive never finds.
    public void setSupportMultipleWindows(boolean flag) {
        supportMultipleWindows = flag;
    }

    public boolean supportMultipleWindows() {
        return supportMultipleWindows;
    }

    public void setLoadWithOverviewMode(boolean flag) {
        loadWithOverviewMode = flag;
    }

    public boolean getLoadWithOverviewMode() {
        return loadWithOverviewMode;
    }

    public void setUseWideViewPort(boolean flag) {
        useWideViewPort = flag;
    }

    public boolean getUseWideViewPort() {
        return useWideViewPort;
    }

    public void setBuiltInZoomControls(boolean flag) {
        builtInZoomControls = flag;
    }

    public void setDisplayZoomControls(boolean flag) {
    }

    public boolean getBuiltInZoomControls() {
        return builtInZoomControls;
    }

    public String getDefaultTextEncodingName() {
        return defaultTextEncodingName;
    }

    public void setCacheMode(int mode) {
        cacheMode = mode;
    }

    public int getCacheMode() {
        return cacheMode;
    }

    public void setDomStorageEnabled(boolean flag) {
        domStorageEnabled = flag;
    }

    public boolean getDomStorageEnabled() {
        return domStorageEnabled;
    }

    public void setDatabaseEnabled(boolean flag) {
        databaseEnabled = flag;
    }

    public boolean getDatabaseEnabled() {
        return databaseEnabled;
    }

    public void setDatabasePath(String databasePath) {
    }

    public void setAllowContentAccess(boolean allow) {
        allowContentAccess = allow;
    }

    public boolean getAllowContentAccess() {
        return allowContentAccess;
    }

    public void setAllowFileAccess(boolean allow) {
        allowFileAccess = allow;
    }

    public boolean getAllowFileAccess() {
        return allowFileAccess;
    }

    public void setAllowFileAccessFromFileURLs(boolean flag) {
        allowFileAccessFromFileURLs = flag;
    }

    public boolean getAllowFileAccessFromFileURLs() {
        return allowFileAccessFromFileURLs;
    }

    public void setAllowUniversalAccessFromFileURLs(boolean flag) {
        allowUniversalAccessFromFileURLs = flag;
    }

    public boolean getAllowUniversalAccessFromFileURLs() {
        return allowUniversalAccessFromFileURLs;
    }

    public void setBlockNetworkImage(boolean flag) {
        blockNetworkImage = flag;
    }

    public boolean getBlockNetworkImage() {
        return blockNetworkImage;
    }

    public void setBlockNetworkLoads(boolean flag) {
        blockNetworkLoads = flag;
    }

    public boolean getBlockNetworkLoads() {
        return blockNetworkLoads;
    }

    public void setDefaultFontSize(int size) {
        defaultFontSize = size;
    }

    public int getDefaultFontSize() {
        return defaultFontSize;
    }

    @Deprecated
    public void setDefaultZoom(ZoomDensity zoom) {
    }

    @Deprecated
    public void setEnableSmoothTransition(boolean enable) {
    }

    public void setGeolocationDatabasePath(String databasePath) {
    }

    public void setGeolocationEnabled(boolean flag) {
    }

    public void setLayoutAlgorithm(LayoutAlgorithm algorithm) {
        if (algorithm != null) {
            layoutAlgorithm = algorithm;
        }
    }

    public LayoutAlgorithm getLayoutAlgorithm() {
        return layoutAlgorithm;
    }

    public void setMediaPlaybackRequiresUserGesture(boolean require) {
        mediaPlaybackRequiresUserGesture = require;
    }

    public boolean getMediaPlaybackRequiresUserGesture() {
        return mediaPlaybackRequiresUserGesture;
    }

    public void setMixedContentMode(int mode) {
        mixedContentMode = mode;
    }

    public int getMixedContentMode() {
        return mixedContentMode;
    }

    public void setNeedInitialFocus(boolean flag) {
    }

    public void setOffscreenPreRaster(boolean enabled) {
    }

    @Deprecated
    public void setPluginState(PluginState state) {
        if (state != null) {
            pluginState = state;
        }
    }

    @Deprecated
    public PluginState getPluginState() {
        return pluginState;
    }

    @Deprecated
    public void setRenderPriority(RenderPriority priority) {
    }

    @Deprecated
    public void setSaveFormData(boolean save) {
        saveFormData = save;
    }

    @Deprecated
    public boolean getSaveFormData() {
        return saveFormData;
    }

    public void setTextZoom(int textZoom) {
        this.textZoom = textZoom;
    }

    public int getTextZoom() {
        return textZoom;
    }

    public void setJavaScriptCanOpenWindowsAutomatically(boolean flag) {
        javaScriptCanOpenWindowsAutomatically = flag;
    }

    public boolean getJavaScriptCanOpenWindowsAutomatically() {
        return javaScriptCanOpenWindowsAutomatically;
    }
}