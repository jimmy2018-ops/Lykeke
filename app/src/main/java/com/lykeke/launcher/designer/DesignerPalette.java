package com.lykeke.launcher.designer;

/**
 *
 * <p><b>角色而不是「哪个控件用什么色」</b>：设计器编辑态要把信息分成五档语义——
 * 标题（「正在编辑壁纸模式」）、正文（卡片名 / 位置读数）、次要（提示与说明）、
 * 强调（选中框 / 焦点 / 当前项）、警示（保存失败、不可用）。界面各处只认角色，
 * 具体色值集中在 {@link Preset} 里，换一套风格就是换一个枚举值，不需要改任何一个界面类。
 *
 * <p><b>为什么是固定预设而不是取色器</b>：与 {@link com.lykeke.launcher.theme.ThemePalette}
 * 理由是「无级取色必然出现用户能选到读不清的组合」。本类的每一支色都在单测里
 * 逐条验过对比度（{@link com.lykeke.launcher.theme.ColorContrast}，与
 * {@code 仓库校验闸门} 同一套 WCAG 2.x 公式）：
 * 正文 / 标题 ≥ 4.5:1，次要 / 强调 / 警示 ≥ 3.0:1，压在<b>本预设自己的底</b>上。
 *
 * <p><b>日夜各一支</b>：同一角色在浅底与深底上的可用区间是互补的，共用一支必然
 * 两头都不达标。因此每个预设给两套值，{@link #background(boolean)} 等四个读取口
 * 按 {@code night} 开关取对应那一套。
 *
 * <p><b>色值不进 {@code colors.xml}</b>：那是本轮的零 diff 红线，且这些色不是
 * 「某个界面元素的固定色」，而是「设计器可选的一整套角色色」的候选集，
 * 与 {@link com.lykeke.launcher.theme.ThemeColors} 的两个常量工厂同一性质，故同为代码常量。
 *
 * <p>不取 {@link android.content.Context}、不持资源 id、不读存储，JVM 单测可直验。
 */
public final class DesignerPalette {

    /**
     * 一套角色色：五个前景角色 + 一个底色。
     *
     * <p>底色是「这套色的地基」——其余五色都以压在自己这套底上为准验对比度，
     * 因此不允许把 A 预设的前景压到 B 预设的底上（那是没有验过的组合）。
     */
    public static final class Roles {

        private final String name;
        private final int dayBackground;
        private final int dayTitle;
        private final int dayBody;
        private final int dayMuted;
        private final int dayAccent;
        private final int dayAlert;
        private final int nightBackground;
        private final int nightTitle;
        private final int nightBody;
        private final int nightMuted;
        private final int nightAccent;
        private final int nightAlert;

        Roles(String name,
              int dayBackground, int dayTitle, int dayBody, int dayMuted, int dayAccent,
              int dayAlert,
              int nightBackground, int nightTitle, int nightBody, int nightMuted,
              int nightAccent, int nightAlert) {
            this.name = name;
            this.dayBackground = dayBackground;
            this.dayTitle = dayTitle;
            this.dayBody = dayBody;
            this.dayMuted = dayMuted;
            this.dayAccent = dayAccent;
            this.dayAlert = dayAlert;
            this.nightBackground = nightBackground;
            this.nightTitle = nightTitle;
            this.nightBody = nightBody;
            this.nightMuted = nightMuted;
            this.nightAccent = nightAccent;
            this.nightAlert = nightAlert;
        }

        /** 预设名字（界面显示用，中文自拟）。 */
        public String name() {
            return name;
        }

        /** 底色；{@code night} 为 true 时取夜间那支。 */
        public int background(boolean night) {
            return night ? nightBackground : dayBackground;
        }

        /** 标题色。 */
        public int title(boolean night) {
            return night ? nightTitle : dayTitle;
        }

        /** 正文色。 */
        public int body(boolean night) {
            return night ? nightBody : dayBody;
        }

        /** 次要文字色（提示、说明、单位）。 */
        public int muted(boolean night) {
            return night ? nightMuted : dayMuted;
        }

        /** 强调色（选中框、焦点、当前项）。 */
        public int accent(boolean night) {
            return night ? nightAccent : dayAccent;
        }

        /** 警示色（保存失败、不可用）。 */
        public int alert(boolean night) {
            return night ? nightAlert : dayAlert;
        }
    }

