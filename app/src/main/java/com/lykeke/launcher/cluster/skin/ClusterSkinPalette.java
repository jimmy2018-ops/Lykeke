package com.lykeke.launcher.cluster.skin;

import android.content.res.Resources;

import com.lykeke.launcher.R;

/**
 * 「三带新能源」附章 §B 色板快照（日/夜各一份实例，构造时一次性解析完毕）。
 *
 * <p>本类是全皮肤唯二读取 {@code R.color} 的位置之一（另一处是共用小车画笔
 * {@code LynkCarPainter} 的构造器）；{@code View}、{@code Renderer} 与各绘制区
 * 构造器和绘制方法都不再出现 {@code getColor(}，渲染热路径只传递已合成的 int 色值。
 */
public final class ClusterSkinPalette {

    public final boolean dayMode;

    /** 主墨色：日 #11161D / 夜 #F3F6FA（日间薄底板上对比度 ≥8.59:1）。 */
    public final int ink;
    /** 次级文字/单位：日 #4C5664 / 夜 #A3AEBD。 */
    public final int sub;
    /** 未选中挡位等弱字：日 #828C99 / 夜 #667180。 */
    public final int faint;
    /** 发丝线/细轨道：日 #11161D α12% / 夜 #D2E1F5 α13%。 */
    public final int hair;
    /** 强调绿（电量/READY）：日 #0FA968 / 夜 #39D98A。 */
    public final int accent;
    /** 功率蓝条：日 #1677E8 / 夜 #4DA3FF。 */
    public final int blue;

    /** 胎压警示/危险色（沿用色板令牌 sg_status_warn / sg_status_danger）。 */
    public final int tireWarn;
    public final int tireDanger;

    /** 选中挡位红块 #E5484D 与块上白字。 */
    public final int gearRed;
    public final int textOnRed;

    /** 日间薄底板颜色令牌 sg_scrim_day 与其 plateau alpha（#B3FFFFFF → 179）。 */
    public final int scrimDayColor;
    public final int scrimPlateauAlpha;
    /** 日间薄底板上的墨色（比 ink 略保底的对比安全色，与 ink 相同以便统一）。 */
    public final int backingInk;

    /** 顶部导航薄渐变带两端色：日间由底板 85% 不透明度 → 0；夜间两端均全透明（不画）。 */
    public final int navBandTopColor;
    public final int navBandBottomColor;

    /** 中央暖光晕最大 alpha 与 RGB、地影最大 alpha（夜间更浓）。 */
    public final int glowMaxAlpha;
    public final int glowRed;
    public final int glowGreen;
    public final int glowBlue;
    public final int shadowMaxAlpha;

    /** 能量波浪三色与底辉颜色（日与夜共用色相，底辉 alpha 日 20% / 夜 30%）。 */
    public final int waveUnderglowColor;
    public final int[] waveColors;
    public final float[] wavePositions;

    public ClusterSkinPalette(Resources resources, boolean day) {
        dayMode = day;
        ink = day ? argb(255, 0x11, 0x16, 0x1D) : argb(255, 0xF3, 0xF6, 0xFA);
        sub = day ? argb(255, 0x4C, 0x56, 0x64) : argb(255, 0xA3, 0xAE, 0xBD);
        faint = day ? argb(255, 0x82, 0x8C, 0x99) : argb(255, 0x66, 0x71, 0x80);
        hair = day ? argb(0x1F, 0x11, 0x16, 0x1D) : argb(0x21, 0xD2, 0xE1, 0xF5);
        accent = day ? argb(255, 0x0F, 0xA9, 0x68) : argb(255, 0x39, 0xD9, 0x8A);
        blue = day ? argb(255, 0x16, 0x77, 0xE8) : argb(255, 0x4D, 0xA3, 0xFF);
        gearRed = argb(255, 0xE5, 0x48, 0x4D);
        textOnRed = argb(255, 255, 255, 255);

        tireWarn = resources != null
                ? resources.getColor(R.color.sg_status_warn) : argb(255, 0xFF, 0xB0, 0x20);
        tireDanger = resources != null
                ? resources.getColor(R.color.sg_status_danger) : argb(255, 0xFF, 0x5A, 0x5F);
        scrimDayColor = resources != null
                ? resources.getColor(R.color.sg_scrim_day) : argb(0xB3, 255, 255, 255);
        scrimPlateauAlpha = (scrimDayColor >>> 24) & 255;

        backingInk = ink;
        int bandTopAlpha = Math.round(scrimPlateauAlpha * 0.85f);
        navBandTopColor = argb(bandTopAlpha, 255, 255, 255);
        navBandBottomColor = argb(0, 255, 255, 255);

        glowMaxAlpha = day ? 23 : 36;
        glowRed = 0xFF;
        glowGreen = 0x5A;
        glowBlue = 0x36;
        shadowMaxAlpha = day ? 38 : 71;

        waveUnderglowColor = day ? argb(0x33, 0xFF, 0x7A, 0x45) : argb(0x4C, 0xFF, 0x7A, 0x45);
        int w0 = argb(255, 0xFF, 0x7A, 0x45);
        int w1 = argb(255, 0xFF, 0xB0, 0x2E);
        int w2 = argb(255, 0xFF, 0x5A, 0x36);
        waveColors = new int[]{
                withAlpha(w0, 0), w0, w1, w2, withAlpha(w2, 0)
        };
        wavePositions = new float[]{0f, 0.18f, 0.5f, 0.82f, 1f};
    }

    /** 按胎压取色槽位（0=普通/离线、1=警示、2=危险）取数值色。 */
    public int tireValueColor(int slot) {
        if (slot == ClusterSkinFormat.COLOR_SLOT_WARN) {
            return tireWarn;
        }
        if (slot == ClusterSkinFormat.COLOR_SLOT_DANGER) {
            return tireDanger;
        }
        return ink;
    }

    private static int argb(int a, int r, int g, int b) {
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 16777215);
    }
}
