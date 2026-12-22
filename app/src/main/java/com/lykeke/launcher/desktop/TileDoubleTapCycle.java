package com.lykeke.launcher.desktop;

import android.view.MotionEvent;

/**
 *
 * <p><b>它要解决的问题</b>：换大小只有「长按确认键」一条路时，触摸屏用户等于没有入口。
 * 双击某块磁贴 → 换大小（见 {@link DesignerSizeBadge#cycle}）。
 * 位置改成直接拖到某一格，比双击循环三档精确得多。
 *
 * <p><b>为什么选双击，不加按钮</b>：用户明确说过「布局设置不应该靠按钮」，
 * 所以不做悬浮的「大小 / 位置」小按钮；触摸长按又和已有的<b>按下即起拖</b>抢同一个手势窗口
 * （按住不放时无法区分「我要长按」和「我要拖」）。双击是触摸屏上「对某个对象做一次动作」
 * 的通用语义，且与拖动天然不冲突：拖动要求位移越过系统 slop，双击要求两次位移都不越过它。
 *
 * <p><b>不跟拖动打架的三条硬规则</b>：
 * <ol>
 *   <li>本轮手势一旦升级为拖动（{@code dragging}），抬起一律不算点击，直接清空连击链；</li>
 *   <li>两下必须落在<b>同一块磁贴</b>上，点两块不同的卡不会被误判成双击；</li>
 *   <li>点在空白上按下时会清链——空白不是可双击的对象。</li>
 * </ol>
 *
 * <p><b>切一次就清链</b>：双击触发后立刻把连击链清空，所以「连按三下」只切一档、
 * 不会变成两档——用户看到的动作永远与手指一一对应。
 *
 * <p>本类不碰 View、不碰控制器、不读存储，时间与命中下标都由宿主喂进来，
 * 因此能在纯 JVM 单测里把连击窗口与打断条件逐条跑一遍（{@code TileDoubleTapCycleTest}）。
 */
final class TileDoubleTapCycle {

    /**
     * 两下之间算「双击」的最大间隔（毫秒）。
     *
     * <p>取 400 而不是系统的 300：车机触摸屏普遍比手机滞涩，手指按下到抬起本身就慢，
     * 300ms 会让「我觉得我双击了」被判成两下单击。同一量级、略宽一档，不多不少。
     */
    static final long DOUBLE_TAP_MS = 400L;

    /** 「没有命中 / 没有上一响」的哨兵。 */
    private static final int NONE = -1;

    /** 本轮按下命中的磁贴下标；{@link #NONE} 表示点在空白上。 */
    private int downIndex = NONE;

    /** 上一次「单击抬起」发生在哪块磁贴上。 */
    private int lastIndex = NONE;

    /** 上一次「单击抬起」的时间戳；{@link #NONE} 表示链是空的。 */
    private long lastUpTime = NONE;

    /**
     * 喂一个动作，由宿主在 {@code onTouchEvent} 里逐帧调用。
     *
     * @param actionMasked 动作码（{@link MotionEvent#getActionMasked()}）
     * @param eventTime    事件时间（{@link MotionEvent#getEventTime()}）
     * @param hitIndex     本轮按下命中的磁贴下标；没命中传 -1（空白）
     * @param dragging     本轮手势在抬起之前是否已经升级为拖动
     * @return true 表示「这一下抬起构成一次双击」
     */
    boolean onAction(int actionMasked, long eventTime, int hitIndex, boolean dragging) {
        switch (actionMasked) {
            case MotionEvent.ACTION_DOWN:
                downIndex = hitIndex;
                if (hitIndex < 0) {
                    clear();                 // 按到空白：链上那半次作废
                }
                return false;
            case MotionEvent.ACTION_UP:
                return up(eventTime, dragging);
            case MotionEvent.ACTION_CANCEL:
                clear();
                return false;
            default:
                return false;                // 移动不算点击，也不推动连击链
        }
    }

    /** 抬起：不拖动、命中同一块卡、且在双击窗口内，才算双击。 */
    private boolean up(long eventTime, boolean dragging) {
        int hit = downIndex;
        downIndex = NONE;
        if (dragging) {
            clear();                         // 拖过：这一下不是点击，链作废
            return false;
        }
        return hit >= 0 && upOnCard(eventTime, hit);
    }

    /** 抬起在卡片上：与上一次点同一块卡的时间差决定是否双击。 */
    private boolean upOnCard(long eventTime, int hit) {
        boolean doubleTap = lastUpTime != NONE && hit == lastIndex
                && eventTime - lastUpTime <= DOUBLE_TAP_MS;
        if (doubleTap) {
            clear();                         // 触发即清链：连按三下只切一档
            return true;
        }
        lastIndex = hit;
        lastUpTime = eventTime;
        return false;
    }

    /** 清空连击链（下一次按下重新计数）。 */
    void clear() {
        downIndex = NONE;
        lastIndex = NONE;
        lastUpTime = NONE;
    }
}
