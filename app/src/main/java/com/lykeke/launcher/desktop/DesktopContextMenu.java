package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.GlassDialog;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * （{@link GlassDialog}）。
 *
 * <p><b>为什么换</b>：系统对话框是<b>系统窗口</b>，底是系统主题画的实色板，
 * 跟本工程的玻璃材质没有关系——屏幕上会同时出现「玻璃卡片 / 玻璃页面 / 实色系统板」
 * 三种东西（{@code ui/GlassDialog} 类注释里写的就是这条）。
 *
 * <p><b>「为什么用系统 {@link AlertDialog}」那条老注释已经作废</b>——
 * 它当初的理由是「条目列表<b>天生可聚焦</b>，方向键上下移动、确认键执行，
 * 三条无障碍路径都不用自己接」。
 * 可获焦的行、焦点落在第一行，上下键在行间走——
 * <b>焦点链不是「系统给的」，是本工程自己钉的</b>，钉在玻璃浮层那一处。
 *
 * <p><b>职责边界</b>：只弹窗、只把选中项翻译成 {@link OnDesktopContextAction} 的一次回调；
 * 不判「编辑态能不能进」、不落盘、不碰任何业务状态。条目口径见 {@link DesktopContextActions}。
 *
 * <p>与 {@code AppActionMenu} 的分工：那份是「应用条目」的长按菜单（卸载 / 应用信息 / 重命名），
 * 这份是「桌面空白处」的长按菜单（编辑布局 / 更换壁纸 / 桌面设置），两者不共用条目表。
 */
final class DesktopContextMenu {

    /** 菜单动作出口：只报选中了哪一项，动作由宿主接。 */
    interface OnDesktopContextAction {
        /**
         * @param action 取值 {@link DesktopContextActions#ACTION_EDIT_LAYOUT} 等常量
         */
        void onDesktopContextAction(int action);
    }

    private final Activity activity;
    private final OnDesktopContextAction listener;

    /** 当前弹出的菜单窗口；null 表示没开着。 */
    private GlassDialog dialog;

    /**
     * @param activity 宿主桌面（取 Context 与文案）
     * @param listener 动作出口，传 null 时菜单只关不派发
     */
    DesktopContextMenu(Activity activity, OnDesktopContextAction listener) {
        this.activity = activity;
        this.listener = listener;
    }

    /**
     * 弹出菜单；已开着就先收起再重弹（连按长按不会叠出两个窗口）。
     *
     * <p>标题用本工程自拟的「桌面」，与快捷菜单的「桌面功能」同族但不是同一句。
     */
    void show() {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        dismiss();
        List<CharSequence> labels = new ArrayList<CharSequence>();
        String[] texts = labels();
        for (int i = 0; i < texts.length; i++) {
            labels.add(texts[i]);
        }
        GlassDialog glass = new GlassDialog(activity);
        glass.showItems(activity.getString(R.string.ctx_menu_title), labels,
                new GlassDialog.ItemPick() {
                    @Override
                    public void onItemPicked(int index) {
                        dispatch(DesktopContextActions.actionOf(index));
                    }
                },
                // 取消那一项在选项表里（`DesktopContextActions` 的最后一项），
                // 与系统 `setItems` 那版一样**不再另加一枚取消按钮**。
                false);
        dialog = glass;
    }

    /** 菜单文案：按条目表逐项取，越界由表自己兜（不会出现空行）。 */
    private String[] labels() {
        String[] out = new String[DesktopContextActions.count()];
        for (int i = 0; i < out.length; i++) {
            out[i] = activity.getString(DesktopContextActions.labelResAt(i));
        }
        return out;
    }

    /** 先收菜单再派发：菜单留着会挡住随后打开的编辑覆盖层 / 壁纸页 / 工具箱。 */
    private void dispatch(int action) {
        dismiss();
        if (listener != null && action != DesktopContextActions.ACTION_NONE) {
            listener.onDesktopContextAction(action);
        }
    }

    /** 收起菜单（重复调用无副作用；桌面销毁前也必须调，避免窗口泄漏）。 */
    void dismiss() {
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
    }

    /** 菜单此刻是否开着（返回钮显隐与 BACK 层清单要用）。 */
    boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }
}
