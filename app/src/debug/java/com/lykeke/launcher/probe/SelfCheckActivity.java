package com.lykeke.launcher.probe;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lykeke.launcher.desktop.ImmersiveActivity;
import com.lykeke.launcher.music.MusicStores;
import com.lykeke.launcher.music.source.SourceLibrary;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageGlassSurface;

import java.util.ArrayList;
import java.util.List;

/**
 * **真机自检页**（<b>仅 debug 源集</b>，不进 release 包）。
 *
 * <p><b>为什么做这一页</b>：用户原话「现在这些功能都是代码写完了，但没人知道在真车上行不行」。
 * 这一页就是「装到车上打开就能看到实际读数」的那个东西——
 * 定位、海拔、气压计、网络、投屏发现、签名、内存存储，四个区，**实测值**。
 *
 * <p><b>硬约束（派单 §3.3）</b>：
 * <ol>
 *   <li><b>只在 debug 源集</b>：本文件在 {@code app/src/debug/java/}，
 *       release 构建不编它；{@code app/src/debug/AndroidManifest.xml} 注册的也是它；</li>
 *   <li><b>脱敏</b>：经纬度只留 2 位小数、SSID 只留 3 字符（见 {@link SelfCheckText}）；</li>
 *   <li><b>不自动扫</b>：GPS / 气压计 / DLNA / 来源测试连接<b>都要点一下才开</b>
 *       （{@code 项目约定.md} §3 极简启动）；</li>
 *   <li>每块下面有<b>「复制」</b>按钮（把这块的读数拷到剪贴板，方便发给 PM）；</li>
 *   <li><b>继承 {@link ImmersiveActivity}</b>；</li>
 *   <li>配色只用 {@code sg_*} 双档令牌；间距 8dp / 4dp 栅格；单文件 ≤500 纯代码行。</li>
 * </ol>
 *
 * <p><b>四块</b>：①定位与海拔（{@link LocationBlock}）②网络（{@link NetworkBlock}）
 * ③投屏（{@link CastBlock}）④环境（{@link EnvironmentBlock}）。
 * 每块只管「自己的读数」，装配与版面全在本类。
 *
 * <p><b>底走玻璃</b>：整页铺 {@code PageGlassSurface}（§12A 二级窗口那一档），
 * 与桌面卡片、与 Dock 同一块玻璃——自检页本身也要符合本工程的视觉规范。
 */
public class SelfCheckActivity extends ImmersiveActivity {

    /** 四块（顺序即屏幕上的顺序）。 */
    private final List<SelfCheckBlock> blocks = new ArrayList<SelfCheckBlock>();

    /** 每一块对应的读数视图。 */
    private final List<TextView> readouts = new ArrayList<TextView>();

    /** 当前是否夜间档。 */
    private boolean night;

