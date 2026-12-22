package com.lykeke.launcher.pet;

import android.graphics.Canvas;

/**
 * 桌宠皮肤契约：一个状态 + 一段动画进度 → 一次自绘。
 *
 * <p><b>为什么抽这一层</b>：现在的实现只有一个 {@link SelfDrawnPetSkin}（全自绘、零图片素材）。
 * 抽成接口是为了将来「用户想换成图片素材」时能接上：那时只需要再写一个实现，
 * {@code PetView} 一行都不用改。这里<b>只留这一个实现</b>——
 * 空实现类本身就是死代码，等于给未来埋一个没人调用的壳。
 *
 * <p><b>将来要接图片皮肤时怎么做（说明，不是代码）</b>：
 * 写一个 {@code ImagePetSkin} 实现本接口，构造时从一组已解码的 {@code Bitmap} 里
 * 按 {@code state} 挑帧（四态各一组），{@code draw} 里按 {@code progressMs} 选当前帧并
 * {@code canvas.drawBitmap} 到中心。接的时候要满足三条：
 * <ol>
 *   <li><b>不许把图片打进 APK</b>：目录交给用户自备（与壁纸同一条口径），
 *       由应用私有目录读入，失败回落 {@link SelfDrawnPetSkin}；</li>
 *   <li><b>仍然只按动画进度出图</b>：不要在皮肤里自己起线程或 {@code postInvalidate}，
 *       帧率由 {@code PetView} 统一控制（≤20fps、静止零重绘）；</li>
 *   <li><b>四态必须齐</b>：缺任何一态的图片皮肤都不接——那会让桌宠在某些时刻变成空白。</li>
 * </ol>
 *
 * <p><b>实现约束（对任何皮肤都成立）</b>：
 * <ul>
 *   <li>只画在自己那块 {@code canvas} 的 {@code (0,0)-(width,height)} 里，不越界；</li>
 *   <li>不 new 任何 {@code Paint} / {@code Shader}（每次 {@code new} 会在 20fps 下制造垃圾），
 *       构造时就备好；</li>
 *   <li>不用 {@code android.graphics.Bitmap} 读资源——自绘档一个像素素材都不许有。</li>
 * </ul>
 */
public interface PetSkin {

    /**
     * 画一帧。
     *
     * @param canvas   目标画布；原点在桌宠视图左上角，尺寸等于 {@code getWidth()/getHeight()}
     * @param state    当前状态，永不为 null
     * @param progressMs 在 {@code state} 里已经过了多久（毫秒）。
     *                 皮肤用 {@code progressMs % state.cycleMs()} 算相位，
     *                 但<b>不要</b>指望它单调——换态时会归零
     */
    void draw(Canvas canvas, PetState state, long progressMs);
}
