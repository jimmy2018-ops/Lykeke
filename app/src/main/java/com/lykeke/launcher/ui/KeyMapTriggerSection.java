package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.keys.KeyActionCatalog;
import com.lykeke.launcher.keys.KeyGestureDispatcher;
import com.lykeke.launcher.keys.KeyGestureGate;
import com.lykeke.launcher.keys.KeyGestureHub;
import com.lykeke.launcher.keys.KeyTriggerSettings;

/**
 *
 * <p><b>为什么单独一个类</b>：{@code ui/KeyMapPage} 已经 489 行贴着 500 行门槛。
 * 这一段自带三个可聚焦按钮 + 一行说明，与「选键 / 选动作 / 全局方控」三段没有共享状态，
 * 抽出来不破坏任何边界——它只碰 {@code ICustomKeyManager} 的三个公开读写口。
 *
 * <p><b>为什么是三个按钮而不是一个循环切换的按钮</b>：一个键可以同时绑三档
 * （单击回主页、双击切 360、长按静音），循环按钮只能表达「唯一一档」，表达不了这种组合。
 * 三个按钮各自可聚焦、各自切换，方向键上下走完就能配全，与工程里九个弹层页同一套交互。
 *
 * <p><b>无 Context 的 JVM 单测</b>：布局没加载时 {@code root} 为 null，构造与查找都是空操作，
 * 选中态仍可读写（走注入的 {@code ICustomKeyManager}）。
 */
final class KeyMapTriggerSection {

    /** 触发方式的读写口（生产实现是 {@code CustomKeyManager}）。 */
    interface Host {

        /**
         * @param keyCode 键码
         * @param event   触发方式
         * @return 该档绑的动作号
         */
        int actionOf(int keyCode, KeyGestureGate.Event event);

        /**
         * @param keyCode  键码
         * @param event    触发方式
         * @param actionId 动作号
         * @return 是否写入成功
         */
        boolean setAction(int keyCode, KeyGestureGate.Event event, int actionId);

        /** 是否「单击立即响应」。 */
        boolean immediateSingle();

        /**
         * @param on 目标状态
         * @return 是否写入成功
         */
        boolean setImmediateSingle(boolean on);
    }

    private final View root;
    private final Host host;

    private final Button[] buttons = new Button[3];
    private Button immediate;

    /** 当前正在编辑的键；{@code KeyMapDraft.NO_SELECTION} 表示没选。 */
    private int selectedKey = KeyMapDraft.NO_SELECTION;

    /** 当前选中的触发方式（决定「选动作」是写到哪一档）。 */
    private KeyGestureGate.Event selectedEvent = KeyGestureGate.Event.SINGLE;

    /**
     * @param root 本页根视图（用它 findViewById）；null 表示 JVM 单测（无布局）
     * @param host 触发方式读写口
     */
    KeyMapTriggerSection(View root, Host host) {
        this.root = root;
        this.host = host;
    }

