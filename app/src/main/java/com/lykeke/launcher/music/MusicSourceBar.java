package com.lykeke.launcher.music;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cloud.CloudEntry;
import com.lykeke.launcher.cloud.CloudListView;
import com.lykeke.launcher.cloud.CloudPlaySource;

/**
 * 来源 chip 与云盘列表的装配（UI 表现层，{@link MusicPageView} 的布局副手）。
 *
 * <p><b>为什么从页面里搬出来</b>：这两块都是"按当前来源决定摆什么/显什么"，
 * 与封面色带、歌词擦除那些渲染逻辑没有交集。页面本体（618 行）撞
 * {@code 项目约定.md} §2 的 500 行门槛，被搬出来的正是这段装配代码。
 *
 * <p><b>只管摆，不管动作</b>：点击之后该调控制器哪一句，仍然由 {@link MusicPageView}
 * 通过 {@link Actions} 决定——本类不 import 控制器，避免 UI 层与业务层互相缠住。
 */
final class MusicSourceBar {

    /** 两个来源片的动作出口。 */
    interface Actions {
        /** 切到本机文件。 */
        void useLocal();

        /** 切到云盘。 */
        void useCloud();

        void useBluetooth();

        /**
         *
         * <p>返回结果码而不是 void：这一档可能整条不可用（本机没有收音机服务），
         * 宿主据此弹一句人话。与另外两片的差别只在这一点上。
         */
        int useRadio();
    }

    /** 云盘列表的动作出口。 */
    interface CloudActions {
        /** 点了一个条目：目录就进，音频就播。 */
        void onEntryPicked(CloudEntry entry);

        /** 点了「上一级」。 */
        void onUp();
    }

    private final Context context;
    private final LinearLayout bar;
    private final LinearLayout contentRoot;
    private final CloudListView list;
    private View.OnLayoutChangeListener layoutWatch;

    /**
     * @param context 上下文
     * @param bar     来源横排容器（{@code ll_music_page_sources}）
     * @param page    音乐页根视图（找竖直内容栈的边界）
     * @param before  插在它之前；为 null 时追加到末尾
     */
    MusicSourceBar(Context context, LinearLayout bar, LinearLayout page, View before) {
        this.context = context;
        this.bar = bar;
        this.contentRoot = page;
        this.list = new CloudListView(context);
        this.list.setVisibility(View.GONE);
        LinearLayout stack = stackOf(page, before);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        int insertAt = before == null ? -1 : indexOf(stack, before);
        stack.addView(list, insertAt >= 0 ? insertAt : stack.getChildCount(), lp);
    }

    /** 云盘列表（页面在源切换时显隐它）。 */
    CloudListView list() {
        return list;
    }

    /**
     *
     * <p>为什么由本类转发而不是页面自己遍历：来源横排的容器是私有的
     * （{@code ll_music_page_sources}），而「未选中片按实测面亮度挑墨色」
     * 这套口径只在 {@link SourceChip} 一处。页面只知道「什么时候该补刷」，
     * 不知道「怎么挑」。
     */
    void refreshChipInk() {
        SourceChip.refreshInk(bar);
    }

    /** 挂上云盘列表的点击回调。 */
    void setCloudActions(final CloudActions actions) {
        list.setListener(new CloudListView.Listener() {
            @Override
            public void onEntryPicked(CloudEntry entry) {
                if (entry != null) {
                    actions.onEntryPicked(entry);
                }
            }

            @Override
            public void onUp() {
                actions.onUp();
            }
        });
    }

