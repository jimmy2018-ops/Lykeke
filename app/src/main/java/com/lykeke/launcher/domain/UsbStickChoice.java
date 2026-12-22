package com.lykeke.launcher.domain;

/**
 * U 盘插上之后用户选的那个用途（domain 层，纯枚举语义 + 落盘串编解码）。
 *
 * <p><b>三个选项对应三种「拿去干什么」</b>：
 * <ul>
 *   <li>{@link #MUSIC}「当音乐源」：交给既有的本地音乐扫盘路径（{@code music/LocalLibrary}），
 *       本包不实现任何读写；</li>
 *   <li>{@link #GALLERY}「看图库」：把这块盘当图片目录用——本工程目前没有独立图库页，
 *       这一档的实际落点是把该卷加进后续可浏览的图片根清单，行为与音乐档<b>分开记</b>，
 *       这样以后补图库页时两个入口不会纠缠；</li>
 *   <li>{@link #IGNORE}「忽略」：什么都不做，<b>不触发任何扫描</b>。这是「我插着充电 / 这不
 *       是我的盘」的唯一正确表达，必须是一个明确的档位而不是「不问就默认当音乐」。</li>
 * </ul>
 *
 * <p><b>为什么是枚举而不是字符串常量</b>：落盘要一个稳定标识（{@link #id()}），
 * 界面要一句自拟中文（资源 id 在 UI 层，本层只给「哪一档」）。枚举把「合法值只有三种」
 * 写进类型里，解析坏数据时能明确退回 {@link #IGNORE} 而不是当成音乐去扫盘。
 */
public enum UsbStickChoice {

    /** 当音乐源：交给既有音乐扫盘。默认档（用户没选过时的保守选择见 {@link #defaultChoice()}）。 */
    MUSIC("music"),

    /** 看图库：只记用途，不扫描音频。 */
    GALLERY("gallery"),

    /** 忽略：不扫描、不提示、不留痕。 */
    IGNORE("ignore");

    private final String id;

    UsbStickChoice(String id) {
        this.id = id;
    }

    /** 落盘用的稳定标识（不含本地化）。 */
    public String id() {
        return id;
    }

    /**
     * 出厂默认档：{@link #IGNORE}。
     *
     * <p><b>为什么不默认「当音乐源」</b>：插上 U 盘的动机可能是充电、可能是带别人的盘上车。
     * 默认去扫一整卷音频在老车机上要几百毫秒到几秒的 IO，还可能在曲库里塞进一大堆
     * 不相干的歌。所以「还没选过」的盘一律先按忽略处理，等用户真的选了再记。
     */
    public static UsbStickChoice defaultChoice() {
        return IGNORE;
    }

    /**
     * 解析落盘串。
     *
     * @param raw 落盘标识；null / 空 / 认不出来一律返回 {@link #defaultChoice()}，绝不抛
     * @return 对应档位
     */
    public static UsbStickChoice fromId(String raw) {
        if (raw == null) {
            return defaultChoice();
        }
        String trimmed = raw.trim();
        for (UsbStickChoice choice : values()) {
            if (choice.id.equals(trimmed)) {
                return choice;
            }
        }
        return defaultChoice();
    }

    /** 这一档要不要走音乐扫盘（只有 {@link #MUSIC} 要）。 */
    public boolean wantsMusicScan() {
        return this == MUSIC;
    }

    /** 这一档要不要把该卷登记成图片根（只有 {@link #GALLERY} 要）。 */
    public boolean wantsGalleryRoot() {
        return this == GALLERY;
    }
}
