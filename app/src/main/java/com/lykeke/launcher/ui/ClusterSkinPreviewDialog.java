package com.lykeke.launcher.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cluster.skin.ClusterSkinState;
import com.lykeke.launcher.cluster.skin.ClusterSkinView;

/**
 * 三带式仪表皮肤的主屏预览弹层：只在主屏演示一组写死的样例，不读写副屏叠加窗与副屏数据。
 *
 * <p><b>为什么独立成一个小类</b>：弹层窗口参数（WindowManager.LayoutParams）、按钮焦点链
 * 与关闭清理都收在这一处，{@link ClusterPositionPage} 只管开关与入口按钮，也不碰窗口尺寸。
 *
 * <p><b>底色口径</b>：{@link ClusterSkinView} 画布是透明的，三张卡是玻璃，
 * 所以画布底下垫一块不透明昼夜底（{@code sg_page_bg_day} / {@code sg_page_bg_night}，
 * 经 {@link PagePanelStyle#pageBackgroundColor} 取色），「白天 / 夜间」钮同时切
 * {@code skinView.setDayMode} 与这块底色。配色只用既有 {@code sg_*} / {@code SoftGlassScheme}
 * 令牌，不写死任何色值。
 */
public final class ClusterSkinPreviewDialog {

    /** 预览卡片宽占屏宽比例：约 92%。 */
    static final float WINDOW_WIDTH_RATIO = 0.92f;

    /** 预览卡片目标宽高比：16:9。 */
    static final float STAGE_ASPECT_RATIO = 16f / 9f;

    private static final int SCREEN_MARGIN_DP = 8;
    private static final int CARD_PAD_DP = 16;
    private static final int HEADER_HEIGHT_DP = 48;
    private static final int HEADER_GAP_DP = 8;
    private static final int BUTTON_SIDE_PAD_DP = 16;
    private static final int TEXT_SP = 16;

    /** BACK 按键决策：放行给默认派发。 */
    static final int BACK_KEY_PASS = 0;
    /** BACK 按键决策：吞掉但不动窗口。 */
    static final int BACK_KEY_CONSUME = 1;
    /** BACK 按键决策：吞掉并关闭弹层。 */
    static final int BACK_KEY_DISMISS = 2;

    private Activity host;
    private Runnable onClosed;
    private Dialog dialog;
    private LinearLayout card;
    private TextView title;
    private FrameLayout shell;
    private View outside;
    private GradientDrawable cardBackground;
    private ClusterSkinView skinView;
    private FrameLayout stage;
    private Button dayNightButton;
    private Button closeButton;
    private Runnable focusRunnable;
    private boolean dayMode;
    private boolean released;

