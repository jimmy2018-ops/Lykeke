package com.lykeke.launcher.ui;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 *
 * 夜档那一支（{@code #27273B} 深底），而字已按日档刷成深字 → 1.19:1」。
 * 查出来的根因不在「没跟档」，而在<b>「跟档的那一步没认出这是哪一块底」</b>——
 * {@code PageTextPalette} 原来靠比 {@link Drawable.ConstantState} 认底，
 * 而 {@code Widget.AppCompat.Button} 的底是从<b>样式</b>里 inflate 出来的
 * （走 TypedArray，不经资源表的 drawable 缓存），{@code ConstantState} 与
 * {@code res.getDrawable(input)} 取出来的<b>不是同一个实例</b>，
 * 于是**每一枚按钮都认不出**，每一次切档都静默跳过（实拍读数：深字压深底 1.19:1）。
 * 认底的判据散在多处就会各自漂开，所以收成一处。
 *
 * <p><b>判据：比「画出来的实际填充色」，不比实例、不比 ConstantState</b>。
 * 理由有三条，都是本轮实测逼出来的：
 * <ul>
 *   <li><b>比 ConstantState 认不出</b>：实测同一屏上
 *       {@code eqCs=false}（按钮，样式来的）与 {@code eqCs=true}（Spinner，
 *       {@code setBackgroundResource} 来的）——<b>同一个判据对两种控件给出两种结果</b>。</li>
 *   <li><b>比实例更认不出</b>：{@code res.getDrawable} 每次都会新建一份，
 *       引用比较毫无意义。</li>
 *   <li><b>比色值认得出且稳定</b>：{@code input} 画出来是 {@code #27273B}、
 *       {@code input_day} 画出来是 {@code #F1F3F7}，两者都是<b>不透明纯色</b>，
 *       与 {@code btn_primary}（品牌绿）、{@code card} 都不相等。</li>
 * </ul>
 *
 * <p><b>怎么读出实际填充色</b>：把 drawable 画到一张小画布上取<b>中心像素</b>。
 * <b>不能用 {@code GradientDrawable#getColor()}</b>——那个方法是 <b>API 24+</b>，
 * 本工程 minSdk 是 <b>19</b>（CS11 头机），API 19 上会 {@code NoSuchMethodError}
 *
 * <p><b>为什么取中心像素而不是 1×1</b>：{@code input} 是 10dp 圆角矩形，
 * 画到 1×1 上时那个圆角可能正好把唯一的一格挖空（读出全透明）。
 * 取 16×16 的中心那一格则一定落在实色区里（Skia 会把超过边长一半的圆角半径钳到一半）。
 * 两级都取不到才判「认不出」。
 *
 * <p><b>边界一：selector 一律认不出</b>。{@code fg_file_row} 的常态底就是
 * {@code @color/muted}——与 {@code input} <b>同一个色值</b>；{@code song_row} 的按下态
 * 也是它。只比颜色的话，文件管理页那一行会被当成「输入块底」刷成浅底，
 * 焦点描边与按下态一并丢掉。所以<b>凡 selector 一律不认</b>——
 * 宁可留一块深底，也不把「选中态」「焦点态」误刷成浅底。
 *
 * <p><b>边界二：半透明底一律认不出</b>。比的是<b>完整 ARGB</b>（含 alpha），
 * 于是 10% 玻璃那一类底不会被当成输入块底。
 *
 * <p><b>零新增色值</b>：两个候选色都取自既有令牌（{@code @color/muted} /
 * {@code @color/input_fill_day}），本类不写任何颜色字面量。
 *
 * <p><b>分层</b>：只 import {@code android.*} 与本包的 {@link R}，
 * 不碰 domain / data / net，不读存储。
 */
public final class InputFillTokens {

    /** 认得出的两种输入块底：{@code input}（深）与 {@code input_day}（浅）。 */
    private static final int[] KNOWN_FILLS = {R.drawable.input, R.drawable.input_day};

    /** 取色用的画布边长（px）；中心那一格必定落在实色区里。 */
    private static final int SAMPLE_EDGE = 16;

    private InputFillTokens() {
        // 纯静态工具：不允许实例化。
    }

    /**
     * 当档的输入块底资源 id。
     *
     * @param night true 取夜间档（{@code input}），false 取日间档（{@code input_day}）
     * @return 资源 id
     */
    public static int fillFor(boolean night) {
        return night ? R.drawable.input : R.drawable.input_day;
    }

    /**
     * 当档的输入块字色（与 {@link #fillFor(boolean)} 配成<b>一对</b>）。
     *
     * <p><b>为什么是这一对</b>：{@code input}（深底 {@code #27273B}）压
     * {@code fg}（近白 {@code #F8FAFC}）是 <b>13.94:1</b>；{@code input_day}
     * （浅底 {@code #F1F3F7}）压 {@code text_primary_light}（近黑 {@code #1A1A1A}）
     * 底与字必须成对换，只换一半就是那个缺陷。
     *
     * <p>这两支与 {@link climate.ClimatePanelButtons} 的 {@code FILL} / {@code INK}
     * 同一对令牌（{@code ClimatePanelButtonsTest} 里有 WCAG 断言守着），
     * 全站「输入块底按档换」只有这一对。
     *
     * @param night true 取夜间档
     * @return 字色资源 id
     */
    public static int inkFor(boolean night) {
        return night ? R.color.fg : R.color.text_primary_light;
    }

    /**
     * 把一枚控件刷成「当档的输入块底 + 当档的字」<b>这一对</b>。
     *
     * <p><b>为什么底与字必须同一笔刷完</b>：底与字是<b>同一件事的两半</b>。
     * 分成两笔（先换底再刷字，或先刷字再换底）都会露出半截状态：
     * 「浅底 + 浅字」同样看不见。本方法把两半合到<b>同一个方法</b>里，
     * 中间那一瞬不存在。
     *
     * <p><b>为什么字色由「底」定、而不是由「当前字色」反查</b>：
     * 输入块只有这一对合法组合——
     * 夜档 {@code input}（深底 {@code #27273B}）+ {@code fg}（近白）= <b>13.94:1</b>；
     * 日档 {@code input_day}（浅底 {@code #F1F3F7}）+ {@code text_primary_light}
     * （近黑）= <b>15.67:1</b>。字色是这一对的另一半，由底那一档直接给出，
     * 不是各自独立的一个决定。反查当前字色会让「碰巧是别档的字」被带进下一档。
     *
     * <p><b>为什么语义底（{@code btn_primary}）走不到这里</b>：本方法只对
     * 「认得出的输入块底」生效；强调底 / selector / 焦点描边一律原样不动，
     * 它们的字是<b>语义字</b>（亮底压深墨），刷成主文字会把语义抹掉。
     *
     * <p><b>为什么换底要保住 padding</b>：{@link View#setBackground(Drawable)} 会把该视图
     * 自己的 padding 重置成 drawable 的 padding（界面规范.md §12B.2 第 3 条那个坑，
     * 早期迭代踩过两次）。{@code @drawable/input} 的 padding 是 0，
     * 于是 {@code android:paddingLeft="14dp"} 那一类内边距会在换底那一刻归零。
     *
     * @param view  目标控件；为 null 时什么都不做
     * @param night true 取夜间档
     * @return true 表示这一块是输入块底（底与字已按当档落定）
     */
    public static boolean paintChrome(View view, boolean night) {
        if (view == null) {
            return false;
        }
        Resources res = view.getResources();
        Integer current = currentFill(view.getBackground(), res);
        if (current == null) {
            return false;       // 不是输入块底：原样不动
        }
        int target = fillFor(night);
        if (current != target) {
            setFill(view, target);
        }
        // 字与底同一笔落定（无论底这一回换没换，字都要刷成与它配的那一支）。
        if (view instanceof TextView) {
            ((TextView) view).setTextColor(res.getColor(inkFor(night)));
        }
        return true;
    }

    /**
     * 换底并保住该视图自己的 padding。
     *
     * @param view    目标视图；为 null 时什么都不做
     * @param fillRes 目标底资源 id
     */
    private static void setFill(View view, int fillRes) {
        int left = view.getPaddingLeft();
        int top = view.getPaddingTop();
        int right = view.getPaddingRight();
        int bottom = view.getPaddingBottom();
        view.setBackgroundResource(fillRes);
        if (left != 0 || top != 0 || right != 0 || bottom != 0) {
            view.setPadding(left, top, right, bottom);
        }
    }

    /**
     * 这一块当前是不是输入块底，以及是<b>哪一档</b>。
     *
     * <p><b>判据是「画出来的实际填充色」</b>，不是 {@code ConstantState}、不是实例引用
     *
     * <p><b>为什么是 private</b>：认底是判据，只有 {@link #paintChrome} 这一处用得上；
     * 公开出去就多一条「认出来之后自己刷」的路——那条路迟早只刷一半
     * （底与字分开刷 → 1.19:1）。判据与动作<b>必须绑在一处</b>。
     *
     * @param drawable 要认的底；null 时返回 null
     * @param res      取候选底用；null 时返回 null
     * @return {@link #fillFor(boolean)} 那一支的资源 id；认不出时返回 null
     */
    private static Integer currentFill(Drawable drawable, Resources res) {
        if (drawable == null || res == null) {
            return null;
        }
        // selector 一律不认：fg_file_row 的常态底与 input 同色，
        // 认了就把文件管理页的行刷成浅底，焦点描边与按下态一并丢掉。
        if (drawable instanceof StateListDrawable) {
            return null;
        }
        int current = renderedColor(drawable);
        if (current == 0) {
            return null;
        }
        for (int i = 0; i < KNOWN_FILLS.length; i++) {
            Drawable candidate = res.getDrawable(KNOWN_FILLS[i]);
            if (candidate == null) {
                continue;
            }
            if (renderedColor(candidate) == current) {
                return KNOWN_FILLS[i];
            }
        }
        return null;
    }

    /**
     * 把一个 drawable 画到一张小画布上，取它<b>画出来的颜色</b>。
     *
     * <p><b>为什么这么取</b>：{@code GradientDrawable#getColor()} 是 <b>API 24+</b>，
     * 本工程 minSdk 19 —— API 19 上调它会 {@code NoSuchMethodError} 闪退
     * 而且这条路子 API 1 就有。
     *
     * <p><b>为什么先 {@code newDrawable()} 再画</b>：{@code ConstantState#newDrawable()}
     * 给的是一份干净的副本，bounds 与 alpha 都不带原视图的状态
     * （原 drawable 可能带着 alpha=0.5 的置灰态，画出来的颜色就偏了）。
     *
     * @param drawable 要取色的底；null 时返回 0
     * @return ARGB（含 alpha）；取不到时返回 0
     */
    static int renderedColor(Drawable drawable) {
        if (drawable == null) {
            return 0;
        }
        Drawable copy = copyOf(drawable);
        if (copy == null) {
            return 0;
        }
        int pixel = sample(copy, SAMPLE_EDGE);
        if (pixel != 0) {
            return pixel;
        }
        // 中心那一格没取到（极少见）：退到 1×1 再试一次，两级都空才算认不出。
        return sample(copy, 1);
    }

    /** 取一份干净的 drawable 副本；取不到就用原样的。 */
    private static Drawable copyOf(Drawable drawable) {
        try {
            Drawable.ConstantState state = drawable.getConstantState();
            if (state != null) {
                Drawable copy = state.newDrawable();
                if (copy != null) {
                    return copy;
                }
            }
        } catch (Throwable ignored) {
            // 取不到副本就用原样的
        }
        return drawable;
    }

    /** 画到 {@code edge}×{@code edge} 的画布上，读<b>中心那一格</b>。 */
    private static int sample(Drawable drawable, int edge) {
        try {
            Bitmap bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            drawable.setBounds(0, 0, edge, edge);
            drawable.draw(canvas);
            int pixel = bitmap.getPixel(edge / 2, edge / 2);
            bitmap.recycle();
            return pixel;
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
