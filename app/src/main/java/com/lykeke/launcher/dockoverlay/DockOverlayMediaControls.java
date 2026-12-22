package com.lykeke.launcher.dockoverlay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;

/**
 * 悬浮 Dock 展开态里的「播放控制」三键（UI 表现层）：上一首 / 播放暂停 / 下一首。
 *
 * <p><b>只有触摸，永远不抢焦点</b>：三个键一律 {@code setFocusable(false)} +
 * PM 裁决 #1），方向键必须始终归下面那个正在导航的应用——在这里能获焦，就意味着
 * 用户在导航里按一下方向键，焦点却跑到悬浮条上去了。<b>本类一个窗口标志位都不动。</b>
 *
 * <p><b>图标全部 Canvas 自绘</b>：三角（上一首 / 播放）、双竖条（暂停）、双三角（下一首）、
 * 以及双竖条的「合一」形态（播放态未知）。不新增位图、不下载图标、不引入外部资源；
 * 颜色只经 {@link DockOverlayPalette} 拿，与整行文字同档，{@code applyNight} 一起换。
 *
 * <p><b>可点区域 ≥48dp</b>（项目约定 §1：车机上可能戴手套）：本类固定
 * {@code dock_overlay_media_touch} 见方，图标画在正中 {@code dock_overlay_media_icon} 见方。
 *
 * <p><b>不写逻辑</b>：三个动作只回调 {@link Host#onMediaAction(int)}，
 * 由宿主转既有 {@code domain/MediaKeys} 并重置自动收回倒计时。本类不碰存储、不碰广播、
 * 不 import 任何第三方音乐包名。
 *
 * <p><b>没有真实媒体就整组不出现</b>：{@link #bind} 收到 {@code hasTrack == false} 时
 * 整组 {@code GONE}，不显示灰色假按钮——点了没反应比没有更糟。
 */
class DockOverlayMediaControls extends LinearLayout {

    /** 三个动作：与 {@link #ACTIONS} 的顺序一一对应。 */
    static final int ACTION_PREVIOUS = 0;
    static final int ACTION_PLAY_PAUSE = 1;
    static final int ACTION_NEXT = 2;

    /** 三个按钮的个数。 */
    static final int ACTION_COUNT = 3;

    /** 宿主回调：只报「点了哪个动作」，怎么执行不归本类管。 */
    interface Host {

        /**
         * 某个控制键被点了。
         *
         * @param action {@link #ACTION_PREVIOUS} / {@link #ACTION_PLAY_PAUSE} / {@link #ACTION_NEXT}
         */
        void onMediaAction(int action);
    }

    private final GlyphButton[] buttons = new GlyphButton[ACTION_COUNT];

    /** 当前档位；{@link #applyNight} 换色用，默认夜间（与行视图一致）。 */
    private boolean night = true;

    /** 点击回调；为 null 时三个键照样显示（设置页预览）但点了不做事。 */
    private Host host;

    /**
     * @param context 宿主 Context（悬浮窗用的是 Service，不含 Activity）
     */
    DockOverlayMediaControls(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setFocusable(false);
        int touch = touchSize(context);
        for (int i = 0; i < ACTION_COUNT; i++) {
            buttons[i] = new GlyphButton(context, i);
            LayoutParams lp = new LayoutParams(touch, touch);
            buttons[i].setLayoutParams(lp);
            addView(buttons[i]);
        }
        setVisibility(GONE);        // 绑定之前没有曲目：整组不占位
    }

    /**
     * 绑一次状态：显示哪个图标、要不要出现、点了回调谁。
     *
     * @param state 媒体状态；null 等价于「没有曲目」
     * @param host  点击回调，可为 null（设置页预览就是 null：键在但不发媒体键）
     */
    void bind(DockOverlayMediaState state, Host host) {
        this.host = host;
        boolean visible = state != null && state.controlsAvailable();
        setVisibility(visible ? VISIBLE : GONE);
        if (!visible) {
            for (int i = 0; i < ACTION_COUNT; i++) {
                buttons[i].setContentDescription(null);
            }
            return;
        }
        buttons[ACTION_PREVIOUS].setContentDescription(
                getContext().getString(R.string.dock_overlay_media_prev));
        buttons[ACTION_PLAY_PAUSE].setContentDescription(
                getContext().getString(R.string.dock_overlay_media_play_pause));
        buttons[ACTION_NEXT].setContentDescription(
                getContext().getString(R.string.dock_overlay_media_next));
        buttons[ACTION_PLAY_PAUSE].setGlyph(state.playPauseIcon());
        applyNight(night);          // 新出现的键立刻取当前档，免得先黑后白闪一下
    }

