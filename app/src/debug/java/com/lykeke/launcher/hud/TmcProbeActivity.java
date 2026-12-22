package com.lykeke.launcher.hud;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.amap.IAmapBridge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * HUD 路况色带探针（仅 debug 源集，不进 release）。
 *
 * <p>四块内容：
 * <ol>
 *   <li>三个样本（正常 / 含脏值 / 空）→ 色带预览 + 尺寸 + 字节数 + 段数；</li>
 *   <li>四种 extra 形态注入 → 自己造 {@link Bundle} 走 {@link AmapBridge#dispatchAmapIntent(Bundle)}，
 *       显示收到的段数与等级序列（用本页自己的桥实例，不碰桌面单例）；</li>
 *   <li>relay 全链：假控制器 + 假时钟 + 直接执行器，逐条复现「首下 / 内容未变 / 节流 / 未连接 / stop」；</li>
 *   <li>常量值。</li>
 * </ol>
 *
 * <p>文字全部硬编码中文：探针不进 release，不值得为它加字符串资源。
 */
public class TmcProbeActivity extends AppCompatActivity {

    private static final int[] SAMPLE_NORMAL = {0, 1, 2, 3, 1, 0};
    private static final int[] SAMPLE_DIRTY = {7, -1, 2, 99, 0};
    private static final int[] SAMPLE_A = {0, 1, 2, 3};
    private static final int[] SAMPLE_B = {3, 3, 0, 0};
    private static final int[] SAMPLE_C = {1, 1};
    private static final int[] SAMPLE_D = {0, 0};

    private TextView tvSample;
    private TextView tvInject;
    private TextView tvRelay;
    private ImageView barView;

    /** 色带配色：从既有令牌解一次，探针里所有自绘与中继共用同一套。 */
    private final HudPalette palette = HudPalette.from(this);

    /** 探针私有的高德桥：不碰桌面单例，注入结果与桌面互不影响。 */
    private AmapBridge probeBridge;
    private FakeController fakeController;
    private FakeClock fakeClock;
    private HudTmcRelay relay;
    /** 探针自己记的「上一次成功下发」：时刻与内容，供按 §2.4 顺序复算跳过原因。 */
    private long lastSentAtMs = -1;
    private int[] lastSentLevels;
    private boolean relayStopped;
    /** 已完成的注入记录（每形态一行，供一屏对账）。 */
    private final List<String> injectLines = new ArrayList<String>();
    /** 正在注入的那一行的前缀；回调到达时用来拼成整行，null 表示没有进行中的注入。 */
    private String pendingPrefix;
    private ScrollView injectBox;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(12, 8, 12, 8);
        addSampleBlock(root);
        addInjectBlock(root);
        addRelayBlock(root);
        addConstantsBlock(root);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        probeBridge = new AmapBridge(this);
        probeBridge.registerTmcListener(new IAmapBridge.TmcListener() {
            @Override
            public void onTmcUpdate(int segCount, int[] levels) {
                String reply = "收到 segCount=" + segCount + " levels=" + Arrays.toString(levels);
                if (pendingPrefix != null) {
                    injectLines.add(pendingPrefix + reply);
                    pendingPrefix = null;
                } else {
                    injectLines.add(reply);
                }
                renderInject();
            }
        });
        setUpRelay();
        showSample(SAMPLE_NORMAL);
    }

    /** ① 三个样本按钮 + 预览 + 读数。 */
    private void addSampleBlock(LinearLayout root) {
        root.addView(section("① 色带样本（自绘 → JPEG）"));
        barView = new ImageView(this);
        root.addView(barView);
        tvSample = body();
        root.addView(tvSample);
        root.addView(row(sampleButton("正常 " + Arrays.toString(SAMPLE_NORMAL), SAMPLE_NORMAL),
                sampleButton("含脏值 " + Arrays.toString(SAMPLE_DIRTY), SAMPLE_DIRTY),
                sampleButton("空", new int[0])));
    }

    /** ② 四种 extra 形态按钮 + 回调累加区。 */
    private void addInjectBlock(LinearLayout root) {
        root.addView(section("② 四种 extra 形态注入"));
        tvInject = body();
        // 注入日志逐行变长。固定高度才留得住按钮位置：否则每点一次按钮就被文字顶下去，
        // 下一次就点不中（这是本页第一版实测踩到的坑）。
        ScrollView box = new ScrollView(this);
        box.addView(tvInject);
        injectBox = box;
        root.addView(box, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(120)));
        root.addView(row(injectButton("int[]", 0), injectButton("String 逗号", 1),
                injectButton("String JSON", 2), injectButton("byte[]", 3)));
        renderInject();
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    /** ③ relay 全链五步按钮 + 记账区。 */
    private void addRelayBlock(LinearLayout root) {
        root.addView(section("③ relay 全链（假控制器）"));
        tvRelay = body();
        root.addView(tvRelay);
        root.addView(row(relayButton("① 已连接·注入A", 0), relayButton("② 再注入A", 1),
                relayButton("③ 注入B(<10s)", 2), relayButton("④ 未连接·注入C(>10s)", 3),
                relayButton("⑤ stop 后注入", 4)));
    }

    /** ④ 常量值，供截图对账。 */
    private void addConstantsBlock(LinearLayout root) {
        root.addView(section("④ 常量"));
        TextView constants = body();
        constants.setText("Tmc.BAR_WIDTH=" + Tmc.BAR_WIDTH
                + "  Tmc.BAR_HEIGHT=" + Tmc.BAR_HEIGHT
                + "  Tmc.MAX_JPEG_KB=" + Tmc.MAX_JPEG_KB
                + "  Tmc.MAX_SEGMENTS=" + Tmc.MAX_SEGMENTS
                + "  DEFAULT_MIN_INTERVAL_MS=" + HudTmcRelay.DEFAULT_MIN_INTERVAL_MS);
        root.addView(constants);
    }

    // ---------------------------------------------------------------- ① 色带样本

    private Button sampleButton(String label, final int[] levels) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(11f);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSample(levels);
            }
        });
        return b;
    }

    /** 归一化 → 自绘预览 → 压 JPEG，报告段数 / 尺寸 / 字节数。 */
    private void showSample(int[] rawLevels) {
        if (Tmc.isEmpty(rawLevels)) {
            barView.setImageDrawable(null);
            tvSample.setText("空段，不下发（原始段数=0）");
            return;
        }
        int[] levels = Tmc.normalize(rawLevels);
        byte[] jpeg = Tmc.buildJpeg(levels, palette);
        Bitmap bmp = Tmc.drawBar(levels, palette);
        barView.setImageBitmap(bmp);
        tvSample.setText("段数=" + levels.length + " 等级=" + Arrays.toString(levels)
                + "\n尺寸=" + Tmc.BAR_WIDTH + "x" + Tmc.BAR_HEIGHT
                + " 位图=" + bmp.getWidth() + "x" + bmp.getHeight()
                + " 字节数=" + jpeg.length + " (上限 " + (Tmc.MAX_JPEG_KB * 1024) + " 字节)");
    }

    // ---------------------------------------------------------------- ② 形态注入

    private Button injectButton(String label, final int form) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(11f);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                inject(form);
            }
        });
        return b;
    }

    /** 四种 extra 形态各造一条 Bundle，走真实解析入口；期望都是 segCount=4 levels=[0,1,2,3]。 */
    private void inject(int form) {
        Bundle extras = new Bundle();
        String injected;
        if (form == 0) {
            extras.putIntArray(AmapBridge.EXTRA_TMC_SEGMENT, new int[]{0, 1, 2, 3});
            injected = "int[]{0,1,2,3}";
        } else if (form == 1) {
            extras.putString(AmapBridge.EXTRA_TMC_SEGMENT, "0,1,2,3");
            injected = "\"0,1,2,3\"";
        } else if (form == 2) {
            extras.putString(AmapBridge.EXTRA_TMC_SEGMENT, "[0,1,2,3]");
            injected = "\"[0,1,2,3]\"";
        } else {
            extras.putByteArray(AmapBridge.EXTRA_TMC_SEGMENT, new byte[]{0, 1, 2, 3});
            injected = "byte[]{0,1,2,3}";
        }
        // 先记下本次意图：回调是同步的（CopyOnWriteArrayList 直接遍历），
        // 下面 dispatch 返回时这一行已经写完
        pendingPrefix = "形态[" + (form + 1) + "] " + injected + " → ";
        probeBridge.dispatchAmapIntent(extras);
        if (pendingPrefix != null) {
            injectLines.add(pendingPrefix + "无回调");
            pendingPrefix = null;
        }
        renderInject();
    }

    /** 每次注入只占一行：形态 → 注入值 → 实际收到的段数与等级，一屏能看全四行。 */
    private void renderInject() {
        StringBuilder sb = new StringBuilder("期望 segCount=4 levels=[0, 1, 2, 3]\n");
        for (String line : injectLines) {
            sb.append(line).append('\n');
        }
        tvInject.setText(sb.toString());
        if (injectBox != null) {
            injectBox.post(new Runnable() {
                @Override
                public void run() {
                    injectBox.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
    }

    // ---------------------------------------------------------------- ③ relay 全链

    private void setUpRelay() {
        fakeController = new FakeController();
        fakeClock = new FakeClock();
        final Executor direct = new Executor() {
            @Override
            public void execute(Runnable command) {
                command.run();
            }
        };
        relay = new HudTmcRelay(fakeController, probeBridge, Tmc.canvasRenderer(palette), direct,
                fakeClock, HudTmcRelay.DEFAULT_MIN_INTERVAL_MS);
        relay.start();
        renderRelay("relay 已就绪");
    }

    private Button relayButton(String label, final int step) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(11f);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runStep(step);
            }
        });
        return b;
    }

    /** 按 §4.1 V5 的①②③④⑤顺序推进：每步只改假时钟 / 假连接开关，再注入一次。 */
    private void runStep(int step) {
        int[] levels = SAMPLE_A;
        if (step == 0) {
            fakeController.connected = true;
            fakeClock.now = 1000L;
        } else if (step == 1) {
            fakeClock.now = 2000L;
        } else if (step == 2) {
            fakeClock.now = 3000L;
            levels = SAMPLE_B;
        } else if (step == 3) {
            fakeController.connected = false;
            fakeClock.now = 20_000L;
            levels = SAMPLE_C;
        } else {
            relay.stop();
            relayStopped = true;
            fakeClock.now = 40_000L;
            levels = SAMPLE_D;
        }
        int before = fakeController.sendCount;
        relay.onTmcUpdate(levels.length, levels);
        fakeController.lastReason = reasonAfter(before, levels);
        if ("已下发".equals(fakeController.lastReason)) {
            lastSentAtMs = fakeClock.now;
            lastSentLevels = Tmc.normalize(levels);
        }
        renderRelay("已执行第 " + (step + 1) + " 步");
    }

    /**
     * 按 §2.4 的五步顺序复算本轮结果（「已下发」或跳过原因）。
     *
     * <p>relay 只写日志、不向控制器回报原因，探针据此按同序自己记一份账，
     * 与 logcat 里那一行应一一对应。这份账只在 debug 探针里，不参与生产逻辑。
     */
    private String reasonAfter(int sentBefore, int[] levels) {
        if (relayStopped) {
            return "已 stop，不订阅";
        }
        if (Tmc.isEmpty(levels)) {
            return "空段";
        }
        if (fakeController.sendCount > sentBefore) {
            return "已下发";
        }
        if (lastSentLevels != null && Arrays.equals(Tmc.normalize(levels), lastSentLevels)) {
            return "内容未变";
        }
        if (lastSentAtMs >= 0
                && fakeClock.now - lastSentAtMs < HudTmcRelay.DEFAULT_MIN_INTERVAL_MS) {
            return "节流";
        }
        return "未连接";
    }

    private void renderRelay(String stepLabel) {
        tvRelay.setText(stepLabel
                + "\n下发次数=" + fakeController.sendCount
                + "  最近字节数=" + fakeController.lastBytes
                + "  最近一次跳过原因=" + fakeController.lastReason
                + "\n假连接=" + fakeController.connected + "  假时钟=" + fakeClock.now + "ms");
    }

    // ---------------------------------------------------------------- 视图小工具

    private TextView section(String title) {
        TextView tv = new TextView(this);
        tv.setText("—— " + title + " ——");
        tv.setTextSize(14f);
        tv.setPadding(0, 12, 0, 2);
        return tv;
    }

    private TextView body() {
        TextView tv = new TextView(this);
        tv.setTextSize(12f);
        tv.setPadding(0, 2, 0, 4);
        return tv;
    }

    private LinearLayout row(View... buttons) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (View b : buttons) {
            row.addView(b);
        }
        return row;
    }

    /** 假控制器：只记账，不碰蓝牙。 */
    private static final class FakeController implements IHudController {
        int sendCount;
        int lastBytes;
        /** 最近一次判定结果（「已下发」或跳过原因），由探针写。 */
        String lastReason = "（无）";
        boolean connected = true;

        @Override
        public void start(Listener l) {
        }

        @Override
        public void stop() {
            connected = false;
        }

        @Override
        public boolean isConnected() {
            return connected;
        }

        @Override
        public int connectionState() {
            return connected ? STATE_CONNECTED : STATE_DISCONNECTED;
        }

        @Override
        public void send(byte[] frame) {
            sendCount++;
            lastBytes = frame == null ? 0 : frame.length;
        }
    }

    /** 假时钟：步与步之间手动推进。 */
    private static final class FakeClock implements HudTmcRelay.Clock {
        long now = 1000L;

        @Override
        public long nowMs() {
            return now;
        }
    }
}
