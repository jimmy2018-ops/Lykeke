package com.lykeke.launcher.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ambient.AmbientFeature;
import com.lykeke.launcher.domain.ambient.AmbientPageListener;
import com.lykeke.launcher.domain.ambient.AmbientPageResult;
import com.lykeke.launcher.domain.ambient.AmbientStateSnapshot;
import com.lykeke.launcher.domain.ambient.AmbientZoneId;
import com.lykeke.launcher.domain.ambient.AmbientDomainStatus;
import com.lykeke.launcher.domain.ambient.DomainIntValue;
import com.lykeke.launcher.domain.ambient.IAmbientAccessGate;
import com.lykeke.launcher.domain.ambient.IAmbientPageSession;
import com.lykeke.launcher.domain.ambient.IAmbientSessionProvider;

import java.util.List;
import java.util.concurrent.Executor;

/**
 *
 * <p>严格遵守分层与并发边界（ARCHITECTURE.md §2.24.8 / §2.24.8.1）：
 * <ul>
 *   <li>只消费 {@link IAmbientSessionProvider}、{@link IAmbientPageSession} 与不可变领域结果，
 *       不直接创建或持有 controller/adapter/prefs/data 类型；</li>
 *   <li>主线程通过 {@link Handler#post(Runnable)} 异步接收回调，禁止内联执行，
 *       消费前复核句柄绑定、未关闭状态、generation 一致性与准入；</li>
 *   <li>Pending 阶段所有控制按钮严格禁控（不可点击、不可长按、不可聚焦、alpha=0.45f），
 *       零 {@code request*} 调用，不虚构物理分区与读回数值；</li>
 *   <li>顶栏返回、系统 BACK、Dialog dismiss、弹层替换、视图移除、宿主销毁、准入撤销
 *       均统一收口到幂等 {@link #closeSession()}。</li>
 * </ul>
 */
