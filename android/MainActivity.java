package com.yautin.worldtravel;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.os.Handler;
import android.os.Looper;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesUpdatedListener;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;
import com.google.common.collect.ImmutableList;

import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {

    private WebView webView;
    private static final String HOST = "localhost";
    private static final int REQ_LOCATION = 1001;
    private static final String[] SUB_IDS = {"vip_monthly", "vip_yearly"};
    private static final String LIFE_ID = "vip_lifetime";

    private BillingClient billingClient;
    private PurchasesUpdatedListener purchasesListener;
    private final Map<String, ProductDetails> detailsMap = new HashMap<>();
    private volatile boolean billingReady = false;
    private boolean billingStarting = false;

    // ---------- Google Play Billing (lazy, fully guarded) ----------

    private void setupBilling() {
        if (billingClient != null || billingStarting) return;
        billingStarting = true;
        try {
            purchasesListener = new PurchasesUpdatedListener() {
                @Override
                public void onPurchasesUpdated(BillingResult billingResult, List<Purchase> purchases) {
                    try {
                        if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK && purchases != null) {
                            for (Purchase p : purchases) handlePurchase(p);
                        } else if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.USER_CANCELED) {
                            jsToast("已取消付款");
                        } else {
                            jsToast("付款未成功，請再試（" + billingResult.getResponseCode() + "）");
                        }
                    } catch (Throwable ignored) {}
                }
            };
            billingClient = BillingClient.newBuilder(this)
                    .setListener(purchasesListener)
                    .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                    .build();
            billingClient.startConnection(new BillingClientStateListener() {
                @Override
                public void onBillingSetupFinished(BillingResult billingResult) {
                    try {
                        if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                            billingReady = true;
                            queryProducts();
                            queryActivePurchases();
                        }
                    } catch (Throwable ignored) {}
                }
                @Override
                public void onBillingServiceDisconnected() {
                    billingReady = false;
                }
            });
        } catch (Throwable t) {
            billingReady = false;
            billingClient = null;
        } finally {
            billingStarting = false;
        }
    }

    private void queryProducts() {
        try {
            if (billingClient == null || !billingReady) return;
            ImmutableList.Builder<QueryProductDetailsParams.Product> subs = ImmutableList.builder();
            for (String id : SUB_IDS) {
                subs.add(QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(id).setProductType(BillingClient.ProductType.SUBS).build());
            }
            billingClient.queryProductDetailsAsync(
                    QueryProductDetailsParams.newBuilder().setProductList(subs.build()).build(),
                    (billingResult, list) -> {
                        try {
                            if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK && list != null) {
                                for (ProductDetails pd : list) {
                                    detailsMap.put(pd.getProductId(), pd);
                                    try {
                                        pushPrice(pd.getProductId(), pd.getSubscriptionOfferDetails().get(0)
                                                .getPricingPhases().getPricingPhaseList().get(0).getFormattedPrice());
                                    } catch (Throwable ignored) {}
                                }
                            }
                        } catch (Throwable ignored) {}
                    });
            billingClient.queryProductDetailsAsync(
                    QueryProductDetailsParams.newBuilder().setProductList(ImmutableList.of(
                            QueryProductDetailsParams.Product.newBuilder()
                                    .setProductId(LIFE_ID).setProductType(BillingClient.ProductType.INAPP).build())).build(),
                    (billingResult, list) -> {
                        try {
                            if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK && list != null) {
                                for (ProductDetails pd : list) {
                                    detailsMap.put(pd.getProductId(), pd);
                                    try {
                                        pushPrice(pd.getProductId(), pd.getOneTimePurchaseOfferDetails().getFormattedPrice());
                                    } catch (Throwable ignored) {}
                                }
                            }
                        } catch (Throwable ignored) {}
                    });
        } catch (Throwable ignored) {}
    }

    private void pushPrice(String pid, String fp) {
        if (fp == null) return;
        final String safe = fp.replace("'", "");
        runOnUiThread(() -> {
            try {
                if (webView != null) webView.evaluateJavascript("onPlayPrice('" + pid + "','" + safe + "')", null);
            } catch (Throwable ignored) {}
        });
    }

    private void queryActivePurchases() {
        try {
            if (billingClient == null || !billingReady) return;
            for (String type : new String[]{BillingClient.ProductType.SUBS, BillingClient.ProductType.INAPP}) {
                billingClient.queryPurchasesAsync(
                        QueryPurchasesParams.newBuilder().setProductType(type).build(),
                        (billingResult, purchases) -> {
                            try {
                                if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK && purchases != null) {
                                    for (Purchase p : purchases) handlePurchase(p);
                                }
                            } catch (Throwable ignored) {}
                        });
            }
        } catch (Throwable ignored) {}
    }

    private void handlePurchase(Purchase p) {
        try {
            if (p.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
                if (!p.isAcknowledged() && billingClient != null) {
                    billingClient.acknowledgePurchase(
                            AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.getPurchaseToken()).build(),
                            billingResult -> {});
                }
                runOnUiThread(() -> {
                    try {
                        if (webView != null) webView.evaluateJavascript("onVipPurchased()", null);
                    } catch (Throwable ignored) {}
                });
            }
        } catch (Throwable ignored) {}
    }

    public class BillingBridge {
        @JavascriptInterface
        public void buyVip(String productId) {
            runOnUiThread(() -> {
                try {
                    if (!billingReady || billingClient == null) {
                        setupBilling();
                        jsToast("Google Play 收款連接中，請稍等再撳一次");
                        return;
                    }
                    ProductDetails pd = detailsMap.get(productId);
                    if (pd == null) {
                        queryProducts();
                        jsToast("商品資料載入中，請稍等再撳一次");
                        return;
                    }
                    BillingFlowParams.ProductDetailsParams.Builder pdb =
                            BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(pd);
                    if (BillingClient.ProductType.SUBS.equals(pd.getProductType())) {
                        pdb.setOfferToken(pd.getSubscriptionOfferDetails().get(0).getOfferToken());
                    }
                    BillingFlowParams flowParams = BillingFlowParams.newBuilder()
                            .setProductDetailsParamsList(ImmutableList.of(pdb.build()))
                            .build();
                    billingClient.launchBillingFlow(MainActivity.this, flowParams);
                } catch (Throwable t) {
                    jsToast("未能開啟付款頁，請再試");
                }
            });
        }
    }

    private void jsToast(String msg) {
        runOnUiThread(() -> {
            try {
                if (webView != null) webView.evaluateJavascript(
                        "toast('" + msg.replace("'", "") + "')", null);
            } catch (Throwable ignored) {}
        });
    }

    // ---------- Voice search (native speech recognition) ----------

    private static final int REQ_AUDIO = 1002;
    private SpeechRecognizer recognizer;
    private boolean pendingVoice = false;

    public class VoiceBridge {
        @JavascriptInterface
        public void startVoice() {
            try {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    pendingVoice = true;
                    runOnUiThread(() -> {
                        try { requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO); }
                        catch (Throwable ignored) {}
                    });
                    return;
                }
                startRecognizer();
            } catch (Throwable ignored) {}
        }
    }

    private void startRecognizer() {
        runOnUiThread(() -> {
            try {
                if (recognizer != null) { recognizer.destroy(); recognizer = null; }
                if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                    jsToast("此裝置沒有可用的語音辨識服務");
                    return;
                }
                recognizer = SpeechRecognizer.createSpeechRecognizer(this);
                recognizer.setRecognitionListener(new RecognitionListener() {
                    @Override public void onResults(Bundle results) {
                        try {
                            ArrayList<String> m = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                            if (m != null && !m.isEmpty() && webView != null) {
                                String text = m.get(0).replace("'", "").replace("\\", "");
                                webView.evaluateJavascript("onVoiceResult('" + text + "')", null);
                            }
                        } catch (Throwable ignored) {}
                    }
                    @Override public void onError(int error) { jsToast("語音搜尋未成功，請再試"); }
                    @Override public void onReadyForSpeech(Bundle p) {}
                    @Override public void onBeginningOfSpeech() {}
                    @Override public void onRmsChanged(float v) {}
                    @Override public void onBufferReceived(byte[] b) {}
                    @Override public void onEndOfSpeech() {}
                    @Override public void onPartialResults(Bundle p) {}
                    @Override public void onEvent(int t, Bundle p) {}
                });
                Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "yue-HK");
                intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
                intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "請講出想去的地方");
                recognizer.startListening(intent);
            } catch (Throwable e) {
                jsToast("語音搜尋啟動失敗");
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        try {
            if (requestCode == REQ_AUDIO && pendingVoice
                    && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                pendingVoice = false;
                startRecognizer();
            }
        } catch (Throwable ignored) {}
    }

    // ---------- WebView shell ----------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Fullscreen: hide the system status bar (time/battery icons)
        try { getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN); } catch (Throwable ignored) {}
        try {
            buildUi();
        } catch (Throwable t) {
            // Last-resort fallback: show a plain message instead of dying
            try {
                android.widget.TextView tv = new android.widget.TextView(this);
                tv.setText("應用程式啟動時遇到問題，請重開一次。");
                tv.setTextSize(16);
                setContentView(tv);
            } catch (Throwable ignored) {}
        }
    }

    private void buildUi() {
        webView = new WebView(this);
        setContentView(webView);
        try {
            getWindow().setStatusBarColor(0xFF0D6E63);
            getWindow().setNavigationBarColor(0xFFF6F3EE);
        } catch (Throwable ignored) {}

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setGeolocationEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);

        webView.addJavascriptInterface(new BillingBridge(), "AndroidBilling");
        webView.addJavascriptInterface(new VoiceBridge(), "AndroidVoice");

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                try {
                    if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                        callback.invoke(origin, true, false);
                    } else {
                        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
                        callback.invoke(origin, true, false);
                    }
                } catch (Throwable ignored) {
                    try { callback.invoke(origin, false, false); } catch (Throwable ignored2) {}
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                try {
                    Uri url = request.getUrl();
                    if (HOST.equals(url.getHost())) {
                        String path = url.getPath();
                        if (path == null || path.equals("/")) path = "/index.html";
                        try {
                            InputStream in = getAssets().open("public" + path);
                            WebResourceResponse resp = new WebResourceResponse(mimeOf(path), "UTF-8", in);
                            resp.setResponseHeaders(java.util.Collections.singletonMap("Access-Control-Allow-Origin", "*"));
                            return resp;
                        } catch (Exception e) {
                            return new WebResourceResponse("text/plain", "UTF-8", null);
                        }
                    }
                } catch (Throwable ignored) {}
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                try {
                    Uri url = request.getUrl();
                    if (HOST.equals(url.getHost())) return false;
                    try { startActivity(new Intent(Intent.ACTION_VIEW, url)); } catch (Exception e) {}
                    return true;
                } catch (Throwable ignored) {
                    return false;
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                // Start billing well after the UI is up; it can never block startup.
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    try { setupBilling(); } catch (Throwable ignored) {}
                }, 2000);
            }
        });

        try {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            }
        } catch (Throwable ignored) {}

        webView.loadUrl("https://" + HOST + "/index.html");
    }

    @Override
    protected void onResume() {
        super.onResume();
        try { queryActivePurchases(); } catch (Throwable ignored) {}
    }

    @Override
    protected void onDestroy() {
        try {
            if (recognizer != null) { recognizer.destroy(); recognizer = null; }
        } catch (Throwable ignored) {}
        try {
            if (billingClient != null) billingClient.endConnection();
        } catch (Throwable ignored) {}
        super.onDestroy();
    }

    private String mimeOf(String path) {
        if (path.endsWith(".html")) return "text/html";
        if (path.endsWith(".js")) return "text/javascript";
        if (path.endsWith(".css")) return "text/css";
        if (path.endsWith(".json")) return "application/json";
        if (path.endsWith(".png")) return "image/png";
        if (path.endsWith(".jpg") || path.endsWith(".jpeg")) return "image/jpeg";
        if (path.endsWith(".svg")) return "image/svg+xml";
        return "application/octet-stream";
    }

    @Override
    public void onBackPressed() {
        try {
            if (webView != null && webView.canGoBack()) { webView.goBack(); return; }
        } catch (Throwable ignored) {}
        super.onBackPressed();
    }
}
