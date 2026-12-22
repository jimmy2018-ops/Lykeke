package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.probe.IProbeSnapshot;
import com.lykeke.launcher.probe.IProbeSource;
import com.lykeke.launcher.probe.PropSnapshot;
import com.lykeke.launcher.probe.SnapshotDiff;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 *
 * <p><b>这一页回答什么</b>：这台车机到底暴露了哪些属性 / 信号。采集靠 {@link IProbeSource}
 * （实现里 exec {@code getprop} 并落盘），本页只负责触发、过滤、显示与两两对比。
 *
 * <p><b>只读</b>：不写系统属性、不发车控指令、不注册广播。对比只算「哪几条变了」，
 * 不猜它是不是转向灯——那是下一轮拿真车拨灯对照才做的事。
 *
 * <p><b>分层</b>：本页<b>零 {@code desktop/}、零 {@code storage/}</b>，数据只经 {@link IProbeSource}
 * 拿到；文本解析与差异算法都在 {@code probe/} 的纯函数里。
 *
 * <p><b>无触摸屏</b>：过滤框、两个按钮、每一行结果都可聚焦，方向键遍历 + 确认键执行；
 * 结果行本身可点，确认即把该行内容写进状态行（远距离也看得清）。
 *
 * 完整的「查了什么 / 查到什么 / 结论」搬进本页底部的「按键动作可用性」区块
 * （文本生成见 {@link ProbeKeyEvidence}），结论取<b>启动时算好并缓存</b>的那份探测结果。
 *
 * 而是按候选表逐个试、命中即停。命中第几个 / 命中哪个类名显示在本页最后一块区块
 * （文本生成见 {@link ProbeVendorEvidence}），数据同样取自启动时缓存的那份探测结果。
 *
 * 按钮接在底部三个动作的第三格，点下去先弹确认框，确认后才真写一次，且必须先确证车辆在驻车。
 * 确认框、执行、回述整块在 {@link ProbeWriteAction}，本页只把按钮、状态行与<b>写能力出口</b>
 * 交给它——这一页贴着 500 行门槛，不能再长。出口以 {@link IHvacWritePort} 构造注入
 *
 * <p><b>线程</b>：采集要跑子进程，跑在<b>宿主传进来的后台执行器</b>上（与音乐检索
 * 同一个宿主 IO 池），回来后 {@code post} 回主线程。本页<b>不自建线程池</b>：
 * {@code PageOverlay.open()} 每开一次页都会新建一个页面实例，自建池没人关就是每开一次漏一个
 * 空闲线程；线程的生命周期归宿主管，页面只借来用。
 */
public class ProbePage extends LinearLayout {

    /** 列表最多渲染多少行：属性可能上百条，全塞进去老车机会卡。 */
    private static final int MAX_ROWS = 240;

    private final IProbeSource source;
    /** 宿主后台执行器；null 时退化为在当前线程采（只可能发生在构造期误传）。 */
    private final Executor worker;

    /** 最近一次采集的快照。 */
    private IProbeSnapshot last;
    /** 上一次采集的快照（对比的左边）；首次采集前为 null。 */
    private IProbeSnapshot previous;
    /** 当前显示的差异清单；null 表示列表显示的是全量属性。 */
    private List<SnapshotDiff.Change> shownDiff;

    private EditText filterBox;
    private LinearLayout resultList;
    private TextView statusLine;
    private Button captureButton;
    private View closeButton;

    private LinearLayout keyEvidenceList;
    private TextView keyEvidenceTitle;

    private LinearLayout vendorEvidenceList;
    private TextView vendorEvidenceTitle;