public class AmbientLightPage extends LinearLayout
        implements PageOverlay.OverlayLifecycle, PageOverlay.ResumeCheck, AmbientPageListener {

    private final AmbientLightUiState state = new AmbientLightUiState();
    private final IAmbientAccessGate accessGate;
    private final View.OnClickListener onClose;
    private final IAmbientPageSession session;

    private PageGlassBinder glass;
    private boolean closeDispatched;
    private boolean lastStacked;

    private View channelBadgeBox;
    private View channelDot;
    private TextView channelBadgeText;
    private Button btnRefresh;
    private Button btnClose;
    private View navMaster;
    private View barMaster;
    private View dotMaster;
    private TextView badgeMaster;
    private View navMusicSync;
    private View barMusicSync;
    private View dotMusicSync;
    private TextView badgeMusicSync;
    private LinearLayout zonesContainer;
    private TextView zonesEmptyText;
    private AmbientLightLayout splitBody;
    private LinearLayout rightWorkbench;
    private TextView detailTitle;
    private View detailDivider;
    private Button btnDetailAction;
    private LinearLayout cardsRow;
    private View cardObserved;
    private View cardsGap;
    private View cardPrefs;
    private TextView obsMasterText;
    private TextView obsColorText;
    private TextView prefMasterText;
    private TextView prefDetailText;
    private View bottomBar;
    private View bottomDot;
    private TextView bottomStatusText;

    /**
     * 生产构造：使用异步主线程 Handler 投递器，并默认接入既有
     * {@link FeatureAccess} + {@link EffectiveGate} 准入门。
     *
     * @param context  宿主 Context
     * @param provider 进程级会话提供者（来自 {@code LauncherApp} 懒 getter）
     * @param onClose  关闭弹层回调
     */
    public AmbientLightPage(Context context, IAmbientSessionProvider provider,
                            View.OnClickListener onClose) {
        this(context, provider, createMainHandlerDelivery(),
                createDefaultAccessGate(), onClose);
    }

    /** 便于测试注入投递器与准入门的构造入口；未传 gate 时仍回落默认领域门。 */
    AmbientLightPage(Context context, IAmbientSessionProvider provider,
                     Executor delivery, IAmbientAccessGate accessGate,
                     View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.accessGate = accessGate != null ? accessGate : createDefaultAccessGate();
        this.onClose = onClose;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_ambient_light, this, true);
        }
        collectViews();
        bindInteractions();
        bindGlass();
        this.session = openSession(provider, delivery);
        renderAll();
        bindFocusChain();
    }

    private static IAmbientAccessGate createDefaultAccessGate() {
        return new IAmbientAccessGate() {
            @Override
            public boolean canOpen() {
                return FeatureAccess.canOpen(
                        FeatureFlags.FEATURE_AMBIENT_LIGHT, EffectiveGate.get());
            }
        };
    }

    private static Executor createMainHandlerDelivery() {
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        return new Executor() {
            @Override
            public void execute(Runnable command) {
                if (command != null) {
                    mainHandler.post(command);
                }
            }
        };
    }

    private IAmbientPageSession openSession(IAmbientSessionProvider provider, Executor delivery) {
        if (!isAccessAllowed()) {
            state.markClosed();
            return null;
        }
        if (provider == null || delivery == null) {
            state.applyResult(AmbientPageResult.failed(0L));
            return null;
        }
        return provider.open(delivery, this);
    }

    private void collectViews() {
        channelBadgeBox = findViewById(R.id.ambient_channel_badge);
        channelDot = findViewById(R.id.v_ambient_channel_dot);
        channelBadgeText = findViewById(R.id.tv_ambient_channel_badge);
        btnRefresh = findViewById(R.id.btn_ambient_refresh);
        btnClose = findViewById(R.id.btn_ambient_close);
        navMaster = findViewById(R.id.ambient_nav_master);
        barMaster = findViewById(R.id.v_ambient_bar_master);
        dotMaster = findViewById(R.id.v_ambient_dot_master);
        badgeMaster = findViewById(R.id.tv_ambient_badge_master);
        navMusicSync = findViewById(R.id.ambient_nav_music_sync);
        barMusicSync = findViewById(R.id.v_ambient_bar_music_sync);
        dotMusicSync = findViewById(R.id.v_ambient_dot_music_sync);
        badgeMusicSync = findViewById(R.id.tv_ambient_badge_music_sync);
        zonesContainer = findViewById(R.id.ambient_zones_container);
        zonesEmptyText = findViewById(R.id.tv_ambient_zones_empty);
        collectWorkbenchViews();
    }

    private void collectWorkbenchViews() {
        splitBody = findViewById(R.id.ambient_split_body);
        rightWorkbench = findViewById(R.id.ambient_right_workbench);
        detailTitle = findViewById(R.id.tv_ambient_detail_title);
        detailDivider = findViewById(R.id.v_ambient_detail_divider);
        btnDetailAction = findViewById(R.id.btn_ambient_detail_action);
        cardsRow = findViewById(R.id.ambient_cards_row);
        cardObserved = findViewById(R.id.ambient_card_observed);
        cardsGap = findViewById(R.id.v_ambient_cards_gap);
        cardPrefs = findViewById(R.id.ambient_card_prefs);
        obsMasterText = findViewById(R.id.tv_ambient_obs_master);
        obsColorText = findViewById(R.id.tv_ambient_obs_color);
        prefMasterText = findViewById(R.id.tv_ambient_pref_master);
        prefDetailText = findViewById(R.id.tv_ambient_pref_detail);
        bottomBar = findViewById(R.id.ambient_bottom_bar);
        bottomDot = findViewById(R.id.v_ambient_bottom_dot);
        bottomStatusText = findViewById(R.id.tv_ambient_bottom_status);
    }

    private void bindInteractions() {
        if (btnClose != null) {
            btnClose.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeAndNotifyHost();
                }
            });
        }
        if (btnRefresh != null) {
            btnRefresh.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    onRefreshClicked();
                }
            });
        }
        bindNavClicks();
        bindResponsiveSplit();
        enforcePendingDisabledControl();
    }

    private void bindNavClicks() {
        if (navMaster != null) {
            navMaster.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    state.selectMaster();
                    renderAll();
                }
            });
        }
        if (navMusicSync != null) {
            navMusicSync.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    state.selectMusicSync();
                    renderAll();
                }
            });
        }
    }

    private void bindResponsiveSplit() {
        if (splitBody != null) {
            splitBody.setOnRightContentMeasuredListener(
                    new AmbientLightLayout.OnRightContentMeasuredListener() {
                        @Override
                        public void onRightContentMeasured(int rightContentWidthPx) {
                            updateSubCardsOrientation(rightContentWidthPx);
                        }
                    });
        }
        if (rightWorkbench == null) {
            return;
        }
        rightWorkbench.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                int contentWidth = AmbientLightLayout.rightContentWidthPx(
                        r - l, v.getPaddingLeft(), v.getPaddingRight());
                updateSubCardsOrientation(contentWidth);
            }
        });
    }

    private void updateSubCardsOrientation(int widthPx) {
        if (getContext() == null) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        boolean stack = AmbientLightUiState.shouldStackSubCards(widthPx, density);
        if (stack == lastStacked) {
            return;
        }
        lastStacked = stack;
        int gapPx = getResources().getDimensionPixelSize(R.dimen.card_spacing);
        AmbientLightChrome.updateSubCardsLayout(
                cardsRow, cardObserved, cardsGap, cardPrefs, stack, gapPx);
    }

    private void bindGlass() {
        if (getContext() == null) {
            return;
        }
        if (glass == null) {
            glass = new PageGlassBinder(this, R.id.page_ambient_root)
                    .withFrostedGlass(true)
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChromeTheme();
                        }
                    });
        }
        glass.bind();
    }

    private void bindFocusChain() {
        FocusChain.link(this, btnRefresh, btnClose);
    }

    @Override
    public void onResult(AmbientPageResult result) {
        if (result == null || state.isClosed() || session == null
                || session.isClosed() || result.generation != session.generation()) {
            return;
        }
        if (!isAccessAllowed()) {
            closeAndNotifyHost();
            return;
        }
        if (result.kind == AmbientPageResult.Kind.DENIED) {
            closeAndNotifyHost();
            return;
        }
        state.applyResult(result);
        renderAll();
    }

    @Override
    public void onOverlayClosed() {
        closeSession();
    }

    @Override
    public boolean onHostResumeCheck() {
        return !state.isClosed() && isAccessAllowed();
    }

    @Override
    protected void onDetachedFromWindow() {
        closeSession();
        super.onDetachedFromWindow();
    }

    void onRefreshClicked() {
        if (state.isClosed() || session == null || session.isClosed()
                || !state.canTriggerRefresh()) {
            return;
        }
        if (!isAccessAllowed()) {
            closeAndNotifyHost();
            return;
        }
        state.markRefreshing();
        renderRefreshButton();
        renderBottomBar();
        session.refresh();
    }

    private boolean isAccessAllowed() {
        return accessGate != null && accessGate.canOpen();
    }

    /** 幂等关闭会话并摘除玻璃主题监听，不等待后台 release 返回。 */
    public void closeSession() {
        if (!state.isClosed()) {
            state.markClosed();
        }
        if (session != null && !session.isClosed()) {
            session.close();
        }
        if (glass != null) {
            glass.unbind();
        }
    }

    private void closeAndNotifyHost() {
        closeSession();
        if (!closeDispatched && onClose != null) {
            closeDispatched = true;
            onClose.onClick(this);
        }
    }

    private void renderAll() {
        if (getContext() == null) {
            return;
        }
        renderTopBar();
        renderLeftIndex();
        renderRightWorkbench();
        renderBottomBar();
        applyChromeTheme();
    }

    private void renderTopBar() {
        if (channelBadgeText != null) {
            channelBadgeText.setText(state.channelBadgeTextRes());
        }
        AmbientLightChrome.paintStatusDot(channelDot, state.channelTone());
        renderRefreshButton();
    }

    private void renderRefreshButton() {
        if (btnRefresh == null) {
            return;
        }
        boolean refreshing = state.isRefreshing();
        boolean enabled = state.canTriggerRefresh();
        btnRefresh.setText(refreshing
                ? R.string.ambient_action_refreshing : R.string.ambient_action_refresh);
        btnRefresh.setEnabled(enabled);
        btnRefresh.setAlpha(enabled ? 1f : AmbientLightUiState.DISABLED_ALPHA);
    }

    private void renderLeftIndex() {
        if (badgeMaster != null) {
            badgeMaster.setText(state.masterBadgeTextRes());
        }
        if (badgeMusicSync != null) {
            badgeMusicSync.setText(state.musicSyncBadgeTextRes());
        }
        updateAnomalyDot(dotMaster, state.hasAnomalyFor(AmbientFeature.MASTER_POWER));
        updateAnomalyDot(dotMusicSync, state.hasAnomalyFor(AmbientFeature.MUSIC_SYNC));
        renderZonesList();
    }

    private void renderZonesList() {
        if (zonesContainer == null) {
            return;
        }
        for (int i = zonesContainer.getChildCount() - 1; i >= 0; i--) {
            View child = zonesContainer.getChildAt(i);
            if (child != zonesEmptyText) {
                zonesContainer.removeViewAt(i);
            }
        }
        List<AmbientZoneId> zones = state.sortedZones();
        if (zonesEmptyText != null) {
            zonesEmptyText.setVisibility(zones.isEmpty() ? VISIBLE : GONE);
        }
        AmbientLightChrome.ZoneClickListener clickListener =
                new AmbientLightChrome.ZoneClickListener() {
                    @Override
                    public void onZoneSelected(AmbientZoneId zone) {
                        state.selectZone(zone);
                        renderAll();
                    }
                };
        for (AmbientZoneId zone : zones) {
            zonesContainer.addView(AmbientLightChrome.buildZoneRow(
                    getContext(), getResources(), zone, clickListener));
        }
    }

    private void renderRightWorkbench() {
        renderDetailTitle();
        enforcePendingDisabledControl();
        if (btnDetailAction != null) {
            btnDetailAction.setText(state.detailActionTextRes());
        }
        renderObservedCard();
        renderPrefsCard();
    }

    private void renderDetailTitle() {
        if (detailTitle == null) {
            return;
        }
        String key = state.selectedKey();
        if (AmbientLightUiState.KEY_MUSIC_SYNC.equals(key)) {
            detailTitle.setText(R.string.ambient_item_music_sync);
            return;
        }
        AmbientZoneId zone = state.selectedZoneOrNull();
        if (zone != null) {
            detailTitle.setText(zone.key);
            return;
        }
        detailTitle.setText(R.string.ambient_item_master);
    }

    private void enforcePendingDisabledControl() {
        if (btnDetailAction == null) {
            return;
        }
        btnDetailAction.setEnabled(state.isSelectedControlEnabled());
        btnDetailAction.setClickable(false);
        btnDetailAction.setLongClickable(false);
        btnDetailAction.setFocusable(false);
        btnDetailAction.setFocusableInTouchMode(false);
        btnDetailAction.setAlpha(AmbientLightUiState.DISABLED_ALPHA);
    }

    private void renderObservedCard() {
        AmbientStateSnapshot.VehicleObserved obs = state.snapshot().observed;
        if (obsMasterText != null) {
            obsMasterText.setText(state.hasObservedMaster()
                    ? getContext().getString(R.string.ambient_obs_master_value,
                            String.valueOf(obs.masterPower.readValue()))
                    : getContext().getString(R.string.ambient_obs_master_unknown));
        }
        if (obsColorText != null) {
            obsColorText.setText(state.hasObservedColor()
                    ? getContext().getString(R.string.ambient_obs_color_value,
                            obs.color.readValue())
                    : getContext().getString(R.string.ambient_obs_color_unknown));
        }
    }

    private void renderPrefsCard() {
        if (prefMasterText != null) {
            prefMasterText.setText(state.prefMasterTextRes());
        }
        if (prefDetailText != null) {
            renderSelectedPrefDetail();
        }
    }

    private void renderSelectedPrefDetail() {
        AmbientStateSnapshot.UserPreferences prefs = state.snapshot().preferences;
        String key = state.selectedKey();
        if (AmbientLightUiState.KEY_MUSIC_SYNC.equals(key)) {
            DomainIntValue v = prefs == null ? DomainIntValue.unknown() : prefs.musicSync;
            boolean verified = v != null && v.status() == AmbientDomainStatus.VERIFIED;
            prefDetailText.setText(verified
                    ? getContext().getString(R.string.ambient_pref_music_value, v.readValue())
                    : getContext().getString(R.string.ambient_pref_music_unset));
            return;
        }
        AmbientZoneId zone = state.selectedZoneOrNull();
        if (zone != null) {
            Boolean zOn = prefs == null ? null : prefs.zonePowerOf(zone);
            prefDetailText.setText(zOn == null
                    ? R.string.ambient_pref_zone_unset
                    : (Boolean.TRUE.equals(zOn)
                            ? R.string.ambient_pref_zone_on : R.string.ambient_pref_zone_off));
            return;
        }
        prefDetailText.setText("");
    }

    private void renderBottomBar() {
        if (bottomStatusText != null) {
            bottomStatusText.setText(state.bottomStatusTextRes());
        }
        AmbientLightChrome.paintStatusDot(bottomDot, state.bottomTone());
    }

    private void applyChromeTheme() {
        AmbientLightChrome.applyChromeTheme(this, rightWorkbench, bottomBar, channelBadgeBox,
                btnDetailAction, detailDivider, navMaster, barMaster,
                navMusicSync, barMusicSync, zonesContainer, state);
        renderRefreshButton();
    }

    private void updateAnomalyDot(View dot, boolean visible) {
        if (dot == null) {
            return;
        }
        dot.setVisibility(visible ? VISIBLE : GONE);
        if (visible) {
            AmbientLightChrome.paintStatusDot(dot, AmbientLightUiState.StatusTone.DANGER);
        }
    }

    /** 供单测读取当前 UI 状态模型。 */
    AmbientLightUiState uiState() {
        return state;
    }
}
