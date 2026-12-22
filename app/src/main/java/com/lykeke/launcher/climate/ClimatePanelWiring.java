package com.lykeke.launcher.climate;

import android.view.View;
import android.widget.Button;

import com.lykeke.launcher.R;

/**
 *
 * {@code ClimatePanelView} 顶到了 537 行、撞穿单文件 500 行门槛；而本段（14 个控件
 * → domain 写入口）是面板里<b>唯一成规模的一块纯接线</b>，与「布局 / 尺寸 / 焦点 /
 * 渲染」几乎没有耦合，抽出来是最不需要付代价的切法。</p>
 *
 * <p><b>职责边界</b>：只把 {@link IHvacController} 的写方法挂到控件上，外加一个
 * 「用户摸过了」的回调（外壳用它重置自动消失定时）。本类<b>不读快照、不刷文字、
 * 不管显隐</b>——那是 {@link ClimatePanelView#render()} 的活，两件事分开才不会出现
 * 「界面读一份、接线写另一份」的状态错位。</p>
 *
 * <p><b>为什么退出钮不在这里</b>：退出钮的出口是「关掉承载本面板的壳」（悬浮窗 / 弹层），
 * 壳由调用方决定，不归空调业务管。它留在 {@link ClimatePanelView} 里由宿主注入。</p>
 */
final class ClimatePanelWiring {

    /** 控件组：面板解析完 {@code view_climate_panel.xml} 之后填进来。 */
    static final class Controls {
        Button power;
        TempDialView driverDial;
        TempDialView passengerDial;
        FanLevelView fan;
        SeatLevelView heatDriver;
        SeatLevelView ventDriver;
        SeatLevelView heatPassenger;
        SeatLevelView ventPassenger;
        Button ac;
        Button auto;
        Button sync;
        Button circulation;
        Button defrostFront;
        Button defrostRear;
        Button blowing;
        Button eco;
        Button maxAc;
    }

    /** 用户操作回调：面板内任一次交互触发。 */
    private final Runnable onUserInteraction;
    private final IHvacController controller;

    /**
     * @param controller        空调状态机，写入口的唯一归属
     * @param onUserInteraction 每次交互后回调（重置自动消失定时）
     */
    ClimatePanelWiring(IHvacController controller, Runnable onUserInteraction) {
        this.controller = controller;
        this.onUserInteraction = onUserInteraction;
    }

    /** 把 {@code controls} 里的每个控件接到 domain 写入口。 */
    void wire(Controls controls) {
        if (controls == null || controller == null) {
            return;
        }
        wirePower(controls.power);
        wireDials(controls.driverDial, controls.passengerDial);
        wireFan(controls.fan);
        wireSeats(controls.heatDriver, controls.ventDriver,
                controls.heatPassenger, controls.ventPassenger);
        wireToggles(controls.ac, controls.auto, controls.sync,
                controls.circulation, controls.defrostFront, controls.defrostRear);
        wireBlowing(controls.blowing);
        wireEcoAndMaxAc(controls.eco, controls.maxAc);
    }

