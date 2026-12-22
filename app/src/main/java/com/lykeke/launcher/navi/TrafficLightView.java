package com.lykeke.launcher.navi;

import android.content.Context;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 * 巡航红绿灯视图容器：灯态大圆 + 读秒数字。
 *
 * <p><b>「无信号不占位」是本类唯一的硬逻辑</b>：每次渲染都问
 * {@link TrafficLightSource#shouldShow(TrafficLightSource)}，为假就 {@code GONE}——
 * 不是画一个灰圆、不是显示 {@code --}、不是留着高度等下一帧。{@code GONE} 在
 * {@code LinearLayout} 里连测量都不参与，整块一个像素都不占。
 *
 * <p><b>信号源由组合根注入</b>：本类是 UI 层，按 `项目约定.md` §3 与
 * `docs/ARCHITECTURE.md` §1.2.1，**UI 不许直接取 data 实现**——「取哪个实现」收在
 * {@code desktop/LauncherWiring}，本类只认 {@link TrafficLightSource} 接口。
 * 没注入时按无信号处理（整块 {@code GONE}），本机取不到广播就恒不显示，不留空壳。
 *
 * <p><b>颜色零新增</b>：灯色与轨道全走 {@link TrafficLightRing}（既有状态色令牌），
 * 读秒数字固定用 {@code sg_text_primary_day}（纯黑）——三种状态色（红 / 绿 / 黄）的实心面上，
 * 黑字对比度都高于白字（红 6.88:1 / 绿 9.82:1 / 黄 11.48:1，白字分别是 3.05 / 2.14 / 1.83）。
 * 这条不跟随日夜档：圆本身是有色面，跟档翻字色只会把对比度翻没。
 */
public final class TrafficLightView extends FrameLayout implements TrafficLightSource.Listener {

    private TrafficLightRing ring;
    private TextView seconds;
    private TrafficLightSource source;
    /** 是否已登记监听（避免重复登记，也保证 detach 时能准确注销）。 */
    private boolean listening;

    public TrafficLightView(Context context) {
        this(context, null);
    }

    public TrafficLightView(Context context, AttributeSet attrs) {
        super(context, attrs);
        // 布局是 <merge>：圆与读秒直接落进本容器，尺寸与 id 由使用方的标签给出
        LayoutInflater.from(context).inflate(R.layout.view_traffic_light, this, true);
        ring = (TrafficLightRing) findViewById(R.id.traffic_light_ring);
        seconds = (TextView) findViewById(R.id.traffic_light_seconds);
        setVisibility(GONE);
    }

    /**
     * 按当前信号源渲染一次。
     *
     * <p>这是「无信号不占位」的落地处：{@code shouldShow} 为假 → {@code GONE} 并清掉读数，
     * 为真才把灯色与进度铺上去。
     */
    private void render() {
        if (!TrafficLightSource.shouldShow(source)) {
            setVisibility(GONE);
            clearContent();
            return;
        }
        apply(source.current());
        setVisibility(VISIBLE);
    }

    private void apply(TrafficLight light) {
        if (ring != null) {
            ring.setState(light.lamp(), light.progressPercent());
        }
        if (seconds != null) {
            seconds.setText(String.valueOf(light.remainingSeconds()));
        }
    }

    /** 收起时把读数清空：再显示时不会先闪一下上一盏灯的秒数。 */
    private void clearContent() {
        if (ring != null) {
            ring.setState(TrafficLight.Lamp.UNKNOWN, 0);
        }
        if (seconds != null) {
            seconds.setText("");
        }
    }

    @Override
    public void onTrafficLightChanged(TrafficLight light) {
        render();
    }

    /**
     * 注入红绿灯信号源（装配根调）。
     *
     * <p><b>为什么由外面注入</b>：本类在 UI 层，按 `项目约定.md` §3 与
     * `docs/ARCHITECTURE.md` §1.2.1，<b>UI 不许直接取 data 实现</b>——
     * 取实现实例这件事收在组合根（`desktop/LauncherWiring`），本类只认接口。
     * 视图自己 `getInstance` 会让「换信号源」这件事散到界面上。
     *
     * @param source 信号源；null 时按无信号处理（整块 GONE，不占高度）
     */
    public void setSource(TrafficLightSource source) {
        detachSource();
        this.source = source;
        if (isAttachedToWindow()) {
            attachSource();
            render();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attachSource();
        render();
    }

    @Override
    protected void onDetachedFromWindow() {
        detachSource();
        super.onDetachedFromWindow();
    }

    private void attachSource() {
        if (listening || source == null) {
            return;
        }
        source.addListener(this);
        listening = true;
    }

    private void detachSource() {
        if (!listening || source == null) {
            return;
        }
        source.removeListener(this);
        listening = false;
    }
}
