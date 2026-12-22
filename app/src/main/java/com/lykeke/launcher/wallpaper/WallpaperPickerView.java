package com.lykeke.launcher.wallpaper;

import android.content.Context;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PagePanelStyle;

import java.util.ArrayList;
import java.util.List;

/**
 * 壁纸选择页（对应交付物 5：3 列缩略网格 + 底部「选择本地图片 / 选择本地视频」+ 当前选中高亮描边）。
 *
 * <p>UI 表现层：只负责网格渲染、点击分发与高亮态维护，
 * 通过 {@link OnWallpaperPickListener} 把用户意图交给宿主（由宿主调 domain 层控制器），
 * 自己不碰 SharedPreferences、不碰文件。
 */
public class WallpaperPickerView extends LinearLayout {

    /** 3 列网格，格数跟 {@link IWallpaperController#STATIC_COUNT} 走（当前 12 张 = 4 行）。 */
    private static final int THUMB_COUNT = IWallpaperController.STATIC_COUNT;

    public interface OnWallpaperPickListener {
        /** 选中静态壁纸（index 0 ~ {@link IWallpaperController#STATIC_MAX_INDEX}）。 */
        void onStaticPicked(int index);

        /** 选中动态壁纸（index 0 ~ {@link IWallpaperController#STATIC_MAX_INDEX}）。 */
        void onLivePicked(int index);

        /** 点击「选择本地图片」。 */
        void onPickImageRequested();

        /** 点击「换回内置壁纸」（只在当前是自选图时可见）。 */
        void onClearCustomRequested();

        /** 点击「选择本地视频」。 */
        void onPickVideoRequested();

        void onVideoPicked(String path);
    }

    private GridView gridThumbs;
    private View liveEntry;
    private View imagePick;
    private View imageClear;
    private View videoPick;
    private WallpaperPreview preview;

    private View videoSection;
    private ListView videoList;
    private View videoCancel;

    private ThumbAdapter adapter;
    private VideoAdapter videoAdapter;
    private OnWallpaperPickListener pickListener;

    private int selectedIndex;
    private boolean videoSelected;
    private boolean customSelected;
    /** 当前清单（空表表示清单段收起）。 */
    private final List<String> videos = new ArrayList<String>();
    /** 正在生效的那条视频的绝对路径；与清单里某条相同就在行首标「当前」。 */
    private String currentVideoPath;
    /**
     *
     * <p>原来布局根写死 {@code @color/bg_night}（100% 不透明），玻璃出不来——
     * 并且跟着日夜档重铺（用户切时段时这一页还开着）。
     */
    private com.lykeke.launcher.ui.PageGlassBinder glass;

    public WallpaperPickerView(Context context) {
        super(context);
        init(context);
    }

    public WallpaperPickerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        LayoutInflater.from(context).inflate(R.layout.view_wallpaper_picker, this, true);
        gridThumbs = (GridView) findViewById(R.id.wallpaper_grid);
        liveEntry = findViewById(R.id.wallpaper_live_entry);
        imagePick = findViewById(R.id.wallpaper_image_pick);
        imageClear = findViewById(R.id.wallpaper_image_clear);
        videoPick = findViewById(R.id.wallpaper_video_pick);
        preview = (WallpaperPreview) findViewById(R.id.wallpaper_preview);
        videoSection = findViewById(R.id.wallpaper_video_section);
        videoList = (ListView) findViewById(R.id.lv_wallpaper_video);
        videoCancel = findViewById(R.id.btn_wallpaper_video_cancel);
        adapter = new ThumbAdapter(context);
        gridThumbs.setAdapter(adapter);
        // 点击挂在 item 视图自身（与 TaskEditorView 同一套路）：item 根带 focusable="true"
        // 供无屏车机 DPAD 走焦点，GridView 的 OnItemClickListener 在 AbsListView.onTouchUp 里
        // 会被 hasFocusable() 检查整块跳过，老系统（含 API 19）上永远收不到回调。
        // GridView 自身必须不可获焦（XML 声明无效：AbsListView 构造器里的
        // setFocusableInTouchMode(true) 会覆盖它，所以只能在代码里、且在 setAdapter 之后设置），
        // 否则它会抢走焦点并吞掉 DPAD 导航，焦点框和 CENTER 选中都落不到 item 上。
        gridThumbs.setFocusable(false);
        videoAdapter = new VideoAdapter();
        videoList.setAdapter(videoAdapter);
        // 与 GridView 同一条教训：ListView 自己抢焦点会吞掉 DPAD，焦点框要落在行上
        videoList.setFocusable(false);
        wireBottomEntries();
        wireVideoSection();
        glass = new com.lykeke.launcher.ui.PageGlassBinder(this, R.id.wallpaper_picker_root)
                .withFrostedGlass(false)
                .withAfterApply(new Runnable() {
                    @Override
                    public void run() {
                        syncThumbLabelsInk();
                    }
                });
        glass.bind();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

