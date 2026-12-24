package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.motion.NumberRollMotion;
import com.lykeke.launcher.motion.TurnArrowMotion;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.CardChrome;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PagePanelStyle;

import java.util.Locale;

/**
 * 高德地图导航引导卡片视图。
 * 黄金比例左侧大卡片（50%宽度），显示大转向图标、大号路名、车道指引与剩余里程/时间徽章。
 *
 * {@code TireCardView} / {@code VehicleCardView} / {@code MusicCardView}）：<ol>
 *   <li>卡片底交给 {@link CardChrome} 缓存：切档只换一个已有的 {@code Drawable} 引用，
 *       不再每次 {@code setBackgroundResource} 走一遍 XML 解析 + 重建 + requestLayout；</li>
 *   <li>底上再贴一层背景模糊（{@link PagePanelStyle#applyGlassBackground}），
 *       开关关或本机不能模糊时零动作；</li>
 *   <li>档位没变直接 return，整条上色链一次都不走。</li>
 * </ol>
 * 圆角、描边、颜色仍然全部来自既有令牌，一个都没有新造。</p>
 */
public class AmapGuideCardView extends LinearLayout implements AdaptiveGlassCard {

    private ImageView ivTurnIcon;
    private TextView tvCurRoad;
    private TextView tvNextRoad;
    private TextView tvRemainDist;
    private TextView tvRemainTime;
    private TextView tvLaneLabel;
    private LinearLayout llLanesContainer;
    /** inflate 进来的根布局：卡片背景与选中描边设在它身上（焦点在它上，外层收不到焦点态）。 */
    private View contentRoot;
    private CardChrome chrome;
    /** 默认浅色档（日间档），收到日夜切换后由宿主覆写。 */
    private int currentDayNightMode = DayNightHelper.MODE_DAY;
    /** 档位是否已经推过一版（未推过时首帧必须上色，不能被短路吃掉）。 */
    private boolean modeApplied;

    public AmapGuideCardView(Context context) {
        super(context);
        init(context);
    }

