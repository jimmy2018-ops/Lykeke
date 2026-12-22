package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.climate.HvacController;
import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.domain.motion.MotionScene;
import com.lykeke.launcher.domain.motion.MotionSceneManager;
import com.lykeke.launcher.domain.motion.SceneExecutionContext;
import com.lykeke.launcher.domain.motion.SceneExecutionContextImpl;
import com.lykeke.launcher.volume.AudioVolumePort;

/**
 *
 * <p>显示可用场景列表，点击任意场景立即触发并显示执行状态。
 * 走 {@link PageOverlay} 弹层，不新增 Activity；返回键天然关闭。
 *
 * <p><b>只渲染，不判定</b>：所有场景数据与执行逻辑来自 domain/motion 包，
 * 本页不写任何场景定义，只负责展示与交互。
 *
 * <p><b>无触摸屏</b>：每个场景是一个可聚焦按钮，方向键逐条选、确认键触发；
 * 触发后状态行会显示执行结果。
 */
public class ScenesPage extends LinearLayout {

    private final Context context;
    private final MotionSceneManager sceneManager;
    private final SceneExecutionContext contextImpl;
    private LinearLayout sceneList;
    private TextView statusText;

    /**
     *
     * <p>改前本页构造完就只把场景按钮挂上去：页根与布局根都是透明的，
     * 既没有磨砂底，也没有发丝边——读作一张「飘在弹层上的白字」。
     * {@code check_glass_cover} 就是扫这一条。
     */
    private PageGlassBinder glass;

    /**
     * @param context 宿主 Context
     * @param onClose 关闭回调；为 null 时页内「返回」隐藏，由弹层右上角兜底
     */
    public ScenesPage(Context context, View.OnClickListener onClose) {
        super(context);
        this.context = context;
        this.sceneManager = MotionSceneManager.getInstance();

        // 构建执行上下文（A 写的是 ClimateController——那个类不存在，实为 HvacController）
        this.contextImpl = new SceneExecutionContextImpl(
                context,
                context != null ? HvacController.getInstance(context) : null,
                context != null ? DayNightController.getInstance(context) : null,
                context != null ? new AudioVolumePort(context) : null
        );

        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_scenes, this, true);
        }
        collectViews();
        PagePanelStyle.applyPageInset(this);
        bindClose(onClose);
        renderScenes();
        bindFocusChain();
        bindGlass();
    }

    /**
     * 铺整页玻璃（页根 + 布局根两层），并跟日夜档重铺。
     *
     * <p><b>为什么用 {@link PageGlassBinder} 而不是自己调 {@code PageGlassSurface}</b>：
     * 那一支自带「布局跑完再补刷一次模糊底」与「切档重铺」——
     * 构造期页根宽高是 0，模糊底恒为 null，只自己调一次的话玻璃永远停在
     */
    private void bindGlass() {
        if (glass == null) {
            glass = new PageGlassBinder(this, R.id.page_scenes_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChromeTheme();
                        }
                    });
        }
        glass.bind();
    }

    /** 日夜档变了：玻璃底由 binder 重铺，页内的按钮与图标跟着换一套。 */
    private void applyChromeTheme() {
        boolean night = PageNightMode.isNight();
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night, R.id.btn_scenes_close);
        if (sceneList != null) {
            for (int i = 0; i < sceneList.getChildCount(); i++) {
                FrostedPageChrome.styleGlassButton(sceneList.getChildAt(i), night, false);
            }
        }
    }

    /**
     * 页面离开窗口：摘掉日夜档回调。
     *
     * <p><b>不摘会怎样</b>：{@code ThemeApplier} 是进程单例，回调会一直指向已释放的页面。
     */
    @Override
    protected void onDetachedFromWindow() {
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

    private void collectViews() {
        sceneList = findViewById(R.id.ll_scenes_list);
        statusText = findViewById(R.id.tv_scenes_status);
    }

    private void bindClose(View.OnClickListener onClose) {
        Button closeBtn = findViewById(R.id.btn_scenes_close);
        if (closeBtn != null && onClose != null) {
            closeBtn.setOnClickListener(onClose);
        }
    }

    /**
     * 渲染场景列表。
     * 每个场景是一个按钮，点击后执行该场景并显示状态。
     */
    private void renderScenes() {
        if (sceneList == null) {
            return;
        }
        sceneList.removeAllViews();

        MotionScene[] scenes = sceneManager.getAllScenes();
        for (MotionScene scene : scenes) {
            Button sceneBtn = createSceneButton(scene);
            sceneList.addView(sceneBtn);
        }
    }

    private Button createSceneButton(final MotionScene scene) {
        Button btn = new Button(context);
        btn.setId(View.generateViewId());
        btn.setText(scene.getName());
        btn.setPadding(14, 16, 14, 16);
        btn.setBackgroundResource(R.drawable.bg_item_selector);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                executeScene(scene);
            }
        });

        return btn;
    }

    /**
     * 执行指定场景并更新状态行。
     */
    private void executeScene(MotionScene scene) {
        if (statusText != null) {
            statusText.setText(R.string.scenes_executing);
        }

        MotionScene.MotionSceneResult result = scene.execute(contextImpl);

        if (statusText == null) {
            return;
        }
        if (result == null) {
            statusText.setText(R.string.scenes_failed);
            return;
        }
        // 「部分成功」看的是统计里既成功又有失败的动作，
        // 不是 result 上的一个 boolean（A 写的 isPartialSuccess() 并不存在）。
        MotionScene.SceneExecutionStats stats = result.getStats();
        boolean partial = !result.isSuccess() && stats != null
                && stats.getActionsSuccess() > 0 && stats.getActionsFailed() > 0;
        if (result.isSuccess()) {
            statusText.setText(R.string.scenes_success);
        } else if (partial) {
            statusText.setText(R.string.scenes_partial_success);
        } else {
            statusText.setText(R.string.scenes_failed);
        }
    }

    /**
     * 焦点链：关闭钮 → 场景按钮逐条 → 回环。
     *
     * <p>场景按钮是 {@link #renderScenes()} 里逐个 new 出来的（没有稳定 XML id），
     * 所以链由 {@link FocusChain} 按几何顺序串起页内所有可聚焦子视图：
     * 无触摸屏车机上方向键先落在「返回」，往下就是第一条场景。
     */
    private void bindFocusChain() {
        FocusChain.link(this, findViewById(R.id.btn_scenes_close), null);
    }
}
