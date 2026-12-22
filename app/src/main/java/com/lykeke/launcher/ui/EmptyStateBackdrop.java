package com.lykeke.launcher.ui;

/**
 * UI 表现层，零 Android import）。
 *
 * 把空态格的底压到了 <b>95%</b> 白 / 黑。结果实拍量到那一格内部是
 * {@code (243,243,244)} —— <b>几乎纯白，壁纸一点没透出来</b>；
 * 而它正上方同 x 的壁纸是 {@code (47,64,58)} 这种深绿灰。
 * 一块白板贴在壁纸上，与同屏那些真玻璃卡片（胎压 / 天气 / Dock）
 * 完全不是同一种材质。
 *
 * <p><b>口径回到规范</b>：{@code 界面规范.md} §7「alpha 上限表」对
 * <b>快捷方式空态格</b>写的是 {@code sg_main_glass_day/night} + {@code 0x1A}（10%），
 * 于是代码 95% 与规范 10% 差着 9.5 倍。本类现在与规范逐字对齐。
 *
 * <p><b>那「字压自己的底」怎么办</b>：底薄到 10% 之后，这一格的可读性
 * 它改走全工程既有的另一条路：<b>文字色按实测底亮度选</b>
 * （{@link CardBackdropOpacity} 合成卡面亮度 → {@code daynight/InkOnBackdrop}
 * 在黑字 / 白字里取对比度高的那个），与桌面时钟、卡片主文字同一条链。
 * 于是「壁纸透得出来」与「字读得清」两件事各归各的判据，
 * 不再用「把玻璃加厚到不透」去换可读性。
 *
 * <p><b>为什么纯函数</b>：判据是「这一格该用多厚的底」，与 Android 无关，
 * 因此能在 JVM 单测里直接跑（见 {@code ui/EmptyStateBackdropTest}）。
 * 颜色由调用方从色板令牌取好后递进来。
 */
public final class EmptyStateBackdrop {

    /**
     * 日间档空态底的不透明度：{@code 0x1A}（10.2%），
     * 取自 {@code 界面规范.md} §7 alpha 上限表「快捷方式空态格」那一行（<b>硬上限</b>）。
     *
     * <p>与 {@link CardBackdropOpacity#ALPHA_PLAIN}（桌面卡片 / Dock / 小部件壳）
     * <b>同一个值</b>：空态格与它们压在同一张壁纸上，是<b>同一种玻璃</b>，
     * 底厚没有理由比卡片更厚。
     */
    public static final int DAY_ALPHA = 0x1A;

    /**
     * 夜间档空态底的不透明度：同样是 {@code 0x1A}（10.2%）。
     *
     * <p>两档同值不是偷懒：§7 那张表里 {@code sg_main_glass_day} 与
     * {@code sg_main_glass_night} 的 alpha 都是 {@code 0x1A}，
     * 差别只在 RGB（白 / 黑）。底的「厚」由档统一，色相由令牌给。
     */
    public static final int NIGHT_ALPHA = 0x1A;

    private EmptyStateBackdrop() {
    }

    /**
     * 空态提示格的底不透明度（按档）。
     *
     * @param night true 表示夜间档
     * @return 底不透明度（0~255）
     */
    public static int alphaFor(boolean night) {
        return night ? NIGHT_ALPHA : DAY_ALPHA;
    }

    /**
     * 空态提示的底色（按档）：日间白、夜间黑。
     *
     * <p>与 {@link GlassArea#MAIN} 那一档是<b>同一支色</b>（白 / 黑），
     * 只是 alpha 不同——因此<b>不新增色值</b>，仍然走令牌。
     *
     * @param night true 表示夜间档
     * @return 底色（0xAARRGGBB 的 RGB 部分，alpha 由调用方拼）
     */
    public static int baseRgb(boolean night) {
        return night ? 0x000000 : 0xFFFFFF;
    }
}