    /**
     * 按日夜档换三键图标色。
     *
     * <p>与 {@link DockOverlayRow#applyNight(boolean)} 同一档：取 {@code DockOverlayPalette#textRes}
     * 那一个令牌，因此图标与旁边的歌名永远同色，不会出现「字换了、图标还是夜间白」。
     *
     * <p>幂等、可反复调：宿主每次挂窗 / 重画都会调一次（与行视图同一条调用路径）。
     *
     * @param night true 换夜间令牌，false 换日间令牌
     */
    void applyNight(boolean night) {
        this.night = night;
        int color = getResources().getColor(DockOverlayPalette.textRes(night));
        for (int i = 0; i < ACTION_COUNT; i++) {
            buttons[i].setGlyphColor(color);
        }
    }

    /** 可点区域边长：{@code dock_overlay_media_touch}，项目约定要求 ≥48dp。 */
    private static int touchSize(Context context) {
        return context.getResources()
                .getDimensionPixelSize(R.dimen.dock_overlay_media_touch);
    }

    /**
     * 一个只有图标的按钮：整块可点、永不获焦、图标 Canvas 自绘。
     *
     * <p>为什么不用 {@code android.widget.Button} + {@code setCompoundDrawables}：
     * 那需要一张位图或一个 VectorDrawable 资源文件，而本轮的图标必须自绘、不新增资源。
     * 自绘还能顺便保证三个键的尺寸与视觉重心完全一致（三角与双竖条的包围盒不同）。
     */
    private final class GlyphButton extends View {

        private final int action;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        /** {@link DockOverlayMediaState#ICON_PLAY} 等三态；只有播放键用得上。 */
        private int glyph = DockOverlayMediaState.ICON_UNKNOWN;

        /**
         * 当前图标色，自己记账。
         *
         * <p><b>为什么不读 {@code paint.getColor()} 反查</b>：那是个无参 getColor 调用，
         * 全仓的 getColor 实参闸门会把它当成「判定不出来的调用点」而报红；
         * 自己存一份既省一次 JNI 调用，也让「颜色只从 Palette 来」这件事在源码里看得见。
         */
        private int glyphColor;

