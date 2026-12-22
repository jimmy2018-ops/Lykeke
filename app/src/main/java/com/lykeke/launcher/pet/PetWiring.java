package com.lykeke.launcher.pet;

import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>它把什么收在一处</b>：气泡换皮（{@link PetBubble}）、外观切换
 * （{@link PetAppearanceSwitcher}）、移动态窗口标志位（{@link PetMovingMode}）、
 * 方向键通路（{@link PetKeyboard}）——这四件是同一件事的四个面：「让球长成宠物，
 * 并且用方向键能操作它」。{@code floatball/FloatBallService} 因此只剩
 * 「建一次、把按键转给它」两句话。
 *
 * <p><b>为什么要拆</b>：服务已经背着窗口生命周期、菜单交互、无障碍导航、智能显隐
 * 四件事，代码行数贴着单文件红线。桌宠这半边是第五件，必须自己成块。
 *
 * <p><b>不另起 Service</b>：工具球与宠物共用同一个窗口、同一套拖拽、同一套吸附与边界夹取、
 * 同一个 6 项菜单。本类只换气泡那颗子视图的皮，别的什么都不碰。
 *
 * <p><b>关掉就什么都不建</b>：{@link PetAppearance#shouldShowPet} 为假时
 * {@link PetBubble} 连 {@code PetView} 实例都不创建，也不注册播放回调——
 * 「关掉后不占内存、不跑动画」靠这条分支兑现，不是靠把视图设成 {@code GONE}。
 */
public final class PetWiring {

    /** 服务要提供的东西：全部是窗口与菜单的既有事实，本类不自造。 */
    public interface Host {

        /** 窗口根视图（按键挂在这一层，气泡上不再多挂一份）。 */
        View windowRoot();

        /** 气泡子视图；不是 {@link FrameLayout} 时宠物不可用（安静降级成工具球）。 */
        View bubble();

        /** 菜单是否展开（展开时按键全归菜单）。 */
        boolean isMenuExpanded();

        /** 展开原有 6 项菜单。 */
        void expandMenu();

        /** 位置出口：与手指拖动同一条（夹边界 + 落盘）。 */
        void moveBy(int dx, int dy);

        /** 屏幕密度，用于把 dp 步长换成像素。 */
        float density();

        /** 气泡尺寸变化后重建可落点区间（宠物比工具球大 1.7 倍，不重建会露出屏幕）。 */
        void settlePosition();

        /** 让窗口短暂可获焦（进入移动态后请求焦点）。 */
        void requestFocus();

        /** 把窗口参数重新应用到屏幕（移动态翻转标志位后必须重挂一次才生效）。 */
        void reapplyWindow();
    }

    private final Context context;
    private final WindowManager.LayoutParams params;
    private final Host host;

    private final PetBubble bubble;
    private final PetAppearanceSwitcher switcher;
    private final PetMovingMode moving;
    private final PetKeyboard keyboard;

    /**
     * @param context 服务 Context；null 时所有动作静默
     * @param params  窗口参数（本类只改 {@code FLAG_NOT_FOCUSABLE} 一位）；可为 null
     * @param host    宿主；null 时构造出来的对象所有方法都是空操作
     */
    public PetWiring(Context context, WindowManager.LayoutParams params, Host host) {
        this.context = context;
        this.params = params;
        this.host = host;
        this.bubble = new PetBubble(bubbleOf(host));
        this.switcher = new PetAppearanceSwitcher(context, switcherHost());
        this.moving = new PetMovingMode(params, movingHost());
        this.keyboard = new PetKeyboard(host == null ? null : keyboardHost());
    }

    /**
     * 初始装配：把落盘档位落到气泡上，并挂上按键监听。
     *
     * @return true 表示当前是宠物态
     */
    public boolean attach() {
        bubble.apply(context);
        applyFocusFlag();
        View root = host == null ? null : host.windowRoot();
        if (root != null) {
            root.setOnKeyListener(new View.OnKeyListener() {
                @Override
                public boolean onKey(View v, int keyCode, KeyEvent event) {
                    // 取不回原值就不能包一层）。所以菜单收起这件事以「抢答器」的形式排在前面：
                    // 菜单展开时先让它判，判不下再落到桌宠那条通路。菜单没展开时它恒放行。
                    if (menuGate != null && menuGate.onKey(v, keyCode, event)) {
                        return true;
                    }
                    return keyboard != null && keyboard.handle(keyCode, event.getAction());
                }
            });
        }
        return bubble.showing();
    }

    /**
     *
     * @param gate 抢答器；null 表示没有（根视图按键全归桌宠）
     */
    public void bindMenuGate(View.OnKeyListener gate) {
        this.menuGate = gate;
    }

    /** 菜单按键抢答器：只在菜单展开时消费按键，其余一律放行。 */
    private View.OnKeyListener menuGate;

    /** 切换外观（长按 / 菜单项共用）；切完把窗口与位置一起刷。 */
    public void toggleAppearance() {
        switcher.toggle();
    }

    /** 刷新菜单里那行「切换外观」的文案。 */
    public void refreshMenuLabel() {
        switcher.refreshLabel();
    }

    /** 用户碰了一下球：唤醒桌宠并重置空闲计时。 */
    public void onUserTouched() {
        bubble.onUserTouched();
    }

    /** 当前是不是宠物态。 */
    public boolean showing() {
        return bubble.showing();
    }

    /** 拆干净（服务 {@code onDestroy} 调）：停播回调、摘视图。 */
    public void detach() {
        bubble.detach();
    }

    // ---------------- 内部 ----------------

    /** 宿主气泡若不是 {@link FrameLayout} 就是「本宿主不支持宠物」，返回 null 让上层静默。 */
    private static FrameLayout bubbleOf(Host host) {
        if (host == null) {
            return null;
        }
        View view = host.bubble();
        return view instanceof FrameLayout ? (FrameLayout) view : null;
    }

    /** 外观切换的宿主：换完皮要刷窗口与位置。 */
    private PetAppearanceSwitcher.Host switcherHost() {
        return new PetAppearanceSwitcher.Host() {
            @Override
            public void applyAppearance() {
                PetWiring.this.applyAppearance();
            }

            @Override
            public View windowRoot() {
                return PetWiring.this.host == null ? null : PetWiring.this.host.windowRoot();
            }
        };
    }

    /** 移动态的窗口出口：重挂一次窗口 + 请求焦点。 */
    private PetMovingMode.WindowHost movingHost() {
        return host == null ? null : new PetMovingMode.WindowHost() {
            @Override
            public void reapply() {
                host.reapplyWindow();
            }

            @Override
            public void requestFocus() {
                host.requestFocus();
            }
        };
    }

    /** 按落盘档位刷气泡，并把「常驻态不吃方向键」这条不变量重新钉住。 */
    private void applyAppearance() {
        bubble.apply(context);
        applyFocusFlag();
        if (host != null) {
            host.settlePosition();
        }
    }

    /** 常驻态恒带 {@code FLAG_NOT_FOCUSABLE}：一换外观就回到这个态。 */
    private void applyFocusFlag() {
        if (params != null) {
            params.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        }
        if (moving != null) {
            moving.forceExit();
        }
    }

    /** 按键宿主的实现：七件事全部转发给服务。 */
    private PetKeyboard.Host keyboardHost() {
        return new PetKeyboardBridge(new PetKeyboardBridge.Actions() {
            @Override
            public boolean isMenuExpanded() {
                return host.isMenuExpanded();
            }

            @Override
            public boolean isMovingMode() {
                return moving.isMoving();
            }

            @Override
            public void enterMovingMode() {
                if (moving.enter() && context != null) {
                    Toast.makeText(context, R.string.pet_move_hint, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void exitMovingMode() {
                moving.exit();
            }

            @Override
            public void expandMenu() {
                host.expandMenu();
            }

            @Override
            public void moveBy(int dx, int dy) {
                host.moveBy(dx, dy);
                bubble.onUserTouched();      // 任何一次按键都算「用户还在」：休眠态立刻醒
            }

            @Override
            public float density() {
                return host.density();
            }
        });
    }
}
