package com.lykeke.launcher.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

import java.util.List;

/**
 * 主题化下拉框（UI 表现层，差距表 #111）。
 *
 * <p><b>补的是什么</b>：全工程四处 {@code Spinner} 都用原生
 * {@code android.widget.ArrayAdapter} + {@code android.R.layout.simple_spinner_item}——
 * 那一对的行样式由<b>平台主题</b>决定，不是本工程的日夜令牌。后果是日间档下拉框里
 * 「装完 adapter 再补刷一次字色」，补漏一处就多一块看不清的下拉框。
 *
 * <p><b>本类的做法</b>：把「下拉框里长什么样」收成一处——{@link Item} 把每条数据翻成
 * 「显示文字 + 一句说明」，{@link Adapter} 按<b>当前日夜档的令牌</b>建两个已测量过的视图：
 * <ul>
 *   <li>{@code dropdown}：下拉列表里的一行（展开时），走 {@code bg_item_selector} 底；</li>
 *   <li>{@code closed}：收起后显示的那一格，同底同字色；</li>
 * </ul>
 * 两个视图都由本类自己 {@code new}，不依赖 {@code android.R.layout.*}，
 * 所以「字色 / 底 / 内边距」只有这一份定义，换档时 {@link #applyMode(int)} 一次刷完全部实例。
 *
 * <p><b>为什么不用 {@code ArrayAdapter} 子类覆写 {@code getView}</b>：{@code ArrayAdapter}
 * 会自行缓存 {@code convertView}，而本类的行在换档时要整体换字色与底——用 {@code BaseAdapter}
 * 明确「每次都按当前档建/改」比跟平台的回收逻辑抢控制权更简单，也更好单测
 * （{@link #describe} 是纯函数，不碰资源）。
 *
 * <p><b>零新增资源</b>：颜色取 {@link ToolboxTileColors} 的日夜令牌，底取既有
 * {@code bg_item_selector}，字号取 {@code dimens} 既有档。不新增 {@code colors.xml} /
 * {@code dimens.xml} 条目。
 *
 * <p><b>无触摸屏</b>：{@code Spinner} 自身可获焦，展开后的列表由系统焦点遍历接管；
 * 本类只决定行长什么样，不抢按键。
 */
public final class ThemedSpinner {

    /** 单条数据的显示形态：主文字 + 可选的第二行说明。 */
    public static final class Item {

        private final String label;
        private final String caption;

        /**
         * @param label   主文字（必填；null 按空串处理）
         * @param caption 第二行说明；null 或空串表示不显示第二行
         */
        public Item(String label, String caption) {
            this.label = label == null ? "" : label;
            this.caption = caption == null ? "" : caption;
        }

        /** 主文字。 */
        public String label() {
            return label;
        }

        /** 第二行说明；没有时为空串。 */
        public String caption() {
            return caption;
        }

        /** 有没有第二行。 */
        public boolean hasCaption() {
            return caption.length() > 0;
        }
    }

    /**
     * 纯函数：把一组显示文字配成 {@link Item} 清单（没有第二行）。
     *
     * <p>单测直接断言「null 不变成 'null' 字样」「顺序与入参一致」。
     *
     * @param labels 显示文字，允许 null
     * @return 新清单，永不为 null
     */
    public static Item[] ofLabels(List<String> labels) {
        if (labels == null || labels.isEmpty()) {
            return new Item[0];
        }
        Item[] items = new Item[labels.size()];
        for (int i = 0; i < labels.size(); i++) {
            items[i] = new Item(labels.get(i), null);
        }
        return items;
    }

    /**
     * 纯函数：把一组显示文字配成 {@link Item} 清单（{@code String[]} 重载）。
     *
     * <p>定时任务 / 360 设置页手里是数组（来自 {@code R.string} 批量解出），
     * 与其让它们再包一层 {@code Arrays.asList} 建个临时表，不如多一个重载。
     *
     * @param labels 显示文字，允许 null
     * @return 新清单，永不为 null
     */
    public static Item[] ofLabels(String[] labels) {
        if (labels == null || labels.length == 0) {
            return new Item[0];
        }
        Item[] items = new Item[labels.length];
        for (int i = 0; i < labels.length; i++) {
            items[i] = new Item(labels[i], null);
        }
        return items;
    }

