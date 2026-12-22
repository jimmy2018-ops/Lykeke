package com.lykeke.launcher.music;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 *
 * <p><b>补的是什么</b>：搜索此前只在「设置 → 音乐搜索」那张在线检索表单里，
 * 与曲库毫无关系，用户根本找不到。现在曲库页顶部有一枚明确的入口。
 *
 * <p><b>为什么是「入口」而不是常驻输入框</b>（派单 §2.1 的硬要求）：
 * 车机<b>没有软键盘</b>。放一个 {@code EditText} 在页面上，用户按进去之后敲不出字——
 * 那是一个按了没反应的坑，比没有入口更糟。所以这里只放一枚可获焦的行，
 * 按确认键开 {@link MusicLibrarySearchPageView}（真正的输入在那边用方向键完成）。
 *
 * <p><b>视觉形态</b>：一行 44dp 的圆角搜索框**观感**（放大镜字形 + 「搜索曲库」+ 右侧提示），
 * 但**不含任何可编辑控件**——它长得像搜索框，因为它就是搜索的入口；
 * 右侧那行小字「按确定键」正是为了说清「这里按一下就进去」，不让人等光标。
 *
 * <p><b>零新增色值</b>：底走 {@code bg_music_library_row_day/_night}（含焦点框），
 * 字色走 {@link SoftGlassScheme} 的两个文字角色。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicLibrarySearchEntry extends LinearLayout {

    /** 行高（dp）：车规可聚焦行 ≥48dp（界面规范 §5）。 */
    private static final int ROW_HEIGHT_DP = 48;

    /** 放大镜的直径（dp）。 */
    private static final float ICON_SIZE_DP = 18f;

    private final TextView label;
    private final TextView hint;
    private boolean night;

    /**
     * @param context 宿主上下文
     * @param onOpen  用户按了这枚入口（开搜索页）
     */
    MusicLibrarySearchEntry(Context context, final Runnable onOpen) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP)));
        setPadding(dp(16), 0, dp(16), 0);
        setClickable(true);
        setFocusable(true);

        View icon = new SearchGlyph(context);
        icon.setLayoutParams(new LayoutParams(dp((int) ICON_SIZE_DP), dp((int) ICON_SIZE_DP)));
        addView(icon);

        label = new TextView(context);
        label.setText(R.string.music_library_search_entry);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        label.setSingleLine(true);
        LinearLayout.LayoutParams labelLp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        labelLp.leftMargin = dp(10);
        label.setLayoutParams(labelLp);
        addView(label);

        hint = new TextView(context);
        hint.setText(R.string.music_library_search_entry_hint);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        hint.setSingleLine(true);
        addView(hint);

        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onOpen != null) {
                    onOpen.run();
                }
            }
        });
    }

    /** 按当前档刷一遍颜色。 */
    void applyLook(boolean isNight) {
        night = isNight;
        int mode = night ? 1 : 0;
        setBackgroundResource(night
                ? R.drawable.bg_music_library_row_night : R.drawable.bg_music_library_row_day);
        label.setTextColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        hint.setTextColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, mode));
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof SearchGlyph) {
                ((SearchGlyph) child).setColor(SoftGlassScheme.color(getResources(),
                        SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
            }
        }
        MusicGlassInk.adapt(this, night);
    }

    /** dp → px。 */
    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    /**
     * 放大镜（自绘：一个圆 + 一根斜柄）。
     *
     * <p>按界面规范 §12「图标由各 {@code *View} 自绘、几何路径、零位图资源」：
     * API 19 上向量 drawable 要先落成 PNG，那等于引入位图。
     */
    private static final class SearchGlyph extends View implements MusicGlassInk.AdaptiveGlyph {

        private final android.graphics.Paint paint =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF lens = new android.graphics.RectF();
        /** 有没有被给过颜色（0 = 还没给，不画）。 */
        private boolean tinted;

        SearchGlyph(Context context) {
            super(context);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }

        @Override
        public void setAdaptiveColor(int color) {
            setColor(color);
        }

        void setColor(int color) {
            paint.setColor(color);
            tinted = true;
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            if (getWidth() <= 0 || getHeight() <= 0 || !tinted) {
                return;
            }
            float size = Math.min(getWidth(), getHeight());
            paint.setStrokeWidth(size * 0.10f);
            float inset = size * 0.08f;
            lens.set(inset, inset, size * 0.72f, size * 0.72f);
            canvas.drawOval(lens, paint);
            canvas.drawLine(size * 0.70f, size * 0.70f, size - inset, size - inset, paint);
        }
    }
}
