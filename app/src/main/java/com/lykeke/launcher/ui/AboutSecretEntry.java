package com.lykeke.launcher.ui;

import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么单独成类</b>：{@code AboutPage} 加完这段后越过了 500 行门槛。接线与焦点缝补是
 * 一块独立的事（「把一个已有 View 变成后门入口」），与页面渲染、许可证全文无关，整块搬出来
 * 本类自洽，页面侧只剩一行 {@code AboutSecretEntry.attach(...)}。
 *
 * <p><b>分层</b>：本类只认 {@link Runnable}——不认识 {@code ProbePage}、不认识
 * {@code GetpropSource}，也不知道被打开的是什么页。装配细节留在组合根
 * {@code VendorProbeEntry}，所以「ui 不认识 probe」这条红线照旧成立。
 *
 * <p><b>刻意什么都不做</b>：不到 5 次不改状态行、不弹提示、不写日志。后门被发现就等于失效，
 * 所以「还差几次」这种反馈一条都没有；计数也不落盘，页面每次重建都从 0 开始。
 *
 * <p><b>焦点缝补是本类的一半职责</b>：版本行原本不可聚焦，光把它设成可聚焦还不够——
 * {@link FocusChain#link} 只把「返回」的 DOWN 接到许可清单的<b>链头</b>，版本行不在那条链里，
 * 从返回按钮按 DOWN 会<b>跳过</b>它。方向键走不到后门，后门就只有触摸能用，
 * 与「旋钮 / 方向键要走完所有功能」的红线冲突，所以这里把三条边补上。
 */
final class AboutSecretEntry {

    /** 连击几次触发：与 Android 原生「开发者选项」同一手势。 */
    static final int TAPS_REQUIRED = 5;

    private AboutSecretEntry() {
    }

    /**
     * 把一个已经有内容的视图装成连击门。
     *
     * @param version 版本行；为 null 或本机没注入动作时整段是空操作
     * @param unlock  够数后执行的动作；null 表示宿主没注入，本行保持原样（不可聚焦、无监听）
     * @return 装好的计数门；没装时返回一个未武装的门（{@link SecretTapGate#isArmed()} 为 false）
     */
    static SecretTapGate attach(View version, final Runnable unlock) {
        final SecretTapGate gate = new SecretTapGate(TAPS_REQUIRED, unlock);
        if (version == null || !gate.isArmed()) {
            return gate;
        }
        version.setBackgroundResource(R.drawable.bg_item_selector);
        version.setFocusable(true);
        // （下面挂了 setOnClickListener，View 内部会自行置 clickable）。
        // 设了 touchFocus 之后手指第一下只抢焦点、performClick 被跳过
        // （framework：View.onTouchEvent 的 focusTaken 分支），连点 5 下解不开暗门。
        version.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                gate.tap();
            }
        });
        version.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                return gate.onKey(keyCode, event);
            }
        });
        return gate;
    }

    /**
     * 把版本行缝进焦点链：上一站（联系与赞赏末卡或返回按钮） ↓ 版本 ↓ 第一条许可。
     *
     * DOWN 接许可链头、链头的 UP 接回版本行。其余各边仍由 {@link FocusChain#link} 统一给，
     * 本方法不重排、不增删任何一站。
     *
     * @param page     页面根（用来查版本行与联系与赞赏卡）
     * @param close    顶部返回按钮；可为 null
     * @param licenses 许可清单容器；其子视图即链上各站，可为 null
     * @param gate     {@link #attach} 返回的门；未武装时整段是空操作
     */
    static void linkIntoFocusChain(View page, View close, ViewGroup licenses, SecretTapGate gate) {
        if (page == null || gate == null || !gate.isArmed()) {
            return;
        }
        View version = page.findViewById(R.id.tv_about_version);
        if (version == null) {
            return;
        }
        View prev = findPrevBeforeVersion(page, close);
        if (prev != null) {
            prev.setNextFocusDownId(version.getId());
            version.setNextFocusUpId(prev.getId());
        } else {
            version.setNextFocusUpId(version.getId());   // 没有上游站时顶部封口
        }
        if (licenses == null || licenses.getChildCount() == 0) {
            version.setNextFocusDownId(version.getId());   // 空清单：版本行就是最后一站
            return;
        }
        View first = licenses.getChildAt(0);
        version.setNextFocusDownId(first.getId());
        first.setNextFocusUpId(version.getId());
    }

    private static View findPrevBeforeVersion(View page, View close) {
        int[] candidates = {
                R.id.btn_about_donate_qq,
                R.id.btn_about_donate_alipay,
                R.id.btn_about_donate_wechat,
        };
        for (int id : candidates) {
            View v = page.findViewById(id);
            if (v != null && v.getVisibility() == View.VISIBLE && v.isFocusable()) {
                return v;
            }
        }
        return close;
    }
}
