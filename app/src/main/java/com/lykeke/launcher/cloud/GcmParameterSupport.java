package com.lykeke.launcher.cloud;

import java.lang.reflect.Constructor;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 本平台 AES-GCM 的 IV 参数形态探测（数据与平台层，零业务逻辑）。
 *
 * <p><b>为什么单独一个类</b>：这段代码要真跑一次加密才能定档，里面既有反射、
 * 又有三种降级次序，和「加密 / 解密 / 密码纪律」搅在一起会立刻把
 * {@link CloudCredentialCodec} 顶出 {@code 项目约定.md} §2 的 500 行门槛。
 * 抽出来之后，编解码器只管"选哪档"，本类只管"哪档能用"。
 *
 * <p><b>为什么必须真 init 一次</b>：API 19 上 {@code GCMParameterSpec} 这个类是存在的
 * （BouncyCastle 提供），{@code Class.forName} 成功、构造器也拿得到，但它的 GCM 实现
 * 只认 {@code IvParameterSpec}，传前者直接 {@code unknown parameter type}。
 * 按"类在不在"分支，在 API 19 上会把 GCM 判成可用、之后每次 init 都失败，
 * 于是 {@code encrypt} / {@code decrypt} 双双返回 null——<b>密码一个都存不进去</b>。
 *
 * <p><b>纯 Java</b>：不碰 {@code android.*}，可在 JVM 单测里跑同一套判定。
 */
final class GcmParameterSupport {

    /** 未探测。 */
    static final int UNPROBED = 0;
    /** 用 {@code GCMParameterSpec}（API 21+ Conscrypt / JDK 9+）。 */
    static final int GCM_PARAM_SPEC = 1;
    /** 用 {@code IvParameterSpec}（API 19 BouncyCastle）。 */
    static final int IV_PARAM_SPEC = 2;
    /** 本平台没有可用的 AES/GCM：一律走 CBC/HMAC。 */
    static final int UNAVAILABLE = 3;

    /** 探测用的 IV 长度；与 {@link CloudCredentialCodec} 的密文头一致。 */
    private static final int PROBE_IV_BYTES = 12;

    private static volatile Constructor<?> gcmSpecConstructor;
    private static volatile int kind = UNPROBED;

    private GcmParameterSupport() {
    }

    /**
     * 本平台的 GCM IV 参数形态，结果只测一次。
     *
     * @return {@link #GCM_PARAM_SPEC} / {@link #IV_PARAM_SPEC} / {@link #UNAVAILABLE}
     */
    static int kind() {
        if (kind == UNPROBED) {
            synchronized (GcmParameterSupport.class) {
                if (kind == UNPROBED) {
                    gcmSpecConstructor = findGcmSpecConstructor();
                    kind = probe();
                }
            }
        }
        return kind;
    }

    /**
     * 按形态造 IV 参数。
     *
     * @param kind 形态（{@link #kind()} 的返回值）
     * @param iv   IV 字节
     * @return 参数对象
     * @throws Exception 反射构造失败（调用方按"这一档不可用"处理）
     */
    static java.security.spec.AlgorithmParameterSpec spec(int kind, byte[] iv) throws Exception {
        if (kind == GCM_PARAM_SPEC) {
            return (java.security.spec.AlgorithmParameterSpec)
                    gcmSpecConstructor.newInstance(128, iv);
        }
        return new IvParameterSpec(iv);
    }

    /** 逐级实测：能跑通哪一档就用哪一档。 */
    private static int probe() {
        byte[] probeKey = new byte[32];
        byte[] probeIv = new byte[PROBE_IV_BYTES];
        byte[] probeText = new byte[] {0x01};
        if (gcmSpecConstructor != null && works(GCM_PARAM_SPEC, probeKey, probeIv, probeText)) {
            return GCM_PARAM_SPEC;
        }
        if (works(IV_PARAM_SPEC, probeKey, probeIv, probeText)) {
            return IV_PARAM_SPEC;
        }
        return UNAVAILABLE;
    }

    /** 用给定形态真跑一次 GCM 加密；任何一步失败都算这一档不可用。 */
    private static boolean works(int specKind, byte[] key, byte[] iv, byte[] text) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), spec(specKind, iv));
            return cipher.doFinal(text) != null;
        } catch (Throwable notUsable) {
            return false;
        }
    }

    /** 取 {@code GCMParameterSpec} 的构造器；类不在返回 null。 */
    private static Constructor<?> findGcmSpecConstructor() {
        try {
            Class<?> specClass = Class.forName("javax.crypto.spec.GCMParameterSpec");
            return specClass.getConstructor(int.class, byte[].class);
        } catch (Throwable notAvailable) {
            return null;
        }
    }
}
