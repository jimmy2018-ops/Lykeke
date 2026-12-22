package com.lykeke.launcher.ui;

import android.content.Context;
import android.text.InputFilter;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.AppAliasStore;

/**
 *
 * <p>版面照 {@link DayNightSettingsPage} 的全屏页范式：顶部标题 + 三段（当前名称 / 新名称输入 /
 * 三个动作行）+ 底部状态行，走 {@code PageOverlay} 弹层承载，不新增 Activity。
 *
 * <p><b>只画界面，不判定规则</b>：能不能存、截到几个字、有没有别名，全部问
 * {@link AppAliasStore}。本页只做三件事——把用户的字交给它、把它的结论说成人话、把结果通知宿主。
 * 于是「别名到底怎么落盘」只有一处实现，页面不会与它跑偏。
 *
 * <p><b>返回键 = 取消</b>：本页不实现 {@code KeySink}，BACK 交还 Dialog 关页，
 * 而关页路径一个写操作都没有——没点「保存」就绝不会改任何东西。
 *
 * <p><b>无触摸屏</b>：输入框与三个动作按钮都在焦点遍历里，方向键逐项走、确认键执行；
 * 输入框可获焦并弹输入法，也可以只靠系统输入设备输入。
 */
public class AppRenamePage extends LinearLayout {

    /**
     * 宿主回调：改成功了 / 用户取消了。
     *
     * <p>两件事分开而不是合成一个「关闭」，因为宿主要的动作不同：成功要重查列表并关页，
     * 取消只关页。合成一个就得让宿主自己记「刚才存没存」，那是第二份状态。
     */
    public interface Host {
        /** 保存或恢复原名已生效：宿主重查应用列表，再关页。 */
        void onAliasChanged();

        /** 用户取消（取消行 / 顶部返回 / 返回键）：什么都不改，只关页。 */
        void onCancelled();
    }

    private final AppAliasStore aliases;
    private final String packageName;
    private final Host host;

