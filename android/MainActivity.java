package com.yautin.worldtravel;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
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
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryProductDetailsResult;
import com.android.billingclient.api.QueryPurchasesParams;
import com.google.common.collect.ImmutableList;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesUpdatedListener;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private WebView webView;
    private static final String HOST = "localhost";
    private static final int REQ_LOCATION = 1001;
    private static final int REQ_AUDIO = 1002;

    // Step 2b: Play Billing grafted onto the proven shell — CONNECT ONLY.
    // No product queries, no purchase flow yet; billing starts only from the buy button.
    private static final String LIFE_ID = "vip_lifetime";
    private BillingClient billingClient;
    private final java.util.Map<String, ProductDetails> detailsMap = new java.util.HashMap<>();
    private volatile boolean billingReady = false;
    private boolean billingStarting = false;

    private void setupBilling() {
        if (billingClient != null || billingStarting) return;
        billingStarting = true;
        try {
            PurchasesUpdatedListener listener = new PurchasesUpdatedListener() {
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
                    .setListener(listener)
                    .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                    .build();
            billingClient.startConnection(new BillingClientStateListener() {
                @Override
                public void onBillingSetupFinished(BillingResult billingResult) {
                    try {
                        if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                            billingReady = true;
                            jsToast("Play 收款連接成功，查緊價錢同購買紀錄（第三步）");
                            queryProducts();
                            queryActivePurchases();
                        } else {
                            jsToast("Play 收款連接未成功（" + billingResult.getResponseCode() + "）");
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
            billingClient.queryProductDetailsAsync(
                    QueryProductDetailsParams.newBuilder().setProductList(ImmutableList.of(
                            QueryProductDetailsParams.Product.newBuilder()
                                    .setProductId(LIFE_ID).setProductType(BillingClient.ProductType.INAPP).build())).build(),
                    (billingResult, result) -> {
                        try {
                            java.util.List<ProductDetails> list = (result == null) ? null : result.getProductDetailsList();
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
            billingClient.queryPurchasesAsync(
                    QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
                    (billingResult, purchases) -> {
                        try {
                            if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK && purchases != null) {
                                for (Purchase p : purchases) handlePurchase(p);
                            }
                        } catch (Throwable ignored) {}
                    });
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
                    BillingFlowParams flowParams = BillingFlowParams.newBuilder()
                            .setProductDetailsParamsList(ImmutableList.of(
                                    BillingFlowParams.ProductDetailsParams.newBuilder()
                                            .setProductDetails(pd)
                                            .build()))
                            .build();
                    BillingResult br = billingClient.launchBillingFlow(MainActivity.this, flowParams);
                    if (br != null && br.getResponseCode() != BillingClient.BillingResponseCode.OK) {
                        jsToast("未能開啟付款頁（" + br.getResponseCode() + "），請再試");
                    }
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
            } catch (Exception ignored) {}
        });
    }

    // ---------- Voice search ----------

    private SpeechRecognizer recognizer;
    private boolean pendingVoice = false;

    public class VoiceBridge {
        @JavascriptInterface
        public void startVoice() {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                pendingVoice = true;
                runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO));
                return;
            }
            startRecognizer();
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
                        ArrayList<String> m = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        if (m != null && !m.isEmpty()) {
                            String text = m.get(0).replace("'", "").replace("\\", "");
                            webView.evaluateJavascript("onVoiceResult('" + text + "')", null);
                        }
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
            } catch (Exception e) {
                jsToast("語音搜尋啟動失敗");
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO && pendingVoice
                && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            pendingVoice = false;
            startRecognizer();
        }
    }

    // ---------- WebView shell (same structure as hkbus-care, which runs fine) ----------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try { getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN); } catch (Throwable ignored) {}

        webView = new WebView(this);
        setContentView(webView);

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
                if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    callback.invoke(origin, true, false);
                } else {
                    requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
                    callback.invoke(origin, true, false);
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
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
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if (HOST.equals(url.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, url)); } catch (Exception e) {}
                return true;
            }
        });

        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
        }

        webView.loadUrl("https://" + HOST + "/index.html");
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
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
        try { if (billingClient != null) billingClient.endConnection(); } catch (Throwable ignored) {}
        super.onDestroy();
    }
}
