package com.simoesctt.cttrecorder;

import android.os.Bundle;
import android.webkit.WebView;
import androidx.appcompat.app.AppCompatActivity;

public class WhitePaperActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WebView wv = new WebView(this);
        wv.setBackgroundColor(0xFF080B10);
        wv.loadUrl("file:///android_asset/whitepaper.html");
        setContentView(wv);
    }
}
