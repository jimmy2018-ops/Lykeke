package com.lykeke.launcher.desktop;

import android.view.MotionEvent;

/**
 *
 * <p><b>为什么单独一个类</b>：{@link ModeSwipeContainer} 已经贴着单文件 500 行门槛，
 * 而三指判定本身是完整的一小件事——「够不够三指、滑够没滑够、这一笔还归不归三指」。
 * 把它搬出来，容器只留两行调用，这段逻辑也能被单独读。
 *
 * <p><b>不持有事件流</b>：只回答三个问题（{@link #isClaimed()}、{@link #track(MotionEvent)}、
 * {@link #end(MotionEvent)}），事件怎么吞、要不要给子视图补 CANCEL 仍归容器决定。
 *
 * <p><b>取点口径按实机表现定</b>：平台侧的三指判据取前三指纵坐标平均，
 * 这里取前三指<b>横</b>坐标平均。只认横向是因为平台那几个三指分支都读 {@code getY()}
 * 却用它翻横页（方向映射是偏的），用户实测是「三指横向滑」——按实测口径实现，
 * 观察记录见差距表 §5.1。
 */
final class ThreeFingerTracker {

    /** 本笔手势是否已由三指出口接管（接管后不再走单指跟手）。 */
    private boolean claimed;

    /** 是否已经报过一次动作：一笔手势只切一次投屏 / 只翻一页。 */
    private boolean fired;

    /** 出口回过 false：本笔不再尝试认领，等抬手后下一笔复位。 */
    private boolean declined;

    private int downX;

    /** 新一笔手势开始时调用：清掉上一笔的全部状态。 */
    void reset(int downX) {
        this.downX = downX;
        claimed = false;
        fired = false;
        declined = false;
    }

    /** 本笔手势是否已归三指。 */
    boolean isClaimed() {
        return claimed;
    }

    /**
     * 本笔三指手势是否已被出口明确拒绝（{@code onThreeFingerSwipe} 返 false）。
     *
     * <p>拒绝之后容器要把事件放行，且这条三指笔画<b>不能再滑进单指跟手</b>——
     * 否则「无通道」时用户看到 toast，页面却被三根手指推过去了。
     */
    boolean isDeclined() {
        return declined;
    }

    /**
     * 喂一次 POINTER_DOWN / MOVE，判断这一笔要不要归三指。
     *
     * <p>够三指就<b>先接管</b>（{@link #isClaimed()} 变 true），哪怕还没滑够——
     * 这样容器从第三指落下的那一帧起就能停止单指跟手，否则手会先被单指拖走半页。
     *
     * <p><b>接管 ≠ 认领</b>（复审 P1）：滑够 {@link TouchGestureRules#THREE_FINGER_SWIPE_MIN_PX}
     * 之后问一次出口 {@link ModeSwipeContainer.OnThreeFingerSwipeListener#onThreeFingerSwipe(int)}，
     * <b>它的返回值决定这一笔是否被认领</b>。出口说 false（本机没有仪表投屏通道）时立刻放弃：
     * {@link #isClaimed()} 回到 false、{@link #isDeclined()} 变 true，事件原样放行——
     * 否则「不认领」只是注释，用户看到 toast 说没有通道、手却被死死按住。
     *
     * <p>拒绝后本笔不再尝试：同一笔里第三指一直按着，反复回调只会把 toast 刷成一片。
     *
     * @param event  当前事件（{@code POINTER_DOWN} 或 {@code MOVE}）
     * @param target 动作出口；为 null 时不接管（事件照旧走单指路径）
     * @return 本笔手势是否已被三指出口认领（true = 容器应吞掉该事件）
     */
    boolean track(MotionEvent event, ModeSwipeContainer.OnThreeFingerSwipeListener target) {
        return track(event.getPointerCount(), Math.round(centerX(event) - downX), target);
    }

    /**
     * {@link #track(MotionEvent, ModeSwipeContainer.OnThreeFingerSwipeListener)} 的判定本体：
     * 只吃「指头数 + 位移」两个量，不碰 {@link MotionEvent}，因此能在 JVM 单测里直调。
     *
     * @param pointerCount 本帧指头数
     * @param dx           三指中心点相对按下点的横向位移（像素，可负）
     * @param target       动作出口；为 null 时不接管
     * @return 本笔手势是否已被三指出口认领
     */
    boolean track(int pointerCount, int dx,
                  ModeSwipeContainer.OnThreeFingerSwipeListener target) {
        if (target == null || declined
                || pointerCount < TouchGestureRules.THREE_FINGER_POINTERS) {
            return false;
        }
        if (fired) {
            return claimed;                 // 已认领并报过动作：后续 MOVE 只吞不重报
        }
        if (!TouchGestureRules.isPageSwipeDistance(dx)) {
            claimed = true;                 // 够三指先接管，等后续 MOVE 滑够阈值
            return true;
        }
        fired = true;
        if (!target.onThreeFingerSwipe(dx)) {
            claimed = false;                // 出口不认领：事件放行，本笔不再试
            declined = true;
            return false;
        }
        claimed = true;
        return true;
    }

    /** 抬手 / 取消时收尾：清掉接管与已触发标记，下一笔从头开始。 */
    void end() {
        claimed = false;
        fired = false;
    }

    /** 前三指横坐标的平均值；不足三指时退回第一指，不退化成 0。 */
    private static float centerX(MotionEvent event) {
        int count = Math.min(TouchGestureRules.THREE_FINGER_POINTERS, event.getPointerCount());
        if (count <= 0) {
            return event.getX();
        }
        float sum = 0f;
        for (int i = 0; i < count; i++) {
            sum += event.getX(i);
        }
        return sum / count;
    }
}
