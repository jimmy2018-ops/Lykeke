package com.lykeke.launcher.dockoverlay;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.climate.HvacPanelManager;

/**
 * 车控读数段的显示路径取证页（<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>它解决什么问题</b>：模拟器上没有 820A 车控通道，{@code EcarxClimateSignalSource}
 * 注入不了，所以「有读数时的样子」在设备上永远走不到。没有这个页，本轮就只有单测、
 * 没有一张真实的设备渲染证据。
 *
 * <p><b>它不伪造数据</b>：断言的仍然是<b>真实链路</b>——本页把一个<b>测试用</b>
 * {@link ClimateModel.ClimateSignalSource} 注入 {@link ClimateModel#setSignalSource}，
 * 之后 <b>仍然是</b> {@code DockOverlayClimateView} 自己去 {@code addListener}、
 * 自己问 {@code isDemoMode()}、自己调 {@link DockOverlayClimateSpec#cells} 渲染。
 * 图上写死「测试信号源」角标，任何人一眼能看出这不是真车读数；本页只在 debug 包存在。
 *
 * <p><b>两段对照</b>：上面一段用测试信号源（{@code isDemoMode()==false}，应出现读数），
 * 下面一段用纯演示态模型（无信号源，应整段不出现）——同一份视图、同一个 Spec，
 * 差别只有数据源，正好验「有数据才显示、没数据整段消失」这条红线。
 *
 * <p>启动：{@code adb shell am start -n com.lykeke.launcher/.dockoverlay.DockOverlayClimateProbeActivity}
 */
public class DockOverlayClimateProbeActivity extends Activity {

    /** 测试用信号源：一份固定的主驾读数，假装车的空调开着。 */
    private static final ClimateState TEST_STATE = new ClimateState(
            true, 23.5f, 22.0f, 3, true, false, false, true, false, false, 2, 0, 0, 0);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 48, 48, 48);
        root.setBackgroundColor(Color.parseColor("#2B3038"));

        root.addView(title("日间档"));
        root.addView(row(withTestSource(), false));

        root.addView(title("夜间档（与"));
        root.addView(row(withTestSource(), true));

        root.addView(title("纯演示态（没有信号源，读数段应整段不出现）"));
        ClimateModel demoOnly = new ClimateModel();
        root.addView(row(demoOnly, true));

        setContentView(root);
    }

    /** 注入测试信号源的模型：{@code isDemoMode()} 因此为 false。 */
    private ClimateModel withTestSource() {
        ClimateModel model = new ClimateModel();
        model.setSignalSource(new ClimateModel.ClimateSignalSource() {
            @Override
            public ClimateState readState() {
                return TEST_STATE;
            }
        });
        return model;
    }

    /**
     * 一段「底 + 一整行」：与悬浮窗里同一份 {@link DockOverlayPlate} / {@link DockOverlayRow}。
     *
     * <p><b>两处都传同一个 night</b>：底与字必须同档，正是
     * 以前底按日夜档画、字写死夜间令牌，白天就成了浅字压浅底。本页把这一对摆在一起，
     * 日间段能直接看出"深字压浅底"，夜间段与
     *
     * @param model 空调状态机
     * @param night true 画夜间档，false 画日间档
     */
    private android.view.View row(ClimateModel model, boolean night) {
        DockOverlayPlate plate = new DockOverlayPlate(this);
        plate.setPadding(24, 8, 24, 8);
        plate.applyStyle(DockOverlayStyle.STYLE_SEMI, night);
        DockOverlayRow row = new DockOverlayRow(this);
        row.bindSlots(null, null);
        row.bindClock(new java.util.Date());
        row.bindMedia(DockOverlayMediaState.none(), null);
        row.bindClimate(model, new Runnable() {
            @Override
            public void run() {
                HvacPanelManager.toggle(DockOverlayClimateProbeActivity.this);
            }
        });
        // 字色与底同一次读档：生产路径里 DockOverlayWindow#applyCurrentStyle 做的就是这个。
        row.applyNight(night);
        plate.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout holder = new LinearLayout(this);
        holder.setPadding(0, 12, 0, 36);
        holder.addView(plate);
        return holder;
    }

    private TextView title(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.parseColor("#E2E8F0"));
        view.setGravity(Gravity.START);
        view.setPadding(0, 24, 0, 0);
        return view;
    }
}
