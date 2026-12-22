package com.lykeke.launcher.navi;

/**
 * 导航快捷动作的 4 个语义（domain 层，纯 Java）。
 *
 * <p>纯领域枚举：不带 action 字符串、不带资源 id、不带图标。职责只有两件：
 * ①UI 构建 4 个入口时的<b>唯一清单</b>（顺序与数量只写一处）；
 * ②UI 层把 {@link NaviCommand} 映射到文案资源。
 * action 字符串的映射归 data 层（{@code data/EcarxNaviCommander}）。
 *
 * <p>声明顺序即界面顺序：回家 / 去公司 / 停止导航 / 导航静音。
 */
public enum NaviCommand {
    GO_HOME, GO_COMPANY, STOP_NAVI, TOGGLE_MUTE
}
