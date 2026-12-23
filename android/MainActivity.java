package com.yautin.worldtravel;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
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

import android.os.Build;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private WebView webView;
    private static final String HOST = "localhost";
    private static final int REQ_LOCATION = 1001;
    private static final String[] SUB_IDS = {"vip_monthly", "vip_yearly"};
    private static final String LIFE_ID = "vip_lifetime";

    private BillingClient billingClient;
    private final java.util.Map<String, ProductDetails> detailsMap = new java.util.HashMap<>();
    private boolean billingReady = false;

    // ---------- Google Play Billing ----------

    private final PurchasesUpdatedListener purchasesUpdatedListener = (billingResult, purchases) -> {
        if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK && purchases != null) {
            for (Purchase p : purchases) handlePurchase(p);
        } else if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.USER_CANCELED) {
            jsToast("已取消付款");
        } else {
            jsToast("付款未成功，請再試（" + billingResult.getResponseCode() + "）");
        }
    };

    private void setupBilling() {
        billingClient = BillingClient.newBuilder(this)
                .setListener(purchasesUpdatedListener)
                .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                .build();
        billingClient.startConnection(new BillingClientStateListener() {
            @Override
            public void onBillingSetupFinished(BillingResult billingResult) {
                if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                    billingReady = true;
                    queryProducts();
                    queryActivePurchases();
                }
            }
            @Override
            public void onBillingServiceDisconnected() {
                billingReady = false;
            }
        });
    }

    private void queryProducts() {
        ImmutableList.Builder<QueryProductDetailsParams.Product> subs = ImmutableList.builder();
        for (String id : SUB_IDS) {
            subs.add(QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(id).setProductType(BillingClient.ProductType.SUBS).build());
        }
        billingClient.queryProductDetailsAsync(
                QueryProductDetailsParams.newBuilder().setProductList(subs.build()).build(),
                (billingResult, list) -> {
                    if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK && list != null) {
                        for (ProductDetails pd : list) {
                            detailsMap.put(pd.getProductId(), pd);
                            try {
                                pushPrice(pd.getProductId(), pd.getSubscriptionOfferDetails().get(0)
                                        .getPricingPhases().getPricingPhaseList().get(0).getFormattedPrice());
                            } catch (Exception ignored) {}
                        }
                    }
                });
        billingClient.queryProductDetailsAsync(
                QueryProductDetailsParams.newBuilder().setProductList(ImmutableList.of(
                        QueryProductDetailsParams.Product.newBuilder()
                                .setProductId(LIFE_ID).setProductType(BillingClient.ProductType.INAPP).build())).build(),
                (billingResult, list) -> {
                    if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK && list != null) {
                        for (ProductDetails pd : list) {
                            detailsMap.put(pd.getProductId(), pd);
                            try {
                                pushPrice(pd.getProductId(), pd.getOneTimePurchaseOfferDetails().getFormattedPrice());
                            } catch (Exception ignored) {}
                        }
                    }
                });
    }

    private void pushPrice(String pid, String fp) {
        if (fp == null) return;
        final String safe = fp.replace("'", "");
        runOnUiThread(() -> webView.evaluateJavascript("onPlayPrice('" + pid + "','" + safe + "')", null));
    }

    private void queryActivePurchases() {
        if (billingClient == null || !billingReady) return;
        for (String type : new String[]{BillingClient.ProductType.SUBS, BillingClient.ProductType.INAPP}) {
            billingClient.queryPurchasesAsync(
                    QueryPurchasesParams.newBuilder().setProductType(type).build(),
                    (billingResult, purchases) -> {
                        if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK && purchases != null) {
                            for (Purchase p : purchases) handlePurchase(p);
                        }
                    });
        }
    }

    private void handlePurchase(Purchase p) {
        if (p.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
            if (!p.isAcknowledged()) {
                billingClient.acknowledgePurchase(
                        AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.getPurchaseToken()).build(),
                        billingResult -> {});
            }
            runOnUiThread(() -> webView.evaluateJavascript("onVipPurchased()", null));
        }
    }

    public class BillingBridge {
        @JavascriptInterface
        public void buyVip(String productId) {
            runOnUiThread(() -> {
                if (!billingReady || billingClient == null) {
                    jsToast("Google Play 收款未就緒，請檢查網絡後重開 app");
                    return;
                }
                ProductDetails pd = detailsMap.get(productId);
                if (pd == null) {
                    jsToast("Play Console 未建立呢個 VIP 商品，或者商品未啟用");
                    return;
                }
                try {
                    BillingFlowParams.ProductDetailsParams.Builder pdb =
                            BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(pd);
                    if (BillingClient.ProductType.SUBS.equals(pd.getProductType())) {
                        pdb.setOfferToken(pd.getSubscriptionOfferDetails().get(0).getOfferToken());
                    }
                    BillingFlowParams flowParams = BillingFlowParams.newBuilder()
                            .setProductDetailsParamsList(ImmutableList.of(pdb.build()))
                            .build();
                    billingClient.launchBillingFlow(MainActivity.this, flowParams);
                } catch (Exception e) {
                    jsToast("未能開啟付款頁，請再試");
                }
            });
        }
    }

    private void jsToast(String msg) {
        runOnUiThread(() -> webView.evaluateJavascript(
                "toast('" + msg.replace("'", "") + "')", null));
    }


    // ---------- Voice search (native speech recognition) ----------

    private static final int REQ_AUDIO = 1002;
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

    // ---------- WebView ----------

    @Override
    private void realStart() {
        stage("realStart-enter");
        webView = new WebView(this);
        stage("webview-created");
        setContentView(webView);
        getWindow().setStatusBarColor(0xFF0D6E63);
        getWindow().setNavigationBarColor(0xFFF6F3EE);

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

        stage("clients-set");
        webView.loadUrl("https://" + HOST + "/index.html");
        stage("loadUrl-called");
        try { setupBilling(); } catch (Throwable t) { billingReady = false; }
        stage("realStart-complete");
    }

    // ---------- Startup diagnostics (v1.3.1) ----------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        installCrashLogger();
        stage("boot");
        String prev = readDiagFile("diag-crash.txt");
        if (prev != null && prev.length() > 0) {
            String stages = readDiagFile("diag-stage.txt");
            try {
                new java.io.File(diagDir(), "diag-crash.txt").delete();
                new java.io.File(diagDir(), "diag-stage.txt").delete();
            } catch (Throwable ignored) {}
            showDiagScreen("上次啟動出錯（請影低呢版畀我）：\n\n" + prev
                    + "\n\n--- 進度 ---\n" + stages);
            return;
        }
        try {
            realStart();
        } catch (Throwable t) {
            writeDiagFile("diag-crash.txt", stackOf(t));
            showDiagScreen("啟動即刻出錯（請影低呢版畀我）：\n\n" + stackOf(t)
                    + "\n\n--- 進度 ---\n" + readDiagFile("diag-stage.txt"));
        }
    }

    private void showDiagScreen(String text) {
        try {
            android.widget.TextView tv = new android.widget.TextView(this);
            tv.setText(text);
            tv.setTextSize(11);
            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            sv.addView(tv);
            setContentView(sv);
        } catch (Throwable ignored) {}
    }

    private String stackOf(Throwable t) {
        java.io.StringWriter sw = new java.io.StringWriter();
        t.printStackTrace(new java.io.PrintWriter(sw));
        return sw.toString();
    }

    private void installCrashLogger() {
        final Thread.UncaughtExceptionHandler prevHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, t) -> {
            try { writeDiagFile("diag-crash.txt", stackOf(t)); } catch (Throwable ignored) {}
            if (prevHandler != null) prevHandler.uncaughtException(thread, t);
        });
    }

    private java.io.File diagDir() {
        java.io.File d = getExternalFilesDir(null);
        return d != null ? d : getFilesDir();
    }

    private void stage(String s) {
        try {
            java.io.File f = new java.io.File(diagDir(), "diag-stage.txt");
            java.io.FileWriter w = new java.io.FileWriter(f, true);
            w.write(s + "\n");
            w.close();
        } catch (Throwable ignored) {}
    }

    private void writeDiagFile(String name, String content) {
        java.io.File f = new java.io.File(diagDir(), name);
        java.io.FileWriter w = null;
        try {
            w = new java.io.FileWriter(f, false);
            w.write(content);
        } catch (Throwable ignored) {
        } finally {
            if (w != null) try { w.close(); } catch (Throwable ignored) {}
        }
    }

    private String readDiagFile(String name) {
        try {
            java.io.File f = new java.io.File(diagDir(), name);
            if (!f.exists()) return null;
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            byte[] buf = new byte[(int) f.length()];
            int n = in.read(buf);
            in.close();
            return n > 0 ? new String(buf, 0, n, "UTF-8") : "";
        } catch (Throwable e) {
            return null;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        queryActivePurchases();
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
        if (billingClient != null) billingClient.endConnection();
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
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }
}
