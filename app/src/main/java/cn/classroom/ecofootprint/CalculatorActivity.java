package cn.classroom.ecofootprint;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.util.Log;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import cn.classroom.ecofootprint.kiosk.KioskPrefs;
import cn.classroom.ecofootprint.util.CalculatorRepository;
import cn.classroom.ecofootprint.util.LocalContentServer;
import cn.classroom.ecofootprint.util.SystemBars;

public final class CalculatorActivity extends Activity {
    private WebView webView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        applySystemBars();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#082D24"));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.parseColor("#082D24"));
        topBar.setPadding(dp(18), 0, dp(18), 0);

        TextView backHome = new TextView(this);
        backHome.setText("← 返回首页");
        backHome.setTextColor(Color.WHITE);
        backHome.setTextSize(16);
        backHome.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        backHome.setGravity(Gravity.CENTER_VERTICAL);
        backHome.setPadding(dp(8), dp(10), dp(14), dp(10));
        backHome.setClickable(true);
        backHome.setFocusable(true);
        backHome.setContentDescription("返回课堂首页");
        backHome.setOnClickListener(v -> finish());
        topBar.addView(backHome, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View spacer = new View(this);
        topBar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView caption = new TextView(this);
        String commit = CalculatorRepository.shortCommit(CalculatorRepository.getInstalledCommit(this));
        caption.setText("生态足迹计算器 · 内置版本 " + commit);
        caption.setTextColor(Color.parseColor("#BFE3D0"));
        caption.setTextSize(13);
        caption.setGravity(Gravity.CENTER_VERTICAL);
        topBar.addView(caption, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(topBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#F2FBF4"));
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);

        LocalContentServer contentServer = new LocalContentServer(this, CalculatorRepository.getActiveRoot(this));
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return contentServer.forbidden();
                return contentServer.intercept(request.getUrl().toString(), request.getMethod());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri != null && "https".equalsIgnoreCase(uri.getScheme()) && LocalContentServer.HOST.equalsIgnoreCase(uri.getHost())) {
                    return false;
                }
                Toast.makeText(CalculatorActivity.this, "课堂模式下已阻止外部链接", Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage consoleMessage) {
                Log.e("CalculatorWeb", consoleMessage.messageLevel() + " " + consoleMessage.message()
                        + " @" + consoleMessage.sourceId() + ":" + consoleMessage.lineNumber());
                return true;
            }
        });
        root.addView(webView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        if (savedInstanceState == null || webView.restoreState(savedInstanceState) == null) {
            webView.loadUrl(LocalContentServer.START_URL);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (webView != null) webView.saveState(outState);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        applySystemBars();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onPause() {
        if (webView != null) webView.onPause();
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applySystemBars();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            ViewGroup parent = (ViewGroup) webView.getParent();
            if (parent != null) parent.removeView(webView);
            webView.loadUrl("about:blank");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private void applySystemBars() {
        if (KioskPrefs.shouldGuard(this)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            SystemBars.hide(this);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            SystemBars.show(this);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
