package com.lykeke.launcher.files;

import android.app.Activity;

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
 * 改后与桌面卡片、与 Dock 是同一块玻璃。
 *
 * <p><b>「为什么用系统 {@code AlertDialog}」那条老注释已经作废</b>——
 * 它当初的理由是「系统 {@code setItems(...)} 出来的选项天然可获焦，
 * 不需要自己钉 {@code nextFocus}」。
 * 可获焦的行、焦点落在第一行，上下键在行间走——
 * <b>焦点链不是「系统给的」，是本工程自己钉的</b>，钉在玻璃浮层那一处。
 *
 * <p><b>两条安全口径一条没动</b>：
 * <ol>
 *   <li><b>取消永远在左边</b>：删除不可逆，取消必须是默认焦点
 *       （{@code GlassDialog} 把左按钮排在前面，并把焦点落在它身上）；</li>
 *   <li><b>BACK 等同取消</b>（{@code GlassDialog} 自己处理）。</li>
 * </ol>
 */
public final class FileBrowserDialogs implements FileBrowserPage.Dialogs {

    private final Activity host;

    /**
     * @param host 宿主 Activity；null 时所有弹窗退化为「不弹、也不执行」
     *             （宁可不删，也不要在没有宿主的情况下盲删）
     */
    public FileBrowserDialogs(Activity host) {
        this.host = host;
    }

    @Override
    public void confirmDelete(String message, final Runnable onYes) {
        if (host == null) {
            return;
        }
        // 系统对话框是系统窗口、实色底，与桌面卡片 / Dock 的玻璃材质无关。
        //
        // **「取消是默认焦点」这条口径一条没动**：`GlassDialog` 把安全的那一枚放在左边，
        // 并且展开时就把焦点落在它身上（`GlassDialog#show` 的 `requestFocusFromTouch`），
        // 与原先 `setNegativeButton` 先挂的语义一致。
        new GlassDialog(host).show(
                host.getString(R.string.file_browser_confirm_delete_title),
                message == null ? "" : message,
                host.getString(R.string.file_browser_confirm_cancel),
                host.getString(R.string.file_browser_confirm_ok),
                new Runnable() {
                    @Override
                    public void run() {
                        if (onYes != null) {
                            onYes.run();
                        }
                    }
                });
    }

    @Override
    public void showActions(String title, List<String> items, final FileBrowserPage.Pick onPick) {
        if (host == null || items == null || items.isEmpty()) {
            return;
        }
        // 系统选择表是系统窗口、实色底，与桌面卡片 / Dock 的玻璃材质无关。
        //
        // **焦点链自己钉**：每一行是一个可获焦的行，方向键上下走，
        // 焦点落在第一行——与系统 `setItems` 的行为一致（`GlassDialog#showItems`）。
        //
        // **取消那一行在选项表里**（`DesktopContextActions` 的最后一项就是「取消」），
        // 与系统 `setItems` + `setNegativeButton` 那版的观感一致：
        // 一列选项，末尾是取消，**不再另加一枚取消按钮**。
        List<CharSequence> labels = new ArrayList<CharSequence>(items);
        new GlassDialog(host).showItems(
                title == null ? "" : title,
                labels,
                new GlassDialog.ItemPick() {
                    @Override
                    public void onItemPicked(int index) {
                        if (onPick != null) {
                            onPick.onPick(index);
                        }
                    }
                },
                false);
    }
}
