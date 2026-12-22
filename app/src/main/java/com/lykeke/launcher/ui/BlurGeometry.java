package com.lykeke.launcher.ui;

/**
 *
 * <p><b>这一轮的模糊是什么</b>：壁纸位图加载时<b>降采样到 1/2</b>，再用
 * {@code Paint.FILTER_BITMAP_FLAG} <b>升采样回原尺寸</b>——这一步就是一次廉价的
 * box blur。结果缓存成<b>全工程唯一一张</b>模糊位图（见 {@link WallpaperBlur}），
 * 所有卡片从它身上各取自己那块区域当底。
 *
 * 「把壁纸花纹化开」——那等于<b>用模糊表达玻璃感</b>，结果卡片糊成一片白雾，
 * 底下的车完全看不见（用户原话：「液态玻璃质感是玻璃质感，不是模糊噢」）。
 * 现在玻璃感由<b>边缘折射 + 高光 + 厚度</b>三层承担（{@link CardGlassSpecular}），
 * 模糊退回到它本来的职责：<b>只去掉噪点</b>，因此从 1/8 降到 1/2（约 2px）。
 *
 * <p><b>为什么把几何单独成纯函数</b>：「降采样多少倍才够糊」「缓存这张位图要吃多少内存」
 * 这两件事都是<b>只吃整数、只吐数值</b>的，放进 JVM 单测就能逐例钉住，
 * 不必为了验一个数去起模拟器。判定与取值只有这一份，{@link WallpaperBlur} 只调用它。
 *
 * <p><b>三条口径</b>：
 * <ul>
 *   <li><b>档位</b>（降采样倍数）：默认 {@value #DEFAULT_TIER}（1/8）。倍数越大越糊，
 *       但降采样后的图太小就糊成一块没有信息的色块，因此每边至少留
 *       {@value #MIN_DOWNSCALED_PX} 像素；</li>
 *   <li><b>内存</b>：缓存的是<b>原尺寸</b>的模糊位图，预算 {@value #MAX_BLUR_BYTES} 字节。
 *       ARGB_8888 超预算就退 RGB_565；连 565 都超，则这台机器不做模糊（落回不模糊的既有方案）；</li>
 *   <li><b>够不够糊</b>：降采样尺寸达标 + 内存预算内，才算「可接受」。
 *       任一条不满足都返回不可接受，由调用方落回不模糊。</li>
 * </ul>
 */
public final class BlurGeometry {

    /**
     * 默认降采样倍数：1/2（1280×920 → 640×460）。
     *
     * 「把花纹化开」——那时的做法是<b>靠模糊表达玻璃感</b>，
     * 于是 1/8（等效几十像素）把卡片糊成一片白雾，底下的车完全看不见
     *
     * <p><b>现在玻璃感不靠模糊表达了</b>：它靠<b>边缘折射 + 高光 + 厚度</b>
     * 三层（见 {@link CardGlassSpecular} 与 {@link GlassSpecularDrawable}）。
     * 模糊因此退回到它本来的职责——<b>去噪点</b>。
     *
     *
     * <p><b>为什么降采样倍数不是杠杆</b>：实测（{@code 仓库校验闸门}）
     * 把各种候选做法换算到<b>同一个尺度</b>（等效高斯 σ，px）上比，
     * 与 MIT 参考实现（{@code glasswork}，{@code Copyright (c) 2026 Kubai087}，
     * CSS {@code backdrop-filter: blur(2px × --u=1.40625)} ⇒ **σ = 2.81 px**）对照：
     *
     * <table border="1">
     *   <caption>候选做法 → 等效 σ（与参考之比）</caption>
     *   <tr><th>做法</th><th>等效 σ</th><th>与参考之比</th></tr>
     *   <tr><td>降采样 1/2（现状）</td><td>1.17 px</td><td>0.42 倍</td></tr>
     *   <tr><td>降采样 1/4</td><td>2.16 px</td><td>0.77 倍</td></tr>
     *   <tr><td>降采样 1/4 + 小图盒式模糊 1 遍</td><td>4.10 px</td><td><b>1.46 倍（过头）</b></td></tr>
     *   <tr><td><b>降采样 1/2 + 小图盒式模糊 2 遍</b></td><td><b>2.74 px</b></td><td><b>0.97 倍</b></td></tr>
     *   <tr><td>降采样 1/2 + 小图盒式模糊 3 遍</td><td>3.30 px</td><td>1.17 倍（过头）</td></tr>
     * </table>
     *
     * <p><b>为什么选「1/2 + 两遍盒式模糊」</b>：
     * <ul>
     *   <li>等效 σ 落在参考的 <b>0.97 倍</b>——落在同一档，不是「弱一半」；</li>
     *   <li><b>降采样倍数保持 1/2</b>：中间图是 640×460，
     *       盒式模糊在<b>小图</b>上做（代价是 640×460 的整数数组扫描，
     *       不是 1280×920 的），内存与耗时都在老车机扛得住的范围里；</li>
     *   <li><b>两遍盒式模糊 ≈ 高斯</b>：两遍宽度 3 的盒式模糊，
     *       等效 σ = √(2 × (3²−1)/12) = 1.41 px（在小图尺度上），
     *       两遍是三遍高斯的近似——而 CSS 的 {@code blur()} 本来就是高斯。</li>
     * </ul>
     *
     * <p><b>为什么不直接降到 1/4</b>：1/4 的等效 σ 是 2.16 px（0.77 倍），
     * 比 1/2 + 两遍盒式模糊（0.97 倍）差一截；
     * 而 1/4 再补一点模糊就过头（4.10 px，1.46 倍），
     *
     * <p><b>为什么不多加几遍</b>：三遍是 1.17 倍——比参考更糊，
     * 而且那是「把卡片糊成白雾」的老路。
     */
    public static final int DEFAULT_TIER = 2;

