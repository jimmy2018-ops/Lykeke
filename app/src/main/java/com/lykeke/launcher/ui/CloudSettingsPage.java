package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cloud.CloudConfig;
import com.lykeke.launcher.cloud.CloudCredentialCodec;
import com.lykeke.launcher.cloud.CloudCredentialStore;
import com.lykeke.launcher.cloud.CloudError;
import com.lykeke.launcher.cloud.WebDavClient;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 *
 * <p><b>补的是这一段缺口</b>：{@code cloud/CloudCredentialStore} 的
 * {@link CloudCredentialStore#saveConnection} / {@link CloudCredentialStore#savePassword}
 * 早已写好，但全仓零 UI 调用方——用户装上包之后<b>没有任何办法</b>配置云盘。
 *
 * <ol>
 *   <li>顶部两段白话（这是什么 / 没有云盘怎么办），退路写明「插 U 盘就行，这页不用填」；</li>
 *   <li>主路径只留 地址 / 用户名 / 密码 / 测试连接 / 保存；</li>
 *   <li>连接方式（原「协议」）、证书、起始目录收进 {@code btn_cloud_settings_advanced}
 *       控制的可折叠区，默认 {@link #GONE}——不展示、不占焦点、不撑长首屏。</li>
 * </ol>
 * 折叠状态<b>不落盘</b>：这是一次浏览里的临时动作，不是配置。用户下次进来重新收起即可，
 * 反而少一次「上次展开过、这次突然摊开」的意外。
 *
 * <p><b>读写只经 cloud 包的公开 API</b>：本页只认注入进来的 {@link CloudCredentialStore}
 * 与 {@link WebDavClient}，<b>不 import {@code data/} 的任何实现</b>，也不碰
 * {@code SharedPreferences}。落盘仍是 {@code commit()} 同步写，熄火瞬间断电不丢配置。
 *
 * <p><b>密码纪律</b>（{@code docs/WebDAV 密码存储方案.md} §2.4 / §2.5）：
 * <ol>
 *   <li>明文只经局部 {@code char[]} 交给 {@link CloudCredentialStore#savePassword}，
 *       交完立即 {@link CloudCredentialCodec#wipe}；本类<b>没有</b>任何持有明文的字段；</li>
 *   <li>保存完 / 页面销毁时一律 {@code setText("")} 清掉密码框；</li>
 *   <li>不提供「显示密码」开关（车机是公共空间，肩窥风险高于便利性收益）；</li>
 *   <li>本类不打任何日志——地址、用户名、密码一个字节都不进日志。</li>
 * </ol>
 *
 * <p><b>无触摸屏</b>：主路径四个输入框 + 测试连接 + 保存、高级区的折叠按钮 + 两个连接方式按钮
 * + 起始目录全部在 {@link FocusChain} 链上，方向键逐项可达、确认键执行。
 * 连接方式用两个可聚焦按钮而非 {@code RadioGroup}：后者的内层 {@code RadioButton}
 * 会把同一条链拆成两站，方向键要多按一次才过得去（与 360 设置页「开关用按钮不用 Switch」
 * 同一个理由）。
 */
public class CloudSettingsPage extends LinearLayout {

    /** 落盘口（cloud 包公开 API，构造注入）。null 时保存只报失败，不崩。 */
    private final CloudCredentialStore store;
    /** 编辑草稿（纯 Java，地址校验全在里面）。 */
    private final CloudSettingsDraft draft;
    /**
     * 连接测试的后台线程。
     *
     * <p>本页自建、本页 {@link #onDetachedFromWindow()} 收，不借宿主的线程池：
     * 宿主那个池里排着会挂住的 HTTPS 请求，把「测试连接」排在它们后面等于让用户干等
     * （与故障汇报页选 {@code DiagnosticExporter.worker()} 是同一条理由的反面）。
     */
    private ExecutorService worker;

    private EditText addressField;
    private EditText userField;
    private EditText passwordField;
    private EditText rootField;
    private Button httpsButton;
    private Button httpButton;
    private Button testButton;
    private Button saveButton;
    private Button advancedButton;
    private View advancedGroup;
    private View closeButton;
    private TextView statusLine;
    /** 「音频缓存」段：占用、五档上限与清空自成一个控制器，不占主路径连接逻辑。 */
    private CloudSettingsCachePanel cachePanel;

    /** 一次连接测试是否还在跑：跑着就禁按钮，防连点并发起两轮请求。 */
    private boolean testing;
    /** 页面已销毁：晚到的主线程回调直接丢弃，不再碰界面。 */
    private boolean detached;
    /** 高级区是否已展开（只在本次浏览内有效，不落盘）。 */
    private boolean advancedExpanded;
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
            glass = new PageGlassBinder(this, R.id.cloud_settings_root)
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

    /**
     * @param context 宿主 Context
     * @param store   云盘配置落盘口；null 时保存只报失败，不崩
     * @param onClose 关闭回调；null 时页内「返回」隐藏，由弹层兜底
     */
    public CloudSettingsPage(Context context, CloudCredentialStore store,
                             View.OnClickListener onClose) {
        super(context);
        setOrientation(VERTICAL);
        this.store = store;
        this.draft = CloudSettingsDraft.from(store == null ? null : store.load());
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_cloud_settings, this, true);
        }
        collectViews();
        cachePanel = new CloudSettingsCachePanel(this, store);
        applyPageStyle();
        bindClose(onClose);
        bindScheme();
        bindSave();
        bindTest();
        bindAdvanced();
        renderDraft();
        bindFocusChain();
    }

    // ---------------- 版面 ----------------

    /** 全屏页统一版面：页边距 + 各段面板 + 底与字同档，数值全来自 {@link PagePanelStyle}。 */
    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        boolean night = PageNightMode.isNight();
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.cloud_settings_section_intro), night, true);
        PagePanelStyle.applySection(findViewById(R.id.cloud_settings_section_fallback), night, false);
        PagePanelStyle.applySection(findViewById(R.id.cloud_settings_section_address), night, false);
        PagePanelStyle.applySection(findViewById(R.id.cloud_settings_section_account), night, false);
        PagePanelStyle.applySection(findViewById(R.id.cloud_settings_section_cache), night, false);
        // 高级区默认是 GONE，套不套面板眼下都看不见；仍需套上，
        // 否则用户一展开就露出一整块没有底的裸字（前四段都是有底的）
        PagePanelStyle.applySection(findViewById(R.id.cloud_settings_section_scheme), night, false);
        PagePanelStyle.applySection(findViewById(R.id.cloud_settings_section_cert), night, false);
        PagePanelStyle.applySection(findViewById(R.id.cloud_settings_section_root), night, false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.cloud_settings_section_intro,
                R.id.cloud_settings_section_fallback,
                R.id.cloud_settings_section_address,
                R.id.cloud_settings_section_account,
                R.id.cloud_settings_section_cache,
                R.id.cloud_settings_section_scheme,
                R.id.cloud_settings_section_cert,
                R.id.cloud_settings_section_root);
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassInputs(this, night,
                R.id.et_cloud_settings_address,
                R.id.et_cloud_settings_user,
                R.id.et_cloud_settings_password,
                R.id.et_cloud_settings_root);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_cloud_settings_close,
                R.id.btn_cloud_settings_advanced,
                R.id.btn_cloud_settings_test);
        FrostedPageChrome.styleGlassButton(saveButton, night, true);
        paintScheme();
        if (cachePanel != null) {
            cachePanel.paint(night);
        }
    }

    private void collectViews() {
        addressField = findViewById(R.id.et_cloud_settings_address);
        userField = findViewById(R.id.et_cloud_settings_user);
        passwordField = findViewById(R.id.et_cloud_settings_password);
        rootField = findViewById(R.id.et_cloud_settings_root);
        httpsButton = findViewById(R.id.btn_cloud_settings_https);
        httpButton = findViewById(R.id.btn_cloud_settings_http);
        testButton = findViewById(R.id.btn_cloud_settings_test);
        saveButton = findViewById(R.id.btn_cloud_settings_save);
        advancedButton = findViewById(R.id.btn_cloud_settings_advanced);
        advancedGroup = findViewById(R.id.cloud_settings_advanced_group);
        closeButton = findViewById(R.id.btn_cloud_settings_close);
        statusLine = findViewById(R.id.tv_cloud_settings_status);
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

    /**
     * 接方向键链条：返回 → 地址 → 用户名 → 密码 → 高级（折叠）→ 测试连接 → 保存。
     *
     * <p>为什么必须接：中间是 {@code focusable=false} 的 ScrollView，几何焦点搜索会先命中它，
     *
     * <p><b>展开高级区要重新接一次链</b>：折叠时那三段是 {@code GONE}，
     * {@link FocusChain#link} 只收 VISIBLE 的控件；展开后若不重接，
     * 方向键在「高级」按钮上按确认键展开，接下来的 DOWN 会跳过整段高级区直接落到保存键——
     * 用户看到的是「展开了却点不进去」。
     */
    private void bindFocusChain() {
        FocusChain.link(this, closeButton, saveButton);
    }

    // ---------------- 高级区 ----------------

    /**
     * 「高级」折叠按钮：点一下展开 / 收起。
     *
     * <p>按钮文案带方向符号（▾ / ▸），让「现在是折着还是开着」不用点也能看出来；
     * 展开后紧接着重接焦点链（见 {@link #bindFocusChain()} 的说明）。
     */
    private void bindAdvanced() {
        if (advancedButton == null) {
            return;
        }
        advancedButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                setAdvancedExpanded(!advancedExpanded);
            }
        });
        renderAdvanced();
    }

    /**
     * 展开 / 收起高级区。
     *
     * <p>公开：单测与将来的「记住上次展开状态」都要能调它，
     * 也方便在「地址填的是明文的 http」时主动展开提示用户。
     *
     * @param expanded true 表示展开
     */
    public void setAdvancedExpanded(boolean expanded) {
        advancedExpanded = expanded;
        renderAdvanced();
        bindFocusChain();
        if (expanded && getContext() != null) {
            post(new Runnable() {
                @Override
                public void run() {
                    if (!detached) {
                        applyChrome(PageNightMode.isNight());
                    }
                }
            });
        }
    }

    private void renderAdvanced() {
        if (advancedGroup != null) {
            advancedGroup.setVisibility(advancedExpanded ? VISIBLE : GONE);
        }
        if (advancedButton != null && getContext() != null) {
            advancedButton.setText(advancedExpanded
                    ? R.string.cloud_settings_section_advanced_expanded
                    : R.string.cloud_settings_section_advanced);
        }
    }

    // ---------------- 连接方式 ----------------

    private void bindScheme() {
        if (httpsButton != null) {
            httpsButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectScheme(false);
                }
            });
        }
        if (httpButton != null) {
            httpButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectScheme(true);
                }
            });
        }
    }

    /** 换连接方式：草稿记下选择，重上两枚按钮的选中态，再把状态行按新档位重算一遍。 */
    private void selectScheme(boolean plainHttp) {
        draft.setAllowPlainHttp(plainHttp);
        paintScheme();
        readDraft();
        renderStatus();
    }

    /** 选中态＝主题色底 + 深色字，未选中＝常规底 + 主文字色（沿用 HUD / 360 设置页的取色口径）。 */
    private void paintScheme() {
        paintChoice(httpsButton, !draft.allowPlainHttp());
        paintChoice(httpButton, draft.allowPlainHttp());
    }

    private void paintChoice(Button button, boolean selected) {
        if (button == null || getContext() == null) {
            return;
        }
        FrostedPageChrome.styleGlassButton(button, PageNightMode.isNight(), selected);
    }

    // ---------------- 保存 ----------------

    private void bindSave() {
        if (saveButton == null) {
            return;
        }
        saveButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        });
    }

    /**
     * 保存：读表单 → 校验地址 → 连接配置与密码分别落盘 → 回读核对 → 清空密码框。
     *
     * <p><b>不假装成功</b>：写完必须回读一次，读回来对得上才算成功；密码写了也必须
     * {@link CloudCredentialStore#hasPassword()} 为真才算成功（加密失败时它返回 false）。
     *
     * <p><b>密码框留空表示不改</b>：留空就不动已存的那一份，这样「只想改根目录」不会顺手
     * 把密码抹掉。
     */
    void save() {
        readDraft();
        if (store == null) {
            setStatus(R.string.cloud_settings_status_failed);
            return;
        }
        if (draft.urlState() != CloudSettingsDraft.UrlState.OK) {
            setStatus(urlProblemText());
            return;
        }
        boolean ok = saveConnection();
        ok &= savePasswordIfTyped();
        if (!ok) {
            setStatus(R.string.cloud_settings_status_failed);
            return;
        }
        clearPasswordField();
        setStatus(R.string.cloud_settings_status_saved);
    }

    /** 连接配置落盘并回读核对（地址 / 用户名 / 起始目录三项逐项对上才算成功）。 */
    private boolean saveConnection() {
        String url = draft.normalizedUrl();
        boolean written = store.saveConnection(url, draft.userName(), draft.rootPath(),
                draft.allowPlainHttp());
        CloudConfig readBack = store.load();
        return written
                && url != null && url.equals(readBack.baseUrl)
                && draft.userName().equals(readBack.userName)
                && draft.rootPath().equals(readBack.rootPath);
    }

    /**
     * 密码落盘：只在密码框填了东西时执行。
     *
     * <p>明文只在这里出现一遍，交完立刻清零；本类不留任何持有明文的字段。
     */
    private boolean savePasswordIfTyped() {
        if (passwordField == null) {
            return true;
        }
        char[] plain = charsOf(passwordField.getText().toString());
        if (plain.length == 0) {
            return true;
        }
        boolean ok;
        try {
            ok = store.savePassword(plain);
        } finally {
            CloudCredentialCodec.wipe(plain);
        }
        return ok && store.hasPassword();
    }

    /** 把密码框内容转成可清零的 {@code char[]}（{@code String} 清不掉，这是 Java 的既有局限）。 */
    private static char[] charsOf(String text) {
        if (text == null || text.isEmpty()) {
            return new char[0];
        }
        char[] chars = new char[text.length()];
        text.getChars(0, text.length(), chars, 0);
        return chars;
    }

    // ---------------- 连接测试 ----------------

    private void bindTest() {
        if (testButton == null) {
            return;
        }
        testButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                testConnection();
            }
        });
    }

    /**
     * 按当前表单内容真连一次云盘（{@code PROPFIND Depth:0}，只读探测）。
     *
     * <p>走 {@link WebDavClient#probe()}（cloud 包公开 API）而不是自己在 UI 层拼 HTTP：
     * 分层不破，失败原因也由 {@link CloudError#message()} 这一处给，本页不另编一套文案。
     */
    void testConnection() {
        readDraft();
        if (testing) {
            return;
        }
        if (draft.urlState() != CloudSettingsDraft.UrlState.OK) {
            setStatus(urlProblemText());
            return;
        }
        setStatus(R.string.cloud_settings_status_testing);
        setBusy(true);
        final CloudConfig config = configOfDraft();
        final char[] plain = passwordField == null
                ? null : charsOf(passwordField.getText().toString());
        worker().execute(new Runnable() {
            @Override
            public void run() {
                probe(config, plain);
            }
        });
    }

    /** 后台线程：真连一次，再把一句人话投回主线程。密码副本在 finally 里清零。 */
    private void probe(CloudConfig config, char[] plain) {
        final int text;
        WebDavClient client = new WebDavClient(config, plain);
        try {
            text = client.probe().ok()
                    ? R.string.cloud_settings_status_test_ok
                    : R.string.cloud_settings_status_test_failed;
        } finally {
            CloudCredentialCodec.wipe(plain);
            client.close();
        }
        post(new Runnable() {
            @Override
            public void run() {
                if (detached) {
                    return;
                }
                setBusy(false);
                setStatus(text);
            }
        });
    }

    /** 把草稿折成一份配置快照（连接测试用，不落盘）。 */
    private CloudConfig configOfDraft() {
        return new CloudConfig(draft.normalizedUrl(), draft.userName(), draft.rootPath(),
                draft.allowPlainHttp(), CloudConfig.DEFAULT_CACHE_LIMIT_MB);
    }

    /** 测试期间禁掉两个动作按钮，防连点；结果回来再放开。 */
    private void setBusy(boolean busy) {
        testing = busy;
        if (testButton != null) {
            testButton.setEnabled(!busy);
        }
        if (saveButton != null) {
            saveButton.setEnabled(!busy);
        }
    }

    /** 懒建测试线程：从不点「测试连接」的车主，一个线程都不会多出来。 */
    private ExecutorService worker() {
        if (worker == null) {
            worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread thread = new Thread(r, "lykeke-cloud-test");
                    thread.setPriority(Thread.MIN_PRIORITY);
                    return thread;
                }
            });
        }
        return worker;
    }

    // ---------------- 渲染 ----------------

    /** 把已落盘的配置灌进表单（首次进页面时调一次）。 */
    private void renderDraft() {
        if (addressField != null) {
            addressField.setText(draft.address());
        }
        if (userField != null) {
            userField.setText(draft.userName());
        }
        if (rootField != null) {
            rootField.setText(draft.rootPath());
        }
        paintScheme();
        renderStatus();
    }

    /** 把表单里现在的字读回草稿（保存 / 测试 / 换协议之前各读一次，不做双向绑定）。 */
    private void readDraft() {
        if (addressField != null) {
            draft.setAddress(addressField.getText().toString());
        }
        if (userField != null) {
            draft.setUserName(userField.getText().toString());
        }
        if (rootField != null) {
            draft.setRootPath(rootField.getText().toString());
        }
    }

    /** 状态行：按地址档位说清「现在缺什么 / 已经对了」。 */
    private void renderStatus() {
        CloudSettingsDraft.UrlState state = draft.urlState();
        setStatus(state == CloudSettingsDraft.UrlState.EMPTY
                ? R.string.cloud_settings_status_ready
                : state == CloudSettingsDraft.UrlState.OK
                ? R.string.cloud_settings_status_url_ok
                : urlProblemText());
    }

    /** 地址不合法时该说的那一句：写死 http:// 但选了 https 的得单独指出来。 */
    private int urlProblemText() {
        return draft.schemeMismatch()
                ? R.string.cloud_settings_status_scheme_mismatch
                : R.string.cloud_settings_status_bad_url;
    }

    private void setStatus(int resId) {
        if (statusLine != null) {
            statusLine.setText(resId);
        }
    }

    // ---------------- 生命周期 ----------------

    /** 密码框清空：保存完 / 离开本页时各调一次，明文不在视图里多留一秒。 */
    private void clearPasswordField() {
        if (passwordField != null) {
            passwordField.setText("");
        }
    }

    /**
     * 页面从窗口摘除：清空密码框、收掉测试线程、置 {@link #detached}。
     *
     * <p>{@code shutdown()} 不打断正在跑的那一次探测（阻塞点在自己身上，强断没有意义），
     * 但不再接新任务；它手里的密码副本在 {@code finally} 里已经清零，
     * 结果回来时 {@link #detached} 已为真，不会回写任何界面。
     */
    @Override
    protected void onDetachedFromWindow() {
        detached = true;
        if (cachePanel != null) {
            cachePanel.detach();
        }
        clearPasswordField();
        if (worker != null) {
            worker.shutdown();
            worker = null;
        }
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }
}
