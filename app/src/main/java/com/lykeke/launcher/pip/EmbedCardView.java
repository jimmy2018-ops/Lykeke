package com.lykeke.launcher.pip;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.desktop.AppIconPlate;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PagePanelStyle;

/**
 *
 * <p><b>它长什么样</b>：上半是目标应用的图标 + 名字，下半一句状态话——
 * 能嵌时是「按确认键打开 XX」，不能嵌时是置灰的「这台车机的安卓版本太低（安卓 4.4），
 * 放不进别的应用画面」这类具体理由。三种空 / 灰状态都画得出来，<b>不白屏、不崩</b>。
 *
 * <p><b>只做表现</b>：本类不判断版本、不查包管理器、不落盘、不认识 {@code Rect}。
 * 能不能嵌由 {@link IEmbedWindowController#canEmbed()} 一次判死，理由文案由宿主选好传进来；
 * 本类只负责画，并把「用户点了/按了确认键」经 {@link OnActivate} 交回宿主。
 *
 * <p><b>置灰但不失灵</b>：不能嵌时卡片压到 {@link #DISABLED_ALPHA} 并且<b>仍然可点</b>——
 * 点下去宿主给一句人话理由（轻提示，不弹按钮式弹窗）。灰色死格子等于把信息删掉，
 * 用户永远不知道「为什么不行」。
 *
 * <p><b>焦点</b>：卡片本体是焦点落点（与其它磁贴同一口径），方向键能停上来、
 * 确认键能触发；图标与文字都不抢焦点，否则旋钮会掉进子视图出不来。
 */
public class EmbedCardView extends LinearLayout {

    /** 卡片内边距（dp）：与 {@code WidgetTileView} 同一档，不新增 dimens。 */
    private static final int PADDING_DP = 10;

    /** 图标边长（dp）。 */
    private static final int ICON_DP = 40;

    /** 不能嵌时整块的透明度：与 {@code FeatureAccess.DISABLED_ALPHA} 同值同口径。 */
    public static final float DISABLED_ALPHA = 0.4f;

    /** 目标应用图标（浅色圆角板上画，深色界面也立得住）。 */
    private final AppIconPlate iconPlate;

    /** 目标应用名字；未选应用时是「还没有选应用」一类的空态。 */
    private final TextView nameView;

    /** 状态行：能嵌时是操作提示，不能嵌时是具体理由。 */
    private final TextView statusView;

    /** 图标 + 名字那一行的容器；空态时整行收起。 */
    private final LinearLayout identityRow;

    /** 当前是否日间档，默认与桌面出厂浅色档一致。 */
    private boolean day = true;

    /** 确认键 / 点按回调：由宿主接到「选应用 / 打开 / 给理由」。 */
    private OnClickListener activateListener;

    private View embedded;

    public EmbedCardView(Context context) {
        this(context, null);
    }