    private final IHvacWritePort writePort;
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
            glass = new PageGlassBinder(this, R.id.page_probe_root).withFrostedGlass();
        }
        glass.bind();
    }

    /**
     * @param context  宿主 Context
     * @param source   探测数据源；为 null 时本页只显示「数据源缺失」，不崩
     * @param worker   宿主后台执行器（组合根传 {@code MainActivity} 的 IO 池）；为 null 时在调用线程直接采
     * @param onClose  关闭回调；为 null 时页内「返回」隐藏，由弹层兜底
     * @param writePort 车控写能力出口（组合根注入，见 {@code ProbeWriteBridge}）；
     *                  为 null 时「测试写能力」按钮恒置灰，其余功能不受影响
     */
    public ProbePage(Context context, IProbeSource source, Executor worker,
                     View.OnClickListener onClose, IHvacWritePort writePort) {
        super(context);
        setOrientation(VERTICAL);
        this.source = source;
        this.worker = worker;
        this.writePort = writePort;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_probe, this, true);
        }
        collectViews();
        applyPageStyle();
        bindClose(onClose);
        bindCapture();
        bindDiff();
        bindFilter();
        // 证据行必须先铺好再接焦点链：FocusChain 按当下的子视图建链，内容后加就不在链里。
        // 反过来（先接链后铺证据）实测就是「方向键只到采集快照 / 对比，证据区永远走不到」。
        renderKeyEvidence();
        renderVendorEvidence();
        bindWriteProbe();
        bindFocusChain();
        setStatus(R.string.probe_page_status_ready);
    }

    // ---------------- 版面 ----------------

    private void collectViews() {
        filterBox = findViewById(R.id.et_probe_filter);
        resultList = findViewById(R.id.lv_probe_result);
        statusLine = findViewById(R.id.tv_probe_status);
        captureButton = findViewById(R.id.btn_probe_capture);
        closeButton = findViewById(R.id.btn_probe_settings_close);
        keyEvidenceList = findViewById(R.id.ll_probe_key_evidence);
        keyEvidenceTitle = findViewById(R.id.tv_probe_key_title);
        vendorEvidenceList = findViewById(R.id.ll_probe_vendor_evidence);
        vendorEvidenceTitle = findViewById(R.id.tv_probe_vendor_title);
    }

    /** 全屏页统一版面：页边距 + 局部自适应磨砂玻璃。 */
    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        PagePanelStyle.applyPageInset(this);
        View root = findViewById(R.id.page_probe_root);
        if (root != null) {
            int pad = PagePanelStyle.panelPaddingPx(getResources());
            root.setPadding(pad, pad, pad, pad);
        }
        bindGlass();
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

    // ---------------- 采集 ----------------

    private void bindCapture() {
        if (captureButton == null) {
            return;
        }
        captureButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                capture();
            }
        });
    }

    /** 后台采一份快照；回来后立刻刷新列表与状态行。 */
    void capture() {
        if (source == null) {
            setStatus(R.string.probe_page_no_source);
            return;
        }
        setStatus(R.string.probe_page_capturing);
        setCapturing(true);
        final Runnable task = new Runnable() {
            @Override
            public void run() {
                final IProbeSnapshot snapshot = source.capture();
                post(new Runnable() {
                    @Override
                    public void run() {
                        onCaptured(snapshot);
                    }
                });
            }
        };
        if (worker == null) {
            task.run();
        } else {
            worker.execute(task);
        }
    }

    /** 采到了：旧快照降级为「上一次」，本次全量刷新列表。 */
    private void onCaptured(IProbeSnapshot snapshot) {
        setCapturing(false);
        if (snapshot == null) {
            setStatus(R.string.probe_page_capture_failed);
            return;
        }
        previous = last;
        last = snapshot;
        shownDiff = null;
        renderAllProps(snapshot);
        setStatus(R.string.probe_page_captured, snapshot.size());
    }

    /** 采集期间关掉按钮，防连点采出两份同一时刻的快照。 */
    private void setCapturing(boolean capturing) {
        if (captureButton != null) {
            captureButton.setEnabled(!capturing);
        }
    }

    // ---------------- 对比 ----------------

    private void bindDiff() {
        View diff = findViewById(R.id.btn_probe_diff);
        if (diff == null) {
            return;
        }
        diff.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                showDiff();
            }
        });
    }

    /** 用最近两次采集算差异并铺到列表上；不足两次直接说明。 */
    void showDiff() {
        if (last == null || previous == null) {
            setStatus(R.string.probe_page_need_two);
            return;
        }
        shownDiff = SnapshotDiff.filter(SnapshotDiff.between(previous, last), filterText());
        renderDiff(shownDiff);
        if (shownDiff.isEmpty()) {
            setStatus(R.string.probe_page_no_change);
        } else {
            setStatus(R.string.probe_page_diff_count, shownDiff.size());
        }
    }


    /**
     * 铺「按键动作可用性」区块：四个动作各一条，每条「查了什么 / 查到什么 / 结论」。
     *
     * 开车的人看不懂类名）。压短不等于删证据——早期迭代取证的结论全搬到这里。
     *
     * <p><b>为什么搬去 {@link ProbePageSections}</b>：加上这段之后本类越过了 500 行门槛，
     * 派单要求「不许压缩代码，必须拆」。渲染与证据行的构造整块搬过去，
     * 本类只剩采集 / 对比 / 过滤三件事。
     *
     * <p><b>证据行在焦点链里</b>：一句比一句长，必然被屏幕截断，所以与属性行一样
     * 可聚焦、确认键把整行写进状态行。链路位置在属性行之后、采集按钮之前。
     */
    private void renderKeyEvidence() {
        ProbePageSections.renderKeyEvidence(keyEvidenceList, keyEvidenceTitle, getContext(),
                this::getString, tapToStatus());
    }


    /**
     * 铺「车控接口自动发现」区块：候选表试下来命中第几个、哪个类名，一句话说清。
     *
     * 命中即停。候选全不通时行为与改前<b>完全一样</b>（车控置灰），所以少了这一块，
     * 用户从界面上分不出「试过四条都不通」和「压根没试」。
     *
     * <p><b>为什么调 {@link ProbePageSections}</b>：与按键证据同一套行工厂与观感，
     * 在这里再写一份行构造就是第二个真相源。
     */
    private void renderVendorEvidence() {
        ProbePageSections.renderVendorDiscovery(vendorEvidenceList, vendorEvidenceTitle, getContext(),
                this::getString, tapToStatus());
    }

    /** 证据行被确认键 / 点击时把整行写进状态行：600 高的屏上长句必然被截断。 */
    private ProbePageSections.RowTap tapToStatus() {
        return new ProbePageSections.RowTap() {
            @Override
            public void onRow(String text) {
                if (statusLine != null) {
                    statusLine.setText(text);
                }
            }
        };
    }


    /**
     * 接上「测试写能力」按钮：点击只弹确认框，确认后才真写一次，结果写进状态行。
     *
     * <p>整块交给 {@link ProbeWriteAction}：这几件事与「采集 / 对比 / 过滤」没有共用逻辑。
     * 出口靠注入，本页不认识 {@code data/}；按钮不通过就置灰但<b>不隐藏</b>——
     * 用户需要知道有这个能力，只是他的车机用不了（项目约定 §3.3）。
     */
    private void bindWriteProbe() {
        new ProbeWriteAction(getContext(), ProbeWriteAction.into(statusLine), writePort)
                .bind(findViewById(R.id.btn_probe_write));
    }

    // ---------------- 过滤 ----------------

    /**
     * 过滤框只在提交（确认键）时生效，避免每敲一个字就重铺上百行。
     *
     * <p><b>两条入口都要挂</b>：软键盘的搜索键走 {@link TextView.OnEditorActionListener}；
     * 无触摸屏车机的方控 / 旋钮确认键（DPAD_CENTER）与物理 ENTER 走 {@link OnKeyListener}——
     */
    private void bindFilter() {
        if (filterBox == null) {
            return;
        }
        filterBox.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                refreshByFilter();
                return true;
            }
        });
        filterBox.setOnKeyListener(new OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                return onFilterKey(keyCode, event);
            }
        });
    }

    /**
     * 过滤框的按键判定（只认提交键，方向键 / 删除键一律放行）。
     *
     * <p>触发<b>只在 ACTION_DOWN</b>，否则一次按压会过滤两遍；同一次按压的 ACTION_UP 一并吃掉，
     * 免得 EditText 把 UP 当点击再跑一遍 {@code performClick}。
     *
     * @param keyCode 键码
     * @param event   原始事件；IME 回放时可能为 null，按「只吃键、不触发」处理
     * @return true 表示已消费（本页接管），false 交还 EditText 正常编辑
     */
    private boolean onFilterKey(int keyCode, KeyEvent event) {
        if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER) {
            return false;
        }
        if (event != null && event.getAction() == KeyEvent.ACTION_DOWN) {
            refreshByFilter();
        }
        return true;
    }

    /** 按当前关键字重铺：差异态重算差异，全量态重铺属性。 */
    private void refreshByFilter() {
        if (shownDiff != null) {
            showDiff();
        } else if (last != null) {
            renderAllProps(last);
        }
    }

    private String filterText() {
        return filterBox == null ? "" : filterBox.getText().toString().trim();
    }

    // ---------------- 渲染 ----------------

    /** 全量属性逐行铺开（键 = 值），按关键字过滤后最多 {@value #MAX_ROWS} 行。 */
    private void renderAllProps(IProbeSnapshot snapshot) {
        clearRows();
        String keyword = filterText();
        int shown = 0;
        for (Map.Entry<String, String> entry : snapshot.properties().entrySet()) {
            if (shown >= MAX_ROWS) {
                break;
            }
            if (PropSnapshot.matches(entry.getKey(), entry.getValue(), keyword)) {
                addRow(entry.getKey() + " = " + entry.getValue());
                shown++;
            }
        }
        if (shown == 0) {
            addNote(R.string.probe_page_empty);
        }
        BlurGlassPanel.applyFrostedInk(this, PageNightMode.isNight());
        bindFocusChain();
    }

    /** 差异逐行铺开：新增 / 删除 / 变更三种前缀由 {@link SnapshotDiff.Change#describe()} 给出。 */
    private void renderDiff(List<SnapshotDiff.Change> changes) {
        clearRows();
        if (changes.isEmpty()) {
            addNote(R.string.probe_page_no_change);
        } else {
            for (SnapshotDiff.Change change : changes) {
                addRow(change.describe());
            }
        }
        BlurGlassPanel.applyFrostedInk(this, PageNightMode.isNight());
        bindFocusChain();
    }

    private void clearRows() {
        if (resultList != null) {
            resultList.removeAllViews();
        }
    }

    /**
     * 把整页的方向键链条重建一次：返回按钮 → 过滤框 → 结果每一行 → 采集快照。
     *
     * <p><b>为什么必须在代码里接</b>：结果行每次重铺都是新建的、没有固定 id，布局里写不出这条边；
     * 而几何上结果区在标题行<b>下方</b>、采集按钮在<b>最底部</b>，中间的 ScrollView 是
     * {@code focusable=false} 的大矩形，{@code FocusFinder} 会先命中它——实测就是
     * 「返回 → DOWN 落在 ScrollView 上 → 再 DOWN 直接跳到右下角对比按钮 → 卡死」，
     *
     * <p>显式 {@code nextFocus*} 不看几何，链条闭合后就不再依赖几何搜索。
     * 每次内容变化（采集 / 对比 / 过滤）后都要重调一次，见 {@link #renderAllProps} 与
     * {@link #renderDiff}。
     *
     * <p>旧方法 {@code bindFirstRowFocusAnchor} 已被本方法吸收：它只钉了「采集快照 ↔ 第一行」
     * 这一条边，管不了从顶部怎么进来，而 {@code link} 会把整条链连同首尾一起接上。
     */
    private void bindFocusChain() {
        FocusChain.link(this, closeButton, captureButton);
    }

    /**
     * 一行结果：可聚焦、可点，确认键把整行写进状态行（远距离也能看清）。
     *
     * <p>焦点底用的是工程既有的 {@code bg_item_selector}（焦点态 2dp 高亮描边），与
     * {@code RecentTaskPage} / {@code WeatherDetailPage} 的可聚焦行同一套观感。无触摸屏车机上
     * 没有可见焦点就等于分不清停在哪一行，方向键走 168 行时「看不见焦点」和「走不动」一样致命。
     */
    private void addRow(final String text) {
        TextView row = createRow(text, R.color.fg);
        if (row == null) {
            return;
        }
        row.setBackgroundResource(R.drawable.bg_item_selector);
        row.setFocusable(true);
        // setOnClickListener，会自行置 clickable）。设了 touchFocus 后手指第一下只抢
        // 焦点、performClick 被跳过（framework：View.onTouchEvent 的 focusTaken 分支），
        // 点一行取证结果没反应。方控不受影响：focusable=true 就足以进焦点遍历，
        // 方向键本身也会让窗口退出 touch mode。
        row.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (statusLine != null) {
                    statusLine.setText(text);
                }
            }
        });
        resultList.addView(row);
    }

    /** 占位提示行：说明为什么没有结果，不参与焦点链，方向键不会停在这里。 */
    private void addNote(int resId) {
        TextView note = createRow(getString(resId), R.color.muted_fg);
        if (note != null) {
            resultList.addView(note);
        }
    }

    /** 行外壳（字号 / 边距 / 文字）；上下文缺失时返回 null，调用方直接跳过。 */
    private TextView createRow(String text, int colorRes) {
        if (resultList == null) {
            return null;
        }
        return ProbePageSections.row(getContext(), text, colorRes);
    }

    private void setStatus(int resId) {
        if (statusLine != null) {
            statusLine.setText(resId);
        }
    }

    private void setStatus(int resId, int value) {
        if (statusLine != null && getContext() != null) {
            statusLine.setText(getContext().getString(resId, value));
        }
    }

    private String getString(int resId) {
        return getContext() == null ? "" : getContext().getString(resId);
    }

    /**
     *
     * <p><b>不摘会怎样</b>：{@code ThemeApplier} 是进程单例，回调会一直指向已释放的页面——
     * 用户在设置里改一次时段，进程里所有早就关掉的页面都被翻一遍配色。
     */
    @Override
    protected void onDetachedFromWindow() {
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

}
