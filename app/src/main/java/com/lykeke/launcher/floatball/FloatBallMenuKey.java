package com.lykeke.launcher.floatball;

import android.content.Context;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import com.lykeke.launcher.keys.CustomKeyManager;
import com.lykeke.launcher.keys.ICustomKeyManager;

/**
 *
 * <p><b>为什么菜单需要它</b>：菜单一旦展开，窗口就摘掉 {@code FLAG_NOT_FOCUSABLE}
 * （{@code FloatBallService#expandMenu} 那一步，为的是让旋钮能走完菜单），
 * 于是<b>按键全部落到这个窗口上，桌面收不到</b>。结果就是：用户用方控把菜单叫出来之后，
 * 再按同一个键收不回去——面板一直挂在屏幕上，只能靠点空白。
 * 本类把「返回键收起」与「本动作映射键收起」接在同一个判断里，让开与关是同一个键。
 *
 * <p><b>为什么要把监听挂到每一个可获焦的子项上，而不是只挂容器</b>：
 * {@code ViewGroup#dispatchKeyEvent} 在「有子视图持有焦点」时<b>直接把事件交给那个子项</b>，
 * 不再回头调容器自己的 {@code OnKeyListener}。菜单展开时焦点被
 * {@code expandMenu()} 放在第一项上，所以挂在容器上的监听<b>一个键都收不到</b>——
 * 本类第一版就是这么写的，模拟器实测「按第二下收不回去、连 BACK 也不行」。
 * 现在沿整棵子树给每个可获焦的视图挂同一份处理，焦点走到哪都收得回。
 *
 * <p><b>为什么只认 ACTION_UP</b>：与菜单项、桌面按键的老口径一致——按下沿不执行，
 * 否则长按会连续开合多次。
 */
final class FloatBallMenuKey {

    /** 收起菜单的出口（生产实现是 {@code FloatBallService#collapseMenu}）。 */
    interface Host {

        /** 收起菜单并还给桌面焦点。 */
        void collapseMenu();

        /** 菜单此刻是否展开（根视图上要先问这一句，否则常驻态的键会被菜单抢走）。 */
        boolean isMenuExpanded();
    }

    private FloatBallMenuKey() {
    }

    /**
     * 给菜单子树挂上按键处理，并让它<b>真的能持有按键焦点</b>。
     *
     * 车机是有触摸屏的，窗口一进触摸模式，{@code android:focusable="true"} 的视图
     * <b>不会被 requestFocus 接手</b>。后果有两层，而且第二层是致命的：
     * <ol>
     *   <li>方向键遍历不到菜单项（实测 {@code uiautomator dump} 九项全是 {@code focused=false}）；</li>
     *   <li>{@code ViewGroup#dispatchKeyEvent} 在「自己没焦点、也没有焦点子项」时<b>直接返回
     *       false</b>，连 {@code super.dispatchKeyEvent} 都不调——也就是容器上的
     *       {@code OnKeyListener} <b>一个按键都收不到</b>。这就是本类第一版
     *       「按第二下收不回去、连 BACK 也不行」的真因，不是监听挂错了地方。</li>
     * </ol>
     * 所以两件事必须一起做：挂监听 + 开 {@code focusableInTouchMode}。
     *
     * @param menu 菜单容器（{@code R.id.float_ball_menu}）；null 时什么都不做
     * @param host 收起出口；null 时什么都不做
     */
    static void bind(View menu, final Host host) {
        if (menu == null || host == null) {
            return;
        }
        attach(menu, handlerOf(host));
    }

    /**
     *
     * <p>触摸模式下 {@code ViewGroup#dispatchKeyEvent} 要求「自己或某个子项持有焦点」，
     * 否则整棵树收不到按键。根视图开了 {@code focusableInTouchMode} 之后，
     * 窗口拿到焦点的那一刻根就持有焦点，按键才会往下走。
     *
     * @param root 窗口根视图；null 时什么都不做
     */
    static void enableKeyFocus(View root) {
        if (root != null) {
            root.setFocusableInTouchMode(true);
        }
    }

