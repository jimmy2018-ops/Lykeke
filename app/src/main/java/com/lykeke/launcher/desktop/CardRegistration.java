package com.lykeke.launcher.desktop;

import android.widget.TextView;

import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 *
 * <hr>
 * <p><b>它管什么</b>：本页哪些视图的底要按壁纸自适应（三张核心卡 + 四块小磁贴 +
 * 快捷方式空态格），以及每张卡片里的哪几行文字要参与可读性兜底。这张清单原先在
 * {@code WallpaperModeView} 里，九十来行全是「哪个类型登记哪几行字」的分支——
 * 与「怎么排布、怎么显隐」是两码事，搬出来两边各自成篇。
 *
 * <p><b>一张表，两类共用</b>：三张核心卡走 {@link com.lykeke.launcher.ui.CardChrome}
 * （底由 chrome 持有），三块小磁贴与组合卡自己持有底（历史上就没走 chrome，
 * 这条差异不改，只把底换成同一套自适应版本）。两类都实现 {@link AdaptiveGlassCard}，
 * 于是本类只认这一个接口。
 *
 * <p><b>为什么登记「底所在的视图」而不是卡片本身</b>：焦点在卡片的外层视图上，
 * 而背景设在 inflate 进来的内容根上——底在哪由各卡片自己知道（{@code glassSurface()}）。
 *
 * <p>只调用宿主的登记口，不持有多余引用；没有卡片时全部是空操作。
 */
final class CardRegistration {

    /** 宿主的登记口（生产实现就是 {@link CardBackdropHost}）。 */
    interface Sink {

        /** 登记一张按壁纸自适应的卡片。 */
        void registerCard(AdaptiveGlassCard card);

        /** 登记一块「只要底、不要卡片采样口径」的玻璃面。 */
        void registerPlate(AdaptiveGlassCard plate);

        /** 登记一处主文字。 */
        void registerPrimaryText(TextView text);

        /** 登记一处次文字（可读性兜底）。 */
        void registerSecondaryText(TextView text, int role);
    }

    private final Sink sink;

    /**
     * @param sink 登记口；null 时本类全程空操作（纯 JVM 单测 / 布局缺件）
     */
    CardRegistration(Sink sink) {
        this.sink = sink;
    }

    /**
     * 直接用宿主的卡片底宿主（{@link CardBackdropHost} 自称这一套四个登记口）。
     *
     * <p>它没有实现 {@link Sink}——那个接口是本轮才立的，让一个既有的 700 行类去
     * {@code implements} 一个新的包内接口只会给它多加一列不需要的职责。
     * 这里转一层匿名适配，两边都保持原样。
     *
     * @param host 卡片底宿主；null 时空操作
     */
    static CardRegistration of(final CardBackdropHost host) {
        if (host == null) {
            return new CardRegistration(null);
        }
        return new CardRegistration(new Sink() {
            @Override
            public void registerCard(AdaptiveGlassCard card) {
                host.registerCard(card);
            }

            @Override
            public void registerPlate(AdaptiveGlassCard plate) {
                host.registerPlate(plate);
            }

            @Override
            public void registerPrimaryText(TextView text) {
                host.registerPrimaryText(text);
            }

            @Override
            public void registerSecondaryText(TextView text, int role) {
                host.registerSecondaryText(text, role);
            }
        });
    }

    /**
     * 登记一张卡片 + 它的主 / 次文字。
     *
     * <p>按类型分别挑文字行：胎压卡有四个轮值 + 四个轮位名，天气与时钟各两行，
     * 音乐卡的主次文字角色不同（主文字档 / 次文字档）。
     *
     * @param card 卡片；null 时跳过
     */
    void register(AdaptiveGlassCard card) {
        if (sink == null || card == null) {
            return;
        }
        sink.registerCard(card);
        if (card instanceof TireCardView) {
            registerTire((TireCardView) card);
        } else if (card instanceof WeatherCardView) {
            registerWeather((WeatherCardView) card);
        } else if (card instanceof MusicCardView) {
            registerMusic((MusicCardView) card);
        } else if (card instanceof ClockTileView) {
            registerClock((ClockTileView) card);
        }
    }

    private void registerTire(TireCardView tire) {
    }

    /** 天气卡：主文字若干行 + 一行次文字。 */
    private void registerWeather(WeatherCardView weather) {
        for (TextView text : weather.primaryTexts()) {
            primary(text);
        }
        secondary(weather.secondaryText(), SoftGlassScheme.ROLE_TEXT_MUTED);
    }

    /** 音乐卡：主文字用主文字档，次文字用次文字档（与其它三张卡不同）。 */
    private void registerMusic(MusicCardView music) {
        primary(music.primaryText());
        secondary(music.secondaryText(), SoftGlassScheme.ROLE_TEXT_SECONDARY);
    }

    /** 时钟小磁贴：主文字 + 次文字。 */
    private void registerClock(ClockTileView clock) {
        primary(clock.primaryText());
        secondary(clock.secondaryText(), SoftGlassScheme.ROLE_TEXT_MUTED);
    }

    /**
     * 登记一块只要底、不进卡片采样口径的玻璃面。
     *
     * @param plate 视图；null 时跳过
     */
    void registerPlate(AdaptiveGlassCard plate) {
        if (sink != null && plate != null) {
            sink.registerPlate(plate);
        }
    }

    /** 登记一处主文字。 */
    void primary(TextView text) {
        if (sink != null && text != null) {
            sink.registerPrimaryText(text);
        }
    }

    /** 登记一处次文字。 */
    void secondary(TextView text, int role) {
        if (sink != null && text != null) {
            sink.registerSecondaryText(text, role);
        }
    }
}