    /**
     *
     * <p><b>为什么需要它</b>：单靠降采样得到的等效 σ 只有 1.17 px，
     * 是参考实现（2.81 px）的 0.42 倍——卡内几乎还是原来的锐度，
     * 于是「卡内和卡外一样锐利」，读作一块透明板而不是一块玻璃。
     *
     * <p><b>为什么是盒式而不是高斯</b>：API 19 没有 {@code RenderScript}
     * 与 {@code RenderEffect}，逐像素高斯要么走 CPU（太慢）
     * 要么走 {@code RenderScript}（老车机不一定有驱动）。
     * 盒式模糊是<b>可分离</b>的，两遍各扫一遍行、一遍扫一遍列，
     * 在<b>小图</b>（640×460）上做，代价可以接受。
     *
     * <p><b>为什么是 2 遍</b>：一遍是 2.08 px（0.74 倍，仍偏弱），
     * 两遍是 2.74 px（0.97 倍，正中参考那一档），
     * 三遍是 3.30 px（1.17 倍，过头）。
     * 每一遍都是同一条实现，不存在「某一档特别处理」。
     */
    public static final int BLUR_BOX_PASSES = 2;

    /** 允许的最小档位：1 = 不做模糊（只降一次采样，小屏上够用）。 */
    public static final int MIN_TIER = 1;

    /** 允许的最大档位：再大降采样后的图会过小，且糊过头就不是玻璃是牛奶片。 */
    public static final int MAX_TIER = 4;

    /**
     * 降采样后每边至少留下的像素。
     *
     * <p><b>为什么设这条</b>：1280×768 按 16 倍降采样是 80×48，还够用；
     * 再大（如 32 倍）就剩 40×24，放大回去是一片没有细节的色块，
     * 既看不出壁纸、也压不住花纹——那等于白算一次模糊。
     */
    public static final int MIN_DOWNSCALED_PX = 24;

    /**
     * 缓存模糊位图的内存增量上限：4MB（派单 §2.1 硬约束）。
     *
     * <p>缓存的是<b>原尺寸</b>的位图，所以这笔开销与屏幕分辨率成正比：
     * 1280×768 的 ARGB_8888 是 3.9MB，正好在预算内；更大的屏先退 RGB_565。
     */
    public static final long MAX_BLUR_BYTES = 4L * 1024L * 1024L;

    private BlurGeometry() {
    }

    /** 按档位算降采样后的宽（至少 1）。 */
    public static int downscaleWidth(int srcWidth, int tier) {
        if (tier < 1) {
            return srcWidth;
        }
        return Math.max(1, srcWidth / tier);
    }

    /** 按档位算降采样后的高（至少 1）。 */
    public static int downscaleHeight(int srcHeight, int tier) {
        if (tier < 1) {
            return srcHeight;
        }
        return Math.max(1, srcHeight / tier);
    }

    /** 原尺寸位图按 ARGB_8888 的字节数。 */
    public static long argbBytes(int srcWidth, int srcHeight) {
        return (long) srcWidth * srcHeight * 4L;
    }

    /** 原尺寸位图按 RGB_565 的字节数。 */
    public static long rgb565Bytes(int srcWidth, int srcHeight) {
        return (long) srcWidth * srcHeight * 2L;
    }

    /**
     * 缓存位图该不该用 ARGB_8888：不超预算就用（模糊底要压在玻璃底下，色深一点更稳）。
     *
     * @return true 表示 ARGB_8888 在预算内
     */
    public static boolean useArgb8888(int srcWidth, int srcHeight) {
        return argbBytes(srcWidth, srcHeight) <= MAX_BLUR_BYTES;
    }

