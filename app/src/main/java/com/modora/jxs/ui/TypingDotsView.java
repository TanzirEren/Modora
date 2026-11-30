package com.modora.jxs.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** Three softly pulsing dots shown while the model has not produced text yet. */
public class TypingDotsView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator anim;
    private float t;

    public TypingDotsView(Context c, AttributeSet a) {
        super(c, a);
        paint.setColor(0xFF101010);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(1000);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.addUpdateListener(a -> { t = (float) a.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int w, int h) {
        float d = getResources().getDisplayMetrics().density;
        setMeasuredDimension((int) (46 * d), (int) (22 * d));
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        for (int i = 0; i < 3; i++) {
            float ph = t - i * 0.2f;
            ph = ph - (float) Math.floor(ph);
            float s = (float) (0.5 + 0.5 * Math.sin(ph * 2 * Math.PI));
            paint.setAlpha((int) (80 + 175 * s));
            c.drawCircle((9 + i * 14) * d, 11 * d, (3f + 1.4f * s) * d, paint);
        }
    }
}
