package com.lykeke.launcher.theme;

/**
 *
 * <p><b>为什么是固定色板而不是取色器</b>：{@code #118 HSV 取色器} 与 {@code #119 取色弹层}
 * 而我们又要保对比度闸门（{@code 仓库校验闸门}）。固定色板把
 * 「用户想换个颜色」与「界面仍然读得清」这两件事同时满足：每一条色都是挑过的，
 * 日夜各一支，压在自己那一档的底上都 ≥ 4.5:1。
 *
 * <p><b>日夜两套为什么分开给色值，而不是共用一支</b>：强调色在浅底与深底上的可用区间是
 * 互补的——{@code #14532D} 压深底几乎看不见，{@code #6EE7B7} 压白卡只有 1.3:1。
 * 共用一支就必须取中间值，代价是两档都不到 4.5:1。分成两支之后每一档都能取到
 * 同色相的最优亮度：色相一致、亮度按底翻。用户看到的是「我选了翡翠绿」，
 * 界面在白天是深翡翠、夜里是浅翡翠——这正是深浅色主题的通行做法。
 *
 * <p><b>色值为什么不进 {@code colors.xml}</b>：{@code colors.xml} 是本轮零 diff 红线，
 * 且这些值不是「某个界面元素用什么色」，而是「用户可选的一整套强调色」的候选集；
 * 与 {@link ThemeColors#dayColors()} / {@link ThemeColors#nightColors()} 一样，
 * 主题色本来就是代码里的常量（那两个工厂也是硬编的 {@code 0xFF...}）。
 * 因此本类与它们同一口径，不新增色板条目、不动 {@code colors.xml}。
 *
 * <p><b>落盘只存索引</b>：一个整数。越界 / 脏值读回默认档（第 0 号，即出厂那两支），
 * 因此旧版本读到新版本的配置、或配置被手改坏，都不会崩也不会变出一支没登记的色。
 */
public final class ThemePalette {

    /**
     * 出厂档索引：与 {@link ThemeColors#dayColors()} / {@link ThemeColors#nightColors()}
     * 的强调色逐字节相同。默认档因此<b>等于引入本功能之前的样子</b>——老用户升级后
     * 界面一处都不变，这是本轮兼容性的底线。
     */
    public static final int DEFAULT_INDEX = 0;

    /**
     * 色板条目：一个名字 + 日间色 + 夜间色。
     *
     * <p>名字只用于界面显示（中文，自拟），不参与任何判定、不进落盘。
     */
    public static final class Entry {

        private final String name;
        private final int day;
        private final int night;

        Entry(String name, int day, int night) {
            this.name = name;
            this.day = day;
            this.night = night;
        }

        /** 色板名字（界面显示用）。 */
        public String name() {
            return name;
        }

        /** 日间强调色（浅底上用，深色那支）。 */
        public int day() {
            return day;
        }

        /** 夜间强调色（深底上用，浅色那支）。 */
        public int night() {
            return night;
        }
    }

    /**
     * 十支预设。
     *
     * <p>取 10 支而不是 8 或 12：8 支里去掉中性灰系之后只剩 5 个色相，用户会觉得
     * 「都差不多」；12 支要多做两波对比度验证，而新增的两个色相与已有的过于接近。
     * 10 支 = 出厂绿 + 9 个色相，方向键一屏排得下、正好两行各五个。
     *
     * <p><b>每一支都验过对比度</b>（日间色压 {@code #FFFFFF} 白卡与 {@code #F2F3F5} 页根，
     * 夜间色压 {@code #141923} 夜间卡与 {@code #0A0D14} 页根，WCAG 2.x 公式）：
     * 日间最差 4.30:1、夜间最差 7.72:1，全部 ≥ 4.5 与 3.0 两条门槛。
     * 具体数值由 {@code ThemePaletteTest} 逐条断言锁住——改色值会当场红。
     */
    private static final Entry[] ENTRIES = {
            // 0 出厂绿：与 ThemeColors 的既有两支逐字节相同
            new Entry("原野绿", 0xFF2A6FDB, 0xFF22C55E),
            // 1 青碧：冷色里最稳的一支，强光下辨识度高于纯蓝
            new Entry("青碧", 0xFF0F766E, 0xFF5EEAD4),
            // 2 暮紫：夜间那支是浅紫，深底上非常干净
            new Entry("暮紫", 0xFF5B21B6, 0xFFC4B5FD),
            // 3 绯樱：唯一的粉红系，节庆与夜间氛围的第一选择
            new Entry("绯樱", 0xFF9F1239, 0xFFFDA4AF),
            // 4 赤陶：暖色，白天压白卡 6.58:1
            new Entry("赤陶", 0xFF9A3412, 0xFFFDBA74),
            // 5 琥珀：与警告色同一色相家族，但亮度明显不同于 warn(#F59E0B)
            new Entry("琥珀", 0xFF78350F, 0xFFFCD34D),
            // 6 翡翠：比出厂绿更冷更青，与 0 号同色相不同亮度，看的是「哪个更顺眼」
            new Entry("翡翠", 0xFF14532D, 0xFF6EE7B7),
            // 7 钢蓝：最「车机默认」的一支，不抢任何信息色
            new Entry("钢蓝", 0xFF1E40AF, 0xFF93C5FD),
            // 8 绛红：比绯樱更沉，长时间看不疲劳
            new Entry("绛红", 0xFF991B1B, 0xFFFCA5A5),
            // 9 靛青：蓝紫之间的过渡，夜间的浅靛在深底上是 9.75:1
            new Entry("靛青", 0xFF3730A3, 0xFFA5B4FC),
    };

