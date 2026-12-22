package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.widget.AppCompatTextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.daynight.InkOnBackdrop;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.BackdropLuminance;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.CardGlassSpecular;
import com.lykeke.launcher.ui.CardPressFeedback;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassArea;

/**
 *
 * <p>遵循 {@code 界面规范.md} §15.4：无实黑块、无白边带，背景与前景对比度经
 * {@link BackdropLuminance#inkOnGlass} 落在 ≥ 4.5:1，触摸与旋钮方向键均可获焦触发。
 */
final class VehicleControlCapsuleView extends LinearLayout implements AdaptiveGlassCard {

    private final GlyphView glyph;
    private final TextView label;
    private int flyMode = DayNightHelper.MODE_DAY;
    private boolean nightMode;
    private int glassAlpha = GlassArea.MAX_FILL_ALPHA;
    private Drawable blurredBase;

    VehicleControlCapsuleView(Context context, VehicleControlGlyphs.Kind kind,
            int labelRes, VehicleControlGlyphs glyphs) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER);
        setFocusable(true);
        setClickable(true);
        setClipToPadding(false);

        Resources res = context.getResources();
        int iconSize = res.getDimensionPixelSize(R.dimen.vehicle_control_icon_size);
        glyph = new GlyphView(context, glyphs, kind);
        LayoutParams iconLp = new LayoutParams(iconSize, iconSize);
        addView(glyph, iconLp);

        label = new AppCompatTextView(context) {
            @Override
            public void setTextColor(int color) {
                super.setTextColor(color);
                glyph.setGlyphColor(color);
            }
        };
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setText(labelRes);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                res.getDimension(R.dimen.music_nav_label_text));
        LayoutParams textLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        textLp.leftMargin = dpToPx(4);
        addView(label, textLp);

        setContentDescription(res.getString(labelRes));
        FocusBreathMotion.bind(this);
        CardPressFeedback.attach(this);
        rebuildChrome();
        refreshInk();
    }

    TextView labelView() {
        return label;
    }

    @Override
    public boolean isSoftGlassLook() {
        return true;
    }

    @Override
    public void setBackdrop(int alpha, Drawable blurredBase) {
        int clamped = CardGlassSpecular.clampFillForArea(alpha, GlassArea.MAIN);
        if (this.glassAlpha == clamped && this.blurredBase == blurredBase) {
            return;
        }
        this.glassAlpha = clamped;
        this.blurredBase = blurredBase;
        rebuildChrome();
        refreshInk();
    }

    @Override
    public View glassSurface() {
        return this;
    }

    void setDayNightMode(int mode) {
        this.flyMode = mode;
        this.nightMode = (mode == DayNightHelper.MODE_NIGHT);
        rebuildChrome();
        refreshInk();
    }

    void setSoftGlassLook(int mode) {
        setDayNightMode(mode);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (changed) {
            refreshInk();
        }
    }

    private void rebuildChrome() {
        Resources res = getResources();
        setBackground(CardGlassBackdrop.build(
                res, nightMode, glassAlpha, blurredBase, GlassArea.MAIN));
        int hPad = dpToPx(8);
        int vPad = dpToPx(4);
        setPadding(hPad, vPad, hPad, vPad);
        FocusBreathMotion.setFocusColor(this, SoftGlassCardLook.focusColor(res, flyMode));
    }

    private void refreshInk() {
        Resources res = getResources();
        int darkInk = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, DayNightHelper.MODE_DAY);
        int lightInk = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, DayNightHelper.MODE_NIGHT);
        int layer = GlassArea.fillColor(res, GlassArea.MAIN, flyMode, glassAlpha);
        double surface = BackdropLuminance.medianStackedSurfaceOf(
                label, new int[]{layer}, null);
        int ink;
        if (Double.isNaN(surface)) {
            ink = nightMode ? lightInk : darkInk;
        } else {
            ink = InkOnBackdrop.preferDarkInk(surface, darkInk, lightInk) ? darkInk : lightInk;
        }
        label.setTextColor(ink);
    }

    @Override
    protected void onDetachedFromWindow() {
        FocusBreathMotion.unbind(this);
        super.onDetachedFromWindow();
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private static final class GlyphView extends View {
        private final VehicleControlGlyphs glyphs;
        private final VehicleControlGlyphs.Kind kind;
        private int color;

        GlyphView(Context context, VehicleControlGlyphs glyphs, VehicleControlGlyphs.Kind kind) {
            super(context);
            this.glyphs = glyphs;
            this.kind = kind;
            this.color = SoftGlassScheme.color(context.getResources(),
                    SoftGlassScheme.ROLE_TEXT_PRIMARY, DayNightHelper.MODE_DAY);
        }

        void setGlyphColor(int color) {
            if (this.color != color) {
                this.color = color;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            glyphs.draw(canvas, kind, getWidth(), getHeight(), color);
        }
    }
}
