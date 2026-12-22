package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么需要一个「画空」的槽位</b>：底栏槽位固定 4 个，用户可能想让某两格中间空出来
 * 一块（比如三格内容 + 一格留白）。没有这个类型时，他只能把一个动作槽摆在那里，
 * 结果底栏多一个能按的按钮。空位让「这里就是要空着」变成一条可落盘的选择。
 *
 * <p><b>不可获焦、不可点</b>：空位没有任何语义，方向键停在这里只会让人以为卡住。
 * 重排模式仍能换掉它（那由容器按下标操作完成，不需要本视图获焦）。
 *
 * <p><b>透明不是颜色</b>：{@code Color.TRANSPARENT} 是平台常量（全零 ARGB），
 * 没有「调色」这一说，因此不单立色板令牌，也不进 {@code colors.xml}。
 */
public class DockEmptySlot extends View {

    public DockEmptySlot(Context context) {
        this(context, null);
    }

    public DockEmptySlot(Context context, AttributeSet attrs) {
        super(context, attrs);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setClickable(false);
        setBackgroundColor(android.graphics.Color.TRANSPARENT);
        // 读屏仍要能说出「这里是个空位」，否则四个槽位读起来会少一格
        setContentDescription(context.getString(R.string.dock_slot_empty_spoken));
    }
}
