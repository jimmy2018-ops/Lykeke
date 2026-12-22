package com.lykeke.launcher.dockoverlay;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.climate.IClimateModel;
import com.lykeke.launcher.desktop.AppIconPlate;
import com.lykeke.launcher.desktop.AppIcons;
import com.lykeke.launcher.desktop.AppItem;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 悬浮 Dock 展开态那一行（UI 表现层）：应用槽位 + 车控读数 + 时间 + 当前播放（含控制三键）。
 *
 * <p><b>一行四段</b>：左边应用槽位（最多 {@link DockOverlayStyle#MAX_APP_SLOTS} 个，
 * 清单来自既有 {@code desktop/DockAppSlots}）、车控读数（主驾温度 / 风量 / 座椅加热，
 *
 * <p><b>播放段的三键只在有真实媒体信息时出现</b>：判据是
 * {@link DockOverlayMediaState#controlsAvailable()}，没有曲目时整组 {@code GONE}，
 * 只剩既有占位「暂无媒体信息」。<b>不显示灰色假按钮</b>——点了没反应的键比没有更糟。
 * 三键全部触摸、永不获焦（见 {@link DockOverlayMediaControls}）。
 *
 * <p><b>启动应用不在本类</b>：本类只把「点了第几格」报给宿主，由宿主调既有
 * {@code desktop/LauncherManager#launchApp}。{@code dockoverlay} 包里因此一个
 * {@code startActivity} 都没有，路由规则仍只有那一处实现。播放键同理：本类只报
 * {@link Host#onMediaAction(int)}，真正发广播的是宿主的 {@code domain/MediaKeys}。
 *
 * <p><b>输入方式：触摸 + 方向键两套，走完同一批格子</b>（目标四类车机全有触摸屏，见项目约定 §1）：
 * 触摸直接点格子；格子的原生点击同时就是确认键 / 旋钮的落点，两套输入不各写一份。
 * 悬浮 Dock 窗口本身 {@code FLAG_NOT_FOCUSABLE}、不抢焦点（PM 裁决 #1），
 * 所以这里的焦点能力只在<b>桌面底栏与设置页预览</b>那两处同一份 {@code DockOverlayRow} 里兑现；
 * 悬浮窗上方向键始终归下面那个应用。焦点一变就回调 {@link Host#onInteraction()}
 * 重置自动收回倒计时，因此触摸操作与按键操作对倒计时的语义一致。
 *
 * <p><b>图标现取</b>：图标经 {@link AppIconPlate} 衬在浅色圆角板上（与桌面 Dock 同一份实现），
 * 本工程不存任何第三方应用的位图（C 类红线）。取不到图标时板上画通用轮廓。
 */
class DockOverlayRow extends LinearLayout {

    /** 宿主回调。 */
    interface Host {

        /**
         * 第几格被点了。
         *
         * @param index 应用槽位下标，落在当前清单范围内
         */
        void onAppSlotActivate(int index);

        /**
         * 播放控制三键里某一个被点了。
         *
         * @param action {@link DockOverlayMediaControls#ACTION_PREVIOUS} /
         *               {@link DockOverlayMediaControls#ACTION_PLAY_PAUSE} /
         *               {@link DockOverlayMediaControls#ACTION_NEXT}
         */
        void onMediaAction(int action);

        /** 展开态里发生了操作（焦点移动）：重置自动收回倒计时。 */
        void onInteraction();

        /** 点了展开态右侧「回桌面」按钮。 */
        void onHomeRequested();
    }

    /** 时间固定两位、固定中文环境：车机界面全中文，时间不受系统 Locale 影响。 */
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.CHINA);

    private final LinearLayout slotRow;
    private final DockOverlayClimateView climateView;
    private final TextView timeView;
    private final DockOverlayMediaControls mediaControls;

    /**
     * 播放文字：歌名 - 歌手。<b>不再自带分隔线</b>——控制组出现时，分隔线的位置要跟着变
     * （文字与三键同属「播放段」，只有段前一根线），所以线的位置由 {@link #mediaDivider}
     * 单独记账，由 {@link #bindMedia(DockOverlayMediaState, Host)} 按有无曲目切换。
     */
    private final TextView mediaView;
    private final TextView mediaIdle;
    private final View mediaDivider;
    private final DockOverlayHomeButton homeButton;

    /** 应用名文字；重建格子时跟着 {@link #slots} 一起换，{@link #applyNight} 也扫它。 */
    private final List<TextView> slotLabels = new ArrayList<TextView>();

    /** 行内全部竖分隔线（含车控读数段自带那条），随日夜档换色。 */
    private final List<View> dividers = new ArrayList<View>();

    private final List<AppItem> slots = new ArrayList<AppItem>();

    /** 当前档位；新建的应用格按它取色，免得「先绑槽位、后挂窗」那一瞬回到夜间令牌。 */
    private boolean night = true;

    DockOverlayRow(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(false);            // 焦点只落在应用格上
        setMinimumHeight(dp(context, R.dimen.dock_overlay_min_height));
        int pad = dp(context, R.dimen.card_padding);
        setPadding(pad, 0, pad, 0);

        slotRow = new LinearLayout(context);
        slotRow.setOrientation(HORIZONTAL);
        slotRow.setGravity(Gravity.CENTER_VERTICAL);
        slotRow.setFocusable(false);
        addView(slotRow, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        // 车控读数插在应用槽位与时间之间；它自带前置分隔线，整段 GONE 时一起消失、不占位。
        climateView = new DockOverlayClimateView(context);
        addView(climateView, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        addDivider(context);

        timeView = label(context, DockOverlayPalette.textRes(true));
        addView(timeView);
        // 播放段前的那根线单独记账：没有曲目时它跟着占位文字一起留，有曲目时
        // 三键并进来、线仍在段前（不额外加线，免得一行里出现两道挨着的竖线）。
        mediaDivider = divider(context, night);
        addView(mediaDivider, dividerParams(context));

        mediaView = label(context, DockOverlayPalette.textRes(true));
        mediaView.setMaxWidth(dp(context, R.dimen.dock_overlay_media_max_width));
        mediaIdle = label(context, DockOverlayPalette.secondaryRes(true));
        mediaIdle.setText(R.string.dock_overlay_media_idle);
        mediaControls = new DockOverlayMediaControls(context);
        addView(mediaView);
        addView(mediaControls);
        addView(mediaIdle);

        addDivider(context);
        homeButton = new DockOverlayHomeButton(context);
        int touch = dp(context, R.dimen.dock_overlay_media_touch);
        addView(homeButton, new LayoutParams(touch, touch));
    }

    /**
     * 按日夜档把整行的文字、图标与分隔线换一遍
     * （时间 / 播放文字 / 播放三键 / 应用名 / 三格读数 / 全部隔线）。
     *
     * <p><b>为什么整行一起换</b>：底由 {@link DockOverlayPlate} 按日夜档画，日间是近白的
     * {@code card_bg_light_alpha}。早期迭代文字写死夜间令牌，白天就成了浅字压浅底；
     * 取色因此只允许走 {@link DockOverlayPalette}，字与底永远同一档。
     * 漏掉这一行就会出现「歌名变深了、图标还是夜间白」。
     *
     * <p><b>图标底板不动</b>：应用槽位的底板是 {@code desktop/AppIconPlate} 画的不透明浅色板，
     * 衬的是第三方图标亮度，与文字色无关。
     *
     * <p><b>幂等、可反复调</b>：每次挂窗 / 重画都会调一次，只为「切档不重开窗口也生效」。
     *
     * @param night true 换夜间令牌，false 换日间令牌
     */
    void applyNight(boolean night) {
        this.night = night;
        int text = color(DockOverlayPalette.textRes(night));
        int secondary = color(DockOverlayPalette.secondaryRes(night));
        int line = color(DockOverlayPalette.dividerRes(night));
        timeView.setTextColor(text);
        mediaView.setTextColor(text);
        mediaIdle.setTextColor(secondary);
        mediaDivider.setBackgroundColor(line);
        mediaControls.applyNight(night);        // 三个自绘图标与文字同档
        homeButton.applyNight(night);
        for (int i = 0; i < slotLabels.size(); i++) {
            slotLabels.get(i).setTextColor(text);
        }
        for (int i = 0; i < dividers.size(); i++) {
            dividers.get(i).setBackgroundColor(line);
        }
        climateView.applyNight(night);      // 三格读数与它自带的前置分隔线
    }

    /**
     * 换应用槽位清单：先裁到上限，再多退少补地重建格子。
     *
     * @param updated 最新清单；null 与空表等价（整段不占位）
     * @param host    点击与操作回调，可为 null
     */
    void bindSlots(List<AppItem> updated, final Host host) {
        slots.clear();
        int count = DockOverlayStyle.slotCount(updated == null ? 0 : updated.size());
        for (int i = 0; i < count; i++) {
            slots.add(updated.get(i));
        }
        slotRow.removeAllViews();
        slotLabels.clear();
        for (int i = 0; i < slots.size(); i++) {
            slotRow.addView(slotView(i, slots.get(i), host));
        }
        slotRow.setVisibility(slots.isEmpty() ? GONE : VISIBLE);
        bindHome(host);
    }

    /** 绑定展开态右侧「回桌面」按钮回调。 */
    void bindHome(final Host host) {
        homeButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (host != null) {
                    host.onHomeRequested();
                }
            }
        });
    }

    /**
     * 绑定车控读数段：模型与点击回调都由宿主注入，本类不自取。
     *
     * @param model      空调状态机，null 表示没有数据源（整段不显示）
     * @param onActivate 点读数段时的回调，可为 null
     */
    void bindClimate(IClimateModel model, Runnable onActivate) {
        climateView.bind(model, onActivate);
    }

    /** 摘掉车控读数段的监听；窗口摘掉时由宿主调用，幂等。 */
    void unbindClimate() {
        climateView.unbind();
    }

    /**
     * 刷新时间行。
     *
     * @param now 当前时刻；null 时清空（不放上一次留下的时间）
     */
    void bindClock(Date now) {
        timeView.setText(now == null ? "" : timeFormat.format(now));
    }

    /**
     * 刷新「当前播放」：文字 + 三个控制键，由同一个状态对象一次性给出。
     *
     * 「键要不要出现」与「文字显示什么」必须来自同一个判断，否则迟早出现
     * 「有歌名但没键」或「没歌名却有键」的半截状态。判断本身在业务层
     * {@link DockOverlayMediaState}，本类只照做。
     *
     * @param state 媒体状态；null 等价于「没有曲目」
     * @param host  三键的点击回调；null 时键照样显示但点了不做事（设置页预览）
     */
    void bindMedia(DockOverlayMediaState state, final Host host) {
        DockOverlayMediaState current = state == null ? DockOverlayMediaState.none() : state;
        boolean has = current.hasTrack();
        mediaView.setText(has ? current.line() : "");
        mediaView.setVisibility(has ? VISIBLE : GONE);
        mediaIdle.setVisibility(has ? GONE : VISIBLE);
        mediaControls.bind(current, host == null ? null : mediaHost(host));
    }

    /**
     * 把行级宿主收窄成三键宿主：三键只报动作，真正做事的是宿主。
     *
     * <p>不让三键直接持有行级 {@code Host}，是为了让「控制组只能触发媒体动作」这件事
     * 在类型上就成立——它拿不到 {@code onAppSlotActivate}，也就不会有人在图标里
     * 误调一次 {@code startActivity}（本包红线）。
     */
    private static DockOverlayMediaControls.Host mediaHost(final Host host) {
        return new DockOverlayMediaControls.Host() {
            @Override
            public void onMediaAction(int action) {
                host.onMediaAction(action);
            }
        };
    }

    // ---------------- 内部 ----------------

    /** 单个应用格：图标板 + 一行应用名，可点、可获焦，焦点移动回报宿主。 */
    private View slotView(final int index, AppItem item, final Host host) {
        LinearLayout cell = new LinearLayout(getContext());
        cell.setOrientation(VERTICAL);
        cell.setGravity(Gravity.CENTER);
        // 触摸态下**不**自己抢焦点：这一格在触摸时抢焦点会让 ACTION_DOWN 之后
        // 立刻触发一次布局/焦点变化，OnClickListener 的点击被当作已取消，点下去没有任何反应
        // （API 19 模拟器实测：日志里只有 onInteraction，没有 onAppSlotActivate）。
        // 按键路径仍然要能走到这里，所以 keep focusable=true、只关掉 touch mode 那一半。
        cell.setFocusable(true);
        cell.setFocusableInTouchMode(false);
        int gap = dp(getContext(), R.dimen.dock_overlay_slot_padding_v);
        cell.setPadding(0, gap, 0, gap);

        AppIconPlate plate = new AppIconPlate(getContext());
        plate.setIcon(AppIcons.resolve(getContext(), item.getPackageName()).icon());
        ImageView icon = new ImageView(getContext());
        icon.setImageDrawable(plate);
        int iconSize = dp(getContext(), R.dimen.dock_overlay_slot_icon);
        cell.addView(icon, new LayoutParams(iconSize, iconSize));

        TextView name = label(getContext(), DockOverlayPalette.textRes(night));
        name.setText(labelOf(item));
        // 标签宽度按「三个字」算（3 × text_card_body），四个字起走省略号。
        // 为什么不是按图标宽：三字要 42px，图标只有 40px，按图标宽限会把「高德地图」
        // 压成「高…」，只剩一个字，比切半个字更糟。
        // 格子定宽、全排同宽：格子宽度决定步距，若让格子随名字长短自己撑开，
        // 各格宽度不一、图标就错位。这里统一给「三字宽」的定宽 + 右边距，
        // 图标在格内居中，面板是 WRAP_CONTENT，整体略宽但不裁字。
        // 上限只保证「三字完整」，不加步距钳位：字号变大时格子与面板一起变大是预期行为。
        // 先乘再向上取整：`3 * (int) px` 把单字的截断误差放大三倍——fontScale 1.15 时
        // 16.1px 截成 16、三字上限 48 < 实际 48.3，第三个字照样被切。
        int labelWidth =
                (int) Math.ceil(3 * getContext().getResources().getDimension(R.dimen.text_card_body));
        name.setMaxWidth(labelWidth);
        cell.addView(name);
        slotLabels.add(name);

        cell.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (host != null) {
                    host.onAppSlotActivate(index);
                }
            }
        });
        cell.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus && host != null) {
                    host.onInteraction();
                }
            }
        });
        // 格子定宽（三字宽），不随名字长短变——步距一致，图标才对得齐。
        LayoutParams lp = new LayoutParams(labelWidth, LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(getContext(), R.dimen.nav_bar_slot_margin);
        cell.setLayoutParams(lp);
        return cell;
    }

    /** 应用名：没有名称时退到包名，绝不留空格子。 */
    private static String labelOf(AppItem item) {
        if (item == null) {
            return "";
        }
        String label = item.getLabel();
        return label != null && !label.trim().isEmpty() ? label : item.getPackageName();
    }

    /** 文本行：字号与文字色都走既有 dimens / colors，本类不写任何色值。 */
    private static TextView label(Context context, int colorRes) {
        TextView view = new TextView(context);
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                context.getResources().getDimension(R.dimen.text_card_body));
        view.setTextColor(context.getResources().getColor(colorRes));
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setSingleLine(true);
        // 放不下就整字截断加省略号（界面规范 §10.7）。只设 singleLine 会把半个字硬切在边界上。
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    /** 段间竖分隔线：纯装饰，不参与焦点遍历。包内可见：车控读数段也用它，不另画一条。 */
    static View divider(Context context, boolean night) {
        View view = new View(context);
        view.setBackgroundColor(context.getResources().getColor(DockOverlayPalette.dividerRes(night)));
        view.setFocusable(false);
        return view;
    }

    /** 加一条分隔线并记账：{@link #applyNight} 要能把它一起换色。 */
    private void addDivider(Context context) {
        View view = divider(context, night);
        addView(view, dividerParams(context));
        dividers.add(view);
    }

    /** 取色：本类不写任何色值，全部来自 {@link DockOverlayPalette}。 */
    private int color(int colorRes) {
        return getResources().getColor(colorRes);
    }

    /** 与 {@link #divider(Context, boolean)} 配套的布局参数；读数段复用同一份尺寸，不写第二遍。 */
    static LayoutParams dividerParams(Context context) {
        LayoutParams lp = new LayoutParams(
                context.getResources().getDimensionPixelSize(R.dimen.dock_segment_divider_width),
                context.getResources().getDimensionPixelSize(R.dimen.dock_segment_divider_height));
        int margin = context.getResources()
                .getDimensionPixelSize(R.dimen.dock_segment_divider_margin);
        lp.leftMargin = margin;
        lp.rightMargin = margin;
        return lp;
    }

    private static int dp(Context context, int dimenRes) {
        return context.getResources().getDimensionPixelSize(dimenRes);
    }
}
