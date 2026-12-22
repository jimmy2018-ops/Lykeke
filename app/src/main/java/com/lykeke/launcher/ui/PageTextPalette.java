package com.lykeke.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;
import com.lykeke.launcher.theme.ThemeColors;

/**
 * 弹层页文字配色：一套「XML 令牌 → 日 / 夜两档色」的映射（UI 表现层）。
 *
 * <p><b>为什么要有本类</b>：九个弹层页的布局把字色写成 {@code @color/fg}（{@code #F8FAFC}
 * （{@code @color/bg}）换成日间浅玻璃之后，近白字压在浅底上等于看不见——底换了，
 * 字色必须跟着换，否则「统一配色」只是把看不见的地方挪了个位置。</p>
 *
 * <p><b>为什么反向查色而不是按 id 取</b>：视图被 inflate 之后只剩一个 ARGB 值，
 * 拿不回「它当初写的是哪个令牌」。所以本类维护一张「令牌色 + 日间色 + 夜间色 → 角色」
 * 的反查表：三个值里任一命中都算同一个角色。好处是幂等——日间刷完再刷夜间，日间值
 * 同样命中该角色，来回切不会漂移，也不需要在视图上挂 tag。</p>
 *
 * <p><b>夜间档是恒等映射</b>：夜间配色沿用原来的令牌值不动，本轮只翻日间档，
 * 因此夜间像素零变化，不存在「修日间把夜间弄坏」的风险。</p>
 *
 * <p><b>按钮底也要跟档</b>：{@code Button.Small} 样式把底写死成 {@code @drawable/input}
 * （深底 {@code #27273B}），页面根底翻成浅玻璃后这些按钮成了浅底上的黑块。本类顺手
 * 把「底就是 input / input_day 那一对」的按钮换成当档的那一个；焦点态与品牌色
 * （{@code btn_primary}）一律不动——那是有语义的底，不是主题底。</p>
 *
 * 实际填充色」，不比 {@code ConstantState}。后者对 {@code Widget.AppCompat.Button}
 * 恒为 false，于是**每一枚按钮都认不出**、每一次切档都静默跳过
 * （实拍：日档深字压夜档深底 1.19:1）。</p>
 *
 * <p><b>边界</b>：只碰 {@link TextView} 的字色、{@link EditText} 的 hint、
 * {@link Spinner} 显示格与上述按钮底；不动可见性与焦点顺序。
 * 认不出角色的颜色（品牌蓝、状态色、{@code chip_text_selected} 这类 selector）
 * 一律原样保留，不做「统一成一个色调」的粗暴处理。</p>
 */
public final class PageTextPalette {

    /** 角色：主文字。令牌 {@code @color/fg}。 */
    public static final int ROLE_PRIMARY = 0;
    /** 角色：次文字。令牌 {@code @color/fg_secondary}。 */
    public static final int ROLE_SECONDARY = 1;
    /** 角色：弱文字（单位、说明、hint）。令牌 {@code @color/muted_fg}。 */
    public static final int ROLE_MUTED = 2;
    /** 角色：强调值。令牌 {@code @color/accent}。 */
    public static final int ROLE_ACCENT = 3;
    /** 角色：警示。令牌 {@code @color/warn}。 */
    public static final int ROLE_WARN = 4;

    private PageTextPalette() {
    }

    /**
     * 把一棵视图树里的文字刷成指定档位。
     *
     * <p>调用点在 {@link PagePanelStyle#applyPageInset(View, boolean)}：页根底色与字色
     * 永远是同一档，不会出现「浅底白字」这种半截状态。</p>
     *
     * @param root  页根容器；为 null 时忽略
     * @param night true 用夜间档（恒等映射），false 用日间档
     */
    public static void apply(View root, boolean night) {
        if (root == null) {
            return;
        }
        Palette palette = Palette.from(root.getContext());
        if (palette == null) {
            return;
        }
        tint(root, palette, night);
    }