    public EmbedCardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        int pad = Math.round(PADDING_DP * getResources().getDisplayMetrics().density);
        setPadding(pad, pad, pad, pad);
        // 卡片是焦点落点：旋钮要能停上来，确认键进动作出口。
        //
        // 挂了 setOnClickListener（见本构造器末尾那段），是「可点条目」。
        // 设了它之后手指第一下只会把触摸态焦点抢过来、performClick() 被跳过
        // （framework：View.onTouchEvent 的 focusTaken 分支），整卡点不动。
        // 方控不受影响：focusable=true 就足以进焦点遍历。
        setFocusable(true);
        TextView title = newText(R.dimen.text_card_body);
        title.setText(R.string.tile_embed_title);
        identityRow = new LinearLayout(context);
        identityRow.setOrientation(HORIZONTAL);
        identityRow.setGravity(Gravity.CENTER_VERTICAL);
        iconPlate = new AppIconPlate(context, null);
        ImageView icon = new ImageView(context);
        icon.setImageDrawable(iconPlate);
        icon.setFocusable(false);
        int iconPx = Math.round(ICON_DP * getResources().getDisplayMetrics().density);
        identityRow.addView(icon, new LinearLayout.LayoutParams(iconPx, iconPx));
        nameView = newText(R.dimen.text_card_title);
        nameView.setPadding(pad, 0, 0, 0);
        identityRow.addView(nameView,
                new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        statusView = newText(R.dimen.text_card_body);
        statusView.setSingleLine(false);
        statusView.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        addView(title, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(identityRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(statusView, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        setOnClickListener(v -> {
            if (activateListener != null) {
                activateListener.onClick(v);
            }
        });
        setDayNightMode(DayNightHelper.MODE_DAY);
        showNoTarget();
    }

    // ---------------- 内容 ----------------

    /** 还没有选目标应用：收起身份行，只给一句「按确认键去挑一个」。 */
    public void showNoTarget() {
        identityRow.setVisibility(GONE);
        statusView.setText(R.string.tile_embed_empty);
        applyEnabled(true);
    }

    /**
     * 能嵌：显示目标应用的图标与名字，状态行给操作提示。
     *
     * @param label 目标应用名字；空白时只用通用图标，名字行不显示
     * @param icon  目标应用图标；null 时板上画通用轮廓
     * @param hint  状态行文案（已本地化）；null 时用默认提示
     */
    public void showReady(CharSequence label, Drawable icon, CharSequence hint) {
        showIdentity(label, icon);
        statusView.setText(hint == null || hint.length() == 0
                ? getResources().getString(R.string.tile_embed_empty) : hint);
        applyEnabled(true);
    }

    /**
     * 不能嵌：显示目标应用（有的话）并压成置灰态，状态行给具体理由。
     *
     * @param label  目标应用名字；空白时收起身份行
     * @param icon   目标应用图标；可为 null
     * @param reason 已本地化的具体理由（版本太低 / 本车机未开放多窗口）
     */
    public void showDisabled(CharSequence label, Drawable icon, CharSequence reason) {
        if (label == null || label.length() == 0) {
            identityRow.setVisibility(GONE);
        } else {
            showIdentity(label, icon);
        }
        statusView.setText(reason == null ? "" : reason);
        applyEnabled(false);
    }

    /** 当前是否置灰（宿主与单测核对用）。 */
    public boolean isDisabled() {
        return isDisabled(getAlpha());
    }

    /**
     * 置灰判据本体：整块 alpha 被压到不透明以下即为置灰。
     *
     * <p>抽成 {@code static} 是为了让这条判据能在 JVM 单测里直接压——
     * 本工程没有 Robolectric，{@code View} 在单测里是桩，构造会去取
     * {@code getResources()} 拿到 null 后 NPE，建不出这个视图。
     * 与 {@code ui/VinylCoverView#shouldSpin} 同一口径：把判定抽出来，纯算术可断言。
     *
     * @param alpha 当前整块透明度，1f 为不透明
     * @return true 表示置灰态
     */
    static boolean isDisabled(float alpha) {
        return alpha < 1f;
    }

    /** 确认键 / 点按回调：宿主接到「选应用 / 打开 / 给理由」。 */
    public void setOnActivate(OnClickListener listener) {
        this.activateListener = listener;
    }

    /**
     * 摘掉内嵌画面并还原卡片本来的样子（退出内嵌 / 卡片销毁前调）。
     *
     * <p>必须由宿主在释放虚拟屏之前调：视图先摘，屏再放，顺序反了会让
     * 合成端往一块已经不在视图树里的 surface 上画一帧。
     */
    public void detachEmbedded() {
        if (embedded == null) {
            return;
        }
        removeView(embedded);
        embedded = null;
        identityRow.setVisibility(VISIBLE);
        statusView.setVisibility(VISIBLE);
        setFocusable(true);
    }

    /** 当前是否挂着内嵌画面（宿主据此判断要不要先摘再释放）。 */
    public boolean hasEmbedded() {
        return embedded != null;
    }

    /**
     * 日夜主题切换：日间档浅色底 + 深字，夜间档深色底 + 浅字。
     *
     * <p>底与字色全取 {@code values/} 里既有的令牌与 drawable，不新增颜色 / drawable。
     */
    public void setDayNightMode(int dayNightMode) {
        day = DayNightHelper.isDayMode(dayNightMode);
        nameView.setTextColor(getResources().getColor(
                day ? R.color.text_primary_light : R.color.fg));
        statusView.setTextColor(getResources().getColor(
                day ? R.color.text_secondary_light : R.color.muted_fg_night));
        setBackgroundResource(day
                ? R.drawable.bg_tile_light_selector : R.drawable.bg_tile_night_selector);
        PagePanelStyle.applyGlassBackground(this, !day);
    }

    // ---------------- 内部 ----------------

    /**
     *
     * <p><b>不碰嵌入的内容</b>：那是别的 App 的 SurfaceView，我方没有权力也不该给它换色。
     * <b>只改壳</b>——用户口径说的「小组件透明底」指的是我们给它的那块壳。
     *
     * 用户口径「白天模式就是白，黑夜模式就是黑」。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        setBackgroundResource(SoftGlassScheme.cardGlassRes(mode));
        Resources res = getResources();
        nameView.setTextColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        statusView.setTextColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_MUTED, mode));
    }

    /** 画身份行（图标 + 名字）。 */
    private void showIdentity(CharSequence label, Drawable icon) {
        identityRow.setVisibility(VISIBLE);
        iconPlate.setIcon(icon);
        nameView.setText(label);
    }

    /** 置灰只压整块 alpha：灰色态与正常态用同一份资源，不新增颜色令牌。 */
    private void applyEnabled(boolean enabled) {
        setAlpha(enabled ? 1f : DISABLED_ALPHA);
        setClickable(true);          // 置灰仍可点：点下去给一句人话理由
        setFocusable(true);
    }

    /** 建文本行：字号取 dimens 字号档，颜色统一交给 {@link #setDayNightMode(int)}。 */
    private TextView newText(int textSizeDimen) {
        TextView view = new TextView(getContext());
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(textSizeDimen));
        view.setFocusable(false);
        return view;
    }
}
