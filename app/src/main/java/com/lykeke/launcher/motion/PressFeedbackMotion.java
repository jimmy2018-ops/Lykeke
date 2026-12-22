package com.lykeke.launcher.motion;

import android.view.MotionEvent;
import android.view.View;

import com.lykeke.launcher.R;

/**
 * 按压反馈（motion 层）：按下缩到 {@link MotionSpec#PRESS_SCALE}，抬起回 1.0。
 *
 * <p><b>一次性，不占状态</b>：只改 {@code scaleX/scaleY}，不动 alpha、不动位置，
 * 因此与焦点描边、卡片入场这些「改别的属性」的动效互不覆盖。</p>
 *
 * <p><b>三态都要收口</b>：DOWN 缩、UP 回、CANCEL 也回。CANCEL 是真会发生的
 * （被父容器抢走、多指、来电打断），漏了它卡片就永远停在 0.97。</p>
 *
 * <p><b>不抢事件</b>：监听器一律返回 false，点击、长按、拖拽、焦点遍历全部照旧。
 * 视图原本已有 {@code OnTouchListener}（例如浮动小卡的拖拽）时用
 * {@link #attach(View, View.OnTouchListener)} 串起来，不覆盖原监听。</p>
 *
 * <p><b>降级</b>：{@link MotionGate#canAnimate()} 为 false 时按下不缩、抬起复位，
 * 视觉上就是没有这个动效。</p>
 */
public final class PressFeedbackMotion {

    /** 按下与抬起共用的时长。 */
    private static final int DURATION_MS = MotionSpec.DURATION_FAST_MS;

    private PressFeedbackMotion() {
    }

    /**
     * 把按压反馈挂到视图上（幂等）。视图此前没有触摸监听时用这个。
     *
     * @param v 目标视图，为 null 时忽略
     */
    public static void attach(View v) {
        //
        // 本方法底下是 setOnTouchListener(press) —— 整条换掉。天气卡在
        // WeatherCardView.wireDetailButton() 里用 CardPressFeedback.attach(this, myListener)
        // 串了一层「记下 ACTION_DOWN 时刻」的监听，之后 WallpaperModeView 建
        // TileMotionWiring 时又调本方法，那一层就被顶没：pressedAt 永远是 0，
        // elapsedRealtime()-0 恒大于长按时长，整卡点击被判成「按住很久」而永久吞掉。
        // 这里显式取回它，让卡片自己的监听照旧收到事件。
        attach(v, com.lykeke.launcher.ui.CardPressFeedback.listenerOf(v));
    }

    /**
     * 把按压反馈挂到视图上，并保留视图原有的触摸监听。
     *
     * @param v       目标视图，为 null 时忽略
     * @param chained 原有触摸监听，可为 null；本类先转发再处理缩放
     */
    public static void attach(View v, View.OnTouchListener chained) {
        if (v == null) {
            return;
        }
        Object tag = v.getTag(R.id.tag_motion_press);
        if (tag instanceof Press) {
            ((Press) tag).chained = chained;   // 已挂过：只更新被转发的那一层，不叠第二个监听
            return;
        }
        Press press = new Press(v, chained);
        v.setTag(R.id.tag_motion_press, press);
        v.addOnAttachStateChangeListener(press);
        v.setOnTouchListener(press);
    }

    /** 解绑：复位尺寸、摘监听。 */
    public static void unbind(View v) {
        Object tag = v == null ? null : v.getTag(R.id.tag_motion_press);
        if (!(tag instanceof Press)) {
            return;
        }
        Press press = (Press) tag;
        press.detach();
        v.setTag(R.id.tag_motion_press, null);
    }

    /** 按下：缩到 {@link MotionSpec#PRESS_SCALE}。 */
    public static void down(View v) {
        if (v == null) {
            return;
        }
        if (!MotionGate.canAnimate()) {
            reset(v);
            return;
        }
        v.setPivotX(v.getWidth() / 2f);
        v.setPivotY(v.getHeight() / 2f);
        animateTo(v, MotionSpec.PRESS_SCALE);
    }

    /** 抬起 / 取消：回到 1.0。 */
    public static void up(View v) {
        if (v == null) {
            return;
        }
        if (!MotionGate.canAnimate()) {
            reset(v);
            return;
        }
        animateTo(v, 1f);
    }

    /** 立即复位到原尺寸：降级路径、取消与视图摘挂共用。 */
    public static void reset(View v) {
        if (v == null) {
            return;
        }
        v.animate().cancel();
        v.setScaleX(1f);
        v.setScaleY(1f);
    }

    private static void animateTo(View v, float scale) {
        v.animate().cancel();
        v.animate().scaleX(scale).scaleY(scale)
                .setDuration(MotionGate.scaleDuration(DURATION_MS))
                .setInterpolator(MotionEasing.standard())
                .start();
    }

    /** 单个视图的按压状态：旁听三态，并转发给原有监听。 */
    private static final class Press implements View.OnTouchListener, View.OnAttachStateChangeListener {

        private final View host;
        private View.OnTouchListener chained;

        Press(View host, View.OnTouchListener chained) {
            this.host = host;
            this.chained = chained;
        }

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down(v);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    up(v);
                    break;
                default:
                    break;
            }
            return chained != null && chained.onTouch(v, event);
        }

        @Override
        public void onViewAttachedToWindow(View v) {
            reset(v);                    // 重新挂载时先归位，避免继承上一次的缩放
        }

        @Override
        public void onViewDetachedFromWindow(View v) {
            reset(v);                    // 页面销毁：不留半缩的视图
        }

        void detach() {
            reset(host);
            host.removeOnAttachStateChangeListener(this);
            host.setOnTouchListener(chained);
        }
    }
}
