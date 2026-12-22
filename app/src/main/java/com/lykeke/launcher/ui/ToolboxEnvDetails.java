package com.lykeke.launcher.ui;

import android.view.View;
import android.widget.Button;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么默认收起</b>：那 10 行是<b>开发期调试信息</b>（逐条列本机能力门），
 * 改前常驻在标题行之下，实测占首屏 <b>302px</b>——磁贴网格起点被推到 302px 处，
 * 首屏只放得下<b>两行</b>磁贴，28 块磁贴要滚 5 屏（用户要「天气」得先滚两屏）。
 * 收进二级入口后，网格起点回到标题行之下，首屏放得下 3~4 行磁贴。
 *
 * <p><b>信息一条不丢</b>：展开态那 10 行<b>逐条照旧列出来</b>，只是不占默认首屏。
 *
 * <p><b>为什么按钮文案随状态翻</b>：收起时写「环境明细」（点它会展开），
 * 展开时写「收起明细」——状态自己看得见，不靠猜。
 *
 * <p><b>为什么这一枚是真按钮</b>：摘要那一行（{@code tvEnv}）是裸 TextView，
 * <b>不获焦</b>，无触摸屏车机上按不到——所以另立一枚可获焦的按钮，
 * 方向键能走到它、确认键能按它。
 *
 * <p><b>分层</b>：只 import {@code android.view.*} / {@code android.widget.*} 与本包，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
public final class ToolboxEnvDetails {

    /** 明细容器：收起时整块 GONE。 */
    private final View details;

    /** 展开 / 收起按钮：文案随状态翻。 */
    private final Button toggle;

    private ToolboxEnvDetails(View details, Button toggle) {
        this.details = details;
        this.toggle = toggle;
    }

    /**
     * 把「环境探测明细」那一块接上开关。
     *
     * <p><b>装配期调用一次</b>：明细默认收起（布局里就是 {@code visibility="gone"}），
     * 按钮文案写「环境明细」。之后每按一次按钮翻一次。
     *
     * @param root 页面根（通常是 {@code activity_main.xml} 的内容根）
     * @return 接好了返回 true；控件缺席返回 false（不抛异常——页面可能被裁掉）
     */
    public static boolean bind(View root) {
        if (root == null) {
            return false;
        }
        View details = root.findViewById(R.id.ll_toolbox_env_details);
        Button toggle = root.findViewById(R.id.btn_toolbox_env);
        if (details == null || toggle == null) {
            return false;
        }
        final ToolboxEnvDetails host = new ToolboxEnvDetails(details, toggle);
        toggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.toggle();
            }
        });
        host.applyLabel(false);
        return true;
    }

    /** 翻一次：收起 ↔ 展开。 */
    void toggle() {
        boolean expand = details.getVisibility() != View.VISIBLE;
        details.setVisibility(expand ? View.VISIBLE : View.GONE);
        applyLabel(expand);
    }

    /**
     * 按钮文案随状态翻。
     *
     * @param expanded 现在的状态是不是「已展开」
     */
    private void applyLabel(boolean expanded) {
        toggle.setText(expanded ? R.string.toolbox_env_collapse : R.string.toolbox_env_expand);
    }
}