    /** 宿主直接拆窗口（不经 dismiss / cancel）时同样完整释放，防画布与 Activity 引用悬挂。 */
    private final View.OnAttachStateChangeListener shellDetachListener =
            new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    // 挂载无需处理，释放统一在离窗路径
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    release();
                }
            };

    /**
     * @param host     宿主 Activity；null 或正在销毁时 show 不弹
     * @param onClosed 关闭并完成清理后回调一次（可为 null），调用方在此恢复页面焦点
     */
    public ClusterSkinPreviewDialog(Activity host, Runnable onClosed) {
        this.host = host;
        this.onClosed = onClosed;
    }

    /** 当前弹层是否正在显示。 */
    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }

    /**
     * 写死的主屏样例：纯 JVM 可构造，不读副屏数据。
     * 车道掩码取 bit 1（{@code 0b10}），即三条可见车道的正中间一条。
     */
    static ClusterSkinState sampleSkinState(boolean dayMode) {
        return ClusterSkinState.builder()
                .speedKmh(88f)
                .gear("D")
                .navActive(true)
                .navActionText("直行")
                .roadName("中环路")
                .distanceMeters(300)
                .laneCount(3)
                .recommendedLaneMask(0b10)
                .laneHint("前方并入主路")
                .lyricText("风从东边来")
                .lyricProgress(0.55f)
                .dayMode(dayMode)
                .build();
    }

    /**
     * 预览卡片与内部画布的像素尺寸（纯函数，便于 JVM 单测）。
     *
     * <p>卡片按屏宽 92%、16:9 计算；超高时缩回屏幕可用高度内仍保 16:9。
     * 卡内边距与按钮行扣掉后剩余部分正好给画布，画布不裁切——{@link ClusterSkinView}
     * 内部按 8:3 逻辑画布等比缩放居中，三条带始终完整落在画布内，边缘留出的地方由
     * 底下的不透明昼夜底补齐。
     *
     * @return 四元组 {@code {cardW, cardH, stageW, stageH}}（px）
     */
    static int[] previewWindowSize(int screenW, int screenH, float density) {
        float d = density > 0f ? density : 1f;
        int margin = Math.max(1, Math.round(SCREEN_MARGIN_DP * d));
        int pad = Math.max(1, Math.round(CARD_PAD_DP * d));
        int rowH = Math.max(1, Math.round(HEADER_HEIGHT_DP * d));
        int gap = Math.max(1, Math.round(HEADER_GAP_DP * d));
        int maxW = Math.max(1, screenW - 2 * margin);
        int maxH = Math.max(1, screenH - 2 * margin);
        int cardW = Math.max(1, Math.min(Math.round(screenW * WINDOW_WIDTH_RATIO), maxW));
        int cardH = Math.round(cardW / STAGE_ASPECT_RATIO);
        if (cardH > maxH) {
            cardH = maxH;
            cardW = Math.max(1, Math.round(cardH * STAGE_ASPECT_RATIO));
        }
        int stageW = Math.max(1, cardW - 2 * pad);
        int stageH = Math.max(1, cardH - (2 * pad + rowH + gap));
        return new int[]{cardW, cardH, stageW, stageH};
    }

    /** 弹出预览：默认白天 / 夜间档取当前 launcher 日夜档（dayMode = !PageNightMode.isNight()）。 */
    public void show() {
        if (released || host == null || host.isFinishing()
                || (dialog != null && dialog.isShowing())) {
            return;
        }
        boolean launcherNight = PageNightMode.isNight();
        dayMode = !launcherNight;
        DisplayMetrics dm = host.getResources().getDisplayMetrics();
        int[] size = previewWindowSize(dm.widthPixels, dm.heightPixels, dm.density);
        LinearLayout cardView = buildCard(size);
        FrameLayout shellView = buildShell(cardView, size[0], size[1]);
        Dialog created = new Dialog(host);
        created.requestWindowFeature(Window.FEATURE_NO_TITLE);
        created.setContentView(shellView);
        created.setCancelable(true);
        created.setCanceledOnTouchOutside(false);
        bindDialogCallbacks(created);
        configureWindow(created.getWindow());
        dialog = created;
        shell = shellView;
        shellView.addOnAttachStateChangeListener(shellDetachListener);
        applyPreviewDayNight();
        created.show();
        focusInitially(dayNightButton);
    }

    /** 关闭弹层并立即清理全部引用（幂等）。 */
    public void dismiss() {
        Dialog current = dialog;
        if (current != null) {
            current.dismiss();
        }
        release();
    }

    // ---------------- 版面 ----------------

    /** 外框铺不透明 ROLE_PAGE_BG 圆角实底（不走玻璃模糊底，免得壁纸采样回调异步改写预览字色与底）。 */
    private LinearLayout buildCard(int[] size) {
        LinearLayout cardView = new LinearLayout(host);
        cardView.setOrientation(LinearLayout.VERTICAL);
        cardBackground = new GradientDrawable();
        cardBackground.setShape(GradientDrawable.RECTANGLE);
        cardBackground.setCornerRadius(host.getResources().getDimension(R.dimen.card_radius));
        cardView.setBackground(cardBackground);
        int pad = dp(CARD_PAD_DP);
        cardView.setPadding(pad, pad, pad, pad);
        card = cardView;

        LinearLayout header = buildHeader();
        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(HEADER_HEIGHT_DP));
        headerLp.bottomMargin = dp(HEADER_GAP_DP);
        cardView.addView(header, headerLp);

        stage = new FrameLayout(host);
        stage.setFocusable(false);
        skinView = new ClusterSkinView(host);
        skinView.setFocusable(false);
        skinView.setClickable(false);
        stage.addView(skinView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        cardView.addView(stage, new LinearLayout.LayoutParams(size[2], size[3]));

        skinView.render(sampleSkinState(dayMode));
        return cardView;
    }

    private LinearLayout buildHeader() {
        LinearLayout header = new LinearLayout(host);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        title = new TextView(host);
        title.setText(R.string.cluster_skin_section_title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(title, titleLp);

        dayNightButton = buildButton(dayMode
                ? R.string.cluster_skin_day : R.string.cluster_skin_night, false);
        LinearLayout.LayoutParams dayLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        dayLp.leftMargin = dp(BUTTON_SIDE_PAD_DP);
        header.addView(dayNightButton, dayLp);

        closeButton = buildButton(R.string.cluster_skin_preview_close, true);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        closeLp.leftMargin = dp(HEADER_GAP_DP);
        header.addView(closeButton, closeLp);

        dayNightButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePreviewDayNight();
            }
        });
        closeButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        linkPreviewFocus();
        return header;
    }

    /** 按钮写法与 {@link GlassDialog} 一致：可获焦、不开 touchFocus（免得首下只抢焦点不点击）。 */
    private Button buildButton(int textRes, boolean primary) {
        Button button = new Button(host);
        button.setText(textRes);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP);
        button.setAllCaps(false);
        button.setSingleLine(true);
        button.setGravity(Gravity.CENTER);
        button.setFocusable(true);
        styleButton(button, !dayMode, primary);
        return button;
    }

    /** 主钮实心墨底反白字、次钮规范底加墨色细边；night 取预览档 !dayMode，不取 launcher 档。 */
    private void styleButton(Button button, boolean night, boolean primary) {
        if (button == null || host == null) {
            return;
        }
        button.setTag(R.id.tag_owns_background, Boolean.TRUE);
        button.setBackgroundResource(primary
                ? (night ? R.drawable.bg_dialog_btn_primary_night
                        : R.drawable.bg_dialog_btn_primary_day)
                : (night ? R.drawable.bg_dialog_btn_secondary_night
                        : R.drawable.bg_dialog_btn_secondary_day));
        button.setTextColor(SoftGlassScheme.color(host.getResources(),
                primary ? SoftGlassScheme.ROLE_PAGE_BG : SoftGlassScheme.ROLE_TEXT_PRIMARY,
                night ? 1 : 0));
        button.setPadding(dp(BUTTON_SIDE_PAD_DP), 0, dp(BUTTON_SIDE_PAD_DP), 0);
    }

    /** 两枚按钮横排：LEFT / RIGHT 在两钮间切换，UP / DOWN 自指不跳出弹层。 */
    private void linkPreviewFocus() {
        int dayId = View.generateViewId();
        int closeId = View.generateViewId();
        dayNightButton.setId(dayId);
        closeButton.setId(closeId);
        dayNightButton.setNextFocusLeftId(closeId);
        dayNightButton.setNextFocusRightId(closeId);
        dayNightButton.setNextFocusUpId(dayId);
        dayNightButton.setNextFocusDownId(dayId);
        closeButton.setNextFocusLeftId(dayId);
        closeButton.setNextFocusRightId(dayId);
        closeButton.setNextFocusUpId(closeId);
        closeButton.setNextFocusDownId(closeId);
    }

    private FrameLayout buildShell(View cardView, int cardW, int cardH) {
        FrameLayout shellView = new FrameLayout(host);
        shellView.setBackgroundColor(Color.TRANSPARENT);
        outside = new View(host);
        outside.setFocusable(false);
        outside.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        shellView.addView(outside, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        shellView.addView(cardView, new FrameLayout.LayoutParams(cardW, cardH, Gravity.CENTER));
        return shellView;
    }

    private void configureWindow(Window window) {
        if (window == null) {
            return;
        }
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(0.30f);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    }

    // ---------------- 交互与清理 ----------------

    private void bindDialogCallbacks(Dialog target) {
        target.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override
            public void onCancel(DialogInterface d) {
                release();
            }
        });
        target.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                release();
            }
        });
        // BACK 的 DOWN 与 UP 都消费；只在未取消的 UP 关闭，避免 DOWN 拆窗后 UP 落进底层页误关设置页。
        target.setOnKeyListener(new DialogInterface.OnKeyListener() {
            @Override
            public boolean onKey(DialogInterface d, int keyCode, KeyEvent event) {
                if (keyCode != KeyEvent.KEYCODE_BACK) {
                    return false;
                }
                int action = event == null ? KeyEvent.ACTION_DOWN : event.getAction();
                boolean canceled = event != null && event.isCanceled();
                if (previewBackDecision(keyCode, action, canceled) == BACK_KEY_DISMISS) {
                    dismiss();
                }
                return true;
            }
        });
    }

    /** BACK 派发决策（纯函数，JVM 可测）：非 BACK 放行；BACK 仅未取消的 ACTION_UP 关闭，其余全吞。 */
    static int previewBackDecision(int keyCode, int action, boolean canceled) {
        if (keyCode != KeyEvent.KEYCODE_BACK) {
            return BACK_KEY_PASS;
        }
        if (action == KeyEvent.ACTION_UP && !canceled) {
            return BACK_KEY_DISMISS;
        }
        return BACK_KEY_CONSUME;
    }

    private void focusInitially(final View target) {
        if (target == null) {
            return;
        }
        focusRunnable = new Runnable() {
            @Override
            public void run() {
                if (released || dialog == null || !dialog.isShowing()
                        || target.getWindowToken() == null) {
                    return;
                }
                if (!target.requestFocusFromTouch()) {
                    target.requestFocus();
                }
            }
        };
        target.post(focusRunnable);
    }

    private void togglePreviewDayNight() {
        dayMode = !dayMode;
        applyPreviewDayNight();
    }

    /** 外框实底、标题字色、两枚按钮样式与文案、画布日夜档全部统一跟随当前预览档 dayMode。 */
    private void applyPreviewDayNight() {
        if (host == null) {
            return;
        }
        boolean night = !dayMode;
        int mode = dayMode ? 0 : 1; // SoftGlassScheme 档参：0=白天、1=夜间
        if (cardBackground != null) {
            cardBackground.setColor(SoftGlassScheme.color(host.getResources(),
                    SoftGlassScheme.ROLE_PAGE_BG, mode));
            cardBackground.setStroke(Math.max(1, dp(1)), SoftGlassScheme.color(host.getResources(),
                    SoftGlassScheme.ROLE_DIVIDER, mode));
        }
        if (title != null) {
            title.setTextColor(SoftGlassScheme.color(host.getResources(),
                    SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        }
        if (dayNightButton != null) {
            dayNightButton.setText(dayMode
                    ? R.string.cluster_skin_day : R.string.cluster_skin_night);
            styleButton(dayNightButton, night, false);
        }
        if (closeButton != null) {
            styleButton(closeButton, night, true);
        }
        if (skinView != null) {
            skinView.setDayMode(dayMode);
        }
        if (stage != null) {
            // pageBackgroundColor 的形参是 night：白天预览要垫 sg_page_bg_day（night=false）。
            stage.setBackgroundColor(PagePanelStyle.pageBackgroundColor(
                    host.getResources(), !dayMode));
        }
    }

    /** 所有关闭路径（返回、BACK、点外部、宿主 detach）汇到这里，只做一次清理。 */
    private void release() {
        if (released) {
            return;
        }
        released = true;
        Runnable callback = onClosed;
        onClosed = null;
        releaseViews();
        if (dialog != null) {
            dialog.setOnKeyListener(null);
            dialog.setOnCancelListener(null);
            dialog.setOnDismissListener(null);
            dialog = null;
        }
        host = null;
        if (callback != null) {
            callback.run();
        }
    }

    private void releaseViews() {
        if (shell != null) {
            shell.removeOnAttachStateChangeListener(shellDetachListener);
            shell = null;
        }
        if (outside != null) {
            outside.setOnClickListener(null);
            outside = null;
        }
        if (dayNightButton != null) {
            if (focusRunnable != null) {
                dayNightButton.removeCallbacks(focusRunnable);
            }
            dayNightButton.setOnClickListener(null);
            dayNightButton = null;
        }
        focusRunnable = null;
        if (closeButton != null) {
            closeButton.setOnClickListener(null);
            closeButton = null;
        }
        if (skinView != null) {
            ViewParent parent = skinView.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(skinView);
            }
            skinView = null;
        }
        title = null;
        card = null;
        cardBackground = null;
        stage = null;
    }

    private int dp(int value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }
}
