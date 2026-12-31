/*
 * strtof 兼容垫片（API 19 用）
 *
 * 背景：第三方 QuickJS 封装库的 libquickjs-android-wrapper.so 由 NDK r26 编出，
 * 它按 API 21 的 bionic 头文件生成动态符号引用。Android 4.4（API 19）的 libc
 * 没有导出下面这几个符号，于是 dlopen 时直接报
 *   cannot locate symbol "strtof" referenced by "libquickjs-android-wrapper.so"
 *
 * 对策：把这个小库**先于**主库加载（System.loadLibrary("strtofshim")），
 * API 19 的 linker 没有命名空间隔离，System.loadLibrary 装载的库进全局符号表，
 * 主库 dlopen 时就能在这里解析到缺失符号。
 *
 * 每个符号都按 bionic 的口径实现，数学上与新版 libc 等价：
 *   strtof / strtold / wcstof / wcstold —— 先取双精度，再窄化并处理 ±FLT_MAX 溢出
 *   wcstoll / wcstoull                  —— 自己按 64 位累加（32 位的 wcstol 会截断）
 *   android_set_abort_message           —— 空实现，不改变任何控制流
 *
 * 编译见同目录 README.md，一次性执行即可，构建本工程不需要 NDK。
 */

/*
 * 必须放在所有 system 头之前：NDK 的 <stdlib.h> 在 __ANDROID_API__ < 21 时会展开
 * legacy_stdlib_inlines.h 里的 static inline strtof，与本文件要导出的同名符号冲突。
 * 先定义它的 include guard，让那段内联定义整体不参与编译。
 * 只有 strtof 这一个符号被内联遮蔽，其余缺失符号在头文件里没有内联版本。
 */
#define _ANDROID_LEGACY_STDLIB_INLINES_H_

#include <errno.h>
#include <float.h>
#include <limits.h>
#include <stdlib.h>
#include <wchar.h>

/*
 * 双精度窄化到单精度，口径与 bionic 的 strtof 一致：
 * 超过 ±FLT_MAX 视为溢出，置 ERANGE 并返回 ±HUGE_VALF。
 * 抽成独立函数是为了让宽窄两个入口共用同一条路径，
 * 避免出现「两个符号算出两个结果」这类只在边界值上才暴露的偏差。
 */
static float narrow_to_float(double value) {
    if (value > (double) FLT_MAX) {
        errno = ERANGE;
        return __builtin_huge_valf();
    }
    if (value < -(double) FLT_MAX) {
        errno = ERANGE;
        return -__builtin_huge_valf();
    }
    return (float) value;
}

float strtof(const char *nptr, char **endptr) {
    return narrow_to_float(strtod(nptr, endptr));
}

long double strtold(const char *nptr, char **endptr) {
    return (long double) strtod(nptr, endptr);
}

float wcstof(const wchar_t *nptr, wchar_t **endptr) {
    return narrow_to_float(wcstod(nptr, endptr));
}

long double wcstold(const wchar_t *nptr, wchar_t **endptr) {
    return (long double) wcstod(nptr, endptr);
}

/** 把宽字符数字转成数值；非法字符返回 -1。 */
static int digit_value(wchar_t c) {
    if (c >= L'0' && c <= L'9') {
        return (int) (c - L'0');
    }
    if (c >= L'a' && c <= L'z') {
        return (int) (c - L'a') + 10;
    }
    if (c >= L'A' && c <= L'Z') {
        return (int) (c - L'A') + 10;
    }
    return -1;
}

/** 跳过前导空白，返回第一个非空白字符的位置。 */
static const wchar_t *skip_space(const wchar_t *p) {
    while (*p == L' ' || *p == L'\t' || *p == L'\n' || *p == L'\r' || *p == L'\v' || *p == L'\f') {
        p++;
    }
    return p;
}

/**
 * 宽字符 64 位整数解析的核心，有符号与无符号共用。
 *
 * @param negative 解析时识别到的符号位（出参：由本函数按实际输入改写）
 * @param overflow 出参：超出 64 位可表示范围时置 1
 * @return 解析出的绝对值
 */
static unsigned long long parse_wide_ull(const wchar_t *nptr, wchar_t **endptr,
                                         int base, int *negative, int *overflow) {
    const wchar_t *p = skip_space(nptr);
    *overflow = 0;
    *negative = 0;
    if (*p == L'+' || *p == L'-') {
        *negative = (*p == L'-');
        p++;
    }
    if (base == 0) {
        if (p[0] == L'0' && (p[1] == L'x' || p[1] == L'X')
                && digit_value(p[2]) > 0 && digit_value(p[2]) < 16) {
            base = 16;
            p += 2;
        } else if (p[0] == L'0') {
            base = 8;
        } else {
            base = 10;
        }
    } else if (base == 16 && p[0] == L'0' && (p[1] == L'x' || p[1] == L'X')) {
        p += 2;
    }
    const unsigned long long limit = *negative
            ? (unsigned long long) LLONG_MAX + 1ULL
            : (unsigned long long) LLONG_MAX;
    const wchar_t *digits_start = p;
    unsigned long long value = 0;
    for (;;) {
        int d = digit_value(*p);
        if (d < 0 || d >= base) {
            break;
        }
        if (value > (limit - (unsigned long long) d) / (unsigned long long) base) {
            *overflow = 1;
            value = limit;
            while (digit_value(*p) >= 0 && digit_value(*p) < base) {
                p++;
            }
            break;
        }
        value = value * (unsigned long long) base + (unsigned long long) d;
        p++;
    }
    if (p == digits_start) {
        p = nptr;
    }
    if (endptr != NULL) {
        *endptr = (wchar_t *) p;
    }
    return value;
}

long long wcstoll(const wchar_t *nptr, wchar_t **endptr, int base) {
    int negative = 0;
    int overflow = 0;
    unsigned long long magnitude = parse_wide_ull(nptr, endptr, base, &negative, &overflow);
    if (overflow) {
        errno = ERANGE;
        return negative ? LLONG_MIN : LLONG_MAX;
    }
    if (negative) {
        return (long long) (0ULL - magnitude);
    }
    if (magnitude > (unsigned long long) LLONG_MAX) {
        errno = ERANGE;
        return LLONG_MAX;
    }
    return (long long) magnitude;
}

unsigned long long wcstoull(const wchar_t *nptr, wchar_t **endptr, int base) {
    int negative = 0;
    int overflow = 0;
    unsigned long long magnitude = parse_wide_ull(nptr, endptr, base, &negative, &overflow);
    if (overflow) {
        errno = ERANGE;
        return ULLONG_MAX;
    }
    /*
     * C99 规定：负号作用于无符号时按模 2^64 回绕（-1 == ULLONG_MAX）。
     * 与 bionic 行为一致，不做「负数就报错」这类自作主张。
     */
    return negative ? (0ULL - magnitude) : magnitude;
}

/*
 * API 19 的 libc 没有 android_set_abort_message，也没有 tombstone 机制。
 * 空实现即可：abort() 本身仍由 libc 正常执行，崩溃不会被吞掉。
 */
void android_set_abort_message(const char *msg) {
    (void) msg;
}
