package com.lykeke.launcher.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.motion.MotionEasing;
import com.lykeke.launcher.motion.MotionGate;
import com.lykeke.launcher.motion.MotionSpec;

/**
 * 卡片按压反馈（UI 表现层）：五张核心卡片共用的一处实现。
 *
 * <p><b>为什么单独抽出来</b>：天气 / 胎压 / 车辆 / 音乐 / 空调面板各自挂一份触摸监听，
 * 五份实现里迟早在「抬起没复位」「长按误触发」这类边角上分叉。
 * 这里只回答一个问题：<b>按下去这一下，卡片上要出现什么</b>。</p>
 *
 * <p><b>两档实现，一套观感</b>：</p>
 * <ul>
 *   <li><b>API 21+</b>：挂 {@link RippleDrawable}，颜色取既有令牌 {@code accent_blue}
 *       （不新造颜色），水波纹从按下的坐标扩散。</li>
 *   <li><b>API 19~20</b>：挂一块强调色矩形，按下时透明度拉起来、抬起时用
 *       {@link ValueAnimator} 在 {@link MotionSpec#DURATION_FAST_MS} 内淡回 0——
 *       「点击时颜色闪烁」，与 21+ 的水波纹同一个强调色、同一个时长。</li>
 * </ul>
 *
 * <p><b>为什么用 {@link View#getOverlay()} 而不是 foreground / 再加一层 View</b>：
 * {@code View#setForeground} 是 API 23 才有的；再套一层 View 会改
 * {@code view_*_card.xml} 的层级与焦点遍历顺序。Overlay 是平台给「画在内容之上、
 * 不参与布局、不参与焦点」的那层画布（API 18+），正好是本需求。
 * 它的绘制由宿主视图的 invalidate 驱动，不额外起一个独立的动画循环。</p>
 *
 * <p><b>不抢事件</b>：监听器一律返回 {@code false}，点击、长按、拖拽、方向键遍历全部照旧。
 * 卡片自己已有触摸监听（天气卡用来区分「点」与「长按」）时，走
 * {@link #attach(View, View.OnTouchListener)} 串起来，不覆盖原监听。</p>
 *
 * <p><b>降级</b>：{@link MotionGate#canAnimate()} 为 false 时抬起不做淡出动画，
 * 当场清零——系统关了动画就不该看到残影。</p>
 */
public final class CardPressFeedback {

    /** 反馈层的标识：同一个视图只挂一次。 */
    private static final int TAG = R.id.tag_card_press;

    /** 19~20 档按下时的最大不透明度（0~255）。0x38 ≈ 22%，压在浅玻璃与深玻璃上都看得见。 */
    private static final int FLASH_ALPHA = 0x38;

    private CardPressFeedback() {
    }

    /**
     * 把按压反馈挂到卡片上（幂等）；卡片此前没有触摸监听时用这个。
     *
     * @param card 卡片视图，为 null 时忽略
     */
    public static void attach(View card) {
        attach(card, null);
    }

    /**
     * 把按压反馈挂到卡片上，并保留卡片原有的触摸监听。
     *
     * @param card    卡片视图，为 null 时忽略
     * @param chained 原有触摸监听，可为 null；本类先处理反馈再转发
     */
    public static void attach(View card, View.OnTouchListener chained) {
        if (card == null) {
            return;
        }
        Object existing = card.getTag(TAG);
        if (existing instanceof Press) {
            ((Press) existing).chained = chained;   // 已挂过：只换被转发的那一层，不叠第二个监听
            return;
        }
        Press press = new Press(card, chained);
        card.setTag(TAG, press);
        card.setOnTouchListener(press);
    }

    /**
     * 本类挂在 {@code card} 上的触摸监听；没挂过时为 null。
     *
     * 那个方法会把 {@code setOnTouchListener} 整个换掉，于是卡片上靠
     * {@code CardPressFeedback.attach(card, myListener)} 串起来的监听就被抹掉了
     * （天气卡因此收不到 ACTION_DOWN，{@code pressedAt} 永远是 0，整卡点击被长按判据吞掉）。
     * 有这一句，后挂的按压反馈能把本类的监听接回 {@code chained} 上，而不是顶掉它。</p>
     */
    public static View.OnTouchListener listenerOf(View card) {
        if (card == null) {
            return null;
        }
        Object existing = card.getTag(TAG);
        return existing instanceof Press ? (Press) existing : null;
    }