    /**
     * 这个档位（降采样倍数）能不能用。
     *
     * <p>两条都满足才算可接受：
     * <ol>
     *   <li>降采样后每边都 ≥ {@value #MIN_DOWNSCALED_PX} 像素（够糊且不丢信息）；</li>
     *   <li>缓存位图按 RGB_565 也在 {@value #MAX_BLUR_BYTES} 预算内
     *       （ARGB_8888 超了可以退 565，565 还超就这台机器做不了）。</li>
     * </ol>
     *
     * @param srcWidth  原图宽；非正数时返回 false
     * @param srcHeight 原图高；非正数时返回 false
     * @param tier      降采样倍数；小于 1 时返回 false
     * @return true 表示这个档位可用
     */
    public static boolean acceptable(int srcWidth, int srcHeight, int tier) {
        if (srcWidth <= 0 || srcHeight <= 0 || tier < 1) {
            return false;
        }
        if (downscaleWidth(srcWidth, tier) < MIN_DOWNSCALED_PX
                || downscaleHeight(srcHeight, tier) < MIN_DOWNSCALED_PX) {
            return false;
        }
        return rgb565Bytes(srcWidth, srcHeight) <= MAX_BLUR_BYTES;
    }

    /**
     * 按给定档位算一份完整的模糊方案。
     *
     * @param srcWidth  原图宽
     * @param srcHeight 原图高
     * @param tier      降采样倍数
     * @return 降采样尺寸、缓存配置与内存预算的判定结果
     */
    public static BlurPlan plan(int srcWidth, int srcHeight, int tier) {
        int downW = downscaleWidth(srcWidth, tier);
        int downH = downscaleHeight(srcHeight, tier);
        boolean argb = useArgb8888(srcWidth, srcHeight);
        long bytes = argb ? argbBytes(srcWidth, srcHeight) : rgb565Bytes(srcWidth, srcHeight);
        return new BlurPlan(tier, downW, downH, argb, bytes, acceptable(srcWidth, srcHeight, tier));
    }

    /**
     * 自动选档：优先 {@value #DEFAULT_TIER}（1/2）；它不可用就往小退，
     * 退到 {@value #MIN_TIER} 仍不可用就返回 1（= 不模糊）。
     *
     * 玻璃感不再靠模糊表达，模糊只负责去噪点。
     *
     * <p><b>为什么往小退而不是往大加</b>：档位越大越糊，但降采样后的图越小。
     * 默认档已经够用，只有屏特别小（降采样后不足 {@value #MIN_DOWNSCALED_PX} 像素）时
     * 才需要减小倍数保住信息量；再不行就不做模糊，落回既有的不模糊方案。
     *
     * @param srcWidth  原图宽
     * @param srcHeight 原图高
     * @return 选中的降采样倍数；1 表示不做模糊
     */
    public static int resolveTier(int srcWidth, int srcHeight) {
        if (acceptable(srcWidth, srcHeight, DEFAULT_TIER)) {
            return DEFAULT_TIER;
        }
        for (int tier = DEFAULT_TIER - 1; tier >= MIN_TIER; tier--) {
            if (acceptable(srcWidth, srcHeight, tier)) {
                return tier;
            }
        }
        return 1;
    }

    /**
     *
     * <p>视频 / 动态壁纸没有静态位图，不算；尺寸不达标（{@link #resolveTier} 返回 1）也不算。
     * 这条是「模糊只做一次」的入口判据：只有图片态且几何达标，才进
     * {@link WallpaperBlur#prepare}。
     *
     * @param srcWidth   壁纸位图宽；非正数表示没有可用位图
     * @param srcHeight  壁纸位图高
     * @param imageKind  当前是不是可采样的图片态（STATIC / CUSTOM）
     * @return true 表示这次要算一次模糊
     */
    public static boolean shouldBlur(int srcWidth, int srcHeight, boolean imageKind) {
        return imageKind && srcWidth > 0 && srcHeight > 0 && resolveTier(srcWidth, srcHeight) > 1;
    }

    /** 一份模糊方案的取值（纯值对象，避免把 Android 类型带进纯计算）。 */
    public static final class BlurPlan {

        /** 选中的降采样倍数。 */
        public final int tier;
        /** 降采样后的宽。 */
        public final int downW;
        /** 降采样后的高。 */
        public final int downH;
        /** 缓存位图是否用 ARGB_8888（false 表示退 RGB_565）。 */
        public final boolean argb8888;
        /** 缓存位图（原尺寸）的字节数。 */
        public final long bytes;
        /** 这个档位是否可接受（够糊 + 内存预算内）。 */
        public final boolean acceptable;

        BlurPlan(int tier, int downW, int downH, boolean argb8888, long bytes, boolean acceptable) {
            this.tier = tier;
            this.downW = downW;
            this.downH = downH;
            this.argb8888 = argb8888;
            this.bytes = bytes;
            this.acceptable = acceptable;
        }
    }
}
