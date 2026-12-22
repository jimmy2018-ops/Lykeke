package com.lykeke.launcher.music;

import android.content.Context;
import android.view.LayoutInflater;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.FocusChain;

/**
 *
 * <p><b>补的是什么</b>：工具箱里那块「音乐搜索」磁贴<b>从来没有对应的页面</b>。
 * 早先的实现把输入框 / 来源 / 搜索 / 结果 / 歌词全内联在磁贴里，
 * 于是「点它」这件事在结构上就不可能发生——用户的原话是
 * 「为什么设置页面有个单独的音乐搜索？没有任何关联的页面」。
 *
 * <p><b>本类只做三件事</b>：把 {@code page_music_search} 装起来、接方向键链条、把控件交给宿主。
 * 搜索、来源枚举、结果列表、歌词请求全部仍在 {@code MainActivity} 与其辅助类里，
 * <b>一个控件 id 都没改</b>——迁移前后宿主那套接线逐字复用。
 *
 * <p><b>为什么保留成 View 而不是 Activity</b>：这一页由 {@code ui/PageOverlay} 承载，
 * 与其余三十来页同一套弹层（能力门、右上角返回、置灰说明都不必再写一份）。
 * 再开一个 Activity 会让 BACK 语义分叉。
 */
public class MusicSearchPage extends LinearLayout {

    /**
     *
     * <p>改前这一页**完全没有底**：布局根不写 {@code android:background}，
     * 代码里也不铺——玻璃完全出不来，读作「一页没有底的表单」。
     */
    private com.lykeke.launcher.ui.PageGlassBinder glass;

    /**
     * @param context 宿主上下文
     */
    public MusicSearchPage(Context context) {
        super(context);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.page_music_search, this, true);
        glass = new com.lykeke.launcher.ui.PageGlassBinder(this, R.id.music_search_root)
                .withFrostedGlass()
                .withAfterApply(new Runnable() {
                    @Override
                    public void run() {
                        syncInputChrome();
                    }
                });
        glass.bind();
        linkFocusChain();
    }

    /**
     *
     * <p>不摘的话，{@code ThemeApplier}（进程单例）会一直指向已释放的页面——
     * 用户改一次时段，进程里所有早就关掉的搜索页都被翻一遍配色。
     */
    @Override
    protected void onDetachedFromWindow() {
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

    /**
     * 接方向键链条：输入框 → 来源下拉 → 搜索，链条在页内闭合。
     *
     * <p><b>本页的陷阱形态与别页不同</b>：结果区那个 {@code ScrollView} 里<b>一个可聚焦控件都没有</b>
     * ——结果行是 {@code item_song}（可点、不获焦），歌词是纯文本行。于是从「搜索」按 DOWN 时，
     * 几何焦点搜索第一个命中就是那个 {@code ScrollView}（构造器里 {@code setFocusable(true)}），
     * 它的 {@code onKeyDown} 直接吃掉方向键、内容又滚不动，焦点就停死在那里。
     *
     * <p><b>所以链只串页内三站并首尾封口</b>：输入框 UP 自指，搜索 DOWN 自指，
     * 方向键再也走不到结果区那块空转的滚动容器上。结果行本来不进焦点链，页面重建结果时不必重接。
     */
    private void linkFocusChain() {
        FocusChain.link(this, findViewById(R.id.etKeyword), findViewById(R.id.btnSearch));
    }

    /** 同步搜索输入框与来源下拉框的日夜底/字色，消除日间深底深字。 */
    private void syncInputChrome() {
        boolean night = com.lykeke.launcher.ui.PageNightMode.isNight();
        android.view.View keyword = findViewById(R.id.etKeyword);
        com.lykeke.launcher.ui.InputFillTokens.paintChrome(keyword, night);
        if (keyword instanceof android.widget.EditText) {
            ((android.widget.EditText) keyword).setHintTextColor(getResources().getColor(
                    night ? R.color.muted_fg : R.color.text_muted_light));
        }
        android.view.View source = findViewById(R.id.spSource);
        com.lykeke.launcher.ui.InputFillTokens.paintChrome(source, night);
        if (source instanceof android.widget.Spinner) {
            android.widget.Spinner spinner = (android.widget.Spinner) source;
            if (spinner.getAdapter() instanceof com.lykeke.launcher.ui.ThemedSpinner.Adapter) {
                ((com.lykeke.launcher.ui.ThemedSpinner.Adapter) spinner.getAdapter())
                        .applyMode(night ? 1 : 0);
            }
            com.lykeke.launcher.ui.ToolboxWiring.applySpinnerTextColor(
                    spinner.getSelectedView(), spinner, night ? 1 : 0);
        }
    }
}