    /**
     * 造一个「菜单优先」的按键处理。
     *
     * <p><b>为什么是「菜单优先」而不是「独占」</b>：窗口根视图上只有<b>一个</b>
     * {@code OnKeyListener} 的位置，而它已经被桌宠方向键通路占着
     * （{@code PetWiring.attach}）。{@code getOnKeyListener()} 是 API 33 才有的，
     * 本工程下限 API 19，取不回原监听就不能安全地包一层。所以由 {@code PetWiring}
     * 持一个「抢答器」：菜单展开时先问它，问不到再交给桌宠那条通路。
     *
     * <p><b>菜单没展开时必须一律放行</b>，否则常驻态那个键会被菜单抢走，
     * 桌宠的 MENU 入口（进移动态）就废了。
     *
     * @param host 收起出口与展开事实；null 时返回一个恒放行的处理
     * @return 永不为 null
     */
    static View.OnKeyListener listenerFor(final Host host) {
        final View.OnKeyListener menu = host == null ? null : handlerOf(host);
        return new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                return menu != null && host.isMenuExpanded() && menu.onKey(v, keyCode, event);
            }
        };
    }

    /** 收起判断本体：BACK 或用户配给本动作的键，抬起沿执行。 */
    private static View.OnKeyListener handlerOf(final Host host) {
        return new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (event == null || event.getAction() != KeyEvent.ACTION_UP) {
                    return false;
                }
                if (keyCode == KeyEvent.KEYCODE_BACK || isToggleKey(v.getContext(), keyCode)) {
                    host.collapseMenu();
                    return true;
                }
                return false;
            }
        };
    }

    /** 沿子树逐层挂监听：容器自己也挂一份（焦点还没落到子项时由它接住）。 */
    private static void attach(View view, View.OnKeyListener handler) {
        if (view == null) {
            return;
        }
        if (view.isFocusable()) {
            view.setOnKeyListener(handler);
            // 车机有触摸屏：不开这一位，requestFocus 在触摸模式下不会把焦点交给它
            view.setFocusableInTouchMode(true);
            // 根因在平台的 View.onTouchEvent(ACTION_UP)：
            //     if (isFocusable() && isFocusableInTouchMode() && !isFocused()) {
            //         focusTaken = requestFocus();
            //     }
            //     ...
            //     if (!focusTaken) { performClick(); }
            // 本类为了「旋钮能走完菜单」刚给每一行开了 focusableInTouchMode，
            // 于是点一个**还没获焦**的行时，抬起沿只被用来夺焦点、performClick 被跳过。
            // 实测（API 19 / 1280×768）：点「音乐」第一次 → 只有 item_drawer focused=true，
            // 界面没动；点第二次才真的启动音乐。车主看到的是「菜单点一下没反应，得点两下」。
            // 在按下沿先把焦点拿到手，抬起沿的 focusTaken 就是 false，一次点击即执行。
            view.setOnTouchListener(FOCUS_ON_DOWN);
        }
        if (!(view instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            attach(group.getChildAt(i), handler);
        }
    }

    /**
     * 按下即请求焦点，<b>不消费事件</b>（返回 false 让 {@code View.onTouchEvent} 照常跑）。
     *
     * <p>只做一件事：把焦点提前一步拿到，好让平台的抬起沿判定不再把这次点击吃掉。
     * 消费事件会让按下态、点击、长按三样一起失效，所以这里绝不能返回 true。
     */
    private static final View.OnTouchListener FOCUS_ON_DOWN = new View.OnTouchListener() {
        @Override
        public boolean onTouch(View v, MotionEvent event) {
            if (event != null && event.getActionMasked() == MotionEvent.ACTION_DOWN
                    && v != null && !v.isFocused() && v.isFocusableInTouchMode()) {
                v.requestFocus();
            }
            return false;
        }
    };

    /**
     * 这个键是不是用户配给「开 / 关悬浮球菜单」的那一个。
     *
     * <p>问的是与桌面<b>同一份</b>映射表（{@link CustomKeyManager}），不另存一份副本：
     * 两处各记一份的话，用户改了映射之后这个窗口还会按旧键收起，看起来就是「键失灵」。
     *
     * @param context 菜单所在的 Context
     * @param keyCode 物理键码
     * @return true 表示这个键被配成了本动作
     */
    static boolean isToggleKey(Context context, int keyCode) {
        if (context == null) {
            return false;
        }
        try {
            return CustomKeyManager.getInstance(context).getKeyAction(keyCode)
                    == ICustomKeyManager.ACTION_TOGGLE_FLOATBALL_MENU;
        } catch (RuntimeException e) {
            // 映射表读不出来时只让 BACK 有效：宁可少一条收起路径，也不让按键带崩窗口
            return false;
        }
    }
}
