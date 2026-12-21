package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.AboutInfo;
import com.lykeke.launcher.domain.IAboutInfo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;

/**
 * 关于页（UI 表现层，P2-3）。
 *
 * <p>两件事：显示本机版本、把开源许可清单摊开，点一条能看全文。
 * 走 {@link PageOverlay} 弹层，不新增 Activity；返回键天然关闭。
 *
 * <p><b>只渲染，不判定</b>：清单与版本全部来自 {@link IAboutInfo}，
 * 本页不内联任何许可证名、不硬编码版本号、不读 {@code PackageManager}。
 *
 * <p><b>本项目自身的许可证</b>：仓库根目录的 {@code LICENSE} 是
 * <b>PolyForm Noncommercial License 1.0.0 + 附加署名要求</b>（非商业免费、商业需书面授权），
 * 本页显示 {@link R.string#about_self_license_name}，
 * 全文打包在 {@code assets/licenses/LICENSE-PolyForm-Noncommercial-1.0.0.txt}，可在下方列表点开。
 * 许可证名走字符串资源，本类仍然不内联任何许可证名。
 *
 * <p><b>不发网络请求</b>：组件主页地址只显示不打开（没有外链跳转）；
 * 许可全文读的是包内 {@code assets/licenses/}，离线可用。
 *
 * <p><b>无触摸屏</b>：每条组件是一个可聚焦按钮，方向键逐条选、确认键看全文；
 * 全文态里正文可获焦、方向键滚动，「返回清单」回到清单态。
 * 另外实现 {@link PageOverlay.KeySink}：停在全文态时按返回键先回清单，
 * 再按一次才关页面——否则看完全文要先用方向键摸回「返回清单」才能退，
 * 在方控上很难找。
 *
 * 宿主注入的 {@code onSecretUnlock}。这就是 Android 原生「开发者选项」的手势，用户熟悉。
 * <ul>
 *   <li><b>本页不认识被打开的那一页</b>：回调由组合根 {@code MainActivity} 注入，
 *       本类不 import {@code probe} 包、不 new 任何探测页，分层不破。</li>
 *   <li><b>不到 5 次什么都不发生</b>：不改状态行、不弹提示、不写日志——后门被发现就等于失效。
 *       计数与按键判定收在 {@link SecretTapGate} 一处。</li>
 *   <li><b>不落盘</b>：计数器是实例字段，每次进关于页都从 0 开始（它不是开发者功能，只是后门）。</li>
 * </ul>
 */
public class AboutPage extends LinearLayout implements PageOverlay.KeySink {

    /** 连击几次触发隐藏入口：与原生「开发者选项」同一手势，不经提示直接打开。 */
    static final int SECRET_TAPS = AboutSecretEntry.TAPS_REQUIRED;

    private final List<IAboutInfo.LicenseEntry> licenses;
    private final String versionName;
    private final int versionCode;

    /**
     * 隐藏入口的动作；null 表示宿主没注入（单测 / 无隐藏入口的场景）。
     *
     * <p>只持有 {@link Runnable}，不持有任何被打开页面的类型——装配细节留在组合根，
     * 所以 {@code ui} 包不认识 {@code probe} 包。
     */
    private final Runnable secretUnlock;

    /**
     * 版本行的连击门；由 {@link #bindSecretEntry()} 在接线时赋上。
     *
     * <p>不武装（宿主没注入动作）时它也非 null，只是 {@link SecretTapGate#isArmed()} 为 false，
     */
    private SecretTapGate secretGate;

    /**
     * 当前是否停在许可证全文态。
     *
     * <p>状态单独存一份、不只靠 {@code View.GONE} 判断：JVM 单测没有布局，
     * 只靠可见性判断会让「返回键分层」这条无触摸屏要求变成不可测的死代码。
     */
    private boolean showingFullText;
    private boolean showingQrZoom;
    private View lastQrAnchor;

    /**
     *
     * <p>改前这一页只调 {@code applyPageInset}——那一条铺的是不透明实底
     * （夜间 {@code #0A0D14}），壁纸一点都透不出来，
     * 玻璃的模糊底 / 折射 / 发丝边一样也没有，
     */
    private PageGlassBinder glass;
    private AboutDonateSection donateSection;