    private void wirePower(Button power) {
        power.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                controller.setPower(!controller.getState().power);
                notifyUserInteraction();
            }
        });
    }

    private void wireDials(TempDialView driver, TempDialView passenger) {
        driver.setOnTempChangeListener(new TempDialView.OnTempChangeListener() {
            @Override
            public void onTempChange(float newTemp, int source) {
                controller.setTempDriver(HvacController.toTenths(newTemp));
                notifyUserInteraction();
            }
        });
        passenger.setOnTempChangeListener(new TempDialView.OnTempChangeListener() {
            @Override
            public void onTempChange(float newTemp, int source) {
                controller.setTempPassenger(HvacController.toTenths(newTemp));
                notifyUserInteraction();
            }
        });
    }

    private void wireFan(FanLevelView fan) {
        fan.setOnFanLevelChangeListener(new FanLevelView.OnFanLevelChangeListener() {
            @Override
            public void onFanLevelChange(int newLevel) {
                controller.setFanSpeed(newLevel);
                notifyUserInteraction();
            }
        });
    }

    private void wireSeats(SeatLevelView heatDriver, SeatLevelView ventDriver,
                           SeatLevelView heatPassenger, SeatLevelView ventPassenger) {
        bindSeat(heatDriver, ClimateState.ZONE_DRIVER, true);
        bindSeat(ventDriver, ClimateState.ZONE_DRIVER, false);
        bindSeat(heatPassenger, ClimateState.ZONE_PASSENGER, true);
        bindSeat(ventPassenger, ClimateState.ZONE_PASSENGER, false);
    }

    private void wireToggles(Button ac, Button auto, Button sync,
                             Button circulation, Button defrostFront, Button defrostRear) {
        ac.setOnClickListener(v -> {
            controller.toggleAc();
            notifyUserInteraction();
        });
        auto.setOnClickListener(v -> {
            controller.setAuto(!controller.getState().auto);
            notifyUserInteraction();
        });
        sync.setOnClickListener(v -> {
            controller.setSync(!controller.getState().sync);
            notifyUserInteraction();
        });
        circulation.setOnClickListener(v -> {
            controller.toggleCirculation();
            notifyUserInteraction();
        });
        defrostFront.setOnClickListener(v -> {
            controller.toggleDefrostFront();
            notifyUserInteraction();
        });
        defrostRear.setOnClickListener(v -> {
            controller.toggleDefrostRear();
            notifyUserInteraction();
        });
    }

    /** 吹风模式：单个按钮循环切档，无触摸屏车机聚焦后按确认键即可逐档走完。 */
    private void wireBlowing(Button blowing) {
        blowing.setOnClickListener(v -> {
            int next = controller.getBlowingMode() + 1;
            controller.setBlowingMode(next > IHvacController.BLOWING_MAX
                    ? IHvacController.BLOWING_MIN : next);
            notifyUserInteraction();
        });
    }

    /**
     *
     * <p>两个都是<b>纯开关</b>，互斥由 {@link IHvacController#setEco(boolean)} /
     * {@link IHvacController#setMaxAc(boolean)} 内部的快照规则处理，界面不自己「顺手关另一个」：
     * 那样一旦后端规则改了，界面这份判断就成了没人发现的第二份真相。
     *
     * <p>不可用时按钮已被 {@code setEnabled(false)}，点击回调根本不会进来。
     */
    private void wireEcoAndMaxAc(Button eco, Button maxAc) {
        eco.setOnClickListener(v -> {
            controller.setEco(!controller.isEco());
            notifyUserInteraction();
        });
        maxAc.setOnClickListener(v -> {
            controller.setMaxAc(!controller.isMaxAc());
            notifyUserInteraction();
        });
    }

    private void bindSeat(SeatLevelView view, final int zone, final boolean heat) {
        view.setOnSeatLevelChangeListener(new SeatLevelView.OnSeatLevelChangeListener() {
            @Override
            public void onSeatLevelChange(int newLevel) {
                if (heat) {
                    controller.setSeatHeat(zone, newLevel);
                } else {
                    controller.setSeatVent(zone, newLevel);
                }
                notifyUserInteraction();
            }
        });
    }

    private void notifyUserInteraction() {
        if (onUserInteraction != null) {
            onUserInteraction.run();
        }
    }

    /**
     * 吹风模式取值 → 文案资源。
     *
     * <p>放这里而不是面板里：它只服务「吹风」这一个控件，跟着接线走比跟着渲染走更近。
     * 面板渲染时调 {@link #blowingLabelRes(int)} 取文案。
     */
    static int blowingLabelRes(int mode) {
        switch (mode) {
            case IHvacController.BLOWING_FACE_FEET:
                return R.string.hvac_blowing_face_feet;
            case IHvacController.BLOWING_FEET:
                return R.string.hvac_blowing_feet;
            case IHvacController.BLOWING_FEET_DEFROST:
                return R.string.hvac_blowing_feet_defrost;
            case IHvacController.BLOWING_DEFROST:
                return R.string.hvac_blowing_defrost;
            default:
                return R.string.hvac_blowing_face;
        }
    }
}
