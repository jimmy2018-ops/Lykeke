package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.motion.PressFeedbackMotion;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 * 底栏单个应用槽位（ui 层）。
 *
 * <p>只负责三件事：把「应用名 + 图标 + 已装 / 未装」画出来、画焦点态、
 * 把点击与确认键翻译成 {@link OnActivate} 回调。本类<b>不持有控制器、不读存储、
 * 不查包管理器</b>——图标由宿主经 {@link AppIcons} 取好后塞进来，清单与落盘全在
 * domain 层的 {@link DockAppSlots}。
 *
 * <p><b>图标一律衬在浅色圆角板上</b>（{@link AppIconPlate}，与抽屉共用同一份自绘实现，
 * 见 {@code docs/新版式设计方向.md} §9.4 第 4 条）：Dock 胶囊底是 {@code #CC131824} 深色，
 * 图标亮度不可控，只有板能保证「任何图标都有边界」。图标按比例内缩，深浅图标都不会盖满板。
 *
 * <p><b>未安装 / 取不到图标</b>：板上画通用应用轮廓，整格压暗，名称照旧显示
 * （用户要认得出自己放的是哪个），点击回调照发——由宿主提示「应用未安装」并给移除入口，
 * 不在这里静默吞掉。
 *
 * <p><b>无触摸屏</b>：槽位自身可获焦，方向键在槽位间遍历，确认键触发动作。
 * 焦点描边只由 {@link FocusBreathMotion} 的叠层画一处，图标位背景不再叠第二圈描边。
 */
public class DockAppSlotView extends FrameLayout {

    /** 槽位触发回调，由底栏容器实现。 */
    public interface OnActivate {

        /**
         * 点击 / 确认键：打开该槽位的应用（未安装时由宿主提示并给移除入口）。
         *
         * @param item    槽位绑定的应用，非 null
         * @param present 该应用是否还装着
         */
        void onActivate(AppItem item, boolean present);
    }

    /** 未安装时的压暗档：仍可读，但明显与可用槽位区分开。 */
    private static final float MISSING_ALPHA = 0.42f;

    /** 图标边长占格宽的比例：与 {@link DockQuickButton#ICON_RATIO} 同一档，两段视觉重量一致。 */
    private static final float ICON_RATIO = 0.62f;

    private final ImageView iconView;
    private final TextView labelView;
    /** 本格宽度：0 表示未知（按 Dock 槽位默认宽度算标签预算）。 */
    private int labelWidth;
    /** 本格完整应用名：标签显示与否按它实测，无障碍朗读也用它。 */
    private String labelFull;

    /** 标签阴影模糊半径与下移量：只压出边缘轮廓，不做发光。 */
    private static final float LABEL_SHADOW_RADIUS = 4f;
    private static final float LABEL_SHADOW_DY = 1f;

    /** 图标底衬：浅色圆角板 + 板上的图标，本格独占一个实例（板上要画自己的图标）。 */
    private final AppIconPlate plate;

    private AppItem item;
    private boolean installed = true;
    private OnActivate listener;

    public DockAppSlotView(Context context) {
        super(context);
        LayoutInflater.from(context).inflate(R.layout.view_dock_app_slot, this, true);
        iconView = (ImageView) findViewById(R.id.iv_dock_slot_icon);
        labelView = (TextView) findViewById(R.id.tv_dock_slot_label);
        plate = new AppIconPlate(context);
        iconView.setImageDrawable(plate);
        // 焦点落在槽位本身（与 DockQuickButton 同口径）：容器可获焦，确认键才有落点
        setFocusable(true);
        // （下面挂了 setOnClickListener，View 内部会自行置 clickable）。
        // 设了 touchFocus 之后手指第一下只会把触摸态焦点抢过来、performClick() 被跳过
        // （framework：View.onTouchEvent 的 focusTaken 分支），点应用图标打不开。
        // 方控不受影响：focusable=true 就足以进焦点遍历。
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                dispatch();
            }
        });
        FocusBreathMotion.bind(this);
        PressFeedbackMotion.attach(this);
    }

    /**
     * 绑定一个槽位。
     *
     * 交给 TextView 自己 ellipsize 会在任意字符处截断（实拍里「Calculat,」这种半个标点的尾巴）。
     * 裁剪只影响显示，无障碍朗读仍用完整应用名。
     *
     * @param item    槽位应用；为 null 时整格隐藏
     * @param icon    应用图标，可为 null（回落占位）
     * @param present 应用是否还装着
     */
    public void bind(AppItem item, Drawable icon, boolean present) {
        this.item = item;
        this.installed = present;
        if (item == null) {
            setVisibility(GONE);
            return;
        }
        setVisibility(VISIBLE);
        String fullLabel = item.getLabel() != null ? item.getLabel() : item.getPackageName();
        // 「被切碎的文字」，所以放不下就整条不显示——图标 + contentDescription
        // 已经表达了这一格是什么，方向键的焦点框照旧可定位。
        // 是否放得下按实际像素量（见 applyLabelFit），不靠字数估算。
        labelFull = fullLabel;
        labelView.setText(fullLabel);
        applyLabelFit();
        plate.setIcon(icon, "com.lykeke.launcher".equals(item.getPackageName()));
        setContentDescription(fullLabel);
        setAlpha(present ? 1f : MISSING_ALPHA);
    }

    /**
     *
     * <p><b>为什么标签是弱文字档而不是主文字档</b>：SmartBar 里的标签是辅助信息
     * （应用名），主文字档留给「当前项」与读数。层级不能塌。
     *
     * @param primary  主文字色（本类不用，留给后续加主文字元素时用）
     * @param muted    弱文字色
     * @param mode     日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int primary, int muted, int mode) {
        if (labelView != null) {
            labelView.setTextColor(muted);
            // SmartBar 的底是近透明的，阴影看不出来 —— 但保留一层不亏：
            // 用户若把底栏换成透明底，标签仍然读得清。
            labelView.setShadowLayer(LABEL_SHADOW_RADIUS, 0f, LABEL_SHADOW_DY,
                    getResources().getColor(R.color.wallpaper_text_shadow));
        }
    }

    /**
     * 按本格实际宽度决定标签显不显示：整条放得下才显示，放不下就整条不显示。
     *
     * <p>用 {@link TextView#getPaint()} 实测，不按字数估算——中英文混排、字形宽窄都不同，
     * 估出来的预算迟早偏一格，那正好就是「被切碎的字」。
     */
    private void applyLabelFit() {
        if (labelFull == null || labelFull.isEmpty()) {
            labelView.setVisibility(GONE);
            return;
        }
        if (!getResources().getBoolean(R.bool.dock_show_labels)) {
            labelView.setVisibility(GONE);
            return;
        }
        int available = labelWidth > 0 ? labelWidth : getWidth();
        available -= getPaddingLeft() + getPaddingRight()
                + Math.round(getResources().getDimension(R.dimen.dock_cell_label_margin)) * 2;
        if (available <= 0) {
            labelView.setVisibility(VISIBLE);   // 还没量出尺寸：先按可显示准备，量出后再判
            return;
        }
        boolean fits = labelView.getPaint().measureText(labelFull) <= available;
        labelView.setVisibility(fits ? VISIBLE : GONE);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        applyLabelFit();        // 尺寸定了才知道这一格放不放得下整条应用名
        applyIconSize(w);
    }

    /**
     * 图标按本格宽度取大小：底栏一格 48dp，固定 23.2dp 的图标只占四分之一，
     * 与旁边的快捷键图标一比明显偏小。按比例取 0.62 格宽，与快捷键的视觉重量对齐。
     *
     * @param cellWidth 本格宽度（px）；≤0 时不调整（沿用布局给的尺寸）
     */
    private void applyIconSize(int cellWidth) {
        if (cellWidth <= 0) {
            return;
        }
        int side = Math.round(cellWidth * ICON_RATIO);
        if (side <= 0) {
            return;
        }
        ViewGroup.LayoutParams params = iconView.getLayoutParams();
        if (params != null && params.width == side && params.height == side) {
            return;             // 已经是这个尺寸，不重复触发布局
        }
        iconView.setLayoutParams(new FrameLayout.LayoutParams(side, side,
                android.view.Gravity.CENTER));
        iconView.requestLayout();
    }

    /**
     * 由宿主告知本格的实际宽度：格子换档后标签能不能整条放下要重新判。
     *
     * @param widthPx 格子宽度（px）；≤0 时改用本视图实测宽度
     */
    public void setLabelWidth(int widthPx) {
        this.labelWidth = widthPx;
        applyLabelFit();
    }

    /**
     *
     * <p>本格布局里的默认标签色是 {@code dock_text_tertiary}（白 44%）——那是给
     * <b>Dock 深色胶囊底</b>配的。桌面快捷行没有底色、直接压在壁纸上，
     * 白猫壁纸这类亮底上这行字就基本看不见（实拍里只剩半截笔画）。
     * 快捷行由宿主按日夜档给一个在底上有对比的颜色，Dock 不调本方法、保持原色。
     *
     * @param color 已解析的 ARGB 颜色
     */
    public void setLabelColor(int color) {
        if (labelView != null) {
            labelView.setTextColor(color);
            // 压在壁纸上时给一层深影：亮壁纸上的亮字、暗壁纸上的暗字都能读清。
            // Dock 底是深色胶囊，阴影看不出来，不为此分两套。
            labelView.setShadowLayer(LABEL_SHADOW_RADIUS, 0f, LABEL_SHADOW_DY,
                    getResources().getColor(R.color.wallpaper_text_shadow));
        }
    }

    /** 当前绑定的应用；未绑定时为 null。 */
    public AppItem getItem() {
        return item;
    }

    public void setOnActivate(OnActivate l) {
        this.listener = l;
    }

    /** 点击与确认键的唯一出口：两处都走这里，不各写一份。 */
    private void dispatch() {
        if (item != null && listener != null) {
            listener.onActivate(item, installed);
        }
    }
}
