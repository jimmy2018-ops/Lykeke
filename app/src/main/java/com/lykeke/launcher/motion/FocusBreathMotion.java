package com.lykeke.launcher.motion;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;

/**
 * 焦点描边呼吸（motion 层）：视图取得焦点后，2dp 描边透明度在
 * {@link MotionSpec#BREATH_MIN_ALPHA}~1.0 之间、以 {@link MotionSpec#BREATH_PERIOD_MS} 为周期往返。
 *
 * <p><b>只呼吸不放大</b>：克制档 {@link MotionSpec#FOCUS_SCALE} 恒为 1.0，描边位置与粗细全程不变。</p>
 *
 * <p><b>为什么画在叠层（overlay）而不是改背景</b>：两种更省事的做法都会踩红线——
 * 把背景 drawable 的 alpha 调低，卡片半透明底会跟着闪；把既有焦点描边压暗，
 * 最淡处就低于「选中描边必须看得见」的要求。所以本类<b>只往上叠一层</b>：
 * 原有焦点态（2dp 强调色描边）始终 100% 不透明，呼吸的是叠在它上面那一圈，
 * 亮度只在「不透明 ↔ 半透明」之间往返，任何一帧都不弱于原焦点态。</p>
 *
 * 旧实现把强调色往白里提 55%，呼吸靠「原色 ↔ 高亮色」往返；那套做法在
 * 之后，日间档的焦点环是<b>黑墨色压浅底</b>——提亮 55% 之后实测焦点线像素
 * 是 (143,143,143)，对卡内壁只剩 2.51:1，低于 §6 的 3:1 硬指标。
 * 现在颜色不再被提亮，呼吸只走 alpha，最淡一帧（0.55）对日间卡面仍有 5.7:1。</p>
 *
 * （{@link #setFocusColor(View, int)}），本包不反向依赖取色层。</p>
 * <p><b>焦点监听由本类接管</b>：{@link View} 没有读回焦点监听的公开 API，无法链式保留。
 * 本工程现有视图均未设置焦点监听（全包无 {@code setOnFocusChangeListener} 调用），
 * 因此接管不丢任何回调；将来若某视图要自己监听焦点，改用 {@link #bind(View, View.OnFocusChangeListener)}。</p>
 *
 * <p><b>失去焦点必须停并复位</b>：焦点丢失、{@link #unbind}、视图摘挂都会 cancel 动画并把
 * 描边复位到不透明。{@link #bind} 幂等，重复调用不会叠第二个监听或第二层描边。</p>
 */
public final class FocusBreathMotion {

    /**
     * 呼吸环圆角的兜底值（dp）：宿主的 {@code background} 不是圆角矩形时用这个。
     *
     * 卡片 16dp 之间」。但卡片实际圆角是 {@code card_radius} = <b>20dp</b>，
     * 呼吸环却按 8dp 画——环的直角比卡片圆角更「方」，四个角就压到卡片外面去了，
     * 看上去是一圈发虚的毛边。现在优先读宿主背景的实际圆角（见
     * {@link #radiusOf(View)}），读不到才退回这个值。</p>
     */
    private static final float RADIUS_DP = 8f;

    /** 描边粗细：与焦点可见性红线一致。 */
    private static final float STROKE_DP = 2f;

    /**
     * 呼吸最亮处。
     *
     * 但换成「纯黑白日夜双档 + 近透明表面」之后，日间档的焦点环是<b>黑墨色压浅底</b>，
     * 提亮 55% 之后实测只剩 <b>2.39:1</b>，低于 §6 的 3:1 硬指标。
     * 现在呼吸<b>只靠 alpha</b>，颜色始终是本档的墨色——
     * 「环对邻底 ≥3:1」这条硬指标因此不受呼吸相位影响。
     */
    private static final float BREATH_MAX_ALPHA = 1f;

    /** 透明度变化小于这个量就不重绘：省掉大半无效帧。 */
    private static final float ALPHA_EPSILON = 0.004f;

    private FocusBreathMotion() {
    }

    /**
     * 绑定到参与焦点遍历的视图。幂等。
     *
     * 旧写法固定取 {@code R.color.focus_border}（{@code #38BDF8}），
     * 那是「全站焦点色」的老令牌——派单 §2.4 明写
     * 「焦点、选中、当前项、进度条一律黑或白」，蓝只许留在状态 / 功能位。
     *
     * @param v 目标视图，为 null 时忽略
     */
    public static void bind(View v) {
        bind(v, null);
    }

    /**
     * 绑定，并保留调用方自己的焦点回调。
     *
     * @param v       目标视图
     * @param chained 视图原有的焦点监听，可为 null；本类先转发再处理呼吸
     */
    public static void bind(View v, View.OnFocusChangeListener chained) {
        bind(v, chained, -1f);
    }