    private ScrollView listScroll;
    private LinearLayout licensesBox;
    private View closeButton;
    private View fullTextContainer;
    private View qrZoomContainer;
    private TextView fullTextTitle;
    private TextView fullText;
    private TextView statusText;

    /**
     * 生产构造：数据取进程单例。
     *
     * @param context 宿主 Context
     * @param onClose 关闭回调；为 null 时页内「返回」隐藏，由弹层右上角兜底
     */
    public AboutPage(Context context, View.OnClickListener onClose) {
        this(context, AboutInfo.getInstance(context), onClose, null);
    }

    /**
     * 生产构造（带隐藏入口）。
     *
     * @param context        宿主 Context
     * @param onClose        关闭回调；为 null 时页内「返回」隐藏，由弹层右上角兜底
     * @param onSecretUnlock 版本行连击 {@value #SECRET_TAPS} 次后要执行的动作（组合根注入）；
     *                       为 null 表示本页没有隐藏入口
     */
    public AboutPage(Context context, View.OnClickListener onClose, Runnable onSecretUnlock) {
        this(context, AboutInfo.getInstance(context), onClose, onSecretUnlock);
    }

    /**
     * 便于单测注入：清单与版本由外部给，本页只负责画。
     *
     * @param context 宿主 Context；为 null 时不加载布局（纯 JVM 单测路径）
     * @param info    关于页数据；为 null 时退化为空清单
     * @param onClose 关闭回调
     */
    public AboutPage(Context context, IAboutInfo info, View.OnClickListener onClose) {
        this(context, info, onClose, null);
    }