    public AmapGuideCardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        LayoutInflater.from(context).inflate(R.layout.view_amap_guide_card, this, true);
        contentRoot = getChildAt(0);
        // 卡片底从这一行起归 CardChrome 管：它在构造时铺一次日间档，
        // 于是原先 init 里那句 setBackgroundResource(bg_card_light_selector) 整条被接管。
        chrome = CardChrome.of(contentRoot);
        ivTurnIcon = findViewById(R.id.iv_turn_icon);
        tvCurRoad = findViewById(R.id.tv_cur_road);
        tvNextRoad = findViewById(R.id.tv_next_road);
        tvRemainDist = findViewById(R.id.tv_remain_dist);
        tvRemainTime = findViewById(R.id.tv_remain_time);
        tvLaneLabel = findViewById(R.id.tv_lane_label);
        llLanesContainer = findViewById(R.id.ll_lanes_container);
        applyPalette();
        // init 已经把出厂浅色档铺上去了，此后宿主再推同档位的切换就该被短路吃掉
        // （另外四张卡片的 day 字段在 init 上色时就已经是「已生效」状态，同一语义）。
        modeApplied = true;
    }

    public void updateGuide(String curRoad, String nextRoad, int iconType, int remainDist, int remainTime) {
        if (tvCurRoad != null) {
            String cur = (curRoad != null && !curRoad.isEmpty())
                    ? curRoad : getContext().getString(R.string.amap_guide_waiting);
            tvCurRoad.setText(cur);
        }
        if (tvNextRoad != null) {
            String next = (nextRoad != null && !nextRoad.isEmpty())
                    ? nextRoad : getContext().getString(R.string.amap_guide_no_route);
            tvNextRoad.setText(next);
        }
        if (tvRemainDist != null) {
            NumberRollMotion.setValue(tvRemainDist, formatDistance(remainDist));
        }
        if (tvRemainTime != null) {
            NumberRollMotion.setValue(tvRemainTime, formatTime(remainTime));
        }
        if (ivTurnIcon != null) {
            ivTurnIcon.setImageResource(resolveTurnIcon(iconType));
            TurnArrowMotion.turnTo(ivTurnIcon, turnDegrees(iconType));
        }
    }

    public void updateDriveWay(int laneCount, int[] laneTypes, int[] laneStatus) {
        if (llLanesContainer == null) {
            return;
        }
        llLanesContainer.removeAllViews();
        if (laneCount <= 0) {
            return;
        }
        int count = Math.min(laneCount, 8);
        for (int i = 0; i < count; i++) {
            boolean isRecommended = (laneStatus != null && i < laneStatus.length && laneStatus[i] == 1);
            View laneView = createLaneIndicator(getContext(), isRecommended, i + 1);
            llLanesContainer.addView(laneView);
        }
    }

    private View createLaneIndicator(Context context, boolean recommended, int laneNum) {
        TextView tv = new TextView(context);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 10, 0);
        tv.setLayoutParams(lp);
        tv.setText(R.string.amap_guide_lane_marker);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        boolean day = currentDayNightMode != DayNightHelper.MODE_NIGHT;
        int laneColorRes = recommended ? (day ? R.color.accent_day : R.color.accent)
                : (day ? R.color.text_secondary_light : R.color.muted_fg_night);
        tv.setTextColor(getResources().getColor(laneColorRes));
        tv.setBackgroundResource(recommended ? R.drawable.bg_lane_recommended : R.drawable.bg_lane_normal);
        tv.setPadding(14, 4, 14, 4);
        return tv;
    }

    /**
     * 日夜主题切换：日间档为浅色档（默认），夜间档保持深色。
     *
     * <p><b>档位没变就直接 return</b>（与另外四张核心卡片同口径）：卡片重刷数据时会频繁走
     * 配色入口，档位没变却重设一遍背景等于把那次重建白白付一遍。
     */
    public void setDayNightMode(int dayNightMode) {
        boolean day = DayNightHelper.isDayMode(dayNightMode);
        if (sameMode(day)) {
            return;                    // 档没变：整条上色链一次都不走
        }
        this.currentDayNightMode = dayNightMode;
        this.modeApplied = true;
        if (chrome != null && chrome.isSoftGlassLook()) {
            setSoftGlassLook(dayNightMode);
            return;
        }
        applyPalette();
    }

    /**
     * 这一次推下来的档位是否与当前已生效的档位一样。
     *
     * <p>比的是「白天 / 夜晚」这个结论而不是原始的 int：{@code DayNightHelper} 有多种模式值
     * 都算日间档，光比 int 会把「同为白天、只是来源不同」判成变档，短路就白写了。
     * 首帧（{@link #modeApplied} 为假）一律返回 false，保证卡片构造完就有一块底。
     */
    private boolean sameMode(boolean day) {
        return modeApplied && DayNightHelper.isDayMode(currentDayNightMode) == day;
    }

    /** 唯一的日夜上色点：背景与静态文字都在这里换，避免两处各写一遍。 */
    private void applyPalette() {
        boolean day = DayNightHelper.isDayMode(currentDayNightMode);
        if (chrome != null && chrome.isSoftGlassLook()) {
            if (chrome != null) {
                chrome.setNight(!day);
            }
            return;
        }
        if (chrome != null) {
            chrome.setNight(!day);                 // 只换引用 + 刷 state，不重建 drawable
        }
        // 玻璃只盖一层背景，开关关 / 本机不能模糊时零动作，底仍是上面那块 CardChrome 的
        PagePanelStyle.applyGlassBackground(contentRoot, !day);
        applyTextColor(tvNextRoad, day ? R.color.text_primary_light : R.color.fg_night);
        applyTextColor(tvCurRoad, day ? R.color.text_secondary_light : R.color.muted_fg_night);
        applyTextColor(tvLaneLabel, day ? R.color.text_muted_light : R.color.muted_fg_night);
        // 剩余距离是这张卡的唯一强调读数（28sp 大字），日间档同样要换深一档
        applyTextColor(tvRemainDist, day ? R.color.accent_day : R.color.accent);
    }

    /** 空视图跳过，避免布局缺件时空指针。 */
    private void applyTextColor(TextView view, int colorRes) {
        if (view != null) {
            view.setTextColor(getResources().getColor(colorRes));
        }
    }


    /**
     *
     * 用户口径「白天模式就是白，黑夜模式就是黑」。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        SoftGlassCardLook.applySoftGlassLook(contentRoot, chrome, mode);
        Resources res = getResources();
        // 旧底 bg_badge_capsule 的填充是 badge_bg_normal（蓝 15% #2638BDF8）——
        // 实拍在地图模式量到徽章底偏蓝，与「主题面纯黑白」冲突（派单 §2.4）。
        int badge = SoftGlassScheme.badgeCapsuleRes(mode);
        applySoftGlassBadge(R.id.ll_remain_dist_badge, badge);
        applySoftGlassBadge(R.id.ll_remain_time_badge, badge);
        applySoftGlassText(tvNextRoad, res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        applySoftGlassText(tvCurRoad, res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        applySoftGlassText(tvLaneLabel, res, SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        // 旧写法在布局里写死 text_muted_light（深灰），夜间档下就是深字压深底，
        // 实拍几乎读不出来。
        applySoftGlassText(waitingLabel(R.id.tv_remain_dist_label), res,
                SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        applySoftGlassText(waitingLabel(R.id.tv_remain_time_label), res,
                SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        // 剩余距离是这张卡的唯一强调读数：走 柔和玻璃 强调色
        applySoftGlassText(tvRemainDist, res, SoftGlassScheme.ROLE_ACCENT, mode);
        applySoftGlassText(tvRemainTime, res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
    }

    /**
     *
     * @return 卡片底所在的视图；布局缺件时返回 null
     */
    public View glassSurface() {
        return contentRoot;
    }

    /**
     *
     * @return 下一条路名视图；布局缺件时返回 null
     */
    public TextView primaryText() {
        return tvNextRoad;
    }

    @Override
    public boolean isSoftGlassLook() {
        return chrome != null && chrome.isSoftGlassLook();
    }

    @Override
    public void setBackdrop(int alpha, Drawable blurredBase) {
        if (chrome != null) {
            chrome.setBackdrop(alpha, blurredBase);
        }
    }

    /** 取一枚标签（布局缺件时返回 null，由 {@link #applySoftGlassText} 静默跳过）。 */
    private TextView waitingLabel(int viewId) {
        return findViewById(viewId);
    }

    /**
     *
     * @param viewId   胶囊的视图 id
     * @param drawable 底 drawable 资源 id（按档）
     */
    private void applySoftGlassBadge(int viewId, int drawable) {
        View badge = findViewById(viewId);
        if (badge != null) {
            badge.setBackgroundResource(drawable);
        }
    }

    /** 按 柔和玻璃 角色刷一个字（自绘视图拿不到 Context 时也有同一个出口）。 */
    private void applySoftGlassText(TextView view, Resources res, int role, int mode) {
        if (view != null) {
            view.setTextColor(SoftGlassCardLook.textColor(res, role, mode));
        }
    }

    private int resolveTurnIcon(int iconType) {
        // 映射高德标准转向图标，统一使用大尺寸自绘矢量资源
        return R.drawable.ic_nav_turn_big;
    }

    /**
     * 高德 {@code ICON} 码值 → 箭头旋转角度（0 = 直行，负数逆时针）。
     *
     * <p>码值分组沿用既有观察记录：2/4/6/65 向左，3/5/7/66 向右，8 掉头，其余按直行。
     * 高德未公开这套码值的完整定义，因此只做「向左 / 向右 / 掉头 / 直行」四档粗分组，
     * 不猜更细的分歧与环岛角度——猜错比不转更糟。</p>
     */
    private static float turnDegrees(int iconType) {
        switch (iconType) {
            case 2:
            case 4:
            case 6:
            case 65:
                return -90f;
            case 3:
            case 5:
            case 7:
            case 66:
                return 90f;
            case 8:
                return 180f;
            default:
                return 0f;
        }
    }

    private String formatDistance(int meters) {
        if (meters <= 0) {
            return getContext().getString(R.string.amap_guide_dist_unknown);
        }
        if (meters >= 1000) {
            float km = meters / 1000f;
            // 显式 Locale：默认 locale 在部分车机上会把小数点渲染成逗号（1,2 km），
            // 与同一行的整数米制文案混排。距离是机器可读数值，固定 Locale.ROOT。
            return getContext().getString(R.string.amap_guide_dist_km,
                    String.format(Locale.ROOT, "%.1f", km));
        }
        return getContext().getString(R.string.amap_guide_dist_m, meters);
    }

    private String formatTime(int seconds) {
        if (seconds <= 0) {
            return getContext().getString(R.string.amap_guide_time_unknown);
        }
        int minutes = seconds / 60;
        if (minutes < 60) {
            return getContext().getString(R.string.amap_guide_time_minutes, Math.max(1, minutes));
        }
        int hours = minutes / 60;
        int remMin = minutes % 60;
        return getContext().getString(R.string.amap_guide_time_hours, hours, remMin);
    }
}
