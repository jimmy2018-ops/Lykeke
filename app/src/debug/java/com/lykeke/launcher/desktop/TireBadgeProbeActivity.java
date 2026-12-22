package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.tire.TireModel;

/**
 * 胎压仪表取证页（<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>干什么</b>：把真 {@link TireCardView} 与真 {@link TireGaugeGrid} 摆出来，
 * 四种状态各一张、日夜两档各一遍，让项目经理在车机上真机截图 + 量像素。
 * 没有这个页，就只能靠「碰巧四轮坏成四种状态」才能验一次，等于这条修复永远验不实。
 *
 * <p><b>怎么做到「四态同屏」</b>：不伪造视图内部状态，而是走真实数据链路——
 * 用一个 {@link TireModel} 按四组真实压力读数分级，再把分级结果通过
 * {@link TireCardView#setTireData} 灌进去。阈值判定仍然只发生在
 * {@code CardStateMapper.classifyTire}，取证页不写任何一条阈值。
 *
 * <p><b>
 * <ul>
 *   <li><b>卡片形态</b>：桌面那张胎压卡（有高度上限，仪表自动收小）——验「四只圆排得下、
 *       轮位名不裁」；</li>
 *   <li><b>网格形态</b>：{@link TireGaugeGrid} 按规格给足 {@code sg_gauge_size}
 *       （88dp / 51dp 两档）——验 §8.8 写的那一只仪表。</li>
 * </ul>
 *
 * <p><b>为什么必须在 debug 源集</b>：它只为验收存在，用户侧不该有入口。
 * release 构建不编译本文件（sourceSets 已按 debug/main 分开），也不带任何权限。
 *
 * <p>启动：{@code adb shell am start -n com.lykeke.launcher/.desktop.TireBadgeProbeActivity}
 */
public class TireBadgeProbeActivity extends Activity {

    /**
     * 四组代表性读数（bar，顺序 左前 / 右前 / 左后 / 右后），每组只让一轮「严重」，
     * 其余三轮正常，这样 {@code worstTireStatus} 汇总出来正好是对应那一档。
     */
    private static final float[][] SAMPLES = {
            {2.4f, 2.4f, 2.4f, 2.4f},   // NORMAL：四轮都在 2.0~2.8
            {2.4f, 2.4f, 2.4f, 2.9f},   // WARN：一轮 > 2.8
            {2.4f, 2.4f, 2.4f, 1.5f},   // DANGER：一轮 < 1.8
            {Float.NaN, Float.NaN, Float.NaN, Float.NaN},   // OFFLINE：全部无读数
    };

    /** 每张卡片下方的标注，截图时用来对账。 */
    private static final String[] LABELS = {"NORMAL 正常", "WARN 警告", "DANGER 危险", "OFFLINE 离线"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean night = getIntent().getBooleanExtra("night", false);
        int only = getIntent().getIntExtra("state", -1);   // -1 = 四态同屏
        setTitle((night ? "夜间档" : "日间档") + " · 胎压仪表取证");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        // 页面底取与桌面同源的两档令牌：卡片底下压的必须是真实底色，否则量的对比度不作数
        root.setBackgroundColor(getResources().getColor(
                night ? R.color.bg_night : R.color.card_bg_light_alpha));
        int pad = Math.round(getResources().getDisplayMetrics().density * 8f);
        root.setPadding(pad, pad, pad, pad);

        for (int i = 0; i < SAMPLES.length; i++) {
            if (only >= 0 && only != i) {
                continue;
            }
            root.addView(section(SAMPLES[i], LABELS[i], night, only >= 0));
        }
        setContentView(root);
    }

    /**
     * 一行：真实胎压卡 + 状态标注。
     *
     * @param tall {@code true} 表示只显示这一态（取证单拍），卡片撑高好量像素
     */
    private View section(float[] readings, String label, boolean night, boolean tall) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int gap = Math.round(getResources().getDisplayMetrics().density * 6f);
        column.setPadding(0, gap, 0, gap);

        TextView tag = new TextView(this);
        tag.setText(label);
        tag.setTextSize(13f);
        tag.setTextColor(Color.YELLOW);
        column.addView(tag);

        // 走真实模型链路分级，取证页不碰阈值
        TireModel model = new TireModel();
        model.applyReadings(readings, System.currentTimeMillis());

        TireCardView card = new TireCardView(this);
        card.setDayNightMode(night ? 1 : 0);
        card.setTireData(model.pressures(), model.levels(), CardStateMapper.UNIT_BAR);
        column.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.round(getResources().getDisplayMetrics().density * (tall ? 300f : 168f))));

        // 网格形态：按规格给足 sg_gauge_size 的那只仪表（§8.8 的真身）
        TextView gridTag = new TextView(this);
        gridTag.setText(label + " · 网格形态（" + gaugeSizeLabel() + "）");
        gridTag.setTextSize(13f);
        gridTag.setTextColor(Color.CYAN);
        column.addView(gridTag);

        TireGaugeGrid grid = new TireGaugeGrid(this);
        grid.setDayNightMode(night ? 1 : 0);
        grid.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(grid);
        for (int i = 0; i < CardStateMapper.TIRE_WHEEL_COUNT; i++) {
            TireGaugeView gauge = grid.gauge(i);
            if (gauge == null) {
                continue;
            }
            gauge.setGaugeData(model.pressures()[i], model.levels()[i], CardStateMapper.UNIT_BAR);
        }
        return column;
    }

    /** 当前档的仪表直径（截图标注用）。 */
    private String gaugeSizeLabel() {
        int px = getResources().getDimensionPixelSize(R.dimen.sg_gauge_size);
        float density = getResources().getDisplayMetrics().density;
        return Math.round(px / density) + "dp";
    }
}
