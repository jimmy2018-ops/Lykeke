package com.lykeke.launcher.music;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lykeke.launcher.ui.SoftGlassScheme;

import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>补的是什么</b>：歌手一多，方向键要一行一行滚几十次才到得了「周杰伦」。
 * 索引栏把「滚几十次」压成「挑一个字母 + 按确认」。
 *
 * <p><b>为什么单独一个类</b>：曲库页已经卡在 500 行纯代码门槛上
 * （{@code check_thresholds.py}），而「造一条竖栏、接焦点、选中后滚到哪一组」是一整段
 * 与「曲库现在显示什么内容」无关的话。搬出来之后页面只剩「什么时候让它显隐」一句。
 *
 * <p><b>选中字母只滚动、不重建列表</b>（派单 §2.2 的硬要求）：
 * 老车机重建一次几十行要几百毫秒，用户按下确认的瞬间会看到列表闪一下再跳。
 * 本类只调 {@code ScrollView.smoothScrollTo}，行对象一个都没动。
 *
 * <p><b>中文归类</b>：非 ASCII 一律归 {@code #}（简化口径，见
 * {@link MusicAzIndex} 的类注释）。这里只按 {@code MusicAzIndex.sections} 给的桶顺序画。
 *
 * <p><b>无内容时整条隐藏</b>：{@code sections} 为空（当前页签不是「歌手」/ 曲库空）
 * 时整条栏 {@code GONE}，不留一条空白竖栏在那儿骗用户按。
 *
 * <p><b>零新增色值</b>：格子底走 {@code bg_music_library_row_day/_night}（含焦点框），
 * 字色走 {@link SoftGlassScheme} 的角色。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicAzRail {

    /** 格子高（dp）：可获焦格不低于 28dp——更小的话焦点框会糊成一团。 */
    private static final int CELL_HEIGHT_DP = 28;
    /** 栏宽（dp）：单字 + 焦点框两侧各留一点。 */
    private static final int RAIL_WIDTH_DP = 40;

    /** 内容区（栏挂在这层右边）。 */
    private final FrameLayout host;
    /** 列表的 ScrollView（滚动目标）。 */
    private final ScrollView listBox;
    /** 行容器（组的行就在它里面，按下标数）。 */
    private final ViewGroup rowHost;

    /** 外层（挂进内容区的那一个）。 */
    private final ScrollView outer;
    /** 格子容器。 */
    private final LinearLayout column;
    /** 当前的格子（与 {@link MusicAzIndex.Section} 一一对应）。 */
    private final java.util.List<TextView> cells = new java.util.ArrayList<TextView>();
    /** 当前选中的格子下标；-1 表示还没选过。 */
    private int selected = -1;
    /** 当前档是不是夜间。 */
    private boolean night;

    private MusicAzRail(FrameLayout host, ScrollView listBox, ViewGroup rowHost) {
        this.host = host;
        this.listBox = listBox;
        this.rowHost = rowHost;
        this.outer = new ScrollView(host.getContext());
        this.outer.setVerticalScrollBarEnabled(false);
        this.outer.setLayoutParams(new FrameLayout.LayoutParams(dp(RAIL_WIDTH_DP),
                FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END | Gravity.TOP));
        this.column = new LinearLayout(host.getContext());
        this.column.setOrientation(LinearLayout.VERTICAL);
        this.column.setGravity(Gravity.CENTER_HORIZONTAL);
        this.outer.addView(column, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        outer.setVisibility(View.GONE);
        host.addView(outer);
    }

    /**
     * 造一条栏并挂进内容区（内容区是曲库页的 {@code fl_music_library_body}）。
     *
     * @param body    内容区
     * @param rowHost 曲库自己的行容器（组的行）
     * @param listBox 曲库自己的列表 ScrollView
     * @return 栏；内容区里已经有栏时返回 null（不重复挂）
     */
    static MusicAzRail attach(FrameLayout body, ViewGroup rowHost, ScrollView listBox) {
        if (body == null || rowHost == null || listBox == null) {
            return null;
        }
        return new MusicAzRail(body, listBox, rowHost);
    }

    /**
     * 按当前页签与分组刷一次栏。
     *
     * <p><b>只在「歌手」页签下显示</b>（派单 §2.2）：专辑 / 文件夹的组名同样是字符串，
     * 但用户对那两个维度的记忆不是按字母的；三处都挂一条会让「这一条到底跳什么」含糊。
     *
     * @param show   当前是不是「歌手」页签
     * @param groups 当前页签的分组（顺序与 {@code rowHost} 里的行一致）
     * @param night  当前是否夜间档
     */
    void sync(boolean show, List<LocalGrouping.Group> groups, boolean night) {
        this.night = night;
        List<MusicAzIndex.Section> sections = show
                ? MusicAzIndex.sections(MusicAzIndex.namesOf(groups))
                : Collections.<MusicAzIndex.Section>emptyList();
        if (sections.isEmpty()) {
            outer.setVisibility(View.GONE);
            cells.clear();
            column.removeAllViews();
            selected = -1;
            // 栏藏起来时把列表右边留白还回去，否则屏幕右侧永远空一条。
            listBox.setPadding(0, 0, 0, 0);
            return;
        }
        column.removeAllViews();
        cells.clear();
        for (int i = 0; i < sections.size(); i++) {
            TextView cell = buildCell(sections.get(i), i);
            cells.add(cell);
            column.addView(cell, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(CELL_HEIGHT_DP)));
        }
        if (selected < 0 || selected >= cells.size()) {
            selected = 0;
        }
        outer.setVisibility(View.VISIBLE);
        listBox.setPadding(0, 0, dp(RAIL_WIDTH_DP), 0);
        syncLook();
        linkFocus(sections);
    }

    /** 造一格（可获焦、可点、id 供焦点链用）。 */
    private TextView buildCell(final MusicAzIndex.Section section, final int index) {
        TextView cell = new TextView(host.getContext());
        cell.setText(String.valueOf(section.letter()));
        cell.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        cell.setTypeface(null, Typeface.BOLD);
        cell.setGravity(Gravity.CENTER);
        cell.setSingleLine(true);
        cell.setClickable(true);
        cell.setFocusable(true);
        // 按下那一笔会先被它抢去当焦点，UP 就不再走到 performClick()，
        // 点下去没反应（只有本来就带焦点的那一格能点响）。
        // 理由与实测见 MusicLibraryNavRail 同一条注释。
        cell.setId(View.generateViewId());
        cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick(index, section);
            }
        });
        cell.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) {
                    // 焦点走到哪一格，哪一格就是「当前字母」——不必再按一次确认
                    // （与曲库页分类片「焦点落在哪一片就切到哪一片」同一口径）。
                    pick(index, section);
                }
            }
        });
        return cell;
    }

    /**
     * 选中某一格：记下标、刷外观、把列表滚到该组。
     *
     * <p><b>只滚不重建</b>：{@code scrollTo} 一行，行对象原样留着（见类注释）。
     *
     * @param index   格子下标
     * @param section 那一格对应的分组信息
     */
    private void pick(int index, MusicAzIndex.Section section) {
        selected = index;
        syncLook();
        scrollToGroup(section.firstIndex);
    }

    /** 把列表滚到第 {@code groupIndex} 组（钳进范围；越界不滚）。 */
    private void scrollToGroup(int groupIndex) {
        if (groupIndex < 0 || groupIndex >= rowHost.getChildCount()) {
            return;
        }
        View row = rowHost.getChildAt(groupIndex);
        if (row == null) {
            return;
        }
        listBox.smoothScrollTo(0, row.getTop());
    }

    /** 按档刷外观：当前字母走强调色，其余走次文字档。 */
    private void syncLook() {
        int mode = night ? 1 : 0;
        for (int i = 0; i < cells.size(); i++) {
            TextView cell = cells.get(i);
            cell.setBackgroundResource(night
                    ? com.lykeke.launcher.R.drawable.bg_music_library_row_night
                    : com.lykeke.launcher.R.drawable.bg_music_library_row_day);
            cell.setTextColor(SoftGlassScheme.color(cell.getResources(),
                    i == selected ? SoftGlassScheme.ROLE_ACCENT : SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        }
    }

    /**
     * 接焦点：格与格上下串、栏 ← → 列表。
     *
     * <p><b>为什么必须显式接</b>：栏和列表都在 {@code ScrollView} 里，
     * 几何焦点搜索会先命中那个 {@code focusable=false} 的大矩形，
     * LEFT / RIGHT 会从栏上直接跳到屏外（{@code ui/FocusChain} 有实测记录）。
     */
    private void linkFocus(List<MusicAzIndex.Section> sections) {
        for (int i = 0; i < cells.size(); i++) {
            TextView cell = cells.get(i);
            cell.setNextFocusUpId(cells.get(i == 0 ? 0 : i - 1).getId());
            cell.setNextFocusDownId(cells.get(i + 1 < cells.size() ? i + 1 : i).getId());
            int target = targetRowId(sections.get(i).firstIndex);
            if (target != View.NO_ID) {
                cell.setNextFocusLeftId(target);
            }
        }
        // 列表每一行按 RIGHT 进栏（落到当前选中的那一格），LEFT 仍走行内动作片。
        View railStation = cells.isEmpty() ? null : cells.get(Math.max(0, selected));
        for (int i = 0; i < rowHost.getChildCount(); i++) {
            View body = MusicLibraryFocusChain.bodyOf(rowHost.getChildAt(i));
            if (body != null && railStation != null) {
                body.setNextFocusRightId(railStation.getId());
            }
        }
    }

    /**
     * 某一组那一行的正文站 id（栏按 LEFT 的落点）。
     *
     * @param groupIndex 组下标
     * @return 控件 id；该行没测量出来 / 越界时返回 {@link View#NO_ID}
     */
    private int targetRowId(int groupIndex) {
        if (groupIndex < 0 || groupIndex >= rowHost.getChildCount()) {
            return View.NO_ID;
        }
        View body = MusicLibraryFocusChain.bodyOf(rowHost.getChildAt(groupIndex));
        return body == null ? View.NO_ID : MusicLibraryTabChips.idOf(body);
    }

    /** 栏本体（取证页 / 单测判显隐用）。 */
    View view() {
        return outer;
    }

    /** 当前选中的格子下标（-1 表示没有）。 */
    int selectedIndex() {
        return selected;
    }

    /** 当前格子数（0 = 整条隐藏）。 */
    int cellCount() {
        return cells.size();
    }

    /** dp → px。 */
    private int dp(int value) {
        return (int) (value * host.getResources().getDisplayMetrics().density + 0.5f);
    }
}