    /** 找控件并接上点击。可在任意时刻调用；重复调用无副作用。 */
    void bind() {
        if (root == null) {
            return;
        }
        buttons[0] = (Button) root.findViewById(R.id.btn_key_map_trigger_single);
        buttons[1] = (Button) root.findViewById(R.id.btn_key_map_trigger_double);
        buttons[2] = (Button) root.findViewById(R.id.btn_key_map_trigger_long);
        immediate = (Button) root.findViewById(R.id.btn_key_map_immediate_single);
        int[] ids = {KeyGestureGate.MODE_SINGLE, KeyGestureGate.MODE_DOUBLE,
                KeyGestureGate.MODE_LONG};
        for (int i = 0; i < buttons.length; i++) {
            final KeyGestureGate.Event event = KeyTriggerSettings.eventOfBit(ids[i]);
            if (buttons[i] != null) {
                buttons[i].setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        selectTrigger(event);
                    }
                });
            }
        }
        if (immediate != null) {
            immediate.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleImmediate();
                }
            });
        }
        render();
    }

    /** 当前选中的触发方式。 */
    KeyGestureGate.Event selectedTrigger() {
        return selectedEvent;
    }

    /** 换编辑焦点：新选中的键保持原来的触发方式，不把用户的档位重置掉。 */
    void setSelectedKey(int keyCode) {
        selectedKey = keyCode;
        render();
    }

    /**
     * 选中某一档触发方式（点击左侧三个按钮之一）。
     *
     * <p>只改「接下来选择动作要写到哪一档」，不动任何映射值——与页面上「选键 → 选动作」
     * 两段式交互一致。
     *
     * @param event 触发方式
     */
    void selectTrigger(KeyGestureGate.Event event) {
        if (event == null || event == KeyGestureGate.Event.NONE) {
            return;
        }
        selectedEvent = event;
        render();
    }

    /** 当前编辑的键在某一档上绑的动作（{@code NO_SELECTION} 时返回 0）。 */
    int actionOf(KeyGestureGate.Event event) {
        if (host == null || selectedKey == KeyMapDraft.NO_SELECTION) {
            return 0;
        }
        return host.actionOf(selectedKey, event);
    }

    /**
     * 把某个动作写到当前选中的这一档。
     *
     * @param actionId 动作号
     * @return 是否写入成功；没选键时返回 false
     */
    boolean applyAction(int actionId) {
        if (host == null || selectedKey == KeyMapDraft.NO_SELECTION) {
            return false;
        }
        boolean written = host.setAction(selectedKey, selectedEvent, actionId);
        if (written) {
            KeyGestureHub.forget(selectedKey);
            render();
        }
        return written;
    }

    /** 翻转「单击立即响应」并落盘。 */
    boolean toggleImmediate() {
        if (host == null) {
            return false;
        }
        boolean target = !host.immediateSingle();
        boolean written = host.setImmediateSingle(target);
        if (written) {
            KeyGestureHub.forgetAll();
            render();
        }
        return written;
    }

    /**
     * 当前这一档的按钮文案（单测直接读它，不依赖桩 View）。
     *
     * @param event 触发方式
     * @return 形如「双击：回主页」或「双击：未设置」
     */
    String buttonLabel(KeyGestureGate.Event event) {
        int actionId = actionOf(event);
        String name = KeyGestureDispatcher.eventName(event);
        Context context = root == null ? null : root.getContext();
        if (context == null) {
            return name + ":" + actionId;
        }
        if (actionId == 0) {
            return context.getString(R.string.key_map_trigger_unset, name);
        }
        return context.getString(R.string.key_map_trigger_bound, name,
                context.getString(KeyActionCatalog.labelResOf(actionId)));
    }

    /** 当前触发方式（无 Context 时给人话名），单测与状态行共用。 */
    String selectedTriggerName() {
        return KeyGestureDispatcher.eventName(selectedEvent);
    }

    // ---------------- 内部 ----------------

    /** 重画三个按钮与「单击立即响应」开关。 */
    void applyStyle(boolean night) {
        render(night);
    }

    private void render() {
        render(PageNightMode.isNight());
    }

    private void render(boolean night) {
        for (int i = 0; i < buttons.length; i++) {
            Button button = buttons[i];
            if (button == null) {
                continue;
            }
            KeyGestureGate.Event event = KeyTriggerSettings.eventOfBit(
                    KeyTriggerSettings.bits()[i]);
            button.setText(buttonLabel(event));
            FrostedPageChrome.styleGlassButton(button, night, event == selectedEvent);
        }
        if (immediate != null) {
            boolean on = host != null && host.immediateSingle();
            immediate.setText(on
                    ? R.string.key_map_immediate_on : R.string.key_map_immediate_off);
            FrostedPageChrome.styleGlassButton(immediate, night, on);
        }
    }

    /**
     * 把 {@code KeyGestureHub.forget} 收在页面侧。
     *
     * <p>这一段只该认识「读写口」，而 hub 是进程级静态状态；直接 import 会让本段
     * 在纯 JVM 单测里也要拖上一份静态状态。此方法已直接调用 {@link KeyGestureHub}——
     * 那个类零 Context、零 Looper 依赖，单测里调一下是安全的空操作。
     */

    /** 供页面在空态时清掉选中键。 */
    void clearSelection() {
        selectedKey = KeyMapDraft.NO_SELECTION;
        render();
    }
}
