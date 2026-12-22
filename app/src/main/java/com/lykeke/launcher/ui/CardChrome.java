package com.lykeke.launcher.ui;

import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.view.View;

import com.lykeke.launcher.R;

/**
 * 卡片底（UI 表现层）：核心卡片背景的<b>唯一持有者</b>，一份 {@link Drawable} 反复用。
 *
 * <p><b>原来贵在哪</b>：卡片每次上色都走
 * {@code contentRoot.setBackgroundResource(day ? bg_card_light_selector : ...)}。
 * 这个调用的代价不是「换一张图」，而是：解 XML → 建 {@code StateListDrawable}
 * → 建两层 {@code GradientDrawable} 与一个 {@code Gradient} → 丢掉旧对象
 * → {@code requestLayout()} + {@code invalidate()}。切一次档、重刷一次数据、
 * 玻璃回退一次，整条就要重走一遍；在 IMX6 上这是单帧里最贵的几毫秒。</p>
 *
 * <p><b>改成什么</b>：选择器实例在构造时各取一次，之后<b>只在档位真的翻转时</b>
 * 才 {@code setBackground} 换引用。档没变就一次调用都不发——这才是「避免每帧重绘整个卡片」
 * 真正省下来的那部分。</p>
 *
 * <p><b>焦点态与按下态不归本类管</b>：选择器按 {@code state_focused} / {@code state_pressed}
 * 分三支，平台在 {@code drawableStateChanged()} 里自己把当前 state 推给背景，本类若再手动
 * {@code setState} 反而会和平台抢同一份状态。所以本类只回答「这张卡现在该用哪一档底」，
 * 焦点环、按压高亮各自沿着既有链路走。</p>
 *
 * 已作废——用户口径是「白天模式就是白，黑夜模式就是黑」。
 * 柔和玻璃 的底因此改成<b>两套静态玻璃</b>（日间白 10% 底 / 夜间黑 10% 底），
 * 切档时换引用；两条既有浅 / 深档选择器<b>原样留着</b>，
 * 它们是本工程既有的浅 / 深两档外观，删掉会让「不启用新外观」这条退路消失。</p>
 *
 * （用户原话：「为什么组件跟壁纸之间还要加一层蒙版？导致了壁纸看不清。」），
 * 壁纸于是原样透出——用户要的正是这个。代价是<b>卡片底 10% 压不住照片 / 花壁纸</b>：
 * 实拍量到卡片内亮度 67、卡片外 75，几乎没差，文字直接压在花壁纸上读不清。
 * <p>本类因此新增<b>一条「底不透明度」入口</b>：
 * <ul>
 *   <li>照片 / 花壁纸 → 提到 <b>51%</b>（{@link CardBackdropOpacity#ALPHA_PHOTO}）。</li>
 * </ul>
 * <p><b>怎么改</b>：<b>同一个色，只改 alpha</b>——{@code sg_main_glass_day} / {@code sg_main_glass_night}
 * 本来就是「白 / 黑 + 10% alpha」，本类把那张 drawable 的 solid 层取出来，
 * 用<b>同一个 RGB</b> 配一个新 alpha 重建，其余三层结构（顶高光、发丝边、焦点环）原样保留。
 * <b>零新增色值</b>（{@code check_color_migration.py} 守得住）。
 */
public final class CardChrome implements AdaptiveGlassCard {

    /** 卡片的视图 tag 槽：同一张卡只建一次。 */
    private static final int TAG = R.id.tag_card_chrome;

    private final View host;
    private final Drawable day;
    private final Drawable night;

    /**
     *
     * <p>既有 {@code bg_card_light_selector} / {@code bg_card_night_selector} 那一对
     * <b>原样留着</b>——它们是本工程既有的浅 / 深两档外观，删掉会让
     * 「不启用新外观」这条退路消失。两套 柔和玻璃 drawable 一次性取好，之后切档只换引用。
     */
    private final Drawable flyDay;
    private final Drawable flyNight;

    /**
     * 当前用的是哪一套外观。
     *
     * <p><b>为什么用整数而不是两个布尔</b>：两个布尔能表示四种组合，而实际只有三种
     * （旧浅 / 旧深 / 柔和玻璃）。一个整数让「不合法组合」不可能出现。
     */
    private int look = LOOK_LEGACY_DAY;

    /** 外观档：既有浅色档。 */
    private static final int LOOK_LEGACY_DAY = 0;
    /** 外观档：既有深色档。 */
    private static final int LOOK_LEGACY_NIGHT = 1;
    /** 外观档：柔和玻璃 玻璃档（内部再分日 / 夜两支）。 */
    private static final int LOOK_SG_A = 2;

