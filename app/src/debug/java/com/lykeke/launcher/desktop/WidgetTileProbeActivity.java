package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ImageView;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.CardBackdropOpacity;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.WallpaperBlur;

/**
 * 桌面小组件（时钟 / 里程 / 能耗 / 组件磁贴）的**液态玻璃取证页**
 * （<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>为什么需要这个页</b>：这四块磁贴出厂是 {@code GONE}
 * （顶部已有大字时钟，同一屏重复显示同一时间违反「信息只说一次」），
 * 用户没在设计器里开就<b>永远看不见</b>——
 * 于是「小组件在可见状态下是不是玻璃」这件事<b>从来验不实</b>。
 * 没有这张页，
 *
 * <p><b>怎么做到「不伪造」</b>：
 * <ul>
 *   <li>磁贴是<b>真的</b> {@link ClockTileView} / {@link MileageTileView} /
 *       {@link EnergyTileView} / {@link WidgetTileView}；</li>
 *   <li>底是<b>真的</b> {@link CardGlassBackdrop#build} 出来的那份
 *       （含；</li>
 *   <li>底下的壁纸是<b>真的</b>出厂壁纸 {@code wallpaper_preset_0}
 *       （用户已两次强调不许改壁纸，这里用的就是出厂那张，
 *       并且走的是生产同一条 {@link WallpaperBlur} 预模糊链路）；</li>
 *   <li>日 / 夜两档走<b>真的</b> {@link SoftGlassScheme} 双档令牌。</li>
 * </ul>
 *
 * <p><b>为什么必须在 debug 源集</b>：它只为验收存在，用户侧不该有入口。
 * release 构建不编译本文件（sourceSets 已按 debug/main 分开），也不带任何权限。
 *
 * <p>启动：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.desktop.WidgetTileProbeActivity --ez night false
 * adb shell am start -n com.lykeke.launcher/.desktop.WidgetTileProbeActivity --ez night true
 * </pre>
 */
public class WidgetTileProbeActivity extends Activity {

    /** 是否拍夜间档。 */
    private static final String EXTRA_NIGHT = "night";

    /** 只拍第几块磁贴（-1 = 四块同屏）。 */
    private static final String EXTRA_TILE = "tile";

    /** 一格磁贴的边长（dp）：与桌面小卡行同档（1×1）。 */
    private static final int TILE_SIZE_DP = 152;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean night = getIntent() != null && getIntent().getBooleanExtra(EXTRA_NIGHT, false);
        setTitle((night ? "夜间档" : "日间档") + " · 小组件液态玻璃取证");