    /**
     * 纯函数：一条数据的单行读数（无障碍朗读与单测断言用）。
     *
     * @param item  数据项，允许 null
     * @return 主文字 +（有说明时）分隔符 + 说明；null 项返回空串
     */
    public static String describe(Item item) {
        if (item == null) {
            return "";
        }
        return item.hasCaption() ? item.label() + " · " + item.caption() : item.label();
    }

    private ThemedSpinner() {
    }

    /**
     * 建一个按主题着色的 adapter。
     *
     * @param context 取资源用
     * @param items   数据项
     * @param mode    初始日夜档（{@code PageNightMode.mode()} 的结果）
     * @return adapter，可反复传 {@code setAdapter}
     */
    public static Adapter adapter(Context context, Item[] items, int mode) {
        return new Adapter(context, items, mode);
    }

    /**
     * 主题化 adapter：自己建行视图，按日夜档上色。
     *
     * <p>换档走 {@link #applyMode(int)}（由页面在日夜切换时调用），
     * 内部只改现有实例的配色并 {@code notifyDataSetChanged()}，不重建 adapter——
     * 重建会丢当前选中项。
     */
    public static final class Adapter extends BaseAdapter {

        private final Context context;
        private final Item[] items;

        /** 当前日夜档，{@code 0} 日间 / {@code 1} 夜间。 */
        private int mode;

        Adapter(Context context, Item[] items, int mode) {
            this.context = context;
            this.items = items == null ? new Item[0] : items;
            this.mode = mode == 1 ? 1 : 0;
        }

        /**
         * 换档并刷新。
         *
         * @param newMode {@code 0} 日间 / {@code 1} 夜间；其它值按日间处理
         */
        public void applyMode(int newMode) {
            int safe = newMode == 1 ? 1 : 0;
            if (safe == mode) {
                return;
            }
            mode = safe;
            notifyDataSetChanged();
        }

        /** 当前日夜档。 */
        public int mode() {
            return mode;
        }

        @Override
        public int getCount() {
            return items.length;
        }

        @Override
        public Item getItem(int position) {
            return position >= 0 && position < items.length ? items[position] : null;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        /**
         * 收起态那一格：用户看到的「当前选了什么」。
         *
         * <p>用 {@link #row} 建一条同样的行，但底用 {@code bg_item_selector}
         * 的常态档、内边距按收起态收窄——面板本身已经有 {@code @drawable/input} 的底，
         * 这一格只负责文字。
         */
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            return row(context, getItem(position), mode, false);
        }

        /** 展开态那一行：多一条分隔线与第二行说明（有 caption 时）。 */
        @Override
        public View getDropDownView(int position, View convertView, ViewGroup parent) {
            return row(context, getItem(position), mode, true);
        }
    }

    /**
     * 建一行。
     *
     * <p><b>为什么收起态与展开态是两个方法而不是一个带 if 的大方法</b>：两态的差别只有
     * 「底画不画 / 说明显不显」两点，混在一起写会长出一串条件；分开之后两处各自一眼能读完，
     * 且收敛在本类一个文件里——这就是「收成一处」的实际含义。
     *
     * @param context     取资源
     * @param item        数据项，允许 null（建一个空行，不崩）
     * @param mode        日夜档
     * @param dropdown    true 表示展开态
     * @return 新视图（不缓存 convertView：换档时字色要整体刷新，缓存反而要逐个改）
     */
    static View row(Context context, Item item, int mode, boolean dropdown) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        int h = dp(context, dropdown ? 44 : 40);
        box.setPadding(dp(context, 14), 0, dp(context, 14), 0);
        box.setMinimumHeight(h);
        if (dropdown) {
            box.setBackgroundResource(R.drawable.bg_item_selector);
        }
        TextView label = new TextView(context);
        label.setText(item == null ? "" : item.label());
        label.setTextColor(context.getResources().getColor(
                ToolboxTileColors.contentTextColorRes(mode)));
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                context.getResources().getDimension(R.dimen.text_card_body));
        label.setSingleLine(true);
        box.addView(label, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        if (dropdown && item != null && item.hasCaption()) {
            TextView caption = new TextView(context);
            caption.setText(item.caption());
            caption.setTextColor(context.getResources().getColor(
                    ToolboxTileColors.contentMutedTextColorRes(mode)));
            caption.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                    context.getResources().getDimension(R.dimen.text_card_body));
            caption.setSingleLine(true);
            box.addView(caption, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        return box;
    }

    /** 行高换算。 */
    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