    /** 档位选择：{@code day} / {@code night}；没给就按当前档。 */
    private static final String EXTRA_MODE = "mode";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        night = resolveNight(getIntent() == null ? null
                : getIntent().getStringExtra(EXTRA_MODE));
        setContentView(buildPage());
        refreshAll();
    }

    /**
     * 档位判定：给了参数就按参数（实拍要日/夜两套），
     * 没给就按全站当前档（{@code PageNightMode}）。
     */
    private boolean resolveNight(String mode) {
        if ("day".equals(mode)) {
            return false;
        }
        if ("night".equals(mode)) {
            return true;
        }
        return com.lykeke.launcher.ui.PageNightMode.mode() == 1;
    }

    // ---------------- 版面 ----------------

    /** 造整页（滚动容器 + 四块）。 */
    private View buildPage() {
        ScrollView scroller = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        scroller.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        // **页边距写在内容层上，不写在玻璃载体上**：
        // `View.setBackground` 会把该视图自己的 padding 换成 drawable 的 padding
        // （本项目的玻璃底 padding 为 0）——写在载体上就会被抹掉。
        // 与「添加来源」页同一口径（`music/MusicSourcesPageView` 的类注释）。
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(16), dp(24), dp(16));
        root.addView(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        addBlocks(content);
        applyGlass(scroller, root);
        return scroller;
    }

    /**
     * 铺玻璃底（§12A 二级窗口那一档）。
     *
     * <p><b>为什么布局跑完要再铺一次</b>：{@code PageGlassSurface.blurredBaseFor}
     * 要视图已量出宽高才拿得到模糊壁纸那一块；刚 inflate 完宽高是 0，
     * 那一次铺出来的玻璃<b>没有模糊底</b>——那不是「另一种降级」，那是另一种材质。
     */
    private void applyGlass(View page, View contentRoot) {
        PageGlassSurface.apply(page, contentRoot, night);
        page.post(new Runnable() {
            @Override
            public void run() {
                PageGlassSurface.apply(page, contentRoot, night);
            }
        });
    }

    /** 把四块摆进页面。 */
    private void addBlocks(LinearLayout root) {
        blocks.add(new LocationBlock(this));
        blocks.add(new NetworkBlock(this, sourceLibrary()));
        blocks.add(new CastBlock(this));
        blocks.add(new EnvironmentBlock(this));
        for (SelfCheckBlock block : blocks) {
            root.addView(buildBlock(block));
        }
    }

    /** 造一块（标题 + 读数 + 动作按钮 + 复制按钮）。 */
    private View buildBlock(final SelfCheckBlock block) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(8), 0, dp(16));

        TextView title = new TextView(this);
        title.setText(block.title());
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setTextColor(SoftGlassScheme.color(getResources(),
                SoftGlassScheme.ROLE_TEXT_PRIMARY, night ? 1 : 0));
        box.addView(title);

        TextView readout = new TextView(this);
        readout.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        readout.setTextColor(SoftGlassScheme.color(getResources(),
                SoftGlassScheme.ROLE_TEXT_SECONDARY, night ? 1 : 0));
        readout.setPadding(0, dp(8), 0, dp(8));
        readout.setTextIsSelectable(true);
        box.addView(readout);
        readouts.add(readout);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.START);
        String action = block.actionLabel();
        if (action != null) {
            buttons.addView(actionButton(action, block));
            buttons.addView(spacer());
        }
        buttons.addView(copyButton(block));
        box.addView(buttons);

        block.setOnChanged(new Runnable() {
            @Override
            public void run() {
                refreshAll();
            }
        });
        return box;
    }

    /** 动作按钮（48dp 高，可获焦）。 */
    private Button actionButton(String label, final SelfCheckBlock block) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        button.setFocusable(true);
        button.setFocusableInTouchMode(true);
        applyButtonLook(button, false);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                block.onAction();
                refreshAll();
            }
        });
        return button;
    }

    /** 复制按钮（把这块的读数拷到剪贴板）。 */
    private Button copyButton(final SelfCheckBlock block) {
        Button button = new Button(this);
        button.setText("复制");
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        button.setFocusable(true);
        button.setFocusableInTouchMode(true);
        applyButtonLook(button, true);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyToClipboard(block);
            }
        });
        return button;
    }

    /** 两个按钮之间那 8dp。 */
    private View spacer() {
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        return view;
    }

    /** 按钮外观（走既有那族近透明底 + 焦点框）。 */
    private void applyButtonLook(Button button, boolean primary) {
        int mode = night ? 1 : 0;
        if (primary) {
            button.setBackgroundResource(SoftGlassScheme.accentSoftRes(mode));
            button.setTextColor(SoftGlassScheme.color(getResources(),
                    SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        } else {
            button.setBackgroundResource(SoftGlassScheme.cardGlassRes(mode));
            button.setTextColor(SoftGlassScheme.color(getResources(),
                    SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        }
    }

    // ---------------- 数据 ----------------

    /** 来源门面（拿不到就是 null，界面据此说「没配来源」）。 */
    private SourceLibrary sourceLibrary() {
        try {
            return MusicStores.sources(this);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 四块全部刷新一遍。 */
    private void refreshAll() {
        for (int i = 0; i < blocks.size() && i < readouts.size(); i++) {
            readouts.get(i).setText(blocks.get(i).report());
        }
    }

    /** 把一块的读数拷到剪贴板。 */
    private void copyToClipboard(SelfCheckBlock block) {
        String text = block.title() + "\n" + block.report();
        try {
            ClipboardManager manager = (ClipboardManager) getSystemService(
                    Context.CLIPBOARD_SERVICE);
            if (manager == null) {
                return;
            }
            manager.setPrimaryClip(ClipData.newPlainText("SelfCheck", text));
            toast("已复制「" + block.title() + "」");
        } catch (Exception e) {
            toast("复制失败：" + e.getClass().getSimpleName());
        }
    }

    /** 一句短提示（Toast 在 600dp 车机上 2 秒就没了，只作辅助）。 */
    private void toast(String text) {
        try {
            android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            // Toast 起不来就算了：读数本来就在屏上
        }
    }

    /** dp 折算成 px。 */
    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        for (SelfCheckBlock block : blocks) {
            if (block instanceof LocationBlock) {
                ((LocationBlock) block).release();
            } else if (block instanceof CastBlock) {
                ((CastBlock) block).release();
            }
        }
        super.onDestroy();
    }
}
