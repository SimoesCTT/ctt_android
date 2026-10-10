package com.simoesctt.cttrecorder;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** Stereo waveform: L in cyan on top, R in amber on bottom. */
public class WaveformView extends View {
    private short[] audio;
    private int channels = 2;

    private final Paint bgPaint = new Paint();
    private final Paint centerPaint = new Paint();
    private final Paint ch0Paint = new Paint();
    private final Paint ch1Paint = new Paint();

    public WaveformView(Context c) { super(c); init(); }
    public WaveformView(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        bgPaint.setColor(0xFF080B10);
        centerPaint.setColor(0xFF1A2530);
        ch0Paint.setColor(0xFF3DD6D0);
        ch1Paint.setColor(0xFFF0A030);
        centerPaint.setStrokeWidth(2);
        ch0Paint.setStrokeWidth(2);
        ch1Paint.setStrokeWidth(2);
    }

    public void setAudio(short[] a, int ch) {
        this.audio = a;
        this.channels = Math.max(1, ch);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int W = getWidth(), H = getHeight();
        canvas.drawRect(0, 0, W, H, bgPaint);

        if (audio == null || audio.length == 0) return;

        int totalFrames = audio.length / channels;
        int numChannelsToDraw = Math.min(2, channels);
        float laneH = (float) H / numChannelsToDraw;

        for (int ch = 0; ch < numChannelsToDraw; ++ch) {
            float center = ch * laneH + laneH / 2f;
            canvas.drawLine(0, center, W, center, centerPaint);
            Paint p = (ch == 0) ? ch0Paint : ch1Paint;

            int stride = Math.max(1, totalFrames / W);
            for (int x = 0; x < W; ++x) {
                int start = x * stride;
                if (start >= totalFrames) break;
                int end = Math.min(start + stride, totalFrames);
                short lo = Short.MAX_VALUE, hi = Short.MIN_VALUE;
                for (int i = start; i < end; ++i) {
                    short v = audio[i * channels + ch];
                    if (v < lo) lo = v;
                    if (v > hi) hi = v;
                }
                float yHi = center - (hi / 32768f) * (laneH * 0.45f);
                float yLo = center - (lo / 32768f) * (laneH * 0.45f);
                canvas.drawLine(x, yHi, x, yLo, p);
            }
        }
    }
}
