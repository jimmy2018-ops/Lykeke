package com.lykeke.launcher.motion;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.view.View;

/**
 * 卡片错峰入场（motion 层）：淡入 + 向上浮 6dp，同屏卡片依次排开。
 *
 * <p><b>错峰只靠延迟</b>：第 {@code index} 张的起始延迟 = {@code index * }{@link MotionSpec#STAGGER_MS}，
 * 时长与曲线全一致——三张卡看起来是「一个接一个浮上来」，不是各自乱跑。</p>
 *
 * <p><b>只播一次由调用方决定</b>：本类没有「播过了」的全局状态。桌面首次进入才播、
 * 切模式回来不重播，这条判定属于页面生命周期，不属于动效层（动效层不留状态）。</p>
 *
 * <p><b>降级</b>：{@link MotionGate#canAnimate()} 为 false，或卡片宽高还没量出来时，
 * 一律直接落终态：alpha=1、translationY=0，卡片当场全亮。</p>
 *
 * 置成 alpha=0。若那时卡片还没被测量（装配期 / 首帧之前），这个 0 会落在<b>首帧录制
 * 之前</b>，而 alpha 的后续回写走的是硬件加速的属性路径——只改 RenderNode，不重录父级
 * 显示列表。冷启动一旦踩中这个次序，内容列就停在「状态全对、屏幕全空」的坏态里
 * （API 19 / 22 实测如此）。尺寸没量出来就没有「浮上来」这回事，本来也不该播。</p>
 */
public final class CardEnterMotion {

    private CardEnterMotion() {
    }

    /**
     * 播一张卡的入场。
     *
     * @param card  目标卡片；为 null 时忽略
     * @param index 同屏顺序（0 起），决定错峰延迟
     */
    public static void play(View card, int index) {
        if (card == null) {
            return;
        }
        if (!shouldPlay(card.getWidth(), card.getHeight(), MotionGate.canAnimate())) {
            finish(card);
            return;
        }
        final int lift = Math.round(MotionSpec.LIFT_DP * card.getResources()
                .getDisplayMetrics().density);
        card.setAlpha(0f);
        card.setTranslationY(lift);
        ObjectAnimator a = ObjectAnimator.ofPropertyValuesHolder(card,
                android.animation.PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f),
                android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, lift, 0f));
        a.setDuration(MotionGate.scaleDuration(MotionSpec.DURATION_BASE_MS));
        a.setStartDelay(Math.max(0, index) * MotionGate.scaleDuration(MotionSpec.STAGGER_MS));
        a.setInterpolator(MotionEasing.standard());
        a.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                finish(card);              // 正常结束与被打断都归位，不留半透明卡片
            }
        });
        a.start();
    }

    /**
     * 这一张该不该播动画。
     *
     * <p><b>只在尺寸量出来之后才播</b>：宽或高为 0 说明卡片还没布局（或已不可见），
     * 此时没有可看的位移，置 alpha=0 只会留下一张看不见的卡。动效被关闭时同理，
     * 直接落终态。</p>
     *
     * @param width   卡片当前宽度（像素）
     * @param height  卡片当前高度（像素）
     * @param animate {@link MotionGate#canAnimate()} 的结果
     * @return true 表示可以播淡入上浮
     */
    static boolean shouldPlay(int width, int height, boolean animate) {
        return animate && width > 0 && height > 0;
    }

    /**
     * 落终态：全亮、回到原位。
     *
     * 写它们只更新 RenderNode，<b>不</b>重录父级的显示列表。若这些值在首帧录制前后被改过，
     * 父级显示列表里留着的仍是旧值，屏幕上就永远看不到卡片——UI 树读出来却一切正常。
     * 显式 invalidate 沿父链标记脏区，逼 ViewRootImpl 重录一次。</p>
     */
    private static void finish(View card) {
        card.setAlpha(1f);
        card.setTranslationY(0f);
        card.invalidate();
    }
}
