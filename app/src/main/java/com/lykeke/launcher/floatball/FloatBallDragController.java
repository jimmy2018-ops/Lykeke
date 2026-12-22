package com.lykeke.launcher.floatball;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * 气泡「拖动 / 点击」分流（UI 表现层，只管触摸语义）。
 *
 * <p><b>为什么需要它</b>：气泡原来只有一个 {@code OnClickListener}，窗口位置写死在右上角，
 * 用户挪不动它。加上拖动之后最怕的是<b>一拖就误触菜单</b>——手指刚压下去、还没决定要拖，
 * 抬起就弹菜单，等于每拖一次都先开一次菜单。</p>
 *
 * <p><b>怎么分流</b>：按下时只记起点，<b>什么都不做</b>；移动量越过
 * {@link ViewConfiguration#getScaledTouchSlop()} 才升级为拖动，之后的移动只挪窗口；
 * 抬起时若从未越过阈值才算点击。阈值取系统值，不写魔数——不同密度屏的手感
 * 由系统统一给定，本类只认它。</p>
 *
 * <p><b>拖动期间不回调点击</b>：一旦升级为拖动，{@link View#performClick()} 在这一轮手势里
 * 永不被调用；反过来，只按下就抬起（抖动小于 slop）也不会挪动窗口一个像素。</p>
 *
 * <p><b>为什么捕获后还调 {@link View#performClick()}</b>：直接吃掉落起的 {@code ACTION_UP}
 * 会绕过视图的无障碍点击事件；明确调一次才能让 TalkBack 与方向键确认键的语义都不变。</p>
 */
final class FloatBallDragController implements View.OnTouchListener {

    /**
     * 宿主回调：位置从哪来、往哪去，全部交回给宿主。
     *
     * <p>{@link #originX()} / {@link #originY()} 每轮手势开始时各问一次，
     * 而不是让宿主记一个「按下时的位置」——窗口会被本类不断挪动，
     * 缓存值一旦漏更新，下一次拖动就会跳一大段。</p>
     */
    interface Listener {

        /** @return 当下窗口左上角 x（屏幕坐标） */
        int originX();

        /** @return 当下窗口左上角 y（屏幕坐标） */
        int originY();

        /**
         * 手指把气泡拖到了新位置。
         *
         * @param x 目标窗口左上角 x（相对屏幕，未经夹取；由宿主夹过边界后写窗口）
         * @param y 目标窗口左上角 y
         */
        void onDrag(int x, int y);

        /** 拖动结束；宿主把最终位置落盘，并按当前屏幕重夹一次。 */
        void onDragFinished();

        /**
         *
         * <p>本回调之后这一轮手势<b>不再算点击</b>，{@link View#performClick()} 不会被调用——
         * 否则「长按切外观」会顺手把菜单也弹出来，两件事撞在一起。
         */
        void onLongPress();
    }

    /** 长按阈值（毫秒），取系统值，不写死数字。 */
    private final int longPressTimeout;
    /** 已排期但还没跑的长按任务；抬起 / 起拖 / 取消都要摘掉。 */
    private final Runnable longPressTask;
    /** 本轮手势是否已经触发过长按（触发后抬手不算点击）。 */
    private boolean longPressed;

    /** 系统判定「算拖动」的最小位移，随屏幕密度缩放。 */
    private final int touchSlop;
    /** 接收触摸的气泡视图；只用来调 {@code performClick()} 与取消按压态。 */
    private final View target;
    private final Listener listener;

    /** 按下点（屏幕坐标）。 */
    private float downRawX;
    private float downRawY;
    /** 按下时窗口左上角。 */
    private int originX;
    private int originY;
    /** 本轮手势是否已升级为拖动。 */
    private boolean dragging;

    /**
     * @param target   接收触摸的气泡视图
     * @param slop     系统触摸阈值（像素）
     * @param listener 分流结果回调
     */
    FloatBallDragController(View target, int slop, Listener listener) {
        this.target = target;
        this.touchSlop = Math.max(0, slop);
        this.listener = listener;
        this.longPressTimeout = longPressTimeoutOf(target);
        this.longPressTask = new Runnable() {
            @Override
            public void run() {
                onLongPressFired();
            }
        };
    }

    /**
     * 取系统触摸阈值。
     *
     * <p>单独一个静态方法而不是让宿主自己写 {@code ViewConfiguration.get(c).getScaledTouchSlop()}：
     * 阈值是全工程唯一口径，别处再写一遍就会出现两套手感。</p>
     *
     * @param target 任意视图（用它自己的 Context 取配置）
     * @return 像素阈值；视图为空时返回 0（退化成「一动就算拖」）
     */
    static int touchSlopOf(View target) {
        if (target == null || target.getContext() == null) {
            return 0;
        }
        return ViewConfiguration.get(target.getContext()).getScaledTouchSlop();
    }

    /**
     * 取系统长按阈值（毫秒）。
     *
     * <p>与 {@link #touchSlopOf} 同理：阈值跟随厂商 ROM，不写魔数。
     * 视图为空时返回 {@code 0}，表示<b>不排期长按</b>（本类自己不猜一个数）。
     *
     * @param target 任意视图
     * @return 毫秒阈值；取不到返回 0
     */
    static int longPressTimeoutOf(View target) {
        if (target == null || target.getContext() == null) {
            return 0;
        }
        return ViewConfiguration.getLongPressTimeout();
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                beginDrag(event);
                return true;
            case MotionEvent.ACTION_MOVE:
                return moveDrag(event);
            case MotionEvent.ACTION_UP:
                return finishDrag();
            case MotionEvent.ACTION_CANCEL:
                // 被系统打断（来电、切换窗口）：不当作点击，长按也不再排期
                cancelPendingLongPress();
                if (dragging) {
                    endDrag();
                }
                dragging = false;
                setTargetPressed(false);
                return true;
            default:
                return false;
        }
    }

    /** 按下：只记起点，不移动、不判定，并排一个长按任务。 */
    private void beginDrag(MotionEvent event) {
        downRawX = event.getRawX();
        downRawY = event.getRawY();
        originX = listener.originX();
        originY = listener.originY();
        dragging = false;
        longPressed = false;
        // 本类吃掉了 ACTION_DOWN，View.onTouchEvent 就不会跑，视图自己永远不会进按压态。
        // 车机上「按下去没反应」等于让人怀疑点空了，所以这里由本类补上按压态：
        setTargetPressed(true);
        scheduleLongPress();
    }

    /** 移动：越过阈值才升级为拖动，之后每次移动都把窗口跟到手指下。 */
    private boolean moveDrag(MotionEvent event) {
        float dx = event.getRawX() - downRawX;
        float dy = event.getRawY() - downRawY;
        if (!dragging && !FloatBallGeometry.passedSlop(dx, dy, touchSlop)) {
            // 还在抖动范围内：既不挪窗口，也还没到「这次是点击」的结论
            return true;
        }
        // 一旦开始拖，这一轮就不再是长按
        cancelPendingLongPress();
        dragging = true;
        listener.onDrag(Math.round(originX + dx), Math.round(originY + dy));
        if (target != null) {
            target.setPressed(false);   // 拖动中不显示按压态，否则看着像一直按着
        }
        return true;
    }

    /** 抬起：拖过就收尾，长按触发过就什么都不做，否则才算点击。 */
    private boolean finishDrag() {
        boolean wasDragging = dragging;
        boolean wasLongPress = longPressed;
        dragging = false;
        cancelPendingLongPress();
        setTargetPressed(false);
        if (wasDragging) {
            endDrag();
            return true;
        }
        if (!wasLongPress && target != null) {
            // 长按触发过就不算点击：否则「长按切外观」会顺手把菜单也弹出来
            target.performClick();
        }
        return true;
    }

    /** 拖动收尾：交给宿主落盘并重夹。 */
    private void endDrag() {
        listener.onDragFinished();
    }


    /**
     * 排一个长按任务。
     *
     * <p>用 {@code View#postDelayed} 而不是自己起 Timer：视图被销毁时队列随之撤掉，
     * 不会留下一个在窗口消失后还回调的线程。
     */
    private void scheduleLongPress() {
        if (longPressTimeout <= 0 || target == null) {
            return;     // 取不到系统阈值就当「本机不支持长按」，不猜数字
        }
        target.postDelayed(longPressTask, longPressTimeout);
    }

    /** 摘掉还没跑的长按任务（抬起 / 起拖 / 取消三处都要调）。 */
    private void cancelPendingLongPress() {
        if (target != null) {
            target.removeCallbacks(longPressTask);
        }
    }

    /** 长按到点了：标记已触发并上报；之后抬手不再算点击。 */
    private void onLongPressFired() {
        if (dragging) {
            return;     // 已经在拖，长按作废
        }
        longPressed = true;
        setTargetPressed(false);
        listener.onLongPress();
    }

    /**
     * 切换按压态（null 安全）。
     *
     * <p>由本类代管的原因见 {@link #beginDrag}：{@code OnTouchListener} 吃掉 DOWN 之后，
     * {@code View.onTouchEvent} 里那段「按 DOWN 设 pressed、按 UP/CANCEL 清 pressed」不再执行。
     */
    private void setTargetPressed(boolean pressed) {
        if (target != null && target.isPressed() != pressed) {
            target.setPressed(pressed);
        }
    }
}