    /**
     * 当档某个角色的字色（面板<b>自带底</b>那一档用）。
     *
     * <p><b>为什么需要这一支</b>：{@link #apply(View, boolean)} 只能整棵树刷一遍，
     * 而有些控件的墨色<b>按状态变</b>（音量面板里「当前行」是强调色、其余行是次文字色）。
     * 那样的控件若在每次状态变化后都重刷整棵树，{@code tintInputFill} 会在每一次
     * {@code setBackground} 时把按钮自己的 padding 重置成 0（§12B.2 第 3 条那个坑）。
     * 于是这类控件改走这一支：自己按角色取当档的那支色，<b>不重刷整棵树</b>。
     *
     * <p><b>取色口径与 {@link #apply(View, boolean)} 完全一致</b>（同一张反查表），
     * 不另立第二份映射——否则「同一个角色两支色」迟早漂开。
     *
     * @param context 任意 Context；为 null 或取不到资源表时返回 0
     * @param role    角色常量（{@link #ROLE_PRIMARY} 等）
     * @param night   true 用夜间档
     * @return 该档该角色的 ARGB；取不到时返回 0
     */
    public static int roleInk(Context context, int role, boolean night) {
        Palette palette = Palette.from(context);
        if (palette == null || role < 0 || role >= palette.xmlRow.length) {
            return 0;
        }
        return palette.pick(palette.xmlRow[role], night);
    }