        GlyphButton(Context context, int action) {
            super(context);
            this.action = action;
            setFocusable(false);                // 悬浮窗只做触摸（早期迭代 PM 裁决 #1）
            setFocusableInTouchMode(false);
            setClickable(true);
            paint.setStyle(Paint.Style.FILL);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    // 预览里 host 为 null：键在、按了不做事，也不发媒体键（设置页同一口径）
                    if (host != null) {
                        host.onMediaAction(GlyphButton.this.action);
                    }
                }
            });
        }

        void setGlyph(int glyph) {
            if (this.glyph != glyph) {
                this.glyph = glyph;
                invalidate();
            }
        }

        int glyph() {
            return glyph;
        }

        void setGlyphColor(int color) {
            if (glyphColor != color) {
                glyphColor = color;
                paint.setColor(color);
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            // 图标画在正中，边长取 min(宽, 高) 的一个比例，四周留出触摸余量。
            // 比例是自绘几何常量而不是 dimen：`<item format="float">` 在 API 19 上
            // 被 getDimension() 读会抛 Resources$NotFoundException（本轮实测）。
            float icon = Math.min(w, h) * ICON_RATIO;
            float cx = w / 2f;
            float cy = h / 2f;
            float half = icon / 2f;
            float bar = icon * BAR_RATIO;
            switch (action) {
                case ACTION_PREVIOUS:
                    drawSkip(canvas, cx, cy, half, bar, true);
                    break;
                case ACTION_NEXT:
                    drawSkip(canvas, cx, cy, half, bar, false);
                    break;
                default:
                    drawPlayPause(canvas, cx, cy, half, bar);
                    break;
            }
        }

        /** 上一首 / 下一首：双三角 + 一根竖条（朝左朝右对称，几何完全镜像）。 */
        private void drawSkip(Canvas canvas, float cx, float cy, float half, float bar,
                              boolean previous) {
            float triW = half * SKIP_TRI_RATIO;
            float triH = half;
            float barW = bar;
            float total = triW * 2 + barW * GAP_RATIO + barW;
            float left = cx - total / 2f;
            for (int i = 0; i < 2; i++) {
                float tipX = previous ? left + (i + 1) * (triW + barW * GAP_RATIO)
                        : left + i * (triW + barW * GAP_RATIO);
                float baseX = previous ? tipX - triW : tipX + triW;
                path.reset();
                path.moveTo(tipX, cy);
                path.lineTo(baseX, cy - triH);
                path.lineTo(baseX, cy + triH);
                path.close();
                canvas.drawPath(path, paint);
            }
            float barX = previous ? left + total - barW : left;
            canvas.drawRect(barX, cy - triH, barX + barW, cy + triH, paint);
        }

        /** 播放键三态：三角（播放）／双竖条（暂停）／三角+双竖条（未知，合一形态）。 */
        private void drawPlayPause(Canvas canvas, float cx, float cy, float half, float bar) {
            if (glyph == DockOverlayMediaState.ICON_PAUSE) {
                float gap = bar * PAUSE_GAP_RATIO;
                float total = bar * 2 + gap;
                float left = cx - total / 2f;
                canvas.drawRect(left, cy - half, left + bar, cy + half, paint);
                canvas.drawRect(left + bar + gap, cy - half, left + bar + gap + bar,
                        cy + half, paint);
                return;
            }
            float triW = half * PLAY_TRI_RATIO;
            float tipX = cx + (glyph == DockOverlayMediaState.ICON_UNKNOWN
                    ? triW * UNKNOWN_SHIFT_RATIO : 0f);
            path.reset();
            path.moveTo(tipX, cy);
            path.lineTo(tipX - triW, cy - half);
            path.lineTo(tipX - triW, cy + half);
            path.close();
            canvas.drawPath(path, paint);
            if (glyph == DockOverlayMediaState.ICON_UNKNOWN) {
                // 合一形态：三角后面跟两根短竖条，表示「播放或暂停，系统没说」
                float gap = bar * PAUSE_GAP_RATIO;
                float barTop = cy - half * UNKNOWN_BAR_RATIO;
                float barBottom = cy + half * UNKNOWN_BAR_RATIO;
                float barX = tipX + gap;
                canvas.drawRect(barX, barTop, barX + bar, barBottom, paint);
                canvas.drawRect(barX + bar + gap, barTop, barX + bar + gap + bar,
                        barBottom, paint);
            }
        }
    }

    /** 双三角之间的细缝，相对竖条宽度。 */
    private static final float GAP_RATIO = 0.9f;
    /**
     * 图标相对可点区域边长的比例：0.52。
     *
     * <p>为什么是自绘常量而不是 dimen：`<item format="float" type="dimen">` 在 API 19 上
     * 被 {@code getDimension()} 读会抛 {@code Resources$NotFoundException}（本轮模拟器实测
     * 崩在取证页），而它本来也不是版面尺寸，是几何比例。
     *
     * <p>为什么留这么多白：三角与双竖条的包围盒不同，四周留白才能让三个键的视觉重心
     * 看起来一样高，也不会让相邻两键的图标挨在一起分不清。
     */
    private static final float ICON_RATIO = 0.52f;
    /** 三角宽度相对半径的比例：太尖在低分辨率屏上会糊。 */
    private static final float SKIP_TRI_RATIO = 0.72f;
    /** 播放三角的宽高比：略微收窄，视觉重心才落在正中。 */
    private static final float PLAY_TRI_RATIO = 0.86f;
    /** 暂停两根竖条之间的缝。 */
    private static final float PAUSE_GAP_RATIO = 1.1f;
    /** 竖条宽度相对图标边长的比例。 */
    private static final float BAR_RATIO = 0.16f;
    /** 合一形态里三角整体右移，给后面两根竖条腾位置。 */
    private static final float UNKNOWN_SHIFT_RATIO = 0.5f;
    /** 合一形态里两根竖条的高度比例（比三角矮一点，像「状态未知」的淡标记）。 */
    private static final float UNKNOWN_BAR_RATIO = 0.55f;
}
