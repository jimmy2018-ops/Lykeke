package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import com.lykeke.launcher.ui.PageGlassBinder;
import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.lan.LanTransferService;
import com.lykeke.launcher.lan.LanTransferSettings;
import com.lykeke.launcher.lan.ReceivedFile;
import com.lykeke.launcher.lan.qr.QrCodeView;
import com.lykeke.launcher.lan.qr.QrEncoder;
import com.lykeke.launcher.ui.FocusChain;
import com.lykeke.launcher.ui.FrostedPageChrome;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PagePanelStyle;

import java.util.ArrayList;
import java.util.List;

/**
 * 局域网传输页（UI 表现层，P8）。
 *
 * <p>只做三件事：开关、显示手机访问地址、列出已收文件。文件读写、HTTP 服务
 * 全部在 domain / 平台层，这里不碰 SharedPreferences、不碰 Socket。
 *
 * {@code http://<ip>:<port>/t/<token>/}，本页原样显示、原样编进二维码，<b>不自己拼地址</b>。
 * 口令由 {@code lan/LanTokenGate} 在每次服务启动时现生成、不落盘，所以这里也<b>不缓存、不落盘</b>；
 * 页面每 {@value #REFRESH_INTERVAL_MS} 毫秒取一次现成地址，服务重启后就自然换成新口令。
 * 页面上另外多一句话说明「地址里带口令、重开会变」，免得用户把地址存进书签后过两天发现打不开。
 *
 * <p>状态刷新用页内轮询（{@value #REFRESH_INTERVAL_MS} 毫秒一次，仅页面可见时）：
 * 服务是异步启动的，直接注册 service 回调要处理「服务还没起来」的注册时序，
 * 轮询实现更短也更稳；离开页面立即摘掉回调，不留后台任务。
 *
 * <p>清单只在「文件集合变化」时重建，避免每秒重建列表把方向键焦点冲掉——
 * 车机没有触摸屏时，焦点丢失意味着用户得重新一路按下来。开关与列表行都可聚焦，
 * 全部功能用方向键 + 确认键走完。
 */
public class LanTransferPageView extends LinearLayout {

    /** 页面可见时的刷新间隔。 */
    private static final long REFRESH_INTERVAL_MS = 800L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final LanTransferSettings settings;
    private final List<ReceivedFile> files = new ArrayList<ReceivedFile>();

    private Switch toggle;
    private TextView stateText;
    private TextView urlText;
    private TextView errorText;
    private TextView countText;
    private TextView emptyText;
    private LinearLayout listBox;
    private QrCodeView urlQr;

    /** 程序化 setChecked 的回调屏蔽标志，防止「刷新界面」被当成「用户开关」。 */
    private boolean binding;
    private String listSignature = "";

    /**
     * 当前二维码对应的地址：地址没变就不重编、不重画。
     *
     * <p>刷新是 800ms 一次，而编一次码要跑纠错与掩码打分；地址不变时每 800ms 重编一遍
     * 纯属白烧 CPU，在 CS11 这种老车机上会实打实地卡。地址一变（DHCP 换号 / 换 WiFi）
     * 这里跟着变，码自然重画。
     */
    private String encodedAddress = "";
    /**
     *
     * <p>改前这一页只调 {@code applyPageInset}——那一条铺的是不透明实底，
     * 壁纸一点都透不出来，玻璃的模糊底 / 折射 / 发丝边一样也没有，
     */
    private PageGlassBinder glass;