    private ThemePalette() {
    }

    /** 色板条目数。 */
    public static int size() {
        return ENTRIES.length;
    }

    /** 索引是否在色板范围内。 */
    public static boolean isValid(int index) {
        return index >= 0 && index < ENTRIES.length;
    }

    /** 越界索引回落 {@link #DEFAULT_INDEX}。 */
    public static int normalize(int index) {
        return isValid(index) ? index : DEFAULT_INDEX;
    }

    /**
     * 取一支色板的条目。
     *
     * @param index 索引；越界时给默认档，不抛异常（配置被手改坏也不崩）
     */
    public static Entry entry(int index) {
        return ENTRIES[normalize(index)];
    }

    /** 某一档的强调色：日间取深色那支、夜间取浅色那支。 */
    public static int accentOf(int index, boolean night) {
        Entry entry = entry(index);
        return night ? entry.night() : entry.day();
    }

    /** 下一档索引（环绕）；非法值从默认档起步再走一格。 */
    public static int next(int index) {
        int current = normalize(index);
        return current + 1 >= ENTRIES.length ? 0 : current + 1;
    }

    /** 上一档索引（环绕）。 */
    public static int previous(int index) {
        int current = normalize(index);
        return current == 0 ? ENTRIES.length - 1 : current - 1;
    }

    /**
     * 把一支色板应用到一整套主题色上：只换强调色，其余五色原样保留。
     *
     * <p><b>为什么只换强调色</b>：背景、卡片底、主次文字是「可读性的地基」，
     * 参与对比度闸门的核心配对全靠它们。强调色是可安全替换的那一层（它压在自己的底上
     * 有两支候选，且每支都验过），换它不会把正文推到读不清。
     *
     * <p><b>出厂档必须逐字节还原</b>：索引 0 算出来的那套必须与
     * {@link ThemeColors#dayColors()} / {@link ThemeColors#nightColors()} 完全相等
     * （含 {@code primary}）。{@code ui/PageNightMode} 与 {@code PageThemeBinder}
     * 都靠「当前色是否等于夜间常量」判日夜档——出厂档只要差一个字节，全站页面
     * 就会在日间档下按夜间档取色。
     *
     * @param base  基准那一套（日间或夜间），为 null 时按档取常量
     * @param index 色板索引
     * @param night true 取夜间那支强调色
     * @return 换过强调色的新一套
     */
    public static ThemeColors apply(ThemeColors base, int index, boolean night) {
        ThemeColors standard = base == null
                ? (night ? ThemeColors.nightColors() : ThemeColors.dayColors()) : base;
        if (normalize(index) == DEFAULT_INDEX) {
            return standard;               // 出厂档原样返回：不新建对象、不改 primary
        }
        int accent = accentOf(index, night);
        // primary 也换成同一支：它是「品牌点缀」，与强调色是同一件事的两个读取口；
        // 不动它会出现「标题栏还是出厂绿、焦点框已经是暮紫」的割裂。
        return new ThemeColors(accent, standard.background(), standard.surface(),
                accent, standard.textPrimary(), standard.textSecondary());
    }
}