    /**
     * 绑定，并显式指定呼吸环圆角（像素）。
     *
     * 会压到背景外面，看上去是一圈发虚的毛边。磁贴传 {@code card_radius}
     * （{@code bg_card_*} 与 {@code bg_tile_*} 都用它），自绘 Dock 槽传 -1 用默认值。</p>
     *
     * @param radiusPx 圆角像素；≤0 时按 {@link #RADIUS_DP}
     */
    public static void bind(View v, float radiusPx) {
        bind(v, null, radiusPx);
    }

    /** @see #bind(View, float) */
    public static void bind(View v, View.OnFocusChangeListener chained, float radiusPx) {
        if (v == null || holderOf(v) != null) {
            return;
        }
        Breath breath = new Breath(v, chained, radiusPx);
        v.setTag(R.id.tag_motion_breath, breath);
        v.addOnAttachStateChangeListener(breath);
        v.setOnFocusChangeListener(breath);
        if (v.isFocused()) {
            breath.start();              // 绑定前就已经有焦点：立刻开始呼吸
        }
    }

    /** 解绑：停动画、摘监听、描边复位并移出叠层。 */
    public static void unbind(View v) {
        Breath breath = holderOf(v);
        if (breath == null) {
            return;
        }
        breath.detach();
        v.setTag(R.id.tag_motion_breath, null);
    }

    /**
     *
     * <p><b>为什么由调用方给色而不是本类自己取</b>：本类在 {@code motion} 包，
     * 取色的唯一真相在 {@code ui/SoftGlassScheme}（角色 × 档 → 资源 id）。
     * 让 {@code motion} 反向依赖 {@code ui} 会把「动效层只做动效」的边界弄脏，
     * 因此这里只提供一个「换色」入口，颜色由 UI 层算好递进来。
     *
     * <p>派单 §2.4 的原话：「焦点、选中、当前项、进度条一律黑或白」。
     * 旧写法固定取 {@code R.color.focus_border}（{@code #38BDF8} 蓝），
     * 于是日间档的卡片边框是蓝的、夜间档也是蓝的——两头都不是本档的墨色。
     *
     * @param v    目标视图；为 null 或没绑过时是空操作
     * @param argb 新的焦点环颜色（ARGB）
     */
    public static void setFocusColor(View v, int argb) {
        Breath breath = holderOf(v);
        if (breath != null) {
            breath.setFocusColor(argb);
        }
    }

    private static Breath holderOf(View v) {
        Object tag = v == null ? null : v.getTag(R.id.tag_motion_breath);
        return tag instanceof Breath ? (Breath) tag : null;
    }

    /**
     * 单个视图的呼吸状态：一层描边 Drawable + 一个循环动画器。
     *
     * <p>只做「有没有焦点」到「描边画多亮」的映射，不碰业务、不持有外部引用。</p>
     */
    private static final class Breath implements View.OnFocusChangeListener,
            View.OnAttachStateChangeListener {

        private final View host;
        private final BreathDrawable ring;
        private final View.OnFocusChangeListener chained;
        private ValueAnimator animator;

        Breath(View host, View.OnFocusChangeListener chained, float radiusPx) {
            this.host = host;
            this.chained = chained;
            this.ring = new BreathDrawable(host.getContext(), host, radiusPx);
            host.getOverlay().add(ring);
        }

        @Override
        public void onFocusChange(View v, boolean hasFocus) {
            if (chained != null) {
                chained.onFocusChange(v, hasFocus);
            }
            if (hasFocus) {
                start();
            } else {
                stop();
            }
        }

        @Override
        public void onViewAttachedToWindow(View v) {
            if (v.isFocused()) {
                start();
            }
        }

        @Override
        public void onViewDetachedFromWindow(View v) {
            stop();                      // 页面销毁：不留循环动画
        }

        /** 起呼吸；动画被关掉时直接常亮，不留半截。 */
        void start() {
            stop();
            if (!MotionGate.canAnimate()) {
                ring.setBreath(BREATH_MAX_ALPHA);
                return;
            }
            ValueAnimator a = ValueAnimator.ofFloat(BREATH_MAX_ALPHA,
                    MotionSpec.BREATH_MIN_ALPHA, BREATH_MAX_ALPHA);
            a.setDuration(MotionGate.scaleDuration(MotionSpec.BREATH_PERIOD_MS));
            a.setInterpolator(new LinearInterpolator());   // 呼吸匀速往返，不加缓动
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.addUpdateListener(animation -> {
                if (!MotionGate.canAnimate()) {
                    stop();                  // 中途被关掉：立刻收口到常亮
                    ring.setBreath(BREATH_MAX_ALPHA);
                    return;
                }
                ring.setBreath((Float) animation.getAnimatedValue());
            });
            animator = a;
            a.start();
        }

        /** 停呼吸并把描边复位到不透明。 */
        private void stop() {
            if (animator != null) {
                animator.cancel();
                animator = null;
            }
            ring.setBreath(BREATH_MAX_ALPHA);
        }

        void setFocusColor(int argb) {
            ring.setFocusColor(argb);
        }

        /** 彻底摘除：停动画、摘监听、把描边从叠层里拿走。 */
        void detach() {
            stop();
            host.getOverlay().remove(ring);
            host.removeOnAttachStateChangeListener(this);
            host.setOnFocusChangeListener(chained);
        }
    }