    /** 递归上色；{@link ViewGroup} 只做遍历，自身不参与。 */
    private static void tint(View view, Palette palette, boolean night) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            int current = text.getCurrentTextColor();
            text.setTextColor(palette.pick(current, night));
            if (text instanceof EditText) {
                tintHint((EditText) text, palette, night);
            }
        }
        tintInputFill(view, palette, night);
        if (view instanceof Spinner) {
            tintSpinnerLater((Spinner) view, night);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                tint(group.getChildAt(i), palette, night);
            }
        }
    }

    /** 输入框占位文字：同样按角色走，认不出就留着。 */
    private static void tintHint(EditText field, Palette palette, boolean night) {
        ColorStateList hints = field.getHintTextColors();
        if (hints == null) {
            return;
        }
        field.setHintTextColor(palette.pick(hints.getDefaultColor(), night));
    }

    /**
     * 输入块底 + 它的字：<b>成对刷</b>。
     *
     * <p><b>怎么认底</b>：判据收在 {@link InputFillTokens} 那一处——比「画出来的实际
     * 填充色」，不比 {@link Drawable.ConstantState}、不比实例引用。
     * 原来这一段比 {@code ConstantState}，而 {@code Widget.AppCompat.Button} 会给
     * 样式里的底套一层包装，于是**每一枚按钮都认不出**、每一次切档都静默跳过
     * 宁可留一块深底，也不把「选中态」误刷成浅底。</p>
     *
     * 上一版只换底、字交给 {@link #tint} 按角色刷，两笔是<b>分开</b>的，
     * 于是**底换了、字还没换**那一瞬就是「浅底 + 浅字」，
     * <b>底与字是同一件事的两半</b>，必须一起落定，中间态不允许存在。
     * 现在这一笔走 {@link InputFillTokens#paintChrome(View, boolean)}：
     * 底与字在<b>同一个方法</b>里换，中间那一瞬不存在。</p>
     *
     * <p><b>为什么只对「认得出的输入块底」刷</b>：{@code btn_primary}（强调底）与
     * 各种 selector（焦点态 / 按下态）都不是输入块底——它们的字是<b>语义字</b>
     * （亮底压深墨），刷成「当档主文字」会把语义抹掉。认不出一律原样不动。</p>
     *
     * <p><b>为什么换底要保住 padding</b>：{@link View#setBackground(Drawable)} 会把该视图
     * 自己的 padding 重置成 drawable 的 padding（界面规范.md §12B.2 第 3 条那个坑，
     * 早期迭代踩过两次）。{@code @drawable/input} 的 padding 是 0，
     * 于是 {@code android:paddingLeft="14dp"} 那一类内边距会在换底那一刻归零。
     * 这一条由 {@link InputFillTokens#paintChrome(View, boolean)} 兑现，
     * 与 {@link PageGlassSurface#setBackgroundKeepingPadding} 同一口径。</p>
     */
    private static void tintInputFill(View view, Palette palette, boolean night) {
        // 底与字同一笔换完，中间态不存在（1.19:1 那个缺陷的根因修复）。
        // 认不出是输入块底的一律原样不动（语义底 / selector / 焦点描边）。
        InputFillTokens.paintChrome(view, night);
    }

    /**
     * Spinner 的显示格是 {@code ArrayAdapter} 在排版时建的子视图，构造时刻还不存在。
     *
     * <p>所以排到下一帧再补一次；口径直接复用 {@link ToolboxWiring#applySpinnerTextColor}，
     * 不另写第二份「Spinner 字色怎么算」。补刷只影响一个已存在的显示格，不动选中项、
     * 不动下拉框，也不改任何监听器。</p>
     *
     * {@link #tintInputFill} 在遍历时换成当档的那一个，本方法只负责迟到的那一格文字。</p>
     */
    private static void tintSpinnerLater(final Spinner spinner, final boolean night) {
        spinner.post(new Runnable() {
            @Override
            public void run() {
                int mode = night ? 1 : 0;
                ToolboxWiring.applySpinnerTextColor(spinner.getSelectedView(), spinner, mode);
            }
        });
    }

    /**
     * 反查表：令牌色 / 日间色 / 夜间色三行，同一列是同一个角色。
     *
     * <p>刻意用 {@code int[]} 而不是 Map：角色只有五个，线性扫比装箱快，也不产生
     * 每次上色都新建的临时对象——车机上每开一次弹层页就要扫一遍整棵树。</p>
     */
    static final class Palette {

        private final int[] xmlRow;
        private final int[] dayRow;
        private final int[] nightRow;

        /**
         * 便于单测：三行色值直接给，不碰资源。
         *
         * @param xml   布局里写的令牌色
         * @param day   日间档目标色
         * @param night 夜间档目标色
         */
        Palette(int[] xml, int[] day, int[] night) {
            this.xmlRow = xml.clone();
            this.dayRow = day.clone();
            this.nightRow = night.clone();
        }

        /**
         * 从资源表取三行色值。
         *
         * @param context 任意 Context；为 null 返回 null（纯 JVM 单测路径）
         * @return 反查表；取不到资源时为 null
         */
        public static Palette from(Context context) {
            if (context == null) {
                return null;
            }
            int[] xml = {
                    ContextCompat.getColor(context, R.color.fg),
                    ContextCompat.getColor(context, R.color.fg_secondary),
                    ContextCompat.getColor(context, R.color.muted_fg),
                    ContextCompat.getColor(context, R.color.accent),
                    ContextCompat.getColor(context, R.color.warn),
            };
            ThemeColors light = ThemeColors.dayColors();
            /*
             * 日间强调色取 accent_day / warn_day，不是 accent 与 warn 本体
             * 作为「强调文字」读不出来；accent_day(#14532D) 是 8.21:1。
             */
            int[] day = {
                    light.textPrimary(),
                    ContextCompat.getColor(context, R.color.fg_secondary_day),
                    light.textSecondary(),
                    ContextCompat.getColor(context, R.color.accent_day),
                    ContextCompat.getColor(context, R.color.warn_day),
            };
            Palette palette = new Palette(xml, day, xml);
            return palette;
        }

        /**
         * 当前色属于哪个角色。
         *
         * @param color 现有 ARGB
         * @return 角色下标；认不出返回 {@code -1}
         */
        public int roleOf(int color) {
            for (int role = 0; role < xmlRow.length; role++) {
                if (color == xmlRow[role] || color == dayRow[role] || color == nightRow[role]) {
                    return role;
                }
            }
            return -1;
        }

        /**
         * 目标色。
         *
         * @param current 现有 ARGB
         * @param night   true 取夜间档
         * @return 该档目标色；认不出角色时原样返回 {@code current}
         */
        int pick(int current, boolean night) {
            int role = roleOf(current);
            if (role < 0) {
                return current;
            }
            return (night ? nightRow : dayRow)[role];
        }
    }
}