    /**
     * 分档规则：该用哪一种按下态内容。
     *
     * <p>抽成静态判断，是为了让「19~20 走闪烁、21+ 走水波纹」这条规则只有一处，
     * 也方便单测直接钉住边界值。</p>
     *
     * 原来两处调用点直接读 {@code Build.VERSION.SDK_INT}，与
     * {@code 项目约定.md} §4「UI 层禁止 import android.os.Build」冲突。
     * 现在改由 {@link #currentSdk()} 从能力门取——那个数字全工程只有一个真相源
     * （{@code CapabilityGate} 启动时读一次并缓存），本类的分档判定一个字未动。</p>
     *
     * @param sdkInt 目标机的 API 级别
     * @return true 表示该用 {@link RippleDrawable}
     */
    public static boolean useRipple(int sdkInt) {
        return sdkInt >= MIN_RIPPLE_SDK;
    }

    /**
     * {@code RippleDrawable} 的起始系统版本（21）。
     *
     * <p>写常量而不是 {@code Build.VERSION_CODES.LOLLIPOP}：那个字段来自
     * {@code android.os.Build}，引用它就等于把 {@code Build} 又请回本类。
     * 这个数字与 AOSP 的 {@code LOLLIPOP} 逐值相同，由
     * {@code CardRenderCacheTest#rippleBoundaryIsExactlyApi21} 钉着边界。
     */
    private static final int MIN_RIPPLE_SDK = 21;

    /** 当前系统版本：问能力门，不在 UI 层读 {@code Build}。 */
    private static int currentSdk() {
        return EffectiveGate.get().sdkInt();
    }

    /** 造一块按下态内容：21+ 水波纹，19~20 可淡出的强调色矩形。 */
    private static OverlayLayer createFeedback(View card, int color) {
        if (useRipple(currentSdk())) {
            return new OverlayLayer(card, Ripple.create(color));
        }
        GradientDrawable flash = new GradientDrawable();
        flash.setShape(GradientDrawable.RECTANGLE);
        flash.setColor(color);
        flash.setCornerRadius(card.getResources().getDimension(R.dimen.card_radius));
        flash.setAlpha(0);
        return new OverlayLayer(card, flash);
    }

    /**
     * API 21 才有的水波纹这一档，关进一个只在 21+ 才加载的独立类。
     *
     * `new RippleDrawable(...)` 直接写在 {@link #createFeedback} 里。API 19 的 Dalvik
     * 在<b>类校验期</b>就会解析 {@code createFeedback} 的方法体，于是开机即打印
     * {@code Could not find class 'android.graphics.drawable.RippleDrawable',
     * referenced from method ...CardPressFeedback.createFeedback}（{@code Press.down} 同）。
     * 关进嵌套类之后，19 上 {@link Ripple} 连装载都不会发生，与
     * {@code data/PackageArchiveProbe.Api28} 同一口径。
     *
     * <p><b>方法签名的返回类型也必须是 {@link Drawable}</b>（这一条是实测踩出来的）：
     * 第一版写成 {@code static RippleDrawable create(int)}，看起来已经把构造关进嵌套类了，
     * 但调用方 {@code createFeedback} 的字节码里仍然带着 {@code RippleDrawable} 这个
     * <b>返回类型</b>，19 的校验器照样要解析它，结果是更糟的
     * {@code java.lang.VerifyError: com/lykeke/launcher/ui/CardPressFeedback}——整个卡片
     * 视图类的校验直接失败，音乐卡一 inflate 就崩（比原来的警告严重得多）。
     * 把返回值降成 {@link Drawable} 之后，主类的常量池里一个高版本类型都不剩。
     */
    @android.annotation.TargetApi(android.os.Build.VERSION_CODES.LOLLIPOP)
    private static final class Ripple {

        private Ripple() {
        }

        /** 造一块水波纹（API 21+）；对外只暴露 {@link Drawable}，不把 21+ 类型漏给主类。 */
        static Drawable create(int color) {
            return new RippleDrawable(ColorStateList.valueOf(color), null, null);
        }

        /** 水波纹从按下的坐标扩散（API 21+）。 */
        static void hotspot(Drawable ripple, float x, float y) {
            ((RippleDrawable) ripple).setHotspot(x, y);
        }
    }

    /**
     * Overlay 层：每帧把 bounds 对齐到宿主尺寸再交给真正的按下态内容画。
     *
     * <p><b>为什么必须包这一层</b>：{@link View#getOverlay()} 收进去的 drawable，
     * 平台不保证在每帧绘制前重设 bounds——卡片尺寸随版式变化（磁贴形态、分档、旋转），
     * 尺寸一变按下高亮就停在旧尺寸上。这里在 {@code draw()} 里取一次宿主宽高，
     * 是唯一能保证「高亮永远铺满当前卡片」的做法，也不依赖任何 API 级别差异。</p>
     */
    private static final class OverlayLayer extends Drawable {

        private final View host;
        private final Drawable inner;

        OverlayLayer(View host, Drawable inner) {
            this.host = host;
            this.inner = inner;
            inner.setCallback(new CallbackBridge(host));
        }

