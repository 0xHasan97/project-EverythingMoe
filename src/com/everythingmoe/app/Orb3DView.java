package com.everythingmoe.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.view.MotionEvent;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * The 3D orb: a WebGL scene drawn by three.js inside a transparent WebView that loads
 * the bundled asset orb3d.html. The activity, or the floating bubble, sets the model,
 * the colour and the picture source.
 */
public class Orb3DView extends WebView {

    private String kind = "builtin";
    private String sceneName = "sharingan";
    private String source = "";
    private int colourValue = UltronUi.RED;
    private boolean ready;

    @SuppressLint("SetJavaScriptEnabled")
    public Orb3DView(Context context) {
        super(context);
        setBackgroundColor(Color.TRANSPARENT);
        WebSettings settings = getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setDomStorageEnabled(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        setVerticalScrollBarEnabled(false);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setFocusable(false);
        setClickable(false);
        setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage message) {
                if (message != null) {
                    android.util.Log.i("Orb3D", message.messageLevel() + " " + message.message()
                            + " @" + message.lineNumber() + " " + message.sourceId());
                }
                return true;
            }
        });
        setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                ready = true;
                push();
            }

            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view,
                    android.webkit.WebResourceRequest request) {
                android.net.Uri uri = request.getUrl();
                if (uri != null && "appassets.androidplatform.net".equals(uri.getHost())) {
                    String path = uri.getPath();
                    if (path != null && path.startsWith("/assets/")) {
                        String name = path.substring("/assets/".length());
                        if (name.indexOf("..") < 0) {
                            try {
                                java.io.InputStream stream = getContext().getAssets().open(name);
                                String mime = "application/octet-stream";
                                if (name.endsWith(".html")) {
                                    mime = "text/html";
                                } else if (name.endsWith(".js")) {
                                    mime = "text/javascript";
                                } else if (name.endsWith(".json")) {
                                    mime = "application/json";
                                }
                                return new android.webkit.WebResourceResponse(mime, "utf-8", stream);
                            } catch (Exception e) {
                                return null;
                            }
                        }
                    }
                }
                return null;
            }
        });
        // Served over https:// appassets so ES modules (three.js WebGPU and TSL) load from assets.
        loadUrl("https://appassets.androidplatform.net/assets/orb3d.html");
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    public void setColour(int value) {
        colourValue = value;
        push();
    }

    public void setLook(int value) {
        // Old looks (Neural, Web, Humanoid) now map to the built-in models.
        if (value == 1) {
            kind = "builtin";
            sceneName = "sharingan";
        } else {
            kind = "builtin";
            sceneName = "sharingan";
        }
        push();
    }

    /** Sets the model shown by the page: built-in Sharingan or a custom picture model. */
    public void setModel(String modelKind, String scene, int colour, String pictureSource) {
        kind = modelKind == null ? "builtin" : modelKind;
        sceneName = scene == null ? "sharingan" : scene;
        colourValue = colour;
        source = pictureSource == null ? "" : pictureSource;
        push();
    }

    private void push() {
        if (!ready) {
            return;
        }
        String hex = String.format("#%06X", 0xFFFFFF & colourValue);
        String safeSource = source.replace("\\", "\\\\").replace("'", "\\'");
        evaluateJavascript("window.emSetModel && window.emSetModel('" + kind + "','"
                + sceneName + "','" + hex + "','" + safeSource + "');", null);
    }
}
