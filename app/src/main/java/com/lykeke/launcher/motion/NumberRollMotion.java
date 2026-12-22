package com.lykeke.launcher.motion;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 * 数值滚动换字（motion 层）：旧值向上滚出、新值从下滚入，纵向换字。
 *
 * <p><b>为什么画在叠层而不是挪 TextView</b>：TextView 自己的 {@code translationY}
 * 不受自身边界裁剪，往上挪就会压到相邻控件上；换成两个 TextView 又会改动布局层级。
 * 所以本类只做一件事：把<b>两行字</b>画进一层 {@link Drawable}，用叠层（overlay）盖在原控件上，
 * 裁剪范围就是控件自身的矩形——一行进、一行出，都在框里完成。</p>
 *
 * <p><b>终态文字一开始就写进去</b>：动画起手即 {@code setText(新值)}，让控件按最终宽度排版，
 * 滚动结束时不会再跳一次宽度；旧值只活在叠层里，靠裁剪滚出框外。</p>
 *
 * <p><b>本体文字靠改色隐藏，不靠 setText("")</b>：空文本会让 {@code wrap_content} 的
 * TextView 量成 0 高，布局当场塌掉。改文字颜色不动测量，也不影响控件背景。</p>
 *
 * <p><b>降级</b>：{@link MotionGate#canAnimate()} 为 false 时<b>直接 setText 终态</b>，
 * 不做任何位移；同值重复下发不播动画，免得状态轮询把数字抖成一片。</p>
 *
 * <p><b>不驻留</b>：动画结束、被打断、视图摘挂都会立刻摘掉叠层与监听、清掉标记。</p>
 */
public final class NumberRollMotion {

    /** 进度变化小于这个量就不重绘：省掉无效帧。 */
    private static final float PROGRESS_EPSILON = 0.002f;

    private NumberRollMotion() {
    }

    /**
     * 把 TextView 的文字滚到新值。
     *
     * @param tv      目标控件；为 null 时忽略
     * @param newText 新文字；null 按空串处理
     */
    public static void setValue(TextView tv, String newText) {
        if (tv == null) {
            return;
        }
        String target = newText == null ? "" : newText;
        Roll running = rollOf(tv);
        if (running != null) {
            if (running.target.equals(target)) {
                return;                     // 正滚向同一个值：不重播
            }
            running.finish();               // 目标变了：先落定上一段，不叠第二段
        }
        String current = textOf(tv);
        if (target.equals(current)) {
            return;                         // 同值：状态刷新不该让数字抖一下
        }
        if (!MotionGate.canAnimate() || tv.getWidth() <= 0 || tv.getHeight() <= 0) {
            tv.setText(target);             // 降级：直接落终态，不做任何位移
            return;
        }
        new Roll(tv, current, target).start();
    }

    /** 停掉该控件上的滚动并落定到目标值；重复调用安全。 */
    public static void cancel(TextView tv) {
        Roll running = tv == null ? null : rollOf(tv);
        if (running != null) {
            running.finish();
        }
    }

    private static Roll rollOf(TextView tv) {
        Object tag = tv.getTag(R.id.tag_motion_roll);
        return tag instanceof Roll ? (Roll) tag : null;
    }

    private static String textOf(TextView tv) {
        CharSequence text = tv.getText();
        return text == null ? "" : text.toString();
    }

    /** 一次滚动：一行出、一行进，结束即拆。 */
    private static final class Roll implements View.OnAttachStateChangeListener {

        private final TextView host;
        private final String target;
        private final ColorStateList textColors;
        private final RollDrawable painter;
        private ValueAnimator animator;
        private boolean finished;

        Roll(TextView host, String from, String target) {
            this.host = host;
            this.target = target;
            this.textColors = host.getTextColors();
            this.painter = new RollDrawable(host, from, target);
        }

        void start() {
            host.setText(target);                   // 先按最终宽度排版，结束时不再跳宽
            host.setTextColor(Color.TRANSPARENT);   // 本体让位给叠层，不动测量
            painter.setBounds(0, 0, host.getWidth(), host.getHeight());
            host.getOverlay().add(painter);
            host.addOnAttachStateChangeListener(this);
            host.setTag(R.id.tag_motion_roll, this);
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(MotionGate.scaleDuration(MotionSpec.DURATION_BASE_MS));
            a.setInterpolator(MotionEasing.standard());
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    if (!MotionGate.canAnimate() || host.getCurrentTextColor() != Color.TRANSPARENT) {
                        finish();               // 动画被关掉 / 期间被主题改色：立刻收口
                        return;
                    }
                    painter.setProgress((Float) animation.getAnimatedValue());
                }
            });
            a.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    finish();
                }
            });
            animator = a;
            a.start();
        }

        /** 收尾：停动画、摘叠层与监听、把本体文字色还原。重复调用无副作用。 */
        void finish() {
            if (finished) {
                return;                         // cancel 会回调 onAnimationEnd，防重入
            }
            finished = true;
            ValueAnimator a = animator;
            animator = null;
            if (a != null) {
                a.cancel();
            }
            host.getOverlay().remove(painter);
            host.removeOnAttachStateChangeListener(this);
            host.setTag(R.id.tag_motion_roll, null);
            if (host.getCurrentTextColor() == Color.TRANSPARENT) {
                host.setTextColor(textColors);  // 期间被主题改过色就不回退，交给主题
            }
            host.setText(target);
        }

        @Override
        public void onViewAttachedToWindow(View v) {
            // 无需处理：滚动只在 start 时起一次，重新挂载不续播
        }

        @Override
        public void onViewDetachedFromWindow(View v) {
            finish();                           // 页面销毁：落定文字，不留叠层
        }
    }

    /** 只画两行字的叠层：裁剪到控件矩形，进与出都在框内。 */
    private static final class RollDrawable extends Drawable {

        private final TextView host;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String from;
        private final String to;
        private final int ascent;
        private final int descent;
        private final Paint.Align align;
        private float progress;

        RollDrawable(TextView host, String from, String to) {
            this.host = host;
            this.from = from;
            this.to = to;
            paint.set(host.getPaint());
            paint.setStyle(Paint.Style.FILL);
            Paint.FontMetricsInt metrics = host.getPaint().getFontMetricsInt();
            ascent = metrics.top;
            descent = metrics.bottom;
            align = alignOf(viewGravity(host));
            paint.setTextAlign(align);
        }

        /**
         * 取 TextView 的 gravity。
         *
         * <p><b>为什么不直接调 {@code TextView#getGravity()}</b>：那个方法是
         * <b>API 24</b> 才加的。CS11 是 API 19，Dalvik 在方法解析期找不到它，
         * {@code check_api_level.py} 的符号表后一次扫出这里与 {@code HintBar}）。
         *
         * <p><b>19 上怎么办</b>：{@code TextView} 的 gravity 没有低版本读取 API，
         * 因此按「本工程实际用法」给一个稳定答案——文字对齐默认左、竖直居中
         * （见 {@code Align.LEFT} / {@link Gravity#CENTER_VERTICAL} 的默认组合）。
         * 24 起才真的读宿主的值，两边行为在常见用法下一致。
         *
         * @param host 宿主 TextView
         * @return gravity 位
         */
        private static int viewGravity(TextView host) {
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                return host.getGravity();
            }
            return Gravity.CENTER_VERTICAL;
        }

        /** 与 TextView 一致的文字对齐方式。 */
        private static Paint.Align alignOf(int gravity) {
            int horizontal = gravity & Gravity.HORIZONTAL_GRAVITY_MASK;
            if (horizontal == Gravity.CENTER_HORIZONTAL) {
                return Paint.Align.CENTER;
            }
            return horizontal == Gravity.RIGHT ? Paint.Align.RIGHT : Paint.Align.LEFT;
        }

        /** @param value 0..1 的滚动进度 */
        void setProgress(float value) {
            if (Math.abs(value - progress) < PROGRESS_EPSILON) {
                return;
            }
            progress = value;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            int width = host.getWidth();
            int height = host.getHeight();
            if (width <= 0 || height <= 0) {
                return;
            }
            float shift = progress * height;
            int save = canvas.save();
            canvas.clipRect(0, 0, width, height);
            canvas.drawText(from, anchorX(width), baseline(height) - shift, paint);           // 旧值上滚出
            canvas.drawText(to, anchorX(width), baseline(height) + height - shift, paint);    // 新值下滚入
            canvas.restoreToCount(save);
        }

        /** 与 TextView 一致的文字基线：竖直居中优先，否则按上内边距贴顶。 */
        private float baseline(int height) {
            int top = host.getPaddingTop();
            if ((viewGravity(host) & Gravity.CENTER_VERTICAL) == Gravity.CENTER_VERTICAL) {
                int bottom = height - host.getPaddingBottom();
                return (top + bottom - (descent - ascent)) / 2f - ascent;
            }
            return top - ascent;
        }

        /** 与 TextView 一致的水平落点。 */
        private float anchorX(int width) {
            if (align == Paint.Align.CENTER) {
                return width / 2f;
            }
            return align == Paint.Align.RIGHT ? width - host.getPaddingRight() : host.getPaddingLeft();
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
