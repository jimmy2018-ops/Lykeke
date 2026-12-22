package com.lykeke.launcher.floatball;

import android.content.Context;
import android.view.View;
import android.widget.Toast;

import com.lykeke.launcher.data.GlobalActionBridge;
import com.lykeke.launcher.desktop.QuickActions;
import com.lykeke.launcher.keepalive.AndroidKeepAlivePlatform;

/**
 *
 * <hr>
 * <p><b>为什么从 {@code FloatBallService} 抽出来</b>：那个服务加完三路回桌面之后顶到
 * 504 行（纯代码行口径），越过单文件 500 行门槛。而「回桌面走哪条路」本来就是一段
 * 完整、独立、可单独阅读的判定——判定住在 {@link ReturnBallPolicy}（纯函数，可单测），
 * 执行收在这里，服务只剩一行 {@code HomeAction.bind(this, id)}。
 *
 * <p><b>三条路</b>（顺序即优先级，全部由 {@link ReturnBallPolicy#returnHomePath} 决定）：
 * <ol>
 *   <li>无障碍服务在 → {@code performGlobalAction(HOME)}（最可靠，任何应用在前台都能回）；</li>
 *   <li>本应用是默认桌面 → {@code startActivity(桌面 Intent)}（<b>不需要任何授权</b>）；</li>
 *   <li>都不通 → 一句说清「去哪开」的话，<b>不留死点击</b>。</li>
 * </ol>
 *
 * <p><b>为什么先收菜单再发动作</b>：动作要落到菜单底下的那个窗口上，悬浮窗还占着焦点时
 * 发出去等于把 HOME 打给自己。延迟量由服务侧的 {@code NAV_DISPATCH_DELAY_MS} 管，
 * 本类通过 {@link Host} 转交，不自己写一个数。
 *
 * <p><b>分层</b>：只碰 {@code View} / {@code Toast} 与两份既有出口
 * （{@link GlobalActionBridge} / {@link QuickActions}），不落盘、不判版本。
 */
final class HomeAction {

    /** 服务侧提供的两个出口：收菜单 + 延后发全局动作。 */
    interface Host {

        /** 收起悬浮球菜单（动作必须落在菜单底下的窗口上）。 */
        void collapseMenu();

        /**
         * 延后一个窗口事务周期再发全局动作。
         *
         * @param action {@link GlobalActionBridge#ACTION_HOME}
         */
        void dispatchNavLater(int action);

        /**
         *
         * <p>这是「不许把人困在别人的应用里」的最后一道兜底：没有它，
         * {@link ExitFallbackPolicy#STEP_OPEN_SETTINGS} 就只是一句话，不是一条路。
         */
        void openAccessibilitySettings();
    }

    private HomeAction() {
    }

    /**
     * 把「回桌面」接到某个菜单项上。
     *
     * @param host   宿主（服务）
     * @param root   菜单根视图，用于 {@code findViewById}；null 时零动作
     * @param itemId 菜单项 id
     */
    static void bind(final Host host, View root, int itemId) {
        if (host == null || root == null) {
            return;
        }
        View item = root.findViewById(itemId);
        if (item == null) {
            return;
        }
        final Context context = root.getContext();
        item.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                run(host, context);
            }
        });
    }

    /**
     * 执行一次回桌面（点击与「方向键确认」两条入口共用）。
     *
     * 过去无障碍没开、本应用又不是默认桌面时，这里只 Toast 一句
     * 「回桌面要开一次无障碍服务，或在系统设置里把本应用设为默认桌面」——
     * <b>车主被困在别人的应用里，看到这句话却没有任何按钮能按</b>。
     * 现在这一档走 {@link ExitFallbackPolicy#STEP_OPEN_SETTINGS}，
     * 提示语与跳转一起给（跳转在 {@link Host#openAccessibilitySettings()}）。
     *
     * @param host    宿主；null 时零动作
     * @param context 取 Toast 与桌面 Intent 用；null 时只做前两步判定
     */
    static void run(Host host, Context context) {
        boolean ready = GlobalActionBridge.isAvailable();
        int step = ExitFallbackPolicy.nextStep(ready, isDefaultHome(context));
        if (step == ExitFallbackPolicy.STEP_GLOBAL_ACTION) {
            host.collapseMenu();
            host.dispatchNavLater(GlobalActionBridge.ACTION_HOME);
            return;
        }
        if (step == ExitFallbackPolicy.STEP_HOME_INTENT) {
            host.collapseMenu();
            QuickActions.goHome(context);
            return;
        }
        if (context != null) {
            // 先讲清「按下面按钮去开」与「也能边缘滑动」，再说跳转，顺序不能反：
            // 直接跳设置页会盖住 Toast，车主不知道为什么突然换页了
            Toast.makeText(context, ReturnBallPolicy.unavailableHint(step),
                    Toast.LENGTH_LONG).show();
        }
        host.openAccessibilitySettings();
    }

    /**
     * 本应用是不是默认桌面。
     *
     * <p><b>为什么复用保活那条判定而不是另写一份</b>：{@link AndroidKeepAlivePlatform}
     * 的 {@code isBootAutostartAvailable()} 就是「解析 HOME 得到的包名是不是自己」，
     * 与差距表 #155 用的是同一条事实。两处各写一遍必然有一处先腐烂。
     *
     * @param context 任意 Context；null 或查询失败返回 false（按「不是」处理，走第三条路）
     */
    static boolean isDefaultHome(Context context) {
        if (context == null) {
            return false;
        }
        try {
            return new AndroidKeepAlivePlatform(context).isBootAutostartAvailable();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