    /**
     * 全参构造。
     *
     * @param context        宿主 Context；为 null 时不加载布局（纯 JVM 单测路径）
     * @param info           关于页数据；为 null 时退化为空清单
     * @param onClose        关闭回调
     * @param onSecretUnlock 隐藏入口动作；为 null 时版本行不接后门
     */
    public AboutPage(Context context, IAboutInfo info, View.OnClickListener onClose,
                     Runnable onSecretUnlock) {
        super(context);
        setOrientation(VERTICAL);
        List<IAboutInfo.LicenseEntry> entries = info == null ? null : info.licenses();
        this.licenses = entries == null
                ? Collections.<IAboutInfo.LicenseEntry>emptyList() : entries;
        this.secretUnlock = onSecretUnlock;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_about, this, true);
        }
        this.versionName = info == null ? "" : info.versionName();
        this.versionCode = info == null ? -1 : info.versionCode();
        collectViews();
        bindDonateSection();
        applyPageStyle();
        bindClose(onClose);
        bindBackToList();
        bindSecretEntry();
        renderVersion();
        renderLicenses();
        applyState();
    }

    /**
     *
     * <p><b>不摘会怎样</b>：{@code ThemeApplier} 是进程单例，回调会一直指向已释放的页面——
     * 用户在设置里改一次时段，进程里所有早就关掉的关于页都被翻一遍配色。
     */
    @Override
    protected void onDetachedFromWindow() {
        if (donateSection != null) {
            donateSection.release();
        }
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

    // ---------------- 版面（唯一真相来源：PagePanelStyle） ----------------

    /**
     * 把本页刷成全屏页统一版面：页边距 + 四段面板。
     *
     * <p>圆角 / 内边距 / 段间距 / 半透明档全部来自 {@link PagePanelStyle}，
     * 本类一个数字都不写死；日夜两档同样由它给 drawable。
     * 没有 Context（纯 JVM 单测）时整段是空操作。
     *
     * 改前这一页只走 {@code applyPageInset}——那一条铺的是
     * {@code ThemeColors.background()}（夜间 {@code #0A0D14} 不透明纯色），
     * 于是整页是一块<b>实心深板</b>：壁纸一点都不透出来，
     * 玻璃的模糊底 / 折射 / 发丝边一样也没有——
     * 改后走 {@link PageGlassBinder}：页根 + 布局根两层都铺
     * {@link PageGlassSurface} 的玻璃底（模糊底 + 真位移折射 + 1dp 发丝边 + 顶高光），
     * 页内的字由 {@link PageGlassInk} 按<b>实测面亮度</b>挑墨色。
     */
    private void applyPageStyle() {
        Context context = getContext();
        if (context == null) {
            return;
        }
        boolean night = PagePanelStyle.isNightMode(currentDayNightMode());
        // 页边距只管留白；页根的底由玻璃铺（`applyPageInset` 的两参重载会铺不透明实底，
        // 与玻璃互斥，所以这里改成只调单参重载）。
        PagePanelStyle.applyPageInset(this);
        applySectionStyle(R.id.about_section_version, night, false);
        applySectionStyle(R.id.about_section_self_license, night, false);
        applySectionStyle(R.id.about_section_licenses, night, false);
        applySectionStyle(R.id.about_section_services, night, false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.about_section_version,
                R.id.about_section_self_license,
                R.id.about_section_licenses,
                R.id.about_section_services);
        FrostedPageChrome.applySectionGlass(fullText, night);
        FrostedPageChrome.refreshFrostedTree(this, night);
        if (donateSection != null) {
            donateSection.applyStyle(night);
        }
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_about_close,
                R.id.btn_about_back,
                R.id.btn_about_qr_back, R.id.btn_about_repository);
        if (licensesBox != null) {
            for (int i = 0; i < licensesBox.getChildCount(); i++) {
                FrostedPageChrome.styleGlassButton(licensesBox.getChildAt(i), night, false);
            }
        }
    }

    /**
     * 铺整页玻璃（页根 + 布局根两层），并跟日夜档重铺。
     *
     * <p><b>为什么是 {@link PageGlassBinder} 而不是自己调 {@code PageGlassSurface}</b>：
     * 那一支自带「布局跑完再补刷一次模糊底」与「切档重铺」——
     * 构造期页根宽高是 0，模糊底恒为 null，只自己调一次的话
     */
    private void bindGlass() {
        if (glass == null) {
            glass = new PageGlassBinder(this, R.id.about_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChrome(PageNightMode.isNight());
                        }
                    });
        }
        glass.bind();
    }

    /** 单段套用；找不到（布局被裁剪）就跳过，不抛。 */
    private void applySectionStyle(int viewId, boolean night, boolean first) {
        PagePanelStyle.applySection(findViewById(viewId), night, first);
    }

    /** 行高与行间距都读 {@link PagePanelStyle}，不在页内写死 48dp / 8dp。 */
    private int rowHeight() {
        return PagePanelStyle.rowHeightPx(getResources());
    }

    private int rowGap() {
        return PagePanelStyle.rowGapPx(getResources());
    }

    /**
     * 当前日夜档。
     *
     * <p>本页是弹层、没有日夜广播订阅；取 {@code DayNightController} 已算好的当前档，
     * 单例不存在时按日间档（与 {@code ThemeApplier} 的「未收到通知前按日间」同一口径）。
     */
    private static int currentDayNightMode() {
        return PageNightMode.mode();
    }

    // ---------------- 绑定 ----------------

    private void collectViews() {
        listScroll = (ScrollView) findViewById(R.id.about_list_scroll);
        licensesBox = (LinearLayout) findViewById(R.id.ll_about_licenses);
        closeButton = findViewById(R.id.btn_about_close);
        fullTextContainer = findViewById(R.id.about_text_container);
        qrZoomContainer = findViewById(R.id.about_qr_zoom_container);
        fullTextTitle = (TextView) findViewById(R.id.tv_about_fulltext_title);
        fullText = (TextView) findViewById(R.id.tv_about_fulltext);
        statusText = (TextView) findViewById(R.id.tv_about_status);
    }

    private void bindDonateSection() {
        donateSection = AboutDonateSection.attach(
                this,
                new AboutDonateSection.OnQrSelectListener() {
                    @Override
                    public void onSelect(int kind, View anchor) {
                        openQrZoom(kind, anchor);
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        showList();
                    }
                });
    }

    private void bindClose(View.OnClickListener onClose) {
        if (closeButton == null) {
            return;
        }
        if (onClose == null) {
            closeButton.setVisibility(GONE);
            return;
        }
        closeButton.setOnClickListener(onClose);
    }

    private void bindBackToList() {
        View back = findViewById(R.id.btn_about_back);
        if (back == null) {
            return;
        }
        back.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                showList();
            }
        });
    }


    /** 版本行连击门的接线与焦点缝补整块收在 {@link AboutSecretEntry}。 */
    private void bindSecretEntry() {
        secretGate = AboutSecretEntry.attach(findViewById(R.id.tv_about_version),
                secretUnlock);
    }

    /** 本次进页面已连击几次（供单测核对「不落盘、每次归零」）。 */
    int secretTapCount() {
        return secretGate.taps();
    }

    /**
     * 隐藏入口的计数门（供同包单测逐次驱动）。
     *
     * <p>包私有而非 public：生产代码里只有本类的两个监听器会碰它；开放给 {@code ui} 包内单测，
     * 是因为「4 次不开 / 5 次开」这条要求必须在 JVM 上逐次断言，而 JVM 上没有布局、点不到控件。
     */
    SecretTapGate secretGate() {
        return secretGate;
    }

    // ---------------- 渲染 ----------------

    /** 版本行：版本名读不到时只显示版本号，两个都读不到时显示「读不到」。 */
    private void renderVersion() {
        TextView view = (TextView) findViewById(R.id.tv_about_version);
        if (view == null) {
            return;
        }
        if (versionName.isEmpty()) {
            view.setText(versionCode > 0
                    ? getString(R.string.about_version_code_only, String.valueOf(versionCode))
                    : getString(R.string.about_version_unknown));
            return;
        }
        view.setText(versionCode > 0
                ? getString(R.string.about_version_full, versionName, String.valueOf(versionCode))
                : versionName);
    }

    /**
     * 清单：一条一行按钮，行内只显示「组件名 · 许可证」+ 可看全文的提示。
     *
     * <p>铺完必须重建焦点链：许可行是每次重铺新建的按钮流、没有固定 id，
     * 布局里写不出「返回按钮 ↓ 第一条许可」。不接这条边时几何搜索会跳过整个清单区，
     */
    private void renderLicenses() {
        bindRepositoryLink();
        if (licensesBox == null) {
            return;
        }
        licensesBox.removeAllViews();
        for (IAboutInfo.LicenseEntry entry : licenses) {
            licensesBox.addView(licenseRow(entry));
        }
        FocusChain.link(listScroll != null ? listScroll : licensesBox, closeButton, null);
        AboutSecretEntry.linkIntoFocusChain(this, closeButton, licensesBox, secretGate);
        linkRepositoryFocus();
    }

    /** 绑定项目主页入口：地址来自 {@code CommunityLinks.repositoryUrl()}，仅有效 https 地址可点击。 */
    private void bindRepositoryLink() {
        View repoView = findViewById(R.id.btn_about_repository);
        if (repoView instanceof Button) {
            bindRepositoryButton((Button) repoView,
                    com.lykeke.launcher.domain.CommunityLinks.repositoryUrl(),
                    getString(R.string.about_repo_not_configured));
        }
    }

    String bindRepositoryButton(Button button, String url, String notConfiguredText) {
        final String trimmed = url == null ? "" : url.trim();
        java.net.URI uri = parseRepositoryUri(trimmed);
        boolean placeholder = uri != null && isPlaceholderRepositoryUri(uri);
        boolean valid = uri != null && !placeholder;
        String label = valid ? trimmed
                : (trimmed.isEmpty() || placeholder ? notConfiguredText : trimmed);
        button.setAllCaps(false);
        button.setText(label);
        button.setEnabled(valid);
        button.setClickable(valid);
        button.setFocusable(valid);
        button.setAlpha(valid ? 1f : 0.45f);
        button.setOnClickListener(valid ? new OnClickListener() {
            @Override public void onClick(View v) { openRepositoryUrl(trimmed); }
        } : null);
        return label;
    }

    /** 缝补项目主页按钮到方向键焦点链中（避开隐藏入口版本行接链时的跳过）。 */
    private void linkRepositoryFocus() {
        View repoView = findViewById(R.id.btn_about_repository);
        linkRepositoryFocus(findViewById(R.id.tv_about_version), repoView,
                repoView != null && repoView.isFocusable(), licensesBox, secretGate);
    }

    static void linkRepositoryFocus(View version, View repoView, boolean repoFocusable,
                                    android.view.ViewGroup licenses, SecretTapGate gate) {
        if (repoView == null || !repoFocusable || gate == null || !gate.isArmed()) {
            return;
        }
        if (version != null) {
            version.setNextFocusDownId(repoView.getId());
            repoView.setNextFocusUpId(version.getId());
        }
        if (licenses != null && licenses.getChildCount() > 0) {
            View first = licenses.getChildAt(0);
            repoView.setNextFocusDownId(first.getId());
            first.setNextFocusUpId(repoView.getId());
            return;
        }
        repoView.setNextFocusDownId(repoView.getId());
    }

    static boolean isValidRepositoryUrl(String url) {
        java.net.URI uri = parseRepositoryUri(url);
        return uri != null && !isPlaceholderRepositoryUri(uri);
    }

    private static java.net.URI parseRepositoryUri(String url) {
        String trimmed = url == null ? "" : url.trim();
        if (trimmed.isEmpty() || trimmed.contains(" ")) {
            return null;
        }
        try {
            java.net.URI uri = new java.net.URI(trimmed);
            String host = uri.getHost();
            return "https".equalsIgnoreCase(uri.getScheme())
                    && host != null && !host.trim().isEmpty() ? uri : null;
        } catch (java.net.URISyntaxException e) {
            return null;
        }
    }

    private static boolean isPlaceholderRepositoryUri(java.net.URI uri) {
        String host = uri.getHost().toLowerCase(java.util.Locale.US);
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(java.util.Locale.US);
        return ("github.com".equals(host) || "www.github.com".equals(host))
                && ("/user".equals(path) || path.startsWith("/user/"));
    }

    boolean openRepositoryUrl(String url) {
        return openRepositoryUrl(url, getContext());
    }

    boolean openRepositoryUrl(String url, Context context) {
        if (!isValidRepositoryUrl(url)) {
            reportStatus(context, R.string.about_repo_unavailable);
            return false;
        }
        if (context == null) {
            return false;
        }
        try {
            android.content.Intent intent = new android.content.Intent(
                    android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url.trim()));
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            if (!hasViewHandler(context, intent)) {
                reportStatus(context, R.string.about_repo_no_browser);
                return false;
            }
            context.startActivity(intent);
            reportStatus(context, R.string.about_repo_opened);
            return true;
        } catch (SecurityException e) {
            reportStatus(context, R.string.about_repo_open_denied);
            return false;
        } catch (RuntimeException e) {
            reportStatus(context, R.string.about_repo_no_browser);
            return false;
        }
    }

    boolean hasViewHandler(Context context, android.content.Intent intent) {
        android.content.pm.PackageManager pm = context.getPackageManager();
        return pm != null && intent.resolveActivity(pm) != null;
    }

    void reportStatus(Context context, int resId) {
        Context resolved = context != null ? context : getContext();
        if (resolved != null) {
            setStatus(resolved.getString(resId));
        }
    }

    private Button licenseRow(final IAboutInfo.LicenseEntry entry) {
        Button row = new Button(getContext());
        boolean night = PagePanelStyle.isNightMode(currentDayNightMode());
        row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.setPadding(PagePanelStyle.panelPaddingPx(getResources()), 0,
                PagePanelStyle.panelPaddingPx(getResources()), 0);
        FrostedPageChrome.styleGlassButton(row, night, false);
        row.setFocusable(true);
        row.setAllCaps(false);
        row.setText(getString(R.string.about_license_row, entry.name, entry.license));
        // 只有带全文的组件才可点开；没有全文的给出「只有标识」的说明
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                openFullText(entry);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, rowHeight());
        lp.bottomMargin = rowGap();
        row.setLayoutParams(lp);
        return row;
    }

    // ---------------- 全文 ----------------

    /**
     * 打开一条组件的许可证全文。
     *
     * @param entry 清单里的一条；没有全文时只更新状态行，不切到空白页
     */
    void openFullText(IAboutInfo.LicenseEntry entry) {
        if (entry == null) {
            return;
        }
        if (!entry.hasFullText()) {
            setStatus(getString(R.string.about_fulltext_missing, entry.name));
            return;
        }
        String text = readAsset(entry.licenseAsset);
        if (text == null) {
            setStatus(getString(R.string.about_fulltext_unreadable, entry.name));
            return;
        }
        if (fullTextTitle != null) {
            fullTextTitle.setText(getString(R.string.about_fulltext_title, entry.name));
        }
        if (fullText != null) {
            fullText.setText(text);
        }
        showingQrZoom = false;
        showingFullText = true;
        applyState();
        if (fullText != null) {
            fullText.requestFocus();
        }
        setStatus(getString(R.string.about_fulltext_reading, entry.license));
    }

    /** 放大查看微信 / 支付宝 / QQ 群二维码（点图或按确认键打开）。 */
    void openQrZoom(int kind) {
        openQrZoom(kind, null);
    }

    void openQrZoom(int kind, View anchor) {
        if (!AboutDonateSection.isValidKind(kind)) {
            return;
        }
        lastQrAnchor = anchor;
        showingFullText = false;
        showingQrZoom = true;
        applyState();
        if (donateSection != null) {
            donateSection.showZoom(kind, PageNightMode.isNight());
        }
        setStatus(getString(R.string.about_donate_zoom_status,
                getString(AboutDonateSection.titleResOf(kind))));
    }

    /** 回到清单态：全文与二维码放大容器隐藏，清单滚动区重新可见。 */
    void showList() {
        boolean fromZoom = showingQrZoom;
        showingFullText = false;
        showingQrZoom = false;
        applyState();
        if (donateSection != null) {
            donateSection.releaseZoomBitmap();
        }
        if (fromZoom && lastQrAnchor != null) {
            lastQrAnchor.requestFocus();
        }
        lastQrAnchor = null;
        setStatus(getString(R.string.about_status_ready));
    }

    /** 当前是否停在全文态（供单测与返回键判定）。 */
    boolean isShowingFullText() {
        return showingFullText;
    }

    /** 当前是否停在二维码放大态（供单测与返回键判定）。 */
    boolean isShowingQrZoom() {
        return showingQrZoom;
    }

    /** 把状态落到控件可见性上；无布局（纯 JVM 单测）时是空操作。 */
    private void applyState() {
        boolean showList = !showingFullText && !showingQrZoom;
        if (listScroll != null) {
            listScroll.setVisibility(showList ? VISIBLE : GONE);
        }
        if (fullTextContainer != null) {
            fullTextContainer.setVisibility(showingFullText ? VISIBLE : GONE);
        }
        if (qrZoomContainer != null) {
            qrZoomContainer.setVisibility(showingQrZoom ? VISIBLE : GONE);
        }
    }

    /**
     * 读包内 assets 全文。
     *
     * <p>用 {@link ClassLoader#getResourceAsStream} 而不是 {@code AssetManager}：
     * 同一份文件在单元测试里也能读到（Gradle 把 assets 目录挂进 test 的 classpath），
     * 于是「清单指向的文件真实存在」这条断言可以直接跑在 JVM 上。
     *
     * @param assetPath 相对 assets 根目录的路径，如 {@code licenses/LICENSE-Apache-2.0.txt}
     * @return 全文；读不到返回 null（调用方给说明，不抛异常）
     */
    String readAsset(String assetPath) {
        if (assetPath == null || assetPath.trim().isEmpty()) {
            return null;
        }
        InputStream in = null;
        try {
            in = getClass().getClassLoader().getResourceAsStream(assetPath.trim());
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toString("UTF-8");
        } catch (IOException e) {
            return null;
        } finally {
            closeQuietly(in);
        }
    }

    private static void closeQuietly(InputStream in) {
        if (in == null) {
            return;
        }
        try {
            in.close();
        } catch (IOException ignored) {
            // 只读包内文件，关不掉也不影响已经读到的内容
        }
    }

    // ---------------- PageOverlay.KeySink ----------------

    /**
     * Dialog 键转发入口：只在全文态接管返回键。
     *
     * <p>全文态按返回键先回清单（用户以为自己「退出了一层」），清单态返回 false，
     * 交还 Dialog 关掉本页——否则在方控上退不出关于页。
     *
     * @return true 表示本页已消费；清单态一律 false
     */
    @Override
    public boolean onKeyFromOverlay(int keyCode, KeyEvent event) {
        if (event == null || event.getAction() != KeyEvent.ACTION_DOWN) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && (isShowingFullText() || isShowingQrZoom())) {
            showList();
            return true;
        }
        return false;
    }

    // ---------------- 小工具 ----------------

    private void setStatus(String text) {
        if (statusText != null && text != null) {
            statusText.setText(text);
        }
    }

    private String getString(int resId) {
        return getContext() == null ? "" : getContext().getString(resId);
    }

    private String getString(int resId, Object... args) {
        return getContext() == null ? "" : getContext().getString(resId, args);
    }
}