        @Override
        public void draw(Canvas canvas) {
            inner.setBounds(0, 0, host.getWidth(), host.getHeight());
            inner.draw(canvas);
        }

        @Override
        public void setAlpha(int alpha) {
            inner.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            inner.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return inner.getOpacity();
        }

        @Override
        public boolean setState(int[] stateSet) {
            return inner.setState(stateSet);
        }

        @Override
        public boolean isStateful() {
            return inner.isStateful();
        }
    }

    /** 内层 drawable 的回调桥：状态一变就请宿主重绘（水波纹起落要靠它）。 */
    private static final class CallbackBridge implements Drawable.Callback {

        private final View host;

        CallbackBridge(View host) {
            this.host = host;
        }

        @Override
        public void invalidateDrawable(Drawable who) {
            host.invalidate();
        }

        @Override
        public void scheduleDrawable(Drawable who, Runnable what, long when) {
            host.postDelayed(what, Math.max(0L, when - SystemClock.uptimeMillis()));
        }

        @Override
        public void unscheduleDrawable(Drawable who, Runnable what) {
            host.removeCallbacks(what);
        }
    }

    /** 单个卡片的按压状态：旁听三态，并把事件转发给卡片原有的监听。 */
    private static final class Press implements View.OnTouchListener {

        private final View host;
        private final Drawable layer;
        private final Drawable inner;

        /**
         * 本张卡走的是不是水波纹档。
         *
         * <p><b>为什么记一个布尔，而不是每次 {@code inner instanceof RippleDrawable}</b>
         * 原来的写法在<b>每一次按下与抬起</b>都要执行一次针对它的 {@code instanceof}，
         * 触点本身就落在 API 19 的触摸热路径上。改成构造期就由
         * {@link #useRipple(int)} 定好这一位之后，触摸路径上一个高版本类型都不出现。
         *
         * <p>语义完全等价：{@code createFeedback} 只有两条分支，走水波纹分支时
         * {@code inner} 必然是 {@link RippleDrawable}，走闪烁分支时必然不是——
         * 判定在构造期做一次比在每次触摸时重新问一遍更准，也更省。
         */
        private final boolean ripple;

        private View.OnTouchListener chained;

        /** 19~20 档的淡出动画：每张卡一个，反复按不重新分配。 */
        private ValueAnimator flash;

        Press(View host, View.OnTouchListener chained) {
            this.host = host;
            this.chained = chained;
            this.ripple = useRipple(currentSdk());
            OverlayLayer overlay = createFeedback(host,
                    host.getResources().getColor(R.color.accent_blue));
            this.layer = overlay;
            this.inner = overlay.inner;
            host.getOverlay().add(layer);          // API 18+：画在内容之上，不参与布局与焦点
        }

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down(event.getX(), event.getY());
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    up();
                    break;
                default:
                    break;
            }
            return chained != null && chained.onTouch(v, event);
        }

        private void down(float x, float y) {
            if (ripple) {
                Ripple.hotspot(inner, x, y);                 // 水波纹从按下的位置扩散（API 21+）
                inner.setState(PRESSED_STATE);
                host.invalidate();
                return;
            }
            cancelFlash();
            inner.setAlpha(FLASH_ALPHA);
            host.invalidate();
        }

        private void up() {
            if (ripple) {
                inner.setState(EMPTY_STATE);
                host.invalidate();
                return;
            }
            if (!MotionGate.canAnimate()) {
                cancelFlash();
                inner.setAlpha(0);
                host.invalidate();
                return;
            }
            fadeOut();
        }

        /**
         * 19~20 档的淡出：一个 {@link ValueAnimator} 从当前透明度走到 0。
         *
         * <p>复用同一实例：同一张卡连点十次不该留下十个正在跑的动画。
         * 时长与曲线都从 {@code motion} 层取，与全站其余动效同一档。</p>
         */
        private void fadeOut() {
            cancelFlash();
            ValueAnimator animator = ValueAnimator.ofInt(inner.getAlpha(), 0);
            animator.setDuration(MotionGate.scaleDuration(MotionSpec.DURATION_FAST_MS));
            animator.setInterpolator(MotionEasing.standard());
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    inner.setAlpha((Integer) animation.getAnimatedValue());
                    host.invalidate();
                }
            });
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    inner.setAlpha(0);
                    host.invalidate();
                }
            });
            flash = animator;
            animator.start();
        }

        private void cancelFlash() {
            if (flash != null) {
                flash.cancel();
                flash = null;
            }
        }
    }

    /** 按下态的 state 集合（与平台 {@code View.PRESSED_STATE_SET} 等价，避免反射私有常量）。 */
    private static final int[] PRESSED_STATE = {android.R.attr.state_pressed};
    /** 空 state 集合：水波纹据此回弹。 */
    private static final int[] EMPTY_STATE = new int[0];
}
