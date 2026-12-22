package com.lykeke.launcher.domain;

/**
 * 告警文案的取值口（domain 层端口，纯 Java，零 android import）。
 *
 * <p><b>为什么文案要外置</b>：聚合器与胎压适配器是 JVM 单测的被测对象，中文文案住在
 * {@code strings.xml}、取值要走 {@code Resources}。把文案收在这个接口后面，判定逻辑
 * 就能在纯 JVM 上跑；文案本身仍由界面侧实现（配色、字号、措辞都归界面规范）。
 *
 * <p><b>为什么不用资源 id 直传</b>：那会让 domain 层依赖 {@code R}，与
 * {@code 项目约定.md} §3「domain 层纯 Java」的口径冲突。这里只出现「来源 + 数值 + 等级」
 * 三个事实，措辞怎么组织完全由实现方决定。
 *
 * <p>实现方不得返回 {@code null}：返回 null 会被容器归一成空串，界面上就是一条没有字的带，
 * 那种「画出来但没说事」的带比不画更糟。
 */
public interface AlertTextSource {

    /**
     * 主文案：读数 + 单位（浮层 28sp 大数字那一位）。
     *
     * @param source 来源标识，如 {@code tire}
     * @param bar    读数（胎压为 bar）
     * @return 如「1.7 bar」；无法表达时返回空串
     */
    String value(String source, float bar);

    /**
     * 一句人话（浮层 16sp 说明）：哪个部位、什么值、该怎么办。
     *
     * @param source     来源标识
     * @param level      {@link AlertState#WARN} / {@link AlertState#DANGER}
     * @param wheelIndex 部位索引（胎压 0..3），不适用时传 -1
     * @return 一句说明；无法表达时返回空串
     */
    String detail(String source, int level, int wheelIndex);

    /**
     * 部位名（胎压四个轮位）。
     *
     * @param wheelIndex 0..3，对应左前 / 右前 / 左后 / 右后
     * @return 部位名；索引越界返回空串
     */
    String wheel(int wheelIndex);

    /**
     * 空实现：三个方法都返回空串。
     *
     * <p>用在两条路上：单测只验判定不看文案；以及视图还没接线时的占位——
     * 那时 {@link AlertFeature#enabled()} 是关的，聚合器根本不会被调用。
     *
     * @return 空文案源（单例）
     */
    static AlertTextSource empty() {
        return EmptyHolder.INSTANCE;
    }

    /** {@link #empty()} 的持有者：接口不能有可变静态字段，用嵌套类收口。 */
    final class EmptyHolder {
        private static final AlertTextSource INSTANCE = new AlertTextSource() {
            @Override
            public String value(String source, float bar) {
                return "";
            }

            @Override
            public String detail(String source, int level, int wheelIndex) {
                return "";
            }

            @Override
            public String wheel(int wheelIndex) {
                return "";
            }
        };

        private EmptyHolder() {
        }
    }
}
