package com.lykeke.launcher.data;

import android.graphics.Bitmap;

import com.lykeke.launcher.dashboard.MediaCoverBudget;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * 仪表多媒体接口的<b>方法解析与实参适配</b>（data 层，{@link DimMediaCastClient} 的辅助类）。
 *
 * <p><b>为什么单独一个文件</b>：厂商接口的方法签名各固件不一致（同名方法的参数可能是
 * {@code String} / {@code CharSequence} / {@code int} / {@code long} / {@code Bitmap} /
 * {@code byte[]}），「按 token 找方法、按参数类型把关」这段逻辑比推送本身长得多。
 * 拆开的好处是 {@link DimMediaCastClient} 只剩「推什么、什么顺序」，
 * 本类只剩「怎么把值塞进那个签名」。
 *
 * <p><b>只读方法集</b>：构造时拿到的 {@code writers} 由调用方一次性收集好，本类不
 * 自己 {@code Class.getMethods()}，也不持有管道对象——它<b>只碰 `Method`，不碰实例</b>。
 *
 * <p><b>不抛异常</b>：方法解析失败返回 null，由调用方跳过该项。
 */
final class DimMediaCarriers {

    /** {@code byte[]} 的 {@code Class}，用反射拿避免依赖具体 JDK 的写法差异。 */
    private static final Class<?> BYTE_ARRAY = byte[].class;

    private final MediaCoverBudget budget;
    private final Method[] writers;

    /**
     * @param budget  封面预算
     * @param writers 可用写入方法（由 {@link DimMediaCastClient} 收集）
     */
    DimMediaCarriers(MediaCoverBudget budget, Method[] writers) {
        this.budget = budget != null ? budget : MediaCoverBudget.standard();
        this.writers = writers != null ? writers : new Method[0];
    }

    /**
     * 找一个「单参 + 参数类型是 {@code String} 或 {@code CharSequence} + 名字含 token」的方法。
     *
     * @param tokens 语义 token 表
     * @param wanted 期望的参数类型（{@code String.class}）
     * @return 第一个命中的方法；没有返回 null
     */
    Method findWriter(String[] tokens, Class<?> wanted) {
        for (Method method : writers) {
            if (method.getParameterTypes().length != 1) {
                continue;
            }
            Class<?> param = method.getParameterTypes()[0];
            if (!param.isAssignableFrom(wanted)) {
                continue;
            }
            if (nameMatches(method.getName(), tokens)) {
                return method;
            }
        }
        return null;
    }

    /**
     * 找一个「单参 + 参数是数值（int / long / short / byte）+ 名字含 token」的方法。
     *
     * <p>为什么数值单独一条：同一固件里「进度」可能是 {@code int}，也可能是 {@code long}，
     * 不许因为只找 {@code int} 就漏掉一个能用的出口。
     *
     * @param tokens 语义 token 表
     * @return 第一个命中的方法；没有返回 null
     */
    Method findNumericWriter(String[] tokens) {
        for (Method method : writers) {
            if (method.getParameterTypes().length != 1) {
                continue;
            }
            if (!isNumeric(method.getParameterTypes()[0])) {
                continue;
            }
            if (nameMatches(method.getName(), tokens)) {
                return method;
            }
        }
        return null;
    }

    /**
     * 找封面写入方法：单参且参数是 {@code Bitmap} 或 {@code byte[]}，名字含封面类 token。
     *
     * @return 命中的方法；没有返回 null（调用方据此跳过封面，不报错）
     */
    Method findCoverWriter() {
        for (Method method : writers) {
            if (method.getParameterTypes().length != 1) {
                continue;
            }
            Class<?> param = method.getParameterTypes()[0];
            boolean accepts = param == Bitmap.class || param == BYTE_ARRAY;
            if (!accepts) {
                continue;
            }
            if (nameMatches(method.getName(), DimMediaCastClient.ART_TOKEN_VIEW)) {
                return method;
            }
        }
        return null;
    }

    /**
     * 把封面字节适配成目标参数类型要求的实参。
     *
     * <p><b>预算在这里落地</b>：两条分支都先过 {@link MediaCoverBudget}。
     * 超预算一律返回 null（调用方跳过封面），<b>绝不</b>把超限的东西交给反射。
     *
     * @param param 目标参数类型（{@code Bitmap} 或 {@code byte[]}）
     * @param cover 已压好的封面字节
     * @return 实参；不该传 / 超预算 / 解码失败时 null
     */
    Object coverPayload(Class<?> param, byte[] cover) {
        if (param == BYTE_ARRAY) {
            return MediaCoverCodec.asBytes(cover, budget);
        }
        if (param == Bitmap.class) {
            return MediaCoverCodec.asBitmap(cover, budget);
        }
        return null;
    }

    /**
     * 数值实参适配：按目标参数类型拆箱，长整型超限时截断到目标类型的极值。
     *
     * @param method 目标方法
     * @param value  原始值（毫秒等）
     * @return 可直接反射传入的包装类型
     */
    Object coerceNumber(Method method, long value) {
        Class<?> param = method.getParameterTypes()[0];
        if (param == long.class || param == Long.class) {
            return Long.valueOf(value);
        }
        long clamped = Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
        return Integer.valueOf((int) clamped);
    }

    /**
     * 「把封面清掉」的实参：切歌到无封面的歌时必须显式发一次，否则仪表上留着上一首的图。
     *
     * <p>{@code byte[]} 参数给空数组；{@code Bitmap} 参数给 1×1 透明位图
     * （部分固件对 {@code null} 位图会保留旧图或画成灰块，1×1 透明图两种表现都不会出现）。
     *
     * @param param 目标参数类型
     * @return 清空用的实参；类型不认识时 null（调用方跳过）
     */
    Object blankCoverPayload(Class<?> param) {
        if (param == BYTE_ARRAY) {
            return new byte[0];
        }
        if (param == Bitmap.class) {
            try {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            } catch (OutOfMemoryError oom) {
                return null;
            } catch (RuntimeException unsupported) {
                return null;
            }
        }
        return null;
    }

    /** 参数是不是数值类型。 */
    private static boolean isNumeric(Class<?> type) {
        return type == int.class || type == Integer.class
                || type == long.class || type == Long.class
                || type == short.class || type == Short.class
                || type == byte.class || type == Byte.class;
    }

    /** 小写包含匹配一组 token。 */
    private static boolean nameMatches(String name, String[] tokens) {
        if (name == null || tokens == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.US);
        for (String token : tokens) {
            if (lower.contains(token)) {
                return true;
            }
        }
        return false;
    }
}