    /**
     * 铺整页玻璃（页根 + 布局根两层），并跟日夜档重铺。
     *
     * <p><b>为什么是 {@link PageGlassBinder} 而不是自己调 {@code PageGlassSurface}</b>：
     * 那一支自带「布局跑完再补刷一次模糊底」与「切档重铺」——
     * 构造期页根宽高是 0，模糊底恒为 null，只自己调一次的话
     */
    private void bindGlass() {
        if (glass == null) {
            glass = new PageGlassBinder(this, R.id.lan_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChrome(currentModeIsNight());
                        }
                    });
        }
        glass.bind();
    }

    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            refresh();
            main.postDelayed(this, REFRESH_INTERVAL_MS);
        }
    };

    public LanTransferPageView(Context context, View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.page_lan_transfer, this, true);
        settings = LanTransferSettings.getInstance(context);
        collectViews();
        applyPageStyle();
        bindClose(onClose);
        bindToggle();
        bindFocusChain();
        refresh();
    }

    // ---------------- 版面（唯一真相来源：ui/PagePanelStyle） ----------------

    /**
     * 把本页刷成全屏页统一版面：页边距 + 三段面板。
     *
     * <p>本页在 {@code desktop} 包，但版面规格只认 {@code ui/PagePanelStyle}
     * 这一处——跨包读 {@code ui} 的纯静态工具不算越层（它不碰 domain / data，
     * 也不持有状态），比在 desktop 里再抄一份 14dp / 10dp 更能守住「单一真相」。
     */
    private void applyPageStyle() {
        boolean night = currentModeIsNight();
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.lan_section_switch), night, true);
        PagePanelStyle.applySection(findViewById(R.id.lan_section_address), night, false);
        PagePanelStyle.applySection(findViewById(R.id.lan_section_files), night, false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.lan_section_switch,
                R.id.lan_section_address,
                R.id.lan_section_files);
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_lan_close,
                R.id.btn_lan_open_files);
        if (listBox != null) {
            for (int i = 0; i < listBox.getChildCount(); i++) {
                FrostedPageChrome.styleGlassButton(listBox.getChildAt(i), night, false);
            }
        }
    }

    /** 本页该用夜间档还是日间档；控制器未判定时按日间档。 */
    private static boolean currentModeIsNight() {
        return PageNightMode.isNight();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        restoreEnabledState();
        main.postDelayed(refreshTask, REFRESH_INTERVAL_MS);
    }

    @Override
    protected void onDetachedFromWindow() {
        main.removeCallbacks(refreshTask);
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

    // ---------------- 绑定 ----------------

    private void collectViews() {
        toggle = (Switch) findViewById(R.id.sw_lan_transfer);
        stateText = (TextView) findViewById(R.id.tv_lan_state);
        urlText = (TextView) findViewById(R.id.tv_lan_url);
        errorText = (TextView) findViewById(R.id.tv_lan_error);
        countText = (TextView) findViewById(R.id.tv_lan_count);
        emptyText = (TextView) findViewById(R.id.tv_lan_empty);
        listBox = (LinearLayout) findViewById(R.id.lan_file_list);
        urlQr = (QrCodeView) findViewById(R.id.qr_lan_url);
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_lan_close);
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    /**
     *
     * <p><b>为什么不是合并两页</b>：本页是「传输」——开关、地址、二维码、已收清单，
     * 它关心的是「手机能不能连上来、传了什么」。文件管理是「本地文件」——
     * 扫目录、看版本、装、删。合成的后果是传输页要为一整套文件操作负生命周期责任，
     * 而扫描会读 {@code getPackageArchiveInfo}、会申请存储权限，这两件事都不该
     * 在「传个文件」的路径上发生。
     *
     * <p><b>为什么用 setter 而不是改构造签名</b>：构造签名已有两处调用方
     * （{@code PageEntries} 与单测），改签名等于把「本页可选地认识文件管理」
     * 变成「本页必须认识文件管理」。setter 让这层关系保持可选：不接的时候
     * 按钮直接隐藏，页面上不会留一颗按了没反应的钮。
     *
     * @param onOpen 打开文件管理的动作；null 时按钮隐藏
     */
    public void setOpenFilesAction(final Runnable onOpen) {
        View entry = findViewById(R.id.btn_lan_open_files);
        if (entry == null) {
            return;
        }
        if (onOpen == null) {
            entry.setVisibility(GONE);
            return;
        }
        entry.setVisibility(VISIBLE);
        entry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onOpen.run();
            }
        });
        // 新按钮在文件区底部，焦点链要重接一次，否则方向键走不到它
        bindFocusChain();
    }

    /**
     * 接方向键链条：返回 → 开关 → 访问地址 → 已收文件行。
     *
     * ①本页 {@code LinearLayout} 自己不收焦点、也没有任何 {@code nextFocus*}，
     * 全靠几何焦点搜索；②{@code lan_section_files} 里那个 {@code ScrollView}
     * 是 focusable 的大矩形，DOWN 一进文件区就被它吞掉，焦点再也出不来；
     * ③{@code tv_lan_url} 在 XML 里显式 {@code focusable="true"}（纯展示文本），
     * 几何搜索下它和开关不在一条竖线上，DOWN 会跳过去再跳不回来。
     *
     * <p><b>为什么要放在列表重建之后</b>：文件行是动态 {@code addView} 的，
     * 每次重铺都是新 View；对着已经被 {@code removeAllViews} 掉的旧行设
     * {@code nextFocus*} 等于没接。本页刷新只在「文件集合指纹变化」时重建列表
     * （见 {@link #updateList}），所以接链跟着那次重建走，不是每 800ms 一次。
     */
    private void bindFocusChain() {
        final View close = findViewById(R.id.btn_lan_close);
        FocusChain.link(this, close, null);
        focusEntry(close);
    }

    /**
     * 把初始焦点落在返回按钮上，让链条入口确定。
     *
     * <p>不落这一步时，开页第一次按 DOWN 走的是几何搜索，会先命中 {@code tv_lan_url}
     * （它声明了 {@code focusable="true"}、位置靠中），再按 DOWN 才回到返回按钮——
     * 三站仍然全可达，但入口是错的，用户第一眼会以为「还没进到页面」。
     *
     * 原来这里先 {@code setFocusableInTouchMode(true)} 再 {@code requestFocus()}
     * （理由是「touch mode 下 requestFocus 一律返回 false」）。那条理由本身成立，
     * 但代价是**把返回按钮变成了中招控件**：它 setClickable + 挂了 setOnClickListener，
     * 一旦带上 touchFocus，手指点它第一下只会抢焦点、performClick 被跳过
     * （framework：{@code View.onTouchEvent} 的 focusTaken 分支）——返回键点不动。
     * 正确的平台做法是 {@link View#requestFocusFromTouch()}：它先
     * {@code ensureTouchMode(false)} 退出 touch mode，再 {@code requestFocus()}，
     * 于是「touch mode 下拿不到焦点」这个前提被消掉，不必污染控件的 touchFocus。
     *
     * <p>落焦用 {@code post}：构造函数里视图还没 attach，直接请求会被丢掉。
     */
    private void focusEntry(final View close) {
        if (close == null) {
            return;
        }
        close.post(new Runnable() {
            @Override
            public void run() {
                close.requestFocusFromTouch();
            }
        });
    }

    private void bindToggle() {
        toggle.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean checked) {
                if (binding) {
                    return;
                }
                settings.setEnabled(checked);
                if (checked) {
                    LanTransferService.start(getContext());
                } else {
                    LanTransferService.stop(getContext());
                }
                scheduleRefreshSoon();
            }
        });
    }

    /** 开关后服务是异步起来的，稍等一拍再刷，避免界面短暂显示「未开启」。 */
    private void scheduleRefreshSoon() {
        main.removeCallbacks(refreshTask);
        main.postDelayed(refreshTask, 400L);
    }

    /** 上次开着服务时熄火/退出，重新进页面恢复用户的开关意图（默认关不恢复）。 */
    private void restoreEnabledState() {
        if (settings.isEnabled() && LanTransferService.running() == null) {
            LanTransferService.start(getContext());
        }
    }

    // ---------------- 刷新 ----------------

    private void refresh() {
        LanTransferService service = LanTransferService.running();
        boolean on = service != null && service.isRunning();
        String address = on ? service.listenUrl() : "";
        String reason = service == null ? "" : service.lastError();

        binding = true;
        if (toggle.isChecked() != on) {
            toggle.setChecked(on);
        }
        binding = false;

        stateText.setText(on ? R.string.lan_state_on : R.string.lan_state_off);
        if (on && !address.isEmpty()) {
            urlText.setText(getResources().getString(R.string.lan_url_format, address));
        } else {
            urlText.setText(R.string.lan_url_off);
        }
        updateQrCode(on ? address : "");
        errorText.setVisibility(reason.isEmpty() ? GONE : VISIBLE);
        errorText.setText(reason);

        List<ReceivedFile> current = on ? service.receivedFiles() : new ArrayList<ReceivedFile>();
        countText.setText(current.isEmpty()
                ? getResources().getString(R.string.lan_count_empty)
                : getResources().getString(R.string.lan_count_format, current.size()));
        updateList(current);
    }

    /**
     * 二维码跟着访问地址走：有地址就编一张出来，没地址（服务关着 / 地址还没算出来）就收起来。
     *
     * <p><b>收起而不是留空</b>：留一个空白方块会被当成「页面加载坏了」；{@link #urlQr}
     * 置 GONE 后地址文字自己占满整行，与改之前一模一样。
     *
     * <p><b>只在地址变化时重编</b>：见 {@link #encodedAddress}。编不出码时（理论上只有地址
     * 超出 216 字节，局域网地址不可能）同样收起二维码，绝不画半张码——扫不开的码比没有更糟。
     */
    private void updateQrCode(String address) {
        if (urlQr == null) {
            return;
        }
        if (address.isEmpty()) {
            encodedAddress = "";
            urlQr.setCode(null);
            urlQr.setVisibility(GONE);
            return;
        }
        if (!address.equals(encodedAddress)) {
            encodedAddress = address;
            urlQr.setCode(QrEncoder.encode(address));
        }
        urlQr.setVisibility(urlQr.version() > 0 ? VISIBLE : GONE);
    }

    private void updateList(List<ReceivedFile> current) {
        String signature = signatureOf(current);
        if (signature.equals(listSignature)) {
            return;
        }
        listSignature = signature;
        files.clear();
        files.addAll(current);
        listBox.removeAllViews();
        emptyText.setVisibility(files.isEmpty() ? VISIBLE : GONE);
        for (ReceivedFile file : files) {
            listBox.addView(fileRow(file));
        }
        bindFocusChain();
    }

    /** 文件集合指纹：数量 + 各文件名字与字节数。变了才重建视图。 */
    private static String signatureOf(List<ReceivedFile> current) {
        StringBuilder sb = new StringBuilder(current.size() * 24);
        for (ReceivedFile file : current) {
            sb.append(file.name).append(':').append(file.size).append(';');
        }
        return sb.toString();
    }

    private TextView fileRow(ReceivedFile file) {
        TextView row = new TextView(getContext());
        long kb = Math.max(1L, file.size / 1024L);
        row.setText(getResources().getString(R.string.lan_file_row, file.name, kb));
        row.setTextColor(getResources().getColor(R.color.fg));
        row.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(R.dimen.text_card_body));
        row.setTypeface(Typeface.DEFAULT);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        FrostedPageChrome.styleGlassButton(row, currentModeIsNight(), false);
        int pad = PagePanelStyle.panelPaddingPx(getResources());
        row.setPadding(pad, pad, pad, pad);
        LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        params.bottomMargin = PagePanelStyle.rowGapPx(getResources());
        row.setLayoutParams(params);
        return row;
    }
}
