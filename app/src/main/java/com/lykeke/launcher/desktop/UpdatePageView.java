package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.FocusChain;
import com.lykeke.launcher.ui.FrostedPageChrome;
import com.lykeke.launcher.ui.PageGlassBinder;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.update.ApkInstaller;
import com.lykeke.launcher.update.InstallOutcome;
import com.lykeke.launcher.update.InstallReceiptStore;
import com.lykeke.launcher.update.UpdateChecker;
import com.lykeke.launcher.update.UpdateInfo;
import com.lykeke.launcher.update.UpdateManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 应用自更新页（UI 表现层，P12）。
 *
 * <p>只做三件事：显示当前/可用版本、把按钮点按转成
 * {@link UpdateManager} 的 check / download / install、把状态画出来。
 * 联网、版本比较、下载、安装 Intent 组装全在 update 包（domain），这里不碰 Http、
 * 不碰 File、不碰 FileProvider。
 *
 * <p>线程：下载状态回调可能发生在下载线程，{@link #onStateChanged} 统一切回主线程再改控件。
 *
 * <p>DPAD：四个操作按钮 + 返回键都可聚焦；更新说明按行拆成可聚焦的 TextView，
 * 长说明也能用方向键逐行滚到底，不依赖触摸屏。
 *
 * <p>进页面只自动「检查」，不会自动下载安装：车机流量宝贵，且装不装由用户在系统
 * 安装器里决定（本应用没有系统签名，做不了静默安装）。
 */
public class UpdatePageView extends LinearLayout implements UpdateManager.Listener {

    private static final String TAG = "LykekeUpdate";

    /**
     *
     * <p>它<b>不是</b>任何一种真实形态：真实形态由 {@link UpdateNotesState} 的
     * {@code PENDING} / {@code EMPTY} / {@code TEXT} 与说明原文拼成，永远带一个
     * 数字前缀，因此不可能等于这个串。于是「首帧该不该画」不再取决于「空内容
     * 的键是不是也等于空内容」，而是恒为「该画」。
     */
    private static final String RENDERED_NOTHING = "unrendered";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final UpdateManager manager;
    private final String currentVersion;
    private final InstallReceiptStore receipt;

    private TextView currentText;
    private TextView stateText;
    private TextView metaText;
    private TextView errorText;
    private TextView noApkText;
    private TextView footerText;
    private View outcomeBox;
    private TextView outcomeText;
    private TextView outcomeHintText;
    private LinearLayout notesBox;
    private Button checkButton;
    private Button downloadButton;
    private Button installButton;
    private Button dismissButton;
    /**
     *
     * <p>原来布局根写死 {@code @color/bg}（100% 不透明深黑），玻璃出不来——
     * 并且跟着日夜档重铺（用户切时段时这一页还开着）。
     */
    private PageGlassBinder glass;

    /**
     *
     * <p><b>修的是什么</b>：版本状态卡与更新说明卡原来在 XML 上写着
     * {@code android:background="@drawable/card"}——那是 {@code <solid>} 实色板，
     * 与同屏其它卡片（{@code ui/CardGlassBackdrop.plate} 那套玻璃）不是一种材质。
     * 底改由 {@link WindowCardGlass} 在代码里挂，padding 由它挂完写回
     * （{@code setBackground} 会把 XML 里的 14dp 清零——本项目踩过两次）。
     */
    private View statusCard;
    /** 更新说明卡（同上）。 */
    private View notesCard;

    /**
     *
     * <p><b>为什么不再是「只记原文」</b>：原来这一个字段初值就是 {@code ""}，
     * 而空态时算出来的原文也是 {@code ""}——第一帧两者相等，{@code renderNotes}
     * 直接 return，<b>占位文案一次都没贴到屏幕上</b>，屏幕上就是一大片空白
     * 「查到有字」三件事压成了同一个字符串。
     *
     * <p>现在缓存键带上形态：{@link #RENDERED_NOTHING} 表示<b>什么都没画过</b>
     * （既不是空态也不是有字），它与任何真实形态都不相等，因此首帧一定会画。
     * 形态由 {@link UpdateNotesState#of(int, UpdateInfo)} 给出。
     */
    private String notesSignature = RENDERED_NOTHING;

    public UpdatePageView(Context context, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.page_update, this, true);
        manager = UpdateManager.getInstance(context);
        receipt = InstallReceiptStore.create(context);
        currentVersion = UpdateChecker.currentVersionName(context);
        collectViews();
        bindClose(onClose);
        bindButtons();
        glass = new PageGlassBinder(this, R.id.update_root)
                .withFrostedGlass()
                .withAfterApply(new Runnable() {
                    @Override
                    public void run() {
                        applyChromeTheme();
                    }
                });
        glass.bind();
    }

    private void applyChromeTheme() {
        boolean night = PageNightMode.isNight();
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.card_update_status, R.id.card_update_notes);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_update_close, R.id.btn_update_check,
                R.id.btn_update_download, R.id.btn_update_install, R.id.btn_update_dismiss);
        syncButtonAlphas();
        if (notesBox != null) {
            for (int i = 0; i < notesBox.getChildCount(); i++) {
                FrostedPageChrome.applySectionGlass(notesBox.getChildAt(i), night);
            }
            FrostedPageChrome.refreshFrostedTree(this, night);
        }
    }

    private void syncButtonAlphas() {
        Button[] buttons = {checkButton, downloadButton, installButton, dismissButton};
        for (Button button : buttons) {
            if (button != null) {
                button.setAlpha(button.isEnabled() ? 1.0f : 0.45f);
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // 注册时会立刻回放一次当前状态，界面不用自己先取一遍
        manager.addListener(this);
        // 用户常常是「从系统安装器切回来看结果」，那一刻就是判定时机。
        manager.refreshInstallOutcome();
        if (manager.state() == UpdateManager.STATE_IDLE) {
            // 进页面只查一次，但这仍算「自动」：用户只是打开了页面，并没有点「检查更新」。
            // 走 autoCheck 而不是 check，是为了让每日节流管得住这条最常见的路径——
            // 否则用户每次翻到更新页都会发一次请求，等于每日上限形同虚设。
            // 手动检查的入口是下面那个 checkButton，点它不受限。
            manager.autoCheck();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        manager.removeListener(this);
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

    // ---------------- 绑定 ----------------

    private void collectViews() {
        currentText = (TextView) findViewById(R.id.tv_update_current);
        stateText = (TextView) findViewById(R.id.tv_update_state);
        metaText = (TextView) findViewById(R.id.tv_update_meta);
        errorText = (TextView) findViewById(R.id.tv_update_error);
        noApkText = (TextView) findViewById(R.id.tv_update_no_apk);
        footerText = (TextView) findViewById(R.id.tv_update_footer);
        outcomeBox = findViewById(R.id.update_outcome_box);
        outcomeText = (TextView) findViewById(R.id.tv_update_outcome);
        outcomeHintText = (TextView) findViewById(R.id.tv_update_outcome_hint);
        notesBox = (LinearLayout) findViewById(R.id.update_notes_list);
        statusCard = findViewById(R.id.card_update_status);
        notesCard = findViewById(R.id.card_update_notes);
        checkButton = (Button) findViewById(R.id.btn_update_check);
        downloadButton = (Button) findViewById(R.id.btn_update_download);
        installButton = (Button) findViewById(R.id.btn_update_install);
        dismissButton = (Button) findViewById(R.id.btn_update_dismiss);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_update_close);
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    private void bindButtons() {
        checkButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                manager.check();
            }
        });
        downloadButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                manager.download();
            }
        });
        installButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                install();
            }
        });
        dismissButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                manager.dismissCurrent();
                render(manager.state(), manager.pending());
            }
        });
    }

    // ---------------- 状态回调 ----------------

    @Override
    public void onStateChanged(final int state, final UpdateInfo info) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            render(state, info);
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                render(state, info);
            }
        });
    }

    private void render(int state, UpdateInfo info) {
        UpdateInfo found = info != null ? info : manager.pending();
        renderHeader(state, found);
        renderState(state, found);
        // 走一次判定再画：用户可能刚从系统安装器切回来，那一下才是「装成了吗」的答案
        manager.refreshInstallOutcome();
        renderOutcome();
        renderNotes(found, state);
        renderButtons(state, found);
        renderFooter();
        bindFocusChain();
    }

    /**
     *
     * <p><b>两种证据分开说</b>：
     * <ul>
     *   <li>盘上有一条「上次更新已装好」的记录（系统 {@code MY_PACKAGE_REPLACED} 记账）
     *       → 说「上次更新已装好」，这是<b>事实</b>；</li>
     *   <li>本次进程内有一次安装尝试 → 用 {@link InstallOutcome} 判成没成，这是<b>推断</b>
     *       （理由见 {@link InstallOutcome} 的类注释：Android 不给安装结果回调）。</li>
     * </ul>
     *
     * <p><b>成功与失败都如实说</b>：{@link InstallOutcome#NONE} 且没有落盘记录时整段收起——
     * 从没装过的人不该看到一行空话。
     *
     * <p><b>失败必须给下一步</b>：{@link InstallOutcome#suggestionRes} 给出的那一句
     * 是一个用户现在就能做的动作（重试 / 去放行 / 改 U 盘），不是一句「失败」了事。
     */
    private void renderOutcome() {
        if (outcomeBox == null || outcomeText == null) {
            return;
        }
        int outcome = manager.installOutcome();
        if (outcome == InstallOutcome.NONE) {
            renderReceipt();
            return;
        }
        outcomeBox.setVisibility(VISIBLE);
        outcomeText.setText(InstallOutcome.titleRes(outcome));
        paintHint(InstallOutcome.suggestionRes(outcome));
    }

    /**
     * 没有本次尝试时，退到「上次更新已装好」这条落盘事实。
     *
     * <p>只在这一笔记录<b>确实属于当前版本</b>时才说：版本对不上说明记录是老的
     * （用户后来换了发布源 / 手动换过包），说出来反而误导。
     */
    private void renderReceipt() {
        String installed = receipt == null ? "" : receipt.installedVersion();
        boolean matchesCurrent = !installed.isEmpty() && installed.equals(currentVersion);
        if (outcomeBox == null) {
            return;
        }
        outcomeBox.setVisibility(matchesCurrent ? VISIBLE : GONE);
        if (matchesCurrent) {
            outcomeText.setText(getResources().getString(
                    R.string.update_outcome_installed_format, installed));
            paintHint(0);
        }
    }

    /** 建议行：{@code resId == 0} 表示这次结论不需要建议，收起来。 */
    private void paintHint(int resId) {
        if (outcomeHintText == null) {
            return;
        }
        outcomeHintText.setText(resId == 0 ? "" : getResources().getString(resId));
        outcomeHintText.setVisibility(resId == 0 ? GONE : VISIBLE);
    }

    /**
     * 接方向键链条：返回 → 更新说明每一行 → 检查 / 下载 / 安装 / 忽略。
     *
     * <p><b>为什么必须接</b>：更新说明是一个 {@code focusable=false} 的 ScrollView
     * 第 1 次就落在无 id 的死区，之后只停在「立即安装」，「检查」「下载」「忽略」全都到不了。
     *
     * <p>说明行每次重铺都是新 View，所以每轮 {@code render} 结束都要重建一次链，
     * 否则会对着已经被 {@code removeAllViews} 掉的旧行设 {@code nextFocus*}。
     */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_update_close), null);
    }

    /** 底部一行：上次什么时候查的 + 版本从哪来。 */
    private void renderFooter() {
        long stamp = manager.lastCheckMs();
        footerText.setText(stamp > 0L
                ? getResources().getString(R.string.update_footer_checked, formatStamp(stamp))
                : getResources().getString(R.string.update_footer_never));
    }

    /** 时间戳转「MM-dd HH:mm」，只为了让人看出「上次是什么时候查的」。 */
    private static String formatStamp(long ms) {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(ms));
    }

    private void renderHeader(int state, UpdateInfo info) {
        String version = currentVersion.isEmpty()
                ? getResources().getString(R.string.update_unknown_version) : currentVersion;
        currentText.setText(getResources().getString(R.string.update_current_version, version));
        String meta = info == null ? "" : metaTextOf(info);
        metaText.setText(meta);
        metaText.setVisibility(meta.isEmpty() ? GONE : VISIBLE);
        // 只在「发现了新版本、但该版本没带安装包」时提示，其他状态不拿这句话吓人
        boolean noApk = state == UpdateManager.STATE_UPDATE_AVAILABLE
                && info != null && !info.hasDownload();
        noApkText.setVisibility(noApk ? VISIBLE : GONE);
    }

    private void renderState(int state, UpdateInfo info) {
        stateText.setText(stateTextOf(state, info));
        // 失败原因只在有内容时显示：每次新的检查/下载/安装开始都会清空它，
        // 所以残留的旧文案不会被接着显示。
        String error = manager.lastError();
        errorText.setText(error);
        errorText.setVisibility(error.isEmpty() ? GONE : VISIBLE);
    }

    private String stateTextOf(int state, UpdateInfo info) {
        switch (state) {
            case UpdateManager.STATE_CHECKING:
                return getResources().getString(R.string.update_state_checking);
            case UpdateManager.STATE_UPDATE_AVAILABLE:
                if (info != null && manager.isDismissed(info.versionName)) {
                    return getResources().getString(R.string.update_state_dismissed);
                }
                return getResources().getString(R.string.update_state_available,
                        info == null ? "" : info.versionName);
            case UpdateManager.STATE_DOWNLOADING:
                return getResources().getString(R.string.update_state_downloading);
            case UpdateManager.STATE_READY_TO_INSTALL:
                return getResources().getString(R.string.update_state_ready);
            case UpdateManager.STATE_INSTALLING:
                return getResources().getString(R.string.update_state_installing);
            case UpdateManager.STATE_INSTALLING_SILENT:
                return getResources().getString(R.string.update_state_installing_silent);
            case UpdateManager.STATE_UP_TO_DATE:
                return getResources().getString(R.string.update_state_up_to_date);
            case UpdateManager.STATE_ERROR:
                return getResources().getString(R.string.update_state_error);
            default:
                return getResources().getString(R.string.update_state_idle);
        }
    }

    /**
     * 说明区：按 {@link UpdateNotesState} 判出的形态画。
     *
     * <ol>
     *   <li>缓存键从「只记原文」改成「<b>形态 + 原文</b>」。原写法下空态原文
     *       与字段初值都是 {@code ""}，第一帧就相等，占位文案永远画不出来；</li>
     *   <li>「还没查过」与「查过是空」分成两种形态（判据在 {@link UpdateNotesState}）——
     *       前者一个字都不画，因为页面上「点『检查更新』看看有没有新版本」
     *       与「从未检查过」已经说过了，重复只会堆出一句假结论。</li>
     * </ol>
     */
    private void renderNotes(UpdateInfo info, int state) {
        int shape = UpdateNotesState.of(state, info);
        String notes = info == null ? "" : info.releaseNotes;
        String signature = shape + "\u0000" + notes;
        if (signature.equals(notesSignature)) {
            return;
        }
        notesSignature = signature;
        notesBox.removeAllViews();
        if (shape == UpdateNotesState.PENDING) {
            return;
        }
        if (shape == UpdateNotesState.EMPTY) {
            notesBox.addView(noteRow(getResources().getString(R.string.update_notes_empty),
                    R.color.muted_fg));
            return;
        }
        for (String line : notes.split("\n")) {
            String text = line.trim();
            notesBox.addView(noteRow(text.isEmpty() ? " " : text, R.color.fg));
        }
    }

    private void renderButtons(int state, UpdateInfo info) {
        boolean hasInfo = info != null;
        boolean busy = state == UpdateManager.STATE_CHECKING
                || state == UpdateManager.STATE_DOWNLOADING;
        checkButton.setEnabled(!busy);
        downloadButton.setEnabled(state == UpdateManager.STATE_UPDATE_AVAILABLE
                && hasInfo && info.hasDownload());
        boolean installable = state == UpdateManager.STATE_READY_TO_INSTALL
                || state == UpdateManager.STATE_INSTALLING
                || state == UpdateManager.STATE_INSTALLING_SILENT;
        installButton.setEnabled(installable);
        // 静默那档不写「重新安装」：没有安装器可重开，用户按下去只会再提交一次同一个包
        if (state == UpdateManager.STATE_INSTALLING_SILENT) {
            installButton.setText(R.string.update_install_silent_again);
        } else {
            installButton.setText(state == UpdateManager.STATE_INSTALLING
                    ? R.string.update_install_again : R.string.update_install);
        }
        boolean dismissible = state == UpdateManager.STATE_UPDATE_AVAILABLE && hasInfo;
        dismissButton.setEnabled(dismissible);
        dismissButton.setText(dismissible && manager.isDismissed(info.versionName)
                ? R.string.update_dismissed : R.string.update_dismiss);
        syncButtonAlphas();
    }

    // ---------------- 动作 ----------------

    /** 安装；被系统拦下「未知来源」时顺手把用户送到放行页面，而不是只说一句错误。 */
    private void install() {
        if (manager.install() == ApkInstaller.ERR_NO_PERMISSION) {
            openUnknownSourcesSettings();
        }
        // 其余结果 manager 已切到 ERROR，监听回调会把原因画出来。
        renderOutcome();
    }

    private void openUnknownSourcesSettings() {
        Intent intent = manager.unknownSourcesIntent();
        if (intent == null
                || intent.resolveActivity(getContext().getPackageManager()) == null) {
            return;
        }
        try {
            getContext().startActivity(intent);
        } catch (Exception e) {
            Log.w(TAG, "打开安装授权设置页失败: " + e.getClass().getSimpleName());
        }
    }

    // ---------------- 小工具 ----------------

    private String metaTextOf(UpdateInfo info) {
        List<String> parts = new ArrayList<String>();
        if (!info.publishedDate().isEmpty()) {
            parts.add(getResources().getString(R.string.update_published_format,
                    info.publishedDate()));
        }
        if (info.sizeBytes > 0L) {
            parts.add(getResources().getString(R.string.update_size_format,
                    sizeText(info.sizeBytes)));
        }
        return TextUtils.join(" · ", parts);
    }

    /** 体积文案：不到 1 MB 用 KB，否则保留一位小数。 */
    private String sizeText(long bytes) {
        if (bytes < 1024L * 1024L) {
            return getResources().getString(R.string.update_size_kb,
                    Math.max(1L, bytes / 1024L));
        }
        return getResources().getString(R.string.update_size_mb, bytes / (1024f * 1024f));
    }

    /** 说明的每一行都是可聚焦行，方向键能滚到长说明的后面。 */
    private TextView noteRow(String text, int colorRes) {
        TextView row = new TextView(getContext());
        row.setText(text);
        row.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(R.dimen.text_card_body));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        int pad = dp(10);
        row.setPadding(pad, pad, pad, pad);
        boolean night = PageNightMode.isNight();
        int role = colorRes == R.color.muted_fg
                ? SoftGlassScheme.ROLE_TEXT_SECONDARY : SoftGlassScheme.ROLE_TEXT_PRIMARY;
        row.setTextColor(SoftGlassScheme.color(getResources(), role, night ? 1 : 0));
        FrostedPageChrome.applySectionGlass(row, night);
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(6);
        row.setLayoutParams(params);
        return row;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