    private EditText aliasInput;
    private TextView currentText;
    private TextView statusText;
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
            glass = new PageGlassBinder(this, R.id.app_rename_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChrome(PagePanelStyle.isNightMode(currentDayNightMode()));
                        }
                    });
        }
        glass.bind();
    }

    /**
     * @param context     宿主 Context；为 null 时不装布局（纯 JVM 单测路径）
     * @param aliases     别名表；为 null 时保存一律失败并如实提示，不崩
     * @param packageName 要改名的包名
     * @param systemLabel 系统读到的应用名，作为「没有别名时」的当前名称显示
     * @param host        改成功 / 取消的出口；为 null 时只落盘不关页（测试用）
     */
    public AppRenamePage(Context context, AppAliasStore aliases, String packageName,
                         String systemLabel, Host host) {
        super(context);
        setOrientation(VERTICAL);
        this.aliases = aliases;
        this.packageName = packageName;
        this.host = host;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_app_rename, this, true);
        }
        collectViews();
        applyPageStyle();
        limitInputLength();
        renderCurrent(systemLabel);
        prefillAlias();
        bindActions();
        bindFocusChain();
    }

    // ---------------- 版面（唯一真相来源：PagePanelStyle） ----------------

    /** 页边距与三段面板全部交给 {@link PagePanelStyle}，本类一个版面数字都不写死。 */
    private void applyPageStyle() {
        if (getContext() == null) {
            return;
        }
        boolean night = PagePanelStyle.isNightMode(currentDayNightMode());
        PagePanelStyle.applyPageInset(this);
        PagePanelStyle.applySection(findViewById(R.id.app_rename_section_current), night, true);
        PagePanelStyle.applySection(findViewById(R.id.app_rename_section_input), night, false);
        PagePanelStyle.applySection(findViewById(R.id.app_rename_section_actions), night, false);
        bindGlass();
        applyChrome(night);
    }

    private void applyChrome(boolean night) {
        if (getContext() == null) {
            return;
        }
        FrostedPageChrome.applySectionsGlass(this, night,
                R.id.app_rename_section_current,
                R.id.app_rename_section_input,
                R.id.app_rename_section_actions);
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassInputs(this, night, R.id.et_rename_alias);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_rename_close,
                R.id.btn_rename_restore,
                R.id.btn_rename_cancel);
        FrostedPageChrome.styleGlassButton(findViewById(R.id.btn_rename_save), night, true);
    }

    /** 本页是弹层、没有日夜广播订阅：取控制器已算好的当前档，未判定按日间（与 ThemeApplier 同口径）。 */
    private static int currentDayNightMode() {
        return PageNightMode.mode();
    }

    // ---------------- 绑定 ----------------

    private void collectViews() {
        aliasInput = (EditText) findViewById(R.id.et_rename_alias);
        currentText = (TextView) findViewById(R.id.tv_rename_current);
        statusText = (TextView) findViewById(R.id.tv_rename_status);
    }

    /**
     * 输入上限与落盘上限取同一个常量：{@link AppAliasStore#MAX_ALIAS_LENGTH}。
     *
     * <p>输入框先挡一道是为了让用户在打字时就看见界限（多敲的字打不进去），
     * 存储层那一刀仍然保留——它还要挡住的不是键盘，而是别处写进来的长串。
     */
    private void limitInputLength() {
        if (aliasInput != null) {
            aliasInput.setFilters(new InputFilter[]{
                    new InputFilter.LengthFilter(AppAliasStore.MAX_ALIAS_LENGTH)});
        }
    }

    private void bindActions() {
        bindClick(R.id.btn_rename_save, new OnClickListener() {
            @Override
            public void onClick(View v) {
                save(aliasText());
            }
        });
        bindClick(R.id.btn_rename_restore, new OnClickListener() {
            @Override
            public void onClick(View v) {
                restore();
            }
        });
        bindClick(R.id.btn_rename_cancel, new OnClickListener() {
            @Override
            public void onClick(View v) {
                cancel();
            }
        });
        bindClick(R.id.btn_rename_close, new OnClickListener() {
            @Override
            public void onClick(View v) {
                cancel();
            }
        });
    }

    private void bindClick(int viewId, OnClickListener listener) {
        View view = findViewById(viewId);
        if (view != null) {
            view.setOnClickListener(listener);
        }
    }

    /**
     * 接方向键链条：顶部「返回」→ 输入框 → 保存 → 恢复原名 → 取消。
     *
     * <p>中间是 {@code focusable=false} 的 {@link android.widget.ScrollView}，几何焦点搜索会先命中它，
     * 从顶部按 DOWN 要么丢焦点、要么跳过整片输入与动作行；所以把相邻控件的 {@code nextFocus*}
     * 显式钉死，不靠几何搜索。
     *
     * <p><b>不传出口控件</b>：几何最末一项是「取消」行而不是「保存」，把它当出口会让链尾对不上实际版面。
     * 传 null 则由 {@code FocusChain} 走「底端封口」那一支——末行 DOWN 回到顶部「返回」，形成闭环，
     * 与关于页那种「一列行 + 顶部返回」同一条规矩。
     */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_rename_close), null);
    }

    // ---------------- 三个动作 ----------------

    /**
     * 保存新名字。
     *
     * @param alias 用户输入的名字；空白与含保留字符的由 {@link AppAliasStore} 拒收，本页不预判
     * @return 是否真的存下来了（存不下来不关页，让用户能就地改）
     */
    boolean save(String alias) {
        if (aliases == null || !aliases.setAlias(packageName, alias)) {
            setStatus(R.string.app_rename_status_rejected);
            return false;
        }
        setStatus(R.string.app_rename_status_saved);
        changed();
        return true;
    }

    /** 恢复原名：删掉别名。表里本来就没有这一条也算成功（幂等），改完照样刷新抽屉。 */
    boolean restore() {
        if (aliases == null || !aliases.clearAlias(packageName)) {
            setStatus(R.string.app_rename_status_rejected);
            return false;
        }
        setStatus(R.string.app_rename_status_restored);
        changed();
        return true;
    }

    /** 取消：只关页，一个字都不改。 */
    void cancel() {
        if (host != null) {
            host.onCancelled();
        }
    }

    /** 改完了：先通知宿主重查列表，再关页（顺序反了会让用户回到一份旧列表上）。 */
    private void changed() {
        if (host == null) {
            return;
        }
        host.onAliasChanged();
    }

    // ---------------- 渲染 ----------------

    /** 当前名称：有别名显示别名（抽屉里现在就叫这个），否则显示系统名。 */
    private void renderCurrent(String systemLabel) {
        if (currentText == null) {
            return;
        }
        String name = aliases == null ? systemLabel : aliases.displayName(packageName, systemLabel);
        currentText.setText(name == null || name.trim().isEmpty()
                ? getString(R.string.app_rename_current_unknown) : name);
    }

    /** 已有别名时预填进输入框：改名多半是在原名基础上微调，不是从头打字。 */
    private void prefillAlias() {
        if (aliasInput == null || aliases == null) {
            return;
        }
        String alias = aliases.aliasOf(packageName);
        if (alias != null) {
            aliasInput.setText(alias);
            aliasInput.setSelection(alias.length());
        }
    }

    /** 输入框当前文字；没有布局（纯 JVM 单测）时返回空串。 */
    String aliasText() {
        return aliasInput == null ? "" : aliasInput.getText().toString();
    }

    private void setStatus(int resId) {
        if (statusText != null) {
            statusText.setText(resId);
        }
    }

    private String getString(int resId) {
        return getContext() == null ? "" : getContext().getString(resId);
    }

    // ---------------- 无触摸屏 ----------------

    /**
     * 把焦点先交给输入框：打开页面后方向键/键盘要有一个明确落点。
     *
     * <p>只请求焦点、不主动弹输入法（{@code showSoftInput}）：老车机上常驻的软键盘会盖住
     * 下面三个动作行，而实体键盘与方控本来就不需要它。
     */
    public void requestInitialFocus() {
        View input = aliasInput != null ? aliasInput : findViewById(R.id.btn_rename_save);
        if (input != null) {
            input.requestFocus();
        }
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
