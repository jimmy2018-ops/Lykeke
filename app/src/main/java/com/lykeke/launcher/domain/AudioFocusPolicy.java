package com.lykeke.launcher.domain;

import com.lykeke.launcher.cloud.CloudPlaySource;

/**
 * 切源之后焦点该怎么补（业务领域层，纯函数，零 {@code android.*}）。
 *
 * <p><b>要回答的那个坑</b>：三档来源里本机 / 云盘都由本工程自己的播放内核出声，
 * 收音机由车机自己的模块出声。切源时两件事必须同时成立：
 * <ol>
 *   <li>旧主人在切换动作里<b>放手</b>——否则导航说了话也拿不到声音；</li>
 *   <li>新主人切完之后<b>重新占住</b>——否则「已经切到收音机了但焦点还空着」，
 *       下一次导航直接把我们的收音机压成静音而没人通知我们。</li>
 * </ol>
 * 第 ② 条是最容易漏的：本机 / 云盘的焦点由起播路径 {@code play()} 顺带申请，
 * 而<b>收音机完全没有起播这一步</b>，不显式申请就永远是空的。
 *
 * <p><b>为什么不写在播放器里</b>：这条判断只用来源枚举，不含 Android 对象，
 * 放这里才能在 JVM 上把三档之间每一种切法逐一钉死（见 {@code AudioFocusPolicyTest}）。
 */
public final class AudioFocusPolicy {

    /** 切完之后不用额外动作：这一档的起播路径会顺带申请焦点。 */
    public static final int KEEP = 0;

    /**
     * 切完之后必须<b>显式</b>重新申请：这一档没有「起播」这一步能顺带把焦点要回来。
     */
    public static final int REACQUIRE = 1;

    private AudioFocusPolicy() {
    }

    /**
     * 从 {@code from} 切到 {@code to} 之后，焦点要怎么补。
     *
     * @param from 当前来源；null 视为「还没开始」
     * @param to   目标来源；null 返回 {@link #KEEP}（没有目标，不该占声道）
     * @return {@link #KEEP} 或 {@link #REACQUIRE}
     */
    public static int afterSwitch(CloudPlaySource from, CloudPlaySource to) {
        if (to == null) {
            return KEEP;
        }
        // 收音机没有起播步骤：切过去就得把焦点要回来，否则这一档永远空着
        if (to == CloudPlaySource.RADIO) {
            return REACQUIRE;
        }
        // 本机 / 云盘：起播时 play() 会申请，不必在这里再抢一次
        return KEEP;
    }
}