    /** 缩略图编号直接压在壁纸缩略图上，固定使用高对比白字（配合布局深影），不随玻璃背景翻黑。 */
    private void syncThumbLabelsInk() {
        if (gridThumbs == null || getResources() == null) {
            return;
        }
        int ink = getResources().getColor(R.color.sg_text_primary_night);
        for (int i = 0; i < gridThumbs.getChildCount(); i++) {
            View child = gridThumbs.getChildAt(i);
            View label = child == null ? null : child.findViewById(R.id.wallpaper_thumb_label);
            if (label instanceof TextView) {
                ((TextView) label).setTextColor(ink);
            }
        }
    }

    /** 底部四个入口：每个都只把意图转给宿主，不自己改状态。 */
    private void wireBottomEntries() {
        liveEntry.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pickListener != null) {
                    pickListener.onLivePicked(selectedIndex);
                }
            }
        });

        imagePick.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pickListener != null) {
                    pickListener.onPickImageRequested();
                }
            }
        });

        imageClear.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pickListener != null) {
                    pickListener.onClearCustomRequested();
                }
            }
        });

        videoPick.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pickListener != null) {
                    pickListener.onPickVideoRequested();
                }
            }
        });
    }

    private void onThumbClicked(int position) {
        int index = WallpaperController.clamp(position);
        selectedIndex = index;
        videoSelected = false;
        customSelected = false;
        adapter.notifyDataSetChanged();
        if (pickListener != null) {
            pickListener.onStaticPicked(index);
        }
    }


    /**
     * 灌入清单并展开本段；空表或 {@code null} 时收起本段。
     *
     * <p>收起的语义是「这一页里没有清单可看」——空表那条路由调用方走既有的空态提示，
     * 本类不替它决定说什么。
     *
     * @param paths 视频绝对路径清单；null 与空表都收起
     */
    public void showVideoSection(List<String> paths) {
        videos.clear();
        if (paths != null) {
            videos.addAll(paths);
        }
        videoAdapter.notifyDataSetChanged();
        if (videoSection == null) {
            return;
        }
        boolean open = !videos.isEmpty();
        setThumbGridVisible(!open);
        videoSection.setVisibility(open ? View.VISIBLE : View.GONE);
        if (!open) {
            return;
        }
        styleVideoSection();
        focusFirstVideo();
    }

    /** 收起本段（用户按取消 / 选完一条之后调），并把上面的预览与网格放回来。 */
    public void hideVideoSection() {
        if (videoSection != null) {
            videoSection.setVisibility(View.GONE);
        }
        setThumbGridVisible(true);
    }

    /**
     * 展开清单时收起缩略网格、收起清单时放回来。
     *
     * <p><b>为什么只收网格、不收预览</b>：清单段与网格**共用一个 weight 槽位**
     * （见布局里那段注释）。展开清单时把网格收起来，清单拿到的就是网格那一整块
     * （实测约半页，两条以上都看得见）；预览那份 weight 不动，页面总高度不变。
     * 早一版把预览也一起收起来，实测页面塌成一小块、预览与网格都空了——
     * 那不是「页内一段」，是「另开了一个缩小的页面」。
     */
    private void setThumbGridVisible(boolean visible) {
        if (gridThumbs != null) {
            gridThumbs.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    /** 本段是否展开着。 */
    public boolean isVideoSectionVisible() {
        return videoSection != null && videoSection.getVisibility() == View.VISIBLE;
    }

    /**
     * 当前清单条数（单测与宿主核对用）。
     *
     * @return 已灌入的条数
     */
    public int videoCount() {
        return videos.size();
    }

    /**
     * 段面登记到 MAIN 玻璃区（界面规范.md §12B.5：页内一段不自己铺纯色底）。
     *
     * <p>按当前档刷一次就够：本段是用户点开才展开的常驻段，
     * 展开那一刻的档位就是它要的档位；页面切档时 {@link PageGlassBinder} 会把整页重铺，
     * 段内文字由 {@link #applyVideoRowColors} 在行视图重建时按当档取色。
     */
    private void styleVideoSection() {
        int mode = PageNightMode.mode();
        PagePanelStyle.applySection(videoSection, mode == 1, true);
    }

    /** 段里那枚「取消」：只收段，不改用户已经设好的壁纸。 */
    private void wireVideoSection() {
        if (videoCancel != null) {
            videoCancel.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    hideVideoSection();
                }
            });
            // 焦点在「取消」上时：UP 回到末行，DOWN 停在原地（不跳回「选择本地视频」上面去）。
            videoCancel.setOnKeyListener(new OnKeyListener() {
                @Override
                public boolean onKey(View v, int keyCode, KeyEvent event) {
                    if (event.getAction() != KeyEvent.ACTION_DOWN) {
                        return false;
                    }
                    if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                        int last = videoList.getChildCount() - 1;
                        if (last >= 0) {
                            return videoList.getChildAt(last).requestFocus();
                        }
                        return true;
                    }
                    if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                        return true;
                    }
                    return false;
                }
            });
        }
    }

    /**
     * 方控落点：展开那一刻把焦点交给第一行。
     *
     * <p><b>为什么不在这里 {@code FocusChain.link} 整段</b>：本段的内容是
     * {@code ListView} 的行，行视图会被回收重绑。`FocusChain` 那套「一次性把
     * nextFocus* 钉死」在列表上留不住——实测（API 19 / 1280×768）第一次按 DOWN 焦点不动，
     * 因为链指向的是已经被回收掉的那批行。所以段内这条链改在
     * {@link VideoAdapter#getView} 里每次绑定重接（见那里的注释）。
     *
     * <p>不能直接 {@code requestFocus()}：展开是从触摸点开的，系统在 touch mode 下
     */
    private void focusFirstVideo() {
        videoSection.post(new Runnable() {
            @Override
            public void run() {
                if (videoList.getChildCount() > 0) {
                    videoList.getChildAt(0).requestFocusFromTouch();
                } else if (videoCancel != null) {
                    // 清单空（不该发生，空表已在上游收起）：落点交给「取消」，别让方向键无处可去
                    videoCancel.requestFocusFromTouch();
                }
            }
        });
    }

    /**
     * 第 {@code position} 行的下一站：下一条视频，末行之后是「取消」。
     *
     * @param position 当前行下标
     * @return 下一站的视图；null 表示没有（不该发生：末行一定接得到「取消」）
     */
    private View nextStop(int position) {
        if (position + 1 < videoList.getChildCount()) {
            return videoList.getChildAt(position + 1);
        }
        return videoCancel;
    }

    /**
     * 第 {@code position} 行的上一站：上一条视频。
     *
     * @param position 当前行下标（调用方已保证 &gt; 0）
     * @return 上一站的视图；null 表示没有
     */
    private View previousStop(int position) {
        return position - 1 >= 0 && position - 1 < videoList.getChildCount()
                ? videoList.getChildAt(position - 1) : null;
    }

    /** 一条视频被选中：交给宿主去校验与落盘，本类只收段。 */
    private void onVideoClicked(int position) {
        if (position < 0 || position >= videos.size()) {
            return;
        }
        hideVideoSection();
        if (pickListener != null) {
            pickListener.onVideoPicked(videos.get(position));
        }
    }

    public void setOnWallpaperPickListener(OnWallpaperPickListener listener) {
        this.pickListener = listener;
    }

    /** 同步 domain 层的当前态到 UI：高亮描边 + 预览。 */
    public void applyState(WallpaperKind kind, int index, String payload) {
        this.selectedIndex = WallpaperController.clamp(index);
        this.videoSelected = kind == WallpaperKind.VIDEO;
        this.customSelected = kind == WallpaperKind.CUSTOM;
        // 「换回内置壁纸」只在自选图态出现：其它态点了也没意义
        if (imageClear != null) {
            imageClear.setVisibility(customSelected ? View.VISIBLE : View.GONE);
        }
        adapter.notifyDataSetChanged();
        if (preview != null) {
            preview.setState(kind, selectedIndex, payload);
        }
        // 视频态变了要重刷清单段：行首那两个字「当前」跟着生效项走
        this.currentVideoPath = kind == WallpaperKind.VIDEO ? payload : null;
        if (videoAdapter != null) {
            videoAdapter.notifyDataSetChanged();
        }
    }

    /**
     *
     * <p>只认文件名（{@link VideoLibrary#displayName}）与「是不是正在生效的那条」两件事；
     * 行底色靠 {@code bg_item_selector}（焦点框），正在生效那条另在行首标「当前」——
     * 两者是两个不同的信号：焦点问「你现在停在哪」，标记答「哪条已经设上了」。
     */
    private class VideoAdapter extends BaseAdapter {

        /** 行内子控件的取色按档走（布局里的 {@code @color/fg} 只有一份、没有日间变体）。 */
        private void applyRowColors(View row) {
            boolean night = PageNightMode.isNight();
            int mode = night ? 1 : 0;
            TextView name = (TextView) row.findViewById(R.id.tv_wallpaper_video_name);
            TextView flag = (TextView) row.findViewById(R.id.tv_wallpaper_video_flag);
            if (name != null) {
                name.setTextColor(SoftGlassScheme.color(row.getContext(),
                        SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
            }
            if (flag != null) {
                flag.setTextColor(SoftGlassScheme.color(row.getContext(),
                        SoftGlassScheme.ROLE_ACCENT_SOFT, mode));
            }
        }

        @Override
        public int getCount() {
            return videos.size();
        }

        @Override
        public Object getItem(int position) {
            return position >= 0 && position < videos.size() ? videos.get(position) : null;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(final int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) {
                row = LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_wallpaper_video, parent, false);
            }
            String path = (String) getItem(position);
            TextView name = (TextView) row.findViewById(R.id.tv_wallpaper_video_name);
            TextView flag = (TextView) row.findViewById(R.id.tv_wallpaper_video_flag);
            if (name != null) {
                name.setText(VideoLibrary.displayName(path));
            }
            boolean current = path != null && path.equals(currentVideoPath);
            if (flag != null) {
                flag.setText(current ? R.string.wallpaper_video_current : R.string.dock_picker_blank);
            }
            applyRowColors(row);
            row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    onVideoClicked(position);
                }
            });
            bindVerticalStep(row, position);
            return row;
        }

        /**
         * 段内这条竖链：行 → 下一行 → … → 末行 → 「取消」。
         *
         * <p><b>为什么按「按键那一刻」找下一站，而不是绑定那一刻钉 nextFocus* 指针</b>：
         * {@code ListView} 的行是回收重绑的，{@code getView(0)} 绑定时第 1 行还没造出来
         * （{@code getChildAt(1)} 为 null），钉下去的指针只能是空的。实测（API 19 / 1280×768）
         * 两种旧写法都栽在同一处：{@code FocusChain.link} 整段接一次 → DOWN 不动；
         * 改到 {@code getView} 里按 position 取兄弟 → 第一次 DISPATCH 时兄弟仍未挂上，
         * 要按两下才动一格。**按键发生时兄弟一定都在**，所以把「算下一站」挪到那一刻。
         *
         * <p>只处理纵向：LEFT / RIGHT 交回几何搜索（与 {@code ui/FocusChain}
         * 「只动纵向」同一条口径）。
         */
        private void bindVerticalStep(View row, final int position) {
            row.setOnKeyListener(new OnKeyListener() {
                @Override
                public boolean onKey(View v, int keyCode, KeyEvent event) {
                    if (event.getAction() != KeyEvent.ACTION_DOWN) {
                        return false;
                    }
                    if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                        View next = nextStop(position);
                        return next != null && next.requestFocus();
                    }
                    if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                        if (position == 0) {
                            return true;              // 首行再往上停在原地，不跑出本段
                        }
                        View previous = previousStop(position);
                        return previous != null && previous.requestFocus();
                    }
                    return false;
                }
            });
        }
    }

    /** 3x3 静态壁纸缩略位适配器，纯自绘、无图片资源。 */
    private class ThumbAdapter extends BaseAdapter {
        private final Context context;
        private final List<Integer> indices = new ArrayList<Integer>();

        ThumbAdapter(Context context) {
            this.context = context;
            for (int i = 0; i < THUMB_COUNT; i++) {
                indices.add(Integer.valueOf(i));
            }
        }

        @Override
        public int getCount() {
            return indices.size();
        }

        @Override
        public Integer getItem(int position) {
            return (position >= 0 && position < indices.size()) ? indices.get(position) : null;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                convertView = LayoutInflater.from(context)
                        .inflate(R.layout.item_wallpaper_thumb, parent, false);
                holder = new ViewHolder();
                holder.thumb = (WallpaperThumbView) convertView.findViewById(R.id.wallpaper_thumb);
                holder.border = convertView.findViewById(R.id.wallpaper_thumb_border);
                holder.label = (TextView) convertView.findViewById(R.id.wallpaper_thumb_label);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            Integer item = getItem(position);
            int index = item != null ? item.intValue() : 0;
            holder.thumb.setThumbIndex(index);
            holder.label.setText(context.getString(R.string.wallpaper_thumb_label, index + 1));
            holder.label.setTextColor(context.getResources().getColor(R.color.sg_text_primary_night));

            convertView.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    onThumbClicked(position);
                }
            });

            boolean highlighted = !videoSelected && !customSelected && index == selectedIndex;
            holder.border.setVisibility(highlighted ? View.VISIBLE : View.GONE);
            return convertView;
        }

        private class ViewHolder {
            WallpaperThumbView thumb;
            View border;
            TextView label;
        }
    }
}
