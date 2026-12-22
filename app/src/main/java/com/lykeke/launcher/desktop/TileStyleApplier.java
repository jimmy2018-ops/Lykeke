package com.lykeke.launcher.desktop;

import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.designer.TileTextStyle;

/**
 *
 * <p><b>为什么单独一个类</b>：三档要作用在七种磁贴（天气 / 胎压 / 音乐 / 车辆 / 时钟 /
 * 里程 / 能量）上，而那些磁贴各自在 XML 里定字号、或在 Java 里 {@code new TextView}。
 * 逐类改会把同一段遍历写七遍，规则一改就得改七处。这里统一走
 * 「遍历子树 → 按类型设属性」，各磁贴本身一行不用动。
 *
 * <p><b>原值为什么要记住，而且记在每一个控件上</b>：字号与内边距都是<b>相对原值缩放</b>的
 * ——「中档」必须回到布局里原本那个值，而不是某个固定 sp。因此每个 {@link TextView}
 * 各自记一份自己的原字号（标题与正文本来就不同），磁贴根各自记一份自己的原内边距。
 * 不记原值的话，用户「大 → 中」会停在放大后的值上，连按几次字号
 * 会一路涨到天花板——这是相对缩放最容易踩的坑。
 *
 * 但那份值<b>从头到尾没有任何一处读它</b>——三档各自写死一个重力，回落时直接按档重设，
 * 不需要原值。它唯一的副作用是每次取快照都要调一次
 * {@link LinearLayout#getGravity()}，而<b>那个方法 API 24 才有</b>：本工程 minSdk 是 19，
 * CS11 安卓车机（API 19）与 API 21 / 23 的车机上，这段代码会在桌面首帧排版时抛
 * {@code NoSuchMethodError}——它是 {@code Error} 而不是 {@code Exception}，
 * 外面那些 {@code catch (RuntimeException)} 一个都接不住，桌面当场挂掉。
 * 删掉这个没人读的字段，顺带把这条崩溃路径根除；判定口径不变（仍是按档重设重力）。
 *
 * <p><b>为什么不改 XML、不改各磁贴的构造</b>：磁贴是用户拖来拖去的对象，改档要能
 * 「立刻看见」而不是等下次重建。遍历子树的方式对已 inflate 的视图直接生效，
 * 也就顺手满足了「设计器改完马上预览」这条验收。
 *
 * <p><b>垂直偏移改的是 gravity，不是位置</b>：磁贴里各行的相对顺序不动，整块内容在卡片里
 * 靠上 / 居中 / 靠下。不能用 {@code translationY}——那会把内容推出卡片边界、压到隔壁磁贴上。
 *
 * <p>不读配置、不落盘：档位由调用方（模式视图）从 {@code TileConfig} 取好传进来。
 */
final class TileStyleApplier {

    /** 记在 View 上的原值槽（每个控件各记一份自己的原字号 / 原内边距 / 原 gravity）。 */
    private static final int TAG_BASELINE = R.id.tag_tile_style;

    /** 一个控件的原值快照。 */
    private static final class Baseline {

        final float textSizePx;
        final int paddingLeft;
        final int paddingTop;
        final int paddingRight;
        final int paddingBottom;

        Baseline(float textSizePx, int paddingLeft, int paddingTop, int paddingRight,
                 int paddingBottom) {
            this.textSizePx = textSizePx;
            this.paddingLeft = paddingLeft;
            this.paddingTop = paddingTop;
            this.paddingRight = paddingRight;
            this.paddingBottom = paddingBottom;
        }
    }

    private TileStyleApplier() {
    }

    /**
     * 把三档应用到一块磁贴。
     *
     * <p>顺序固定为「内边距 → 垂直偏移 → 字号」：前两者改的是根视图自身的属性，
     * 先定好版面再定字号，量出来的换行才是最终结果。
     *
     * @param tile         磁贴根视图；null 时忽略
     * @param textStyle    字号档，取值见 {@link TileTextStyle#TEXT_SMALL} 等
     * @param alignStyle   垂直偏移档
     * @param paddingStyle 内边距档
     */
    static void apply(View tile, int textStyle, int alignStyle, int paddingStyle) {
        if (tile == null) {
            return;
        }
        applyPadding(tile, paddingStyle);
        applyAlign(tile, alignStyle);
        applyTextSize(tile, textStyle);
    }

    /**
     * 字号：遍历子树里的每个 {@link TextView}，按<b>它自己</b>的原字号乘倍率重设。
     *
     * <p>用 {@code COMPLEX_UNIT_PX} 而不是 {@code SP}：原值本身是 {@code getTextSize()}
     * 读出来的像素，再经一次 SP 换算会被系统字体缩放乘第二遍。
     */
    private static void applyTextSize(View view, int textStyle) {
        float factor = TileTextStyle.textFactor(textStyle);
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            text.setTextSize(TypedValue.COMPLEX_UNIT_PX, baselineOf(text).textSizePx * factor);
            return;
        }
        if (!(view instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child != null) {
                applyTextSize(child, textStyle);
            }
        }
    }

    /**
     * 内边距：按原内边距的倍率重设。
     *
     * <p>只作用在<b>磁贴根视图</b>上，不往子树里钻：卡片内各行的内边距是那张卡的内部版式，
     * 跟着缩会把文字挤成两行；用户说的「卡片内边距」指卡片边缘到内容的那一圈。
     */
    private static void applyPadding(View tile, int paddingStyle) {
        Baseline base = baselineOf(tile);
        float factor = TileTextStyle.paddingFactor(paddingStyle);
        tile.setPadding(Math.round(base.paddingLeft * factor),
                Math.round(base.paddingTop * factor),
                Math.round(base.paddingRight * factor),
                Math.round(base.paddingBottom * factor));
    }

    /**
     * 垂直偏移：改整块内容在卡片里的落点。
     *
     * <p>只对 {@link LinearLayout} 生效（七种磁贴的根都是它）。别的容器跳过——
     * 改了也没效果，写进去只会让人误以为生效了。
     */
    private static void applyAlign(View tile, int alignStyle) {
        if (!(tile instanceof LinearLayout)) {
            return;
        }
        LinearLayout layout = (LinearLayout) tile;
        int align = TileTextStyle.normalizeAlign(alignStyle);
        if (align == TileTextStyle.ALIGN_TOP) {
            layout.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        } else if (align == TileTextStyle.ALIGN_BOTTOM) {
            layout.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        } else {
            layout.setGravity(Gravity.CENTER);
        }
    }

    /**
     * 取原值快照；第一次调用时记下并挂在 tag 槽里（每控件一份，互不影响）。
     *
     * <p><b>这里不许出现任何 API 24+ 的调用</b>：本类在桌面首帧排版时就会跑到
     * （{@code DesignerHost} 构造 → {@code bindDesigner} → 排一次版），
     * 而 minSdk 是 19。{@code LinearLayout.getGravity()} 曾是这条路径上唯一的越界调用，
     */
    private static Baseline baselineOf(View view) {
        Object existing = view.getTag(TAG_BASELINE);
        if (existing instanceof Baseline) {
            return (Baseline) existing;
        }
        float textSize = view instanceof TextView ? ((TextView) view).getTextSize() : 0f;
        Baseline base = new Baseline(textSize,
                view.getPaddingLeft(), view.getPaddingTop(),
                view.getPaddingRight(), view.getPaddingBottom());
        view.setTag(TAG_BASELINE, base);
        return base;
    }
}
