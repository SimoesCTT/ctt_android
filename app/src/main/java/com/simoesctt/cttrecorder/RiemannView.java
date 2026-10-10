package com.simoesctt.cttrecorder;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** 24-bar Riemann projection display. */
public class RiemannView extends View {
    private float[] energies;

    private final Paint bgPaint = new Paint();
    private final Paint barPaint = new Paint();
    private final Paint labelPaint = new Paint();

    public RiemannView(Context c) { super(c); init(); }
    public RiemannView(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        bgPaint.setColor(0xFF050608);
        barPaint.setColor(0xFF3DD6D0);
        labelPaint.setColor(0xFF445055);
        labelPaint.setTextSize(20);
        labelPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setEnergies(float[] e) {
        this.energies = e;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int W = getWidth(), H = getHeight();
        canvas.drawRect(0, 0, W, H, bgPaint);
        if (energies == null || energies.length == 0) return;

        float maxE = 1e-9f;
        for (float e : energies) maxE = Math.max(maxE, e);

        int n = energies.length;
        float spacing = (float) W / n;
        float barW = spacing * 0.65f;
        float labelH = 24f;

        for (int i = 0; i < n; ++i) {
            float norm = energies[i] / maxE;
            float barH = norm * (H - labelH - 4f);
            float bx = i * spacing + spacing * 0.175f;
            float by = H - labelH - barH;

            int r = (int)(30 + norm * 220);
            int g = (int)(200 - norm * 100);
            int b = (int)(220 - norm * 190);
            barPaint.setColor(Color.rgb(r, g, b));
            canvas.drawRect(bx, by, bx + barW, by + barH, barPaint);

            canvas.drawText("" + (i + 1), bx + barW / 2f, H - 4f, labelPaint);
        }
    }
}