    /**
     * 重铺三片来源 chip。
     *
     * <p>顺序是「本地 → 云盘 → 收音机」：最常听的先在左边（方向键少按几下）。
     * 与删掉的那一档不同，收音机由本工程发 Binder 指令控制（见
     * {@link MusicSourceOption} 类注释）。
     *
     * @param current 当前来源
     * @param actions 动作出口
     */
    void rebuild(CloudPlaySource current, final Actions actions) {
        int focusedIndex = focusedChipIndex();
        bar.removeAllViews();
        addChip(R.string.music_source_local, current == CloudPlaySource.LOCAL,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        actions.useLocal();
                    }
                });
        addChip(R.string.music_source_cloud, current == CloudPlaySource.CLOUD,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        actions.useCloud();
                    }
                });
        addChip(R.string.music_source_bluetooth, false,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        actions.useBluetooth();
                    }
                });
        addChip(R.string.music_source_radio, current == CloudPlaySource.RADIO,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        actions.useRadio();
                    }
                });
        linkChipFocus();
        if (focusedIndex >= 0 && focusedIndex < bar.getChildCount()) {
            bar.getChildAt(focusedIndex).requestFocus();
        }
        watchChipsAfterLayout();
    }

    private int focusedChipIndex() {
        for (int i = 0; i < bar.getChildCount(); i++) {
            if (bar.getChildAt(i).isFocused()) {
                return i;
            }
        }
        return -1;
    }

    /** 显式串接来源片的左右方向键，封住下沿不透到桌面 Dock，并接上上方控制区的 DOWN 入口。 */
    private void linkChipFocus() {
        int count = bar.getChildCount();
        for (int i = 0; i < count; i++) {
            View chip = bar.getChildAt(i);
            int id = MusicLibraryTabChips.idOf(chip);
            chip.setNextFocusDownId(id);
            if (i > 0) {
                chip.setNextFocusLeftId(MusicLibraryTabChips.idOf(bar.getChildAt(i - 1)));
            }
            if (i + 1 < count) {
                chip.setNextFocusRightId(MusicLibraryTabChips.idOf(bar.getChildAt(i + 1)));
            } else {
                chip.setNextFocusRightId(id);
            }
        }
        linkDownIntoChips(count);
    }

    /** 把页面上方控制键 / 空态按钮的 DOWN 直接接到来源片，防止焦点穿过页面掉进底部 Dock。 */
    private void linkDownIntoChips(int count) {
        if (contentRoot == null || count <= 0) {
            return;
        }
        int firstId = MusicLibraryTabChips.idOf(bar.getChildAt(0));
        int secondId = count > 1 ? MusicLibraryTabChips.idOf(bar.getChildAt(1)) : firstId;
        int thirdId = count > 2 ? MusicLibraryTabChips.idOf(bar.getChildAt(2)) : firstId;
        setDownTarget(R.id.btn_music_page_prev, firstId);
        setDownTarget(R.id.btn_music_page_play, secondId);
        setDownTarget(R.id.btn_music_page_next, thirdId);
        setDownTarget(R.id.btn_music_page_rescan, firstId);
        setDownTarget(R.id.btn_music_page_cloud_setup, secondId);
    }

    private void setDownTarget(int viewId, int targetId) {
        View v = contentRoot.findViewById(viewId);
        if (v != null && targetId != View.NO_ID) {
            v.setNextFocusDownId(targetId);
        }
    }

    /**
     *
     * <p><b>为什么必须等布局</b>：造片那一刻视图还没有宽高、也不在窗口上，
     * 而「未选中片按实测面亮度挑纯黑 / 纯白」要采样「这几个字压着什么」——
     * 采不到就退回按档兜底（日档黑 / 夜档白），在夜景壁纸上是黑字压深底。
     *
     * <p><b>为什么每次重铺都重新挂</b>：重铺会 {@code removeAllViews()}，
     * 旧片连同它们的尺寸一起没了；新片要重新量一次才有矩形可采。
     * 监听器只用一次就自己摘掉，不攒监听。
     */
    private void watchChipsAfterLayout() {
        if (bar == null || layoutWatch != null) {
            return;
        }
        layoutWatch = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (right - left <= 0 || bottom - top <= 0) {
                    return;                     // 还没真量出来，等下一次布局
                }
                bar.removeOnLayoutChangeListener(this);
                layoutWatch = null;
                refreshChipInk();
            }
        };
        bar.addOnLayoutChangeListener(layoutWatch);
    }

    /**
     * 云盘列表是否该显示。
     *
     * <p>只有云盘态显示；其余态 {@code GONE}——非云盘用户一分钱布局开销都不付。
     *
     * @param source 当前来源
     */
    void syncListVisibility(CloudPlaySource source) {
        boolean cloud = source == CloudPlaySource.CLOUD;
        list.setVisibility(cloud ? View.VISIBLE : View.GONE);
        if (cloud) {
            list.focusFirstRow();
        }
    }

    /** 把目录结果刷进列表。 */
    void renderCloud(String dir, java.util.List<CloudEntry> entries, boolean loading,
                     String message) {
        list.render(dir, entries, loading, message == null ? "" : message);
    }

    /**
     * 找到「竖直内容栈」：把 {@code page} 往 root 方向的竖直 LinearLayout 链走到底。
     *
     * <p>云盘列表必须挂在一个<b>竖直</b>容器里才排得开：来源横排自己所在的
     * {@code HorizontalScrollView} 是横的，而 {@code page_music_full.xml} 根布局是竖直的，
     * 但根布局的子视图里 {@code ll_music_page_sources} 隔着一层 ScrollView。
     * 从根往下找第一个包含 {@code before} 的竖直 LinearLayout，就是该插的位置。
     *
     * @param page   音乐页根视图
     * @param before 参照视图
     * @return 目标竖直容器；找不到返回 {@code page} 本身
     */
    private static LinearLayout stackOf(LinearLayout page, View before) {
        LinearLayout current = page;
        while (true) {
            LinearLayout next = childStackContaining(current, before);
            if (next == null || next == current) {
                return current;
            }
            current = next;
        }
    }

    /** 在 {@code parent} 的直接子视图里找第一个「竖直 LinearLayout 且包含 before」。 */
    private static LinearLayout childStackContaining(LinearLayout parent, View before) {
        if (before == null) {
            return null;
        }
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child instanceof LinearLayout
                    && ((LinearLayout) child).getOrientation() == LinearLayout.VERTICAL
                    && containsView(child, before)) {
                return (LinearLayout) child;
            }
        }
        return null;
    }

    /** {@code root} 是不是 {@code target} 自己或它的祖先。 */
    private static boolean containsView(View root, View target) {
        View current = target;
        while (current != null) {
            if (current == root) {
                return true;
            }
            android.view.ViewParent owner = current.getParent();
            current = owner instanceof View ? (View) owner : null;
        }
        return false;
    }

    private void addChip(int labelRes, boolean selected, View.OnClickListener action) {
        bar.addView(SourceChip.create(bar, context.getString(labelRes), selected,
                bar.getChildCount() == 0, action));
    }

    /**
     * 在 {@code parent} 的直接子视图里找到 {@code target} 所在的<b>那一支</b>。
     *
     * <p>{@code target} 允许是更深层的视图：调用方给的是「来源横排」这个 LinearLayout，
     * 而它是 {@code HorizontalScrollView} 里的孩子——不是根布局的直接子视图。
     * 直接拿它比 {@code getChildAt(i)} 会一路比不中、返回 -1，列表于是被追加到末尾
     * （来源片之后），高度又被 weight 压到 0，云盘态看起来<b>整块列表消失</b>。
     * 这里沿父链往上找，直到某一级的父容器就是 {@code parent}，返回那一级。
     *
     * @param parent 目标父容器
     * @param target 任意层级的后代视图
     * @return 直接子视图的下标；{@code target} 不在 {@code parent} 里返回 -1
     */
    private static int indexOf(LinearLayout parent, View target) {
        View current = target;
        while (current != null) {
            android.view.ViewParent owner = current.getParent();
            if (owner == parent) {
                return parent.indexOfChild(current);
            }
            if (!(owner instanceof View)) {
                return -1;
            }
            current = (View) owner;
        }
        return -1;
    }
}
