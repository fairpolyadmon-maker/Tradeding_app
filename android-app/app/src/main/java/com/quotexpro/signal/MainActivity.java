package com.quotexpro.signal;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Message;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * Main Activity hosting:
 *  1) Native Quotex WebView (full session/cookie persistence, popups, OAuth, WebGL chart)
 *  2) Transparent OverlayWebView running the complete Quotex Pro Signal & 2x MTG Auto-Trader UI
 */
public class MainActivity extends Activity {

    private static final String DEFAULT_URL = "https://market-qx.info/en/demo-trade";
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static final String MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";

    private static final String PREFS_NAME = "quotex_pro_mobile_prefs";
    private static final String PREF_DESKTOP_MODE = "desktop_mode";
    private static final int REQ_FILE_CHOOSER = 1001;
    private static final int REQ_POST_NOTIF = 1002;

    private FrameLayout rootLayout;
    private WebView quotexWebView;
    private OverlayWebView uiWebView;

    private boolean isDesktopMode = false;
    private boolean isAutoTraderRunning = false;
    private PowerManager.WakeLock wakeLock;
    private long lastBackPressMs = 0L;
    private ValueCallback<Uri[]> filePathCallback;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().setStatusBarColor(Color.parseColor("#0f1626"));
            getWindow().setNavigationBarColor(Color.parseColor("#070a12"));
        }

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        isDesktopMode = prefs.getBoolean(PREF_DESKTOP_MODE, false);

        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.parseColor("#070a12"));
        setContentView(rootLayout);

        setupQuotexWebView();
        setupUiWebView();

        // Request notification permission on Android 13+ so Foreground Service notification displays cleanly
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST_NOTIF);
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupQuotexWebView() {
        quotexWebView = new WebView(this);
        quotexWebView.setBackgroundColor(Color.parseColor("#070a12"));

        FrameLayout.LayoutParams qxParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        );
        // Initial top margin for header; dynamically updated by JS via setHeaderHeight()
        qxParams.topMargin = dpToPx(86);
        rootLayout.addView(quotexWebView, qxParams);

        WebSettings s = quotexWebView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowContentAccess(true);
        s.setAllowFileAccess(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }
        applyQuotexViewportMode(isDesktopMode);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cm.setAcceptThirdPartyCookies(quotexWebView, true);
        }

        // Host receiver for async JS evaluation results from Quotex DOM
        quotexWebView.addJavascriptInterface(new QuotexEvalHost(), "QxEvalHost");

        quotexWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri == null) return false;
                String scheme = uri.getScheme();
                if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception ignored) {
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                notifyUiNavigation(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                CookieManager.getInstance().flush();
                notifyUiNavigation(url);
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                super.doUpdateVisitedHistory(view, url, isReload);
                notifyUiNavigation(url);
            }
        });

        quotexWebView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                // Handle OAuth / Google login / payment popups in a clean native popup dialog
                final Dialog popupDialog = new Dialog(MainActivity.this, android.R.style.Theme_DeviceDefault_NoActionBar);
                final WebView popupWebView = new WebView(MainActivity.this);
                WebSettings ps = popupWebView.getSettings();
                ps.setJavaScriptEnabled(true);
                ps.setDomStorageEnabled(true);
                ps.setJavaScriptCanOpenWindowsAutomatically(true);
                ps.setUserAgentString(isDesktopMode ? DESKTOP_UA : MOBILE_UA);
                CookieManager.getInstance().setAcceptCookie(true);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    CookieManager.getInstance().setAcceptThirdPartyCookies(popupWebView, true);
                }

                popupWebView.setWebViewClient(new WebViewClient());
                popupWebView.setWebChromeClient(new WebChromeClient() {
                    @Override
                    public void onCloseWindow(WebView window) {
                        try {
                            popupDialog.dismiss();
                        } catch (Exception ignored) {
                        }
                    }
                });

                popupDialog.setContentView(popupWebView, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                ));
                popupDialog.setOnDismissListener(d -> {
                    CookieManager.getInstance().flush();
                    popupWebView.destroy();
                });
                popupDialog.show();

                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popupWebView);
                resultMsg.sendToTarget();
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                try {
                    Intent intent = params.createIntent();
                    startActivityForResult(intent, REQ_FILE_CHOOSER);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
            }
        });

        quotexWebView.loadUrl(DEFAULT_URL);
    }

    private void applyQuotexViewportMode(boolean desktop) {
        WebSettings s = quotexWebView.getSettings();
        if (desktop) {
            s.setUserAgentString(DESKTOP_UA);
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
        } else {
            s.setUserAgentString(MOBILE_UA);
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(false);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupUiWebView() {
        uiWebView = new OverlayWebView(this);
        FrameLayout.LayoutParams uiParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        );
        rootLayout.addView(uiWebView, uiParams);

        WebSettings s = uiWebView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowFileAccessFromFileURLs(true);
        s.setAllowUniversalAccessFromFileURLs(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);

        uiWebView.addJavascriptInterface(new AndroidUiBridge(), "AndroidBridge");
        uiWebView.setWebChromeClient(new WebChromeClient());
        uiWebView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                // Sync current Desktop/Mobile mode state into UI
                evalInUi("window.__onAndroidReady && window.__onAndroidReady(" + isDesktopMode + ");");
            }
        });

        uiWebView.loadUrl("file:///android_asset/app/index.html");
    }

    private void notifyUiNavigation(final String url) {
        if (url == null) return;
        final boolean canBack = quotexWebView != null && quotexWebView.canGoBack();
        final boolean canFwd = quotexWebView != null && quotexWebView.canGoForward();
        evalInUi("window.__onQuotexNavigate && window.__onQuotexNavigate("
                + JSONObject.quote(url) + "," + canBack + "," + canFwd + ");");
    }

    private void evalInUi(final String js) {
        runOnUiThread(() -> {
            if (uiWebView != null) {
                try {
                    uiWebView.evaluateJavascript(js, null);
                } catch (Exception ignored) {
                }
            }
        });
    }

    private int dpToPx(float dp) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(dp * density);
    }

    private void acquireWakeLock() {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "QuotexProSignal::AutoTraderWakeLock");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null && !wakeLock.isHeld()) {
                wakeLock.acquire(12 * 60 * 60 * 1000L); // up to 12h safety cap
            }
        } catch (Exception ignored) {
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {
        }
    }

    private class QuotexEvalHost {
        @JavascriptInterface
        public void onEvalDone(final String callId, final String resultJson, final String errorMsg) {
            String js = "window.__onQuotexEvalResult && window.__onQuotexEvalResult("
                    + JSONObject.quote(callId == null ? "" : callId) + ","
                    + JSONObject.quote(resultJson == null ? "null" : resultJson) + ","
                    + JSONObject.quote(errorMsg == null ? "" : errorMsg) + ");";
            evalInUi(js);
        }
    }

    private class AndroidUiBridge {
        @JavascriptInterface
        public void execInQuotex(final String callId, final String jsCode) {
            runOnUiThread(() -> {
                if (quotexWebView == null) {
                    evalInUi("window.__onQuotexEvalResult && window.__onQuotexEvalResult("
                            + JSONObject.quote(callId) + ",\"null\",\"WebView not ready\");");
                    return;
                }
                String qId = JSONObject.quote(callId == null ? "" : callId);
                String wrapped = "(function(){"
                        + "try{"
                        + "var __res = (\n" + jsCode + "\n);"
                        + "Promise.resolve(__res).then(function(v){"
                        + "try{QxEvalHost.onEvalDone(" + qId + ",JSON.stringify(v===undefined?null:v),\"\");}"
                        + "catch(e){QxEvalHost.onEvalDone(" + qId + ",\"null\",String(e));}"
                        + "},function(err){"
                        + "QxEvalHost.onEvalDone(" + qId + ",\"null\",String(err&&err.message?err.message:err));"
                        + "});"
                        + "}catch(e){"
                        + "QxEvalHost.onEvalDone(" + qId + ",\"null\",String(e&&e.message?e.message:e));"
                        + "}"
                        + "})();";
                try {
                    quotexWebView.evaluateJavascript(wrapped, null);
                } catch (Exception e) {
                    evalInUi("window.__onQuotexEvalResult && window.__onQuotexEvalResult("
                            + qId + ",\"null\"," + JSONObject.quote(String.valueOf(e.getMessage())) + ");");
                }
            });
        }

        @JavascriptInterface
        public void loadUrl(final String url) {
            runOnUiThread(() -> {
                if (quotexWebView != null && url != null && !url.trim().isEmpty()) {
                    quotexWebView.loadUrl(url.trim());
                }
            });
        }

        @JavascriptInterface
        public void goBack() {
            runOnUiThread(() -> {
                if (quotexWebView != null && quotexWebView.canGoBack()) {
                    quotexWebView.goBack();
                }
            });
        }

        @JavascriptInterface
        public void goForward() {
            runOnUiThread(() -> {
                if (quotexWebView != null && quotexWebView.canGoForward()) {
                    quotexWebView.goForward();
                }
            });
        }

        @JavascriptInterface
        public void reload() {
            runOnUiThread(() -> {
                if (quotexWebView != null) {
                    quotexWebView.reload();
                }
            });
        }

        @JavascriptInterface
        public void setDesktopMode(final boolean desktop) {
            runOnUiThread(() -> {
                isDesktopMode = desktop;
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                        .edit()
                        .putBoolean(PREF_DESKTOP_MODE, desktop)
                        .apply();
                if (quotexWebView != null) {
                    applyQuotexViewportMode(desktop);
                    quotexWebView.reload();
                }
                Toast.makeText(
                        MainActivity.this,
                        desktop ? "PC (Desktop) ভিউ চালু হয়েছে" : "Mobile ভিউ চালু হয়েছে",
                        Toast.LENGTH_SHORT
                ).show();
            });
        }

        @JavascriptInterface
        public boolean isDesktopMode() {
            return isDesktopMode;
        }

        @JavascriptInterface
        public void updateInteractiveRects(final String rectsJson) {
            if (uiWebView != null) {
                uiWebView.updateInteractiveRects(rectsJson);
            }
        }

        @JavascriptInterface
        public void setHeaderHeight(final float cssPx) {
            runOnUiThread(() -> {
                if (quotexWebView == null) return;
                int targetTop = dpToPx(Math.max(0f, cssPx));
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) quotexWebView.getLayoutParams();
                if (lp != null && lp.topMargin != targetTop) {
                    lp.topMargin = targetTop;
                    quotexWebView.setLayoutParams(lp);
                }
            });
        }

        @JavascriptInterface
        public void setAutoTraderRunning(final boolean running, final String statusText) {
            runOnUiThread(() -> {
                isAutoTraderRunning = running;
                if (running) {
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    acquireWakeLock();
                    try {
                        Intent svc = new Intent(MainActivity.this, AutoTraderForegroundService.class);
                        svc.putExtra(AutoTraderForegroundService.EXTRA_STATUS, statusText);
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            startForegroundService(svc);
                        } else {
                            startService(svc);
                        }
                    } catch (Exception ignored) {
                    }
                } else {
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    releaseWakeLock();
                    try {
                        stopService(new Intent(MainActivity.this, AutoTraderForegroundService.class));
                    } catch (Exception ignored) {
                    }
                }
            });
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE_CHOOSER && filePathCallback != null) {
            Uri[] results = null;
            if (resultCode == RESULT_OK && data != null) {
                String dataStr = data.getDataString();
                if (dataStr != null) {
                    results = new Uri[]{Uri.parse(dataStr)};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (quotexWebView != null && quotexWebView.canGoBack()) {
            quotexWebView.goBack();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackPressMs < 2000L) {
            super.onBackPressed();
        } else {
            lastBackPressMs = now;
            String msg = isAutoTraderRunning
                    ? "Auto-Trader চালু আছে! বের হতে আবার Back চাপুন"
                    : "অ্যাপ বন্ধ করতে আবার Back চাপুন";
            Toast t = Toast.makeText(this, msg, Toast.LENGTH_SHORT);
            t.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, dpToPx(64));
            t.show();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        releaseWakeLock();
        try {
            stopService(new Intent(this, AutoTraderForegroundService.class));
        } catch (Exception ignored) {
        }
        if (quotexWebView != null) {
            quotexWebView.destroy();
        }
        if (uiWebView != null) {
            uiWebView.destroy();
        }
        super.onDestroy();
    }
}