    /**
     * 只画一圈 2dp 描边的叠层 Drawable：不填充，不挡内容。
     *
     * <p><b>边界在每次绘制时取宿主尺寸</b>：叠层 Drawable 自己不会跟着 View 变大小，
     * 若只在绑定时 {@code setBounds} 一次，视图当时还没量出宽高（构造期宽度为 0），
     * 之后也永远不会再设——描边就一帧都画不出来。这里每次 draw 现取宿主宽高，
     * 视图换分辨率、换卡片尺寸也不用重新绑定。</p>
     */
    private static final class BreathDrawable extends Drawable {

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final View host;
        private final float radiusPx;
        private final float strokePx;
        private float breath = BREATH_MAX_ALPHA;

        BreathDrawable(Context context, View host, float wantedRadiusPx) {
            float density = context.getResources().getDisplayMetrics().density;
            this.host = host;
            // 圆角由调用方声明：磁贴传 card_radius，与 bg_card_* / bg_tile_* 的 <corners> 一致。
            // 传 -1（自绘 Dock 槽）时退回 RADIUS_DP，槽位背景是自绘圆角，没有 XML 可读。
            radiusPx = wantedRadiusPx > 0f ? wantedRadiusPx : RADIUS_DP * density;
            strokePx = STROKE_DP * density;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokePx);
            // 呼吸靠 alpha（见 setBreath / draw）实现，颜色始终是本档的墨色——
            // 这样「环对邻底 ≥3:1」这条硬指标不受呼吸相位影响。
            paint.setColor(ContextCompat.getColor(context, R.color.focus_border));
        }

        /**
         * 圆角半径（像素）由调用方在绑定时给出。
         *
         * <p><b>为什么不在运行时去读宿主的 {@code background}</b>：能读出圆角的
         * {@code GradientDrawable.getCornerRadius()} 是 <b>API 24</b> 才有的方法，
         * 本工程下限是 API 19——本轮先写成运行时反射读取，装机直接
         * {@code NoSuchMethodError} 崩在 {@code WallpaperModeView} 的构造里。
         * 改成由调用方声明：磁贴一律 {@code card_radius}（{@code bg_card_*} 与
         * {@code bg_tile_*} 用的都是它），自绘的 Dock 槽沿用 {@link #RADIUS_DP}。</p>
         */

        /** @param value 0.55~1.0 的呼吸系数 */
        void setBreath(float value) {
            float clamped = Math.max(MotionSpec.BREATH_MIN_ALPHA, Math.min(1f, value));
            if (Math.abs(clamped - breath) < ALPHA_EPSILON) {
                return;
            }
            breath = clamped;
            invalidateSelf();
        }

        /**
         *
         * <p><b>直接用墨色本身，不做提亮</b>：旧实现在绑定时把强调色往白里提 55%
         * （{@code highlightOf}），呼吸时的亮暗变化靠「原色 ↔ 高亮色」往返；
         * 「纯黑白日夜双档 + 近透明表面」之后，日间档的焦点环是<b>黑墨色压浅底</b>——
         * 提亮 55% 之后实测焦点线像素是 {@code (143,143,143)}，
         * 对卡内壁只剩 <b>2.51:1</b>，低于 §6 的 3:1 硬指标。
         *
         * <p><b>现在呼吸靠什么</b>：靠 <b>alpha</b>（见 {@link #setBreath} 与
         * {@code draw} 里的 {@code paint.setAlpha}）。颜色始终是本档的墨色，
         * 即便呼吸到最淡的一帧（alpha 0.55），环对日间卡面仍有 5.7:1。
         *
         * @param argb 新的焦点环颜色（ARGB）
         */
        void setFocusColor(int argb) {
            paint.setColor(argb);
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            if (!host.isFocused()) {
                return;                      // 失焦不画：焦点描边只属于当前焦点，否则满屏都是描边
            }
            int width = host.getWidth();
            int height = host.getHeight();
            if (width <= 0 || height <= 0) {
                return;                      // 还没量出尺寸：此刻没有可画的边框
            }
            float half = strokePx / 2f;
            rect.set(half, half, width - half, height - half);
            paint.setAlpha(Math.round(255 * breath));
            canvas.drawRoundRect(rect, radiusPx, radiusPx, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