    /** 最近一次装上去的是不是夜间档；未装过时与 {@link #day} 一致。 */
    private boolean nightMode;
    /** 背景是否已经被本类接管（第一次 {@link #setNight} 之前是布局自己那份底）。 */
    private boolean installed;

    /**
     *
     * <p><b>初值就是纯色档 10%</b>：壁纸还没采样到（视频壁纸 / 位图未解码）时，
     * 卡片底保持用户口径不变的那一档。
     */
    private int backdropAlpha = CardBackdropOpacity.ALPHA_PLAIN;

    /**
     *
     * <p>为 null 表示当前没有模糊底（视频 / 动态壁纸、还没解码完、或这台机器做不了），
     * 卡片保留既有的不模糊玻璃底。
     */
    private Drawable blurredBase;

    /** 已经按当前 alpha + 底重建过的那一份：避免同值重复重建（重建一次要解一次 XML）。 */
    private Drawable flyDayAdaptive;
    private Drawable flyNightAdaptive;
    /** 上一次重建时用的 alpha；与 {@link #backdropAlpha} 不同就说明要重建。 */
    private int builtAlpha = -1;
    /** 上一次重建时用的模糊底；与 {@link #blurredBase} 不同就说明要重建。 */
    private Drawable builtBase;

    private CardChrome(View host) {
        this.host = host;
        this.day = host.getResources().getDrawable(R.drawable.bg_card_light_selector);
        this.night = host.getResources().getDrawable(R.drawable.bg_card_night_selector);
        this.flyDay = host.getResources().getDrawable(R.drawable.bg_sg_card_a);
        this.flyNight = host.getResources().getDrawable(R.drawable.bg_sg_card_a_night);
    }

    /**
     * 取一张卡的底；第一次调用时创建并接管背景，之后取回同一份。
     *
     * @param card 卡片的内容根视图，为 null 时返回 null（布局缺件不崩）
     * @return 该卡的 {@link CardChrome}；入参为 null 时为 null
     */
    public static CardChrome of(View card) {
        if (card == null) {
            return null;
        }
        Object existing = card.getTag(TAG);
        if (existing instanceof CardChrome) {
            return (CardChrome) existing;
        }
        CardChrome chrome = new CardChrome(card);
        card.setTag(TAG, chrome);
        // 出厂态先铺日间档：卡片布局本身不带底，此前是 init 里一句
        // setBackgroundResource(bg_card_light_selector)。这行把那份行为原样接过来，
        // 于是「还没人推过日夜档」时卡片也有底，不是一块透明板。
        chrome.setNight(false);
        return chrome;
    }

    /**
     * 切日夜档：档没变就什么都不做，变了才换一次背景引用。
     *
     * <p>「变了才动」是这条路径上最省的一次判断：卡片重刷数据时会频繁走配色入口，
     * 档位没变却重设背景，等于把那次重建白白付一遍——而它本来一次都不该付。</p>
     *
     * 日 / 夜两档底（白 10% / 黑 10%），因此切档要跟着换；
     * 但换的是 <b>柔和玻璃 那一对</b>，不是退回旧的浅 / 深选择器。
     *
     * @param night true 取夜间档
     */
    public void setNight(boolean night) {
        if (installed && this.nightMode == night) {
            return;
        }
        this.nightMode = night;
        this.installed = true;
        if (look == LOOK_SG_A) {
            host.setBackground(flyDrawable(night));
            return;
        }
        host.setBackground(night ? this.night : this.day);
    }


    /**
     *
     * <p><b>为什么是「换一套外观」而不是「改几个色值」</b>：柔和玻璃 的玻璃卡与
     * 既有卡片在<b>结构</b>上就不同——既有卡是「浅 / 深两档选择器」，柔和玻璃 卡是
     * 「常态底 + 聚焦底」两套独立 drawable（聚焦态要叠一层反向内侧底，
     * 见 bg_sg_card_focused_a.xml 的注释）。既有选择器表达不了这一层，
     * 硬塞进去就得在代码里拼 LayerDrawable，那又是一份跟 XML 不同步的真相。
     *
     * <p><b>焦点态由平台自己推</b>：柔和玻璃 卡也是选择器（{@code bg_sg_card_a}），
     * 平台在 {@code drawableStateChanged()} 里把 {@code state_focused} 推给它——
     * 与既有卡片同一口径，本类不手动 {@code setState}。
     *
     * {@code bg_sg_card_a_night}），档位一变就换引用；未判定按日间。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        boolean night = SoftGlassScheme.night(mode);
        if (installed && look == LOOK_SG_A && this.nightMode == night) {
            return;
        }
        this.look = LOOK_SG_A;
        this.installed = true;
        this.nightMode = night;
        host.setBackground(flyDrawable(night));
    }

    /**
     * 当前是否处于 柔和玻璃 外观。
     *
     * <p><b>给「文字色该走哪一套」用</b>：柔和玻璃 外观下文字一律走 柔和玻璃 的三档
     * （主 / 次 / 弱），不再走日间的深字或夜间的浅字——两套外观的字色不是同一套。</p>
     *
     * @return true 表示当前是 柔和玻璃 外观
     */
    @Override
    public boolean isSoftGlassLook() {
        return look == LOOK_SG_A;
    }