        // 底下铺<b>真的</b>出厂车壁纸：磁贴压着的必须是真实底，否则量的对比度不作数。
        // 走生产同一条预模糊链路（WallpaperBlur），磁贴的底因此与桌面上那张卡一致。
        Bitmap wallpaper = decodeWallpaper();
        FrameLayout root = rootWithWallpaper(wallpaper, night);
        LinearLayout row = tileRow(root);
        fillTiles(row, night, wallpaper);
        keepOnly(row, getIntent() == null ? -1 : getIntent().getIntExtra(EXTRA_TILE, -1));
        setContentView(root);
    }

    /**
     * 根容器：壁纸铺满，磁贴行<b>压在壁纸上面</b>——
     * 磁贴背后确实是壁纸，量的对比度与桌面上那张卡同口径。
     *
     * @param wallpaper 出厂车壁纸（为 null 时退化为纯色页根底）
     * @param night     夜间档
     * @return 根容器
     */
    private FrameLayout rootWithWallpaper(Bitmap wallpaper, boolean night) {
        FrameLayout root = new FrameLayout(this);
        int pad = dp(12);
        root.setPadding(pad, pad, pad, pad);
        if (wallpaper == null) {
            root.setBackgroundColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_PAGE_BG,
                    night ? 1 : 0));
            return root;
        }
        WallpaperBlur.prepare(wallpaper);
        ImageView backdrop = new ImageView(this);
        backdrop.setImageBitmap(wallpaper);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(backdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    /**
     * 磁贴行：横排四块，压在壁纸中段（那里正是车身与湿路面）。
     *
     * @param root 根容器
     * @return 磁贴行（已挂进根容器）
     */
    private LinearLayout tileRow(FrameLayout root) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        return row;
    }

    /**
     * 四块磁贴装进行里。
     *
     * @param row       磁贴行
     * @param night     夜间档
     * @param wallpaper 出厂车壁纸（作底）
     */
    private void fillTiles(LinearLayout row, boolean night, Bitmap wallpaper) {
        row.addView(tileCell("时钟", new ClockTileView(this), night, wallpaper));
        row.addView(tileCell("里程", new MileageTileView(this), night, wallpaper));
        row.addView(tileCell("能耗", new EnergyTileView(this), night, wallpaper));
        row.addView(tileCell("组件", new WidgetTileView(this), night, wallpaper));
    }

    /**
     * 只拍一块（{@code --ei tile N}）：把其余几块收起来，让这一块单独占画面。
     *
     * @param row  磁贴行
     * @param only 要留的那一块下标；负数表示四块都留
     */
    private void keepOnly(LinearLayout row, int only) {
        if (only < 0 || only >= row.getChildCount()) {
            return;
        }
        for (int i = 0; i < row.getChildCount(); i++) {
            if (i != only) {
                row.getChildAt(i).setVisibility(View.GONE);
            }
        }
    }

    /**
     * 一格磁贴 + 它的标注。
     *
     * @param label     标注（截图时用来对账）
     * @param tile      真的那块磁贴
     * @param night     夜间档
     * @param wallpaper 真的出厂壁纸（作底）
     */
    private View tileCell(String label, View tile, boolean night, Bitmap wallpaper) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int gap = dp(6);
        column.setPadding(0, gap, 0, gap);

        TextView tag = new TextView(this);
        tag.setText(label);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tag.setTextColor(Color.YELLOW);
        column.addView(tag);

        int size = dp(TILE_SIZE_DP);
        // 磁贴壳：真玻璃底（同一套 CardGlassBackdrop +。
        // 模糊底从共享的那张模糊壁纸上取，与生产路径一致。
        Drawable blurred = wallpaper == null ? null
                : WallpaperBlur.region(size, size, 0, 0, size, size);
        tile.setBackground(CardGlassBackdrop.build(getResources(), night,
                CardBackdropOpacity.ALPHA_PHOTO, blurred));
        applySoftGlassLook(tile, night);
        column.addView(tile, new LinearLayout.LayoutParams(size, size));
        return column;
    }

    /** 四块磁贴各自的上色入口（都是真方法，取证页不另画字）。 */
    private void applySoftGlassLook(View tile, boolean night) {
        int mode = night ? 1 : 0;
        if (tile instanceof ClockTileView) {
            ((ClockTileView) tile).setSoftGlassLook(mode);
        } else if (tile instanceof MileageTileView) {
            ((MileageTileView) tile).setSoftGlassLook(mode);
        } else if (tile instanceof EnergyTileView) {
            ((EnergyTileView) tile).setSoftGlassLook(mode);
        } else if (tile instanceof WidgetTileView) {
            ((WidgetTileView) tile).setSoftGlassLook(mode);
        }
    }

    /**
     * 解码<b>出厂</b>车壁纸（{@code wallpaper_preset_0}）。
     *
     * <p><b>为什么用内置第 0 张而不是设备上的壁纸</b>：用户已两次明确「不许改壁纸」。
     * 取证页自己铺内置那张，<b>不碰用户设置</b>，也不依赖设备当前壁纸是什么。
     *
     * @return 壁纸位图；解不出来返回 null
     */
    private Bitmap decodeWallpaper() {
        try {
            Bitmap bitmap = BitmapFactory.decodeResource(
                    getResources(), R.drawable.wallpaper_preset_0);
            if (bitmap == null) {
                return null;
            }
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap, 640, 384, true);
            if (scaled != bitmap) {
                bitmap.recycle();
            }
            return scaled;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** dp 折算成 px。 */
    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
