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
 * the bundled asset orb3d.html. The activity sets the look and the colour.
 */
public class Orb3DView extends WebView {

    private int lookValue;
    private int colourValue = UltronUi.RED;
    private boolean ready;

    @SuppressLint("SetJavaScriptEnabled")
    public Orb3DView(Context context) {
        super(context);
        setBackgroundColor(Color.TRANSPARENT);
        WebSettings settings = getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setDomStorageEnabled(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        setVerticalScrollBarEnabled(false);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setFocusable(false);
        setClickable(false);
        setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                ready = true;
                push();
            }
        });
        loadUrl("file:///android_asset/orb3d.html");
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
        lookValue = value;
        push();
    }

    private void push() {
        if (!ready) {
            return;
        }
        String hex = String.format("#%06X", 0xFFFFFF & colourValue);
        evaluateJavascript("window.emSetLook && window.emSetLook(" + lookValue + ",'" + hex + "');", null);
    }
}