    /**
     * 四套预设，索引 0 为出厂档。
     *
     * <p>取四套而不是更多：车机上换风格是「换个氛围」，四套已经覆盖
     * 中性 / 冷 / 暖 / 冷绿四个方向；再多就变成「挑不出来」，方向键要按十下才能看全。
     *
     * <p><b>每一支的实测下限</b>（压在自己那套底上，WCAG 2.x）：
     * 日间最差 4.66:1（松林绿的强调色），夜间最差 6.83:1（墨色的警示色），
     * 全部高于正文档 4.5 与状态 3.0 两条门槛。数值由
     * {@code DesignerPaletteTest} 逐条锁死——改色值会当场红。
     */
    private static final Roles[] PRESETS = {
            // 0 墨色（出厂档）：中性灰黑，与桌面既有的深色卡片同一家族，不抢信息色
            new Roles("墨色",
                    0xFFF7F8FA, 0xFF111827, 0xFF1F2937, 0xFF4B5563, 0xFF1D4ED8,
                    0xFFB91C1C,
                    0xFF0E1117, 0xFFFFFFFF, 0xFFE6EDF3, 0xFF9FB0C4, 0xFF38BDF8,
                    0xFFF87171),
            // 1 海雾：冷色，强光下的深蓝底比中性灰更沉，浅底那套偏青的白
            new Roles("海雾",
                    0xFFEFF7FB, 0xFF0C2430, 0xFF1B3A4B, 0xFF41616F, 0xFF0F766E,
                    0xFFB4232B,
                    0xFF0B1B24, 0xFFF0F9FF, 0xFFD6E9F5, 0xFF93B4C8, 0xFF5EEAD4,
                    0xFFFCA5A5),
            // 2 松林：冷绿，与「原野绿」主题强调色同族但底色更暗，夜间那支是浅薄荷
            new Roles("松林",
                    0xFFF2F8F3, 0xFF10251A, 0xFF1D3A2A, 0xFF45604F, 0xFF15803D,
                    0xFFB4232B,
                    0xFF0F1B14, 0xFFF2FBF5, 0xFFD8EDE0, 0xFF9CBBA9, 0xFF86EFAC,
                    0xFFFCA5A5),
            // 3 陶土：暖色，长时间看不疲劳；强调取琥珀，与警告色（红）分得开
            new Roles("陶土",
                    0xFFFCF6EC, 0xFF2A1B0C, 0xFF3D2A16, 0xFF5F4A2E, 0xFFB45309,
                    0xFFB4232B,
                    0xFF1A120B, 0xFFFFF7ED, 0xFFF3E2D0, 0xFFC4A98F, 0xFFFDBA74,
                    0xFFFCA5A5),
    };

    /** 出厂档索引：{@link #PRESETS} 的第 0 项。 */
    public static final int DEFAULT_INDEX = 0;

    private DesignerPalette() {
    }

    /** 预设套数。 */
    public static int size() {
        return PRESETS.length;
    }

    /** 索引是否在预设范围内。 */
    public static boolean isValid(int index) {
        return index >= 0 && index < PRESETS.length;
    }

    /** 越界索引回落 {@link #DEFAULT_INDEX}（配置被手改坏也不崩）。 */
    public static int normalize(int index) {
        return isValid(index) ? index : DEFAULT_INDEX;
    }

    /**
     * 取一套角色色。
     *
     * @param index 预设索引；越界时给出厂档，不抛异常
     */
    public static Roles roles(int index) {
        return PRESETS[normalize(index)];
    }

    /** 下一套（环绕）；非法值从出厂档起步再走一格。 */
    public static int next(int index) {
        int current = normalize(index);
        return current + 1 >= PRESETS.length ? 0 : current + 1;
    }

    /** 上一套（环绕）。 */
    public static int previous(int index) {
        int current = normalize(index);
        return current == 0 ? PRESETS.length - 1 : current - 1;
    }

    /**
     * 某个角色在某套预设、某一档日夜下的色值。
     *
     * <p>收成一个入口而不是让界面自己 {@code if (role == ...)} 链：状态条要按角色取色，
     * 分支散在界面里就会出现「标题用了正文色」这种只有肉眼能发现的错。
     *
     * @param role  {@link Role#TITLE} 等
     * @param index 预设索引
     * @param night 是否夜间档
     * @return ARGB 色值
     */
    public static int colorOf(Role role, int index, boolean night) {
        Roles roles = roles(index);
        switch (role) {
            case TITLE:
                return roles.title(night);
            case BODY:
                return roles.body(night);
            case MUTED:
                return roles.muted(night);
            case ACCENT:
                return roles.accent(night);
            case ALERT:
                return roles.alert(night);
            case BACKGROUND:
            default:
                return roles.background(night);
        }
    }

    /** 角色枚举：界面上「这段话是什么性质」，不关心具体色值。 */
    public enum Role {

        /** 标题（模式名、面板标题）。 */
        TITLE,

        /** 正文（卡片名、位置与尺寸读数）。 */
        BODY,

        /** 次要文字（操作提示、说明、单位）。 */
        MUTED,

        /** 强调（选中框、焦点、当前项）。 */
        ACCENT,

        /** 警示（保存失败、当前车机不支持）。 */
        ALERT,

        /** 底（状态条底色）。 */
        BACKGROUND
    }
}