    /**
     *
     * <p><b>取什么值</b>：由 {@link CardBackdropOpacity} 按「壁纸那块区域的平均亮度 + 方差」
     * 判定——纯色 / 极简壁纸仍是 10%，照片 / 花壁纸提到 51%。本方法只负责把算好的
     * alpha 落到这张卡上，<b>判定规则不在这里</b>（那是纯函数那一层的事）。
     *
     * <p><b>怎么落</b>：<b>同一个色，只改 alpha</b>。{@code sg_main_glass_day} /
     * {@code sg_main_glass_night} 本来就是「白 / 黑 + 10% alpha」，本类把那张 drawable
     * 的 solid 层取出来，用<b>同一个 RGB</b> 配新 alpha 重建，其余结构（顶高光、发丝边、
     * 焦点环、圆角）原样保留——<b>零新增色值</b>，卡片仍是<b>圆角 + 1dp 发丝边</b>，
     * 不变成实心块。
     *
     * <p><b>什么时候才动手</b>：alpha 与模糊底都没变就一次重建都不做。采样只在
     * 「换壁纸 / 切档 / 布局完成」三个时机各算一次（见
     * {@code desktop/BackdropInkHost}），不是每帧算——老车机扛不住。
     *
     * @param alpha        卡片底不透明度（0~255）
     * @param blurredBase  卡片那块区域的模糊底；没有时传 null
     */
    @Override
    public void setBackdrop(int alpha, Drawable blurredBase) {
        int next = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        if (this.backdropAlpha == next && java.util.Objects.equals(this.blurredBase, blurredBase)) {
            return;
        }
        this.backdropAlpha = next;
        this.blurredBase = blurredBase;
        if (look != LOOK_SG_A || !installed) {
            // 非 柔和玻璃 外观的底是既有浅 / 深选择器，不参与本轮的自适应；
            // 等切到 柔和玻璃 外观时按当时的 alpha 与底建（见 flyDrawable）。
            return;
        }
        rebuildAdaptive();
        host.setBackground(flyDrawable(nightMode));
    }

    /** 当前卡片底的不透明度（0~255）。 */
    public int backdropAlpha() {
        return backdropAlpha;
    }

    /**
     *
     * @return 底所在的视图
     */
    @Override
    public View glassSurface() {
        return host;
    }

    /**
     * 按当前 alpha 重建 柔和玻璃 那一对底（常态 + 聚焦态各一份）。
     *
     * <p><b>为什么重建而不是改 alpha</b>：{@code bg_sg_card_a} 是
     * {@code StateListDrawable → LayerDrawable → shape} 三层套，
     * 里面的 {@code <solid>} 是编译期写死的 alpha 字节；运行时改它得整棵拆开重建，
     * 与「解 XML 建对象」是同一笔开销。因此这里在<b>值真的变了</b>时才重建一次，
     * 之后复用同一份引用——与本类「档没变就不重建」的原意一致。
     *
     * <p>重建的活交给 {@link CardGlassBackdrop}——小磁贴与组合卡也要按同一口径重建，
     * 结构只有一份，不各写一遍。
     */
    private void rebuildAdaptive() {
        builtAlpha = backdropAlpha;
        builtBase = blurredBase;
        Resources res = host.getResources();
        flyDayAdaptive = CardGlassBackdrop.build(res, false, backdropAlpha, blurredBase);
        flyNightAdaptive = CardGlassBackdrop.build(res, true, backdropAlpha, blurredBase);
    }

    /**
     * 取「当前该用哪一份 柔和玻璃 底」。
     *
     * <p><b>没有模糊底且仍是纯色档时</b>，原始 XML 那两张与重建出来的完全一样，
     * 直接用、省一次重建；一旦有模糊底，哪怕 alpha 还是 10%，也必须用重建过的那张
     * （重建过的那张最底层多了一张模糊底）。
     */
    private Drawable flyDrawable(boolean night) {
        if (blurredBase == null && backdropAlpha == CardBackdropOpacity.ALPHA_PLAIN) {
            return night ? this.flyNight : this.flyDay;
        }
        if (builtAlpha != backdropAlpha
                || !java.util.Objects.equals(builtBase, blurredBase)) {
            rebuildAdaptive();
        }
        Drawable adaptive = night ? flyNightAdaptive : flyDayAdaptive;
        return adaptive != null ? adaptive : (night ? this.flyNight : this.flyDay);
    }
}
