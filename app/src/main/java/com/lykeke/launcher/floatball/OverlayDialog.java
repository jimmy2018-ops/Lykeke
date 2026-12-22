package com.lykeke.launcher.floatball;

import android.app.Dialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.OverlayWindowType;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PagePanelStyle;

/**
 *
 * <hr>
 * <p><b>它替掉了哪份重复</b>：{@link OverlayWindowAppPicker}（选应用）与
 * {@link OverlayWidgetPicker}（选小部件）是两条不同的清单，但「怎么把一个
 * {@code Dialog} 挂成悬浮层」这件事<b>逐字相同</b>——同一块深色玻璃底、
 * 同一套窗口参数、同一条「必须改成覆盖层类型否则 BadTokenException」的理由。
 * {@code domain/OverlayWindowType} 时定的口径：一处判定、多处引用）。
 *
 * <p><b>为什么类型必须改</b>：{@code Dialog} 窗口默认是 {@code TYPE_APPLICATION}，
 * 那是挂在 <b>Activity token</b> 上的类型；本弹层的 Context 是 Service，
 * 没有 Activity token，不改类型在多数 ROM 上直接
 * {@code BadTokenException: token null is not for an application}。
 *
 * <p><b>不新增资源</b>：底取既有 {@code bg_drawer_panel}，内边距取调用方给的 dp。
 */
final class OverlayDialog {

    /** 外壳内边距（dp）：与 {@link OverlayWindowAppPicker} 原来那份一致。 */
    private static final int SHELL_PADDING_DP = 8;

    private OverlayDialog() {
    }

    /**
     * 造一个悬浮层弹窗（还没 show）。
     *
     * @param context   任意 Context（生产环境是悬浮球服务）；null 时返回 null
     * @param page      页面内容，不得为 null
     * @param widthDp   弹层宽（dp）
     * @param heightDp  弹层高（dp）
     * @return 已装好外壳与窗口参数的 Dialog；{@code context} 或 {@code page} 为 null 时返回 null
     */
    static Dialog create(Context context, View page, int widthDp, int heightDp) {
        if (context == null || page == null) {
            return null;
        }
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(shell(context, page));
        dialog.setCancelable(true);
        applyWindow(context, dialog.getWindow(), widthDp, heightDp);
        return dialog;
    }

    /** 外壳：既有深色玻璃底 + 固定内边距，弹层不铺满整屏。 */
    private static View shell(Context context, View page) {
        FrameLayout shell = new FrameLayout(context);
        int pad = dp(context, SHELL_PADDING_DP);
        shell.setPadding(pad, pad, pad, pad);
        // 那是「玻璃三层」但**底是恒深的** `drawer_bg`（#F2131824，alpha 95%），
        // **不分日夜档**，而且**没有模糊底、没有折射**（只有一层纯色 + 顶高光 + 发丝边）。
        // 读作「一块贴在别人画面上的深色塑料板」——
        // 正是界面规范.md §12B.4 点名的「硬玻璃」。
        //
        // 身份是「浮层 / 面板」（§12B.1 第二行）：悬浮弹层，底下是别的应用 / 导航画面，
        // 因此走 `applyOpaqueGlassPanel`——**不透明规范底 + 玻璃三层**
        // （边缘折射 / 高光 / 厚度）+ 1dp 发丝边。
        // 可读性由规范底保证，玻璃感由那三层承担。
        //
        // **为什么铺在外壳而不是内容页上**：内容页（选应用 / 选小部件）自己走
        // `PageGlassBinder` 铺整页玻璃（那一层是近透明的），
        // 外壳这层是**面板底**——两层各管各的：外壳挡住底下的画面，
        // 内容页那层负责透出外壳的底。
        PagePanelStyle.applyOpaqueGlassPanel(shell, PageNightMode.isNight());
        shell.addView(page, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return shell;
    }

    /** 窗口参数：类型走唯一出处，尺寸按 dp 写死，位置居中。 */
    private static void applyWindow(Context context, Window window, int widthDp, int heightDp) {
        if (window == null) {
            return;
        }
        window.setType(OverlayWindowType.ofCurrent());
        window.setLayout(dp(context, widthDp), dp(context, heightDp));
        window.setGravity(Gravity.CENTER);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    }

    /** dp → 像素。 */
    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
